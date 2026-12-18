package com.example.domain.engine

import com.example.core.security.UrlSecurityValidator
import com.example.core.termux.TermuxConnectionManager
import com.example.core.termux.TermuxConstants
import com.example.core.termux.TermuxPackageManager
import com.example.core.termux.TermuxTaskController
import com.example.domain.media.ManifestParser
import com.example.domain.media.ParsedFormatVariant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * Unified Termux Engine Backend executing verified Linux engines inside com.termux
 * via RUN_COMMAND Intent and TermuxTaskController.
 */
class TermuxEngineAdapter(
    override val engineId: String,
    override val displayName: String,
    private val executableName: String,
    private val termuxConnectionManager: TermuxConnectionManager,
    private val termuxPackageManager: TermuxPackageManager,
    private val termuxTaskController: TermuxTaskController
) : DownloadEngine {

    override val isBuiltInNative: Boolean = false

    override suspend fun initialize(): Boolean = isAvailable()

    override suspend fun isAvailable(): Boolean = withContext(Dispatchers.IO) {
        val snap = termuxConnectionManager.snapshot.value
        snap.isTermuxInstalled &&
            snap.hasRunCommandPermission &&
            snap.isUserAuthorized &&
            snap.tools[engineId]?.isHealthy == true
    }

    override fun supports(url: String): Boolean {
        val snap = termuxConnectionManager.snapshot.value
        if (snap.tools[engineId]?.isHealthy != true) return false
        val lower = url.lowercase()
        return lower.startsWith("http://") || lower.startsWith("https://")
    }

    override suspend fun inspect(url: String): Result<EngineInspectionResult> = withContext(Dispatchers.IO) {
        if (engineId != "yt-dlp") {
            return@withContext Result.failure(
                UnsupportedOperationException("$displayName does not provide structured format inspection; use yt-dlp or MediaX Native.")
            )
        }
        val tool = termuxConnectionManager.getToolStatus("yt-dlp")
        if (tool?.isHealthy != true) {
            return@withContext Result.failure(IllegalStateException("yt-dlp is not installed in Termux."))
        }
        val jsonResult = termuxTaskController.inspectWithYtDlp(url)
        jsonResult.mapCatching { jsonOut ->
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
            val sorted = variants.sortedByDescending { it.height ?: 0 }
            val bestAudio = sorted.firstOrNull { it.isAudioOnly }?.streamUrl
            val enriched = sorted.map { v ->
                if (v.isVideoOnly && v.companionAudioUrl == null && bestAudio != null) {
                    v.copy(companionAudioUrl = bestAudio)
                } else v
            }
            EngineInspectionResult(
                title = title,
                sourceDomain = domain,
                thumbnailUrl = thumb,
                durationSeconds = duration,
                formats = enriched
            )
        }
    }

    override suspend fun getFormats(url: String): List<ParsedFormatVariant> =
        inspect(url).getOrNull()?.formats ?: emptyList()

    override suspend fun download(
        request: DownloadRequest,
        onProgress: suspend (EngineProgress) -> Unit
    ): EngineDownloadOutcome = withContext(Dispatchers.IO) {
        if (!isAvailable()) {
            return@withContext EngineDownloadOutcome.Failure(
                errorCode = "TERMUX_ENGINE_UNAVAILABLE",
                message = "$displayName is not ready in Termux.",
                suggestion = "Open Engine Manager to verify Termux connection or install $displayName."
            )
        }

        val startRes = when (engineId) {
            "yt-dlp" -> {
                val height = Regex("""(\d{3,4})p""").find(request.resolutionLabel)?.groupValues?.getOrNull(1)
                val fmtExpr = when {
                    request.category == "AUDIO" || request.resolutionLabel.equals("Audio Only", ignoreCase = true) ->
                        "bestaudio/best"
                    height != null ->
                        "bestvideo[height=$height]+bestaudio/bestvideo[height<=$height]+bestaudio/best[height=$height]/best[height<=$height]/best"
                    else ->
                        "bestvideo+bestaudio/best"
                }
                termuxTaskController.startYtDlpTask(
                    taskId = request.taskId,
                    url = request.originalUrl.ifBlank { request.mediaUrl },
                    formatExpression = fmtExpr,
                    outputBaseName = request.outputFileName
                )
            }
            "aria2" -> termuxTaskController.startAria2Task(
                taskId = request.taskId,
                url = request.mediaUrl,
                outputFileName = "${request.outputFileName}.${request.container.lowercase()}",
                connections = request.connections
            )
            else -> termuxTaskController.startCliTask(
                engineId = engineId,
                taskId = request.taskId,
                url = request.mediaUrl,
                outputFileName = "${request.outputFileName}.${request.container.lowercase()}"
            )
        }

        if (startRes.isFailure) {
            return@withContext EngineDownloadOutcome.Failure(
                errorCode = "TERMUX_LAUNCH_FAILED",
                message = startRes.exceptionOrNull()?.message ?: "Unable to start $displayName in Termux.",
                suggestion = "Verify Termux Setup Wizard, allow-external-apps=true, and RUN_COMMAND permission."
            )
        }

        // Poll Termux supervisor script until task completes, pauses, cancels, or fails
        while (isActive) {
            delay(1500L)
            val status = termuxTaskController.pollStatus(request.taskId) ?: continue
            when {
                status.status == "COMPLETED" -> {
                    val outPath = status.outputPath ?: "${TermuxConstants.MEDIAX_TERMUX_VAULT_DIR}/${request.taskId}_${UrlSecurityValidator.sanitizeFilename(request.outputFileName)}.${request.container.lowercase()}"
                    return@withContext EngineDownloadOutcome.Success(outPath, 0L)
                }
                status.status == "PAUSED" -> {
                    return@withContext EngineDownloadOutcome.Paused(0L)
                }
                status.status == "CANCELLED" -> {
                    return@withContext EngineDownloadOutcome.Cancelled
                }
                status.status.startsWith("FAILED") -> {
                    return@withContext EngineDownloadOutcome.Failure(
                        errorCode = "TERMUX_TASK_FAILED",
                        message = status.lastLogLine.ifBlank { "$displayName exited with error (${status.status})." },
                        suggestion = "Inspect Termux logs in Engine Manager or retry with MediaX Native engine."
                    )
                }
                else -> {
                    onProgress(
                        EngineProgress(
                            taskId = request.taskId,
                            downloadedBytes = 0L,
                            totalBytes = 0L,
                            speedBytesPerSec = 0L,
                            etaSeconds = -1L,
                            phaseLabel = status.lastLogLine.take(48).ifBlank { "Running in Termux…" }
                        )
                    )
                }
            }
        }
        EngineDownloadOutcome.Paused(0L)
    }

    override suspend fun pause(taskId: String) {
        termuxTaskController.pauseTask(taskId)
    }

    override suspend fun resume(taskId: String) {
        termuxTaskController.resumeTask(taskId)
    }

    override suspend fun cancel(taskId: String) {
        termuxTaskController.cancelTask(taskId)
    }

    override fun getProgress(taskId: String): EngineProgress? = null

    override suspend fun update(): Result<String> {
        val pkgId = if (engineId == "ffprobe") "ffmpeg" else engineId
        val res = termuxPackageManager.updateSinglePackage(pkgId)
        return if (res.isSuccess) Result.success("Updated $displayName in Termux.")
        else Result.failure(IllegalStateException(res.errorMessage ?: "Termux update failed."))
    }

    override suspend fun healthCheck(): EngineHealthReport {
        val tool = termuxConnectionManager.getToolStatus(engineId)
        return EngineHealthReport(
            engineId = engineId,
            available = tool?.isHealthy == true,
            healthy = tool?.isHealthy == true,
            version = tool?.version ?: "Not Installed",
            note = tool?.note ?: "Executable ($executableName) not verified in Termux"
        )
    }
}
