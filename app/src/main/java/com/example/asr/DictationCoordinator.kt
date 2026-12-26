package com.example.asr

import com.example.data.LanguageVariant
import com.example.data.ModelCatalogRepository
import com.example.data.ModelInstallState
import com.example.data.SettingsPreferences
import com.example.data.TinyAsrModelPack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

sealed interface DictationStatus {
    data object Idle : DictationStatus
    data class LoadingModel(val label: String) : DictationStatus
    data class Listening(val amplitude: Float, val partialText: String) : DictationStatus
    data class Error(val message: String) : DictationStatus
}

sealed interface TranscriptAction {
    data class SetComposing(val text: String) : TranscriptAction
    data class CommitText(val text: String) : TranscriptAction
    data class ReplaceCommittedSegment(
        val previousLength: Int,
        val newText: String,
        val previousText: String = ""
    ) : TranscriptAction
    data class ClearComposing(val dummy: Boolean = true) : TranscriptAction
}

/**
 * Pure helper for formatting TinyASR word tokens and deduplicating segment commits/replacements.
 */
internal object TranscriptDeduplicator {
    fun formatWords(
        words: List<TinyAsrWord>,
        needsLeadingSpace: Boolean,
        autoPunctuation: Boolean,
        autoCapitalize: Boolean
    ): String {
        if (words.isEmpty()) return ""
        val sb = StringBuilder()
        var first = true
        for (w in words) {
            val token = w.text
            if (token.isEmpty()) continue
            if (!autoPunctuation && token.all { it in ".,!?;:،؛。？！" }) {
                continue
            }
            if (token == "\n" || token == "\n\n") {
                sb.append(token)
                first = true
                continue
            }
            val shouldSpace = if (first) {
                needsLeadingSpace && !w.join
            } else {
                !w.join
            }
            if (shouldSpace) sb.append(' ')
            sb.append(token)
            first = false
        }
        var out = sb.toString()
        if (!autoCapitalize && out.isNotEmpty()) {
            val trimmedIdx = out.indexOfFirst { !it.isWhitespace() }
            if (trimmedIdx >= 0 && out[trimmedIdx].isUpperCase()) {
                out = out.substring(0, trimmedIdx) +
                    out[trimmedIdx].lowercaseChar() +
                    out.substring(trimmedIdx + 1)
            }
        }
        return out
    }

    /**
     * Given the text already committed in the current WASM segment and a newly arrived
     * Commit delta, avoids re-emitting duplicate trailing sentences if TinyASR re-emits
     * the tail of the previous phrase.
     */
    fun filterDuplicateCommit(alreadyCommitted: String, incoming: String): String {
        if (incoming.isEmpty()) return ""
        val normCommitted = alreadyCommitted.trim()
        val normIncoming = incoming.trim()
        if (normCommitted.isNotEmpty() && normCommitted.endsWith(normIncoming)) {
            return ""
        }
        return incoming
    }

    fun needsLeadingSpaceAfter(textBeforeCursor: CharSequence?): Boolean {
        if (textBeforeCursor.isNullOrEmpty()) return false
        val last = textBeforeCursor.last()
        return !last.isWhitespace() && last !in "([{\"'«„“‘/"
    }

    fun canSafelyReplace(actualBeforeCursor: String?, expectedPreviousText: String): Boolean {
        if (expectedPreviousText.isEmpty()) return true
        return actualBeforeCursor == expectedPreviousText
    }

    @Volatile
    private var cachedRulesSource: String = ""

    @Volatile
    private var cachedCompiledRules: List<Pair<Regex, String>> = emptyList()

