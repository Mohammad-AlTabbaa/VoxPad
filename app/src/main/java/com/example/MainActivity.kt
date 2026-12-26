package com.example

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.captions.DialectAutoDetector
import com.example.captions.ForegroundAppDetector
import com.example.data.ModelInstallState
import com.example.ui.VoxPadViewModel
import com.example.ui.screens.HistoryScreen
import com.example.ui.screens.ModelsScreen
import com.example.ui.screens.RecorderScreen
import com.example.ui.screens.SetupAndSandboxScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.VoxPadTheme

private enum class VoxPadTab(val labelRes: Int) {
    Setup(R.string.nav_setup),
    Recorder(R.string.nav_recorder),
    History(R.string.nav_history),
    Models(R.string.nav_models),
    Preferences(R.string.nav_settings)
}

class MainActivity : ComponentActivity() {
    private var requestedTabState = mutableStateOf<VoxPadTab?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleIncomingTabIntent(intent)
        enableEdgeToEdge()
        setContent {
            val viewModel: VoxPadViewModel = viewModel()
            val prefs by viewModel.userPreferences.collectAsStateWithLifecycle()
            val requestedTab by requestedTabState

            VoxPadTheme(dynamicColor = prefs.dynamicColor) {
                VoxPadRootApp(
                    viewModel = viewModel,
                    requestedTab = requestedTab,
                    onConsumeRequestedTab = { requestedTabState.value = null }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingTabIntent(intent)
    }

    private fun handleIncomingTabIntent(intent: Intent?) {
        if (intent?.getStringExtra(EXTRA_OPEN_TAB) == TAB_HISTORY) {
            requestedTabState.value = VoxPadTab.History
        }
    }

    companion object {
        const val EXTRA_OPEN_TAB = "extra_open_tab"
        const val TAB_HISTORY = "history"
    }
}

@Composable
private fun VoxPadRootApp(
    viewModel: VoxPadViewModel,
    requestedTab: VoxPadTab?,
    onConsumeRequestedTab: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val prefs by viewModel.userPreferences.collectAsStateWithLifecycle()
    val systemStatus by viewModel.systemStatus.collectAsStateWithLifecycle()
    val allPacks by viewModel.allPacks.collectAsStateWithLifecycle()
    val installStates by viewModel.installStates.collectAsStateWithLifecycle()
    val dictationStatus by viewModel.dictationStatus.collectAsStateWithLifecycle()
    val activePack by viewModel.activePack.collectAsStateWithLifecycle()
    val activeVariant by viewModel.activeVariant.collectAsStateWithLifecycle()
    val sandbox by viewModel.sandbox.collectAsStateWithLifecycle()
    val engineReady by viewModel.engineReady.collectAsStateWithLifecycle()
    val banner by viewModel.statusBanner.collectAsStateWithLifecycle()
    val historyEntries by viewModel.historyEntries.collectAsStateWithLifecycle()
    val captionState by viewModel.captionState.collectAsStateWithLifecycle()
    val recordings by viewModel.recordings.collectAsStateWithLifecycle()
    val recorderState by viewModel.recorderState.collectAsStateWithLifecycle()
    val playbackState by viewModel.playbackState.collectAsStateWithLifecycle()

    var currentTab by remember { mutableStateOf(VoxPadTab.Setup) }
    var pendingImportUri by remember { mutableStateOf<Uri?>(null) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(requestedTab) {
        if (requestedTab != null) {
            currentTab = requestedTab
            onConsumeRequestedTab()
        }
    }

    BackHandler(enabled = currentTab != VoxPadTab.Setup) {
        currentTab = VoxPadTab.Setup
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        viewModel.refreshSystemStatus()
    }

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        viewModel.refreshSystemStatus()
    }

    val openDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            pendingImportUri = uri
        }
    }

