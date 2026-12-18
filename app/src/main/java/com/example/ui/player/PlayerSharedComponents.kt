package com.example.ui.player

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.player.PlayerAudioTrack
import com.example.player.PlayerSubtitleTrack
import com.example.player.PlayerUiState
import com.example.player.formatPlaybackTimestamp
import com.example.player.formatRemainingTimestamp
import com.example.ui.theme.LocalMediaXColors
import com.example.ui.theme.MonoTextStyles
import kotlin.math.roundToLong

@Composable
fun MediaXSeekBar(
    positionMs: Long,
    durationMs: Long,
    bufferedPositionMs: Long,
    showRemainingTime: Boolean,
    onToggleRemainingTime: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onScrubStateChanged: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier,
    timestampColor: Color = Color.White,
    accentColor: Color = MaterialTheme.colorScheme.primary
) {
    var isDragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }
    var barWidthPx by remember { mutableFloatStateOf(1f) }

    val safeDuration = durationMs.coerceAtLeast(0L)
    val liveFraction = if (safeDuration > 0L) {
        (positionMs.toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f)
    } else 0f
    val bufferedFraction = if (safeDuration > 0L) {
        (bufferedPositionMs.toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f)
    } else 0f

    val activeFraction = if (isDragging) dragFraction else liveFraction
    val displayPosMs = if (isDragging && safeDuration > 0L) {
        (dragFraction * safeDuration).roundToLong()
    } else positionMs

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(34.dp)
                .onSizeChanged { barWidthPx = it.width.toFloat().coerceAtLeast(1f) }
                .pointerInput(safeDuration) {
                    detectTapGestures { offset ->
                        if (safeDuration > 0L) {
                            val frac = (offset.x / barWidthPx).coerceIn(0f, 1f)
                            onSeekTo((frac * safeDuration).roundToLong())
                        }
                    }
                }
                .pointerInput(safeDuration) {
                    detectHorizontalDragGestures(
                        onDragStart = { offset ->
                            if (safeDuration > 0L) {
                                isDragging = true
                                dragFraction = (offset.x / barWidthPx).coerceIn(0f, 1f)
                                onScrubStateChanged(true)
                            }
                        },
                        onHorizontalDrag = { change, _ ->
                            change.consume()
                            if (safeDuration > 0L) {
                                dragFraction = (change.position.x / barWidthPx).coerceIn(0f, 1f)
                            }
                        },
                        onDragEnd = {
                            if (isDragging && safeDuration > 0L) {
                                onSeekTo((dragFraction * safeDuration).roundToLong())
                            }
                            isDragging = false
                            onScrubStateChanged(false)
                        },
                        onDragCancel = {
                            isDragging = false
                            onScrubStateChanged(false)
                        }
                    )
                }
                .testTag("player_seek_bar"),
            contentAlignment = Alignment.Center
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(24.dp)
            ) {
                val trackHeight = if (isDragging) 5.dp.toPx() else 3.5.dp.toPx()
                val centerY = size.height / 2f
                val corner = CornerRadius(trackHeight / 2f, trackHeight / 2f)

                // Base inactive track
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.24f),
                    topLeft = Offset(0f, centerY - trackHeight / 2f),
                    size = Size(size.width, trackHeight),
                    cornerRadius = corner
                )

                // Buffered track
                if (bufferedFraction > 0f) {
                    drawRoundRect(
                        color = Color.White.copy(alpha = 0.42f),
                        topLeft = Offset(0f, centerY - trackHeight / 2f),
                        size = Size(size.width * bufferedFraction, trackHeight),
                        cornerRadius = corner
                    )
                }

                // Active played track
                val activeW = size.width * activeFraction
                drawRoundRect(
                    color = accentColor,
                    topLeft = Offset(0f, centerY - trackHeight / 2f),
                    size = Size(activeW, trackHeight),
                    cornerRadius = corner
                )

                // Thumb glow + thumb
                val thumbRadius = if (isDragging) 9.dp.toPx() else 6.5.dp.toPx()
                val thumbX = activeW.coerceIn(thumbRadius, (size.width - thumbRadius).coerceAtLeast(thumbRadius))
                if (isDragging) {
                    drawCircle(
                        color = accentColor.copy(alpha = 0.28f),
                        radius = 15.dp.toPx(),
                        center = Offset(thumbX, centerY)
                    )
                }
                drawCircle(
                    color = Color.White,
                    radius = thumbRadius,
                    center = Offset(thumbX, centerY)
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = formatPlaybackTimestamp(displayPosMs),
                style = MonoTextStyles.playerTimer,
                color = timestampColor,
                modifier = Modifier.testTag("player_current_time")
            )
            Text(
                text = if (showRemainingTime) {
                    formatRemainingTimestamp(displayPosMs, safeDuration)
                } else {
                    formatPlaybackTimestamp(safeDuration)
                },
                style = MonoTextStyles.playerTimer,
                color = timestampColor.copy(alpha = 0.85f),
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable { onToggleRemainingTime() }
                    .padding(horizontal = 6.dp, vertical = 2.dp)
                    .testTag("player_total_or_remaining_time")
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PlaybackMoreOptionsSheet(
    state: PlayerUiState,
    showVideoSpecificOptions: Boolean,
    onSelectSpeed: (Float) -> Unit,
    onSetSleepTimer: (Int?) -> Unit,
    onAdjustAudioDelay: (Long) -> Unit,
    onResetAudioDelay: () -> Unit,
    onAdjustSubtitleDelay: (Long) -> Unit,
    onResetSubtitleDelay: () -> Unit,
    onEnterPip: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val extColors = LocalMediaXColors.current
    val haptics = LocalHapticFeedback.current
    val speeds = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f)
    val timerOptions = listOf(null to "Off", 15 to "15m", 30 to "30m", 45 to "45m", 60 to "60m")

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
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
            Text(
                text = "Playback Options",
                style = MaterialTheme.typography.titleLarge
            )

            // Playback Speed
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Rounded.Speed, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Text("Playback Speed", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.weight(1f))
                    Text(
                        text = "${state.playbackSpeed}x",
                        style = MonoTextStyles.playerTimer,
                        color = extColors.accentCyan
                    )
                }
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    speeds.forEach { spd ->
                        FilterChip(
                            selected = kotlin.math.abs(state.playbackSpeed - spd) < 0.01f,
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onSelectSpeed(spd)
                            },
                            label = { Text("${spd}x", style = MonoTextStyles.badge) },
                            modifier = Modifier.testTag("speed_chip_$spd")
                        )
                    }
                }
            }

            HorizontalDivider(color = extColors.hairlineBorder)

            // Sleep Timer
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Rounded.Timer, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Text("Sleep Timer", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.weight(1f))
                    state.sleepTimerRemainingMs?.let { rem ->
                        Text(
                            text = formatPlaybackTimestamp(rem),
                            style = MonoTextStyles.playerTimer,
                            color = extColors.warning
                        )
                    }
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    timerOptions.forEach { (mins, label) ->
                        val active = if (mins == null) state.sleepTimerRemainingMs == null else false
                        FilterChip(
                            selected = active,
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onSetSleepTimer(mins)
                            },
                            label = { Text(label, style = MonoTextStyles.badge) },
                            modifier = Modifier.testTag("sleep_chip_${mins ?: "off"}")
                        )
                    }
                }
            }

            if (showVideoSpecificOptions) {
                HorizontalDivider(color = extColors.hairlineBorder)

                // Audio & Subtitle Sync
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Audio & Subtitle Sync", style = MaterialTheme.typography.titleSmall)

                    SyncAdjustmentRow(
                        label = "Audio Delay",
                        valueMs = state.audioDelayMs,
                        onMinus = { onAdjustAudioDelay(-50L) },
                        onPlus = { onAdjustAudioDelay(50L) },
                        onReset = onResetAudioDelay
                    )

                    SyncAdjustmentRow(
                        label = "Subtitle Delay",
                        valueMs = state.subtitleDelayMs,
                        onMinus = { onAdjustSubtitleDelay(-50L) },
                        onPlus = { onAdjustSubtitleDelay(50L) },
                        onReset = onResetSubtitleDelay
                    )
                }

                HorizontalDivider(color = extColors.hairlineBorder)

                // Picture-in-Picture (PiP)
                FilledTonalButton(
                    onClick = {
                        onDismiss()
                        onEnterPip()
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("enter_pip_button")
                ) {
                    Icon(Icons.Rounded.PictureInPictureAlt, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Picture-in-Picture (PiP)")
                }
            }
        }
    }
}

