package com.example.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.data.LanguageVariant
import com.example.data.TinyAsrModelPack
import com.example.recorder.AudioRecordingEntry
import com.example.recorder.AudioRecordingsCodec
import com.example.recorder.PlaybackUiState
import com.example.recorder.RecorderPhase
import com.example.recorder.RecordingSource
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RecordingDetailPane(
    entry: AudioRecordingEntry,
    playback: PlaybackUiState,
    recorderPhase: RecorderPhase,
    downloadedPacks: List<TinyAsrModelPack>,
    onTogglePlay: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onSkipBy: (Long) -> Unit,
    onCycleSpeed: () -> Unit,
    onReTranscribe: (TinyAsrModelPack, LanguageVariant) -> Unit,
    onCancelReTranscribe: () -> Unit,
    onRename: (String) -> Unit,
    onSaveManualText: (String) -> Unit,
    onCopyText: () -> Unit,
    onShareAudio: () -> Unit,
    onShareText: () -> Unit,
    onShareTxtFile: () -> Unit,
    onShareSrt: () -> Unit = {},
    onShareVtt: () -> Unit = {},
    onDelete: () -> Unit,
    onClose: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val isThisActive = playback.activeRecordingId == entry.id
    val isPlaying = isThisActive && playback.isPlaying
    val currentPosMs = if (isThisActive) playback.positionMs else 0L
    val totalMs = (if (isThisActive && playback.durationMs > 0L) playback.durationMs else entry.durationMs)
        .coerceAtLeast(1L)
    val isReTranscribingThis = recorderPhase is RecorderPhase.ReTranscribing &&
        recorderPhase.recordingId == entry.id
    val activeSegmentIndex = remember(entry.segments, currentPosMs, isThisActive) {
        if (isThisActive && entry.manualTextOverride.isNullOrBlank()) {
            AudioRecordingsCodec.findActiveSegmentIndex(entry.segments, currentPosMs)
        } else -1
    }

    var showRenameDialog by remember { mutableStateOf(false) }
    var showDeleteDialog by remember { mutableStateOf(false) }
    var showTranscribeDialog by remember { mutableStateOf(false) }
    var showOverwriteWarningDialog by remember { mutableStateOf(false) }
    var showShareDialog by remember { mutableStateOf(false) }
    var isEditingText by remember { mutableStateOf(false) }
    var draftText by remember(entry.id, entry.fullText) { mutableStateOf(entry.fullText) }

    val segmentListState = rememberLazyListState()
    LaunchedEffect(activeSegmentIndex) {
        if (activeSegmentIndex >= 0 && !isEditingText) {
            segmentListState.animateScrollToItem(activeSegmentIndex)
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Header Row
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = entry.title,
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${sourceLabel(entry.source)} • ${entry.langLabel} • ${AudioRecordingsCodec.formatFileSize(entry.fileSizeBytes)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(
                onClick = { showRenameDialog = true },
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("recording_rename_button")
            ) {
                Icon(Icons.Rounded.Edit, contentDescription = "Rename recording")
            }
            if (onClose != null) {
                IconButton(
                    onClick = onClose,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("recording_detail_close_button")
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close player")
                }
            }
        }

        // Player Card
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                WaveformPreviewBar(
                    peaks = entry.waveformPeaks,
                    progress = (currentPosMs.toFloat() / totalMs.toFloat()).coerceIn(0f, 1f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                )

                Slider(
                    value = (currentPosMs.toFloat() / totalMs.toFloat()).coerceIn(0f, 1f),
                    onValueChange = { frac -> onSeekTo((frac * totalMs).toLong()) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("recording_seek_slider")
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = AudioRecordingsCodec.formatTimestampMs(currentPosMs),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = AudioRecordingsCodec.formatTimestampMs(totalMs),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AssistChip(
                        onClick = onCycleSpeed,
                        label = {
                            Text(
                                text = formatSpeed(playback.speed),
                                maxLines = 1,
                                softWrap = false
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Speed,
                                contentDescription = "Playback speed",
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("recording_speed_chip")
                    )

                    IconButton(
                        onClick = { onSkipBy(-10_000L) },
                        enabled = isThisActive,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("recording_skip_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Replay10,
                            contentDescription = "Skip back 10 seconds"
                        )
                    }

                    FilledIconButton(
                        onClick = onTogglePlay,
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        modifier = Modifier
                            .size(56.dp)
                            .testTag("recording_play_pause_button")
                    ) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (isPlaying) "Pause playback" else "Play recording",
                            modifier = Modifier.size(28.dp)
                        )
                    }

                    IconButton(
                        onClick = { onSkipBy(10_000L) },
                        enabled = isThisActive,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("recording_skip_forward_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Forward10,
                            contentDescription = "Skip forward 10 seconds"
                        )
                    }

                    IconButton(
                        onClick = { showShareDialog = true },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("recording_share_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Share,
                            contentDescription = "Share audio or transcript"
                        )
                    }
                }
            }
        }

        // Re-transcribe progress if active for this recording
        if (isReTranscribingThis) {
            val pct = (recorderPhase.progress * 100).toInt()
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Transcribing in ${recorderPhase.langLabel}… $pct%",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        TextButton(onClick = onCancelReTranscribe) {
                            Text("Cancel")
                        }
                    }
                    LinearProgressIndicator(
                        progress = { recorderPhase.progress },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        // Action Bar
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            FilledTonalButton(
                onClick = {
                    if (!entry.manualTextOverride.isNullOrBlank()) {
                        showOverwriteWarningDialog = true
                    } else {
                        showTranscribeDialog = true
                    }
                },
                enabled = downloadedPacks.isNotEmpty() && recorderPhase is RecorderPhase.Idle,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("recording_retranscribe_button")
            ) {
                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.size(6.dp))
                Text(if (entry.fullText.isBlank()) "Transcribe" else "Re-Transcribe")
            }

            OutlinedButton(
                onClick = onCopyText,
                enabled = entry.fullText.isNotBlank(),
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("recording_copy_button")
            ) {
                Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.size(6.dp))
                Text("Copy")
            }

            OutlinedButton(
                onClick = {
                    if (isEditingText) {
                        onSaveManualText(draftText)
                        isEditingText = false
                    } else {
                        draftText = entry.fullText
                        isEditingText = true
                    }
                },
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("recording_edit_text_button")
            ) {
                Icon(
                    imageVector = if (isEditingText) Icons.Rounded.Save else Icons.Rounded.Edit,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.size(6.dp))
                Text(if (isEditingText) "Save Text" else "Edit")
            }

            TextButton(
                onClick = { showDeleteDialog = true },
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("recording_delete_button")
            ) {
                Icon(Icons.Rounded.DeleteOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.size(4.dp))
                Text("Delete")
            }
        }

        // Synced Transcript Section
        Text(
            text = if (entry.segments.isNotEmpty() && entry.manualTextOverride.isNullOrBlank()) {
                "Synced Transcript (tap any line to jump)"
            } else {
                "Transcript"
            },
            style = MaterialTheme.typography.titleMedium
        )

        val dir = if (entry.isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr
        CompositionLocalProvider(LocalLayoutDirection provides dir) {
            if (isEditingText) {
                OutlinedTextField(
                    value = draftText,
                    onValueChange = { draftText = it },
                    minLines = 5,
                    maxLines = 10,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("recording_edit_text_field")
                )
            } else if (entry.segments.isNotEmpty() && entry.manualTextOverride.isNullOrBlank()) {
                LazyColumn(
                    state = segmentListState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 120.dp, max = 300.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    itemsIndexed(entry.segments, key = { _, seg -> seg.id }) { idx, seg ->
                        val isActive = idx == activeSegmentIndex
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (isActive) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerLow
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .clickable { onSeekTo(seg.startMs) }
                                .testTag("recording_segment_$idx")
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = AudioRecordingsCodec.formatTimestampMs(seg.startMs),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium,
                                    color = if (isActive) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                                Text(
                                    text = seg.text,
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (isActive) {
                                        MaterialTheme.colorScheme.onPrimaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    }
                                )
                            }
                        }
                    }
                }
            } else if (entry.fullText.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = entry.fullText,
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            } else {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = if (downloadedPacks.isEmpty()) {
                            "Download a language pack in Models to transcribe this recording offline."
                        } else {
                            "No transcript yet. Tap Transcribe above to generate synced text."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            }
        }
    }

    if (showRenameDialog) {
        var titleDraft by remember { mutableStateOf(entry.title) }
        AlertDialog(
            onDismissRequest = { showRenameDialog = false },
            title = { Text("Rename Recording") },
            text = {
                OutlinedTextField(
                    value = titleDraft,
                    onValueChange = { titleDraft = it },
                    label = { Text("Title") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onRename(titleDraft)
                        showRenameDialog = false
                    },
                    enabled = titleDraft.isNotBlank()
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { showRenameDialog = false }) { Text("Cancel") }
            }
        )
    }

    if (showDeleteDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteDialog = false },
            title = { Text("Delete Recording?") },
            text = { Text("This permanently deletes the audio file and its saved transcript from your device.") },
            confirmButton = {
                Button(
                    onClick = {
                        showDeleteDialog = false
                        onDelete()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteDialog = false }) { Text("Cancel") }
            }
        )
    }

    if (showOverwriteWarningDialog) {
        AlertDialog(
            onDismissRequest = { showOverwriteWarningDialog = false },
            title = { Text("Replace Edited Transcript?") },
            text = { Text("You have manually edited this transcript. Re-transcribing will overwrite your edits with a fresh offline pass.") },
            confirmButton = {
                Button(
                    onClick = {
                        showOverwriteWarningDialog = false
                        showTranscribeDialog = true
                    },
                    modifier = Modifier.testTag("recording_confirm_overwrite_button")
                ) {
                    Text("Continue")
                }
            },
            dismissButton = {
                TextButton(onClick = { showOverwriteWarningDialog = false }) { Text("Cancel") }
            }
        )
    }

    if (showTranscribeDialog) {
        AlertDialog(
            onDismissRequest = { showTranscribeDialog = false },
            title = { Text("Choose Language Pack") },
            text = {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 320.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    downloadedPacks.forEach { pack ->
                        itemsIndexed(pack.variants) { _, variant ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable {
                                        showTranscribeDialog = false
                                        onReTranscribe(pack, variant)
                                    }
                            ) {
                                Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                                    Text(variant.label, style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        pack.displayName,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showTranscribeDialog = false }) { Text("Close") }
            }
        )
    }

    if (showShareDialog) {
        AlertDialog(
            onDismissRequest = { showShareDialog = false },
            title = { Text("Share Recording") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ShareOptionRow(
                        icon = Icons.Rounded.AudioFile,
                        label = "Share Audio (.wav)",
                        subtitle = AudioRecordingsCodec.formatFileSize(entry.fileSizeBytes),
                        enabled = true,
                        onClick = {
                            showShareDialog = false
                            onShareAudio()
                        }
                    )
                    ShareOptionRow(
                        icon = Icons.Rounded.ContentCopy,
                        label = "Share Transcript Text",
                        subtitle = "${entry.wordCount} words",
                        enabled = entry.fullText.isNotBlank(),
                        onClick = {
                            showShareDialog = false
                            onShareText()
                        }
                    )
                    ShareOptionRow(
                        icon = Icons.Rounded.Description,
                        label = "Share Timestamped File (.txt)",
                        subtitle = "Includes segment timestamps",
                        enabled = entry.fullText.isNotBlank(),
                        onClick = {
                            showShareDialog = false
                            onShareTxtFile()
                        }
                    )
                    ShareOptionRow(
                        icon = Icons.Rounded.Subtitles,
                        label = "Share Subtitles (.srt)",
                        subtitle = "Standard video subtitle format",
                        enabled = entry.segments.isNotEmpty() || entry.fullText.isNotBlank(),
                        onClick = {
                            showShareDialog = false
                            onShareSrt()
                        }
                    )
                    ShareOptionRow(
                        icon = Icons.Rounded.Subtitles,
                        label = "Share WebVTT (.vtt)",
                        subtitle = "Web and HTML5 player captions",
                        enabled = entry.segments.isNotEmpty() || entry.fullText.isNotBlank(),
                        onClick = {
                            showShareDialog = false
                            onShareVtt()
                        }
                    )
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showShareDialog = false }) { Text("Close") }
            }
        )
    }
}

