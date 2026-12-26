package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.LanguageVariant
import com.example.data.ModelInstallState
import com.example.data.TinyAsrModelPack
import com.example.data.UserPreferences
import kotlin.math.abs
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    preferences: UserPreferences,
    allPacks: List<TinyAsrModelPack>,
    installStates: Map<String, ModelInstallState>,
    engineReady: Boolean,
    onSelectSwitchSlotA: (modelId: String, langCode: String) -> Unit,
    onSelectSwitchSlotB: (modelId: String, langCode: String) -> Unit,
    onKeyboardHeightScaleChange: (Float) -> Unit,
    onAutoPunctuationChange: (Boolean) -> Unit,
    onAutoCapitalizeChange: (Boolean) -> Unit,
    onHapticsChange: (Boolean) -> Unit,
    onPushToTalkChange: (Boolean) -> Unit,
    onDynamicColorChange: (Boolean) -> Unit,
    onAutoPromptOnPlaybackChange: (Boolean) -> Unit,
    onPreferInternalAudioChange: (Boolean) -> Unit,
    onAutoSaveHistoryChange: (Boolean) -> Unit,
    onDecodingBeamWidthChange: (Int) -> Unit,
    onAudioPreprocessingChange: (Boolean) -> Unit,
    onCustomCorrectionsChange: (String) -> Unit,
    onCaptionGroupGapSecondsChange: (Float) -> Unit = {},
    onExportCorrections: () -> Unit = {},
    onImportCorrections: () -> Unit = {},
    onOpenModels: () -> Unit,
    modifier: Modifier = Modifier
) {
    val downloadedModels = installStates.values.filterIsInstance<ModelInstallState.Downloaded>()
    val totalDiskBytes = downloadedModels.sumOf { it.sizeBytes }

    val downloadedChoices: List<Pair<TinyAsrModelPack, LanguageVariant>> = remember(allPacks, installStates) {
        allPacks
            .filter { installStates[it.id] is ModelInstallState.Downloaded }
            .flatMap { pack -> pack.variants.map { variant -> pack to variant } }
    }

    val slotALabel = downloadedChoices.firstOrNull { (p, v) ->
        p.id == preferences.switchSlotAModelId && v.code == preferences.switchSlotALangCode
    }?.second?.label ?: preferences.switchSlotALangCode

    val slotBLabel = downloadedChoices.firstOrNull { (p, v) ->
        p.id == preferences.switchSlotBModelId && v.code == preferences.switchSlotBLangCode
    }?.second?.label ?: preferences.switchSlotBLangCode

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
                Text(
                    text = "Keyboard Preferences",
                    style = MaterialTheme.typography.headlineMedium
                )
            }

            // Transcription Accuracy, Preprocessing, Bigger/Custom Models & Dictionary Card
            item {
                AccuracyAndQualityCard(
                    preferences = preferences,
                    onDecodingBeamWidthChange = onDecodingBeamWidthChange,
                    onAudioPreprocessingChange = onAudioPreprocessingChange,
                    onCustomCorrectionsChange = onCustomCorrectionsChange,
                    onExportCorrections = onExportCorrections,
                    onImportCorrections = onImportCorrections,
                    onOpenModels = onOpenModels
                )
            }

            // Dual-Dialect Quick Switch Pair Card
            item {
                ElevatedCard(
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.SwapHoriz,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = "Quick Language Switch Pair",
                                style = MaterialTheme.typography.titleMedium
                            )
                        }
                        Text(
                            text = "Choose which two languages or dialects the keyboard's switch pill toggles between.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        if (downloadedChoices.isEmpty()) {
                            Text(
                                text = "Download at least one TinyASR pack in the Models tab to pick switch dialects.",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                DialectSlotPicker(
                                    slotTitle = "Dialect A",
                                    currentLabel = slotALabel,
                                    choices = downloadedChoices,
                                    testTag = "slot_a_picker",
                                    onSelect = onSelectSwitchSlotA,
                                    modifier = Modifier.weight(1f)
                                )
                                DialectSlotPicker(
                                    slotTitle = "Dialect B",
                                    currentLabel = slotBLabel,
                                    choices = downloadedChoices,
                                    testTag = "slot_b_picker",
                                    onSelect = onSelectSwitchSlotB,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
            }

            // Adjustable Keyboard Size Card
            item {
                ElevatedCard(
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier.fillMaxWidth()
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
                            Text(
                                text = "Keyboard Height",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = "${(preferences.keyboardHeightScale * 100).roundToInt()}%",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            val presets = listOf(
                                "Compact" to 0.82f,
                                "Standard" to 1.0f,
                                "Tall" to 1.22f
                            )
                            presets.forEach { (label, scale) ->
                                FilterChip(
                                    selected = abs(preferences.keyboardHeightScale - scale) < 0.04f,
                                    onClick = { onKeyboardHeightScaleChange(scale) },
                                    label = { Text(label) },
                                    modifier = Modifier.testTag("height_preset_${label.lowercase()}")
                                )
                            }
                        }

                        Slider(
                            value = preferences.keyboardHeightScale,
                            onValueChange = onKeyboardHeightScaleChange,
                            valueRange = 0.75f..1.35f,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("keyboard_height_slider")
                        )
                    }
                }
            }

            item {
                ElevatedCard(
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        PreferenceToggleRow(
                            title = "Auto-Punctuation",
                            subtitle = "Keep automatic commas, periods, and question marks from TinyASR.",
                            checked = preferences.autoPunctuation,
                            testTag = "pref_auto_punct",
                            onCheckedChange = onAutoPunctuationChange
                        )
                        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                        PreferenceToggleRow(
                            title = "Auto-Capitalization",
                            subtitle = "Capitalize sentence beginnings and proper names.",
                            checked = preferences.autoCapitalize,
                            testTag = "pref_auto_caps",
                            onCheckedChange = onAutoCapitalizeChange
                        )
                        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                        PreferenceToggleRow(
                            title = "Push-to-Talk Mic",
                            subtitle = "Hold the mic key to speak and release to stop, instead of tap-to-toggle.",
                            checked = preferences.pushToTalkMode,
                            testTag = "pref_push_to_talk",
                            onCheckedChange = onPushToTalkChange
                        )
                        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                        PreferenceToggleRow(
                            title = "Haptic Key Feedback",
                            subtitle = "Vibrate gently on mic toggle and edit key presses.",
                            checked = preferences.hapticsEnabled,
                            testTag = "pref_haptics",
                            onCheckedChange = onHapticsChange
                        )
                        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                        PreferenceToggleRow(
                            title = "Material You Dynamic Color",
                            subtitle = "Adapt keyboard and app colors to your Android 12+ wallpaper.",
                            checked = preferences.dynamicColor,
                            testTag = "pref_dynamic_color",
                            onCheckedChange = onDynamicColorChange
                        )
                    }
                }
            }

            // Live Audio Captions Popup Preferences
            item {
                ElevatedCard(
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = "Live Audio Captions",
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.padding(start = 16.dp, top = 16.dp, end = 16.dp)
                        )
                        PreferenceToggleRow(
                            title = "Auto-Prompt on Playback",
                            subtitle = "Show a floating transcribe pill when a video or voice message starts playing.",
                            checked = preferences.autoPromptOnPlayback,
                            testTag = "pref_auto_prompt_playback",
                            onCheckedChange = onAutoPromptOnPlaybackChange
                        )
                        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                        PreferenceToggleRow(
                            title = "Prefer Internal Audio",
                            subtitle = "Capture app audio directly on Android 10+ and fall back to the mic if blocked.",
                            checked = preferences.preferInternalAudio,
                            testTag = "pref_prefer_internal_audio",
                            onCheckedChange = onPreferInternalAudioChange
                        )
                        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                        PreferenceToggleRow(
                            title = "Save Transcripts to History",
                            subtitle = "Keep finished caption sessions offline in the History tab.",
                            checked = preferences.autoSaveHistory,
                            testTag = "pref_auto_save_history",
                            onCheckedChange = onAutoSaveHistoryChange
                        )
                        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Caption Grouping Gap",
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Text(
                                    text = "${preferences.captionGroupGapSeconds.roundToInt()}s",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            Text(
                                text = "Start a new caption paragraph after this much silence.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Slider(
                                value = preferences.captionGroupGapSeconds.coerceIn(2f, 10f),
                                onValueChange = { onCaptionGroupGapSecondsChange(it.roundToInt().toFloat()) },
                                valueRange = 2f..10f,
                                steps = 7,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("caption_group_gap_slider")
                            )
                        }
                    }
                }
            }

            item {
                ElevatedCard(
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Offline Engine & Storage",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = "Runtime: TinyASR WebAssembly + Silero VAD + TinyPar (Bundled offline)",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "Engine Status: ${if (engineReady) "Initialized" else "On-demand ready"}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "Downloaded Packs: ${downloadedModels.size} (${formatMegabytes(totalDiskBytes)} used)",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            item {
                ElevatedCard(
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "Open-Source Licenses",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = "VoxPad uses the TinyASR speech recognition engine by Dmytro Karaush (github.com/dkaraush/tinyasr) and TinyASR Zipformer2/Zapformer models (huggingface.co/LifeAi-dev/tinyasr), licensed under the GNU General Public License v3.0 (GPL-3.0).",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(12.dp)) }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AccuracyAndQualityCard(
    preferences: UserPreferences,
    onDecodingBeamWidthChange: (Int) -> Unit,
    onAudioPreprocessingChange: (Boolean) -> Unit,
    onCustomCorrectionsChange: (String) -> Unit,
    onExportCorrections: () -> Unit,
    onImportCorrections: () -> Unit,
    onOpenModels: () -> Unit
) {
    var draftCorrections by remember { mutableStateOf(preferences.customCorrectionsText) }
    var lastSavedCorrections by remember { mutableStateOf(preferences.customCorrectionsText) }

    LaunchedEffect(preferences.customCorrectionsText) {
        if (preferences.customCorrectionsText != lastSavedCorrections) {
            lastSavedCorrections = preferences.customCorrectionsText
            draftCorrections = preferences.customCorrectionsText
        }
    }

    LaunchedEffect(draftCorrections) {
        if (draftCorrections != lastSavedCorrections) {
            delay(450L)
            lastSavedCorrections = draftCorrections
            onCustomCorrectionsChange(draftCorrections)
        }
    }

    val isDirty = draftCorrections != lastSavedCorrections

    ElevatedCard(
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = "Transcription Accuracy & Quality",
                    style = MaterialTheme.typography.titleMedium
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Decoding Quality (Beam Search)",
                    style = MaterialTheme.typography.labelLarge
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    val beamOptions = listOf(
                        Triple(1, "Fast • Beam 1", "beam_1"),
                        Triple(2, "Balanced • Beam 2", "beam_2"),
                        Triple(4, "Accurate • Beam 4", "beam_4")
                    )
                    beamOptions.forEach { (width, label, tag) ->
                        FilterChip(
                            selected = preferences.decodingBeamWidth == width,
                            onClick = { onDecodingBeamWidthChange(width) },
                            label = { Text(label) },
                            modifier = Modifier.testTag("pref_$tag")
                        )
                    }
                }
                Text(
                    text = "Higher beam width explores more word candidates for better accuracy. During long live speech, VoxPad automatically steps down to Beam 1 if needed so words stay responsive without dropping.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            HorizontalDivider()

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = "Audio Preprocessing",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = "Applies an 85 Hz rumble filter, soft noise attenuator, auto gain control, and hardware noise suppression.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = preferences.audioPreprocessingEnabled,
                    onCheckedChange = onAudioPreprocessingChange,
                    modifier = Modifier.testTag("pref_audio_preprocessing")
                )
            }

            HorizontalDivider()

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Larger / Custom Models (.tzf)",
                    style = MaterialTheme.typography.labelLarge
                )
                Text(
                    text = "Official TinyASR packs are ~37–50 MB INT4 models (no larger official pack is published). Use Beam 4 above for maximum accuracy, or load a larger custom or fine-tuned .tzf file in Models.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedButton(
                    onClick = onOpenModels,
                    modifier = Modifier.testTag("open_models_for_custom_tzf")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.FolderOpen,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.size(8.dp))
                    Text("Open Models (Import / Custom URL)")
                }
            }

            HorizontalDivider()

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Custom Corrections Dictionary",
                        style = MaterialTheme.typography.labelLarge
                    )
                    Text(
                        text = if (isDirty) "Saving…" else "Auto-saved",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isDirty) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                OutlinedTextField(
                    value = draftCorrections,
                    onValueChange = { draftCorrections = it },
                    placeholder = { Text("vox pad = VoxPad\ngemni = Gemini") },
                    supportingText = {
                        Text("One rule per line: wrong = right (or wrong -> right). Applied to dictation, captions, and recordings.")
                    },
                    minLines = 3,
                    maxLines = 6,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("pref_custom_corrections")
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onExportCorrections,
                        modifier = Modifier.testTag("export_corrections_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.FileUpload,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.size(6.dp))
                        Text("Export .txt")
                    }
                    OutlinedButton(
                        onClick = onImportCorrections,
                        modifier = Modifier.testTag("import_corrections_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.FileDownload,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.size(6.dp))
                        Text("Import .txt")
                    }
                }
            }
        }
    }
}

@Composable
private fun DialectSlotPicker(
    slotTitle: String,
    currentLabel: String,
    choices: List<Pair<TinyAsrModelPack, LanguageVariant>>,
    testTag: String,
    onSelect: (modelId: String, langCode: String) -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = slotTitle,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Box {
            OutlinedButton(
                onClick = { expanded = true },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(testTag)
            ) {
                Text(
                    text = currentLabel,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            DropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false }
            ) {
                choices.forEach { (pack, variant) ->
                    DropdownMenuItem(
                        text = {
                            Column {
                                Text(variant.label, style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    pack.displayName,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        },
                        onClick = {
                            expanded = false
                            onSelect(pack.id, variant.code)
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun PreferenceToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    testTag: String,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(text = title, style = MaterialTheme.typography.titleMedium)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag)
        )
    }
}
