package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.TravelExplore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.entity.MediaCategory
import com.example.domain.scanner.DiscoveredMediaBundle
import com.example.ui.ScannerUiState
import com.example.ui.components.MediaDiscoveryCard
import com.example.ui.components.ShimmerMediaSkeleton
import com.example.ui.components.formatByteCount
import com.example.ui.theme.LocalMediaXColors
import com.example.ui.theme.MonoTextStyles

@Composable
fun ScannerScreen(
    state: ScannerUiState,
    onRescan: (String) -> Unit,
    onFilterChange: (String) -> Unit,
    onToggleSelectAll: () -> Unit,
    onToggleItemBatch: (String, Boolean) -> Unit,
    onOpenItemResolution: (DiscoveredMediaBundle) -> Unit,
    onQuickDownloadItem: (DiscoveredMediaBundle) -> Unit,
    onDownloadSelectedBatch: () -> Unit,
    onImportBatchUrls: (String) -> Unit,
    onExportUrls: () -> Unit
) {
    val extColors = LocalMediaXColors.current
    var editableUrl by remember(state.currentUrl) { mutableStateOf(state.currentUrl) }
    var showBatchImportDialog by remember { mutableStateOf(false) }

    val videoCount = state.items.count { it.item.mediaType == MediaCategory.VIDEO.name }
    val imageCount = state.items.count { it.item.mediaType == MediaCategory.IMAGE.name }
    val audioCount = state.items.count { it.item.mediaType == MediaCategory.AUDIO.name }
    val liveCount = state.items.count { it.item.mediaType == MediaCategory.LIVE_STREAM.name }

    val filteredItems = remember(state.items, state.activeFilter) {
        if (state.activeFilter == "ALL") state.items
        else state.items.filter { it.item.mediaType == state.activeFilter }
    }

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            modifier = Modifier
                .widthIn(max = 640.dp)
                .fillMaxSize()
        ) {
            // Sticky Search / URL Header
            Surface(
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, extColors.hairlineBorder)
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = editableUrl,
                            onValueChange = { editableUrl = it },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("scanner_url_input"),
                            placeholder = { Text("Enter webpage URL to scan…") },
                            textStyle = MonoTextStyles.telemetry,
                            singleLine = true,
                            shape = MaterialTheme.shapes.medium
                        )
                        IconButton(
                            onClick = { onRescan(editableUrl) },
                            enabled = editableUrl.isNotBlank() && !state.isScanning,
                            modifier = Modifier.testTag("scanner_rescan_button")
                        ) {
                            Icon(
                                imageVector = if (state.items.isEmpty()) Icons.Rounded.Search else Icons.Rounded.Refresh,
                                contentDescription = "Scan or rescan webpage",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                        IconButton(onClick = { showBatchImportDialog = true }) {
                            Icon(Icons.Rounded.PlaylistAdd, contentDescription = "Import multiple URLs")
                        }
                        if (state.items.isNotEmpty()) {
                            IconButton(onClick = onExportUrls) {
                                Icon(Icons.Rounded.FileUpload, contentDescription = "Export URL list")
                            }
                        }
                    }

                    if (state.isScanning) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = state.statusLabel,
                                style = MonoTextStyles.badge,
                                color = extColors.accentCyan
                            )
                            LinearProgressIndicator(
                                progress = { state.progress.coerceIn(0f, 1f) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(4.dp)
                                    .clip(CircleShape),
                                color = extColors.accentCyan
                            )
                        }
                    }

                    // Discovery Summary Strip
                    if (state.items.isNotEmpty()) {
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            FilterChip(
                                selected = state.activeFilter == "ALL",
                                onClick = { onFilterChange("ALL") },
                                label = { Text("All (${state.items.size})", style = MonoTextStyles.badge) }
                            )
                            if (videoCount > 0) {
                                FilterChip(
                                    selected = state.activeFilter == MediaCategory.VIDEO.name,
                                    onClick = { onFilterChange(MediaCategory.VIDEO.name) },
                                    label = { Text("$videoCount Videos", style = MonoTextStyles.badge) }
                                )
                            }
                            if (imageCount > 0) {
                                FilterChip(
                                    selected = state.activeFilter == MediaCategory.IMAGE.name,
                                    onClick = { onFilterChange(MediaCategory.IMAGE.name) },
                                    label = { Text("$imageCount Images", style = MonoTextStyles.badge) }
                                )
                            }
                            if (audioCount > 0) {
                                FilterChip(
                                    selected = state.activeFilter == MediaCategory.AUDIO.name,
                                    onClick = { onFilterChange(MediaCategory.AUDIO.name) },
                                    label = { Text("$audioCount Audio", style = MonoTextStyles.badge) }
                                )
                            }
                            if (liveCount > 0) {
                                FilterChip(
                                    selected = state.activeFilter == MediaCategory.LIVE_STREAM.name,
                                    onClick = { onFilterChange(MediaCategory.LIVE_STREAM.name) },
                                    label = { Text("$liveCount Live", style = MonoTextStyles.badge) }
                                )
                            }
                        }

                        // Batch Select All strip
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(
                                    checked = state.selectedItemIds.size == state.items.size && state.items.isNotEmpty(),
                                    onCheckedChange = { onToggleSelectAll() }
                                )
                                Text(
                                    text = "Select All (${state.items.size})",
                                    style = MaterialTheme.typography.labelLarge
                                )
                            }
                            Text(
                                text = "Configure each independently",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // Body Content
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 92.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (!state.errorMessage.isNullOrBlank()) {
                    item {
                        Surface(
                            shape = MaterialTheme.shapes.large,
                            color = extColors.error.copy(alpha = 0.12f),
                            border = BorderStroke(1.dp, extColors.error.copy(alpha = 0.35f))
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Icon(Icons.Rounded.ErrorOutline, contentDescription = null, tint = extColors.error)
                                    Text(state.errorMessage, style = MaterialTheme.typography.titleSmall, color = extColors.error)
                                }
                                state.recoverySuggestion?.let {
                                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }

                if (state.isScanning && filteredItems.isEmpty()) {
                    items(4) {
                        ShimmerMediaSkeleton()
                    }
                } else if (filteredItems.isEmpty() && state.errorMessage == null) {
                    item {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = MaterialTheme.shapes.large,
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, extColors.hairlineBorder)
                        ) {
                            Column(
                                modifier = Modifier.padding(28.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(Icons.Rounded.TravelExplore, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(36.dp))
                                Text("Webpage Media Scanner", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    text = "Paste any public webpage URL above. MediaX analyzes HTML tags, JSON-LD, Open Graph, dynamic WebView DOM, and HLS/DASH manifests to list every discoverable video individually.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                } else {
                    items(filteredItems, key = { it.item.itemId }) { bundle ->
                        val res = state.perItemResolution[bundle.item.itemId]
                            ?: bundle.formats.firstOrNull()?.resolutionLabel
                            ?: "Best"
                        val cont = state.perItemContainer[bundle.item.itemId]
                            ?: bundle.formats.firstOrNull()?.container
                            ?: bundle.item.primaryFormat
                        val matchingFmt = bundle.formats.firstOrNull { it.resolutionLabel == res }
                        val sizeStr = (matchingFmt?.estimatedSizeBytes ?: bundle.item.estimatedSizeBytes)?.let { formatByteCount(it) }

                        MediaDiscoveryCard(
                            item = bundle.item,
                            selectedResolution = res,
                            selectedContainer = cont,
                            estimatedSizeLabel = sizeStr,
                            isSelectedForBatch = bundle.item.itemId in state.selectedItemIds,
                            showBatchCheckbox = true,
                            onToggleBatch = { checked -> onToggleItemBatch(bundle.item.itemId, checked) },
                            onOpenResolutionSheet = { onOpenItemResolution(bundle) },
                            onQuickDownloadItem = { onQuickDownloadItem(bundle) }
                        )
                    }
                }
            }
        }

        // Sticky Floating Batch Download Action Pill
        if (state.selectedItemIds.isNotEmpty()) {
            Button(
                onClick = onDownloadSelectedBatch,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 16.dp)
                    .height(50.dp)
                    .testTag("download_selected_batch_button"),
                shape = CircleShape
            ) {
                Icon(Icons.Rounded.Download, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Download Selected (${state.selectedItemIds.size})", fontWeight = FontWeight.Bold)
            }
        }
    }

    if (showBatchImportDialog) {
        var multiUrls by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showBatchImportDialog = false },
            title = { Text("Import Multiple URLs") },
            text = {
                OutlinedTextField(
                    value = multiUrls,
                    onValueChange = { multiUrls = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(160.dp),
                    placeholder = { Text("Paste one HTTPS URL per line…") },
                    textStyle = MonoTextStyles.telemetry
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onImportBatchUrls(multiUrls)
                        showBatchImportDialog = false
                    },
                    enabled = multiUrls.isNotBlank()
                ) {
                    Text("Import & Queue")
                }
            },
            dismissButton = {
                TextButton(onClick = { showBatchImportDialog = false }) { Text("Cancel") }
            }
        )
    }
}