    /**
     * Applies user-defined dictionary replacements formatted one per line as
     * `wrong = right` or `wrong -> right`, preserving surrounding punctuation
     * and supporting Unicode scripts (Arabic, Cyrillic, Latin, etc.).
     * Compiled regex rules are cached per `rulesText` to keep long live sessions fast.
     */
    fun applyCustomCorrections(text: String, rulesText: String): String {
        if (text.isEmpty() || rulesText.isBlank()) return text
        val rules = if (rulesText == cachedRulesSource) {
            cachedCompiledRules
        } else {
            val compiled = rulesText
                .lineSequence()
                .map { it.trim() }
                .filter { it.isNotEmpty() && !it.startsWith("#") }
                .mapNotNull { line ->
                    val sepIdx = when {
                        line.contains('=') -> line.indexOf('=') to 1
                        line.contains("->") -> line.indexOf("->") to 2
                        else -> null
                    } ?: return@mapNotNull null
                    val wrong = line.substring(0, sepIdx.first).trim()
                    val right = line.substring(sepIdx.first + sepIdx.second).trim()
                    if (wrong.isEmpty()) null else wrong to right
                }
                .sortedByDescending { it.first.length }
                .map { (wrong, right) ->
                    val pattern = "(?<![\\p{L}\\p{N}_])${Regex.escape(wrong)}(?![\\p{L}\\p{N}_])"
                    Regex(pattern, RegexOption.IGNORE_CASE) to right
                }
                .toList()
            cachedCompiledRules = compiled
            cachedRulesSource = rulesText
            compiled
        }

        if (rules.isEmpty()) return text
        var result = text
        for ((regex, right) in rules) {
            result = regex.replace(result) { right }
        }
        return result
    }
}

