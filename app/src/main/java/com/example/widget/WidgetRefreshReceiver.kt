package com.example.widget

import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.model.WidgetPresetStyle

/**
 * Non-exported internal receiver for widget tap-to-refresh PendingIntents.
 *
 * Because this receiver has `android:exported="false"`, other apps cannot send
 * implicit or explicit broadcasts to trigger widget refreshes. PendingIntents
 * created by our own app still run with our UID, so taps keep working on
 * Honor Launcher and all other Android launchers.
 */
class WidgetRefreshReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val providerClassName = intent.getStringExtra(EXTRA_PROVIDER_CLASS) ?: return
        val appCtx = context.applicationContext
        val host = resolveComboHost(providerClassName)
        if (host != null) {
            host.triggerRefreshFromInternalReceiver(appCtx) { goAsync() }
            return
        }
        val presetEntry = resolvePresetProvider(providerClassName) ?: return
        BasePresetWidgetProvider.triggerRefreshFromInternalReceiver(
            context = appCtx,
            providerClass = presetEntry.first,
            preset = presetEntry.second,
            goAsyncBlock = { goAsync() }
        )
    }

    companion object {
        internal const val EXTRA_PROVIDER_CLASS = "extra_widget_provider_class"
        internal const val ACTION_INTERNAL_REFRESH = "com.example.ACTION_INTERNAL_WIDGET_REFRESH"

        fun createRefreshIntent(
            context: Context,
            providerClass: Class<*>,
            actionTag: String = ACTION_INTERNAL_REFRESH
        ): Intent = Intent(context.applicationContext, WidgetRefreshReceiver::class.java).apply {
            action = actionTag
            setPackage(context.applicationContext.packageName)
            putExtra(EXTRA_PROVIDER_CLASS, providerClass.name)
        }

        internal fun resolveComboHost(providerClassName: String): ComboHudWidgetHost? = when (providerClassName) {
            SystemHudWidgetProvider::class.java.name -> SystemHudWidgetProvider.host
            HexHudWidgetProvider::class.java.name -> HexHudWidgetProvider.host
            CapsuleHudWidgetProvider::class.java.name -> CapsuleHudWidgetProvider.host
            SplitHudWidgetProvider::class.java.name -> SplitHudWidgetProvider.host
            SCurveHudWidgetProvider::class.java.name -> SCurveHudWidgetProvider.host
            RingGridHudWidgetProvider::class.java.name -> RingGridHudWidgetProvider.host
            BevelHudWidgetProvider::class.java.name -> BevelHudWidgetProvider.host
            CircuitArchHudWidgetProvider::class.java.name -> CircuitArchHudWidgetProvider.host
            OrbGlassHudWidgetProvider::class.java.name -> OrbGlassHudWidgetProvider.host
            BentoHudWidgetProvider::class.java.name -> BentoHudWidgetProvider.host
            PanelPillHudWidgetProvider::class.java.name -> PanelPillHudWidgetProvider.host
            else -> null
        }

        internal fun resolvePresetProvider(
            providerClassName: String
        ): Pair<Class<out AppWidgetProvider>, WidgetPresetStyle>? = when (providerClassName) {
            HtcFlipWidgetProvider::class.java.name ->
                HtcFlipWidgetProvider::class.java to WidgetPresetStyle.HTC_FLIP
            else -> null
        }

        internal fun isAllowedProvider(providerClassName: String): Boolean {
            return resolveComboHost(providerClassName) != null ||
                resolvePresetProvider(providerClassName) != null
        }
    }
}
