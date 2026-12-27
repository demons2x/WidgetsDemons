package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.model.HudTelemetryState
import com.example.model.WidgetPresetStyle
import com.example.ui.theme.HudCornerRadius
import com.example.ui.theme.HudShape
import com.example.ui.theme.LocalHudGlassTokens
import com.example.weather.HtcWeatherAssets
import com.example.widget.HudFonts
import com.example.widget.PresetWidgetRenderer

/**
 * Returns the real aspect ratio for every widget preset (no stretching/cropping).
 */
fun widgetPresetAspectRatio(preset: WidgetPresetStyle): Float = when (preset) {
    WidgetPresetStyle.HTC_FLIP -> 2.08f
    WidgetPresetStyle.COMBO_5X2,
    WidgetPresetStyle.HEX_GLASS_5X2,
    WidgetPresetStyle.CAPSULE_GLASS_5X2,
    WidgetPresetStyle.SPLIT_GLASS_5X2,
    WidgetPresetStyle.S_CURVE_GLASS_5X2,
    WidgetPresetStyle.RING_GRID_GLASS_5X2,
    WidgetPresetStyle.BEVEL_GLASS_5X2,
    WidgetPresetStyle.CIRCUIT_ARCH_GLASS_5X2,
    WidgetPresetStyle.TRIPLE_ORB_GLASS_5X2,
    WidgetPresetStyle.BENTO_GLASS_5X2,
    WidgetPresetStyle.PANEL_PILL_GLASS_5X2 -> 2.48f
}

/**
 * Returns only the size portion of a preset's sizeLabel (text before "•").
 */
fun widgetPresetSizeOnly(preset: WidgetPresetStyle): String {
    return preset.sizeLabel.substringBefore("•").trim()
}

/**
 * Cache key representing only fields that affect preview rendering at minute granularity
 * (weather, clock minute/date, display settings, and customization).
 * Prevents battery voltage / RAM polling ticks from redrawing library & picker previews.
 */
private data class WidgetPreviewRenderKey(
    val preset: WidgetPresetStyle,
    val hourText: String,
    val minuteText: String,
    val gregorianDateText: String,
    val lunarDateText: String,
    val locationName: String,
    val currentTempC: Int?,
    val highTempC: Int?,
    val lowTempC: Int?,
    val weatherCode: Int,
    val isDay: Boolean,
    val weatherConditionLabel: String,
    val windSpeedKmh: Float?,
    val humidityPercent: Int?,
    val uvIndex: Float?,
    val use24Hour: Boolean,
    val useFahrenheit: Boolean,
    val windSpeedUnitOrdinal: Int,
    val themeModeOrdinal: Int,
    val customization: com.example.model.WidgetCustomizationConfig,
    val spriteEpoch: Int
)

/**
 * Shared live preview canvas for all 12 widget presets.
 * - Uses the existing [PresetWidgetRenderer.drawPreset] without modifying launcher widgets.
 * - Handles tap routing for ALL presets: clock hotspot -> [onTapClock], weather hotspot -> [onTapWeather],
 *   anything else -> [onTapSync].
 * - When [minuteGranularThrottle] is true (used in Library & picker sheet), telemetry-only ticks
 *   do not trigger redraws; previews update only when the minute, weather, or settings change.
 */
