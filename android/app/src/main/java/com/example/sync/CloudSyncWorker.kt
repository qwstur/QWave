package com.example.sync

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.QwstursApp
import com.example.data.model.CloudSyncSettings
import com.example.data.model.SyncInterval
import kotlinx.coroutines.flow.first
import java.util.concurrent.TimeUnit

class CloudSyncWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? QwstursApp ?: return Result.failure()
        val repository = app.repository
        val settings = repository.settings.first()

        // Skip network sync if user explicitly enabled Full Offline Mode
        if (!settings.offlineModeOnly && repository.session.value.isYandexConnected) {
            repository.syncYandexLibrary()
        }

        if (settings.cloudSync.autoVerifyOfflineCache) {
            repository.verifyOfflineCache()
        }

        return Result.success()
    }
}

object CloudSyncScheduler {
    private const val UNIQUE_WORK_NAME = "qwsturs_periodic_cloud_sync"

    fun applySchedule(context: Context, settings: CloudSyncSettings) {
        val workManager = WorkManager.getInstance(context.applicationContext)
        if (settings.interval == SyncInterval.MANUAL || settings.interval.intervalHours <= 0L) {
            workManager.cancelUniqueWork(UNIQUE_WORK_NAME)
            return
        }

        val networkType = if (settings.wifiOnly) {
            NetworkType.UNMETERED
        } else {
            NetworkType.CONNECTED
        }

        val constraints = Constraints.Builder()
            .setRequiredNetworkType(networkType)
            .setRequiresBatteryNotLow(true)
            .build()

        val request = PeriodicWorkRequestBuilder<CloudSyncWorker>(
            settings.interval.intervalHours,
            TimeUnit.HOURS
        )
            .setConstraints(constraints)
            .build()

        workManager.enqueueUniquePeriodicWork(
            UNIQUE_WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            request
        )
    }
}
