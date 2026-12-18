package com.example.service

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.MediaXApplication
import java.util.concurrent.TimeUnit

class MediaRecoveryWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? MediaXApplication ?: return Result.success()
        app.container.runtimeManager.runHealthCheck()
        app.container.engineCoordinator.syncEnginesToDatabase()
        return Result.success()
    }

    companion object {
        private const val WORK_NAME = "mediax_periodic_health_sync"

        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<MediaRecoveryWorker>(12, TimeUnit.HOURS)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request
            )
        }
    }
}
