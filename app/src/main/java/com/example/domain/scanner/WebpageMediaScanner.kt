package com.example.domain.scanner

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import com.example.core.security.UrlSecurityValidator
import com.example.core.security.UrlValidationResult
import com.example.data.local.entity.MediaCategory
import com.example.data.local.entity.MediaFormatEntity
import com.example.data.local.entity.MediaItemEntity
import com.example.domain.engine.EngineCoordinator
import com.example.domain.media.ManifestParser
import com.example.domain.media.ParsedFormatVariant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume

data class ScanProgressUpdate(
    val statusLabel: String,
    val progress: Float,
    val pageTitle: String = "",
    val discoveredItems: List<DiscoveredMediaBundle> = emptyList(),
    val errorMessage: String? = null,
    val recoverySuggestion: String? = null
)

data class DiscoveredMediaBundle(
    val item: MediaItemEntity,
    val formats: List<MediaFormatEntity>
)

class WebpageMediaScanner(
    private val context: Context,
    private val okHttpClient: OkHttpClient,
    private val engineCoordinator: EngineCoordinator
) {
    private val directMediaRegex = Regex(
        """https?://[^\s"'<>\\)]+\.(?:mp4|m3u8|mpd|webm|m4v|mov|mp3|m4a|flac|wav|opus|ogg)(?:\?[^\s"'<>\\)]*)?""",
        RegexOption.IGNORE_CASE
    )

    suspend fun scanWebpage(
        rawUrl: String,
        useWebViewSniffer: Boolean = true,
        onProgress: suspend (ScanProgressUpdate) -> Unit
    ): ScanProgressUpdate = withContext(Dispatchers.IO) {
        val validation = UrlSecurityValidator.validateNetworkTarget(rawUrl)
        if (validation is UrlValidationResult.Invalid) {
            return@withContext ScanProgressUpdate(
                statusLabel = "Invalid or restricted URL",
                progress = 0f,
                errorMessage = validation.reason,
                recoverySuggestion = validation.suggestion
            ).also { onProgress(it) }
        }
        val validUrl = (validation as UrlValidationResult.Valid).normalizedUrl
        val domain = validation.host
        val scanId = UUID.randomUUID().toString()

        onProgress(ScanProgressUpdate("Connecting securely to $domain…", 0.12f))

        // Direct media URL shortcut check
        val lowerPath = validUrl.substringBefore("?").lowercase()
        if (isDirectMediaExtension(lowerPath)) {
            onProgress(ScanProgressUpdate("Probing direct media stream…", 0.45f))
            val engine = engineCoordinator.selectEngineForUrl(validUrl)
            val inspected = engine.inspect(validUrl)
            return@withContext inspected.fold(
                onSuccess = { res ->
                    val itemId = UUID.randomUUID().toString()
                    val cat = when {
                        res.isLiveStream -> MediaCategory.LIVE_STREAM
                        res.formats.all { it.isAudioOnly } -> MediaCategory.AUDIO
                        else -> MediaCategory.VIDEO
                    }
                    val resLabels = res.formats.map { it.resolutionLabel }.distinct().ifEmpty { listOf("Best") }
                    val item = MediaItemEntity(
                        itemId = itemId,
                        scanId = scanId,
                        pageUrl = validUrl,
                        mediaUrl = validUrl,
                        normalizedUrl = UrlSecurityValidator.normalizeUrl(validUrl),
                        title = res.title,
                        thumbnailUrl = res.thumbnailUrl,
                        sourceWebsite = res.sourceDomain,
                        durationSeconds = res.durationSeconds,
                        primaryFormat = res.primaryContainer,
                        mediaType = cat.name,
                        availableResolutionsCsv = resLabels.joinToString(","),
                        videoCodec = res.formats.firstOrNull()?.videoCodec,
                        audioCodec = res.formats.firstOrNull()?.audioCodec,
                        fps = res.formats.firstOrNull()?.fps,
                        estimatedSizeBytes = res.formats.firstOrNull()?.estimatedSizeBytes,
                        sourceType = if (lowerPath.endsWith(".m3u8")) "HLS" else if (lowerPath.endsWith(".mpd")) "DASH" else "DIRECT",
                        extractionStatus = if (res.isDrmProtected) "DRM Protected" else "Ready"
                    )
                    val formats = res.formats.map { it.toEntity(itemId) }
                    if (res.isDrmProtected) {
                        ScanProgressUpdate(
                            statusLabel = "DRM-protected stream detected",
                            progress = 1f,
                            pageTitle = res.title,
                            errorMessage = res.drmReason ?: "Encrypted or DRM-protected stream cannot be bypassed.",
                            recoverySuggestion = "Only publicly accessible, non-DRM streams can be downloaded."
                        )
                    } else {
                        ScanProgressUpdate(
                            statusLabel = "Direct media ready",
                            progress = 1f,
                            pageTitle = res.title,
                            discoveredItems = listOf(DiscoveredMediaBundle(item, formats))
                        )
                    }
                },
                onFailure = { err ->
                    ScanProgressUpdate(
                        statusLabel = "Inspection failed",
                        progress = 1f,
                        errorMessage = err.message ?: "Unable to inspect media stream.",
                        recoverySuggestion = "Check network connectivity and confirm the URL is publicly accessible."
                    )
                }
            ).also { onProgress(it) }
        }

        // Step A: Fetch HTML via SSRF-safe OkHttpClient
        val htmlResponse = try {
            val req = Request.Builder().url(validUrl).get().build()
            okHttpClient.newCall(req).execute().use { resp ->
                when {
                    resp.code == 401 || resp.code == 403 -> {
                        return@withContext ScanProgressUpdate(
                            statusLabel = "Access restricted",
                            progress = 1f,
                            errorMessage = "Website rejected automated scan (HTTP ${resp.code}).",
                            recoverySuggestion = "This page may require authentication or block automated clients."
                        ).also { onProgress(it) }
                    }
                    !resp.isSuccessful -> {
                        return@withContext ScanProgressUpdate(
                            statusLabel = "Page load failed",
                            progress = 1f,
                            errorMessage = "Server returned HTTP ${resp.code} ${resp.message}.",
                            recoverySuggestion = "Verify the URL in a browser and retry."
                        ).also { onProgress(it) }
                    }
                    else -> resp.body?.string().orEmpty()
                }
            }
        } catch (e: Exception) {
            return@withContext ScanProgressUpdate(
                statusLabel = "Network error",
                progress = 1f,
                errorMessage = e.message ?: "Failed to load webpage.",
                recoverySuggestion = "Check your internet connection and verify the domain."
            ).also { onProgress(it) }
        }

        onProgress(ScanProgressUpdate("Parsing HTML, JSON-LD & embedded players…", 0.35f))

        val doc = Jsoup.parse(htmlResponse, validUrl)
        val pageTitle = doc.title().ifBlank { domain }
        val ogImage = doc.selectFirst("meta[property=og:image]")?.attr("abs:content")?.takeIf { it.isNotBlank() }

        val discoveredMap = LinkedHashMap<String, CandidateMedia>()

        fun addCandidate(rawMediaUrl: String, title: String?, thumb: String?, category: MediaCategory, sourceType: String) {
            val cleaned = rawMediaUrl.trim()
            if (cleaned.isBlank() || cleaned.startsWith("data:") || cleaned.startsWith("blob:")) return
            val resolved = ManifestParser.resolveRelativeUrl(validUrl, cleaned)
            if (UrlSecurityValidator.validateSyntax(resolved) !is UrlValidationResult.Valid) return
            val norm = UrlSecurityValidator.normalizeUrl(resolved)
            if (!discoveredMap.containsKey(norm)) {
                discoveredMap[norm] = CandidateMedia(
                    url = resolved,
                    normalizedUrl = norm,
                    title = title?.takeIf { it.isNotBlank() } ?: "$pageTitle — ${discoveredMap.size + 1}",
                    thumbnailUrl = thumb ?: ogImage,
                    category = category,
                    sourceType = sourceType
                )
            }
        }

        // 1. <video> and nested <source>
        doc.select("video").forEachIndexed { idx, videoEl ->
            val poster = videoEl.attr("abs:poster").takeIf { it.isNotBlank() }
            val vTitle = videoEl.attr("title").ifBlank { videoEl.attr("aria-label") }
                .ifBlank { "$pageTitle — Video ${idx + 1}" }
            val src = videoEl.attr("abs:src").ifBlank { videoEl.attr("data-src") }
            if (src.isNotBlank()) addCandidate(src, vTitle, poster, inferCategory(src), inferSourceType(src))
            videoEl.select("source").forEach { srcEl ->
                val sUrl = srcEl.attr("abs:src").ifBlank { srcEl.attr("data-src") }
                if (sUrl.isNotBlank()) addCandidate(sUrl, vTitle, poster, inferCategory(sUrl), inferSourceType(sUrl))
            }
        }

        // 2. <audio> and nested <source>
        doc.select("audio").forEachIndexed { idx, audioEl ->
            val aTitle = audioEl.attr("title").ifBlank { "$pageTitle — Audio ${idx + 1}" }
            val src = audioEl.attr("abs:src").ifBlank { audioEl.attr("data-src") }
            if (src.isNotBlank()) addCandidate(src, aTitle, ogImage, MediaCategory.AUDIO, inferSourceType(src))
            audioEl.select("source").forEach { srcEl ->
                val sUrl = srcEl.attr("abs:src")
                if (sUrl.isNotBlank()) addCandidate(sUrl, aTitle, ogImage, MediaCategory.AUDIO, inferSourceType(sUrl))
            }
        }

        // 3. Open Graph & Twitter meta tags
        listOf("meta[property=og:video]", "meta[property=og:video:url]", "meta[property=og:video:secure_url]", "meta[name=twitter:player:stream]")
            .forEach { selector ->
                doc.select(selector).forEach { el ->
                    val content = el.attr("abs:content").ifBlank { el.attr("content") }
                    if (content.isNotBlank()) {
                        addCandidate(content, pageTitle, ogImage, inferCategory(content), inferSourceType(content))
                    }
                }
            }

        // 4. JSON-LD VideoObject / AudioObject
        doc.select("script[type=application/ld+json]").forEach { script ->
            extractJsonLdMedia(script.data(), pageTitle, ogImage).forEach { cand ->
                addCandidate(cand.url, cand.title, cand.thumbnailUrl, cand.category, cand.sourceType)
            }
        }

        // 5. Direct media links (<a href> or inline regex)
        doc.select("a[href]").forEach { anchor ->
            val href = anchor.attr("abs:href")
            if (isDirectMediaExtension(href.substringBefore("?").lowercase())) {
                addCandidate(href, anchor.text().ifBlank { null }, ogImage, inferCategory(href), inferSourceType(href))
            }
        }
        directMediaRegex.findAll(htmlResponse).forEach { match ->
            val u = match.value
            addCandidate(u, null, ogImage, inferCategory(u), inferSourceType(u))
        }

        // 6. Gallery <img> discovery (filtering small icons/avatars)
        doc.select("img[src], img[data-src]").forEachIndexed { idx, img ->
            val src = img.attr("abs:src").ifBlank { img.attr("abs:data-src") }
            val lower = src.lowercase()
            val w = img.attr("width").toIntOrNull() ?: 0
            val h = img.attr("height").toIntOrNull() ?: 0
            val looksTiny = (w in 1..64) || (h in 1..64) || lower.contains("favicon") || lower.contains("sprite") || lower.contains("pixel")
            if (src.isNotBlank() && !looksTiny && (lower.contains(".jpg") || lower.contains(".jpeg") || lower.contains(".png") || lower.contains(".webp"))) {
                val alt = img.attr("alt").ifBlank { "$pageTitle — Image ${idx + 1}" }
                addCandidate(src, alt, src, MediaCategory.IMAGE, "IMAGE")
            }
        }

        // Step B: WebView JS-rendered DOM + network sniffer (catches dynamic video & adaptive streams)
        if (useWebViewSniffer) {
            onProgress(
                ScanProgressUpdate(
                    statusLabel = "Inspecting JS-rendered DOM & dynamic streams…",
                    progress = 0.60f,
                    pageTitle = pageTitle
                )
            )
            val webViewHits = sniffWithHeadlessWebView(validUrl)
            webViewHits.forEach { hit ->
                addCandidate(hit.url, hit.title, hit.poster ?: ogImage, inferCategory(hit.url), inferSourceType(hit.url))
            }
        }

        // Step B2: Termux yt-dlp extraction when authorized & installed
        val ytDlpEngine = engineCoordinator.getEngineById("yt-dlp")
        if (ytDlpEngine.isAvailable()) {
            onProgress(
                ScanProgressUpdate(
                    statusLabel = "Querying Termux yt-dlp extractor…",
                    progress = 0.72f,
                    pageTitle = pageTitle
                )
            )
            ytDlpEngine.inspect(validUrl).onSuccess { inspected ->
                inspected.formats.forEach { fmt ->
                    val label = if (fmt.isAudioOnly) "Audio" else fmt.resolutionLabel
                    addCandidate(
                        fmt.streamUrl,
                        "${inspected.title} ($label)",
                        inspected.thumbnailUrl ?: ogImage,
                        if (fmt.isAudioOnly) MediaCategory.AUDIO else MediaCategory.VIDEO,
                        if (inspected.isLiveStream) "LIVE" else "yt-dlp"
                    )
                }
            }
        }

        if (discoveredMap.isEmpty()) {
            return@withContext ScanProgressUpdate(
                statusLabel = "No downloadable media found",
                progress = 1f,
                pageTitle = pageTitle,
                errorMessage = "No public video, audio, or image streams were discovered on $domain.",
                recoverySuggestion = "Some sites load encrypted DRM blobs or require user login. Try pasting a direct stream URL or enabling Termux yt-dlp."
            ).also { onProgress(it) }
        }

        onProgress(
            ScanProgressUpdate(
                statusLabel = "Extracting individual stream formats (${discoveredMap.size} items)…",
                progress = 0.80f,
                pageTitle = pageTitle
            )
        )

        // Step C: Probe each discovered video/audio independently (up to 60 items)
        val bundles = mutableListOf<DiscoveredMediaBundle>()
        val candidates = discoveredMap.values.take(60)
        for (cand in candidates) {
            val itemId = UUID.randomUUID().toString()
            val formats = probeCandidateFormats(itemId, cand)
            val resLabels = formats.map { it.resolutionLabel }.distinct().ifEmpty { listOf("Best") }
            val firstFmt = formats.firstOrNull()
            val item = MediaItemEntity(
                itemId = itemId,
                scanId = scanId,
                pageUrl = validUrl,
                mediaUrl = cand.url,
                normalizedUrl = cand.normalizedUrl,
                title = cand.title,
                thumbnailUrl = cand.thumbnailUrl,
                sourceWebsite = domain,
                durationSeconds = cand.durationSeconds,
                primaryFormat = firstFmt?.container ?: inferContainer(cand.url),
                mediaType = cand.category.name,
                availableResolutionsCsv = resLabels.joinToString(","),
                videoCodec = firstFmt?.videoCodec,
                audioCodec = firstFmt?.audioCodec,
                fps = firstFmt?.fps,
                estimatedSizeBytes = firstFmt?.estimatedSizeBytes,
                sourceType = cand.sourceType,
                extractionStatus = if (cand.isDrm) "DRM Protected" else "Ready"
            )
            bundles.add(DiscoveredMediaBundle(item, formats))
        }

        val finalState = ScanProgressUpdate(
            statusLabel = "Scan complete — ${bundles.size} media items discovered",
            progress = 1f,
            pageTitle = pageTitle,
            discoveredItems = bundles
        )
        onProgress(finalState)
        finalState
    }

    private fun probeCandidateFormats(itemId: String, cand: CandidateMedia): List<MediaFormatEntity> {
        if (cand.category == MediaCategory.IMAGE) {
            val ext = inferContainer(cand.url)
            return listOf(
                MediaFormatEntity(
                    formatId = UUID.randomUUID().toString(),
                    mediaItemId = itemId,
                    streamUrl = cand.url,
                    resolutionLabel = "Original",
                    container = ext,
                    isVideoOnly = false,
                    isAudioOnly = false
                )
            )
        }

        // For HLS / DASH manifests, actually fetch & parse real variants
        val lower = cand.url.substringBefore("?").lowercase()
        if (lower.endsWith(".m3u8") || lower.endsWith(".mpd")) {
            val parsed = runCatching {
                val req = Request.Builder().url(cand.url).get().build()
                okHttpClient.newCall(req).execute().use { resp ->
                    val text = resp.body?.string().orEmpty()
                    if (lower.endsWith(".mpd") || text.contains("<MPD")) {
                        ManifestParser.parseDashMpd(cand.url, text)
                    } else {
                        ManifestParser.parseHlsPlaylist(cand.url, text)
                    }
                }
            }.getOrNull()

            if (parsed != null) {
                cand.durationSeconds = parsed.durationSeconds
                cand.isDrm = parsed.hasDrmOrEncryption
                if (parsed.variants.isNotEmpty()) {
                    return parsed.variants.map { it.toEntity(itemId) }
                }
            }
        }

        // Probe direct media via HEAD
        val contentLength = runCatching {
            val req = Request.Builder().url(cand.url).head().build()
            okHttpClient.newCall(req).execute().use { resp ->
                resp.header("Content-Length")?.toLongOrNull()
            }
        }.getOrNull()?.takeIf { it > 0 }

        val container = inferContainer(cand.url)
        val isAudio = cand.category == MediaCategory.AUDIO
        return listOf(
            MediaFormatEntity(
                formatId = UUID.randomUUID().toString(),
                mediaItemId = itemId,
                streamUrl = cand.url,
                resolutionLabel = if (isAudio) "Audio Only" else "Best",
                container = container,
                videoCodec = if (isAudio) null else "H.264",
                audioCodec = if (isAudio) container else "AAC",
                estimatedSizeBytes = contentLength,
                isVideoOnly = false,
                isAudioOnly = isAudio
            )
        )
    }

    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun sniffWithHeadlessWebView(pageUrl: String): List<WebViewHit> {
        return withTimeoutOrNull(8500L) {
            suspendCancellableCoroutine { cont ->
                val mainHandler = Handler(Looper.getMainLooper())
                mainHandler.post {
                    val hits = ConcurrentHashMap<String, WebViewHit>()
                    var webView: WebView? = null
                    try {
                        webView = WebView(context).apply {
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.allowFileAccess = false
                            settings.allowContentAccess = false
                            settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                            settings.mediaPlaybackRequiresUserGesture = true
                        }

                        fun finishOnce() {
                            if (cont.isActive) {
                                val snapshot = hits.values.toList()
                                webView?.stopLoading()
                                webView?.destroy()
                                cont.resume(snapshot)
                            }
                        }

                        webView.webViewClient = object : WebViewClient() {
                            override fun shouldInterceptRequest(
                                view: WebView?,
                                request: WebResourceRequest?
                            ): WebResourceResponse? {
                                val url = request?.url?.toString() ?: return null
                                val lower = url.substringBefore("?").lowercase()
                                if (isDirectMediaExtension(lower)) {
                                    hits[url] = WebViewHit(url = url, title = null, poster = null)
                                }
                                return super.shouldInterceptRequest(view, request)
                            }

                            override fun onPageFinished(view: WebView?, url: String?) {
                                val js = """
                                    (function() {
                                      var out = [];
                                      document.querySelectorAll('video, source, audio').forEach(function(el) {
                                        var src = el.currentSrc || el.src || el.getAttribute('data-src');
                                        if (src && !src.startsWith('blob:') && !src.startsWith('data:')) {
                                          out.push({url: src, title: el.title || document.title, poster: el.poster || ''});
                                        }
                                      });
                                      return JSON.stringify(out);
                                    })();
                                """.trimIndent()
                                view?.evaluateJavascript(js) { rawJson ->
                                    runCatching {
                                        val clean = rawJson.trim().removeSurrounding("\"")
                                            .replace("\\\"", "\"")
                                            .replace("\\\\", "\\")
                                        if (clean.startsWith("[")) {
                                            val arr = JSONArray(clean)
                                            for (i in 0 until arr.length()) {
                                                val obj = arr.getJSONObject(i)
                                                val u = obj.optString("url")
                                                if (u.isNotBlank()) {
                                                    hits[u] = WebViewHit(
                                                        url = u,
                                                        title = obj.optString("title").takeIf { it.isNotBlank() },
                                                        poster = obj.optString("poster").takeIf { it.isNotBlank() }
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    mainHandler.postDelayed({ finishOnce() }, 900L)
                                } ?: finishOnce()
                            }
                        }

                        cont.invokeOnCancellation {
                            mainHandler.post {
                                webView?.stopLoading()
                                webView?.destroy()
                            }
                        }
                        webView.loadUrl(pageUrl)
                    } catch (_: Exception) {
                        webView?.destroy()
                        if (cont.isActive) cont.resume(emptyList())
                    }
                }
            }
        } ?: emptyList()
    }

    private fun extractJsonLdMedia(jsonRaw: String, pageTitle: String, ogImage: String?): List<CandidateMedia> {
        val list = mutableListOf<CandidateMedia>()
        runCatching {
            val trimmed = jsonRaw.trim()
            val objects = if (trimmed.startsWith("[")) {
                val arr = JSONArray(trimmed)
                (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
            } else if (trimmed.startsWith("{")) {
                listOf(JSONObject(trimmed))
            } else emptyList()

            for (obj in objects) {
                val contentUrl = obj.optString("contentUrl")
                if (contentUrl.isNotBlank()) {
                    list.add(
                        CandidateMedia(
                            url = contentUrl,
                            normalizedUrl = UrlSecurityValidator.normalizeUrl(contentUrl),
                            title = obj.optString("name").ifBlank { pageTitle },
                            thumbnailUrl = obj.optString("thumbnailUrl").ifBlank { ogImage },
                            category = inferCategory(contentUrl),
                            sourceType = inferSourceType(contentUrl)
                        )
                    )
                }
            }
        }
        return list
    }

    private fun isDirectMediaExtension(lowerPath: String): Boolean {
        return listOf(
            ".mp4", ".m3u8", ".mpd", ".webm", ".m4v", ".mov",
            ".mp3", ".m4a", ".flac", ".wav", ".opus", ".ogg"
        ).any { lowerPath.endsWith(it) }
    }

    private fun inferCategory(url: String): MediaCategory {
        val p = url.substringBefore("?").lowercase()
        return when {
            p.endsWith(".mp3") || p.endsWith(".m4a") || p.endsWith(".flac") ||
                p.endsWith(".wav") || p.endsWith(".opus") || p.endsWith(".ogg") -> MediaCategory.AUDIO
            p.endsWith(".jpg") || p.endsWith(".jpeg") || p.endsWith(".png") || p.endsWith(".webp") -> MediaCategory.IMAGE
            else -> MediaCategory.VIDEO
        }
    }

    private fun inferSourceType(url: String): String {
        val p = url.substringBefore("?").lowercase()
        return when {
            p.endsWith(".m3u8") -> "HLS"
            p.endsWith(".mpd") -> "DASH"
            p.endsWith(".mp4") -> "MP4"
            p.endsWith(".webm") -> "WebM"
            p.endsWith(".mp3") || p.endsWith(".m4a") -> "Audio"
            p.endsWith(".jpg") || p.endsWith(".png") || p.endsWith(".webp") -> "Image"
            else -> "Stream"
        }
    }

    private fun inferContainer(url: String): String {
        val p = url.substringBefore("?").lowercase()
        return when {
            p.endsWith(".m3u8") -> "TS"
            p.endsWith(".mpd") -> "MP4"
            p.endsWith(".webm") -> "WEBM"
            p.endsWith(".mkv") -> "MKV"
            p.endsWith(".mov") -> "MOV"
            p.endsWith(".mp3") -> "MP3"
            p.endsWith(".m4a") -> "M4A"
            p.endsWith(".flac") -> "FLAC"
            p.endsWith(".wav") -> "WAV"
            p.endsWith(".opus") -> "OPUS"
            p.endsWith(".ogg") -> "OGG"
            p.endsWith(".png") -> "PNG"
            p.endsWith(".webp") -> "WEBP"
            p.endsWith(".jpg") || p.endsWith(".jpeg") -> "JPG"
            else -> "MP4"
        }
    }

    private fun ParsedFormatVariant.toEntity(itemId: String): MediaFormatEntity {
        return MediaFormatEntity(
            formatId = UUID.randomUUID().toString(),
            mediaItemId = itemId,
            streamUrl = streamUrl,
            resolutionLabel = resolutionLabel,
            width = width,
            height = height,
            container = container,
            videoCodec = videoCodec,
            audioCodec = audioCodec,
            fps = fps,
            bitrateBps = bitrateBps,
            audioBitrateKbps = audioBitrateKbps,
            estimatedSizeBytes = estimatedSizeBytes,
            isVideoOnly = isVideoOnly,
            isAudioOnly = isAudioOnly,
            requiresAudioMerge = companionAudioUrl != null,
            companionAudioUrl = companionAudioUrl
        )
    }

    private data class CandidateMedia(
        val url: String,
        val normalizedUrl: String,
        val title: String,
        val thumbnailUrl: String?,
        val category: MediaCategory,
        val sourceType: String,
        var durationSeconds: Long? = null,
        var isDrm: Boolean = false
    )

    private data class WebViewHit(
        val url: String,
        val title: String?,
        val poster: String?
    )
}
