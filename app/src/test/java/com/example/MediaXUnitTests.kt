package com.example

import com.example.core.security.UrlSecurityValidator
import com.example.core.security.UrlValidationResult
import com.example.core.termux.TermuxConstants
import com.example.data.local.entity.MediaFormatEntity
import com.example.domain.media.ManifestParser
import com.example.domain.media.ResolutionSelectorLogic
import com.example.domain.media.StreamMode
import com.example.player.AspectRatioMode
import com.example.player.PlayableMediaItem
import com.example.player.PlayerUiState
import com.example.player.RepeatModeOption
import com.example.player.formatPlaybackTimestamp
import com.example.player.formatRemainingTimestamp
import com.example.player.isAudioCategoryOrFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaXUnitTests {

    @Test
    fun `url validator blocks SSRF private and loopback targets`() {
        assertTrue(UrlSecurityValidator.validateSyntax("http://127.0.0.1/video.mp4") is UrlValidationResult.Invalid)
        assertTrue(UrlSecurityValidator.validateSyntax("http://localhost:8080/stream") is UrlValidationResult.Invalid)
        assertTrue(UrlSecurityValidator.validateSyntax("http://192.168.1.50/movie.mp4") is UrlValidationResult.Invalid)
        assertTrue(UrlSecurityValidator.validateSyntax("http://10.0.0.1/internal") is UrlValidationResult.Invalid)
        assertTrue(UrlSecurityValidator.validateSyntax("http://169.254.169.254/latest") is UrlValidationResult.Invalid)
        assertTrue(UrlSecurityValidator.validateSyntax("https://user:pass@example.com/a.mp4") is UrlValidationResult.Invalid)
        assertTrue(UrlSecurityValidator.validateSyntax("file:///etc/passwd") is UrlValidationResult.Invalid)
    }

    @Test
    fun `url validator accepts and normalizes public https urls`() {
        val res = UrlSecurityValidator.validateSyntax("https://EXAMPLE.com:443/videos/sample.mp4?t=1")
        assertTrue(res is UrlValidationResult.Valid)
        val valid = res as UrlValidationResult.Valid
        assertEquals("https://example.com/videos/sample.mp4?t=1", valid.normalizedUrl)
        assertEquals("example.com", valid.host)
    }

    @Test
    fun `filename sanitizer prevents path traversal`() {
        val clean = UrlSecurityValidator.sanitizeFilename("../../secret/../../clip:1080p?.mp4")
        assertFalse(clean.contains(".."))
        assertFalse(clean.contains("/"))
        assertFalse(clean.contains(":"))
    }

    @Test
    fun `hls master playlist parser extracts multiple resolutions`() {
        val m3u8 = """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=800000,RESOLUTION=640x360,CODECS="avc1.4d401e,mp4a.40.2"
            360p/index.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=2800000,RESOLUTION=1280x720,FRAME-RATE=60,CODECS="avc1.64001f,mp4a.40.2"
            720p/index.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=5500000,RESOLUTION=1920x1080,FRAME-RATE=60,CODECS="avc1.640028,mp4a.40.2"
            1080p/index.m3u8
        """.trimIndent()

        val parsed = ManifestParser.parseHlsPlaylist("https://cdn.example.com/video/master.m3u8", m3u8)
        assertFalse(parsed.hasDrmOrEncryption)
        assertEquals(3, parsed.variants.size)
        assertEquals("1080p FHD", parsed.variants[0].resolutionLabel)
        assertEquals("https://cdn.example.com/video/1080p/index.m3u8", parsed.variants[0].streamUrl)
        assertEquals(60, parsed.variants[0].fps)
        assertEquals("H.264", parsed.variants[0].videoCodec)
    }

    @Test
    fun `hls parser flags encrypted stream without bypassing`() {
        val encryptedM3u8 = """
            #EXTM3U
            #EXT-X-KEY:METHOD=SAMPLE-AES,URI="skd://drm.example.com/key"
            #EXTINF:4.0,
            seg1.ts
        """.trimIndent()

        val parsed = ManifestParser.parseHlsPlaylist("https://cdn.example.com/drm.m3u8", encryptedM3u8)
        assertTrue(parsed.hasDrmOrEncryption)
        assertTrue(parsed.variants.isEmpty())
    }

    @Test
    fun `dash mpd parser extracts adaptive video and audio representations`() {
        val mpd = """
            <?xml version="1.0" encoding="utf-8"?>
            <MPD type="static" mediaPresentationDuration="PT2M30S">
              <Period>
                <AdaptationSet contentType="video" mimeType="video/mp4">
                  <Representation id="1" width="1280" height="720" bandwidth="2400000" codecs="avc1.4d401f" frameRate="30">
                    <BaseURL>video_720.mp4</BaseURL>
                  </Representation>
                </AdaptationSet>
                <AdaptationSet contentType="audio" mimeType="audio/mp4">
                  <Representation id="2" bandwidth="128000" codecs="mp4a.40.2">
                    <BaseURL>audio_128.m4a</BaseURL>
                  </Representation>
                </AdaptationSet>
              </Period>
            </MPD>
        """.trimIndent()

        val parsed = ManifestParser.parseDashMpd("https://cdn.example.com/dash/manifest.mpd", mpd)
        assertFalse(parsed.hasDrmOrEncryption)
        assertEquals(150L, parsed.durationSeconds)
        val video = parsed.variants.first { !it.isAudioOnly }
        assertEquals("720p HD", video.resolutionLabel)
        assertEquals("https://cdn.example.com/dash/audio_128.m4a", video.companionAudioUrl)
    }

    @Test
    fun `resolution selector never silently substitutes missing 1080p with 720p`() {
        val available = listOf(
            MediaFormatEntity(
                formatId = "f1",
                mediaItemId = "m1",
                streamUrl = "https://cdn.example.com/720.mp4",
                resolutionLabel = "720p HD",
                width = 1280,
                height = 720,
                container = "MP4"
            ),
            MediaFormatEntity(
                formatId = "f2",
                mediaItemId = "m1",
                streamUrl = "https://cdn.example.com/480.mp4",
                resolutionLabel = "480p",
                width = 854,
                height = 480,
                container = "MP4"
            )
        )

        val missingResult = ResolutionSelectorLogic.resolveSelection("1080p FHD", available, StreamMode.VIDEO_AUDIO)
        assertFalse(missingResult.isAvailable)
        assertNull(missingResult.exactMatch)
        assertNotNull(missingResult.closestAlternative)
        assertEquals("720p HD", missingResult.closestAlternative?.resolutionLabel)
        assertTrue(missingResult.warningMessage?.contains("1080p FHD unavailable") == true)

        val exactResult = ResolutionSelectorLogic.resolveSelection("720p HD", available, StreamMode.VIDEO_AUDIO)
        assertTrue(exactResult.isAvailable)
        assertEquals("f1", exactResult.exactMatch?.formatId)
    }

    @Test
    fun `resolution selector handles IMAGE Original and AUDIO Only cleanly`() {
        val imageFormats = listOf(
            MediaFormatEntity(
                formatId = "img-1",
                mediaItemId = "m-img",
                streamUrl = "https://cdn.example.com/photo.jpg",
                resolutionLabel = "Original",
                container = "JPG"
            )
        )
        val imgRes = ResolutionSelectorLogic.resolveSelection("Original", imageFormats, StreamMode.VIDEO_AUDIO)
        assertTrue(imgRes.isAvailable)
        assertEquals("img-1", imgRes.exactMatch?.formatId)

        val audioFormats = listOf(
            MediaFormatEntity(
                formatId = "aud-1",
                mediaItemId = "m-aud",
                streamUrl = "https://cdn.example.com/song.mp3",
                resolutionLabel = "Audio Only",
                container = "MP3",
                audioCodec = "MP3",
                isAudioOnly = true
            )
        )
        val audRes = ResolutionSelectorLogic.resolveSelection("Audio Only", audioFormats, StreamMode.AUDIO_ONLY)
        assertTrue(audRes.isAvailable)
        assertEquals("aud-1", audRes.exactMatch?.formatId)
    }

    @Test
    fun `termux constants match official RUN_COMMAND API`() {
        assertEquals("com.termux", TermuxConstants.TERMUX_PACKAGE_NAME)
        assertEquals("com.termux.permission.RUN_COMMAND", TermuxConstants.PERMISSION_RUN_COMMAND)
        assertEquals("com.termux.RUN_COMMAND", TermuxConstants.RunCommandService.ACTION_RUN_COMMAND)
        assertEquals("com.termux.app.RunCommandService", TermuxConstants.RunCommandService.SERVICE_NAME)
        assertEquals("com.termux.RUN_COMMAND_PATH", TermuxConstants.RunCommandService.EXTRA_COMMAND_PATH)
        assertEquals("com.termux.RUN_COMMAND_ARGUMENTS", TermuxConstants.RunCommandService.EXTRA_ARGUMENTS)
        assertEquals("com.termux.RUN_COMMAND_PENDING_INTENT", TermuxConstants.RunCommandService.EXTRA_PENDING_INTENT)
    }

    @Test
    fun `player timestamps format minutes hours and remaining durations accurately`() {
        assertEquals("00:00", formatPlaybackTimestamp(0L))
        assertEquals("01:05", formatPlaybackTimestamp(65_000L))
        assertEquals("1:02:03", formatPlaybackTimestamp(3_723_000L))
        assertEquals("-01:30", formatRemainingTimestamp(30_000L, 120_000L))
        assertEquals("-00:00", formatRemainingTimestamp(5_000L, 0L))
    }

    @Test
    fun `aspect ratio and repeat modes cycle cleanly through all options`() {
        assertEquals(AspectRatioMode.FILL, AspectRatioMode.FIT.next())
        assertEquals(AspectRatioMode.ZOOM, AspectRatioMode.FILL.next())
        assertEquals(AspectRatioMode.RATIO_16_9, AspectRatioMode.ZOOM.next())
        assertEquals(AspectRatioMode.ORIGINAL, AspectRatioMode.RATIO_16_9.next())
        assertEquals(AspectRatioMode.FIT, AspectRatioMode.ORIGINAL.next())

        assertEquals(RepeatModeOption.ALL, RepeatModeOption.OFF.next())
        assertEquals(RepeatModeOption.ONE, RepeatModeOption.ALL.next())
        assertEquals(RepeatModeOption.OFF, RepeatModeOption.ONE.next())
    }

    @Test
    fun `audio category detection and PlayerUiState helpers behave accurately`() {
        assertTrue(isAudioCategoryOrFormat("AUDIO"))
        assertTrue(isAudioCategoryOrFormat("mp3"))
        assertTrue(isAudioCategoryOrFormat("M4A"))
        assertFalse(isAudioCategoryOrFormat("MP4"))

        val track1 = PlayableMediaItem(id = "1", title = "One", subtitle = "Artist", mediaUri = "/a.mp3", isVideo = false)
        val track2 = PlayableMediaItem(id = "2", title = "Two", subtitle = "Artist", mediaUri = "/b.mp3", isVideo = false)
        val state = PlayerUiState(
            queue = listOf(track1, track2),
            currentIndex = 0,
            currentItem = track1,
            positionMs = 30_000L,
            durationMs = 120_000L
        )
        assertTrue(state.hasActiveMedia)
        assertTrue(state.hasNext)
        assertTrue(state.hasPrevious)
        assertEquals(0.25f, state.progressFraction, 0.001f)
    }
}