@Composable
private fun ShareOptionRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    subtitle: String,
    enabled: Boolean,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.titleSmall)
                Text(
                    subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
fun WaveformPreviewBar(
    peaks: List<Float>,
    progress: Float,
    modifier: Modifier = Modifier
) {
    val activeColor = MaterialTheme.colorScheme.primary
    val inactiveColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
    val bars = remember(peaks) {
        if (peaks.isEmpty()) List(42) { idx -> 0.16f + ((idx * 7) % 10) * 0.03f } else peaks
    }
    Canvas(modifier = modifier) {
        val count = bars.size.coerceAtLeast(1)
        val gap = 2.dp.toPx()
        val barWidth = ((size.width - gap * (count - 1)) / count).coerceAtLeast(2.dp.toPx())
        val centerY = size.height / 2f
        val progressIndex = (progress.coerceIn(0f, 1f) * count).toInt()
        for (i in 0 until count) {
            val h = (bars[i].coerceIn(0.08f, 1f) * size.height * 0.88f).coerceAtLeast(4.dp.toPx())
            val x = i * (barWidth + gap)
            drawRoundRect(
                color = if (i <= progressIndex && progress > 0f) activeColor else inactiveColor,
                topLeft = Offset(x, centerY - h / 2f),
                size = Size(barWidth, h),
                cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f)
            )
        }
    }
}

fun sourceLabel(source: RecordingSource): String = when (source) {
    RecordingSource.MIC -> "MIC"
    RecordingSource.INTERNAL -> "INTERNAL"
    RecordingSource.IMPORT -> "IMPORT"
}

fun sourceIcon(source: RecordingSource) = when (source) {
    RecordingSource.MIC -> Icons.Rounded.Mic
    RecordingSource.INTERNAL -> Icons.Rounded.VolumeUp
    RecordingSource.IMPORT -> Icons.Rounded.AudioFile
}

private fun formatSpeed(speed: Float): String {
    val s = String.format(Locale.US, "%.2f", speed).trimEnd('0').trimEnd('.')
    return "${s}×"
}
