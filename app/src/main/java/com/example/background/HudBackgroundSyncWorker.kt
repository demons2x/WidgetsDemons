package com.example.background

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.data.HudPreferencesRepository
import com.example.widget.WidgetScheduleManager
import com.example.widget.WidgetUpdateScheduler
import java.util.concurrent.TimeUnit

/**
 * Battery-respecting background synchronization via Jetpack WorkManager.
 * Uses Android's native PeriodicWorkRequest (minimum 15 minutes) with CONNECTED + BatteryNotLow
 * constraints, cancels itself when no widgets remain installed, and shares one state snapshot
 * across all active widgets.
 */
class HudBackgroundSyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        if (!WidgetScheduleManager.hasAnyInstalledWidgets(applicationContext)) {
            WidgetScheduleManager.cancelAllWhenNoWidgets(applicationContext)
            return Result.success()
        }
        return runCatching {
            val repo = HudPreferencesRepository(applicationContext)
            val sharedState = repo.buildCurrentHudState(
                forceWeatherRefresh = false,
                allowNetworkWeatherFetch = true,
                isBackground = true
            )
            WidgetUpdateScheduler.requestWidgetUpdateNow(
                context = applicationContext,
                forceWeatherRefresh = false,
                allowNetworkWeatherFetch = false,
                preloadedState = sharedState
            )
            Result.success()
        }.getOrElse {
            if (runAttemptCount < 2) Result.retry() else Result.failure()
        }
    }

    companion object {
        internal const val UNIQUE_WORK_NAME = "hud_weather_telemetry_periodic_sync"

        fun cancelAll(context: Context) {
            val appCtx = context.applicationContext
            val wm = runCatching { WorkManager.getInstance(appCtx) }.getOrNull() ?: return
            wm.cancelUniqueWork(UNIQUE_WORK_NAME)
        }

        fun scheduleOrCancel(
            context: Context,
            intervalMinutes: Int,
            hasWidgetsOverride: Boolean? = null
        ) {
            val appCtx = context.applicationContext
            val wm = runCatching { WorkManager.getInstance(appCtx) }.getOrNull() ?: return
            val hasWidgets = hasWidgetsOverride ?: WidgetScheduleManager.hasAnyInstalledWidgets(appCtx)
            if (intervalMinutes <= 0 || !hasWidgets) {
                wm.cancelUniqueWork(UNIQUE_WORK_NAME)
                return
            }
            val safeMinutes = intervalMinutes.coerceAtLeast(15).toLong()
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .setRequiresBatteryNotLow(true)
                .build()

            val request = PeriodicWorkRequestBuilder<HudBackgroundSyncWorker>(
                safeMinutes,
                TimeUnit.MINUTES
            )
                .setConstraints(constraints)
                .build()

            wm.enqueueUniquePeriodicWork(
                UNIQUE_WORK_NAME,
                ExistingPeriodicWorkPolicy.UPDATE,
                request
            )
        }
    }
}
