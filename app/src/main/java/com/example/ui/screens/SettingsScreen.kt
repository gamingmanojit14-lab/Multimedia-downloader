package com.example.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.SettingsApplications
import androidx.compose.material.icons.rounded.SettingsSuggest
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Update
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.core.termux.TermuxConnectionState
import com.example.core.termux.TermuxEnvironmentSnapshot
import com.example.data.local.ThemeMode
import com.example.data.local.entity.AppSettingsEntity
import com.example.ui.components.ModeTogglePill
import com.example.ui.components.StatusPill
import com.example.ui.theme.LocalMediaXColors
import com.example.ui.theme.MonoTextStyles
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

private enum class SettingsTermuxConfirm {
    INSTALL_PACKAGES,
    UPDATE_PACKAGES,
    REPAIR_ENV
}

@Composable
fun SettingsScreen(
    settings: AppSettingsEntity,
    themeMode: ThemeMode,
    termuxSnapshot: TermuxEnvironmentSnapshot,
    termuxLogs: List<String>,
    isTermuxPackageInstalling: Boolean,
    onToggleAdvancedMode: (Boolean) -> Unit,
    onThemeModeChange: (ThemeMode) -> Unit,
    onUpdateSettings: ((AppSettingsEntity) -> AppSettingsEntity) -> Unit,
    onOpenTermuxWizard: () -> Unit,
    onConnectTermux: () -> Unit,
    onDisconnectTermux: () -> Unit,
    onRecheckTermux: () -> Unit,
    onOpenTermux: () -> Unit,
    onOpenTermuxAppInfo: () -> Unit,
    onCopySetupCommand: () -> Unit,
    onInstallTermuxPackages: () -> Unit,
    onUpdateTermuxPackages: () -> Unit,
    onRepairTermuxEnvironment: () -> Unit,
    onTestTermuxBackend: () -> Unit,
    onOpenBatterySettings: () -> Unit,
    onBackupConfig: () -> Unit,
    onClearCache: () -> Unit
) {
    val context = LocalContext.current
    val extColors = LocalMediaXColors.current
    var showRuntimeLogsDialog by remember { mutableStateOf(false) }
    var pendingConfirm by remember { mutableStateOf<SettingsTermuxConfirm?>(null) }

    var hasNotifPermission by remember {
        mutableStateOf(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                    PackageManager.PERMISSION_GRANTED
            } else true
        )
    }

    val notificationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasNotifPermission = granted
        onUpdateSettings { it.copy(notificationsEnabled = granted) }
    }

    val safFolderLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                context.contentResolver.takePersistableUriPermission(uri, flags)
            }
            onUpdateSettings { it.copy(customSafFolderUri = uri.toString()) }
        }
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
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Settings", style = MaterialTheme.typography.headlineMedium)
                    ModeTogglePill(
                        isAdvancedMode = settings.isAdvancedMode,
                        onToggle = onToggleAdvancedMode
                    )
                }
            }

            // Dedicated Termux Integration Section
            item {
                SettingsSectionCard(title = "Termux External Environment") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Connection Status", style = MaterialTheme.typography.titleSmall)
                        StatusPill(
                            text = termuxSnapshot.connectionState.name,
                            bg = if (termuxReady) extColors.healthy.copy(alpha = 0.14f) else extColors.warning.copy(alpha = 0.14f),
                            fg = if (termuxReady) extColors.healthy else extColors.warning
                        )
                    }

                    TermuxStatusLine("Termux Version", termuxSnapshot.termuxVersionName)
                    TermuxStatusLine("Termux Architecture", termuxSnapshot.termuxArch ?: termuxSnapshot.deviceArch)
                    TermuxStatusLine(
                        "RUN_COMMAND Permission",
                        if (termuxSnapshot.hasRunCommandPermission) "Granted" else "Not Granted (App Info)"
                    )
                    TermuxStatusLine(
                        "Background Execution (allow-external-apps)",
                        when (termuxSnapshot.allowExternalAppsEnabled) {
                            true -> "Enabled"
                            false -> "Disabled"
                            null -> "Unverified"
                        }
                    )
                    TermuxStatusLine(
                        "Shared Storage (~/storage/shared)",
                        when (termuxSnapshot.sharedStorageConfigured) {
                            true -> "Configured"
                            false -> "Missing"
                            null -> "Unverified"
                        }
                    )
                    val readyTools = termuxSnapshot.tools.values.count { it.isHealthy }
                    val totalTools = termuxSnapshot.tools.size
                    TermuxStatusLine(
                        "Package Installation Status",
                        if (totalTools > 0) "$readyTools / $totalTools healthy" else "Not checked yet"
                    )
                    val checkTime = if (termuxSnapshot.lastHealthCheckAt > 0L) {
                        SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date(termuxSnapshot.lastHealthCheckAt))
                    } else "Never"
                    TermuxStatusLine("Last Health Check", checkTime)

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = if (termuxReady) onDisconnectTermux else onConnectTermux,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("settings_connect_termux")
                        ) {
                            Icon(Icons.Rounded.PowerSettingsNew, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (termuxReady) "Disconnect" else "Connect Termux", maxLines = 1)
                        }
                        FilledTonalButton(
                            onClick = onRecheckTermux,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("settings_recheck_termux")
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Recheck", maxLines = 1)
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = onOpenTermux,
                            enabled = termuxSnapshot.isTermuxInstalled,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("settings_open_termux")
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Open Termux", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = onOpenTermuxAppInfo,
                            enabled = termuxSnapshot.isTermuxInstalled,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("settings_open_termux_info")
                        ) {
                            Icon(Icons.Rounded.SettingsApplications, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Termux Info", maxLines = 1)
                        }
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
                                .testTag("settings_copy_setup_cmd")
                        ) {
                            Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Copy Setup", maxLines = 1)
                        }
                        FilledTonalButton(
                            onClick = onOpenTermuxWizard,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("settings_open_wizard")
                        ) {
                            Icon(Icons.Rounded.SettingsSuggest, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Setup Wizard", maxLines = 1)
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { pendingConfirm = SettingsTermuxConfirm.INSTALL_PACKAGES },
                            enabled = !isTermuxPackageInstalling && termuxSnapshot.isTermuxInstalled && termuxSnapshot.hasRunCommandPermission,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("settings_install_packages")
                        ) {
                            Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Install Pkgs", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = { pendingConfirm = SettingsTermuxConfirm.UPDATE_PACKAGES },
                            enabled = !isTermuxPackageInstalling && termuxSnapshot.isTermuxInstalled && termuxSnapshot.hasRunCommandPermission,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("settings_update_packages")
                        ) {
                            Icon(Icons.Rounded.Update, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Update Pkgs", maxLines = 1)
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { pendingConfirm = SettingsTermuxConfirm.REPAIR_ENV },
                            enabled = !isTermuxPackageInstalling,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("settings_repair_env")
                        ) {
                            Icon(Icons.Rounded.Build, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Repair Env", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = onTestTermuxBackend,
                            enabled = termuxSnapshot.isTermuxInstalled && termuxSnapshot.hasRunCommandPermission,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("settings_test_backend")
                        ) {
                            Icon(Icons.Rounded.Science, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Test Backend", maxLines = 1)
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        TextButton(
                            onClick = { showRuntimeLogsDialog = true },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("settings_view_termux_logs")
                        ) {
                            Icon(Icons.Rounded.Terminal, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Runtime Logs (${termuxLogs.size})", maxLines = 1)
                        }
                        TextButton(
                            onClick = onOpenBatterySettings,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("settings_battery_optimization")
                        ) {
                            Icon(Icons.Rounded.BatteryChargingFull, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Battery Settings", maxLines = 1)
                        }
                    }

                    Text(
                        text = "Tip: Disable Android battery optimization for both MediaX and Termux so long yt-dlp / FFmpeg downloads are not throttled in the background.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Appearance
            item {
                SettingsSectionCard(title = "Appearance & Mode") {
                    Text("Theme", style = MaterialTheme.typography.titleSmall)
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        val modes = listOf(
                            ThemeMode.DARK to "Dark",
                            ThemeMode.LIGHT to "Light",
                            ThemeMode.SYSTEM to "System"
                        )
                        modes.forEachIndexed { idx, (mode, label) ->
                            SegmentedButton(
                                selected = themeMode == mode,
                                onClick = { onThemeModeChange(mode) },
                                shape = SegmentedButtonDefaults.itemShape(index = idx, count = modes.size)
                            ) {
                                Text(label)
                            }
                        }
                    }
                }
            }

            // Queue & Network
            item {
                SettingsSectionCard(title = "Queue & Network") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Max Concurrent Downloads", style = MaterialTheme.typography.titleSmall)
                        Text("${settings.maxConcurrentDownloads}", style = MonoTextStyles.telemetry, color = MaterialTheme.colorScheme.primary)
                    }
                    Slider(
                        value = settings.maxConcurrentDownloads.toFloat(),
                        onValueChange = { v -> onUpdateSettings { it.copy(maxConcurrentDownloads = v.roundToInt().coerceIn(1, 5)) } },
                        valueRange = 1f..5f,
                        steps = 3
                    )

                    SettingsSwitchRow(
                        title = "Wi-Fi Only Downloads",
                        subtitle = "Pause downloads automatically on metered mobile networks",
                        checked = settings.wifiOnlyDownloads,
                        onCheckedChange = { checked -> onUpdateSettings { it.copy(wifiOnlyDownloads = checked) } }
                    )

                    SettingsSwitchRow(
                        title = "Automatic Retry on Network Drop",
                        subtitle = "Retries interrupted downloads up to ${settings.maxAutoRetries} times",
                        checked = settings.autoRetryEnabled,
                        onCheckedChange = { checked -> onUpdateSettings { it.copy(autoRetryEnabled = checked) } }
                    )
                }
            }

            // Storage & Notifications
            item {
                SettingsSectionCard(title = "Storage & Notifications") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Export Destination Folder", style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = settings.customSafFolderUri ?: "Default MediaStore + Download/MediaX",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        FilledTonalButton(onClick = { safFolderLauncher.launch(null) }) {
                            Icon(Icons.Rounded.Folder, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.size(4.dp))
                            Text("Choose")
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Download Notifications", style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = if (hasNotifPermission) "Allowed — foreground progress alerts active" else "Permission required on Android 13+",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasNotifPermission) {
                            FilledTonalButton(onClick = { notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }) {
                                Icon(Icons.Rounded.Notifications, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.size(4.dp))
                                Text("Enable")
                            }
                        } else {
                            Switch(
                                checked = settings.notificationsEnabled,
                                onCheckedChange = { checked -> onUpdateSettings { it.copy(notificationsEnabled = checked) } }
                            )
                        }
                    }
                }
            }

            // Workspace Maintenance
            item {
                SettingsSectionCard(title = "Local Workspace Maintenance") {
                    Text(
                        text = "MediaX keeps only downloads, temp, cache, logs, and config locally. Active downloads run via Foreground Service (dataSync) + WorkManager recovery.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilledTonalButton(onClick = onBackupConfig, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Rounded.Backup, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.size(4.dp))
                            Text("Backup Config")
                        }
                        FilledTonalButton(onClick = onClearCache, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Rounded.CleaningServices, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.size(4.dp))
                            Text("Clear Temp")
                        }
                    }
                }
            }
        }
    }

    pendingConfirm?.let { confirm ->
        val (title, body) = when (confirm) {
            SettingsTermuxConfirm.INSTALL_PACKAGES ->
                "Install Termux Packages" to "Authorize running mediax_pkg.sh inside Termux to install all supported packages (skipping healthy existing binaries)?"
            SettingsTermuxConfirm.UPDATE_PACKAGES ->
                "Update Termux Packages" to "Authorize updating Termux packages and installed Python downloaders via RUN_COMMAND?"
            SettingsTermuxConfirm.REPAIR_ENV ->
                "Repair Termux & Workspace" to "Authorize running dpkg/pkg repair inside Termux and verifying local MediaX workspace folders?"
        }
        AlertDialog(
            onDismissRequest = { pendingConfirm = null },
            icon = { Icon(Icons.Rounded.Security, contentDescription = null) },
            title = { Text(title) },
            text = { Text(body) },
            confirmButton = {
                Button(
                    onClick = {
                        pendingConfirm = null
                        when (confirm) {
                            SettingsTermuxConfirm.INSTALL_PACKAGES -> onInstallTermuxPackages()
                            SettingsTermuxConfirm.UPDATE_PACKAGES -> onUpdateTermuxPackages()
                            SettingsTermuxConfirm.REPAIR_ENV -> onRepairTermuxEnvironment()
                        }
                    }
                ) {
                    Text("Authorize")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingConfirm = null }) { Text("Cancel") }
            }
        )
    }

    if (showRuntimeLogsDialog) {
        AlertDialog(
            onDismissRequest = { showRuntimeLogsDialog = false },
            title = { Text("Termux & Runtime Logs") },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(260.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (termuxLogs.isEmpty()) {
                        Text("No Termux events logged yet.", style = MonoTextStyles.terminal)
                    } else {
                        termuxLogs.forEach { line ->
                            Text(line, style = MonoTextStyles.terminal)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showRuntimeLogsDialog = false }) { Text("Close") }
            }
        )
    }
}

@Composable
private fun TermuxStatusLine(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = value,
            style = MonoTextStyles.badge,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun SettingsSectionCard(
    title: String,
    content: @Composable () -> Unit
) {
    val extColors = LocalMediaXColors.current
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
            Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            content()
        }
    }
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
