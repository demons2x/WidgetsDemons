package com.example.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import com.example.ClockSyncManager
import com.example.background.HudBackgroundSyncWorker
import com.example.data.HudPreferencesRepository
import com.example.model.WidgetPresetStyle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

abstract class BasePresetWidgetProvider(
    private val preset: WidgetPresetStyle
) : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        if (appWidgetIds.isEmpty()) return
        val appCtx = context.applicationContext
        WidgetScheduleManager.syncScheduleState(appCtx)
        val pending = goAsync()
        scope.launch {
            try {
                WidgetCoordinator.updatePresetProvider(
                    context = appCtx,
                    providerClass = this@BasePresetWidgetProvider::class.java,
                    preset = preset,
                    forceRender = false
                )
            } catch (_: Throwable) {
            } finally {
                pending.finish()
            }
        }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle
    ) {
        val appCtx = context.applicationContext
        val pending = goAsync()
        scope.launch {
            try {
                WidgetCoordinator.updatePresetProvider(
                    context = appCtx,
                    providerClass = this@BasePresetWidgetProvider::class.java,
                    preset = preset,
                    forceRender = true
                )
            } catch (_: Throwable) {
            } finally {
                pending.finish()
            }
        }
    }

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        val appCtx = context.applicationContext
        ClockSyncManager.ensureRegistered(appCtx)
        WidgetScheduleManager.syncScheduleState(appCtx)
        scope.launch {
            val interval = runCatching {
                HudPreferencesRepository(appCtx).getSettings().autoRefreshIntervalMinutes
            }.getOrDefault(60)
            HudBackgroundSyncWorker.scheduleOrCancel(appCtx, interval)
        }
    }

    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        val appCtx = context.applicationContext
        WidgetCoordinator.clearPresetCache(appCtx, preset)
        WidgetScheduleManager.cancelAllWhenNoWidgetsIfEmpty(appCtx)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        val appCtx = context.applicationContext
        ClockSyncManager.ensureRegistered(appCtx)
        // R5: Custom refresh actions are intentionally ignored on the exported provider.
        // Legitimate widget taps are delivered through non-exported WidgetRefreshReceiver.
    }

    companion object {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

        internal fun triggerRefreshFromInternalReceiver(
            context: Context,
            providerClass: Class<out AppWidgetProvider>,
            preset: WidgetPresetStyle,
            goAsyncBlock: () -> android.content.BroadcastReceiver.PendingResult?
        ) {
            val appCtx = context.applicationContext
            ClockSyncManager.ensureRegistered(appCtx)
            val ids = AppWidgetManager.getInstance(appCtx)
                .getAppWidgetIds(ComponentName(appCtx, providerClass))
            if (ids.isEmpty()) return

            val pending = goAsyncBlock()
            scope.launch {
                try {
                    val repo = HudPreferencesRepository(appCtx)
                    val state = repo.buildCurrentHudState(
                        forceWeatherRefresh = true,
                        allowNetworkWeatherFetch = true
                    )
                    WidgetCoordinator.updatePresetProvider(
                        context = appCtx,
                        providerClass = providerClass,
                        preset = preset,
                        preloadedState = state,
                        forceRender = true
                    )
                } catch (_: Throwable) {
                } finally {
                    pending?.finish()
                }
            }
        }
    }
}

class HtcFlipWidgetProvider : BasePresetWidgetProvider(WidgetPresetStyle.HTC_FLIP)