    val importAudioLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.importRecordingAudio(uri)
        }
    }

    val exportCorrectionsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        if (uri != null) {
            viewModel.exportCustomCorrectionsToUri(uri)
        }
    }

    val importCorrectionsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.importCustomCorrectionsFromUri(uri)
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshSystemStatus()
            } else if (event == Lifecycle.Event.ON_STOP) {
                viewModel.stopSandboxDictation()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(banner) {
        banner?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.dismissBanner()
        }
    }

    val hasDownloadedModel = installStates.values.any { it is ModelInstallState.Downloaded }
    val (slotADialect, slotBDialect) = remember(allPacks, installStates, prefs) {
        DialectAutoDetector.resolveLanguagePair(allPacks, installStates, prefs)
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavRail = maxWidth >= 680.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            bottomBar = {
                if (!useNavRail) {
                    NavigationBar {
                        VoxPadTab.entries.forEach { tab ->
                            val selected = currentTab == tab
                            val icon = when (tab) {
                                VoxPadTab.Setup -> if (selected) Icons.Rounded.Mic else Icons.Outlined.Mic
                                VoxPadTab.Recorder -> if (selected) Icons.Rounded.GraphicEq else Icons.Outlined.GraphicEq
                                VoxPadTab.History -> if (selected) Icons.Rounded.History else Icons.Outlined.History
                                VoxPadTab.Models -> if (selected) Icons.Rounded.Download else Icons.Outlined.Download
                                VoxPadTab.Preferences -> if (selected) Icons.Rounded.Tune else Icons.Outlined.Tune
                            }
                            NavigationBarItem(
                                selected = selected,
                                onClick = { currentTab = tab },
                                icon = { Icon(imageVector = icon, contentDescription = stringResource(tab.labelRes)) },
                                label = { Text(stringResource(tab.labelRes)) },
                                modifier = Modifier.testTag("nav_${tab.name.lowercase()}")
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useNavRail) {
                    NavigationRail {
                        VoxPadTab.entries.forEach { tab ->
                            val selected = currentTab == tab
                            val icon = when (tab) {
                                VoxPadTab.Setup -> if (selected) Icons.Rounded.Mic else Icons.Outlined.Mic
                                VoxPadTab.Recorder -> if (selected) Icons.Rounded.GraphicEq else Icons.Outlined.GraphicEq
                                VoxPadTab.History -> if (selected) Icons.Rounded.History else Icons.Outlined.History
                                VoxPadTab.Models -> if (selected) Icons.Rounded.Download else Icons.Outlined.Download
                                VoxPadTab.Preferences -> if (selected) Icons.Rounded.Tune else Icons.Outlined.Tune
                            }
                            NavigationRailItem(
                                selected = selected,
                                onClick = { currentTab = tab },
                                icon = { Icon(imageVector = icon, contentDescription = stringResource(tab.labelRes)) },
                                label = { Text(stringResource(tab.labelRes)) },
                                modifier = Modifier.testTag("rail_${tab.name.lowercase()}")
                            )
                        }
                    }
                }

                when (currentTab) {
                    VoxPadTab.Setup -> SetupAndSandboxScreen(
                        systemStatus = systemStatus,
                        engineReady = engineReady,
                        hasDownloadedModel = hasDownloadedModel,
                        activePack = activePack,
                        activeVariant = activeVariant,
                        dictationStatus = dictationStatus,
                        sandbox = sandbox,
                        audioWatcherEnabled = prefs.audioWatcherEnabled,
                        isWatcherRunning = captionState.isWatcherRunning,
                        slotALabel = slotADialect?.shortCode ?: prefs.switchSlotALangCode.uppercase(),
                        slotBLabel = slotBDialect?.shortCode ?: prefs.switchSlotBLangCode.uppercase(),
                        onToggleAudioWatcher = { enabled -> viewModel.setAudioWatcherEnabled(enabled) },
                        onRequestOverlayPermission = {
                            val intent = Intent(
                                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                Uri.parse("package:${context.packageName}")
                            )
                            context.startActivity(intent)
                        },
                        onRequestNotificationPermission = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        },
                        onRequestUsageAccess = {
                            runCatching {
                                context.startActivity(ForegroundAppDetector.openUsageAccessSettingsIntent())
                            }
                        },
                        onOpenCaptionPopupNow = { viewModel.openCaptionPopupNow() },
                        onRequestMicPermission = {
                            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        },
                        onOpenImeSettings = {
                            context.startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
                        },
                        onShowImePicker = {
                            val imm = context.getSystemService(InputMethodManager::class.java)
                            imm?.showInputMethodPicker()
                        },
                        onNavigateToModels = { currentTab = VoxPadTab.Models },
                        onToggleSandboxMic = { viewModel.toggleSandboxDictation() },
                        onCycleLanguage = { viewModel.cycleActiveLanguage() },
                        onSandboxTextChange = { viewModel.updateSandboxManualText(it) },
                        onClearSandbox = { viewModel.clearSandbox() },
                        onDismissError = { viewModel.clearError() }
                    )

                    VoxPadTab.Recorder -> RecorderScreen(
                        recordings = recordings,
                        recorderState = recorderState,
                        playbackState = playbackState,
                        allPacks = allPacks,
                        installStates = installStates,
                        activeVariantLabel = activeVariant?.label ?: prefs.activeLangCode.uppercase(),
                        hasMicPermission = systemStatus.hasMicPermission,
                        onRequestMicPermission = {
                            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        },
                        onSelectSource = { viewModel.selectRecorderSource(it) },
                        onStartRecord = { viewModel.startRecorderCapture() },
                        onPauseRecord = { viewModel.pauseRecording() },
                        onResumeRecord = { viewModel.resumeRecording() },
                        onStopAndSave = { viewModel.stopAndSaveRecording() },
                        onDiscardRecord = { viewModel.discardRecording() },
                        onImportAudio = { importAudioLauncher.launch(arrayOf("audio/*")) },
                        onClearNotices = { viewModel.clearRecorderNotices() },
                        onTogglePlay = { viewModel.toggleRecordingPlayback(it) },
                        onSeekTo = { viewModel.seekRecordingTo(it) },
                        onSkipBy = { viewModel.skipRecordingBy(it) },
                        onCycleSpeed = { viewModel.cyclePlaybackSpeed() },
                        onReTranscribe = { entry, pack, variant ->
                            viewModel.reTranscribeRecording(entry, pack, variant)
                        },
                        onCancelReTranscribe = { viewModel.cancelReTranscribe() },
                        onRename = { id, title -> viewModel.renameRecording(id, title) },
                        onSaveManualText = { id, text -> viewModel.updateRecordingManualText(id, text) },
                        onCopyText = { viewModel.copyRecordingTranscript(it) },
                        onShareAudio = { entry ->
                            viewModel.buildShareRecordingAudioIntent(entry)?.let { share ->
                                runCatching { context.startActivity(Intent.createChooser(share, "Share Audio")) }
                            }
                        },
                        onShareText = { entry ->
                            viewModel.buildShareRecordingTextIntent(entry)?.let { share ->
                                runCatching { context.startActivity(Intent.createChooser(share, "Share Transcript")) }
                            }
                        },
                        onShareTxtFile = { entry ->
                            viewModel.buildShareRecordingTxtFileIntent(entry)?.let { share ->
                                runCatching { context.startActivity(Intent.createChooser(share, "Share .txt Transcript")) }
                            }
                        },
                        onShareSrt = { entry ->
                            viewModel.buildShareRecordingSubtitleIntent(entry, isVtt = false)?.let { share ->
                                runCatching { context.startActivity(Intent.createChooser(share, "Share Subtitles (.srt)")) }
                            }
                        },
                        onShareVtt = { entry ->
                            viewModel.buildShareRecordingSubtitleIntent(entry, isVtt = true)?.let { share ->
                                runCatching { context.startActivity(Intent.createChooser(share, "Share WebVTT (.vtt)")) }
                            }
                        },
                        onDelete = { viewModel.deleteRecording(it) }
                    )

                    VoxPadTab.History -> HistoryScreen(
                        entries = historyEntries,
                        onCopyEntry = { viewModel.copyHistoryEntry(it) },
                        onDeleteEntry = { viewModel.deleteHistoryEntry(it) },
                        onClearAll = { viewModel.clearAllHistory() }
                    )

                    VoxPadTab.Models -> ModelsScreen(
                        packs = allPacks,
                        installStates = installStates,
                        activeModelId = prefs.activeModelId,
                        activeLangCode = prefs.activeLangCode,
                        onDownload = { viewModel.downloadModel(it) },
                        onCancelDownload = { viewModel.cancelDownload(it) },
                        onDelete = { viewModel.deleteModel(it) },
                        onSelectVariant = { modelId, langCode ->
                            viewModel.selectActiveLanguage(modelId, langCode)
                        },
                        onImportLocalFile = {
                            openDocumentLauncher.launch(arrayOf("*/*"))
                        },
                        onAddCustomUrl = { name, code, url, isRtl ->
                            viewModel.addCustomUrlModel(name, code, url, isRtl)
                        }
                    )

                    VoxPadTab.Preferences -> SettingsScreen(
                        preferences = prefs,
                        allPacks = allPacks,
                        installStates = installStates,
                        engineReady = engineReady,
                        onSelectSwitchSlotA = { modelId, langCode ->
                            viewModel.setSwitchSlotA(modelId, langCode)
                        },
                        onSelectSwitchSlotB = { modelId, langCode ->
                            viewModel.setSwitchSlotB(modelId, langCode)
                        },
                        onKeyboardHeightScaleChange = { viewModel.setKeyboardHeightScale(it) },
                        onAutoPunctuationChange = { viewModel.setAutoPunctuation(it) },
                        onAutoCapitalizeChange = { viewModel.setAutoCapitalize(it) },
                        onHapticsChange = { viewModel.setHapticsEnabled(it) },
                        onPushToTalkChange = { viewModel.setPushToTalkMode(it) },
                        onDynamicColorChange = { viewModel.setDynamicColor(it) },
                        onAutoPromptOnPlaybackChange = { viewModel.setAutoPromptOnPlayback(it) },
                        onPreferInternalAudioChange = { viewModel.setPreferInternalAudio(it) },
                        onAutoSaveHistoryChange = { viewModel.setAutoSaveHistory(it) },
                        onDecodingBeamWidthChange = { viewModel.setDecodingBeamWidth(it) },
                        onAudioPreprocessingChange = { viewModel.setAudioPreprocessingEnabled(it) },
                        onCustomCorrectionsChange = { viewModel.setCustomCorrectionsText(it) },
                        onCaptionGroupGapSecondsChange = { viewModel.setCaptionGroupGapSeconds(it) },
                        onExportCorrections = {
                            exportCorrectionsLauncher.launch("voxpad_corrections.txt")
                        },
                        onImportCorrections = {
                            importCorrectionsLauncher.launch(arrayOf("text/plain", "text/*"))
                        },
                        onOpenModels = { currentTab = VoxPadTab.Models }
                    )
                }
            }
        }
    }

    pendingImportUri?.let { uri ->
        ImportLanguageDialog(
            onDismiss = { pendingImportUri = null },
            onConfirm = { code, isRtl ->
                pendingImportUri = null
                viewModel.importLocalModel(uri, code, isRtl)
            }
        )
    }
}

@Composable
private fun ImportLanguageDialog(
    onDismiss: () -> Unit,
    onConfirm: (langCode: String, isRtl: Boolean) -> Unit
) {
    var langCode by remember { mutableStateOf("en") }
    var isRtl by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Imported Model Language") },
        text = {
            androidx.compose.foundation.layout.Column(
                verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp)
            ) {
                Text("Enter the TinyASR language code for this .tzf file (e.g. en, ar, fr, zh-Hans, ru).")
                OutlinedTextField(
                    value = langCode,
                    onValueChange = { langCode = it },
                    label = { Text("Language code") },
                    singleLine = true
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Right-to-left (RTL)", modifier = Modifier.weight(1f))
                    Switch(checked = isRtl, onCheckedChange = { isRtl = it })
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(langCode, isRtl) },
                enabled = langCode.isNotBlank()
            ) {
                Text("Import")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}
