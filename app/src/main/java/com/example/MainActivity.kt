package com.example

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.TravelExplore
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.TravelExplore
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.data.local.entity.DownloadStatus
import com.example.ui.MediaXViewModel
import com.example.ui.components.ResolutionSelectorSheet
import com.example.ui.player.FullScreenAudioPlayerScreen
import com.example.ui.player.MiniAudioPlayerBar
import com.example.ui.player.VideoPlayerScreen
import com.example.ui.screens.DownloadsScreen
import com.example.ui.screens.EnginesScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.RuntimeBootstrapScreen
import com.example.ui.screens.ScannerScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.TerminalScreen
import com.example.ui.screens.TermuxSetupWizardScreen
import com.example.ui.theme.MediaXTheme
import kotlinx.serialization.Serializable

@Serializable object HomeRoute
@Serializable object ScannerRoute
@Serializable object DownloadsRoute
@Serializable object EnginesRoute
@Serializable object SettingsRoute
@Serializable object TerminalRoute
@Serializable object TermuxWizardRoute
@Serializable object VideoPlayerRoute
@Serializable object AudioPlayerRoute

private data class TopLevelTab(
    val labelRes: Int,
    val route: Any,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

class MainActivity : ComponentActivity() {
    private val viewModel: MediaXViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIncomingShareIntent(intent)

        setContent {
            val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()
            val runtimeInitialized by viewModel.isRuntimeInitialized.collectAsStateWithLifecycle()
            val bootstrapState by viewModel.bootstrapState.collectAsStateWithLifecycle()

            MediaXTheme(themeMode = themeMode) {
                if (!runtimeInitialized) {
                    RuntimeBootstrapScreen(
                        state = bootstrapState,
                        onRetry = { viewModel.startBootstrap() }
                    )
                } else {
                    MediaXAppShell(viewModel = viewModel)
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshTermuxLocalStatus()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingShareIntent(intent)
    }

    private fun handleIncomingShareIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)?.trim().orEmpty()
            if (sharedText.isNotBlank()) {
                viewModel.setUrlInput(sharedText)
            }
        }
    }
}

