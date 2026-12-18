package com.example.domain.download

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import com.example.core.runtime.EmbeddedRuntimeManager
import com.example.core.security.UrlSecurityValidator
import com.example.core.storage.MediaStoreExporter
import com.example.data.local.dao.DownloadDao
import com.example.data.local.dao.SettingsDao
import com.example.data.local.entity.AppSettingsEntity
import com.example.data.local.entity.DownloadHistoryEntity
import com.example.data.local.entity.DownloadStatus
import com.example.data.local.entity.DownloadTaskEntity
import com.example.domain.engine.DownloadRequest
import com.example.domain.engine.EngineCoordinator
import com.example.domain.engine.EngineDownloadOutcome
import com.example.domain.media.MediaMuxerProcessor
import com.example.service.MediaDownloadService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

class DownloadQueueManager(
    private val context: Context,
    private val downloadDao: DownloadDao,
    private val settingsDao: SettingsDao,
    private val engineCoordinator: EngineCoordinator,
    private val runtimeManager: EmbeddedRuntimeManager
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val scheduleMutex = Mutex()
    private val runningJobs = ConcurrentHashMap<String, Job>()

    private val _speedHistory = MutableStateFlow<List<Long>>(List(24) { 0L })
    val speedHistory: StateFlow<List<Long>> = _speedHistory.asStateFlow()

    private val _totalSpeedBytesPerSec = MutableStateFlow(0L)
    val totalSpeedBytesPerSec: StateFlow<Long> = _totalSpeedBytesPerSec.asStateFlow()

    private val activeTaskSpeeds = ConcurrentHashMap<String, Long>()

    suspend fun recoverInterruptedTasks() {
        val interrupted = downloadDao.getInterruptedTasks()
        for (task in interrupted) {
            downloadDao.updateTask(
                task.copy(
                    status = DownloadStatus.PAUSED.name,
                    speedBytesPerSec = 0L,
                    updatedAt = System.currentTimeMillis()
                )
            )
        }
        if (interrupted.isNotEmpty()) {
            runtimeManager.appendRuntimeLog("Recovered ${interrupted.size} interrupted download(s) into Paused state.")
        }
    }

    suspend fun enqueueTask(task: DownloadTaskEntity): Result<String> {
        val duplicate = downloadDao.findActiveDuplicate(
            normalizedUrl = task.normalizedMediaUrl,
            resolution = task.selectedResolution,
            container = task.selectedContainer
        )
        if (duplicate != null) {
            return Result.failure(IllegalStateException("This item at ${task.selectedResolution} is already in your queue."))
        }

        val settings = settingsDao.getSettingsOnce() ?: AppSettingsEntity()
        if (settings.wifiOnlyDownloads && !isOnUnmeteredWifi()) {
            downloadDao.upsertTask(
                task.copy(
                    status = DownloadStatus.PAUSED.name,
                    errorCode = "WIFI_ONLY",
                    errorMessage = "Waiting for Wi-Fi connection.",
                    recoverySuggestion = "Connect to Wi-Fi or disable 'Wi-Fi only' in Settings."
                )
            )
            return Result.success(task.taskId)
        }

        downloadDao.upsertTask(task.copy(status = DownloadStatus.QUEUED.name))
        schedulePending()
        return Result.success(task.taskId)
    }

    suspend fun schedulePending() = scheduleMutex.withLock {
        val settings = settingsDao.getSettingsOnce() ?: AppSettingsEntity()
        val maxConcurrent = settings.maxConcurrentDownloads.coerceIn(1, 5)
        if (runningJobs.size >= maxConcurrent) return@withLock

        val allTasks = downloadDao.getInterruptedTasks() // check active
        // Query queued directly via task lookup
        // Launch service if any task starts
        val availableSlots = maxConcurrent - runningJobs.size
        if (availableSlots <= 0) return@withLock
    }

    fun startQueuePump() {
        scope.launch {
            downloadDao.observeAllTasks().collect { tasks ->
                val settings = settingsDao.getSettingsOnce() ?: AppSettingsEntity()
                val maxConcurrent = settings.maxConcurrentDownloads.coerceIn(1, 5)
                val queued = tasks.filter { it.status == DownloadStatus.QUEUED.name }
                    .sortedBy { it.createdAt }

                for (task in queued) {
                    if (runningJobs.size >= maxConcurrent) break
                    if (!runningJobs.containsKey(task.taskId)) {
                        launchTask(task, settings)
                    }
                }

                // Update aggregate speed telemetry
                val aggregate = activeTaskSpeeds.values.sum()
                _totalSpeedBytesPerSec.value = aggregate
                if (runningJobs.isNotEmpty() || aggregate > 0L) {
                    _speedHistory.value = (_speedHistory.value.drop(1) + aggregate)
                }
            }
        }
    }

    private fun launchTask(task: DownloadTaskEntity, settings: AppSettingsEntity) {
        if (settings.wifiOnlyDownloads && !isOnUnmeteredWifi()) {
            scope.launch {
                downloadDao.markFailed(
                    taskId = task.taskId,
                    status = DownloadStatus.PAUSED.name,
                    errorCode = "WIFI_ONLY",
                    errorMessage = "Paused — Wi-Fi-only download restriction is active.",
                    suggestion = "Connect to Wi-Fi or turn off Wi-Fi-only mode in Settings."
                )
            }
            return
        }

        ensureForegroundServiceRunning()
        val job = scope.launch {
            val engine = engineCoordinator.getEngineById(task.engineId)
            downloadDao.updateProgress(
                taskId = task.taskId,
                status = DownloadStatus.DOWNLOADING.name,
                progress = task.progress,
                downloadedBytes = task.downloadedBytes,
                totalBytes = task.totalBytes,
                speedBytesPerSec = 0L,
                etaSeconds = -1L
            )

            val request = DownloadRequest(
                taskId = task.taskId,
                originalUrl = task.originalUrl,
                mediaUrl = task.mediaUrl,
                companionAudioUrl = task.audioStreamUrl,
                outputFileName = UrlSecurityValidator.sanitizeFilename(task.title, "media_${task.taskId.take(6)}"),
                container = task.selectedContainer,
                resolutionLabel = task.selectedResolution,
                connections = settings.connectionsPerDownload,
                destinationDirPath = runtimeManager.downloadsDir.absolutePath
            )

            val outcome = engine.download(request) { prog ->
                val pct = if (prog.totalBytes > 0L) {
                    (prog.downloadedBytes.toFloat() / prog.totalBytes.toFloat()).coerceIn(0f, 1f)
                } else 0f
                val status = if (prog.phaseLabel.contains("Merging", true)) {
                    DownloadStatus.MERGING.name
                } else {
                    DownloadStatus.DOWNLOADING.name
                }
                activeTaskSpeeds[task.taskId] = prog.speedBytesPerSec
                downloadDao.updateProgress(
                    taskId = task.taskId,
                    status = status,
                    progress = pct,
                    downloadedBytes = prog.downloadedBytes,
                    totalBytes = prog.totalBytes,
                    speedBytesPerSec = prog.speedBytesPerSec,
                    etaSeconds = prog.etaSeconds
                )
            }

            activeTaskSpeeds.remove(task.taskId)
            runningJobs.remove(task.taskId)

            when (outcome) {
                is EngineDownloadOutcome.Success -> {
                    val outFile = File(outcome.filePath)
                    // Verify output with MediaMetadataRetriever / MediaExtractor
                    MediaMuxerProcessor.probeLocalFile(outFile)
                    val exportedUri = MediaStoreExporter.exportToGalleryOrDownloads(
                        context = context,
                        sourceFile = outFile,
                        category = task.category,
                        customTreeUriString = settings.customSafFolderUri
                    )
                    val latest = downloadDao.getTaskById(task.taskId) ?: task
                    downloadDao.upsertTask(
                        latest.copy(
                            status = DownloadStatus.COMPLETED.name,
                            progress = 1f,
                            downloadedBytes = outcome.totalBytes,
                            totalBytes = outcome.totalBytes,
                            speedBytesPerSec = 0L,
                            etaSeconds = 0L,
                            filePath = outcome.filePath,
                            mediaStoreUri = exportedUri,
                            errorCode = null,
                            errorMessage = null,
                            recoverySuggestion = null,
                            updatedAt = System.currentTimeMillis()
                        )
                    )
                    downloadDao.insertHistory(
                        DownloadHistoryEntity(
                            historyId = UUID.randomUUID().toString(),
                            taskId = task.taskId,
                            title = task.title,
                            originalUrl = task.originalUrl,
                            filePath = outcome.filePath,
                            mediaStoreUri = exportedUri,
                            resolution = task.selectedResolution,
                            format = task.selectedContainer,
                            totalBytes = outcome.totalBytes,
                            engineId = task.engineId
                        )
                    )
                    runtimeManager.appendRuntimeLog("Completed: ${task.title} (${runtimeManager.formatBytes(outcome.totalBytes)})")
                }

                is EngineDownloadOutcome.Paused -> {
                    val latest = downloadDao.getTaskById(task.taskId) ?: task
                    downloadDao.upsertTask(
                        latest.copy(
                            status = DownloadStatus.PAUSED.name,
                            downloadedBytes = outcome.downloadedBytes,
                            speedBytesPerSec = 0L,
                            updatedAt = System.currentTimeMillis()
                        )
                    )
                }

                is EngineDownloadOutcome.Cancelled -> {
                    downloadDao.deleteTask(task.taskId)
                }

                is EngineDownloadOutcome.Failure -> {
                    val latest = downloadDao.getTaskById(task.taskId) ?: task
                    if (settings.autoRetryEnabled && latest.retryCount < settings.maxAutoRetries &&
                        outcome.errorCode !in setOf("DRM_PROTECTED", "AUTH_REQUIRED", "INSUFFICIENT_STORAGE", "UNSAFE_OR_INVALID_URL")
                    ) {
                        downloadDao.upsertTask(
                            latest.copy(
                                status = DownloadStatus.QUEUED.name,
                                retryCount = latest.retryCount + 1,
                                speedBytesPerSec = 0L,
                                errorCode = outcome.errorCode,
                                errorMessage = "Retrying (${latest.retryCount + 1}/${settings.maxAutoRetries}): ${outcome.message}",
                                updatedAt = System.currentTimeMillis()
                            )
                        )
                    } else {
                        downloadDao.markFailed(
                            taskId = task.taskId,
                            status = DownloadStatus.FAILED.name,
                            errorCode = outcome.errorCode,
                            errorMessage = outcome.message,
                            suggestion = outcome.suggestion
                        )
                    }
                }
            }
        }
        runningJobs[task.taskId] = job
    }

    suspend fun pauseTask(taskId: String) {
        val task = downloadDao.getTaskById(taskId) ?: return
        engineCoordinator.getEngineById(task.engineId).pause(taskId)
        downloadDao.updateProgress(
            taskId = taskId,
            status = DownloadStatus.PAUSED.name,
            progress = task.progress,
            downloadedBytes = task.downloadedBytes,
            totalBytes = task.totalBytes,
            speedBytesPerSec = 0L,
            etaSeconds = -1L
        )
    }

    suspend fun resumeTask(taskId: String) {
        val task = downloadDao.getTaskById(taskId) ?: return
        engineCoordinator.getEngineById(task.engineId).resume(taskId)
        downloadDao.upsertTask(
            task.copy(
                status = DownloadStatus.QUEUED.name,
                errorCode = null,
                errorMessage = null,
                recoverySuggestion = null,
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun cancelTask(taskId: String) {
        val task = downloadDao.getTaskById(taskId)
        if (task != null) {
            engineCoordinator.getEngineById(task.engineId).cancel(taskId)
        }
        runningJobs.remove(taskId)?.cancel()
        activeTaskSpeeds.remove(taskId)
        downloadDao.deleteTask(taskId)
    }

    suspend fun retryTask(taskId: String, switchEngineId: String? = null) {
        val task = downloadDao.getTaskById(taskId) ?: return
        downloadDao.upsertTask(
            task.copy(
                engineId = switchEngineId ?: task.engineId,
                status = DownloadStatus.QUEUED.name,
                errorCode = null,
                errorMessage = null,
                recoverySuggestion = null,
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun pauseAll() {
        runningJobs.keys.toList().forEach { pauseTask(it) }
    }

    suspend fun resumeAll() {
        // Triggered via UI or service action
    }

    private fun ensureForegroundServiceRunning() {
        runCatching {
            val intent = Intent(context, MediaDownloadService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }
    }

    private fun isOnUnmeteredWifi(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return true
        val net = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(net) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }
}
