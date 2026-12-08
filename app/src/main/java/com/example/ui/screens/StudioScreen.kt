package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Casino
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.R
import com.example.data.local.EngineType
import com.example.data.local.LocalModelEntity
import com.example.data.local.SchedulerType
import com.example.ui.components.ActionFeedbackBanner
import com.example.ui.components.CompactRamStrip
import com.example.ui.components.ObsidianCard
import com.example.ui.components.ScreenHeader
import com.example.ui.components.StatusPill
import com.example.viewmodel.GenerationUiState
import com.example.viewmodel.StudioViewModel
import java.io.File
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StudioScreen(
    viewModel: StudioViewModel,
    onNavigateToModels: () -> Unit,
    onNavigateToSystem: () -> Unit,
    modifier: Modifier = Modifier
) {
    val activeModel by viewModel.activeModel.collectAsStateWithLifecycle()
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    val hardware by viewModel.hardware.collectAsStateWithLifecycle()
    val params by viewModel.params.collectAsStateWithLifecycle()
    val genState by viewModel.generationState.collectAsStateWithLifecycle()
    val banner by viewModel.statusBanner.collectAsStateWithLifecycle()

    var showNegativePrompt by remember { mutableStateOf(false) }
    val isRunning = genState is GenerationUiState.Running

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        ScreenHeader(
            title = stringResource(R.string.app_name),
            subtitle = "Local uncensored image generation",
            airGapEnabled = prefs.airGapLockEnabled
        )

        ActionFeedbackBanner(
            message = banner,
            onDismiss = viewModel::dismissBanner
        )

        // Slim OGAM-style model + RAM bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .clip(MaterialTheme.shapes.small)
                    .clickable(onClick = onNavigateToModels)
                    .testTag("studio_switch_model_button"),
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(
                                if (activeModel != null || prefs.activeBackend == EngineType.LOCAL_DREAM_IPC) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.outlineVariant
                                }
                            )
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (prefs.activeBackend == EngineType.LOCAL_DREAM_IPC) {
                                "Loopback ${prefs.loopbackHost}:${prefs.loopbackPort}"
                            } else {
                                activeModel?.displayName ?: "Select local weights…"
                            },
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${hardware.availableRamMb} MB free • ${prefs.activeBackend.label}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Icon(
                        imageVector = Icons.Filled.FolderOpen,
                        contentDescription = "Manage local model weights",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        // Clean Light Studio Canvas
        StudioViewportCard(
            genState = genState,
            activeModel = activeModel,
            backend = prefs.activeBackend,
            useDarkTheme = prefs.useDarkTheme,
            onOpenModels = onNavigateToModels,
            onOpenSystem = onNavigateToSystem,
            onExportPhotos = viewModel::exportCompletedToPhotos,
            onApplyLowRam = viewModel::applyLowRamPreset,
            onRerollAndForge = {
                viewModel.randomizeSeed()
                viewModel.forge()
            }
        )

        // Unified Minimalist Composer Card
        ObsidianCard {
            OutlinedTextField(
                value = params.prompt,
                onValueChange = viewModel::updatePrompt,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("prompt_input"),
                placeholder = {
                    Text(
                        text = stringResource(R.string.studio_prompt_placeholder),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                },
                minLines = 3,
                maxLines = 5,
                enabled = !isRunning,
                shape = MaterialTheme.shapes.small,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                    unfocusedBorderColor = MaterialTheme.colorScheme.outline,
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow
                )
            )

            AnimatedVisibility(visible = showNegativePrompt || params.negativePrompt.isNotBlank()) {
                Column {
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = params.negativePrompt,
                        onValueChange = viewModel::updateNegativePrompt,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("negative_prompt_input"),
                        label = { Text(stringResource(R.string.studio_negative_label)) },
                        placeholder = { Text(stringResource(R.string.studio_negative_placeholder)) },
                        minLines = 1,
                        maxLines = 3,
                        enabled = !isRunning,
                        shape = MaterialTheme.shapes.small,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                            unfocusedBorderColor = MaterialTheme.colorScheme.outline,
                            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow
                        )
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Quick Utility Row (Negative toggle, compact summary, Parameters toggle)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    TextButton(
                        onClick = { showNegativePrompt = !showNegativePrompt },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("toggle_negative_prompt_button")
                    ) {
                        Text(
                            text = if (showNegativePrompt) "Hide Negative" else "+ Negative",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        text = "${params.width}px • ${params.steps}st • ${params.scheduler.label}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                IconButton(
                    onClick = viewModel::toggleParamsExpanded,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("toggle_parameters_drawer")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Tune,
                        contentDescription = "Toggle generation parameters",
                        tint = if (params.paramsExpanded) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
            }

            // Expandable Parameters Panel inside the Composer
            AnimatedVisibility(
                visible = params.paramsExpanded,
                enter = expandVertically(spring(stiffness = Spring.StiffnessMediumLow)),
                exit = shrinkVertically(spring(stiffness = Spring.StiffnessMediumLow))
            ) {
                Column(
                    modifier = Modifier.padding(top = 6.dp, bottom = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline)

                    // Backend Mode
                    Text(
                        text = "INFERENCE ENGINE",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        EngineType.entries.forEach { engine ->
                            FilterChip(
                                selected = prefs.activeBackend == engine,
                                onClick = { viewModel.switchBackend(engine) },
                                label = { Text(engine.label, style = MaterialTheme.typography.labelMedium) },
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("backend_chip_${engine.name.lowercase()}"),
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                    selectedLabelColor = MaterialTheme.colorScheme.primary
                                )
                            )
                        }
                    }

                    // Resolution Presets
                    Text(
                        text = "RESOLUTION",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    val presets = listOf(
                        Triple(256, 256, "256² Fast"),
                        Triple(384, 384, "384² Mid"),
                        Triple(512, 512, "512² SD"),
                        Triple(768, 768, "768² HD")
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        presets.forEach { (w, h, label) ->
                            FilterChip(
                                selected = params.width == w && params.height == h,
                                onClick = { viewModel.updateResolution(w, h) },
                                label = { Text(label, style = MaterialTheme.typography.labelMedium) },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("resolution_chip_${w}x$h"),
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                    selectedLabelColor = MaterialTheme.colorScheme.primary
                                )
                            )
                        }
                    }

                    // Steps & CFG Sliders
                    Column {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("STEPS", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("${params.steps}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                        }
                        Slider(
                            value = params.steps.toFloat(),
                            onValueChange = { viewModel.updateSteps(it.roundToInt()) },
                            valueRange = 4f..40f,
                            enabled = !isRunning,
                            modifier = Modifier.testTag("steps_slider"),
                            colors = SliderDefaults.colors(
                                thumbColor = MaterialTheme.colorScheme.primary,
                                activeTrackColor = MaterialTheme.colorScheme.primary
                            )
                        )
                    }

                    Column {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("CFG SCALE", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                String.format(Locale.US, "%.1f", params.cfgScale),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Slider(
                            value = params.cfgScale,
                            onValueChange = { viewModel.updateCfgScale((it * 2f).roundToInt() / 2f) },
                            valueRange = 1.0f..14.0f,
                            enabled = !isRunning,
                            modifier = Modifier.testTag("cfg_slider"),
                            colors = SliderDefaults.colors(
                                thumbColor = MaterialTheme.colorScheme.primary,
                                activeTrackColor = MaterialTheme.colorScheme.primary
                            )
                        )
                    }

                    // Scheduler Picker
                    Text(
                        text = "SCHEDULER",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        SchedulerType.entries.forEach { sched ->
                            FilterChip(
                                selected = params.scheduler == sched,
                                onClick = { viewModel.updateScheduler(sched) },
                                label = { Text(sched.label, style = MaterialTheme.typography.labelMedium) },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("scheduler_chip_${sched.id}"),
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                    selectedLabelColor = MaterialTheme.colorScheme.primary
                                )
                            )
                        }
                    }

                    // Seed Input
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = params.seed.toString(),
                            onValueChange = viewModel::updateSeedText,
                            label = { Text("Seed") },
                            singleLine = true,
                            enabled = !isRunning,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("seed_input")
                        )
                        IconButton(
                            onClick = viewModel::toggleSeedLock,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("seed_lock_button")
                        ) {
                            Icon(
                                imageVector = if (params.seedLocked) Icons.Filled.Lock else Icons.Filled.LockOpen,
                                contentDescription = if (params.seedLocked) "Unlock seed" else "Lock seed",
                                tint = if (params.seedLocked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(
                            onClick = viewModel::randomizeSeed,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("seed_randomize_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Casino,
                                contentDescription = "Randomize seed",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            // Primary Generate / Abort Button
            if (isRunning) {
                Button(
                    onClick = viewModel::abort,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("abort_generation_button"),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    shape = MaterialTheme.shapes.small
                ) {
                    Icon(Icons.Filled.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.studio_abort_button),
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            } else {
                Button(
                    onClick = viewModel::forge,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("forge_image_button"),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    shape = MaterialTheme.shapes.small
                ) {
                    Icon(Icons.Filled.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.studio_forge_button),
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
        }

        CompactRamStrip(
            hardware = hardware,
            backendLabel = "No content filters • Local only"
        )

        Spacer(modifier = Modifier.height(8.dp))
    }
}

@Composable
private fun StudioViewportCard(
    genState: GenerationUiState,
    activeModel: LocalModelEntity?,
    backend: EngineType,
    useDarkTheme: Boolean,
    onOpenModels: () -> Unit,
    onOpenSystem: () -> Unit,
    onExportPhotos: () -> Unit,
    onApplyLowRam: () -> Unit,
    onRerollAndForge: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        when (genState) {
            is GenerationUiState.Completed -> {
                Column {
                    AsyncImage(
                        model = File(genState.image.filePath),
                        contentDescription = "Generated image: ${genState.image.prompt}",
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(1f),
                        contentScale = ContentScale.Crop
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Seed ${genState.image.seed}",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "${genState.image.width}×${genState.image.height} • ${String.format(Locale.US, "%.1fs", genState.image.inferenceTimeMs / 1000.0)} • ${genState.image.peakRamMb} MB peak",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            IconButton(
                                onClick = onRerollAndForge,
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("viewport_reroll_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Casino,
                                    contentDescription = "Regenerate with new seed",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(
                                onClick = onExportPhotos,
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("viewport_export_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Download,
                                    contentDescription = "Export image to Photos",
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }
            }

            is GenerationUiState.Running -> {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        StatusPill(
                            text = genState.progress.stageName.uppercase(),
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.primary,
                            leadingDot = true
                        )
                        Text(
                            text = String.format(Locale.US, "%.1fs", genState.elapsedMs / 1000.0),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        text = genState.progress.detail,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    LinearProgressIndicator(
                        progress = { genState.progress.fraction },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(CircleShape),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surfaceContainer,
                        strokeCap = StrokeCap.Round
                    )
                    Text(
                        text = "Processing locally on-device with stage-wise memory release",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            is GenerationUiState.Error -> {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.ErrorOutline,
                            contentDescription = "Inference error",
                            tint = MaterialTheme.colorScheme.error
                        )
                        Text(
                            text = "Generation Stopped",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                    Text(
                        text = genState.message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (genState.suggestLowRam) {
                            OutlinedButton(
                                onClick = onApplyLowRam,
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("error_low_ram_button")
                            ) {
                                Text("256² Low-RAM")
                            }
                        }
                        OutlinedButton(
                            onClick = if (backend == EngineType.ONNX_LOCAL) onOpenModels else onOpenSystem,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("error_recovery_button")
                        ) {
                            Text(if (backend == EngineType.ONNX_LOCAL) "Manage Models" else "Loopback Setup")
                        }
                    }
                }
            }

            GenerationUiState.Idle -> {
                val bgDrawable = if (useDarkTheme) {
                    R.drawable.img_studio_darkroom_1796421900483
                } else {
                    R.drawable.img_light_canvas_1796435590168
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(196.dp)
                ) {
                    Image(
                        painter = painterResource(bgDrawable),
                        contentDescription = "Minimalist local image generation canvas",
                        contentScale = ContentScale.Crop,
                        alpha = if (useDarkTheme) 0.45f else 0.7f,
                        modifier = Modifier.fillMaxSize()
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(18.dp),
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        val needsWeights = backend == EngineType.ONNX_LOCAL && activeModel == null
                        StatusPill(
                            text = when {
                                needsWeights -> "WEIGHTS REQUIRED"
                                backend == EngineType.LOCAL_DREAM_IPC -> "LOOPBACK READY"
                                else -> "READY • LOCAL"
                            },
                            containerColor = if (needsWeights) {
                                MaterialTheme.colorScheme.surface.copy(alpha = 0.92f)
                            } else {
                                MaterialTheme.colorScheme.primaryContainer
                            },
                            contentColor = if (needsWeights) {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            } else {
                                MaterialTheme.colorScheme.primary
                            },
                            leadingDot = !needsWeights
                        )

                        Column {
                            Text(
                                text = if (needsWeights) {
                                    "Load local weights to start"
                                } else {
                                    "Ready to generate offline"
                                },
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = if (needsWeights) {
                                    "Import an ONNX folder or ZIP bundle in Models, or connect a 127.0.0.1 daemon."
                                } else {
                                    "Type a prompt below — images render privately on your hardware."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (needsWeights) {
                                Spacer(modifier = Modifier.height(10.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(
                                        onClick = onOpenModels,
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .testTag("empty_studio_open_models_button"),
                                        shape = MaterialTheme.shapes.small
                                    ) {
                                        Text("Open Models")
                                    }
                                    OutlinedButton(
                                        onClick = onOpenSystem,
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .testTag("empty_studio_ipc_button"),
                                        shape = MaterialTheme.shapes.small
                                    ) {
                                        Text("Loopback")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