@Composable
private fun MediaXAppShell(viewModel: MediaXViewModel) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDest = backStackEntry?.destination
    val snackbarHostState = remember { SnackbarHostState() }

    val urlText by viewModel.urlInput.collectAsStateWithLifecycle()
    val isAdvancedMode by viewModel.isAdvancedMode.collectAsStateWithLifecycle()
    val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()
    val healthSnapshot by viewModel.healthState.collectAsStateWithLifecycle()
    val termuxSnapshot by viewModel.termuxSnapshot.collectAsStateWithLifecycle()
    val termuxLogs by viewModel.termuxLogs.collectAsStateWithLifecycle()
    val packageInstallLogs by viewModel.packageInstallLogs.collectAsStateWithLifecycle()
    val isInstallingPackages by viewModel.isTermuxPackageInstalling.collectAsStateWithLifecycle()
    val shouldShowStartupWizard by viewModel.shouldShowStartupWizard.collectAsStateWithLifecycle()
    val allTasks by viewModel.allTasks.collectAsStateWithLifecycle()
    val history by viewModel.downloadHistory.collectAsStateWithLifecycle()
    val engines by viewModel.engines.collectAsStateWithLifecycle()
    val recentMedia by viewModel.recentMedia.collectAsStateWithLifecycle()
    val scannerState by viewModel.scannerState.collectAsStateWithLifecycle()
    val appSettings by viewModel.appSettings.collectAsStateWithLifecycle()
    val speedHistory by viewModel.speedHistory.collectAsStateWithLifecycle()
    val totalSpeed by viewModel.totalSpeedBytesPerSec.collectAsStateWithLifecycle()
    val terminalLines by viewModel.terminalLines.collectAsStateWithLifecycle()
    val terminalPath by viewModel.terminalPath.collectAsStateWithLifecycle()
    val logsDialog by viewModel.engineLogsDialog.collectAsStateWithLifecycle()
    val activeResolutionBundle by viewModel.activeResolutionBundle.collectAsStateWithLifecycle()
    val playbackState by viewModel.playbackState.collectAsStateWithLifecycle()

    var wizardPromptedOnce by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        viewModel.snackbarEvents.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    LaunchedEffect(Unit) {
        viewModel.navigateToScannerEvents.collect {
            navController.navigate(ScannerRoute) { launchSingleTop = true }
        }
    }

    LaunchedEffect(Unit) {
        viewModel.openVideoPlayerEvents.collect {
            navController.navigate(VideoPlayerRoute) { launchSingleTop = true }
        }
    }

    LaunchedEffect(Unit) {
        viewModel.openAudioPlayerEvents.collect {
            navController.navigate(AudioPlayerRoute) { launchSingleTop = true }
        }
    }

    LaunchedEffect(shouldShowStartupWizard) {
        if (shouldShowStartupWizard == true && !wizardPromptedOnce) {
            wizardPromptedOnce = true
            navController.navigate(TermuxWizardRoute) { launchSingleTop = true }
        }
    }

    val activeDownloads = remember(allTasks) {
        allTasks.filter {
            it.status in setOf(
                DownloadStatus.DOWNLOADING.name,
                DownloadStatus.PREPARING.name,
                DownloadStatus.MERGING.name
            )
        }
    }

    val tabs = remember {
        listOf(
            TopLevelTab(R.string.nav_home, HomeRoute, Icons.Rounded.Home, Icons.Outlined.Home, "nav_home"),
            TopLevelTab(R.string.nav_scanner, ScannerRoute, Icons.Rounded.TravelExplore, Icons.Outlined.TravelExplore, "nav_scanner"),
            TopLevelTab(R.string.nav_downloads, DownloadsRoute, Icons.Rounded.Download, Icons.Outlined.Download, "nav_downloads"),
            TopLevelTab(R.string.nav_engines, EnginesRoute, Icons.Rounded.Memory, Icons.Outlined.Memory, "nav_engines"),
            TopLevelTab(R.string.nav_settings, SettingsRoute, Icons.Rounded.Settings, Icons.Outlined.Settings, "nav_settings")
        )
    }

    val isFullScreenPlayerRoute = currentDest?.hasRoute(VideoPlayerRoute::class) == true ||
        currentDest?.hasRoute(AudioPlayerRoute::class) == true

    val showBottomBar = currentDest?.hasRoute(TerminalRoute::class) != true &&
        currentDest?.hasRoute(TermuxWizardRoute::class) != true &&
        !isFullScreenPlayerRoute

    val showMiniAudioPlayer = showBottomBar &&
        playbackState.currentItem != null &&
        playbackState.currentItem?.isVideo == false

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = if (isFullScreenPlayerRoute) WindowInsets(0) else WindowInsets.safeDrawing,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        bottomBar = {
            if (showBottomBar) {
                Column {
                    if (showMiniAudioPlayer) {
                        MiniAudioPlayerBar(
                            state = playbackState,
                            onExpand = {
                                navController.navigate(AudioPlayerRoute) { launchSingleTop = true }
                            },
                            onTogglePlayPause = viewModel::togglePlayPause,
                            onSkipNext = viewModel::skipToNext,
                            onSkipPrevious = viewModel::skipToPrevious,
                            onDismiss = viewModel::stopMiniPlayer
                        )
                    }
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface,
                        windowInsets = WindowInsets.navigationBars
                    ) {
                        tabs.forEach { tab ->
                            val selected = when (tab.route) {
                                is HomeRoute -> currentDest?.hasRoute(HomeRoute::class) == true
                                is ScannerRoute -> currentDest?.hasRoute(ScannerRoute::class) == true
                                is DownloadsRoute -> currentDest?.hasRoute(DownloadsRoute::class) == true
                                is EnginesRoute -> currentDest?.hasRoute(EnginesRoute::class) == true
                                is SettingsRoute -> currentDest?.hasRoute(SettingsRoute::class) == true
                                else -> false
                            }
                            NavigationBarItem(
                                selected = selected,
                                onClick = {
                                    navController.navigate(tab.route) {
                                        popUpTo(navController.graph.findStartDestination().id) {
                                            saveState = true
                                        }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                                modifier = Modifier.testTag(tab.testTag),
                                icon = {
                                    val iconVec = if (selected) tab.selectedIcon else tab.unselectedIcon
                                    if (tab.route is DownloadsRoute && activeDownloads.isNotEmpty()) {
                                        BadgedBox(badge = { Badge { Text("${activeDownloads.size}") } }) {
                                            Icon(iconVec, contentDescription = stringResource(tab.labelRes))
                                        }
                                    } else {
                                        Icon(iconVec, contentDescription = stringResource(tab.labelRes))
                                    }
                                },
                                label = { Text(stringResource(tab.labelRes), maxLines = 1) }
                            )
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(if (isFullScreenPlayerRoute) androidx.compose.foundation.layout.PaddingValues(0.dp) else innerPadding)
        ) {
            NavHost(navController = navController, startDestination = HomeRoute) {
                composable<HomeRoute> {
                    HomeScreen(
                        urlText = urlText,
                        isAdvancedMode = isAdvancedMode,
                        isScanning = scannerState.isScanning,
                        healthSnapshot = healthSnapshot,
                        termuxSnapshot = termuxSnapshot,
                        activeDownloads = activeDownloads,
                        recentMedia = recentMedia,
                        engines = engines,
                        onUrlChange = viewModel::setUrlInput,
                        onPaste = viewModel::pasteFromClipboard,
                        onClear = { viewModel.setUrlInput("") },
                        onScanWebpage = {
                            viewModel.scanWebpage(urlText)
                            navController.navigate(ScannerRoute) { launchSingleTop = true }
                        },
                        onQuickDownload = { viewModel.quickDownloadUrl(urlText) },
                        onToggleMode = viewModel::setAdvancedMode,
                        onOpenDownloads = {
                            navController.navigate(DownloadsRoute) { launchSingleTop = true }
                        },
                        onOpenEngines = {
                            navController.navigate(EnginesRoute) { launchSingleTop = true }
                        },
                        onOpenTermuxWizard = {
                            navController.navigate(TermuxWizardRoute) { launchSingleTop = true }
                        },
                        onOpenTerminal = {
                            navController.navigate(TerminalRoute) { launchSingleTop = true }
                        },
                        onRecentMediaClick = { item ->
                            viewModel.openResolutionForMediaItem(item)
                        }
                    )
                }

                composable<ScannerRoute> {
                    ScannerScreen(
                        state = scannerState,
                        onRescan = viewModel::scanWebpage,
                        onFilterChange = viewModel::setScannerFilter,
                        onToggleSelectAll = viewModel::toggleSelectAllBatch,
                        onToggleItemBatch = viewModel::toggleBatchSelect,
                        onOpenItemResolution = { bundle -> viewModel.openResolutionBundle(bundle) },
                        onQuickDownloadItem = { bundle -> viewModel.openResolutionBundle(bundle) },
                        onDownloadSelectedBatch = viewModel::downloadSelectedBatch,
                        onImportBatchUrls = viewModel::importBatchUrls,
                        onExportUrls = viewModel::exportSelectedListToClipboard
                    )
                }

                composable<DownloadsRoute> {
                    DownloadsScreen(
                        allTasks = allTasks,
                        history = history,
                        totalSpeedBytesPerSec = totalSpeed,
                        speedHistory = speedHistory,
                        onPauseTask = viewModel::pauseTask,
                        onResumeTask = viewModel::resumeTask,
                        onCancelTask = viewModel::cancelTask,
                        onRetryTask = viewModel::retryTask,
                        onSwitchEngine = viewModel::switchTaskEngineAndRetry,
                        onOpenFile = viewModel::openDownloadedFile,
                        onPlayTaskInApp = viewModel::playTaskInApp,
                        onSaveTaskToGallery = viewModel::saveTaskToGallery,
                        onSaveHistoryToGallery = viewModel::saveHistoryToGallery,
                        onOpenHistoryEntry = viewModel::openHistoryEntry,
                        onPlayHistoryInApp = viewModel::playHistoryInApp,
                        onDeleteHistoryEntry = viewModel::deleteHistoryEntry,
                        onSaveAllToGallery = viewModel::saveAllInAppToGallery,
                        onPauseAll = viewModel::pauseAllDownloads,
                        onResumeAll = viewModel::resumeAllPaused
                    )
                }

                composable<EnginesRoute> {
                    EnginesScreen(
                        health = healthSnapshot,
                        termuxSnapshot = termuxSnapshot,
                        packageSpecs = viewModel.allTermuxPackageSpecs,
                        installLogs = packageInstallLogs,
                        isInstalling = isInstallingPackages,
                        engines = engines,
                        isAdvancedMode = isAdvancedMode,
                        logsDialog = logsDialog,
                        onOpenSetupWizard = {
                            navController.navigate(TermuxWizardRoute) { launchSingleTop = true }
                        },
                        onVerifyTermux = viewModel::verifyTermuxEnvironment,
                        onInstallAllPackages = viewModel::installAllTermuxPackages,
                        onInstallSelectedPackages = viewModel::installSelectedTermuxPackages,
                        onUpdateAllPackages = viewModel::updateAllTermuxPackages,
                        onRepairRuntime = viewModel::repairRuntime,
                        onOpenTerminal = { navController.navigate(TerminalRoute) { launchSingleTop = true } },
                        onToggleEngine = viewModel::toggleEngine,
                        onTestEngine = viewModel::testEngine,
                        onUpdateEngine = viewModel::updateEngine,
                        onViewLogs = viewModel::showEngineLogs,
                        onDismissLogs = viewModel::dismissEngineLogs
                    )
                }

                composable<SettingsRoute> {
                    SettingsScreen(
                        settings = appSettings,
                        themeMode = themeMode,
                        termuxSnapshot = termuxSnapshot,
                        termuxLogs = termuxLogs,
                        isTermuxPackageInstalling = isInstallingPackages,
                        onToggleAdvancedMode = viewModel::setAdvancedMode,
                        onThemeModeChange = viewModel::setThemeMode,
                        onUpdateSettings = viewModel::updateSettings,
                        onOpenTermuxWizard = {
                            navController.navigate(TermuxWizardRoute) { launchSingleTop = true }
                        },
                        onConnectTermux = viewModel::authorizeAndConnectTermux,
                        onDisconnectTermux = viewModel::disconnectTermux,
                        onRecheckTermux = viewModel::verifyTermuxEnvironment,
                        onOpenTermux = viewModel::openTermuxApp,
                        onOpenTermuxAppInfo = viewModel::openTermuxAppInfo,
                        onCopySetupCommand = viewModel::copyTermuxSetupCommand,
                        onInstallTermuxPackages = viewModel::installAllTermuxPackages,
                        onUpdateTermuxPackages = viewModel::updateAllTermuxPackages,
                        onRepairTermuxEnvironment = viewModel::repairTermuxEnvironment,
                        onTestTermuxBackend = viewModel::testTermuxBackend,
                        onOpenBatterySettings = viewModel::openBatteryOptimizationSettings,
                        onBackupConfig = viewModel::backupRuntimeConfig,
                        onClearCache = viewModel::clearTempCache
                    )
                }

                composable<TerminalRoute> {
                    TerminalScreen(
                        lines = terminalLines,
                        currentPath = terminalPath,
                        onExecuteCommand = viewModel::runTerminalCommand,
                        onBack = { navController.popBackStack() }
                    )
                }

                composable<TermuxWizardRoute> {
                    TermuxSetupWizardScreen(
                        snapshot = termuxSnapshot,
                        setupCommand = viewModel.getCopyableTermuxSetupCommand(),
                        packageSpecs = viewModel.allTermuxPackageSpecs,
                        installLogs = packageInstallLogs,
                        isInstalling = isInstallingPackages,
                        onBackOrSkip = {
                            viewModel.completeTermuxWizard()
                            navController.popBackStack()
                        },
                        onFinishWizard = {
                            viewModel.completeTermuxWizard()
                            navController.popBackStack()
                        },
                        onRecheckLocal = viewModel::refreshTermuxLocalStatus,
                        onOpenMediaXAppInfo = viewModel::openMediaXAppInfo,
                        onOpenTermux = viewModel::openTermuxApp,
                        onCopySetupCommand = viewModel::copyTermuxSetupCommand,
                        onVerifySetup = viewModel::verifyTermuxEnvironment,
                        onInstallAllPackages = viewModel::installAllTermuxPackages,
                        onInstallSelectedPackages = viewModel::installSelectedTermuxPackages
                    )
                }

                composable<VideoPlayerRoute> {
                    VideoPlayerScreen(
                        player = viewModel.playerInstance,
                        state = playbackState,
                        onBack = { navController.popBackStack() },
                        onTogglePlayPause = viewModel::togglePlayPause,
                        onSeekTo = viewModel::seekTo,
                        onSeekBy = viewModel::seekBy,
                        onSkipNext = viewModel::skipToNext,
                        onSkipPrevious = viewModel::skipToPrevious,
                        onCycleAspectRatio = viewModel::cycleAspectRatio,
                        onSelectSpeed = viewModel::setPlaybackSpeed,
                        onSetSleepTimer = viewModel::setSleepTimer,
                        onAdjustAudioDelay = viewModel::adjustAudioDelay,
                        onResetAudioDelay = viewModel::resetAudioDelay,
                        onAdjustSubtitleDelay = viewModel::adjustSubtitleDelay,
                        onResetSubtitleDelay = viewModel::resetSubtitleDelay,
                        onSelectAudioTrack = viewModel::selectAudioTrack,
                        onSelectSubtitleTrack = viewModel::selectSubtitleTrack
                    )
                }

                composable<AudioPlayerRoute> {
                    FullScreenAudioPlayerScreen(
                        state = playbackState,
                        onCollapse = { navController.popBackStack() },
                        onTogglePlayPause = viewModel::togglePlayPause,
                        onSeekTo = viewModel::seekTo,
                        onSkipNext = viewModel::skipToNext,
                        onSkipPrevious = viewModel::skipToPrevious,
                        onToggleShuffle = viewModel::toggleShuffle,
                        onCycleRepeat = viewModel::cycleRepeatMode,
                        onSelectQueueIndex = viewModel::playQueueIndex,
                        onSelectSpeed = viewModel::setPlaybackSpeed,
                        onSetSleepTimer = viewModel::setSleepTimer
                    )
                }
            }
        }
    }

    activeResolutionBundle?.let { bundle ->
        val initialRes = scannerState.perItemResolution[bundle.item.itemId]
            ?: bundle.formats.firstOrNull()?.resolutionLabel
            ?: "Best"
        val initialCont = scannerState.perItemContainer[bundle.item.itemId]
            ?: bundle.formats.firstOrNull()?.container
            ?: bundle.item.primaryFormat

        ResolutionSelectorSheet(
            item = bundle.item,
            formats = bundle.formats,
            initialResolution = initialRes,
            initialContainer = initialCont,
            isAdvancedMode = isAdvancedMode,
            availableEngineIds = engines.filter { it.isInstalled && it.isEnabled }.map { it.engineId },
            onDismiss = { viewModel.dismissResolutionSheet() },
            onConfirmDownload = { config ->
                viewModel.startConfiguredDownload(config)
                viewModel.dismissResolutionSheet()
            }
        )
    }
}
