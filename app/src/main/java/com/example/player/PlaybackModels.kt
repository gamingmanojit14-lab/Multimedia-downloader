package com.example.player

import java.util.Locale

data class PlayableMediaItem(
    val id: String,
    val title: String,
    val subtitle: String,
    val mediaUri: String,
    val artworkUri: String? = null,
    val isVideo: Boolean = true,
    val durationMs: Long = 0L
)

enum class AspectRatioMode(val label: String) {
    FIT("Fit"),
    FILL("Fill"),
    ZOOM("Zoom"),
    RATIO_16_9("16:9"),
    ORIGINAL("Original");

    fun next(): AspectRatioMode {
        val all = entries
        return all[(ordinal + 1) % all.size]
    }
}

enum class RepeatModeOption(val label: String) {
    OFF("Off"),
    ALL("All"),
    ONE("One");

    fun next(): RepeatModeOption = when (this) {
        OFF -> ALL
        ALL -> ONE
        ONE -> OFF
    }
}

data class PlayerAudioTrack(
    val id: String,
    val label: String,
    val language: String?,
    val groupIndex: Int,
    val trackIndex: Int,
    val isSelected: Boolean,
    val isSupported: Boolean
)

data class PlayerSubtitleTrack(
    val id: String,
    val label: String,
    val language: String?,
    val groupIndex: Int,
    val trackIndex: Int,
    val isSelected: Boolean,
    val isSupported: Boolean
)

data class PlayerUiState(
    val queue: List<PlayableMediaItem> = emptyList(),
    val currentIndex: Int = 0,
    val currentItem: PlayableMediaItem? = null,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val hasEnded: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val bufferedPositionMs: Long = 0L,
    val playbackSpeed: Float = 1.0f,
    val aspectRatioMode: AspectRatioMode = AspectRatioMode.FIT,
    val repeatMode: RepeatModeOption = RepeatModeOption.OFF,
    val isShuffleEnabled: Boolean = false,
    val sleepTimerRemainingMs: Long? = null,
    val audioDelayMs: Long = 0L,
    val subtitleDelayMs: Long = 0L,
    val audioTracks: List<PlayerAudioTrack> = emptyList(),
    val subtitleTracks: List<PlayerSubtitleTrack> = emptyList(),
    val subtitlesDisabled: Boolean = false,
    val videoWidth: Int = 0,
    val videoHeight: Int = 0,
    val errorMessage: String? = null
) {
    val hasActiveMedia: Boolean get() = currentItem != null
    val hasNext: Boolean get() = queue.size > 1 && (currentIndex < queue.lastIndex || repeatMode == RepeatModeOption.ALL)
    val hasPrevious: Boolean get() = queue.size > 1 || positionMs > 3000L
    val progressFraction: Float
        get() = if (durationMs > 0L) (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f
}

fun formatPlaybackTimestamp(ms: Long): String {
    val safeMs = ms.coerceAtLeast(0L)
    val totalSeconds = safeMs / 1000L
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%02d:%02d", minutes, seconds)
    }
}

fun formatRemainingTimestamp(positionMs: Long, durationMs: Long): String {
    if (durationMs <= 0L) return "-00:00"
    val remaining = (durationMs - positionMs).coerceAtLeast(0L)
    return "-${formatPlaybackTimestamp(remaining)}"
}

fun isAudioCategoryOrFormat(categoryOrFormat: String): Boolean {
    return categoryOrFormat.uppercase(Locale.US) in setOf(
        "AUDIO", "MP3", "M4A", "AAC", "OPUS", "FLAC", "WAV", "OGG"
    )
}
