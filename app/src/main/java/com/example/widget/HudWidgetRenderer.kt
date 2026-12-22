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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

object HudWidgetRenderer {

    private const val DEFAULT_LOGICAL_W = 1935f
    private const val BASE_H = 780f

    private const val FRAME_MARGIN = 4f
    private const val EDGE_PADDING = 18f
    private const val CLOCK_COLON_GAP = 36f

    private data class LayoutMetrics(
        val frameLeft: Float,
        val frameTop: Float,
        val frameRight: Float,
        val frameBottom: Float,
        val contentLeft: Float,
        val contentTop: Float,
        val contentRight: Float,
        val contentBottom: Float,
        val innerW: Float,
        val innerH: Float,
        val tileW: Float,
        val tileH: Float,
        val clockRight: Float,
        val gaugesLeft: Float,
        val sceneScale: Float
    )

    // Reusable Paints, Paths, and RectFs (zero BlurMaskFilter: soft glows via StaticGlassRenderer)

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
    private val tileRect = RectF()
    private val tilePath = Path()
    private val flipTopRect = RectF()
    private val flipBotRect = RectF()
    private val flipDigitPath = Path()
    private val pFlipTop = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pFlipBot = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pFlipText = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dynamicOuterBounds = RectF()
    private val outerShellPath = Path()
    private val dynamicWeatherBounds = RectF()
    private val weatherChamberPath = Path()

    private val timeFormatThreadLocal = object : ThreadLocal<SimpleDateFormat>() {
        override fun initialValue(): SimpleDateFormat = SimpleDateFormat("HH:mm", Locale.US)
    }

    private var cachedRefreshMillis: Long = -1L
    private var cachedRefreshTimeLabel: String = "Làm mới"

    private fun computeLogicalWidth(width: Float, height: Float): Float {
        if (height <= 0f) return DEFAULT_LOGICAL_W
        return (BASE_H * (width / height)).coerceIn(1210f, 2400f)
    }

    private fun computeLayoutMetrics(logicalW: Float): LayoutMetrics {
        val frameLeft = FRAME_MARGIN
        val frameRight = logicalW - FRAME_MARGIN
        val maxChamberH = (BASE_H - FRAME_MARGIN * 2f) * 0.94f
        val chamberH = min(maxChamberH, logicalW / 2.52f).coerceAtLeast(620f)
        val frameTop = (BASE_H - chamberH) * 0.5f
        val frameBottom = frameTop + chamberH

        val contentLeft = frameLeft + EDGE_PADDING
        val contentRight = frameRight - EDGE_PADDING
        val contentTop = frameTop + EDGE_PADDING
        val contentBottom = frameBottom - EDGE_PADDING
        val innerW = (contentRight - contentLeft).coerceAtLeast(1000f)
        val innerH = (contentBottom - contentTop).coerceAtLeast(560f)

        val tileH = (innerH * 0.635f).coerceIn(340f, 442f)
        val tileW = (innerW * 0.228f).coerceIn(255f, 445f)
        val clockRight = contentLeft + tileW * 2f + CLOCK_COLON_GAP
        val gaugesLeft = (contentLeft + innerW * 0.455f).coerceIn(580f, 920f)
        val sceneScale = 2.24f * (tileH / 415f).coerceIn(0.84f, 1.12f)

        return LayoutMetrics(
            frameLeft = frameLeft,
            frameTop = frameTop,
            frameRight = frameRight,
            frameBottom = frameBottom,
            contentLeft = contentLeft,
            contentTop = contentTop,
            contentRight = contentRight,
            contentBottom = contentBottom,
            innerW = innerW,
            innerH = innerH,
            tileW = tileW,
            tileH = tileH,
            clockRight = clockRight,
            gaugesLeft = gaugesLeft,
            sceneScale = sceneScale
        )
    }

    /**
     * Renders the HUD into an ARGB_8888 bitmap sized safely below Android's 1MB RemoteViews
     * Binder IPC limit while matching the launcher 5x2 cell aspect ratio edge-to-edge.
     */
    @Synchronized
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
        val layout = computeLayoutMetrics(logicalW)
        val scale = min(w / logicalW, h / BASE_H)
        val offsetX = (w - logicalW * scale) * 0.5f
        val offsetY = (h - BASE_H * scale) * 0.5f

        val m = computeWeatherReadoutMetrics(state, fonts, layout)
        computeWeatherChamberBounds(layout, m, dynamicWeatherBounds, forIconOverlay = true)
        tmpPath.reset()
        tmpPath.addRoundRect(dynamicWeatherBounds, 22f, 22f, Path.Direction.CW)

        canvas.save()
        canvas.translate(offsetX, offsetY)
        canvas.scale(scale, scale)
        canvas.clipPath(tmpPath)
        if (state.customization.showWeatherSection) {
            WeatherAnimationEngine.drawWidgetAnimatedWeatherLayer(
                canvas = canvas,
                bounds = dynamicWeatherBounds,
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
        val layout = computeLayoutMetrics(logicalW)
        val (sceneCx, _, _) = computeWeatherSceneLayout(state, fonts, layout)
        return (sceneCx / 4f).roundToInt() * 4
    }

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
        val arrowToNumGap: Float,
        val sceneCx: Float,
        val sceneCy: Float,
        val sceneScale: Float
    )

    private fun computeWeatherSceneLayout(
        state: HudTelemetryState,
        fonts: HudFonts,
        layout: LayoutMetrics
    ): Triple<Float, Float, Float> {
        val m = computeWeatherReadoutMetrics(state, fonts, layout)
        return Triple(m.sceneCx, m.sceneCy, m.sceneScale)
    }

    /**
     * Dedicated weather chamber strictly right of the clock digits and above the date/gauge area.
     * When [forIconOverlay] is true (ViewFlipper frames rendered above the base temp digits),
     * keeps the right edge strictly left of the temperature readout.
     */
    private fun computeWeatherChamberBounds(
        layout: LayoutMetrics,
        metrics: WeatherReadoutMetrics,
        out: RectF,
        forIconOverlay: Boolean = false
    ) {
        val left = (layout.clockRight + 2f).coerceAtMost(layout.frameRight - 220f)
        val top = layout.contentTop - 4f
        val bottom = layout.contentTop + layout.tileH + 10f
        val right = if (forIconOverlay) {
            (metrics.tempX - 2f).coerceAtLeast(left + 160f)
        } else {
            layout.frameRight - 10f
        }
        out.set(left, top, right, bottom)
    }

