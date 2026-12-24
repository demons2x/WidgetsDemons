package com.example.widget

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import com.example.ClockSyncManager
import com.example.background.HudBackgroundSyncWorker
import com.example.data.HudPreferencesRepository
import com.example.system.SystemMonitorEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Single manifest receiver handling clock/timezone/date changes, shared non-waking minute syncs,
 * boot/update restore, and fallback power-save/power-connection events across all installed widgets.
 *
 * Avoids duplicate ACTION_POWER_SAVE_MODE_CHANGED processing when [ClockSyncManager]'s dynamic
 * receiver is already registered in the active process.
 */
class WidgetClockSyncReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val appCtx = context.applicationContext

        val isBootOrReplace = action == Intent.ACTION_BOOT_COMPLETED ||
            action == Intent.ACTION_MY_PACKAGE_REPLACED

        // Always keep SystemMonitorEngine ready on boot/replace and prune legacy frame caches
        if (isBootOrReplace) {
            ClockSyncManager.ensureRegistered(appCtx)
            SystemMonitorEngine.getInstance(appCtx).start()
            scope.launch(Dispatchers.IO) {
                WidgetUriPermissions.cleanupLegacyWeatherAnimCache(appCtx)
            }
        }

        if (!WidgetScheduleManager.hasAnyInstalledWidgets(appCtx)) {
            WidgetScheduleManager.cancelAllWhenNoWidgets(appCtx)
            return
        }

        if (action == WidgetScheduleManager.ACTION_SHARED_CLOCK_SYNC &&
            !WidgetScheduleManager.isScreenInteractive(appCtx)
        ) {
            WidgetScheduleManager.cancelClockSync(appCtx)
            return
        }

        // Skip duplicate power-save redraw when dynamic receiver already handles it in-process
        if (action == PowerManager.ACTION_POWER_SAVE_MODE_CHANGED && ClockSyncManager.isRegistered()) {
            return
        }

        val pendingResult = goAsync()
        scope.launch {
            try {
                when (action) {
                    Intent.ACTION_BOOT_COMPLETED,
                    Intent.ACTION_MY_PACKAGE_REPLACED -> {
                        val interval = runCatching {
                            HudPreferencesRepository(appCtx).getSettings().autoRefreshIntervalMinutes
                        }.getOrDefault(60)
                        HudBackgroundSyncWorker.scheduleOrCancel(appCtx, interval)
                        WidgetScheduleManager.syncScheduleState(appCtx)
                        SystemMonitorEngine.getInstance(appCtx).refreshDueMetricsNow(
                            forceAll = true,
                            forceStorage = true,
                            notifyWidget = false
                        )
                        WidgetUpdateScheduler.requestWidgetUpdateNow(
                            context = appCtx,
                            forceWeatherRefresh = false,
                            allowNetworkWeatherFetch = false
                        )
                    }
                    Intent.ACTION_TIME_CHANGED,
                    Intent.ACTION_TIMEZONE_CHANGED,
                    Intent.ACTION_DATE_CHANGED -> {
                        val reason = when (action) {
                            Intent.ACTION_TIME_CHANGED -> "time_changed"
                            Intent.ACTION_TIMEZONE_CHANGED -> "timezone_changed"
                            else -> "date_changed"
                        }
                        WidgetScheduleManager.syncScheduleState(appCtx)
                        WidgetUpdateScheduler.requestClockSyncJob(
                            context = appCtx,
                            reason = reason,
                            forceRender = true
                        )?.join()
                    }
                    WidgetScheduleManager.ACTION_SHARED_CLOCK_SYNC,
                    Intent.ACTION_USER_PRESENT -> {
                        WidgetScheduleManager.syncScheduleState(appCtx)
                        WidgetUpdateScheduler.requestClockSyncNow(appCtx)
                    }
                    PowerManager.ACTION_POWER_SAVE_MODE_CHANGED -> {
                        val pm = appCtx.getSystemService(Context.POWER_SERVICE) as? PowerManager
                        SystemMonitorEngine.getInstance(appCtx).onPowerSaveChanged(pm?.isPowerSaveMode == true)
                        WidgetUpdateScheduler.requestWidgetUpdate(
                            context = appCtx,
                            forceWeatherRefresh = false,
                            allowNetworkWeatherFetch = false,
                            reason = "manifest_power_save"
                        )
                    }
                    Intent.ACTION_POWER_CONNECTED,
                    Intent.ACTION_POWER_DISCONNECTED -> {
                        // Event-driven: update battery from sticky broadcast; engine triggers widget only if changed
                        val engine = SystemMonitorEngine.getInstance(appCtx)
                        engine.refreshBatteryStickyIfNeeded()
                    }
                }
            } catch (_: Throwable) {
            } finally {
                if (!isBootOrReplace && !WidgetScheduleManager.hasAnyInstalledWidgets(appCtx)) {
                    WidgetScheduleManager.cancelAllWhenNoWidgets(appCtx)
                }
                pendingResult?.finish()
            }
        }
    }

    companion object {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    }
}