@Composable
private fun SyncAdjustmentRow(
    label: String,
    valueMs: Long,
    onMinus: () -> Unit,
    onPlus: () -> Unit,
    onReset: () -> Unit
) {
    val extColors = LocalMediaXColors.current
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, extColors.hairlineBorder)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            IconButton(onClick = onMinus) {
                Icon(Icons.Rounded.Remove, contentDescription = "Decrease $label")
            }
            Text(
                text = "${if (valueMs > 0) "+" else ""}${valueMs}ms",
                style = MonoTextStyles.playerTimer,
                color = MaterialTheme.colorScheme.primary
            )
            IconButton(onClick = onPlus) {
                Icon(Icons.Rounded.Add, contentDescription = "Increase $label")
            }
            TextButton(onClick = onReset, enabled = valueMs != 0L) {
                Text("Reset")
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrackSelectionSheet(
    audioTracks: List<PlayerAudioTrack>,
    subtitleTracks: List<PlayerSubtitleTrack>,
    subtitlesDisabled: Boolean,
    onSelectAudio: (PlayerAudioTrack) -> Unit,
    onSelectSubtitle: (PlayerSubtitleTrack?) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val extColors = LocalMediaXColors.current

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text("Audio & Subtitle Tracks", style = MaterialTheme.typography.titleLarge)

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.Audiotrack, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text("Audio Track", style = MaterialTheme.typography.titleSmall)
            }

            if (audioTracks.isEmpty()) {
                Text(
                    text = "Default source audio track",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                Column(modifier = Modifier.selectableGroup()) {
                    audioTracks.forEach { track ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .selectable(
                                    selected = track.isSelected,
                                    enabled = track.isSupported,
                                    role = Role.RadioButton,
                                    onClick = { onSelectAudio(track) }
                                ),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = track.isSelected, onClick = null, enabled = track.isSupported)
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = track.label,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (track.isSelected) FontWeight.SemiBold else FontWeight.Normal
                            )
                        }
                    }
                }
            }

            HorizontalDivider(color = extColors.hairlineBorder)

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.Subtitles, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text("Subtitles", style = MaterialTheme.typography.titleSmall)
            }

            Column(modifier = Modifier.selectableGroup()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .selectable(
                            selected = subtitlesDisabled || subtitleTracks.none { it.isSelected },
                            role = Role.RadioButton,
                            onClick = { onSelectSubtitle(null) }
                        ),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(
                        selected = subtitlesDisabled || subtitleTracks.none { it.isSelected },
                        onClick = null
                    )
                    Spacer(Modifier.width(10.dp))
                    Text("Off", style = MaterialTheme.typography.bodyMedium)
                }

                subtitleTracks.forEach { sub ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .selectable(
                                selected = !subtitlesDisabled && sub.isSelected,
                                enabled = sub.isSupported,
                                role = Role.RadioButton,
                                onClick = { onSelectSubtitle(sub) }
                            ),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = !subtitlesDisabled && sub.isSelected,
                            onClick = null,
                            enabled = sub.isSupported
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(sub.label, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }
}
