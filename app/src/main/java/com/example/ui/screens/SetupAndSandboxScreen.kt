package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.asr.DictationStatus
import com.example.data.LanguageVariant
import com.example.data.TinyAsrModelPack
import com.example.ime.AcousticWaveformBars
import com.example.ui.SandboxTranscriptState
import com.example.ui.SystemSetupStatus

@Composable
fun SetupAndSandboxScreen(
    systemStatus: SystemSetupStatus,
    engineReady: Boolean,
    hasDownloadedModel: Boolean,
    activePack: TinyAsrModelPack?,
    activeVariant: LanguageVariant?,
    dictationStatus: DictationStatus,
    sandbox: SandboxTranscriptState,
    audioWatcherEnabled: Boolean,
    isWatcherRunning: Boolean,
    slotALabel: String,
    slotBLabel: String,
    onToggleAudioWatcher: (Boolean) -> Unit,
    onRequestOverlayPermission: () -> Unit,
    onRequestNotificationPermission: () -> Unit,
    onRequestUsageAccess: () -> Unit,
    onOpenCaptionPopupNow: () -> Unit,
    onRequestMicPermission: () -> Unit,
    onOpenImeSettings: () -> Unit,
    onShowImePicker: () -> Unit,
    onNavigateToModels: () -> Unit,
    onToggleSandboxMic: () -> Unit,
    onCycleLanguage: () -> Unit,
    onSandboxTextChange: (String) -> Unit,
    onClearSandbox: () -> Unit,
    onDismissError: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = 720.dp)
                .fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item {
                HeroBannerCard(
                    engineReady = engineReady,
                    hasDownloadedModel = hasDownloadedModel,
                    activeVariant = activeVariant
                )
            }

            item {
                Text(
                    text = "Keyboard Readiness",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onBackground
                )
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SetupChecklistCard(
                        icon = Icons.Rounded.Mic,
                        title = stringResource(R.string.step_mic_title),
                        description = stringResource(R.string.step_mic_desc),
                        completed = systemStatus.hasMicPermission,
                        actionLabel = stringResource(R.string.action_grant),
                        testTag = "setup_mic_button",
                        onClick = onRequestMicPermission
                    )
                    SetupChecklistCard(
                        icon = Icons.Rounded.Download,
                        title = stringResource(R.string.step_model_title),
                        description = stringResource(R.string.step_model_desc),
                        completed = hasDownloadedModel,
                        actionLabel = stringResource(R.string.action_browse_models),
                        testTag = "setup_models_button",
                        onClick = onNavigateToModels
                    )
                    SetupChecklistCard(
                        icon = Icons.Rounded.Keyboard,
                        title = stringResource(R.string.step_ime_title),
                        description = stringResource(R.string.step_ime_desc),
                        completed = systemStatus.isImeEnabled,
                        actionLabel = stringResource(R.string.action_open_settings),
                        testTag = "setup_enable_ime_button",
                        onClick = onOpenImeSettings
                    )
                    SetupChecklistCard(
                        icon = Icons.Rounded.Language,
                        title = stringResource(R.string.step_select_title),
                        description = stringResource(R.string.step_select_desc),
                        completed = systemStatus.isImeSelected,
                        actionLabel = stringResource(R.string.action_choose_ime),
                        testTag = "setup_select_ime_button",
                        onClick = onShowImePicker
                    )
                }
            }

            item {
                AudioCaptionWatcherCard(
                    systemStatus = systemStatus,
                    hasDownloadedModel = hasDownloadedModel,
                    watcherEnabled = audioWatcherEnabled,
                    isWatcherRunning = isWatcherRunning,
                    slotALabel = slotALabel,
                    slotBLabel = slotBLabel,
                    onToggleWatcher = onToggleAudioWatcher,
                    onRequestOverlay = onRequestOverlayPermission,
                    onRequestNotifications = onRequestNotificationPermission,
                    onRequestUsageAccess = onRequestUsageAccess,
                    onOpenNow = onOpenCaptionPopupNow
                )
            }

            item {
                SandboxDictationCard(
                    hasMicPermission = systemStatus.hasMicPermission,
                    hasModel = activePack != null,
                    activeVariant = activeVariant,
                    dictationStatus = dictationStatus,
                    sandbox = sandbox,
                    onToggleMic = onToggleSandboxMic,
                    onCycleLanguage = onCycleLanguage,
                    onTextChange = onSandboxTextChange,
                    onClear = onClearSandbox,
                    onRequestMic = onRequestMicPermission,
                    onGoModels = onNavigateToModels,
                    onDismissError = onDismissError
                )
            }

            item { Spacer(modifier = Modifier.height(12.dp)) }
        }
    }
}

