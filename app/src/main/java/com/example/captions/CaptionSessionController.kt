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
import com.example.data.ModelInstallState
import com.example.data.PerAppLanguageCodec
import com.example.data.SettingsPreferences
import com.example.data.SpeechSegmentEntry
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
 * Owns live audio captioning state, A/B auto language detection, speech grouping by
 * app + time gap, automatic saving & clearing between apps/sessions, clipboard copy
 * feedback, and internal-to-mic fallback.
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
    private var noticeJob: Job? = null
    private var engineEventJob: Job? = null
    private var probeJob: Job? = null

    private var sessionActive = false
    private var isProbingCrossPack = false
    private var probeHeardSpeech = false
    private val probePreRoll = ArrayDeque<ShortArray>()
    private var probePreRollSamples = 0
    private var probeTranscriptBuffer = StringBuilder()
    private val probeAudioBuffer = ArrayDeque<ShortArray>()
    private var probeSampleCount = 0

    private var slotA: ResolvedDialect? = null
    private var slotB: ResolvedDialect? = null
    private var activeDialect: ResolvedDialect? = null
    private var currentApp: DetectedAppInfo = DetectedAppInfo.UNKNOWN

    private var autoPunctuation = true
    private var autoCapitalize = true
    private var autoSaveHistory = true
    private var customCorrectionsText = ""
    private var decodingBeamWidth = 2
    private var groupGapThresholdMs = SpeechGroupBuilder.TIME_GAP_THRESHOLD_MS
    private var isPaused = false
    private var autoPausedBySilence = false
    private var silentPlaybackTicks = 0
    private var throttleObserveJob: Job? = null

    private var segmentCommittedText = StringBuilder()
    private var groupHasCommittedText = false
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
        val detectedApp = ForegroundAppDetector.detectCurrentApp(context)
        val curMode = _state.value.mode
        if (curMode == OverlayMode.Hidden) {
            _state.update {
                it.copy(
                    mode = OverlayMode.PromptPill,
                    activeApp = detectedApp,
                    speechGroups = emptyList(),
                    errorMessage = null,
                    statusMessage = null
                )
            }
        } else if (curMode == OverlayMode.PromptPill && detectedApp != itApp()) {
            _state.update { it.copy(activeApp = detectedApp) }
        }
    }

    private fun itApp(): DetectedAppInfo = _state.value.activeApp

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

    fun togglePaused() {
        if (!sessionActive) return
        val nextPaused = !isPaused
        isPaused = nextPaused
        autoPausedBySilence = false
        silentPlaybackTicks = 0
        if (nextPaused) {
            finalizeActiveComposingGroup()
            _state.update { it.copy(isPaused = true, amplitude = 0f, statusMessage = "Paused") }
        } else {
            _state.update { it.copy(isPaused = false, statusMessage = null) }
        }
    }

    fun clearCurrentSessionText() {
        if (!sessionActive) return
        saveCurrentSnapshotToHistory(_state.value)
        segmentCommittedText = StringBuilder()
        groupHasCommittedText = false
        sessionStartedAtMillis = System.currentTimeMillis()
        _state.update {
            it.copy(
                speechGroups = emptyList(),
                elapsedSeconds = 0,
                errorMessage = null
            )
        }
        flashStatus("Cleared for new clip")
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
        // Save any previous session before clearing for the new session
        stopInternalResources(saveToHistory = true)
        dictationCoordinator.releaseForCaptionOverlay()

        scope.launch {
            val prefs = preferences.preferencesFlow.first()
            autoPunctuation = prefs.autoPunctuation
            autoCapitalize = prefs.autoCapitalize
            autoSaveHistory = prefs.autoSaveHistory
            customCorrectionsText = prefs.customCorrectionsText
            decodingBeamWidth = prefs.decodingBeamWidth
            groupGapThresholdMs = (prefs.captionGroupGapSeconds * 1000f).toLong().coerceIn(2_000L, 10_000L)
            audioCapture.preprocessingEnabled = prefs.audioPreprocessingEnabled
            engine.defaultBeamWidth = prefs.decodingBeamWidth
            isPaused = false
            autoPausedBySilence = false
            silentPlaybackTicks = 0

            val (pairA, pairB) = DialectAutoDetector.resolveLanguagePair(
                allPacks = repository.allPacks.value,
                installStates = repository.installStates.value,
                prefs = prefs
            )
            val detectedApp = ForegroundAppDetector.detectCurrentApp(context)
            currentApp = detectedApp

            // Per-app language memory: if user previously picked a dialect for this app, use it immediately
            val savedAppPref = resolveSavedAppDialect(detectedApp.packageName, prefs.perAppLanguageMapJson)
            val resolvedA = savedAppPref ?: pairA
            val resolvedB = when {
                savedAppPref == null -> pairB
                pairA != null && pairA != savedAppPref -> pairA
                pairB != null && pairB != savedAppPref -> pairB
                else -> null
            }

            if (resolvedA == null) {
                projection?.let { runCatching { it.stop() } }
                _state.update {
                    it.copy(
                        mode = OverlayMode.CapturingExpanded,
                        activeApp = detectedApp,
                        speechGroups = emptyList(),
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
            groupHasCommittedText = false
            sessionStartedAtMillis = System.currentTimeMillis()
            sessionActive = true

            val samePack = DialectAutoDetector.isSamePack(resolvedA, resolvedB)
            // Skip the ~2.6s A/B probe when we already remembered a dialect for this app
            val shouldProbeCrossPack = savedAppPref == null && !samePack && resolvedB != null
            val initialSource = if (projection != null && prefs.preferInternalAudio) {
                AudioCaptureSource.INTERNAL
            } else {
                AudioCaptureSource.MIC
            }

            _state.update {
                CaptionOverlayState(
                    mode = OverlayMode.CapturingExpanded,
                    audioSource = initialSource,
                    isDetectingLanguage = shouldProbeCrossPack || (savedAppPref == null && samePack && resolvedB != null),
                    isLoadingModel = true,
                    activeApp = detectedApp,
                    detectedDialect = resolvedA,
                    alternateDialect = resolvedB,
                    speechGroups = emptyList(),
                    statusMessage = "Loading model…",
                    isWatcherRunning = it.isWatcherRunning,
                    isPaused = false
                )
            }

            val loaded = engine.ensureModelLoaded(resolvedA.pack.fileName, evictOthers = !shouldProbeCrossPack)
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
            observeAutoThrottle()

            if (shouldProbeCrossPack) {
                synchronized(probeAudioBuffer) {
                    probeAudioBuffer.clear()
                    probeSampleCount = 0
                    probePreRoll.clear()
                    probePreRollSamples = 0
                    probeHeardSpeech = false
                }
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
                startSessionMonitorTimer()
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
            finalizeActiveComposingGroup()
            segmentCommittedText = StringBuilder()
            groupHasCommittedText = false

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
            val loadResult = engine.ensureModelLoaded(newActive.pack.fileName, evictOthers = true)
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
            // Remember user's chosen dialect for the active foreground app
            if (currentApp.packageName.isNotBlank()) {
                preferences.savePerAppLanguage(currentApp.packageName, newActive.pack.id, newActive.variant.code)
            }
            engine.startSession(
                fileName = newActive.pack.fileName,
                langsCsv = newActive.variant.code,
                startLang = newActive.variant.code,
                beamWidth = decodingBeamWidth,
                preserveAllAudio = false
            )
            _state.update {
                it.copy(
                    isLoadingModel = false,
                    statusMessage = if (currentApp.packageName.isNotBlank()) {
                        "Saved ${newActive.shortCode} for ${currentApp.displayName}"
                    } else null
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
        val shouldSave = saveToHistory && sessionActive
        val snapshot = _state.value

        sessionActive = false
        isProbingCrossPack = false
        synchronized(probeAudioBuffer) {
            probeAudioBuffer.clear()
            probeSampleCount = 0
            probePreRoll.clear()
            probePreRollSamples = 0
            probeHeardSpeech = false
        }
        probeJob?.cancel()
        probeJob = null
        timerJob?.cancel()
        timerJob = null
        noticeJob?.cancel()
        noticeJob = null
        engineEventJob?.cancel()
        engineEventJob = null
        throttleObserveJob?.cancel()
        throttleObserveJob = null
        isPaused = false
        autoPausedBySilence = false
        silentPlaybackTicks = 0

        audioCapture.stop()
        engine.stopSession()

        if (shouldSave) {
            saveCurrentSnapshotToHistory(snapshot)
        }
    }

    private fun saveCurrentSnapshotToHistory(snapshot: CaptionOverlayState) {
        if (!autoSaveHistory) return
        val nonEmptyGroups = snapshot.speechGroups.filter { !it.isEmpty }
        val finalText = SpeechGroupBuilder.flattenGroupsText(nonEmptyGroups)
        val dialect = snapshot.detectedDialect
        if (finalText.isEmpty() || dialect == null) return

        val segmentEntries = nonEmptyGroups.map { g ->
            SpeechSegmentEntry(
                text = g.fullText.trim(),
                startedAtMillis = g.startedAtMillis,
                langCode = g.langCode,
                isRtl = g.isRtl
            )
        }

        historyStore.saveEntry(
            CaptionTranscriptEntry(
                text = finalText,
                detectedLangCode = dialect.variant.code,
                detectedLangLabel = dialect.variant.label,
                isRtl = dialect.variant.isRtl,
                source = snapshot.audioSource,
                sourceAppPackage = snapshot.activeApp.packageName,
                sourceAppLabel = snapshot.activeApp.displayName,
                segments = segmentEntries,
                startedAtMillis = sessionStartedAtMillis,
                durationSeconds = snapshot.elapsedSeconds
            )
        )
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
                    errorMessage = null
                )
            }
            flashStatus(reason)
        } else {
            _state.update { it.copy(errorMessage = "Audio capture unavailable: $reason") }
        }
    }

    private fun flashStatus(message: String) {
        noticeJob?.cancel()
        _state.update { it.copy(statusMessage = message) }
        noticeJob = scope.launch {
            delay(2_600L)
            _state.update { cur ->
                if (cur.statusMessage == message) cur.copy(statusMessage = null) else cur
            }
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
        engine.startSession(
            fileName = primary.pack.fileName,
            langsCsv = langsCsv,
            startLang = startLang,
            beamWidth = decodingBeamWidth,
            preserveAllAudio = false
        )
    }

    private fun handlePcmChunk(samples: ShortArray, count: Int, amplitude: Float) {
        if (isPaused) {
            _state.update { it.copy(amplitude = 0f) }
            return
        }
        _state.update { it.copy(amplitude = amplitude) }

        if (isProbingCrossPack) {
            synchronized(probeAudioBuffer) {
                val copy = samples.copyOf(count)
                if (!probeHeardSpeech) {
                    if (amplitude >= PROBE_SPEECH_RMS_THRESHOLD) {
                        probeHeardSpeech = true
                        while (probePreRoll.isNotEmpty()) {
                            val pre = probePreRoll.removeFirst()
                            probeAudioBuffer.addLast(pre)
                            probeSampleCount += pre.size
                        }
                        probePreRollSamples = 0
                    } else {
                        probePreRoll.addLast(copy)
                        probePreRollSamples += copy.size
                        while (probePreRollSamples > PROBE_PREROLL_SAMPLES && probePreRoll.isNotEmpty()) {
                            val dropped = probePreRoll.removeFirst()
                            probePreRollSamples -= dropped.size
                        }
                        return
                    }
                }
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

        val bLoaded = engine.ensureModelLoaded(b.pack.fileName, evictOthers = false)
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
        groupHasCommittedText = false

        _state.update {
            it.copy(
                detectedDialect = winner,
                alternateDialect = runnerUp,
                isDetectingLanguage = false,
                statusMessage = null
            )
        }

        engine.ensureModelLoaded(winner.pack.fileName, evictOthers = true)
        engine.evictOtherModels(winner.pack.fileName)
        engine.startSession(
            fileName = winner.pack.fileName,
            langsCsv = winner.variant.code,
            startLang = winner.variant.code,
            beamWidth = decodingBeamWidth,
            preserveAllAudio = false
        )
        val bufferedReplay: List<ShortArray>
        synchronized(probeAudioBuffer) {
            bufferedReplay = probeAudioBuffer.toList()
            probeAudioBuffer.clear()
            probeSampleCount = 0
            probePreRoll.clear()
            probePreRollSamples = 0
            probeHeardSpeech = false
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
        engine.startSession(
            fileName = dialect.pack.fileName,
            langsCsv = dialect.variant.code,
            startLang = dialect.variant.code,
            beamWidth = decodingBeamWidth,
            preserveAllAudio = false
        )
        for (chunk in chunks) {
            engine.pushPcm16(chunk, chunk.size)
        }
        engine.stopSession()
        withTimeoutOrNull(3_000L) {
            engine.events.first { it is TinyAsrEngineEvent.SessionStopped }
        }
        return probeTranscriptBuffer.toString().trim()
    }

    private fun ensureActiveGroup(nowMillis: Long): SpeechGroup {
        val dialect = activeDialect
        val langCode = dialect?.variant?.code ?: "en"
        val isRtl = dialect?.variant?.isRtl == true
        val curGroups = _state.value.speechGroups
        val last = curGroups.lastOrNull()

        return if (
            SpeechGroupBuilder.shouldStartNewGroup(
                current = last,
                nowMillis = nowMillis,
                appPackage = currentApp.packageName,
                langCode = langCode,
                gapThresholdMs = groupGapThresholdMs
            )
        ) {
            segmentCommittedText = StringBuilder()
            groupHasCommittedText = false
            SpeechGroup(
                appPackage = currentApp.packageName,
                appLabel = currentApp.displayName,
                langCode = langCode,
                isRtl = isRtl,
                startedAtMillis = nowMillis,
                lastUpdatedMillis = nowMillis
            )
        } else {
            last!!
        }
    }

    private fun updateLatestGroup(newGroup: SpeechGroup, replaceLast: Boolean) {
        _state.update { cur ->
            val updated = if (replaceLast && cur.speechGroups.isNotEmpty()) {
                cur.speechGroups.dropLast(1) + newGroup
            } else {
                (cur.speechGroups + newGroup).takeLast(MAX_VISIBLE_GROUPS)
            }
            cur.copy(speechGroups = updated, isDetectingLanguage = false)
        }
    }

    private fun finalizeActiveComposingGroup() {
        val cur = _state.value.speechGroups
        val last = cur.lastOrNull() ?: return
        if (last.composingText.isEmpty()) return
        val finalized = last.copy(
            committedText = last.committedText + last.composingText,
            composingText = ""
        )
        _state.update { it.copy(speechGroups = cur.dropLast(1) + finalized) }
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

                val now = System.currentTimeMillis()
                when (event) {
                    is TinyAsrEngineEvent.LanguageDetected -> {
                        val match = listOfNotNull(slotA, slotB).firstOrNull {
                            it.variant.code.equals(event.lang, ignoreCase = true) ||
                                it.variant.code.substringBefore('-').equals(
                                    event.lang.substringBefore('-'),
                                    ignoreCase = true
                                )
                        }
                        if (match != null && match != activeDialect) {
                            finalizeActiveComposingGroup()
                            activeDialect = match
                            segmentCommittedText = StringBuilder()
                            groupHasCommittedText = false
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
                        val curLast = _state.value.speechGroups.lastOrNull()
                        val target = ensureActiveGroup(now)
                        val isReplacing = curLast != null && curLast.id == target.id
                        val combined = TranscriptDeduplicator.applyCustomCorrections(
                            TranscriptDeduplicator.formatWords(
                                words = event.openWords + event.tailWords,
                                needsLeadingSpace = if (isReplacing) groupHasCommittedText else false,
                                autoPunctuation = autoPunctuation,
                                autoCapitalize = autoCapitalize
                            ),
                            customCorrectionsText
                        )
                        if (isReplacing && curLast.composingText == combined) {
                            return@collect
                        }
                        updateLatestGroup(
                            newGroup = target.copy(
                                composingText = combined,
                                lastUpdatedMillis = now
                            ),
                            replaceLast = isReplacing
                        )
                    }

                    is TinyAsrEngineEvent.Commit -> {
                        val curLast = _state.value.speechGroups.lastOrNull()
                        val target = ensureActiveGroup(now)
                        val isReplacing = curLast != null && curLast.id == target.id
                        val raw = TranscriptDeduplicator.applyCustomCorrections(
                            TranscriptDeduplicator.formatWords(
                                words = event.words,
                                needsLeadingSpace = if (isReplacing) groupHasCommittedText else false,
                                autoPunctuation = autoPunctuation,
                                autoCapitalize = autoCapitalize
                            ),
                            customCorrectionsText
                        )
                        val text = TranscriptDeduplicator.filterDuplicateCommit(
                            alreadyCommitted = segmentCommittedText.toString(),
                            incoming = raw
                        )
                        if (text.isNotEmpty()) {
                            segmentCommittedText.append(text)
                            groupHasCommittedText = true
                            updateLatestGroup(
                                newGroup = target.copy(
                                    committedText = target.committedText + text,
                                    composingText = "",
                                    lastUpdatedMillis = now
                                ),
                                replaceLast = isReplacing
                            )
                        } else if (isReplacing) {
                            updateLatestGroup(
                                newGroup = target.copy(composingText = "", lastUpdatedMillis = now),
                                replaceLast = true
                            )
                        }
                    }

                    is TinyAsrEngineEvent.Replace -> {
                        val curLast = _state.value.speechGroups.lastOrNull()
                        val target = ensureActiveGroup(now)
                        val isReplacing = curLast != null && curLast.id == target.id
                        val hadPriorBeforeSegment = isReplacing && groupHasCommittedText && segmentCommittedText.isEmpty()
                        val fullSegmentText = TranscriptDeduplicator.applyCustomCorrections(
                            TranscriptDeduplicator.formatWords(
                                words = event.words,
                                needsLeadingSpace = hadPriorBeforeSegment,
                                autoPunctuation = autoPunctuation,
                                autoCapitalize = autoCapitalize
                            ),
                            customCorrectionsText
                        )
                        val prevText = segmentCommittedText.toString()
                        if (fullSegmentText != prevText) {
                            val existing = if (isReplacing) target.committedText else ""
                            val keepCount = (existing.length - prevText.length).coerceAtLeast(0)
                            val updated = existing.take(keepCount) + fullSegmentText
                            segmentCommittedText = StringBuilder(fullSegmentText)
                            if (fullSegmentText.isNotEmpty()) groupHasCommittedText = true
                            updateLatestGroup(
                                newGroup = target.copy(
                                    committedText = updated,
                                    composingText = "",
                                    lastUpdatedMillis = now
                                ),
                                replaceLast = isReplacing
                            )
                        } else if (isReplacing) {
                            updateLatestGroup(
                                newGroup = target.copy(composingText = "", lastUpdatedMillis = now),
                                replaceLast = true
                            )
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

    private fun observeAutoThrottle() {
        throttleObserveJob?.cancel()
        throttleObserveJob = scope.launch {
            engine.isAutoThrottled.collect { throttled ->
                _state.update { it.copy(isAutoThrottled = throttled) }
            }
        }
    }

    private fun resolveSavedAppDialect(packageName: String, mapJson: String): ResolvedDialect? {
        if (packageName.isBlank()) return null
        val saved = PerAppLanguageCodec.deserialize(mapJson)[packageName] ?: return null
        val (modelId, langCode) = saved
        val pack = repository.allPacks.value.firstOrNull {
            it.id == modelId && repository.installStates.value[it.id] is ModelInstallState.Downloaded
        } ?: return null
        val variant = pack.variants.firstOrNull { it.code.equals(langCode, ignoreCase = true) } ?: return null
        return ResolvedDialect(pack, variant)
    }

    private fun startSessionMonitorTimer() {
        timerJob?.cancel()
        timerJob = scope.launch {
            while (sessionActive) {
                delay(1_000L)
                if (!sessionActive) break

                // Auto-pause/resume internal audio capture when media stops/resumes playback
                if (_state.value.audioSource == AudioCaptureSource.INTERNAL) {
                    val playing = externalPlaybackCheck()
                    if (!playing && !isPaused) {
                        silentPlaybackTicks++
                        if (silentPlaybackTicks >= AUTO_PAUSE_SILENCE_SECONDS) {
                            isPaused = true
                            autoPausedBySilence = true
                            finalizeActiveComposingGroup()
                            _state.update { it.copy(isPaused = true, amplitude = 0f, statusMessage = "Auto-paused • Media stopped") }
                        }
                    } else if (playing) {
                        silentPlaybackTicks = 0
                        if (autoPausedBySilence && isPaused) {
                            isPaused = false
                            autoPausedBySilence = false
                            _state.update { it.copy(isPaused = false, statusMessage = null) }
                        }
                    }
                }

                val detected = ForegroundAppDetector.detectCurrentApp(context)
                if (SpeechGroupBuilder.shouldClearForAppSwitch(currentApp.packageName, detected.packageName)) {
                    // Save previous app's transcript & auto-clear the popup for the newly opened app
                    saveCurrentSnapshotToHistory(_state.value)
                    currentApp = detected
                    segmentCommittedText = StringBuilder()
                    groupHasCommittedText = false
                    sessionStartedAtMillis = System.currentTimeMillis()
                    _state.update {
                        it.copy(
                            activeApp = detected,
                            speechGroups = emptyList(),
                            elapsedSeconds = 0
                        )
                    }
                    flashStatus("Switched to ${detected.displayName} • Cleared")
                } else {
                    if (currentApp.packageName.isBlank() && detected.packageName.isNotBlank()) {
                        currentApp = detected
                        _state.update { it.copy(activeApp = detected) }
                    }
                    if (!isPaused) {
                        _state.update { it.copy(elapsedSeconds = it.elapsedSeconds + 1) }
                    }
                }
            }
        }
    }

    companion object {
        private const val CROSS_PACK_PROBE_SAMPLES = 16_000 * 2 + 9_600 // ~2.6s @ 16kHz
        private const val PROBE_PREROLL_SAMPLES = 8_000 // ~0.5s pre-roll so first syllable isn't clipped
        private const val PROBE_SPEECH_RMS_THRESHOLD = 0.04f
        private const val AUTO_PAUSE_SILENCE_SECONDS = 3
        private const val MAX_VISIBLE_GROUPS = 24
    }
}
