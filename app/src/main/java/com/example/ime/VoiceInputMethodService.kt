package com.example.ime

import android.content.Context
import android.content.Intent
import android.inputmethodservice.InputMethodService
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

                VoxPadTheme(dynamicColor = prefs.dynamicColor) {
                    VoiceKeyboardContent(
                        status = status,
                        activePack = activePack,
                        activeVariant = activeVariant,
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
                        onCycleLanguage = {
                            coordinator.cycleDownloadedLanguage()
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
        app.dictationCoordinator.stopDictation(OWNER_IME)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val OWNER_IME = "ime"
    }
}
