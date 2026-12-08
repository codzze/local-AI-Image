package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.local.CompatibilityTier
import com.example.data.local.EngineType
import com.example.data.local.LocalModelEntity
import com.example.engine.formatByteSize
import com.example.ui.components.ActionFeedbackBanner
import com.example.ui.components.CatalogModelCard
import com.example.ui.components.DeviceCompatibilityBanner
import com.example.ui.components.ObsidianCard
import com.example.ui.components.ScreenHeader
import com.example.ui.components.StatusPill
import com.example.ui.components.VariantPickerDialog
import com.example.viewmodel.ModelManagerViewModel
import com.example.viewmodel.TransferUiState

private enum class CatalogFilter(val label: String) {
    COMPATIBLE("Compatible"),
    ALL("All Models"),
    ONNX("On-Device ONNX"),
    OGAM("OGAM / Local Dream")
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ModelsScreen(
    viewModel: ModelManagerViewModel,
    modifier: Modifier = Modifier
) {
    val models by viewModel.models.collectAsStateWithLifecycle()
    val catalogModels by viewModel.catalogModels.collectAsStateWithLifecycle()
    val hardware by viewModel.hardware.collectAsStateWithLifecycle()
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    val transferState by viewModel.transferState.collectAsStateWithLifecycle()
    val variantPickerState by viewModel.variantPickerState.collectAsStateWithLifecycle()
    val storageBytes by viewModel.storageBytes.collectAsStateWithLifecycle()
    val feedback by viewModel.feedback.collectAsStateWithLifecycle()

    // 0 = Download Catalog, 1 = Installed Weights
    var selectedTab by remember { mutableIntStateOf(0) }
    var catalogFilter by remember { mutableStateOf(CatalogFilter.COMPATIBLE) }
    var showDownloadDialog by remember { mutableStateOf(false) }
    var modelPendingDelete by remember { mutableStateOf<LocalModelEntity?>(null) }

    val folderPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        treeUri?.let { viewModel.importDirectory(it) }
    }

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { fileUri ->
        fileUri?.let { viewModel.importFile(it) }
    }

    val isBusy = transferState is TransferUiState.InProgress
    val compatibleCount = remember(catalogModels) {
        catalogModels.count { it.compatibility.tier != CompatibilityTier.LIMITED }
    }
    val filteredCatalog = remember(catalogModels, catalogFilter) {
        when (catalogFilter) {
            CatalogFilter.COMPATIBLE -> catalogModels.filter { it.compatibility.tier != CompatibilityTier.LIMITED }
            CatalogFilter.ALL -> catalogModels
            CatalogFilter.ONNX -> catalogModels.filter { it.spec.engineType == EngineType.ONNX_LOCAL }
            CatalogFilter.OGAM -> catalogModels.filter { it.spec.engineType == EngineType.LOCAL_DREAM_IPC }
        }
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Spacer(modifier = Modifier.height(12.dp))
            ScreenHeader(
                title = stringResource(R.string.models_header_title),
                subtitle = "Download & manage local image weights",
                airGapEnabled = prefs.airGapLockEnabled
            )
        }

        item {
            ActionFeedbackBanner(
                message = feedback,
                onDismiss = viewModel::dismissFeedback
            )
        }

        // Device Hardware Compatibility Summary
        item {
            DeviceCompatibilityBanner(
                hardware = hardware,
                compatibleCount = compatibleCount,
                totalCount = catalogModels.size
            )
        }

