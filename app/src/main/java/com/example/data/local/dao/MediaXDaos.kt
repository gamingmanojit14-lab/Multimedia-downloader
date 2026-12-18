package com.example.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.example.data.local.entity.AppSettingsEntity
import com.example.data.local.entity.DownloadEngineEntity
import com.example.data.local.entity.DownloadHistoryEntity
import com.example.data.local.entity.DownloadTaskEntity
import com.example.data.local.entity.EngineVersionEntity
import com.example.data.local.entity.MediaFormatEntity
import com.example.data.local.entity.MediaItemEntity
import com.example.data.local.entity.RuntimeConfigurationEntity
import com.example.data.local.entity.ScanResultEntity
import com.example.data.local.entity.WebpageScanEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface DownloadDao {
    @Query("SELECT * FROM download_tasks ORDER BY createdAt DESC")
    fun observeAllTasks(): Flow<List<DownloadTaskEntity>>

    @Query("SELECT * FROM download_tasks WHERE status IN ('DOWNLOADING', 'PREPARING', 'MERGING') ORDER BY createdAt ASC")
    fun observeActiveTasks(): Flow<List<DownloadTaskEntity>>

    @Query("SELECT * FROM download_tasks WHERE status IN ('QUEUED', 'PAUSED', 'FAILED') ORDER BY createdAt ASC")
    fun observeQueuedAndPausedTasks(): Flow<List<DownloadTaskEntity>>

    @Query("SELECT * FROM download_tasks WHERE status = 'COMPLETED' ORDER BY updatedAt DESC")
    fun observeCompletedTasks(): Flow<List<DownloadTaskEntity>>

    @Query("SELECT * FROM download_tasks WHERE taskId = :taskId LIMIT 1")
    suspend fun getTaskById(taskId: String): DownloadTaskEntity?

    @Query(
        "SELECT * FROM download_tasks WHERE normalizedMediaUrl = :normalizedUrl AND selectedResolution = :resolution AND selectedContainer = :container AND status IN ('QUEUED', 'PREPARING', 'DOWNLOADING', 'MERGING', 'PAUSED') LIMIT 1"
    )
    suspend fun findActiveDuplicate(
        normalizedUrl: String,
        resolution: String,
        container: String
    ): DownloadTaskEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTask(task: DownloadTaskEntity)

    @Update
    suspend fun updateTask(task: DownloadTaskEntity)

    @Query(
        "UPDATE download_tasks SET status = :status, progress = :progress, downloadedBytes = :downloadedBytes, totalBytes = :totalBytes, speedBytesPerSec = :speedBytesPerSec, etaSeconds = :etaSeconds, updatedAt = :updatedAt WHERE taskId = :taskId"
    )
    suspend fun updateProgress(
        taskId: String,
        status: String,
        progress: Float,
        downloadedBytes: Long,
        totalBytes: Long,
        speedBytesPerSec: Long,
        etaSeconds: Long,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Query("UPDATE download_tasks SET status = :status, errorCode = :errorCode, errorMessage = :errorMessage, recoverySuggestion = :suggestion, speedBytesPerSec = 0, updatedAt = :updatedAt WHERE taskId = :taskId")
    suspend fun markFailed(
        taskId: String,
        status: String,
        errorCode: String,
        errorMessage: String,
        suggestion: String,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Query("DELETE FROM download_tasks WHERE taskId = :taskId")
    suspend fun deleteTask(taskId: String)

    @Query("SELECT * FROM download_tasks WHERE status IN ('DOWNLOADING', 'PREPARING', 'MERGING')")
    suspend fun getInterruptedTasks(): List<DownloadTaskEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertHistory(entry: DownloadHistoryEntity)

    @Query("SELECT * FROM download_history WHERE historyId = :historyId LIMIT 1")
    suspend fun getHistoryById(historyId: String): DownloadHistoryEntity?

    @Query("UPDATE download_tasks SET mediaStoreUri = :mediaStoreUri, updatedAt = :updatedAt WHERE taskId = :taskId")
    suspend fun updateTaskMediaStoreUri(taskId: String, mediaStoreUri: String, updatedAt: Long = System.currentTimeMillis())

    @Query("UPDATE download_history SET mediaStoreUri = :mediaStoreUri WHERE historyId = :historyId")
    suspend fun updateHistoryMediaStoreUri(historyId: String, mediaStoreUri: String)

    @Query("UPDATE download_history SET mediaStoreUri = :mediaStoreUri WHERE taskId = :taskId")
    suspend fun updateHistoryMediaStoreUriByTaskId(taskId: String, mediaStoreUri: String)

    @Query("SELECT * FROM download_history ORDER BY completedAt DESC")
    fun observeHistory(): Flow<List<DownloadHistoryEntity>>

    @Query("DELETE FROM download_history WHERE historyId = :historyId")
    suspend fun deleteHistory(historyId: String)
}

@Dao
interface ScanDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertScan(scan: WebpageScanEntity)

    @Query("SELECT * FROM webpage_scans ORDER BY scannedAt DESC LIMIT 20")
    fun observeRecentScans(): Flow<List<WebpageScanEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMediaItems(items: List<MediaItemEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMediaFormats(formats: List<MediaFormatEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertScanResults(results: List<ScanResultEntity>)

    @Query("SELECT * FROM media_items WHERE scanId = :scanId ORDER BY discoveredAt ASC")
    fun observeMediaItemsForScan(scanId: String): Flow<List<MediaItemEntity>>

    @Query("SELECT * FROM media_items ORDER BY discoveredAt DESC LIMIT 20")
    fun observeRecentMediaItems(): Flow<List<MediaItemEntity>>

    @Query("SELECT * FROM media_formats WHERE mediaItemId = :itemId")
    suspend fun getFormatsForMediaItem(itemId: String): List<MediaFormatEntity>

    @Query("SELECT * FROM media_formats WHERE mediaItemId IN (:itemIds)")
    fun observeFormatsForItems(itemIds: List<String>): Flow<List<MediaFormatEntity>>
}

@Dao
interface EngineDao {
    @Query("SELECT * FROM download_engines ORDER BY isBuiltInNative DESC, isInstalled DESC, displayName ASC")
    fun observeEngines(): Flow<List<DownloadEngineEntity>>

    @Query("SELECT * FROM download_engines")
    suspend fun getAllEngines(): List<DownloadEngineEntity>

    @Query("SELECT * FROM download_engines WHERE engineId = :engineId LIMIT 1")
    suspend fun getEngineById(engineId: String): DownloadEngineEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(engines: List<DownloadEngineEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertEngine(engine: DownloadEngineEntity)

    @Query("UPDATE download_engines SET isEnabled = :enabled WHERE engineId = :engineId")
    suspend fun setEngineEnabled(engineId: String, enabled: Boolean)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertVersionRecord(record: EngineVersionEntity)

    @Query("SELECT * FROM engine_versions WHERE engineId = :engineId ORDER BY installedAt DESC")
    fun observeVersionsForEngine(engineId: String): Flow<List<EngineVersionEntity>>
}

@Dao
interface SettingsDao {
    @Query("SELECT * FROM app_settings WHERE id = 1")
    fun observeSettings(): Flow<AppSettingsEntity?>

    @Query("SELECT * FROM app_settings WHERE id = 1")
    suspend fun getSettingsOnce(): AppSettingsEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveSettings(settings: AppSettingsEntity)

    @Query("SELECT * FROM runtime_configurations WHERE id = 1")
    fun observeRuntimeConfig(): Flow<RuntimeConfigurationEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveRuntimeConfig(config: RuntimeConfigurationEntity)
}
