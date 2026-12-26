package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.LanguageVariant
import com.example.data.ModelInstallState
import com.example.data.TinyAsrModelPack
import com.example.ime.AcousticWaveformBars
import com.example.recorder.AudioRecordingEntry
import com.example.recorder.AudioRecordingsCodec
import com.example.recorder.PlaybackUiState
import com.example.recorder.RecorderPhase
import com.example.recorder.RecorderSessionState
import com.example.recorder.RecordingSource
import java.text.DateFormat
import java.util.Date

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun RecorderScreen(
    recordings: List<AudioRecordingEntry>,
    recorderState: RecorderSessionState,
    playbackState: PlaybackUiState,
    allPacks: List<TinyAsrModelPack>,
    installStates: Map<String, ModelInstallState>,
    activeVariantLabel: String,
    hasMicPermission: Boolean,
    onRequestMicPermission: () -> Unit,
    onSelectSource: (RecordingSource) -> Unit,
    onStartRecord: () -> Unit,
    onPauseRecord: () -> Unit,
    onResumeRecord: () -> Unit,
    onStopAndSave: () -> Unit,
    onDiscardRecord: () -> Unit,
    onImportAudio: () -> Unit,
    onClearNotices: () -> Unit,
    onTogglePlay: (AudioRecordingEntry) -> Unit,
    onSeekTo: (Long) -> Unit,
    onSkipBy: (Long) -> Unit,
    onCycleSpeed: () -> Unit,
    onReTranscribe: (AudioRecordingEntry, TinyAsrModelPack, LanguageVariant) -> Unit,
    onCancelReTranscribe: () -> Unit,
    onRename: (String, String) -> Unit,
    onSaveManualText: (String, String) -> Unit,
    onCopyText: (AudioRecordingEntry) -> Unit,
    onShareAudio: (AudioRecordingEntry) -> Unit,
    onShareText: (AudioRecordingEntry) -> Unit,
    onShareTxtFile: (AudioRecordingEntry) -> Unit,
    onShareSrt: (AudioRecordingEntry) -> Unit = {},
    onShareVtt: (AudioRecordingEntry) -> Unit = {},
    onDelete: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var searchQuery by remember { mutableStateOf("") }
    var sourceFilter by remember { mutableStateOf<RecordingSource?>(null) }
    var selectedRecordingId by remember { mutableStateOf<String?>(null) }

    val downloadedPacks = remember(allPacks, installStates) {
        allPacks.filter { installStates[it.id] is ModelInstallState.Downloaded }
    }

    val filtered = remember(recordings, searchQuery, sourceFilter) {
        AudioRecordingsCodec.filterEntries(recordings, searchQuery, sourceFilter, langFilterCode = null)
    }

    val selectedEntry = remember(recordings, selectedRecordingId) {
        recordings.firstOrNull { it.id == selectedRecordingId }
    }

    LaunchedEffect(recordings, selectedRecordingId) {
        if (selectedRecordingId != null && selectedEntry == null) {
            selectedRecordingId = null
        }
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val useSplitPane = maxWidth >= 840.dp

        Row(modifier = Modifier.fillMaxSize()) {
            // Left / Primary Column: Studio Control + Library
            Box(
                modifier = Modifier
                    .weight(if (useSplitPane) 1.05f else 1f)
                    .fillMaxHeight(),
                contentAlignment = Alignment.TopCenter
            ) {
                LazyColumn(
                    modifier = Modifier
                        .widthIn(max = 720.dp)
                        .fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = stringResource(R.string.recorder_title),
                                    style = MaterialTheme.typography.headlineMedium
                                )
                                Text(
                                    text = stringResource(R.string.recorder_subtitle),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            FilledTonalButton(
                                onClick = onImportAudio,
                                enabled = recorderState.phase is RecorderPhase.Idle,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("recorder_import_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.FileUpload,
                                    contentDescription = "Import audio file",
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.size(6.dp))
                                Text(stringResource(R.string.recorder_import))
                            }
                        }
                    }

                    item {
                        RecorderStudioCard(
                            state = recorderState,
                            activeVariantLabel = activeVariantLabel,
                            hasMicPermission = hasMicPermission,
                            onRequestMicPermission = onRequestMicPermission,
                            onSelectSource = onSelectSource,
                            onStartRecord = onStartRecord,
                            onPauseRecord = onPauseRecord,
                            onResumeRecord = onResumeRecord,
                            onStopAndSave = onStopAndSave,
                            onDiscardRecord = onDiscardRecord,
                            onClearNotices = onClearNotices
                        )
                    }

                    // Importing progress card
                    if (recorderState.phase is RecorderPhase.Importing) {
                        item {
                            val pct = (recorderState.phase.progress * 100).toInt()
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = "Importing audio file… $pct%",
                                        style = MaterialTheme.typography.labelLarge
                                    )
                                    LinearProgressIndicator(
                                        progress = { recorderState.phase.progress },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }
                        }
                    }

                    if (recordings.isNotEmpty()) {
                        item {
                            OutlinedTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                placeholder = { Text(stringResource(R.string.recorder_search_hint)) },
                                leadingIcon = {
                                    Icon(Icons.Rounded.Search, contentDescription = null)
                                },
                                trailingIcon = {
                                    if (searchQuery.isNotEmpty()) {
                                        IconButton(onClick = { searchQuery = "" }) {
                                            Icon(Icons.Rounded.Close, contentDescription = "Clear search")
                                        }
                                    }
                                },
                                singleLine = true,
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("recorder_search_field")
                            )
                        }

                        item {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                FilterChip(
                                    selected = sourceFilter == null,
                                    onClick = { sourceFilter = null },
                                    label = { Text("All (${recordings.size})") }
                                )
                                FilterChip(
                                    selected = sourceFilter == RecordingSource.MIC,
                                    onClick = {
                                        sourceFilter = if (sourceFilter == RecordingSource.MIC) null else RecordingSource.MIC
                                    },
                                    label = { Text("Mic") },
                                    leadingIcon = {
                                        Icon(Icons.Rounded.Mic, contentDescription = null, modifier = Modifier.size(16.dp))
                                    }
                                )
                                FilterChip(
                                    selected = sourceFilter == RecordingSource.INTERNAL,
                                    onClick = {
                                        sourceFilter = if (sourceFilter == RecordingSource.INTERNAL) null else RecordingSource.INTERNAL
                                    },
                                    label = { Text("Internal") },
                                    leadingIcon = {
                                        Icon(Icons.Rounded.VolumeUp, contentDescription = null, modifier = Modifier.size(16.dp))
                                    }
                                )
                                FilterChip(
                                    selected = sourceFilter == RecordingSource.IMPORT,
                                    onClick = {
                                        sourceFilter = if (sourceFilter == RecordingSource.IMPORT) null else RecordingSource.IMPORT
                                    },
                                    label = { Text("Imported") },
                                    leadingIcon = {
                                        Icon(Icons.Rounded.AudioFile, contentDescription = null, modifier = Modifier.size(16.dp))
                                    }
                                )
                            }
                        }
                    }

                    if (filtered.isEmpty()) {
                        item {
                            EmptyRecordingsCard(
                                isFiltering = recordings.isNotEmpty(),
                                onStartRecord = onStartRecord,
                                onImportAudio = onImportAudio
                            )
                        }
                    } else {
                        items(filtered, key = { it.id }) { entry ->
                            val isActive = playbackState.activeRecordingId == entry.id
                            val isPlaying = isActive && playbackState.isPlaying
                            val progress = if (isActive && playbackState.durationMs > 0L) {
                                playbackState.positionMs.toFloat() / playbackState.durationMs.toFloat()
                            } else 0f

                            RecordingLibraryCard(
                                entry = entry,
                                isSelected = selectedRecordingId == entry.id,
                                isPlaying = isPlaying,
                                progress = progress,
                                onOpenDetail = { selectedRecordingId = entry.id },
                                onTogglePlay = { onTogglePlay(entry) }
                            )
                        }
                    }

                    item { Spacer(modifier = Modifier.height(12.dp)) }
                }
            }

            if (useSplitPane) {
                VerticalDivider()
                Box(
                    modifier = Modifier
                        .weight(0.95f)
                        .fillMaxHeight()
                        .background(MaterialTheme.colorScheme.surfaceContainerLowest),
                    contentAlignment = if (selectedEntry == null) Alignment.Center else Alignment.TopCenter
                ) {
                    if (selectedEntry != null) {
                        RecordingDetailPane(
                            entry = selectedEntry,
                            playback = playbackState,
                            recorderPhase = recorderState.phase,
                            downloadedPacks = downloadedPacks,
                            onTogglePlay = { onTogglePlay(selectedEntry) },
                            onSeekTo = onSeekTo,
                            onSkipBy = onSkipBy,
                            onCycleSpeed = onCycleSpeed,
                            onReTranscribe = { p, v -> onReTranscribe(selectedEntry, p, v) },
                            onCancelReTranscribe = onCancelReTranscribe,
                            onRename = { onRename(selectedEntry.id, it) },
                            onSaveManualText = { onSaveManualText(selectedEntry.id, it) },
                            onCopyText = { onCopyText(selectedEntry) },
                            onShareAudio = { onShareAudio(selectedEntry) },
                            onShareText = { onShareText(selectedEntry) },
                            onShareTxtFile = { onShareTxtFile(selectedEntry) },
                            onShareSrt = { onShareSrt(selectedEntry) },
                            onShareVtt = { onShareVtt(selectedEntry) },
                            onDelete = {
                                onDelete(selectedEntry.id)
                                selectedRecordingId = null
                            }
                        )
                    } else {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(24.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.GraphicEq,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.6f),
                                modifier = Modifier.size(48.dp)
                            )
                            Text(
                                text = "Select a recording to play & view synced text",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        // Mobile ModalBottomSheet for Player & Synced Transcript
        if (!useSplitPane && selectedEntry != null) {
            val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
            ModalBottomSheet(
                onDismissRequest = { selectedRecordingId = null },
                sheetState = sheetState
            ) {
                RecordingDetailPane(
                    entry = selectedEntry,
                    playback = playbackState,
                    recorderPhase = recorderState.phase,
                    downloadedPacks = downloadedPacks,
                    onTogglePlay = { onTogglePlay(selectedEntry) },
                    onSeekTo = onSeekTo,
                    onSkipBy = onSkipBy,
                    onCycleSpeed = onCycleSpeed,
                    onReTranscribe = { p, v -> onReTranscribe(selectedEntry, p, v) },
                    onCancelReTranscribe = onCancelReTranscribe,
                    onRename = { onRename(selectedEntry.id, it) },
                    onSaveManualText = { onSaveManualText(selectedEntry.id, it) },
                    onCopyText = { onCopyText(selectedEntry) },
                    onShareAudio = { onShareAudio(selectedEntry) },
                    onShareText = { onShareText(selectedEntry) },
                    onShareTxtFile = { onShareTxtFile(selectedEntry) },
                    onShareSrt = { onShareSrt(selectedEntry) },
                    onShareVtt = { onShareVtt(selectedEntry) },
                    onDelete = {
                        onDelete(selectedEntry.id)
                        selectedRecordingId = null
                    },
                    onClose = { selectedRecordingId = null },
                    modifier = Modifier.padding(bottom = 16.dp)
                )
            }
        }
    }
}

@Composable
private fun RecorderStudioCard(
    state: RecorderSessionState,
    activeVariantLabel: String,
    hasMicPermission: Boolean,
    onRequestMicPermission: () -> Unit,
    onSelectSource: (RecordingSource) -> Unit,
    onStartRecord: () -> Unit,
    onPauseRecord: () -> Unit,
    onResumeRecord: () -> Unit,
    onStopAndSave: () -> Unit,
    onDiscardRecord: () -> Unit,
    onClearNotices: () -> Unit
) {
    val isRecording = state.phase is RecorderPhase.Recording
    val isPaused = state.phase is RecorderPhase.Paused
    val isLoading = state.phase is RecorderPhase.LoadingModel
    val isCapturing = isRecording || isPaused

    ElevatedCard(
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.elevatedCardColors(
            containerColor = if (isRecording) {
                MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.25f)
            } else {
                MaterialTheme.colorScheme.surface
            }
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("recorder_studio_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Source selector & Language chip
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(
                        selected = state.selectedSource == RecordingSource.MIC,
                        enabled = !isCapturing,
                        onClick = { onSelectSource(RecordingSource.MIC) },
                        label = { Text("Mic") },
                        leadingIcon = {
                            Icon(Icons.Rounded.Mic, contentDescription = null, modifier = Modifier.size(16.dp))
                        },
                        modifier = Modifier.testTag("recorder_source_mic_chip")
                    )
                    FilterChip(
                        selected = state.selectedSource == RecordingSource.INTERNAL,
                        enabled = !isCapturing,
                        onClick = { onSelectSource(RecordingSource.INTERNAL) },
                        label = { Text("Internal") },
                        leadingIcon = {
                            Icon(Icons.Rounded.VolumeUp, contentDescription = null, modifier = Modifier.size(16.dp))
                        },
                        modifier = Modifier.testTag("recorder_source_internal_chip")
                    )
                }

                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            Icons.Rounded.Language,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = if (isCapturing) state.activeLangLabel else activeVariantLabel,
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // Notices / Errors
            AnimatedVisibility(visible = state.errorMessage != null || state.statusNotice != null) {
                val isError = state.errorMessage != null
                Surface(
                    onClick = onClearNotices,
                    shape = RoundedCornerShape(12.dp),
                    color = if (isError) {
                        MaterialTheme.colorScheme.errorContainer
                    } else {
                        MaterialTheme.colorScheme.secondaryContainer
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = state.errorMessage ?: state.statusNotice.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (isError) {
                            MaterialTheme.colorScheme.onErrorContainer
                        } else {
                            MaterialTheme.colorScheme.onSecondaryContainer
                        },
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
            }

            // Waveform + Timer Row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                AcousticWaveformBars(
                    isActive = isRecording,
                    amplitude = state.amplitude,
                    activeBrush = Brush.horizontalGradient(
                        listOf(MaterialTheme.colorScheme.error, MaterialTheme.colorScheme.primary)
                    ),
                    idleColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f),
                    modifier = Modifier
                        .weight(1f)
                        .height(42.dp)
                )

                Text(
                    text = AudioRecordingsCodec.formatTimestampMs(state.elapsedMs),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = if (isRecording) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
                )
            }

            // Live Transcript Strip while capturing
            AnimatedVisibility(visible = isCapturing) {
                val combined = remember(state.liveSegments, state.livePartialText) {
                    buildString {
                        append(state.liveSegments.joinToString(" ") { it.text })
                        if (state.livePartialText.isNotBlank()) {
                            if (isNotEmpty()) append(" ")
                            append(state.livePartialText)
                        }
                    }
                }
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = combined.ifBlank {
                            if (isPaused) "Recording paused…" else "Listening and transcribing live…"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (combined.isBlank()) {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            // Transport Buttons
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (!hasMicPermission) {
                    Button(
                        onClick = onRequestMicPermission,
                        modifier = Modifier.testTag("recorder_grant_mic_button")
                    ) {
                        Text("Allow Microphone")
                    }
                } else if (!isCapturing) {
                    FilledIconButton(
                        onClick = onStartRecord,
                        enabled = state.phase is RecorderPhase.Idle,
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = Color.White
                        ),
                        modifier = Modifier
                            .size(64.dp)
                            .testTag("recorder_start_button")
                    ) {
                        if (isLoading) {
                            CircularProgressIndicator(
                                color = Color.White,
                                strokeWidth = 2.5.dp,
                                modifier = Modifier.size(26.dp)
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.Mic,
                                contentDescription = "Start recording",
                                modifier = Modifier.size(30.dp)
                            )
                        }
                    }
                } else {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FilledTonalIconButton(
                            onClick = onDiscardRecord,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("recorder_discard_button")
                        ) {
                            Icon(
                                Icons.Rounded.DeleteOutline,
                                contentDescription = "Discard recording",
                                tint = MaterialTheme.colorScheme.error
                            )
                        }

                        FilledTonalIconButton(
                            onClick = if (isPaused) onResumeRecord else onPauseRecord,
                            modifier = Modifier
                                .size(54.dp)
                                .testTag("recorder_pause_resume_button")
                        ) {
                            Icon(
                                imageVector = if (isPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                                contentDescription = if (isPaused) "Resume recording" else "Pause recording",
                                modifier = Modifier.size(28.dp)
                            )
                        }

                        FilledIconButton(
                            onClick = onStopAndSave,
                            colors = IconButtonDefaults.filledIconButtonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary
                            ),
                            modifier = Modifier
                                .size(60.dp)
                                .testTag("recorder_stop_save_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Stop,
                                contentDescription = "Stop and save recording",
                                modifier = Modifier.size(28.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RecordingLibraryCard(
    entry: AudioRecordingEntry,
    isSelected: Boolean,
    isPlaying: Boolean,
    progress: Float,
    onOpenDetail: () -> Unit,
    onTogglePlay: () -> Unit
) {
    val dateLabel = remember(entry.createdAtMillis) {
        DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
            .format(Date(entry.createdAtMillis))
    }

    ElevatedCard(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.elevatedCardColors(
            containerColor = if (isSelected) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
            } else {
                MaterialTheme.colorScheme.surface
            }
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onOpenDetail)
            .testTag("recording_card_${entry.id}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                FilledTonalIconButton(
                    onClick = onTogglePlay,
                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                        containerColor = if (isPlaying) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.primaryContainer
                        },
                        contentColor = if (isPlaying) {
                            MaterialTheme.colorScheme.onPrimary
                        } else {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        }
                    ),
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("recording_card_play_${entry.id}")
                ) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (isPlaying) "Pause ${entry.title}" else "Play ${entry.title}"
                    )
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Text(
                        text = entry.title,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = sourceIcon(entry.source),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = "${sourceLabel(entry.source)} • ${entry.langCode.substringBefore('-').uppercase()} • ${AudioRecordingsCodec.formatTimestampMs(entry.durationMs)} • ${AudioRecordingsCodec.formatFileSize(entry.fileSizeBytes)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = dateLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.outline
                    )
                }
            }

            WaveformPreviewBar(
                peaks = entry.waveformPeaks,
                progress = progress,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(26.dp)
            )

            Text(
                text = entry.fullText.ifBlank { "No transcript yet — tap to transcribe offline." },
                style = MaterialTheme.typography.bodySmall,
                color = if (entry.fullText.isBlank()) {
                    MaterialTheme.colorScheme.outline
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun EmptyRecordingsCard(
    isFiltering: Boolean,
    onStartRecord: () -> Unit,
    onImportAudio: () -> Unit
) {
    ElevatedCard(
        shape = RoundedCornerShape(22.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.size(64.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.GraphicEq,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(32.dp)
                    )
                }
            }
            Text(
                text = if (isFiltering) "No matching recordings" else stringResource(R.string.recorder_empty_title),
                style = MaterialTheme.typography.titleMedium
            )
            Text(
                text = if (isFiltering) {
                    "Try clearing your search or source filter."
                } else {
                    stringResource(R.string.recorder_empty_desc)
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (!isFiltering) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(onClick = onStartRecord) {
                        Text("Start Recording")
                    }
                    OutlinedButton(onClick = onImportAudio) {
                        Text("Import Audio")
                    }
                }
            }
        }
    }
}
