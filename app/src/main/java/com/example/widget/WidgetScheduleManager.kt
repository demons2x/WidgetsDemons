package com.example.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import com.example.ClockSyncManager
import com.example.background.HudBackgroundSyncWorker

/**
 * Single unified, non-waking schedule manager across all 12 widget providers.
 * Replaces 11 per-provider exact wakeup alarms with one shared inexact RTC schedule
 * that only stays armed while at least one widget is installed and the screen is interactive.
 */
internal object WidgetScheduleManager {

    const val ACTION_SHARED_CLOCK_SYNC = "com.example.ACTION_SHARED_WIDGET_CLOCK_SYNC"
    private const val SHARED_CLOCK_REQUEST_CODE = 7901

    val ALL_COMBO_PROVIDER_CLASSES: List<Class<*>> = listOf(
        SystemHudWidgetProvider::class.java,
        HexHudWidgetProvider::class.java,
        CapsuleHudWidgetProvider::class.java,
        SplitHudWidgetProvider::class.java,
        SCurveHudWidgetProvider::class.java,
        RingGridHudWidgetProvider::class.java,
        BevelHudWidgetProvider::class.java,
        CircuitArchHudWidgetProvider::class.java,
        OrbGlassHudWidgetProvider::class.java,
        BentoHudWidgetProvider::class.java,
        PanelPillHudWidgetProvider::class.java
    )

    val ALL_WIDGET_PROVIDER_CLASSES: List<Class<*>> =
        ALL_COMBO_PROVIDER_CLASSES + HtcFlipWidgetProvider::class.java

    enum class ScheduleDecision {
        ARM_SHARED_NON_WAKING,
        CANCEL_SCREEN_OFF,
        CANCEL_NO_WIDGETS
    }

    fun resolveScheduleDecision(
        hasWidgets: Boolean,
        isInteractive: Boolean
    ): ScheduleDecision = when {
        !hasWidgets -> ScheduleDecision.CANCEL_NO_WIDGETS
        !isInteractive -> ScheduleDecision.CANCEL_SCREEN_OFF
        else -> ScheduleDecision.ARM_SHARED_NON_WAKING
    }

    fun getActiveWidgetIds(context: Context, providerClass: Class<*>): IntArray {
        val appCtx = context.applicationContext
        val manager = runCatching { AppWidgetManager.getInstance(appCtx) }.getOrNull()
            ?: return IntArray(0)
        return runCatching {
            manager.getAppWidgetIds(ComponentName(appCtx, providerClass))
        }.getOrDefault(IntArray(0))
    }

    fun hasAnyInstalledWidgets(context: Context): Boolean {
        val appCtx = context.applicationContext
        val manager = runCatching { AppWidgetManager.getInstance(appCtx) }.getOrNull()
            ?: return false
        return ALL_WIDGET_PROVIDER_CLASSES.any { providerClass ->
            runCatching {
                manager.getAppWidgetIds(ComponentName(appCtx, providerClass)).isNotEmpty()
            }.getOrDefault(false)
        }
    }

    fun isScreenInteractive(context: Context): Boolean {
        val pm = context.applicationContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
            ?: return true
        return pm.isInteractive
    }

    fun syncScheduleState(context: Context) {
        val appCtx = context.applicationContext
        val hasWidgets = hasAnyInstalledWidgets(appCtx)
        val interactive = isScreenInteractive(appCtx)
        when (resolveScheduleDecision(hasWidgets = hasWidgets, isInteractive = interactive)) {
            ScheduleDecision.CANCEL_NO_WIDGETS -> {
                cancelAllWhenNoWidgets(appCtx)
            }
            ScheduleDecision.CANCEL_SCREEN_OFF -> {
                ClockSyncManager.ensureRegistered(appCtx)
                cancelClockSync(appCtx)
            }
            ScheduleDecision.ARM_SHARED_NON_WAKING -> {
                ClockSyncManager.ensureRegistered(appCtx)
                scheduleSharedClockSync(appCtx)
            }
        }
    }

    fun scheduleSharedClockSync(context: Context) {
        runCatching {
            val appCtx = context.applicationContext
            if (!hasAnyInstalledWidgets(appCtx) || !isScreenInteractive(appCtx)) {
                cancelClockSync(appCtx)
                return
            }
            val alarmManager = appCtx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            val pending = buildClockPendingIntent(appCtx)
            val now = System.currentTimeMillis()
            val nextMinute = ((now / 60_000L) + 1L) * 60_000L + 50L
            alarmManager.set(AlarmManager.RTC, nextMinute, pending)
        }
    }

    fun cancelClockSync(context: Context) {
        runCatching {
            val appCtx = context.applicationContext
            val alarmManager = appCtx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            alarmManager.cancel(buildClockPendingIntent(appCtx))
        }
    }

    fun cancelAllWhenNoWidgets(context: Context) {
        val appCtx = context.applicationContext
        cancelClockSync(appCtx)
        HudBackgroundSyncWorker.cancelAll(appCtx)
    }

    fun cancelAllWhenNoWidgetsIfEmpty(context: Context) {
        val appCtx = context.applicationContext
        if (!hasAnyInstalledWidgets(appCtx)) {
            cancelAllWhenNoWidgets(appCtx)
        }
    }

    internal fun buildClockPendingIntent(context: Context): PendingIntent {
        val appCtx = context.applicationContext
        val intent = Intent(appCtx, WidgetClockSyncReceiver::class.java).apply {
            action = ACTION_SHARED_CLOCK_SYNC
        }
        return PendingIntent.getBroadcast(
            appCtx,
            SHARED_CLOCK_REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
