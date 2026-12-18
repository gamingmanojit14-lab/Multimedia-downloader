package com.example.player

import android.content.Context
import android.net.Uri
import android.os.Environment
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.example.core.termux.TermuxConstants
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale

class MediaXPlaybackController(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _uiState = MutableStateFlow(PlayerUiState())
    val uiState: StateFlow<PlayerUiState> = _uiState.asStateFlow()

    private var exoPlayer: ExoPlayer? = null
    private var positionTickerJob: Job? = null
    private var sleepTimerJob: Job? = null

    val player: Player?
        get() = exoPlayer

    @OptIn(UnstableApi::class)
    fun ensurePlayer(): ExoPlayer {
        exoPlayer?.let { return it }
        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()

        val created = ExoPlayer.Builder(context.applicationContext)
            .setAudioAttributes(audioAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            .setSeekBackIncrementMs(10_000L)
            .setSeekForwardIncrementMs(10_000L)
            .build()

        created.addListener(playerListener)
        exoPlayer = created
        return created
    }

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _uiState.update { it.copy(isPlaying = isPlaying) }
            if (isPlaying) startPositionTicker() else stopPositionTicker()
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            val player = exoPlayer ?: return
            _uiState.update {
                it.copy(
                    isBuffering = playbackState == Player.STATE_BUFFERING,
                    hasEnded = playbackState == Player.STATE_ENDED,
                    durationMs = player.duration.takeIf { d -> d != C.TIME_UNSET && d > 0L }
                        ?: it.currentItem?.durationMs ?: 0L,
                    positionMs = player.currentPosition.coerceAtLeast(0L),
                    bufferedPositionMs = player.bufferedPosition.coerceAtLeast(0L)
                )
            }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val player = exoPlayer ?: return
            val idx = player.currentMediaItemIndex
            _uiState.update { st ->
                val active = st.queue.getOrNull(idx) ?: st.currentItem
                st.copy(
                    currentIndex = idx.coerceAtLeast(0),
                    currentItem = active,
                    durationMs = player.duration.takeIf { d -> d != C.TIME_UNSET && d > 0L }
                        ?: active?.durationMs ?: 0L,
                    positionMs = 0L,
                    errorMessage = null
                )
            }
        }

        override fun onTracksChanged(tracks: Tracks) {
            updateTrackLists(tracks)
        }

        override fun onVideoSizeChanged(videoSize: VideoSize) {
            _uiState.update {
                it.copy(
                    videoWidth = videoSize.width,
                    videoHeight = videoSize.height
                )
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            _uiState.update {
                it.copy(
                    isPlaying = false,
                    isBuffering = false,
                    errorMessage = error.localizedMessage ?: "Unable to play this media file."
                )
            }
        }
    }

    fun playSingle(item: PlayableMediaItem) {
        playQueue(listOf(item), 0)
    }

    fun playQueue(items: List<PlayableMediaItem>, startIndex: Int = 0) {
        if (items.isEmpty()) return
        val safeIdx = startIndex.coerceIn(0, items.lastIndex)
        val target = items[safeIdx]

        if (target.mediaUri.startsWith(TermuxConstants.MEDIAX_TERMUX_VAULT_DIR)) {
            _uiState.update {
                it.copy(
                    queue = items,
                    currentIndex = safeIdx,
                    currentItem = target,
                    isPlaying = false,
                    errorMessage = "Stored in Termux private vault. Tap 'Save to Gallery' in Downloads/Library first to play it inside MediaX."
                )
            }
            return
        }

        val resolvedList = items.mapNotNull { item ->
            val uri = resolvePlayableUri(item.mediaUri) ?: return@mapNotNull null
            item to MediaItem.Builder()
                .setMediaId(item.id)
                .setUri(uri)
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle(item.title)
                        .setArtist(item.subtitle)
                        .setArtworkUri(item.artworkUri?.let { runCatching { Uri.parse(it) }.getOrNull() })
                        .build()
                )
                .build()
        }

        if (resolvedList.isEmpty()) {
            _uiState.update {
                it.copy(
                    queue = items,
                    currentIndex = safeIdx,
                    currentItem = target,
                    isPlaying = false,
                    errorMessage = "Media file path could not be found on this device."
                )
            }
            return
        }

        val p = ensurePlayer()
        val mediaItems = resolvedList.map { it.second }
        val targetItems = resolvedList.map { it.first }
        val resolvedStartIdx = targetItems.indexOfFirst { it.id == target.id }.takeIf { it >= 0 } ?: 0

        val activeItem = targetItems[resolvedStartIdx]
        val contentType = if (activeItem.isVideo) C.AUDIO_CONTENT_TYPE_MOVIE else C.AUDIO_CONTENT_TYPE_MUSIC
        p.setAudioAttributes(
            AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(contentType).build(),
            true
        )

        p.setMediaItems(mediaItems, resolvedStartIdx, 0L)
        p.prepare()
        p.playWhenReady = true

        _uiState.update {
            it.copy(
                queue = targetItems,
                currentIndex = resolvedStartIdx,
                currentItem = activeItem,
                positionMs = 0L,
                durationMs = activeItem.durationMs,
                errorMessage = null,
                hasEnded = false
            )
        }
    }

    fun playQueueIndex(index: Int) {
        val st = _uiState.value
        val item = st.queue.getOrNull(index) ?: return
        val p = exoPlayer ?: return
        if (index < p.mediaItemCount) {
            p.seekToDefaultPosition(index)
            p.playWhenReady = true
            _uiState.update { it.copy(currentIndex = index, currentItem = item, errorMessage = null) }
        } else {
            playQueue(st.queue, index)
        }
    }

    fun togglePlayPause() {
        val p = exoPlayer ?: return
        if (p.playbackState == Player.STATE_ENDED) {
            p.seekTo(0L)
            p.playWhenReady = true
        } else if (p.isPlaying) {
            p.pause()
        } else {
            p.play()
        }
    }

    fun play() {
        exoPlayer?.play()
    }

    fun pause() {
        exoPlayer?.pause()
    }

    fun seekTo(positionMs: Long) {
        val p = exoPlayer ?: return
        val maxDur = p.duration.takeIf { it != C.TIME_UNSET && it > 0L } ?: Long.MAX_VALUE
        val clamped = positionMs.coerceIn(0L, maxDur)
        p.seekTo(clamped)
        _uiState.update { it.copy(positionMs = clamped) }
    }

    fun seekBy(deltaMs: Long) {
        val p = exoPlayer ?: return
        seekTo(p.currentPosition + deltaMs)
    }

    fun skipToNext() {
        val p = exoPlayer ?: return
        if (p.hasNextMediaItem()) {
            p.seekToNextMediaItem()
            p.playWhenReady = true
        } else if (_uiState.value.queue.size > 1) {
            p.seekToDefaultPosition(0)
            p.playWhenReady = true
        }
    }

    fun skipToPrevious() {
        val p = exoPlayer ?: return
        if (p.currentPosition > 3000L || !p.hasPreviousMediaItem()) {
            p.seekTo(0L)
            _uiState.update { it.copy(positionMs = 0L) }
        } else {
            p.seekToPreviousMediaItem()
            p.playWhenReady = true
        }
    }

    fun setPlaybackSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.5f, 2.0f)
        exoPlayer?.playbackParameters = PlaybackParameters(clamped)
        _uiState.update { it.copy(playbackSpeed = clamped) }
    }

    fun cycleAspectRatioMode() {
        _uiState.update { it.copy(aspectRatioMode = it.aspectRatioMode.next()) }
    }

    fun setAspectRatioMode(mode: AspectRatioMode) {
        _uiState.update { it.copy(aspectRatioMode = mode) }
    }

    fun toggleShuffle() {
        val next = !_uiState.value.isShuffleEnabled
        exoPlayer?.shuffleModeEnabled = next
        _uiState.update { it.copy(isShuffleEnabled = next) }
    }

    fun cycleRepeatMode() {
        val next = _uiState.value.repeatMode.next()
        exoPlayer?.repeatMode = when (next) {
            RepeatModeOption.OFF -> Player.REPEAT_MODE_OFF
            RepeatModeOption.ALL -> Player.REPEAT_MODE_ALL
            RepeatModeOption.ONE -> Player.REPEAT_MODE_ONE
        }
        _uiState.update { it.copy(repeatMode = next) }
    }

    fun setSleepTimer(minutes: Int?) {
        sleepTimerJob?.cancel()
        if (minutes == null || minutes <= 0) {
            _uiState.update { it.copy(sleepTimerRemainingMs = null) }
            return
        }
        val totalMs = minutes * 60_000L
        _uiState.update { it.copy(sleepTimerRemainingMs = totalMs) }
        sleepTimerJob = scope.launch {
            var remaining = totalMs
            while (isActive && remaining > 0L) {
                delay(1000L)
                remaining = (remaining - 1000L).coerceAtLeast(0L)
                _uiState.update { it.copy(sleepTimerRemainingMs = if (remaining > 0L) remaining else null) }
            }
            if (remaining <= 0L) {
                exoPlayer?.pause()
            }
        }
    }

    fun adjustAudioDelay(deltaMs: Long) {
        _uiState.update { it.copy(audioDelayMs = (it.audioDelayMs + deltaMs).coerceIn(-5000L, 5000L)) }
    }

    fun resetAudioDelay() {
        _uiState.update { it.copy(audioDelayMs = 0L) }
    }

    fun adjustSubtitleDelay(deltaMs: Long) {
        _uiState.update { it.copy(subtitleDelayMs = (it.subtitleDelayMs + deltaMs).coerceIn(-5000L, 5000L)) }
    }

    fun resetSubtitleDelay() {
        _uiState.update { it.copy(subtitleDelayMs = 0L) }
    }

    fun selectAudioTrack(track: PlayerAudioTrack) {
        val p = exoPlayer ?: return
        val group = p.currentTracks.groups.getOrNull(track.groupIndex) ?: return
        p.trackSelectionParameters = p.trackSelectionParameters
            .buildUpon()
            .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, listOf(track.trackIndex)))
            .build()
    }

    fun selectSubtitleTrack(track: PlayerSubtitleTrack?) {
        val p = exoPlayer ?: return
        val builder = p.trackSelectionParameters.buildUpon()
        if (track == null) {
            builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            _uiState.update { it.copy(subtitlesDisabled = true) }
        } else {
            val group = p.currentTracks.groups.getOrNull(track.groupIndex) ?: return
            builder
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, listOf(track.trackIndex)))
            _uiState.update { it.copy(subtitlesDisabled = false) }
        }
        p.trackSelectionParameters = builder.build()
    }

    fun stopAndClear() {
        stopPositionTicker()
        sleepTimerJob?.cancel()
        exoPlayer?.stop()
        exoPlayer?.clearMediaItems()
        _uiState.value = PlayerUiState()
    }

    fun release() {
        stopPositionTicker()
        sleepTimerJob?.cancel()
        exoPlayer?.removeListener(playerListener)
        exoPlayer?.release()
        exoPlayer = null
    }

    private fun startPositionTicker() {
        positionTickerJob?.cancel()
        positionTickerJob = scope.launch {
            while (isActive) {
                val p = exoPlayer
                if (p != null) {
                    val dur = p.duration.takeIf { d -> d != C.TIME_UNSET && d > 0L }
                        ?: _uiState.value.currentItem?.durationMs ?: 0L
                    _uiState.update {
                        it.copy(
                            positionMs = p.currentPosition.coerceAtLeast(0L),
                            durationMs = dur,
                            bufferedPositionMs = p.bufferedPosition.coerceAtLeast(0L)
                        )
                    }
                }
                delay(250L)
            }
        }
    }

    private fun stopPositionTicker() {
        positionTickerJob?.cancel()
        positionTickerJob = null
    }

    private fun updateTrackLists(tracks: Tracks) {
        val audioList = mutableListOf<PlayerAudioTrack>()
        val subList = mutableListOf<PlayerSubtitleTrack>()
        val subDisabled = exoPlayer?.trackSelectionParameters?.disabledTrackTypes?.contains(C.TRACK_TYPE_TEXT) == true

        tracks.groups.forEachIndexed { gIdx, group ->
            when (group.type) {
                C.TRACK_TYPE_AUDIO -> {
                    for (tIdx in 0 until group.length) {
                        val fmt = group.getTrackFormat(tIdx)
                        val langName = fmt.language?.let { Locale.forLanguageTag(it).displayLanguage }
                            ?.takeIf { it.isNotBlank() }
                        val label = fmt.label?.takeIf { it.isNotBlank() }
                            ?: langName
                            ?: "Audio Track ${audioList.size + 1}"
                        val bitrateSuffix = fmt.bitrate.takeIf { it > 0 }?.let { " • ${it / 1000}kbps" }.orEmpty()
                        audioList.add(
                            PlayerAudioTrack(
                                id = "${gIdx}_$tIdx",
                                label = "$label$bitrateSuffix",
                                language = fmt.language,
                                groupIndex = gIdx,
                                trackIndex = tIdx,
                                isSelected = group.isTrackSelected(tIdx),
                                isSupported = group.isTrackSupported(tIdx)
                            )
                        )
                    }
                }
                C.TRACK_TYPE_TEXT -> {
                    for (tIdx in 0 until group.length) {
                        val fmt = group.getTrackFormat(tIdx)
                        val langName = fmt.language?.let { Locale.forLanguageTag(it).displayLanguage }
                            ?.takeIf { it.isNotBlank() }
                        val label = fmt.label?.takeIf { it.isNotBlank() }
                            ?: langName
                            ?: "Subtitle ${subList.size + 1}"
                        subList.add(
                            PlayerSubtitleTrack(
                                id = "${gIdx}_$tIdx",
                                label = label,
                                language = fmt.language,
                                groupIndex = gIdx,
                                trackIndex = tIdx,
                                isSelected = !subDisabled && group.isTrackSelected(tIdx),
                                isSupported = group.isTrackSupported(tIdx)
                            )
                        )
                    }
                }
            }
        }

        _uiState.update {
            it.copy(
                audioTracks = audioList,
                subtitleTracks = subList,
                subtitlesDisabled = subDisabled
            )
        }
    }

    private fun resolvePlayableUri(raw: String): Uri? {
        if (raw.isBlank()) return null
        if (raw.startsWith("http://") || raw.startsWith("https://") ||
            raw.startsWith("content://") || raw.startsWith("file://")
        ) {
            return Uri.parse(raw)
        }
        val prefix = "${TermuxConstants.TERMUX_HOME_DIR_PATH}/storage/shared/"
        val resolvedFile = if (raw.startsWith(prefix)) {
            @Suppress("DEPRECATION")
            File(Environment.getExternalStorageDirectory(), raw.removePrefix(prefix))
        } else {
            File(raw)
        }
        return if (resolvedFile.exists()) Uri.fromFile(resolvedFile) else Uri.fromFile(resolvedFile)
    }
}
