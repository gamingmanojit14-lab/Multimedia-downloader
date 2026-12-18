package com.example.domain.media

import com.example.data.local.entity.MediaFormatEntity

enum class StreamMode {
    VIDEO_AUDIO,
    VIDEO_ONLY,
    AUDIO_ONLY
}

data class ResolutionChoiceResult(
    val requestedLabel: String,
    val exactMatch: MediaFormatEntity?,
    val isAvailable: Boolean,
    val closestAlternative: MediaFormatEntity?,
    val warningMessage: String?
)

object ResolutionSelectorLogic {

    val standardResolutions = listOf(
        "144p", "240p", "360p", "480p", "540p",
        "720p HD", "1080p FHD", "1440p 2K", "2160p 4K", "Best"
    )

    val videoContainers = listOf("MP4", "MKV", "WEBM", "MOV", "TS")
    val audioContainers = listOf("MP3", "AAC", "M4A", "FLAC", "WAV", "OPUS", "OGG")
    val videoCodecs = listOf("Auto", "H.264", "H.265/HEVC", "VP9", "AV1")
    val audioCodecs = listOf("Auto", "AAC", "Opus", "MP3", "FLAC", "Vorbis")

    /**
     * Strictly resolves a requested resolution against actual available formats.
     * NEVER silently substitutes a lower resolution (e.g., 720p when 1080p is requested).
     */
    fun resolveSelection(
        requestedLabel: String,
        availableFormats: List<MediaFormatEntity>,
        streamMode: StreamMode
    ): ResolutionChoiceResult {
        val filtered = when (streamMode) {
            StreamMode.AUDIO_ONLY -> availableFormats.filter { it.isAudioOnly || !it.audioCodec.isNullOrBlank() }
            StreamMode.VIDEO_ONLY -> availableFormats.filter { !it.isAudioOnly }
            StreamMode.VIDEO_AUDIO -> availableFormats.filter { !it.isAudioOnly }
        }.ifEmpty { availableFormats }

        if (filtered.isEmpty()) {
            return ResolutionChoiceResult(
                requestedLabel = requestedLabel,
                exactMatch = null,
                isAvailable = false,
                closestAlternative = null,
                warningMessage = "No downloadable formats detected for this media item."
            )
        }

        if (requestedLabel == "Best" || requestedLabel == "Original") {
            val best = filtered.maxByOrNull { it.height ?: 0 } ?: filtered.first()
            return ResolutionChoiceResult(
                requestedLabel = requestedLabel,
                exactMatch = best,
                isAvailable = true,
                closestAlternative = null,
                warningMessage = null
            )
        }

        if (requestedLabel == "Audio Only" || streamMode == StreamMode.AUDIO_ONLY) {
            val audioFmt = availableFormats.firstOrNull { it.isAudioOnly } ?: filtered.first()
            return ResolutionChoiceResult(
                requestedLabel = "Audio Only",
                exactMatch = audioFmt,
                isAvailable = true,
                closestAlternative = null,
                warningMessage = null
            )
        }

        val requestedHeight = extractHeight(requestedLabel)
        val exact = filtered.firstOrNull { fmt ->
            fmt.resolutionLabel.equals(requestedLabel, ignoreCase = true) ||
                (requestedHeight != null && fmt.height == requestedHeight)
        }

        if (exact != null) {
            return ResolutionChoiceResult(
                requestedLabel = requestedLabel,
                exactMatch = exact,
                isAvailable = true,
                closestAlternative = null,
                warningMessage = null
            )
        }

        val closest = if (requestedHeight != null) {
            filtered.minByOrNull { kotlin.math.abs((it.height ?: 0) - requestedHeight) }
        } else {
            filtered.firstOrNull()
        }

        val altLabel = closest?.resolutionLabel ?: "Best"
        return ResolutionChoiceResult(
            requestedLabel = requestedLabel,
            exactMatch = null,
            isAvailable = false,
            closestAlternative = closest,
            warningMessage = "$requestedLabel unavailable for this source. Closest available: $altLabel."
        )
    }

    fun isResolutionSupported(label: String, availableFormats: List<MediaFormatEntity>): Boolean {
        if (label == "Best" || label == "Original") return availableFormats.isNotEmpty()
        val targetH = extractHeight(label)
        return availableFormats.any { fmt ->
            fmt.resolutionLabel.equals(label, ignoreCase = true) ||
                (targetH != null && fmt.height == targetH)
        }
    }

    fun extractHeight(label: String): Int? {
        val match = Regex("""(\d{3,4})p""").find(label)
        return match?.groupValues?.getOrNull(1)?.toIntOrNull()
    }
}
