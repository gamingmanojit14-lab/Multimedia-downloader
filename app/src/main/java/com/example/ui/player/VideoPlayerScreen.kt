package com.example.ui.player

import android.app.Activity
import android.app.PictureInPictureParams
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.media.AudioManager
import android.os.Build
import android.provider.Settings
import android.util.Rational
import android.view.Window
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.BrightnessHigh
import androidx.compose.material.icons.rounded.BrightnessLow
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.util.Consumer
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.compose.ContentFrame
import com.example.player.AspectRatioMode
import com.example.player.PlayerAudioTrack
import com.example.player.PlayerSubtitleTrack
import com.example.player.PlayerUiState
import com.example.player.formatPlaybackTimestamp
import com.example.ui.theme.LocalMediaXColors
import com.example.ui.theme.MonoTextStyles
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong

private enum class ActiveDragMode {
    NONE,
    BRIGHTNESS,
    VOLUME,
    SEEK
}

private enum class SeekDirection {
    BACKWARD,
    FORWARD
}

@OptIn(UnstableApi::class)
@Composable
fun VideoPlayerScreen(
    player: Player?,
    state: PlayerUiState,
    onBack: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onSeekBy: (Long) -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    onCycleAspectRatio: () -> Unit,
    onSelectSpeed: (Float) -> Unit,
    onSetSleepTimer: (Int?) -> Unit,
    onAdjustAudioDelay: (Long) -> Unit,
    onResetAudioDelay: () -> Unit,
    onAdjustSubtitleDelay: (Long) -> Unit,
    onResetSubtitleDelay: () -> Unit,
    onSelectAudioTrack: (PlayerAudioTrack) -> Unit,
    onSelectSubtitleTrack: (PlayerSubtitleTrack?) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val view = LocalView.current
    val haptics = LocalHapticFeedback.current
    val extColors = LocalMediaXColors.current
    val scope = rememberCoroutineScope()
    val activity = remember(context) { context.findActivity() }
    val componentActivity = activity as? ComponentActivity
    val isInPipMode = rememberIsInPipMode(componentActivity)

    var controlsVisible by remember { mutableStateOf(true) }
    var isLocked by remember { mutableStateOf(false) }
    var showUnlockPillBriefly by remember { mutableStateOf(true) }
    var showRemainingTime by remember { mutableStateOf(false) }
    var showMoreSheet by remember { mutableStateOf(false) }
    var showTrackSheet by remember { mutableStateOf(false) }
    var isScrubbing by remember { mutableStateOf(false) }
    var interactionTick by remember { mutableIntStateOf(0) }
    var isLandscapeLocked by remember { mutableStateOf(false) }

    // Gesture visual indicators
    var dragMode by remember { mutableStateOf(ActiveDragMode.NONE) }
    var brightnessFraction by remember { mutableFloatStateOf(readInitialBrightness(activity, context)) }
    var volumeFraction by remember { mutableFloatStateOf(readInitialVolume(context)) }
    var seekPreviewDeltaMs by remember { mutableLongStateOf(0L) }
    var seekPreviewTargetMs by remember { mutableLongStateOf(0L) }
    var showBrightnessHud by remember { mutableStateOf(false) }
    var showVolumeHud by remember { mutableStateOf(false) }
    var showAspectBadge by remember { mutableStateOf(false) }

    // Double-tap seek animation state
    var doubleTapDir by remember { mutableStateOf<SeekDirection?>(null) }
    var doubleTapCumulativeSec by remember { mutableIntStateOf(0) }
    val doubleTapRippleProgress = remember { Animatable(0f) }

    // System bars immersive mode + restore on exit
    DisposableEffect(view, activity) {
        val window: Window? = activity?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        controller?.let {
            it.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            it.hide(WindowInsetsCompat.Type.systemBars())
        }
        onDispose {
            controller?.show(WindowInsetsCompat.Type.systemBars())
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            window?.attributes?.let { attrs ->
                if (attrs.screenBrightness >= 0f) {
                    attrs.screenBrightness = -1f
                    window.attributes = attrs
                }
            }
        }
    }

    // 3-second auto-hide for video controls
    LaunchedEffect(
        controlsVisible,
        interactionTick,
        state.isPlaying,
        isScrubbing,
        showMoreSheet,
        showTrackSheet,
        isLocked
    ) {
        if (controlsVisible && state.isPlaying && !isScrubbing && !showMoreSheet && !showTrackSheet && !isLocked) {
            delay(3000L)
            controlsVisible = false
        }
    }

    // Auto-hide floating unlock pill after 2.5s when locked
    LaunchedEffect(isLocked, showUnlockPillBriefly, interactionTick) {
        if (isLocked && showUnlockPillBriefly) {
            delay(2500L)
            showUnlockPillBriefly = false
        }
    }

    // Auto-hide double-tap indicator
    LaunchedEffect(doubleTapDir, doubleTapCumulativeSec) {
        if (doubleTapDir != null) {
            doubleTapRippleProgress.snapTo(0f)
            doubleTapRippleProgress.animateTo(1f, animationSpec = tween(durationMillis = 480))
            delay(280L)
            doubleTapDir = null
            doubleTapCumulativeSec = 0
        }
    }

    // Auto-hide transient volume/brightness/aspect HUDs after drag stops
    LaunchedEffect(dragMode) {
        if (dragMode == ActiveDragMode.NONE) {
            delay(900L)
            showBrightnessHud = false
            showVolumeHud = false
        }
    }

    LaunchedEffect(state.aspectRatioMode) {
        showAspectBadge = true
        delay(1100L)
        showAspectBadge = false
    }

    BackHandler {
        if (isLocked) {
            isLocked = false
            controlsVisible = true
        } else {
            onBack()
        }
    }

    fun bumpInteraction() {
        interactionTick++
    }

    fun triggerDoubleTapSeek(direction: SeekDirection) {
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        val delta = if (direction == SeekDirection.BACKWARD) -10_000L else 10_000L
        onSeekBy(delta)
        doubleTapCumulativeSec = if (doubleTapDir == direction) doubleTapCumulativeSec + 10 else 10
        doubleTapDir = direction
        bumpInteraction()
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
            .testTag("video_player_root")
    ) {
        // 1. Media3 Video Surface supporting 5 Aspect Ratio modes
        val videoSurfaceModifier = when (state.aspectRatioMode) {
            AspectRatioMode.RATIO_16_9 -> Modifier
                .align(Alignment.Center)
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
            else -> Modifier.fillMaxSize()
        }

        val contentScale = when (state.aspectRatioMode) {
            AspectRatioMode.FIT -> ContentScale.Fit
            AspectRatioMode.FILL -> ContentScale.FillBounds
            AspectRatioMode.ZOOM -> ContentScale.Crop
            AspectRatioMode.RATIO_16_9 -> ContentScale.Fit
            AspectRatioMode.ORIGINAL -> ContentScale.Inside
        }

        if (player != null) {
            ContentFrame(
                player = player,
                modifier = videoSurfaceModifier.testTag("video_content_frame"),
                contentScale = contentScale,
                keepContentOnReset = true,
                shutter = {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black)
                    )
                }
            )
        } else {
            Box(
                modifier = videoSurfaceModifier
                    .background(Color.Black)
                    .testTag("video_fallback_surface"),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.VideoLibrary,
                    contentDescription = null,
                    tint = Color.White.copy(alpha = 0.25f),
                    modifier = Modifier.size(64.dp)
                )
            }
        }

        if (!isInPipMode) {
            // 2. Center Gesture Layer
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("video_gesture_layer")
                    .pointerInput(isLocked) {
                        detectTapGestures(
                            onTap = {
                                if (isLocked) {
                                    showUnlockPillBriefly = true
                                    bumpInteraction()
                                } else {
                                    controlsVisible = !controlsVisible
                                    if (controlsVisible) bumpInteraction()
                                }
                            },
                            onDoubleTap = { offset ->
                                if (!isLocked) {
                                    val dir = if (offset.x < size.width / 2f) {
                                        SeekDirection.BACKWARD
                                    } else {
                                        SeekDirection.FORWARD
                                    }
                                    triggerDoubleTapSeek(dir)
                                } else {
                                    showUnlockPillBriefly = true
                                    bumpInteraction()
                                }
                            }
                        )
                    }
                    .pointerInput(isLocked, state.durationMs, state.positionMs) {
                        if (!isLocked) {
                            var totalX = 0f
                            var totalY = 0f
                            var startPosMs = 0L
                            var startBrightness = brightnessFraction
                            var startVolume = volumeFraction
                            detectDragGestures(
                                onDragStart = { startOffset ->
                                    dragMode = ActiveDragMode.NONE
                                    totalX = 0f
                                    totalY = 0f
                                    startPosMs = state.positionMs
                                    startBrightness = readInitialBrightness(activity, context)
                                    startVolume = readInitialVolume(context)
                                },
                                onDrag = { change, dragAmount ->
                                    change.consume()
                                    totalX += dragAmount.x
                                    totalY += dragAmount.y

                                    if (dragMode == ActiveDragMode.NONE && (abs(totalX) > 22f || abs(totalY) > 22f)) {
                                        dragMode = if (abs(totalX) > abs(totalY)) {
                                            ActiveDragMode.SEEK
                                        } else if (change.position.x < size.width / 2f) {
                                            ActiveDragMode.BRIGHTNESS
                                        } else {
                                            ActiveDragMode.VOLUME
                                        }
                                    }

                                    when (dragMode) {
                                        ActiveDragMode.BRIGHTNESS -> {
                                            val delta = (-totalY / (size.height * 0.65f))
                                            val next = (startBrightness + delta).coerceIn(0.02f, 1f)
                                            brightnessFraction = next
                                            applyWindowBrightness(activity, next)
                                            showBrightnessHud = true
                                            showVolumeHud = false
                                        }
                                        ActiveDragMode.VOLUME -> {
                                            val delta = (-totalY / (size.height * 0.65f))
                                            val next = (startVolume + delta).coerceIn(0f, 1f)
                                            volumeFraction = next
                                            applyMediaVolume(context, next)
                                            showVolumeHud = true
                                            showBrightnessHud = false
                                        }
                                        ActiveDragMode.SEEK -> {
                                            val spanMs = 90_000L // full width drag ≈ ±90s scrub
                                            val deltaMs = ((totalX / size.width.coerceAtLeast(1)) * spanMs).roundToLong()
                                            val maxDur = state.durationMs.takeIf { it > 0L } ?: Long.MAX_VALUE
                                            val target = (startPosMs + deltaMs).coerceIn(0L, maxDur)
                                            seekPreviewDeltaMs = target - startPosMs
                                            seekPreviewTargetMs = target
                                        }
                                        ActiveDragMode.NONE -> Unit
                                    }
                                },
                                onDragEnd = {
                                    if (dragMode == ActiveDragMode.SEEK && state.durationMs > 0L) {
                                        onSeekTo(seekPreviewTargetMs)
                                        bumpInteraction()
                                    }
                                    dragMode = ActiveDragMode.NONE
                                },
                                onDragCancel = {
                                    dragMode = ActiveDragMode.NONE
                                }
                            )
                        }
                    }
            ) {
                // Double-Tap Radial Ripple + +/-10s Indicator
                doubleTapDir?.let { dir ->
                    val isForward = dir == SeekDirection.FORWARD
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(0.5f)
                            .align(if (isForward) Alignment.CenterEnd else Alignment.CenterStart),
                        contentAlignment = Alignment.Center
                    ) {
                        val rippleVal = doubleTapRippleProgress.value
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val center = if (isForward) {
                                Offset(size.width * 0.65f, size.height * 0.5f)
                            } else {
                                Offset(size.width * 0.35f, size.height * 0.5f)
                            }
                            drawCircle(
                                color = Color.White.copy(alpha = (1f - rippleVal) * 0.22f),
                                radius = size.minDimension * (0.25f + rippleVal * 0.55f),
                                center = center
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = Color.Black.copy(alpha = 0.72f),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f))
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = if (isForward) Icons.Rounded.FastForward else Icons.Rounded.FastRewind,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(22.dp)
                                )
                                Text(
                                    text = "${if (isForward) "+" else "-"}${doubleTapCumulativeSec}s",
                                    style = MonoTextStyles.playerTimer,
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }

            // 3. Floating Left Brightness Vertical Pill
            AnimatedVisibility(
                visible = showBrightnessHud && !isLocked,
                enter = fadeIn(tween(150)),
                exit = fadeOut(tween(250)),
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = 24.dp)
            ) {
                VerticalGesturePill(
                    icon = if (brightnessFraction < 0.35f) Icons.Rounded.BrightnessLow else Icons.Rounded.BrightnessHigh,
                    fraction = brightnessFraction,
                    accentColor = extColors.accentCyan,
                    testTag = "brightness_hud_pill"
                )
            }

            // 4. Floating Right Volume Vertical Pill
            AnimatedVisibility(
                visible = showVolumeHud && !isLocked,
                enter = fadeIn(tween(150)),
                exit = fadeOut(tween(250)),
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 24.dp)
            ) {
                VerticalGesturePill(
                    icon = if (volumeFraction <= 0.01f) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                    fraction = volumeFraction,
                    accentColor = MaterialTheme.colorScheme.primary,
                    testTag = "volume_hud_pill"
                )
            }

            // 5. Center Horizontal Swipe Seek Preview Pill
            AnimatedVisibility(
                visible = dragMode == ActiveDragMode.SEEK && !isLocked,
                enter = fadeIn(tween(100)),
                exit = fadeOut(tween(180)),
                modifier = Modifier.align(Alignment.Center)
            ) {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = Color.Black.copy(alpha = 0.80f),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)),
                    modifier = Modifier.testTag("horizontal_seek_preview")
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        val deltaSec = (seekPreviewDeltaMs / 1000L)
                        Text(
                            text = "${if (deltaSec >= 0) "+" else ""}${deltaSec}s",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "${formatPlaybackTimestamp(seekPreviewTargetMs)} / ${formatPlaybackTimestamp(state.durationMs)}",
                            style = MonoTextStyles.playerTimer,
                            color = Color.White
                        )
                    }
                }
            }

            // 6. Buffering Spinner or Error Overlay
            if (state.isBuffering && dragMode != ActiveDragMode.SEEK) {
                CircularProgressIndicator(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(44.dp),
                    color = MaterialTheme.colorScheme.primary,
                    strokeWidth = 3.dp
                )
            }

            state.errorMessage?.let { err ->
                Surface(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(horizontal = 28.dp),
                    shape = RoundedCornerShape(18.dp),
                    color = Color.Black.copy(alpha = 0.88f),
                    border = BorderStroke(1.dp, extColors.error.copy(alpha = 0.45f))
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("Playback Unavailable", style = MaterialTheme.typography.titleMedium, color = Color.White)
                        Text(err, style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.8f))
                    }
                }
            }

            // 7. Aspect Ratio brief HUD badge
            AnimatedVisibility(
                visible = showAspectBadge && !isLocked && controlsVisible,
                enter = fadeIn(tween(150)),
                exit = fadeOut(tween(250)),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = 64.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = Color.Black.copy(alpha = 0.72f),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f))
                ) {
                    Text(
                        text = "Aspect: ${state.aspectRatioMode.label}",
                        style = MonoTextStyles.badge,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
            }

            // 8. Screen Lock Floating Unlock Pill
            AnimatedVisibility(
                visible = isLocked && showUnlockPillBriefly,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 28.dp)
            ) {
                Surface(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(CircleShape)
                        .clickable {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            isLocked = false
                            controlsVisible = true
                            bumpInteraction()
                        }
                        .testTag("video_unlock_pill"),
                    shape = CircleShape,
                    color = Color.Black.copy(alpha = 0.82f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.65f))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.LockOpen,
                            contentDescription = "Unlock screen",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = "Tap to unlock",
                            style = MaterialTheme.typography.labelLarge,
                            color = Color.White
                        )
                    }
                }
            }

            // 9. Top & Bottom Control Overlays (Hidden when Locked or Controls Hidden)
            AnimatedVisibility(
                visible = controlsVisible && !isLocked,
                enter = fadeIn(tween(200)),
                exit = fadeOut(tween(220)),
                modifier = Modifier.fillMaxSize()
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    // Top Overlay Bar
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .align(Alignment.TopCenter)
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(Color.Black.copy(alpha = 0.82f), Color.Transparent)
                                )
                            )
                            .statusBarsPadding()
                            .displayCutoutPadding()
                            .padding(horizontal = 8.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onBack()
                            },
                            modifier = Modifier.testTag("video_back_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = "Back",
                                tint = Color.White
                            )
                        }

                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(horizontal = 6.dp)
                        ) {
                            Text(
                                text = state.currentItem?.title ?: "MediaX Video",
                                style = MaterialTheme.typography.titleMedium,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.testTag("video_player_title")
                            )
                            state.currentItem?.subtitle?.takeIf { it.isNotBlank() }?.let { sub ->
                                Text(
                                    text = sub,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color.White.copy(alpha = 0.72f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        IconButton(
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                isLocked = true
                                showUnlockPillBriefly = true
                                controlsVisible = false
                            },
                            modifier = Modifier.testTag("video_lock_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Lock,
                                contentDescription = "Lock screen",
                                tint = Color.White
                            )
                        }

                        IconButton(
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                activity?.let { act ->
                                    val isCurrentlyLandscape =
                                        act.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
                                    if (isCurrentlyLandscape || isLandscapeLocked) {
                                        act.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                                        isLandscapeLocked = false
                                    } else {
                                        act.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                                        isLandscapeLocked = true
                                    }
                                }
                                bumpInteraction()
                            },
                            modifier = Modifier.testTag("video_rotate_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ScreenRotation,
                                contentDescription = "Rotate screen",
                                tint = Color.White
                            )
                        }

                        IconButton(
                            onClick = {
                                bumpInteraction()
                                showMoreSheet = true
                            },
                            modifier = Modifier.testTag("video_more_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.MoreVert,
                                contentDescription = "More options",
                                tint = Color.White
                            )
                        }
                    }

                    // Bottom Overlay Bar
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .align(Alignment.BottomCenter)
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.88f))
                                )
                            )
                            .navigationBarsPadding()
                            .displayCutoutPadding()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        MediaXSeekBar(
                            positionMs = state.positionMs,
                            durationMs = state.durationMs,
                            bufferedPositionMs = state.bufferedPositionMs,
                            showRemainingTime = showRemainingTime,
                            onToggleRemainingTime = {
                                showRemainingTime = !showRemainingTime
                                bumpInteraction()
                            },
                            onSeekTo = { pos ->
                                onSeekTo(pos)
                                bumpInteraction()
                            },
                            onScrubStateChanged = { scrubbing ->
                                isScrubbing = scrubbing
                                bumpInteraction()
                            },
                            timestampColor = Color.White,
                            accentColor = MaterialTheme.colorScheme.primary
                        )

                        // Bottom Control Row: Tracks, Previous, Large Play/Pause, Next, Aspect Ratio
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(
                                onClick = {
                                    bumpInteraction()
                                    showTrackSheet = true
                                },
                                modifier = Modifier.testTag("video_tracks_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Subtitles,
                                    contentDescription = "Subtitles and Audio Tracks",
                                    tint = Color.White
                                )
                            }

                            IconButton(
                                onClick = {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onSkipPrevious()
                                    bumpInteraction()
                                },
                                enabled = state.hasPrevious,
                                modifier = Modifier.testTag("video_prev_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.SkipPrevious,
                                    contentDescription = "Previous video",
                                    tint = if (state.hasPrevious) Color.White else Color.White.copy(alpha = 0.35f),
                                    modifier = Modifier.size(30.dp)
                                )
                            }

                            Surface(
                                modifier = Modifier
                                    .size(58.dp)
                                    .clip(CircleShape)
                                    .clickable {
                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                        onTogglePlayPause()
                                        bumpInteraction()
                                    }
                                    .testTag("video_play_pause_button"),
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = when {
                                            state.hasEnded -> Icons.Rounded.Refresh
                                            state.isPlaying -> Icons.Rounded.Pause
                                            else -> Icons.Rounded.PlayArrow
                                        },
                                        contentDescription = if (state.isPlaying) "Pause" else "Play",
                                        modifier = Modifier.size(32.dp)
                                    )
                                }
                            }

                            IconButton(
                                onClick = {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onSkipNext()
                                    bumpInteraction()
                                },
                                enabled = state.hasNext,
                                modifier = Modifier.testTag("video_next_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.SkipNext,
                                    contentDescription = "Next video",
                                    tint = if (state.hasNext) Color.White else Color.White.copy(alpha = 0.35f),
                                    modifier = Modifier.size(30.dp)
                                )
                            }

                            Surface(
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .clip(CircleShape)
                                    .clickable {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onCycleAspectRatio()
                                        bumpInteraction()
                                    }
                                    .testTag("video_aspect_ratio_button"),
                                shape = CircleShape,
                                color = Color.White.copy(alpha = 0.12f),
                                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.18f))
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.AspectRatio,
                                        contentDescription = "Aspect ratio: ${state.aspectRatioMode.label}",
                                        tint = Color.White,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = state.aspectRatioMode.label,
                                        style = MonoTextStyles.badge,
                                        color = Color.White
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showMoreSheet) {
        PlaybackMoreOptionsSheet(
            state = state,
            showVideoSpecificOptions = true,
            onSelectSpeed = onSelectSpeed,
            onSetSleepTimer = onSetSleepTimer,
            onAdjustAudioDelay = onAdjustAudioDelay,
            onResetAudioDelay = onResetAudioDelay,
            onAdjustSubtitleDelay = onAdjustSubtitleDelay,
            onResetSubtitleDelay = onResetSubtitleDelay,
            onEnterPip = {
                enterPipMode(activity, state.videoWidth, state.videoHeight)
            },
            onDismiss = {
                showMoreSheet = false
                bumpInteraction()
            }
        )
    }

    if (showTrackSheet) {
        TrackSelectionSheet(
            audioTracks = state.audioTracks,
            subtitleTracks = state.subtitleTracks,
            subtitlesDisabled = state.subtitlesDisabled,
            onSelectAudio = onSelectAudioTrack,
            onSelectSubtitle = onSelectSubtitleTrack,
            onDismiss = {
                showTrackSheet = false
                bumpInteraction()
            }
        )
    }
}

