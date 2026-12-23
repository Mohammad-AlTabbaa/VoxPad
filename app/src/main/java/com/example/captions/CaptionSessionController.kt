package com.example.captions

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.media.projection.MediaProjection
import com.example.asr.DictationCoordinator
import com.example.asr.TinyAsrEngineEvent
import com.example.asr.TinyAsrWasmEngine
import com.example.asr.TranscriptDeduplicator
import com.example.data.AudioCaptureSource
import com.example.data.CaptionTranscriptEntry
import com.example.data.ModelCatalogRepository
import com.example.data.SettingsPreferences
import com.example.data.TranscriptHistoryStore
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
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Owns live audio captioning state, A/B auto language detection (native same-pack switching
 * and short cross-pack probe comparison), fallback between internal audio & microphone,
 * clipboard copy feedback, and saving completed transcripts to local history.
 */
class CaptionSessionController(
    private val context: Context,
    private val engine: TinyAsrWasmEngine,
    private val dictationCoordinator: DictationCoordinator,
    private val repository: ModelCatalogRepository,
    private val preferences: SettingsPreferences,
    private val historyStore: TranscriptHistoryStore
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val audioCapture = PlaybackAudioCapture(context)

    private val _state = MutableStateFlow(CaptionOverlayState())
    val state: StateFlow<CaptionOverlayState> = _state.asStateFlow()

    private var timerJob: Job? = null
    private var copiedFlashJob: Job? = null
    private var engineEventJob: Job? = null
    private var probeJob: Job? = null

    private var sessionActive = false
    private var isProbingCrossPack = false
    private var probeTranscriptBuffer = StringBuilder()
    private val probeAudioBuffer = ArrayDeque<ShortArray>()
    private var probeSampleCount = 0

    private var slotA: ResolvedDialect? = null
    private var slotB: ResolvedDialect? = null
    private var activeDialect: ResolvedDialect? = null

    private var autoPunctuation = true
    private var autoCapitalize = true
    private var autoSaveHistory = true

    private var segmentCommittedText = StringBuilder()
    private var hasAnyCommittedText = false
    private var sessionStartedAtMillis = 0L

    private var externalPlaybackCheck: () -> Boolean = { true }
    private var fallbackNotificationCallback: ((AudioCaptureSource) -> Unit)? = null

    fun setPlaybackCallbacks(
        isPlaybackActive: () -> Boolean,
        onSourceChanged: (AudioCaptureSource) -> Unit
    ) {
        externalPlaybackCheck = isPlaybackActive
        fallbackNotificationCallback = onSourceChanged
    }

    fun setWatcherRunning(running: Boolean) {
        _state.update { it.copy(isWatcherRunning = running) }
    }

    fun showPromptPill() {
        if (sessionActive) return
        if (dictationCoordinator.isActivelyDictating) return
        val curMode = _state.value.mode
        if (curMode == OverlayMode.Hidden) {
            _state.update {
                it.copy(
                    mode = OverlayMode.PromptPill,
                    errorMessage = null,
                    statusMessage = null
                )
            }
        }
    }

    fun hidePromptIfIdle() {
        if (!sessionActive && _state.value.mode == OverlayMode.PromptPill) {
            _state.update { it.copy(mode = OverlayMode.Hidden) }
        }
    }

    fun toggleMinimized() {
        _state.update { cur ->
            val next = when (cur.mode) {
                OverlayMode.CapturingExpanded -> OverlayMode.CapturingMinimized
                OverlayMode.CapturingMinimized -> OverlayMode.CapturingExpanded
                else -> cur.mode
            }
            cur.copy(mode = next)
        }
    }

    fun copyTranscript() {
        val text = _state.value.fullText.trim()
        if (text.isEmpty()) return
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText("VoxPad Caption", text))
        copiedFlashJob?.cancel()
        _state.update { it.copy(copiedFlash = true) }
        copiedFlashJob = scope.launch {
            delay(1_600L)
            _state.update { it.copy(copiedFlash = false) }
        }
    }

    fun startSession(projection: MediaProjection?) {
        stopInternalResources(saveToHistory = false)
        dictationCoordinator.releaseForCaptionOverlay()

        scope.launch {
            val prefs = preferences.preferencesFlow.first()
            autoPunctuation = prefs.autoPunctuation
            autoCapitalize = prefs.autoCapitalize
            autoSaveHistory = prefs.autoSaveHistory

            val (resolvedA, resolvedB) = DialectAutoDetector.resolveLanguagePair(
                allPacks = repository.allPacks.value,
                installStates = repository.installStates.value,
                prefs = prefs
            )
            if (resolvedA == null) {
                projection?.let { runCatching { it.stop() } }
                _state.update {
                    it.copy(
                        mode = OverlayMode.CapturingExpanded,
                        errorMessage = "Download a TinyASR language pack first.",
                        isLoadingModel = false
                    )
                }
                return@launch
            }

            slotA = resolvedA
            slotB = resolvedB
            activeDialect = resolvedA
            segmentCommittedText = StringBuilder()
            hasAnyCommittedText = false
            sessionStartedAtMillis = System.currentTimeMillis()
            sessionActive = true

            val samePack = DialectAutoDetector.isSamePack(resolvedA, resolvedB)
            val shouldProbeCrossPack = !samePack && resolvedB != null
            val initialSource = if (projection != null && prefs.preferInternalAudio) {
                AudioCaptureSource.INTERNAL
            } else {
                AudioCaptureSource.MIC
            }

            _state.update {
                CaptionOverlayState(
                    mode = OverlayMode.CapturingExpanded,
                    audioSource = initialSource,
                    isDetectingLanguage = shouldProbeCrossPack || (samePack && resolvedB != null),
                    isLoadingModel = true,
                    detectedDialect = resolvedA,
                    alternateDialect = resolvedB,
                    statusMessage = "Loading model…",
                    isWatcherRunning = it.isWatcherRunning
                )
            }

            val loaded = engine.ensureModelLoaded(resolvedA.pack.fileName)
            if (!sessionActive) {
                projection?.let { runCatching { it.stop() } }
                return@launch
            }
            if (loaded.isFailure) {
                projection?.let { runCatching { it.stop() } }
                _state.update {
                    it.copy(
                        isLoadingModel = false,
                        errorMessage = loaded.exceptionOrNull()?.message ?: "Failed to load model."
                    )
                }
                return@launch
            }

            subscribeToEngineEvents()

            if (shouldProbeCrossPack) {
                probeAudioBuffer.clear()
                probeSampleCount = 0
                isProbingCrossPack = true
                _state.update {
                    it.copy(
                        isLoadingModel = false,
                        isDetectingLanguage = true,
                        statusMessage = "Detecting A/B…"
                    )
                }
            } else {
                startStreamingEngineSession(resolvedA, resolvedB)
                _state.update {
                    it.copy(
                        isLoadingModel = false,
                        statusMessage = null
                    )
                }
            }

            val startedAudio = if (projection != null && prefs.preferInternalAudio) {
                val ok = audioCapture.startInternal(
                    projection = projection,
                    isExternalPlaybackActive = externalPlaybackCheck,
                    onAudioChunk = ::handlePcmChunk,
                    onInternalBlockedFallback = {
                        scope.launch { switchToMicFallback("App blocks internal audio — switched to mic") }
                    },
                    onProjectionRevoked = {
                        scope.launch {
                            if (sessionActive) {
                                switchToMicFallback("Internal capture ended — switched to mic")
                            }
                        }
                    },
                    onError = { msg ->
                        scope.launch { switchToMicFallback(msg) }
                    }
                )
                if (ok) {
                    fallbackNotificationCallback?.invoke(AudioCaptureSource.INTERNAL)
                    true
                } else {
                    switchToMicFallback("Using microphone fallback")
                    true
                }
            } else {
                projection?.let { runCatching { it.stop() } }
                val ok = audioCapture.startMicrophone(
                    onAudioChunk = ::handlePcmChunk,
                    onError = { msg ->
                        scope.launch {
                            _state.update { it.copy(errorMessage = msg) }
                        }
                    }
                )
                if (ok) fallbackNotificationCallback?.invoke(AudioCaptureSource.MIC)
                ok
            }

            if (startedAudio) {
                startElapsedTimer()
            }
        }
    }

    fun switchDialectManually() {
        val current = activeDialect ?: return
        val alt = _state.value.alternateDialect ?: return
        if (!sessionActive) return

        probeJob?.cancel()
        isProbingCrossPack = false

        scope.launch {
            val newActive = alt
            val newAlt = current
            // Commit any active composing text before switching models
            val curComposing = _state.value.composingText
            if (curComposing.isNotEmpty()) {
                _state.update {
                    it.copy(
                        committedText = it.committedText + curComposing,
                        composingText = ""
                    )
                }
            }
            segmentCommittedText = StringBuilder()
            hasAnyCommittedText = _state.value.committedText.isNotEmpty()

            activeDialect = newActive
            _state.update {
                it.copy(
                    detectedDialect = newActive,
                    alternateDialect = newAlt,
                    isDetectingLanguage = false,
                    isLoadingModel = true,
                    statusMessage = "Switching to ${newActive.shortCode}…"
                )
            }

            engine.stopSession()
            val loadResult = engine.ensureModelLoaded(newActive.pack.fileName)
            if (!sessionActive) return@launch
            if (loadResult.isFailure) {
                _state.update {
                    it.copy(
                        isLoadingModel = false,
                        errorMessage = loadResult.exceptionOrNull()?.message ?: "Could not load ${newActive.variant.label}"
                    )
                }
                return@launch
            }
            engine.startSession(newActive.pack.fileName, newActive.variant.code, newActive.variant.code)
            _state.update {
                it.copy(
                    isLoadingModel = false,
                    statusMessage = null
                )
            }
        }
    }

    fun stopAndSave() {
        stopInternalResources(saveToHistory = true)
        _state.update { cur ->
            CaptionOverlayState(
                mode = OverlayMode.Hidden,
                isWatcherRunning = cur.isWatcherRunning
            )
        }
    }

    private fun stopInternalResources(saveToHistory: Boolean) {
        val shouldSave = saveToHistory && autoSaveHistory && sessionActive
        val snapshot = _state.value
        val startedAt = sessionStartedAtMillis

        sessionActive = false
        isProbingCrossPack = false
        probeJob?.cancel()
        probeJob = null
        timerJob?.cancel()
        timerJob = null
        engineEventJob?.cancel()
        engineEventJob = null

        audioCapture.stop()
        engine.stopSession()

        if (shouldSave) {
            val finalText = snapshot.fullText.trim()
            val dialect = snapshot.detectedDialect
            if (finalText.isNotEmpty() && dialect != null) {
                historyStore.saveEntry(
                    CaptionTranscriptEntry(
                        text = finalText,
                        detectedLangCode = dialect.variant.code,
                        detectedLangLabel = dialect.variant.label,
                        isRtl = dialect.variant.isRtl,
                        source = snapshot.audioSource,
                        startedAtMillis = startedAt,
                        durationSeconds = snapshot.elapsedSeconds
                    )
                )
            }
        }
    }

    private fun switchToMicFallback(reason: String) {
        if (!sessionActive) return
        audioCapture.stop()
        val ok = audioCapture.startMicrophone(
            onAudioChunk = ::handlePcmChunk,
            onError = { msg ->
                scope.launch {
                    _state.update { it.copy(errorMessage = msg) }
                }
            }
        )
        if (ok) {
            fallbackNotificationCallback?.invoke(AudioCaptureSource.MIC)
            _state.update {
                it.copy(
                    audioSource = AudioCaptureSource.MIC,
                    statusMessage = reason,
                    errorMessage = null
                )
            }
            scope.launch {
                delay(3_200L)
                _state.update { cur ->
                    if (cur.statusMessage == reason) cur.copy(statusMessage = null) else cur
                }
            }
        } else {
            _state.update { it.copy(errorMessage = "Audio capture unavailable: $reason") }
        }
    }

    private fun startStreamingEngineSession(primary: ResolvedDialect, secondary: ResolvedDialect?) {
        val langsCsv = if (secondary != null && DialectAutoDetector.isSamePack(primary, secondary)) {
            "${primary.variant.code},${secondary.variant.code}"
        } else {
            primary.variant.code
        }
        val startLang = if (secondary != null && DialectAutoDetector.isSamePack(primary, secondary)) {
            ""
        } else {
            primary.variant.code
        }
        engine.startSession(primary.pack.fileName, langsCsv, startLang)
    }

    private fun handlePcmChunk(samples: ShortArray, count: Int, amplitude: Float) {
        _state.update { it.copy(amplitude = amplitude) }

        if (isProbingCrossPack) {
            synchronized(probeAudioBuffer) {
                val copy = samples.copyOf(count)
                probeAudioBuffer.addLast(copy)
                probeSampleCount += count
                if (probeSampleCount >= CROSS_PACK_PROBE_SAMPLES && probeJob?.isActive != true) {
                    val snapshot = probeAudioBuffer.toList()
                    probeJob = scope.launch { runCrossPackLanguageProbe(snapshot) }
                }
            }
            return
        }

        engine.pushPcm16(samples, count)
    }

    private suspend fun runCrossPackLanguageProbe(audioChunks: List<ShortArray>) {
        val a = slotA ?: return
        val b = slotB ?: return
        if (!sessionActive) return

        val textA = decodeProbeWithDialect(a, audioChunks)
        if (!sessionActive) return

        val bLoaded = engine.ensureModelLoaded(b.pack.fileName)
        val textB = if (bLoaded.isSuccess) {
            decodeProbeWithDialect(b, audioChunks)
        } else {
            ""
        }
        if (!sessionActive) return

        val winner = DialectAutoDetector.selectWinner(a, textA, b, textB)
        val runnerUp = if (winner == a) b else a
        activeDialect = winner
        segmentCommittedText = StringBuilder()
        hasAnyCommittedText = false

        _state.update {
            it.copy(
                detectedDialect = winner,
                alternateDialect = runnerUp,
                isDetectingLanguage = false,
                statusMessage = null
            )
        }

        // Start live session with the winning dialect and replay captured audio so no words are lost
        engine.ensureModelLoaded(winner.pack.fileName)
        engine.startSession(winner.pack.fileName, winner.variant.code, winner.variant.code)
        val bufferedReplay: List<ShortArray>
        synchronized(probeAudioBuffer) {
            bufferedReplay = probeAudioBuffer.toList()
            probeAudioBuffer.clear()
            probeSampleCount = 0
            isProbingCrossPack = false
        }
        for (chunk in bufferedReplay) {
            engine.pushPcm16(chunk, chunk.size)
        }
    }

    private suspend fun decodeProbeWithDialect(
        dialect: ResolvedDialect,
        chunks: List<ShortArray>
    ): String {
        probeTranscriptBuffer = StringBuilder()
        engine.startSession(dialect.pack.fileName, dialect.variant.code, dialect.variant.code)
        for (chunk in chunks) {
            engine.pushPcm16(chunk, chunk.size)
        }
        engine.stopSession()
        withTimeoutOrNull(3_000L) {
            engine.events.first { it is TinyAsrEngineEvent.SessionStopped }
        }
        return probeTranscriptBuffer.toString().trim()
    }

    private fun subscribeToEngineEvents() {
        engineEventJob?.cancel()
        engineEventJob = scope.launch {
            engine.events.collect { event ->
                if (!sessionActive) return@collect

                if (isProbingCrossPack) {
                    when (event) {
                        is TinyAsrEngineEvent.Commit -> {
                            probeTranscriptBuffer.append(
                                TranscriptDeduplicator.formatWords(
                                    words = event.words,
                                    needsLeadingSpace = probeTranscriptBuffer.isNotEmpty(),
                                    autoPunctuation = true,
                                    autoCapitalize = true
                                )
                            )
                        }
                        is TinyAsrEngineEvent.Replace -> {
                            probeTranscriptBuffer = StringBuilder(
                                TranscriptDeduplicator.formatWords(
                                    words = event.words,
                                    needsLeadingSpace = false,
                                    autoPunctuation = true,
                                    autoCapitalize = true
                                )
                            )
                        }
                        is TinyAsrEngineEvent.Partial -> {
                            if (probeTranscriptBuffer.isEmpty()) {
                                probeTranscriptBuffer.append(
                                    TranscriptDeduplicator.formatWords(
                                        words = event.openWords + event.tailWords,
                                        needsLeadingSpace = false,
                                        autoPunctuation = true,
                                        autoCapitalize = true
                                    )
                                )
                            }
                        }
                        else -> Unit
                    }
                    return@collect
                }

                when (event) {
                    is TinyAsrEngineEvent.LanguageDetected -> {
                        val match = listOfNotNull(slotA, slotB).firstOrNull {
                            it.variant.code.equals(event.lang, ignoreCase = true) ||
                                it.variant.code.substringBefore('-').equals(
                                    event.lang.substringBefore('-'),
                                    ignoreCase = true
                                )
                        }
                        if (match != null) {
                            activeDialect = match
                            val other = listOfNotNull(slotA, slotB).firstOrNull { it != match }
                            _state.update {
                                it.copy(
                                    detectedDialect = match,
                                    alternateDialect = other,
                                    isDetectingLanguage = false
                                )
                            }
                        }
                    }

                    is TinyAsrEngineEvent.Partial -> {
                        val combined = TranscriptDeduplicator.formatWords(
                            words = event.openWords + event.tailWords,
                            needsLeadingSpace = hasAnyCommittedText,
                            autoPunctuation = autoPunctuation,
                            autoCapitalize = autoCapitalize
                        )
                        _state.update { it.copy(composingText = combined, isDetectingLanguage = false) }
                    }

                    is TinyAsrEngineEvent.Commit -> {
                        val raw = TranscriptDeduplicator.formatWords(
                            words = event.words,
                            needsLeadingSpace = hasAnyCommittedText,
                            autoPunctuation = autoPunctuation,
                            autoCapitalize = autoCapitalize
                        )
                        val text = TranscriptDeduplicator.filterDuplicateCommit(
                            alreadyCommitted = segmentCommittedText.toString(),
                            incoming = raw
                        )
                        if (text.isNotEmpty()) {
                            segmentCommittedText.append(text)
                            hasAnyCommittedText = true
                            _state.update {
                                it.copy(
                                    committedText = it.committedText + text,
                                    composingText = "",
                                    isDetectingLanguage = false
                                )
                            }
                        } else {
                            _state.update { it.copy(composingText = "") }
                        }
                    }

                    is TinyAsrEngineEvent.Replace -> {
                        val hadPriorBeforeSegment = hasAnyCommittedText && segmentCommittedText.isEmpty()
                        val fullSegmentText = TranscriptDeduplicator.formatWords(
                            words = event.words,
                            needsLeadingSpace = hadPriorBeforeSegment,
                            autoPunctuation = autoPunctuation,
                            autoCapitalize = autoCapitalize
                        )
                        val prevText = segmentCommittedText.toString()
                        if (fullSegmentText != prevText) {
                            val existing = _state.value.committedText
                            val keepCount = (existing.length - prevText.length).coerceAtLeast(0)
                            val updated = existing.take(keepCount) + fullSegmentText
                            segmentCommittedText = StringBuilder(fullSegmentText)
                            if (fullSegmentText.isNotEmpty()) hasAnyCommittedText = true
                            _state.update {
                                it.copy(
                                    committedText = updated,
                                    composingText = "",
                                    isDetectingLanguage = false
                                )
                            }
                        } else {
                            _state.update { it.copy(composingText = "") }
                        }
                    }

                    is TinyAsrEngineEvent.SegmentRollover -> {
                        segmentCommittedText = StringBuilder()
                    }

                    is TinyAsrEngineEvent.Error -> {
                        _state.update { it.copy(errorMessage = event.message) }
                    }

                    else -> Unit
                }
            }
        }
    }

    private fun startElapsedTimer() {
        timerJob?.cancel()
        timerJob = scope.launch {
            while (sessionActive) {
                delay(1_000L)
                _state.update { it.copy(elapsedSeconds = it.elapsedSeconds + 1) }
            }
        }
    }

    companion object {
        private const val CROSS_PACK_PROBE_SAMPLES = 16_000 * 2 + 9_600 // ~2.6s @ 16kHz
    }
}
