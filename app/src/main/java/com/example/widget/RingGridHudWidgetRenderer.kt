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
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Renders the 7th widget style ([com.example.model.WidgetPresetStyle.RING_GRID_GLASS_5X2]):
 * Asymmetric Liquid Glass Bento layout matching a wide Clock + Weather chamber on the left
 * separated by a concentric curved glass channel from a 2x2 Circular Progress Rings grid on the right.
 * Includes full mandatory secondary metrics (Đang sạc, Mát/Ấm/Nóng, RAM used/total, Storage used/total)
 * inside single-line tab-colored glass pills under each ring.
 */
object RingGridHudWidgetRenderer {

    private const val DEFAULT_LOGICAL_W = 1920f
    private const val BASE_H = 780f
    private const val CHANNEL_GAP = 18f
    private const val GRID_LEFT_CORNER_R = 112f
    private const val GRID_RIGHT_CORNER_R = 34f

    private data class RingGridLayout(
        val logicalW: Float,
        val outerBounds: RectF,
        val gridBounds: RectF,
        val hasRightGrid: Boolean,
        val hasWeather: Boolean,
        val dividerX: Float,
        val leftChamberRight: Float,
        val orbCx: Float,
        val orbCy: Float,
        val orbR: Float,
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
    private val gridCardPath = Path()
    private val orbPath = Path()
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

    private fun computeLayout(logicalW: Float, state: HudTelemetryState): RingGridLayout {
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
        val hasRightGrid = cfg.showBatteryTab || cfg.showTempTab || cfg.showRamTab || cfg.showStorageTab

        val innerPad = 14f
        val gridLeft = if (hasRightGrid) {
            leftX + innerW * (if (hasWeather) 0.622f else 0.56f)
        } else {
            rightX
        }
        val gridBounds = if (hasRightGrid) {
            RectF(gridLeft, topY + innerPad, rightX - innerPad, botY - innerPad)
        } else {
            RectF()
        }

        val leftChamberRight = if (hasRightGrid) {
            gridLeft - CHANNEL_GAP
        } else {
            rightX
        }

        val dividerX = if (hasWeather) {
            if (hasRightGrid) {
                leftX + (leftChamberRight - leftX) * 0.648f
            } else {
                leftX + (leftChamberRight - leftX) * 0.54f
            }
        } else {
            leftChamberRight
        }

        val weatherLeft = dividerX + 16f
        val weatherRight = leftChamberRight - 16f
        val weatherColW = (weatherRight - weatherLeft).coerceAtLeast(220f)
        val orbCx = (weatherLeft + weatherRight) * 0.5f
        val orbR = (weatherColW * 0.37f).coerceIn(104f, 134f)
        val orbCy = topY + 214f
        val sceneScale = ((orbR * 0.78f) / 108f).coerceIn(0.80f, 1.04f)

        return RingGridLayout(
            logicalW = logicalW,
            outerBounds = outerBounds,
            gridBounds = gridBounds,
            hasRightGrid = hasRightGrid,
            hasWeather = hasWeather,
            dividerX = dividerX,
            leftChamberRight = leftChamberRight,
            orbCx = orbCx,
            orbCy = orbCy,
            orbR = orbR,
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

        orbPath.reset()
        orbPath.addCircle(layout.orbCx, layout.orbCy, layout.orbR - 2f, Path.Direction.CW)
        tmpRect2.set(
            layout.orbCx - layout.orbR,
            layout.orbCy - layout.orbR,
            layout.orbCx + layout.orbR,
            layout.orbCy + layout.orbR
        )

        canvas.save()
        canvas.translate(offsetX, offsetY)
        canvas.scale(scale, scale)
        canvas.clipPath(orbPath)
        if (state.customization.showWeatherSection) {
            WeatherAnimationEngine.drawWidgetAnimatedWeatherLayer(
                canvas = canvas,
                bounds = tmpRect2,
                sceneCx = layout.orbCx,
                sceneCy = layout.orbCy,
                effect = state.weatherEffect,
                isDay = state.isDay,
                loopProgress = loopProgress,
                scaleMultiplier = layout.sceneScale,
                context = context,
                wmoCode = state.weatherCode
            )
        }
        canvas.restore()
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
        return (layout.orbCx / 4f).roundToInt() * 4 +
            (if (state.customization.showWeatherSection) 1 else 0) +
            (if (layout.hasRightGrid) 2 else 0)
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

        // 1. Outer translucent Liquid Glass container + atmosphere wash
        val shellCorner = com.example.model.WidgetCornerRadius.toLogicalRadius(
            cornerRadiusDp = state.customization.widgetCornerRadiusDp,
            logicalHeight = BASE_H,
            maxRadius = minOf(layout.outerBounds.width(), layout.outerBounds.height()) * 0.48f
        )
        outerShellPath.reset()
        outerShellPath.addRoundRect(layout.outerBounds, shellCorner, shellCorner, Path.Direction.CW)
        LiquidGlassEffects.drawLiquidGlassChamber(
            canvas = canvas,
            path = outerShellPath,
            bounds = layout.outerBounds,
            baseTopColor = topShell,
            baseBottomColor = botShell,
            accentColor = state.customization.accentColorArgb,
            opacity = state.panelOpacity,
            animTimeSec = animTimeSec,
            cornerBevelWidth = 1.6f,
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
        canvas.restore()

        // 2. Left sculpted chamber (Clock + vertical divider + Weather)
        drawLeftChamber(
            canvas = canvas,
            layout = layout,
            state = state,
            fonts = fonts,
            animTimeSec = animTimeSec,
            includeWeatherLayer = includeWeatherLayer,
            clockFlipProgress = clockFlipProgress,
            includeWeatherEffects = includeWeatherEffects
        )

        // 3. Right curved chamber (2x2 Liquid Glass Progress Rings + Tab-colored Spec Pills)
        if (layout.hasRightGrid) {
            drawRightRingGridChamber(
                canvas = canvas,
                layout = layout,
                state = state,
                fonts = fonts,
                animTimeSec = animTimeSec
            )
        }

        canvas.restore()
        canvas.drawFilter = prevFilter
    }

    private fun buildLeftChamberPath(layout: RingGridLayout, out: Path) {
        val b = layout.outerBounds
        val r = 42f
        out.reset()
        if (!layout.hasRightGrid) {
            out.addRoundRect(b, r, r, Path.Direction.CW)
            return
        }

        val grid = layout.gridBounds
        val outerArcR = GRID_LEFT_CORNER_R + CHANNEL_GAP
        val topCx = grid.left + GRID_LEFT_CORNER_R
        val topCy = grid.top + GRID_LEFT_CORNER_R

        val startAngleDeg = 248f
        val startRad = startAngleDeg * (PI / 180.0)
        val arcStartX = topCx + (outerArcR * cos(startRad)).toFloat()
        val arcStartY = topCy + (outerArcR * sin(startRad)).toFloat()
        val dyTop = (arcStartY - b.top).coerceAtLeast(2f)
        val tanTopY = (-cos(startRad)).toFloat().coerceAtLeast(0.2f)
        val tanTopX = (-sin(startRad)).toFloat()
        val topCtrlX = arcStartX + (dyTop / tanTopY) * tanTopX
        val topShoulderX = (topCtrlX - 28f).coerceAtLeast(b.left + r + 80f)

        val botR = 116f
        val botRightX = grid.left - CHANNEL_GAP
        val botCx = botRightX - botR
        val botCy = b.bottom - botR

        out.moveTo(b.left + r, b.top)
        out.lineTo(topShoulderX, b.top)
        out.quadTo(topCtrlX, b.top, arcStartX, arcStartY)

        tmpRect.set(
            topCx - outerArcR,
            topCy - outerArcR,
            topCx + outerArcR,
            topCy + outerArcR
        )
        out.arcTo(tmpRect, startAngleDeg, 180f - startAngleDeg, false)
        out.lineTo(botRightX, botCy.coerceAtLeast(topCy + 20f))
        tmpRect.set(
            botCx - botR,
            botCy - botR,
            botCx + botR,
            botCy + botR
        )
        out.arcTo(tmpRect, 0f, 90f, false)
        out.lineTo(b.left + r, b.bottom)
        out.quadTo(b.left, b.bottom, b.left, b.bottom - r)
        out.lineTo(b.left, b.top + r)
        out.quadTo(b.left, b.top, b.left + r, b.top)
        out.close()
    }

    private fun buildGridCardPath(layout: RingGridLayout, out: Path) {
        val g = layout.gridBounds
        val b = layout.outerBounds
        val lr = GRID_LEFT_CORNER_R
        val rr = GRID_RIGHT_CORNER_R
        val leftWallX = g.left - CHANNEL_GAP
        val botR = 116f
        val outerBotR = botR + CHANNEL_GAP
        val botCx = leftWallX - botR
        val botCy = b.bottom - botR

        val flareDeg = 42f
        val flareRad = flareDeg * (PI / 180.0)
        val flareX = botCx + (outerBotR * cos(flareRad)).toFloat()
        val flareY = botCy + (outerBotR * sin(flareRad)).toFloat()
        val dyBot = (g.bottom - flareY).coerceAtLeast(2f)
        val tanBotY = cos(flareRad).toFloat().coerceAtLeast(0.2f)
        val tanBotX = (-sin(flareRad)).toFloat()
        val tipCtrlX = flareX + (dyBot / tanBotY) * tanBotX
        val flatJoinX = (tipCtrlX + 34f).coerceAtMost(g.right - rr - 40f)

        out.reset()
        out.moveTo(g.left + lr, g.top)
        out.lineTo(g.right - rr, g.top)
        out.quadTo(g.right, g.top, g.right, g.top + rr)
        out.lineTo(g.right, g.bottom - rr)
        out.quadTo(g.right, g.bottom, g.right - rr, g.bottom)
        out.lineTo(flatJoinX, g.bottom)
        out.quadTo(tipCtrlX, g.bottom, flareX, flareY)
        tmpRect.set(
            botCx - outerBotR,
            botCy - outerBotR,
            botCx + outerBotR,
            botCy + outerBotR
        )
        out.arcTo(tmpRect, flareDeg, -flareDeg, false)
        out.lineTo(g.left, g.top + lr)
        tmpRect.set(g.left, g.top, g.left + lr * 2f, g.top + lr * 2f)
        out.arcTo(tmpRect, 180f, 90f, false)
        out.close()
    }

    private fun drawLeftChamber(
        canvas: Canvas,
        layout: RingGridLayout,
        state: HudTelemetryState,
        fonts: HudFonts,
        animTimeSec: Float,
        includeWeatherLayer: Boolean,
        clockFlipProgress: Float,
        includeWeatherEffects: Boolean
    ) {
        buildLeftChamberPath(layout, leftChamberPath)
        val b = layout.outerBounds
        val glass = 0.85f
        val panelAlpha = (52 + state.panelOpacity * 78f).roundToInt().coerceIn(40, 132)

        pFill.reset()
        pFill.isAntiAlias = true
        pFill.style = Paint.Style.FILL
        pFill.shader = MemoryManagementEngine.getOrCreateLinearGradient(
            b.left, b.top, layout.leftChamberRight, b.bottom,
            intArrayOf(
                Color.argb(panelAlpha, 56, 70, 92),
                Color.argb((panelAlpha * 0.85f).roundToInt(), 30, 41, 58)
            ),
            null,
            Shader.TileMode.CLAMP
        )
        canvas.drawPath(leftChamberPath, pFill)
        pFill.shader = null

        pStroke.reset()
        pStroke.isAntiAlias = true
        pStroke.style = Paint.Style.STROKE
        pStroke.strokeWidth = 2.0f
        pStroke.shader = MemoryManagementEngine.getOrCreateLinearGradient(
            b.left, b.top, layout.leftChamberRight, b.bottom,
            intArrayOf(
                Color.argb((195 * glass).roundToInt(), 255, 255, 255),
                Color.argb((155 * glass).roundToInt(), 125, 232, 255),
                Color.argb((90 * glass).roundToInt(), 205, 222, 244),
                Color.argb((170 * glass).roundToInt(), 185, 165, 255)
            ),
            floatArrayOf(0f, 0.38f, 0.70f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawPath(leftChamberPath, pStroke)
        pStroke.shader = null

        // Top cyan & bottom violet specular streaks centered on the chamber edge
        val streakCenterX = b.left + (layout.leftChamberRight - b.left) * 0.65f
        drawHorizontalSpecularStreak(canvas, streakCenterX, b.top, 220f, state.customization.accentColorArgb, glass)
        drawHorizontalSpecularStreak(canvas, streakCenterX, b.bottom, 210f, Color.rgb(185, 155, 255), glass)

        if (layout.hasRightGrid) {
            drawVerticalSpecularStreak(
                canvas = canvas,
                x = layout.leftChamberRight,
                cy = b.centerY(),
                height = 175f,
                color = Color.rgb(190, 165, 255),
                glass = glass
            )
        }

        // Clock & Date column
        drawClockAndDateColumn(canvas, layout, state, fonts, animTimeSec, clockFlipProgress)

        // Vertical hairline divider + Weather column
        if (layout.hasWeather) {
            pStroke.reset()
            pStroke.isAntiAlias = true
            pStroke.style = Paint.Style.STROKE
            pStroke.strokeWidth = 1.6f
            pStroke.shader = MemoryManagementEngine.getOrCreateLinearGradient(
                layout.dividerX, b.top + 86f,
                layout.dividerX, b.bottom - 86f,
                intArrayOf(
                    Color.TRANSPARENT,
                    Color.argb((110 * glass).roundToInt(), 210, 228, 248),
                    Color.argb((110 * glass).roundToInt(), 210, 228, 248),
                    Color.TRANSPARENT
                ),
                floatArrayOf(0f, 0.16f, 0.84f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawLine(layout.dividerX, b.top + 86f, layout.dividerX, b.bottom - 86f, pStroke)
            pStroke.shader = null

            drawWeatherColumn(canvas, layout, state, fonts, animTimeSec, includeWeatherLayer, includeWeatherEffects)
        }
    }

    private fun drawClockAndDateColumn(
        canvas: Canvas,
        layout: RingGridLayout,
        state: HudTelemetryState,
        fonts: HudFonts,
        animTimeSec: Float,
        clockFlipProgress: Float
    ) {
        val b = layout.outerBounds
        val glass = 0.85f
        val fontScale = state.customization.fontScale.coerceIn(0.85f, 1.15f)
        val contentLeft = b.left + 48f
        val contentRight = if (layout.hasWeather) {
            layout.dividerX - 30f
        } else {
            layout.leftChamberRight - 48f
        }
        val availW = (contentRight - contentLeft).coerceAtLeast(320f)

        val hourPair = state.hourText.padStart(2, '0').take(2)
        val minPair = state.minuteText.padStart(2, '0').take(2)
        val clockBottomY: Float

        if (state.customization.clockStyle == ClockStyle.HTC_FLIP ||
            state.customization.clockStyle == ClockStyle.FLIP_ANIMATED
        ) {
            val tileH = 228f
            val tileW = min(255f, (availW - 44f) * 0.46f)
            val colonGap = 34f
            val clockTop = b.top + 132f
            val oldH = state.prevHourText.ifBlank { hourPair }.padStart(2, '0').take(2)
            val oldM = state.prevMinuteText.ifBlank { minPair }.padStart(2, '0').take(2)
            val effProg = if (state.customization.clockStyle == ClockStyle.HTC_FLIP) 1f else clockFlipProgress
            drawFlipTile(canvas, contentLeft, clockTop, tileW, tileH, oldH, hourPair, effProg, fonts, state, animTimeSec)
            LiquidGlassEffects.drawLiquidGlassColonDot(canvas, contentLeft + tileW + colonGap * 0.5f, clockTop + tileH * 0.36f, 9.5f)
            LiquidGlassEffects.drawLiquidGlassColonDot(canvas, contentLeft + tileW + colonGap * 0.5f, clockTop + tileH * 0.64f, 9.5f)
            drawFlipTile(canvas, contentLeft + tileW + colonGap, clockTop, tileW, tileH, oldM, minPair, effProg, fonts, state, animTimeSec)
            if (state.customization.showSeconds) {
                pText.reset()
                pText.flags = CRISP_TEXT_FLAGS
                pText.color = Color.parseColor("#D8F3FF")
                pText.textSize = 28f
                pText.typeface = fonts.orbitron
                pText.textAlign = Paint.Align.LEFT
                canvas.drawText(
                    ":${state.second.toString().padStart(2, '0')}",
                    contentLeft + tileW * 2f + colonGap + 12f,
                    clockTop + tileH - 14f,
                    pText
                )
            }
            clockBottomY = clockTop + tileH + 22f
        } else {
            val timeStr = if (state.customization.showSeconds) {
                "$hourPair:$minPair:${state.second.toString().padStart(2, '0')}"
            } else {
                "$hourPair:$minPair"
            }
            pText.reset()
            pText.flags = CRISP_TEXT_FLAGS
            pText.textSize = (if (state.customization.showSeconds) 172f else 238f) * fontScale
            pText.typeface = fonts.vietnam
            pText.textAlign = Paint.Align.LEFT
            pText.letterSpacing = -0.03f
            val measuredW = pText.measureText(timeStr)
            if (measuredW > availW && measuredW > 0f) {
                pText.textSize *= (availW / measuredW)
            }
            val clockBaseline = b.top + 344f
            pText.shader = MemoryManagementEngine.getOrCreateLinearGradient(
                contentLeft, clockBaseline - pText.textSize,
                contentLeft, clockBaseline,
                intArrayOf(
                    Color.WHITE,
                    Color.rgb(228, 246, 255),
                    Color.rgb(172, 226, 255)
                ),
                floatArrayOf(0f, 0.56f, 1f),
                Shader.TileMode.CLAMP
            )
            pText.setShadowLayer(16f, 0f, 4f, Color.argb(122, 48, 175, 255))
            canvas.drawText(timeStr, contentLeft, clockBaseline, pText)
            pText.shader = null
            pText.clearShadowLayer()
            clockBottomY = clockBaseline + 38f
        }

        // Gregorian Date
        val dateBaseline = (clockBottomY + 46f).coerceAtMost(b.bottom - 186f)
        pText.reset()
        pText.flags = CRISP_TEXT_FLAGS
        pText.color = Color.WHITE
        pText.textSize = (44f * fontScale).coerceIn(32f, 50f)
        pText.typeface = fonts.vietnam
        pText.textAlign = Paint.Align.LEFT
        val dW = pText.measureText(state.gregorianDateText)
        if (dW > availW && dW > 0f) {
            pText.textSize *= (availW / dW)
        }
        pText.setShadowLayer(4f, 0f, 1.5f, Color.argb(115, 0, 0, 0))
        canvas.drawText(state.gregorianDateText, contentLeft, dateBaseline, pText)

        // Optional Lunar Date
        var nextY = dateBaseline + 52f
        if (state.customization.showLunarDate) {
            pText.reset()
            pText.flags = CRISP_TEXT_FLAGS
            pText.color = Color.parseColor("#D4E1F0")
            pText.textSize = (31f * fontScale).coerceIn(23f, 36f)
            pText.typeface = fonts.vietnam
            pText.textAlign = Paint.Align.LEFT
            val lW = pText.measureText(state.lunarDateText)
            if (lW > availW && lW > 0f) {
                pText.textSize *= (availW / lW)
            }
            pText.setShadowLayer(3f, 0f, 1f, Color.argb(105, 0, 0, 0))
            canvas.drawText(state.lunarDateText, contentLeft, nextY, pText)
            nextY += 38f
        } else {
            nextY -= 12f
        }
        pText.clearShadowLayer()

        // Location Pill ("📍 Cần Thơ")
        val pillH = 52f
        val pillTop = nextY.coerceAtMost(b.bottom - pillH - 40f)
        pText.reset()
        pText.flags = CRISP_TEXT_FLAGS
        pText.color = Color.parseColor("#EAF2FA")
        pText.textSize = (27f * fontScale).coerceIn(21f, 31f)
        pText.typeface = fonts.vietnam
        pText.textAlign = Paint.Align.LEFT
        val maxCityW = (availW - 76f).coerceAtLeast(120f)
        val rawCityW = pText.measureText(state.locationName)
        if (rawCityW > maxCityW && rawCityW > 0f) {
            pText.textSize *= (maxCityW / rawCityW)
        }
        val pillW = (pText.measureText(state.locationName) + 82f).coerceAtMost(availW)
        tmpRect.set(contentLeft, pillTop, contentLeft + pillW, pillTop + pillH)

        pFill.reset()
        pFill.isAntiAlias = true
        pFill.style = Paint.Style.FILL
        pFill.color = Color.argb((74 * glass).roundToInt().coerceIn(48, 96), 255, 255, 255)
        canvas.drawRoundRect(tmpRect, pillH * 0.5f, pillH * 0.5f, pFill)

        pStroke.reset()
        pStroke.isAntiAlias = true
        pStroke.style = Paint.Style.STROKE
        pStroke.strokeWidth = 1.3f
        pStroke.color = Color.argb((125 * glass).roundToInt(), 220, 236, 252)
        canvas.drawRoundRect(tmpRect, pillH * 0.5f, pillH * 0.5f, pStroke)

        drawLocationPinIcon(canvas, tmpRect.left + 30f, tmpRect.centerY(), 11f, Color.parseColor("#E2E8F0"))

        val fmCity = pText.fontMetrics
        val cityBaseline = tmpRect.centerY() - (fmCity.ascent + fmCity.descent) * 0.5f
        canvas.drawText(state.locationName, tmpRect.left + 50f, cityBaseline, pText)
    }

    private fun drawWeatherColumn(
        canvas: Canvas,
        layout: RingGridLayout,
        state: HudTelemetryState,
        fonts: HudFonts,
        animTimeSec: Float,
        includeWeatherScene: Boolean,
        includeWeatherEffects: Boolean
    ) {
        val b = layout.outerBounds
        val colLeft = layout.dividerX + 18f
        val colRight = layout.leftChamberRight - 18f
        val colW = (colRight - colLeft).coerceAtLeast(200f)
        val colCx = (colLeft + colRight) * 0.5f
        val fontScale = state.customization.fontScale.coerceIn(0.85f, 1.15f)

        // 1. Large 3D Weather Glass Orb at top
        draw3DWeatherGlassOrb(canvas, layout, state, animTimeSec, includeWeatherScene, includeWeatherEffects)

        // 2. Temperature + stacked ↑ / ↓ pills
        val tempRowCy = layout.orbCy + layout.orbR + 108f
        val pillW = min(116f, colW * 0.34f)
        val pillH = 40f
        val pillGap = 10f
        val groupGap = 14f

        val tempText = state.currentTempC?.let { "${formatTemp(it, state.useFahrenheit)}°" } ?: "--°"
        pText.reset()
        pText.flags = CRISP_TEXT_FLAGS
        pText.color = Color.WHITE
        pText.textSize = (116f * fontScale).coerceIn(84f, 130f)
        pText.typeface = fonts.chakra
        pText.textAlign = Paint.Align.LEFT
        val maxTempW = (colW - pillW - groupGap - 8f).coerceAtLeast(100f)
        val tW = pText.measureText(tempText)
        if (tW > maxTempW && tW > 0f) {
            pText.textSize *= (maxTempW / tW)
        }
        val finalTempW = pText.measureText(tempText)
        val rowTotalW = finalTempW + groupGap + pillW
        val rowStartX = colCx - rowTotalW * 0.5f

        pText.setShadowLayer(8f, 0f, 3f, Color.argb(120, 0, 0, 0))
        val fmTemp = pText.fontMetrics
        val tempBaseline = tempRowCy - (fmTemp.ascent + fmTemp.descent) * 0.5f
        canvas.drawText(tempText, rowStartX, tempBaseline, pText)
        pText.clearShadowLayer()

        val pillsLeft = rowStartX + finalTempW + groupGap
        val pillsRight = pillsLeft + pillW
        val stackTop = tempRowCy - (pillH * 2f + pillGap) * 0.5f
        val hiText = state.highTempC?.let { "↑ ${formatTemp(it, state.useFahrenheit)}°" } ?: "↑ --"
        val loText = state.lowTempC?.let { "↓ ${formatTemp(it, state.useFahrenheit)}°" } ?: "↓ --"
        drawTintedHiLoPill(
            canvas,
            RectF(pillsLeft, stackTop, pillsRight, stackTop + pillH),
            hiText,
            Color.parseColor("#FF7A70"),
            Color.parseColor("#FCA5A5"),
            fonts
        )
        drawTintedHiLoPill(
            canvas,
            RectF(pillsLeft, stackTop + pillH + pillGap, pillsRight, stackTop + pillH * 2f + pillGap),
            loText,
            Color.parseColor("#34D399"),
            Color.parseColor("#6EE7B7"),
            fonts
        )

        // 3. Location • Condition + subtle droplet badge
        val condLine = "${state.locationName} • ${state.weatherConditionLabel}"
        pText.reset()
        pText.flags = CRISP_TEXT_FLAGS
        pText.color = Color.parseColor("#E6EFF8")
        pText.textSize = (27f * fontScale).coerceIn(20f, 31f)
        pText.typeface = fonts.vietnam
        pText.textAlign = Paint.Align.CENTER
        val cW = pText.measureText(condLine)
        val safeCondW = (colW - 30f).coerceAtLeast(160f)
        if (cW > safeCondW && cW > 0f) {
            pText.textSize *= (safeCondW / cW)
        }
        pText.setShadowLayer(3f, 0f, 1f, Color.argb(110, 0, 0, 0))
        val condBaseline = (tempRowCy + 114f).coerceAtMost(b.bottom - 118f)
        canvas.drawText(condLine, colCx, condBaseline, pText)
        pText.clearShadowLayer()

        // 4. Mandatory Weather Secondary Metrics Row (Wind • Humidity • UV)
        LiquidGlassEffects.drawWeatherSecondaryMetricsRow(
            canvas = canvas,
            centerX = colCx,
            centerY = (condBaseline + 50f).coerceAtMost(b.bottom - 50f),
            maxWidth = (colW - 44f).coerceAtLeast(160f),
            baseTextSize = (22f * fontScale).coerceIn(17f, 25f),
            state = state,
            typeface = fonts.vietnam
        )
    }

    private fun draw3DWeatherGlassOrb(
        canvas: Canvas,
        layout: RingGridLayout,
        state: HudTelemetryState,
        animTimeSec: Float,
        includeWeatherScene: Boolean,
        includeWeatherEffects: Boolean
    ) {
        val cx = layout.orbCx
        val cy = layout.orbCy
        val r = layout.orbR
        val glass = 0.85f

        com.example.graphics.StaticGlassRenderer.drawSoftGlowFillCircle(
            canvas = canvas,
            cx = cx + 2f,
            cy = cy + 8f,
            radius = r,
            color = Color.argb((85 * glass).roundToInt(), 0, 0, 0),
            paint = pGlow,
            blurRadiusPx = 12f
        )

        pFill.reset()
        pFill.isAntiAlias = true
        pFill.style = Paint.Style.FILL
        pFill.shader = MemoryManagementEngine.getOrCreateRadialGradient(
            cx - r * 0.25f, cy - r * 0.28f, r * 1.32f,
            intArrayOf(
                Color.argb((92 * glass).roundToInt(), 215, 236, 255),
                Color.argb((42 * glass).roundToInt(), 110, 145, 185),
                Color.argb((105 * glass).roundToInt(), 195, 228, 255)
            ),
            floatArrayOf(0f, 0.58f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, r, pFill)
        pFill.shader = null

        orbPath.reset()
        orbPath.addCircle(cx, cy, r - 2f, Path.Direction.CW)
        if (includeWeatherScene) {
            tmpRect2.set(cx - r, cy - r, cx + r, cy + r)
            canvas.save()
            canvas.clipPath(orbPath)
            if (includeWeatherEffects) {
                WeatherAnimationEngine.drawAtmosphereBackdrop(
                    canvas = canvas,
                    bounds = tmpRect2,
                    effect = state.weatherEffect,
                    isDay = state.isDay,
                    animTimeSec = animTimeSec,
                    drawStaticPart = false,
                    drawAnimatedPart = true
                )
                WeatherAnimationEngine.drawWeatherParticlesOverlay(
                    canvas = canvas,
                    bounds = tmpRect2,
                    effect = state.weatherEffect,
                    animTimeSec = animTimeSec
                )
            }
            WeatherAnimationEngine.drawWeatherScene(
                canvas = canvas,
                cx = cx,
                cy = cy,
                effect = state.weatherEffect,
                isDay = state.isDay,
                animTimeSec = animTimeSec,
                scaleMultiplier = layout.sceneScale,
                drawEffects = includeWeatherEffects,
                wmoCode = state.weatherCode
            )
            canvas.restore()
        }

        canvas.save()
        canvas.clipPath(orbPath)
        pFill.reset()
        pFill.isAntiAlias = true
        pFill.style = Paint.Style.FILL
        pFill.shader = MemoryManagementEngine.getOrCreateLinearGradient(
            cx - r * 0.65f, cy - r,
            cx + r * 0.3f, cy,
            intArrayOf(
                Color.argb((125 * glass).roundToInt(), 255, 255, 255),
                Color.argb((30 * glass).roundToInt(), 255, 255, 255),
                Color.TRANSPARENT
            ),
            floatArrayOf(0f, 0.45f, 1f),
            Shader.TileMode.CLAMP
        )
        tmpRect.set(cx - r * 0.85f, cy - r * 0.96f, cx + r * 0.72f, cy - r * 0.12f)
        canvas.drawOval(tmpRect, pFill)
        pFill.shader = null
        canvas.restore()

        pStroke.reset()
        pStroke.isAntiAlias = true
        pStroke.style = Paint.Style.STROKE
        pStroke.strokeWidth = 2.4f
        pStroke.shader = MemoryManagementEngine.getOrCreateLinearGradient(
            cx - r, cy - r, cx + r, cy + r,
            intArrayOf(
                Color.argb((235 * glass).roundToInt(), 255, 255, 255),
                Color.argb((130 * glass).roundToInt(), 185, 228, 255),
                Color.argb((90 * glass).roundToInt(), 195, 208, 235),
                Color.argb((210 * glass).roundToInt(), 230, 244, 255)
            ),
            floatArrayOf(0f, 0.34f, 0.68f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, r, pStroke)
        pStroke.shader = null
    }

    private fun drawRightRingGridChamber(
        canvas: Canvas,
        layout: RingGridLayout,
        state: HudTelemetryState,
        fonts: HudFonts,
        animTimeSec: Float
    ) {
        buildGridCardPath(layout, gridCardPath)
        val g = layout.gridBounds
        val glass = 0.85f
        val panelAlpha = (54 + state.panelOpacity * 76f).roundToInt().coerceIn(42, 130)

        pFill.reset()
        pFill.isAntiAlias = true
        pFill.style = Paint.Style.FILL
        pFill.shader = MemoryManagementEngine.getOrCreateLinearGradient(
            g.left, g.top, g.right, g.bottom,
            intArrayOf(
                Color.argb(panelAlpha, 52, 66, 86),
                Color.argb((panelAlpha * 0.88f).roundToInt(), 28, 39, 56)
            ),
            null,
            Shader.TileMode.CLAMP
        )
        canvas.drawPath(gridCardPath, pFill)
        pFill.shader = null

        pStroke.reset()
        pStroke.isAntiAlias = true
        pStroke.style = Paint.Style.STROKE
        pStroke.strokeWidth = 2.0f
        pStroke.shader = MemoryManagementEngine.getOrCreateLinearGradient(
            g.left, g.top, g.right, g.bottom,
            intArrayOf(
                Color.argb((190 * glass).roundToInt(), 255, 255, 255),
                Color.argb((130 * glass).roundToInt(), 165, 220, 255),
                Color.argb((95 * glass).roundToInt(), 195, 215, 242),
                Color.argb((160 * glass).roundToInt(), 190, 175, 255)
            ),
            floatArrayOf(0f, 0.35f, 0.70f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawPath(gridCardPath, pStroke)
        pStroke.shader = null

        val enabledTabs = buildList {
            if (state.customization.showBatteryTab) add(0)
            if (state.customization.showTempTab) add(1)
            if (state.customization.showRamTab) add(2)
            if (state.customization.showStorageTab) add(3)
        }
        if (enabledTabs.isEmpty()) return

        val padLeft = 36f
        val padRight = 24f
        val padY = 28f
        val innerLeft = g.left + padLeft
        val innerRight = g.right - padRight
        val innerTop = g.top + padY
        val innerBot = g.bottom - padY
        val availW = (innerRight - innerLeft).coerceAtLeast(360f)
        val availH = (innerBot - innerTop).coerceAtLeast(360f)

        val cols = if (enabledTabs.size == 1) 1 else 2
        val rows = if (enabledTabs.size <= 2) 1 else 2
        val cellW = availW / cols.toFloat()
        val cellH = availH / rows.toFloat()
        val ringR = min(cellW * 0.305f, cellH * 0.315f).coerceIn(68f, 108f)

        enabledTabs.forEachIndexed { idx, tabKind ->
            val col = idx % cols
            val row = idx / cols
            val cellLeft = innerLeft + col * cellW
            val cellTop = innerTop + row * cellH
            val cx = cellLeft + cellW * 0.5f
            val ringCy = cellTop + cellH * 0.405f
            val labelY = ringCy + ringR + 42f
            val maxCellW = cellW - 10f

            when (tabKind) {
                0 -> {
                    val accent = HudTelemetryMetrics.resolveBatteryColorArgb(state.batteryPercent)
                    val hi = HudTelemetryMetrics.resolveBatteryHighlightArgb(state.batteryPercent)
                    drawRingCell(
                        canvas = canvas,
                        cx = cx,
                        ringCy = ringCy,
                        ringR = ringR,
                        labelY = labelY,
                        maxRowW = maxCellW,
                        ratio = (state.batteryPercent / 100f).coerceIn(0f, 1f),
                        accent = accent,
                        highlight = hi,
                        valueText = "${state.batteryPercent}%",
                        titleText = "PIN",
                        specText = if (state.isCharging) "Đang sạc" else null,
                        specColor = hi,
                        state = state,
                        fonts = fonts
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
                    drawRingCell(
                        canvas = canvas,
                        cx = cx,
                        ringCy = ringCy,
                        ringR = ringR,
                        labelY = labelY,
                        maxRowW = maxCellW,
                        ratio = (tempC / 50f).coerceIn(0.06f, 1f),
                        accent = accent,
                        highlight = hi,
                        valueText = tempVal,
                        titleText = "NHIỆT ĐỘ",
                        specText = status,
                        specColor = hi,
                        state = state,
                        fonts = fonts
                    ) { icx, icy -> drawThermometerOutlineIcon(canvas, icx, icy, accent) }
                }
                2 -> {
                    val purple = Color.parseColor("#B967FF")
                    val purpleHi = Color.parseColor("#E9B8FF")
                    val ramSpec = HudTelemetryMetrics.formatCapacityRatio(state.ramUsedGb, state.ramTotalGb)
                    drawRingCell(
                        canvas = canvas,
                        cx = cx,
                        ringCy = ringCy,
                        ringR = ringR,
                        labelY = labelY,
                        maxRowW = maxCellW,
                        ratio = (state.ramUsedPercent / 100f).coerceIn(0f, 1f),
                        accent = purple,
                        highlight = purpleHi,
                        valueText = "${state.ramUsedPercent}%",
                        titleText = "RAM",
                        specText = ramSpec,
                        specColor = Color.parseColor("#F4E5FF"),
                        state = state,
                        fonts = fonts
                    ) { icx, icy -> drawCpuOutlineIcon(canvas, icx, icy, purple) }
                }
                3 -> {
                    val cyan = Color.parseColor("#24CEFF")
                    val cyanHi = Color.parseColor("#9EF0FF")
                    val storageSpec = HudTelemetryMetrics.formatCapacityRatio(state.storageUsedGb, state.storageTotalGb)
                    drawRingCell(
                        canvas = canvas,
                        cx = cx,
                        ringCy = ringCy,
                        ringR = ringR,
                        labelY = labelY,
                        maxRowW = maxCellW,
                        ratio = (state.storageUsedPercent / 100f).coerceIn(0f, 1f),
                        accent = cyan,
                        highlight = cyanHi,
                        valueText = "${state.storageUsedPercent}%",
                        titleText = "BỘ NHỚ",
                        specText = storageSpec,
                        specColor = Color.parseColor("#DCF9FF"),
                        state = state,
                        fonts = fonts
                    ) { icx, icy -> drawStorageOutlineIcon(canvas, icx, icy, cyan) }
                }
            }
        }
    }

    private inline fun drawRingCell(
        canvas: Canvas,
        cx: Float,
        ringCy: Float,
        ringR: Float,
        labelY: Float,
        maxRowW: Float,
        ratio: Float,
        accent: Int,
        highlight: Int,
        valueText: String,
        titleText: String,
        specText: String?,
        specColor: Int,
        state: HudTelemetryState,
        fonts: HudFonts,
        drawIcon: (cx: Float, cy: Float) -> Unit
    ) {
        val glass = 0.85f
        val fontScale = state.customization.fontScale.coerceIn(0.85f, 1.15f)
        val strokeW = (ringR * 0.145f).coerceIn(10f, 15f)

        // 1. Recessed translucent ring interior
        pFill.reset()
        pFill.isAntiAlias = true
        pFill.style = Paint.Style.FILL
        pFill.shader = MemoryManagementEngine.getOrCreateRadialGradient(
            cx, ringCy - ringR * 0.18f, ringR * 1.15f,
            intArrayOf(
                Color.argb(140, 20, 30, 44),
                Color.argb(165, 10, 16, 26)
            ),
            null,
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, ringCy, ringR, pFill)
        pFill.shader = null

        // 2. Inactive recessed track ring
        pStroke.reset()
        pStroke.isAntiAlias = true
        pStroke.style = Paint.Style.STROKE
        pStroke.strokeWidth = strokeW
        pStroke.color = HudTelemetryMetrics.withAlpha(accent, 42)
        canvas.drawCircle(cx, ringCy, ringR, pStroke)

        // 3. Glowing neon arc sweep
        val sweep = (ratio.coerceIn(0.05f, 1f) * 360f)
        tmpRect.set(cx - ringR, ringCy - ringR, cx + ringR, ringCy + ringR)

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

        // 4. Icon in upper half + value text in lower half inside ring
        drawIcon(cx, ringCy - ringR * 0.28f)

        pText.reset()
        pText.flags = CRISP_TEXT_FLAGS
        pText.color = Color.WHITE
        pText.textSize = (ringR * 0.40f * fontScale).coerceIn(26f, 40f)
        pText.typeface = fonts.chakra
        pText.textAlign = Paint.Align.CENTER
        val maxValW = ringR * 1.48f
        val vw = pText.measureText(valueText)
        if (vw > maxValW && vw > 0f) {
            pText.textSize *= (maxValW / vw)
        }
        pText.setShadowLayer(6f, 0f, 1.5f, Color.argb(175, 0, 0, 0))
        val fmVal = pText.fontMetrics
        val valBaseline = ringCy + ringR * 0.30f - (fmVal.ascent + fmVal.descent) * 0.5f
        canvas.drawText(valueText, cx, valBaseline, pText)

        // 5. Single-line centered Title + Tab-colored Spec Pill underneath ring
        val specVal = specText?.takeIf { it.isNotBlank() }
        val rowCy = labelY

        pText.reset()
        pText.flags = CRISP_TEXT_FLAGS
        pText.textSize = (23f * fontScale).coerceIn(17.5f, 26f)
        pText.typeface = fonts.chakra
        pText.textAlign = Paint.Align.LEFT
        pText.letterSpacing = 0.03f

        val pillPadX = 20f
        val gap = if (specVal != null) 9f else 0f
        val rawTitleW = pText.measureText(titleText)
        val rawSpecW = if (specVal != null) pText.measureText(specVal) + pillPadX else 0f
        val rawTotalW = rawTitleW + gap + rawSpecW
        if (rawTotalW > maxRowW && rawTotalW > 0f) {
            val shrink = ((maxRowW - gap - (if (specVal != null) pillPadX else 0f)) /
                (rawTitleW + if (specVal != null) pText.measureText(specVal) else 0f)).coerceIn(0.62f, 1f)
            pText.textSize *= shrink
        }

        val titleW = pText.measureText(titleText)
        val specTextW = if (specVal != null) pText.measureText(specVal) else 0f
        val pillW = if (specVal != null) (specTextW + pillPadX).coerceAtMost(maxRowW - titleW - gap) else 0f
        val totalLineW = titleW + gap + pillW
        val lineStartX = cx - totalLineW * 0.5f

        val fmRow = pText.fontMetrics
        val rowBaseline = rowCy - (fmRow.ascent + fmRow.descent) * 0.5f

        pText.color = Color.parseColor("#E4E8EE")
        pText.setShadowLayer(3.5f, 0f, 1.2f, Color.argb(135, 0, 0, 0))
        canvas.drawText(titleText, lineStartX, rowBaseline, pText)

        if (specVal != null) {
            val pillLeft = lineStartX + titleW + gap
            val pillH = 34f
            val pillR = pillH * 0.5f
            tmpRect.set(pillLeft, rowCy - pillH * 0.5f, pillLeft + pillW, rowCy + pillH * 0.5f)

            pFill.reset()
            pFill.isAntiAlias = true
            pFill.style = Paint.Style.FILL
            pFill.shader = MemoryManagementEngine.getOrCreateLinearGradient(
                tmpRect.left, tmpRect.top, tmpRect.right, tmpRect.bottom,
                intArrayOf(
                    HudTelemetryMetrics.withAlpha(accent, (74 * glass).roundToInt().coerceIn(44, 94)),
                    HudTelemetryMetrics.withAlpha(accent, (48 * glass).roundToInt().coerceIn(28, 68))
                ),
                null,
                Shader.TileMode.CLAMP
            )
            canvas.drawRoundRect(tmpRect, pillR, pillR, pFill)
            pFill.shader = null

            pStroke.reset()
            pStroke.isAntiAlias = true
            pStroke.style = Paint.Style.STROKE
            pStroke.strokeWidth = 1.4f
            pStroke.color = HudTelemetryMetrics.withAlpha(highlight, (165 * glass).roundToInt())
            canvas.drawRoundRect(tmpRect, pillR, pillR, pStroke)

            pText.color = specColor
            pText.textAlign = Paint.Align.CENTER
            pText.setShadowLayer(2.5f, 0f, 1f, Color.argb(150, 0, 0, 0))
            canvas.drawText(specVal, tmpRect.centerX(), rowBaseline, pText)
        }
        pText.clearShadowLayer()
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
        pFill.color = HudTelemetryMetrics.withAlpha(accent, 48)
        canvas.drawRoundRect(rect, r, r, pFill)

        pStroke.reset()
        pStroke.isAntiAlias = true
        pStroke.style = Paint.Style.STROKE
        pStroke.strokeWidth = 1.4f
        pStroke.color = HudTelemetryMetrics.withAlpha(accent, 145)
        canvas.drawRoundRect(rect, r, r, pStroke)

        pText.reset()
        pText.flags = CRISP_TEXT_FLAGS
        pText.color = textColor
        pText.textSize = 23f
        pText.typeface = fonts.chakra
        pText.textAlign = Paint.Align.CENTER
        pText.setShadowLayer(2f, 0f, 1f, Color.argb(120, 0, 0, 0))
        val fm = pText.fontMetrics
        val baseline = rect.centerY() - (fm.ascent + fm.descent) * 0.5f
        canvas.drawText(text, rect.centerX(), baseline, pText)
        pText.clearShadowLayer()
    }

    private fun drawHorizontalSpecularStreak(canvas: Canvas, cx: Float, y: Float, width: Float, color: Int, glass: Float) {
        pGlow.reset()
        pGlow.isAntiAlias = true
        pGlow.style = Paint.Style.STROKE
        pGlow.strokeWidth = 4.5f
        pGlow.shader = MemoryManagementEngine.getOrCreateLinearGradient(
            cx - width * 0.5f, y, cx + width * 0.5f, y,
            intArrayOf(
                Color.TRANSPARENT,
                HudTelemetryMetrics.withAlpha(color, (160 * glass).roundToInt()),
                Color.argb((220 * glass).roundToInt(), 255, 255, 255),
                HudTelemetryMetrics.withAlpha(color, (160 * glass).roundToInt()),
                Color.TRANSPARENT
            ),
            floatArrayOf(0f, 0.28f, 0.5f, 0.72f, 1f),
            Shader.TileMode.CLAMP
        )
        val prevW = pGlow.strokeWidth
        pGlow.strokeWidth = prevW + 5f
        pGlow.alpha = 95
        canvas.drawLine(cx - width * 0.5f, y, cx + width * 0.5f, y, pGlow)
        pGlow.strokeWidth = prevW
        pGlow.alpha = 210
        canvas.drawLine(cx - width * 0.5f, y, cx + width * 0.5f, y, pGlow)
        pGlow.alpha = 255
        pGlow.shader = null
    }

    private fun drawVerticalSpecularStreak(canvas: Canvas, x: Float, cy: Float, height: Float, color: Int, glass: Float) {
        pGlow.reset()
        pGlow.isAntiAlias = true
        pGlow.style = Paint.Style.STROKE
        pGlow.strokeWidth = 4.5f
        pGlow.shader = MemoryManagementEngine.getOrCreateLinearGradient(
            x, cy - height * 0.5f, x, cy + height * 0.5f,
            intArrayOf(
                Color.TRANSPARENT,
                HudTelemetryMetrics.withAlpha(color, (150 * glass).roundToInt()),
                Color.argb((215 * glass).roundToInt(), 255, 255, 255),
                HudTelemetryMetrics.withAlpha(color, (150 * glass).roundToInt()),
                Color.TRANSPARENT
            ),
            floatArrayOf(0f, 0.28f, 0.5f, 0.72f, 1f),
            Shader.TileMode.CLAMP
        )
        val prevW = pGlow.strokeWidth
        pGlow.strokeWidth = prevW + 5f
        pGlow.alpha = 95
        canvas.drawLine(x, cy - height * 0.5f, x, cy + height * 0.5f, pGlow)
        pGlow.strokeWidth = prevW
        pGlow.alpha = 210
        canvas.drawLine(x, cy - height * 0.5f, x, cy + height * 0.5f, pGlow)
        pGlow.alpha = 255
        pGlow.shader = null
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
        val radius = 28f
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
        canvas.drawRoundRect(tmpRect2, 2.4f, 2.4f, pFill)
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
        pStroke.strokeWidth = 2.5f
        pStroke.color = color
        pStroke.setShadowLayer(6f, 0f, 0f, HudTelemetryMetrics.withAlpha(color, 175))
        tmpRect.set(cx - 4.5f, cy - 16f, cx + 4.5f, cy + 4f)
        canvas.drawRoundRect(tmpRect, 4.5f, 4.5f, pStroke)
        canvas.drawCircle(cx, cy + 10f, 7.5f, pStroke)

        pFill.reset()
        pFill.isAntiAlias = true
        pFill.color = color
        canvas.drawCircle(cx, cy + 10f, 4.2f, pFill)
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
            val off = i * 6.2f
            canvas.drawLine(cx + off, cy - half - 5f, cx + off, cy - half, pStroke)
            canvas.drawLine(cx + off, cy + half, cx + off, cy + half + 5f, pStroke)
            canvas.drawLine(cx - half - 5f, cy + off, cx - half, cy + off, pStroke)
            canvas.drawLine(cx + half, cy + off, cx + half + 5f, cy + off, pStroke)
        }
        tmpRect.set(cx - half, cy - half, cx + half, cy + half)
        canvas.drawRoundRect(tmpRect, 4f, 4f, pStroke)
        tmpRect.set(cx - 5f, cy - 5f, cx + 5f, cy + 5f)
        canvas.drawRoundRect(tmpRect, 2f, 2f, pStroke)
        pStroke.clearShadowLayer()
    }

    private fun drawStorageOutlineIcon(canvas: Canvas, cx: Float, cy: Float, color: Int) {
        pStroke.reset()
        pStroke.isAntiAlias = true
        pStroke.style = Paint.Style.STROKE
        pStroke.strokeWidth = 2.5f
        pStroke.color = color
        pStroke.setShadowLayer(6f, 0f, 0f, HudTelemetryMetrics.withAlpha(color, 175))
        tmpPath.reset()
        tmpPath.moveTo(cx - 11f, cy - 11f)
        tmpPath.lineTo(cx + 11f, cy - 11f)
        tmpPath.lineTo(cx + 16f, cy + 2f)
        tmpPath.lineTo(cx + 16f, cy + 12f)
        tmpPath.lineTo(cx - 16f, cy + 12f)
        tmpPath.lineTo(cx - 16f, cy + 2f)
        tmpPath.close()
        canvas.drawPath(tmpPath, pStroke)
        canvas.drawLine(cx - 13f, cy + 3f, cx + 13f, cy + 3f, pStroke)
        pStroke.clearShadowLayer()
    }

    private fun formatTemp(tempC: Int, useFahrenheit: Boolean): Int {
        return if (useFahrenheit) ((tempC * 9f / 5f) + 32f).roundToInt() else tempC
    }
}
