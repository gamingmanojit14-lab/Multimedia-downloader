package com.example.domain.engine

import android.os.Build
import com.example.core.runtime.EmbeddedRuntimeManager
import com.example.data.local.dao.EngineDao
import com.example.data.local.entity.DownloadEngineEntity
import okhttp3.OkHttpClient

class EngineCoordinator(
    private val runtimeManager: EmbeddedRuntimeManager,
    private val engineDao: EngineDao,
    okHttpClient: OkHttpClient
) {
    val nativeHttpEngine = NativeHttpDownloadEngine(okHttpClient, runtimeManager)
    val nativeHlsDashEngine = NativeHlsDashEngine(okHttpClient, runtimeManager)

    val cliAdapters: List<CliEngineAdapter> = listOf(
        CliEngineAdapter("yt-dlp", "yt-dlp", "yt-dlp", listOf("http"), runtimeManager),
        CliEngineAdapter("gallery-dl", "gallery-dl", "gallery-dl", listOf("gallery", "album"), runtimeManager),
        CliEngineAdapter("streamlink", "Streamlink", "streamlink", listOf("live", ".m3u8"), runtimeManager),
        CliEngineAdapter("lux", "Lux", "lux", listOf("http"), runtimeManager),
        CliEngineAdapter("you-get", "you-get", "you-get", listOf("http"), runtimeManager),
        CliEngineAdapter("aria2", "aria2", "aria2c", listOf("http", "ftp", "magnet:"), runtimeManager),
        CliEngineAdapter("wget", "Wget", "wget", listOf("http", "ftp"), runtimeManager),
        CliEngineAdapter("curl", "cURL", "curl", listOf("http"), runtimeManager),
        CliEngineAdapter("ffmpeg", "FFmpeg", "ffmpeg", emptyList(), runtimeManager),
        CliEngineAdapter("ffprobe", "FFprobe", "ffprobe", emptyList(), runtimeManager)
    )

    val allEngines: List<DownloadEngine> = listOf(nativeHttpEngine, nativeHlsDashEngine) + cliAdapters

    suspend fun syncEnginesToDatabase() {
        val primaryAbi = Build.SUPPORTED_ABIS.firstOrNull() ?: "arm64-v8a"
        val existingMap = engineDao.getAllEngines().associateBy { it.engineId }
        val entities = mutableListOf<DownloadEngineEntity>()

        entities.add(
            DownloadEngineEntity(
                engineId = nativeHttpEngine.engineId,
                displayName = nativeHttpEngine.displayName,
                description = "Multi-connection HTTP/HTTPS direct downloader with Range resume & SSRF guard",
                category = "HTTP / Direct",
                isBuiltInNative = true,
                isInstalled = true,
                isEnabled = existingMap[nativeHttpEngine.engineId]?.isEnabled ?: true,
                isHealthy = true,
                architecture = primaryAbi,
                storageBytes = 0L,
                currentVersion = "2.4.0",
                statusNote = "Built-in Android native engine ready"
            )
        )

        entities.add(
            DownloadEngineEntity(
                engineId = nativeHlsDashEngine.engineId,
                displayName = nativeHlsDashEngine.displayName,
                description = "HLS (.m3u8) & DASH (.mpd) adaptive parser + MediaMuxer A/V merge",
                category = "Streaming / Muxing",
                isBuiltInNative = true,
                isInstalled = true,
                isEnabled = existingMap[nativeHlsDashEngine.engineId]?.isEnabled ?: true,
                isHealthy = true,
                architecture = primaryAbi,
                storageBytes = 0L,
                currentVersion = "2.4.0",
                statusNote = "Built-in MediaExtractor/MediaMuxer ready"
            )
        )

        val descriptions = mapOf(
            "yt-dlp" to "Video/audio extraction, playlists, subtitles & metadata",
            "gallery-dl" to "Image galleries & multi-page album extraction",
            "streamlink" to "Live stream extraction & continuous recording",
            "lux" to "Fast alternative video extractor",
            "you-get" to "Alternative media stream extraction",
            "aria2" to "Multi-connection HTTP/FTP segmented accelerator",
            "wget" to "Direct & recursive HTTP/FTP file fetcher",
            "curl" to "Precision network transfer & header diagnostics",
            "ffmpeg" to "Transcoding, remuxing & HLS/DASH post-processing",
            "ffprobe" to "Deep container, codec, FPS & stream inspection"
        )

        val categories = mapOf(
            "yt-dlp" to "Extractor",
            "gallery-dl" to "Gallery",
            "streamlink" to "Live Stream",
            "lux" to "Extractor",
            "you-get" to "Extractor",
            "aria2" to "Accelerator",
            "wget" to "Transfer",
            "curl" to "Transfer",
            "ffmpeg" to "Media Processor",
            "ffprobe" to "Inspector"
        )

        for (adapter in cliAdapters) {
            val report = adapter.healthCheck()
            val exeFile = runtimeManager.resolveExecutable(
                if (adapter.engineId == "aria2") "aria2c" else adapter.engineId
            )
            val prev = existingMap[adapter.engineId]
            entities.add(
                DownloadEngineEntity(
                    engineId = adapter.engineId,
                    displayName = adapter.displayName,
                    description = descriptions[adapter.engineId].orEmpty(),
                    category = categories[adapter.engineId] ?: "CLI Engine",
                    isBuiltInNative = false,
                    isInstalled = report.available,
                    isEnabled = if (report.available) (prev?.isEnabled ?: true) else false,
                    isHealthy = report.healthy,
                    architecture = primaryAbi,
                    storageBytes = exeFile?.length() ?: 0L,
                    currentVersion = report.version,
                    statusNote = report.note
                )
            )
        }
        engineDao.upsertAll(entities)
    }

    suspend fun selectEngineForUrl(url: String, preferredEngineId: String = "auto"): DownloadEngine {
        if (preferredEngineId != "auto") {
            val explicit = allEngines.firstOrNull { it.engineId == preferredEngineId }
            if (explicit != null && explicit.isAvailable()) return explicit
        }
        val clean = url.substringBefore("?").lowercase()
        if (clean.endsWith(".m3u8") || clean.endsWith(".mpd")) {
            val ytDlp = cliAdapters.firstOrNull { it.engineId == "yt-dlp" }
            if (ytDlp != null && ytDlp.isAvailable()) return ytDlp
            return nativeHlsDashEngine
        }
        val aria2 = cliAdapters.firstOrNull { it.engineId == "aria2" }
        if (aria2 != null && aria2.isAvailable()) return aria2
        return nativeHttpEngine
    }

    fun getEngineById(engineId: String): DownloadEngine {
        return allEngines.firstOrNull { it.engineId == engineId } ?: nativeHttpEngine
    }

    suspend fun testEngine(engineId: String): EngineHealthReport {
        val engine = getEngineById(engineId)
        val report = engine.healthCheck()
        runtimeManager.appendRuntimeLog("[test:$engineId] available=${report.available}, healthy=${report.healthy}, note=${report.note}")
        syncEnginesToDatabase()
        return report
    }
}
