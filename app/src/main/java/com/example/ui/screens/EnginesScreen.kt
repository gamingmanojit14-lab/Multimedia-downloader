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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.HealthAndSafety
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.core.runtime.RuntimeHealthSnapshot
import com.example.data.local.entity.DownloadEngineEntity
import com.example.ui.components.EngineStatusCard
import com.example.ui.components.StatusPill
import com.example.ui.components.formatByteCount
import com.example.ui.theme.LocalMediaXColors
import com.example.ui.theme.MonoTextStyles

@Composable
fun EnginesScreen(
    health: RuntimeHealthSnapshot?,
    engines: List<DownloadEngineEntity>,
    isAdvancedMode: Boolean,
    logsDialog: Pair<String, List<String>>?,
    onRunHealthCheck: () -> Unit,
    onRepairRuntime: () -> Unit,
    onOpenTerminal: () -> Unit,
    onToggleEngine: (String, Boolean) -> Unit,
    onTestEngine: (String) -> Unit,
    onUpdateEngine: (String) -> Unit,
    onViewLogs: (String) -> Unit,
    onDismissLogs: () -> Unit
) {
    val extColors = LocalMediaXColors.current

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = 640.dp)
                .fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Text("Engine & Runtime Manager", style = MaterialTheme.typography.headlineMedium)
            }

            // Runtime Overview Card
            item {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, extColors.hairlineBorder)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text("Embedded Userspace Runtime", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    text = "v${health?.runtimeVersion ?: "2.4.0"} • ${health?.primaryAbi ?: "arm64-v8a"}",
                                    style = MonoTextStyles.telemetry,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            StatusPill(
                                text = if (health?.isHealthy != false) "HEALTHY" else "ATTENTION",
                                bg = if (health?.isHealthy != false) extColors.healthy.copy(alpha = 0.16f) else extColors.warning.copy(alpha = 0.16f),
                                fg = if (health?.isHealthy != false) extColors.healthy else extColors.warning
                            )
                        }

                        val used = health?.storageUsedBytes ?: 0L
                        val budget = health?.storageBudgetBytes ?: (1024L * 1024L * 1024L)
                        val ratio = (used.toFloat() / budget.toFloat()).coerceIn(0.02f, 1f)
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Private Storage Footprint", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(
                                    text = "${formatByteCount(used)} / ${formatByteCount(budget)}",
                                    style = MonoTextStyles.badge,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            LinearProgressIndicator(
                                progress = { ratio },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                                    .clip(CircleShape),
                                color = MaterialTheme.colorScheme.primary,
                                trackColor = MaterialTheme.colorScheme.surfaceContainerHigh
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilledTonalButton(
                                onClick = onRunHealthCheck,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("health_check_button")
                            ) {
                                Icon(Icons.Rounded.HealthAndSafety, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.size(4.dp))
                                Text("Health Check")
                            }
                            FilledTonalButton(
                                onClick = onRepairRuntime,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("repair_runtime_button")
                            ) {
                                Icon(Icons.Rounded.Build, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.size(4.dp))
                                Text("Repair")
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
                                Spacer(Modifier.size(8.dp))
                                Text("Open Runtime Terminal")
                            }
                        }
                    }
                }
            }

            item {
                Text(
                    text = "Engines (${engines.count { it.isInstalled }} ready / ${engines.size} adapters)",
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
                    onViewLogs = { onViewLogs(engine.displayName) }
                )
            }
        }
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