    private fun computeWeatherReadoutMetrics(
        state: HudTelemetryState,
        fonts: HudFonts,
        layout: LayoutMetrics
    ): WeatherReadoutMetrics {
        val unitLabel = if (state.useFahrenheit) "F" else "C"
        val currentVal = state.currentTempC?.let { formatDisplayTemp(it, state.useFahrenheit) } ?: "--"
        val highVal = state.highTempC?.let { formatDisplayTemp(it, state.useFahrenheit) } ?: "--"
        val lowVal = state.lowTempC?.let { formatDisplayTemp(it, state.useFahrenheit) } ?: "--"

        val mainTempText = "${currentVal}°"
        val highText = "${highVal}°"
        val lowText = "${lowVal}°"
        val shadowColor = Color.argb(95, 0, 0, 0)

        var weatherScale = (layout.tileH / 340f).coerceIn(0.88f, 1.24f)
        val availWeatherW = (layout.contentRight - layout.clockRight).coerceAtLeast(420f)
        val maxReadoutW = availWeatherW * 0.56f

        val tempPaint = Paint(CRISP_TEXT_FLAGS).apply {
            color = Color.WHITE
            typeface = fonts.vietnam
            letterSpacing = -0.02f
            setShadowLayer(4f, 0f, 1.5f, shadowColor)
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

        fun measureTotalWidth(scale: Float): Pair<Float, Float> {
            tempPaint.textSize = 152f * scale
            unitPaint.textSize = 40f * scale
            hiLoPaint.textSize = 36f * scale
            val mainNumW = tempPaint.measureText(mainTempText)
            val unitW = unitPaint.measureText(unitLabel)
            val unitOverlap = 10f * scale
            val tempBlockW = (mainNumW - unitOverlap).coerceAtLeast(mainNumW * 0.7f) + unitW
            val hiLoTextW = maxOf(hiLoPaint.measureText(highText), hiLoPaint.measureText(lowText))
            val padX = 14f * scale
            val arrowColW = 18f * scale
            val arrowToNumGap = 7f * scale
            val boxW = padX * 2f + arrowColW + arrowToNumGap + hiLoTextW
            val gapToCard = 16f * scale
            return (tempBlockW + gapToCard + boxW) to boxW
        }

        val (initialW, _) = measureTotalWidth(weatherScale)
        if (initialW > maxReadoutW && initialW > 0f) {
            weatherScale = (weatherScale * (maxReadoutW / initialW)).coerceAtLeast(0.68f)
        }

        tempPaint.textSize = 152f * weatherScale
        unitPaint.textSize = 40f * weatherScale
        hiLoPaint.textSize = 36f * weatherScale

        val mainNumW = tempPaint.measureText(mainTempText)
        val unitW = unitPaint.measureText(unitLabel)
        val unitOverlap = 10f * weatherScale
        val tempBlockW = (mainNumW - unitOverlap).coerceAtLeast(mainNumW * 0.7f) + unitW
        val hiLoTextW = maxOf(hiLoPaint.measureText(highText), hiLoPaint.measureText(lowText))

        val padX = 14f * weatherScale
        val arrowColW = 18f * weatherScale
        val arrowToNumGap = 7f * weatherScale
        val boxW = padX * 2f + arrowColW + arrowToNumGap + hiLoTextW
        val gapToCard = 16f * weatherScale

        val digitBounds = android.graphics.Rect()
        tempPaint.getTextBounds("88", 0, 2, digitBounds)
        val capHeight = (-digitBounds.top.toFloat()).coerceAtLeast(tempPaint.textSize * 0.68f)

        val zoneTop = layout.contentTop + 34f
        val zoneBot = layout.contentTop + layout.tileH - 6f
        val readoutCenterY = (zoneTop + zoneBot) * 0.5f - 14f * weatherScale
        val tempBaselineY = readoutCenterY + capHeight * 0.5f

        val boxH = (capHeight + 16f * weatherScale).coerceIn(88f, 160f)
        val boxRight = layout.contentRight
        val boxLeft = boxRight - boxW
        val boxTop = readoutCenterY - boxH * 0.5f
        val boxBottom = readoutCenterY + boxH * 0.5f
        val boxRect = RectF(boxLeft, boxTop, boxRight, boxBottom)

        val tempX = boxLeft - gapToCard - tempBlockW
        val unitX = tempX + (mainNumW - unitOverlap).coerceAtLeast(mainNumW * 0.7f)

        val sceneLeftOverlap = layout.clockRight - 14f
        val sceneRightBound = tempX - 10f
        val sceneCx = (sceneLeftOverlap + sceneRightBound) * 0.5f
        val sceneCy = layout.contentTop + layout.tileH * 0.54f
        val availIconW = (sceneRightBound - sceneLeftOverlap).coerceAtLeast(220f)
        val fittedScale = minOf(
            layout.sceneScale,
            layout.tileH / 186f,
            availIconW / 248f
        ).coerceIn(1.36f, 2.34f)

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
            arrowToNumGap = arrowToNumGap,
            sceneCx = sceneCx,
            sceneCy = sceneCy,
            sceneScale = fittedScale
        )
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
        val layout = computeLayoutMetrics(logicalW)
        val scale = min(width / logicalW, height / BASE_H)
        val offsetX = (width - logicalW * scale) * 0.5f
        val offsetY = (height - BASE_H * scale) * 0.5f
        val renderAnimatedFx = includeWeatherLayer && includeWeatherEffects

        canvas.save()
        canvas.translate(offsetX, offsetY)
        canvas.scale(scale, scale)

        val outerCornerRadius = drawOuterFrame(
            canvas = canvas,
            layout = layout,
            state = state,
            animTimeSec = 0f
        )
        canvas.save()
        if (outerCornerRadius <= 0.5f) {
            canvas.clipRect(dynamicOuterBounds)
        } else {
            canvas.clipPath(outerShellPath)
        }
        WeatherAnimationEngine.drawAtmosphereBackdrop(
            canvas = canvas,
            bounds = dynamicOuterBounds,
            effect = state.weatherEffect,
            isDay = state.isDay,
            animTimeSec = 0f,
            drawStaticPart = true,
            drawAnimatedPart = false
        )
        drawFlipClock(canvas, layout, state, fonts, 0f, clockFlipProgress)
        if (state.customization.showWeatherSection) {
            drawWeatherSection(
                canvas = canvas,
                layout = layout,
                state = state,
                fonts = fonts,
                animTimeSec = if (renderAnimatedFx) animTimeSec else 0f,
                includeWeatherScene = includeWeatherLayer,
                includeWeatherEffects = renderAnimatedFx
            )
        }
        drawDateAndLocation(canvas, layout, state, fonts)
        drawBottomGauges(canvas, layout, state, fonts, 0f)
        canvas.restore()

        canvas.restore()
        canvas.drawFilter = prevFilter
    }

    private fun drawOuterFrame(
        canvas: Canvas,
        layout: LayoutMetrics,
        state: HudTelemetryState,
        animTimeSec: Float
    ): Float {
        dynamicOuterBounds.set(layout.frameLeft, layout.frameTop, layout.frameRight, layout.frameBottom)
        val cornerRadius = com.example.model.WidgetCornerRadius.toLogicalRadius(
            cornerRadiusDp = state.customization.widgetCornerRadiusDp,
            logicalHeight = BASE_H,
            maxRadius = minOf(dynamicOuterBounds.width(), dynamicOuterBounds.height()) * 0.48f
        )
        outerShellPath.reset()
        outerShellPath.addRoundRect(dynamicOuterBounds, cornerRadius, cornerRadius, Path.Direction.CW)

        val customBg = state.customization.backgroundTintArgb
        val isCustomBg = customBg != 0xFF0A1220.toInt()
        val topShell = if (isCustomBg) customBg else Color.rgb(255, 255, 255)
        val botShell = if (isCustomBg) {
            HudTelemetryMetrics.lerpRgb(customBg, Color.BLACK, 0.28f)
        } else {
            Color.rgb(245, 247, 251)
        }
        // Crystal-clear 3D Liquid Glass outer chamber with thin delicate bevel border
        LiquidGlassEffects.drawLiquidGlassChamber(
            canvas = canvas,
            path = outerShellPath,
            bounds = dynamicOuterBounds,
            baseTopColor = topShell,
            baseBottomColor = botShell,
            accentColor = state.customization.accentColorArgb,
            opacity = state.panelOpacity,
            animTimeSec = animTimeSec,
            cornerBevelWidth = 1.2f,
            isOuterShell = true
        )

        return cornerRadius
    }

