package com.example.domain.media

import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.StringReader
import java.net.URI

data class ParsedFormatVariant(
    val streamUrl: String,
    val resolutionLabel: String,
    val width: Int?,
    val height: Int?,
    val container: String,
    val videoCodec: String?,
    val audioCodec: String?,
    val fps: Int?,
    val bitrateBps: Long?,
    val audioBitrateKbps: Int?,
    val estimatedSizeBytes: Long?,
    val isVideoOnly: Boolean,
    val isAudioOnly: Boolean,
    val companionAudioUrl: String? = null
)

data class ParsedManifestResult(
    val variants: List<ParsedFormatVariant>,
    val segmentUrls: List<String> = emptyList(),
    val initSegmentUrl: String? = null,
    val isLiveStream: Boolean = false,
    val hasDrmOrEncryption: Boolean = false,
    val drmDescription: String? = null,
    val durationSeconds: Long? = null
)

object ManifestParser {

    fun parseHlsPlaylist(playlistUrl: String, content: String): ParsedManifestResult {
        val lines = content.lines().map { it.trim() }
        if (lines.none { it.startsWith("#EXTM3U") }) {
            return ParsedManifestResult(variants = emptyList())
        }

        // Check for DRM / encryption keys
        val keyLine = lines.firstOrNull { it.startsWith("#EXT-X-KEY:") }
        if (keyLine != null && !keyLine.contains("METHOD=NONE", ignoreCase = true)) {
            return ParsedManifestResult(
                variants = emptyList(),
                hasDrmOrEncryption = true,
                drmDescription = "Encrypted or DRM-protected HLS stream ($keyLine). MediaX does not bypass encrypted media protections."
            )
        }

        val isMaster = lines.any { it.startsWith("#EXT-X-STREAM-INF:") }
        if (isMaster) {
            return parseHlsMaster(playlistUrl, lines)
        } else {
            return parseHlsMediaPlaylist(playlistUrl, lines)
        }
    }

    private fun parseHlsMaster(masterUrl: String, lines: List<String>): ParsedManifestResult {
        val audioGroups = mutableMapOf<String, String>()
        for (line in lines) {
            if (line.startsWith("#EXT-X-MEDIA:") && line.contains("TYPE=AUDIO")) {
                val groupId = extractAttribute(line, "GROUP-ID")
                val uri = extractAttribute(line, "URI")
                if (groupId != null && uri != null) {
                    audioGroups[groupId] = resolveRelativeUrl(masterUrl, uri)
                }
            }
        }

        val variants = mutableListOf<ParsedFormatVariant>()
        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            if (line.startsWith("#EXT-X-STREAM-INF:")) {
                val nextUrlLine = lines.drop(i + 1).firstOrNull { it.isNotBlank() && !it.startsWith("#") }
                if (nextUrlLine != null) {
                    val streamUrl = resolveRelativeUrl(masterUrl, nextUrlLine)
                    val res = extractAttribute(line, "RESOLUTION")
                    val (w, h) = parseDimensions(res)
                    val bw = extractAttribute(line, "BANDWIDTH")?.toLongOrNull()
                    val fps = extractAttribute(line, "FRAME-RATE")?.toDoubleOrNull()?.toInt()
                    val codecs = extractAttribute(line, "CODECS")
                    val audioGroup = extractAttribute(line, "AUDIO")
                    val companionAudio = audioGroup?.let { audioGroups[it] }
                    val (vCodec, aCodec) = splitCodecs(codecs)
                    val label = resolutionLabelFromHeight(h, w)
                    variants.add(
                        ParsedFormatVariant(
                            streamUrl = streamUrl,
                            resolutionLabel = label,
                            width = w,
                            height = h,
                            container = "TS",
                            videoCodec = vCodec,
                            audioCodec = aCodec ?: if (companionAudio != null) "AAC" else null,
                            fps = fps,
                            bitrateBps = bw,
                            audioBitrateKbps = if (aCodec != null || companionAudio != null) 128 else null,
                            estimatedSizeBytes = null,
                            isVideoOnly = companionAudio != null && aCodec == null,
                            isAudioOnly = false,
                            companionAudioUrl = companionAudio
                        )
                    )
                }
            }
            i++
        }

        // Add audio-only option if companion audio playlists exist
        audioGroups.values.firstOrNull()?.let { audioUrl ->
            variants.add(
                ParsedFormatVariant(
                    streamUrl = audioUrl,
                    resolutionLabel = "Audio Only",
                    width = null,
                    height = null,
                    container = "AAC",
                    videoCodec = null,
                    audioCodec = "AAC",
                    fps = null,
                    bitrateBps = 128_000L,
                    audioBitrateKbps = 128,
                    estimatedSizeBytes = null,
                    isVideoOnly = false,
                    isAudioOnly = true
                )
            )
        }

