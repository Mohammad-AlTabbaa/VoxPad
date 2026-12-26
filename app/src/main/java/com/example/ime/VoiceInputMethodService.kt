package com.example.ime

import android.content.Context
import android.content.Intent
import android.inputmethodservice.InputMethodService
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.example.MainActivity
import com.example.VoxPadApp
import com.example.asr.TranscriptAction
import com.example.asr.TranscriptDeduplicator
import com.example.data.ModelInstallState
import com.example.data.UserPreferences
import com.example.ui.theme.VoxPadTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class VoiceInputMethodService :
    InputMethodService(),
    LifecycleOwner,
    SavedStateRegistryOwner {

    private val lifecycleRegistry = LifecycleRegistry(this)
    private val savedStateRegistryController = SavedStateRegistryController.create(this)
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var currentImeAction by mutableIntStateOf(EditorInfo.IME_ACTION_NONE)
    private var isImeOwnerActive = false

    override val lifecycle: Lifecycle
        get() = lifecycleRegistry

    override val savedStateRegistry: SavedStateRegistry
        get() = savedStateRegistryController.savedStateRegistry

    private val app: VoxPadApp
        get() = application as VoxPadApp

    override fun onCreate() {
        super.onCreate()
        savedStateRegistryController.performRestore(null)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)

        app.dictationCoordinator.setLeadingSpaceProvider {
            val before = currentInputConnection?.getTextBeforeCursor(4, 0)
            TranscriptDeduplicator.needsLeadingSpaceAfter(before)
        }

        serviceScope.launch {
            app.dictationCoordinator.actions.collect { action ->
                if (!isImeOwnerActive) return@collect
                val ic = currentInputConnection ?: return@collect
                when (action) {
                    is TranscriptAction.SetComposing -> {
                        ic.setComposingText(action.text, 1)
                    }
                    is TranscriptAction.CommitText -> {
                        ic.commitText(action.text, 1)
                    }
                    is TranscriptAction.ReplaceCommittedSegment -> {
                        ic.beginBatchEdit()
                        ic.setComposingText("", 1)
                        val actualBefore = if (action.previousLength > 0) {
                            ic.getTextBeforeCursor(action.previousLength, 0)?.toString()
                        } else {
                            ""
                        }
                        if (action.previousLength > 0 &&
                            TranscriptDeduplicator.canSafelyReplace(actualBefore, action.previousText)
                        ) {
                            ic.deleteSurroundingText(action.previousLength, 0)
                            if (action.newText.isNotEmpty()) {
                                ic.commitText(action.newText, 1)
                            }
                        } else if (action.previousLength == 0 && action.newText.isNotEmpty()) {
                            ic.commitText(action.newText, 1)
                        } else {
                            // Cursor moved or user edited text mid-speech: avoid deleting wrong characters
                            val safeTail = if (action.previousText.isNotEmpty() &&
                                action.newText.startsWith(action.previousText)
                            ) {
                                action.newText.removePrefix(action.previousText)
                            } else {
                                ""
                            }
                            if (safeTail.isNotEmpty()) {
                                ic.commitText(safeTail, 1)
                            }
                        }
                        ic.endBatchEdit()
                    }
                    is TranscriptAction.ClearComposing -> {
                        ic.finishComposingText()
                    }
                }
            }
        }
    }

    override fun onCreateInputView(): View {
        window?.window?.decorView?.let { decor ->
            decor.setViewTreeLifecycleOwner(this)
            decor.setViewTreeSavedStateRegistryOwner(this)
        }

        val coordinator = app.dictationCoordinator
        return ComposeView(this).apply {
            setViewTreeLifecycleOwner(this@VoiceInputMethodService)
            setViewTreeSavedStateRegistryOwner(this@VoiceInputMethodService)
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)

            setContent {
                val prefs by app.preferences.preferencesFlow.collectAsState(initial = UserPreferences())
                val status by coordinator.status.collectAsState()
                val activePack by coordinator.activePack.collectAsState()
                val activeVariant by coordinator.activeVariant.collectAsState()
                val canUndo by coordinator.canUndo.collectAsState()
                val allPacks by app.repository.allPacks.collectAsState()
                val installStates by app.repository.installStates.collectAsState()

                val downloadedChoices = allPacks
                    .filter { installStates[it.id] is ModelInstallState.Downloaded }
                    .flatMap { pack -> pack.variants.map { variant -> pack to variant } }

                VoxPadTheme(dynamicColor = prefs.dynamicColor) {
                    VoiceKeyboardContent(
                        status = status,
                        activePack = activePack,
                        activeVariant = activeVariant,
                        downloadedChoices = downloadedChoices,
                        slotAModelId = prefs.switchSlotAModelId,
                        slotALangCode = prefs.switchSlotALangCode,
                        slotBModelId = prefs.switchSlotBModelId,
                        slotBLangCode = prefs.switchSlotBLangCode,
                        keyboardHeightScale = prefs.keyboardHeightScale,
                        canUndo = canUndo,
                        hapticsEnabled = prefs.hapticsEnabled,
                        pushToTalkMode = prefs.pushToTalkMode,
                        imeAction = currentImeAction,
                        hasMicPermission = coordinator.hasMicPermission(),
                        onToggleMic = {
                            isImeOwnerActive = true
                            coordinator.toggleDictation(OWNER_IME)
                        },
                        onStartPushToTalk = {
                            isImeOwnerActive = true
                            coordinator.startDictation(OWNER_IME)
                        },
                        onStopPushToTalk = {
                            coordinator.stopDictation(OWNER_IME)
                        },
                        onSwitchLanguage = {
                            coordinator.switchBetweenConfiguredDialects()
                        },
                        onSetSwitchSlotA = { modelId, langCode ->
                            serviceScope.launch { app.preferences.setSwitchSlotA(modelId, langCode) }
                        },
                        onSetSwitchSlotB = { modelId, langCode ->
                            serviceScope.launch { app.preferences.setSwitchSlotB(modelId, langCode) }
                        },
                        onActivateDialect = { modelId, langCode ->
                            serviceScope.launch { app.preferences.setActiveLanguage(modelId, langCode) }
                        },
                        onCycleHeightPreset = {
                            val next = when {
                                prefs.keyboardHeightScale < 0.92f -> 1.0f
                                prefs.keyboardHeightScale < 1.12f -> 1.22f
                                else -> 0.82f
                            }
                            serviceScope.launch { app.preferences.setKeyboardHeightScale(next) }
                        },
                        onCursorLeft = { extendSelection ->
                            sendCursorKey(KeyEvent.KEYCODE_DPAD_LEFT, extendSelection)
                        },
                        onCursorRight = { extendSelection ->
                            sendCursorKey(KeyEvent.KEYCODE_DPAD_RIGHT, extendSelection)
                        },
                        onSelectAll = {
                            currentInputConnection?.performContextMenuAction(android.R.id.selectAll)
                        },
                        onCopy = {
                            currentInputConnection?.performContextMenuAction(android.R.id.copy)
                        },
                        onPaste = {
                            currentInputConnection?.performContextMenuAction(android.R.id.paste)
                        },
                        onDeleteWord = {
                            deletePreviousWord()
                        },
                        onBackspace = {
                            val ic = currentInputConnection ?: return@VoiceKeyboardContent
                            val selected = ic.getSelectedText(0)
                            if (!selected.isNullOrEmpty()) {
                                ic.commitText("", 1)
                            } else {
                                ic.deleteSurroundingText(1, 0)
                            }
                        },
                        onSpace = {
                            currentInputConnection?.commitText(" ", 1)
                        },
                        onComma = {
                            val ch = if (activeVariant?.isRtl == true) "، " else ", "
                            currentInputConnection?.commitText(ch, 1)
                        },
                        onPeriod = {
                            val ch = if (activeVariant?.code?.startsWith("zh") == true) "。" else ". "
                            currentInputConnection?.commitText(ch, 1)
                        },
                        onUndo = {
                            val len = coordinator.popUndoLength() ?: return@VoiceKeyboardContent
                            currentInputConnection?.deleteSurroundingText(len, 0)
                        },
                        onSwitchKeyboard = {
                            if (shouldOfferSwitchingToNextInputMethod()) {
                                switchToNextInputMethod(false)
                            } else {
                                val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                                imm?.showInputMethodPicker()
                            }
                        },
                        onImeAction = {
                            val ic = currentInputConnection ?: return@VoiceKeyboardContent
                            val info = currentInputEditorInfo
                            if (currentImeAction != EditorInfo.IME_ACTION_NONE &&
                                currentImeAction != EditorInfo.IME_ACTION_UNSPECIFIED
                            ) {
                                val handled = ic.performEditorAction(currentImeAction)
                                if (!handled) {
                                    sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
                                }
                            } else if (info != null && (info.inputType and EditorInfo.TYPE_TEXT_FLAG_MULTI_LINE) != 0) {
                                ic.commitText("\n", 1)
                            } else {
                                sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
                            }
                        },
                        onOpenSettings = {
                            val intent = Intent(this@VoiceInputMethodService, MainActivity::class.java).apply {
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                            startActivity(intent)
                        },
                        onDismissError = {
                            coordinator.clearError()
                        }
                    )
                }
            }
        }
    }

    private fun sendCursorKey(keyCode: Int, extendSelection: Boolean) {
        val ic = currentInputConnection ?: return
        val now = SystemClock.uptimeMillis()
        val meta = if (extendSelection) KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON else 0
        ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0, meta))
        ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0, meta))
    }

    private fun deletePreviousWord() {
        val ic = currentInputConnection ?: return
        val selected = ic.getSelectedText(0)
        if (!selected.isNullOrEmpty()) {
            ic.commitText("", 1)
            return
        }
        val before = ic.getTextBeforeCursor(64, 0)?.toString() ?: return
        if (before.isEmpty()) return
        var i = before.length
        while (i > 0 && before[i - 1].isWhitespace()) i--
        while (i > 0 && !before[i - 1].isWhitespace()) i--
        val count = before.length - i
        if (count > 0) {
            ic.deleteSurroundingText(count, 0)
        }
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        isImeOwnerActive = true
        val masked = (info?.imeOptions ?: 0) and EditorInfo.IME_MASK_ACTION
        val noEnterAction = ((info?.imeOptions ?: 0) and EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0
        currentImeAction = if (noEnterAction) EditorInfo.IME_ACTION_NONE else masked
        app.dictationCoordinator.clearUndoHistory()
    }

    override fun onWindowShown() {
        super.onWindowShown()
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_START)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
    }

    override fun onWindowHidden() {
        super.onWindowHidden()
        isImeOwnerActive = false
        app.dictationCoordinator.stopDictation(OWNER_IME)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        super.onFinishInputView(finishingInput)
        isImeOwnerActive = false
        app.dictationCoordinator.stopDictation(OWNER_IME)
    }

    override fun onDestroy() {
        isImeOwnerActive = false
        app.dictationCoordinator.setLeadingSpaceProvider(null)
        app.dictationCoordinator.stopDictation(OWNER_IME)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val OWNER_IME = "ime"
    }
}