        // Clean Segmented Switch: Download Catalog vs Installed Weights
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    label = { Text("Download Models (${catalogModels.size})") },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("models_tab_catalog"),
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                        selectedLabelColor = MaterialTheme.colorScheme.primary
                    )
                )
                FilterChip(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    label = { Text("Installed (${models.size})") },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("models_tab_installed"),
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                        selectedLabelColor = MaterialTheme.colorScheme.primary
                    )
                )
            }
        }

        // Active Transfer Progress Card (always visible across both tabs)
        if (transferState is TransferUiState.InProgress) {
            val progress = (transferState as TransferUiState.InProgress).progress
            item {
                ObsidianCard(borderColor = MaterialTheme.colorScheme.primary) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = progress.title,
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = progress.stageLabel,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        TextButton(
                            onClick = viewModel::cancelTransfer,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("cancel_transfer_button")
                        ) {
                            Text("Cancel", color = MaterialTheme.colorScheme.error)
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    val frac = progress.fraction
                    if (frac != null) {
                        LinearProgressIndicator(
                            progress = { frac },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(MaterialTheme.shapes.extraSmall),
                            strokeCap = StrokeCap.Round
                        )
                    } else {
                        LinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(MaterialTheme.shapes.extraSmall),
                            strokeCap = StrokeCap.Round
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = if (progress.totalBytes > 0) {
                            "${formatByteSize(progress.bytesProcessed)} / ${formatByteSize(progress.totalBytes)}"
                        } else {
                            formatByteSize(progress.bytesProcessed)
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }

        if (selectedTab == 0) {
            // Air-Gap quick unlock strip if locked
            if (prefs.airGapLockEnabled) {
                item {
                    ObsidianCard(borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Air-Gap Lock Active",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "Unlock temporarily to download local weights from Hugging Face.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            OutlinedButton(
                                onClick = viewModel::unlockAirGapForDownloads,
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("unlock_downloads_button"),
                                shape = MaterialTheme.shapes.small
                            ) {
                                Icon(Icons.Filled.LockOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Unlock")
                            }
                        }
                    }
                }
            }

            // Compatibility & Engine Filter Chips
            item {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    CatalogFilter.entries.forEach { filter ->
                        FilterChip(
                            selected = catalogFilter == filter,
                            onClick = { catalogFilter = filter },
                            label = { Text(filter.label, style = MaterialTheme.typography.labelMedium) },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("catalog_filter_${filter.name.lowercase()}"),
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                selectedLabelColor = MaterialTheme.colorScheme.primary
                            )
                        )
                    }
                }
            }

            // Custom URL & Local File Import quick bar
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { showDownloadDialog = true },
                        enabled = !isBusy && !prefs.airGapLockEnabled,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("download_model_url_button"),
                        shape = MaterialTheme.shapes.small
                    ) {
                        Icon(Icons.Filled.Link, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Custom URL", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    OutlinedButton(
                        onClick = { folderPickerLauncher.launch(null) },
                        enabled = !isBusy,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("import_model_folder_button"),
                        shape = MaterialTheme.shapes.small
                    ) {
                        Icon(Icons.Filled.CreateNewFolder, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Import Local", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }

            // Catalog Cards
            items(filteredCatalog, key = { it.spec.id }) { evaluated ->
                CatalogModelCard(
                    item = evaluated,
                    isBusy = isBusy,
                    airGapLocked = prefs.airGapLockEnabled,
                    onDownloadClick = { viewModel.onCatalogModelDownloadClick(evaluated.spec) }
                )
            }
        } else {
            // Installed Models Tab
            item {
                ObsidianCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                text = "LOCAL WEIGHT STORAGE",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "${formatByteSize(storageBytes)} • ${models.size} bundle${if (models.size == 1) "" else "s"}",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        OutlinedButton(
                            onClick = viewModel::evictFromRam,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("models_evict_ram_button"),
                            shape = MaterialTheme.shapes.small
                        ) {
                            Icon(Icons.Filled.CleaningServices, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Free RAM")
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { folderPickerLauncher.launch(null) },
                            enabled = !isBusy,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp),
                            shape = MaterialTheme.shapes.small
                        ) {
                            Icon(Icons.Filled.CreateNewFolder, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.models_import_folder), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        OutlinedButton(
                            onClick = { filePickerLauncher.launch(arrayOf("*/*")) },
                            enabled = !isBusy,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("import_model_file_button"),
                            shape = MaterialTheme.shapes.small
                        ) {
                            Icon(Icons.Filled.FileUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("ZIP / ONNX", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }

            if (models.isEmpty()) {
                item {
                    ObsidianCard {
                        Text(
                            text = stringResource(R.string.models_empty_title),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Switch to 'Download Models' to fetch a compatible model directly from Hugging Face, or import local weights from device storage.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Button(
                            onClick = { selectedTab = 0 },
                            modifier = Modifier.heightIn(min = 48.dp),
                            shape = MaterialTheme.shapes.small
                        ) {
                            Text("Browse Compatible Models")
                        }
                    }
                }
            } else {
                items(models, key = { it.id }) { model ->
                    ModelWeightCard(
                        model = model,
                        onActivate = { viewModel.activateModel(model) },
                        onVerify = { viewModel.verifyIntegrity(model) },
                        onRequestDelete = { modelPendingDelete = model }
                    )
                }
            }
        }

        item { Spacer(modifier = Modifier.height(16.dp)) }
    }

    VariantPickerDialog(
        state = variantPickerState,
        onDismiss = viewModel::closeVariantPicker,
        onSelectFile = { spec, file -> viewModel.downloadSelectedVariant(spec, file) }
    )

    if (showDownloadDialog) {
        DirectUrlDownloadDialog(
            onDismiss = { showDownloadDialog = false },
            onConfirm = { url, name ->
                showDownloadDialog = false
                viewModel.downloadFromUrl(url, name)
            }
        )
    }

    modelPendingDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { modelPendingDelete = null },
            title = { Text("Shred Model Weights?") },
            text = {
                Text(
                    "Permanently delete '${target.displayName}' (${formatByteSize(target.sizeBytes)}) from local device storage? This cannot be undone."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.shredModel(target)
                        modelPendingDelete = null
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    modifier = Modifier.testTag("confirm_shred_model_button")
                ) {
                    Text("Shred Permanently")
                }
            },
            dismissButton = {
                TextButton(onClick = { modelPendingDelete = null }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ModelWeightCard(
    model: LocalModelEntity,
    onActivate: () -> Unit,
    onVerify: () -> Unit,
    onRequestDelete: () -> Unit
) {
    ObsidianCard(
        borderColor = if (model.isActive) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.outline
        }
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = model.displayName,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "${formatByteSize(model.sizeBytes)} • SHA256 ${model.sha256.take(12)}…",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            StatusPill(
                text = if (model.isActive) "ACTIVE" else model.parsedQuantization.label,
                containerColor = if (model.isActive) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.secondaryContainer
                },
                contentColor = if (model.isActive) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.secondary
                },
                leadingDot = model.isActive
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            StageStatusChip("TEXT", model.hasTextEncoder)
            StageStatusChip("UNET", model.hasUnet)
            StageStatusChip("VAE", model.hasVae)
            StageStatusChip("BPE", model.hasTokenizer)
            StatusPill(
                text = model.parsedEngine.label,
                containerColor = MaterialTheme.colorScheme.surfaceContainer,
                contentColor = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Spacer(modifier = Modifier.height(12.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = onActivate,
                enabled = !model.isActive,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("activate_model_${model.id}"),
                shape = MaterialTheme.shapes.small,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                )
            ) {
                Icon(Icons.Filled.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(if (model.isActive) "Active" else "Activate")
            }

            OutlinedButton(
                onClick = onVerify,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("verify_model_${model.id}"),
                shape = MaterialTheme.shapes.small
            ) {
                Icon(Icons.Filled.VerifiedUser, contentDescription = "Verify SHA-256", modifier = Modifier.size(16.dp))
            }

            OutlinedButton(
                onClick = onRequestDelete,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("delete_model_${model.id}"),
                shape = MaterialTheme.shapes.small,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.6f))
            ) {
                Icon(
                    imageVector = Icons.Filled.DeleteForever,
                    contentDescription = "Shred model weights",
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@Composable
private fun StageStatusChip(label: String, present: Boolean) {
    StatusPill(
        text = if (present) "✓ $label" else "× $label",
        containerColor = if (present) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainer
        },
        contentColor = if (present) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        }
    )
}

@Composable
private fun DirectUrlDownloadDialog(
    onDismiss: () -> Unit,
    onConfirm: (url: String, customName: String?) -> Unit
) {
    var url by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Download from Direct URL") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Paste a direct link to any .zip, .onnx, or .gguf image model archive. Downloaded directly into private app storage.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Display Name (optional)") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("download_name_input")
                )
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text("Direct HTTPS URL") },
                    placeholder = { Text("https://huggingface.co/…/model.zip") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("download_url_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(url, name.ifBlank { null }) },
                enabled = url.trim().startsWith("http", ignoreCase = true),
                modifier = Modifier.testTag("confirm_download_url_button")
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