    private fun drawFlipClock(
        canvas: Canvas,
        layout: LayoutMetrics,
        state: HudTelemetryState,
        fonts: HudFonts,
        animTimeSec: Float,
        clockFlipProgress: Float = 1f
    ) {
        val tileW = layout.tileW
        val tileH = layout.tileH
        val hourPair = state.hourText.padStart(2, '0').take(2)
        val minutePair = state.minuteText.padStart(2, '0').take(2)
        val oldHourPair = state.prevHourText.ifBlank { hourPair }.padStart(2, '0').take(2)
        val oldMinutePair = state.prevMinuteText.ifBlank { minutePair }.padStart(2, '0').take(2)

        val x1 = layout.contentLeft
        val topY = layout.contentTop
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
                textSize = 26f
                typeface = fonts.orbitron
                textAlign = Paint.Align.RIGHT
                setShadowLayer(4f, 0f, 1f, Color.argb(120, 0, 0, 0))
            }
            canvas.drawText(":$secStr", x2 + tileW - 14f, topY + tileH - 14f, secPaint)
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
        val radius = 26f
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
            // HTC Sense split-flap UPWARD flip ("lật lên"):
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

                val revealedShadowAlpha = ((1f - k) * 65f).roundToInt().coerceIn(0, 80)
                if (revealedShadowAlpha > 4) {
                    pFill.reset()
                    pFill.shader = MemoryManagementEngine.getOrCreateTwoColorLinearGradient(
                        x, midY, x, y + h,
                        Color.argb(revealedShadowAlpha, 0, 0, 0),
                        Color.TRANSPARENT,
                        Shader.TileMode.CLAMP
                    )
                    canvas.save()
                    canvas.clipRect(x, midY, x + w, y + h)
                    canvas.clipPath(tilePath)
                    canvas.drawRect(x, midY, x + w, y + h, pFill)
                    canvas.restore()
                }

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

