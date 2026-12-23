package com.example.widget

import android.app.AlarmManager
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.RemoteViews
import com.example.R
import com.example.model.HudTelemetryState
import com.example.model.WidgetPresetStyle

class SystemHudWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        val pendingResult = goAsync()
        host.onUpdateAsync(context, appWidgetManager, appWidgetIds) {
            pendingResult?.finish()
        }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle
    ) {
        val pendingResult = goAsync()
        host.onAppWidgetOptionsChangedAsync(context, appWidgetId) {
            pendingResult?.finish()
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        host.handleReceive(context, intent) { goAsync() }
    }

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        host.onEnabled(context)
    }

    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        host.onDisabled(context)
    }

    companion object {
        const val ACTION_REFRESH = "com.example.ACTION_HUD_WIDGET_REFRESH"
        const val ACTION_TICK = "com.example.ACTION_HUD_WIDGET_TICK"
        const val EXTRA_WIDGET_SHORTCUT = "extra_widget_shortcut"
        const val SHORTCUT_CLOCK = "clock"
        const val SHORTCUT_WEATHER = "weather"

        internal val host = ComboHudWidgetHost(
            providerClass = SystemHudWidgetProvider::class.java,
            preset = WidgetPresetStyle.COMBO_5X2,
            layoutResId = R.layout.widget_system_hud,
            actionRefresh = ACTION_REFRESH,
            actionTick = ACTION_TICK,
            requestCodeBase = 7000,
            clockPrefsName = "hud_widget_clock_prefs",
            filePrefix = "hud_"
        )

        internal fun resolveWidgetAspectRatio(
            sizesDp: List<Pair<Float, Float>>,
            minWidthDp: Int,
            maxHeightDp: Int,
            maxWidthDp: Int,
            minHeightDp: Int,
            isLandscape: Boolean
        ): Float {
            val validSizes = sizesDp.filter { it.first > 0f && it.second > 0f }
            if (validSizes.isNotEmpty()) {
                val chosen = if (isLandscape) {
                    validSizes.maxByOrNull { it.first }
                } else {
                    validSizes.minByOrNull { it.first }
                }
                if (chosen != null) {
                    return (chosen.first / chosen.second).coerceIn(1.55f, 2.95f)
                }
            }
            if (isLandscape && maxWidthDp > 0 && minHeightDp > 0) {
                return (maxWidthDp.toFloat() / minHeightDp.toFloat()).coerceIn(1.55f, 2.95f)
            }
            if (minWidthDp > 0 && maxHeightDp > 0) {
                return (minWidthDp.toFloat() / maxHeightDp.toFloat()).coerceIn(1.55f, 2.95f)
            }
            return 2.45f
        }

        suspend fun updateAllWidgets(context: Context, forceWeatherRefresh: Boolean = false) {
            host.updateAllWidgets(context, forceWeatherRefresh)
        }

        suspend fun syncClockOnly(context: Context) {
            host.syncClockOnly(context)
        }

        fun onSystemClockChanged(context: Context, reasonAction: String) {
            host.onSystemClockChanged(context, reasonAction)
        }

        fun canScheduleExactAlarmsCompat(context: Context): Boolean {
            val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return false
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                alarmManager.canScheduleExactAlarms()
            } else {
                true
            }
        }

        fun buildPinPreviewRemoteViews(
            context: Context,
            state: HudTelemetryState,
            targetAspect: Float = 2.45f
        ): RemoteViews = host.buildPinPreviewRemoteViews(context, state, targetAspect)

        fun buildRemoteViews(
            context: Context,
            state: HudTelemetryState,
            cachedAnimUris: List<Uri>? = null,
            clockFlipProgress: Float = 1f,
            targetAspect: Float = 2.45f,
            renderedImageUri: Uri? = null
        ): RemoteViews = host.buildRemoteViews(
            context = context,
            state = state,
            cachedAnimUris = cachedAnimUris,
            clockFlipProgress = clockFlipProgress,
            targetAspect = targetAspect,
            renderedImageUri = renderedImageUri
        )

        fun scheduleTickAlarm(context: Context) {
            host.scheduleTickAlarm(context)
        }

        fun cancelTickAlarm(context: Context) {
            host.cancelTickAlarm(context)
        }
    }
}