@Composable
private fun AudioCaptionWatcherCard(
    systemStatus: SystemSetupStatus,
    hasDownloadedModel: Boolean,
    watcherEnabled: Boolean,
    isWatcherRunning: Boolean,
    slotALabel: String,
    slotBLabel: String,
    onToggleWatcher: (Boolean) -> Unit,
    onRequestOverlay: () -> Unit,
    onRequestNotifications: () -> Unit,
    onRequestUsageAccess: () -> Unit,
    onOpenNow: () -> Unit
) {
    val canStart = systemStatus.hasMicPermission && systemStatus.hasOverlayPermission && hasDownloadedModel
    ElevatedCard(
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.elevatedCardColors(
            containerColor = if (isWatcherRunning) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.42f)
            } else {
                MaterialTheme.colorScheme.surface
            }
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("audio_watcher_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.size(40.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.GraphicEq,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = stringResource(R.string.captions_watcher_title),
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = "Auto-detects $slotALabel ⇄ $slotBLabel • Internal + Mic fallback",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
                Switch(
                    checked = watcherEnabled,
                    onCheckedChange = onToggleWatcher,
                    modifier = Modifier.testTag("watcher_toggle_switch")
                )
            }

            Text(
                text = stringResource(R.string.captions_watcher_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (!systemStatus.hasOverlayPermission) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Layers,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = stringResource(R.string.captions_overlay_perm_title),
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                    FilledTonalButton(
                        onClick = onRequestOverlay,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("grant_overlay_button")
                    ) {
                        Text(stringResource(R.string.action_grant))
                    }
                }
            }

            if (!systemStatus.hasNotificationPermission) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Notifications,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = stringResource(R.string.captions_notif_perm_title),
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                    FilledTonalButton(
                        onClick = onRequestNotifications,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("grant_notifications_button")
                    ) {
                        Text(stringResource(R.string.action_grant))
                    }
                }
            }

            if (!systemStatus.hasUsageAccess) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Apps,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = stringResource(R.string.captions_usage_perm_title),
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                    FilledTonalButton(
                        onClick = onRequestUsageAccess,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("grant_usage_access_button")
                    ) {
                        Text(stringResource(R.string.action_grant))
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                OutlinedButton(
                    onClick = onOpenNow,
                    enabled = canStart,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("open_caption_popup_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.OpenInNew,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.size(6.dp))
                    Text(stringResource(R.string.captions_start_now))
                }
            }
        }
    }
}

@Composable
private fun HeroBannerCard(
    engineReady: Boolean,
    hasDownloadedModel: Boolean,
    activeVariant: LanguageVariant?
) {
    ElevatedCard(
        shape = RoundedCornerShape(24.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(188.dp)
        ) {
            Image(
                painter = painterResource(id = R.drawable.img_hero_voxpad_1797289771278),
                contentDescription = "VoxPad acoustic waveform hero illustration",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color(0xCC0E1525),
                                Color(0xE60E1525)
                            )
                        )
                    )
            )
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(20.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Surface(
                    shape = CircleShape,
                    color = Color.White.copy(alpha = 0.14f)
                ) {
                    Text(
                        text = when {
                            !hasDownloadedModel -> "TinyASR Offline • Download a Language Pack"
                            engineReady -> "TinyASR WASM Engine Ready • ${activeVariant?.label ?: "Offline"}"
                            else -> "Warming Up TinyASR Runtime…"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFFE2F1FF),
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = stringResource(R.string.hero_title),
                        style = MaterialTheme.typography.headlineMedium,
                        color = Color.White
                    )
                    Text(
                        text = stringResource(R.string.hero_subtitle),
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color(0xFFD0D8EB)
                    )
                }
            }
        }
    }
}

@Composable
private fun SetupChecklistCard(
    icon: ImageVector,
    title: String,
    description: String,
    completed: Boolean,
    actionLabel: String,
    testTag: String,
    onClick: () -> Unit
) {
    ElevatedCard(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.elevatedCardColors(
            containerColor = if (completed) {
                MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f)
            } else {
                MaterialTheme.colorScheme.surface
            }
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = if (completed) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHigh
                },
                modifier = Modifier.size(42.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (completed) Icons.Rounded.CheckCircle else icon,
                        contentDescription = null,
                        tint = if (completed) {
                            MaterialTheme.colorScheme.onPrimary
                        } else {
                            MaterialTheme.colorScheme.primary
                        },
                        modifier = Modifier.size(22.dp)
                    )
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (completed) {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = stringResource(R.string.status_ready),
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp)
                )
            } else {
                FilledTonalButton(
                    onClick = onClick,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag(testTag)
                ) {
                    Text(actionLabel)
                }
            }
        }
    }
}

