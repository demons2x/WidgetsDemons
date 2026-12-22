package com.example.widget

import com.example.graphics.MemoryManagementEngine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PaintFlagsDrawFilter
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import com.example.model.ClockStyle
import com.example.model.HudTelemetryMetrics
import com.example.model.HudTelemetryState
import com.example.weather.HtcWeatherAssets
import com.example.weather.WeatherAnimationEngine
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Renders the 8th widget style ([com.example.model.WidgetPresetStyle.BEVEL_GLASS_5X2]):
 * Top-notched chamfered Liquid Glass outer container with:
 * - Diagonal-split Left Clock Chamber (frosted clock capsule or 3D flip clock, Gregorian & Lunar dates, Location pill)
 * - Diagonal-slanted Right Weather Card (halftone corner matrix, animated weather scene, big temp, side-by-side ↑↓ pills,
 *   condition • location, and mandatory secondary weather metrics row)
 * - Bottom row of 4 slanted parallelogram Liquid Glass telemetry cards (Pin, Nhiệt độ, RAM, Bộ nhớ)
 *   with glowing neon rings and single-line tab-colored telemetry pills.
 */
object BevelHudWidgetRenderer {

    private const val DEFAULT_LOGICAL_W = 1920f
    private const val BASE_H = 780f
    private const val SLANT_RATIO = 0.235f

    private data class BevelLayout(
        val logicalW: Float,
        val outerBounds: RectF,
        val leftChamberRect: RectF,
        val weatherRect: RectF,
        val splitTopX: Float,
        val splitBotX: Float,
        val slantDxPerPxY: Float,
        val hasWeather: Boolean,
        val hasBottomTabs: Boolean,
        val botTop: Float,
        val botBot: Float,
        val sceneCx: Float,
        val sceneCy: Float,
        val sceneScale: Float
    )

    // Zero BlurMaskFilter: soft glows rendered via StaticGlassRenderer layered passes

    private val crispDrawFilter = PaintFlagsDrawFilter(
        0,
        Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG
    )
    private const val CRISP_TEXT_FLAGS =
        Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG or Paint.LINEAR_TEXT_FLAG

    private val pFill = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val pStroke = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pText = Paint(CRISP_TEXT_FLAGS)
    private val pGlow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tmpRect = RectF()
    private val tmpRect2 = RectF()
    private val tmpPath = Path()
    private val outerShellPath = Path()
    private val leftChamberPath = Path()
    private val weatherCardPath = Path()
    private val cardPath = Path()
    private val tilePath = Path()
    private val flipTopRect = RectF()
    private val flipBotRect = RectF()
    private val flipDigitPath = Path()
    private val pFlipTop = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pFlipBot = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pFlipText = Paint(Paint.ANTI_ALIAS_FLAG)

    private fun computeLogicalWidth(width: Float, height: Float): Float {
        if (height <= 0f) return DEFAULT_LOGICAL_W
        return (BASE_H * (width / height)).coerceIn(1360f, 2400f)
    }

    private fun computeLayout(logicalW: Float, state: HudTelemetryState): BevelLayout {
        val spacing = state.customization.spacingScale.coerceIn(0.85f, 1.15f)
        val outerPad = (16f * spacing).coerceIn(12f, 22f)
        val leftX = outerPad
        val rightX = logicalW - outerPad
        val innerW = (rightX - leftX).coerceAtLeast(1200f)

        val topY = outerPad
        val botY = BASE_H - outerPad
        val outerBounds = RectF(leftX, topY, rightX, botY)

        val cfg = state.customization
        val hasWeather = cfg.showWeatherSection
        val hasBottomTabs = cfg.showBatteryTab || cfg.showTempTab || cfg.showRamTab || cfg.showStorageTab

        val topContentTop = topY + 38f
        val topContentBot = if (hasBottomTabs) 504f else (botY - 26f)

        val botTop = 540f
        val botBot = botY - 24f

        val slantDxPerPxY = SLANT_RATIO
        val channelGapHalf = 14f

        val splitTopX = if (hasWeather) leftX + innerW * 0.515f else rightX - 24f
        val topSpanH = (topContentBot - topContentTop).coerceAtLeast(240f)
        val splitBotX = if (hasWeather) (splitTopX - topSpanH * slantDxPerPxY).coerceAtLeast(leftX + 520f) else rightX - 24f

        val leftChamberRect = RectF(
            leftX + 20f,
            topContentTop,
            if (hasWeather) splitTopX - channelGapHalf else rightX - 20f,
            topContentBot
        )

        val weatherTop = topY + 56f
        val weatherRect = if (hasWeather) {
            RectF(
                splitBotX + channelGapHalf,
                weatherTop,
                rightX - 24f,
                topContentBot
            )
        } else {
            RectF()
        }

        val wLeftMid = splitTopX - (topContentBot - weatherTop) * 0.5f * slantDxPerPxY + channelGapHalf
        val wUsableW = (weatherRect.right - wLeftMid).coerceAtLeast(360f)
        val sceneCx = wLeftMid + wUsableW * 0.275f
        val sceneCy = (weatherTop + topContentBot) * 0.495f
        val sceneScale = ((weatherRect.height() / 425f) * 1.48f).coerceIn(1.06f, 1.62f)

        return BevelLayout(
            logicalW = logicalW,
            outerBounds = outerBounds,
            leftChamberRect = leftChamberRect,
            weatherRect = weatherRect,
            splitTopX = splitTopX,
            splitBotX = splitBotX,
            slantDxPerPxY = slantDxPerPxY,
            hasWeather = hasWeather,
            hasBottomTabs = hasBottomTabs,
            botTop = botTop,
            botBot = botBot,
            sceneCx = sceneCx,
            sceneCy = sceneCy,
            sceneScale = sceneScale
        )
    }

