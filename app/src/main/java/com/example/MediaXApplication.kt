package com.example

import android.app.Application
import android.content.Context
import com.example.core.network.NetworkClientFactory
import com.example.core.runtime.EmbeddedRuntimeManager
import com.example.core.runtime.SandboxedTerminalExecutor
import com.example.data.local.MediaXDatabase
import com.example.data.local.MediaXPreferences
import com.example.domain.download.DownloadQueueManager
import com.example.domain.engine.EngineCoordinator
import com.example.domain.scanner.WebpageMediaScanner
import com.example.service.MediaRecoveryWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class AppContainer(context: Context) {
    val okHttpClient = NetworkClientFactory.createClient()
    val database = MediaXDatabase.getInstance(context)
    val preferences = MediaXPreferences(context)
    val runtimeManager = EmbeddedRuntimeManager(context)
    val terminalExecutor = SandboxedTerminalExecutor(runtimeManager, okHttpClient)
    val engineCoordinator = EngineCoordinator(runtimeManager, database.engineDao(), okHttpClient)
    val webpageScanner = WebpageMediaScanner(context, okHttpClient, engineCoordinator)
    val downloadQueueManager = DownloadQueueManager(
        context = context,
        downloadDao = database.downloadDao(),
        settingsDao = database.settingsDao(),
        engineCoordinator = engineCoordinator,
        runtimeManager = runtimeManager
    )
}

class MediaXApplication : Application() {
    lateinit var container: AppContainer
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        container.downloadQueueManager.startQueuePump()

        appScope.launch {
            runCatching { MediaRecoveryWorker.schedule(this@MediaXApplication) }
            container.downloadQueueManager.recoverInterruptedTasks()
            if (container.runtimeManager.isRuntimePresent()) {
                container.runtimeManager.runHealthCheck()
                container.engineCoordinator.syncEnginesToDatabase()
            }
        }
    }
}
