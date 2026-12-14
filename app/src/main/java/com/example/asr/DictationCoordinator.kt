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
    data class ClearComposing(val dummy: Boolean = true) : TranscriptAction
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
    private var hasCommittedInUtterance = false
    private var autoPunctuation = true
    private var autoCapitalize = true

    init {
        scope.launch {
            combine(
                repository.allPacks,
                repository.installStates,
                preferences.preferencesFlow
            ) { packs, states, prefs ->
                autoPunctuation = prefs.autoPunctuation
                autoCapitalize = prefs.autoCapitalize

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
                        val combined = formatWords(
                            words = event.openWords + event.tailWords,
                            needsLeadingSpace = hasCommittedInUtterance
                        )
                        val cur = _status.value
                        if (cur is DictationStatus.Listening) {
                            _status.value = cur.copy(partialText = combined)
                        }
                        _actions.tryEmit(TranscriptAction.SetComposing(combined))
                    }
                    is TinyAsrEngineEvent.Commit -> {
                        val text = formatWords(
                            words = event.words,
                            needsLeadingSpace = hasCommittedInUtterance
                        )
                        if (text.isNotEmpty()) {
                            hasCommittedInUtterance = true
                            undoStack.addLast(text.length)
                            _canUndo.value = undoStack.isNotEmpty()
                            _actions.tryEmit(TranscriptAction.CommitText(text))
                            val cur = _status.value
                            if (cur is DictationStatus.Listening) {
                                _status.value = cur.copy(partialText = "")
                            }
                        }
                    }
                    is TinyAsrEngineEvent.Replace -> {
                        val text = formatWords(
                            words = event.words,
                            needsLeadingSpace = false
                        )
                        if (text.isNotEmpty()) {
                            _actions.tryEmit(TranscriptAction.SetComposing(text))
                        }
                    }
                    is TinyAsrEngineEvent.SessionStopped -> {
                        _actions.tryEmit(TranscriptAction.ClearComposing())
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
        hasCommittedInUtterance = false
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

            engine.startSession(pack.fileName, langsList, variant.code)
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
        _canUndo.value = false
    }

    fun cycleDownloadedLanguage() {
        scope.launch {
            val downloaded = repository.getDownloadedPacks()
            if (downloaded.isEmpty()) return@launch
            val flatChoices = downloaded.flatMap { pack ->
                pack.variants.map { variant -> pack to variant }
            }
            val currentPackId = _activePack.value?.id
            val currentCode = _activeVariant.value?.code
            val idx = flatChoices.indexOfFirst { (p, v) -> p.id == currentPackId && v.code == currentCode }
            val next = flatChoices[(idx + 1) % flatChoices.size]
            preferences.setActiveLanguage(next.first.id, next.second.code)
        }
    }

    private fun formatWords(words: List<TinyAsrWord>, needsLeadingSpace: Boolean): String {
        if (words.isEmpty()) return ""
        val sb = StringBuilder()
        var first = true
        for (w in words) {
            var token = w.text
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
                out = out.substring(0, trimmedIdx) + out[trimmedIdx].lowercaseChar() + out.substring(trimmedIdx + 1)
            }
        }
        return out
    }
}
