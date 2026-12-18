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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Queue
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.entity.DownloadHistoryEntity
import com.example.data.local.entity.DownloadStatus
import com.example.data.local.entity.DownloadTaskEntity
import com.example.ui.components.DownloadTaskCard
import com.example.ui.components.SpeedSparklineChart
import com.example.ui.components.StatusPill
import com.example.ui.components.formatByteCount
import com.example.ui.theme.LocalMediaXColors
import com.example.ui.theme.MonoTextStyles

@Composable
fun DownloadsScreen(
    allTasks: List<DownloadTaskEntity>,
    history: List<DownloadHistoryEntity>,
    totalSpeedBytesPerSec: Long,
    speedHistory: List<Long>,
    onPauseTask: (String) -> Unit,
    onResumeTask: (String) -> Unit,
    onCancelTask: (String) -> Unit,
    onRetryTask: (String) -> Unit,
    onSwitchEngine: (DownloadTaskEntity) -> Unit,
    onOpenFile: (DownloadTaskEntity) -> Unit,
    onPlayTaskInApp: (DownloadTaskEntity) -> Unit = {},
    onSaveTaskToGallery: (String) -> Unit,
    onSaveHistoryToGallery: (String) -> Unit,
    onOpenHistoryEntry: (DownloadHistoryEntity) -> Unit,
    onPlayHistoryInApp: (DownloadHistoryEntity) -> Unit = {},
    onDeleteHistoryEntry: (String) -> Unit = {},
    onSaveAllToGallery: () -> Unit,
    onPauseAll: () -> Unit,
    onResumeAll: () -> Unit
) {
    val extColors = LocalMediaXColors.current
    var selectedTab by remember { mutableIntStateOf(0) }
    var pendingDeleteHistoryEntry by remember { mutableStateOf<DownloadHistoryEntity?>(null) }

    val activeTasks = remember(allTasks) {
        allTasks.filter {
            it.status in setOf(
                DownloadStatus.DOWNLOADING.name,
                DownloadStatus.PREPARING.name,
                DownloadStatus.MERGING.name
            )
        }
    }
    val queuedTasks = remember(allTasks) {
        allTasks.filter {
            it.status in setOf(
                DownloadStatus.QUEUED.name,
                DownloadStatus.PAUSED.name,
                DownloadStatus.FAILED.name
            )
        }
    }
    val completedTasks = remember(allTasks) {
        allTasks.filter { it.status == DownloadStatus.COMPLETED.name }
    }
    val inAppOnlyCount = remember(completedTasks) {
        completedTasks.count { it.mediaStoreUri.isNullOrBlank() }
    }

    val tabs = listOf(
        "Active (${activeTasks.size})",
        "Queue (${queuedTasks.size})",
        "Done (${completedTasks.size})",
        "Library"
    )

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            modifier = Modifier
                .widthIn(max = 640.dp)
                .fillMaxSize()
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("Downloads & Library", style = MaterialTheme.typography.headlineMedium)

                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    tabs.forEachIndexed { idx, label ->
                        SegmentedButton(
                            selected = selectedTab == idx,
                            onClick = { selectedTab = idx },
                            shape = SegmentedButtonDefaults.itemShape(index = idx, count = tabs.size)
                        ) {
                            Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }

                // Summary Header Card with Speed Sparkline on Active Tab
                if (selectedTab == 0) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, extColors.hairlineBorder)
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column {
                                    Text("Aggregate Speed", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text(
                                        text = "${formatByteCount(totalSpeedBytesPerSec)}/s",
                                        style = MaterialTheme.typography.headlineMedium,
                                        color = extColors.accentCyan,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    FilledTonalButton(
                                        onClick = onPauseAll,
                                        enabled = activeTasks.isNotEmpty(),
                                        modifier = Modifier.testTag("pause_all_button")
                                    ) {
                                        Icon(Icons.Rounded.Pause, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.size(4.dp))
                                        Text("Pause All")
                                    }
                                    FilledTonalButton(
                                        onClick = onResumeAll,
                                        enabled = queuedTasks.any { it.status == DownloadStatus.PAUSED.name },
                                        modifier = Modifier.testTag("resume_all_button")
                                    ) {
                                        Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.size(4.dp))
                                        Text("Resume")
                                    }
                                }
                            }
                            SpeedSparklineChart(
                                samplesBytesPerSec = speedHistory,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                            )
                        }
                    }
                }
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                when (selectedTab) {
                    0 -> {
                        if (activeTasks.isEmpty()) {
                            item { EmptyDownloadsPlaceholder("No active downloads", "Start a download from Home or Webpage Scanner.") }
                        } else {
                            items(activeTasks, key = { it.taskId }) { task ->
                                DownloadTaskCard(
                                    task = task,
                                    onPause = { onPauseTask(task.taskId) },
                                    onResume = { onResumeTask(task.taskId) },
                                    onCancel = { onCancelTask(task.taskId) },
                                    onRetry = { onRetryTask(task.taskId) },
                                    onSwitchEngine = { onSwitchEngine(task) }
                                )
                            }
                        }
                    }
                    1 -> {
                        if (queuedTasks.isEmpty()) {
                            item { EmptyDownloadsPlaceholder("Queue is empty", "Paused, pending, and failed tasks appear here.") }
                        } else {
                            items(queuedTasks, key = { it.taskId }) { task ->
                                DownloadTaskCard(
                                    task = task,
                                    onPause = { onPauseTask(task.taskId) },
                                    onResume = { onResumeTask(task.taskId) },
                                    onCancel = { onCancelTask(task.taskId) },
                                    onRetry = { onRetryTask(task.taskId) },
                                    onSwitchEngine = { onSwitchEngine(task) }
                                )
                            }
                        }
                    }
                    2 -> {
                        if (completedTasks.isEmpty()) {
                            item {
                                EmptyDownloadsPlaceholder(
                                    "No completed downloads yet",
                                    "Downloaded videos, photos, and audio stay inside MediaX first until you tap Save to Gallery."
                                )
                            }
                        } else {
                            if (inAppOnlyCount > 0) {
                                item {
                                    Surface(
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = MaterialTheme.shapes.large,
                                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                        border = BorderStroke(1.dp, extColors.hairlineBorder)
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(12.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = "$inAppOnlyCount item(s) stored in app",
                                                    style = MaterialTheme.typography.titleSmall
                                                )
                                                Text(
                                                    text = "Export individually below or save all to Gallery.",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                            Spacer(Modifier.width(8.dp))
                                            Button(
                                                onClick = onSaveAllToGallery,
                                                modifier = Modifier
                                                    .height(48.dp)
                                                    .testTag("save_all_to_gallery_button")
                                            ) {
                                                Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, modifier = Modifier.size(16.dp))
                                                Spacer(Modifier.width(6.dp))
                                                Text("Save All")
                                            }
                                        }
                                    }
                                }
                            }
                            items(completedTasks, key = { it.taskId }) { task ->
                                DownloadTaskCard(
                                    task = task,
                                    onPause = {},
                                    onResume = {},
                                    onCancel = { onCancelTask(task.taskId) },
                                    onRetry = {},
                                    onSwitchEngine = {},
                                    onOpenFile = { onOpenFile(task) },
                                    onPlayInApp = { onPlayTaskInApp(task) },
                                    onSaveToGallery = { onSaveTaskToGallery(task.taskId) }
                                )
                            }
                        }
                    }
                    else -> {
                        if (history.isEmpty()) {
                            item {
                                EmptyDownloadsPlaceholder(
                                    "Media Library empty",
                                    "Downloaded media stays inside MediaX first; tap Save to Gallery anytime to export it."
                                )
                            }
                        } else {
                            items(history, key = { it.historyId }) { entry ->
                                val alreadyInGallery = !entry.mediaStoreUri.isNullOrBlank()
                                Surface(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("library_item_${entry.historyId}"),
                                    shape = MaterialTheme.shapes.large,
                                    color = MaterialTheme.colorScheme.surface,
                                    border = BorderStroke(1.dp, extColors.hairlineBorder)
                                ) {
                                    Column(
                                        modifier = Modifier.padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.FolderOpen,
                                                contentDescription = null,
                                                tint = if (alreadyInGallery) extColors.healthy else MaterialTheme.colorScheme.primary
                                            )
                                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                                Text(entry.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                Row(
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    StatusPill(entry.resolution, MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer)
                                                    StatusPill(entry.format, MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.colorScheme.onSurfaceVariant)
                                                    StatusPill(
                                                        text = if (alreadyInGallery) "In Gallery" else "In App",
                                                        bg = if (alreadyInGallery) extColors.healthy.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surfaceContainerHigh,
                                                        fg = if (alreadyInGallery) extColors.healthy else MaterialTheme.colorScheme.primary
                                                    )
                                                    if (entry.totalBytes > 0L) {
                                                        Text(formatByteCount(entry.totalBytes), style = MonoTextStyles.badge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                    }
                                                }
                                            }
                                            val isImageFormat = entry.format.uppercase() in setOf("JPG", "JPEG", "PNG", "WEBP", "GIF", "BMP", "HEIC")
                                            if (!isImageFormat) {
                                                IconButton(
                                                    onClick = { onPlayHistoryInApp(entry) },
                                                    modifier = Modifier.testTag("play_history_in_app_${entry.historyId}")
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Rounded.PlayArrow,
                                                        contentDescription = "Play ${entry.title}",
                                                        tint = MaterialTheme.colorScheme.primary,
                                                        modifier = Modifier.size(22.dp)
                                                    )
                                                }
                                            }
                                            IconButton(onClick = { onOpenHistoryEntry(entry) }) {
                                                Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = "Open ${entry.title}", modifier = Modifier.size(20.dp))
                                            }
                                            IconButton(
                                                onClick = { pendingDeleteHistoryEntry = entry },
                                                modifier = Modifier.testTag("delete_history_${entry.historyId}")
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Outlined.DeleteOutline,
                                                    contentDescription = "Delete ${entry.title} from Library",
                                                    tint = extColors.error,
                                                    modifier = Modifier.size(20.dp)
                                                )
                                            }
                                        }

                                        FilledTonalButton(
                                            onClick = { onSaveHistoryToGallery(entry.historyId) },
                                            enabled = !alreadyInGallery,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(48.dp)
                                                .testTag("save_history_to_gallery_${entry.historyId}")
                                        ) {
                                            Icon(
                                                imageVector = if (alreadyInGallery) Icons.Rounded.CheckCircle else Icons.Rounded.PhotoLibrary,
                                                contentDescription = null,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Spacer(Modifier.width(8.dp))
                                            Text(if (alreadyInGallery) "Saved to Gallery" else "Save to Gallery")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        pendingDeleteHistoryEntry?.let { entry ->
            AlertDialog(
                onDismissRequest = { pendingDeleteHistoryEntry = null },
                title = { Text("Delete from Library?") },
                text = {
                    Text("This removes \"${entry.title}\" from your MediaX Library and deletes the in-app downloaded file.")
                },
                confirmButton = {
                    Button(
                        onClick = {
                            val targetId = entry.historyId
                            pendingDeleteHistoryEntry = null
                            onDeleteHistoryEntry(targetId)
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = extColors.error,
                            contentColor = MaterialTheme.colorScheme.onError
                        ),
                        modifier = Modifier.testTag("confirm_delete_history_button")
                    ) {
                        Text("Delete")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { pendingDeleteHistoryEntry = null }) {
                        Text("Cancel")
                    }
                }
            )
        }
    }
}

@Composable
private fun EmptyDownloadsPlaceholder(title: String, subtitle: String) {
    val extColors = LocalMediaXColors.current
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, extColors.hairlineBorder)
    ) {
        Column(
            modifier = Modifier.padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(Icons.Rounded.Queue, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(30.dp))
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
