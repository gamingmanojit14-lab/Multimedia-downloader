package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.data.local.entity.DownloadEngineEntity
import com.example.data.local.entity.DownloadStatus
import com.example.data.local.entity.DownloadTaskEntity
import com.example.data.local.entity.MediaCategory
import com.example.data.local.entity.MediaItemEntity
import com.example.ui.theme.LocalMediaXColors
import com.example.ui.theme.MonoTextStyles
import java.util.Locale

@Composable
fun ModeTogglePill(
    isAdvancedMode: Boolean,
    onToggle: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = LocalHapticFeedback.current
    val extColors = LocalMediaXColors.current
    Surface(
        modifier = modifier.testTag("mode_toggle_pill"),
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, extColors.hairlineBorder)
    ) {
        Row(
            modifier = Modifier.padding(3.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            listOf(false to stringResource(R.string.mode_simple), true to stringResource(R.string.mode_advanced)).forEach { (adv, label) ->
                val selected = isAdvancedMode == adv
                val bg by animateColorAsState(
                    targetValue = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
                    label = "mode_bg"
                )
                val fg by animateColorAsState(
                    targetValue = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                    label = "mode_fg"
                )
                Box(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(CircleShape)
                        .background(bg)
                        .clickable {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onToggle(adv)
                        }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium,
                        color = fg,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                    )
                }
            }
        }
    }
}