    fun renderBitmap(
        context: Context,
        state: HudTelemetryState,
        widthPx: Int = 716,
        heightPx: Int = 292,
        animTimeSec: Float = ((System.currentTimeMillis() % 60_000L) / 1000f),
        includeWeatherInBase: Boolean = true,
        clockFlipProgress: Float = 1f
    ): Bitmap {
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
            includeAnimationFrames = enableFx && includeWeatherInBase,
            wmoCode = state.weatherCode
        )
        drawHud(
            canvas = canvas,
            width = safeW.toFloat(),
            height = safeH.toFloat(),
            state = state,
            fonts = fonts,
            animTimeSec = if (enableFx) animTimeSec else 0f,
            includeWeatherLayer = includeWeatherInBase,
            clockFlipProgress = clockFlipProgress,
            includeWeatherEffects = enableFx
        )
        return bitmap
    }

    @Synchronized
    fun renderAnimatedWeatherOverlayBitmap(
        context: Context,
        state: HudTelemetryState,
        widthPx: Int,
        heightPx: Int,
        loopProgress: Float
    ): Bitmap {
        val safeW = widthPx.coerceIn(320, 1280)
        val safeH = heightPx.coerceIn(180, 540)
        val bitmap = Bitmap.createBitmap(safeW, safeH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val prevFilter = canvas.drawFilter
        canvas.drawFilter = crispDrawFilter
        HtcWeatherAssets.ensureLoaded(context)
        HtcWeatherAssets.preloadForEffect(
            context = context,
            effect = state.weatherEffect,
            isDay = state.isDay,
            wmoCode = state.weatherCode
        )

        val w = safeW.toFloat()
        val h = safeH.toFloat()
        val logicalW = computeLogicalWidth(w, h)
        val layout = computeLayout(logicalW, state)
        val scale = min(w / logicalW, h / BASE_H)
        val offsetX = (w - logicalW * scale) * 0.5f
        val offsetY = (h - BASE_H * scale) * 0.5f

        if (layout.hasWeather) {
            buildWeatherCardPath(layout, weatherCardPath)
            canvas.save()
            canvas.translate(offsetX, offsetY)
            canvas.scale(scale, scale)
            canvas.clipPath(weatherCardPath)
            WeatherAnimationEngine.drawWidgetAnimatedWeatherLayer(
                canvas = canvas,
                bounds = layout.weatherRect,
                sceneCx = layout.sceneCx,
                sceneCy = layout.sceneCy,
                effect = state.weatherEffect,
                isDay = state.isDay,
                loopProgress = loopProgress,
                scaleMultiplier = layout.sceneScale,
                context = context,
                wmoCode = state.weatherCode
            )
            canvas.restore()
        }
        canvas.drawFilter = prevFilter
        return bitmap
    }

    fun computeSceneBucket(
        context: Context,
        state: HudTelemetryState,
        widthPx: Int = 550,
        heightPx: Int = 240
    ): Int {
        val logicalW = computeLogicalWidth(widthPx.toFloat(), heightPx.toFloat())
        val layout = computeLayout(logicalW, state)
        return (layout.sceneCx / 4f).roundToInt() * 4 +
            (if (layout.hasWeather) 1 else 0) +
            (if (layout.hasBottomTabs) 2 else 0)
    }

    @Synchronized
    fun drawHud(
        canvas: Canvas,
        width: Float,
        height: Float,
        state: HudTelemetryState,
        fonts: HudFonts,
        animTimeSec: Float = 0f,
        includeWeatherLayer: Boolean = true,
        clockFlipProgress: Float = 1f,
        includeWeatherEffects: Boolean = state.customization.enableWidgetWeatherAnimation
    ) {
        val prevFilter = canvas.drawFilter
        canvas.drawFilter = crispDrawFilter
        val logicalW = computeLogicalWidth(width, height)
        val layout = computeLayout(logicalW, state)
        val scale = min(width / logicalW, height / BASE_H)
        val offsetX = (width - logicalW * scale) * 0.5f
        val offsetY = (height - BASE_H * scale) * 0.5f

        canvas.save()
        canvas.translate(offsetX, offsetY)
        canvas.scale(scale, scale)

        val customBg = state.customization.backgroundTintArgb
        val isCustomBg = customBg != 0xFF0A1220.toInt()
        val topShell = if (isCustomBg) customBg else Color.rgb(255, 255, 255)
        val botShell = if (isCustomBg) HudTelemetryMetrics.lerpRgb(customBg, Color.BLACK, 0.28f) else Color.rgb(242, 246, 252)

        // 1. Top-notched chamfered Liquid Glass outer shell + atmosphere wash
        val outerCorner = com.example.model.WidgetCornerRadius.toLogicalRadius(
            cornerRadiusDp = state.customization.widgetCornerRadiusDp,
            logicalHeight = BASE_H
        )
        buildOuterNotchedShellPath(layout.outerBounds, outerShellPath, outerCorner)
        LiquidGlassEffects.drawLiquidGlassChamber(
            canvas = canvas,
            path = outerShellPath,
            bounds = layout.outerBounds,
            baseTopColor = topShell,
            baseBottomColor = botShell,
            accentColor = state.customization.accentColorArgb,
            opacity = state.panelOpacity,
            animTimeSec = animTimeSec,
            cornerBevelWidth = 1.8f,
            isOuterShell = true
        )
        canvas.save()
        canvas.clipPath(outerShellPath)
        WeatherAnimationEngine.drawAtmosphereBackdrop(
            canvas = canvas,
            bounds = layout.outerBounds,
            effect = state.weatherEffect,
            isDay = state.isDay,
            animTimeSec = animTimeSec,
            drawStaticPart = true,
            drawAnimatedPart = false
        )
        drawOuterNotchHighlights(canvas, layout, state)

        // 2. Left diagonal-cut Clock Chamber
        drawLeftClockChamber(canvas, layout, state, fonts, animTimeSec, clockFlipProgress)

        // 3. Right diagonal-slanted Weather Card (overlays clipped strictly inside card under content)
        if (layout.hasWeather) {
            drawRightWeatherCard(canvas, layout, state, fonts, animTimeSec, includeWeatherLayer, includeWeatherEffects)
            // Signature subtle neon cyan -> purple underline catchlight under Weather Card
            drawHorizonGlowBar(canvas, layout, state)
        }

        // 4. Bottom Row: 4 Slanted Parallelogram Telemetry Cards
        if (layout.hasBottomTabs) {
            drawBottomParallelogramTabs(canvas, layout, state, fonts, animTimeSec)
        }
        canvas.restore()

        canvas.restore()
        canvas.drawFilter = prevFilter
    }

    private fun buildOuterNotchedShellPath(b: RectF, out: Path, cornerRadius: Float) {
        val notchLeft = b.left + b.width() * 0.315f
        val notchRight = b.left + b.width() * 0.625f
        val maxSafeR = minOf(
            b.height() * 0.48f,
            (notchLeft - b.left - 12f).coerceAtLeast(12f),
            (b.right - notchRight - 12f).coerceAtLeast(12f)
        )
        val r = cornerRadius.coerceIn(0f, maxSafeR)
        val notchDepth = 22f
        val slopeW = 28f
        val dipY = b.top + notchDepth

        out.reset()
        out.moveTo(b.left + r, b.top)
        out.lineTo(notchLeft - 8f, b.top)
        out.quadTo(notchLeft + 4f, b.top, notchLeft + slopeW * 0.5f, b.top + notchDepth * 0.5f)
        out.quadTo(notchLeft + slopeW - 4f, dipY, notchLeft + slopeW + 8f, dipY)
        out.lineTo(notchRight - slopeW - 8f, dipY)
        out.quadTo(notchRight - slopeW + 4f, dipY, notchRight - slopeW * 0.5f, b.top + notchDepth * 0.5f)
        out.quadTo(notchRight - 4f, b.top, notchRight + 8f, b.top)
        out.lineTo(b.right - r, b.top)
        out.quadTo(b.right, b.top, b.right, b.top + r)
        out.lineTo(b.right, b.bottom - r)
        out.quadTo(b.right, b.bottom, b.right - r, b.bottom)
        out.lineTo(b.left + r, b.bottom)
        out.quadTo(b.left, b.bottom, b.left, b.bottom - r)
        out.lineTo(b.left, b.top + r)
        out.quadTo(b.left, b.top, b.left + r, b.top)
        out.close()
    }

    private fun drawOuterNotchHighlights(canvas: Canvas, layout: BevelLayout, state: HudTelemetryState) {
        val b = layout.outerBounds
        val glass = 0.85f
        val dipY = b.top + 22f
        val notchMidX = b.left + b.width() * 0.47f

        // Top-center notch cyan specular glow
        drawSpecularStreak(canvas, notchMidX, dipY, 210f, state.customization.accentColorArgb, glass)

        // Subtle stepped cyan hairline bevel along top-right shoulder into right weather border
        if (layout.hasWeather) {
            val shoulderL = b.left + b.width() * 0.605f
            val rimTopY = b.top + 18f
            val rimRightX = b.right - 16f
            tmpPath.reset()
            tmpPath.moveTo(shoulderL - 44f, layout.weatherRect.top - 10f)
            tmpPath.lineTo(shoulderL - 8f, rimTopY + 4f)
            tmpPath.quadTo(shoulderL, rimTopY, shoulderL + 12f, rimTopY)
            tmpPath.lineTo(rimRightX - 30f, rimTopY)
            tmpPath.quadTo(rimRightX, rimTopY, rimRightX, rimTopY + 30f)
            tmpPath.lineTo(rimRightX, rimTopY + 120f)

            pStroke.reset()
            pStroke.isAntiAlias = true
            pStroke.style = Paint.Style.STROKE
            pStroke.strokeWidth = 1.6f
            pStroke.shader = MemoryManagementEngine.getOrCreateLinearGradient(
                shoulderL - 40f, rimTopY, rimRightX, rimTopY + 110f,
                intArrayOf(
                    Color.TRANSPARENT,
                    HudTelemetryMetrics.withAlpha(state.customization.accentColorArgb, (185 * glass).roundToInt()),
                    Color.argb((125 * glass).roundToInt(), 170, 232, 255),
                    Color.TRANSPARENT
                ),
                floatArrayOf(0f, 0.30f, 0.68f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawPath(tmpPath, pStroke)
            pStroke.shader = null
        }
    }

    private fun buildLeftChamberPath(layout: BevelLayout, out: Path) {
        val r = layout.leftChamberRect
        val corner = 30f
        out.reset()
        if (layout.hasWeather) {
            val gapHalf = 14f
            val topRightX = layout.splitTopX - gapHalf
            val botRightX = layout.splitBotX - gapHalf
            val dx = topRightX - botRightX
            val dy = r.height()
            val len = hypot(dx, dy).coerceAtLeast(1f)
            val ux = dx / len
            val uy = dy / len
            val d = 26f

            out.moveTo(r.left + corner, r.top)
            out.lineTo(topRightX - d, r.top)
            out.quadTo(topRightX, r.top, topRightX - ux * d, r.top + uy * d)
            out.lineTo(botRightX + ux * d, r.bottom - uy * d)
            out.quadTo(botRightX, r.bottom, botRightX - d, r.bottom)
            out.lineTo(r.left + corner, r.bottom)
            out.quadTo(r.left, r.bottom, r.left, r.bottom - corner)
            out.lineTo(r.left, r.top + corner)
            out.quadTo(r.left, r.top, r.left + corner, r.top)
            out.close()
        } else {
            out.addRoundRect(r, corner, corner, Path.Direction.CW)
        }
    }

    private fun buildWeatherCardPath(layout: BevelLayout, out: Path) {
        val w = layout.weatherRect
        val rightR = 32f
        val d = 26f
        val gapHalf = 14f

        val botLeftX = layout.splitBotX + gapHalf
        val topLeftX = layout.splitTopX + gapHalf - (w.top - layout.leftChamberRect.top) * layout.slantDxPerPxY
        val dx = topLeftX - botLeftX
        val dy = w.height()
        val len = hypot(dx, dy).coerceAtLeast(1f)
        val ux = dx / len
        val uy = dy / len

        out.reset()
        out.moveTo(topLeftX + d, w.top)
        out.lineTo(w.right - rightR, w.top)
        out.quadTo(w.right, w.top, w.right, w.top + rightR)
        out.lineTo(w.right, w.bottom - rightR)
        out.quadTo(w.right, w.bottom, w.right - rightR, w.bottom)
        out.lineTo(botLeftX + d, w.bottom)
        out.quadTo(botLeftX, w.bottom, botLeftX + ux * d, w.bottom - uy * d)
        out.lineTo(topLeftX - ux * d, w.top + uy * d)
        out.quadTo(topLeftX, w.top, topLeftX + d, w.top)
        out.close()
    }

    private fun drawLeftClockChamber(
        canvas: Canvas,
        layout: BevelLayout,
        state: HudTelemetryState,
        fonts: HudFonts,
        animTimeSec: Float,
        clockFlipProgress: Float
    ) {
        buildLeftChamberPath(layout, leftChamberPath)
        val r = layout.leftChamberRect
        val glass = 0.85f
        val panelAlpha = (52 + state.panelOpacity * 78f).roundToInt().coerceIn(42, 132)

        pFill.reset()
        pFill.isAntiAlias = true
        pFill.style = Paint.Style.FILL
        pFill.shader = MemoryManagementEngine.getOrCreateLinearGradient(
            r.left, r.top, r.right, r.bottom,
            intArrayOf(
                Color.argb(panelAlpha, 54, 68, 88),
                Color.argb((panelAlpha * 0.86f).roundToInt(), 28, 39, 55)
            ),
            null,
            Shader.TileMode.CLAMP
        )
        canvas.drawPath(leftChamberPath, pFill)
        pFill.shader = null

        // Crisp beveled rim with bright cyan catchlight along the diagonal right slash
        pStroke.reset()
        pStroke.isAntiAlias = true
        pStroke.style = Paint.Style.STROKE
        pStroke.strokeWidth = 2.0f
        pStroke.shader = MemoryManagementEngine.getOrCreateLinearGradient(
            r.left, r.top, r.right, r.bottom,
            intArrayOf(
                Color.argb((175 * glass).roundToInt(), 255, 255, 255),
                Color.argb((115 * glass).roundToInt(), 185, 224, 248),
                Color.argb((220 * glass).roundToInt(), 110, 232, 255)
            ),
            floatArrayOf(0f, 0.48f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawPath(leftChamberPath, pStroke)
        pStroke.shader = null

        if (layout.hasWeather) {
            val midSlantX = (layout.splitTopX + layout.splitBotX) * 0.5f - 14f
            val midSlantY = (r.top + r.bottom) * 0.5f
            com.example.graphics.StaticGlassRenderer.drawSoftGlowLine(
                canvas = canvas,
                startX = layout.splitTopX - 24f,
                startY = r.top + 36f,
                endX = layout.splitBotX - 4f,
                endY = r.bottom - 36f,
                baseStrokeWidth = 3.5f,
                color = HudTelemetryMetrics.withAlpha(state.customization.accentColorArgb, (115 * glass).roundToInt()),
                paint = pGlow,
                blurRadiusPx = 7f
            )
            drawSpecularStreak(canvas, midSlantX, midSlantY, 44f, Color.rgb(185, 246, 255), glass)
        }

        val contentLeft = r.left + 32f
        val safeRightAtClock = if (layout.hasWeather) {
            (layout.splitBotX - 46f).coerceAtLeast(contentLeft + 460f)
        } else {
            r.right - 36f
        }
        val availClockW = (safeRightAtClock - contentLeft).coerceAtLeast(360f)
        val fontScale = state.customization.fontScale.coerceIn(0.85f, 1.15f)

        val hourPair = state.hourText.padStart(2, '0').take(2)
        val minPair = state.minuteText.padStart(2, '0').take(2)
        val clockBoxTop = r.top + 22f
        val clockBoxH = 202f
        val clockBottomY: Float

        if (state.customization.clockStyle == ClockStyle.HTC_FLIP ||
            state.customization.clockStyle == ClockStyle.FLIP_ANIMATED
        ) {
            val tileH = 184f
            val tileW = min(240f, (availClockW - 40f) * 0.46f)
            val colonGap = 32f
            val oldH = state.prevHourText.ifBlank { hourPair }.padStart(2, '0').take(2)
            val oldM = state.prevMinuteText.ifBlank { minPair }.padStart(2, '0').take(2)
            val effProg = if (state.customization.clockStyle == ClockStyle.HTC_FLIP) 1f else clockFlipProgress
            drawFlipTile(canvas, contentLeft, clockBoxTop, tileW, tileH, oldH, hourPair, effProg, fonts, state, animTimeSec)
            LiquidGlassEffects.drawLiquidGlassColonDot(canvas, contentLeft + tileW + colonGap * 0.5f, clockBoxTop + tileH * 0.36f, 8.5f)
            LiquidGlassEffects.drawLiquidGlassColonDot(canvas, contentLeft + tileW + colonGap * 0.5f, clockBoxTop + tileH * 0.64f, 8.5f)
            drawFlipTile(canvas, contentLeft + tileW + colonGap, clockBoxTop, tileW, tileH, oldM, minPair, effProg, fonts, state, animTimeSec)
            if (state.customization.showSeconds) {
                pText.reset()
                pText.flags = CRISP_TEXT_FLAGS
                pText.color = Color.parseColor("#D8F3FF")
                pText.textSize = 26f
                pText.typeface = fonts.orbitron
                pText.textAlign = Paint.Align.LEFT
                canvas.drawText(
                    ":${state.second.toString().padStart(2, '0')}",
                    contentLeft + tileW * 2f + colonGap + 12f,
                    clockBoxTop + tileH - 12f,
                    pText
                )
            }
            clockBottomY = clockBoxTop + tileH + 14f
        } else {
            // Signature frosted glass rounded clock capsule framing "10:33"
            val clockBoxRect = RectF(contentLeft, clockBoxTop, contentLeft + availClockW, clockBoxTop + clockBoxH)
            val boxR = 28f
            pFill.reset()
            pFill.isAntiAlias = true
            pFill.style = Paint.Style.FILL
            pFill.shader = MemoryManagementEngine.getOrCreateLinearGradient(
                clockBoxRect.left, clockBoxRect.top, clockBoxRect.right, clockBoxRect.bottom,
                intArrayOf(
                    Color.argb((68 * glass).roundToInt(), 110, 130, 155),
                    Color.argb((44 * glass).roundToInt(), 64, 80, 102)
                ),
                null,
                Shader.TileMode.CLAMP
            )
            canvas.drawRoundRect(clockBoxRect, boxR, boxR, pFill)
            pFill.shader = null

            LiquidGlassEffects.drawGlassTileSurface(
                canvas = canvas,
                rect = clockBoxRect,
                cornerRadius = boxR,
                animTimeSec = animTimeSec
            )

            val timeStr = if (state.customization.showSeconds) {
                "$hourPair:$minPair:${state.second.toString().padStart(2, '0')}"
            } else {
                "$hourPair:$minPair"
            }
            pText.reset()
            pText.flags = CRISP_TEXT_FLAGS
            pText.textSize = (if (state.customization.showSeconds) 128f else 174f) * fontScale
            pText.typeface = fonts.orbitron
            pText.textAlign = Paint.Align.CENTER
            pText.letterSpacing = 0.02f
            val maxTxtW = clockBoxRect.width() - 48f
            val measuredW = pText.measureText(timeStr)
            if (measuredW > maxTxtW && measuredW > 0f) {
                pText.textSize *= (maxTxtW / measuredW)
            }
            val fmClock = pText.fontMetrics
            val clockBaseline = clockBoxRect.centerY() - (fmClock.ascent + fmClock.descent) * 0.5f
            pText.shader = MemoryManagementEngine.getOrCreateLinearGradient(
                clockBoxRect.left, clockBaseline - pText.textSize,
                clockBoxRect.left, clockBaseline,
                intArrayOf(
                    Color.WHITE,
                    Color.rgb(218, 245, 255),
                    Color.rgb(154, 224, 255)
                ),
                floatArrayOf(0f, 0.56f, 1f),
                Shader.TileMode.CLAMP
            )
            pText.setShadowLayer(12f, 0f, 3f, Color.argb(125, 42, 175, 255))
            canvas.drawText(timeStr, clockBoxRect.centerX(), clockBaseline, pText)
            pText.shader = null
            pText.clearShadowLayer()
            clockBottomY = clockBoxRect.bottom + 18f
        }

        // Gregorian date line
        val safeDateW = if (layout.hasWeather) {
            (layout.splitBotX - 38f - contentLeft).coerceAtLeast(320f)
        } else {
            r.right - 36f - contentLeft
        }
        val dateBaseline = (clockBottomY + 34f).coerceAtMost(r.bottom - 122f)
        pText.reset()
        pText.flags = CRISP_TEXT_FLAGS
        pText.color = Color.WHITE
        pText.textSize = (38f * fontScale).coerceIn(28f, 44f)
        pText.typeface = fonts.vietnam
        pText.textAlign = Paint.Align.LEFT
        val dW = pText.measureText(state.gregorianDateText)
        if (dW > safeDateW && dW > 0f) {
            pText.textSize *= (safeDateW / dW)
        }
        pText.setShadowLayer(4f, 0f, 1.5f, Color.argb(115, 0, 0, 0))
        canvas.drawText(state.gregorianDateText, contentLeft, dateBaseline, pText)

        // Optional Lunar Date line
        var nextY = dateBaseline + 44f
        if (state.customization.showLunarDate) {
            pText.reset()
            pText.flags = CRISP_TEXT_FLAGS
            pText.color = Color.parseColor("#D4E1F0")
            pText.textSize = (28f * fontScale).coerceIn(21f, 33f)
            pText.typeface = fonts.vietnam
            pText.textAlign = Paint.Align.LEFT
            val lunarW = pText.measureText(state.lunarDateText)
            if (lunarW > safeDateW && lunarW > 0f) {
                pText.textSize *= (safeDateW / lunarW)
            }
            pText.setShadowLayer(3f, 0f, 1f, Color.argb(105, 0, 0, 0))
            canvas.drawText(state.lunarDateText, contentLeft, nextY, pText)
            nextY += 28f
        } else {
            nextY -= 12f
        }
        pText.clearShadowLayer()

        // Location capsule pill ("📍 Cần Thơ")
        val pillH = 44f
        val pillTop = nextY.coerceAtMost(r.bottom - pillH - 18f)
        pText.reset()
        pText.flags = CRISP_TEXT_FLAGS
        pText.color = Color.parseColor("#EAF2FA")
        pText.textSize = (24.5f * fontScale).coerceIn(19f, 28f)
        pText.typeface = fonts.vietnam
        pText.textAlign = Paint.Align.LEFT
        val maxCityW = (safeDateW - 64f).coerceAtLeast(120f)
        val rawCityW = pText.measureText(state.locationName)
        if (rawCityW > maxCityW && rawCityW > 0f) {
            pText.textSize *= (maxCityW / rawCityW)
        }
        val cityTextW = pText.measureText(state.locationName)
        val pillW = (cityTextW + 72f).coerceAtMost(safeDateW)
        tmpRect.set(contentLeft, pillTop, contentLeft + pillW, pillTop + pillH)

        pFill.reset()
        pFill.isAntiAlias = true
        pFill.style = Paint.Style.FILL
        pFill.color = Color.argb((74 * glass).roundToInt().coerceIn(48, 98), 255, 255, 255)
        canvas.drawRoundRect(tmpRect, pillH * 0.5f, pillH * 0.5f, pFill)

        pStroke.reset()
        pStroke.isAntiAlias = true
        pStroke.style = Paint.Style.STROKE
        pStroke.strokeWidth = 1.2f
        pStroke.color = Color.argb((120 * glass).roundToInt(), 220, 236, 252)
        canvas.drawRoundRect(tmpRect, pillH * 0.5f, pillH * 0.5f, pStroke)

        drawLocationPinIcon(canvas, tmpRect.left + 26f, tmpRect.centerY(), 10f, Color.parseColor("#E2E8F0"))

        val fmCity = pText.fontMetrics
        val cityBaseline = tmpRect.centerY() - (fmCity.ascent + fmCity.descent) * 0.5f
        canvas.drawText(state.locationName, tmpRect.left + 44f, cityBaseline, pText)
    }

    private fun drawRightWeatherCard(
        canvas: Canvas,
        layout: BevelLayout,
        state: HudTelemetryState,
        fonts: HudFonts,
        animTimeSec: Float,
        includeWeatherScene: Boolean,
        includeWeatherEffects: Boolean
    ) {
        buildWeatherCardPath(layout, weatherCardPath)
        val card = layout.weatherRect
        val glass = 0.85f
        val cardAlpha = (54 + state.panelOpacity * 76f).roundToInt().coerceIn(42, 130)

        pFill.reset()
        pFill.isAntiAlias = true
        pFill.style = Paint.Style.FILL
        pFill.shader = MemoryManagementEngine.getOrCreateLinearGradient(
            card.left, card.top, card.right, card.bottom,
            intArrayOf(
                Color.argb(cardAlpha, 56, 70, 92),
                Color.argb((cardAlpha * 0.88f).roundToInt(), 28, 39, 56)
            ),
            null,
            Shader.TileMode.CLAMP
        )
        canvas.drawPath(weatherCardPath, pFill)
        pFill.shader = null

        // Signature halftone corners + weather overlay strictly under icon and text
        canvas.save()
        canvas.clipPath(weatherCardPath)
        drawWeatherHalftoneCorners(canvas, layout, glass)
        if (includeWeatherEffects && includeWeatherScene) {
            WeatherAnimationEngine.drawAtmosphereBackdrop(
                canvas = canvas,
                bounds = card,
                effect = state.weatherEffect,
                isDay = state.isDay,
                animTimeSec = animTimeSec,
                drawStaticPart = false,
                drawAnimatedPart = true
            )
            WeatherAnimationEngine.drawWeatherParticlesOverlay(
                canvas = canvas,
                bounds = card,
                effect = state.weatherEffect,
                animTimeSec = animTimeSec
            )
        }
        if (includeWeatherScene) {
            WeatherAnimationEngine.drawWeatherScene(
                canvas = canvas,
                cx = layout.sceneCx,
                cy = layout.sceneCy,
                effect = state.weatherEffect,
                isDay = state.isDay,
                animTimeSec = animTimeSec,
                scaleMultiplier = layout.sceneScale,
                drawEffects = includeWeatherEffects,
                wmoCode = state.weatherCode
            )
        }
        canvas.restore()

        pStroke.reset()
        pStroke.isAntiAlias = true
        pStroke.style = Paint.Style.STROKE
        pStroke.strokeWidth = 2.0f
        pStroke.shader = MemoryManagementEngine.getOrCreateLinearGradient(
            card.left, card.top, card.right, card.bottom,
            intArrayOf(
                Color.argb((195 * glass).roundToInt(), 255, 255, 255),
                Color.argb((140 * glass).roundToInt(), 165, 224, 255),
                Color.argb((90 * glass).roundToInt(), 200, 220, 244),
                Color.argb((175 * glass).roundToInt(), 185, 165, 255)
            ),
            floatArrayOf(0f, 0.35f, 0.7f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawPath(weatherCardPath, pStroke)
        pStroke.shader = null

        // Right-side Temperature, Side-by-Side ↑↓ Pills, Condition • City, and Mandatory Secondary Row
        val readLeft = layout.sceneCx + 150f
        val readRight = card.right - 30f
        val readAvailW = (readRight - readLeft).coerceAtLeast(220f)
        val readCenterX = (readLeft + readRight) * 0.5f
        val fontScale = state.customization.fontScale.coerceIn(0.85f, 1.15f)

        val tempText = state.currentTempC?.let { "${formatTemp(it, state.useFahrenheit)}°" } ?: "--°"
        pText.reset()
        pText.flags = CRISP_TEXT_FLAGS
        pText.color = Color.WHITE
        pText.textSize = (144f * fontScale).coerceIn(104f, 162f)
        pText.typeface = fonts.vietnam
        pText.textAlign = Paint.Align.CENTER
        val tW = pText.measureText(tempText)
        if (tW > readAvailW && tW > 0f) {
            pText.textSize *= (readAvailW / tW)
        }
        pText.setShadowLayer(8f, 0f, 3f, Color.argb(120, 0, 0, 0))
        val fmTemp = pText.fontMetrics
        val tempCy = card.top + card.height() * 0.32f
        val tempBaseline = tempCy - (fmTemp.ascent + fmTemp.descent) * 0.5f
        canvas.drawText(tempText, readCenterX, tempBaseline, pText)

        // Side-by-side ↑ High / ↓ Low translucent glass pills
        val hiText = state.highTempC?.let { "↑ ${formatTemp(it, state.useFahrenheit)}°" } ?: "↑ --"
        val loText = state.lowTempC?.let { "↓ ${formatTemp(it, state.useFahrenheit)}°" } ?: "↓ --"
        val pillH = 44f
        val pillGap = 14f
        val pillW = min(132f, (readAvailW - pillGap) * 0.5f)
        val pillsTotalW = pillW * 2f + pillGap
        val pillsStart = readCenterX - pillsTotalW * 0.5f
        val pillTop = card.top + card.height() * 0.525f
        val hiRect = RectF(pillsStart, pillTop, pillsStart + pillW, pillTop + pillH)
        val loRect = RectF(pillsStart + pillW + pillGap, pillTop, pillsStart + pillsTotalW, pillTop + pillH)
        drawTintedHiLoPill(canvas, hiRect, hiText, Color.parseColor("#FF7A70"), Color.parseColor("#FCA5A5"), fonts)
        drawTintedHiLoPill(canvas, loRect, loText, Color.parseColor("#34D399"), Color.parseColor("#6EE7B7"), fonts)

        // Condition • Location line ("Có mây • Cần Thơ")
        val condLine = "${state.weatherConditionLabel} • ${state.locationName}"
        pText.reset()
        pText.flags = CRISP_TEXT_FLAGS
        pText.color = Color.parseColor("#E6EFF8")
        pText.textSize = (28.5f * fontScale).coerceIn(20f, 33f)
        pText.typeface = fonts.vietnam
        pText.textAlign = Paint.Align.CENTER
        val condW = pText.measureText(condLine)
        if (condW > readAvailW && condW > 0f) {
            pText.textSize *= (readAvailW / condW)
        }
        pText.setShadowLayer(3f, 0f, 1f, Color.argb(115, 0, 0, 0))
        canvas.drawText(condLine, readCenterX, card.top + card.height() * 0.765f, pText)
        pText.clearShadowLayer()

        // Mandatory Secondary Weather Metrics Row (Wind • Humidity • UV)
        LiquidGlassEffects.drawWeatherSecondaryMetricsRow(
            canvas = canvas,
            centerX = readCenterX,
            centerY = card.top + card.height() * 0.895f,
            maxWidth = readAvailW,
            baseTextSize = (23f * fontScale).coerceIn(17f, 26f),
            state = state,
            typeface = fonts.vietnam
        )
    }

    private fun drawWeatherHalftoneCorners(canvas: Canvas, layout: BevelLayout, glass: Float) {
        val w = layout.weatherRect
        val step = 18f
        pFill.reset()
        pFill.isAntiAlias = true
        pFill.style = Paint.Style.FILL

        // Bottom-left halftone dot cluster
        for (row in 0 until 11) {
            val cy = w.bottom - 14f - row * step
            val maxCols = 14 - row
            for (col in 0 until maxCols) {
                val cx = w.left + 14f + col * step
                val distRatio = ((row + col).toFloat() / 14f).coerceIn(0f, 1f)
                val alpha = ((1f - distRatio) * 56f * glass).roundToInt().coerceIn(0, 64)
                if (alpha > 4) {
                    pFill.color = Color.argb(alpha, 200, 224, 248)
                    val dotR = (3.4f * (1f - distRatio * 0.45f)).coerceAtLeast(1.4f)
                    canvas.drawCircle(cx, cy, dotR, pFill)
                }
            }
        }

        // Top-right halftone dot cluster
        for (row in 0 until 8) {
            val cy = w.top + 14f + row * step
            val maxCols = 12 - row
            for (col in 0 until maxCols) {
                val cx = w.right - 14f - col * step
                val distRatio = ((row + col).toFloat() / 12f).coerceIn(0f, 1f)
                val alpha = ((1f - distRatio) * 48f * glass).roundToInt().coerceIn(0, 54)
                if (alpha > 4) {
                    pFill.color = Color.argb(alpha, 200, 224, 248)
                    val dotR = (3.1f * (1f - distRatio * 0.45f)).coerceAtLeast(1.3f)
                    canvas.drawCircle(cx, cy, dotR, pFill)
                }
            }
        }
    }

    private fun drawHorizonGlowBar(canvas: Canvas, layout: BevelLayout, state: HudTelemetryState) {
        val w = layout.weatherRect
        val glass = 0.85f
        val y = w.bottom + 14f
        val left = layout.splitBotX + 120f
        val right = w.right - 60f
        if (right <= left + 40f) return

        pGlow.reset()
        pGlow.isAntiAlias = true
        pGlow.style = Paint.Style.STROKE
        pGlow.strokeCap = Paint.Cap.ROUND
        pGlow.shader = com.example.graphics.MemoryManagementEngine.getOrCreateLinearGradient(
            left, y, right, y,
            intArrayOf(
                Color.TRANSPARENT,
                Color.argb((110 * glass).roundToInt(), 110, 225, 255),
                Color.argb((145 * glass).roundToInt(), 196, 130, 255),
                Color.TRANSPARENT
            ),
            floatArrayOf(0f, 0.35f, 0.65f, 1f),
            Shader.TileMode.CLAMP
        )
        pGlow.strokeWidth = 14f
        pGlow.alpha = 90
        canvas.drawLine(left, y, right, y, pGlow)
        pGlow.strokeWidth = 8f
        pGlow.alpha = 190
        canvas.drawLine(left, y, right, y, pGlow)
        pGlow.alpha = 255
        pGlow.shader = null

        pStroke.reset()
        pStroke.isAntiAlias = true
        pStroke.style = Paint.Style.STROKE
        pStroke.strokeWidth = 2.2f
        pStroke.shader = MemoryManagementEngine.getOrCreateLinearGradient(
            left, y, right, y,
            intArrayOf(
                Color.TRANSPARENT,
                Color.argb((210 * glass).roundToInt(), 165, 240, 255),
                Color.argb((225 * glass).roundToInt(), 218, 165, 255),
                Color.TRANSPARENT
            ),
            floatArrayOf(0f, 0.35f, 0.65f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawLine(left, y, right, y, pStroke)
        pStroke.shader = null
    }

    private fun drawBottomParallelogramTabs(
        canvas: Canvas,
        layout: BevelLayout,
        state: HudTelemetryState,
        fonts: HudFonts,
        animTimeSec: Float
    ) {
        val enabledTabs = buildList {
            if (state.customization.showBatteryTab) add(0)
            if (state.customization.showTempTab) add(1)
            if (state.customization.showRamTab) add(2)
            if (state.customization.showStorageTab) add(3)
        }
        if (enabledTabs.isEmpty()) return

        val outer = layout.outerBounds
        val cardTop = layout.botTop
        val cardBot = layout.botBot
        val cardH = (cardBot - cardTop).coerceAtLeast(120f)
        val slantDx = 36f
        val rowLeft = outer.left + 32f
        val rowRight = outer.right - 32f
        val availSpan = (rowRight - rowLeft - slantDx).coerceAtLeast(600f)
        val gap = 22f
        val cardW = ((availSpan - gap * (enabledTabs.size - 1)) / enabledTabs.size.toFloat()).coerceIn(280f, 540f)
        val groupW = cardW * enabledTabs.size + gap * (enabledTabs.size - 1).coerceAtLeast(0)
        val startBotX = rowLeft + (availSpan - groupW) * 0.5f

        enabledTabs.forEachIndexed { idx, tabKind ->
            val xBL = startBotX + idx * (cardW + gap)
            val xBR = xBL + cardW
            val xTL = xBL + slantDx
            val xTR = xBR + slantDx
            when (tabKind) {
                0 -> {
                    val accent = HudTelemetryMetrics.resolveBatteryColorArgb(state.batteryPercent)
                    val hi = HudTelemetryMetrics.resolveBatteryHighlightArgb(state.batteryPercent)
                    drawParallelogramCard(
                        canvas = canvas,
                        xBL = xBL, xBR = xBR, xTL = xTL, xTR = xTR,
                        top = cardTop, bot = cardBot, cardH = cardH, slantDx = slantDx,
                        ratio = (state.batteryPercent / 100f).coerceIn(0f, 1f),
                        accent = accent,
                        highlight = hi,
                        valueText = "${state.batteryPercent}%",
                        showLightning = state.isCharging,
                        titleText = "PIN",
                        specText = if (state.isCharging) "Đang sạc" else null,
                        specColor = hi,
                        state = state,
                        fonts = fonts,
                        animTimeSec = animTimeSec
                    ) { icx, icy -> drawBatteryOutlineIcon(canvas, icx, icy, accent, state.isCharging) }
                }
                1 -> {
                    val tempC = state.batteryTempC
                    val accent = HudTelemetryMetrics.resolveTemperatureColorArgb(tempC)
                    val hi = HudTelemetryMetrics.resolveTemperatureHighlightArgb(tempC)
                    val tempVal = if (state.useFahrenheit) {
                        String.format(Locale.US, "%.1f°F", (tempC * 9f / 5f) + 32f)
                    } else {
                        String.format(Locale.US, "%.1f°C", tempC)
                    }
                    val status = HudTelemetryMetrics.resolveTemperatureStatusLabel(tempC)
                    drawParallelogramCard(
                        canvas = canvas,
                        xBL = xBL, xBR = xBR, xTL = xTL, xTR = xTR,
                        top = cardTop, bot = cardBot, cardH = cardH, slantDx = slantDx,
                        ratio = (tempC / 50f).coerceIn(0.06f, 1f),
                        accent = accent,
                        highlight = hi,
                        valueText = tempVal,
                        showLightning = false,
                        titleText = "NHIỆT ĐỘ",
                        specText = status,
                        specColor = hi,
                        state = state,
                        fonts = fonts,
                        animTimeSec = animTimeSec
                    ) { icx, icy -> drawThermometerOutlineIcon(canvas, icx, icy, accent) }
                }
                2 -> {
                    val purple = Color.parseColor("#B967FF")
                    val purpleHi = Color.parseColor("#E9B8FF")
                    val ramSpec = HudTelemetryMetrics.formatCapacityRatio(state.ramUsedGb, state.ramTotalGb)
                    drawParallelogramCard(
                        canvas = canvas,
                        xBL = xBL, xBR = xBR, xTL = xTL, xTR = xTR,
                        top = cardTop, bot = cardBot, cardH = cardH, slantDx = slantDx,
                        ratio = (state.ramUsedPercent / 100f).coerceIn(0f, 1f),
                        accent = purple,
                        highlight = purpleHi,
                        valueText = "${state.ramUsedPercent}%",
                        showLightning = false,
                        titleText = "RAM",
                        specText = ramSpec,
                        specColor = Color.parseColor("#F4E5FF"),
                        state = state,
                        fonts = fonts,
                        animTimeSec = animTimeSec
                    ) { icx, icy -> drawCpuOutlineIcon(canvas, icx, icy, purple) }
                }
                3 -> {
                    val cyan = Color.parseColor("#24CEFF")
                    val cyanHi = Color.parseColor("#9EF0FF")
                    val storageSpec = HudTelemetryMetrics.formatCapacityRatio(state.storageUsedGb, state.storageTotalGb)
                    drawParallelogramCard(
                        canvas = canvas,
                        xBL = xBL, xBR = xBR, xTL = xTL, xTR = xTR,
                        top = cardTop, bot = cardBot, cardH = cardH, slantDx = slantDx,
                        ratio = (state.storageUsedPercent / 100f).coerceIn(0f, 1f),
                        accent = cyan,
                        highlight = cyanHi,
                        valueText = "${state.storageUsedPercent}%",
                        showLightning = false,
                        titleText = "BỘ NHỚ",
                        specText = storageSpec,
                        specColor = Color.parseColor("#DCF9FF"),
                        state = state,
                        fonts = fonts,
                        animTimeSec = animTimeSec
                    ) { icx, icy -> drawStorageOutlineIcon(canvas, icx, icy, cyan) }
                }
            }
        }
    }

    private inline fun drawParallelogramCard(
        canvas: Canvas,
        xBL: Float,
        xBR: Float,
        xTL: Float,
        xTR: Float,
        top: Float,
        bot: Float,
        cardH: Float,
        slantDx: Float,
        ratio: Float,
        accent: Int,
        highlight: Int,
        valueText: String,
        showLightning: Boolean,
        titleText: String,
        specText: String?,
        specColor: Int,
        state: HudTelemetryState,
        fonts: HudFonts,
        animTimeSec: Float,
        drawIcon: (cx: Float, cy: Float) -> Unit
    ) {
        val len = hypot(slantDx, cardH).coerceAtLeast(1f)
        val ux = slantDx / len
        val uy = cardH / len
        val d = 22f

        cardPath.reset()
        cardPath.moveTo(xTL + d, top)
        cardPath.lineTo(xTR - d, top)
        cardPath.quadTo(xTR, top, xTR - ux * d, top + uy * d)
        cardPath.lineTo(xBR + ux * d, bot - uy * d)
        cardPath.quadTo(xBR, bot, xBR - d, bot)
        cardPath.lineTo(xBL + d, bot)
        cardPath.quadTo(xBL, bot, xBL + ux * d, bot - uy * d)
        cardPath.lineTo(xTL - ux * d, top + uy * d)
        cardPath.quadTo(xTL, top, xTL + d, top)
        cardPath.close()

        val glass = 0.85f
        val cardAlpha = (56 + state.panelOpacity * 72f).roundToInt().coerceIn(46, 130)

        pFill.reset()
        pFill.isAntiAlias = true
        pFill.style = Paint.Style.FILL
        pFill.shader = MemoryManagementEngine.getOrCreateLinearGradient(
            xTL, top, xBR, bot,
            intArrayOf(
                Color.argb(cardAlpha, 52, 66, 86),
                Color.argb((cardAlpha * 0.86f).roundToInt(), 26, 36, 52)
            ),
            null,
            Shader.TileMode.CLAMP
        )
        canvas.drawPath(cardPath, pFill)
        pFill.shader = null

        pStroke.reset()
        pStroke.isAntiAlias = true
        pStroke.style = Paint.Style.STROKE
        pStroke.strokeWidth = 1.6f
        pStroke.shader = MemoryManagementEngine.getOrCreateLinearGradient(
            xTL, top, xBR, bot,
            intArrayOf(
                Color.argb((175 * glass).roundToInt(), 255, 255, 255),
                HudTelemetryMetrics.withAlpha(accent, (130 * glass).roundToInt()),
                Color.argb((135 * glass).roundToInt(), 210, 226, 244)
            ),
            floatArrayOf(0f, 0.52f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawPath(cardPath, pStroke)
        pStroke.shader = null

        // Ring on left side inside slanted parallelogram
        val midY = (top + bot) * 0.5f
        val innerLeft = (xBL + xTL) * 0.5f + 22f
        val innerRight = (xBR + xTR) * 0.5f - 20f
        val ringR = (cardH * 0.315f).coerceIn(40f, 54f)
        val ringCx = innerLeft + ringR + 10f
        val strokeW = (ringR * 0.21f).coerceIn(9f, 12.5f)

        // Subtle recessed center + track + glowing neon arc
        pFill.reset()
        pFill.isAntiAlias = true
        pFill.style = Paint.Style.FILL
        pFill.color = Color.argb(128, 12, 19, 30)
        canvas.drawCircle(ringCx, midY, ringR, pFill)

        pStroke.reset()
        pStroke.isAntiAlias = true
        pStroke.style = Paint.Style.STROKE
        pStroke.strokeWidth = strokeW
        pStroke.color = HudTelemetryMetrics.withAlpha(accent, 44)
        canvas.drawCircle(ringCx, midY, ringR, pStroke)

        val sweep = (ratio.coerceIn(0.05f, 1f) * 360f)
        tmpRect.set(ringCx - ringR, midY - ringR, ringCx + ringR, midY + ringR)
        com.example.graphics.StaticGlassRenderer.drawSoftGlowArc(
            canvas = canvas,
            rect = tmpRect,
            startAngle = -90f,
            sweepAngle = sweep,
            baseStrokeWidth = strokeW + 2.5f,
            color = HudTelemetryMetrics.withAlpha(accent, (145 * glass).roundToInt()),
            paint = pGlow,
            blurRadiusPx = 7f
        )

        pStroke.reset()
        pStroke.isAntiAlias = true
        pStroke.style = Paint.Style.STROKE
        pStroke.strokeCap = Paint.Cap.ROUND
        pStroke.strokeWidth = strokeW
        pStroke.shader = MemoryManagementEngine.getOrCreateLinearGradient(
            tmpRect.left, tmpRect.top, tmpRect.right, tmpRect.bottom,
            intArrayOf(highlight, accent),
            null,
            Shader.TileMode.CLAMP
        )
        canvas.drawArc(tmpRect, -90f, sweep, false, pStroke)
        pStroke.shader = null

        drawIcon(ringCx, midY)

        // Right side text block: Value row on top, Single-line Title + Tab-colored Pill below
        val fontScale = state.customization.fontScale.coerceIn(0.85f, 1.15f)
        val textLeft = ringCx + ringR + 22f
        val maxTextW = (innerRight - textLeft).coerceAtLeast(110f)

        // Row 1: Value (with optional lightning bolt if charging)
        val boltW = if (showLightning) 22f else 0f
        val boltGap = if (showLightning) 6f else 0f
        pText.reset()
        pText.flags = CRISP_TEXT_FLAGS
        pText.color = Color.WHITE
        pText.textSize = (42f * fontScale).coerceIn(30f, 48f)
        pText.typeface = fonts.chakra
        pText.textAlign = Paint.Align.LEFT
        val maxValW = (maxTextW - boltW - boltGap).coerceAtLeast(80f)
        val vw = pText.measureText(valueText)
        if (vw > maxValW && vw > 0f) {
            pText.textSize *= (maxValW / vw)
        }
        val valCy = midY - cardH * 0.145f
        if (showLightning) {
            drawLightningBolt(canvas, textLeft + boltW * 0.45f, valCy, 13f, accent)
        }
        pText.setShadowLayer(4f, 0f, 1.5f, Color.argb(145, 0, 0, 0))
        val fmVal = pText.fontMetrics
        val valBaseline = valCy - (fmVal.ascent + fmVal.descent) * 0.5f
        canvas.drawText(valueText, textLeft + boltW + boltGap, valBaseline, pText)

        // Row 2: Single-line Title + Tab-colored Spec Pill
        val specVal = specText?.takeIf { it.isNotBlank() }
        val rowCy = midY + cardH * 0.18f
        pText.reset()
        pText.flags = CRISP_TEXT_FLAGS
        pText.textSize = (22f * fontScale).coerceIn(16.5f, 25f)
        pText.typeface = fonts.chakra
        pText.textAlign = Paint.Align.LEFT
        pText.letterSpacing = 0.03f

        val pillPadX = 18f
        val specGap = if (specVal != null) 8f else 0f
        val rawTitleW = pText.measureText(titleText)
        val rawSpecW = if (specVal != null) pText.measureText(specVal) + pillPadX else 0f
        val rawTotalW = rawTitleW + specGap + rawSpecW
        if (rawTotalW > maxTextW && rawTotalW > 0f) {
            val shrink = ((maxTextW - specGap - (if (specVal != null) pillPadX else 0f)) /
                (rawTitleW + if (specVal != null) pText.measureText(specVal) else 0f)).coerceIn(0.60f, 1f)
            pText.textSize *= shrink
        }

        val titleW = pText.measureText(titleText)
        val specTextW = if (specVal != null) pText.measureText(specVal) else 0f
        val pillW = if (specVal != null) (specTextW + pillPadX).coerceAtMost(maxTextW - titleW - specGap) else 0f
        val fmRow = pText.fontMetrics
        val rowBaseline = rowCy - (fmRow.ascent + fmRow.descent) * 0.5f

        pText.color = Color.parseColor("#E4E8EE")
        pText.setShadowLayer(3f, 0f, 1f, Color.argb(125, 0, 0, 0))
        canvas.drawText(titleText, textLeft, rowBaseline, pText)

        if (specVal != null && pillW > 18f) {
            val pillLeft = textLeft + titleW + specGap
            val pillH = (pText.textSize * 1.48f).coerceIn(24f, 34f)
            tmpRect2.set(pillLeft, rowCy - pillH * 0.5f, pillLeft + pillW, rowCy + pillH * 0.5f)
            val pillR = pillH * 0.5f

            pFill.reset()
            pFill.isAntiAlias = true
            pFill.style = Paint.Style.FILL
            pFill.color = HudTelemetryMetrics.withAlpha(accent, (62 * glass).roundToInt().coerceIn(38, 86))
            canvas.drawRoundRect(tmpRect2, pillR, pillR, pFill)

            pStroke.reset()
            pStroke.isAntiAlias = true
            pStroke.style = Paint.Style.STROKE
            pStroke.strokeWidth = 1.25f
            pStroke.color = HudTelemetryMetrics.withAlpha(accent, (185 * glass).roundToInt().coerceIn(115, 225))
            canvas.drawRoundRect(tmpRect2, pillR, pillR, pStroke)

            pText.color = specColor
            pText.textAlign = Paint.Align.CENTER
            pText.letterSpacing = 0.01f
            pText.setShadowLayer(2f, 0f, 1f, Color.argb(115, 0, 0, 0))
            canvas.drawText(specVal, tmpRect2.centerX(), rowBaseline, pText)
        }
        pText.clearShadowLayer()
    }

    private fun drawLightningBolt(canvas: Canvas, cx: Float, cy: Float, r: Float, color: Int) {
        tmpPath.reset()
        tmpPath.moveTo(cx + r * 0.20f, cy - r)
        tmpPath.lineTo(cx - r * 0.55f, cy + r * 0.08f)
        tmpPath.lineTo(cx + r * 0.02f, cy + r * 0.08f)
        tmpPath.lineTo(cx - r * 0.22f, cy + r)
        tmpPath.lineTo(cx + r * 0.55f, cy - r * 0.12f)
        tmpPath.lineTo(cx - r * 0.02f, cy - r * 0.12f)
        tmpPath.close()

        pFill.reset()
        pFill.isAntiAlias = true
        pFill.style = Paint.Style.FILL
        pFill.color = color
        pFill.setShadowLayer(5f, 0f, 0f, HudTelemetryMetrics.withAlpha(color, 180))
        canvas.drawPath(tmpPath, pFill)
        pFill.clearShadowLayer()
    }

    private fun drawTintedHiLoPill(
        canvas: Canvas,
        rect: RectF,
        text: String,
        accent: Int,
        textColor: Int,
        fonts: HudFonts
    ) {
        val r = rect.height() * 0.5f
        pFill.reset()
        pFill.isAntiAlias = true
        pFill.style = Paint.Style.FILL
        pFill.color = HudTelemetryMetrics.withAlpha(accent, 52)
        canvas.drawRoundRect(rect, r, r, pFill)

        pStroke.reset()
        pStroke.isAntiAlias = true
        pStroke.style = Paint.Style.STROKE
        pStroke.strokeWidth = 1.4f
        pStroke.color = HudTelemetryMetrics.withAlpha(accent, 150)
        canvas.drawRoundRect(rect, r, r, pStroke)

        pText.reset()
        pText.flags = CRISP_TEXT_FLAGS
        pText.color = textColor
        pText.textSize = 25f
        pText.typeface = fonts.chakra
        pText.textAlign = Paint.Align.CENTER
        pText.setShadowLayer(2f, 0f, 1f, Color.argb(120, 0, 0, 0))
        val fm = pText.fontMetrics
        val baseline = rect.centerY() - (fm.ascent + fm.descent) * 0.5f
        canvas.drawText(text, rect.centerX(), baseline, pText)
        pText.clearShadowLayer()
    }

    private fun drawSpecularStreak(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        halfLen: Float,
        accent: Int,
        glass: Float
    ) {
        pGlow.reset()
        pGlow.isAntiAlias = true
        pGlow.style = Paint.Style.STROKE
        pGlow.strokeCap = Paint.Cap.ROUND
        pGlow.shader = com.example.graphics.MemoryManagementEngine.getOrCreateLinearGradient(
            cx - halfLen, cy, cx + halfLen, cy,
            intArrayOf(
                Color.TRANSPARENT,
                HudTelemetryMetrics.withAlpha(accent, (150 * glass).roundToInt()),
                Color.argb((210 * glass).roundToInt(), 255, 255, 255),
                HudTelemetryMetrics.withAlpha(accent, (150 * glass).roundToInt()),
                Color.TRANSPARENT
            ),
            floatArrayOf(0f, 0.25f, 0.5f, 0.75f, 1f),
            Shader.TileMode.CLAMP
        )
        pGlow.strokeWidth = 14f
        pGlow.alpha = 88
        canvas.drawLine(cx - halfLen, cy, cx + halfLen, cy, pGlow)
        pGlow.strokeWidth = 8f
        pGlow.alpha = 185
        canvas.drawLine(cx - halfLen, cy, cx + halfLen, cy, pGlow)
        pGlow.alpha = 255
        pGlow.shader = null

        pStroke.reset()
        pStroke.isAntiAlias = true
        pStroke.style = Paint.Style.STROKE
        pStroke.strokeWidth = 2.6f
        pStroke.shader = MemoryManagementEngine.getOrCreateLinearGradient(
            cx - halfLen * 0.8f, cy, cx + halfLen * 0.8f, cy,
            intArrayOf(Color.TRANSPARENT, Color.WHITE, Color.TRANSPARENT),
            floatArrayOf(0f, 0.5f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawLine(cx - halfLen * 0.8f, cy, cx + halfLen * 0.8f, cy, pStroke)
        pStroke.shader = null
    }

    private fun drawLocationPinIcon(canvas: Canvas, cx: Float, cy: Float, radius: Float, color: Int) {
        pFill.reset()
        pFill.isAntiAlias = true
        pFill.style = Paint.Style.FILL
        pFill.color = color
        canvas.drawCircle(cx, cy - radius * 0.18f, radius * 0.58f, pFill)

        tmpPath.reset()
        tmpPath.moveTo(cx - radius * 0.52f, cy - radius * 0.02f)
        tmpPath.lineTo(cx + radius * 0.52f, cy - radius * 0.02f)
        tmpPath.lineTo(cx, cy + radius * 0.92f)
        tmpPath.close()
        canvas.drawPath(tmpPath, pFill)

        pFill.color = Color.argb(190, 26, 36, 52)
        canvas.drawCircle(cx, cy - radius * 0.20f, radius * 0.24f, pFill)
    }

    private fun drawFlipTile(
        canvas: Canvas,
        x: Float,
        y: Float,
        w: Float,
        h: Float,
        oldText: String,
        newText: String,
        flipProgress: Float,
        fonts: HudFonts,
        state: HudTelemetryState,
        animTimeSec: Float
    ) {
        val radius = 26f
        val cy = y + h * 0.5f
        tmpRect.set(x, y, x + w, y + h)
        tilePath.reset()
        tilePath.addRoundRect(tmpRect, radius, radius, Path.Direction.CW)

        LiquidGlassEffects.drawGlassTileSurface(
            canvas = canvas,
            rect = tmpRect,
            cornerRadius = radius,
            animTimeSec = animTimeSec
        )

        val p = flipProgress.coerceIn(0f, 1f)
        pFlipText.reset()
        pFlipText.flags = CRISP_TEXT_FLAGS
        pFlipText.typeface = fonts.vietnam
        pFlipText.textSize = h * 0.62f * state.customization.fontScale.coerceIn(0.85f, 1.15f)
        pFlipText.textAlign = Paint.Align.CENTER
        pFlipText.letterSpacing = -0.02f
        val fm = pFlipText.fontMetrics
        val textBaseline = cy - (fm.ascent + fm.descent) * 0.5f

        flipTopRect.set(x, y, x + w, cy)
        flipBotRect.set(x, cy, x + w, y + h)

        canvas.save()
        canvas.clipPath(tilePath)
        canvas.save()
        canvas.clipRect(flipTopRect)
        pFlipText.getTextPath(newText, 0, newText.length, x + w * 0.5f, textBaseline, flipDigitPath)
        LiquidGlassEffects.drawLiquidGlassDigit(canvas, flipDigitPath, tmpRect, state.panelOpacity, animTimeSec)
        canvas.restore()

        canvas.save()
        canvas.clipRect(flipBotRect)
        val botStr = if (p < 0.5f) oldText else newText
        pFlipText.getTextPath(botStr, 0, botStr.length, x + w * 0.5f, textBaseline, flipDigitPath)
        LiquidGlassEffects.drawLiquidGlassDigit(canvas, flipDigitPath, tmpRect, state.panelOpacity, animTimeSec)
        canvas.restore()

        if (p < 1f) {
            if (p < 0.5f) {
                val scaleY = cos(p * PI).toFloat().coerceAtLeast(0.02f)
                canvas.save()
                canvas.clipRect(flipTopRect)
                canvas.scale(1f, scaleY, x + w * 0.5f, cy)
                pFlipTop.color = Color.argb(72, 16, 24, 38)
                canvas.drawRect(flipTopRect, pFlipTop)
                pFlipText.getTextPath(oldText, 0, oldText.length, x + w * 0.5f, textBaseline, flipDigitPath)
                LiquidGlassEffects.drawLiquidGlassDigit(canvas, flipDigitPath, tmpRect, state.panelOpacity, animTimeSec)
                canvas.restore()
            } else {
                val scaleY = (-cos(p * PI)).toFloat().coerceAtLeast(0.02f)
                canvas.save()
                canvas.clipRect(flipBotRect)
                canvas.scale(1f, scaleY, x + w * 0.5f, cy)
                pFlipBot.color = Color.argb(72, 16, 24, 38)
                canvas.drawRect(flipBotRect, pFlipBot)
                pFlipText.getTextPath(newText, 0, newText.length, x + w * 0.5f, textBaseline, flipDigitPath)
                LiquidGlassEffects.drawLiquidGlassDigit(canvas, flipDigitPath, tmpRect, state.panelOpacity, animTimeSec)
                canvas.restore()
            }
        }
        pStroke.reset()
        pStroke.isAntiAlias = true
        pStroke.color = Color.argb(95, 0, 0, 0)
        pStroke.strokeWidth = 2.0f
        canvas.drawLine(x + 6f, cy, x + w - 6f, cy, pStroke)
        canvas.restore()
    }

    private fun drawBatteryOutlineIcon(canvas: Canvas, cx: Float, cy: Float, color: Int, isCharging: Boolean) {
        val bw = 34f
        val bh = 20f
        val left = cx - bw * 0.5f - 1.5f
        val top = cy - bh * 0.5f
        tmpRect.set(left, top, left + bw, top + bh)

        pStroke.reset()
        pStroke.isAntiAlias = true
        pStroke.style = Paint.Style.STROKE
        pStroke.strokeWidth = 2.6f
        pStroke.color = color
        pStroke.setShadowLayer(6f, 0f, 0f, HudTelemetryMetrics.withAlpha(color, 175))
        canvas.drawRoundRect(tmpRect, 5f, 5f, pStroke)

        pFill.reset()
        pFill.isAntiAlias = true
        pFill.color = color
        tmpRect2.set(left + bw + 1.5f, cy - 4.5f, left + bw + 5f, cy + 4.5f)
        canvas.drawRoundRect(tmpRect2, 2f, 2f, pFill)

        tmpRect2.set(left + 4.5f, top + 4.5f, left + bw - 8f, top + bh - 4.5f)
        canvas.drawRoundRect(tmpRect2, 2.5f, 2.5f, pFill)
        if (isCharging) {
            pFill.color = Color.WHITE
            canvas.drawCircle(cx, cy, 3.2f, pFill)
        }
        pStroke.clearShadowLayer()
    }

    private fun drawThermometerOutlineIcon(canvas: Canvas, cx: Float, cy: Float, color: Int) {
        pStroke.reset()
        pStroke.isAntiAlias = true
        pStroke.style = Paint.Style.STROKE
        pStroke.strokeWidth = 2.6f
        pStroke.color = color
        pStroke.setShadowLayer(6f, 0f, 0f, HudTelemetryMetrics.withAlpha(color, 175))
        tmpRect.set(cx - 4.5f, cy - 16f, cx + 4.5f, cy + 4f)
        canvas.drawRoundRect(tmpRect, 4.5f, 4.5f, pStroke)
        canvas.drawCircle(cx, cy + 10f, 7.8f, pStroke)

        pFill.reset()
        pFill.isAntiAlias = true
        pFill.color = color
        canvas.drawCircle(cx, cy + 10f, 4.5f, pFill)
        canvas.drawRect(cx - 1.8f, cy - 6f, cx + 1.8f, cy + 7f, pFill)
        pStroke.clearShadowLayer()
    }

    private fun drawCpuOutlineIcon(canvas: Canvas, cx: Float, cy: Float, color: Int) {
        val half = 12f
        pStroke.reset()
        pStroke.isAntiAlias = true
        pStroke.style = Paint.Style.STROKE
        pStroke.strokeWidth = 2.4f
        pStroke.color = color
        pStroke.setShadowLayer(6f, 0f, 0f, HudTelemetryMetrics.withAlpha(color, 175))
        for (i in -1..1) {
            val off = i * 6.5f
            canvas.drawLine(cx + off, cy - half - 5f, cx + off, cy - half, pStroke)
            canvas.drawLine(cx + off, cy + half, cx + off, cy + half + 5f, pStroke)
            canvas.drawLine(cx - half - 5f, cy + off, cx - half, cy + off, pStroke)
            canvas.drawLine(cx + half, cy + off, cx + half + 5f, cy + off, pStroke)
        }
        tmpRect.set(cx - half, cy - half, cx + half, cy + half)
        canvas.drawRoundRect(tmpRect, 4f, 4f, pStroke)
        tmpRect2.set(cx - 4.5f, cy - 4.5f, cx + 4.5f, cy + 4.5f)
        canvas.drawRoundRect(tmpRect2, 1.8f, 1.8f, pStroke)
        pStroke.clearShadowLayer()
    }

    private fun drawStorageOutlineIcon(canvas: Canvas, cx: Float, cy: Float, color: Int) {
        val w = 31f
        val h = 20f
        tmpPath.reset()
        tmpPath.moveTo(cx - w * 0.36f, cy - h * 0.5f)
        tmpPath.lineTo(cx + w * 0.36f, cy - h * 0.5f)
        tmpPath.lineTo(cx + w * 0.5f, cy + 1f)
        tmpPath.lineTo(cx + w * 0.5f, cy + h * 0.5f)
        tmpPath.lineTo(cx - w * 0.5f, cy + h * 0.5f)
        tmpPath.lineTo(cx - w * 0.5f, cy + 1f)
        tmpPath.close()

        pStroke.reset()
        pStroke.isAntiAlias = true
        pStroke.style = Paint.Style.STROKE
        pStroke.strokeWidth = 2.6f
        pStroke.strokeJoin = Paint.Join.ROUND
        pStroke.color = color
        pStroke.setShadowLayer(6f, 0f, 0f, HudTelemetryMetrics.withAlpha(color, 175))
        canvas.drawPath(tmpPath, pStroke)
        canvas.drawLine(cx - w * 0.44f, cy + 1.5f, cx + w * 0.44f, cy + 1.5f, pStroke)

        pFill.reset()
        pFill.isAntiAlias = true
        pFill.color = color
        canvas.drawCircle(cx + w * 0.25f, cy + h * 0.26f, 2.0f, pFill)
        pStroke.clearShadowLayer()
    }

    private fun formatTemp(tempC: Int, useFahrenheit: Boolean): Int {
        return if (useFahrenheit) ((tempC * 9f / 5f) + 32f).roundToInt() else tempC
    }
}
