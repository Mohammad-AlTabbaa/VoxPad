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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddLink
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.ModelInstallState
import com.example.data.TinyAsrModelPack
import java.util.Locale

@Composable
fun ModelsScreen(
    packs: List<TinyAsrModelPack>,
    installStates: Map<String, ModelInstallState>,
    activeModelId: String,
    activeLangCode: String,
    onDownload: (TinyAsrModelPack) -> Unit,
    onCancelDownload: (String) -> Unit,
    onDelete: (String) -> Unit,
    onSelectVariant: (modelId: String, langCode: String) -> Unit,
    onImportLocalFile: () -> Unit,
    onAddCustomUrl: (name: String, langCode: String, url: String, isRtl: Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    var showCustomUrlDialog by remember { mutableStateOf(false) }

    val featuredPacks = remember(packs) { packs.filter { it.featured } }
    val additionalPacks = remember(packs) { packs.filter { !it.featured } }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = 720.dp)
                .fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = stringResource(R.string.models_title),
                        style = MaterialTheme.typography.headlineMedium
                    )
                    Text(
                        text = stringResource(R.string.models_subtitle),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onImportLocalFile,
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .testTag("models_import_local_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.FileOpen,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.size(6.dp))
                        Text(stringResource(R.string.models_import_local))
                    }
                    OutlinedButton(
                        onClick = { showCustomUrlDialog = true },
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .testTag("models_add_url_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AddLink,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.size(6.dp))
                        Text(stringResource(R.string.models_add_url))
                    }
                }
            }

            item {
                Text(
                    text = "Featured Languages (EN • AR • FR • ZH • RU)",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            items(featuredPacks, key = { it.id }) { pack ->
                ModelPackCard(
                    pack = pack,
                    state = installStates[pack.id] ?: ModelInstallState.NotDownloaded,
                    isActivePack = pack.id == activeModelId,
                    activeLangCode = activeLangCode,
                    onDownload = { onDownload(pack) },
                    onCancel = { onCancelDownload(pack.id) },
                    onDelete = { onDelete(pack.id) },
                    onSelectVariant = { code -> onSelectVariant(pack.id, code) }
                )
            }

            if (additionalPacks.isNotEmpty()) {
                item {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Additional & Custom Packs",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                items(additionalPacks, key = { it.id }) { pack ->
                    ModelPackCard(
                        pack = pack,
                        state = installStates[pack.id] ?: ModelInstallState.NotDownloaded,
                        isActivePack = pack.id == activeModelId,
                        activeLangCode = activeLangCode,
                        onDownload = { onDownload(pack) },
                        onCancel = { onCancelDownload(pack.id) },
                        onDelete = { onDelete(pack.id) },
                        onSelectVariant = { code -> onSelectVariant(pack.id, code) }
                    )
                }
            }

            item { Spacer(modifier = Modifier.height(12.dp)) }
        }
    }

    if (showCustomUrlDialog) {
        AddCustomModelDialog(
            onDismiss = { showCustomUrlDialog = false },
            onConfirm = { name, code, url, isRtl ->
                showCustomUrlDialog = false
                onAddCustomUrl(name, code, url, isRtl)
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ModelPackCard(
    pack: TinyAsrModelPack,
    state: ModelInstallState,
    isActivePack: Boolean,
    activeLangCode: String,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit,
    onSelectVariant: (String) -> Unit
) {
    val isDownloaded = state is ModelInstallState.Downloaded
    ElevatedCard(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.elevatedCardColors(
            containerColor = if (isActivePack && isDownloaded) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
            } else {
                MaterialTheme.colorScheme.surface
            }
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("model_card_${pack.id}")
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
                verticalAlignment = Alignment.Top
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Text(
                        text = pack.displayName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = pack.description,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Spacer(modifier = Modifier.size(8.dp))

                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh
                ) {
                    Text(
                        text = formatMegabytes(pack.sizeBytes),
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            // Language variant chips
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                pack.variants.forEach { variant ->
                    val selected = isDownloaded && isActivePack && activeLangCode == variant.code
                    FilterChip(
                        selected = selected,
                        onClick = {
                            if (isDownloaded) onSelectVariant(variant.code)
                        },
                        enabled = isDownloaded,
                        label = { Text(variant.label) },
                        leadingIcon = if (selected) {
                            {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = "Active language",
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        } else null,
                        modifier = Modifier.testTag("variant_chip_${pack.id}_${variant.code}")
                    )
                }
            }

            // Download / Installed controls
            when (state) {
                ModelInstallState.NotDownloaded -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        Button(
                            onClick = onDownload,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("download_button_${pack.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Download,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.size(6.dp))
                            Text("Download")
                        }
                    }
                }

                is ModelInstallState.Downloading -> {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        LinearProgressIndicator(
                            progress = { state.progress },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${formatMegabytes(state.bytesDownloaded)} / ${formatMegabytes(state.totalBytes)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            TextButton(
                                onClick = onCancel,
                                modifier = Modifier.testTag("cancel_download_${pack.id}")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Cancel download",
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.size(4.dp))
                                Text("Cancel")
                            }
                        }
                    }
                }

                is ModelInstallState.Downloaded -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (isActivePack) {
                                "Active on keyboard • Offline ready"
                            } else {
                                "Downloaded • Tap a language chip to activate"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = if (isActivePack) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (!isActivePack) {
                                FilledTonalButton(
                                    onClick = { onSelectVariant(pack.defaultVariant.code) },
                                    modifier = Modifier.testTag("activate_button_${pack.id}")
                                ) {
                                    Text("Set Active")
                                }
                            }
                            IconButton(
                                onClick = onDelete,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("delete_button_${pack.id}")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteOutline,
                                    contentDescription = "Delete ${pack.displayName}",
                                    tint = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                }

                is ModelInstallState.Error -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = state.message,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.weight(1f)
                        )
                        FilledTonalButton(
                            onClick = onDownload,
                            modifier = Modifier.testTag("retry_button_${pack.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.size(4.dp))
                            Text("Retry")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AddCustomModelDialog(
    onDismiss: () -> Unit,
    onConfirm: (name: String, langCode: String, url: String, isRtl: Boolean) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var langCode by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var isRtl by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add Custom .tzf Model") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Display name") },
                    placeholder = { Text("e.g. Polish & Czech") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = langCode,
                    onValueChange = { langCode = it },
                    label = { Text("Language code") },
                    placeholder = { Text("e.g. pl, es, uz-Cyrl") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text("Direct .tzf URL") },
                    placeholder = { Text("https://huggingface.co/.../model.tzf") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Right-to-left (RTL) script", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = isRtl, onCheckedChange = { isRtl = it })
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(name, langCode, url, isRtl) },
                enabled = url.startsWith("http") && langCode.isNotBlank()
            ) {
                Text("Download")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

fun formatMegabytes(bytes: Long): String {
    if (bytes <= 0L) return "0 MB"
    val mb = bytes / (1024.0 * 1024.0)
    return String.format(Locale.US, "%.1f MB", mb)
}