        return ParsedManifestResult(
            variants = variants.distinctBy { "${it.resolutionLabel}_${it.streamUrl}" }
                .sortedByDescending { it.height ?: 0 },
            isLiveStream = false
        )
    }

    private fun parseHlsMediaPlaylist(playlistUrl: String, lines: List<String>): ParsedManifestResult {
        val segments = mutableListOf<String>()
        var totalDuration = 0.0
        var initSegment: String? = null
        val isLive = lines.none { it.startsWith("#EXT-X-ENDLIST") }

        for (i in lines.indices) {
            val line = lines[i]
            if (line.startsWith("#EXT-X-MAP:")) {
                extractAttribute(line, "URI")?.let {
                    initSegment = resolveRelativeUrl(playlistUrl, it)
                }
            } else if (line.startsWith("#EXTINF:")) {
                val dur = line.removePrefix("#EXTINF:").substringBefore(",").toDoubleOrNull() ?: 0.0
                totalDuration += dur
            } else if (line.isNotBlank() && !line.startsWith("#")) {
                segments.add(resolveRelativeUrl(playlistUrl, line))
            }
        }

        val variant = ParsedFormatVariant(
            streamUrl = playlistUrl,
            resolutionLabel = if (isLive) "Live Stream" else "Best",
            width = null,
            height = null,
            container = if (initSegment != null) "MP4" else "TS",
            videoCodec = "H.264",
            audioCodec = "AAC",
            fps = null,
            bitrateBps = null,
            audioBitrateKbps = null,
            estimatedSizeBytes = null,
            isVideoOnly = false,
            isAudioOnly = false
        )

        return ParsedManifestResult(
            variants = listOf(variant),
            segmentUrls = segments,
            initSegmentUrl = initSegment,
            isLiveStream = isLive,
            durationSeconds = totalDuration.toLong().takeIf { it > 0 }
        )
    }

    fun parseDashMpd(mpdUrl: String, xmlContent: String): ParsedManifestResult {
        val variants = mutableListOf<ParsedFormatVariant>()
        var hasDrm = false
        var isLive = false
        var durationSeconds: Long? = null

        try {
            val factory = javax.xml.parsers.DocumentBuilderFactory.newInstance()
            factory.isNamespaceAware = false
            val doc = factory.newDocumentBuilder().parse(org.xml.sax.InputSource(StringReader(xmlContent)))
            val mpdEl = doc.documentElement
            if (mpdEl != null && mpdEl.tagName.endsWith("MPD")) {
                isLive = mpdEl.getAttribute("type").equals("dynamic", ignoreCase = true)
                durationSeconds = parseIsoDurationSeconds(mpdEl.getAttribute("mediaPresentationDuration"))
            }

            if (doc.getElementsByTagName("ContentProtection").length > 0) {
                hasDrm = true
            }

            val adaptationSets = doc.getElementsByTagName("AdaptationSet")
            for (aIdx in 0 until adaptationSets.length) {
                val asEl = adaptationSets.item(aIdx) as? org.w3c.dom.Element ?: continue
                val asContentType = asEl.getAttribute("contentType")
                val asMimeType = asEl.getAttribute("mimeType")
                val asCodecs = asEl.getAttribute("codecs").takeIf { it.isNotBlank() }

                val reps = asEl.getElementsByTagName("Representation")
                for (rIdx in 0 until reps.length) {
                    val repEl = reps.item(rIdx) as? org.w3c.dom.Element ?: continue
                    val width = repEl.getAttribute("width").toIntOrNull()
                    val height = repEl.getAttribute("height").toIntOrNull()
                    val bandwidth = repEl.getAttribute("bandwidth").toLongOrNull()
                    val fps = repEl.getAttribute("frameRate").substringBefore("/").toDoubleOrNull()?.toInt()
                    val mimeType = repEl.getAttribute("mimeType").ifBlank { asMimeType }
                    val codecs = repEl.getAttribute("codecs").ifBlank { asCodecs.orEmpty() }.takeIf { it.isNotBlank() }

                    val baseUrlNodes = repEl.getElementsByTagName("BaseURL")
                    val baseUrl = if (baseUrlNodes.length > 0) baseUrlNodes.item(0).textContent?.trim() else null

                    val isAudio = asContentType.equals("audio", true) || mimeType.startsWith("audio/", true)
                    val isVideo = asContentType.equals("video", true) || mimeType.startsWith("video/", true) || height != null
                    val resolvedStream = baseUrl?.let { resolveRelativeUrl(mpdUrl, it) } ?: mpdUrl
                    val estSize = if (bandwidth != null && durationSeconds != null) {
                        (bandwidth / 8L) * durationSeconds
                    } else null
                    val (vCodec, aCodec) = splitCodecs(codecs)

                    if (isAudio) {
                        variants.add(
                            ParsedFormatVariant(
                                streamUrl = resolvedStream,
                                resolutionLabel = "Audio Only",
                                width = null,
                                height = null,
                                container = if (mimeType.contains("webm", true)) "WEBM" else "M4A",
                                videoCodec = null,
                                audioCodec = aCodec ?: "AAC",
                                fps = null,
                                bitrateBps = bandwidth,
                                audioBitrateKbps = bandwidth?.div(1000)?.toInt(),
                                estimatedSizeBytes = estSize,
                                isVideoOnly = false,
                                isAudioOnly = true
                            )
                        )
                    } else if (isVideo) {
                        variants.add(
                            ParsedFormatVariant(
                                streamUrl = resolvedStream,
                                resolutionLabel = resolutionLabelFromHeight(height, width),
                                width = width,
                                height = height,
                                container = if (mimeType.contains("webm", true)) "WEBM" else "MP4",
                                videoCodec = vCodec ?: "H.264",
                                audioCodec = aCodec,
                                fps = fps,
                                bitrateBps = bandwidth,
                                audioBitrateKbps = null,
                                estimatedSizeBytes = estSize,
                                isVideoOnly = aCodec == null,
                                isAudioOnly = false
                            )
                        )
                    }
                }
            }
        } catch (_: Exception) {
            return ParsedManifestResult(variants = emptyList())
        }

        if (hasDrm) {
            return ParsedManifestResult(
                variants = emptyList(),
                hasDrmOrEncryption = true,
                drmDescription = "DASH stream declares ContentProtection (DRM). MediaX respects DRM restrictions and cannot decrypt protected streams."
            )
        }

        // Pair best audio URL with video-only representations if available
        val bestAudio = variants.firstOrNull { it.isAudioOnly }
        val paired = variants.map { v ->
            if (!v.isAudioOnly && v.isVideoOnly && bestAudio != null && bestAudio.streamUrl != mpdUrl) {
                v.copy(companionAudioUrl = bestAudio.streamUrl, audioCodec = bestAudio.audioCodec)
            } else v
        }

        return ParsedManifestResult(
            variants = paired.sortedByDescending { it.height ?: 0 },
            isLiveStream = isLive,
            durationSeconds = durationSeconds
        )
    }

    fun resolutionLabelFromHeight(height: Int?, width: Int? = null): String {
        val effective = height ?: when (width) {
            3840 -> 2160
            2560 -> 1440
            1920 -> 1080
            1280 -> 720
            960 -> 540
            854 -> 480
            640 -> 360
            426 -> 240
            256 -> 144
            else -> null
        }
        return when {
            effective == null -> "Best"
            effective >= 2160 -> "2160p 4K"
            effective >= 1440 -> "1440p 2K"
            effective >= 1080 -> "1080p FHD"
            effective >= 720 -> "720p HD"
            effective >= 540 -> "540p"
            effective >= 480 -> "480p"
            effective >= 360 -> "360p"
            effective >= 240 -> "240p"
            else -> "144p"
        }
    }

    private fun parseDimensions(raw: String?): Pair<Int?, Int?> {
        if (raw.isNullOrBlank() || !raw.contains("x", ignoreCase = true)) return null to null
        val parts = raw.lowercase().split("x")
        return parts.getOrNull(0)?.toIntOrNull() to parts.getOrNull(1)?.toIntOrNull()
    }

    private fun splitCodecs(raw: String?): Pair<String?, String?> {
        if (raw.isNullOrBlank()) return null to null
        val parts = raw.split(",").map { it.trim() }
        var video: String? = null
        var audio: String? = null
        for (p in parts) {
            val lower = p.lowercase()
            when {
                lower.startsWith("avc") || lower.contains("h264") -> video = "H.264"
                lower.startsWith("hvc") || lower.startsWith("hev") || lower.contains("h265") -> video = "H.265/HEVC"
                lower.startsWith("av01") -> video = "AV1"
                lower.startsWith("vp09") || lower.startsWith("vp9") -> video = "VP9"
                lower.startsWith("mp4a") -> audio = "AAC"
                lower.startsWith("opus") -> audio = "Opus"
                lower.startsWith("flac") -> audio = "FLAC"
                lower.startsWith("mp3") -> audio = "MP3"
            }
        }
        return video to audio
    }

    private fun extractAttribute(line: String, key: String): String? {
        val regex = Regex("""$key=("([^"]*)"|([^,]*))""")
        val match = regex.find(line) ?: return null
        return match.groupValues[2].ifEmpty { match.groupValues[3] }.trim().ifEmpty { null }
    }

    fun resolveRelativeUrl(baseUrl: String, relative: String): String {
        return try {
            URI(baseUrl).resolve(relative).toString()
        } catch (_: Exception) {
            relative
        }
    }

    private fun parseIsoDurationSeconds(raw: String?): Long? {
        if (raw.isNullOrBlank() || !raw.startsWith("PT")) return null
        val regex = Regex("""PT(?:(\d+)H)?(?:(\d+)M)?(?:(\d+(?:\.\d+)?)S)?""")
        val match = regex.matchEntire(raw) ?: return null
        val h = match.groupValues[1].toLongOrNull() ?: 0L
        val m = match.groupValues[2].toLongOrNull() ?: 0L
        val s = match.groupValues[3].toDoubleOrNull()?.toLong() ?: 0L
        return h * 3600 + m * 60 + s
    }
}
