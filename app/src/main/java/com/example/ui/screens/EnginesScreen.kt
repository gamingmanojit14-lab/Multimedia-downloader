package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.HealthAndSafety
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.SettingsSuggest
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Update
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.runtime.RuntimeHealthSnapshot
import com.example.core.termux.TermuxConnectionState
import com.example.core.termux.TermuxEnvironmentSnapshot
import com.example.core.termux.TermuxPackageSpec
import com.example.data.local.entity.DownloadEngineEntity
import com.example.ui.components.EngineStatusCard
import com.example.ui.components.StatusPill
import com.example.ui.components.formatByteCount
import com.example.ui.theme.LocalMediaXColors
import com.example.ui.theme.MonoTextStyles

private sealed class PendingTermuxAction(val title: String, val summary: String) {
    data object InstallAll : PendingTermuxAction(
        "Install All Termux Packages",
        "Install python, ffmpeg, aria2, curl, wget, git, jq, openssl, nodejs, yt-dlp, gallery-dl, streamlink, you-get, and lux inside Termux. Already-installed healthy tools will be skipped."
    )
    data class InstallSelected(val ids: List<String>) : PendingTermuxAction(
        "Install Selected Termux Packages",
        "Install inside Termux: ${ids.joinToString(", ")}"
    )
    data object UpdateAll : PendingTermuxAction(
        "Update All Termux Packages",
        "Run pkg update && pkg upgrade and pip upgrade for installed Python downloaders inside Termux."
    )
    data object Repair : PendingTermuxAction(
        "Repair Termux Environment",
        "Run dpkg --configure -a and pkg install -f inside Termux, and verify MediaX local workspace folders."
    )
}

