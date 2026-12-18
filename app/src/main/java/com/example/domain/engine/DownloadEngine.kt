package com.example.domain.engine

import com.example.domain.media.ParsedFormatVariant

data class EngineInspectionResult(
    val title: String,
    val sourceDomain: String,
    val thumbnailUrl: String? = null,
    val durationSeconds: Long? = null,
    val primaryContainer: String = "MP4",
    val isLiveStream: Boolean = false,
    val isDrmProtected: Boolean = false,
    val drmReason: String? = null,
    val formats: List<ParsedFormatVariant> = emptyList()
)

data class DownloadRequest(
    val taskId: String,
    val originalUrl: String,
    val mediaUrl: String,
    val companionAudioUrl: String? = null,
    val outputFileName: String,
    val container: String,
    val resolutionLabel: String,
    val connections: Int = 4,
    val destinationDirPath: String,
    val category: String = "VIDEO",
    val refererUrl: String? = null
)

data class EngineProgress(
    val taskId: String,
    val downloadedBytes: Long,
    val totalBytes: Long,
    val speedBytesPerSec: Long,
    val etaSeconds: Long,
    val phaseLabel: String = "Downloading"
)

sealed class EngineDownloadOutcome {
    data class Success(val filePath: String, val totalBytes: Long) : EngineDownloadOutcome()
    data class Paused(val downloadedBytes: Long) : EngineDownloadOutcome()
    data object Cancelled : EngineDownloadOutcome()
    data class Failure(
        val errorCode: String,
        val message: String,
        val suggestion: String
    ) : EngineDownloadOutcome()
}

data class EngineHealthReport(
    val engineId: String,
    val available: Boolean,
    val healthy: Boolean,
    val version: String,
    val note: String
)

interface DownloadEngine {
    val engineId: String
    val displayName: String
    val isBuiltInNative: Boolean

    suspend fun initialize(): Boolean
    suspend fun isAvailable(): Boolean
    fun supports(url: String): Boolean
    suspend fun inspect(url: String): Result<EngineInspectionResult>
    suspend fun getFormats(url: String): List<ParsedFormatVariant>
    suspend fun download(
        request: DownloadRequest,
        onProgress: suspend (EngineProgress) -> Unit
    ): EngineDownloadOutcome

    suspend fun pause(taskId: String)
    suspend fun resume(taskId: String)
    suspend fun cancel(taskId: String)
    fun getProgress(taskId: String): EngineProgress?
    suspend fun update(): Result<String>
    suspend fun healthCheck(): EngineHealthReport
}
