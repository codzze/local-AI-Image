package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.NetworkPing
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.engine.formatByteSize
import com.example.ui.components.ActionFeedbackBanner
import com.example.ui.components.HardwareTelemetryStrip
import com.example.ui.components.ObsidianCard
import com.example.ui.components.ScreenHeader
import com.example.ui.components.StatusPill
import com.example.viewmodel.SystemViewModel
import kotlin.math.roundToInt

@Composable
fun SystemScreen(
    viewModel: SystemViewModel,
    modifier: Modifier = Modifier
) {
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    val hardware by viewModel.hardware.collectAsStateWithLifecycle()
    val loopbackHealth by viewModel.loopbackHealth.collectAsStateWithLifecycle()
    val isProbing by viewModel.isProbingLoopback.collectAsStateWithLifecycle()
    val modelsBytes by viewModel.modelsStorageBytes.collectAsStateWithLifecycle()
    val vaultBytes by viewModel.vaultStorageBytes.collectAsStateWithLifecycle()
    val notice by viewModel.notice.collectAsStateWithLifecycle()

    var hostField by remember(prefs.loopbackHost) { mutableStateOf(prefs.loopbackHost) }
    var portField by remember(prefs.loopbackPort) { mutableStateOf(prefs.loopbackPort.toString()) }
    var showWipeDialog by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        viewModel.refreshTelemetry()
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        ScreenHeader(
            title = stringResource(R.string.system_header_title),
            subtitle = stringResource(R.string.system_header_subtitle),
            airGapEnabled = prefs.airGapLockEnabled
        )

        ActionFeedbackBanner(
            message = notice,
            onDismiss = viewModel::dismissNotice
        )

        HardwareTelemetryStrip(
            hardware = hardware,
            backendLabel = prefs.activeBackend.label
        )

        // Hardware & Memory Optimization Card
        ObsidianCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "LOW-POWER & MEMORY TUNING",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                TextButton(
                    onClick = viewModel::forceEvictMemory,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("system_evict_ram_button")
                ) {
                    Icon(Icons.Filled.CleaningServices, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Evict RAM")
                }
            }

            Text(
                text = "Detected Accelerator: ${hardware.acceleratorHint}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.secondary
            )
            Spacer(modifier = Modifier.height(10.dp))

            SettingToggleRow(
                title = stringResource(R.string.system_stage_unload_title),
                description = stringResource(R.string.system_stage_unload_desc),
                checked = prefs.aggressiveMemoryUnload,
                onCheckedChange = viewModel::setAggressiveMemoryUnload,
                testTag = "toggle_aggressive_unload"
            )

            Spacer(modifier = Modifier.height(10.dp))

            SettingToggleRow(
                title = stringResource(R.string.system_nnapi_title),
                description = stringResource(R.string.system_nnapi_desc),
                checked = prefs.useNnapiDelegate,
                onCheckedChange = viewModel::setUseNnapiDelegate,
                testTag = "toggle_nnapi_delegate"
            )

            Spacer(modifier = Modifier.height(12.dp))

            val maxCores = hardware.cpuCores.coerceIn(2, 12)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "CPU INFERENCE THREAD CAP",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "${prefs.cpuThreadCount} / $maxCores threads",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Slider(
                value = prefs.cpuThreadCount.coerceIn(1, maxCores).toFloat(),
                onValueChange = { viewModel.setCpuThreadCount(it.roundToInt()) },
                valueRange = 1f..maxCores.toFloat(),
                steps = (maxCores - 2).coerceAtLeast(0),
                modifier = Modifier.testTag("cpu_threads_slider")
            )
            Text(
                text = "Capping threads at ~50% of cores avoids thermal throttling on battery power.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // Appearance & Air-Gap Lock Card
        ObsidianCard {
            Text(
                text = "APPEARANCE & PRIVACY",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(modifier = Modifier.height(8.dp))
            SettingToggleRow(
                title = "Dark Mode",
                description = "Switch between crisp OGAM Light Mode (default) and Dark Mode.",
                checked = prefs.useDarkTheme,
                onCheckedChange = viewModel::setUseDarkTheme,
                testTag = "toggle_dark_theme"
            )
            Spacer(modifier = Modifier.height(10.dp))
            SettingToggleRow(
                title = stringResource(R.string.system_airgap_title),
                description = stringResource(R.string.system_airgap_desc),
                checked = prefs.airGapLockEnabled,
                onCheckedChange = viewModel::setAirGapLock,
                testTag = "toggle_airgap_lock"
            )
        }

        // OGAM local-dream / sd.cpp Loopback IPC Card
        ObsidianCard {
            Text(
                text = "OGAM LOCAL-DREAM LOOPBACK IPC",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.secondary
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Connect to an on-device local-dream (Snapdragon QNN / MNN) or sd.cpp HTTP server on 127.0.0.1.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = hostField,
                    onValueChange = { hostField = it },
                    label = { Text("Host") },
                    singleLine = true,
                    modifier = Modifier
                        .weight(1.6f)
                        .testTag("loopback_host_input")
                )
                OutlinedTextField(
                    value = portField,
                    onValueChange = { portField = it.filter { ch -> ch.isDigit() }.take(5) },
                    label = { Text("Port") },
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("loopback_port_input")
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = { viewModel.saveLoopbackEndpoint(hostField, portField) },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("save_loopback_button")
                ) {
                    Text("Save Endpoint")
                }
                Button(
                    onClick = viewModel::testLoopbackHealth,
                    enabled = !isProbing,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("ping_loopback_button"),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.secondary,
                        contentColor = MaterialTheme.colorScheme.onSecondary
                    )
                ) {
                    if (isProbing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onSecondary
                        )
                    } else {
                        Icon(Icons.Filled.NetworkPing, contentDescription = null, modifier = Modifier.size(16.dp))
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Ping /health")
                }
            }

            loopbackHealth?.let { status ->
                Spacer(modifier = Modifier.height(10.dp))
                StatusPill(
                    text = if (status.isReachable) "ONLINE • ${status.latencyMs}ms" else "UNREACHABLE",
                    containerColor = if (status.isReachable) {
                        MaterialTheme.colorScheme.tertiaryContainer
                    } else {
                        MaterialTheme.colorScheme.errorContainer
                    },
                    contentColor = if (status.isReachable) {
                        MaterialTheme.colorScheme.tertiary
                    } else {
                        MaterialTheme.colorScheme.error
                    },
                    leadingDot = true
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = status.message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (status.discoveredModels.isNotEmpty()) {
                    Text(
                        text = "Daemon models: ${status.discoveredModels.joinToString(", ")}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.secondary
                    )
                }
            }
        }

        // Zero-Telemetry Audit & Storage Cleanup Card
        ObsidianCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.VerifiedUser,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "ZERO-TELEMETRY AUDIT",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.tertiary
                    )
                }
                TextButton(
                    onClick = viewModel::refreshTelemetry,
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Icon(Icons.Filled.Refresh, contentDescription = "Refresh audit", modifier = Modifier.size(16.dp))
                }
            }

            AuditLine("Firebase / AppCheck / Analytics", "STRIPPED")
            AuditLine("LLM / Whisper / RAG Bloat", "REMOVED")
            AuditLine("Android Cloud Auto-Backup", "DISABLED")
            AuditLine("Broad Storage / Mic / GPS Permissions", "NONE")
            AuditLine("Local Model Weights", formatByteSize(modelsBytes))
            AuditLine("Private Darkroom Vault", formatByteSize(vaultBytes))

            Spacer(modifier = Modifier.height(12.dp))

            OutlinedButton(
                onClick = { showWipeDialog = true },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("wipe_vault_button"),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.7f))
            ) {
                Icon(
                    imageVector = Icons.Filled.DeleteSweep,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.system_wipe_vault),
                    color = MaterialTheme.colorScheme.error
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))
    }

    if (showWipeDialog) {
        AlertDialog(
            onDismissRequest = { showWipeDialog = false },
            title = { Text("Wipe Vault & Temp Cache?") },
            text = {
                Text("Permanently shred all locally stored generated images and temporary buffers. Your imported model weights will remain intact.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.wipeVaultAndCache()
                        showWipeDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    modifier = Modifier.testTag("confirm_wipe_vault_button")
                ) {
                    Text("Wipe Vault")
                }
            },
            dismissButton = {
                TextButton(onClick = { showWipeDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun SettingToggleRow(
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag),
            colors = SwitchDefaults.colors(
                checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                checkedTrackColor = MaterialTheme.colorScheme.primary
            )
        )
    }
}

@Composable
private fun AuditLine(label: String, status: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = status,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.tertiary
        )
    }
}
