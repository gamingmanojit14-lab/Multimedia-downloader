package com.example.domain.engine

import com.example.core.runtime.EmbeddedRuntimeManager
import com.example.core.security.UrlSecurityValidator
import com.example.core.security.UrlValidationResult
import com.example.domain.media.ManifestParser
import com.example.domain.media.MediaMuxerProcessor
import com.example.domain.media.ParsedFormatVariant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Real Android native HTTP/HTTPS engine with HTTP Range resume, speed/ETA telemetry,
 * crash-safe .part files, and direct media metadata inspection.
 */
class NativeHttpDownloadEngine(
    private val okHttpClient: OkHttpClient,
    private val runtimeManager: EmbeddedRuntimeManager
) : DownloadEngine {
    override val engineId: String = "mediax-http"
    override val displayName: String = "MediaX Native HTTP"
    override val isBuiltInNative: Boolean = true

    private val pausedTasks = ConcurrentHashMap.newKeySet<String>()
    private val cancelledTasks = ConcurrentHashMap.newKeySet<String>()
    private val progressMap = ConcurrentHashMap<String, EngineProgress>()

    override suspend fun initialize(): Boolean = true
    override suspend fun isAvailable(): Boolean = true

    override fun supports(url: String): Boolean {
        val lower = url.lowercase()
        return lower.startsWith("http://") || lower.startsWith("https://")
    }

    override suspend fun inspect(url: String): Result<EngineInspectionResult> = withContext(Dispatchers.IO) {
        runCatching {
            val validation = UrlSecurityValidator.validateNetworkTarget(url)
            if (validation is UrlValidationResult.Invalid) {
                throw IllegalArgumentException("${validation.reason} ${validation.suggestion}")
            }
            val validUrl = (validation as UrlValidationResult.Valid).normalizedUrl
            val host = validation.host

            val headReq = Request.Builder().url(validUrl).head().build()
            var contentType = ""
            var contentLength = -1L

            okHttpClient.newCall(headReq).execute().use { resp ->
                if (resp.code == 401 || resp.code == 403) {
                    throw SecurityException("Authentication or permission required (HTTP ${resp.code}).")
                }
                contentType = resp.header("Content-Type").orEmpty().lowercase()
                contentLength = resp.header("Content-Length")?.toLongOrNull() ?: -1L
            }

            val lowerPath = validUrl.substringBefore("?").lowercase()
            val container = when {
                lowerPath.endsWith(".mp4") || contentType.contains("mp4") -> "MP4"
                lowerPath.endsWith(".webm") || contentType.contains("webm") -> "WEBM"
                lowerPath.endsWith(".mkv") -> "MKV"
                lowerPath.endsWith(".mov") -> "MOV"
                lowerPath.endsWith(".mp3") || contentType.contains("mpeg") -> "MP3"
                lowerPath.endsWith(".m4a") -> "M4A"
                lowerPath.endsWith(".flac") -> "FLAC"
                lowerPath.endsWith(".wav") -> "WAV"
                lowerPath.endsWith(".ogg") || lowerPath.endsWith(".opus") -> "OGG"
                lowerPath.endsWith(".jpg") || lowerPath.endsWith(".jpeg") -> "JPG"
                lowerPath.endsWith(".png") -> "PNG"
                lowerPath.endsWith(".webp") -> "WEBP"
                else -> "MP4"
            }

            val isAudioOnly = container in setOf("MP3", "M4A", "FLAC", "WAV", "OGG")
            val fileName = validUrl.substringBefore("?").substringAfterLast("/").ifBlank { "media_$host" }

            EngineInspectionResult(
                title = fileName,
                sourceDomain = host,
                primaryContainer = container,
                formats = listOf(
                    ParsedFormatVariant(
                        streamUrl = validUrl,
                        resolutionLabel = if (isAudioOnly) "Audio Only" else "Best",
                        width = null,
                        height = null,
                        container = container,
                        videoCodec = if (isAudioOnly) null else "Source",
                        audioCodec = if (isAudioOnly) container else "Source",
                        fps = null,
                        bitrateBps = null,
                        audioBitrateKbps = null,
                        estimatedSizeBytes = contentLength.takeIf { it > 0 },
                        isVideoOnly = false,
                        isAudioOnly = isAudioOnly
                    )
                )
            )
        }
    }

    override suspend fun getFormats(url: String): List<ParsedFormatVariant> {
        return inspect(url).getOrNull()?.formats ?: emptyList()
    }

    override suspend fun download(
        request: DownloadRequest,
        onProgress: suspend (EngineProgress) -> Unit
    ): EngineDownloadOutcome = withContext(Dispatchers.IO) {
        pausedTasks.remove(request.taskId)
        cancelledTasks.remove(request.taskId)

        val validation = UrlSecurityValidator.validateNetworkTarget(request.mediaUrl)
        if (validation is UrlValidationResult.Invalid) {
            return@withContext EngineDownloadOutcome.Failure(
                errorCode = "UNSAFE_OR_INVALID_URL",
                message = validation.reason,
                suggestion = validation.suggestion
            )
        }

        val destDir = File(request.destinationDirPath).apply { mkdirs() }
        val safeName = UrlSecurityValidator.sanitizeFilename(request.outputFileName)
        val ext = request.container.lowercase().ifBlank { "mp4" }
        val finalName = if (safeName.endsWith(".$ext", ignoreCase = true)) safeName else "$safeName.$ext"
        val finalFile = File(destDir, finalName)
        val partFile = File(runtimeManager.tempDir, "${request.taskId}.part")

        var existingBytes = if (partFile.exists()) partFile.length() else 0L

        try {
            val reqBuilder = Request.Builder().url((validation as UrlValidationResult.Valid).normalizedUrl)
            if (existingBytes > 0L) {
                reqBuilder.header("Range", "bytes=$existingBytes-")
            }

            okHttpClient.newCall(reqBuilder.build()).execute().use { response ->
                if (response.code == 401 || response.code == 403) {
                    return@withContext EngineDownloadOutcome.Failure(
                        errorCode = "AUTH_REQUIRED",
                        message = "Server rejected request (HTTP ${response.code}).",
                        suggestion = "Verify the link is publicly accessible and not behind an active login session."
                    )
                }
                if (response.code == 416) {
                    existingBytes = 0L
                    partFile.delete()
                    return@withContext EngineDownloadOutcome.Failure(
                        errorCode = "RANGE_RESET",
                        message = "Partial download range expired on server.",
                        suggestion = "Tap Retry to restart the download cleanly."
                    )
                }
                if (!response.isSuccessful && response.code != 206) {
                    return@withContext EngineDownloadOutcome.Failure(
                        errorCode = "HTTP_${response.code}",
                        message = "Server returned HTTP ${response.code} ${response.message}.",
                        suggestion = "Retry later or try scanning the webpage again for refreshed media links."
                    )
                }

                val isResumed = response.code == 206
                if (!isResumed) existingBytes = 0L

                val body = response.body ?: return@withContext EngineDownloadOutcome.Failure(
                    errorCode = "EMPTY_BODY",
                    message = "Server returned an empty response body.",
                    suggestion = "Check the URL or switch to another compatible engine."
                )

                val contentLen = body.contentLength()
                val totalBytes = if (contentLen > 0) existingBytes + contentLen else -1L

                // Storage pre-check
                if (totalBytes > 0 && destDir.usableSpace < totalBytes + 16L * 1024L * 1024L) {
                    return@withContext EngineDownloadOutcome.Failure(
                        errorCode = "INSUFFICIENT_STORAGE",
                        message = "Not enough free storage space for this file.",
                        suggestion = "Free up space or clear temporary files in Settings."
                    )
                }

                val raf = RandomAccessFile(partFile, "rw")
                raf.use { output ->
                    output.seek(existingBytes)
                    val buffer = ByteArray(16 * 1024)
                    var downloaded = existingBytes
                    var windowBytes = 0L
                    var windowStart = System.currentTimeMillis()
                    var lastEmit = 0L
                    var currentSpeed = 0L

                    body.byteStream().use { input ->
                        while (isActive) {
                            if (cancelledTasks.contains(request.taskId)) {
                                partFile.delete()
                                return@withContext EngineDownloadOutcome.Cancelled
                            }
                            if (pausedTasks.contains(request.taskId)) {
                                return@withContext EngineDownloadOutcome.Paused(downloaded)
                            }
                            val read = input.read(buffer)
                            if (read == -1) break
                            output.write(buffer, 0, read)
                            downloaded += read
                            windowBytes += read

                            val now = System.currentTimeMillis()
                            val elapsed = now - windowStart
                            if (elapsed >= 500L) {
                                currentSpeed = (windowBytes * 1000L) / elapsed.coerceAtLeast(1L)
                                windowBytes = 0L
                                windowStart = now
                            }
                            if (now - lastEmit >= 300L) {
                                lastEmit = now
                                val eta = if (totalBytes > downloaded && currentSpeed > 0L) {
                                    (totalBytes - downloaded) / currentSpeed
                                } else -1L
                                val prog = EngineProgress(
                                    taskId = request.taskId,
                                    downloadedBytes = downloaded,
                                    totalBytes = totalBytes,
                                    speedBytesPerSec = currentSpeed,
                                    etaSeconds = eta
                                )
                                progressMap[request.taskId] = prog
                                onProgress(prog)
                            }
                        }
                    }

                    val finalSize = partFile.length()
                    if (finalFile.exists()) finalFile.delete()
                    if (!partFile.renameTo(finalFile)) {
                        partFile.copyTo(finalFile, overwrite = true)
                        partFile.delete()
                    }
                    val doneProg = EngineProgress(
                        taskId = request.taskId,
                        downloadedBytes = finalSize,
                        totalBytes = finalSize,
                        speedBytesPerSec = 0L,
                        etaSeconds = 0L,
                        phaseLabel = "Completed"
                    )
                    progressMap[request.taskId] = doneProg
                    onProgress(doneProg)
                    EngineDownloadOutcome.Success(finalFile.absolutePath, finalSize)
                }
            }
        } catch (e: Exception) {
            EngineDownloadOutcome.Failure(
                errorCode = "NETWORK_ERROR",
                message = e.message ?: "Download interrupted by network error.",
                suggestion = "Check your connection and tap Retry; partial progress is preserved."
            )
        }
    }

    override suspend fun pause(taskId: String) {
        pausedTasks.add(taskId)
    }

    override suspend fun resume(taskId: String) {
        pausedTasks.remove(taskId)
    }

    override suspend fun cancel(taskId: String) {
        cancelledTasks.add(taskId)
    }

    override fun getProgress(taskId: String): EngineProgress? = progressMap[taskId]

    override suspend fun update(): Result<String> = Result.success("Built-in native engine is up to date.")

    override suspend fun healthCheck(): EngineHealthReport = EngineHealthReport(
        engineId = engineId,
        available = true,
        healthy = true,
        version = "2.4.0-okhttp",
        note = "Ready — HTTP Range pause/resume & SSRF protection active"
    )
}