@Composable
private fun SandboxDictationCard(
    hasMicPermission: Boolean,
    hasModel: Boolean,
    activeVariant: LanguageVariant?,
    dictationStatus: DictationStatus,
    sandbox: SandboxTranscriptState,
    onToggleMic: () -> Unit,
    onCycleLanguage: () -> Unit,
    onTextChange: (String) -> Unit,
    onClear: () -> Unit,
    onRequestMic: () -> Unit,
    onGoModels: () -> Unit,
    onDismissError: () -> Unit
) {
    val isListening = dictationStatus is DictationStatus.Listening
    val isLoading = dictationStatus is DictationStatus.LoadingModel
    val amplitude = (dictationStatus as? DictationStatus.Listening)?.amplitude ?: 0f

    ElevatedCard(
        shape = RoundedCornerShape(22.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.sandbox_title),
                    style = MaterialTheme.typography.titleLarge
                )
                if (sandbox.fullText.isNotEmpty()) {
                    TextButton(
                        onClick = onClear,
                        modifier = Modifier.testTag("sandbox_clear_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteSweep,
                            contentDescription = stringResource(R.string.sandbox_clear),
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.size(6.dp))
                        Text(stringResource(R.string.sandbox_clear))
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                AssistChip(
                    onClick = onCycleLanguage,
                    enabled = hasModel,
                    label = {
                        Text(activeVariant?.label ?: "No model downloaded")
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.Language,
                            contentDescription = "Cycle downloaded language",
                            modifier = Modifier.size(18.dp)
                        )
                    },
                    modifier = Modifier.testTag("sandbox_language_chip")
                )

                Text(
                    text = when (dictationStatus) {
                        is DictationStatus.Listening -> "Streaming live…"
                        is DictationStatus.LoadingModel -> "Loading ${dictationStatus.label}…"
                        is DictationStatus.Error -> "Notice"
                        DictationStatus.Idle -> "Ready offline"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = if (isListening) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            }

            AnimatedVisibility(visible = dictationStatus is DictationStatus.Error) {
                if (dictationStatus is DictationStatus.Error) {
                    Surface(
                        onClick = onDismissError,
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = dictationStatus.message,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
            }

            OutlinedTextField(
                value = sandbox.fullText,
                onValueChange = onTextChange,
                placeholder = { Text(stringResource(R.string.sandbox_hint)) },
                minLines = 3,
                maxLines = 6,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("sandbox_text_field")
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                AcousticWaveformBars(
                    isActive = isListening,
                    amplitude = amplitude,
                    activeBrush = Brush.horizontalGradient(
                        listOf(
                            MaterialTheme.colorScheme.primary,
                            MaterialTheme.colorScheme.tertiary
                        )
                    ),
                    idleColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f),
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp)
                )

                if (!hasMicPermission) {
                    Button(
                        onClick = onRequestMic,
                        modifier = Modifier.testTag("sandbox_grant_mic_button")
                    ) {
                        Text("Allow Mic")
                    }
                } else if (!hasModel) {
                    Button(
                        onClick = onGoModels,
                        modifier = Modifier.testTag("sandbox_get_model_button")
                    ) {
                        Text("Get Model")
                    }
                } else {
                    FilledTonalIconButton(
                        onClick = onToggleMic,
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = if (isListening) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.primary
                            },
                            contentColor = Color.White
                        ),
                        modifier = Modifier
                            .size(56.dp)
                            .testTag("sandbox_mic_button")
                    ) {
                        when {
                            isLoading -> CircularProgressIndicator(
                                color = Color.White,
                                strokeWidth = 2.5.dp,
                                modifier = Modifier.size(24.dp)
                            )
                            isListening -> Icon(
                                imageVector = Icons.Rounded.Stop,
                                contentDescription = "Stop sandbox dictation"
                            )
                            else -> Icon(
                                imageVector = Icons.Rounded.Mic,
                                contentDescription = "Start sandbox dictation"
                            )
                        }
                    }
                }
            }
        }
    }
}
