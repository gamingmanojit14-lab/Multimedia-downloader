package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.runtime.EmbeddedRuntimeManager
import com.example.data.local.MediaXDatabase
import com.example.data.local.entity.DownloadTaskEntity
import com.example.ui.components.UrlInputCard
import com.example.ui.theme.MediaXTheme
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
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
    fun `embedded runtime initializes required directory hierarchy`() = runTest {
        val manager = EmbeddedRuntimeManager(context)
        val finalState = manager.initializeRuntime().last()

        assertTrue("Runtime should initialize cleanly", finalState.isInitialized)
        assertTrue(manager.runtimeDir.exists())
        assertTrue(manager.binDir.exists())
        assertTrue(manager.enginesDir.exists())
        assertTrue(manager.downloadsDir.exists())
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
}
