package com.example.captions

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Minimize
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.AudioCaptureSource
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun CaptionOverlayRoot(
    state: CaptionOverlayState,
    onStartFromPrompt: () -> Unit,
    onDismissPrompt: () -> Unit,
    onSwitchDialect: () -> Unit,
    onClearSession: () -> Unit,
    onCopy: () -> Unit,
    onOpenHistory: () -> Unit,
    onToggleMinimize: () -> Unit,
    onStopAndSave: () -> Unit,
    onDragDelta: (dx: Float, dy: Float) -> Unit
) {
    AnimatedContent(
        targetState = state.mode,
        label = "caption_overlay_mode"
    ) { mode ->
        when (mode) {
            OverlayMode.Hidden -> Spacer(modifier = Modifier.size(0.dp))
            OverlayMode.PromptPill -> PromptPillOverlay(
                appLabel = state.activeApp.displayName,
                hasSpecificApp = state.activeApp.packageName.isNotBlank(),
                onStart = onStartFromPrompt,
                onDismiss = onDismissPrompt,
                onDragDelta = onDragDelta
            )
            OverlayMode.CapturingExpanded -> ExpandedCaptionCardOverlay(
                state = state,
                onSwitchDialect = onSwitchDialect,
                onClearSession = onClearSession,
                onCopy = onCopy,
                onOpenHistory = onOpenHistory,
                onMinimize = onToggleMinimize,
                onStopAndSave = onStopAndSave,
                onDragDelta = onDragDelta
            )
            OverlayMode.CapturingMinimized -> MinimizedBubbleOverlay(
                state = state,
                onExpand = onToggleMinimize,
                onStopAndSave = onStopAndSave,
                onDragDelta = onDragDelta
            )
        }
    }
}

