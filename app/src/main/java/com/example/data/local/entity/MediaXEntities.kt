package com.example.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

enum class DownloadStatus {
    QUEUED,
    PREPARING,
    DOWNLOADING,
    MERGING,
    PAUSED,
    COMPLETED,
    FAILED,
    CANCELLED
}

enum class MediaCategory {
    VIDEO,
    AUDIO,
    IMAGE,
    LIVE_STREAM,
    PLAYLIST,
    DOCUMENT
}

@Entity(
    tableName = "download_tasks",
    indices = [
        Index(value = ["status"]),
        Index(value = ["normalizedMediaUrl", "selectedResolution", "selectedContainer"], unique = false)
    ]
)
data class DownloadTaskEntity(
    @PrimaryKey val taskId: String,
    val originalUrl: String,
    val mediaUrl: String,
    val normalizedMediaUrl: String,
    val audioStreamUrl: String? = null,
    val title: String,
    val thumbnailUrl: String? = null,
    val sourceDomain: String,
    val category: String = MediaCategory.VIDEO.name,
    val selectedResolution: String,
    val selectedFormat: String,
    val selectedContainer: String = "MP4",
    val selectedVideoCodec: String = "H.264",
    val selectedAudioCodec: String = "AAC",
    val streamMode: String = "VIDEO_AUDIO",
    val engineId: String,
    val status: String = DownloadStatus.QUEUED.name,
    val progress: Float = 0f,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val speedBytesPerSec: Long = 0L,
    val etaSeconds: Long = -1L,
    val filePath: String? = null,
    val mediaStoreUri: String? = null,
    val retryCount: Int = 0,
    val errorCode: String? = null,
    val errorMessage: String? = null,
    val recoverySuggestion: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "media_items")
data class MediaItemEntity(
    @PrimaryKey val itemId: String,
    val scanId: String? = null,
    val pageUrl: String,
    val mediaUrl: String,
    val normalizedUrl: String,
    val title: String,
    val thumbnailUrl: String? = null,
    val sourceWebsite: String,
    val durationSeconds: Long? = null,
    val primaryFormat: String,
    val mediaType: String,
    val availableResolutionsCsv: String,
    val videoCodec: String? = null,
    val audioCodec: String? = null,
    val fps: Int? = null,
    val estimatedSizeBytes: Long? = null,
    val sourceType: String,
    val extractionStatus: String,
    val discoveredAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "media_formats")
data class MediaFormatEntity(
    @PrimaryKey val formatId: String,
    val mediaItemId: String,
    val streamUrl: String,
    val resolutionLabel: String,
    val width: Int? = null,
    val height: Int? = null,
    val container: String,
    val videoCodec: String? = null,
    val audioCodec: String? = null,
    val fps: Int? = null,
    val bitrateBps: Long? = null,
    val audioBitrateKbps: Int? = null,
    val estimatedSizeBytes: Long? = null,
    val isVideoOnly: Boolean = false,
    val isAudioOnly: Boolean = false,
    val requiresAudioMerge: Boolean = false,
    val companionAudioUrl: String? = null
)

@Entity(tableName = "download_engines")
data class DownloadEngineEntity(
    @PrimaryKey val engineId: String,
    val displayName: String,
    val description: String,
    val category: String,
    val backendType: String = "TERMUX",
    val installState: String = "NOT_INSTALLED",
    val isBuiltInNative: Boolean,
    val isInstalled: Boolean,
    val isEnabled: Boolean,
    val isHealthy: Boolean,
    val architecture: String,
    val storageBytes: Long,
    val currentVersion: String,
    val latestVersion: String? = null,
    val updateAvailable: Boolean = false,
    val lastCheckedAt: Long = System.currentTimeMillis(),
    val lastUpdatedAt: Long = System.currentTimeMillis(),
    val statusNote: String = ""
)

@Entity(tableName = "engine_versions")
data class EngineVersionEntity(
    @PrimaryKey val id: String,
    val engineId: String,
    val versionTag: String,
    val sha256Checksum: String? = null,
    val sourceRepository: String,
    val installedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "webpage_scans")
data class WebpageScanEntity(
    @PrimaryKey val scanId: String,
    val webpageUrl: String,
    val pageTitle: String,
    val status: String,
    val videoCount: Int = 0,
    val imageCount: Int = 0,
    val audioCount: Int = 0,
    val liveCount: Int = 0,
    val errorReason: String? = null,
    val scannedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "scan_results")
data class ScanResultEntity(
    @PrimaryKey val resultId: String,
    val scanId: String,
    val mediaItemId: String,
    val selectedForBatch: Boolean = false,
    val chosenResolution: String = "Best",
    val chosenContainer: String = "MP4",
    val chosenStreamMode: String = "VIDEO_AUDIO"
)

@Entity(tableName = "runtime_configurations")
data class RuntimeConfigurationEntity(
    @PrimaryKey val id: Int = 1,
    val runtimeVersion: String,
    val sandboxPath: String,
    val primaryAbi: String,
    val isInitialized: Boolean,
    val healthStatus: String,
    val storageUsedBytes: Long,
    val lastHealthCheckAt: Long
)

@Entity(tableName = "download_history")
data class DownloadHistoryEntity(
    @PrimaryKey val historyId: String,
    val taskId: String,
    val title: String,
    val originalUrl: String,
    val filePath: String,
    val mediaStoreUri: String? = null,
    val resolution: String,
    val format: String,
    val totalBytes: Long,
    val engineId: String,
    val completedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "app_settings")
data class AppSettingsEntity(
    @PrimaryKey val id: Int = 1,
    val isAdvancedMode: Boolean = false,
    val maxConcurrentDownloads: Int = 2,
    val connectionsPerDownload: Int = 4,
    val wifiOnlyDownloads: Boolean = false,
    val autoRetryEnabled: Boolean = true,
    val maxAutoRetries: Int = 2,
    val autoUpdateEngines: Boolean = false,
    val notificationsEnabled: Boolean = true,
    val customSafFolderUri: String? = null,
    val preferredEngineId: String = "auto"
)
