package com.example.domain.engine

import android.os.Build
import com.example.core.runtime.EmbeddedRuntimeManager
import com.example.core.termux.TermuxConnectionManager
import com.example.core.termux.TermuxPackageManager
import com.example.core.termux.TermuxTaskController
import com.example.core.termux.TermuxToolInstallState
import com.example.data.local.dao.EngineDao
import com.example.data.local.entity.DownloadEngineEntity
import okhttp3.OkHttpClient

class EngineCoordinator(
    private val runtimeManager: EmbeddedRuntimeManager,
    private val termuxConnectionManager: TermuxConnectionManager,
    private val termuxPackageManager: TermuxPackageManager,
    private val termuxTaskController: TermuxTaskController,
    private val engineDao: EngineDao,
    okHttpClient: OkHttpClient
) {
    val nativeHttpEngine = NativeHttpDownloadEngine(okHttpClient, runtimeManager)
    val nativeHlsDashEngine = NativeHlsDashEngine(okHttpClient, runtimeManager)

    val termuxAdapters: List<TermuxEngineAdapter> = listOf(
        TermuxEngineAdapter("yt-dlp", "yt-dlp", "yt-dlp", termuxConnectionManager, termuxPackageManager, termuxTaskController),
        TermuxEngineAdapter("ffmpeg", "FFmpeg", "ffmpeg", termuxConnectionManager, termuxPackageManager, termuxTaskController),
        TermuxEngineAdapter("ffprobe", "FFprobe", "ffprobe", termuxConnectionManager, termuxPackageManager, termuxTaskController),
        TermuxEngineAdapter("aria2", "aria2", "aria2c", termuxConnectionManager, termuxPackageManager, termuxTaskController),
        TermuxEngineAdapter("gallery-dl", "gallery-dl", "gallery-dl", termuxConnectionManager, termuxPackageManager, termuxTaskController),
        TermuxEngineAdapter("streamlink", "Streamlink", "streamlink", termuxConnectionManager, termuxPackageManager, termuxTaskController),
        TermuxEngineAdapter("lux", "Lux", "lux", termuxConnectionManager, termuxPackageManager, termuxTaskController),
        TermuxEngineAdapter("you-get", "you-get", "you-get", termuxConnectionManager, termuxPackageManager, termuxTaskController),
        TermuxEngineAdapter("wget", "Wget", "wget", termuxConnectionManager, termuxPackageManager, termuxTaskController),
        TermuxEngineAdapter("curl", "cURL", "curl", termuxConnectionManager, termuxPackageManager, termuxTaskController)
    )

    val allEngines: List<DownloadEngine> = listOf(nativeHttpEngine, nativeHlsDashEngine) + termuxAdapters

    suspend fun syncEnginesToDatabase() {
        val deviceAbi = Build.SUPPORTED_ABIS.firstOrNull() ?: "arm64-v8a"
        val termuxSnap = termuxConnectionManager.snapshot.value
        val termuxArch = termuxSnap.termuxArch ?: deviceAbi
        val existingMap = engineDao.getAllEngines().associateBy { it.engineId }
        val entities = mutableListOf<DownloadEngineEntity>()

        entities.add(
            DownloadEngineEntity(
                engineId = nativeHttpEngine.engineId,
                displayName = nativeHttpEngine.displayName,
                description = "Built-in Kotlin HTTP/HTTPS downloader with Range resume & SSRF guard",
                category = "HTTP / Direct",
                backendType = "NATIVE_KOTLIN",
                installState = "NATIVE_READY",
                isBuiltInNative = true,
                isInstalled = true,
                isEnabled = existingMap[nativeHttpEngine.engineId]?.isEnabled ?: true,
                isHealthy = true,
                architecture = deviceAbi,
                storageBytes = 0L,
                currentVersion = "2.4.0",
                statusNote = "Built-in Kotlin engine ready"
            )
        )

        entities.add(
            DownloadEngineEntity(
                engineId = nativeHlsDashEngine.engineId,
                displayName = nativeHlsDashEngine.displayName,
                description = "Built-in Kotlin HLS (.m3u8) & DASH (.mpd) parser + MediaMuxer merge",
                category = "Streaming / Muxing",
                backendType = "NATIVE_KOTLIN",
                installState = "NATIVE_READY",
                isBuiltInNative = true,
                isInstalled = true,
                isEnabled = existingMap[nativeHlsDashEngine.engineId]?.isEnabled ?: true,
                isHealthy = true,
                architecture = deviceAbi,
                storageBytes = 0L,
                currentVersion = "2.4.0",
                statusNote = "Built-in Kotlin MediaMuxer ready"
            )
        )

        val descriptions = mapOf(
            "yt-dlp" to "Video/audio extraction, playlists, subtitles & metadata via Termux",
            "ffmpeg" to "Audio/video merging, remuxing & transcoding via Termux",
            "ffprobe" to "Deep container, codec, FPS & stream inspection via Termux",
            "aria2" to "Multi-connection HTTP/FTP segmented accelerator via Termux",
            "gallery-dl" to "Image galleries & multi-page album extraction via Termux",
            "streamlink" to "Live stream extraction & recording via Termux",
            "lux" to "Alternative video extractor via Termux",
            "you-get" to "Alternative media stream extraction via Termux",
            "wget" to "Direct & recursive HTTP/FTP file fetcher via Termux",
            "curl" to "Precision network transfer & header diagnostics via Termux"
        )

        val categories = mapOf(
            "yt-dlp" to "Extractor",
            "ffmpeg" to "Media Processor",
            "ffprobe" to "Inspector",
            "aria2" to "Accelerator",
            "gallery-dl" to "Gallery",
            "streamlink" to "Live Stream",
            "lux" to "Extractor",
            "you-get" to "Extractor",
            "wget" to "Transfer",
            "curl" to "Transfer"
        )

        val hasFreshProbe = termuxSnap.tools.isNotEmpty()
        for (adapter in termuxAdapters) {
            val toolStatus = termuxSnap.tools[adapter.engineId]
            val prev = existingMap[adapter.engineId]
            val preserveCached = !hasFreshProbe &&
                termuxSnap.isTermuxInstalled &&
                termuxSnap.hasRunCommandPermission &&
                prev?.isInstalled == true

            val isInstalled = if (preserveCached) true else (toolStatus?.isHealthy == true)
            val installState = when {
                preserveCached -> prev!!.installState
                toolStatus != null -> toolStatus.installState.name
                else -> TermuxToolInstallState.NOT_INSTALLED.name
            }
            entities.add(
                DownloadEngineEntity(
                    engineId = adapter.engineId,
                    displayName = adapter.displayName,
                    description = descriptions[adapter.engineId].orEmpty(),
                    category = categories[adapter.engineId] ?: "Termux Engine",
                    backendType = "TERMUX",
                    installState = installState,
                    isBuiltInNative = false,
                    isInstalled = isInstalled,
                    isEnabled = if (isInstalled) (prev?.isEnabled ?: true) else false,
                    isHealthy = if (preserveCached) prev!!.isHealthy else isInstalled,
                    architecture = termuxArch,
                    storageBytes = 0L,
                    currentVersion = if (preserveCached) prev!!.currentVersion else (toolStatus?.version ?: "Not Installed"),
                    statusNote = when {
                        preserveCached -> prev!!.statusNote
                        toolStatus != null -> toolStatus.note
                        termuxSnap.isTermuxInstalled -> "Not installed in Termux"
                        else -> "Requires Termux connection"
                    }
                )
            )
        }
        engineDao.upsertAll(entities)
    }

    suspend fun selectEngineForUrl(
        url: String,
        preferredEngineId: String = "auto",
        preferYtDlp: Boolean = false
    ): DownloadEngine {
        if (preferredEngineId != "auto") {
            val explicit = allEngines.firstOrNull { it.engineId == preferredEngineId }
            if (explicit != null && explicit.isAvailable()) return explicit
        }
        val clean = url.substringBefore("?").lowercase()
        val ytDlp = termuxAdapters.firstOrNull { it.engineId == "yt-dlp" }
        if (preferYtDlp && ytDlp != null && ytDlp.isAvailable()) {
            return ytDlp
        }
        if (clean.endsWith(".m3u8") || clean.endsWith(".mpd")) {
            return nativeHlsDashEngine
        }
        // Prefer Termux yt-dlp for webpage URLs if Termux is connected and yt-dlp is verified
        if (ytDlp != null && ytDlp.isAvailable() && !isDirectBinaryFile(clean)) {
            return ytDlp
        }
        val aria2 = termuxAdapters.firstOrNull { it.engineId == "aria2" }
        if (aria2 != null && aria2.isAvailable() && !isImageFile(clean)) return aria2
        return nativeHttpEngine
    }

    private fun isDirectBinaryFile(cleanUrl: String): Boolean {
        return listOf(
            ".mp4", ".webm", ".mkv", ".mov", ".m4v",
            ".mp3", ".m4a", ".flac", ".wav", ".opus", ".ogg",
            ".jpg", ".jpeg", ".png", ".webp", ".gif"
        ).any { cleanUrl.endsWith(it) }
    }

    private fun isImageFile(cleanUrl: String): Boolean {
        return listOf(".jpg", ".jpeg", ".png", ".webp", ".gif").any { cleanUrl.endsWith(it) }
    }

    fun getEngineById(engineId: String): DownloadEngine {
        return allEngines.firstOrNull { it.engineId == engineId } ?: nativeHttpEngine
    }

    suspend fun testEngine(engineId: String): EngineHealthReport {
        val engine = getEngineById(engineId)
        if (!engine.isBuiltInNative) {
            termuxConnectionManager.checkRuntimeHealth()
        }
        val report = engine.healthCheck()
        runtimeManager.appendRuntimeLog("[test:$engineId] available=${report.available}, healthy=${report.healthy}, note=${report.note}")
        syncEnginesToDatabase()
        return report
    }
}
