package com.example.core.termux

import com.example.core.security.UrlSecurityValidator
import com.example.core.security.UrlValidationResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class TermuxTaskStatusSnapshot(
    val status: String,
    val pid: String?,
    val outputPath: String? = null,
    val lastLogLine: String = ""
)

class TermuxTaskController(
    private val connectionManager: TermuxConnectionManager,
    private val packageManager: TermuxPackageManager
) {
    private val supervisorPath = "${TermuxConstants.MEDIAX_TERMUX_SCRIPTS_DIR}/mediax_supervisor.sh"

    suspend fun startYtDlpTask(
        taskId: String,
        url: String,
        formatExpression: String,
        outputBaseName: String
    ): Result<String> = withContext(Dispatchers.IO) {
        val valid = UrlSecurityValidator.validateNetworkTarget(url)
        if (valid is UrlValidationResult.Invalid) {
            return@withContext Result.failure(IllegalArgumentException(valid.reason))
        }
        val safeId = sanitizeId(taskId)
        val safeName = UrlSecurityValidator.sanitizeFilename(outputBaseName, "media_$safeId")
        val safeFormat = sanitizeFormatExpression(formatExpression)

        packageManager.installSupervisorScripts()
        val res = connectionManager.executeAuthorizedCommand(
            commandPath = supervisorPath,
            arguments = arrayOf("start-yt-dlp", safeId, (valid as UrlValidationResult.Valid).normalizedUrl, safeFormat, safeName),
            background = true,
            timeoutMs = 15_000L
        )
        if (res.isSuccess && res.stdout.contains("STARTED|")) {
            Result.success(res.stdout.substringAfter("STARTED|").trim())
        } else {
            Result.failure(IllegalStateException(res.errorMessage ?: res.stderr.ifBlank { "Termux failed to start yt-dlp task." }))
        }
    }

    suspend fun startAria2Task(
        taskId: String,
        url: String,
        outputFileName: String,
        connections: Int
    ): Result<String> = withContext(Dispatchers.IO) {
        val valid = UrlSecurityValidator.validateNetworkTarget(url)
        if (valid is UrlValidationResult.Invalid) {
            return@withContext Result.failure(IllegalArgumentException(valid.reason))
        }
        val safeId = sanitizeId(taskId)
        val safeName = UrlSecurityValidator.sanitizeFilename(outputFileName, "media_$safeId.mp4")

        packageManager.installSupervisorScripts()
        val res = connectionManager.executeAuthorizedCommand(
            commandPath = supervisorPath,
            arguments = arrayOf("start-aria2", safeId, (valid as UrlValidationResult.Valid).normalizedUrl, safeName, connections.coerceIn(1, 8).toString()),
            background = true,
            timeoutMs = 15_000L
        )
        if (res.isSuccess && res.stdout.contains("STARTED|")) {
            Result.success(res.stdout.substringAfter("STARTED|").trim())
        } else {
            Result.failure(IllegalStateException(res.errorMessage ?: "Termux failed to start aria2 task."))
        }
    }

    suspend fun startCliTask(
        engineId: String,
        taskId: String,
        url: String,
        outputFileName: String
    ): Result<String> = withContext(Dispatchers.IO) {
        val allowedEngines = setOf("gallery-dl", "streamlink", "wget", "curl", "lux", "you-get")
        if (engineId !in allowedEngines) {
            return@withContext Result.failure(IllegalArgumentException("Unsupported CLI engine: $engineId"))
        }
        val valid = UrlSecurityValidator.validateNetworkTarget(url)
        if (valid is UrlValidationResult.Invalid) {
            return@withContext Result.failure(IllegalArgumentException(valid.reason))
        }
        val safeId = sanitizeId(taskId)
        val safeName = UrlSecurityValidator.sanitizeFilename(outputFileName, "media_$safeId.mp4")

        packageManager.installSupervisorScripts()
        val res = connectionManager.executeAuthorizedCommand(
            commandPath = supervisorPath,
            arguments = arrayOf("start-cli", engineId, safeId, (valid as UrlValidationResult.Valid).normalizedUrl, safeName),
            background = true,
            timeoutMs = 15_000L
        )
        if (res.isSuccess && res.stdout.contains("STARTED|")) {
            Result.success(res.stdout.substringAfter("STARTED|").trim())
        } else {
            Result.failure(IllegalStateException(res.errorMessage ?: "Termux failed to start $engineId task."))
        }
    }

    suspend fun pollStatus(taskId: String): TermuxTaskStatusSnapshot? = withContext(Dispatchers.IO) {
        val res = connectionManager.executeAuthorizedCommand(
            commandPath = supervisorPath,
            arguments = arrayOf("status", sanitizeId(taskId)),
            background = true,
            timeoutMs = 8_000L
        )
        if (!res.isSuccess) return@withContext null
        val parts = res.stdout.trim().split("|", limit = 4)
        TermuxTaskStatusSnapshot(
            status = parts.getOrNull(0)?.ifBlank { "UNKNOWN" } ?: "UNKNOWN",
            pid = parts.getOrNull(1)?.takeIf { it.isNotBlank() },
            outputPath = parts.getOrNull(2)?.takeIf { it.isNotBlank() },
            lastLogLine = parts.getOrNull(3).orEmpty()
        )
    }

    suspend fun saveVaultFileToGallery(vaultPath: String, category: String): Result<String> = withContext(Dispatchers.IO) {
        if (!vaultPath.startsWith(TermuxConstants.MEDIAX_TERMUX_VAULT_DIR)) {
            return@withContext Result.failure(IllegalArgumentException("Invalid Termux vault path."))
        }
        packageManager.installSupervisorScripts()
        val res = connectionManager.executeAuthorizedCommand(
            commandPath = supervisorPath,
            arguments = arrayOf("save-to-gallery", vaultPath, category),
            background = true,
            timeoutMs = 20_000L
        )
        if (res.isSuccess && res.stdout.contains("SAVED|")) {
            Result.success(res.stdout.substringAfter("SAVED|").trim())
        } else {
            Result.failure(IllegalStateException(res.errorMessage ?: res.stderr.ifBlank { "Unable to copy Termux vault media to Gallery." }))
        }
    }

    suspend fun deleteVaultFile(vaultPath: String): Result<Unit> = withContext(Dispatchers.IO) {
        if (!vaultPath.startsWith(TermuxConstants.MEDIAX_TERMUX_VAULT_DIR)) {
            return@withContext Result.failure(IllegalArgumentException("Invalid Termux vault path."))
        }
        packageManager.installSupervisorScripts()
        val res = connectionManager.executeAuthorizedCommand(
            commandPath = supervisorPath,
            arguments = arrayOf("delete-file", vaultPath),
            background = true,
            timeoutMs = 10_000L
        )
        if (res.isSuccess) Result.success(Unit)
        else Result.failure(IllegalStateException(res.errorMessage ?: "Unable to remove vault file."))
    }

    suspend fun pauseTask(taskId: String) {
        connectionManager.executeAuthorizedCommand(
            commandPath = supervisorPath,
            arguments = arrayOf("pause", sanitizeId(taskId)),
            background = true
        )
    }

    suspend fun resumeTask(taskId: String) {
        connectionManager.executeAuthorizedCommand(
            commandPath = supervisorPath,
            arguments = arrayOf("resume", sanitizeId(taskId)),
            background = true
        )
    }

    suspend fun cancelTask(taskId: String) {
        connectionManager.executeAuthorizedCommand(
            commandPath = supervisorPath,
            arguments = arrayOf("cancel", sanitizeId(taskId)),
            background = true
        )
    }

    suspend fun inspectWithYtDlp(url: String): Result<String> = withContext(Dispatchers.IO) {
        val valid = UrlSecurityValidator.validateNetworkTarget(url)
        if (valid is UrlValidationResult.Invalid) {
            return@withContext Result.failure(IllegalArgumentException(valid.reason))
        }
        packageManager.installSupervisorScripts()
        val res = connectionManager.executeAuthorizedCommand(
            commandPath = supervisorPath,
            arguments = arrayOf("ytdlp-json", (valid as UrlValidationResult.Valid).normalizedUrl),
            background = true,
            timeoutMs = 30_000L
        )
        if (res.isSuccess && res.stdout.isNotBlank()) Result.success(res.stdout)
        else Result.failure(IllegalStateException(res.errorMessage ?: res.stderr.ifBlank { "yt-dlp metadata extraction failed." }))
    }

    suspend fun mergeWithTermuxFfmpeg(
        videoFilePath: String,
        audioFilePath: String,
        outputFilePath: String
    ): Result<String> = withContext(Dispatchers.IO) {
        val ffmpegStatus = connectionManager.getToolStatus("ffmpeg")
        if (ffmpegStatus?.isHealthy != true) {
            return@withContext Result.failure(IllegalStateException("Termux FFmpeg is not installed. Install FFmpeg in Engine Manager."))
        }
        packageManager.installSupervisorScripts()
        val res = connectionManager.executeAuthorizedCommand(
            commandPath = supervisorPath,
            arguments = arrayOf("ffmpeg-merge", videoFilePath, audioFilePath, outputFilePath),
            background = true,
            timeoutMs = 120_000L
        )
        if (res.isSuccess) Result.success(outputFilePath)
        else Result.failure(IllegalStateException(res.errorMessage ?: res.stderr.ifBlank { "Termux FFmpeg merge failed." }))
    }

    suspend fun probeWithTermuxFfprobe(mediaPath: String): Result<String> = withContext(Dispatchers.IO) {
        val ffprobeStatus = connectionManager.getToolStatus("ffprobe")
        if (ffprobeStatus?.isHealthy != true) {
            return@withContext Result.failure(IllegalStateException("Termux FFprobe is not installed."))
        }
        packageManager.installSupervisorScripts()
        val res = connectionManager.executeAuthorizedCommand(
            commandPath = supervisorPath,
            arguments = arrayOf("ffprobe-inspect", mediaPath),
            background = true,
            timeoutMs = 20_000L
        )
        if (res.isSuccess && res.stdout.isNotBlank()) Result.success(res.stdout)
        else Result.failure(IllegalStateException(res.errorMessage ?: "FFprobe inspection failed."))
    }

    private fun sanitizeId(raw: String): String =
        raw.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(64)

    private fun sanitizeFormatExpression(raw: String): String =
        raw.replace(Regex("[^a-zA-Z0-9_+\\[\\]=<>.,/-]"), "").ifBlank { "bestvideo+bestaudio/best" }
}
