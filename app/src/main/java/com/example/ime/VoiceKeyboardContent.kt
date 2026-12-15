package com.example.ime

import android.view.HapticFeedbackConstants
import android.view.inputmethod.EditorInfo
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.KeyboardReturn
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Height
import androidx.compose.material.icons.rounded.HighlightAlt
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SpaceBar
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.asr.DictationStatus
import com.example.data.LanguageVariant
import com.example.data.TinyAsrModelPack
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.sin

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
fun VoiceKeyboardContent(
    status: DictationStatus,
    activePack: TinyAsrModelPack?,
    activeVariant: LanguageVariant?,
    downloadedChoices: List<Pair<TinyAsrModelPack, LanguageVariant>>,
    slotAModelId: String,
    slotALangCode: String,
    slotBModelId: String,
    slotBLangCode: String,
    keyboardHeightScale: Float,
    canUndo: Boolean,
    hapticsEnabled: Boolean,
    pushToTalkMode: Boolean,
    imeAction: Int,
    hasMicPermission: Boolean,
    onToggleMic: () -> Unit,
    onStartPushToTalk: () -> Unit,
    onStopPushToTalk: () -> Unit,
    onSwitchLanguage: () -> Unit,
    onSetSwitchSlotA: (modelId: String, langCode: String) -> Unit,
    onSetSwitchSlotB: (modelId: String, langCode: String) -> Unit,
    onActivateDialect: (modelId: String, langCode: String) -> Unit,
    onCycleHeightPreset: () -> Unit,
    onCursorLeft: (extendSelection: Boolean) -> Unit,
    onCursorRight: (extendSelection: Boolean) -> Unit,
    onSelectAll: () -> Unit,
    onCopy: () -> Unit,
    onPaste: () -> Unit,
    onDeleteWord: () -> Unit,
    onBackspace: () -> Unit,
    onSpace: () -> Unit,
    onComma: () -> Unit,
    onPeriod: () -> Unit,
    onUndo: () -> Unit,
    onSwitchKeyboard: () -> Unit,
    onImeAction: () -> Unit,
    onOpenSettings: () -> Unit,
    onDismissError: () -> Unit
) {
    val view = LocalView.current
    fun haptic() {
        if (hapticsEnabled) {
            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        }
    }

    var selectMode by remember { mutableStateOf(false) }
    var showDialectPicker by remember { mutableStateOf(false) }
    var editingSlotB by remember { mutableStateOf(false) }

    val scale = keyboardHeightScale.coerceIn(0.75f, 1.35f)
    val waveformHeight = (78f * scale).dp.coerceIn(54.dp, 114.dp)
    val micSize = (68f * scale).dp.coerceIn(52.dp, 88.dp)
    val keyHeight = (46f * scale).dp.coerceIn(40.dp, 56.dp)
    val editRowHeight = (40f * scale).dp.coerceIn(36.dp, 48.dp)
    val verticalGap = (8f * scale).dp.coerceIn(5.dp, 12.dp)

    val slotALabel = downloadedChoices.firstOrNull { (p, v) ->
        p.id == slotAModelId && v.code == slotALangCode
    }?.second?.code?.uppercase()
    val slotBLabel = downloadedChoices.firstOrNull { (p, v) ->
        p.id == slotBModelId && v.code == slotBLangCode
    }?.second?.code?.uppercase()

    Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 3.dp,
        modifier = Modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.navigationBars)
    ) {
        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 600.dp)
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(verticalGap)
            ) {
                // Top utility strip: Dialect Swap Pill + Status + Height Preset + Settings
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(20.dp))
                            .combinedClickable(
                                onClick = {
                                    haptic()
                                    onSwitchLanguage()
                                },
                                onLongClick = {
                                    haptic()
                                    showDialectPicker = !showDialectPicker
                                }
                            )
                            .testTag("ime_language_chip")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.SwapHoriz,
                                contentDescription = "Switch dialect (long press to configure)",
                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = activeVariant?.label ?: stringResource(R.string.ime_no_model),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (slotALabel != null && slotBLabel != null && slotALabel != slotBLabel) {
                                Text(
                                    text = "$slotALabel⇄$slotBLabel",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }

                    StatusBadge(
                        status = status,
                        hasMicPermission = hasMicPermission,
                        hasModel = activePack != null,
                        pushToTalk = pushToTalkMode,
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .padding(horizontal = 6.dp)
                    )

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = {
                                haptic()
                                onCycleHeightPreset()
                            },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("ime_resize_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Height,
                                contentDescription = "Adjust keyboard size",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(
                            onClick = {
                                haptic()
                                onOpenSettings()
                            },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("ime_settings_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Settings,
                                contentDescription = "Open VoxPad settings and model manager",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                // Inline Quick Dialect Pair Picker (shown on long-press of language chip)
                AnimatedVisibility(visible = showDialectPicker && downloadedChoices.isNotEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("ime_dialect_picker_panel")
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    FilterChip(
                                        selected = !editingSlotB,
                                        onClick = { editingSlotB = false },
                                        label = { Text("Dialect A: ${slotALabel ?: "—"}") },
                                        modifier = Modifier.testTag("ime_pick_slot_a")
                                    )
                                    FilterChip(
                                        selected = editingSlotB,
                                        onClick = { editingSlotB = true },
                                        label = { Text("Dialect B: ${slotBLabel ?: "—"}") },
                                        modifier = Modifier.testTag("ime_pick_slot_b")
                                    )
                                }
                                TextButton(onClick = { showDialectPicker = false }) {
                                    Text("Done")
                                }
                            }

                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                downloadedChoices.forEach { (pack, variant) ->
                                    val selectedInSlot = if (editingSlotB) {
                                        pack.id == slotBModelId && variant.code == slotBLangCode
                                    } else {
                                        pack.id == slotAModelId && variant.code == slotALangCode
                                    }
                                    FilterChip(
                                        selected = selectedInSlot,
                                        onClick = {
                                            haptic()
                                            if (editingSlotB) {
                                                onSetSwitchSlotB(pack.id, variant.code)
                                            } else {
                                                onSetSwitchSlotA(pack.id, variant.code)
                                            }
                                            onActivateDialect(pack.id, variant.code)
                                        },
                                        label = { Text(variant.label) }
                                    )
                                }
                            }
                        }
                    }
                }

                // Center Voice Dictation Canvas + Mic Trigger
                VoiceDictationCenter(
                    status = status,
                    hasMicPermission = hasMicPermission,
                    hasModel = activePack != null,
                    pushToTalkMode = pushToTalkMode,
                    waveformHeight = waveformHeight,
                    micSize = micSize,
                    onToggleMic = {
                        haptic()
                        onToggleMic()
                    },
                    onStartPushToTalk = {
                        haptic()
                        onStartPushToTalk()
                    },
                    onStopPushToTalk = {
                        onStopPushToTalk()
                    },
                    onOpenSettings = onOpenSettings,
                    onDismissError = onDismissError
                )

                // Text Edit & Cursor Control Row (directly above the Space bar dock)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("ime_cursor_edit_row"),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Cursor Left (with hold-to-repeat, extends selection if Select is active)
                    RepeatKeySurface(
                        height = editRowHeight,
                        onTrigger = {
                            haptic()
                            onCursorLeft(selectMode)
                        },
                        modifier = Modifier
                            .weight(1.1f)
                            .testTag("ime_cursor_left")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                            contentDescription = "Move cursor left",
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    // Cursor Right (with hold-to-repeat, extends selection if Select is active)
                    RepeatKeySurface(
                        height = editRowHeight,
                        onTrigger = {
                            haptic()
                            onCursorRight(selectMode)
                        },
                        modifier = Modifier
                            .weight(1.1f)
                            .testTag("ime_cursor_right")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                            contentDescription = "Move cursor right",
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    // Select Mode Toggle (long-press = Select All)
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (selectMode) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        },
                        contentColor = if (selectMode) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                        modifier = Modifier
                            .weight(1.25f)
                            .height(editRowHeight)
                            .clip(RoundedCornerShape(10.dp))
                            .combinedClickable(
                                onClick = {
                                    haptic()
                                    selectMode = !selectMode
                                },
                                onLongClick = {
                                    haptic()
                                    selectMode = false
                                    onSelectAll()
                                }
                            )
                            .testTag("ime_select_toggle")
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxSize()
                        ) {
                            Icon(
                                imageVector = if (selectMode) Icons.Rounded.HighlightAlt else Icons.Rounded.SelectAll,
                                contentDescription = "Select text (hold for Select All)",
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.size(4.dp))
                            Text(
                                text = if (selectMode) "Sel ON" else "Select",
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1
                            )
                        }
                    }

                    // Copy
                    ImeKeyButton(
                        onClick = {
                            haptic()
                            selectMode = false
                            onCopy()
                        },
                        height = editRowHeight,
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier
                            .weight(0.9f)
                            .testTag("ime_copy_key")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ContentCopy,
                            contentDescription = "Copy",
                            modifier = Modifier.size(17.dp)
                        )
                    }

                    // Paste
                    ImeKeyButton(
                        onClick = {
                            haptic()
                            selectMode = false
                            onPaste()
                        },
                        height = editRowHeight,
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier
                            .weight(0.9f)
                            .testTag("ime_paste_key")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ContentPaste,
                            contentDescription = "Paste",
                            modifier = Modifier.size(17.dp)
                        )
                    }

                    // Delete Word
                    ImeKeyButton(
                        onClick = {
                            haptic()
                            selectMode = false
                            onDeleteWord()
                        },
                        height = editRowHeight,
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier
                            .weight(1.15f)
                            .testTag("ime_del_word_key")
                    ) {
                        Text(
                            text = "Del W",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                    }
                }

                // Bottom Ergonomic Space & Action Dock
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Globe / Switch IME
                    ImeKeyButton(
                        onClick = {
                            haptic()
                            onSwitchKeyboard()
                        },
                        height = keyHeight,
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("ime_globe_key")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Language,
                            contentDescription = "Switch keyboard",
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    // Undo last dictation
                    ImeKeyButton(
                        onClick = {
                            haptic()
                            onUndo()
                        },
                        height = keyHeight,
                        enabled = canUndo,
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("ime_undo_key")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Undo,
                            contentDescription = "Undo last dictation",
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    // Comma
                    ImeKeyButton(
                        onClick = {
                            haptic()
                            onComma()
                        },
                        height = keyHeight,
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier
                            .weight(0.85f)
                            .testTag("ime_comma_key")
                    ) {
                        Text(
                            text = if (activeVariant?.isRtl == true) "،" else ",",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    // Space Bar
                    ImeKeyButton(
                        onClick = {
                            haptic()
                            onSpace()
                        },
                        height = keyHeight,
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier
                            .weight(2.2f)
                            .testTag("ime_space_key")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SpaceBar,
                            contentDescription = "Space",
                            modifier = Modifier.size(22.dp)
                        )
                    }

                    // Period
                    ImeKeyButton(
                        onClick = {
                            haptic()
                            onPeriod()
                        },
                        height = keyHeight,
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier
                            .weight(0.85f)
                            .testTag("ime_period_key")
                    ) {
                        Text(
                            text = if (activeVariant?.code?.startsWith("zh") == true) "。" else ".",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    // Backspace with hold-to-repeat
                    RepeatKeySurface(
                        height = keyHeight,
                        onTrigger = {
                            haptic()
                            onBackspace()
                        },
                        modifier = Modifier
                            .weight(1.15f)
                            .testTag("ime_backspace_key")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Backspace,
                            contentDescription = "Backspace",
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    // Contextual Action Key (Send / Search / Done / Enter)
                    val actionIcon = when (imeAction) {
                        EditorInfo.IME_ACTION_SEND -> Icons.AutoMirrored.Rounded.Send
                        EditorInfo.IME_ACTION_SEARCH -> Icons.Rounded.Search
                        EditorInfo.IME_ACTION_DONE -> Icons.Rounded.Check
                        else -> Icons.AutoMirrored.Rounded.KeyboardReturn
                    }
                    ImeKeyButton(
                        onClick = {
                            haptic()
                            onImeAction()
                        },
                        height = keyHeight,
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier
                            .weight(1.25f)
                            .testTag("ime_action_key")
                    ) {
                        Icon(
                            imageVector = actionIcon,
                            contentDescription = "Enter or submit",
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RepeatKeySurface(
    height: Dp,
    onTrigger: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
        modifier = modifier
            .height(height)
            .clip(RoundedCornerShape(10.dp))
            .pointerInput(Unit) {
                coroutineScope {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        onTrigger()
                        val repeatJob = launch {
                            delay(360L)
                            while (true) {
                                onTrigger()
                                delay(70L)
                            }
                        }
                        waitForUpOrCancellation()
                        repeatJob.cancel()
                    }
                }
            }
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.fillMaxSize()
        ) {
            content()
        }
    }
}

@Composable
private fun StatusBadge(
    status: DictationStatus,
    hasMicPermission: Boolean,
    hasModel: Boolean,
    pushToTalk: Boolean,
    modifier: Modifier = Modifier
) {
    val label = when {
        !hasMicPermission -> stringResource(R.string.ime_no_mic_perm)
        !hasModel -> stringResource(R.string.ime_no_model)
        status is DictationStatus.LoadingModel -> stringResource(R.string.ime_loading_model)
        status is DictationStatus.Listening -> stringResource(R.string.ime_listening)
        status is DictationStatus.Error -> "Engine notice"
        pushToTalk -> stringResource(R.string.ime_hold_to_speak)
        else -> stringResource(R.string.ime_tap_to_speak)
    }
    val tint = when (status) {
        is DictationStatus.Listening -> MaterialTheme.colorScheme.error
        is DictationStatus.Error -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Text(
        text = label,
        style = MaterialTheme.typography.labelMedium,
        color = tint,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
    )
}

@Composable
private fun VoiceDictationCenter(
    status: DictationStatus,
    hasMicPermission: Boolean,
    hasModel: Boolean,
    pushToTalkMode: Boolean,
    waveformHeight: Dp,
    micSize: Dp,
    onToggleMic: () -> Unit,
    onStartPushToTalk: () -> Unit,
    onStopPushToTalk: () -> Unit,
    onOpenSettings: () -> Unit,
    onDismissError: () -> Unit
) {
    val isListening = status is DictationStatus.Listening
    val isLoading = status is DictationStatus.LoadingModel
    val amplitude = (status as? DictationStatus.Listening)?.amplitude ?: 0f
    val partialText = (status as? DictationStatus.Listening)?.partialText.orEmpty()

    val primaryColor = MaterialTheme.colorScheme.primary
    val tertiaryColor = MaterialTheme.colorScheme.tertiary
    val errorColor = MaterialTheme.colorScheme.error
    val trackColor = MaterialTheme.colorScheme.surfaceContainerHigh

    val pulseScale by animateFloatAsState(
        targetValue = if (isListening) 1f + amplitude * 0.14f else 1f,
        animationSpec = spring(dampingRatio = 0.6f, stiffness = 420f),
        label = "mic_pulse"
    )

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.65f),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (status is DictationStatus.Error) {
                Surface(
                    onClick = {
                        onDismissError()
                        if (!hasMicPermission || !hasModel) onOpenSettings()
                    },
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "${status.message} (Tap to resolve)",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            } else if (partialText.isNotBlank()) {
                Text(
                    text = partialText,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(waveformHeight),
                contentAlignment = Alignment.Center
            ) {
                AcousticWaveformBars(
                    isActive = isListening,
                    amplitude = amplitude,
                    activeBrush = Brush.horizontalGradient(listOf(primaryColor, tertiaryColor)),
                    idleColor = trackColor,
                    modifier = Modifier.fillMaxSize()
                )

                val micContainerColor = if (isListening) errorColor else primaryColor
                val micContentColor = Color.White

                val micModifier = if (pushToTalkMode) {
                    Modifier
                        .size(micSize)
                        .scale(pulseScale)
                        .clip(CircleShape)
                        .background(micContainerColor)
                        .pointerInput(hasMicPermission, hasModel) {
                            detectTapGestures(
                                onPress = {
                                    onStartPushToTalk()
                                    tryAwaitRelease()
                                    onStopPushToTalk()
                                }
                            )
                        }
                        .testTag("ime_mic_button")
                } else {
                    Modifier
                        .size(micSize)
                        .scale(pulseScale)
                        .testTag("ime_mic_button")
                }

                if (pushToTalkMode) {
                    Box(
                        modifier = micModifier,
                        contentAlignment = Alignment.Center
                    ) {
                        MicInnerIcon(isListening = isListening, isLoading = isLoading, tint = micContentColor)
                    }
                } else {
                    FilledTonalIconButton(
                        onClick = {
                            if (!hasMicPermission || !hasModel) {
                                onOpenSettings()
                            } else {
                                onToggleMic()
                            }
                        },
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = micContainerColor,
                            contentColor = micContentColor
                        ),
                        modifier = micModifier
                    ) {
                        MicInnerIcon(isListening = isListening, isLoading = isLoading, tint = micContentColor)
                    }
                }
            }
        }
    }
}

@Composable
private fun MicInnerIcon(isListening: Boolean, isLoading: Boolean, tint: Color) {
    AnimatedContent(targetState = Triple(isLoading, isListening, Unit), label = "mic_icon") { (loading, listening, _) ->
        when {
            loading -> CircularProgressIndicator(
                color = tint,
                strokeWidth = 3.dp,
                modifier = Modifier.size(26.dp)
            )
            listening -> Icon(
                imageVector = Icons.Rounded.Stop,
                contentDescription = "Stop dictation",
                tint = tint,
                modifier = Modifier.size(30.dp)
            )
            else -> Icon(
                imageVector = Icons.Rounded.Mic,
                contentDescription = "Start voice dictation",
                tint = tint,
                modifier = Modifier.size(30.dp)
            )
        }
    }
}

@Composable
fun AcousticWaveformBars(
    isActive: Boolean,
    amplitude: Float,
    activeBrush: Brush,
    idleColor: Color,
    modifier: Modifier = Modifier
) {
    val infiniteTransition = rememberInfiniteTransition(label = "wave")
    val phase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2f * Math.PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "wave_phase"
    )

    Canvas(modifier = modifier) {
        val barCount = 28
        val gap = 6.dp.toPx()
        val totalGap = gap * (barCount - 1)
        val barWidth = ((size.width - totalGap) / barCount).coerceAtLeast(3.dp.toPx())
        val centerY = size.height / 2f
        val maxHalfHeight = size.height * 0.42f

        for (i in 0 until barCount) {
            val normPos = (i.toFloat() / (barCount - 1)) * 2f - 1f
            val centerFade = 1f - (normPos * normPos * 0.55f)
            val wave = if (isActive) {
                val harmonic = (sin(phase + i * 0.55f) + 1f) * 0.5f
                (0.14f + amplitude * (0.45f + 0.55f * harmonic)) * centerFade
            } else {
                0.09f * centerFade
            }
            val halfH = (maxHalfHeight * wave).coerceAtLeast(4.dp.toPx())
            val left = i * (barWidth + gap)
            drawRoundRect(
                brush = if (isActive) activeBrush else androidx.compose.ui.graphics.SolidColor(idleColor),
                topLeft = Offset(left, centerY - halfH),
                size = Size(barWidth, halfH * 2f),
                cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f)
            )
        }
    }
}

@Composable
private fun ImeKeyButton(
    onClick: () -> Unit,
    height: Dp,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    containerColor: Color,
    contentColor: Color = MaterialTheme.colorScheme.onSurface,
    content: @Composable () -> Unit
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(12.dp),
        color = if (enabled) containerColor else containerColor.copy(alpha = 0.45f),
        contentColor = if (enabled) contentColor else contentColor.copy(alpha = 0.38f),
        modifier = modifier.height(height)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.fillMaxSize()
        ) {
            content()
        }
    }
}
