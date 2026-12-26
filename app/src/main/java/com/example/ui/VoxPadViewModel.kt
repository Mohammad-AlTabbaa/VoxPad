package com.example.ui

import android.Manifest
import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.VoxPadApp
import com.example.asr.DictationStatus
import com.example.asr.TranscriptAction
import com.example.captions.CaptionOverlayService
import com.example.captions.CaptionOverlayState
import com.example.captions.ForegroundAppDetector
import com.example.captions.MediaProjectionConsentActivity
import com.example.data.CaptionTranscriptEntry
import com.example.data.LanguageVariant
import com.example.data.ModelInstallState
import com.example.data.TinyAsrModelPack
import com.example.data.UserPreferences
import com.example.ime.VoiceInputMethodService
import com.example.recorder.AudioRecordingEntry
import com.example.recorder.PlaybackUiState
import com.example.recorder.RecorderSessionState
import com.example.recorder.RecordingSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class SystemSetupStatus(
    val hasMicPermission: Boolean = false,
    val isImeEnabled: Boolean = false,
    val isImeSelected: Boolean = false,
    val hasOverlayPermission: Boolean = false,
    val hasNotificationPermission: Boolean = true,
    val hasUsageAccess: Boolean = false
)

data class SandboxTranscriptState(
    val committed: String = "",
    val composing: String = ""
) {
    val fullText: String
        get() = if (composing.isEmpty()) committed else committed + composing
}

class VoxPadViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as VoxPadApp
    private val repository = app.repository
    private val preferences = app.preferences
    private val coordinator = app.dictationCoordinator
    private val historyStore = app.historyStore
    private val captionController = app.captionController
    private val recordingsStore = app.recordingsStore
    private val recordingController = app.recordingController

    val userPreferences: StateFlow<UserPreferences> = preferences.preferencesFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, UserPreferences())

    val allPacks: StateFlow<List<TinyAsrModelPack>> = repository.allPacks
    val installStates: StateFlow<Map<String, ModelInstallState>> = repository.installStates
    val dictationStatus: StateFlow<DictationStatus> = coordinator.status
    val activePack: StateFlow<TinyAsrModelPack?> = coordinator.activePack
    val activeVariant: StateFlow<LanguageVariant?> = coordinator.activeVariant
    val engineReady: StateFlow<Boolean> = app.wasmEngine.engineReady
    val historyEntries: StateFlow<List<CaptionTranscriptEntry>> = historyStore.entries
    val captionState: StateFlow<CaptionOverlayState> = captionController.state
    val recordings: StateFlow<List<AudioRecordingEntry>> = recordingsStore.entries
    val recorderState: StateFlow<RecorderSessionState> = recordingController.state
    val playbackState: StateFlow<PlaybackUiState> = recordingController.playbackState

    private val _systemStatus = MutableStateFlow(SystemSetupStatus())
    val systemStatus: StateFlow<SystemSetupStatus> = _systemStatus.asStateFlow()

    private val _sandbox = MutableStateFlow(SandboxTranscriptState())
    val sandbox: StateFlow<SandboxTranscriptState> = _sandbox.asStateFlow()

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    private var isSandboxOwnerActive = false

    init {
        refreshSystemStatus()
        viewModelScope.launch {
            coordinator.actions.collect { action ->
                if (!isSandboxOwnerActive) return@collect
                when (action) {
                    is TranscriptAction.SetComposing -> {
                        _sandbox.value = _sandbox.value.copy(composing = action.text)
                    }
                    is TranscriptAction.CommitText -> {
                        _sandbox.value = SandboxTranscriptState(
                            committed = _sandbox.value.committed + action.text,
                            composing = ""
                        )
                    }
                    is TranscriptAction.ReplaceCommittedSegment -> {
                        val existing = _sandbox.value.committed
                        val keepCount = (existing.length - action.previousLength).coerceAtLeast(0)
                        val updated = existing.take(keepCount) + action.newText
                        _sandbox.value = SandboxTranscriptState(
                            committed = updated,
                            composing = ""
                        )
                    }
                    is TranscriptAction.ClearComposing -> {
                        val cur = _sandbox.value
                        if (cur.composing.isNotEmpty()) {
                            _sandbox.value = SandboxTranscriptState(
                                committed = cur.committed + cur.composing,
                                composing = ""
                            )
                        }
                    }
                }
            }
        }
    }

    fun refreshSystemStatus() {
        val imm = app.getSystemService(InputMethodManager::class.java)
        val expectedComponent = ComponentName(app, VoiceInputMethodService::class.java)
        val enabledIds = imm?.enabledInputMethodList?.map { it.component }.orEmpty()
        val isEnabled = enabledIds.any { it == expectedComponent }
        val defaultIme = Settings.Secure.getString(app.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
        val isSelected = defaultIme == expectedComponent.flattenToShortString() ||
            defaultIme == expectedComponent.flattenToString()

        val hasOverlay = CaptionOverlayService.canDrawOverlays(app)
        val hasNotif = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                app,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }

        val hasUsageAccess = ForegroundAppDetector.hasUsageAccess(app)

        _systemStatus.value = SystemSetupStatus(
            hasMicPermission = coordinator.hasMicPermission(),
            isImeEnabled = isEnabled,
            isImeSelected = isSelected,
            hasOverlayPermission = hasOverlay,
            hasNotificationPermission = hasNotif,
            hasUsageAccess = hasUsageAccess
        )
    }

    fun toggleSandboxDictation() {
        isSandboxOwnerActive = true
        coordinator.toggleDictation(OWNER_SANDBOX)
    }

    fun stopSandboxDictation() {
        coordinator.stopDictation(OWNER_SANDBOX)
        isSandboxOwnerActive = false
    }

    fun updateSandboxManualText(text: String) {
        _sandbox.value = SandboxTranscriptState(committed = text, composing = "")
    }

    fun clearSandbox() {
        _sandbox.value = SandboxTranscriptState()
    }

    fun cycleActiveLanguage() {
        coordinator.switchBetweenConfiguredDialects()
    }

    fun selectActiveLanguage(modelId: String, langCode: String) {
        viewModelScope.launch {
            preferences.setActiveLanguage(modelId, langCode)
        }
    }

    fun setSwitchSlotA(modelId: String, langCode: String) {
        viewModelScope.launch {
            preferences.setSwitchSlotA(modelId, langCode)
        }
    }

    fun setSwitchSlotB(modelId: String, langCode: String) {
        viewModelScope.launch {
            preferences.setSwitchSlotB(modelId, langCode)
        }
    }

    fun setKeyboardHeightScale(scale: Float) {
        viewModelScope.launch {
            preferences.setKeyboardHeightScale(scale)
        }
    }

    fun setAudioWatcherEnabled(enabled: Boolean) {
        viewModelScope.launch {
            preferences.setAudioWatcherEnabled(enabled)
            if (enabled) {
                if (!CaptionOverlayService.canDrawOverlays(app)) {
                    _statusBanner.value = "Grant Display over other apps to show caption popups."
                }
                runCatching { CaptionOverlayService.startWatcher(app) }
                    .onFailure { _statusBanner.value = it.message ?: "Could not start Audio Watcher." }
            } else {
                runCatching { CaptionOverlayService.stopWatcher(app) }
            }
        }
    }

    fun openCaptionPopupNow() {
        if (!CaptionOverlayService.canDrawOverlays(app)) {
            _statusBanner.value = "Grant Display over other apps first."
            return
        }
        if (!coordinator.hasMicPermission()) {
            _statusBanner.value = "Grant Microphone access first."
            return
        }
        runCatching {
            CaptionOverlayService.startWatcher(app)
            app.startActivity(MediaProjectionConsentActivity.createIntent(app))
        }.onFailure {
            _statusBanner.value = it.message ?: "Unable to launch caption popup."
        }
    }

    fun setAutoPromptOnPlayback(enabled: Boolean) {
        viewModelScope.launch { preferences.setAutoPromptOnPlayback(enabled) }
    }

    fun setPreferInternalAudio(enabled: Boolean) {
        viewModelScope.launch { preferences.setPreferInternalAudio(enabled) }
    }

    fun setAutoSaveHistory(enabled: Boolean) {
        viewModelScope.launch { preferences.setAutoSaveHistory(enabled) }
    }

    fun copyHistoryEntry(entry: CaptionTranscriptEntry) {
        val cm = app.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText("VoxPad Transcript", entry.text))
        _statusBanner.value = "Transcript copied to clipboard."
    }

    fun deleteHistoryEntry(id: String) {
        historyStore.deleteEntry(id)
    }

    fun clearAllHistory() {
        historyStore.clearAll()
        _statusBanner.value = "Transcript history cleared."
    }

    // --- Recorder Tab Actions ---

    fun selectRecorderSource(source: RecordingSource) {
        recordingController.selectSource(source)
    }

    fun startRecorderCapture() {
        if (!coordinator.hasMicPermission()) {
            _statusBanner.value = "Grant Microphone access to record audio."
            return
        }
        val selected = recordingController.state.value.selectedSource
        if (selected == RecordingSource.INTERNAL) {
            runCatching {
                app.startActivity(
                    MediaProjectionConsentActivity.createIntent(
                        app,
                        MediaProjectionConsentActivity.TARGET_RECORDER
                    )
                )
            }.onFailure {
                _statusBanner.value = it.message ?: "Unable to request internal audio capture."
            }
        } else {
            recordingController.startMicrophoneRecording()
        }
    }

    fun pauseRecording() = recordingController.pauseRecording()
    fun resumeRecording() = recordingController.resumeRecording()
    fun stopAndSaveRecording() = recordingController.stopAndSaveRecording()
    fun discardRecording() = recordingController.discardRecording()
    fun clearRecorderNotices() = recordingController.clearNotices()

    fun importRecordingAudio(uri: Uri) {
        recordingController.importAudioFile(uri)
    }

    fun reTranscribeRecording(
        entry: AudioRecordingEntry,
        pack: TinyAsrModelPack,
        variant: LanguageVariant
    ) {
        recordingController.reTranscribeRecording(entry, pack, variant)
    }

    fun cancelReTranscribe() = recordingController.cancelReTranscribe()

    fun toggleRecordingPlayback(entry: AudioRecordingEntry) {
        recordingController.player.togglePlay(entry, recordingsStore.audioFileFor(entry))
    }

    fun seekRecordingTo(positionMs: Long) = recordingController.player.seekTo(positionMs)
    fun skipRecordingBy(deltaMs: Long) = recordingController.player.skipBy(deltaMs)
    fun cyclePlaybackSpeed() = recordingController.player.cycleSpeed()
    fun setPlaybackSpeed(speed: Float) = recordingController.player.setSpeed(speed)
    fun stopPlayback() = recordingController.player.stop()

    fun renameRecording(id: String, newTitle: String) = recordingController.renameRecording(id, newTitle)
    fun updateRecordingManualText(id: String, text: String) = recordingController.updateManualTranscript(id, text)
    fun deleteRecording(id: String) = recordingController.deleteRecording(id)

    fun copyRecordingTranscript(entry: AudioRecordingEntry) {
        val text = entry.fullText.trim()
        if (text.isEmpty()) return
        val cm = app.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText("VoxPad Recording Transcript", text))
        _statusBanner.value = "Transcript copied to clipboard."
    }

    fun buildShareRecordingAudioIntent(entry: AudioRecordingEntry): Intent? {
        val uri = recordingsStore.getAudioShareUri(entry) ?: return null
        return Intent(Intent.ACTION_SEND).apply {
            type = "audio/wav"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, entry.title)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    fun buildShareRecordingTextIntent(entry: AudioRecordingEntry): Intent? {
        val text = entry.fullText.trim()
        if (text.isEmpty()) return null
        return Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, entry.title)
            putExtra(Intent.EXTRA_TEXT, text)
        }
    }

    fun buildShareRecordingTxtFileIntent(entry: AudioRecordingEntry): Intent? {
        if (entry.fullText.isBlank()) return null
        val uri = recordingsStore.createTranscriptShareUri(entry) ?: return null
        return Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "${entry.title}.txt")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    fun buildShareRecordingSubtitleIntent(entry: AudioRecordingEntry, isVtt: Boolean): Intent? {
        if (entry.segments.isEmpty() && entry.fullText.isBlank()) return null
        val uri = recordingsStore.createSubtitleShareUri(entry, isVtt = isVtt) ?: return null
        val ext = if (isVtt) "vtt" else "srt"
        val mime = if (isVtt) "text/vtt" else "application/x-subrip"
        return Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "${entry.title}.$ext")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    fun downloadModel(pack: TinyAsrModelPack) {
        repository.downloadModel(pack)
    }

    fun cancelDownload(modelId: String) {
        repository.cancelDownload(modelId)
    }

    fun deleteModel(modelId: String) {
        viewModelScope.launch {
            repository.deleteModel(modelId)
        }
    }

    fun addCustomUrlModel(name: String, langCode: String, url: String, isRtl: Boolean) {
        viewModelScope.launch {
            repository.addCustomUrlModel(name, langCode, url, isRtl)
        }
    }

    fun importLocalModel(uri: Uri, langCode: String, isRtl: Boolean) {
        viewModelScope.launch {
            val result = repository.importLocalModel(uri, langCode, isRtl)
            _statusBanner.value = result.fold(
                onSuccess = { "Imported ${it.displayName} and set as active." },
                onFailure = { it.message ?: "Failed to import model file." }
            )
        }
    }

    fun dismissBanner() {
        _statusBanner.value = null
    }

    fun setAutoPunctuation(enabled: Boolean) {
        viewModelScope.launch { preferences.setAutoPunctuation(enabled) }
    }

    fun setAutoCapitalize(enabled: Boolean) {
        viewModelScope.launch { preferences.setAutoCapitalize(enabled) }
    }

    fun setHapticsEnabled(enabled: Boolean) {
        viewModelScope.launch { preferences.setHapticsEnabled(enabled) }
    }

    fun setPushToTalkMode(enabled: Boolean) {
        viewModelScope.launch { preferences.setPushToTalkMode(enabled) }
    }

    fun setDynamicColor(enabled: Boolean) {
        viewModelScope.launch { preferences.setDynamicColor(enabled) }
    }

    fun setDecodingBeamWidth(beamWidth: Int) {
        viewModelScope.launch { preferences.setDecodingBeamWidth(beamWidth) }
    }

    fun setAudioPreprocessingEnabled(enabled: Boolean) {
        viewModelScope.launch { preferences.setAudioPreprocessingEnabled(enabled) }
    }

    fun setCustomCorrectionsText(text: String) {
        viewModelScope.launch { preferences.setCustomCorrectionsText(text) }
    }

    fun setCaptionGroupGapSeconds(seconds: Float) {
        viewModelScope.launch { preferences.setCaptionGroupGapSeconds(seconds) }
    }

    fun exportCustomCorrectionsToUri(uri: Uri) {
        viewModelScope.launch {
            val content = userPreferences.value.customCorrectionsText
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    app.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(content.toByteArray(Charsets.UTF_8))
                    } ?: error("Could not open destination file.")
                }
            }
            _statusBanner.value = result.fold(
                onSuccess = { "Corrections dictionary exported." },
                onFailure = { it.message ?: "Failed to export corrections dictionary." }
            )
        }
    }

    fun importCustomCorrectionsFromUri(uri: Uri) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    app.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { reader ->
                        reader.readText()
                    } ?: error("Could not read selected file.")
                }
            }
            result.fold(
                onSuccess = { importedText ->
                    preferences.setCustomCorrectionsText(importedText)
                    val lineCount = importedText.lines().count { it.isNotBlank() && !it.trimStart().startsWith("#") }
                    _statusBanner.value = "Imported corrections dictionary ($lineCount rules)."
                },
                onFailure = { err ->
                    _statusBanner.value = err.message ?: "Failed to import corrections dictionary."
                }
            )
        }
    }

    fun clearError() {
        coordinator.clearError()
    }

    companion object {
        private const val OWNER_SANDBOX = "sandbox"
    }
}
