package com.example.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PaintFlagsDrawFilter
import android.graphics.Path
import android.graphics.RectF
import com.example.model.HudTelemetryMetrics
import com.example.model.HudTelemetryState
import com.example.model.WidgetPresetStyle
import com.example.weather.HtcWeatherAssets
import com.example.weather.WeatherAnimationEngine
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Renders the HTC Flip home-screen & preview widget style ([WidgetPresetStyle.HTC_FLIP])
 * and delegates the 5x2 styles to their dedicated renderers.
 */
object PresetWidgetRenderer {

    private const val LOGICAL_H = 720f
    private val crispDrawFilter = PaintFlagsDrawFilter(
        0,
        Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG
    )
    private const val CRISP_TEXT_FLAGS =
        Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG or Paint.LINEAR_TEXT_FLAG

    fun renderPresetBitmap(
        context: Context,
        state: HudTelemetryState,
        preset: WidgetPresetStyle,
        widthPx: Int,
        heightPx: Int,
        animTimeSec: Float = ((System.currentTimeMillis() % 60_000L) / 1000f)
    ): Bitmap {
        if (preset == WidgetPresetStyle.COMBO_5X2) {
            return HudWidgetRenderer.renderBitmap(
                context = context,
                state = state,
                widthPx = widthPx,
                heightPx = heightPx,
                animTimeSec = animTimeSec,
                includeWeatherInBase = true,
                clockFlipProgress = 1f
            )
        }
        if (preset == WidgetPresetStyle.HEX_GLASS_5X2) {
            return HexHudWidgetRenderer.renderBitmap(
                context = context,
                state = state,
                widthPx = widthPx,
                heightPx = heightPx,
                animTimeSec = animTimeSec,
                includeWeatherInBase = true,
                clockFlipProgress = 1f
            )
        }
        if (preset == WidgetPresetStyle.CAPSULE_GLASS_5X2) {
            return CapsuleHudWidgetRenderer.renderBitmap(
                context = context,
                state = state,
                widthPx = widthPx,
                heightPx = heightPx,
                animTimeSec = animTimeSec,
                includeWeatherInBase = true,
                clockFlipProgress = 1f
            )
        }
        if (preset == WidgetPresetStyle.SPLIT_GLASS_5X2) {
            return SplitHudWidgetRenderer.renderBitmap(
                context = context,
                state = state,
                widthPx = widthPx,
                heightPx = heightPx,
                animTimeSec = animTimeSec,
                includeWeatherInBase = true,
                clockFlipProgress = 1f
            )
        }
        if (preset == WidgetPresetStyle.S_CURVE_GLASS_5X2) {
            return SCurveHudWidgetRenderer.renderBitmap(
                context = context,
                state = state,
                widthPx = widthPx,
                heightPx = heightPx,
                animTimeSec = animTimeSec,
                includeWeatherInBase = true,
                clockFlipProgress = 1f
            )
        }
        if (preset == WidgetPresetStyle.RING_GRID_GLASS_5X2) {
            return RingGridHudWidgetRenderer.renderBitmap(
                context = context,
                state = state,
                widthPx = widthPx,
                heightPx = heightPx,
                animTimeSec = animTimeSec,
                includeWeatherInBase = true,
                clockFlipProgress = 1f
            )
        }
        if (preset == WidgetPresetStyle.BEVEL_GLASS_5X2) {
            return BevelHudWidgetRenderer.renderBitmap(
                context = context,
                state = state,
                widthPx = widthPx,
                heightPx = heightPx,
                animTimeSec = animTimeSec,
                includeWeatherInBase = true,
                clockFlipProgress = 1f
            )
        }
        if (preset == WidgetPresetStyle.CIRCUIT_ARCH_GLASS_5X2) {
            return CircuitArchHudWidgetRenderer.renderBitmap(
                context = context,
                state = state,
                widthPx = widthPx,
                heightPx = heightPx,
                animTimeSec = animTimeSec,
                includeWeatherInBase = true,
                clockFlipProgress = 1f
            )
        }
        if (preset == WidgetPresetStyle.TRIPLE_ORB_GLASS_5X2) {
            return OrbGlassHudWidgetRenderer.renderBitmap(
                context = context,
                state = state,
                widthPx = widthPx,
                heightPx = heightPx,
                animTimeSec = animTimeSec,
                includeWeatherInBase = true,
                clockFlipProgress = 1f
            )
        }
        if (preset == WidgetPresetStyle.BENTO_GLASS_5X2) {
            return BentoHudWidgetRenderer.renderBitmap(
                context = context,
                state = state,
                widthPx = widthPx,
                heightPx = heightPx,
                animTimeSec = animTimeSec,
                includeWeatherInBase = true,
                clockFlipProgress = 1f
            )
        }
        if (preset == WidgetPresetStyle.PANEL_PILL_GLASS_5X2) {
            return PanelPillHudWidgetRenderer.renderBitmap(
                context = context,
                state = state,
                widthPx = widthPx,
                heightPx = heightPx,
                animTimeSec = animTimeSec,
                includeWeatherInBase = true,
                clockFlipProgress = 1f
            )
        }

        val safeW = widthPx.coerceIn(320, 2240)
        val safeH = heightPx.coerceIn(180, 1080)
        val bitmap = Bitmap.createBitmap(safeW, safeH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val fonts = HudFonts.load(context)
        val enableFx = state.customization.enableWidgetWeatherAnimation
        HtcWeatherAssets.ensureLoaded(context)
        HtcWeatherAssets.preloadForEffect(
            context = context,
            effect = state.weatherEffect,
            isDay = state.isDay,
            includeAnimationFrames = enableFx,
            wmoCode = state.weatherCode
        )

        drawPreset(
            canvas = canvas,
            width = safeW.toFloat(),
            height = safeH.toFloat(),
            state = state,
            preset = preset,
            fonts = fonts,
            animTimeSec = if (enableFx) animTimeSec else 0f
        )
        return bitmap
    }

    @Synchronized
    fun drawPreset(
        canvas: Canvas,
        width: Float,
        height: Float,
        state: HudTelemetryState,
        preset: WidgetPresetStyle,
        fonts: HudFonts,
        animTimeSec: Float = 0f
    ) {
        if (preset == WidgetPresetStyle.COMBO_5X2) {
            HudWidgetRenderer.drawHud(
                canvas = canvas,
                width = width,
                height = height,
                state = state,
                fonts = fonts,
                animTimeSec = animTimeSec
            )
            return
        }
        if (preset == WidgetPresetStyle.HEX_GLASS_5X2) {
            HexHudWidgetRenderer.drawHud(
                canvas = canvas,
                width = width,
                height = height,
                state = state,
                fonts = fonts,
                animTimeSec = animTimeSec
            )
            return
        }
        if (preset == WidgetPresetStyle.CAPSULE_GLASS_5X2) {
            CapsuleHudWidgetRenderer.drawHud(
                canvas = canvas,
                width = width,
                height = height,
                state = state,
                fonts = fonts,
                animTimeSec = animTimeSec
            )
            return
        }
        if (preset == WidgetPresetStyle.SPLIT_GLASS_5X2) {
            SplitHudWidgetRenderer.drawHud(
                canvas = canvas,
                width = width,
                height = height,
                state = state,
                fonts = fonts,
                animTimeSec = animTimeSec
            )
            return
        }
        if (preset == WidgetPresetStyle.S_CURVE_GLASS_5X2) {
            SCurveHudWidgetRenderer.drawHud(
                canvas = canvas,
                width = width,
                height = height,
                state = state,
                fonts = fonts,
                animTimeSec = animTimeSec
            )
            return
        }
        if (preset == WidgetPresetStyle.RING_GRID_GLASS_5X2) {
            RingGridHudWidgetRenderer.drawHud(
                canvas = canvas,
                width = width,
                height = height,
                state = state,
                fonts = fonts,
                animTimeSec = animTimeSec
            )
            return
        }
        if (preset == WidgetPresetStyle.BEVEL_GLASS_5X2) {
            BevelHudWidgetRenderer.drawHud(
                canvas = canvas,
                width = width,
                height = height,
                state = state,
                fonts = fonts,
                animTimeSec = animTimeSec
            )
            return
        }
        if (preset == WidgetPresetStyle.CIRCUIT_ARCH_GLASS_5X2) {
            CircuitArchHudWidgetRenderer.drawHud(
                canvas = canvas,
                width = width,
                height = height,
                state = state,
                fonts = fonts,
                animTimeSec = animTimeSec
            )
            return
        }
        if (preset == WidgetPresetStyle.TRIPLE_ORB_GLASS_5X2) {
            OrbGlassHudWidgetRenderer.drawHud(
                canvas = canvas,
                width = width,
                height = height,
                state = state,
                fonts = fonts,
                animTimeSec = animTimeSec
            )
            return
        }
        if (preset == WidgetPresetStyle.BENTO_GLASS_5X2) {
            BentoHudWidgetRenderer.drawHud(
                canvas = canvas,
                width = width,
                height = height,
                state = state,
                fonts = fonts,
                animTimeSec = animTimeSec
            )
            return
        }
        if (preset == WidgetPresetStyle.PANEL_PILL_GLASS_5X2) {
            PanelPillHudWidgetRenderer.drawHud(
                canvas = canvas,
                width = width,
                height = height,
                state = state,
                fonts = fonts,
                animTimeSec = animTimeSec
            )
            return
        }

        val prevFilter = canvas.drawFilter
        canvas.drawFilter = crispDrawFilter
        val aspect = if (height > 0f) (width / height).coerceIn(1.35f, 3.0f) else 2.05f
        val logicalW = (LOGICAL_H * aspect).coerceIn(1080f, 2200f)
        val scale = min(width / logicalW, height / LOGICAL_H)
        val offsetX = (width - logicalW * scale) * 0.5f
        val offsetY = (height - LOGICAL_H * scale) * 0.5f

        canvas.save()
        canvas.translate(offsetX, offsetY)
        canvas.scale(scale, scale)

        val margin = 8f
        val bounds = RectF(margin, margin, logicalW - margin, LOGICAL_H - margin)
        val cornerR = com.example.model.WidgetCornerRadius.toLogicalRadius(
            cornerRadiusDp = state.customization.widgetCornerRadiusDp,
            logicalHeight = LOGICAL_H,
            maxRadius = minOf(bounds.width(), bounds.height()) * 0.48f
        )
        val outerGlassSuppressed = HonorGlassMode.isOuterGlassSuppressed()
        val isSquare = cornerR <= 0.5f
        val outerPath = if (!outerGlassSuppressed || !isSquare) {
            Path().apply {
                addRoundRect(bounds, cornerR, cornerR, Path.Direction.CW)
            }
        } else {
            null
        }

        if (!outerGlassSuppressed && outerPath != null) {
            val customBg = state.customization.backgroundTintArgb
            val isCustomTint = customBg != 0xFF0A1220.toInt()
            val topTint = if (isCustomTint) customBg else Color.rgb(255, 255, 255)
            val botTint = if (isCustomTint) HudTelemetryMetrics.lerpRgb(customBg, Color.BLACK, 0.28f) else Color.rgb(242, 246, 252)

            LiquidGlassEffects.drawLiquidGlassChamber(
                canvas = canvas,
                path = outerPath,
                bounds = bounds,
                baseTopColor = topTint,
                baseBottomColor = botTint,
                accentColor = state.customization.accentColorArgb,
                opacity = state.panelOpacity,
                animTimeSec = animTimeSec,
                cornerBevelWidth = 1.4f,
                isOuterShell = true
            )
        }

        val includeWeatherEffects = state.customization.enableWidgetWeatherAnimation
        canvas.save()
        if (isSquare || outerPath == null) {
            canvas.clipRect(bounds)
        } else {
            canvas.clipPath(outerPath)
        }
        WeatherAnimationEngine.drawAtmosphereBackdrop(
            canvas = canvas,
            bounds = bounds,
            effect = state.weatherEffect,
            isDay = state.isDay,
            animTimeSec = animTimeSec,
            drawStaticPart = true,
            drawAnimatedPart = false
        )

        when (preset) {
            WidgetPresetStyle.HTC_FLIP -> drawHtcFlipContent(
                canvas = canvas,
                bounds = bounds,
                state = state,
                fonts = fonts,
                animTimeSec = animTimeSec,
                includeWeatherEffects = includeWeatherEffects
            )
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
            WidgetPresetStyle.PANEL_PILL_GLASS_5X2 -> Unit
        }
        canvas.restore()

        canvas.restore()
        canvas.drawFilter = prevFilter
    }

    private fun drawHtcFlipContent(
        canvas: Canvas,
        bounds: RectF,
        state: HudTelemetryState,
        fonts: HudFonts,
        animTimeSec: Float,
        includeWeatherEffects: Boolean
    ) {
        val pad = 34f * state.customization.spacingScale.coerceIn(0.85f, 1.15f)
        val inner = RectF(bounds.left + pad, bounds.top + pad, bounds.right - pad, bounds.bottom - pad)
        val fontScale = state.customization.fontScale.coerceIn(0.85f, 1.16f)

        val tileH = inner.height() * 0.58f
        val tileW = (inner.width() * 0.22f).coerceIn(210f, 340f)
        val colonGap = 36f
        val x1 = inner.left
        val x2 = x1 + tileW + colonGap
        val topY = inner.top

        drawSingleFlipCard(canvas, RectF(x1, topY, x1 + tileW, topY + tileH), state.hourText.padStart(2, '0').take(2), fonts, state, animTimeSec)
        LiquidGlassEffects.drawLiquidGlassColonDot(canvas, x1 + tileW + colonGap * 0.5f, topY + tileH * 0.36f, 11f)
        LiquidGlassEffects.drawLiquidGlassColonDot(canvas, x1 + tileW + colonGap * 0.5f, topY + tileH * 0.64f, 11f)
        drawSingleFlipCard(canvas, RectF(x2, topY, x2 + tileW, topY + tileH), state.minuteText.padStart(2, '0').take(2), fonts, state, animTimeSec)

        // Weather hero on right (atmosphere & particles clipped strictly to weatherZone under icon & text)
        if (state.customization.showWeatherSection) {
            val rightZoneLeft = x2 + tileW + 24f
            if (includeWeatherEffects) {
                val weatherZone = RectF(rightZoneLeft, inner.top, inner.right, inner.bottom)
                val weatherClip = Path().apply {
                    addRoundRect(weatherZone, 24f, 24f, Path.Direction.CW)
                }
                canvas.save()
                canvas.clipPath(weatherClip)
                WeatherAnimationEngine.drawAtmosphereBackdrop(
                    canvas = canvas,
                    bounds = weatherZone,
                    effect = state.weatherEffect,
                    isDay = state.isDay,
                    animTimeSec = animTimeSec,
                    drawStaticPart = false,
                    drawAnimatedPart = true
                )
                WeatherAnimationEngine.drawWeatherParticlesOverlay(
                    canvas = canvas,
                    bounds = weatherZone,
                    effect = state.weatherEffect,
                    animTimeSec = animTimeSec
                )
                canvas.restore()
            }
            WeatherAnimationEngine.drawWeatherScene(
                canvas = canvas,
                cx = rightZoneLeft + (inner.right - rightZoneLeft) * 0.34f,
                cy = topY + tileH * 0.50f,
                effect = state.weatherEffect,
                isDay = state.isDay,
                animTimeSec = animTimeSec,
                scaleMultiplier = 1.62f,
                drawEffects = includeWeatherEffects,
                wmoCode = state.weatherCode
            )

            val tempText = state.currentTempC?.let { "${formatTemp(it, state.useFahrenheit)}°" } ?: "--°"
            val tempPaint = Paint(CRISP_TEXT_FLAGS).apply {
                color = Color.WHITE
                textSize = 136f * fontScale
                typeface = fonts.vietnam
                textAlign = Paint.Align.RIGHT
                setShadowLayer(5f, 0f, 2f, Color.argb(100, 0, 0, 0))
            }
            canvas.drawText(tempText, inner.right, topY + tileH * 0.62f, tempPaint)

            val hi = state.highTempC?.let { "${formatTemp(it, state.useFahrenheit)}°" } ?: "--"
            val lo = state.lowTempC?.let { "${formatTemp(it, state.useFahrenheit)}°" } ?: "--"
            LiquidGlassEffects.drawWeatherSecondaryMetricsRow(
                canvas = canvas,
                centerX = inner.right,
                centerY = inner.bottom - 78f,
                maxWidth = (inner.right - rightZoneLeft).coerceAtLeast(260f),
                baseTextSize = (31f * fontScale).coerceIn(22f, 36f),
                state = state,
                typeface = fonts.vietnam,
                alignRight = true,
                rightX = inner.right
            )

            val hiLoPaint = Paint(CRISP_TEXT_FLAGS).apply {
                color = Color.parseColor("#E0F2FE")
                textSize = 36f * fontScale
                typeface = fonts.chakra
                textAlign = Paint.Align.RIGHT
                setShadowLayer(3f, 0f, 1f, Color.argb(95, 0, 0, 0))
            }
            canvas.drawText("${state.weatherConditionLabel}  •  C $hi / T $lo", inner.right, inner.bottom - 18f, hiLoPaint)
        }

        // Bottom left date & lunar + location
        val datePaint = Paint(CRISP_TEXT_FLAGS).apply {
            color = Color.WHITE
            textSize = 42f * fontScale
            typeface = fonts.vietnam
            setShadowLayer(4f, 0f, 1.5f, Color.argb(100, 0, 0, 0))
        }
        val dateLineY = topY + tileH + 74f
        canvas.drawText(state.gregorianDateText, inner.left, dateLineY, datePaint)

        val subPaint = Paint(CRISP_TEXT_FLAGS).apply {
            color = Color.parseColor("#E4E4E7")
            textSize = 34f * fontScale
            typeface = fonts.vietnam
            setShadowLayer(3f, 0f, 1f, Color.argb(90, 0, 0, 0))
        }
        val subLine = buildString {
            append("📍 ").append(state.locationName)
            if (state.customization.showLunarDate) {
                append("  •  ").append(state.lunarDateText)
            }
        }
        canvas.drawText(subLine, inner.left, dateLineY + 54f, subPaint)
    }

    private fun drawSingleFlipCard(
        canvas: Canvas,
        rect: RectF,
        text: String,
        fonts: HudFonts,
        state: HudTelemetryState,
        animTimeSec: Float
    ) {
        val radius = 26f
        val path = Path().apply { addRoundRect(rect, radius, radius, Path.Direction.CW) }
        LiquidGlassEffects.drawGlassTileSurface(
            canvas = canvas,
            rect = rect,
            cornerRadius = radius,
            animTimeSec = animTimeSec
        )
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = rect.height() * 0.62f
            typeface = fonts.vietnam
            textAlign = Paint.Align.CENTER
            letterSpacing = -0.02f
        }
        val fm = textPaint.fontMetrics
        val baseline = rect.centerY() - (fm.ascent + fm.descent) * 0.5f
        val digitPath = Path()
        textPaint.getTextPath(text, 0, text.length, rect.centerX(), baseline, digitPath)
        LiquidGlassEffects.drawLiquidGlassDigit(
            canvas = canvas,
            digitPath = digitPath,
            tileRect = rect,
            panelOpacity = state.panelOpacity,
            animTimeSec = animTimeSec
        )
        val seam = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(95, 0, 0, 0)
            strokeWidth = 2.2f
        }
        canvas.drawLine(rect.left + 4f, rect.centerY(), rect.right - 4f, rect.centerY(), seam)
    }

    private fun formatTemp(tempC: Int, useFahrenheit: Boolean): Int {
        return if (useFahrenheit) ((tempC * 9f / 5f) + 32f).roundToInt() else tempC
    }
}
