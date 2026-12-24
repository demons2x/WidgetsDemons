package com.example

import android.app.Application
import android.content.BroadcastReceiver
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.os.Build
import android.os.PowerManager
import com.example.background.HudBackgroundSyncWorker
import com.example.data.HudPreferencesRepository
import com.example.graphics.MemoryManagementEngine
import com.example.system.SystemMonitorEngine
import com.example.weather.HtcWeatherAssets
import com.example.weather.WeatherApiKeyStore
import com.example.weather.WeatherEngine
import com.example.widget.HudFonts
import com.example.widget.WidgetScheduleManager
import com.example.widget.WidgetUpdateScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Keeps one process-wide dynamic receiver registered for [Intent.ACTION_TIME_TICK],
 * [Intent.ACTION_SCREEN_ON], [Intent.ACTION_SCREEN_OFF], and [PowerManager.ACTION_POWER_SAVE_MODE_CHANGED].
 *
 * Coordinates [SystemMonitorEngine] cadence changes and routes widget refreshes through
 * the debounced, single-flight [WidgetUpdateScheduler] to avoid duplicate/overlapping redraws.
 */
object ClockSyncManager {

    @Volatile
    private var registered = false

    private val lock = Any()

    fun isRegistered(): Boolean = registered

    private val dynamicReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val action = intent.action ?: return
            val appCtx = context.applicationContext
            val engine = SystemMonitorEngine.getInstance(appCtx)

            when (action) {
                Intent.ACTION_SCREEN_OFF -> {
                    WidgetScheduleManager.cancelClockSync(appCtx)
                    engine.onScreenOff()
                    return
                }
                PowerManager.ACTION_POWER_SAVE_MODE_CHANGED -> {
                    val pm = appCtx.getSystemService(Context.POWER_SERVICE) as? PowerManager
                    engine.onPowerSaveChanged(pm?.isPowerSaveMode == true)
                    // WidgetUpdateScheduler will only redraw if displayed state actually changed
                    if (WidgetScheduleManager.hasAnyInstalledWidgets(appCtx)) {
                        WidgetUpdateScheduler.requestWidgetUpdate(
                            context = appCtx,
                            forceWeatherRefresh = false,
                            allowNetworkWeatherFetch = false,
                            reason = "power_save_changed"
                        )
                    }
                    return
                }
                Intent.ACTION_SCREEN_ON -> {
                    engine.onScreenOn()
                    if (!WidgetScheduleManager.hasAnyInstalledWidgets(appCtx)) {
                        WidgetScheduleManager.cancelAllWhenNoWidgets(appCtx)
                        return
                    }
                    WidgetScheduleManager.syncScheduleState(appCtx)
                    WidgetUpdateScheduler.requestClockSync(appCtx, reason = "screen_on")
                    return
                }
                Intent.ACTION_TIME_TICK -> {
                    if (!WidgetScheduleManager.hasAnyInstalledWidgets(appCtx)) {
                        WidgetScheduleManager.cancelAllWhenNoWidgets(appCtx)
                        return
                    }
                    val pm = appCtx.getSystemService(Context.POWER_SERVICE) as? PowerManager
                    if (pm?.isInteractive == false) {
                        WidgetScheduleManager.cancelClockSync(appCtx)
                        return
                    }
                    WidgetScheduleManager.syncScheduleState(appCtx)
                    WidgetUpdateScheduler.requestClockSync(appCtx, reason = "time_tick")
                }
            }
        }
    }

    fun ensureRegistered(context: Context) {
        if (registered) return
        synchronized(lock) {
            if (registered) return
            val appCtx = context.applicationContext
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_TIME_TICK)
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                appCtx.registerReceiver(dynamicReceiver, filter, Context.RECEIVER_EXPORTED)
            } else {
                @Suppress("DEPRECATION")
                appCtx.registerReceiver(dynamicReceiver, filter)
            }
            registered = true
        }
    }
}

class HudApplication : Application() {
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        // V5: Initialize HTTP caches for all weather clients once before any client is created.
        WeatherEngine.init(this)
        // V3: Load user-entered private WeatherAPI.com key into memory once on startup.
        WeatherApiKeyStore.init(this)
        ClockSyncManager.ensureRegistered(this)
        SystemMonitorEngine.getInstance(this).start()
        appScope.launch {
            runCatching {
                com.example.widget.WidgetUriPermissions.cleanupLegacyWeatherAnimCache(this@HudApplication)
                HudFonts.load(this@HudApplication)
                val settings = HudPreferencesRepository(this@HudApplication).getSettings()
                HudBackgroundSyncWorker.scheduleOrCancel(this@HudApplication, settings.autoRefreshIntervalMinutes)
                WidgetScheduleManager.syncScheduleState(this@HudApplication)
            }
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        MemoryManagementEngine.trimMemory(level)
        HtcWeatherAssets.trimMemory(level)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        MemoryManagementEngine.onConfigurationChanged()
    }

    @Suppress("DEPRECATION")
    override fun onLowMemory() {
        super.onLowMemory()
        MemoryManagementEngine.trimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL)
        HtcWeatherAssets.trimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL)
    }
}