class DictationCoordinator(
    private val engine: TinyAsrWasmEngine,
    private val audioCapture: AudioCaptureController,
    private val repository: ModelCatalogRepository,
    private val preferences: SettingsPreferences
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _status = MutableStateFlow<DictationStatus>(DictationStatus.Idle)
    val status: StateFlow<DictationStatus> = _status.asStateFlow()

    private val _actions = MutableSharedFlow<TranscriptAction>(extraBufferCapacity = 64)
    val actions: SharedFlow<TranscriptAction> = _actions.asSharedFlow()

    private val _activePack = MutableStateFlow<TinyAsrModelPack?>(null)
    val activePack: StateFlow<TinyAsrModelPack?> = _activePack.asStateFlow()

    private val _activeVariant = MutableStateFlow<LanguageVariant?>(null)
    val activeVariant: StateFlow<LanguageVariant?> = _activeVariant.asStateFlow()

    private val _canUndo = MutableStateFlow(false)
    val canUndo: StateFlow<Boolean> = _canUndo.asStateFlow()

    private val undoStack = ArrayDeque<Int>()
    private var currentOwnerId: String? = null
    private var autoPunctuation = true
    private var autoCapitalize = true
    private var customCorrectionsText = ""
    private var decodingBeamWidth = 2

    // Tracks committed text in the active WASM segment so Replace never duplicates sentences
    private var segmentCommittedText = StringBuilder()
    private var hasAnyCommittedText = false
    private var needsLeadingSpaceProvider: (() -> Boolean)? = null

    fun setLeadingSpaceProvider(provider: (() -> Boolean)?) {
        needsLeadingSpaceProvider = provider
    }

    init {
        scope.launch {
            combine(
                repository.allPacks,
                repository.installStates,
                preferences.preferencesFlow
            ) { packs, states, prefs ->
                autoPunctuation = prefs.autoPunctuation
                autoCapitalize = prefs.autoCapitalize
                customCorrectionsText = prefs.customCorrectionsText
                decodingBeamWidth = prefs.decodingBeamWidth
                audioCapture.preprocessingEnabled = prefs.audioPreprocessingEnabled
                engine.defaultBeamWidth = prefs.decodingBeamWidth

                val chosen = packs.firstOrNull { it.id == prefs.activeModelId }
                    ?.takeIf { states[it.id] is ModelInstallState.Downloaded }
                    ?: packs.firstOrNull { states[it.id] is ModelInstallState.Downloaded }

                val variant = chosen?.variants?.firstOrNull { it.code == prefs.activeLangCode }
                    ?: chosen?.defaultVariant
                chosen to variant
            }.collect { (pack, variant) ->
                _activePack.value = pack
                _activeVariant.value = variant
                if (pack != null) {
                    engine.warmUp()
                }
            }
        }

        scope.launch {
            audioCapture.amplitude.collect { amp ->
                val cur = _status.value
                if (cur is DictationStatus.Listening) {
                    _status.value = cur.copy(amplitude = amp)
                }
            }
        }

        scope.launch {
            engine.events.collect { event ->
                when (event) {
                    is TinyAsrEngineEvent.Partial -> {
                        val combined = TranscriptDeduplicator.applyCustomCorrections(
                            TranscriptDeduplicator.formatWords(
                                words = event.openWords + event.tailWords,
                                needsLeadingSpace = hasAnyCommittedText,
                                autoPunctuation = autoPunctuation,
                                autoCapitalize = autoCapitalize
                            ),
                            customCorrectionsText
                        )
                        val cur = _status.value
                        if (cur is DictationStatus.Listening) {
                            _status.value = cur.copy(partialText = combined)
                        }
                        _actions.tryEmit(TranscriptAction.SetComposing(combined))
                    }

                    is TinyAsrEngineEvent.Commit -> {
                        val rawText = TranscriptDeduplicator.applyCustomCorrections(
                            TranscriptDeduplicator.formatWords(
                                words = event.words,
                                needsLeadingSpace = hasAnyCommittedText,
                                autoPunctuation = autoPunctuation,
                                autoCapitalize = autoCapitalize
                            ),
                            customCorrectionsText
                        )
                        val text = TranscriptDeduplicator.filterDuplicateCommit(
                            alreadyCommitted = segmentCommittedText.toString(),
                            incoming = rawText
                        )
                        if (text.isNotEmpty()) {
                            segmentCommittedText.append(text)
                            hasAnyCommittedText = true
                            undoStack.addLast(text.length)
                            _canUndo.value = undoStack.isNotEmpty()
                            _actions.tryEmit(TranscriptAction.CommitText(text))
                        } else {
                            // Clear any leftover composing span even if commit delta was empty
                            _actions.tryEmit(TranscriptAction.SetComposing(""))
                        }
                        val cur = _status.value
                        if (cur is DictationStatus.Listening) {
                            _status.value = cur.copy(partialText = "")
                        }
                    }

                    is TinyAsrEngineEvent.Replace -> {
                        // Replace carries the full-context re-decode of the current WASM segment
                        val hadPriorBeforeSegment = hasAnyCommittedText && segmentCommittedText.isEmpty()
                        val fullSegmentText = TranscriptDeduplicator.applyCustomCorrections(
                            TranscriptDeduplicator.formatWords(
                                words = event.words,
                                needsLeadingSpace = hadPriorBeforeSegment,
                                autoPunctuation = autoPunctuation,
                                autoCapitalize = autoCapitalize
                            ),
                            customCorrectionsText
                        )
                        val previousText = segmentCommittedText.toString()
                        if (fullSegmentText != previousText) {
                            val prevLen = previousText.length
                            if (prevLen > 0 && undoStack.isNotEmpty()) {
                                // Collapse segment undo entries into the new replacement length
                                var remaining = prevLen
                                while (remaining > 0 && undoStack.isNotEmpty()) {
                                    remaining -= undoStack.removeLast()
                                }
                            }
                            segmentCommittedText = StringBuilder(fullSegmentText)
                            if (fullSegmentText.isNotEmpty()) {
                                hasAnyCommittedText = true
                                undoStack.addLast(fullSegmentText.length)
                            }
                            _canUndo.value = undoStack.isNotEmpty()
                            _actions.tryEmit(
                                TranscriptAction.ReplaceCommittedSegment(
                                    previousLength = prevLen,
                                    newText = fullSegmentText,
                                    previousText = previousText
                                )
                            )
                        } else {
                            _actions.tryEmit(TranscriptAction.SetComposing(""))
                        }
                        val cur = _status.value
                        if (cur is DictationStatus.Listening) {
                            _status.value = cur.copy(partialText = "")
                        }
                    }

                    is TinyAsrEngineEvent.SegmentRollover -> {
                        // A new bounded WASM segment started after a natural pause; reset per-segment tracking
                        segmentCommittedText = StringBuilder()
                    }

                    is TinyAsrEngineEvent.SessionStopped -> {
                        _actions.tryEmit(TranscriptAction.ClearComposing())
                        segmentCommittedText = StringBuilder()
                        if (_status.value !is DictationStatus.Error) {
                            _status.value = DictationStatus.Idle
                        }
                    }

                    is TinyAsrEngineEvent.Error -> {
                        audioCapture.stop()
                        _status.value = DictationStatus.Error(event.message)
                    }

                    else -> Unit
                }
            }
        }
    }

    fun hasMicPermission(): Boolean = audioCapture.hasRecordPermission()

    fun toggleDictation(ownerId: String) {
        if (_status.value is DictationStatus.Listening || _status.value is DictationStatus.LoadingModel) {
            stopDictation()
        } else {
            startDictation(ownerId)
        }
    }

    fun startDictation(ownerId: String) {
        if (!audioCapture.hasRecordPermission()) {
            _status.value = DictationStatus.Error("Microphone permission required. Grant access in VoxPad.")
            return
        }
        val pack = _activePack.value
        val variant = _activeVariant.value
        if (pack == null || variant == null) {
            _status.value = DictationStatus.Error("No TinyASR language pack downloaded yet.")
            return
        }
        if (repository.installStates.value[pack.id] !is ModelInstallState.Downloaded) {
            _status.value = DictationStatus.Error("Download ${pack.displayName} first.")
            return
        }

        currentOwnerId = ownerId
        segmentCommittedText = StringBuilder()
        hasAnyCommittedText = needsLeadingSpaceProvider?.invoke() ?: false
        _status.value = DictationStatus.LoadingModel(variant.label)

        scope.launch {
            val loadResult = engine.ensureModelLoaded(pack.fileName)
            if (loadResult.isFailure) {
                val msg = loadResult.exceptionOrNull()?.message ?: "Failed to load ${pack.fileName}"
                _status.value = DictationStatus.Error(msg)
                return@launch
            }
            if (currentOwnerId != ownerId) return@launch

            val langsList = buildList {
                add(variant.code)
                if (pack.variants.any { it.code == "en" } && variant.code != "en") {
                    add("en")
                }
            }.joinToString(",")

            engine.startSession(
                fileName = pack.fileName,
                langsCsv = langsList,
                startLang = variant.code,
                beamWidth = decodingBeamWidth,
                preserveAllAudio = false
            )
            _status.value = DictationStatus.Listening(amplitude = 0f, partialText = "")
            audioCapture.start(
                onAudioChunk = { samples, count ->
                    engine.pushPcm16(samples, count)
                },
                onError = { err ->
                    _status.value = DictationStatus.Error(err)
                }
            )
        }
    }

    fun stopDictation(ownerId: String? = null) {
        if (ownerId != null && currentOwnerId != ownerId) return
        audioCapture.stop()
        engine.stopSession()
        if (_status.value is DictationStatus.LoadingModel) {
            _status.value = DictationStatus.Idle
        }
    }

    val isActivelyDictating: Boolean
        get() = _status.value is DictationStatus.Listening || _status.value is DictationStatus.LoadingModel

    fun releaseForCaptionOverlay() {
        if (isActivelyDictating) {
            stopDictation()
        }
        currentOwnerId = null
    }

    fun clearError() {
        if (_status.value is DictationStatus.Error) {
            _status.value = DictationStatus.Idle
        }
    }

    fun popUndoLength(): Int? {
        val len = if (undoStack.isNotEmpty()) undoStack.removeLast() else null
        _canUndo.value = undoStack.isNotEmpty()
        return len
    }

    fun clearUndoHistory() {
        undoStack.clear()
        segmentCommittedText = StringBuilder()
        hasAnyCommittedText = false
        _canUndo.value = false
    }

    /**
     * Switches cleanly between the two configured dialect slots (Slot A <-> Slot B)
     * when both are downloaded, or cycles through downloaded variants if fewer than two are configured.
     */
    fun switchBetweenConfiguredDialects() {
        scope.launch {
            val prefs = preferences.preferencesFlow.first()
            val downloadedPacks = repository.getDownloadedPacks()
            if (downloadedPacks.isEmpty()) return@launch

            val downloadedSet = downloadedPacks.flatMap { pack ->
                pack.variants.map { variant -> pack.id to variant.code }
            }

            val slotA = prefs.switchSlotAModelId to prefs.switchSlotALangCode
            val slotB = prefs.switchSlotBModelId to prefs.switchSlotBLangCode
            val hasA = downloadedSet.contains(slotA)
            val hasB = downloadedSet.contains(slotB)

            val target = when {
                hasA && hasB && slotA != slotB -> {
                    val isCurrentlyA =
                        prefs.activeModelId == slotA.first && prefs.activeLangCode == slotA.second
                    if (isCurrentlyA) slotB else slotA
                }
                else -> {
                    val idx = downloadedSet.indexOfFirst {
                        it.first == prefs.activeModelId && it.second == prefs.activeLangCode
                    }
                    downloadedSet[(idx + 1) % downloadedSet.size]
                }
            }
            preferences.setActiveLanguage(target.first, target.second)
        }
    }
}