@Composable
private fun PromptPillOverlay(
    appLabel: String,
    hasSpecificApp: Boolean,
    onStart: () -> Unit,
    onDismiss: () -> Unit,
    onDragDelta: (Float, Float) -> Unit
) {
    val label = if (hasSpecificApp) {
        "$appLabel • Transcribe"
    } else {
        stringResource(R.string.captions_prompt_label)
    }

    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.96f),
        shadowElevation = 8.dp,
        tonalElevation = 6.dp,
        modifier = Modifier
            .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.3f), CircleShape)
            .pointerInput(Unit) {
                detectDragGestures { change, dragAmount ->
                    change.consume()
                    onDragDelta(dragAmount.x, dragAmount.y)
                }
            }
            .testTag("overlay_prompt_pill")
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = 6.dp, end = 2.dp, top = 2.dp, bottom = 2.dp)
        ) {
            Surface(
                onClick = onStart,
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("overlay_prompt_start_button")
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.GraphicEq,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("overlay_prompt_dismiss_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Dismiss transcription prompt",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
private fun ExpandedCaptionCardOverlay(
    state: CaptionOverlayState,
    onSwitchDialect: () -> Unit,
    onClearSession: () -> Unit,
    onCopy: () -> Unit,
    onOpenHistory: () -> Unit,
    onMinimize: () -> Unit,
    onStopAndSave: () -> Unit,
    onDragDelta: (Float, Float) -> Unit
) {
    val scrollState = rememberScrollState()
    val visibleGroups = remember(state.speechGroups) {
        state.speechGroups.filter { !it.isEmpty }
    }
    LaunchedEffect(state.fullText, visibleGroups.size) {
        scrollState.animateScrollTo(scrollState.maxValue)
    }

    val pulseSize by animateDpAsState(
        targetValue = (8 + (state.amplitude * 6f).toInt()).dp,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "pulse_dot"
    )

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.95f),
        shadowElevation = 12.dp,
        tonalElevation = 6.dp,
        modifier = Modifier
            .widthIn(min = 290.dp, max = 384.dp)
            .fillMaxWidth()
            .border(
                width = 1.dp,
                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.28f),
                shape = RoundedCornerShape(22.dp)
            )
            .testTag("overlay_expanded_card")
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Draggable Header Bar
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.78f))
                    .pointerInput(Unit) {
                        detectDragGestures { change, dragAmount ->
                            change.consume()
                            onDragDelta(dragAmount.x, dragAmount.y)
                        }
                    }
                    .padding(start = 10.dp, end = 2.dp, top = 2.dp, bottom = 2.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Surface(
                        onClick = onSwitchDialect,
                        enabled = state.canSwitchDialect,
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("overlay_dialect_switch")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            if (state.isDetectingLanguage) {
                                CircularProgressIndicator(
                                    strokeWidth = 1.8.dp,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(12.dp)
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.SwapHoriz,
                                    contentDescription = "Switch dialect A/B",
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                            Text(
                                text = state.detectedDialect?.shortCode ?: "A/B",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = if (state.audioSource == AudioCaptureSource.INTERNAL) {
                            MaterialTheme.colorScheme.secondaryContainer
                        } else {
                            MaterialTheme.colorScheme.tertiaryContainer
                        }
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                        ) {
                            Icon(
                                imageVector = if (state.audioSource == AudioCaptureSource.INTERNAL) {
                                    Icons.Rounded.VolumeUp
                                } else {
                                    Icons.Rounded.Mic
                                },
                                contentDescription = null,
                                tint = if (state.audioSource == AudioCaptureSource.INTERNAL) {
                                    MaterialTheme.colorScheme.onSecondaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onTertiaryContainer
                                },
                                modifier = Modifier.size(12.dp)
                            )
                            Text(
                                text = if (state.audioSource == AudioCaptureSource.INTERNAL) {
                                    stringResource(R.string.captions_source_internal)
                                } else {
                                    stringResource(R.string.captions_source_mic)
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = if (state.audioSource == AudioCaptureSource.INTERNAL) {
                                    MaterialTheme.colorScheme.onSecondaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onTertiaryContainer
                                }
                            )
                        }
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onClearSession,
                        enabled = visibleGroups.isNotEmpty(),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("overlay_clear_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteSweep,
                            contentDescription = "Save and clear popup text",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    IconButton(
                        onClick = onCopy,
                        enabled = visibleGroups.isNotEmpty(),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("overlay_copy_button")
                    ) {
                        Icon(
                            imageVector = if (state.copiedFlash) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                            contentDescription = "Copy caption transcript",
                            tint = if (state.copiedFlash) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.size(17.dp)
                        )
                    }
                    IconButton(
                        onClick = onOpenHistory,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("overlay_history_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.History,
                            contentDescription = "Open transcript history",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    IconButton(
                        onClick = onMinimize,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("overlay_minimize_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Minimize,
                            contentDescription = "Minimize caption popup",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    IconButton(
                        onClick = onStopAndSave,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("overlay_close_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Stop and save caption",
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            // Grouped Live Caption Viewport
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 84.dp, max = 216.dp)
                    .padding(horizontal = 12.dp, vertical = 10.dp)
                    .verticalScroll(scrollState),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                when {
                    state.errorMessage != null -> {
                        Text(
                            text = state.errorMessage,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                    visibleGroups.isEmpty() -> {
                        Text(
                            text = state.statusMessage
                                ?: if (state.isDetectingLanguage) {
                                    stringResource(R.string.captions_detecting)
                                } else {
                                    "Listening to ${state.activeApp.displayName}…"
                                },
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 8.dp, horizontal = 4.dp)
                        )
                    }
                    else -> {
                        visibleGroups.forEach { group ->
                            SpeechGroupBubble(group = group)
                        }
                    }
                }
            }

            // Status Footer
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.45f))
                    .padding(horizontal = 14.dp, vertical = 6.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(pulseSize)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.error)
                    )
                    AnimatedVisibility(visible = state.copiedFlash) {
                        Text(
                            text = stringResource(R.string.captions_copied),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    if (!state.copiedFlash) {
                        val footerStatus = state.statusMessage
                            ?: if (state.isDetectingLanguage) {
                                stringResource(R.string.captions_detecting)
                            } else {
                                state.activeApp.displayName
                            }
                        Text(
                            text = footerStatus,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Text(
                    text = "${formatDuration(state.elapsedSeconds)} • ${visibleGroups.size}g • ${state.wordCount}w",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun SpeechGroupBubble(group: SpeechGroup) {
    val timeLabel = remember(group.startedAtMillis) {
        formatClockTime(group.startedAtMillis)
    }
    val committedColor = MaterialTheme.colorScheme.onSurface
    val composingColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.56f)

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.72f),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("overlay_speech_group_${group.id}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 7.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${group.appLabel} • ${group.langCode.substringBefore('-').uppercase()}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = timeLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            val dir = if (group.isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr
            CompositionLocalProvider(LocalLayoutDirection provides dir) {
                Text(
                    text = buildAnnotatedString {
                        withStyle(SpanStyle(color = committedColor)) {
                            append(group.committedText)
                        }
                        if (group.composingText.isNotEmpty()) {
                            withStyle(SpanStyle(color = composingColor)) {
                                append(group.composingText)
                            }
                        }
                    },
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MinimizedBubbleOverlay(
    state: CaptionOverlayState,
    onExpand: () -> Unit,
    onStopAndSave: () -> Unit,
    onDragDelta: (Float, Float) -> Unit
) {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.96f),
        shadowElevation = 10.dp,
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f), CircleShape)
            .clip(CircleShape)
            .pointerInput(Unit) {
                detectDragGestures { change, dragAmount ->
                    change.consume()
                    onDragDelta(dragAmount.x, dragAmount.y)
                }
            }
            .combinedClickable(
                onClick = onExpand,
                onLongClick = onStopAndSave
            )
            .testTag("overlay_minimized_bubble")
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.error)
            )
            Text(
                text = state.detectedDialect?.shortCode ?: "CC",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onPrimaryContainer
            )
        }
    }
}

fun formatDuration(seconds: Int): String {
    val safe = seconds.coerceAtLeast(0)
    val mins = safe / 60
    val secs = safe % 60
    return String.format(Locale.US, "%02d:%02d", mins, secs)
}

fun formatClockTime(millis: Long): String {
    if (millis <= 0L) return ""
    return SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(millis))
}
