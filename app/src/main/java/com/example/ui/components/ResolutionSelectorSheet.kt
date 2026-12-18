package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.data.local.entity.MediaCategory
import com.example.data.local.entity.MediaFormatEntity
import com.example.data.local.entity.MediaItemEntity
import com.example.domain.media.ResolutionSelectorLogic
import com.example.domain.media.StreamMode
import com.example.ui.theme.LocalMediaXColors
import com.example.ui.theme.MonoTextStyles

data class VideoDownloadConfig(
    val mediaItem: MediaItemEntity,
    val selectedFormat: MediaFormatEntity?,
    val resolutionLabel: String,
    val container: String,
    val videoCodec: String,
    val audioCodec: String,
    val streamMode: StreamMode,
    val customWidth: String = "",
    val customHeight: String = "",
    val customFps: String = "",
    val audioBitrateKbps: String = "160",
    val engineId: String = "auto"
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ResolutionSelectorSheet(
    item: MediaItemEntity,
    formats: List<MediaFormatEntity>,
    initialResolution: String,
    initialContainer: String,
    isAdvancedMode: Boolean,
    availableEngineIds: List<String>,
    onDismiss: () -> Unit,
    onConfirmDownload: (VideoDownloadConfig) -> Unit
) {
    val haptics = LocalHapticFeedback.current
    val extColors = LocalMediaXColors.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val isImageItem = item.mediaType == MediaCategory.IMAGE.name
    val isAudioItem = item.mediaType == MediaCategory.AUDIO.name

    var streamMode by remember(item.itemId) {
        mutableStateOf(if (isAudioItem) StreamMode.AUDIO_ONLY else StreamMode.VIDEO_AUDIO)
    }
    var requestedResolution by remember(item.itemId) {
        mutableStateOf(if (isImageItem) "Original" else initialResolution)
    }
    var selectedContainer by remember(item.itemId) { mutableStateOf(initialContainer) }
    var selectedVideoCodec by remember(item.itemId) { mutableStateOf(item.videoCodec ?: "Auto") }
    var selectedAudioCodec by remember(item.itemId) { mutableStateOf(item.audioCodec ?: "Auto") }
    var showAdvancedSection by remember(item.itemId) { mutableStateOf(isAdvancedMode && !isImageItem) }
    var customWidth by remember { mutableStateOf("") }
    var customHeight by remember { mutableStateOf("") }
    var customFps by remember { mutableStateOf(item.fps?.toString().orEmpty()) }
    var audioBitrate by remember { mutableStateOf("160") }
    var selectedEngineId by remember { mutableStateOf("auto") }

    val resolutionResult = remember(requestedResolution, formats, streamMode) {
        ResolutionSelectorLogic.resolveSelection(requestedResolution, formats, streamMode)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = MaterialTheme.shapes.extraLarge,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Preview Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .width(104.dp)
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
                        Icon(Icons.Rounded.VideoLibrary, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    }
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        StatusPill(
                            text = "Engine: ${if (selectedEngineId == "auto") item.sourceType else selectedEngineId}",
                            bg = MaterialTheme.colorScheme.secondaryContainer,
                            fg = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                        item.durationSeconds?.let {
                            Text(
                                text = formatDuration(it),
                                style = MonoTextStyles.badge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // Stream Mode Segmented Buttons (hidden for image items)
            if (!isImageItem) {
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    val modes = listOf(
                        StreamMode.VIDEO_AUDIO to "Video + Audio",
                        StreamMode.VIDEO_ONLY to "Video Only",
                        StreamMode.AUDIO_ONLY to "Audio Only"
                    )
                    modes.forEachIndexed { idx, (mode, label) ->
                        SegmentedButton(
                            selected = streamMode == mode,
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                streamMode = mode
                                if (mode == StreamMode.AUDIO_ONLY) {
                                    requestedResolution = "Audio Only"
                                    if (selectedContainer in ResolutionSelectorLogic.videoContainers) {
                                        selectedContainer = "M4A"
                                    }
                                } else if (requestedResolution == "Audio Only") {
                                    requestedResolution = formats.firstOrNull { !it.isAudioOnly }?.resolutionLabel ?: "Best"
                                    if (selectedContainer in ResolutionSelectorLogic.audioContainers) {
                                        selectedContainer = "MP4"
                                    }
                                }
                            },
                            shape = SegmentedButtonDefaults.itemShape(index = idx, count = modes.size)
                        ) {
                            Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1)
                        }
                    }
                }
            }

            // Exact Resolution Selector Grid
            if (streamMode != StreamMode.AUDIO_ONLY && !isImageItem) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Resolution (verified from source formats)",
                        style = MaterialTheme.typography.titleSmall
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ResolutionSelectorLogic.standardResolutions.forEach { resLabel ->
                            val supported = ResolutionSelectorLogic.isResolutionSupported(resLabel, formats)
                            val selected = requestedResolution == resLabel
                            Surface(
                                modifier = Modifier
                                    .alpha(if (supported) 1f else 0.45f)
                                    .clip(CircleShape)
                                    .clickable {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        requestedResolution = resLabel
                                    }
                                    .testTag("res_option_$resLabel"),
                                shape = CircleShape,
                                color = when {
                                    selected && supported -> MaterialTheme.colorScheme.primary
                                    selected && !supported -> extColors.warning.copy(alpha = 0.2f)
                                    else -> MaterialTheme.colorScheme.surfaceContainerHigh
                                },
                                border = BorderStroke(
                                    1.dp,
                                    when {
                                        selected && supported -> MaterialTheme.colorScheme.primary
                                        selected && !supported -> extColors.warning
                                        else -> extColors.hairlineBorder
                                    }
                                )
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    if (!supported) {
                                        Icon(
                                            imageVector = Icons.Rounded.Lock,
                                            contentDescription = "Unavailable",
                                            modifier = Modifier.size(13.dp),
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Text(
                                        text = resLabel,
                                        style = MonoTextStyles.telemetry.copy(
                                            textDecoration = if (!supported) TextDecoration.LineThrough else TextDecoration.None
                                        ),
                                        color = if (selected && supported) MaterialTheme.colorScheme.onPrimary
                                        else MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Inline Amber Callout Banner if requested resolution is unavailable (never silently substituted)
            AnimatedVisibility(visible = !isImageItem && !resolutionResult.isAvailable && !resolutionResult.warningMessage.isNullOrBlank()) {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = extColors.warning.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, extColors.warning.copy(alpha = 0.45f))
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = extColors.warning, modifier = Modifier.size(18.dp))
                            Text(
                                text = resolutionResult.warningMessage.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                fontWeight = FontWeight.Medium
                            )
                        }
                        resolutionResult.closestAlternative?.let { alt ->
                            TextButton(
                                onClick = { requestedResolution = alt.resolutionLabel }
                            ) {
                                Text("Use ${alt.resolutionLabel} instead")
                            }
                        }
                    }
                }
            }

            // Expandable Advanced Format Section
            if (!isImageItem) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                border = BorderStroke(1.dp, extColors.hairlineBorder)
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showAdvancedSection = !showAdvancedSection },
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Format, Codecs & Custom Dimensions",
                            style = MaterialTheme.typography.titleSmall
                        )
                        Icon(
                            imageVector = if (showAdvancedSection) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = "Toggle advanced format options"
                        )
                    }

                    AnimatedVisibility(visible = showAdvancedSection) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            // Container chips
                            Text("Container", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            val containers = if (streamMode == StreamMode.AUDIO_ONLY) {
                                ResolutionSelectorLogic.audioContainers
                            } else {
                                ResolutionSelectorLogic.videoContainers
                            }
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                containers.forEach { cont ->
                                    FilterChip(
                                        selected = selectedContainer == cont,
                                        onClick = { selectedContainer = cont },
                                        label = { Text(cont, style = MonoTextStyles.badge) }
                                    )
                                }
                            }

                            if (isAdvancedMode) {
                                Text("Video Codec", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Row(
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    ResolutionSelectorLogic.videoCodecs.forEach { vc ->
                                        FilterChip(
                                            selected = selectedVideoCodec == vc,
                                            onClick = { selectedVideoCodec = vc },
                                            label = { Text(vc, style = MonoTextStyles.badge) }
                                        )
                                    }
                                }

                                Text("Audio Codec", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Row(
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    ResolutionSelectorLogic.audioCodecs.forEach { ac ->
                                        FilterChip(
                                            selected = selectedAudioCodec == ac,
                                            onClick = { selectedAudioCodec = ac },
                                            label = { Text(ac, style = MonoTextStyles.badge) }
                                        )
                                    }
                                }

                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedTextField(
                                        value = customWidth,
                                        onValueChange = { customWidth = it.filter(Char::isDigit).take(4) },
                                        label = { Text("Width") },
                                        modifier = Modifier.weight(1f),
                                        singleLine = true,
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                                    )
                                    OutlinedTextField(
                                        value = customHeight,
                                        onValueChange = { customHeight = it.filter(Char::isDigit).take(4) },
                                        label = { Text("Height") },
                                        modifier = Modifier.weight(1f),
                                        singleLine = true,
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                                    )
                                    OutlinedTextField(
                                        value = customFps,
                                        onValueChange = { customFps = it.filter(Char::isDigit).take(3) },
                                        label = { Text("FPS") },
                                        modifier = Modifier.weight(0.8f),
                                        singleLine = true,
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                                    )
                                }

                                if (availableEngineIds.isNotEmpty()) {
                                    Text("Engine Override", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Row(
                                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        (listOf("auto") + availableEngineIds).forEach { eid ->
                                            FilterChip(
                                                selected = selectedEngineId == eid,
                                                onClick = { selectedEngineId = eid },
                                                label = { Text(eid, style = MonoTextStyles.badge) }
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

            // Format Preview Footer + Full-width Start Download Button
            val matchedFmt = resolutionResult.exactMatch
            val estBytes = matchedFmt?.estimatedSizeBytes ?: item.estimatedSizeBytes
            val estText = estBytes?.let { " • Est. ${formatByteCount(it)}" }.orEmpty()
            val mergeNote = if (!isImageItem && matchedFmt?.requiresAudioMerge == true && streamMode == StreamMode.VIDEO_AUDIO) {
                " → MediaMuxer Merge $selectedContainer"
            } else " → $selectedContainer"

            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
            ) {
                Text(
                    text = if (isImageItem) {
                        "Preview: Original Image ($selectedContainer)$estText"
                    } else {
                        "Preview: ${matchedFmt?.resolutionLabel ?: requestedResolution} (${matchedFmt?.videoCodec ?: selectedVideoCodec} + ${matchedFmt?.audioCodec ?: selectedAudioCodec})$mergeNote$estText"
                    },
                    style = MonoTextStyles.telemetry,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp)
                )
            }

            Button(
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    onConfirmDownload(
                        VideoDownloadConfig(
                            mediaItem = item,
                            selectedFormat = resolutionResult.exactMatch,
                            resolutionLabel = resolutionResult.exactMatch?.resolutionLabel ?: requestedResolution,
                            container = selectedContainer,
                            videoCodec = selectedVideoCodec,
                            audioCodec = selectedAudioCodec,
                            streamMode = streamMode,
                            customWidth = customWidth,
                            customHeight = customHeight,
                            customFps = customFps,
                            audioBitrateKbps = audioBitrate,
                            engineId = selectedEngineId
                        )
                    )
                },
                enabled = resolutionResult.isAvailable && resolutionResult.exactMatch != null,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("confirm_start_download_button"),
                shape = MaterialTheme.shapes.medium
            ) {
                Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.action_start_download), style = MaterialTheme.typography.titleSmall)
            }
        }
    }
}