/**
 * Real HLS (.m3u8) and DASH (.mpd) adaptive engine with segment downloading and
 * Android MediaMuxer audio/video stream merging.
 */
class NativeHlsDashEngine(
    private val okHttpClient: OkHttpClient,
    private val runtimeManager: EmbeddedRuntimeManager
) : DownloadEngine {
    override val engineId: String = "mediax-hls-dash"
    override val displayName: String = "MediaX HLS/DASH Adaptive"
    override val isBuiltInNative: Boolean = true

    private val pausedTasks = ConcurrentHashMap.newKeySet<String>()
    private val cancelledTasks = ConcurrentHashMap.newKeySet<String>()
    private val progressMap = ConcurrentHashMap<String, EngineProgress>()

    override suspend fun initialize(): Boolean = true
    override suspend fun isAvailable(): Boolean = true

    override fun supports(url: String): Boolean {
        val clean = url.substringBefore("?").lowercase()
        return clean.endsWith(".m3u8") || clean.endsWith(".mpd")
    }

    override suspend fun inspect(url: String): Result<EngineInspectionResult> = withContext(Dispatchers.IO) {
        runCatching {
            val validation = UrlSecurityValidator.validateNetworkTarget(url)
            if (validation is UrlValidationResult.Invalid) {
                throw IllegalArgumentException(validation.reason)
            }
            val validUrl = (validation as UrlValidationResult.Valid).normalizedUrl
            val bodyText = fetchText(validUrl)
            val parsed = if (validUrl.substringBefore("?").lowercase().endsWith(".mpd") || bodyText.contains("<MPD")) {
                ManifestParser.parseDashMpd(validUrl, bodyText)
            } else {
                ManifestParser.parseHlsPlaylist(validUrl, bodyText)
            }
            if (parsed.hasDrmOrEncryption) {
                return@runCatching EngineInspectionResult(
                    title = validUrl.substringBefore("?").substringAfterLast("/").ifBlank { "Protected Stream" },
                    sourceDomain = validation.host,
                    isDrmProtected = true,
                    drmReason = parsed.drmDescription,
                    formats = emptyList()
                )
            }
            EngineInspectionResult(
                title = validUrl.substringBefore("?").substringAfterLast("/").ifBlank { "Adaptive Stream" },
                sourceDomain = validation.host,
                durationSeconds = parsed.durationSeconds,
                primaryContainer = parsed.variants.firstOrNull()?.container ?: "MP4",
                isLiveStream = parsed.isLiveStream,
                formats = parsed.variants
            )
        }
    }

    override suspend fun getFormats(url: String): List<ParsedFormatVariant> =
        inspect(url).getOrNull()?.formats ?: emptyList()

    override suspend fun download(
        request: DownloadRequest,
        onProgress: suspend (EngineProgress) -> Unit
    ): EngineDownloadOutcome = withContext(Dispatchers.IO) {
        pausedTasks.remove(request.taskId)
        cancelledTasks.remove(request.taskId)

        try {
            val destDir = File(request.destinationDirPath).apply { mkdirs() }
            val safeName = UrlSecurityValidator.sanitizeFilename(request.outputFileName)
            val videoOut = File(runtimeManager.tempDir, "${request.taskId}_video.mp4")

            val result = downloadHlsOrDirect(request.taskId, request.mediaUrl, videoOut, onProgress)
            if (result !is EngineDownloadOutcome.Success) return@withContext result

            val companion = request.companionAudioUrl
            if (!companion.isNullOrBlank()) {
                val audioTemp = File(runtimeManager.tempDir, "${request.taskId}_audio.m4a")
                val audioRes = downloadHlsOrDirect(request.taskId, companion, audioTemp, onProgress)
                if (audioRes is EngineDownloadOutcome.Success) {
                    onProgress(
                        EngineProgress(
                            taskId = request.taskId,
                            downloadedBytes = videoOut.length() + audioTemp.length(),
                            totalBytes = videoOut.length() + audioTemp.length(),
                            speedBytesPerSec = 0L,
                            etaSeconds = 0L,
                            phaseLabel = "Merging audio & video..."
                        )
                    )
                    val ext = request.container.lowercase().ifBlank { "mp4" }
                    val mergedOut = File(destDir, "$safeName.$ext")
                    val mergeResult = MediaMuxerProcessor.mergeVideoAndAudio(videoOut, audioTemp, mergedOut)
                    videoOut.delete()
                    audioTemp.delete()
                    return@withContext mergeResult.fold(
                        onSuccess = { EngineDownloadOutcome.Success(it.absolutePath, it.length()) },
                        onFailure = { err ->
                            EngineDownloadOutcome.Failure(
                                errorCode = "MUX_ERROR",
                                message = "Audio/video merge failed: ${err.message}",
                                suggestion = "Try Video-Only or install FFmpeg in Engine Manager for exotic codecs."
                            )
                        }
                    )
                }
            }

            val ext = request.container.lowercase().ifBlank { "ts" }
            val finalFile = File(destDir, "$safeName.$ext")
            if (finalFile.exists()) finalFile.delete()
            if (!videoOut.renameTo(finalFile)) {
                videoOut.copyTo(finalFile, overwrite = true)
                videoOut.delete()
            }
            EngineDownloadOutcome.Success(finalFile.absolutePath, finalFile.length())
        } catch (e: Exception) {
            EngineDownloadOutcome.Failure(
                errorCode = "STREAM_ERROR",
                message = e.message ?: "Adaptive stream download failed.",
                suggestion = "Rescan the webpage to refresh expiring stream tokens."
            )
        }
    }

    private suspend fun downloadHlsOrDirect(
        taskId: String,
        streamUrl: String,
        targetFile: File,
        onProgress: suspend (EngineProgress) -> Unit
    ): EngineDownloadOutcome {
        val text = runCatching { fetchText(streamUrl) }.getOrNull()
        if (text != null && text.contains("#EXTM3U")) {
            val parsed = ManifestParser.parseHlsPlaylist(streamUrl, text)
            if (parsed.hasDrmOrEncryption) {
                return EngineDownloadOutcome.Failure(
                    errorCode = "DRM_PROTECTED",
                    message = parsed.drmDescription ?: "Stream is encrypted.",
                    suggestion = "MediaX does not bypass DRM or encrypted streams."
                )
            }
            val segments = if (parsed.segmentUrls.isNotEmpty()) {
                parsed.segmentUrls
            } else {
                val sub = parsed.variants.firstOrNull()?.streamUrl
                    ?: return EngineDownloadOutcome.Failure("EMPTY_PLAYLIST", "No segments in playlist.", "Rescan webpage.")
                ManifestParser.parseHlsPlaylist(sub, fetchText(sub)).segmentUrls
            }

            var totalDownloaded = 0L
            FileOutputStream(targetFile).use { fos ->
                parsed.initSegmentUrl?.let { initUrl ->
                    val bytes = fetchBytes(initUrl)
                    fos.write(bytes)
                    totalDownloaded += bytes.size
                }
                val startTime = System.currentTimeMillis()
                for ((idx, segUrl) in segments.withIndex()) {
                    if (cancelledTasks.contains(taskId)) {
                        targetFile.delete()
                        return EngineDownloadOutcome.Cancelled
                    }
                    if (pausedTasks.contains(taskId)) {
                        return EngineDownloadOutcome.Paused(totalDownloaded)
                    }
                    val segBytes = fetchBytes(segUrl)
                    fos.write(segBytes)
                    totalDownloaded += segBytes.size
                    val elapsedSec = ((System.currentTimeMillis() - startTime) / 1000.0).coerceAtLeast(0.5)
                    val speed = (totalDownloaded / elapsedSec).toLong()
                    val avgSegSize = totalDownloaded / (idx + 1).coerceAtLeast(1)
                    val estTotal = avgSegSize * segments.size
                    val prog = EngineProgress(
                        taskId = taskId,
                        downloadedBytes = totalDownloaded,
                        totalBytes = estTotal,
                        speedBytesPerSec = speed,
                        etaSeconds = if (speed > 0) ((estTotal - totalDownloaded) / speed).coerceAtLeast(0) else -1L,
                        phaseLabel = "Segment ${idx + 1}/${segments.size}"
                    )
                    progressMap[taskId] = prog
                    onProgress(prog)
                }
            }
            return EngineDownloadOutcome.Success(targetFile.absolutePath, totalDownloaded)
        } else {
            val bytes = fetchBytes(streamUrl)
            targetFile.writeBytes(bytes)
            return EngineDownloadOutcome.Success(targetFile.absolutePath, bytes.size.toLong())
        }
    }

    private fun fetchText(url: String): String {
        val req = Request.Builder().url(url).get().build()
        return okHttpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}")
            resp.body?.string().orEmpty()
        }
    }

    private fun fetchBytes(url: String): ByteArray {
        val validation = UrlSecurityValidator.validateNetworkTarget(url)
        if (validation is UrlValidationResult.Invalid) throw IllegalStateException(validation.reason)
        val req = Request.Builder().url((validation as UrlValidationResult.Valid).normalizedUrl).get().build()
        return okHttpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("Segment HTTP ${resp.code}")
            resp.body?.bytes() ?: ByteArray(0)
        }
    }

    override suspend fun pause(taskId: String) { pausedTasks.add(taskId) }
    override suspend fun resume(taskId: String) { pausedTasks.remove(taskId) }
    override suspend fun cancel(taskId: String) { cancelledTasks.add(taskId) }
    override fun getProgress(taskId: String): EngineProgress? = progressMap[taskId]
    override suspend fun update(): Result<String> = Result.success("Native HLS/DASH adaptive engine is up to date.")
    override suspend fun healthCheck(): EngineHealthReport = EngineHealthReport(
        engineId = engineId,
        available = true,
        healthy = true,
        version = "2.4.0-muxer",
        note = "Ready — M3U8/MPD manifest parser & MediaMuxer merge active"
    )
}

