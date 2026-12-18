package com.example.ui.screens

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.termux.TermuxConnectionState
import com.example.core.termux.TermuxEnvironmentSnapshot
import com.example.core.termux.TermuxPackageSpec
import com.example.ui.components.StatusPill
import com.example.ui.theme.LocalMediaXColors
import com.example.ui.theme.MonoTextStyles

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TermuxSetupWizardScreen(
    snapshot: TermuxEnvironmentSnapshot,
    setupCommand: String,
    packageSpecs: List<TermuxPackageSpec>,
    installLogs: List<String>,
    isInstalling: Boolean,
    onBackOrSkip: () -> Unit,
    onFinishWizard: () -> Unit,
    onRecheckLocal: () -> Unit,
    onOpenMediaXAppInfo: () -> Unit,
    onOpenTermux: () -> Unit,
    onCopySetupCommand: () -> Unit,
    onVerifySetup: () -> Unit,
    onInstallAllPackages: () -> Unit,
    onInstallSelectedPackages: (List<String>) -> Unit
) {
    BackHandler { onBackOrSkip() }

    val extColors = LocalMediaXColors.current
    var showSelectPackagesDialog by remember { mutableStateOf(false) }
    var showInstallConfirmDialog by remember { mutableStateOf(false) }
    var pendingSelectedPackages by remember { mutableStateOf<List<String>?>(null) }
    var selectedIds by remember {
        mutableStateOf(setOf("python", "ffmpeg", "yt-dlp", "aria2", "curl", "wget"))
    }

    val completedStepsCount = listOf(
        snapshot.isTermuxInstalled,
        snapshot.isTermuxInstalled,
        snapshot.hasRunCommandPermission,
        snapshot.hasRunCommandPermission,
        snapshot.allowExternalAppsEnabled == true,
        snapshot.allowExternalAppsEnabled == true,
        snapshot.connectionState == TermuxConnectionState.CONNECTED_READY,
        snapshot.tools.values.any { it.isHealthy }
    ).count { it }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBackOrSkip) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                title = {
                    Column {
                        Text("Termux Setup Wizard", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "External Linux Package Environment ($completedStepsCount/8 steps)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                actions = {
                    TextButton(onClick = onBackOrSkip, modifier = Modifier.testTag("wizard_skip_button")) {
                        Text("Skip")
                    }
                }
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            LazyColumn(
                modifier = Modifier
                    .widthIn(max = 640.dp)
                    .fillMaxSize()
                    .testTag("wizard_list"),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    LinearProgressIndicator(
                        progress = { (completedStepsCount / 8f).coerceIn(0.05f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(CircleShape),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surfaceContainerHigh
                    )
                }

                // Steps 1 & 2: Detect Termux & Installation Status
                item {
                    WizardStepCard(
                        stepLabel = "Steps 1–2 • Detect Termux",
                        title = if (snapshot.isTermuxInstalled) "Termux Detected (${snapshot.termuxVersionName})" else "Termux Not Installed",
                        isComplete = snapshot.isTermuxInstalled,
                        statusPill = if (snapshot.isTermuxInstalled) "INSTALLED" else "MISSING"
                    ) {
                        Text(
                            text = if (snapshot.isTermuxInstalled) {
                                "Package com.termux is present (${snapshot.deviceArch}). RUN_COMMAND service available: ${if (snapshot.isRunCommandServiceAvailable) "Yes" else "Check Termux version"}."
                            } else {
                                "Install Termux (com.termux, F-Droid/GitHub release recommended) to enable yt-dlp, FFmpeg, FFprobe, aria2, gallery-dl, and Streamlink. MediaX's built-in Kotlin HTTP and HLS/DASH engines work even without Termux."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilledTonalButton(
                                onClick = onRecheckLocal,
                                modifier = Modifier.testTag("wizard_recheck_termux")
                            ) {
                                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Recheck")
                            }
                            if (snapshot.isTermuxInstalled) {
                                OutlinedButton(onClick = onOpenTermux) {
                                    Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Open Termux")
                                }
                            }
                        }
                    }
                }

                // Steps 3 & 4: RUN_COMMAND Permission & App Info
                item {
                    WizardStepCard(
                        stepLabel = "Steps 3–4 • RUN_COMMAND Permission",
                        title = "Allow MediaX to Run Termux Commands",
                        isComplete = snapshot.hasRunCommandPermission,
                        statusPill = if (snapshot.hasRunCommandPermission) "GRANTED" else "ACTION REQUIRED"
                    ) {
                        Text(
                            text = "MediaX requires com.termux.permission.RUN_COMMAND to pass structured download and inspection commands to Termux's background RunCommandService. Android requires granting this permission manually in App Info → Permissions → Additional permissions.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = onOpenMediaXAppInfo,
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("wizard_open_app_info")
                            ) {
                                Icon(Icons.Rounded.Settings, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Open App Info")
                            }
                            FilledTonalButton(
                                onClick = onRecheckLocal,
                                modifier = Modifier.height(48.dp)
                            ) {
                                Text("Recheck Permission")
                            }
                        }
                    }
                }

                // Steps 5 & 6: allow-external-apps=true & Copyable Setup Command
                item {
                    val extAppsOk = snapshot.allowExternalAppsEnabled == true
                    WizardStepCard(
                        stepLabel = "Steps 5–6 • Termux Configuration & Storage",
                        title = "Enable allow-external-apps & Shared Storage",
                        isComplete = extAppsOk,
                        statusPill = when (snapshot.allowExternalAppsEnabled) {
                            true -> "ENABLED"
                            false -> "DISABLED"
                            null -> "UNVERIFIED"
                        }
                    ) {
                        Text(
                            text = "Termux blocks external intents until 'allow-external-apps=true' is added to ~/.termux/termux.properties and settings are reloaded. MediaX never modifies ~/.termux/termux.properties silently. Copy the command below, paste it into Termux, accept storage access if prompted, then return and tap Verify Setup.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            border = BorderStroke(1.dp, extColors.hairlineBorder)
                        ) {
                            Text(
                                text = setupCommand,
                                style = MonoTextStyles.terminal,
                                color = extColors.accentCyan,
                                modifier = Modifier
                                    .padding(12.dp)
                                    .testTag("wizard_setup_command_box")
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilledTonalButton(
                                onClick = onCopySetupCommand,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("wizard_copy_command")
                            ) {
                                Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Copy Command", maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = onOpenTermux,
                                enabled = snapshot.isTermuxInstalled,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("wizard_open_termux")
                            ) {
                                Icon(Icons.Rounded.Terminal, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Open Termux", maxLines = 1)
                            }
                        }
                    }
                }

                // Step 7: Verify Termux Environment
                item {
                    val verified = snapshot.connectionState == TermuxConnectionState.CONNECTED_READY
                    WizardStepCard(
                        stepLabel = "Step 7 • Verify Connection & Health",
                        title = if (verified) "Termux Connection Verified" else "Verify Termux Handshake",
                        isComplete = verified,
                        statusPill = snapshot.connectionState.name
                    ) {
                        Text(
                            text = buildString {
                                append("Device ABI: ${snapshot.deviceArch}")
                                snapshot.termuxArch?.let { append(" • Termux Arch: $it") }
                                append("\nShared storage (~/storage/shared): ")
                                append(
                                    when (snapshot.sharedStorageConfigured) {
                                        true -> "Configured"
                                        false -> "Missing (run termux-setup-storage)"
                                        null -> "Not verified yet"
                                    }
                                )
                            },
                            style = MonoTextStyles.telemetry,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        snapshot.lastError?.let { err ->
                            Text(
                                text = err,
                                style = MaterialTheme.typography.bodySmall,
                                color = extColors.warning
                            )
                        }
                        Button(
                            onClick = onVerifySetup,
                            enabled = snapshot.isTermuxInstalled && snapshot.hasRunCommandPermission,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("wizard_verify_setup")
                        ) {
                            Icon(Icons.Rounded.Verified, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Verify Setup via RUN_COMMAND")
                        }
                    }
                }

                // Step 8: Install Packages in Termux
                item {
                    val readyTools = snapshot.tools.values.count { it.isHealthy }
                    val allPackagesReady = packageSpecs.isNotEmpty() && readyTools >= packageSpecs.size
                    WizardStepCard(
                        stepLabel = "Step 8 • Install Media Packages in Termux",
                        title = if (allPackagesReady) "All Termux Media Engines Ready" else "Install yt-dlp, FFmpeg, aria2 & Tools",
                        isComplete = readyTools > 0,
                        statusPill = if (allPackagesReady) "ALL INSTALLED" else "$readyTools / ${packageSpecs.size} READY"
                    ) {
                        Text(
                            text = if (allPackagesReady) {
                                "All required packages are already installed and verified inside Termux. Future app launches will skip this setup wizard automatically."
                            } else {
                                "Packages are installed inside Termux's environment (never inside MediaX's private sandbox). Existing healthy executables are skipped automatically."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = {
                                    pendingSelectedPackages = null
                                    showInstallConfirmDialog = true
                                },
                                enabled = !isInstalling && snapshot.hasRunCommandPermission && snapshot.isTermuxInstalled,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("wizard_install_all")
                            ) {
                                if (isInstalling) {
                                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                } else {
                                    Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                }
                                Spacer(Modifier.width(6.dp))
                                Text("Install All", maxLines = 1)
                            }
                            FilledTonalButton(
                                onClick = { showSelectPackagesDialog = true },
                                enabled = !isInstalling && snapshot.hasRunCommandPermission && snapshot.isTermuxInstalled,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("wizard_install_selected")
                            ) {
                                Text("Choose Packages", maxLines = 1)
                            }
                        }

                        if (installLogs.isNotEmpty()) {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = MaterialTheme.shapes.medium,
                                color = MaterialTheme.colorScheme.surfaceContainerHigh
                            ) {
                                Column(
                                    modifier = Modifier.padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Text("Installation Output", style = MaterialTheme.typography.labelMedium)
                                    installLogs.takeLast(8).forEach { line ->
                                        Text(
                                            text = line,
                                            style = MonoTextStyles.terminal,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                item {
                    Button(
                        onClick = onFinishWizard,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("wizard_finish_button")
                    ) {
                        Text("Continue to MediaX")
                    }
                }
            }
        }
    }

    if (showSelectPackagesDialog) {
        AlertDialog(
            onDismissRequest = { showSelectPackagesDialog = false },
            title = { Text("Select Termux Packages") },
            text = {
                LazyColumn(
                    modifier = Modifier.height(300.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    items(packageSpecs.size) { index ->
                        val spec = packageSpecs[index]
                        val checked = spec.id in selectedIds
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .minimumInteractiveComponentSize(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = { isChecked ->
                                    selectedIds = if (isChecked) selectedIds + spec.id else selectedIds - spec.id
                                }
                            )
                            Column(modifier = Modifier.padding(start = 6.dp)) {
                                Text("${spec.displayName} (${spec.category})", style = MaterialTheme.typography.titleSmall)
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
                        pendingSelectedPackages = selectedIds.toList()
                        showInstallConfirmDialog = true
                    },
                    enabled = selectedIds.isNotEmpty()
                ) {
                    Text("Review Install (${selectedIds.size})")
                }
            },
            dismissButton = {
                TextButton(onClick = { showSelectPackagesDialog = false }) { Text("Cancel") }
            }
        )
    }

    if (showInstallConfirmDialog) {
        val targetLabel = pendingSelectedPackages?.joinToString(", ")
            ?: "All supported packages (python, ffmpeg, aria2, curl, wget, git, jq, openssl, nodejs, yt-dlp, gallery-dl, streamlink, you-get, lux)"
        AlertDialog(
            onDismissRequest = { showInstallConfirmDialog = false },
            icon = { Icon(Icons.Rounded.Security, contentDescription = null) },
            title = { Text("Authorize Termux Package Install") },
            text = {
                Text(
                    "MediaX will execute its verified package script (~/.mediax/scripts/mediax_pkg.sh) inside Termux via RUN_COMMAND to install:\n\n$targetLabel\n\nExisting healthy tools will be skipped."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val sel = pendingSelectedPackages
                        showInstallConfirmDialog = false
                        if (sel == null) onInstallAllPackages() else onInstallSelectedPackages(sel)
                    }
                ) {
                    Text("Authorize & Install")
                }
            },
            dismissButton = {
                TextButton(onClick = { showInstallConfirmDialog = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun WizardStepCard(
    stepLabel: String,
    title: String,
    isComplete: Boolean,
    statusPill: String,
    content: @Composable () -> Unit
) {
    val extColors = LocalMediaXColors.current
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            1.dp,
            if (isComplete) extColors.healthy.copy(alpha = 0.45f) else extColors.hairlineBorder
        )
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
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = if (isComplete) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
                        contentDescription = null,
                        tint = if (isComplete) extColors.healthy else extColors.warning,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = stepLabel,
                        style = MonoTextStyles.badge,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                StatusPill(
                    text = statusPill,
                    bg = if (isComplete) extColors.healthy.copy(alpha = 0.14f) else extColors.warning.copy(alpha = 0.14f),
                    fg = if (isComplete) extColors.healthy else extColors.warning
                )
            }
            Text(text = title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            content()
        }
    }
}
