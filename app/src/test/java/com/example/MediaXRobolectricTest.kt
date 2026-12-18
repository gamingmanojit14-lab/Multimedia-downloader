package com.example

import android.content.Context
import android.os.Build
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.runtime.EmbeddedRuntimeManager
import com.example.core.termux.TermuxConnectionManager
import com.example.core.termux.TermuxConnectionState
import com.example.core.termux.TermuxConstants
import com.example.core.termux.TermuxEnvironmentSnapshot
import com.example.core.termux.TermuxPackageManager
import com.example.data.local.MediaXDatabase
import com.example.data.local.entity.DownloadEngineEntity
import com.example.data.local.entity.DownloadHistoryEntity
import com.example.data.local.entity.DownloadStatus
import com.example.data.local.entity.DownloadTaskEntity
import com.example.player.AspectRatioMode
import com.example.player.PlayableMediaItem
import com.example.player.PlayerUiState
import com.example.player.RepeatModeOption
import com.example.ui.components.DownloadTaskCard
import com.example.ui.components.EngineStatusCard
import com.example.ui.components.UrlInputCard
import com.example.ui.player.FullScreenAudioPlayerScreen
import com.example.ui.player.MiniAudioPlayerBar
import com.example.ui.player.VideoPlayerScreen
import com.example.ui.screens.TermuxSetupWizardScreen
import com.example.ui.theme.MediaXTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MediaXRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var db: MediaXDatabase

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, MediaXDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun teardown() {
        db.close()
    }

    @Test
    fun `embedded runtime initializes lightweight local workspace hierarchy`() = runTest {
        val manager = EmbeddedRuntimeManager(context)
        val finalState = manager.initializeRuntime().last()

        assertTrue("Workspace should initialize cleanly", finalState.isInitialized)
        assertTrue(manager.rootDir.exists())
        assertTrue(manager.downloadsDir.exists())
        assertTrue(manager.tempDir.exists())
        assertTrue(manager.cacheDir.exists())
        assertTrue(manager.logsDir.exists())
        assertTrue(manager.configDir.exists())

        val health = manager.runHealthCheck()
        assertTrue(health.nativeEnginesReady)
        assertTrue(health.isHealthy)
    }

    @Test
    fun `room download dao persists tasks and detects duplicates`() = runTest {
        val dao = db.downloadDao()
        val task = DownloadTaskEntity(
            taskId = "t-1",
            originalUrl = "https://example.com/watch",
            mediaUrl = "https://cdn.example.com/clip.mp4",
            normalizedMediaUrl = "https://cdn.example.com/clip.mp4",
            title = "Sample Clip",
            sourceDomain = "example.com",
            selectedResolution = "1080p FHD",
            selectedFormat = "MP4",
            selectedContainer = "MP4",
            engineId = "mediax-http"
        )
        dao.upsertTask(task)

        val fetched = dao.getTaskById("t-1")
        assertNotNull(fetched)
        assertEquals("Sample Clip", fetched?.title)

        val dup = dao.findActiveDuplicate(
            normalizedUrl = "https://cdn.example.com/clip.mp4",
            resolution = "1080p FHD",
            container = "MP4"
        )
        assertNotNull("Duplicate active task should be detected", dup)
    }

    @Test
    fun `engine dao persists backendType and installState`() = runTest {
        val engineDao = db.engineDao()
        engineDao.upsertAll(
            listOf(
                DownloadEngineEntity(
                    engineId = "yt-dlp",
                    displayName = "yt-dlp",
                    description = "Video extractor",
                    category = "Extractor",
                    backendType = "TERMUX",
                    installState = "INSTALLED_IN_TERMUX",
                    isBuiltInNative = false,
                    isInstalled = true,
                    isEnabled = true,
                    isHealthy = true,
                    architecture = "aarch64",
                    storageBytes = 0L,
                    currentVersion = "2025.01"
                )
            )
        )

        val all = engineDao.getAllEngines()
        assertEquals(1, all.size)
        assertEquals("TERMUX", all.first().backendType)
        assertEquals("INSTALLED_IN_TERMUX", all.first().installState)
    }

    @Test
    fun `termux connection manager builds official RUN_COMMAND intent with required extras`() {
        val cm = TermuxConnectionManager(context)
        val intent = cm.buildRunCommandIntent(
            requestId = "req-123",
            commandPath = TermuxConstants.BASH_PATH,
            arguments = arrayOf("-lc", "echo ok"),
            workdir = TermuxConstants.TERMUX_HOME_DIR_PATH,
            background = true
        )

        assertEquals(TermuxConstants.RunCommandService.ACTION_RUN_COMMAND, intent.action)
        assertEquals(TermuxConstants.TERMUX_PACKAGE_NAME, intent.component?.packageName)
        assertEquals(TermuxConstants.RunCommandService.SERVICE_NAME, intent.component?.className)
        assertEquals(TermuxConstants.BASH_PATH, intent.getStringExtra(TermuxConstants.RunCommandService.EXTRA_COMMAND_PATH))
        assertEquals(listOf("-lc", "echo ok"), intent.getStringArrayExtra(TermuxConstants.RunCommandService.EXTRA_ARGUMENTS)?.toList())
        assertEquals(TermuxConstants.TERMUX_HOME_DIR_PATH, intent.getStringExtra(TermuxConstants.RunCommandService.EXTRA_WORKDIR))
        assertTrue(intent.getBooleanExtra(TermuxConstants.RunCommandService.EXTRA_BACKGROUND, false))
        val pi = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(TermuxConstants.RunCommandService.EXTRA_PENDING_INTENT, android.app.PendingIntent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(TermuxConstants.RunCommandService.EXTRA_PENDING_INTENT)
        }
        assertNotNull(pi)
    }

    @Test
    fun `termux connection manager detects missing package cleanly and supports disconnect`() {
        val cm = TermuxConnectionManager(context)
        val snap = cm.refreshLocalStatus()
        assertFalse(snap.isTermuxInstalled)
        assertEquals(TermuxConnectionState.NOT_INSTALLED, snap.connectionState)

        cm.disconnect()
        assertEquals(TermuxConnectionState.DISCONNECTED, cm.snapshot.value.connectionState)
    }

    @Test
    fun `url input card renders interactive controls`() {
        composeRule.setContent {
            MediaXTheme {
                UrlInputCard(
                    urlText = "https://example.com/video",
                    onUrlChange = {},
                    onPasteClick = {},
                    onClearClick = {},
                    onScanWebpage = {},
                    onQuickDownload = {}
                )
            }
        }

        composeRule.onNodeWithTag("url_input_field").assertIsDisplayed()
        composeRule.onNodeWithTag("scan_webpage_button").assertIsDisplayed()
        composeRule.onNodeWithTag("quick_download_button").assertIsDisplayed()
    }

    @Test
    fun `engine status card renders TERMUX BACKEND and NATIVE KOTLIN badges accurately`() {
        val nativeEngine = DownloadEngineEntity(
            engineId = "mediax-http",
            displayName = "MediaX Native HTTP",
            description = "Built-in Kotlin downloader",
            category = "HTTP",
            backendType = "NATIVE_KOTLIN",
            installState = "NATIVE_READY",
            isBuiltInNative = true,
            isInstalled = true,
            isEnabled = true,
            isHealthy = true,
            architecture = "arm64-v8a",
            storageBytes = 0L,
            currentVersion = "2.4.0"
        )
        val termuxEngine = DownloadEngineEntity(
            engineId = "yt-dlp",
            displayName = "yt-dlp",
            description = "Termux video extractor",
            category = "Extractor",
            backendType = "TERMUX",
            installState = "INSTALLED_IN_TERMUX",
            isBuiltInNative = false,
            isInstalled = true,
            isEnabled = true,
            isHealthy = true,
            architecture = "aarch64",
            storageBytes = 0L,
            currentVersion = "2025.01"
        )

        composeRule.setContent {
            MediaXTheme {
                androidx.compose.foundation.layout.Column {
                    EngineStatusCard(
                        engine = nativeEngine,
                        onToggleEnabled = {},
                        onTestEngine = {},
                        onUpdateEngine = {},
                        onViewLogs = {}
                    )
                    EngineStatusCard(
                        engine = termuxEngine,
                        onToggleEnabled = {},
                        onTestEngine = {},
                        onUpdateEngine = {},
                        onViewLogs = {}
                    )
                }
            }
        }

        composeRule.onNodeWithText("NATIVE KOTLIN").assertIsDisplayed()
        composeRule.onNodeWithText("Native Ready").assertIsDisplayed()
        composeRule.onNodeWithText("TERMUX BACKEND").assertIsDisplayed()
        composeRule.onNodeWithText("Installed in Termux").assertIsDisplayed()
    }

    @Test
    fun `termux setup wizard displays copyable setup command and action controls`() {
        val cm = TermuxConnectionManager(context)
        val pm = TermuxPackageManager(cm)
        val setupCmd = pm.buildCopyableSetupCommand()
        assertTrue(setupCmd.contains("allow-external-apps=true"))
        assertTrue(setupCmd.contains("termux-setup-storage"))
        assertTrue(setupCmd.contains("Download/MediaX"))

        val snap = TermuxEnvironmentSnapshot(
            isTermuxInstalled = true,
            termuxVersionName = "0.118.1",
            hasRunCommandPermission = false
        )

        composeRule.setContent {
            MediaXTheme {
                TermuxSetupWizardScreen(
                    snapshot = snap,
                    setupCommand = setupCmd,
                    packageSpecs = pm.coreSystemPackages,
                    installLogs = emptyList(),
                    isInstalling = false,
                    onBackOrSkip = {},
                    onFinishWizard = {},
                    onRecheckLocal = {},
                    onOpenMediaXAppInfo = {},
                    onOpenTermux = {},
                    onCopySetupCommand = {},
                    onVerifySetup = {},
                    onInstallAllPackages = {},
                    onInstallSelectedPackages = {}
                )
            }
        }

        composeRule.onNodeWithTag("wizard_list").performScrollToNode(hasTestTag("wizard_open_app_info"))
        composeRule.onNodeWithTag("wizard_open_app_info").assertIsDisplayed()
        composeRule.onNodeWithTag("wizard_list").performScrollToNode(hasTestTag("wizard_setup_command_box"))
        composeRule.onNodeWithTag("wizard_setup_command_box").assertIsDisplayed()
        composeRule.onNodeWithTag("wizard_list").performScrollToNode(hasTestTag("wizard_copy_command"))
        composeRule.onNodeWithTag("wizard_copy_command").assertIsDisplayed()
    }

    @Test
    fun `completed download stays in app first and invokes save to gallery on click`() = runTest {
        val dao = db.downloadDao()
        val task = DownloadTaskEntity(
            taskId = "t-gallery-1",
            originalUrl = "https://example.com/photo",
            mediaUrl = "https://cdn.example.com/photo.jpg",
            normalizedMediaUrl = "https://cdn.example.com/photo.jpg",
            title = "Holiday Photo",
            sourceDomain = "example.com",
            category = "IMAGE",
            selectedResolution = "Original",
            selectedFormat = "JPG",
            selectedContainer = "JPG",
            engineId = "mediax-http",
            status = DownloadStatus.COMPLETED.name,
            progress = 1f,
            downloadedBytes = 2048L,
            totalBytes = 2048L,
            filePath = "/data/user/0/com.example/files/MediaX/downloads/photo.jpg",
            mediaStoreUri = null
        )
        dao.upsertTask(task)
        dao.insertHistory(
            DownloadHistoryEntity(
                historyId = "h-gallery-1",
                taskId = task.taskId,
                title = task.title,
                originalUrl = task.originalUrl,
                filePath = task.filePath!!,
                mediaStoreUri = null,
                resolution = task.selectedResolution,
                format = task.selectedContainer,
                totalBytes = task.totalBytes,
                engineId = task.engineId
            )
        )

        var saveClicked = false
        composeRule.setContent {
            MediaXTheme {
                DownloadTaskCard(
                    task = task,
                    onPause = {},
                    onResume = {},
                    onCancel = {},
                    onRetry = {},
                    onSwitchEngine = {},
                    onOpenFile = {},
                    onSaveToGallery = { saveClicked = true }
                )
            }
        }

        composeRule.onNodeWithText("In App").assertIsDisplayed()
        composeRule.onNodeWithText("Save to Gallery").assertIsDisplayed()
        composeRule.onNodeWithTag("save_to_gallery_t-gallery-1").performClick()
        assertTrue(saveClicked)

        dao.updateTaskMediaStoreUri("t-gallery-1", "content://media/external/images/media/42")
        dao.updateHistoryMediaStoreUriByTaskId("t-gallery-1", "content://media/external/images/media/42")
        assertEquals("content://media/external/images/media/42", dao.getTaskById("t-gallery-1")?.mediaStoreUri)
        assertEquals("content://media/external/images/media/42", dao.getHistoryById("h-gallery-1")?.mediaStoreUri)
    }

    @Test
    fun `library tab delete button removes item after confirmation`() = runTest {
        val dao = db.downloadDao()
        val entry = DownloadHistoryEntity(
            historyId = "h-del-1",
            taskId = "t-del-1",
            title = "Sample Documentary Clip",
            originalUrl = "https://example.com/watch",
            filePath = "/data/user/0/com.example/files/MediaX/downloads/doc.mp4",
            mediaStoreUri = null,
            resolution = "1080p FHD",
            format = "MP4",
            totalBytes = 4096L,
            engineId = "mediax-http"
        )
        dao.insertHistory(entry)

        var deletedId: String? = null
        composeRule.setContent {
            MediaXTheme {
                com.example.ui.screens.DownloadsScreen(
                    allTasks = emptyList(),
                    history = listOf(entry),
                    totalSpeedBytesPerSec = 0L,
                    speedHistory = emptyList(),
                    onPauseTask = {},
                    onResumeTask = {},
                    onCancelTask = {},
                    onRetryTask = {},
                    onSwitchEngine = {},
                    onOpenFile = {},
                    onSaveTaskToGallery = {},
                    onSaveHistoryToGallery = {},
                    onOpenHistoryEntry = {},
                    onDeleteHistoryEntry = { deletedId = it },
                    onSaveAllToGallery = {},
                    onPauseAll = {},
                    onResumeAll = {}
                )
            }
        }

        composeRule.onNodeWithText("Library").performClick()
        composeRule.onNodeWithTag("library_item_h-del-1").assertIsDisplayed()
        composeRule.onNodeWithTag("delete_history_h-del-1").performClick()
        composeRule.onNodeWithTag("confirm_delete_history_button").performClick()

        assertEquals("h-del-1", deletedId)
        dao.deleteHistory("h-del-1")
        assertEquals(null, dao.getHistoryById("h-del-1"))
    }

    @Test
    fun `media discovery card renders distinct VIDEO AUDIO and IMAGE badges`() {
        val videoItem = com.example.data.local.entity.MediaItemEntity(
            itemId = "vid-1",
            scanId = "s-1",
            pageUrl = "https://example.com",
            mediaUrl = "https://example.com/movie.mp4",
            normalizedUrl = "https://example.com/movie.mp4",
            title = "Trailer Video",
            sourceWebsite = "example.com",
            primaryFormat = "MP4",
            mediaType = "VIDEO",
            availableResolutionsCsv = "1080p FHD,720p HD",
            sourceType = "yt-dlp",
            extractionStatus = "Ready"
        )
        val audioItem = videoItem.copy(
            itemId = "aud-1",
            mediaUrl = "https://example.com/song.mp3",
            normalizedUrl = "https://example.com/song.mp3",
            title = "Podcast Audio",
            primaryFormat = "MP3",
            mediaType = "AUDIO",
            availableResolutionsCsv = "Audio Only",
            sourceType = "Audio"
        )
        val imageItem = videoItem.copy(
            itemId = "img-1",
            mediaUrl = "https://example.com/poster.jpg",
            normalizedUrl = "https://example.com/poster.jpg",
            title = "Cover Poster",
            primaryFormat = "JPG",
            mediaType = "IMAGE",
            availableResolutionsCsv = "Original",
            sourceType = "IMAGE"
        )

        composeRule.setContent {
            MediaXTheme {
                androidx.compose.foundation.layout.Column {
                    com.example.ui.components.MediaDiscoveryCard(
                        item = videoItem,
                        selectedResolution = "1080p FHD",
                        selectedContainer = "MP4",
                        estimatedSizeLabel = null,
                        isSelectedForBatch = false,
                        showBatchCheckbox = false,
                        onToggleBatch = {},
                        onOpenResolutionSheet = {},
                        onQuickDownloadItem = {}
                    )
                    com.example.ui.components.MediaDiscoveryCard(
                        item = audioItem,
                        selectedResolution = "Audio Only",
                        selectedContainer = "MP3",
                        estimatedSizeLabel = null,
                        isSelectedForBatch = false,
                        showBatchCheckbox = false,
                        onToggleBatch = {},
                        onOpenResolutionSheet = {},
                        onQuickDownloadItem = {}
                    )
                    com.example.ui.components.MediaDiscoveryCard(
                        item = imageItem,
                        selectedResolution = "Original",
                        selectedContainer = "JPG",
                        estimatedSizeLabel = null,
                        isSelectedForBatch = false,
                        showBatchCheckbox = false,
                        onToggleBatch = {},
                        onOpenResolutionSheet = {},
                        onQuickDownloadItem = {}
                    )
                }
            }
        }

        composeRule.onNodeWithText("VIDEO").assertIsDisplayed()
        composeRule.onNodeWithText("AUDIO").assertIsDisplayed()
        composeRule.onNodeWithText("IMAGE").assertIsDisplayed()
    }

    @Test
    fun `native http engine rejects html webpages and image masquerading as video`() = runTest {
        val manager = EmbeddedRuntimeManager(context)
        manager.initializeRuntime().last()

        val client = okhttp3.OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val path = req.url.encodedPath
                val (ct, bodyStr) = when {
                    path.contains("webpage") -> "text/html; charset=utf-8" to "<html><body><video src='a.mp4'></video></body></html>"
                    path.contains("thumb") -> "image/jpeg" to "FAKEJPEGDATA"
                    else -> "video/mp4" to "FAKEVIDEODATA"
                }
                okhttp3.Response.Builder()
                    .request(req)
                    .protocol(okhttp3.Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .header("Content-Type", ct)
                    .header("Content-Length", bodyStr.length.toString())
                    .body(okhttp3.ResponseBody.create(null, bodyStr))
                    .build()
            }
            .build()

        val engine = com.example.domain.engine.NativeHttpDownloadEngine(client, manager)

        val htmlInspect = engine.inspect("https://93.184.216.34/webpage")
        assertTrue("HTML webpage inspect must fail so scanner triggers", htmlInspect.isFailure)

        val imageDownloadAsVideo = engine.download(
            com.example.domain.engine.DownloadRequest(
                taskId = "t-img-mismatch",
                originalUrl = "https://93.184.216.34/watch",
                mediaUrl = "https://93.184.216.34/thumb.jpg",
                outputFileName = "video_clip",
                container = "MP4",
                resolutionLabel = "720p HD",
                connections = 1,
                destinationDirPath = manager.downloadsDir.absolutePath,
                category = "VIDEO"
            )
        ) {}
        assertTrue(
            "Image response when downloading VIDEO must fail cleanly",
            imageDownloadAsVideo is com.example.domain.engine.EngineDownloadOutcome.Failure
        )
    }

    @Test
    fun `preferences persist allEnginesInstalled and wizardCompleted so wizard does not re-show`() = runTest {
        val prefs = com.example.data.local.MediaXPreferences(context)
        prefs.setAllEnginesInstalled(true)
        prefs.setTermuxWizardCompleted(true)
        prefs.setTermuxAuthorized(true)

        assertTrue(prefs.areAllEnginesInstalled.first())
        assertTrue(prefs.isTermuxWizardCompleted.first())
        assertTrue(prefs.isTermuxAuthorized.first())
    }

    @Test
    fun `video player screen renders controls, lock toggle, and aspect ratio button`() {
        val sampleVideo = PlayableMediaItem(
            id = "vid-player-1",
            title = "4K Nature Documentary",
            subtitle = "example.com",
            mediaUri = "/tmp/sample.mp4",
            isVideo = true,
            durationMs = 125_000L
        )
        var toggledPlayPause = false
        var cycledAspect = false

        composeRule.setContent {
            MediaXTheme {
                VideoPlayerScreen(
                    player = null,
                    state = PlayerUiState(
                        queue = listOf(sampleVideo),
                        currentIndex = 0,
                        currentItem = sampleVideo,
                        isPlaying = false,
                        positionMs = 25_000L,
                        durationMs = 125_000L,
                        aspectRatioMode = AspectRatioMode.FIT
                    ),
                    onBack = {},
                    onTogglePlayPause = { toggledPlayPause = true },
                    onSeekTo = {},
                    onSeekBy = {},
                    onSkipNext = {},
                    onSkipPrevious = {},
                    onCycleAspectRatio = { cycledAspect = true },
                    onSelectSpeed = {},
                    onSetSleepTimer = {},
                    onAdjustAudioDelay = {},
                    onResetAudioDelay = {},
                    onAdjustSubtitleDelay = {},
                    onResetSubtitleDelay = {},
                    onSelectAudioTrack = {},
                    onSelectSubtitleTrack = {}
                )
            }
        }

        composeRule.onNodeWithTag("video_player_title").assertIsDisplayed()
        composeRule.onNodeWithTag("video_play_pause_button").performClick()
        assertTrue(toggledPlayPause)
        composeRule.onNodeWithTag("video_aspect_ratio_button").performClick()
        assertTrue(cycledAspect)

        // Screen Lock hides overlays and leaves floating unlock pill
        composeRule.onNodeWithTag("video_lock_button").performClick()
        composeRule.onNodeWithTag("video_unlock_pill").assertIsDisplayed()
        composeRule.onNodeWithTag("video_unlock_pill").performClick()
        composeRule.onNodeWithTag("video_lock_button").assertIsDisplayed()
    }

    @Test
    fun `mini audio bar and full-screen audio player render and trigger callbacks`() {
        val sampleTrack = PlayableMediaItem(
            id = "aud-player-1",
            title = "Midnight Lo-Fi Mix",
            subtitle = "MediaX Audio",
            mediaUri = "/tmp/mix.mp3",
            isVideo = false,
            durationMs = 210_000L
        )
        var expanded = false
        var playToggled = false
        var repeatCycled = false

        composeRule.setContent {
            MediaXTheme {
                androidx.compose.foundation.layout.Column {
                    MiniAudioPlayerBar(
                        state = PlayerUiState(
                            queue = listOf(sampleTrack),
                            currentItem = sampleTrack,
                            isPlaying = true,
                            positionMs = 45_000L,
                            durationMs = 210_000L
                        ),
                        onExpand = { expanded = true },
                        onTogglePlayPause = { playToggled = true },
                        onSkipNext = {},
                        onSkipPrevious = {},
                        onDismiss = {}
                    )
                    FullScreenAudioPlayerScreen(
                        state = PlayerUiState(
                            queue = listOf(sampleTrack),
                            currentItem = sampleTrack,
                            isPlaying = true,
                            positionMs = 45_000L,
                            durationMs = 210_000L,
                            repeatMode = RepeatModeOption.OFF
                        ),
                        onCollapse = {},
                        onTogglePlayPause = {},
                        onSeekTo = {},
                        onSkipNext = {},
                        onSkipPrevious = {},
                        onToggleShuffle = {},
                        onCycleRepeat = { repeatCycled = true },
                        onSelectQueueIndex = {},
                        onSelectSpeed = {},
                        onSetSleepTimer = {}
                    )
                }
            }
        }

        composeRule.onNodeWithTag("mini_audio_player_bar").performClick()
        assertTrue(expanded)
        composeRule.onNodeWithTag("mini_audio_play_pause_button").performClick()
        assertTrue(playToggled)
        composeRule.onNodeWithTag("audio_repeat_button").performClick()
        assertTrue(repeatCycled)
    }
}