@Composable
fun EnginesScreen(
    health: RuntimeHealthSnapshot?,
    termuxSnapshot: TermuxEnvironmentSnapshot,
    packageSpecs: List<TermuxPackageSpec>,
    installLogs: List<String>,
    isInstalling: Boolean,
    engines: List<DownloadEngineEntity>,
    isAdvancedMode: Boolean,
    logsDialog: Pair<String, List<String>>?,
    onOpenSetupWizard: () -> Unit,
    onVerifyTermux: () -> Unit,
    onInstallAllPackages: () -> Unit,
    onInstallSelectedPackages: (List<String>) -> Unit,
    onUpdateAllPackages: () -> Unit,
    onRepairRuntime: () -> Unit,
    onOpenTerminal: () -> Unit,
    onToggleEngine: (String, Boolean) -> Unit,
    onTestEngine: (String) -> Unit,
    onUpdateEngine: (String) -> Unit,
    onViewLogs: (String) -> Unit,
    onDismissLogs: () -> Unit
) {
    val extColors = LocalMediaXColors.current
    var showSelectPackagesDialog by remember { mutableStateOf(false) }
    var pendingAction by remember { mutableStateOf<PendingTermuxAction?>(null) }
    var selectedPkgIds by remember {
        mutableStateOf(setOf("python", "ffmpeg", "yt-dlp", "aria2", "curl", "wget"))
    }

    val termuxReady = termuxSnapshot.connectionState == TermuxConnectionState.CONNECTED_READY

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = 640.dp)
                .fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Text("Engine & Termux Manager", style = MaterialTheme.typography.headlineMedium)
            }

            // Termux External Execution Overview Card
            item {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, extColors.hairlineBorder)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text("Termux External Linux Backend", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    text = "${termuxSnapshot.termuxVersionName} • ${termuxSnapshot.termuxArch ?: termuxSnapshot.deviceArch}",
                                    style = MonoTextStyles.telemetry,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            StatusPill(
                                text = termuxSnapshot.connectionState.name,
                                bg = if (termuxReady) extColors.healthy.copy(alpha = 0.16f) else extColors.warning.copy(alpha = 0.16f),
                                fg = if (termuxReady) extColors.healthy else extColors.warning
                            )
                        }

                        Text(
                            text = "CLI tools (yt-dlp, FFmpeg, FFprobe, aria2, gallery-dl, Streamlink) run inside Termux via RUN_COMMAND. MediaX's built-in Kotlin HTTP and HLS/DASH engines run natively without Termux.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        Text(
                            text = "Workspace: ${formatByteCount(health?.storageUsedBytes ?: 0L)} used • RUN_COMMAND: ${if (termuxSnapshot.hasRunCommandPermission) "Granted" else "Not Granted"}",
                            style = MonoTextStyles.badge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = onOpenSetupWizard,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("open_termux_wizard_button")
                            ) {
                                Icon(Icons.Rounded.SettingsSuggest, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Setup Wizard", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            FilledTonalButton(
                                onClick = onVerifyTermux,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("health_check_button")
                            ) {
                                Icon(Icons.Rounded.HealthAndSafety, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Verify", maxLines = 1)
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilledTonalButton(
                                onClick = { pendingAction = PendingTermuxAction.InstallAll },
                                enabled = !isInstalling && termuxSnapshot.isTermuxInstalled && termuxSnapshot.hasRunCommandPermission,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("install_all_packages_button")
                            ) {
                                if (isInstalling) {
                                    CircularProgressIndicator(modifier = Modifier.size(15.dp), strokeWidth = 2.dp)
                                } else {
                                    Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                }
                                Spacer(Modifier.width(4.dp))
                                Text("Install All", maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = { showSelectPackagesDialog = true },
                                enabled = !isInstalling && termuxSnapshot.isTermuxInstalled && termuxSnapshot.hasRunCommandPermission,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("select_packages_button")
                            ) {
                                Text("Select Pkgs", maxLines = 1)
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = { pendingAction = PendingTermuxAction.UpdateAll },
                                enabled = !isInstalling && termuxSnapshot.isTermuxInstalled && termuxSnapshot.hasRunCommandPermission,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("update_all_packages_button")
                            ) {
                                Icon(Icons.Rounded.Update, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Update All", maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = { pendingAction = PendingTermuxAction.Repair },
                                enabled = !isInstalling,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("repair_runtime_button")
                            ) {
                                Icon(Icons.Rounded.Build, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Repair", maxLines = 1)
                            }
                        }

                        if (installLogs.isNotEmpty()) {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = MaterialTheme.shapes.medium,
                                color = MaterialTheme.colorScheme.surfaceContainerHigh
                            ) {
                                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text("Recent Termux Package Logs", style = MaterialTheme.typography.labelMedium)
                                    installLogs.takeLast(5).forEach { line ->
                                        Text(
                                            text = line,
                                            style = MonoTextStyles.terminal,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }

                        if (isAdvancedMode) {
                            Button(
                                onClick = onOpenTerminal,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("open_terminal_button")
                            ) {
                                Icon(Icons.Rounded.Terminal, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Open Diagnostics Console")
                            }
                        }
                    }
                }
            }

            item {
                val nativeCount = engines.count { it.isBuiltInNative }
                val termuxInstalledCount = engines.count { !it.isBuiltInNative && it.isInstalled }
                val termuxTotalCount = engines.count { !it.isBuiltInNative }
                Text(
                    text = "Engines ($nativeCount Native Kotlin • $termuxInstalledCount/$termuxTotalCount Termux Ready)",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            items(engines, key = { it.engineId }) { engine ->
                EngineStatusCard(
                    engine = engine,
                    onToggleEnabled = { onToggleEngine(engine.engineId, it) },
                    onTestEngine = { onTestEngine(engine.engineId) },
                    onUpdateEngine = { onUpdateEngine(engine.engineId) },
                    onViewLogs = { onViewLogs(engine.displayName) },
                    onInstallEngine = {
                        val pkgId = if (engine.engineId == "ffprobe") "ffmpeg" else engine.engineId
                        pendingAction = PendingTermuxAction.InstallSelected(listOf(pkgId))
                    },
                    onRepairEngine = { pendingAction = PendingTermuxAction.Repair }
                )
            }
        }
    }

    if (showSelectPackagesDialog) {
        AlertDialog(
            onDismissRequest = { showSelectPackagesDialog = false },
            title = { Text("Select Termux Packages") },
            text = {
                LazyColumn(
                    modifier = Modifier.height(280.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    items(packageSpecs.size) { index ->
                        val spec = packageSpecs[index]
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .minimumInteractiveComponentSize(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = spec.id in selectedPkgIds,
                                onCheckedChange = { checked ->
                                    selectedPkgIds = if (checked) selectedPkgIds + spec.id else selectedPkgIds - spec.id
                                }
                            )
                            Column(modifier = Modifier.padding(start = 6.dp)) {
                                Text(spec.displayName, style = MaterialTheme.typography.titleSmall)
                                Text(spec.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showSelectPackagesDialog = false
                        pendingAction = PendingTermuxAction.InstallSelected(selectedPkgIds.toList())
                    },
                    enabled = selectedPkgIds.isNotEmpty()
                ) {
                    Text("Continue")
                }
            },
            dismissButton = {
                TextButton(onClick = { showSelectPackagesDialog = false }) { Text("Cancel") }
            }
        )
    }

    pendingAction?.let { action ->
        AlertDialog(
            onDismissRequest = { pendingAction = null },
            icon = { Icon(Icons.Rounded.Security, contentDescription = null) },
            title = { Text(action.title) },
            text = { Text("${action.summary}\n\nConfirm executing this authorized Termux RUN_COMMAND operation?") },
            confirmButton = {
                Button(
                    onClick = {
                        pendingAction = null
                        when (action) {
                            PendingTermuxAction.InstallAll -> onInstallAllPackages()
                            is PendingTermuxAction.InstallSelected -> onInstallSelectedPackages(action.ids)
                            PendingTermuxAction.UpdateAll -> onUpdateAllPackages()
                            PendingTermuxAction.Repair -> onRepairRuntime()
                        }
                    }
                ) {
                    Text("Authorize")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingAction = null }) { Text("Cancel") }
            }
        )
    }

    if (logsDialog != null) {
        val (title, lines) = logsDialog
        AlertDialog(
            onDismissRequest = onDismissLogs,
            title = { Text("$title Logs") },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(260.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    lines.forEach { line ->
                        Text(text = line, style = MonoTextStyles.terminal)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = onDismissLogs) { Text("Close") }
            }
        )
    }
}
