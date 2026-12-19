package com.example.widget

import android.content.Context
import android.os.Build
import android.os.PowerManager
import com.example.graphics.LightweightAnimationEngine
import com.example.model.HudTelemetryState

/**
 * Battery, thermal, and reduced-motion guard for widget weather animation.
 * Animation is OFF by default and automatically suppressed under Battery Saver,
 * reduced-motion accessibility settings, non-interactive screen, low battery
 * (<= 15% and not charging), or thermal stress.
 */
internal object WidgetAnimationPolicy {

    const val LOW_BATTERY_THRESHOLD_PERCENT = 15
    const val OVERHEAT_TEMP_C = 40.0f

    fun shouldAnimateWidget(
        enableWidgetWeatherAnimation: Boolean,
        showWeatherSection: Boolean,
        isScreenInteractive: Boolean,
        isPowerSaveMode: Boolean,
        batteryPercent: Int,
        isCharging: Boolean,
        batteryTempC: Float,
        thermalStatus: Int = 0,
        isReducedMotion: Boolean = false
    ): Boolean {
        if (!enableWidgetWeatherAnimation || !showWeatherSection) return false
        if (!isScreenInteractive) return false
        if (isReducedMotion) return false
        if (isPowerSaveMode) return false
        if (batteryPercent <= LOW_BATTERY_THRESHOLD_PERCENT && !isCharging) return false
        if (batteryTempC >= OVERHEAT_TEMP_C) return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
            thermalStatus >= PowerManager.THERMAL_STATUS_SEVERE
        ) {
            return false
        }
        return true
    }

    fun isDeviceAnimAllowed(context: Context, state: HudTelemetryState): Boolean {
        val pm = context.applicationContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val isInteractive = pm?.isInteractive ?: true
        val isPowerSave = pm?.isPowerSaveMode ?: false
        val isReducedMotion = LightweightAnimationEngine.isReducedMotionEnabled(context)
        val thermalStatus = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching { pm?.currentThermalStatus ?: PowerManager.THERMAL_STATUS_NONE }
                .getOrDefault(PowerManager.THERMAL_STATUS_NONE)
        } else {
            0
        }
        return shouldAnimateWidget(
            enableWidgetWeatherAnimation = state.customization.enableWidgetWeatherAnimation,
            showWeatherSection = state.customization.showWeatherSection,
            isScreenInteractive = isInteractive,
            isPowerSaveMode = isPowerSave,
            batteryPercent = state.batteryPercent,
            isCharging = state.isCharging,
            batteryTempC = state.batteryTempC,
            thermalStatus = thermalStatus,
            isReducedMotion = isReducedMotion
        )
    }
}