@Composable
fun WidgetPresetLiveCanvas(
    state: HudTelemetryState,
    preset: WidgetPresetStyle,
    fonts: HudFonts,
    onTapClock: (() -> Unit)? = null,
    onTapWeather: (() -> Unit)? = null,
    onTapSync: (() -> Unit)? = null,
    minuteGranularThrottle: Boolean = false,
    modifier: Modifier = Modifier
) {
    val hasTapHandler = onTapClock != null || onTapWeather != null || onTapSync != null
    val tapModifier = if (hasTapHandler) {
        Modifier.pointerInput(preset, state.customization.showWeatherSection, onTapClock, onTapWeather, onTapSync) {
            detectTapGestures { offset ->
                val normX = offset.x / size.width.toFloat().coerceAtLeast(1f)
                val normY = offset.y / size.height.toFloat().coerceAtLeast(1f)
                val showWeather = state.customization.showWeatherSection
                val hitClock: Boolean
                val hitWeather: Boolean
                when (preset) {
                    WidgetPresetStyle.COMBO_5X2,
                    WidgetPresetStyle.HEX_GLASS_5X2,
                    WidgetPresetStyle.CAPSULE_GLASS_5X2 -> {
                        hitClock = normX <= 0.48f && normY <= 0.62f
                        hitWeather = normX > 0.48f && normY <= 0.62f && showWeather && !(normX >= 0.80f && normY <= 0.13f)
                    }
                    WidgetPresetStyle.SPLIT_GLASS_5X2 -> {
                        hitClock = normX in 0.30f..0.68f && normY <= 0.80f
                        hitWeather = normX > 0.68f && showWeather
                    }
                    WidgetPresetStyle.S_CURVE_GLASS_5X2 -> {
                        hitClock = normX <= 0.46f && normY <= 0.64f
                        hitWeather = normX > 0.46f && normY in 0.16f..0.64f && showWeather
                    }
                    WidgetPresetStyle.RING_GRID_GLASS_5X2 -> {
                        hitClock = normX <= 0.41f
                        hitWeather = normX in 0.41f..0.62f && showWeather
                    }
                    WidgetPresetStyle.BEVEL_GLASS_5X2 -> {
                        hitClock = normX <= 0.48f && normY <= 0.68f
                        hitWeather = normX > 0.48f && normY <= 0.68f && showWeather
                    }
                    WidgetPresetStyle.CIRCUIT_ARCH_GLASS_5X2 -> {
                        hitClock = normX <= 0.42f
                        hitWeather = normX in 0.42f..0.67f && showWeather
                    }
                    WidgetPresetStyle.TRIPLE_ORB_GLASS_5X2 -> {
                        hitClock = normX <= 0.33f
                        hitWeather = normX in 0.33f..0.67f && showWeather
                    }
                    WidgetPresetStyle.BENTO_GLASS_5X2 -> {
                        hitClock = normX <= 0.45f
                        hitWeather = normX > 0.45f && normY <= 0.48f && showWeather
                    }
                    WidgetPresetStyle.PANEL_PILL_GLASS_5X2 -> {
                        hitClock = normX <= 0.44f && normY <= 0.68f
                        hitWeather = normX > 0.44f && normY <= 0.48f && showWeather
                    }
                    WidgetPresetStyle.HTC_FLIP -> {
                        hitClock = normX <= 0.50f && normY <= 0.66f
                        hitWeather = normX > 0.50f && showWeather
                    }
                }
                when {
                    hitClock -> (onTapClock ?: onTapSync)?.invoke()
                    hitWeather -> (onTapWeather ?: onTapSync)?.invoke()
                    else -> onTapSync?.invoke()
                }
            }
        }
    } else {
        Modifier
    }

    val tokens = LocalHudGlassTokens.current
    val spriteEpoch by HtcWeatherAssets.spriteReadyEpoch.collectAsStateWithLifecycle()

    val renderKey = if (minuteGranularThrottle) {
        remember(
            preset,
            state.hourText,
            state.minuteText,
            state.gregorianDateText,
            state.lunarDateText,
            state.locationName,
            state.currentTempC,
            state.highTempC,
            state.lowTempC,
            state.weatherCode,
            state.isDay,
            state.weatherConditionLabel,
            state.windSpeedKmh,
            state.humidityPercent,
            state.uvIndex,
            state.use24Hour,
            state.useFahrenheit,
            state.windSpeedUnit,
            state.themeMode,
            state.customization,
            spriteEpoch
        ) {
            WidgetPreviewRenderKey(
                preset = preset,
                hourText = state.hourText,
                minuteText = state.minuteText,
                gregorianDateText = state.gregorianDateText,
                lunarDateText = state.lunarDateText,
                locationName = state.locationName,
                currentTempC = state.currentTempC,
                highTempC = state.highTempC,
                lowTempC = state.lowTempC,
                weatherCode = state.weatherCode,
                isDay = state.isDay,
                weatherConditionLabel = state.weatherConditionLabel,
                windSpeedKmh = state.windSpeedKmh,
                humidityPercent = state.humidityPercent,
                uvIndex = state.uvIndex,
                use24Hour = state.use24Hour,
                useFahrenheit = state.useFahrenheit,
                windSpeedUnitOrdinal = state.windSpeedUnit.ordinal,
                themeModeOrdinal = state.themeMode.ordinal,
                customization = state.customization,
                spriteEpoch = spriteEpoch
            )
        }
    } else {
        null
    }

    val effectiveState = if (minuteGranularThrottle) {
        remember(renderKey) { state }
    } else {
        state
    }

    Box(
        modifier = modifier
            .clip(HudShape)
            .drawWithCache {
                val cr = HudCornerRadius.toPx()
                val strokePx = 1.dp.toPx()
                val inset = strokePx * 0.5f
                val bgBrush = Brush.linearGradient(
                    colors = if (tokens.isDark) {
                        listOf(Color(0xFF0A1828), Color(0xFF14273E), Color(0xFF0A1526))
                    } else {
                        listOf(Color(0xFF162436), Color(0xFF233852), Color(0xFF101C2B))
                    }
                )
                val rimBrush = Brush.linearGradient(
                    colors = listOf(
                        Color.White.copy(alpha = 0.24f),
                        Color.White.copy(alpha = 0.06f),
                        tokens.accentCyan.copy(alpha = 0.18f)
                    )
                )
                val borderSize = Size((size.width - strokePx).coerceAtLeast(1f), (size.height - strokePx).coerceAtLeast(1f))
                onDrawBehind {
                    drawRoundRect(brush = bgBrush, cornerRadius = CornerRadius(cr, cr))
                    drawRoundRect(
                        brush = rimBrush,
                        topLeft = Offset(inset, inset),
                        size = borderSize,
                        cornerRadius = CornerRadius((cr - inset).coerceAtLeast(0f), (cr - inset).coerceAtLeast(0f)),
                        style = Stroke(width = strokePx)
                    )
                }
            }
            .then(tapModifier)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val readyEpoch = spriteEpoch
            if (readyEpoch >= 0) {
                drawIntoCanvas { canvas ->
                    PresetWidgetRenderer.drawPreset(
                        canvas = canvas.nativeCanvas,
                        width = size.width,
                        height = size.height,
                        state = effectiveState,
                        preset = preset,
                        fonts = fonts,
                        animTimeSec = 0f
                    )
                }
            }
        }
    }
}
