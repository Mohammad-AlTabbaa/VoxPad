package com.example.recorder

import android.content.Context
import android.media.projection.MediaProjection
import android.net.Uri
import com.example.asr.DictationCoordinator
import com.example.asr.TinyAsrEngineEvent
import com.example.asr.TinyAsrWasmEngine
import com.example.asr.TranscriptDeduplicator
import com.example.captions.CaptionSessionController
import com.example.captions.PlaybackAudioCapture
import com.example.data.LanguageVariant
import com.example.data.ModelCatalogRepository
import com.example.data.ModelInstallState
import com.example.data.SettingsPreferences
import com.example.data.TinyAsrModelPack
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

sealed interface RecorderPhase {
    data object Idle : RecorderPhase
    data class LoadingModel(val label: String) : RecorderPhase
    data object Recording : RecorderPhase
    data object Paused : RecorderPhase
    data class Importing(val progress: Float) : RecorderPhase
    data class ReTranscribing(
        val recordingId: String,
        val langLabel: String,
        val progress: Float
    ) : RecorderPhase
}

data class RecorderSessionState(
    val phase: RecorderPhase = RecorderPhase.Idle,
    val selectedSource: RecordingSource = RecordingSource.MIC,
    val activeSource: RecordingSource = RecordingSource.MIC,
    val elapsedMs: Long = 0L,
    val amplitude: Float = 0f,
    val liveSegments: List<TimedTranscriptSegment> = emptyList(),
    val livePartialText: String = "",
    val activeLangCode: String = "en",
    val activeLangLabel: String = "English",
    val activeIsRtl: Boolean = false,
    val statusNotice: String? = null,
    val errorMessage: String? = null
)

/**
 * Coordinates live WAV recording (mic or internal audio), multi-format audio import,
 * offline TinyASR live/re-transcription with word-level timestamps, and playback.
 * Guarantees mutually exclusive access to TinyAsrWasmEngine across keyboard, captions, and recorder.
 */
