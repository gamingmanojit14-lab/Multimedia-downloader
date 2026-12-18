package com.example.ui.screens

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.core.runtime.RuntimeHealthSnapshot
import com.example.data.local.entity.DownloadEngineEntity
import com.example.data.local.entity.DownloadStatus
import com.example.data.local.entity.DownloadTaskEntity
import com.example.data.local.entity.MediaItemEntity
import com.example.ui.components.ModeTogglePill
import com.example.ui.components.StatusPill
import com.example.ui.components.UrlInputCard
import com.example.ui.components.formatByteCount
import com.example.ui.components.formatDuration
import com.example.ui.theme.LocalMediaXColors
import com.example.ui.theme.MonoTextStyles

@Composable
fun HomeScreen(
    urlText: String,
    isAdvancedMode: Boolean,
    isScanning: Boolean,
    healthSnapshot: RuntimeHealthSnapshot?,
    termuxSnapshot: com.example.core.termux.TermuxEnvironmentSnapshot,
    activeDownloads: List<DownloadTaskEntity>,
    recentMedia: List<MediaItemEntity>,
    engines: List<DownloadEngineEntity>,
    onUrlChange: (String) -> Unit,
    onPaste: () -> Unit,
    onClear: () -> Unit,
    onScanWebpage: () -> Unit,
    onQuickDownload: () -> Unit,
    onToggleMode: (Boolean) -> Unit,
    onOpenDownloads: () -> Unit,
    onOpenEngines: () -> Unit,
    onOpenTermuxWizard: () -> Unit,
    onOpenTerminal: () -> Unit,
    onRecentMediaClick: (MediaItemEntity) -> Unit
) {
    val extColors = LocalMediaXColors.current
    val pulseTransition = rememberInfiniteTransition(label = "health_pulse")
    val pulseAlpha by pulseTransition.animateFloat(
        initialValue = 0.45f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1100), RepeatMode.Reverse),
        label = "pulse_alpha"
    )
    val termuxReady = termuxSnapshot.connectionState == com.example.core.termux.TermuxConnectionState.CONNECTED_READY

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = 640.dp)
                .fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Top Header
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = "MediaX",
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        // Termux / Native Status Pill
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            border = BorderStroke(1.dp, extColors.hairlineBorder),
                            modifier = Modifier.clickable {
                                if (termuxReady) onOpenEngines() else onOpenTermuxWizard()
                            }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                val dotColor = when {
                                    termuxReady -> extColors.healthy
                                    healthSnapshot?.isHealthy == true -> extColors.warning
                                    else -> extColors.error
                                }
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .alpha(pulseAlpha)
                                        .clip(CircleShape)
                                        .background(dotColor)
                                )
                                Text(
                                    text = if (termuxReady) "Termux Ready" else "Termux Setup",
                                    style = MonoTextStyles.badge,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }

                    ModeTogglePill(
                        isAdvancedMode = isAdvancedMode,
                        onToggle = onToggleMode
                    )
                }
            }

            // Hero URL Input Card
            item {
                UrlInputCard(
                    urlText = urlText,
                    onUrlChange = onUrlChange,
                    onPasteClick = onPaste,
                    onClearClick = onClear,
                    onScanWebpage = onScanWebpage,
                    onQuickDownload = onQuickDownload,
                    isScanning = isScanning
                )
            }

            // Termux Setup Prompt if not yet connected
            if (!termuxReady) {
                item {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(MaterialTheme.shapes.large)
                            .clickable { onOpenTermuxWizard() }
                            .testTag("home_termux_setup_card"),
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        border = BorderStroke(1.dp, extColors.hairlineBorder)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text("Connect External Termux Backend", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    text = "Configure RUN_COMMAND to unlock yt-dlp, FFmpeg, FFprobe & aria2 (Native Kotlin HTTP/HLS stays ready).",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Icon(Icons.Rounded.ArrowForward, contentDescription = "Open Termux Setup Wizard", modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }

            // Advanced mode diagnostics shortcut
            if (isAdvancedMode) {
                item {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(MaterialTheme.shapes.large)
                            .clickable { onOpenTerminal() }
                            .testTag("home_open_terminal_card"),
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        border = BorderStroke(1.dp, extColors.hairlineBorder)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Icon(Icons.Rounded.Terminal, contentDescription = null, tint = extColors.accentCyan)
                                Column {
                                    Text("Termux & Workspace Diagnostics", style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        text = "mediax://termux-diagnostics",
                                        style = MonoTextStyles.badge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            Icon(Icons.Rounded.ArrowForward, contentDescription = "Open diagnostics", modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }

            // Active Downloads Mini-Strip (up to 2)
            if (activeDownloads.isNotEmpty()) {
                item {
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
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Icon(Icons.Rounded.Speed, contentDescription = null, tint = extColors.accentCyan, modifier = Modifier.size(18.dp))
                                    Text("Active Downloads (${activeDownloads.size})", style = MaterialTheme.typography.titleSmall)
                                }
                                TextButton(onClick = onOpenDownloads) {
                                    Text("View All")
                                }
                            }

                            activeDownloads.take(2).forEach { task ->
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = task.title,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        val speed = if (task.speedBytesPerSec > 0) "${formatByteCount(task.speedBytesPerSec)}/s" else task.status.lowercase()
                                        val eta = if (task.etaSeconds > 0) " • ${formatDuration(task.etaSeconds)}" else ""
                                        Text(
                                            text = "$speed$eta",
                                            style = MonoTextStyles.telemetry,
                                            color = extColors.accentCyan
                                        )
                                    }
                                    LinearProgressIndicator(
                                        progress = { task.progress.coerceIn(0f, 1f) },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(5.dp)
                                            .clip(CircleShape),
                                        color = extColors.accentCyan,
                                        trackColor = MaterialTheme.colorScheme.surfaceContainerHigh
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Engine Quick-Status Bar
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Engine Quick-Status", style = MaterialTheme.typography.titleSmall)
                        TextButton(onClick = onOpenEngines) {
                            Text("Manage")
                        }
                    }
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        engines.filter { it.isInstalled || it.engineId in listOf("yt-dlp", "ffmpeg", "aria2") }
                            .forEach { engine ->
                                Surface(
                                    shape = CircleShape,
                                    color = if (engine.isInstalled && engine.isEnabled) {
                                        extColors.healthy.copy(alpha = 0.14f)
                                    } else {
                                        MaterialTheme.colorScheme.surfaceContainerHigh
                                    },
                                    border = BorderStroke(1.dp, extColors.hairlineBorder),
                                    modifier = Modifier.clickable { onOpenEngines() }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        Text(
                                            text = engine.displayName,
                                            style = MonoTextStyles.badge,
                                            color = if (engine.isInstalled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        if (engine.isInstalled && engine.isEnabled) {
                                            Icon(Icons.Rounded.Check, contentDescription = "Ready", tint = extColors.healthy, modifier = Modifier.size(13.dp))
                                        }
                                    }
                                }
                            }
                    }
                }
            }

            // Recent Media Carousel
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Recent Discovered Media", style = MaterialTheme.typography.titleSmall)
                    if (recentMedia.isEmpty()) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = MaterialTheme.shapes.large,
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, extColors.hairlineBorder)
                        ) {
                            Column(
                                modifier = Modifier.padding(20.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(Icons.Rounded.VideoLibrary, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(28.dp))
                                Text("No media scanned yet", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    text = "Paste a webpage or direct video URL above to discover streams and pick your exact resolution.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    } else {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            items(recentMedia.take(12), key = { it.itemId }) { item ->
                                Surface(
                                    modifier = Modifier
                                        .width(168.dp)
                                        .clip(MaterialTheme.shapes.large)
                                        .clickable { onRecentMediaClick(item) },
                                    shape = MaterialTheme.shapes.large,
                                    color = MaterialTheme.colorScheme.surface,
                                    border = BorderStroke(1.dp, extColors.hairlineBorder)
                                ) {
                                    Column {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .aspectRatio(16f / 9f)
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
                                                Icon(Icons.Rounded.VideoLibrary, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                            }
                                            StatusPill(
                                                text = item.primaryFormat,
                                                bg = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                                                fg = MaterialTheme.colorScheme.onSurface,
                                                modifier = Modifier
                                                    .align(Alignment.TopEnd)
                                                    .padding(6.dp)
                                            )
                                        }
                                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                            Text(
                                                text = item.title,
                                                style = MaterialTheme.typography.titleSmall,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = item.sourceWebsite,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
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
}
