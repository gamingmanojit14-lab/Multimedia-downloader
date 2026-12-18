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
        """https?://[^\s"'<>\\)]+\.(?:mp4|m3u8|mpd|webm|m4v|mov|mkv|mp3|m4a|flac|wav|opus|ogg)(?:\?[^\s"'<>\\)]*)?""",
        RegexOption.IGNORE_CASE
    )

    private val scriptMediaKeyRegex = Regex(
        """"(?:video_url|videoUrl|playbackUrl|hlsUrl|hls_url|dashUrl|mp4Url|mp4_url|streamUrl|stream_url|contentUrl|hd_src|sd_src|fallback_url)"\s*:\s*"(https?:[^"]+)"""",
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

        // Direct media URL shortcut check (video, audio, playlist, or direct image)
        val lowerPath = validUrl.substringBefore("?").lowercase()
        if (isDirectMediaExtension(lowerPath) || isDirectImageExtension(lowerPath)) {
            onProgress(ScanProgressUpdate("Probing direct media stream…", 0.45f))
            return@withContext probeDirectUrlAsScanResult(validUrl, scanId).also { onProgress(it) }
        }

        // Step A: Fetch HTML via SSRF-safe OkHttpClient, checking Content-Type before reading body
        var htmlResponse = ""
        var resolvedPageUrl = validUrl
        var httpFailureCode: Int? = null
        var httpFailureMessage: String? = null
        var directContentTypeRedirectUrl: String? = null

        try {
            val req = Request.Builder().url(validUrl).get().build()
            okHttpClient.newCall(req).execute().use { resp ->
                resolvedPageUrl = resp.request.url.toString()
                val ct = resp.header("Content-Type").orEmpty().lowercase()
                when {
                    ct.startsWith("video/") || ct.startsWith("audio/") || ct.startsWith("image/") ||
                        ct.contains("mpegurl") || ct.contains("dash+xml") || ct.contains("octet-stream") -> {
                        directContentTypeRedirectUrl = resolvedPageUrl
                    }
                    resp.code == 401 || resp.code == 403 -> {
                        httpFailureCode = resp.code
                        httpFailureMessage = "HTTP ${resp.code}"
                    }
                    !resp.isSuccessful -> {
                        httpFailureCode = resp.code
                        httpFailureMessage = "HTTP ${resp.code} ${resp.message}"
                    }
                    else -> {
                        htmlResponse = resp.body?.string().orEmpty()
                    }
                }
            }
        } catch (e: Exception) {
            httpFailureMessage = e.message ?: "Failed to load webpage."
        }

        directContentTypeRedirectUrl?.let { mediaTarget ->
            onProgress(ScanProgressUpdate("Direct media stream detected…", 0.55f))
            return@withContext probeDirectUrlAsScanResult(mediaTarget, scanId).also { onProgress(it) }
        }

        onProgress(ScanProgressUpdate("Parsing HTML, JSON-LD & embedded players…", 0.30f))

        val doc = if (htmlResponse.isNotBlank()) Jsoup.parse(htmlResponse, resolvedPageUrl) else null
        val pageTitle = doc?.title()?.takeIf { it.isNotBlank() } ?: domain
        val ogImage = doc?.selectFirst("meta[property=og:image]")?.attr("abs:content")?.takeIf { it.isNotBlank() }

        val discoveredMap = LinkedHashMap<String, CandidateMedia>()
        val embedCandidateUrls = LinkedHashSet<String>()

        fun addCandidate(
            rawMediaUrl: String,
            title: String?,
            thumb: String?,
            category: MediaCategory,
            sourceType: String,
            preProbedFormats: List<ParsedFormatVariant> = emptyList(),
            durationSec: Long? = null,
            pageOriginUrl: String = resolvedPageUrl
        ) {
            val cleaned = rawMediaUrl.trim()
            if (cleaned.isBlank() || cleaned.startsWith("data:") || cleaned.startsWith("blob:")) return
            val resolved = ManifestParser.resolveRelativeUrl(resolvedPageUrl, cleaned)
            if (UrlSecurityValidator.validateSyntax(resolved) !is UrlValidationResult.Valid) return
            val norm = UrlSecurityValidator.normalizeUrl(resolved)
            val existing = discoveredMap[norm]
            if (existing == null) {
                discoveredMap[norm] = CandidateMedia(
                    url = resolved,
                    normalizedUrl = norm,
                    pageOriginUrl = pageOriginUrl,
                    title = title?.takeIf { it.isNotBlank() } ?: "$pageTitle — ${discoveredMap.size + 1}",
                    thumbnailUrl = thumb ?: ogImage,
                    category = category,
                    sourceType = sourceType,
                    durationSeconds = durationSec,
                    preProbedFormats = preProbedFormats
                )
            } else if (preProbedFormats.isNotEmpty() && existing.preProbedFormats.isEmpty()) {
                discoveredMap[norm] = existing.copy(
                    title = title?.takeIf { it.isNotBlank() } ?: existing.title,
                    thumbnailUrl = thumb ?: existing.thumbnailUrl,
                    category = category,
                    sourceType = sourceType,
                    durationSeconds = durationSec ?: existing.durationSeconds,
                    preProbedFormats = preProbedFormats
                )
            }
        }

        if (doc != null) {
            // 1. <video> and nested <source>
            doc.select("video").forEachIndexed { idx, videoEl ->
                val poster = videoEl.attr("abs:poster").takeIf { it.isNotBlank() }
                val vTitle = videoEl.attr("title").ifBlank { videoEl.attr("aria-label") }
                    .ifBlank { "$pageTitle — Video ${idx + 1}" }
                listOf("abs:src", "abs:data-src", "abs:data-video", "abs:data-video-src", "abs:data-mp4", "abs:data-hls", "abs:data-url")
                    .forEach { attrKey ->
                        val src = videoEl.attr(attrKey)
                        if (src.isNotBlank()) addCandidate(src, vTitle, poster, inferCategory(src, MediaCategory.VIDEO), inferSourceType(src))
                    }
                videoEl.select("source").forEach { srcEl ->
                    listOf("abs:src", "abs:data-src", "abs:data-url").forEach { attrKey ->
                        val sUrl = srcEl.attr(attrKey)
                        if (sUrl.isNotBlank()) addCandidate(sUrl, vTitle, poster, inferCategory(sUrl, MediaCategory.VIDEO), inferSourceType(sUrl))
                    }
                }
            }

            // 2. <audio> and nested <source>
            doc.select("audio").forEachIndexed { idx, audioEl ->
                val aTitle = audioEl.attr("title").ifBlank { "$pageTitle — Audio ${idx + 1}" }
                listOf("abs:src", "abs:data-src").forEach { attrKey ->
                    val src = audioEl.attr(attrKey)
                    if (src.isNotBlank()) addCandidate(src, aTitle, ogImage, MediaCategory.AUDIO, inferSourceType(src))
                }
                audioEl.select("source").forEach { srcEl ->
                    val sUrl = srcEl.attr("abs:src").ifBlank { srcEl.attr("abs:data-src") }
                    if (sUrl.isNotBlank()) addCandidate(sUrl, aTitle, ogImage, MediaCategory.AUDIO, inferSourceType(sUrl))
                }
            }

            // 3. Open Graph & Twitter meta tags
            listOf(
                "meta[property=og:video]",
                "meta[property=og:video:url]",
                "meta[property=og:video:secure_url]",
                "meta[name=twitter:player:stream]"
            ).forEach { selector ->
                doc.select(selector).forEach { el ->
                    val content = el.attr("abs:content").ifBlank { el.attr("content") }
                    if (content.isNotBlank()) {
                        addCandidate(content, pageTitle, ogImage, inferCategory(content, MediaCategory.VIDEO), inferSourceType(content))
                    }
                }
            }
            doc.select("meta[property=og:audio]").forEach { el ->
                val content = el.attr("abs:content").ifBlank { el.attr("content") }
                if (content.isNotBlank()) {
                    addCandidate(content, "$pageTitle — Audio", ogImage, MediaCategory.AUDIO, inferSourceType(content))
                }
            }

            // 4. JSON-LD VideoObject / AudioObject
            doc.select("script[type=application/ld+json]").forEach { script ->
                extractJsonLdMedia(script.data(), pageTitle, ogImage).forEach { cand ->
                    addCandidate(cand.url, cand.title, cand.thumbnailUrl, cand.category, cand.sourceType)
                }
            }

            // 5. Embedded video iframes (YouTube/Vimeo/Dailymotion/etc.)
            doc.select("iframe[src], iframe[data-src]").forEach { iframe ->
                val iSrc = iframe.attr("abs:src").ifBlank { iframe.attr("abs:data-src") }
                val lower = iSrc.lowercase()
                if (lower.contains("youtube.com/embed") || lower.contains("youtu.be") ||
                    lower.contains("player.vimeo.com") || lower.contains("dailymotion.com/embed") ||
                    lower.contains("streamable.com")
                ) {
                    embedCandidateUrls.add(iSrc)
                }
            }

            // 6. Direct media links (<a href> or inline regex + JSON-unescaped scripts)
            doc.select("a[href]").forEach { anchor ->
                val href = anchor.attr("abs:href")
                val lp = href.substringBefore("?").lowercase()
                if (isDirectMediaExtension(lp) && !isSegmentChunk(lp)) {
                    addCandidate(href, anchor.text().ifBlank { null }, ogImage, inferCategory(href), inferSourceType(href))
                }
            }

            val unescapedHtml = htmlResponse
                .replace("\\/", "/")
                .replace("\\u002F", "/", ignoreCase = true)
                .replace("\\u0026", "&", ignoreCase = true)
                .replace("&amp;", "&")

            listOf(htmlResponse, unescapedHtml).forEach { corpus ->
                directMediaRegex.findAll(corpus).forEach { match ->
                    val u = match.value
                    if (!isSegmentChunk(u.substringBefore("?").lowercase())) {
                        addCandidate(u, null, ogImage, inferCategory(u, MediaCategory.VIDEO), inferSourceType(u))
                    }
                }
                scriptMediaKeyRegex.findAll(corpus).forEach { match ->
                    val u = match.groupValues.getOrNull(1).orEmpty()
                    if (u.isNotBlank() && !isSegmentChunk(u.substringBefore("?").lowercase()) && !isDirectImageExtension(u.substringBefore("?").lowercase())) {
                        addCandidate(u, "$pageTitle — Video Stream", ogImage, inferCategory(u, MediaCategory.VIDEO), inferSourceType(u))
                    }
                }
            }
        }

        // Step B: Termux yt-dlp extraction BEFORE collecting page <img> tags
        val ytDlpEngine = engineCoordinator.getEngineById("yt-dlp")
        if (ytDlpEngine.isAvailable()) {
            onProgress(
                ScanProgressUpdate(
                    statusLabel = "Querying Termux yt-dlp video extractor…",
                    progress = 0.52f,
                    pageTitle = pageTitle
                )
            )
            val targetsToInspect = listOf(resolvedPageUrl) + embedCandidateUrls.take(3)
            for (target in targetsToInspect) {
                ytDlpEngine.inspect(target).onSuccess { inspected ->
                    if (inspected.formats.isNotEmpty() && !inspected.isDrmProtected) {
                        val bestAudioUrl = inspected.formats.firstOrNull { it.isAudioOnly }?.streamUrl
                        val enrichedFormats = inspected.formats.map { fmt ->
                            if (fmt.isVideoOnly && fmt.companionAudioUrl == null && bestAudioUrl != null) {
                                fmt.copy(companionAudioUrl = bestAudioUrl)
                            } else fmt
                        }
                        val videoFormats = enrichedFormats.filter { !it.isAudioOnly }
                        val audioFormats = enrichedFormats.filter { it.isAudioOnly }

                        if (videoFormats.isNotEmpty()) {
                            addCandidate(
                                rawMediaUrl = target,
                                title = inspected.title,
                                thumb = inspected.thumbnailUrl ?: ogImage,
                                category = if (inspected.isLiveStream) MediaCategory.LIVE_STREAM else MediaCategory.VIDEO,
                                sourceType = "yt-dlp",
                                preProbedFormats = enrichedFormats,
                                durationSec = inspected.durationSeconds,
                                pageOriginUrl = target
                            )
                        } else if (audioFormats.isNotEmpty()) {
                            addCandidate(
                                rawMediaUrl = target,
                                title = inspected.title,
                                thumb = inspected.thumbnailUrl ?: ogImage,
                                category = MediaCategory.AUDIO,
                                sourceType = "yt-dlp",
                                preProbedFormats = audioFormats,
                                durationSec = inspected.durationSeconds,
                                pageOriginUrl = target
                            )
                        }
                    }
                }
            }
        }

        // Step C: WebView JS-rendered DOM + network sniffer (BEFORE <img> tags so dynamic videos aren't crowded out)
        if (useWebViewSniffer) {
            onProgress(
                ScanProgressUpdate(
                    statusLabel = "Inspecting JS-rendered DOM & dynamic video streams…",
                    progress = 0.70f,
                    pageTitle = pageTitle
                )
            )
            val webViewHits = sniffWithHeadlessWebView(resolvedPageUrl)
            webViewHits.forEach { hit ->
                val cat = inferCategory(hit.url, hit.fallbackCategory)
                addCandidate(
                    rawMediaUrl = hit.url,
                    title = hit.title,
                    thumb = hit.poster ?: ogImage,
                    category = cat,
                    sourceType = inferSourceType(hit.url)
                )
            }
        }

        // Step D: Gallery <img> discovery AFTER video/audio discovery
        if (doc != null) {
            doc.select("img[src], img[data-src]").forEachIndexed { idx, img ->
                val src = img.attr("abs:src").ifBlank { img.attr("abs:data-src") }
                val lower = src.substringBefore("?").lowercase()
                val w = img.attr("width").toIntOrNull() ?: 0
                val h = img.attr("height").toIntOrNull() ?: 0
                val looksTiny = (w in 1..64) || (h in 1..64) ||
                    lower.contains("favicon") || lower.contains("sprite") || lower.contains("pixel") || lower.contains("icon")
                if (src.isNotBlank() && !looksTiny && isDirectImageExtension(lower)) {
                    val alt = img.attr("alt").ifBlank { "$pageTitle — Image ${idx + 1}" }
                    addCandidate(src, alt, src, MediaCategory.IMAGE, "IMAGE")
                }
            }
        }

        if (discoveredMap.isEmpty()) {
            val errTitle = when {
                httpFailureCode == 401 || httpFailureCode == 403 ->
                    "Website restricted automated scan ($httpFailureMessage)."
                httpFailureMessage != null ->
                    "Scan failed ($httpFailureMessage) — no embedded video or audio streams found."
                else ->
                    "No public video, audio, or image streams were discovered on $domain."
            }
            return@withContext ScanProgressUpdate(
                statusLabel = "No downloadable media found",
                progress = 1f,
                pageTitle = pageTitle,
                errorMessage = errTitle,
                recoverySuggestion = if (!ytDlpEngine.isAvailable()) {
                    "Enable Termux yt-dlp in Setup Wizard/Engine Manager for dynamic video sites, or paste a direct .mp4 / .m3u8 URL."
                } else {
                    "Some sites protect streams behind login or DRM. Try pasting a direct stream URL."
                }
            ).also { onProgress(it) }
        }

        onProgress(
            ScanProgressUpdate(
                statusLabel = "Preparing stream formats (${discoveredMap.size} discovered)…",
                progress = 0.84f,
                pageTitle = pageTitle
            )
        )

        // Prioritize Video / Live / Audio FIRST so images never push videos out of the list
        val priorityMedia = discoveredMap.values
            .filter { it.category != MediaCategory.IMAGE }
            .sortedBy { candidatePriorityRank(it) }
            .take(45)
        val imageMedia = discoveredMap.values
            .filter { it.category == MediaCategory.IMAGE }
            .take((60 - priorityMedia.size).coerceAtLeast(15))

        val candidates = (priorityMedia + imageMedia).take(60)
        val bundles = mutableListOf<DiscoveredMediaBundle>()

        for (cand in candidates) {
            val itemId = UUID.randomUUID().toString()
            val formats = if (cand.preProbedFormats.isNotEmpty()) {
                cand.preProbedFormats.map { it.toEntity(itemId) }
            } else {
                probeCandidateFormats(itemId, cand)
            }
            val resLabels = formats.map { it.resolutionLabel }.distinct().ifEmpty { listOf("Best") }
            val firstFmt = formats.firstOrNull { !it.isAudioOnly } ?: formats.firstOrNull()
            val item = MediaItemEntity(
                itemId = itemId,
                scanId = scanId,
                pageUrl = cand.pageOriginUrl,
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

        val vCount = bundles.count { it.item.mediaType == MediaCategory.VIDEO.name || it.item.mediaType == MediaCategory.LIVE_STREAM.name }
        val aCount = bundles.count { it.item.mediaType == MediaCategory.AUDIO.name }
        val iCount = bundles.count { it.item.mediaType == MediaCategory.IMAGE.name }
        val finalState = ScanProgressUpdate(
            statusLabel = "Found $vCount video(s), $aCount audio, $iCount image(s)",
            progress = 1f,
            pageTitle = pageTitle,
            discoveredItems = bundles
        )
        onProgress(finalState)
        finalState
    }

    private suspend fun probeDirectUrlAsScanResult(validUrl: String, scanId: String): ScanProgressUpdate {
        val engine = engineCoordinator.selectEngineForUrl(validUrl)
        val inspected = engine.inspect(validUrl)
        return inspected.fold(
            onSuccess = { res ->
                val itemId = UUID.randomUUID().toString()
                val lowerPath = validUrl.substringBefore("?").lowercase()
                val cat = when {
                    res.isLiveStream -> MediaCategory.LIVE_STREAM
                    res.primaryContainer in setOf("JPG", "JPEG", "PNG", "WEBP", "GIF") || isDirectImageExtension(lowerPath) -> MediaCategory.IMAGE
                    res.formats.isNotEmpty() && res.formats.all { it.isAudioOnly } -> MediaCategory.AUDIO
                    else -> MediaCategory.VIDEO
                }
                val resLabels = res.formats.map { it.resolutionLabel }.distinct().ifEmpty {
                    listOf(if (cat == MediaCategory.IMAGE) "Original" else "Best")
                }
                val firstFmt = res.formats.firstOrNull { !it.isAudioOnly } ?: res.formats.firstOrNull()
                val item = MediaItemEntity(
                    itemId = itemId,
                    scanId = scanId,
                    pageUrl = validUrl,
                    mediaUrl = validUrl,
                    normalizedUrl = UrlSecurityValidator.normalizeUrl(validUrl),
                    title = res.title,
                    thumbnailUrl = if (cat == MediaCategory.IMAGE) validUrl else res.thumbnailUrl,
                    sourceWebsite = res.sourceDomain,
                    durationSeconds = res.durationSeconds,
                    primaryFormat = res.primaryContainer,
                    mediaType = cat.name,
                    availableResolutionsCsv = resLabels.joinToString(","),
                    videoCodec = firstFmt?.videoCodec,
                    audioCodec = firstFmt?.audioCodec,
                    fps = firstFmt?.fps,
                    estimatedSizeBytes = firstFmt?.estimatedSizeBytes,
                    sourceType = when {
                        lowerPath.endsWith(".m3u8") -> "HLS"
                        lowerPath.endsWith(".mpd") -> "DASH"
                        cat == MediaCategory.IMAGE -> "IMAGE"
                        else -> "DIRECT"
                    },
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
                        statusLabel = "Direct ${cat.name.lowercase()} ready",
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
        )
    }

    private fun candidatePriorityRank(cand: CandidateMedia): Int {
        return when {
            cand.sourceType == "yt-dlp" -> 0
            cand.category == MediaCategory.LIVE_STREAM -> 1
            cand.sourceType in setOf("HLS", "DASH") -> 2
            cand.category == MediaCategory.VIDEO -> 3
            cand.category == MediaCategory.AUDIO -> 4
            else -> 5
        }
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
        return withTimeoutOrNull(9500L) {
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
                            settings.userAgentString =
                                "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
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
                                val lowerPath = url.substringBefore("?").lowercase()
                                val accept = request.requestHeaders?.entries
                                    ?.firstOrNull { it.key.equals("Accept", ignoreCase = true) }
                                    ?.value?.lowercase().orEmpty()
                                val looksLikeVideoStream =
                                    (isDirectMediaExtension(lowerPath) && !isSegmentChunk(lowerPath)) ||
                                        lowerPath.contains("/videoplayback") ||
                                        accept.startsWith("video/") ||
                                        accept.startsWith("audio/")

                                if (looksLikeVideoStream) {
                                    val fallbackCat = if (accept.startsWith("audio/")) MediaCategory.AUDIO else MediaCategory.VIDEO
                                    hits[url] = WebViewHit(url = url, title = null, poster = null, fallbackCategory = fallbackCat)
                                }
                                return super.shouldInterceptRequest(view, request)
                            }

                            override fun onPageFinished(view: WebView?, url: String?) {
                                val js = """
                                    (function() {
                                      var out = [];
                                      var seen = {};
                                      function pushItem(u, t, p, cat) {
                                        if (!u || u.startsWith('blob:') || u.startsWith('data:') || seen[u]) return;
                                        seen[u] = true;
                                        out.push({url: u, title: t || document.title || '', poster: p || '', category: cat || 'VIDEO'});
                                      }
                                      document.querySelectorAll('video, source').forEach(function(el) {
                                        var src = el.currentSrc || el.src || el.getAttribute('data-src') || el.getAttribute('data-video-src') || el.getAttribute('data-mp4');
                                        pushItem(src, el.title || document.title, el.poster || '', 'VIDEO');
                                      });
                                      document.querySelectorAll('audio, audio source').forEach(function(el) {
                                        var src = el.currentSrc || el.src || el.getAttribute('data-src');
                                        pushItem(src, el.title || document.title, '', 'AUDIO');
                                      });
                                      if (window.performance && performance.getEntriesByType) {
                                        performance.getEntriesByType('resource').forEach(function(r) {
                                          var n = r.name || '';
                                          if (/\.(mp4|m3u8|mpd|webm|m4v|mov|mp3|m4a)(\?|$)/i.test(n)) {
                                            pushItem(n, document.title, '', 'VIDEO');
                                          }
                                        });
                                      }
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
                                                    val catStr = obj.optString("category", "VIDEO")
                                                    val cat = runCatching { MediaCategory.valueOf(catStr) }.getOrDefault(MediaCategory.VIDEO)
                                                    hits[u] = WebViewHit(
                                                        url = u,
                                                        title = obj.optString("title").takeIf { it.isNotBlank() },
                                                        poster = obj.optString("poster").takeIf { it.isNotBlank() },
                                                        fallbackCategory = cat
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    mainHandler.postDelayed({ finishOnce() }, 1400L)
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
        fun collectFromObj(obj: JSONObject) {
            val contentUrl = obj.optString("contentUrl").ifBlank { obj.optString("embedUrl") }
            if (contentUrl.isNotBlank()) {
                list.add(
                    CandidateMedia(
                        url = contentUrl,
                        normalizedUrl = UrlSecurityValidator.normalizeUrl(contentUrl),
                        pageOriginUrl = contentUrl,
                        title = obj.optString("name").ifBlank { pageTitle },
                        thumbnailUrl = obj.optString("thumbnailUrl").ifBlank { ogImage },
                        category = inferCategory(contentUrl, MediaCategory.VIDEO),
                        sourceType = inferSourceType(contentUrl)
                    )
                )
            }
            obj.optJSONArray("@graph")?.let { graph ->
                for (i in 0 until graph.length()) {
                    graph.optJSONObject(i)?.let(::collectFromObj)
                }
            }
        }
        runCatching {
            val trimmed = jsonRaw.trim()
            if (trimmed.startsWith("[")) {
                val arr = JSONArray(trimmed)
                for (i in 0 until arr.length()) {
                    arr.optJSONObject(i)?.let(::collectFromObj)
                }
            } else if (trimmed.startsWith("{")) {
                collectFromObj(JSONObject(trimmed))
            }
        }
        return list
    }

    private fun isDirectMediaExtension(lowerPath: String): Boolean {
        return listOf(
            ".mp4", ".m3u8", ".mpd", ".webm", ".m4v", ".mov", ".mkv",
            ".mp3", ".m4a", ".flac", ".wav", ".opus", ".ogg"
        ).any { lowerPath.endsWith(it) }
    }

    private fun isDirectImageExtension(lowerPath: String): Boolean {
        return listOf(".jpg", ".jpeg", ".png", ".webp", ".gif").any { lowerPath.endsWith(it) }
    }

    private fun isSegmentChunk(lowerPath: String): Boolean {
        return lowerPath.endsWith(".ts") || lowerPath.endsWith(".m4s")
    }

    private fun inferCategory(url: String, defaultCategory: MediaCategory = MediaCategory.VIDEO): MediaCategory {
        val p = url.substringBefore("?").lowercase()
        return when {
            p.endsWith(".mp3") || p.endsWith(".m4a") || p.endsWith(".flac") ||
                p.endsWith(".wav") || p.endsWith(".opus") || p.endsWith(".ogg") -> MediaCategory.AUDIO
            p.endsWith(".jpg") || p.endsWith(".jpeg") || p.endsWith(".png") ||
                p.endsWith(".webp") || p.endsWith(".gif") -> MediaCategory.IMAGE
            else -> defaultCategory
        }
    }

    private fun inferSourceType(url: String): String {
        val p = url.substringBefore("?").lowercase()
        return when {
            p.endsWith(".m3u8") -> "HLS"
            p.endsWith(".mpd") -> "DASH"
            p.endsWith(".mp4") -> "MP4"
            p.endsWith(".webm") -> "WebM"
            p.endsWith(".mkv") -> "MKV"
            p.endsWith(".mp3") || p.endsWith(".m4a") -> "Audio"
            p.endsWith(".jpg") || p.endsWith(".jpeg") || p.endsWith(".png") || p.endsWith(".webp") || p.endsWith(".gif") -> "Image"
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
            p.endsWith(".m4v") -> "M4V"
            p.endsWith(".mp3") -> "MP3"
            p.endsWith(".m4a") -> "M4A"
            p.endsWith(".flac") -> "FLAC"
            p.endsWith(".wav") -> "WAV"
            p.endsWith(".opus") -> "OPUS"
            p.endsWith(".ogg") -> "OGG"
            p.endsWith(".png") -> "PNG"
            p.endsWith(".webp") -> "WEBP"
            p.endsWith(".gif") -> "GIF"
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
        val pageOriginUrl: String,
        val title: String,
        val thumbnailUrl: String?,
        val category: MediaCategory,
        val sourceType: String,
        var durationSeconds: Long? = null,
        var isDrm: Boolean = false,
        val preProbedFormats: List<ParsedFormatVariant> = emptyList()
    )

    private data class WebViewHit(
        val url: String,
        val title: String?,
        val poster: String?,
        val fallbackCategory: MediaCategory = MediaCategory.VIDEO
    )
}
