package com.example.captions

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Remove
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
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
    cardWidth: Dp = 360.dp,
    viewportHeight: Dp = 156.dp,
    onStartFromPrompt: () -> Unit,
    onDismissPrompt: () -> Unit,
    onSwitchDialect: () -> Unit,
    onClearSession: () -> Unit,
    onCopy: () -> Unit,
    onOpenHistory: () -> Unit,
    onTogglePause: () -> Unit = {},
    onToggleMinimize: () -> Unit,
    onStopAndSave: () -> Unit,
    onDragDelta: (dx: Float, dy: Float) -> Unit,
    onResizeDelta: (dx: Float, dy: Float) -> Unit = { _, _ -> }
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
                cardWidth = cardWidth,
                viewportHeight = viewportHeight,
                onSwitchDialect = onSwitchDialect,
                onClearSession = onClearSession,
                onCopy = onCopy,
                onOpenHistory = onOpenHistory,
                onTogglePause = onTogglePause,
                onMinimize = onToggleMinimize,
                onStopAndSave = onStopAndSave,
                onDragDelta = onDragDelta,
                onResizeDelta = onResizeDelta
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
    cardWidth: Dp,
    viewportHeight: Dp,
    onSwitchDialect: () -> Unit,
    onClearSession: () -> Unit,
    onCopy: () -> Unit,
    onOpenHistory: () -> Unit,
    onTogglePause: () -> Unit,
    onMinimize: () -> Unit,
    onStopAndSave: () -> Unit,
    onDragDelta: (Float, Float) -> Unit,
    onResizeDelta: (Float, Float) -> Unit
) {
    val listState = rememberLazyListState()
    val visibleGroups = remember(state.speechGroups) {
        state.speechGroups.filter { !it.isEmpty }
    }
    val tailTextLen = visibleGroups.lastOrNull()?.fullText?.length ?: 0
    LaunchedEffect(visibleGroups.size) {
        if (visibleGroups.isNotEmpty()) {
            listState.animateScrollToItem(visibleGroups.lastIndex)
        }
    }
    LaunchedEffect(tailTextLen) {
        if (visibleGroups.isNotEmpty()) {
            listState.scrollToItem(visibleGroups.lastIndex, scrollOffset = Int.MAX_VALUE / 2)
        }
    }

    val pulseSize by animateDpAsState(
        targetValue = if (state.isPaused) 8.dp else (8 + (state.amplitude * 6f).toInt()).dp,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "pulse_dot"
    )

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = 12.dp,
        tonalElevation = 6.dp,
        modifier = Modifier
            .padding(horizontal = 8.dp)
            .width(cardWidth)
            .border(
                width = 1.dp,
                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f),
                shape = RoundedCornerShape(22.dp)
            )
            .testTag("overlay_expanded_card")
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Draggable Header Bar (Dialect switch on left, 5 actions on right)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .pointerInput(Unit) {
                        detectDragGestures { change, dragAmount ->
                            change.consume()
                            onDragDelta(dragAmount.x, dragAmount.y)
                        }
                    }
                    .padding(start = 10.dp, end = 2.dp, top = 2.dp, bottom = 2.dp)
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
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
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
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onTogglePause,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("overlay_pause_button")
                    ) {
                        Icon(
                            imageVector = if (state.isPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                            contentDescription = if (state.isPaused) "Resume captions" else "Pause captions",
                            tint = if (state.isPaused) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.size(19.dp)
                        )
                    }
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
                            imageVector = Icons.Rounded.Remove,
                            contentDescription = "Minimize caption popup",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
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

            // Grouped Live Caption Viewport (LazyColumn avoids laying out all history on each partial update)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(viewportHeight)
            ) {
                when {
                    state.errorMessage != null -> {
                        Text(
                            text = state.errorMessage,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                        )
                    }
                    visibleGroups.isEmpty() -> {
                        Text(
                            text = state.statusMessage
                                ?: if (state.isPaused) {
                                    "Captions paused — tap Play to resume"
                                } else if (state.isDetectingLanguage) {
                                    stringResource(R.string.captions_detecting)
                                } else {
                                    "Listening to ${state.activeApp.displayName}…"
                                },
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 18.dp)
                        )
                    }
                    else -> {
                        LazyColumn(
                            state = listState,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            items(visibleGroups, key = { it.id }) { group ->
                                SpeechGroupBubble(group = group)
                            }
                        }
                    }
                }
            }

            // Status Footer + Bottom-Right Resize Grip
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .padding(start = 12.dp, end = 0.dp, top = 0.dp, bottom = 0.dp)
            ) {
                Box(
                    modifier = Modifier.size(14.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(pulseSize)
                            .clip(CircleShape)
                            .background(
                                if (state.isPaused) MaterialTheme.colorScheme.outline
                                else MaterialTheme.colorScheme.error
                            )
                    )
                }

                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = if (state.audioSource == AudioCaptureSource.INTERNAL) {
                        MaterialTheme.colorScheme.secondaryContainer
                    } else {
                        MaterialTheme.colorScheme.tertiaryContainer
                    }
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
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
                            modifier = Modifier.size(11.dp)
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
                            },
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }

                Box(modifier = Modifier.weight(1f)) {
                    if (state.copiedFlash) {
                        Text(
                            text = stringResource(R.string.captions_copied),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            softWrap = false
                        )
                    } else {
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

                if (state.isAutoThrottled) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.tertiaryContainer
                    ) {
                        Text(
                            text = "B1",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                        )
                    }
                }

                Text(
                    text = "${formatDuration(state.elapsedSeconds)} • ${visibleGroups.size}g • ${state.wordCount}w",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false
                )

                ResizeCornerGrip(onResizeDelta = onResizeDelta)
            }
        }
    }
}

@Composable
private fun ResizeCornerGrip(onResizeDelta: (Float, Float) -> Unit) {
    val gripColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
    Box(
        contentAlignment = Alignment.BottomEnd,
        modifier = Modifier
            .size(48.dp)
            .semantics { contentDescription = "Drag to resize caption popup" }
            .pointerInput(Unit) {
                detectDragGestures { change, dragAmount ->
                    change.consume()
                    onResizeDelta(dragAmount.x, dragAmount.y)
                }
            }
            .testTag("overlay_resize_handle")
    ) {
        Canvas(
            modifier = Modifier
                .padding(end = 9.dp, bottom = 9.dp)
                .size(14.dp)
        ) {
            val stroke = 2.dp.toPx()
            // Outer diagonal line
            drawLine(
                color = gripColor,
                start = Offset(size.width * 0.2f, size.height),
                end = Offset(size.width, size.height * 0.2f),
                strokeWidth = stroke,
                cap = StrokeCap.Round
            )
            // Inner diagonal line
            drawLine(
                color = gripColor,
                start = Offset(size.width * 0.6f, size.height),
                end = Offset(size.width, size.height * 0.6f),
                strokeWidth = stroke,
                cap = StrokeCap.Round
            )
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
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${group.appLabel} • ${group.langCode.substringBefore('-').uppercase()}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = timeLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false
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
