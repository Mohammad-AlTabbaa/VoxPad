package com.example.ui.screens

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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.ModelInstallState
import com.example.data.UserPreferences

@Composable
fun SettingsScreen(
    preferences: UserPreferences,
    installStates: Map<String, ModelInstallState>,
    engineReady: Boolean,
    onAutoPunctuationChange: (Boolean) -> Unit,
    onAutoCapitalizeChange: (Boolean) -> Unit,
    onHapticsChange: (Boolean) -> Unit,
    onPushToTalkChange: (Boolean) -> Unit,
    onDynamicColorChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val downloadedModels = installStates.values.filterIsInstance<ModelInstallState.Downloaded>()
    val totalDiskBytes = downloadedModels.sumOf { it.sizeBytes }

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
                            text = "Engine Status: ${if (engineReady) "Initialized" else "Starting…"}",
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