class RecordingSessionController(
    private val context: Context,
    private val engine: TinyAsrWasmEngine,
    private val dictationCoordinator: DictationCoordinator,
    private val captionController: CaptionSessionController,
    private val repository: ModelCatalogRepository,
    private val preferences: SettingsPreferences,
    private val recordingsStore: AudioRecordingsStore
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val audioCapture = PlaybackAudioCapture(context)
    val player = RecordingPlayerController()

    private val _state = MutableStateFlow(RecorderSessionState())
    val state: StateFlow<RecorderSessionState> = _state.asStateFlow()

    val recordings: StateFlow<List<AudioRecordingEntry>> = recordingsStore.entries
    val playbackState: StateFlow<PlaybackUiState> = player.state

    private var wavWriter: WavStreamWriter? = null
    private var currentRecordingId: String? = null
    private var currentWavFile: File? = null
    private var currentRecordingStartedAt = 0L
    private var currentRecordingTitle = ""
    private var currentPack: TinyAsrModelPack? = null
    private var currentVariant: LanguageVariant? = null

    private var engineEventJob: Job? = null
    private var importJob: Job? = null
    private var reTranscribeJob: Job? = null
    private var timerJob: Job? = null

    private var autoPunctuation = true
    private var autoCapitalize = true
    private var customCorrectionsText = ""
    private var decodingBeamWidth = 2
    private var segmentBaseOffsetMs = 0L
    private var segmentCommittedBuilder = StringBuilder()
    private var liveStoppedDeferred: CompletableDeferred<Unit>? = null
    private val collectedPeaks = ArrayList<Float>(128)
    private var peakSamplesCounter = 0
    private var peakBucketMax = 0f

    private var currentInternalProjection: MediaProjection? = null
    private var externalPlaybackCheck: () -> Boolean = { true }
    private var activeSourceCallback: ((RecordingSource) -> Unit)? = null

    fun setInternalCallbacks(
        isPlaybackActive: () -> Boolean,
        onSourceChanged: (RecordingSource) -> Unit
    ) {
        externalPlaybackCheck = isPlaybackActive
        activeSourceCallback = onSourceChanged
    }

    fun selectSource(source: RecordingSource) {
        if (_state.value.phase is RecorderPhase.Recording || _state.value.phase is RecorderPhase.Paused) return
        val allowed = if (source == RecordingSource.IMPORT) RecordingSource.MIC else source
        _state.update { it.copy(selectedSource = allowed, errorMessage = null) }
    }

    fun clearNotices() {
        _state.update { it.copy(statusNotice = null, errorMessage = null) }
    }

    fun startMicrophoneRecording() {
        startCaptureInternal(source = RecordingSource.MIC, projection = null)
    }

    fun startInternalRecording(projection: MediaProjection?) {
        if (projection != null) {
            startCaptureInternal(source = RecordingSource.INTERNAL, projection = projection)
        } else {
            _state.update { it.copy(statusNotice = "Internal audio permission declined — recording via Microphone.") }
            startCaptureInternal(source = RecordingSource.MIC, projection = null)
        }
    }

    private fun startCaptureInternal(source: RecordingSource, projection: MediaProjection?) {
        if (_state.value.phase is RecorderPhase.Recording || _state.value.phase is RecorderPhase.Paused) {
            return
        }
        cancelReTranscribe()
        player.stop()
        dictationCoordinator.releaseForCaptionOverlay()
        captionController.stopAndSave()

        if (!audioCapture.hasRecordPermission()) {
            _state.update { it.copy(errorMessage = "Grant Microphone permission to record audio.") }
            return
        }

        val id = UUID.randomUUID().toString()
        val wavFile = recordingsStore.newWavFile(id)
        val startedAt = System.currentTimeMillis()
        val stamp = SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()).format(Date(startedAt))
        val titlePrefix = if (source == RecordingSource.INTERNAL) "Audio Clip" else "Voice Note"

        scope.launch {
            val prefs = preferences.preferencesFlow.first()
            autoPunctuation = prefs.autoPunctuation
            autoCapitalize = prefs.autoCapitalize
            customCorrectionsText = prefs.customCorrectionsText
            decodingBeamWidth = prefs.decodingBeamWidth
            audioCapture.preprocessingEnabled = prefs.audioPreprocessingEnabled
            engine.defaultBeamWidth = prefs.decodingBeamWidth

            val resolved = resolveSelectedPackAndVariant(prefs.activeModelId, prefs.activeLangCode)
            currentPack = resolved?.first
            currentVariant = resolved?.second

            if (currentPack != null && currentVariant != null) {
                _state.update {
                    it.copy(
                        phase = RecorderPhase.LoadingModel(currentVariant!!.label),
                        activeLangCode = currentVariant!!.code,
                        activeLangLabel = currentVariant!!.label,
                        activeIsRtl = currentVariant!!.isRtl,
                        errorMessage = null
                    )
                }
                val fileName = downloadedFileNameFor(currentPack!!)
                if (fileName != null) {
                    val loadRes = engine.ensureModelLoaded(fileName)
                    if (loadRes.isFailure) {
                        _state.update {
                            it.copy(statusNotice = "Model couldn't load — saving audio only (you can transcribe later).")
                        }
                        currentPack = null
                        currentVariant = null
                    }
                }
            } else {
                _state.update {
                    it.copy(statusNotice = "No language pack downloaded — recording audio only.")
                }
            }

            val writer = WavStreamWriter(wavFile)
            runCatching { writer.open() }.onFailure { err ->
                _state.update {
                    it.copy(
                        phase = RecorderPhase.Idle,
                        errorMessage = "Could not create recording file: ${err.message}"
                    )
                }
                return@launch
            }

            wavWriter = writer
            currentRecordingId = id
            currentWavFile = wavFile
            currentRecordingStartedAt = startedAt
            currentRecordingTitle = "$titlePrefix $stamp"
            currentInternalProjection = projection
            segmentBaseOffsetMs = 0L
            segmentCommittedBuilder = StringBuilder()
            collectedPeaks.clear()
            peakSamplesCounter = 0
            peakBucketMax = 0f

            _state.update {
                it.copy(
                    phase = RecorderPhase.Recording,
                    activeSource = source,
                    elapsedMs = 0L,
                    amplitude = 0f,
                    liveSegments = emptyList(),
                    livePartialText = "",
                    errorMessage = null
                )
            }

            startEngineEventCollector(isReTranscribe = false)
            startAsrSessionIfReady()

            val started = beginAudioCapture(source, projection)
            if (!started) {
                writer.abortAndDelete()
                wavWriter = null
                engine.stopSession()
                stopEngineEventCollector()
                _state.update {
                    it.copy(
                        phase = RecorderPhase.Idle,
                        errorMessage = "Failed to start audio capture."
                    )
                }
                return@launch
            }

            activeSourceCallback?.invoke(_state.value.activeSource)
            startTimerLoop()
        }
    }

    private fun beginAudioCapture(source: RecordingSource, projection: MediaProjection?): Boolean {
        val onChunk: (ShortArray, Int, Float) -> Unit = { samples, count, amp ->
            if (_state.value.phase is RecorderPhase.Recording) {
                wavWriter?.writePcm16(samples, count)
                recordPeak(amp, count)
                if (currentPack != null) {
                    engine.pushPcm16(samples, count)
                }
                _state.update { it.copy(amplitude = amp) }
            }
        }
        val onError: (String) -> Unit = { msg ->
            scope.launch {
                _state.update { it.copy(errorMessage = msg) }
                stopAndSaveRecording()
            }
        }

        return if (source == RecordingSource.INTERNAL && projection != null) {
            val ok = audioCapture.startInternal(
                projection = projection,
                isExternalPlaybackActive = externalPlaybackCheck,
                onAudioChunk = onChunk,
                onInternalBlockedFallback = {
                    scope.launch {
                        _state.update {
                            it.copy(
                                activeSource = RecordingSource.MIC,
                                statusNotice = "Internal audio blocked by app — switched to Microphone."
                            )
                        }
                        activeSourceCallback?.invoke(RecordingSource.MIC)
                        audioCapture.startMicrophone(onAudioChunk = onChunk, onError = onError)
                    }
                },
                onProjectionRevoked = {
                    scope.launch {
                        if (_state.value.phase is RecorderPhase.Recording ||
                            _state.value.phase is RecorderPhase.Paused
                        ) {
                            stopAndSaveRecording()
                        }
                    }
                },
                onError = onError
            )
            if (!ok) {
                _state.update {
                    it.copy(
                        activeSource = RecordingSource.MIC,
                        statusNotice = "Internal capture unavailable — using Microphone."
                    )
                }
                audioCapture.startMicrophone(onAudioChunk = onChunk, onError = onError)
            } else {
                true
            }
        } else {
            audioCapture.startMicrophone(onAudioChunk = onChunk, onError = onError)
        }
    }

    fun pauseRecording() {
        if (_state.value.phase !is RecorderPhase.Recording) return
        audioCapture.stop()
        wavWriter?.flush()
        engine.stopSession()
        timerJob?.cancel()
        _state.update { it.copy(phase = RecorderPhase.Paused, amplitude = 0f) }
    }

    fun resumeRecording() {
        if (_state.value.phase !is RecorderPhase.Paused) return
        val source = _state.value.activeSource
        // Internal projection stops when AudioRecord stops, so resume uses mic if projection was released
        val resumeSource = if (source == RecordingSource.INTERNAL) RecordingSource.MIC else source
        if (resumeSource != source) {
            _state.update { it.copy(activeSource = RecordingSource.MIC) }
        }
        segmentBaseOffsetMs = wavWriter?.durationMs ?: _state.value.elapsedMs
        segmentCommittedBuilder = StringBuilder()
        _state.update { it.copy(phase = RecorderPhase.Recording, errorMessage = null) }
        startAsrSessionIfReady()
        val ok = beginAudioCapture(resumeSource, null)
        if (!ok) {
            _state.update { it.copy(phase = RecorderPhase.Paused, errorMessage = "Could not resume recording.") }
            return
        }
        startTimerLoop()
    }

    fun stopAndSaveRecording() {
        val phase = _state.value.phase
        if (phase !is RecorderPhase.Recording && phase !is RecorderPhase.Paused) return
        audioCapture.stop()
        timerJob?.cancel()
        val stoppedDeferred = CompletableDeferred<Unit>()
        liveStoppedDeferred = stoppedDeferred
        engine.stopSession()

        val writer = wavWriter
        wavWriter = null
        val id = currentRecordingId
        val file = currentWavFile
        if (writer == null || id == null || file == null) {
            liveStoppedDeferred = null
            stopEngineEventCollector()
            _state.update { it.copy(phase = RecorderPhase.Idle, amplitude = 0f) }
            return
        }

        scope.launch {
            // Wait until the bridge drains remaining audio and flushes final committed words
            withTimeoutOrNull(4_500L) { stoppedDeferred.await() }
            liveStoppedDeferred = null
            stopEngineEventCollector()

            val (durationMs, sizeBytes) = withContext(Dispatchers.IO) {
                writer.finalizeHeader()
            }
            if (durationMs < 250L) {
                withContext(Dispatchers.IO) { file.delete() }
                _state.update {
                    it.copy(
                        phase = RecorderPhase.Idle,
                        elapsedMs = 0L,
                        amplitude = 0f,
                        liveSegments = emptyList(),
                        livePartialText = "",
                        statusNotice = "Recording was too short to save."
                    )
                }
                return@launch
            }

            val cur = _state.value
            val entry = AudioRecordingEntry(
                id = id,
                title = currentRecordingTitle,
                fileName = file.name,
                source = cur.activeSource,
                createdAtMillis = currentRecordingStartedAt,
                durationMs = durationMs,
                fileSizeBytes = sizeBytes,
                waveformPeaks = AudioRecordingsCodec.downsamplePeaks(collectedPeaks),
                langCode = cur.activeLangCode,
                langLabel = cur.activeLangLabel,
                isRtl = cur.activeIsRtl,
                segments = cur.liveSegments.filter { it.text.isNotBlank() }
            )
            recordingsStore.upsertEntry(entry)
            _state.update {
                it.copy(
                    phase = RecorderPhase.Idle,
                    elapsedMs = 0L,
                    amplitude = 0f,
                    liveSegments = emptyList(),
                    livePartialText = "",
                    statusNotice = "Saved \"${entry.title}\"."
                )
            }
            activeSourceCallback?.invoke(RecordingSource.MIC)
        }
    }

    fun discardRecording() {
        audioCapture.stop()
        timerJob?.cancel()
        engine.stopSession()
        stopEngineEventCollector()
        wavWriter?.abortAndDelete()
        wavWriter = null
        currentRecordingId = null
        currentWavFile = null
        _state.update {
            it.copy(
                phase = RecorderPhase.Idle,
                elapsedMs = 0L,
                amplitude = 0f,
                liveSegments = emptyList(),
                livePartialText = "",
                statusNotice = "Recording discarded."
            )
        }
    }

    fun importAudioFile(uri: Uri) {
        if (_state.value.phase !is RecorderPhase.Idle) {
            _state.update { it.copy(statusNotice = "Finish the current task before importing another file.") }
            return
        }
        importJob?.cancel()
        importJob = scope.launch {
            val id = UUID.randomUUID().toString()
            val targetFile = recordingsStore.newWavFile(id)
            _state.update { it.copy(phase = RecorderPhase.Importing(0f), errorMessage = null) }
            val result = AudioFileImporter.importToWav(
                context = context,
                sourceUri = uri,
                targetWavFile = targetFile,
                onProgress = { pct ->
                    _state.update { cur ->
                        if (cur.phase is RecorderPhase.Importing) {
                            cur.copy(phase = RecorderPhase.Importing(pct))
                        } else cur
                    }
                }
            )
            result.fold(
                onSuccess = { imported ->
                    val prefs = preferences.preferencesFlow.first()
                    val resolved = resolveSelectedPackAndVariant(prefs.activeModelId, prefs.activeLangCode)
                    val entry = AudioRecordingEntry(
                        id = id,
                        title = imported.title,
                        fileName = imported.wavFile.name,
                        source = RecordingSource.IMPORT,
                        createdAtMillis = System.currentTimeMillis(),
                        durationMs = imported.durationMs,
                        fileSizeBytes = imported.fileSizeBytes,
                        waveformPeaks = imported.waveformPeaks,
                        langCode = resolved?.second?.code ?: prefs.activeLangCode,
                        langLabel = resolved?.second?.label ?: prefs.activeLangCode.uppercase(),
                        isRtl = resolved?.second?.isRtl ?: false,
                        segments = emptyList()
                    )
                    recordingsStore.upsertEntry(entry)
                    _state.update {
                        it.copy(
                            phase = RecorderPhase.Idle,
                            statusNotice = "Imported \"${entry.title}\". Tap Transcribe to generate text."
                        )
                    }
                },
                onFailure = { err ->
                    _state.update {
                        it.copy(
                            phase = RecorderPhase.Idle,
                            errorMessage = err.message ?: "Unable to import this audio file."
                        )
                    }
                }
            )
        }
    }

    fun reTranscribeRecording(
        entry: AudioRecordingEntry,
        pack: TinyAsrModelPack,
        variant: LanguageVariant
    ) {
        if (_state.value.phase !is RecorderPhase.Idle) {
            _state.update { it.copy(statusNotice = "Wait for the current recording or task to finish.") }
            return
        }
        val wavFile = recordingsStore.audioFileFor(entry)
        if (!wavFile.exists()) {
            _state.update { it.copy(errorMessage = "Audio file not found.") }
            return
        }

        dictationCoordinator.releaseForCaptionOverlay()
        captionController.stopAndSave()

        reTranscribeJob?.cancel()
        reTranscribeJob = scope.launch {
            val prefs = preferences.preferencesFlow.first()
            autoPunctuation = prefs.autoPunctuation
            autoCapitalize = prefs.autoCapitalize
            customCorrectionsText = prefs.customCorrectionsText
            decodingBeamWidth = prefs.decodingBeamWidth
            audioCapture.preprocessingEnabled = prefs.audioPreprocessingEnabled

            _state.update {
                it.copy(
                    phase = RecorderPhase.ReTranscribing(entry.id, variant.label, 0f),
                    errorMessage = null
                )
            }
            val fileName = downloadedFileNameFor(pack)
            if (fileName == null) {
                _state.update {
                    it.copy(
                        phase = RecorderPhase.Idle,
                        errorMessage = "Download ${pack.displayName} first to transcribe."
                    )
                }
                return@launch
            }
            val loadResult = engine.ensureModelLoaded(fileName, evictOthers = true)
            if (loadResult.isFailure) {
                _state.update {
                    it.copy(
                        phase = RecorderPhase.Idle,
                        errorMessage = loadResult.exceptionOrNull()?.message ?: "Failed to load model."
                    )
                }
                return@launch
            }

            currentPack = pack
            currentVariant = variant
            val collectedSegments = mutableListOf<TimedTranscriptSegment>()
            var activeBaseOffsetMs = 0L
            var localSamplesSent = 0L
            var segmentHasCommit = false
            val localCommitted = StringBuilder()
            val langsCsv = pack.variants.joinToString(",") { it.code }
            var usedNativeFileApi = false

            if (engine.supportsFileApi) {
                usedNativeFileApi = true
                val fileDoneDeferred = CompletableDeferred<TinyAsrEngineEvent.FileDone>()
                val fileCollector = launch {
                    engine.events.collect { event ->
                        when (event) {
                            is TinyAsrEngineEvent.FilePiece -> {
                                val seg = parseFilePieceToSegment(
                                    json = event.json,
                                    customCorrectionsText = customCorrectionsText,
                                    autoPunctuation = autoPunctuation,
                                    autoCapitalize = autoCapitalize
                                )
                                if (seg != null) {
                                    collectedSegments.add(seg)
                                }
                                val scaledProgress = (0.15f + event.progress * 0.85f).coerceIn(0f, 1f)
                                _state.update { cur ->
                                    if (cur.phase is RecorderPhase.ReTranscribing) {
                                        cur.copy(phase = cur.phase.copy(progress = scaledProgress))
                                    } else cur
                                }
                            }
                            is TinyAsrEngineEvent.FileDone -> {
                                fileDoneDeferred.complete(event)
                            }
                            is TinyAsrEngineEvent.Error -> {
                                _state.update { it.copy(errorMessage = event.message) }
                                fileDoneDeferred.complete(TinyAsrEngineEvent.FileDone("", cancelled = true))
                            }
                            else -> Unit
                        }
                    }
                }

                engine.beginFileTranscribe(fileName = fileName, langsCsv = langsCsv, beamWidth = 4)
                var uploadedAll = true
                withContext(Dispatchers.IO) {
                    WavStreamWriter.readPcm16Chunks(
                        wavFile = wavFile,
                        chunkSamples = 32_000
                    ) { samples, count, progress ->
                        if (reTranscribeJob?.isActive != true) {
                            uploadedAll = false
                            return@readPcm16Chunks false
                        }
                        engine.appendFilePcm16(samples, count)
                        _state.update { cur ->
                            if (cur.phase is RecorderPhase.ReTranscribing) {
                                cur.copy(
                                    phase = cur.phase.copy(progress = (progress * 0.14f).coerceIn(0f, 0.14f))
                                )
                            } else cur
                        }
                        delay(4L)
                        true
                    }
                }
                if (uploadedAll && reTranscribeJob?.isActive == true) {
                    engine.runFileTranscribe()
                    val timeoutMs = (entry.durationMs.coerceAtLeast(15_000L) * 4L).coerceIn(30_000L, 180_000L)
                    withTimeoutOrNull(timeoutMs) { fileDoneDeferred.await() }
                } else {
                    engine.cancelFileTranscribe()
                }
                fileCollector.cancel()
            }

            if (!usedNativeFileApi) {
                val stoppedDeferred = CompletableDeferred<Unit>()
                val collectorJob = launch {
                    engine.events.collect { event ->
                        when (event) {
                            is TinyAsrEngineEvent.Commit -> {
                                val needsSpace = localCommitted.isNotEmpty() && !localCommitted.endsWith(" ")
                                val formatted = TranscriptDeduplicator.applyCustomCorrections(
                                    TranscriptDeduplicator.formatWords(
                                        words = event.words,
                                        needsLeadingSpace = needsSpace,
                                        autoPunctuation = autoPunctuation,
                                        autoCapitalize = autoCapitalize
                                    ),
                                    customCorrectionsText
                                )
                                val deduped = TranscriptDeduplicator.filterDuplicateCommit(
                                    localCommitted.toString(),
                                    formatted
                                ).trim()
                                if (deduped.isNotEmpty()) {
                                    val fallbackMs = (localSamplesSent * 1000L) / WavStreamWriter.SAMPLE_RATE
                                    val (startMs, endMs) = AudioRecordingsCodec.estimateWordTimeRangeMs(
                                        words = event.words,
                                        segmentBaseOffsetMs = activeBaseOffsetMs,
                                        fallbackStartMs = (fallbackMs - 2_000L).coerceAtLeast(0L),
                                        fallbackEndMs = fallbackMs.coerceAtLeast(500L)
                                    )
                                    collectedSegments.add(
                                        TimedTranscriptSegment(
                                            text = deduped,
                                            startMs = startMs,
                                            endMs = endMs
                                        )
                                    )
                                    localCommitted.append(" ").append(deduped)
                                    segmentHasCommit = true
                                }
                            }
                            is TinyAsrEngineEvent.Replace -> {
                                if (!segmentHasCommit) {
                                    val formatted = TranscriptDeduplicator.applyCustomCorrections(
                                        TranscriptDeduplicator.formatWords(
                                            words = event.words,
                                            needsLeadingSpace = false,
                                            autoPunctuation = autoPunctuation,
                                            autoCapitalize = autoCapitalize
                                        ),
                                        customCorrectionsText
                                    ).trim()
                                    val deduped = TranscriptDeduplicator.filterDuplicateCommit(
                                        localCommitted.toString(),
                                        formatted
                                    ).trim()
                                    if (deduped.isNotEmpty()) {
                                        val fallbackMs = (localSamplesSent * 1000L) / WavStreamWriter.SAMPLE_RATE
                                        val (startMs, endMs) = AudioRecordingsCodec.estimateWordTimeRangeMs(
                                            words = event.words,
                                            segmentBaseOffsetMs = activeBaseOffsetMs,
                                            fallbackStartMs = activeBaseOffsetMs,
                                            fallbackEndMs = fallbackMs.coerceAtLeast(activeBaseOffsetMs + 500L)
                                        )
                                        collectedSegments.add(
                                            TimedTranscriptSegment(
                                                text = deduped,
                                                startMs = startMs,
                                                endMs = endMs
                                            )
                                        )
                                        localCommitted.append(" ").append(deduped)
                                        segmentHasCommit = true
                                    }
                                }
                            }
                            is TinyAsrEngineEvent.SegmentRollover -> {
                                activeBaseOffsetMs = if (event.totalSamples > 0L) {
                                    (event.totalSamples * 1000L) / WavStreamWriter.SAMPLE_RATE
                                } else {
                                    (localSamplesSent * 1000L) / WavStreamWriter.SAMPLE_RATE
                                }
                                segmentHasCommit = false
                            }
                            TinyAsrEngineEvent.SessionStopped -> {
                                stoppedDeferred.complete(Unit)
                            }
                            is TinyAsrEngineEvent.Error -> {
                                _state.update { it.copy(errorMessage = event.message) }
                                stoppedDeferred.complete(Unit)
                            }
                            else -> Unit
                        }
                    }
                }

                // Fallback streaming offline re-transcription with highest accuracy (beam 4)
                engine.startSession(
                    fileName = fileName,
                    langsCsv = langsCsv,
                    startLang = variant.code,
                    beamWidth = 4,
                    preserveAllAudio = true
                )
                delay(180L)

                withContext(Dispatchers.IO) {
                    WavStreamWriter.readPcm16Chunks(
                        wavFile = wavFile,
                        chunkSamples = 3200
                    ) { samples, count, progress ->
                        if (reTranscribeJob?.isActive != true) return@readPcm16Chunks false
                        while (reTranscribeJob?.isActive == true && engine.pendingAudioMs > 1_200) {
                            delay(35L)
                        }
                        if (reTranscribeJob?.isActive != true) return@readPcm16Chunks false
                        engine.pushPcm16(samples, count)
                        localSamplesSent += count.toLong()
                        _state.update { cur ->
                            if (cur.phase is RecorderPhase.ReTranscribing) {
                                cur.copy(
                                    phase = cur.phase.copy(progress = (progress * 0.95f).coerceIn(0f, 0.95f))
                                )
                            } else cur
                        }
                        delay(15L)
                        true
                    }
                }

                engine.stopSession()
                _state.update { cur ->
                    if (cur.phase is RecorderPhase.ReTranscribing) {
                        cur.copy(phase = cur.phase.copy(progress = 0.98f))
                    } else cur
                }
                val drainTimeoutMs = (entry.durationMs.coerceAtLeast(10_000L) * 2L).coerceIn(15_000L, 120_000L)
                withTimeoutOrNull(drainTimeoutMs) { stoppedDeferred.await() }
                delay(120L)
                collectorJob.cancel()
            }

            recordingsStore.updateTranscript(
                id = entry.id,
                langCode = variant.code,
                langLabel = variant.label,
                isRtl = variant.isRtl,
                segments = collectedSegments,
                manualOverride = null
            )

            _state.update {
                it.copy(
                    phase = RecorderPhase.Idle,
                    statusNotice = if (collectedSegments.isEmpty()) {
                        "No speech detected in this recording."
                    } else {
                        "Transcribed in ${variant.label} (${collectedSegments.size} segments)."
                    }
                )
            }
        }
    }

    fun cancelReTranscribe() {
        if (_state.value.phase is RecorderPhase.ReTranscribing) {
            reTranscribeJob?.cancel()
            reTranscribeJob = null
            if (engine.supportsFileApi) {
                engine.cancelFileTranscribe()
            }
            engine.stopSession()
            _state.update {
                it.copy(
                    phase = RecorderPhase.Idle,
                    statusNotice = "Transcription cancelled."
                )
            }
        }
    }

    private fun parseFilePieceToSegment(
        json: String,
        customCorrectionsText: String,
        autoPunctuation: Boolean,
        autoCapitalize: Boolean
    ): TimedTranscriptSegment? {
        return runCatching {
            val arr = JSONArray(json)
            if (arr.length() == 0) return null
            val sb = StringBuilder()
            var startMs = Long.MAX_VALUE
            var endMs = 0L
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val rawText = obj.optString("text", "")
                if (rawText.isEmpty()) continue
                val sSec = obj.optDouble("start", -1.0)
                val eSec = obj.optDouble("end", -1.0)
                if (sSec >= 0.0) {
                    val ms = (sSec * 1000.0).toLong()
                    if (ms < startMs) startMs = ms
                }
                if (eSec >= 0.0) {
                    val ms = (eSec * 1000.0).toLong()
                    if (ms > endMs) endMs = ms
                }
                val isPunct = rawText.all { it in ".,!?;:،؛。？！" }
                if (!autoPunctuation && isPunct) continue
                if (sb.isNotEmpty() && !isPunct && !sb.endsWith(" ") && !rawText.startsWith(" ")) {
                    sb.append(' ')
                }
                sb.append(rawText)
            }
            var text = TranscriptDeduplicator.applyCustomCorrections(sb.toString().trim(), customCorrectionsText)
            if (!autoCapitalize && text.isNotEmpty()) {
                val firstLetter = text.indexOfFirst { !it.isWhitespace() }
                if (firstLetter >= 0 && text[firstLetter].isUpperCase()) {
                    text = text.substring(0, firstLetter) +
                        text[firstLetter].lowercaseChar() +
                        text.substring(firstLetter + 1)
                }
            }
            if (text.isBlank()) return null
            val safeStart = if (startMs == Long.MAX_VALUE) 0L else startMs.coerceAtLeast(0L)
            val safeEnd = endMs.coerceAtLeast(safeStart + 500L)
            TimedTranscriptSegment(text = text, startMs = safeStart, endMs = safeEnd)
        }.getOrNull()
    }

    fun renameRecording(id: String, newTitle: String) {
        recordingsStore.renameEntry(id, newTitle)
    }

    fun updateManualTranscript(id: String, newText: String) {
        recordingsStore.updateManualText(id, newText)
    }

    fun deleteRecording(id: String) {
        player.stopIfMatching(id)
        recordingsStore.deleteEntry(id)
        _state.update { it.copy(statusNotice = "Recording deleted.") }
    }

    private fun startAsrSessionIfReady() {
        val pack = currentPack ?: return
        val variant = currentVariant ?: return
        val fileName = downloadedFileNameFor(pack) ?: return
        val langsCsv = pack.variants.joinToString(",") { it.code }
        engine.startSession(
            fileName = fileName,
            langsCsv = langsCsv,
            startLang = variant.code,
            beamWidth = decodingBeamWidth,
            preserveAllAudio = false
        )
    }

    private fun downloadedFileNameFor(pack: TinyAsrModelPack): String? {
        return if (repository.installStates.value[pack.id] is ModelInstallState.Downloaded) {
            pack.fileName
        } else {
            null
        }
    }

    private fun startEngineEventCollector(isReTranscribe: Boolean) {
        if (isReTranscribe) return
        engineEventJob?.cancel()
        engineEventJob = scope.launch {
            engine.events.collect { event ->
                when (event) {
                    is TinyAsrEngineEvent.Commit -> {
                        val needsSpace = segmentCommittedBuilder.isNotEmpty() &&
                            !segmentCommittedBuilder.endsWith(" ")
                        val formatted = TranscriptDeduplicator.applyCustomCorrections(
                            TranscriptDeduplicator.formatWords(
                                words = event.words,
                                needsLeadingSpace = needsSpace,
                                autoPunctuation = autoPunctuation,
                                autoCapitalize = autoCapitalize
                            ),
                            customCorrectionsText
                        )
                        val deduped = TranscriptDeduplicator.filterDuplicateCommit(
                            segmentCommittedBuilder.toString(),
                            formatted
                        ).trim()
                        if (deduped.isNotEmpty()) {
                            val nowElapsed = wavWriter?.durationMs ?: _state.value.elapsedMs
                            val (startMs, endMs) = AudioRecordingsCodec.estimateWordTimeRangeMs(
                                words = event.words,
                                segmentBaseOffsetMs = segmentBaseOffsetMs,
                                fallbackStartMs = (nowElapsed - 2_000L).coerceAtLeast(0L),
                                fallbackEndMs = nowElapsed.coerceAtLeast(500L)
                            )
                            segmentCommittedBuilder.append(" ").append(deduped)
                            _state.update { cur ->
                                cur.copy(
                                    liveSegments = cur.liveSegments + TimedTranscriptSegment(
                                        text = deduped,
                                        startMs = startMs,
                                        endMs = endMs
                                    ),
                                    livePartialText = ""
                                )
                            }
                        }
                    }
                    is TinyAsrEngineEvent.Partial -> {
                        val words = event.openWords + event.tailWords
                        val text = TranscriptDeduplicator.applyCustomCorrections(
                            TranscriptDeduplicator.formatWords(
                                words = words,
                                needsLeadingSpace = false,
                                autoPunctuation = autoPunctuation,
                                autoCapitalize = false
                            ),
                            customCorrectionsText
                        ).trim()
                        _state.update { it.copy(livePartialText = text) }
                    }
                    is TinyAsrEngineEvent.SegmentRollover -> {
                        segmentBaseOffsetMs = if (event.totalSamples > 0L) {
                            (event.totalSamples * 1000L) / WavStreamWriter.SAMPLE_RATE
                        } else {
                            wavWriter?.durationMs ?: _state.value.elapsedMs
                        }
                        segmentCommittedBuilder = StringBuilder()
                    }
                    TinyAsrEngineEvent.SessionStopped -> {
                        liveStoppedDeferred?.complete(Unit)
                    }
                    is TinyAsrEngineEvent.Error -> {
                        _state.update { it.copy(errorMessage = event.message) }
                        liveStoppedDeferred?.complete(Unit)
                    }
                    else -> Unit
                }
            }
        }
    }

    private fun stopEngineEventCollector() {
        engineEventJob?.cancel()
        engineEventJob = null
    }

    private fun startTimerLoop() {
        timerJob?.cancel()
        timerJob = scope.launch {
            while (true) {
                if (_state.value.phase !is RecorderPhase.Recording) break
                _state.update { it.copy(elapsedMs = wavWriter?.durationMs ?: it.elapsedMs) }
                delay(100L)
            }
        }
    }

    private fun recordPeak(amp: Float, sampleCount: Int) {
        if (amp > peakBucketMax) peakBucketMax = amp
        peakSamplesCounter += sampleCount
        if (peakSamplesCounter >= 2400) { // ~150ms buckets
            collectedPeaks.add(peakBucketMax.coerceIn(0.05f, 1f))
            peakBucketMax = 0f
            peakSamplesCounter = 0
        }
    }

    private fun resolveSelectedPackAndVariant(
        activeModelId: String,
        activeLangCode: String
    ): Pair<TinyAsrModelPack, LanguageVariant>? {
        val states = repository.installStates.value
        val downloaded = repository.allPacks.value.filter { states[it.id] is ModelInstallState.Downloaded }
        if (downloaded.isEmpty()) return null
        val pack = downloaded.firstOrNull { it.id == activeModelId } ?: downloaded.first()
        val variant = pack.variants.firstOrNull { it.code.equals(activeLangCode, ignoreCase = true) }
            ?: pack.variants.first()
        return pack to variant
    }
}
