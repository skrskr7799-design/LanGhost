package com.langhost.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.langhost.data.NetworkRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive

/**
 * Performs widget-triggered discovery as persistent work instead of holding a
 * BroadcastReceiver's short goAsync() execution window during a network scan.
 */
class WidgetScanWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        return try {
            val repository = NetworkRepository.getInstance(applicationContext)
            val result = repository.scanDevices() ?: return Result.success()
            val onlineCount = result.devices.count { it.isOnline }
            val manager = AppWidgetManager.getInstance(applicationContext)
            val ids = manager.getAppWidgetIds(
                ComponentName(applicationContext, ScanWidgetProvider::class.java)
            )
            ids.forEach {
                ScanWidgetProvider.updateWidget(applicationContext, manager, it, onlineCount)
            }
            Result.success()
        } catch (cancelled: CancellationException) {
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            return Result.success()
        } catch (_: Exception) {
            com.langhost.data.AppLog.warning(
                com.langhost.data.AppLog.Component.WIDGET_WORKER,
                com.langhost.data.AppLog.Event.WIDGET_SCAN_RETRY
            )
            Result.retry()
        }
    }
}
