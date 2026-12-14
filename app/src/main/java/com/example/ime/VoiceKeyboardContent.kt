package com.example.ime

import android.view.HapticFeedbackConstants
import android.view.inputmethod.EditorInfo
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.automirrored.rounded.KeyboardReturn
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SpaceBar
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.asr.DictationStatus
import com.example.data.LanguageVariant
import com.example.data.TinyAsrModelPack
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.sin

@Composable
fun VoiceKeyboardContent(
    status: DictationStatus,
    activePack: TinyAsrModelPack?,
    activeVariant: LanguageVariant?,
    canUndo: Boolean,
    hapticsEnabled: Boolean,
    pushToTalkMode: Boolean,
    imeAction: Int,
    hasMicPermission: Boolean,
    onToggleMic: () -> Unit,
    onStartPushToTalk: () -> Unit,
    onStopPushToTalk: () -> Unit,
    onCycleLanguage: () -> Unit,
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
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Top utility strip: Language switcher chip + Status + Settings
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Surface(
                        onClick = {
                            haptic()
                            onCycleLanguage()
                        },
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("ime_language_chip")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Tune,
                                contentDescription = "Switch TinyASR language",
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
                            if (activeVariant?.isRtl == true) {
                                Text(
                                    text = "RTL",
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
                        pushToTalk = pushToTalkMode
                    )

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

                // Center Voice Dictation Canvas + Mic Trigger
                VoiceDictationCenter(
                    status = status,
                    hasMicPermission = hasMicPermission,
                    hasModel = activePack != null,
                    pushToTalkMode = pushToTalkMode,
                    onToggleMic = {
                        haptic()
                        onToggleMic()
                    },
                    onStartPushToTalk = {
                        haptic()
                        onStartPushToTalk()
                    },
                    onStopPushToTalk = {
                        haptic()
                        onStopPushToTalk()
                    },
                    onOpenSettings = onOpenSettings,
                    onDismissError = onDismissError
                )

                // Bottom Ergonomic Edit Key Dock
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
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier
                            .weight(1.15f)
                            .height(48.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .pointerInput(Unit) {
                                coroutineScope {
                                    awaitEachGesture {
                                        awaitFirstDown(requireUnconsumed = false)
                                        haptic()
                                        onBackspace()
                                        val repeatJob = launch {
                                            delay(380L)
                                            while (true) {
                                                haptic()
                                                onBackspace()
                                                delay(75L)
                                            }
                                        }
                                        waitForUpOrCancellation()
                                        repeatJob.cancel()
                                    }
                                }
                            }
                            .testTag("ime_backspace_key")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.Backspace,
                                contentDescription = "Backspace",
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(20.dp)
                            )
                        }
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
private fun StatusBadge(
    status: DictationStatus,
    hasMicPermission: Boolean,
    hasModel: Boolean,
    pushToTalk: Boolean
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
        overflow = TextOverflow.Ellipsis
    )
}

@Composable
private fun VoiceDictationCenter(
    status: DictationStatus,
    hasMicPermission: Boolean,
    hasModel: Boolean,
    pushToTalkMode: Boolean,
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
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.65f),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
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
                    .height(84.dp),
                contentAlignment = Alignment.Center
            ) {
                AcousticWaveformBars(
                    isActive = isListening,
                    amplitude = amplitude,
                    activeBrush = Brush.horizontalGradient(listOf(primaryColor, tertiaryColor)),
                    idleColor = trackColor,
                    modifier = Modifier.fillMaxSize()
                )

                val micContainerColor = when {
                    isListening -> errorColor
                    else -> primaryColor
                }
                val micContentColor = Color.White

                val micModifier = if (pushToTalkMode) {
                    Modifier
                        .size(72.dp)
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
                        .size(72.dp)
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
                modifier = Modifier.size(28.dp)
            )
            listening -> Icon(
                imageVector = Icons.Rounded.Stop,
                contentDescription = "Stop dictation",
                tint = tint,
                modifier = Modifier.size(32.dp)
            )
            else -> Icon(
                imageVector = Icons.Rounded.Mic,
                contentDescription = "Start voice dictation",
                tint = tint,
                modifier = Modifier.size(32.dp)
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
        modifier = modifier.height(48.dp)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.fillMaxSize()
        ) {
            content()
        }
    }
}
