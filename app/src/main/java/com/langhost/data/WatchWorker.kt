package com.langhost.data

import android.content.Context
import androidx.work.Constraints
import androidx.work.NetworkType
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import java.util.concurrent.TimeUnit

class WatchWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        return try {
            val appSettings = AppSettings(applicationContext)
            val settings = appSettings.settingsFlow.first()

            if (!settings.watchModeEnabled) {
                return Result.success()
            }

            val repository = NetworkRepository.getInstance(applicationContext)
            val result = repository.scanDevices() ?: return Result.success()

            val latest = appSettings.settingsFlow.first()
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            if (latest.watchModeEnabled && latest.notifyNewDevices && result.newConfirmedDevices.isNotEmpty()) {
                NotificationHelper.notifyNewDevices(applicationContext)
            }

            Result.success()
        } catch (cancelled: CancellationException) {
            // Cancellation from the worker framework must still propagate.
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            return Result.success()
        } catch (_: Exception) {
            AppLog.warning(AppLog.Component.WATCH_WORKER, AppLog.Event.BACKGROUND_SCAN_RETRY)
            Result.retry()
        }
    }

    companion object {
        private const val WORK_NAME = "langhost_watch"

        fun start(context: Context) {
            val request = PeriodicWorkRequestBuilder<WatchWorker>(15, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.UPDATE,
                request
            )
        }

        fun stop(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME)
        }
    }
}
