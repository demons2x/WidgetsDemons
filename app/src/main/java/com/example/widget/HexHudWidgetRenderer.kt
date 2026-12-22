package com.example.widget

import com.example.graphics.MemoryManagementEngine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PaintFlagsDrawFilter
import android.graphics.Path
import android.graphics.PointF
import android.graphics.RectF
import android.graphics.Shader
import com.example.model.ClockStyle
import com.example.model.HudTelemetryMetrics
import com.example.model.HudTelemetryState
import com.example.weather.HtcWeatherAssets
import com.example.weather.WeatherAnimationEngine
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Renders the 6th widget style ([com.example.model.WidgetPresetStyle.HEX_GLASS_5X2]):
 * A chamfered stepped Liquid Glass upper chamber (Flip Clock + Date/Lunar/Location +
 * Weather glass sub-card with animated scene & borderless ↑↓ temp pills) paired with
 * 4 compact hexagonal neon hardware monitor tabs (Pin, Nhiệt độ, RAM, Bộ nhớ) resting
 * on a bottom Liquid Glass dock shelf.
 */
object HexHudWidgetRenderer {

    private const val DEFAULT_LOGICAL_W = 1935f
    private const val BASE_H = 780f
    private const val CLOCK_COLON_GAP = 34f

    private data class HexLayoutMetrics(
        val logicalW: Float,
        val frameLeft: Float,
        val frameTop: Float,
        val frameRight: Float,
        val frameBottom: Float,
        val clockLeft: Float,
        val clockTop: Float,
        val tileW: Float,
        val tileH: Float,
        val clockRight: Float,
        val topStepLeftX: Float,
        val topStepRightX: Float,
        val weatherWingTop: Float,
        val weatherWingBot: Float,
        val leftWingBot: Float,
        val botStepLeftX: Float,
        val botStepRightX: Float,
        val subCardRect: RectF,
        val hexR: Float,
        val hexCy: Float,
        val hexTop: Float,
        val hexBottom: Float,
        val shelfTop: Float,
        val shelfBottom: Float,
        val sceneScale: Float
    )

