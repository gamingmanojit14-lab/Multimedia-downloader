package com.example.ui

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.MediaXApplication
import com.example.core.runtime.RuntimeBootstrapState
import com.example.core.runtime.RuntimeHealthSnapshot
import com.example.core.runtime.TerminalLine
import com.example.core.security.UrlSecurityValidator
import com.example.core.security.UrlValidationResult
import com.example.data.local.ThemeMode
import com.example.data.local.entity.AppSettingsEntity
import com.example.data.local.entity.DownloadEngineEntity
import com.example.data.local.entity.DownloadHistoryEntity
import com.example.data.local.entity.DownloadStatus
import com.example.data.local.entity.DownloadTaskEntity
import com.example.data.local.entity.MediaFormatEntity
import com.example.data.local.entity.MediaItemEntity
import com.example.data.local.entity.RuntimeConfigurationEntity
import com.example.data.local.entity.WebpageScanEntity
import com.example.domain.media.StreamMode
import com.example.domain.scanner.DiscoveredMediaBundle
import com.example.domain.scanner.ScanProgressUpdate
import com.example.ui.components.VideoDownloadConfig
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File
import java.util.UUID

data class ScannerUiState(
    val currentUrl: String = "",
    val isScanning: Boolean = false,
    val progress: Float = 0f,
    val statusLabel: String = "",
    val pageTitle: String = "",
    val items: List<DiscoveredMediaBundle> = emptyList(),
    val selectedItemIds: Set<String> = emptySet(),
    val perItemResolution: Map<String, String> = emptyMap(),
    val perItemContainer: Map<String, String> = emptyMap(),
    val activeFilter: String = "ALL",
    val errorMessage: String? = null,
    val recoverySuggestion: String? = null
)

class MediaXViewModel(application: Application) : AndroidViewModel(application) {
    private val container = (application as MediaXApplication).container
    private val db = container.database
    private val prefs = container.preferences
    private val runtime = container.runtimeManager
    private val scanner = container.webpageScanner
    private val queueManager = container.downloadQueueManager
    private val engineCoordinator = container.engineCoordinator
    private val terminalExecutor = container.terminalExecutor