                pStroke.reset()
                pStroke.style = Paint.Style.STROKE
                pStroke.strokeWidth = 1.6f
                pStroke.color = Color.argb((170 * (1f - k * 0.5f)).roundToInt(), 255, 255, 255)
                canvas.drawLine(x + 12f, y + h - 1.5f, x + w - 12f, y + h - 1.5f, pStroke)
                canvas.restore()
            } else {
                val k = ((p - 0.5f) / 0.5f).coerceIn(0f, 1f)
                val sinVal = sin(k * PI * 0.5).toFloat().coerceAtLeast(0.02f)
                val perspectiveW = 1f + 0.045f * sin((1f - k) * PI * 0.5).toFloat()

                val underShadowAlpha = ((1f - k) * 65f).roundToInt().coerceIn(0, 80)
                if (underShadowAlpha > 4) {
                    pFill.reset()
                    pFill.shader = MemoryManagementEngine.getOrCreateTwoColorLinearGradient(
                        x, midY, x, y,
                        Color.argb(underShadowAlpha, 0, 0, 0),
                        Color.TRANSPARENT,
                        Shader.TileMode.CLAMP
                    )
                    canvas.save()
                    canvas.clipRect(x, y, x + w, midY)
                    canvas.clipPath(tilePath)
                    canvas.drawRect(x, y, x + w, midY, pFill)
                    canvas.restore()
                }

                canvas.save()
                canvas.clipRect(x - 16f, y - 16f, x + w + 16f, midY)
                canvas.scale(perspectiveW, sinVal, cx, midY)
                drawFlipTileCardFace(canvas, tileRect, tilePath, radius, newText, fonts, state, animTimeSec)

                val shadeAlpha = ((1f - k * 0.7f) * 72f).roundToInt().coerceIn(0, 80)
                pFill.reset()
                pFill.shader = MemoryManagementEngine.getOrCreateTwoColorLinearGradient(
                    x, y, x, midY,
                    Color.argb(shadeAlpha, 255, 255, 255),
                    Color.TRANSPARENT,
                    Shader.TileMode.CLAMP
                )
                canvas.save()
                canvas.clipPath(tilePath)
                canvas.drawRect(x, y, x + w, midY, pFill)
                canvas.restore()

                pStroke.reset()
                pStroke.style = Paint.Style.STROKE
                pStroke.strokeWidth = 1.6f
                pStroke.color = Color.argb(180, 255, 255, 255)
                canvas.drawLine(x + 12f, y + 1.5f, x + w - 12f, y + 1.5f, pStroke)
                canvas.restore()
            }
        }

        // Subtle neutral flip horizontal seam across middle
        pStroke.reset()
        pStroke.isAntiAlias = true
        pStroke.color = Color.argb(95, 0, 0, 0)
        pStroke.strokeWidth = 2.4f
        canvas.drawLine(x + 2f, midY, x + w - 2f, midY, pStroke)

        pStroke.color = Color.argb(125, 255, 255, 255)
        pStroke.strokeWidth = 1.2f
        canvas.drawLine(x + 2f, midY + 2.2f, x + w - 2f, midY + 2.2f, pStroke)

        // Left & right cylindrical hinge pins
        drawHingePin(canvas, x - 4f, midY - 18f, 12f, 36f)
        drawHingePin(canvas, x + w - 8f, midY - 18f, 12f, 36f)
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

        // Crystal-clear transparent glass card body (zero milky frost, pure optical sheen)
        val tileTint = (4 + state.panelOpacity.coerceIn(0f, 1f) * 18f).roundToInt().coerceIn(4, 24)
        flipTopRect.set(x, y, x + w, y + h * 0.5f)
        flipBotRect.set(x, y + h * 0.5f, x + w, y + h)

        pFlipTop.reset()
        pFlipTop.isAntiAlias = true
        pFlipTop.shader = MemoryManagementEngine.getOrCreateTwoColorLinearGradient(
            x, y, x, y + h * 0.5f,
            Color.argb((tileTint + 10).coerceAtMost(32), 255, 255, 255),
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
        val dy = 66f
        LiquidGlassEffects.drawLiquidGlassColonDot(canvas, cx, cy - dy, 13f)
        LiquidGlassEffects.drawLiquidGlassColonDot(canvas, cx, cy + dy, 13f)
    }

    private fun drawWeatherSection(
        canvas: Canvas,
        layout: LayoutMetrics,
        state: HudTelemetryState,
        fonts: HudFonts,
        animTimeSec: Float,
        includeWeatherScene: Boolean = true,
        includeWeatherEffects: Boolean = state.customization.enableWidgetWeatherAnimation
    ) {
        val m = computeWeatherReadoutMetrics(state, fonts, layout)
        val s = m.weatherScale

        computeWeatherChamberBounds(layout, m, dynamicWeatherBounds, forIconOverlay = false)
        weatherChamberPath.reset()
        weatherChamberPath.addRoundRect(dynamicWeatherBounds, 22f, 22f, Path.Direction.CW)

        if (includeWeatherEffects) {
            // Draw animated sky & rain/snow/fog overlays strictly inside the weather chamber UNDER icon and text
            canvas.save()
            canvas.clipPath(weatherChamberPath)
            WeatherAnimationEngine.drawAtmosphereBackdrop(
                canvas = canvas,
                bounds = dynamicWeatherBounds,
                effect = state.weatherEffect,
                isDay = state.isDay,
                animTimeSec = animTimeSec,
                drawStaticPart = false,
                drawAnimatedPart = true
            )
            WeatherAnimationEngine.drawWeatherParticlesOverlay(
                canvas = canvas,
                bounds = dynamicWeatherBounds,
                effect = state.weatherEffect,
                animTimeSec = animTimeSec
            )
            canvas.restore()
        }

        if (includeWeatherScene) {
            canvas.save()
            canvas.clipPath(weatherChamberPath)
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

        // 1. Realtime temperature + unit rendered in 3D Liquid Glass matching Flip Clock digits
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

        // 2. Two separate small borderless Liquid Glass background pills for High (↑) & Low (↓),
        // centered symmetrically on readoutCenterY alongside the realtime temperature
        val box = m.boxRect
        val splitGap = (8f * s).coerceIn(5f, 12f)
        val highBox = RectF(box.left, box.top, box.right, m.readoutCenterY - splitGap * 0.5f)
        val lowBox = RectF(box.left, m.readoutCenterY + splitGap * 0.5f, box.right, box.bottom)
        val cardRadius = minOf(15f * s, highBox.height() * 0.42f)

        val highColor = Color.parseColor("#FF6B5B")
        val lowColor = Color.parseColor("#60EA82")

        fun drawMiniTempCard(cardRect: RectF, accent: Int) {
            tmpPath.reset()
            tmpPath.addRoundRect(cardRect, cardRadius, cardRadius, Path.Direction.CW)

            // Borderless translucent tinted liquid glass background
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

        drawMiniTempCard(highBox, highColor)
        drawMiniTempCard(lowBox, lowColor)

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

        val zoneBot = layout.contentTop + layout.tileH - 6f
        val stripLeftBound = maxOf(m.tempX - 18f * s, m.sceneCx + 224f * m.sceneScale * 0.44f)
        val stripRightBound = layout.contentRight
        val stripMaxW = (stripRightBound - stripLeftBound).coerceAtLeast(180f)
        val stripCx = ((m.tempX + box.right) * 0.5f).coerceAtLeast(stripLeftBound + stripMaxW * 0.48f)
        val stripCy = (box.bottom + 25f * s).coerceAtMost(zoneBot - 6f)
        LiquidGlassEffects.drawWeatherSecondaryMetricsRow(
            canvas = canvas,
            centerX = stripCx,
            centerY = stripCy,
            maxWidth = stripMaxW,
            baseTextSize = (28.5f * s).coerceIn(20f, 34f),
            state = state,
            typeface = fonts.vietnam
        )

        drawWeatherRefreshPill(canvas, layout.contentRight, layout.contentTop, state, fonts)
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
        drawRefreshGlyph(
            canvas = canvas,
            cx = iconCx,
            cy = iconCy,
            r = iconSize * 0.45f,
            color = Color.WHITE
        )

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

    private fun formatDisplayTemp(tempC: Int, useFahrenheit: Boolean): String {
        return if (useFahrenheit) ((tempC * 9f / 5f) + 32f).roundToInt().toString() else tempC.toString()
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

    private fun drawDateAndLocation(
        canvas: Canvas,
        layout: LayoutMetrics,
        state: HudTelemetryState,
        fonts: HudFonts
    ) {
        val leftX = layout.contentLeft
        val gaugesLeft = layout.gaugesLeft
        val maxTextW = (gaugesLeft - leftX - 24f).coerceAtLeast(360f)
        val shadowColor = Color.argb(105, 0, 0, 0)
        val heightFactor = (layout.innerH / 680f).coerceIn(0.84f, 1.08f) *
            state.customization.fontScale.coerceIn(0.85f, 1.15f)
        val spacing = state.customization.spacingScale.coerceIn(0.85f, 1.15f)

        val zoneTop = layout.contentTop + layout.tileH + 14f
        val zoneBottom = layout.contentBottom - 6f
        val zoneH = (zoneBottom - zoneTop).coerceAtLeast(130f)

        val step1 = min(56f * heightFactor * spacing, zoneH * 0.34f)
        val step2 = min(54f * heightFactor * spacing, zoneH * 0.34f)
        val dateY = (zoneTop + (zoneH - step1 - step2) * 0.35f + 36f * heightFactor)
            .coerceIn(zoneTop + 34f, zoneBottom - step1 - step2)
        val lunarY = dateY + step1
        val locationY = if (state.customization.showLunarDate) lunarY + step2 else dateY + step2

        val datePaint = Paint(CRISP_TEXT_FLAGS).apply {
            color = Color.WHITE
            textSize = 50f * heightFactor
            typeface = fonts.vietnam
            setShadowLayer(4f, 0f, 1.5f, shadowColor)
        }
        val dateW = datePaint.measureText(state.gregorianDateText)
        if (dateW > maxTextW && dateW > 0f) {
            datePaint.textSize *= (maxTextW / dateW)
        }
        canvas.drawText(state.gregorianDateText, leftX, dateY, datePaint)

        if (state.customization.showLunarDate) {
            val lunarPaint = Paint(CRISP_TEXT_FLAGS).apply {
                color = Color.parseColor("#E4E4E7")
                textSize = 40f * heightFactor
                typeface = fonts.vietnam
                setShadowLayer(3.5f, 0f, 1.5f, shadowColor)
            }
            val lunarW = lunarPaint.measureText(state.lunarDateText)
            if (lunarW > maxTextW && lunarW > 0f) {
                lunarPaint.textSize *= (maxTextW / lunarW)
            }
            canvas.drawText(state.lunarDateText, leftX, lunarY, lunarPaint)
        }

        val pinRadius = 16.5f * heightFactor
        val pinCenterX = leftX + pinRadius
        val pinCenterY = locationY - 13f * heightFactor
        drawLocationPin(canvas, pinCenterX, pinCenterY, pinRadius)

        val cityPaint = Paint(CRISP_TEXT_FLAGS).apply {
            color = Color.WHITE
            textSize = 43f * heightFactor
            typeface = fonts.vietnam
            setShadowLayer(3.5f, 0f, 1.5f, shadowColor)
        }
        val maxCityW = (maxTextW - 46f).coerceAtLeast(240f)
        val cityW = cityPaint.measureText(state.locationName)
        if (cityW > maxCityW && cityW > 0f) {
            cityPaint.textSize *= (maxCityW / cityW)
        }
        canvas.drawText(state.locationName, leftX + pinRadius * 2f + 12f, locationY, cityPaint)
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

    private fun drawBottomGauges(
        canvas: Canvas,
        layout: LayoutMetrics,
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

        val gaugesLeft = layout.gaugesLeft
        val gaugesRight = layout.contentRight
        val totalW = gaugesRight - gaugesLeft
        val slotW = totalW / 4f

        val gaugesTop = layout.contentTop + layout.tileH + 10f
        val gaugesZoneH = (layout.contentBottom - gaugesTop).coerceAtLeast(165f)
        val pillH = (29f * (gaugesZoneH / 230f)).coerceIn(25f, 32f)
        val orbToPillGap = 5f
        val maxArcByHeight = (gaugesZoneH - 6f - orbToPillGap - pillH) / 1.74f
        val arcRadius = min(slotW * 0.368f, maxArcByHeight).coerceIn(62f, 95f)
        val ringHalfStroke = 5.5f
        val arcOuterR = arcRadius + ringHalfStroke
        val orbRadius = arcRadius * 0.74f
        val unitTotalH = arcOuterR + orbRadius + orbToPillGap + pillH
        val unitTop = gaugesTop + ((gaugesZoneH - unitTotalH) * 0.5f).coerceAtLeast(0f)
        val cy = unitTop + arcOuterR
        val pillCenterY = cy + orbRadius + orbToPillGap + pillH * 0.5f

        val firstCx = gaugesLeft + arcOuterR
        val lastCx = gaugesRight - arcOuterR
        val stepX = if (enabledTabs.size > 1) (lastCx - firstCx) / (enabledTabs.size - 1).toFloat() else 0f
        val maxPillW = ((lastCx - firstCx) / 3f - 14f).coerceAtLeast(106f)

        // Subtle short vertical separators between visible gauges
        if (enabledTabs.size > 1) {
            pStroke.reset()
            pStroke.isAntiAlias = true
            pStroke.style = Paint.Style.STROKE
            pStroke.strokeWidth = 1.0f
            pStroke.color = Color.argb(26, 255, 255, 255)
            for (i in 0 until enabledTabs.size - 1) {
                val sx = firstCx + stepX * (i + 0.5f)
                canvas.drawLine(sx, unitTop + 10f, sx, pillCenterY + pillH * 0.5f - 3f, pStroke)
            }
        }

        enabledTabs.forEachIndexed { idx, tabKind ->
            val cx = if (enabledTabs.size == 1) (firstCx + lastCx) * 0.5f else firstCx + stepX * idx
            when (tabKind) {
                0 -> drawBatteryGauge(canvas, cx, cy, arcRadius, orbRadius, pillCenterY, pillH, maxPillW, state, fonts, animTimeSec)
                1 -> drawTempGauge(canvas, cx, cy, arcRadius, orbRadius, pillCenterY, pillH, maxPillW, state, fonts, animTimeSec)
                2 -> drawRamGauge(canvas, cx, cy, arcRadius, orbRadius, pillCenterY, pillH, maxPillW, state, fonts, animTimeSec)
                3 -> drawStorageGauge(canvas, cx, cy, arcRadius, orbRadius, pillCenterY, pillH, maxPillW, state, fonts, animTimeSec)
            }
        }
    }

    private fun drawBatteryGauge(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        arcRadius: Float,
        orbRadius: Float,
        pillCenterY: Float,
        pillH: Float,
        maxPillW: Float,
        state: HudTelemetryState,
        fonts: HudFonts,
        animTimeSec: Float
    ) {
        val batColor = HudTelemetryMetrics.resolveBatteryColorArgb(state.batteryPercent)
        val batHighlight = HudTelemetryMetrics.resolveBatteryHighlightArgb(state.batteryPercent)
        val ratio = (state.batteryPercent / 100f).coerceIn(0f, 1f)

        drawCircularGaugeShell(
            canvas = canvas,
            cx = cx,
            cy = cy,
            arcRadius = arcRadius,
            orbRadius = orbRadius,
            pillCenterY = pillCenterY,
            pillH = pillH,
            maxPillW = maxPillW,
            ratio = ratio,
            accentColor = batColor,
            highlightColor = batHighlight,
            bottomLabel = "PIN",
            animTimeSec = animTimeSec,
            wavePhase = 0f,
            fonts = fonts
        )

        drawOrbBatteryIcon(
            canvas = canvas,
            cx = cx,
            cy = cy - orbRadius * 0.34f,
            orbRadius = orbRadius,
            batColor = batColor,
            batHighlight = batHighlight,
            percent = state.batteryPercent,
            isCharging = state.isCharging
        )

        drawOrbPrimaryReadout(
            canvas = canvas,
            cx = cx,
            y = cy + orbRadius * 0.25f,
            text = "${state.batteryPercent}%",
            textSize = orbRadius * 0.38f,
            color = Color.WHITE,
            neonGlowColor = batColor,
            fonts = fonts
        )

        if (state.isCharging) {
            drawOrbSubReadout(
                canvas = canvas,
                cx = cx,
                y = cy + orbRadius * 0.58f,
                text = "Đang sạc",
                textSize = orbRadius * 0.21f,
                color = batHighlight,
                fonts = fonts
            )
        }
    }

    private fun drawTempGauge(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        arcRadius: Float,
        orbRadius: Float,
        pillCenterY: Float,
        pillH: Float,
        maxPillW: Float,
        state: HudTelemetryState,
        fonts: HudFonts,
        animTimeSec: Float
    ) {
        val tempC = state.batteryTempC
        val tempColor = HudTelemetryMetrics.resolveTemperatureColorArgb(tempC)
        val tempHighlight = HudTelemetryMetrics.resolveTemperatureHighlightArgb(tempC)
        val ratio = (tempC / 50f).coerceIn(0.04f, 1f)
        val statusText = HudTelemetryMetrics.resolveTemperatureStatusLabel(tempC)

        drawCircularGaugeShell(
            canvas = canvas,
            cx = cx,
            cy = cy,
            arcRadius = arcRadius,
            orbRadius = orbRadius,
            pillCenterY = pillCenterY,
            pillH = pillH,
            maxPillW = maxPillW,
            ratio = ratio,
            accentColor = tempColor,
            highlightColor = tempHighlight,
            bottomLabel = "NHIỆT ĐỘ",
            animTimeSec = animTimeSec,
            wavePhase = 1.4f,
            fonts = fonts
        )

        drawOrbThermometerIcon(
            canvas = canvas,
            cx = cx,
            cy = cy - orbRadius * 0.38f,
            orbRadius = orbRadius,
            tempColor = tempColor,
            tempHighlight = tempHighlight
        )

        val tempDisplay = if (state.useFahrenheit) {
            val f = (tempC * 9f / 5f) + 32f
            String.format(Locale.US, "%.1f°F", f)
        } else {
            String.format(Locale.US, "%.1f°C", tempC)
        }
        drawOrbPrimaryReadout(
            canvas = canvas,
            cx = cx,
            y = cy + orbRadius * 0.20f,
            text = tempDisplay,
            textSize = orbRadius * 0.32f,
            color = Color.WHITE,
            neonGlowColor = tempColor,
            fonts = fonts
        )
        drawOrbSubReadout(
            canvas = canvas,
            cx = cx,
            y = cy + orbRadius * 0.56f,
            text = statusText,
            textSize = orbRadius * 0.24f,
            color = tempHighlight,
            fonts = fonts
        )
    }

    private fun drawRamGauge(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        arcRadius: Float,
        orbRadius: Float,
        pillCenterY: Float,
        pillH: Float,
        maxPillW: Float,
        state: HudTelemetryState,
        fonts: HudFonts,
        animTimeSec: Float
    ) {
        val purple = Color.parseColor("#B967FF")
        val purpleHi = Color.parseColor("#F0C9FF")
        val ratio = (state.ramUsedPercent / 100f).coerceIn(0f, 1f)

        drawCircularGaugeShell(
            canvas = canvas,
            cx = cx,
            cy = cy,
            arcRadius = arcRadius,
            orbRadius = orbRadius,
            pillCenterY = pillCenterY,
            pillH = pillH,
            maxPillW = maxPillW,
            ratio = ratio,
            accentColor = purple,
            highlightColor = purpleHi,
            bottomLabel = "RAM",
            animTimeSec = animTimeSec,
            wavePhase = 2.6f,
            fonts = fonts
        )

        drawOrbCpuIcon(canvas, cx, cy - orbRadius * 0.36f, orbRadius, purple, purpleHi)

        drawOrbPrimaryReadout(
            canvas = canvas,
            cx = cx,
            y = cy + orbRadius * 0.20f,
            text = "${state.ramUsedPercent}%",
            textSize = orbRadius * 0.37f,
            color = Color.WHITE,
            neonGlowColor = purple,
            fonts = fonts
        )

        val ramRatioText = HudTelemetryMetrics.formatCapacityRatio(state.ramUsedGb, state.ramTotalGb)
        drawOrbSubReadout(
            canvas = canvas,
            cx = cx,
            y = cy + orbRadius * 0.54f,
            text = ramRatioText,
            textSize = orbRadius * 0.22f,
            color = Color.parseColor("#F5E8FF"),
            fonts = fonts
        )
    }

    private fun drawStorageGauge(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        arcRadius: Float,
        orbRadius: Float,
        pillCenterY: Float,
        pillH: Float,
        maxPillW: Float,
        state: HudTelemetryState,
        fonts: HudFonts,
        animTimeSec: Float
    ) {
        val cyan = Color.parseColor("#00E5FF")
        val cyanHi = Color.parseColor("#C7F9FF")
        val ratio = (state.storageUsedPercent / 100f).coerceIn(0f, 1f)

        drawCircularGaugeShell(
            canvas = canvas,
            cx = cx,
            cy = cy,
            arcRadius = arcRadius,
            orbRadius = orbRadius,
            pillCenterY = pillCenterY,
            pillH = pillH,
            maxPillW = maxPillW,
            ratio = ratio,
            accentColor = cyan,
            highlightColor = cyanHi,
            bottomLabel = "BỘ NHỚ",
            animTimeSec = animTimeSec,
            wavePhase = 4.0f,
            fonts = fonts
        )

        drawOrbStorageIcon(canvas, cx, cy - orbRadius * 0.36f, orbRadius, cyan, cyanHi)

        drawOrbPrimaryReadout(
            canvas = canvas,
            cx = cx,
            y = cy + orbRadius * 0.20f,
            text = "${state.storageUsedPercent}%",
            textSize = orbRadius * 0.37f,
            color = Color.WHITE,
            neonGlowColor = cyan,
            fonts = fonts
        )

        val storageRatioText = HudTelemetryMetrics.formatCapacityRatio(state.storageUsedGb, state.storageTotalGb)
        drawOrbSubReadout(
            canvas = canvas,
            cx = cx,
            y = cy + orbRadius * 0.54f,
            text = storageRatioText,
            textSize = orbRadius * 0.22f,
            color = Color.parseColor("#E0FBFF"),
            fonts = fonts
        )
    }

    private fun drawCircularGaugeShell(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        arcRadius: Float,
        orbRadius: Float,
        pillCenterY: Float,
        pillH: Float,
        maxPillW: Float,
        ratio: Float,
        accentColor: Int,
        highlightColor: Int,
        bottomLabel: String,
        animTimeSec: Float,
        wavePhase: Float,
        fonts: HudFonts
    ) {
        val glass = 0.85f
        val startAngle = 135f
        val maxSweep = 270f
        val activeSweep = (maxSweep * ratio).coerceIn(4f, maxSweep)
        val arcRect = RectF(cx - arcRadius, cy - arcRadius, cx + arcRadius, cy + arcRadius)

        // 1. Smooth clear-glass outer track ring (no tick marks or scale numbers)
        pStroke.reset()
        pStroke.isAntiAlias = true
        pStroke.style = Paint.Style.STROKE
        pStroke.strokeWidth = 9.5f
        pStroke.strokeCap = Paint.Cap.ROUND
        pStroke.color = Color.argb(30, 255, 255, 255)
        canvas.drawArc(arcRect, startAngle, maxSweep, false, pStroke)

        pStroke.strokeWidth = 1.2f
        pStroke.color = Color.argb((58 * glass).roundToInt(), 255, 255, 255)
        canvas.drawArc(
            RectF(cx - arcRadius - 4.2f, cy - arcRadius - 4.2f, cx + arcRadius + 4.2f, cy + arcRadius + 4.2f),
            startAngle, maxSweep, false, pStroke
        )

        // 2. Multi-layer smooth NEON active progress arc
        // Layer A: Wide outer neon bloom (zero BlurMaskFilter)
        com.example.graphics.StaticGlassRenderer.drawSoftGlowArc(
            canvas = canvas,
            rect = arcRect,
            startAngle = startAngle,
            sweepAngle = activeSweep,
            baseStrokeWidth = 14f,
            color = HudTelemetryMetrics.withAlpha(accentColor, (145 * glass).roundToInt()),
            paint = pGlow,
            blurRadiusPx = 10f
        )

        // Layer B: Tight high-energy neon halo (zero BlurMaskFilter)
        com.example.graphics.StaticGlassRenderer.drawSoftGlowArc(
            canvas = canvas,
            rect = arcRect,
            startAngle = startAngle,
            sweepAngle = activeSweep,
            baseStrokeWidth = 10f,
            color = HudTelemetryMetrics.withAlpha(highlightColor, (180 * glass).roundToInt()),
            paint = pGlow,
            blurRadiusPx = 5f
        )

        // Layer C: Vivid neon gradient tube body
        pStroke.reset()
        pStroke.isAntiAlias = true
        pStroke.style = Paint.Style.STROKE
        pStroke.strokeWidth = 9.5f
        pStroke.strokeCap = Paint.Cap.ROUND
        pStroke.shader = MemoryManagementEngine.getOrCreateTwoColorLinearGradient(
            cx - arcRadius, cy, cx + arcRadius, cy,
            accentColor,
            highlightColor,
            Shader.TileMode.CLAMP
        )
        canvas.drawArc(arcRect, startAngle, activeSweep, false, pStroke)
        pStroke.shader = null

        // Layer D: White-hot inner neon filament core
        pStroke.reset()
        pStroke.isAntiAlias = true
        pStroke.style = Paint.Style.STROKE
        pStroke.strokeWidth = 2.8f
        pStroke.strokeCap = Paint.Cap.ROUND
        pStroke.color = Color.argb((225 * glass).roundToInt(), 255, 255, 255)
        canvas.drawArc(arcRect, startAngle, activeSweep, false, pStroke)

        // Luminous smooth neon tip glow bead at end of progress arc
        val tipRad = (startAngle + activeSweep) * PI / 180.0
        val tipX = cx + (arcRadius * cos(tipRad)).toFloat()
        val tipY = cy + (arcRadius * sin(tipRad)).toFloat()
        com.example.graphics.StaticGlassRenderer.drawSoftGlowFillCircle(
            canvas = canvas,
            cx = tipX,
            cy = tipY,
            radius = 6.5f,
            color = HudTelemetryMetrics.withAlpha(highlightColor, 215),
            paint = pGlow,
            blurRadiusPx = 6f
        )
        pFill.reset()
        pFill.isAntiAlias = true
        pFill.style = Paint.Style.FILL
        pFill.color = Color.WHITE
        canvas.drawCircle(tipX, tipY, 4.2f, pFill)

        // 3. Crystal-clear 3D glass sphere orb with neon outer rim aura
        com.example.graphics.StaticGlassRenderer.drawSoftGlowCircle(
            canvas = canvas,
            cx = cx,
            cy = cy,
            radius = orbRadius + 1f,
            baseStrokeWidth = 4.5f,
            color = HudTelemetryMetrics.withAlpha(accentColor, (110 * glass).roundToInt()),
            paint = pGlow,
            blurRadiusPx = 7f
        )

        pFill.reset()
        pFill.isAntiAlias = true
        pFill.shader = MemoryManagementEngine.getOrCreateRadialGradient(
            cx - orbRadius * 0.28f,
            cy - orbRadius * 0.30f,
            orbRadius * 1.25f,
            intArrayOf(
                Color.argb(24, 255, 255, 255),
                Color.argb(4, 255, 255, 255),
                Color.argb(18, 240, 246, 255)
            ),
            floatArrayOf(0f, 0.56f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, orbRadius, pFill)

        // Liquid wave level clipped strictly inside clear glass orb
        canvas.save()
        tmpPath.reset()
        tmpPath.addCircle(cx, cy, orbRadius - 1.5f, Path.Direction.CW)
        canvas.clipPath(tmpPath)

        val fillNorm = ratio.coerceIn(0.14f, 0.86f)
        val surfaceY = (cy + orbRadius) - (orbRadius * 2f * fillNorm)
        val waveAmp = 5.5f
        val phaseShift = animTimeSec * 1.5f + wavePhase

        tmpPath.reset()
        tmpPath.moveTo(cx - orbRadius, cy + orbRadius + 8f)
        tmpPath.lineTo(cx - orbRadius, surfaceY)
        val steps = 16
        for (s in 0..steps) {
            val f = s.toFloat() / steps.toFloat()
            val wx = (cx - orbRadius) + orbRadius * 2f * f
            val wy = surfaceY + sin(f * PI.toFloat() * 2f + phaseShift) * waveAmp
            tmpPath.lineTo(wx, wy)
        }
        tmpPath.lineTo(cx + orbRadius, cy + orbRadius + 8f)
        tmpPath.close()

        pFill.reset()
        pFill.isAntiAlias = true
        pFill.shader = MemoryManagementEngine.getOrCreateTwoColorLinearGradient(
            cx, surfaceY, cx, cy + orbRadius,
            HudTelemetryMetrics.withAlpha(accentColor, 140),
            HudTelemetryMetrics.withAlpha(accentColor, 210),
            Shader.TileMode.CLAMP
        )
        canvas.drawPath(tmpPath, pFill)

        // Neon luminous wave crest rim
        pPathWaveStroke(canvas, cx, orbRadius, surfaceY, waveAmp, phaseShift, accentColor, highlightColor)

        // Crisp curved upper glass catchlight crescent (3D clear-glass convex shine)
        pFill.reset()
        pFill.isAntiAlias = true
        pFill.shader = MemoryManagementEngine.getOrCreateTwoColorLinearGradient(
            cx, cy - orbRadius, cx, cy - orbRadius * 0.25f,
            Color.argb((118 * glass).roundToInt(), 255, 255, 255),
            Color.TRANSPARENT,
            Shader.TileMode.CLAMP
        )
        tmpRect.set(
            cx - orbRadius * 0.66f,
            cy - orbRadius * 0.90f,
            cx + orbRadius * 0.66f,
            cy - orbRadius * 0.26f
        )
        canvas.drawOval(tmpRect, pFill)

        // Subtle inner shadow bevel for 3D spherical thickness (zero BlurMaskFilter)
        com.example.graphics.StaticGlassRenderer.drawSoftGlowCircle(
            canvas = canvas,
            cx = cx - 1.2f,
            cy = cy - 1.4f,
            radius = orbRadius - 1.2f,
            baseStrokeWidth = 1.6f,
            color = Color.argb((34 * glass).roundToInt(), 0, 0, 0),
            paint = pStroke,
            blurRadiusPx = 2.2f
        )

        canvas.restore()

        // Crisp 3D neon-tinted beveled glass rim around orb
        pStroke.reset()
        pStroke.isAntiAlias = true
        pStroke.style = Paint.Style.STROKE
        pStroke.strokeWidth = 1.6f
        pStroke.shader = MemoryManagementEngine.getOrCreateLinearGradient(
            cx - orbRadius, cy - orbRadius, cx + orbRadius, cy + orbRadius,
            intArrayOf(
                Color.argb((235 * glass).roundToInt(), 255, 255, 255),
                HudTelemetryMetrics.withAlpha(highlightColor, (145 * glass).roundToInt()),
                HudTelemetryMetrics.withAlpha(accentColor, (200 * glass).roundToInt())
            ),
            floatArrayOf(0f, 0.52f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, orbRadius, pStroke)
        pStroke.shader = null

        // 4. Liquid Glass Neon pill enclosing tab label, tucked tightly beneath the gauge ring
        pText.reset()
        pText.flags = CRISP_TEXT_FLAGS
        pText.color = Color.WHITE
        pText.textSize = (20f * (arcRadius / 128f)).coerceIn(17.5f, 21f)
        pText.typeface = fonts.chakra
        pText.textAlign = Paint.Align.CENTER
        pText.letterSpacing = 0.04f

        val textW = pText.measureText(bottomLabel)
        val pillW = maxOf(pillH * 2.55f, textW + 30f).coerceAtMost(maxPillW)
        if (textW > pillW - 20f && textW > 0f) {
            pText.textSize *= ((pillW - 20f) / textW)
        }

        LiquidGlassEffects.drawLiquidGlassNeonPill(
            canvas = canvas,
            cx = cx,
            cy = pillCenterY,
            width = pillW,
            height = pillH,
            accentColor = accentColor,
            highlightColor = highlightColor,
            animTimeSec = animTimeSec
        )

        val fm = pText.fontMetrics
        val textBaseline = pillCenterY - (fm.ascent + fm.descent) * 0.5f
        pText.setShadowLayer(6f, 0f, 0f, HudTelemetryMetrics.withAlpha(accentColor, 225))
        canvas.drawText(bottomLabel, cx, textBaseline, pText)
    }

    private fun pPathWaveStroke(
        canvas: Canvas,
        cx: Float,
        orbRadius: Float,
        surfaceY: Float,
        waveAmp: Float,
        phaseShift: Float,
        accentColor: Int,
        highlightColor: Int
    ) {
        tmpPath.reset()
        val steps = 16
        for (s in 0..steps) {
            val f = s.toFloat() / steps.toFloat()
            val wx = (cx - orbRadius) + orbRadius * 2f * f
            val wy = surfaceY + sin(f * PI.toFloat() * 2f + phaseShift) * waveAmp
            if (s == 0) tmpPath.moveTo(wx, wy) else tmpPath.lineTo(wx, wy)
        }
        // Neon bloom along crest (zero BlurMaskFilter)
        com.example.graphics.StaticGlassRenderer.drawSoftGlowPath(
            canvas = canvas,
            path = tmpPath,
            baseStrokeWidth = 3.5f,
            color = HudTelemetryMetrics.withAlpha(accentColor, 185),
            paint = pGlow,
            blurRadiusPx = 4f
        )

        pStroke.reset()
        pStroke.isAntiAlias = true
        pStroke.style = Paint.Style.STROKE
        pStroke.strokeWidth = 2.2f
        pStroke.color = HudTelemetryMetrics.withAlpha(highlightColor, 240)
        canvas.drawPath(tmpPath, pStroke)
    }

    private fun drawOrbPrimaryReadout(
        canvas: Canvas,
        cx: Float,
        y: Float,
        text: String,
        textSize: Float,
        color: Int,
        neonGlowColor: Int,
        fonts: HudFonts
    ) {
        pText.reset()
        pText.flags = CRISP_TEXT_FLAGS
        pText.color = color
        pText.textSize = textSize
        pText.typeface = fonts.orbitron
        pText.textAlign = Paint.Align.CENTER
        pText.setShadowLayer(7f, 0f, 0f, HudTelemetryMetrics.withAlpha(neonGlowColor, 210))
        canvas.drawText(text, cx, y, pText)
    }

    private fun drawOrbSubReadout(
        canvas: Canvas,
        cx: Float,
        y: Float,
        text: String,
        textSize: Float,
        color: Int,
        fonts: HudFonts
    ) {
        pText.reset()
        pText.flags = CRISP_TEXT_FLAGS
        pText.color = color
        pText.textSize = textSize
        pText.typeface = fonts.chakra
        pText.textAlign = Paint.Align.CENTER
        pText.setShadowLayer(3f, 0f, 1.2f, Color.argb(140, 0, 0, 0))
        canvas.drawText(text, cx, y, pText)
    }

    private fun drawOrbBatteryIcon(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        orbRadius: Float,
        batColor: Int,
        batHighlight: Int,
        percent: Int,
        isCharging: Boolean
    ) {
        val iconScale = (orbRadius / 82.8f).coerceIn(0.75f, 1.18f)
        canvas.save()
        canvas.translate(cx, cy)
        canvas.scale(iconScale, iconScale)

        val bw = 42f
        val bh = 22f
        val left = -bw * 0.5f
        val top = -bh * 0.5f
        tmpRect.set(left, top, left + bw, top + bh)

        pStroke.reset()
        pStroke.isAntiAlias = true
        pStroke.style = Paint.Style.STROKE
        pStroke.strokeWidth = 2.2f
        pStroke.color = Color.WHITE
        canvas.drawRoundRect(tmpRect, 5f, 5f, pStroke)

        // Positive cap on right
        pFill.reset()
        pFill.isAntiAlias = true
        pFill.style = Paint.Style.FILL
        pFill.color = Color.WHITE
        tmpRect2.set(left + bw + 1f, -5f, left + bw + 5f, 5f)
        canvas.drawRoundRect(tmpRect2, 2f, 2f, pFill)

        // Inner colored level fill
        val fillFrac = (percent / 100f).coerceIn(0.12f, 1f)
        val innerPad = 4f
        val maxFillW = bw - innerPad * 2f
        tmpRect2.set(left + innerPad, top + innerPad, left + innerPad + maxFillW * fillFrac, top + bh - innerPad)
        pFill.shader = MemoryManagementEngine.getOrCreateTwoColorLinearGradient(
            tmpRect2.left, tmpRect2.top, tmpRect2.right, tmpRect2.bottom,
            batHighlight, batColor, Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(tmpRect2, 2.5f, 2.5f, pFill)
        pFill.shader = null

        if (isCharging) {
            tmpPath.reset()
            tmpPath.moveTo(2f, -8f)
            tmpPath.lineTo(-4f, 1f)
            tmpPath.lineTo(1f, 1f)
            tmpPath.lineTo(-2f, 8f)
            tmpPath.lineTo(5f, -1f)
            tmpPath.lineTo(0f, -1f)
            tmpPath.close()
            pFill.color = Color.WHITE
            canvas.drawPath(tmpPath, pFill)
        }
        canvas.restore()
    }

    private fun drawOrbThermometerIcon(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        orbRadius: Float,
        tempColor: Int,
        tempHighlight: Int
    ) {
        val iconScale = (orbRadius / 82.8f).coerceIn(0.75f, 1.18f)
        canvas.save()
        canvas.translate(cx, cy)
        canvas.scale(iconScale, iconScale)

        pStroke.reset()
        pStroke.isAntiAlias = true
        pStroke.style = Paint.Style.STROKE
        pStroke.strokeWidth = 2.4f
        pStroke.color = Color.WHITE
        tmpRect.set(-4.5f, -15f, 4.5f, 5f)
        canvas.drawRoundRect(tmpRect, 4.5f, 4.5f, pStroke)
        canvas.drawCircle(0f, 9f, 7.5f, pStroke)

        pFill.reset()
        pFill.isAntiAlias = true
        pFill.style = Paint.Style.FILL
        pFill.color = tempColor
        canvas.drawCircle(0f, 9f, 4.8f, pFill)
        pFill.color = tempHighlight
        canvas.drawRect(-2f, -7f, 2f, 7f, pFill)
        canvas.restore()
    }

    private fun drawOrbCpuIcon(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        orbRadius: Float,
        accent: Int,
        highlight: Int
    ) {
        val iconScale = (orbRadius / 82.8f).coerceIn(0.75f, 1.18f)
        canvas.save()
        canvas.translate(cx, cy)
        canvas.scale(iconScale, iconScale)

        val half = 13f
        pStroke.reset()
        pStroke.isAntiAlias = true
        pStroke.style = Paint.Style.STROKE
        pStroke.strokeWidth = 2.0f
        pStroke.color = highlight
        for (i in -1..1) {
            val off = i * 7f
            canvas.drawLine(off, -half - 5f, off, -half, pStroke)
            canvas.drawLine(off, half, off, half + 5f, pStroke)
            canvas.drawLine(-half - 5f, off, -half, off, pStroke)
            canvas.drawLine(half, off, half + 5f, off, pStroke)
        }
        pFill.reset()
        pFill.isAntiAlias = true
        pFill.color = HudTelemetryMetrics.withAlpha(accent, 145)
        tmpRect.set(-half, -half, half, half)
        canvas.drawRoundRect(tmpRect, 4f, 4f, pFill)
        pStroke.color = Color.WHITE
        pStroke.strokeWidth = 2.2f
        canvas.drawRoundRect(tmpRect, 4f, 4f, pStroke)
        tmpRect2.set(-5f, -5f, 5f, 5f)
        pFill.color = Color.WHITE
        canvas.drawRoundRect(tmpRect2, 2f, 2f, pFill)
        canvas.restore()
    }

    private fun drawOrbStorageIcon(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        orbRadius: Float,
        accent: Int,
        highlight: Int
    ) {
        val iconScale = (orbRadius / 82.8f).coerceIn(0.75f, 1.18f)
        canvas.save()
        canvas.translate(cx, cy)
        canvas.scale(iconScale, iconScale)

        tmpPath.reset()
        tmpPath.moveTo(-12f, -11f)
        tmpPath.lineTo(12f, -11f)
        tmpPath.lineTo(17f, 2f)
        tmpPath.lineTo(-17f, 2f)
        tmpPath.close()

        pFill.reset()
        pFill.isAntiAlias = true
        pFill.color = HudTelemetryMetrics.withAlpha(accent, 165)
        canvas.drawPath(tmpPath, pFill)
        pStroke.reset()
        pStroke.isAntiAlias = true
        pStroke.style = Paint.Style.STROKE
        pStroke.strokeWidth = 2.0f
        pStroke.color = Color.WHITE
        canvas.drawPath(tmpPath, pStroke)

        tmpRect.set(-17f, 2f, 17f, 12f)
        pFill.color = Color.argb(215, 255, 255, 255)
        canvas.drawRoundRect(tmpRect, 3f, 3f, pFill)
        pFill.color = highlight
        canvas.drawCircle(10f, 7f, 2.2f, pFill)
        canvas.restore()
    }

}