    private data class WeatherReadoutMetrics(
        val weatherScale: Float,
        val mainTempText: String,
        val unitLabel: String,
        val highText: String,
        val lowText: String,
        val tempPaint: Paint,
        val unitPaint: Paint,
        val hiLoPaint: Paint,
        val tempX: Float,
        val unitX: Float,
        val tempBaselineY: Float,
        val readoutCenterY: Float,
        val boxRect: RectF,
        val padX: Float,
        val arrowColW: Float,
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
    private val chamberPath = Path()
    private val tileRect = RectF()
    private val tilePath = Path()
    private val flipTopRect = RectF()
    private val flipBotRect = RectF()
    private val flipDigitPath = Path()
    private val pFlipTop = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pFlipBot = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pFlipText = Paint(Paint.ANTI_ALIAS_FLAG)
    private val outerClipBounds = RectF()

    private val timeFormatThreadLocal = object : ThreadLocal<SimpleDateFormat>() {
        override fun initialValue(): SimpleDateFormat = SimpleDateFormat("HH:mm", Locale.US)
    }

    private var cachedRefreshMillis: Long = -1L
    private var cachedRefreshTimeLabel: String = "Làm mới"

    private fun computeLogicalWidth(width: Float, height: Float): Float {
        if (height <= 0f) return DEFAULT_LOGICAL_W
        return (BASE_H * (width / height)).coerceIn(1210f, 2400f)
    }

    private fun computeLayoutMetrics(logicalW: Float, state: HudTelemetryState): HexLayoutMetrics {
        val spacing = state.customization.spacingScale.coerceIn(0.85f, 1.15f)
        val frameLeft = 8f
        val frameRight = logicalW - 8f
        val maxChamberH = (BASE_H - 12f) * 0.96f
        val chamberH = min(maxChamberH, logicalW / 2.42f).coerceAtLeast(620f)
        val frameTop = (BASE_H - chamberH) * 0.5f
        val frameBottom = frameTop + chamberH
        val innerW = (frameRight - frameLeft - 36f).coerceAtLeast(980f)
        val innerH = (frameBottom - frameTop - 28f).coerceAtLeast(560f)

        // Compact bottom 4 hexagons (slightly shrunk from reference to keep layout airy & harmonious)
        val hexR = (innerH * 0.168f).coerceIn(104f, 126f)
        val hexBottom = frameBottom - 16f
        val hexCy = hexBottom - hexR
        val hexTop = hexCy - hexR

        val shelfTop = hexCy + hexR * 0.08f
        val shelfBottom = frameBottom - 2f

        // Expanded upper Flip Clock & Weather wing filling the space freed by compact hexagons
        val clockLeft = frameLeft + 34f * spacing
        val clockTop = frameTop + 22f
        val leftWingBot = (hexTop - 10f).coerceAtMost(hexCy - 22f)
        val availClockH = (leftWingBot - clockTop - 122f).coerceIn(248f, 332f)
        val tileH = availClockH
        val tileW = (innerW * 0.204f).coerceIn(230f, 394f)
        val clockRight = clockLeft + tileW * 2f + CLOCK_COLON_GAP

        // Exact mirror-symmetric top & bottom stepped chamfer curves
        val stepDy = (innerH * 0.068f).coerceIn(44f, 54f)
        val stepDx = (stepDy * 1.14f).coerceIn(50f, 64f)
        val topStepLeftX = clockRight + 24f
        val topStepRightX = (topStepLeftX + stepDx).coerceAtMost(frameRight - 460f)
        val botStepLeftX = topStepLeftX
        val botStepRightX = topStepRightX
        val weatherWingTop = frameTop + stepDy
        val weatherWingBot = (leftWingBot - stepDy).coerceAtLeast(weatherWingTop + 240f)

        val subLeft = (topStepRightX + 16f).coerceAtLeast(clockRight + 80f)
        val subRight = frameRight - 16f
        val subTop = weatherWingTop + 13f
        val subBot = weatherWingBot - 13f
        val subCardRect = RectF(subLeft, subTop, subRight, subBot)

        val sceneScale = 1.84f * (subCardRect.height() / 352f).coerceIn(0.86f, 1.10f)

        return HexLayoutMetrics(
            logicalW = logicalW,
            frameLeft = frameLeft,
            frameTop = frameTop,
            frameRight = frameRight,
            frameBottom = frameBottom,
            clockLeft = clockLeft,
            clockTop = clockTop,
            tileW = tileW,
            tileH = tileH,
            clockRight = clockRight,
            topStepLeftX = topStepLeftX,
            topStepRightX = topStepRightX,
            weatherWingTop = weatherWingTop,
            weatherWingBot = weatherWingBot,
            leftWingBot = leftWingBot,
            botStepLeftX = botStepLeftX,
            botStepRightX = botStepRightX,
            subCardRect = subCardRect,
            hexR = hexR,
            hexCy = hexCy,
            hexTop = hexTop,
            hexBottom = hexBottom,
            shelfTop = shelfTop,
            shelfBottom = shelfBottom,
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
        val fonts = HudFonts.load(context)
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
        val layout = computeLayoutMetrics(logicalW, state)
        val scale = min(w / logicalW, h / BASE_H)
        val offsetX = (w - logicalW * scale) * 0.5f
        val offsetY = (h - BASE_H * scale) * 0.5f

        val m = computeWeatherReadoutMetrics(state, fonts, layout)
        val sub = layout.subCardRect
        tmpPath.reset()
        tmpPath.addRoundRect(sub, 26f, 26f, Path.Direction.CW)
        outerClipBounds.set(
            sub.left,
            sub.top,
            (m.tempX - 2f).coerceAtLeast(sub.left + 160f),
            sub.bottom
        )

        canvas.save()
        canvas.translate(offsetX, offsetY)
        canvas.scale(scale, scale)
        canvas.clipPath(tmpPath)
        if (state.customization.showWeatherSection) {
            WeatherAnimationEngine.drawWidgetAnimatedWeatherLayer(
                canvas = canvas,
                bounds = outerClipBounds,
                sceneCx = m.sceneCx,
                sceneCy = m.sceneCy,
                effect = state.weatherEffect,
                isDay = state.isDay,
                loopProgress = loopProgress,
                scaleMultiplier = m.sceneScale,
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
        val fonts = HudFonts.load(context)
        val logicalW = computeLogicalWidth(widthPx.toFloat(), heightPx.toFloat())
        val layout = computeLayoutMetrics(logicalW, state)
        val m = computeWeatherReadoutMetrics(state, fonts, layout)
        return (m.sceneCx / 4f).roundToInt() * 4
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
        val layout = computeLayoutMetrics(logicalW, state)
        val scale = min(width / logicalW, height / BASE_H)
        val offsetX = (width - logicalW * scale) * 0.5f
        val offsetY = (height - BASE_H * scale) * 0.5f

        canvas.save()
        canvas.translate(offsetX, offsetY)
        canvas.scale(scale, scale)

        val renderAnimatedFx = includeWeatherLayer && includeWeatherEffects
        val effectiveTime = if (renderAnimatedFx) animTimeSec else 0f

        // 1. Stepped Chamfered Upper Liquid Glass Chamber
        val chamberOutline = drawSteppedUpperChamber(
            canvas = canvas,
            layout = layout,
            state = state,
            animTimeSec = 0f,
            includeAnimatedSky = false
        )

        // 2. Flip Clock (or configured ClockStyle)
        drawFlipClock(canvas, layout, state, fonts, 0f, clockFlipProgress)

        // 3. Date, Lunar & Location under Flip Clock
        drawDateLunarAndLocation(canvas, layout, state, fonts)

        // 4. Right Weather Wing Sub-Card + Clipped Effects (under icon/temp/pills) + Weather Scene + Temp
        if (state.customization.showWeatherSection) {
            canvas.save()
            canvas.clipPath(chamberOutline)
            drawWeatherWing(
                canvas = canvas,
                layout = layout,
                state = state,
                fonts = fonts,
                animTimeSec = effectiveTime,
                includeWeatherScene = includeWeatherLayer,
                includeWeatherEffects = renderAnimatedFx
            )
            canvas.restore()
        } else {
            drawWeatherRefreshPill(canvas, layout.frameRight - 14f, layout.frameTop + 6f, state, fonts)
        }

        // 5. Bottom Liquid Glass Dock Shelf & 4 Compact Hexagonal System Monitor Modules
        drawBottomHexModules(canvas, layout, state, fonts, 0f)

        canvas.restore()
        canvas.drawFilter = prevFilter
    }

    private fun buildSteppedChamberPath(layout: HexLayoutMetrics, outPath: Path, outerCornerRadius: Float) {
        val pts = listOf(
            PointF(layout.frameLeft, layout.frameTop),
            PointF(layout.topStepLeftX, layout.frameTop),
            PointF(layout.topStepRightX, layout.weatherWingTop),
            PointF(layout.frameRight, layout.weatherWingTop),
            PointF(layout.frameRight, layout.weatherWingBot),
            PointF(layout.botStepRightX, layout.weatherWingBot),
            PointF(layout.botStepLeftX, layout.leftWingBot),
            PointF(layout.frameLeft, layout.leftWingBot)
        )
        val r = outerCornerRadius.coerceAtLeast(0f)
        val radii = floatArrayOf(r, 26f, 26f, r, r, 26f, 26f, r)
        buildRoundedPolygonPath(pts, radii, outPath)
    }

    private fun buildRoundedPolygonPath(
        points: List<PointF>,
        radii: FloatArray,
        outPath: Path
    ) {
        outPath.reset()
        val n = points.size
        if (n < 3) return
        for (i in 0 until n) {
            val prev = points[(i - 1 + n) % n]
            val curr = points[i]
            val next = points[(i + 1) % n]
            val r = radii[i % radii.size]

            val dx1 = prev.x - curr.x
            val dy1 = prev.y - curr.y
            val len1 = hypot(dx1, dy1).coerceAtLeast(1f)
            val d1 = min(r, len1 * 0.45f)

            val dx2 = next.x - curr.x
            val dy2 = next.y - curr.y
            val len2 = hypot(dx2, dy2).coerceAtLeast(1f)
            val d2 = min(r, len2 * 0.45f)

            val pStartX = curr.x + dx1 / len1 * d1
            val pStartY = curr.y + dy1 / len1 * d1
            val pEndX = curr.x + dx2 / len2 * d2
            val pEndY = curr.y + dy2 / len2 * d2

            if (i == 0) {
                outPath.moveTo(pStartX, pStartY)
            } else {
                outPath.lineTo(pStartX, pStartY)
            }
            outPath.quadTo(curr.x, curr.y, pEndX, pEndY)
        }
        outPath.close()
    }

    private fun drawSteppedUpperChamber(
        canvas: Canvas,
        layout: HexLayoutMetrics,
        state: HudTelemetryState,
        animTimeSec: Float,
        includeAnimatedSky: Boolean
    ): Path {
        val outerCorner = com.example.model.WidgetCornerRadius.toLogicalRadius(
            cornerRadiusDp = state.customization.widgetCornerRadiusDp,
            logicalHeight = BASE_H
        )
        buildSteppedChamberPath(layout, chamberPath, outerCorner)
        val outerBounds = RectF(layout.frameLeft, layout.frameTop, layout.frameRight, layout.leftWingBot)

        val customBg = state.customization.backgroundTintArgb
        val isCustomBg = customBg != 0xFF0A1220.toInt()
        val topShell = if (isCustomBg) customBg else Color.rgb(255, 255, 255)
        val botShell = if (isCustomBg) {
            HudTelemetryMetrics.lerpRgb(customBg, Color.BLACK, 0.28f)
        } else {
            Color.rgb(245, 247, 251)
        }

        LiquidGlassEffects.drawLiquidGlassChamber(
            canvas = canvas,
            path = chamberPath,
            bounds = outerBounds,
            baseTopColor = topShell,
            baseBottomColor = botShell,
            accentColor = state.customization.accentColorArgb,
            opacity = state.panelOpacity,
            animTimeSec = animTimeSec,
            cornerBevelWidth = 1.4f,
            isOuterShell = true
        )

        canvas.save()
        canvas.clipPath(chamberPath)
        WeatherAnimationEngine.drawAtmosphereBackdrop(
            canvas = canvas,
            bounds = outerBounds,
            effect = state.weatherEffect,
            isDay = state.isDay,
            animTimeSec = animTimeSec,
            drawStaticPart = true,
            drawAnimatedPart = includeAnimatedSky
        )
        canvas.restore()

        return chamberPath
    }

    private fun drawFlipClock(
        canvas: Canvas,
        layout: HexLayoutMetrics,
        state: HudTelemetryState,
        fonts: HudFonts,
        animTimeSec: Float,
        clockFlipProgress: Float
    ) {
        val tileW = layout.tileW
        val tileH = layout.tileH
        val hourPair = state.hourText.padStart(2, '0').take(2)
        val minutePair = state.minuteText.padStart(2, '0').take(2)
        val oldHourPair = state.prevHourText.ifBlank { hourPair }.padStart(2, '0').take(2)
        val oldMinutePair = state.prevMinuteText.ifBlank { minutePair }.padStart(2, '0').take(2)

        val x1 = layout.clockLeft
        val topY = layout.clockTop
        val colonX = x1 + tileW + CLOCK_COLON_GAP * 0.5f
        val x2 = x1 + tileW + CLOCK_COLON_GAP

        if (state.customization.clockStyle == ClockStyle.DIGITAL) {
            val timeStr = if (state.customization.showSeconds) {
                "$hourPair:$minutePair:${state.second.toString().padStart(2, '0')}"
            } else {
                "$hourPair:$minutePair"
            }
            val glassRect = RectF(x1, topY, x2 + tileW, topY + tileH)
            val glassPath = Path().apply { addRoundRect(glassRect, 26f, 26f, Path.Direction.CW) }
            LiquidGlassEffects.drawGlassTileSurface(
                canvas = canvas,
                rect = glassRect,
                cornerRadius = 26f,
                animTimeSec = animTimeSec
            )
            val digitPaint = Paint(CRISP_TEXT_FLAGS).apply {
                color = Color.WHITE
                textSize = tileH * 0.56f * state.customization.fontScale.coerceIn(0.85f, 1.15f)
                typeface = fonts.orbitron
                textAlign = Paint.Align.CENTER
                setShadowLayer(10f, 0f, 3f, Color.argb(120, 0, 0, 0))
            }
            val maxW = glassRect.width() * 0.88f
            val measured = digitPaint.measureText(timeStr)
            if (measured > maxW && measured > 0f) {
                digitPaint.textSize *= (maxW / measured)
            }
            val fm = digitPaint.fontMetrics
            val baseline = glassRect.centerY() - (fm.ascent + fm.descent) * 0.5f
            canvas.save()
            canvas.clipPath(glassPath)
            canvas.drawText(timeStr, glassRect.centerX(), baseline, digitPaint)
            canvas.restore()
            return
        }

        val effectiveProgress = if (state.customization.clockStyle == ClockStyle.HTC_FLIP) 1f else clockFlipProgress
        drawFlipTile(canvas, x1, topY, tileW, tileH, oldHourPair, hourPair, effectiveProgress, fonts, state, animTimeSec)
        drawFlipColon(canvas, colonX, topY + tileH * 0.5f)
        drawFlipTile(canvas, x2, topY, tileW, tileH, oldMinutePair, minutePair, effectiveProgress, fonts, state, animTimeSec)

        if (state.customization.showSeconds) {
            val secStr = state.second.toString().padStart(2, '0')
            val secPaint = Paint(CRISP_TEXT_FLAGS).apply {
                color = Color.WHITE
                textSize = 24f
                typeface = fonts.orbitron
                textAlign = Paint.Align.RIGHT
                setShadowLayer(4f, 0f, 1f, Color.argb(120, 0, 0, 0))
            }
            canvas.drawText(":$secStr", x2 + tileW - 14f, topY + tileH - 12f, secPaint)
        }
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
        tileRect.set(x, y, x + w, y + h)
        val radius = 24f
        val midY = y + h * 0.5f

        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            tmpPath.reset()
            tmpPath.addRoundRect(tileRect, radius, radius, Path.Direction.CW)
            canvas.save()
            canvas.clipOutPath(tmpPath)
            canvas.translate(1.5f, 3.5f)
            com.example.graphics.StaticGlassRenderer.drawSoftGlowRoundRect(
                canvas = canvas,
                rect = tileRect,
                cornerRadius = radius,
                baseStrokeWidth = 4f,
                color = Color.argb(45, 0, 0, 0),
                paint = pGlow,
                blurRadiusPx = 7f
            )
            canvas.restore()
        }

        tilePath.reset()
        tilePath.addRoundRect(tileRect, radius, radius, Path.Direction.CW)
        val p = flipProgress.coerceIn(0f, 1f)
        val isAnimating = oldText != newText && p < 0.999f

        if (!isAnimating) {
            drawFlipTileCardFace(canvas, tileRect, tilePath, radius, newText, fonts, state, animTimeSec)
        } else {
            canvas.save()
            canvas.clipRect(x - 4f, y - 4f, x + w + 4f, midY)
            drawFlipTileCardFace(canvas, tileRect, tilePath, radius, oldText, fonts, state, animTimeSec)
            canvas.restore()

            canvas.save()
            canvas.clipRect(x - 4f, midY, x + w + 4f, y + h + 4f)
            drawFlipTileCardFace(canvas, tileRect, tilePath, radius, newText, fonts, state, animTimeSec)
            canvas.restore()

            val cx = x + w * 0.5f
            if (p < 0.5f) {
                val k = (p / 0.5f).coerceIn(0f, 1f)
                val cosVal = cos(k * PI * 0.5).toFloat().coerceAtLeast(0.02f)
                val perspectiveW = 1f + 0.045f * sin(k * PI).toFloat()

                canvas.save()
                canvas.clipRect(x - 16f, midY, x + w + 16f, y + h + 16f)
                canvas.scale(perspectiveW, cosVal, cx, midY)
                drawFlipTileCardFace(canvas, tileRect, tilePath, radius, oldText, fonts, state, animTimeSec)

                val shadeAlpha = (k * 85f).roundToInt().coerceIn(0, 95)
                pFill.reset()
                pFill.color = Color.argb(shadeAlpha, 0, 0, 0)
                canvas.save()
                canvas.clipPath(tilePath)
                canvas.drawRect(x, midY, x + w, y + h, pFill)
                canvas.restore()
                canvas.restore()
            } else {
                val k = ((p - 0.5f) / 0.5f).coerceIn(0f, 1f)
                val sinVal = sin(k * PI * 0.5).toFloat().coerceAtLeast(0.02f)
                val perspectiveW = 1f + 0.045f * sin((1f - k) * PI * 0.5).toFloat()

                canvas.save()
                canvas.clipRect(x - 16f, y - 16f, x + w + 16f, midY)
                canvas.scale(perspectiveW, sinVal, cx, midY)
                drawFlipTileCardFace(canvas, tileRect, tilePath, radius, newText, fonts, state, animTimeSec)
                canvas.restore()
            }
        }

        pStroke.reset()
        pStroke.isAntiAlias = true
        pStroke.color = Color.argb(120, 0, 0, 0)
        pStroke.strokeWidth = 2.6f
        canvas.drawLine(x + 2f, midY, x + w - 2f, midY, pStroke)

        pStroke.color = Color.argb(115, 255, 255, 255)
        pStroke.strokeWidth = 1.2f
        canvas.drawLine(x + 2f, midY + 1.6f, x + w - 2f, midY + 1.6f, pStroke)

        drawHingePin(canvas, x + 5f, midY - 17f, 11f, 34f)
        drawHingePin(canvas, x + w - 16f, midY - 17f, 11f, 34f)
    }

    private fun drawFlipTileCardFace(
        canvas: Canvas,
        rect: RectF,
        tilePath: Path,
        radius: Float,
        digitPair: String,
        fonts: HudFonts,
        state: HudTelemetryState,
        animTimeSec: Float
    ) {
        val x = rect.left
        val y = rect.top
        val w = rect.width()
        val h = rect.height()
        val tileTint = (state.panelOpacity * 90f).roundToInt().coerceIn(8, 30)

        flipTopRect.set(x, y, x + w, y + h * 0.5f)
        flipBotRect.set(x, y + h * 0.5f, x + w, y + h)

        pFlipTop.reset()
        pFlipTop.isAntiAlias = true
        pFlipTop.shader = MemoryManagementEngine.getOrCreateTwoColorLinearGradient(
            x, y, x, y + h * 0.5f,
            Color.argb(tileTint, 255, 255, 255),
            Color.argb((tileTint * 0.45f).roundToInt(), 248, 250, 255),
            Shader.TileMode.CLAMP
        )
        pFlipBot.reset()
        pFlipBot.isAntiAlias = true
        pFlipBot.shader = MemoryManagementEngine.getOrCreateTwoColorLinearGradient(
            x, y + h * 0.5f, x, y + h,
            Color.argb((tileTint * 0.55f).roundToInt(), 242, 246, 252),
            Color.argb((tileTint + 6).coerceAtMost(28), 236, 240, 248),
            Shader.TileMode.CLAMP
        )

        canvas.save()
        canvas.clipPath(tilePath)
        canvas.drawRect(flipTopRect, pFlipTop)
        canvas.drawRect(flipBotRect, pFlipBot)

        LiquidGlassEffects.drawGlassTileSurface(
            canvas = canvas,
            rect = rect,
            cornerRadius = radius,
            animTimeSec = animTimeSec
        )

        pFlipText.reset()
        pFlipText.isAntiAlias = true
        pFlipText.textSize = h * 0.66f
        pFlipText.typeface = fonts.vietnam
        pFlipText.textAlign = Paint.Align.CENTER
        pFlipText.letterSpacing = -0.02f
        val maxTextW = w * 0.87f
        val measuredW = pFlipText.measureText(digitPair)
        if (measuredW > maxTextW && measuredW > 0f) {
            pFlipText.textSize *= (maxTextW / measuredW)
        }
        val fm = pFlipText.fontMetrics
        val baseline = y + h * 0.5f - (fm.ascent + fm.descent) * 0.5f
        flipDigitPath.reset()
        pFlipText.getTextPath(digitPair, 0, digitPair.length, x + w * 0.5f, baseline, flipDigitPath)
        LiquidGlassEffects.drawLiquidGlassDigit(
            canvas = canvas,
            digitPath = flipDigitPath,
            tileRect = rect,
            panelOpacity = state.panelOpacity,
            animTimeSec = animTimeSec
        )
        canvas.restore()
    }

    private fun drawHingePin(canvas: Canvas, x: Float, y: Float, w: Float, h: Float) {
        tmpRect.set(x, y, x + w, y + h)
        pFill.reset()
        pFill.isAntiAlias = true
        pFill.shader = MemoryManagementEngine.getOrCreateTwoColorLinearGradient(
            x, y, x, y + h,
            Color.parseColor("#E4E7EC"),
            Color.parseColor("#6B7280"),
            Shader.TileMode.CLAMP
        )
        pStroke.reset()
        pStroke.isAntiAlias = true
        pStroke.style = Paint.Style.STROKE
        pStroke.strokeWidth = 1f
        pStroke.color = Color.argb(145, 38, 42, 48)
        canvas.drawRoundRect(tmpRect, 4f, 4f, pFill)
        canvas.drawRoundRect(tmpRect, 4f, 4f, pStroke)
        pFill.shader = null
    }

    private fun drawFlipColon(canvas: Canvas, cx: Float, cy: Float) {
        val dy = 56f
        LiquidGlassEffects.drawLiquidGlassColonDot(canvas, cx, cy - dy, 11.5f)
        LiquidGlassEffects.drawLiquidGlassColonDot(canvas, cx, cy + dy, 11.5f)
    }

    private fun drawDateLunarAndLocation(
        canvas: Canvas,
        layout: HexLayoutMetrics,
        state: HudTelemetryState,
        fonts: HudFonts
    ) {
        val leftX = layout.clockLeft + 4f
        val maxTextW = (layout.botStepLeftX - leftX - 24f).coerceAtLeast(460f)
        val zoneTop = layout.clockTop + layout.tileH + 10f
        val zoneBot = layout.leftWingBot - 12f
        val zoneH = (zoneBot - zoneTop).coerceAtLeast(92f)
        val fontScale = state.customization.fontScale.coerceIn(0.86f, 1.14f)
        val shadowColor = Color.argb(95, 0, 0, 0)

        val datePaint = Paint(CRISP_TEXT_FLAGS).apply {
            color = Color.WHITE
            textSize = (zoneH * 0.40f).coerceIn(36f, 48f) * fontScale
            typeface = fonts.vietnam
            setShadowLayer(4f, 0f, 1.5f, shadowColor)
        }
        val dateW = datePaint.measureText(state.gregorianDateText)
        if (dateW > maxTextW && dateW > 0f) {
            datePaint.textSize *= (maxTextW / dateW)
        }

        val subSize = (zoneH * 0.31f).coerceIn(28f, 38f) * fontScale
        val lunarPaint = Paint(CRISP_TEXT_FLAGS).apply {
            color = Color.parseColor("#E4E4E7")
            textSize = subSize
            typeface = fonts.vietnam
            setShadowLayer(3.5f, 0f, 1.5f, shadowColor)
        }
        val cityPaint = Paint(CRISP_TEXT_FLAGS).apply {
            color = Color.WHITE
            textSize = subSize
            typeface = fonts.vietnam
            setShadowLayer(3.5f, 0f, 1.5f, shadowColor)
        }

        val dateY = zoneTop + zoneH * 0.38f
        canvas.drawText(state.gregorianDateText, leftX, dateY, datePaint)

        val line2Y = zoneTop + zoneH * 0.82f
        val pinR = (subSize * 0.38f).coerceIn(11f, 15.5f)
        val gapAfterLunar = 24f
        val pinGap = pinR * 2f + 10f

        if (state.customization.showLunarDate) {
            val lunarW = lunarPaint.measureText(state.lunarDateText)
            val cityW = cityPaint.measureText(state.locationName)
            val totalLine2W = lunarW + gapAfterLunar + pinGap + cityW
            if (totalLine2W > maxTextW && totalLine2W > 0f) {
                val shrink = (maxTextW / totalLine2W).coerceAtLeast(0.76f)
                lunarPaint.textSize *= shrink
                cityPaint.textSize *= shrink
            }
            canvas.drawText(state.lunarDateText, leftX, line2Y, lunarPaint)

            val actualLunarW = lunarPaint.measureText(state.lunarDateText)
            val pinCx = leftX + actualLunarW + gapAfterLunar + pinR
            val pinCy = line2Y - subSize * 0.30f
            drawLocationPin(canvas, pinCx, pinCy, pinR)

            val cityX = pinCx + pinR + 10f
            val availCityW = (leftX + maxTextW - cityX).coerceAtLeast(120f)
            val actualCityW = cityPaint.measureText(state.locationName)
            if (actualCityW > availCityW && actualCityW > 0f) {
                cityPaint.textSize *= (availCityW / actualCityW)
            }
            canvas.drawText(state.locationName, cityX, line2Y, cityPaint)
        } else {
            val pinCx = leftX + pinR
            val pinCy = line2Y - subSize * 0.30f
            drawLocationPin(canvas, pinCx, pinCy, pinR)
            val cityX = pinCx + pinR + 10f
            val availCityW = (leftX + maxTextW - cityX).coerceAtLeast(160f)
            val actualCityW = cityPaint.measureText(state.locationName)
            if (actualCityW > availCityW && actualCityW > 0f) {
                cityPaint.textSize *= (availCityW / actualCityW)
            }
            canvas.drawText(state.locationName, cityX, line2Y, cityPaint)
        }
    }

    private fun drawLocationPin(canvas: Canvas, cx: Float, cy: Float, r: Float) {
        tmpPath.reset()
        tmpPath.moveTo(cx, cy + r * 1.15f)
        tmpPath.cubicTo(cx - r * 0.95f, cy + r * 0.2f, cx - r * 0.95f, cy - r * 0.95f, cx, cy - r * 0.95f)
        tmpPath.cubicTo(cx + r * 0.95f, cy - r * 0.95f, cx + r * 0.95f, cy + r * 0.2f, cx, cy + r * 1.15f)
        tmpPath.close()

        pFill.reset()
        pFill.isAntiAlias = true
        pFill.color = Color.parseColor("#4ADE80")
        pFill.style = Paint.Style.FILL
        pFill.setShadowLayer(5f, 0f, 1f, Color.argb(155, 74, 222, 128))
        canvas.drawPath(tmpPath, pFill)
        pFill.clearShadowLayer()

        pFill.color = Color.parseColor("#18181B")
        canvas.drawCircle(cx, cy - r * 0.18f, r * 0.34f, pFill)
    }

    private fun computeWeatherReadoutMetrics(
        state: HudTelemetryState,
        fonts: HudFonts,
        layout: HexLayoutMetrics
    ): WeatherReadoutMetrics {
        val unitLabel = if (state.useFahrenheit) "F" else "C"
        val currentVal = state.currentTempC?.let { formatDisplayTemp(it, state.useFahrenheit) } ?: "--"
        val highVal = state.highTempC?.let { formatDisplayTemp(it, state.useFahrenheit) } ?: "--"
        val lowVal = state.lowTempC?.let { formatDisplayTemp(it, state.useFahrenheit) } ?: "--"

        val mainTempText = "${currentVal}°"
        val highText = "${highVal}°"
        val lowText = "${lowVal}°"
        val shadowColor = Color.argb(95, 0, 0, 0)

        val sub = layout.subCardRect
        val innerPadX = (sub.width() * 0.042f).coerceIn(24f, 42f)
        val innerPadY = (sub.height() * 0.080f).coerceIn(20f, 32f)
        val safeLeft = sub.left + innerPadX
        val safeRight = sub.right - innerPadX
        val safeW = (safeRight - safeLeft).coerceAtLeast(360f)
        val safeH = (sub.height() - innerPadY * 2f).coerceAtLeast(180f)

        var weatherScale = (safeH / 238f).coerceIn(0.84f, 1.24f)
        val maxReadoutW = safeW * 0.55f

        val tempPaint = Paint(CRISP_TEXT_FLAGS).apply {
            color = Color.WHITE
            typeface = fonts.vietnam
            letterSpacing = -0.02f
            setShadowLayer(4.5f, 0f, 1.5f, shadowColor)
        }
        val unitPaint = Paint(CRISP_TEXT_FLAGS).apply {
            color = Color.argb(220, 255, 255, 255)
            typeface = fonts.vietnam
            setShadowLayer(3.5f, 0f, 1f, shadowColor)
        }
        val hiLoPaint = Paint(CRISP_TEXT_FLAGS).apply {
            typeface = fonts.vietnam
            setShadowLayer(3f, 0f, 1f, shadowColor)
        }

        fun measureTotalWidth(scale: Float): Float {
            tempPaint.textSize = 144f * scale
            unitPaint.textSize = 38f * scale
            hiLoPaint.textSize = 35f * scale
            val mainNumW = tempPaint.measureText(mainTempText)
            val unitW = unitPaint.measureText(unitLabel)
            val unitOverlap = 9f * scale
            val tempBlockW = (mainNumW - unitOverlap).coerceAtLeast(mainNumW * 0.7f) + unitW
            val hiLoTextW = maxOf(hiLoPaint.measureText(highText), hiLoPaint.measureText(lowText))
            val padX = 14f * scale
            val arrowColW = 18f * scale
            val arrowToNumGap = 7f * scale
            val boxW = padX * 2f + arrowColW + arrowToNumGap + hiLoTextW
            val gapToCard = 16f * scale
            return tempBlockW + gapToCard + boxW
        }

        val initialW = measureTotalWidth(weatherScale)
        if (initialW > maxReadoutW && initialW > 0f) {
            weatherScale = (weatherScale * (maxReadoutW / initialW)).coerceAtLeast(0.66f)
        }

        tempPaint.textSize = 144f * weatherScale
        unitPaint.textSize = 38f * weatherScale
        hiLoPaint.textSize = 35f * weatherScale

        val mainNumW = tempPaint.measureText(mainTempText)
        val unitW = unitPaint.measureText(unitLabel)
        val unitOverlap = 9f * weatherScale
        val tempBlockW = (mainNumW - unitOverlap).coerceAtLeast(mainNumW * 0.7f) + unitW
        val hiLoTextW = maxOf(hiLoPaint.measureText(highText), hiLoPaint.measureText(lowText))

        val padX = 14f * weatherScale
        val arrowColW = 18f * weatherScale
        val arrowToNumGap = 7f * weatherScale
        val boxW = padX * 2f + arrowColW + arrowToNumGap + hiLoTextW
        val gapToCard = 16f * weatherScale
        val readoutGroupW = tempBlockW + gapToCard + boxW

        val iconToTempGap = (26f * weatherScale).coerceIn(18f, 36f)
        val availIconW = (safeW - readoutGroupW - iconToTempGap).coerceAtLeast(170f)
        val fittedScale = minOf(
            layout.sceneScale,
            safeH / 196f,
            availIconW / 224f
        ).coerceIn(1.04f, 1.66f)
        val iconVisualW = 224f * fittedScale
        val totalContentW = iconVisualW + iconToTempGap + readoutGroupW
        val groupLeft = safeLeft + ((safeW - totalContentW).coerceAtLeast(0f) * 0.5f)

        val digitBounds = android.graphics.Rect()
        tempPaint.getTextBounds("88", 0, 2, digitBounds)
        val capHeight = (-digitBounds.top.toFloat()).coerceAtLeast(tempPaint.textSize * 0.68f)

        val readoutCenterY = sub.centerY() - 16f * weatherScale
        val tempBaselineY = readoutCenterY + capHeight * 0.5f

        val tempX = groupLeft + iconVisualW + iconToTempGap
        val unitX = tempX + (mainNumW - unitOverlap).coerceAtLeast(mainNumW * 0.7f)

        val boxH = (capHeight + 16f * weatherScale).coerceIn(86f, 162f)
        val boxLeft = tempX + tempBlockW + gapToCard
        val boxRight = boxLeft + boxW
        val boxTop = readoutCenterY - boxH * 0.5f
        val boxBottom = readoutCenterY + boxH * 0.5f
        val boxRect = RectF(boxLeft, boxTop, boxRight, boxBottom)

        val sceneCx = groupLeft + iconVisualW * 0.5f
        val sceneCy = sub.centerY() + 2f

        return WeatherReadoutMetrics(
            weatherScale = weatherScale,
            mainTempText = mainTempText,
            unitLabel = unitLabel,
            highText = highText,
            lowText = lowText,
            tempPaint = tempPaint,
            unitPaint = unitPaint,
            hiLoPaint = hiLoPaint,
            tempX = tempX,
            unitX = unitX,
            tempBaselineY = tempBaselineY,
            readoutCenterY = readoutCenterY,
            boxRect = boxRect,
            padX = padX,
            arrowColW = arrowColW,
            sceneCx = sceneCx,
            sceneCy = sceneCy,
            sceneScale = fittedScale
        )
    }

    private fun drawWeatherWing(
        canvas: Canvas,
        layout: HexLayoutMetrics,
        state: HudTelemetryState,
        fonts: HudFonts,
        animTimeSec: Float,
        includeWeatherScene: Boolean,
        includeWeatherEffects: Boolean = state.customization.enableWidgetWeatherAnimation
    ) {
        val sub = layout.subCardRect
        val subRadius = 26f
        tmpPath.reset()
        tmpPath.addRoundRect(sub, subRadius, subRadius, Path.Direction.CW)

        // Inner rounded Liquid Glass sub-card behind weather readout
        LiquidGlassEffects.drawLiquidGlassChamber(
            canvas = canvas,
            path = tmpPath,
            bounds = sub,
            baseTopColor = Color.rgb(245, 250, 255),
            baseBottomColor = Color.rgb(220, 234, 252),
            accentColor = state.customization.accentColorArgb,
            opacity = (state.panelOpacity + 0.04f).coerceAtMost(0.45f),
            animTimeSec = animTimeSec,
            cornerBevelWidth = 1.15f,
            isOuterShell = false
        )

        if (includeWeatherEffects) {
            canvas.save()
            canvas.clipPath(tmpPath)
            WeatherAnimationEngine.drawAtmosphereBackdrop(
                canvas = canvas,
                bounds = sub,
                effect = state.weatherEffect,
                isDay = state.isDay,
                animTimeSec = animTimeSec,
                drawStaticPart = false,
                drawAnimatedPart = true
            )
            WeatherAnimationEngine.drawWeatherParticlesOverlay(
                canvas = canvas,
                bounds = sub,
                effect = state.weatherEffect,
                animTimeSec = animTimeSec
            )
            canvas.restore()
        }

        val m = computeWeatherReadoutMetrics(state, fonts, layout)
        val s = m.weatherScale

        if (includeWeatherScene) {
            canvas.save()
            canvas.clipPath(tmpPath)
            WeatherAnimationEngine.drawWeatherScene(
                canvas = canvas,
                cx = m.sceneCx,
                cy = m.sceneCy,
                effect = state.weatherEffect,
                isDay = state.isDay,
                animTimeSec = animTimeSec,
                scaleMultiplier = m.sceneScale,
                drawEffects = includeWeatherEffects,
                wmoCode = state.weatherCode
            )
            canvas.restore()
        }

        // Realtime temperature + unit rendered in 3D Liquid Glass matching Flip Clock digits
        drawLiquidGlassTemperature(
            canvas = canvas,
            mainTempText = m.mainTempText,
            unitLabel = m.unitLabel,
            tempPaint = m.tempPaint,
            unitPaint = m.unitPaint,
            tempX = m.tempX,
            unitX = m.unitX,
            tempBaselineY = m.tempBaselineY,
            scale = s,
            panelOpacity = state.panelOpacity,
            animTimeSec = animTimeSec
        )

        // Two separate borderless translucent color-matched pills for ↑ and ↓ symmetric with realtime temp
        val box = m.boxRect
        val splitGap = (8f * s).coerceIn(5f, 12f)
        val highBox = RectF(box.left, box.top, box.right, m.readoutCenterY - splitGap * 0.5f)
        val lowBox = RectF(box.left, m.readoutCenterY + splitGap * 0.5f, box.right, box.bottom)
        val cardRadius = minOf(15f * s, highBox.height() * 0.42f)

        val highColor = Color.parseColor("#FF6B5B")
        val lowColor = Color.parseColor("#60EA82")

        fun drawBorderlessPill(cardRect: RectF, accent: Int) {
            tmpPath.reset()
            tmpPath.addRoundRect(cardRect, cardRadius, cardRadius, Path.Direction.CW)
            pFill.reset()
            pFill.isAntiAlias = true
            pFill.style = Paint.Style.FILL
            pFill.shader = MemoryManagementEngine.getOrCreateTwoColorLinearGradient(
                cardRect.left, cardRect.top, cardRect.left, cardRect.bottom,
                HudTelemetryMetrics.withAlpha(accent, 42),
                HudTelemetryMetrics.withAlpha(accent, 18),
                Shader.TileMode.CLAMP
            )
            canvas.drawPath(tmpPath, pFill)
            pFill.shader = null
        }

        drawBorderlessPill(highBox, highColor)
        drawBorderlessPill(lowBox, lowColor)

        val hiLoBounds = android.graphics.Rect()
        m.hiLoPaint.getTextBounds("88", 0, 2, hiLoBounds)
        val hiLoCapH = (-hiLoBounds.top.toFloat()).coerceAtLeast(m.hiLoPaint.textSize * 0.68f)
        val halfDigitOffset = hiLoCapH * 0.5f
        val topRowCy = highBox.centerY()
        val botRowCy = lowBox.centerY()

        val arrowCx = box.left + m.padX + m.arrowColW * 0.5f
        val textRightX = box.right - m.padX

        drawArrowIcon(canvas, arrowCx, topRowCy, isUp = true, color = highColor, scale = s)
        m.hiLoPaint.color = highColor
        m.hiLoPaint.textAlign = Paint.Align.RIGHT
        canvas.drawText(m.highText, textRightX, topRowCy + halfDigitOffset, m.hiLoPaint)

        drawArrowIcon(canvas, arrowCx, botRowCy, isUp = false, color = lowColor, scale = s)
        m.hiLoPaint.color = lowColor
        m.hiLoPaint.textAlign = Paint.Align.RIGHT
        canvas.drawText(m.lowText, textRightX, botRowCy + halfDigitOffset, m.hiLoPaint)

        val stripLeftBound = maxOf(m.tempX - 18f * s, m.sceneCx + 224f * m.sceneScale * 0.44f)
        val stripRightBound = (box.right + 4f * s).coerceAtMost(sub.right - 12f)
        val stripMaxW = (stripRightBound - stripLeftBound).coerceAtLeast(180f)
        val stripCx = ((m.tempX + box.right) * 0.5f).coerceAtLeast(stripLeftBound + stripMaxW * 0.48f)
        val stripCy = (box.bottom + 26f * s).coerceAtMost(sub.bottom - 20f * s)
        LiquidGlassEffects.drawWeatherSecondaryMetricsRow(
            canvas = canvas,
            centerX = stripCx,
            centerY = stripCy,
            maxWidth = stripMaxW,
            baseTextSize = (28.5f * s).coerceIn(20f, 34f),
            state = state,
            typeface = fonts.vietnam
        )

        // Refresh pill tucked cleanly inside the recessed top-right step above the weather wing
        drawWeatherRefreshPill(canvas, layout.frameRight - 14f, layout.frameTop + 6f, state, fonts)
    }

    private fun drawLiquidGlassTemperature(
        canvas: Canvas,
        mainTempText: String,
        unitLabel: String,
        tempPaint: Paint,
        unitPaint: Paint,
        tempX: Float,
        unitX: Float,
        tempBaselineY: Float,
        scale: Float,
        panelOpacity: Float,
        animTimeSec: Float
    ) {
        val tempPath = Path()
        tempPaint.getTextPath(mainTempText, 0, mainTempText.length, tempX, tempBaselineY, tempPath)
        val unitPath = Path()
        unitPaint.getTextPath(unitLabel, 0, unitLabel.length, unitX, tempBaselineY - 4f * scale, unitPath)
        tempPath.addPath(unitPath)

        val tempBounds = RectF()
        tempPath.computeBounds(tempBounds, true)
        val glassTileRect = RectF(
            tempBounds.left - 12f * scale,
            tempBounds.top - 12f * scale,
            tempBounds.right + 12f * scale,
            tempBounds.bottom + 12f * scale
        )
        LiquidGlassEffects.drawLiquidGlassDigit(
            canvas = canvas,
            digitPath = tempPath,
            tileRect = glassTileRect,
            panelOpacity = panelOpacity,
            animTimeSec = animTimeSec
        )
    }

    private fun drawWeatherRefreshPill(
        canvas: Canvas,
        contentRight: Float,
        contentTop: Float,
        state: HudTelemetryState,
        fonts: HudFonts
    ) {
        val label = when {
            state.isWeatherLoading -> "Đang tải..."
            state.weatherUpdatedAtMillis > 0L -> {
                if (cachedRefreshMillis != state.weatherUpdatedAtMillis) {
                    cachedRefreshMillis = state.weatherUpdatedAtMillis
                    val timeStr = timeFormatThreadLocal.get()!!.format(Date(state.weatherUpdatedAtMillis))
                    cachedRefreshTimeLabel = "Cập nhật $timeStr"
                }
                cachedRefreshTimeLabel
            }
            else -> "Làm mới"
        }

        pText.reset()
        pText.flags = CRISP_TEXT_FLAGS
        pText.color = Color.WHITE
        pText.textSize = 18f
        pText.typeface = fonts.vietnam
        pText.textAlign = Paint.Align.LEFT
        pText.letterSpacing = 0f
        pText.setShadowLayer(3f, 0f, 1f, Color.argb(90, 0, 0, 0))
        val textW = pText.measureText(label)
        val pillH = 28f
        val iconSize = 14f
        val padH = 13f
        val iconGap = 8f
        val pillW = padH * 2f + iconSize + iconGap + textW

        val right = contentRight
        val top = contentTop
        val left = right - pillW
        val bottom = top + pillH
        tmpRect.set(left, top, right, bottom)
        val radius = pillH * 0.5f

        pFill.reset()
        pFill.isAntiAlias = true
        pFill.style = Paint.Style.FILL
        pFill.color = Color.argb(if (state.isWeatherLoading) 68 else 40, 255, 255, 255)

        pStroke.reset()
        pStroke.isAntiAlias = true
        pStroke.style = Paint.Style.STROKE
        pStroke.strokeWidth = 1.4f
        pStroke.color = Color.argb(if (state.isWeatherLoading) 185 else 130, 255, 255, 255)

        canvas.drawRoundRect(tmpRect, radius, radius, pFill)
        canvas.drawRoundRect(tmpRect, radius, radius, pStroke)

        val iconCx = left + padH + iconSize * 0.5f
        val iconCy = top + pillH * 0.5f
        drawRefreshGlyph(canvas, iconCx, iconCy, iconSize * 0.45f, Color.WHITE)

        val textY = iconCy - (pText.descent() + pText.ascent()) * 0.5f
        canvas.drawText(label, left + padH + iconSize + iconGap, textY, pText)
        pText.clearShadowLayer()
    }

    private fun drawRefreshGlyph(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        r: Float,
        color: Int
    ) {
        pStroke.reset()
        pStroke.isAntiAlias = true
        pStroke.color = color
        pStroke.style = Paint.Style.STROKE
        pStroke.strokeWidth = 2.2f
        pStroke.strokeCap = Paint.Cap.ROUND
        pStroke.strokeJoin = Paint.Join.ROUND
        tmpRect2.set(cx - r, cy - r, cx + r, cy + r)
        canvas.drawArc(tmpRect2, -50f, 290f, false, pStroke)

        val angleRad = (-50.0 * PI) / 180.0
        val tipX = cx + (r * cos(angleRad)).toFloat()
        val tipY = cy + (r * sin(angleRad)).toFloat()
        canvas.drawLine(tipX - 5f, tipY - 1.5f, tipX, tipY, pStroke)
        canvas.drawLine(tipX + 0.5f, tipY - 5.5f, tipX, tipY, pStroke)
    }

    private fun drawArrowIcon(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        isUp: Boolean,
        color: Int,
        scale: Float = 1f
    ) {
        pStroke.reset()
        pStroke.isAntiAlias = true
        pStroke.color = color
        pStroke.style = Paint.Style.STROKE
        pStroke.strokeWidth = (3.2f * scale).coerceIn(2.4f, 4.4f)
        pStroke.strokeCap = Paint.Cap.ROUND
        pStroke.strokeJoin = Paint.Join.ROUND
        val halfH = 10.5f * scale
        val wingX = 6.2f * scale
        val wingOffset = 6.5f * scale
        val tipY = if (isUp) cy - halfH else cy + halfH
        val baseY = if (isUp) cy + halfH else cy - halfH
        val wingY = if (isUp) tipY + wingOffset else tipY - wingOffset

        canvas.drawLine(cx, baseY, cx, tipY, pStroke)
        canvas.drawLine(cx - wingX, wingY, cx, tipY, pStroke)
        canvas.drawLine(cx + wingX, wingY, cx, tipY, pStroke)
    }

    private fun drawBottomHexModules(
        canvas: Canvas,
        layout: HexLayoutMetrics,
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

        val hexR = layout.hexR
        val hexW = hexR * sqrt(3f)
        val availSpan = (layout.frameRight - layout.frameLeft - 80f).coerceAtLeast(hexW * 2f)
        val maxGap = hexW * 0.56f
        val idealGap = if (enabledTabs.size > 1) {
            min((availSpan - hexW * enabledTabs.size) / (enabledTabs.size - 1).toFloat(), maxGap)
                .coerceAtLeast(20f)
        } else {
            0f
        }
        val groupW = hexW * enabledTabs.size + idealGap * (enabledTabs.size - 1).coerceAtLeast(0)
        val centerX = (layout.frameLeft + layout.frameRight) * 0.5f
        val startCx = centerX - groupW * 0.5f + hexW * 0.5f
        val stepX = hexW + idealGap

        // Sleek bottom Liquid Glass shelf behind the lower halves of the 4 hexagons
        val firstLeft = startCx - hexW * 0.5f
        val lastRight = startCx + stepX * (enabledTabs.size - 1) + hexW * 0.5f
        val shelfLeft = (firstLeft - 52f).coerceAtLeast(layout.frameLeft + 18f)
        val shelfRight = (lastRight + 52f).coerceAtMost(layout.frameRight - 18f)
        drawBottomGlassShelf(
            canvas = canvas,
            shelfRect = RectF(shelfLeft, layout.shelfTop, shelfRight, layout.shelfBottom)
        )

        enabledTabs.forEachIndexed { idx, tabKind ->
            val cx = startCx + stepX * idx
            when (tabKind) {
                0 -> {
                    val batColor = HudTelemetryMetrics.resolveBatteryColorArgb(state.batteryPercent)
                    val batHi = HudTelemetryMetrics.resolveBatteryHighlightArgb(state.batteryPercent)
                    drawHexModuleCard(
                        canvas = canvas,
                        cx = cx,
                        cy = layout.hexCy,
                        hexR = hexR,
                        ratio = (state.batteryPercent / 100f).coerceIn(0f, 1f),
                        accentColor = batColor,
                        highlightColor = batHi,
                        valueText = "${state.batteryPercent}%",
                        subText = if (state.isCharging) "Đang sạc" else null,
                        subTextColor = batHi,
                        pillLabel = "PIN",
                        animTimeSec = animTimeSec,
                        fonts = fonts
                    ) { iconCy ->
                        drawHexBatteryIcon(canvas, cx, iconCy, hexR, batColor, batHi, state.batteryPercent, state.isCharging)
                    }
                }
                1 -> {
                    val tempC = state.batteryTempC
                    val tempColor = HudTelemetryMetrics.resolveTemperatureColorArgb(tempC)
                    val tempHi = HudTelemetryMetrics.resolveTemperatureHighlightArgb(tempC)
                    val tempDisplay = if (state.useFahrenheit) {
                        val f = (tempC * 9f / 5f) + 32f
                        String.format(Locale.US, "%.1f°F", f)
                    } else {
                        String.format(Locale.US, "%.1f°C", tempC)
                    }
                    val thermalStatus = HudTelemetryMetrics.resolveTemperatureStatusLabel(tempC)
                    drawHexModuleCard(
                        canvas = canvas,
                        cx = cx,
                        cy = layout.hexCy,
                        hexR = hexR,
                        ratio = (tempC / 50f).coerceIn(0.05f, 1f),
                        accentColor = tempColor,
                        highlightColor = tempHi,
                        valueText = tempDisplay,
                        subText = thermalStatus,
                        subTextColor = tempHi,
                        pillLabel = "NHIỆT ĐỘ",
                        animTimeSec = animTimeSec,
                        fonts = fonts
                    ) { iconCy ->
                        drawHexThermometerIcon(canvas, cx, iconCy, hexR, tempColor, tempHi)
                    }
                }
                2 -> {
                    val purple = Color.parseColor("#C06BFF")
                    val purpleHi = Color.parseColor("#F4CEFF")
                    val ramRatio = HudTelemetryMetrics.formatCapacityRatio(state.ramUsedGb, state.ramTotalGb)
                    drawHexModuleCard(
                        canvas = canvas,
                        cx = cx,
                        cy = layout.hexCy,
                        hexR = hexR,
                        ratio = (state.ramUsedPercent / 100f).coerceIn(0f, 1f),
                        accentColor = purple,
                        highlightColor = purpleHi,
                        valueText = "${state.ramUsedPercent}%",
                        subText = ramRatio,
                        subTextColor = Color.parseColor("#F5E8FF"),
                        pillLabel = "RAM",
                        animTimeSec = animTimeSec,
                        fonts = fonts
                    ) { iconCy ->
                        drawHexCpuIcon(canvas, cx, iconCy, hexR, purple, purpleHi)
                    }
                }
                3 -> {
                    val cyan = Color.parseColor("#2EDBFF")
                    val cyanHi = Color.parseColor("#CCFAFF")
                    val storageRatio = HudTelemetryMetrics.formatCapacityRatio(state.storageUsedGb, state.storageTotalGb)
                    drawHexModuleCard(
                        canvas = canvas,
                        cx = cx,
                        cy = layout.hexCy,
                        hexR = hexR,
                        ratio = (state.storageUsedPercent / 100f).coerceIn(0f, 1f),
                        accentColor = cyan,
                        highlightColor = cyanHi,
                        valueText = "${state.storageUsedPercent}%",
                        subText = storageRatio,
                        subTextColor = Color.parseColor("#E0FBFF"),
                        pillLabel = "BỘ NHỚ",
                        animTimeSec = animTimeSec,
                        fonts = fonts
                    ) { iconCy ->
                        drawHexStorageIcon(canvas, cx, iconCy, hexR, cyan, cyanHi)
                    }
                }
            }
        }
    }

    private fun drawBottomGlassShelf(
        canvas: Canvas,
        shelfRect: RectF
    ) {
        val glass = 0.85f
        val radius = 24f
        tmpPath.reset()
        tmpPath.addRoundRect(shelfRect, radius, radius, Path.Direction.CW)

        // Subtle shadow
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            canvas.save()
            canvas.clipOutPath(tmpPath)
            canvas.translate(0f, 3f)
            com.example.graphics.StaticGlassRenderer.drawSoftGlowPath(
                canvas = canvas,
                path = tmpPath,
                baseStrokeWidth = 4.5f,
                color = Color.argb((42 * glass).roundToInt(), 0, 0, 0),
                paint = pGlow,
                blurRadiusPx = 7f
            )
            canvas.restore()
        }

        // Translucent frosted shelf surface
        pFill.reset()
        pFill.isAntiAlias = true
        pFill.style = Paint.Style.FILL
        pFill.shader = MemoryManagementEngine.getOrCreateLinearGradient(
            shelfRect.left, shelfRect.top, shelfRect.left, shelfRect.bottom,
            intArrayOf(
                Color.argb((34 * glass).roundToInt(), 210, 228, 250),
                Color.argb((18 * glass).roundToInt(), 160, 185, 225),
                Color.argb((38 * glass).roundToInt(), 215, 232, 255)
            ),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawPath(tmpPath, pFill)
        pFill.shader = null

        // Crisp 3D glass rim
        pStroke.reset()
        pStroke.isAntiAlias = true
        pStroke.style = Paint.Style.STROKE
        pStroke.strokeWidth = 1.4f
        pStroke.shader = MemoryManagementEngine.getOrCreateLinearGradient(
            shelfRect.left, shelfRect.top, shelfRect.right, shelfRect.bottom,
            intArrayOf(
                Color.argb((160 * glass).roundToInt(), 255, 255, 255),
                Color.argb((75 * glass).roundToInt(), 210, 225, 245),
                Color.argb((140 * glass).roundToInt(), 255, 255, 255)
            ),
            floatArrayOf(0f, 0.5f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawPath(tmpPath, pStroke)
        pStroke.shader = null

        // Subtle 4-point glass star glint on bottom-right corner like the reference image
        val sx = shelfRect.right - 26f
        val sy = shelfRect.bottom - 24f
        val sr = 14f
        tmpPath.reset()
        tmpPath.moveTo(sx, sy - sr)
        tmpPath.quadTo(sx + sr * 0.14f, sy - sr * 0.14f, sx + sr, sy)
        tmpPath.quadTo(sx + sr * 0.14f, sy + sr * 0.14f, sx, sy + sr)
        tmpPath.quadTo(sx - sr * 0.14f, sy + sr * 0.14f, sx - sr, sy)
        tmpPath.quadTo(sx - sr * 0.14f, sy - sr * 0.14f, sx, sy - sr)
        tmpPath.close()
        pFill.reset()
        pFill.isAntiAlias = true
        pFill.color = Color.argb((150 * glass).roundToInt(), 255, 255, 255)
        canvas.drawPath(tmpPath, pFill)
    }

    private fun buildPointyHexagonPath(cx: Float, cy: Float, r: Float, cornerR: Float, outPath: Path) {
        val pts = ArrayList<PointF>(6)
        for (i in 0 until 6) {
            val angle = (-90.0 + i * 60.0) * PI / 180.0
            pts.add(PointF(cx + (r * cos(angle)).toFloat(), cy + (r * sin(angle)).toFloat()))
        }
        val radii = FloatArray(6) { cornerR }
        buildRoundedPolygonPath(pts, radii, outPath)
    }

    private inline fun drawHexModuleCard(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        hexR: Float,
        ratio: Float,
        accentColor: Int,
        highlightColor: Int,
        valueText: String,
        subText: String?,
        subTextColor: Int,
        pillLabel: String,
        animTimeSec: Float,
        fonts: HudFonts,
        drawIcon: (iconCy: Float) -> Unit
    ) {
        val glass = 0.85f
        val hexPath = Path()
        buildPointyHexagonPath(cx, cy, hexR, cornerR = hexR * 0.13f, outPath = hexPath)

        // 1. Soft exterior neon aura + drop shadow
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            canvas.save()
            canvas.clipOutPath(hexPath)
            canvas.translate(0f, 3f)
            com.example.graphics.StaticGlassRenderer.drawSoftGlowPath(
                canvas = canvas,
                path = hexPath,
                baseStrokeWidth = 4.5f,
                color = Color.argb((72 * glass).roundToInt(), 0, 0, 0),
                paint = pGlow,
                blurRadiusPx = 7f
            )
            canvas.restore()
        }

        com.example.graphics.StaticGlassRenderer.drawSoftGlowPath(
            canvas = canvas,
            path = hexPath,
            baseStrokeWidth = 6.5f,
            color = HudTelemetryMetrics.withAlpha(accentColor, (120 * glass).roundToInt()),
            paint = pGlow,
            blurRadiusPx = 8f
        )

        // 2. Dark translucent tinted glass body
        pFill.reset()
        pFill.isAntiAlias = true
        pFill.style = Paint.Style.FILL
        pFill.shader = MemoryManagementEngine.getOrCreateRadialGradient(
            cx, cy - hexR * 0.15f, hexR * 1.1f,
            intArrayOf(
                HudTelemetryMetrics.withAlpha(accentColor, 34),
                Color.argb(148, 12, 18, 30),
                HudTelemetryMetrics.withAlpha(accentColor, 62)
            ),
            floatArrayOf(0f, 0.62f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawPath(hexPath, pFill)
        pFill.shader = null

        // Top-left inner specular meniscus inside hexagon
        canvas.save()
        canvas.clipPath(hexPath)
        pFill.reset()
        pFill.isAntiAlias = true
        pFill.shader = MemoryManagementEngine.getOrCreateTwoColorLinearGradient(
            cx, cy - hexR, cx, cy - hexR * 0.25f,
            Color.argb((58 * glass).roundToInt(), 255, 255, 255),
            Color.TRANSPARENT,
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(cx - hexR, cy - hexR, cx + hexR, cy - hexR * 0.25f, pFill)
        pFill.shader = null
        canvas.restore()

        // 3. Crisp glowing neon beveled hexagon border
        pStroke.reset()
        pStroke.isAntiAlias = true
        pStroke.style = Paint.Style.STROKE
        pStroke.strokeWidth = 2.6f
        pStroke.shader = MemoryManagementEngine.getOrCreateLinearGradient(
            cx - hexR, cy - hexR, cx + hexR, cy + hexR,
            intArrayOf(
                HudTelemetryMetrics.withAlpha(highlightColor, 245),
                HudTelemetryMetrics.withAlpha(accentColor, 225),
                HudTelemetryMetrics.withAlpha(highlightColor, 235)
            ),
            floatArrayOf(0f, 0.5f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawPath(hexPath, pStroke)
        pStroke.shader = null

        // 4. Curved progress arc inside the hexagon (open at bottom for the label pill)
        val arcR = hexR * 0.64f
        val arcRect = RectF(cx - arcR, cy - arcR, cx + arcR, cy + arcR)
        val startAngle = 142f
        val maxSweep = 256f
        val activeSweep = (maxSweep * ratio).coerceIn(8f, maxSweep)

        // Track
        pStroke.reset()
        pStroke.isAntiAlias = true
        pStroke.style = Paint.Style.STROKE
        pStroke.strokeWidth = 7.5f
        pStroke.strokeCap = Paint.Cap.ROUND
        pStroke.color = Color.argb(38, 255, 255, 255)
        canvas.drawArc(arcRect, startAngle, maxSweep, false, pStroke)

        // Neon glow behind progress arc
        com.example.graphics.StaticGlassRenderer.drawSoftGlowArc(
            canvas = canvas,
            rect = arcRect,
            startAngle = startAngle,
            sweepAngle = activeSweep,
            baseStrokeWidth = 9.5f,
            color = HudTelemetryMetrics.withAlpha(accentColor, (150 * glass).roundToInt()),
            paint = pGlow,
            blurRadiusPx = 6f
        )

        // Vivid gradient progress arc
        pStroke.reset()
        pStroke.isAntiAlias = true
        pStroke.style = Paint.Style.STROKE
        pStroke.strokeWidth = 7.8f
        pStroke.strokeCap = Paint.Cap.ROUND
        pStroke.shader = MemoryManagementEngine.getOrCreateTwoColorLinearGradient(
            cx - arcR, cy, cx + arcR, cy,
            accentColor,
            highlightColor,
            Shader.TileMode.CLAMP
        )
        canvas.drawArc(arcRect, startAngle, activeSweep, false, pStroke)
        pStroke.shader = null

        // Subtle bright filament
        pStroke.reset()
        pStroke.isAntiAlias = true
        pStroke.style = Paint.Style.STROKE
        pStroke.strokeWidth = 2.0f
        pStroke.strokeCap = Paint.Cap.ROUND
        pStroke.color = Color.argb((205 * glass).roundToInt(), 255, 255, 255)
        canvas.drawArc(arcRect, startAngle, activeSweep, false, pStroke)

        // 5. Module Icon (top-center inside arc)
        drawIcon(cy - hexR * 0.34f)

        // 6. Primary Value (center)
        val hasSub = !subText.isNullOrBlank()
        pText.reset()
        pText.flags = CRISP_TEXT_FLAGS
        pText.color = Color.WHITE
        pText.textSize = (hexR * (if (hasSub) 0.31f else 0.34f)).coerceIn(30f, 44f)
        pText.typeface = fonts.orbitron
        pText.textAlign = Paint.Align.CENTER
        val maxValW = hexR * 1.10f
        val valW = pText.measureText(valueText)
        if (valW > maxValW && valW > 0f) {
            pText.textSize *= (maxValW / valW)
        }
        pText.setShadowLayer(6f, 0f, 0f, HudTelemetryMetrics.withAlpha(accentColor, 185))
        val valueY = cy + hexR * (if (hasSub) 0.055f else 0.14f)
        canvas.drawText(valueText, cx, valueY, pText)

        // 6b. Secondary telemetry status / capacity readout (Mát/Ấm/Nóng, 9/16G, 95/448G, Đang sạc)
        if (hasSub) {
            pText.reset()
            pText.flags = CRISP_TEXT_FLAGS
            pText.color = subTextColor
            pText.textSize = (hexR * 0.168f).coerceIn(17f, 22f)
            pText.typeface = fonts.chakra
            pText.textAlign = Paint.Align.CENTER
            val maxSubW = hexR * 1.02f
            val subW = pText.measureText(subText)
            if (subW > maxSubW && subW > 0f) {
                pText.textSize *= (maxSubW / subW)
            }
            pText.setShadowLayer(3.5f, 0f, 1.2f, Color.argb(150, 0, 0, 0))
            canvas.drawText(subText, cx, cy + hexR * 0.275f, pText)
        }

        // 7. Bottom Colored Capsule Pill inside the hexagon
        val pillCy = cy + hexR * (if (hasSub) 0.51f else 0.45f)
        val pillH = (hexR * 0.215f).coerceIn(23f, 28f)
        pText.reset()
        pText.flags = CRISP_TEXT_FLAGS
        pText.color = Color.WHITE
        pText.textSize = (pillH * 0.62f).coerceIn(14.5f, 18.5f)
        pText.typeface = fonts.chakra
        pText.textAlign = Paint.Align.CENTER
        pText.letterSpacing = 0.04f

        val maxPillW = hexR * 0.96f
        val labelW = pText.measureText(pillLabel)
        val pillW = maxOf(pillH * 2.5f, labelW + 22f).coerceAtMost(maxPillW)
        if (labelW > pillW - 14f && labelW > 0f) {
            pText.textSize *= ((pillW - 14f) / labelW)
        }

        LiquidGlassEffects.drawLiquidGlassNeonPill(
            canvas = canvas,
            cx = cx,
            cy = pillCy,
            width = pillW,
            height = pillH,
            accentColor = accentColor,
            highlightColor = highlightColor,
            animTimeSec = animTimeSec
        )

        val fm = pText.fontMetrics
        val baseline = pillCy - (fm.ascent + fm.descent) * 0.5f
        pText.setShadowLayer(4f, 0f, 0f, HudTelemetryMetrics.withAlpha(accentColor, 210))
        canvas.drawText(pillLabel, cx, baseline, pText)
    }

    private fun drawHexBatteryIcon(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        hexR: Float,
        batColor: Int,
        batHighlight: Int,
        percent: Int,
        isCharging: Boolean
    ) {
        val iconScale = (hexR / 118f).coerceIn(0.80f, 1.15f)
        canvas.save()
        canvas.translate(cx, cy)
        canvas.scale(iconScale, iconScale)

        val bw = 38f
        val bh = 20f
        val left = -bw * 0.5f
        val top = -bh * 0.5f
        tmpRect.set(left, top, left + bw, top + bh)

        pStroke.reset()
        pStroke.isAntiAlias = true
        pStroke.style = Paint.Style.STROKE
        pStroke.strokeWidth = 2.2f
        pStroke.color = batHighlight
        canvas.drawRoundRect(tmpRect, 5f, 5f, pStroke)

        pFill.reset()
        pFill.isAntiAlias = true
        pFill.style = Paint.Style.FILL
        pFill.color = batHighlight
        tmpRect2.set(left + bw + 1f, -4.5f, left + bw + 4.5f, 4.5f)
        canvas.drawRoundRect(tmpRect2, 2f, 2f, pFill)

        val fillFrac = (percent / 100f).coerceIn(0.14f, 1f)
        val pad = 3.6f
        tmpRect2.set(left + pad, top + pad, left + pad + (bw - pad * 2f) * fillFrac, top + bh - pad)
        pFill.shader = MemoryManagementEngine.getOrCreateTwoColorLinearGradient(
            tmpRect2.left, tmpRect2.top, tmpRect2.right, tmpRect2.bottom,
            batHighlight, batColor, Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(tmpRect2, 2.5f, 2.5f, pFill)
        pFill.shader = null

        if (isCharging) {
            tmpPath.reset()
            tmpPath.moveTo(2f, -7f)
            tmpPath.lineTo(-3.5f, 1f)
            tmpPath.lineTo(1f, 1f)
            tmpPath.lineTo(-2f, 7f)
            tmpPath.lineTo(4.5f, -1f)
            tmpPath.lineTo(0f, -1f)
            tmpPath.close()
            pFill.color = Color.WHITE
            canvas.drawPath(tmpPath, pFill)
        }
        canvas.restore()
    }

    private fun drawHexThermometerIcon(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        hexR: Float,
        tempColor: Int,
        tempHighlight: Int
    ) {
        val iconScale = (hexR / 118f).coerceIn(0.80f, 1.15f)
        canvas.save()
        canvas.translate(cx, cy)
        canvas.scale(iconScale, iconScale)

        pStroke.reset()
        pStroke.isAntiAlias = true
        pStroke.style = Paint.Style.STROKE
        pStroke.strokeWidth = 2.3f
        pStroke.color = tempHighlight
        tmpRect.set(-4.2f, -15f, 4.2f, 4f)
        canvas.drawRoundRect(tmpRect, 4.2f, 4.2f, pStroke)
        canvas.drawCircle(0f, 8.5f, 7f, pStroke)

        pFill.reset()
        pFill.isAntiAlias = true
        pFill.style = Paint.Style.FILL
        pFill.color = tempColor
        canvas.drawCircle(0f, 8.5f, 4.5f, pFill)
        pFill.color = tempHighlight
        canvas.drawRect(-1.8f, -7f, 1.8f, 6.5f, pFill)

        // Subtle thermometer scale ticks on right like reference
        pStroke.strokeWidth = 1.6f
        canvas.drawLine(7f, -10f, 11f, -10f, pStroke)
        canvas.drawLine(7f, -5f, 10f, -5f, pStroke)
        canvas.drawLine(7f, 0f, 11f, 0f, pStroke)
        canvas.restore()
    }

    private fun drawHexCpuIcon(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        hexR: Float,
        accent: Int,
        highlight: Int
    ) {
        val iconScale = (hexR / 118f).coerceIn(0.80f, 1.15f)
        canvas.save()
        canvas.translate(cx, cy)
        canvas.scale(iconScale, iconScale)

        val half = 12f
        pStroke.reset()
        pStroke.isAntiAlias = true
        pStroke.style = Paint.Style.STROKE
        pStroke.strokeWidth = 2.0f
        pStroke.color = highlight
        for (i in -1..1) {
            val off = i * 6.5f
            canvas.drawLine(off, -half - 4.5f, off, -half, pStroke)
            canvas.drawLine(off, half, off, half + 4.5f, pStroke)
            canvas.drawLine(-half - 4.5f, off, -half, off, pStroke)
            canvas.drawLine(half, off, half + 4.5f, off, pStroke)
        }
        pFill.reset()
        pFill.isAntiAlias = true
        pFill.color = HudTelemetryMetrics.withAlpha(accent, 165)
        tmpRect.set(-half, -half, half, half)
        canvas.drawRoundRect(tmpRect, 4f, 4f, pFill)
        pStroke.color = highlight
        pStroke.strokeWidth = 2.2f
        canvas.drawRoundRect(tmpRect, 4f, 4f, pStroke)
        tmpRect2.set(-4.5f, -4.5f, 4.5f, 4.5f)
        pFill.color = Color.WHITE
        canvas.drawRoundRect(tmpRect2, 1.8f, 1.8f, pFill)
        canvas.restore()
    }

    private fun drawHexStorageIcon(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        hexR: Float,
        accent: Int,
        highlight: Int
    ) {
        val iconScale = (hexR / 118f).coerceIn(0.80f, 1.15f)
        canvas.save()
        canvas.translate(cx, cy)
        canvas.scale(iconScale, iconScale)

        // Stacked 3-layer database/storage cylinder matching the reference image
        val rx = 13f
        val ry = 4.6f
        pFill.reset()
        pFill.isAntiAlias = true
        pFill.style = Paint.Style.FILL
        pFill.color = HudTelemetryMetrics.withAlpha(accent, 190)

        pStroke.reset()
        pStroke.isAntiAlias = true
        pStroke.style = Paint.Style.STROKE
        pStroke.strokeWidth = 1.9f
        pStroke.color = highlight

        // Body stack
        tmpRect.set(-rx, -9f, rx, 9f)
        canvas.drawRoundRect(tmpRect, 4f, 4f, pFill)
        canvas.drawRoundRect(tmpRect, 4f, 4f, pStroke)

        // Top oval cap
        tmpRect2.set(-rx, -9f - ry * 0.7f, rx, -9f + ry * 0.7f)
        pFill.color = highlight
        canvas.drawOval(tmpRect2, pFill)

        // Layer divider curves
        pStroke.color = Color.argb(215, 255, 255, 255)
        pStroke.strokeWidth = 1.6f
        canvas.drawArc(RectF(-rx, -3f - ry * 0.6f, rx, -3f + ry * 0.6f), 0f, 180f, false, pStroke)
        canvas.drawArc(RectF(-rx, 3f - ry * 0.6f, rx, 3f + ry * 0.6f), 0f, 180f, false, pStroke)
        canvas.restore()
    }

    private fun formatDisplayTemp(tempC: Int, useFahrenheit: Boolean): String {
        return if (useFahrenheit) ((tempC * 9f / 5f) + 32f).roundToInt().toString() else tempC.toString()
    }
}