    val isRuntimeInitialized: StateFlow<Boolean> = prefs.isRuntimeInitialized
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), runtime.isRuntimePresent())

    val isAdvancedMode: StateFlow<Boolean> = prefs.isAdvancedMode
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val themeMode: StateFlow<ThemeMode> = prefs.themeMode
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), ThemeMode.DARK)

    val bootstrapState: StateFlow<RuntimeBootstrapState> = runtime.bootstrapState
    val healthState: StateFlow<RuntimeHealthSnapshot?> = runtime.healthState

    val allTasks: StateFlow<List<DownloadTaskEntity>> = db.downloadDao().observeAllTasks()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val downloadHistory: StateFlow<List<DownloadHistoryEntity>> = db.downloadDao().observeHistory()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val engines: StateFlow<List<DownloadEngineEntity>> = db.engineDao().observeEngines()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val recentMedia: StateFlow<List<MediaItemEntity>> = db.scanDao().observeRecentMediaItems()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val appSettings: StateFlow<AppSettingsEntity> = db.settingsDao().observeSettings()
        .combine(isAdvancedMode) { entity, adv ->
            (entity ?: AppSettingsEntity()).copy(isAdvancedMode = adv)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AppSettingsEntity())

    val speedHistory: StateFlow<List<Long>> = queueManager.speedHistory
    val totalSpeedBytesPerSec: StateFlow<Long> = queueManager.totalSpeedBytesPerSec

    private val _urlInput = MutableStateFlow("")
    val urlInput: StateFlow<String> = _urlInput.asStateFlow()

    private val _scannerState = MutableStateFlow(ScannerUiState())
    val scannerState: StateFlow<ScannerUiState> = _scannerState.asStateFlow()

    private val _terminalLines = MutableStateFlow(
        listOf(
            TerminalLine("MediaX Embedded Runtime Shell v2.4.0"),
            TerminalLine("Type 'help' for built-in diagnostics or run installed binaries.")
        )
    )
    val terminalLines: StateFlow<List<TerminalLine>> = _terminalLines.asStateFlow()

    private val _terminalHistory = MutableStateFlow<List<String>>(emptyList())
    val terminalHistory: StateFlow<List<String>> = _terminalHistory.asStateFlow()

    private val _terminalPath = MutableStateFlow("/MediaX")
    val terminalPath: StateFlow<String> = _terminalPath.asStateFlow()

    private val _snackbarEvents = MutableSharedFlow<String>()
    val snackbarEvents = _snackbarEvents.asSharedFlow()

    private val _engineLogsDialog = MutableStateFlow<Pair<String, List<String>>?>(null)
    val engineLogsDialog: StateFlow<Pair<String, List<String>>?> = _engineLogsDialog.asStateFlow()

    init {
        if (!runtime.isRuntimePresent()) {
            startBootstrap()
        } else {
            viewModelScope.launch {
                runtime.runHealthCheck()
                engineCoordinator.syncEnginesToDatabase()
                prefs.setRuntimeInitialized(true)
            }
        }
    }

    fun startBootstrap() {
        viewModelScope.launch {
            runtime.initializeRuntime().collect { state ->
                if (state.isInitialized) {
                    engineCoordinator.syncEnginesToDatabase()
                    val health = runtime.runHealthCheck()
                    db.settingsDao().saveRuntimeConfig(
                        RuntimeConfigurationEntity(
                            runtimeVersion = health.runtimeVersion,
                            sandboxPath = health.rootPath,
                            primaryAbi = health.primaryAbi,
                            isInitialized = true,
                            healthStatus = if (health.isHealthy) "HEALTHY" else "ATTENTION",
                            storageUsedBytes = health.storageUsedBytes,
                            lastHealthCheckAt = health.lastCheckTimestamp
                        )
                    )
                    if (db.settingsDao().getSettingsOnce() == null) {
                        db.settingsDao().saveSettings(AppSettingsEntity())
                    }
                    prefs.setRuntimeInitialized(true)
                }
            }
        }
    }

    fun setUrlInput(value: String) {
        _urlInput.value = value
    }

    fun pasteFromClipboard() {
        val cm = getApplication<Application>().getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        val text = cm?.primaryClip?.getItemAt(0)?.coerceToText(getApplication())?.toString()?.trim().orEmpty()
        if (text.isNotBlank()) {
            _urlInput.value = text
        } else {
            emitMessage("Clipboard is empty")
        }
    }

    fun setAdvancedMode(enabled: Boolean) {
        viewModelScope.launch {
            prefs.setAdvancedMode(enabled)
            val current = db.settingsDao().getSettingsOnce() ?: AppSettingsEntity()
            db.settingsDao().saveSettings(current.copy(isAdvancedMode = enabled))
        }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { prefs.setThemeMode(mode) }
    }

    fun scanWebpage(rawUrl: String = _urlInput.value) {
        val target = rawUrl.trim()
        if (target.isBlank()) {
            emitMessage("Enter a webpage or media URL first.")
            return
        }
        _urlInput.value = target
        _scannerState.value = ScannerUiState(
            currentUrl = target,
            isScanning = true,
            progress = 0.08f,
            statusLabel = "Validating URL & resolving host…"
        )

        viewModelScope.launch {
            val finalResult = scanner.scanWebpage(target, useWebViewSniffer = true) { update ->
                applyScanUpdate(target, update)
            }
            applyScanUpdate(target, finalResult)

            // Persist scan & discovered items to Room
            val scanId = finalResult.discoveredItems.firstOrNull()?.item?.scanId ?: UUID.randomUUID().toString()
            db.scanDao().insertScan(
                WebpageScanEntity(
                    scanId = scanId,
                    webpageUrl = target,
                    pageTitle = finalResult.pageTitle.ifBlank { target },
                    status = if (finalResult.errorMessage == null) "COMPLETED" else "ERROR",
                    videoCount = finalResult.discoveredItems.count { it.item.mediaType == "VIDEO" },
                    imageCount = finalResult.discoveredItems.count { it.item.mediaType == "IMAGE" },
                    audioCount = finalResult.discoveredItems.count { it.item.mediaType == "AUDIO" },
                    liveCount = finalResult.discoveredItems.count { it.item.mediaType == "LIVE_STREAM" },
                    errorReason = finalResult.errorMessage
                )
            )
            if (finalResult.discoveredItems.isNotEmpty()) {
                db.scanDao().insertMediaItems(finalResult.discoveredItems.map { it.item })
                db.scanDao().insertMediaFormats(finalResult.discoveredItems.flatMap { it.formats })
            }
        }
    }

    private fun applyScanUpdate(url: String, update: ScanProgressUpdate) {
        val defaultResMap = update.discoveredItems.associate { bundle ->
            bundle.item.itemId to (bundle.formats.firstOrNull()?.resolutionLabel ?: "Best")
        }
        val defaultContMap = update.discoveredItems.associate { bundle ->
            bundle.item.itemId to (bundle.formats.firstOrNull()?.container ?: bundle.item.primaryFormat)
        }
        _scannerState.value = _scannerState.value.copy(
            currentUrl = url,
            isScanning = update.progress < 1f,
            progress = update.progress,
            statusLabel = update.statusLabel,
            pageTitle = update.pageTitle,
            items = if (update.discoveredItems.isNotEmpty()) update.discoveredItems else _scannerState.value.items,
            perItemResolution = defaultResMap.ifEmpty { _scannerState.value.perItemResolution },
            perItemContainer = defaultContMap.ifEmpty { _scannerState.value.perItemContainer },
            errorMessage = update.errorMessage,
            recoverySuggestion = update.recoverySuggestion
        )
    }

    fun setScannerFilter(filter: String) {
        _scannerState.value = _scannerState.value.copy(activeFilter = filter)
    }

    fun toggleBatchSelect(itemId: String, selected: Boolean) {
        val cur = _scannerState.value.selectedItemIds.toMutableSet()
        if (selected) cur.add(itemId) else cur.remove(itemId)
        _scannerState.value = _scannerState.value.copy(selectedItemIds = cur)
    }

    fun toggleSelectAllBatch() {
        val allIds = _scannerState.value.items.map { it.item.itemId }.toSet()
        val cur = _scannerState.value.selectedItemIds
        _scannerState.value = _scannerState.value.copy(
            selectedItemIds = if (cur.size == allIds.size && allIds.isNotEmpty()) emptySet() else allIds
        )
    }

    fun quickDownloadUrl(rawUrl: String = _urlInput.value) {
        val target = rawUrl.trim()
        val syntax = UrlSecurityValidator.validateSyntax(target)
        if (syntax is UrlValidationResult.Invalid) {
            emitMessage("${syntax.reason} ${syntax.suggestion}")
            return
        }
        viewModelScope.launch {
            val valid = syntax as UrlValidationResult.Valid
            val engine = engineCoordinator.selectEngineForUrl(valid.normalizedUrl, appSettings.value.preferredEngineId)
            val inspection = engine.inspect(valid.normalizedUrl)
            inspection.fold(
                onSuccess = { res ->
                    if (res.isDrmProtected) {
                        emitMessage(res.drmReason ?: "Stream is DRM-protected and cannot be downloaded.")
                        return@fold
                    }
                    val chosenFmt = res.formats.firstOrNull()
                    val task = DownloadTaskEntity(
                        taskId = UUID.randomUUID().toString(),
                        originalUrl = valid.normalizedUrl,
                        mediaUrl = chosenFmt?.streamUrl ?: valid.normalizedUrl,
                        normalizedMediaUrl = UrlSecurityValidator.normalizeUrl(chosenFmt?.streamUrl ?: valid.normalizedUrl),
                        audioStreamUrl = chosenFmt?.companionAudioUrl,
                        title = res.title,
                        thumbnailUrl = res.thumbnailUrl,
                        sourceDomain = res.sourceDomain,
                        selectedResolution = chosenFmt?.resolutionLabel ?: "Best",
                        selectedFormat = chosenFmt?.container ?: res.primaryContainer,
                        selectedContainer = chosenFmt?.container ?: res.primaryContainer,
                        engineId = engine.engineId,
                        totalBytes = chosenFmt?.estimatedSizeBytes ?: 0L
                    )
                    enqueueAndNotify(task)
                },
                onFailure = {
                    // Fallback: scan webpage to discover embedded media
                    emitMessage("Direct inspection found webpage — scanning for embedded media…")
                    scanWebpage(valid.normalizedUrl)
                }
            )
        }
    }

    fun startConfiguredDownload(config: VideoDownloadConfig) {
        viewModelScope.launch {
            val item = config.mediaItem
            val fmt = config.selectedFormat
            val streamUrl = fmt?.streamUrl ?: item.mediaUrl
            val chosenEngine = engineCoordinator.selectEngineForUrl(streamUrl, config.engineId)

            // Remember per-item resolution & container on Scanner card too
            _scannerState.value = _scannerState.value.copy(
                perItemResolution = _scannerState.value.perItemResolution + (item.itemId to config.resolutionLabel),
                perItemContainer = _scannerState.value.perItemContainer + (item.itemId to config.container)
            )

            val task = DownloadTaskEntity(
                taskId = UUID.randomUUID().toString(),
                originalUrl = item.pageUrl,
                mediaUrl = streamUrl,
                normalizedMediaUrl = UrlSecurityValidator.normalizeUrl(streamUrl),
                audioStreamUrl = if (config.streamMode == StreamMode.VIDEO_AUDIO) fmt?.companionAudioUrl else null,
                title = item.title,
                thumbnailUrl = item.thumbnailUrl,
                sourceDomain = item.sourceWebsite,
                category = item.mediaType,
                selectedResolution = config.resolutionLabel,
                selectedFormat = config.container,
                selectedContainer = config.container,
                selectedVideoCodec = config.videoCodec,
                selectedAudioCodec = config.audioCodec,
                streamMode = config.streamMode.name,
                engineId = chosenEngine.engineId,
                totalBytes = fmt?.estimatedSizeBytes ?: item.estimatedSizeBytes ?: 0L
            )
            enqueueAndNotify(task)
        }
    }

    fun downloadSelectedBatch() {
        val state = _scannerState.value
        val selectedBundles = state.items.filter { it.item.itemId in state.selectedItemIds }
        if (selectedBundles.isEmpty()) return

        viewModelScope.launch {
            var queuedCount = 0
            for (bundle in selectedBundles) {
                val resLabel = state.perItemResolution[bundle.item.itemId] ?: "Best"
                val contLabel = state.perItemContainer[bundle.item.itemId] ?: bundle.item.primaryFormat
                val matchingFmt = bundle.formats.firstOrNull { it.resolutionLabel == resLabel } ?: bundle.formats.firstOrNull()
                val streamUrl = matchingFmt?.streamUrl ?: bundle.item.mediaUrl
                val engine = engineCoordinator.selectEngineForUrl(streamUrl, appSettings.value.preferredEngineId)

                val task = DownloadTaskEntity(
                    taskId = UUID.randomUUID().toString(),
                    originalUrl = bundle.item.pageUrl,
                    mediaUrl = streamUrl,
                    normalizedMediaUrl = UrlSecurityValidator.normalizeUrl(streamUrl),
                    audioStreamUrl = matchingFmt?.companionAudioUrl,
                    title = bundle.item.title,
                    thumbnailUrl = bundle.item.thumbnailUrl,
                    sourceDomain = bundle.item.sourceWebsite,
                    category = bundle.item.mediaType,
                    selectedResolution = resLabel,
                    selectedFormat = contLabel,
                    selectedContainer = contLabel,
                    engineId = engine.engineId,
                    totalBytes = matchingFmt?.estimatedSizeBytes ?: bundle.item.estimatedSizeBytes ?: 0L
                )
                if (queueManager.enqueueTask(task).isSuccess) queuedCount++
            }
            _scannerState.value = _scannerState.value.copy(selectedItemIds = emptySet())
            emitMessage("Queued $queuedCount media download(s)")
        }
    }

    fun importBatchUrls(multilineText: String) {
        val urls = multilineText.lines()
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()
        if (urls.isEmpty()) return
        viewModelScope.launch {
            var count = 0
            for (u in urls) {
                val syntax = UrlSecurityValidator.validateSyntax(u)
                if (syntax is UrlValidationResult.Valid) {
                    val engine = engineCoordinator.selectEngineForUrl(syntax.normalizedUrl)
                    val title = syntax.normalizedUrl.substringBefore("?").substringAfterLast("/")
                        .ifBlank { syntax.host }
                    val task = DownloadTaskEntity(
                        taskId = UUID.randomUUID().toString(),
                        originalUrl = syntax.normalizedUrl,
                        mediaUrl = syntax.normalizedUrl,
                        normalizedMediaUrl = syntax.normalizedUrl,
                        title = title,
                        sourceDomain = syntax.host,
                        selectedResolution = "Best",
                        selectedFormat = "MP4",
                        selectedContainer = "MP4",
                        engineId = engine.engineId
                    )
                    if (queueManager.enqueueTask(task).isSuccess) count++
                }
            }
            emitMessage("Imported $count URL(s) to download queue")
        }
    }

    fun exportSelectedListToClipboard() {
        val state = _scannerState.value
        val targets = if (state.selectedItemIds.isNotEmpty()) {
            state.items.filter { it.item.itemId in state.selectedItemIds }
        } else {
            state.items
        }
        val text = targets.joinToString("\n") { it.item.mediaUrl }
        if (text.isBlank()) {
            emitMessage("No discovered URLs to export")
            return
        }
        val cm = getApplication<Application>().getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText("MediaX URLs", text))
        emitMessage("Copied ${targets.size} URL(s) to clipboard")
    }

    private suspend fun enqueueAndNotify(task: DownloadTaskEntity) {
        queueManager.enqueueTask(task).fold(
            onSuccess = { emitMessage("Queued: ${task.title} (${task.selectedResolution})") },
            onFailure = { err -> emitMessage(err.message ?: "Already in queue") }
        )
    }

    fun pauseTask(taskId: String) {
        viewModelScope.launch { queueManager.pauseTask(taskId) }
    }

    fun resumeTask(taskId: String) {
        viewModelScope.launch { queueManager.resumeTask(taskId) }
    }

    fun cancelTask(taskId: String) {
        viewModelScope.launch { queueManager.cancelTask(taskId) }
    }

    fun retryTask(taskId: String) {
        viewModelScope.launch { queueManager.retryTask(taskId) }
    }

    fun switchTaskEngineAndRetry(task: DownloadTaskEntity) {
        viewModelScope.launch {
            val nextEngine = if (task.engineId == "mediax-http") "mediax-hls-dash" else "mediax-http"
            queueManager.retryTask(task.taskId, switchEngineId = nextEngine)
            emitMessage("Switched to $nextEngine and retrying…")
        }
    }

    fun pauseAllDownloads() {
        viewModelScope.launch { queueManager.pauseAll() }
    }

    fun resumeAllPaused() {
        viewModelScope.launch {
            allTasks.value.filter { it.status == DownloadStatus.PAUSED.name }.forEach {
                queueManager.resumeTask(it.taskId)
            }
        }
    }

    fun toggleEngine(engineId: String, enabled: Boolean) {
        viewModelScope.launch { db.engineDao().setEngineEnabled(engineId, enabled) }
    }

    fun testEngine(engineId: String) {
        viewModelScope.launch {
            val report = engineCoordinator.testEngine(engineId)
            emitMessage("${report.engineId}: ${report.note}")
        }
    }

    fun updateEngine(engineId: String) {
        viewModelScope.launch {
            val result = engineCoordinator.getEngineById(engineId).update()
            result.fold(
                onSuccess = { emitMessage(it) },
                onFailure = { emitMessage(it.message ?: "Update unavailable") }
            )
        }
    }

    fun showEngineLogs(engineName: String) {
        val logs = runtime.readRecentLogs(80)
        _engineLogsDialog.value = engineName to logs.ifEmpty { listOf("No runtime log entries recorded yet.") }
    }

    fun dismissEngineLogs() {
        _engineLogsDialog.value = null
    }

    fun runHealthCheck() {
        viewModelScope.launch {
            val health = runtime.runHealthCheck()
            engineCoordinator.syncEnginesToDatabase()
            emitMessage(if (health.isHealthy) "Runtime healthy (${runtime.formatBytes(health.storageUsedBytes)} used)" else health.issues.firstOrNull() ?: "Attention needed")
        }
    }

    fun repairRuntime() {
        viewModelScope.launch {
            runtime.repairRuntime()
            engineCoordinator.syncEnginesToDatabase()
            emitMessage("Runtime directories and manifest repaired.")
        }
    }

    fun backupRuntimeConfig() {
        viewModelScope.launch {
            runtime.backupConfiguration().fold(
                onSuccess = { f -> emitMessage("Backup saved: ${f.name}") },
                onFailure = { err -> emitMessage("Backup failed: ${err.message}") }
            )
        }
    }

    fun clearTempCache() {
        viewModelScope.launch {
            val freed = runtime.clearTempAndCache()
            emitMessage("Cleared ${runtime.formatBytes(freed)} of temp/cache files.")
        }
    }

    fun runTerminalCommand(command: String) {
        val clean = command.trim()
        if (clean.isEmpty()) return
        if (clean == "clear") {
            _terminalLines.value = emptyList()
            return
        }
        _terminalHistory.value = (_terminalHistory.value + clean).takeLast(30)
        val promptLine = TerminalLine("${_terminalPath.value} $ $clean", isCommand = true)
        _terminalLines.value = (_terminalLines.value + promptLine).takeLast(300)

        viewModelScope.launch {
            val out = terminalExecutor.execute(clean)
            _terminalPath.value = terminalExecutor.currentPathLabel()
            _terminalLines.value = (_terminalLines.value + out).takeLast(300)
        }
    }

    fun updateSettings(transform: (AppSettingsEntity) -> AppSettingsEntity) {
        viewModelScope.launch {
            val current = db.settingsDao().getSettingsOnce() ?: AppSettingsEntity()
            db.settingsDao().saveSettings(transform(current))
        }
    }

    fun openDownloadedFile(task: DownloadTaskEntity) {
        val path = task.filePath
        val uriStr = task.mediaStoreUri
        val ctx = getApplication<Application>()
        try {
            val uri = when {
                !uriStr.isNullOrBlank() -> android.net.Uri.parse(uriStr)
                !path.isNullOrBlank() && File(path).exists() -> android.net.Uri.fromFile(File(path))
                else -> null
            }
            if (uri == null) {
                emitMessage("File no longer exists on disk.")
                return
            }
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "*/*")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            ctx.startActivity(intent)
        } catch (_: Exception) {
            emitMessage("Saved at: ${path ?: uriStr ?: "MediaX/downloads"}")
        }
    }

    fun formatBytes(bytes: Long): String = runtime.formatBytes(bytes)

    private fun emitMessage(msg: String) {
        viewModelScope.launch { _snackbarEvents.emit(msg) }
    }
}
