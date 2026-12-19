package com.example.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.RemoteViews
import com.example.R
import com.example.model.HudTelemetryState
import com.example.model.WidgetPresetStyle

/**
 * 7th Home Screen AppWidget Provider: Capsule Glass HUD 5x2.
 * Shares all high-res FileProvider rendering, 16-frame ViewFlipper animated weather,
 * 3D flip-clock animation, system Clock/Weather shortcuts, and non-jumping refresh
 * improvements with Combo HUD 5x2.
 */
class CapsuleHudWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        val pendingResult = goAsync()
        host.onUpdateAsync(context, appWidgetManager, appWidgetIds) {
            pendingResult.finish()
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
            pendingResult.finish()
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
        const val ACTION_REFRESH = "com.example.ACTION_CAPSULE_HUD_WIDGET_REFRESH"
        const val ACTION_TICK = "com.example.ACTION_CAPSULE_HUD_WIDGET_TICK"

        internal val host = ComboHudWidgetHost(
            providerClass = CapsuleHudWidgetProvider::class.java,
            preset = WidgetPresetStyle.CAPSULE_GLASS_5X2,
            layoutResId = R.layout.widget_capsule_hud,
            actionRefresh = ACTION_REFRESH,
            actionTick = ACTION_TICK,
            requestCodeBase = 9500,
            clockPrefsName = "capsule_hud_widget_clock_prefs",
            filePrefix = "capsule_hud_"
        )

        suspend fun updateAllWidgets(context: Context, forceWeatherRefresh: Boolean = false) {
            host.updateAllWidgets(context, forceWeatherRefresh)
        }

        suspend fun syncClockOnly(context: Context) {
            host.syncClockOnly(context)
        }

        fun onSystemClockChanged(context: Context, reasonAction: String) {
            host.onSystemClockChanged(context, reasonAction)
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