@Composable
fun UrlInputCard(
    urlText: String,
    onUrlChange: (String) -> Unit,
    onPasteClick: () -> Unit,
    onClearClick: () -> Unit,
    onScanWebpage: () -> Unit,
    onQuickDownload: () -> Unit,
    isScanning: Boolean = false,
    modifier: Modifier = Modifier
) {
    val haptics = LocalHapticFeedback.current
    val extColors = LocalMediaXColors.current

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, extColors.hairlineBorder)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            OutlinedTextField(
                value = urlText,
                onValueChange = onUrlChange,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("url_input_field"),
                placeholder = {
                    Text(
                        text = stringResource(R.string.hint_paste_url),
                        style = MaterialTheme.typography.bodyMedium
                    )
                },
                textStyle = MonoTextStyles.telemetry.copy(color = MaterialTheme.colorScheme.onSurface),
                singleLine = true,
                shape = MaterialTheme.shapes.medium,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Uri,
                    imeAction = ImeAction.Search
                ),
                keyboardActions = KeyboardActions(onSearch = { onScanWebpage() }),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                    unfocusedBorderColor = extColors.hairlineBorder,
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                ),
                trailingIcon = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (urlText.isNotEmpty()) {
                            IconButton(
                                onClick = onClearClick,
                                modifier = Modifier.testTag("clear_url_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = stringResource(R.string.action_clear),
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        } else {
                            IconButton(
                                onClick = {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onPasteClick()
                                },
                                modifier = Modifier.testTag("paste_url_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.ContentPaste,
                                    contentDescription = stringResource(R.string.action_paste),
                                    modifier = Modifier.size(18.dp),
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        onScanWebpage()
                    },
                    enabled = urlText.isNotBlank() && !isScanning,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("scan_webpage_button"),
                    shape = MaterialTheme.shapes.medium,
                    contentPadding = PaddingValues(horizontal = 12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (isScanning) "Scanning…" else stringResource(R.string.action_scan_webpage),
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                FilledTonalButton(
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        onQuickDownload()
                    },
                    enabled = urlText.isNotBlank() && !isScanning,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("quick_download_button"),
                    shape = MaterialTheme.shapes.medium,
                    contentPadding = PaddingValues(horizontal = 12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Download,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.action_quick_download),
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
fun MediaDiscoveryCard(
    item: MediaItemEntity,
    selectedResolution: String,
    selectedContainer: String,
    estimatedSizeLabel: String?,
    isSelectedForBatch: Boolean,
    showBatchCheckbox: Boolean,
    onToggleBatch: (Boolean) -> Unit,
    onOpenResolutionSheet: () -> Unit,
    onQuickDownloadItem: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = LocalHapticFeedback.current
    val extColors = LocalMediaXColors.current
    val category = runCatching { MediaCategory.valueOf(item.mediaType) }.getOrDefault(MediaCategory.VIDEO)

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .animateContentSize()
            .testTag("media_discovery_card_${item.itemId}"),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = if (isSelectedForBatch) 1.5.dp else 1.dp,
            color = if (isSelectedForBatch) MaterialTheme.colorScheme.primary else extColors.hairlineBorder
        )
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.Top
            ) {
                if (showBatchCheckbox) {
                    Checkbox(
                        checked = isSelectedForBatch,
                        onCheckedChange = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onToggleBatch(it)
                        },
                        modifier = Modifier.minimumInteractiveComponentSize()
                    )
                }

                // 16:9 Thumbnail + Duration Badge
                Box(
                    modifier = Modifier
                        .width(124.dp)
                        .aspectRatio(16f / 9f)
                        .clip(MaterialTheme.shapes.medium)
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                    contentAlignment = Alignment.Center
                ) {
                    if (!item.thumbnailUrl.isNullOrBlank()) {
                        AsyncImage(
                            model = item.thumbnailUrl,
                            contentDescription = item.title,
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop
                        )
                    } else {
                        Icon(
                            imageVector = when (category) {
                                MediaCategory.AUDIO -> Icons.Rounded.AudioFile
                                MediaCategory.IMAGE -> Icons.Rounded.Image
                                MediaCategory.LIVE_STREAM -> Icons.Rounded.Sensors
                                else -> Icons.Rounded.VideoLibrary
                            },
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(28.dp)
                        )
                    }

                    Surface(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(4.dp),
                        shape = RoundedCornerShape(6.dp),
                        color = when (category) {
                            MediaCategory.VIDEO, MediaCategory.PLAYLIST -> MaterialTheme.colorScheme.primary.copy(alpha = 0.90f)
                            MediaCategory.LIVE_STREAM -> extColors.error.copy(alpha = 0.90f)
                            MediaCategory.AUDIO -> MaterialTheme.colorScheme.tertiary.copy(alpha = 0.90f)
                            MediaCategory.IMAGE, MediaCategory.DOCUMENT -> Color.Black.copy(alpha = 0.72f)
                        }
                    ) {
                        Text(
                            text = when (category) {
                                MediaCategory.VIDEO -> "VIDEO"
                                MediaCategory.LIVE_STREAM -> "LIVE"
                                MediaCategory.AUDIO -> "AUDIO"
                                MediaCategory.IMAGE -> "IMAGE"
                                MediaCategory.PLAYLIST -> "PLAYLIST"
                                MediaCategory.DOCUMENT -> "DOC"
                            },
                            style = MonoTextStyles.badge,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                        )
                    }

                    item.durationSeconds?.let { sec ->
                        Surface(
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(4.dp),
                            shape = RoundedCornerShape(6.dp),
                            color = Color.Black.copy(alpha = 0.78f)
                        ) {
                            Text(
                                text = formatDuration(sec),
                                style = MonoTextStyles.badge,
                                color = Color.White,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                            )
                        }
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.onSurface
                    )

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.secondaryContainer
                        ) {
                            Text(
                                text = item.sourceType,
                                style = MonoTextStyles.badge,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                            )
                        }
                        Text(
                            text = item.sourceWebsite,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    val codecSummary = listOfNotNull(
                        item.videoCodec,
                        item.audioCodec,
                        item.fps?.let { "${it}fps" }
                    ).joinToString(" • ")
                    if (codecSummary.isNotBlank()) {
                        Text(
                            text = codecSummary,
                            style = MonoTextStyles.badge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            // Independent per-video resolution chip + direct download button
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .clip(CircleShape)
                        .clickable {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onOpenResolutionSheet()
                        }
                        .testTag("resolution_chip_${item.itemId}"),
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(1.dp, extColors.hairlineBorder)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        val sizePart = estimatedSizeLabel?.let { " • $it" }.orEmpty()
                        Text(
                            text = "$selectedResolution • $selectedContainer$sizePart",
                            style = MonoTextStyles.telemetry,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Spacer(Modifier.width(4.dp))
                        Icon(
                            imageVector = Icons.Rounded.KeyboardArrowDown,
                            contentDescription = "Choose resolution for ${item.title}",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                Spacer(Modifier.width(8.dp))

                IconButton(
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        onQuickDownloadItem()
                    },
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer)
                        .testTag("download_item_button_${item.itemId}")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Download,
                        contentDescription = "Download ${item.title}",
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun DownloadTaskCard(
    task: DownloadTaskEntity,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onSwitchEngine: () -> Unit,
    onOpenFile: (() -> Unit)? = null,
    onPlayInApp: (() -> Unit)? = null,
    onSaveToGallery: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val extColors = LocalMediaXColors.current
    val status = runCatching { DownloadStatus.valueOf(task.status) }.getOrDefault(DownloadStatus.QUEUED)

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .animateContentSize()
            .testTag("download_task_card_${task.taskId}"),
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
                Box(
                    modifier = Modifier
                        .size(width = 76.dp, height = 48.dp)
                        .clip(MaterialTheme.shapes.small)
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                    contentAlignment = Alignment.Center
                ) {
                    if (!task.thumbnailUrl.isNullOrBlank()) {
                        AsyncImage(
                            model = task.thumbnailUrl,
                            contentDescription = task.title,
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.VideoLibrary,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }

                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = task.title,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        StatusPill(
                            text = task.selectedResolution,
                            bg = MaterialTheme.colorScheme.primaryContainer,
                            fg = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        StatusPill(
                            text = task.selectedContainer,
                            bg = MaterialTheme.colorScheme.surfaceContainerHigh,
                            fg = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        StatusPill(
                            text = task.engineId,
                            bg = MaterialTheme.colorScheme.secondaryContainer,
                            fg = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                        if (status == DownloadStatus.COMPLETED) {
                            val inGallery = !task.mediaStoreUri.isNullOrBlank()
                            StatusPill(
                                text = if (inGallery) "In Gallery" else "In App",
                                bg = if (inGallery) extColors.healthy.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surfaceContainerHigh,
                                fg = if (inGallery) extColors.healthy else MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }

            // Progress bar
            when (status) {
                DownloadStatus.MERGING -> {
                    Text(
                        text = "Merging audio & video via MediaMuxer…",
                        style = MonoTextStyles.telemetry,
                        color = extColors.accentCyan
                    )
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(CircleShape),
                        color = extColors.accentCyan,
                        trackColor = MaterialTheme.colorScheme.surfaceContainerHigh
                    )
                }
                DownloadStatus.DOWNLOADING, DownloadStatus.PREPARING -> {
                    if (task.totalBytes > 0L) {
                        LinearProgressIndicator(
                            progress = { task.progress.coerceIn(0f, 1f) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(CircleShape),
                            color = extColors.accentCyan,
                            trackColor = MaterialTheme.colorScheme.surfaceContainerHigh
                        )
                    } else {
                        LinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(CircleShape),
                            color = extColors.accentCyan,
                            trackColor = MaterialTheme.colorScheme.surfaceContainerHigh
                        )
                    }
                }
                DownloadStatus.COMPLETED -> {
                    LinearProgressIndicator(
                        progress = { 1f },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(CircleShape),
                        color = extColors.healthy,
                        trackColor = MaterialTheme.colorScheme.surfaceContainerHigh
                    )
                }
                else -> Unit
            }

            // Telemetry + Action Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val pct = (task.progress * 100).toInt().coerceIn(0, 100)
                val downloadedStr = formatByteCount(task.downloadedBytes)
                val totalStr = if (task.totalBytes > 0) formatByteCount(task.totalBytes) else "Unknown"
                val speedStr = if (task.speedBytesPerSec > 0) "${formatByteCount(task.speedBytesPerSec)}/s" else status.name.lowercase()
                val etaStr = if (task.etaSeconds > 0 && status == DownloadStatus.DOWNLOADING) " • ETA ${formatDuration(task.etaSeconds)}" else ""

                Text(
                    text = if (status == DownloadStatus.COMPLETED) {
                        val storageState = if (task.mediaStoreUri.isNullOrBlank()) "Stored in app" else "Saved to Gallery"
                        "$totalStr • $storageState"
                    } else {
                        "$downloadedStr / $totalStr • $pct% • $speedStr$etaStr"
                    },
                    style = MonoTextStyles.telemetry,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )

                Row(verticalAlignment = Alignment.CenterVertically) {
                    when (status) {
                        DownloadStatus.DOWNLOADING, DownloadStatus.PREPARING, DownloadStatus.QUEUED -> {
                            IconButton(onClick = onPause) {
                                Icon(Icons.Rounded.Pause, contentDescription = "Pause", modifier = Modifier.size(20.dp))
                            }
                            IconButton(onClick = onCancel) {
                                Icon(Icons.Rounded.Close, contentDescription = "Cancel", modifier = Modifier.size(20.dp))
                            }
                        }
                        DownloadStatus.PAUSED -> {
                            IconButton(onClick = onResume) {
                                Icon(Icons.Rounded.PlayArrow, contentDescription = "Resume", modifier = Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
                            }
                            IconButton(onClick = onCancel) {
                                Icon(Icons.Rounded.Close, contentDescription = "Cancel", modifier = Modifier.size(20.dp))
                            }
                        }
                        DownloadStatus.FAILED -> {
                            IconButton(onClick = onRetry) {
                                Icon(Icons.Rounded.Refresh, contentDescription = "Retry", modifier = Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
                            }
                            IconButton(onClick = onCancel) {
                                Icon(Icons.Outlined.DeleteOutline, contentDescription = "Remove", modifier = Modifier.size(20.dp))
                            }
                        }
                        DownloadStatus.COMPLETED -> {
                            val isImageItem = task.category.equals(MediaCategory.IMAGE.name, ignoreCase = true) ||
                                task.selectedContainer.uppercase(Locale.US) in setOf("JPG", "JPEG", "PNG", "WEBP", "GIF", "BMP", "HEIC")
                            if (onPlayInApp != null && !isImageItem) {
                                IconButton(
                                    onClick = onPlayInApp,
                                    modifier = Modifier.testTag("play_task_in_app_${task.taskId}")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.PlayArrow,
                                        contentDescription = "Play ${task.title}",
                                        modifier = Modifier.size(22.dp),
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                            if (onOpenFile != null) {
                                IconButton(onClick = onOpenFile) {
                                    Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = "Open File", modifier = Modifier.size(20.dp), tint = extColors.healthy)
                                }
                            }
                            IconButton(onClick = onCancel) {
                                Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete record", modifier = Modifier.size(20.dp))
                            }
                        }
                        else -> Unit
                    }
                }
            }

            if (status == DownloadStatus.COMPLETED && onSaveToGallery != null) {
                val alreadyInGallery = !task.mediaStoreUri.isNullOrBlank()
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilledTonalButton(
                        onClick = onSaveToGallery,
                        enabled = !alreadyInGallery,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("save_to_gallery_${task.taskId}")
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

            // Calm tinted error banner with suggested fix
            AnimatedVisibility(visible = status == DownloadStatus.FAILED && !task.errorMessage.isNullOrBlank()) {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = extColors.error.copy(alpha = 0.12f),
                    border = BorderStroke(1.dp, extColors.error.copy(alpha = 0.3f))
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Rounded.ErrorOutline, contentDescription = null, tint = extColors.error, modifier = Modifier.size(16.dp))
                            Text(
                                text = task.errorMessage.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = extColors.error,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        if (!task.recoverySuggestion.isNullOrBlank()) {
                            Text(
                                text = task.recoverySuggestion,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick = onRetry, contentPadding = PaddingValues(horizontal = 8.dp)) {
                                Text("Retry")
                            }
                            TextButton(onClick = onSwitchEngine, contentPadding = PaddingValues(horizontal = 8.dp)) {
                                Text("Switch Engine")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun EngineStatusCard(
    engine: DownloadEngineEntity,
    onToggleEnabled: (Boolean) -> Unit,
    onTestEngine: () -> Unit,
    onUpdateEngine: () -> Unit,
    onViewLogs: () -> Unit,
    onInstallEngine: (() -> Unit)? = null,
    onRepairEngine: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val extColors = LocalMediaXColors.current
    var menuExpanded by remember { mutableStateOf(false) }

    val stateLabel = when {
        engine.isBuiltInNative -> "Native Ready"
        engine.installState == "INSTALLED_IN_TERMUX" -> "Installed in Termux"
        engine.installState == "CHECKING" -> "Checking"
        engine.installState == "INSTALLING" -> "Installing"
        engine.installState == "UPDATE_AVAILABLE" -> "Update Available"
        engine.installState == "ERROR" -> "Error"
        engine.installState == "UNSUPPORTED_ARCH" -> "Unsupported Arch"
        else -> "Not Installed"
    }

    val stateColor = when {
        engine.isBuiltInNative || engine.installState == "INSTALLED_IN_TERMUX" -> extColors.healthy
        engine.installState in setOf("CHECKING", "INSTALLING", "UPDATE_AVAILABLE") -> extColors.warning
        engine.installState in setOf("ERROR", "UNSUPPORTED_ARCH") -> extColors.error
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    val backendLabel = if (engine.isBuiltInNative || engine.backendType == "NATIVE_KOTLIN") {
        "NATIVE KOTLIN"
    } else {
        "TERMUX BACKEND"
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("engine_card_${engine.engineId}"),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, extColors.hairlineBorder)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(MaterialTheme.shapes.medium)
                        .background(
                            if (engine.isInstalled) MaterialTheme.colorScheme.primaryContainer
                            else MaterialTheme.colorScheme.surfaceContainerHigh
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = engine.displayName.take(2).uppercase(Locale.US),
                        style = MonoTextStyles.telemetry,
                        fontWeight = FontWeight.Bold,
                        color = if (engine.isInstalled) MaterialTheme.colorScheme.onPrimaryContainer
                        else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = engine.displayName,
                            style = MaterialTheme.typography.titleMedium,
                            color = if (engine.isInstalled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        StatusPill(
                            text = backendLabel,
                            bg = if (engine.isBuiltInNative) MaterialTheme.colorScheme.secondaryContainer
                            else MaterialTheme.colorScheme.primaryContainer,
                            fg = if (engine.isBuiltInNative) MaterialTheme.colorScheme.onSecondaryContainer
                            else MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                    Text(
                        text = engine.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Switch(
                    checked = engine.isEnabled && engine.isInstalled,
                    onCheckedChange = onToggleEnabled,
                    enabled = engine.isInstalled
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    StatusPill(
                        text = stateLabel,
                        bg = stateColor.copy(alpha = 0.14f),
                        fg = stateColor
                    )
                    if (engine.isInstalled && engine.currentVersion.isNotBlank() && engine.currentVersion != "Not Installed") {
                        StatusPill(
                            text = engine.currentVersion.take(18),
                            bg = MaterialTheme.colorScheme.surfaceContainerHigh,
                            fg = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    StatusPill(
                        text = engine.architecture,
                        bg = MaterialTheme.colorScheme.surfaceContainerHigh,
                        fg = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Box {
                    IconButton(onClick = { menuExpanded = true }) {
                        Icon(Icons.Rounded.MoreVert, contentDescription = "Engine options", modifier = Modifier.size(20.dp))
                    }
                    DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                        if (!engine.isBuiltInNative && !engine.isInstalled && onInstallEngine != null) {
                            DropdownMenuItem(
                                text = { Text("Install in Termux") },
                                onClick = {
                                    menuExpanded = false
                                    onInstallEngine()
                                }
                            )
                        }
                        DropdownMenuItem(
                            text = { Text("Test Engine") },
                            onClick = {
                                menuExpanded = false
                                onTestEngine()
                            }
                        )
                        if (!engine.isBuiltInNative) {
                            DropdownMenuItem(
                                text = { Text("Update in Termux") },
                                onClick = {
                                    menuExpanded = false
                                    onUpdateEngine()
                                }
                            )
                            if (onRepairEngine != null) {
                                DropdownMenuItem(
                                    text = { Text("Repair Environment") },
                                    onClick = {
                                        menuExpanded = false
                                        onRepairEngine()
                                    }
                                )
                            }
                        }
                        DropdownMenuItem(
                            text = { Text("View Logs") },
                            onClick = {
                                menuExpanded = false
                                onViewLogs()
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun SpeedSparklineChart(
    samplesBytesPerSec: List<Long>,
    modifier: Modifier = Modifier
) {
    val lineColor = LocalMediaXColors.current.accentCyan
    val fillBrush = Brush.verticalGradient(
        colors = listOf(lineColor.copy(alpha = 0.28f), lineColor.copy(alpha = 0.0f))
    )

    Canvas(modifier = modifier) {
        if (samplesBytesPerSec.size < 2) return@Canvas
        val maxVal = (samplesBytesPerSec.maxOrNull() ?: 1L).coerceAtLeast(1024L).toFloat()
        val stepX = size.width / (samplesBytesPerSec.size - 1).coerceAtLeast(1)

        val linePath = Path()
        val fillPath = Path()
        samplesBytesPerSec.forEachIndexed { idx, value ->
            val x = idx * stepX
            val ratio = (value.toFloat() / maxVal).coerceIn(0f, 1f)
            val y = size.height - (ratio * size.height * 0.85f) - (size.height * 0.08f)
            if (idx == 0) {
                linePath.moveTo(x, y)
                fillPath.moveTo(x, size.height)
                fillPath.lineTo(x, y)
            } else {
                linePath.lineTo(x, y)
                fillPath.lineTo(x, y)
            }
        }
        fillPath.lineTo(size.width, size.height)
        fillPath.close()

        drawPath(path = fillPath, brush = fillBrush)
        drawPath(path = linePath, color = lineColor, style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round))
    }
}

@Composable
fun ShimmerMediaSkeleton(modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "shimmer")
    val alpha by transition.animateFloat(
        initialValue = 0.25f,
        targetValue = 0.65f,
        animationSpec = infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Reverse),
        label = "shimmer_alpha"
    )
    val extColors = LocalMediaXColors.current
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, extColors.hairlineBorder)
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .width(120.dp)
                    .aspectRatio(16f / 9f)
                    .clip(MaterialTheme.shapes.medium)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = alpha))
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.9f)
                        .height(14.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = alpha))
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.55f)
                        .height(12.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = alpha))
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.7f)
                        .height(24.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = alpha))
                )
            }
        }
    }
}

@Composable
fun StatusPill(
    text: String,
    bg: Color,
    fg: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = bg
    ) {
        Text(
            text = text,
            style = MonoTextStyles.badge,
            color = fg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

fun formatByteCount(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val kb = bytes / 1024.0
    if (kb < 1024) return String.format(Locale.US, "%.1f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024) return String.format(Locale.US, "%.1f MB", mb)
    return String.format(Locale.US, "%.2f GB", mb / 1024.0)
}

fun formatDuration(seconds: Long): String {
    val h = seconds / 3600
    val m = (seconds % 3600) / 60
    val s = seconds % 60
    return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
    else String.format(Locale.US, "%02d:%02d", m, s)
}