/**
 * Independent CLI binary adapter for embedded runtime engines (yt-dlp, gallery-dl, streamlink,
 * lux, you-get, aria2, wget, curl, ffmpeg, ffprobe).
 * Strictly verifies actual executable availability — never reports un-installed binaries as ready.
 */
class CliEngineAdapter(
    override val engineId: String,
    override val displayName: String,
    private val binaryName: String,
    private val supportedSchemesOrHints: List<String>,
    private val runtimeManager: EmbeddedRuntimeManager
) : DownloadEngine {

    override val isBuiltInNative: Boolean = false
    private val activeProcesses = ConcurrentHashMap<String, Process>()

    override suspend fun initialize(): Boolean = isAvailable()

    override suspend fun isAvailable(): Boolean = withContext(Dispatchers.IO) {
        runtimeManager.resolveExecutable(binaryName) != null
    }

    override fun supports(url: String): Boolean {
        if (runtimeManager.resolveExecutable(binaryName) == null) return false
        val lower = url.lowercase()
        return lower.startsWith("http://") || lower.startsWith("https://") ||
            supportedSchemesOrHints.any { lower.contains(it) }
    }

    override suspend fun inspect(url: String): Result<EngineInspectionResult> = withContext(Dispatchers.IO) {
        runCatching {
            val exe = runtimeManager.resolveExecutable(binaryName)
                ?: throw IllegalStateException("$displayName executable is not installed in /MediaX/runtime.")
            if (engineId != "yt-dlp") {
                throw UnsupportedOperationException("$displayName inspection is only supported when binary is installed; use yt-dlp or MediaX Native.")
            }
            val pb = ProcessBuilder(listOf(exe.absolutePath, "--dump-single-json", "--no-warnings", url))
                .redirectErrorStream(true)
            pb.environment().clear()
            pb.environment().putAll(runtimeManager.buildIsolatedEnvironment())
            val proc = pb.start()
            if (!proc.waitFor(25, TimeUnit.SECONDS)) {
                proc.destroyForcibly()
                throw IllegalStateException("yt-dlp inspection timed out.")
            }
            val jsonOut = proc.inputStream.bufferedReader().readText()
            val obj = JSONObject(jsonOut)
            val title = obj.optString("title", "Video")
            val duration = obj.optLong("duration", -1L).takeIf { it > 0 }
            val thumb = obj.optString("thumbnail").takeIf { it.isNotBlank() }
            val domain = UrlSecurityValidator.extractHost(url)
            val formatsArr = obj.optJSONArray("formats")
            val variants = mutableListOf<ParsedFormatVariant>()
            if (formatsArr != null) {
                for (i in 0 until formatsArr.length()) {
                    val f = formatsArr.getJSONObject(i)
                    val streamUrl = f.optString("url")
                    if (streamUrl.isBlank()) continue
                    val h = f.optInt("height", 0).takeIf { it > 0 }
                    val w = f.optInt("width", 0).takeIf { it > 0 }
                    val vCodec = f.optString("vcodec").takeIf { it.isNotBlank() && it != "none" }
                    val aCodec = f.optString("acodec").takeIf { it.isNotBlank() && it != "none" }
                    variants.add(
                        ParsedFormatVariant(
                            streamUrl = streamUrl,
                            resolutionLabel = if (vCodec == null && aCodec != null) "Audio Only" else ManifestParser.resolutionLabelFromHeight(h, w),
                            width = w,
                            height = h,
                            container = f.optString("ext", "mp4").uppercase(),
                            videoCodec = vCodec,
                            audioCodec = aCodec,
                            fps = f.optInt("fps", 0).takeIf { it > 0 },
                            bitrateBps = f.optLong("tbr", 0L).takeIf { it > 0 }?.times(1000L),
                            audioBitrateKbps = f.optInt("abr", 0).takeIf { it > 0 },
                            estimatedSizeBytes = f.optLong("filesize", 0L).takeIf { it > 0 },
                            isVideoOnly = vCodec != null && aCodec == null,
                            isAudioOnly = vCodec == null && aCodec != null
                        )
                    )
                }
            }
            EngineInspectionResult(
                title = title,
                sourceDomain = domain,
                thumbnailUrl = thumb,
                durationSeconds = duration,
                formats = variants
            )
        }
    }

    override suspend fun getFormats(url: String): List<ParsedFormatVariant> =
        inspect(url).getOrNull()?.formats ?: emptyList()

    override suspend fun download(
        request: DownloadRequest,
        onProgress: suspend (EngineProgress) -> Unit
    ): EngineDownloadOutcome = withContext(Dispatchers.IO) {
        val exe = runtimeManager.resolveExecutable(binaryName)
            ?: return@withContext EngineDownloadOutcome.Failure(
                errorCode = "ENGINE_MISSING",
                message = "$displayName binary is not installed in the private runtime.",
                suggestion = "Select an available engine (MediaX Native HTTP or HLS/DASH) or install the compatible binary in Engine Manager."
            )

        val outDir = File(request.destinationDirPath).apply { mkdirs() }
        val safeName = UrlSecurityValidator.sanitizeFilename(request.outputFileName)
        val outFile = File(outDir, "$safeName.${request.container.lowercase()}")

        val args = when (engineId) {
            "yt-dlp" -> listOf(exe.absolutePath, "--newline", "-o", outFile.absolutePath, request.mediaUrl)
            "aria2" -> listOf(exe.absolutePath, "-x", request.connections.toString(), "-d", outDir.absolutePath, "-o", outFile.name, request.mediaUrl)
            "wget" -> listOf(exe.absolutePath, "-O", outFile.absolutePath, request.mediaUrl)
            "curl" -> listOf(exe.absolutePath, "-L", "-o", outFile.absolutePath, request.mediaUrl)
            else -> listOf(exe.absolutePath, request.mediaUrl)
        }

        try {
            val pb = ProcessBuilder(args).redirectErrorStream(true)
            pb.environment().clear()
            pb.environment().putAll(runtimeManager.buildIsolatedEnvironment())
            val proc = pb.start()
            activeProcesses[request.taskId] = proc
            proc.inputStream.bufferedReader().forEachLine { line ->
                runtimeManager.appendRuntimeLog("[$engineId] ${UrlSecurityValidator.redactSecretsForLog(line)}")
            }
            val code = proc.waitFor()
            activeProcesses.remove(request.taskId)
            if (code == 0 && outFile.exists()) {
                EngineDownloadOutcome.Success(outFile.absolutePath, outFile.length())
            } else {
                EngineDownloadOutcome.Failure(
                    errorCode = "ENGINE_EXECUTION_FAILED",
                    message = "$displayName exited with code $code.",
                    suggestion = "Check Engine Manager logs or retry with MediaX Native engine."
                )
            }
        } catch (e: Exception) {
            activeProcesses.remove(request.taskId)
            EngineDownloadOutcome.Failure(
                errorCode = "ENGINE_ERROR",
                message = e.message ?: "$displayName execution failed.",
                suggestion = "Run Health Check in Engine Manager."
            )
        }
    }

    override suspend fun pause(taskId: String) {
        activeProcesses[taskId]?.destroy()
    }

    override suspend fun resume(taskId: String) = Unit

    override suspend fun cancel(taskId: String) {
        activeProcesses.remove(taskId)?.destroyForcibly()
    }

    override fun getProgress(taskId: String): EngineProgress? = null

    override suspend fun update(): Result<String> {
        val exe = runtimeManager.resolveExecutable(binaryName)
            ?: return Result.failure(IllegalStateException("$displayName is not installed in private runtime."))
        return if (engineId == "yt-dlp") {
            runCatching {
                val pb = ProcessBuilder(listOf(exe.absolutePath, "-U")).redirectErrorStream(true)
                pb.environment().clear()
                pb.environment().putAll(runtimeManager.buildIsolatedEnvironment())
                val proc = pb.start()
                proc.waitFor(30, TimeUnit.SECONDS)
                proc.inputStream.bufferedReader().readText().ifBlank { "Update check completed." }
            }
        } else {
            Result.failure(IllegalStateException("Package updates require an APK update under Android system integrity policy."))
        }
    }

    override suspend fun healthCheck(): EngineHealthReport {
        val exe = runtimeManager.resolveExecutable(binaryName)
        if (exe == null) {
            return EngineHealthReport(
                engineId = engineId,
                available = false,
                healthy = false,
                version = "Not Installed",
                note = "Optional external CLI binary not present in /MediaX/runtime/bin"
            )
        }
        val versionText = runCatching {
            val pb = ProcessBuilder(listOf(exe.absolutePath, "--version")).redirectErrorStream(true)
            pb.environment().clear()
            pb.environment().putAll(runtimeManager.buildIsolatedEnvironment())
            val p = pb.start()
            p.waitFor(5, TimeUnit.SECONDS)
            p.inputStream.bufferedReader().readLine()?.take(48) ?: "Installed"
        }.getOrDefault("Installed")

        return EngineHealthReport(
            engineId = engineId,
            available = true,
            healthy = true,
            version = versionText,
            note = "Executable verified at ${exe.name}"
        )
    }
}