@Composable
private fun VerticalGesturePill(
    icon: ImageVector,
    fraction: Float,
    accentColor: Color,
    testTag: String
) {
    val pct = (fraction * 100f).roundToInt().coerceIn(0, 100)
    Surface(
        modifier = Modifier.testTag(testTag),
        shape = RoundedCornerShape(24.dp),
        color = Color.Black.copy(alpha = 0.78f),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f))
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(20.dp)
            )
            Box(
                modifier = Modifier
                    .width(6.dp)
                    .height(110.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.22f)),
                contentAlignment = Alignment.BottomCenter
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .fillMaxHeight(fraction.coerceIn(0f, 1f))
                        .clip(CircleShape)
                        .background(accentColor)
                )
            }
            Text(
                text = "$pct%",
                style = MonoTextStyles.playerTimer,
                color = Color.White
            )
        }
    }
}

@Composable
private fun rememberIsInPipMode(activity: ComponentActivity?): Boolean {
    if (activity == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false
    var inPip by remember { mutableStateOf(activity.isInPictureInPictureMode) }
    DisposableEffect(activity) {
        val listener = Consumer<androidx.core.app.PictureInPictureModeChangedInfo> { info ->
            inPip = info.isInPictureInPictureMode
        }
        activity.addOnPictureInPictureModeChangedListener(listener)
        onDispose {
            activity.removeOnPictureInPictureModeChangedListener(listener)
        }
    }
    return inPip
}

private fun enterPipMode(activity: Activity?, videoWidth: Int, videoHeight: Int) {
    if (activity == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
    val builder = PictureInPictureParams.Builder()
    if (videoWidth > 0 && videoHeight > 0) {
        val clampedRatio = (videoWidth.toFloat() / videoHeight.toFloat()).coerceIn(0.45f, 2.35f)
        val scaledW = (clampedRatio * 1000).roundToInt()
        builder.setAspectRatio(Rational(scaledW, 1000))
    } else {
        builder.setAspectRatio(Rational(16, 9))
    }
    runCatching { activity.enterPictureInPictureMode(builder.build()) }
}

private fun readInitialBrightness(activity: Activity?, context: Context): Float {
    val winBrightness = activity?.window?.attributes?.screenBrightness ?: -1f
    if (winBrightness in 0f..1f) return winBrightness
    val sysVal = runCatching {
        Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128)
    }.getOrDefault(128)
    return (sysVal / 255f).coerceIn(0.05f, 1f)
}

private fun applyWindowBrightness(activity: Activity?, fraction: Float) {
    val win = activity?.window ?: return
    val attrs = win.attributes
    attrs.screenBrightness = fraction.coerceIn(0.01f, 1f)
    win.attributes = attrs
}

private fun readInitialVolume(context: Context): Float {
    val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return 0.5f
    val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
    val cur = am.getStreamVolume(AudioManager.STREAM_MUSIC)
    return (cur.toFloat() / max.toFloat()).coerceIn(0f, 1f)
}

private fun applyMediaVolume(context: Context, fraction: Float) {
    val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
    val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
    val target = (fraction * max).roundToInt().coerceIn(0, max)
    runCatching { am.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0) }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
