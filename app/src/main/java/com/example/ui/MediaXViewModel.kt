package com.example.ui

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Environment
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.MediaXApplication
import com.example.core.runtime.RuntimeBootstrapState
import com.example.core.runtime.RuntimeHealthSnapshot
import com.example.core.runtime.TerminalLine
import com.example.core.security.UrlSecurityValidator
import com.example.core.security.UrlValidationResult
import com.example.core.termux.TermuxConstants
import com.example.core.termux.TermuxEnvironmentSnapshot
import com.example.core.termux.TermuxPackageSpec
import com.example.data.local.ThemeMode
import com.example.data.local.entity.AppSettingsEntity
import com.example.data.local.entity.DownloadEngineEntity
import com.example.data.local.entity.DownloadHistoryEntity
import com.example.data.local.entity.DownloadStatus
import com.example.data.local.entity.DownloadTaskEntity
import com.example.data.local.entity.MediaCategory
import com.example.data.local.entity.MediaFormatEntity
import com.example.data.local.entity.MediaItemEntity
import com.example.data.local.entity.RuntimeConfigurationEntity
import com.example.data.local.entity.WebpageScanEntity
import androidx.media3.common.Player
import com.example.domain.media.StreamMode
import com.example.domain.scanner.DiscoveredMediaBundle
import com.example.domain.scanner.ScanProgressUpdate
import com.example.player.PlayableMediaItem
import com.example.player.PlayerAudioTrack
import com.example.player.PlayerSubtitleTrack
import com.example.player.PlayerUiState
import com.example.player.isAudioCategoryOrFormat
import com.example.ui.components.VideoDownloadConfig
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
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
    private val termuxConnection = container.termuxConnectionManager
    private val termuxPackages = container.termuxPackageManager
    private val scanner = container.webpageScanner
    private val queueManager = container.downloadQueueManager
    private val engineCoordinator = container.engineCoordinator
    private val terminalExecutor = container.terminalExecutor
    private val playbackController = container.playbackController

    val playbackState: StateFlow<PlayerUiState> = playbackController.uiState
    val playerInstance: Player?
        get() = playbackController.player

    val isRuntimeInitialized: StateFlow<Boolean> = prefs.isRuntimeInitialized
        .combine(runtime.bootstrapState) { savedInit, bootState ->
            savedInit || bootState.isInitialized || runtime.isRuntimePresent()
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), runtime.isRuntimePresent())

    val isAdvancedMode: StateFlow<Boolean> = prefs.isAdvancedMode
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val themeMode: StateFlow<ThemeMode> = prefs.themeMode
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), ThemeMode.DARK)

    val isTermuxAuthorized: StateFlow<Boolean> = prefs.isTermuxAuthorized
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val isTermuxWizardCompleted: StateFlow<Boolean?> = prefs.isTermuxWizardCompleted
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val shouldShowStartupWizard: StateFlow<Boolean?> = combine(
        prefs.isTermuxWizardCompleted,
        prefs.areAllEnginesInstalled,
        db.engineDao().observeEngines()
    ) { wizardDone, allInstalled, dbEngines ->
        val termuxEngines = dbEngines.filter { !it.isBuiltInNative }
        val allCoreTermuxInstalled = termuxEngines.isNotEmpty() &&
            termuxEngines.filter { it.engineId != "lux" }.all { it.isInstalled }
        val anyTermuxInstalled = termuxEngines.any { it.isInstalled }
        !(wizardDone || allInstalled || allCoreTermuxInstalled || anyTermuxInstalled)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val bootstrapState: StateFlow<RuntimeBootstrapState> = runtime.bootstrapState
    val healthState: StateFlow<RuntimeHealthSnapshot?> = runtime.healthState

    val termuxSnapshot: StateFlow<TermuxEnvironmentSnapshot> = termuxConnection.snapshot
    val termuxLogs: StateFlow<List<String>> = termuxConnection.logs
    val packageInstallLogs: StateFlow<List<String>> = termuxPackages.installLogs
    val isTermuxPackageInstalling: StateFlow<Boolean> = termuxPackages.isInstalling

    val allTermuxPackageSpecs: List<TermuxPackageSpec> =
        termuxPackages.coreSystemPackages + termuxPackages.pythonTools + termuxPackages.additionalEngines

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
            TerminalLine("MediaX Read-Only Diagnostics Console v3.0"),
            TerminalLine("Type 'help' for Termux backend, engine & workspace status commands.")
        )
    )
    val terminalLines: StateFlow<List<TerminalLine>> = _terminalLines.asStateFlow()

    private val _terminalHistory = MutableStateFlow<List<String>>(emptyList())
    val terminalHistory: StateFlow<List<String>> = _terminalHistory.asStateFlow()

    private val _terminalPath = MutableStateFlow("mediax://termux-diagnostics")
    val terminalPath: StateFlow<String> = _terminalPath.asStateFlow()

    private val _snackbarEvents = MutableSharedFlow<String>()
    val snackbarEvents = _snackbarEvents.asSharedFlow()

    private val _navigateToScannerEvents = MutableSharedFlow<Unit>()
    val navigateToScannerEvents = _navigateToScannerEvents.asSharedFlow()

    private val _openVideoPlayerEvents = MutableSharedFlow<Unit>()
    val openVideoPlayerEvents = _openVideoPlayerEvents.asSharedFlow()

    private val _openAudioPlayerEvents = MutableSharedFlow<Unit>()
    val openAudioPlayerEvents = _openAudioPlayerEvents.asSharedFlow()

    private val _activeResolutionBundle = MutableStateFlow<DiscoveredMediaBundle?>(null)
    val activeResolutionBundle: StateFlow<DiscoveredMediaBundle?> = _activeResolutionBundle.asStateFlow()

    private val _engineLogsDialog = MutableStateFlow<Pair<String, List<String>>?>(null)
    val engineLogsDialog: StateFlow<Pair<String, List<String>>?> = _engineLogsDialog.asStateFlow()

    init {
        viewModelScope.launch {
            val authorized = runCatching { prefs.isTermuxAuthorized.first() }.getOrDefault(false)
            val wizardDone = runCatching { prefs.isTermuxWizardCompleted.first() }.getOrDefault(false)
            val allInstalled = runCatching { prefs.areAllEnginesInstalled.first() }.getOrDefault(false)
            val shouldAuth = authorized || wizardDone || allInstalled
            termuxConnection.setUserAuthorized(shouldAuth)
            val localSnap = termuxConnection.refreshLocalStatus()

            if (!runtime.isRuntimePresent()) {
                startBootstrap()
            } else {
                runtime.runHealthCheck()
                prefs.setRuntimeInitialized(true)
                engineCoordinator.syncEnginesToDatabase()
            }

            if (shouldAuth && localSnap.isTermuxInstalled && localSnap.hasRunCommandPermission) {
                val healthSnap = termuxConnection.checkRuntimeHealth()
                engineCoordinator.syncEnginesToDatabase()
                persistCompletionIfToolsReady(healthSnap)
            }
        }
    }

    private suspend fun persistCompletionIfToolsReady(snap: TermuxEnvironmentSnapshot) {
        if (snap.connectionState == com.example.core.termux.TermuxConnectionState.CONNECTED_READY &&
            snap.tools.values.any { it.isHealthy }
        ) {
            prefs.setTermuxAuthorized(true)
            prefs.setTermuxWizardCompleted(true)
        }
        val expectedIds = engineCoordinator.termuxAdapters.map { it.engineId }.filter { it != "lux" }
        val allReady = expectedIds.isNotEmpty() && expectedIds.all { snap.tools[it]?.isHealthy == true }
        if (allReady) {
            prefs.setAllEnginesInstalled(true)
            prefs.setTermuxWizardCompleted(true)
        }
    }

    fun startBootstrap() {
        viewModelScope.launch {
            runtime.initializeRuntime().collect { state ->
                if (state.isInitialized) {
                    termuxConnection.refreshLocalStatus()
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

    // --- Termux Integration Actions ---

    fun getCopyableTermuxSetupCommand(): String = termuxPackages.buildCopyableSetupCommand()

    fun copyTermuxSetupCommand() {
        val cmd = termuxPackages.buildCopyableSetupCommand()
        val cm = getApplication<Application>().getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText("Termux Setup Command", cmd))
        emitMessage("Termux setup command copied to clipboard.")
    }

    fun refreshTermuxLocalStatus() {
        viewModelScope.launch {
            termuxConnection.refreshLocalStatus()
            engineCoordinator.syncEnginesToDatabase()
        }
    }

    fun authorizeAndConnectTermux() {
        viewModelScope.launch {
            prefs.setTermuxAuthorized(true)
            termuxConnection.setUserAuthorized(true)
            val snap = termuxConnection.reconnect()
            engineCoordinator.syncEnginesToDatabase()
            persistCompletionIfToolsReady(snap)
            emitMessage(
                when (snap.connectionState) {
                    com.example.core.termux.TermuxConnectionState.CONNECTED_READY ->
                        "Termux connected (${snap.termuxArch ?: snap.deviceArch})."
                    com.example.core.termux.TermuxConnectionState.NOT_INSTALLED ->
                        "Termux (com.termux) is not installed on this device."
                    com.example.core.termux.TermuxConnectionState.PERMISSION_REQUIRED ->
                        "Grant RUN_COMMAND permission in App Info to verify Termux."
                    com.example.core.termux.TermuxConnectionState.EXTERNAL_APPS_DISABLED ->
                        "Enable allow-external-apps=true inside Termux first."
                    else -> snap.lastError ?: "Termux status updated: ${snap.connectionState}"
                }
            )
        }
    }

    fun disconnectTermux() {
        viewModelScope.launch {
            termuxConnection.disconnect()
            prefs.setTermuxAuthorized(false)
            termuxConnection.setUserAuthorized(false)
            engineCoordinator.syncEnginesToDatabase()
            emitMessage("Termux backend disconnected.")
        }
    }

    fun verifyTermuxEnvironment() {
        viewModelScope.launch {
            val local = termuxConnection.refreshLocalStatus()
            if (!local.isUserAuthorized) {
                prefs.setTermuxAuthorized(true)
                termuxConnection.setUserAuthorized(true)
            }
            val snap = termuxConnection.checkRuntimeHealth()
            engineCoordinator.syncEnginesToDatabase()
            persistCompletionIfToolsReady(snap)
            emitMessage(
                if (snap.connectionState == com.example.core.termux.TermuxConnectionState.CONNECTED_READY) {
                    val readyCount = snap.tools.values.count { it.isHealthy }
                    "Termux healthy • $readyCount/${snap.tools.size} tools ready"
                } else {
                    snap.lastError ?: "Termux state: ${snap.connectionState}"
                }
            )
        }
    }

    fun installAllTermuxPackages() {
        viewModelScope.launch {
            prefs.setTermuxAuthorized(true)
            termuxConnection.setUserAuthorized(true)
            val res = termuxPackages.installAllPackages()
            engineCoordinator.syncEnginesToDatabase()
            persistCompletionIfToolsReady(termuxConnection.snapshot.value)
            emitMessage(
                if (res.isSuccess) "Termux package installation finished."
                else res.errorMessage ?: "Package installation encountered errors. Check logs."
            )
        }
    }

    fun installSelectedTermuxPackages(packageIds: List<String>) {
        if (packageIds.isEmpty()) {
            emitMessage("Select at least one package to install.")
            return
        }
        viewModelScope.launch {
            prefs.setTermuxAuthorized(true)
            termuxConnection.setUserAuthorized(true)
            val res = termuxPackages.installPackages(packageIds)
            engineCoordinator.syncEnginesToDatabase()
            persistCompletionIfToolsReady(termuxConnection.snapshot.value)
            emitMessage(
                if (res.isSuccess) "Installed selected package(s) in Termux."
                else res.errorMessage ?: "Selected installation reported errors."
            )
        }
    }

    fun updateAllTermuxPackages() {
        viewModelScope.launch {
            prefs.setTermuxAuthorized(true)
            termuxConnection.setUserAuthorized(true)
            val res = termuxPackages.updateAllPackages()
            engineCoordinator.syncEnginesToDatabase()
            persistCompletionIfToolsReady(termuxConnection.snapshot.value)
            emitMessage(
                if (res.isSuccess) "Termux packages updated."
                else res.errorMessage ?: "Update failed. Verify Termux connection."
            )
        }
    }

    fun repairTermuxEnvironment() {
        viewModelScope.launch {
            prefs.setTermuxAuthorized(true)
            termuxConnection.setUserAuthorized(true)
            val res = termuxPackages.repairEnvironment()
            engineCoordinator.syncEnginesToDatabase()
            persistCompletionIfToolsReady(termuxConnection.snapshot.value)
            emitMessage(
                if (res.isSuccess) "Termux dpkg/pkg repair completed."
                else res.errorMessage ?: "Repair encountered errors."
            )
        }
    }

    fun testTermuxBackend() {
        viewModelScope.launch {
            prefs.setTermuxAuthorized(true)
            termuxConnection.setUserAuthorized(true)
            val snap = termuxConnection.checkRuntimeHealth()
            engineCoordinator.syncEnginesToDatabase()
            persistCompletionIfToolsReady(snap)
            val msg = if (snap.connectionState == com.example.core.termux.TermuxConnectionState.CONNECTED_READY) {
                "Backend test passed (${snap.termuxArch ?: snap.deviceArch})."
            } else {
                snap.lastError ?: "Backend test status: ${snap.connectionState}"
            }
            emitMessage(msg)
        }
    }

    fun openTermuxApp() {
        if (!termuxConnection.openTermuxApp()) {
            emitMessage("Termux app (com.termux) could not be launched.")
        }
    }

    fun openMediaXAppInfo() {
        termuxConnection.openAppInfoForMediaX()
    }

    fun openTermuxAppInfo() {
        termuxConnection.openAppInfoForTermux()
    }

    fun openBatteryOptimizationSettings() {
        termuxConnection.openBatteryOptimizationSettings()
    }

    fun completeTermuxWizard() {
        viewModelScope.launch {
            prefs.setTermuxWizardCompleted(true)
            persistCompletionIfToolsReady(termuxConnection.snapshot.value)
        }
    }

    // --- URL / Scanner / Queue Actions ---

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
                    val chosenFmt = res.formats.firstOrNull { !it.isAudioOnly } ?: res.formats.firstOrNull()
                    val container = (chosenFmt?.container ?: res.primaryContainer).uppercase()
                    val inferredCategory = when {
                        res.isLiveStream -> MediaCategory.LIVE_STREAM.name
                        container in setOf("JPG", "JPEG", "PNG", "WEBP", "GIF", "BMP", "HEIC") -> MediaCategory.IMAGE.name
                        chosenFmt?.isAudioOnly == true || container in setOf("MP3", "M4A", "AAC", "OPUS", "FLAC", "WAV", "OGG") ->
                            MediaCategory.AUDIO.name
                        else -> MediaCategory.VIDEO.name
                    }
                    val task = DownloadTaskEntity(
                        taskId = UUID.randomUUID().toString(),
                        originalUrl = valid.normalizedUrl,
                        mediaUrl = chosenFmt?.streamUrl ?: valid.normalizedUrl,
                        normalizedMediaUrl = UrlSecurityValidator.normalizeUrl(chosenFmt?.streamUrl ?: valid.normalizedUrl),
                        audioStreamUrl = chosenFmt?.companionAudioUrl,
                        title = res.title,
                        thumbnailUrl = res.thumbnailUrl,
                        sourceDomain = res.sourceDomain,
                        category = inferredCategory,
                        selectedResolution = chosenFmt?.resolutionLabel ?: "Best",
                        selectedFormat = container,
                        selectedContainer = container,
                        streamMode = if (inferredCategory == MediaCategory.AUDIO.name) StreamMode.AUDIO_ONLY.name else StreamMode.VIDEO_AUDIO.name,
                        engineId = engine.engineId,
                        totalBytes = chosenFmt?.estimatedSizeBytes ?: 0L
                    )
                    enqueueAndNotify(task)
                },
                onFailure = {
                    emitMessage("Webpage detected — scanning for downloadable videos, audio & images…")
                    _navigateToScannerEvents.emit(Unit)
                    scanWebpage(valid.normalizedUrl)
                }
            )
        }
    }

    fun openResolutionBundle(bundle: DiscoveredMediaBundle) {
        _activeResolutionBundle.value = bundle
    }

    fun dismissResolutionSheet() {
        _activeResolutionBundle.value = null
    }

    fun openResolutionForMediaItem(item: MediaItemEntity) {
        viewModelScope.launch {
            val savedFormats = db.scanDao().getFormatsForMediaItem(item.itemId)
            val formats = if (savedFormats.isNotEmpty()) {
                savedFormats
            } else {
                listOf(
                    MediaFormatEntity(
                        formatId = "recent_${item.itemId}",
                        mediaItemId = item.itemId,
                        streamUrl = item.mediaUrl,
                        resolutionLabel = item.availableResolutionsCsv.split(",").firstOrNull()?.ifBlank { "Best" } ?: "Best",
                        container = item.primaryFormat,
                        videoCodec = item.videoCodec,
                        audioCodec = item.audioCodec,
                        fps = item.fps,
                        estimatedSizeBytes = item.estimatedSizeBytes,
                        isAudioOnly = item.mediaType == MediaCategory.AUDIO.name
                    )
                )
            }
            _activeResolutionBundle.value = DiscoveredMediaBundle(item, formats)
        }
    }

    fun startConfiguredDownload(config: VideoDownloadConfig) {
        viewModelScope.launch {
            val item = config.mediaItem
            val fmt = config.selectedFormat
            val streamUrl = fmt?.streamUrl ?: item.mediaUrl
            val shouldPreferYtDlp = item.sourceType.equals("yt-dlp", ignoreCase = true) ||
                (config.streamMode == StreamMode.VIDEO_AUDIO && fmt?.isVideoOnly == true)
            val chosenEngine = engineCoordinator.selectEngineForUrl(
                url = streamUrl,
                preferredEngineId = config.engineId,
                preferYtDlp = shouldPreferYtDlp
            )

            _scannerState.value = _scannerState.value.copy(
                perItemResolution = _scannerState.value.perItemResolution + (item.itemId to config.resolutionLabel),
                perItemContainer = _scannerState.value.perItemContainer + (item.itemId to config.container)
            )

            val taskCategory = when {
                config.streamMode == StreamMode.AUDIO_ONLY -> MediaCategory.AUDIO.name
                else -> item.mediaType
            }

            val task = DownloadTaskEntity(
                taskId = UUID.randomUUID().toString(),
                originalUrl = item.pageUrl,
                mediaUrl = streamUrl,
                normalizedMediaUrl = UrlSecurityValidator.normalizeUrl(streamUrl),
                audioStreamUrl = if (config.streamMode == StreamMode.VIDEO_AUDIO) fmt?.companionAudioUrl else null,
                title = item.title,
                thumbnailUrl = item.thumbnailUrl,
                sourceDomain = item.sourceWebsite,
                category = taskCategory,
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
                val matchingFmt = bundle.formats.firstOrNull { it.resolutionLabel == resLabel }
                    ?: bundle.formats.firstOrNull { !it.isAudioOnly }
                    ?: bundle.formats.firstOrNull()
                val streamUrl = matchingFmt?.streamUrl ?: bundle.item.mediaUrl
                val preferYtDlp = bundle.item.sourceType.equals("yt-dlp", ignoreCase = true) ||
                    (matchingFmt?.isVideoOnly == true)
                val engine = engineCoordinator.selectEngineForUrl(
                    url = streamUrl,
                    preferredEngineId = appSettings.value.preferredEngineId,
                    preferYtDlp = preferYtDlp
                )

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
            prefs.setTermuxAuthorized(true)
            termuxConnection.setUserAuthorized(true)
            val result = engineCoordinator.getEngineById(engineId).update()
            engineCoordinator.syncEnginesToDatabase()
            result.fold(
                onSuccess = { emitMessage(it) },
                onFailure = { emitMessage(it.message ?: "Update unavailable") }
            )
        }
    }

    fun showEngineLogs(engineName: String) {
        val combined = (termuxPackages.installLogs.value + termuxConnection.logs.value + runtime.readRecentLogs(60))
            .takeLast(120)
        _engineLogsDialog.value = engineName to combined.ifEmpty {
            listOf("No Termux or workspace log entries recorded yet.")
        }
    }

    fun dismissEngineLogs() {
        _engineLogsDialog.value = null
    }

    fun runHealthCheck() {
        viewModelScope.launch {
            val health = runtime.runHealthCheck()
            val termuxSnap = termuxConnection.checkRuntimeHealth()
            engineCoordinator.syncEnginesToDatabase()
            persistCompletionIfToolsReady(termuxSnap)
            val termuxReady = termuxSnap.tools.values.count { it.isHealthy }
            emitMessage(
                if (health.isHealthy) {
                    "Workspace healthy • Termux: ${termuxSnap.connectionState} ($termuxReady tools ready)"
                } else {
                    health.issues.firstOrNull() ?: "Attention needed"
                }
            )
        }
    }

    fun repairRuntime() {
        viewModelScope.launch {
            runtime.repairRuntime()
            if (termuxSnapshot.value.hasRunCommandPermission && isTermuxAuthorized.value) {
                termuxPackages.installSupervisorScripts()
                termuxPackages.repairEnvironment()
            }
            engineCoordinator.syncEnginesToDatabase()
            emitMessage("Workspace and Termux backend check repaired.")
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

    fun saveTaskToGallery(taskId: String) {
        viewModelScope.launch {
            queueManager.saveTaskToGallery(taskId).fold(
                onSuccess = { emitMessage("Saved to Gallery!") },
                onFailure = { err -> emitMessage(err.message ?: "Failed to save to Gallery.") }
            )
        }
    }

    fun saveHistoryToGallery(historyId: String) {
        viewModelScope.launch {
            queueManager.saveHistoryEntryToGallery(historyId).fold(
                onSuccess = { emitMessage("Saved to Gallery!") },
                onFailure = { err -> emitMessage(err.message ?: "Failed to save to Gallery.") }
            )
        }
    }

    fun saveAllInAppToGallery() {
        viewModelScope.launch {
            val count = queueManager.saveAllInAppToGallery()
            emitMessage(
                if (count > 0) "Saved $count item(s) to Gallery!"
                else "No pending in-app media items to export."
            )
        }
    }

    fun deleteHistoryEntry(historyId: String) {
        viewModelScope.launch {
            queueManager.deleteHistoryEntry(historyId).fold(
                onSuccess = { emitMessage("Deleted from Library.") },
                onFailure = { err -> emitMessage(err.message ?: "Failed to delete item.") }
            )
        }
    }

    fun openDownloadedFile(task: DownloadTaskEntity) {
        openMediaTarget(rawPath = task.filePath, uriStr = task.mediaStoreUri)
    }

    fun openHistoryEntry(entry: DownloadHistoryEntity) {
        openMediaTarget(rawPath = entry.filePath, uriStr = entry.mediaStoreUri)
    }

    fun playTaskInApp(task: DownloadTaskEntity) {
        val catUpper = task.category.uppercase()
        val fmtUpper = task.selectedContainer.uppercase()
        if (catUpper == MediaCategory.IMAGE.name || fmtUpper in IMAGE_EXTENSIONS) {
            openDownloadedFile(task)
            return
        }
        val isAudio = isAudioCategoryOrFormat(catUpper) || isAudioCategoryOrFormat(fmtUpper) ||
            task.streamMode == StreamMode.AUDIO_ONLY.name
        val completedSameKind = allTasks.value.filter { candidate ->
            candidate.status == DownloadStatus.COMPLETED.name &&
                candidate.category.uppercase() != MediaCategory.IMAGE.name &&
                candidate.selectedContainer.uppercase() !in IMAGE_EXTENSIONS &&
                isTaskAudio(candidate) == isAudio
        }
        val queueSources = completedSameKind.ifEmpty { listOf(task) }
        val startIdx = queueSources.indexOfFirst { it.taskId == task.taskId }.coerceAtLeast(0)
        val queueItems = queueSources.mapNotNull { it.toPlayableMediaItem(isAudio) }
        if (queueItems.isEmpty()) {
            openDownloadedFile(task)
            return
        }
        val safeIdx = queueItems.indexOfFirst { it.id == task.taskId }.takeIf { it >= 0 } ?: startIdx.coerceIn(0, queueItems.lastIndex)
        playbackController.playQueue(queueItems, safeIdx)
        viewModelScope.launch {
            if (isAudio) _openAudioPlayerEvents.emit(Unit) else _openVideoPlayerEvents.emit(Unit)
        }
    }

    fun playHistoryInApp(entry: DownloadHistoryEntity) {
        val fmtUpper = entry.format.uppercase()
        val linkedTask = allTasks.value.firstOrNull { it.taskId == entry.taskId }
        val isImage = linkedTask?.category?.uppercase() == MediaCategory.IMAGE.name || fmtUpper in IMAGE_EXTENSIONS
        if (isImage) {
            openHistoryEntry(entry)
            return
        }
        val isAudio = isAudioCategoryOrFormat(fmtUpper) || (linkedTask?.let { isTaskAudio(it) } == true)
        val tasksById = allTasks.value.associateBy { it.taskId }
        val sameKindEntries = downloadHistory.value.filter { candidate ->
            val candFmt = candidate.format.uppercase()
            val candTask = tasksById[candidate.taskId]
            val candImage = candTask?.category?.uppercase() == MediaCategory.IMAGE.name || candFmt in IMAGE_EXTENSIONS
            if (candImage) return@filter false
            val candAudio = isAudioCategoryOrFormat(candFmt) || (candTask?.let { isTaskAudio(it) } == true)
            candAudio == isAudio
        }
        val queueEntries = sameKindEntries.ifEmpty { listOf(entry) }
        val queueItems = queueEntries.mapNotNull { cand ->
            val candTask = tasksById[cand.taskId]
            cand.toPlayableMediaItem(isAudio = isAudio, artworkUri = candTask?.thumbnailUrl, subtitle = candTask?.sourceDomain ?: cand.format)
        }
        if (queueItems.isEmpty()) {
            openHistoryEntry(entry)
            return
        }
        val safeIdx = queueItems.indexOfFirst { it.id == entry.historyId }.coerceAtLeast(0)
        playbackController.playQueue(queueItems, safeIdx)
        viewModelScope.launch {
            if (isAudio) _openAudioPlayerEvents.emit(Unit) else _openVideoPlayerEvents.emit(Unit)
        }
    }

    fun togglePlayPause() = playbackController.togglePlayPause()
    fun seekTo(positionMs: Long) = playbackController.seekTo(positionMs)
    fun seekBy(deltaMs: Long) = playbackController.seekBy(deltaMs)
    fun skipToNext() = playbackController.skipToNext()
    fun skipToPrevious() = playbackController.skipToPrevious()
    fun playQueueIndex(index: Int) = playbackController.playQueueIndex(index)
    fun setPlaybackSpeed(speed: Float) = playbackController.setPlaybackSpeed(speed)
    fun cycleAspectRatio() = playbackController.cycleAspectRatioMode()
    fun toggleShuffle() = playbackController.toggleShuffle()
    fun cycleRepeatMode() = playbackController.cycleRepeatMode()
    fun setSleepTimer(minutes: Int?) = playbackController.setSleepTimer(minutes)
    fun adjustAudioDelay(deltaMs: Long) = playbackController.adjustAudioDelay(deltaMs)
    fun resetAudioDelay() = playbackController.resetAudioDelay()
    fun adjustSubtitleDelay(deltaMs: Long) = playbackController.adjustSubtitleDelay(deltaMs)
    fun resetSubtitleDelay() = playbackController.resetSubtitleDelay()
    fun selectAudioTrack(track: PlayerAudioTrack) = playbackController.selectAudioTrack(track)
    fun selectSubtitleTrack(track: PlayerSubtitleTrack?) = playbackController.selectSubtitleTrack(track)
    fun stopMiniPlayer() = playbackController.stopAndClear()

    private fun isTaskAudio(task: DownloadTaskEntity): Boolean {
        return isAudioCategoryOrFormat(task.category) ||
            isAudioCategoryOrFormat(task.selectedContainer) ||
            task.streamMode == StreamMode.AUDIO_ONLY.name
    }

    private fun DownloadTaskEntity.toPlayableMediaItem(isAudio: Boolean): PlayableMediaItem? {
        val playableSource = mediaStoreUri?.takeIf { it.isNotBlank() }
            ?: filePath?.takeIf { it.isNotBlank() }
            ?: return null
        return PlayableMediaItem(
            id = taskId,
            title = title,
            subtitle = sourceDomain.ifBlank { selectedContainer },
            mediaUri = playableSource,
            artworkUri = thumbnailUrl,
            isVideo = !isAudio
        )
    }

    private fun DownloadHistoryEntity.toPlayableMediaItem(
        isAudio: Boolean,
        artworkUri: String?,
        subtitle: String
    ): PlayableMediaItem? {
        val playableSource = mediaStoreUri?.takeIf { it.isNotBlank() }
            ?: filePath.takeIf { it.isNotBlank() }
            ?: return null
        return PlayableMediaItem(
            id = historyId,
            title = title,
            subtitle = subtitle,
            mediaUri = playableSource,
            artworkUri = artworkUri,
            isVideo = !isAudio
        )
    }

    private fun openMediaTarget(rawPath: String?, uriStr: String?) {
        val ctx = getApplication<Application>()
        val mappedSharedFile = rawPath?.let { p ->
            val prefix = "${TermuxConstants.TERMUX_HOME_DIR_PATH}/storage/shared/"
            if (p.startsWith(prefix)) {
                @Suppress("DEPRECATION")
                File(Environment.getExternalStorageDirectory(), p.removePrefix(prefix))
            } else {
                File(p)
            }
        }
        try {
            val uri = when {
                !uriStr.isNullOrBlank() && (uriStr.startsWith("content://") || uriStr.startsWith("file://")) ->
                    android.net.Uri.parse(uriStr)
                !uriStr.isNullOrBlank() && File(uriStr).exists() -> {
                    runCatching {
                        FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", File(uriStr))
                    }.getOrElse { android.net.Uri.fromFile(File(uriStr)) }
                }
                mappedSharedFile != null && mappedSharedFile.exists() -> {
                    runCatching {
                        FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", mappedSharedFile)
                    }.getOrElse { android.net.Uri.fromFile(mappedSharedFile) }
                }
                else -> null
            }
            if (uri == null) {
                emitMessage(
                    if (rawPath?.startsWith(TermuxConstants.MEDIAX_TERMUX_VAULT_DIR) == true) {
                        "Stored in Termux vault. Tap 'Save to Gallery' to export it to your Gallery."
                    } else {
                        "Saved in app: ${rawPath ?: "MediaX/downloads"}"
                    }
                )
                return
            }
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "*/*")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            ctx.startActivity(intent)
        } catch (_: Exception) {
            emitMessage("Saved at: ${mappedSharedFile?.absolutePath ?: rawPath ?: uriStr ?: "MediaX/downloads"}")
        }
    }

    fun formatBytes(bytes: Long): String = runtime.formatBytes(bytes)

    private fun emitMessage(msg: String) {
        viewModelScope.launch { _snackbarEvents.emit(msg) }
    }

    companion object {
        private val IMAGE_EXTENSIONS = setOf("JPG", "JPEG", "PNG", "WEBP", "GIF", "BMP", "HEIC")
    }
}
