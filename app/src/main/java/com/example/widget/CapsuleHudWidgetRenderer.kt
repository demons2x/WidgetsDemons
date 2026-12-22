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

/**
 * Renders the 7th widget style ([com.example.model.WidgetPresetStyle.CAPSULE_GLASS_5X2]):
 * A unified sleek rounded Liquid Glass card featuring:
 * - Top-left 3D Glass Flip Clock + Gregorian Date, Lunar Date & green Location Pin
 * - Top-right open animated weather scene + 3D Liquid Glass realtime temperature +
 *   borderless color-matched ↑↓ high/low pills + compact refresh pill
 * - Bottom row of 4 horizontal glowing Liquid Glass capsule progress bars (Pin, Nhiệt độ,
 *   RAM, Bộ nhớ) with circular icon orbs, crisp numeric readouts, tab titles, and full
 *   telemetry status/capacity specs (Đang sạc, Mát/Ấm/Nóng, RAM used/total, Storage used/total).
 */
object CapsuleHudWidgetRenderer {

    private const val DEFAULT_LOGICAL_W = 1935f
    private const val BASE_H = 780f
    private const val CLOCK_COLON_GAP = 34f

    private data class CapsuleLayoutMetrics(
        val logicalW: Float,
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
        val clockLeft: Float,
        val clockTop: Float,
        val tileW: Float,
        val tileH: Float,
        val clockRight: Float,
        val weatherZone: RectF,
        val capsuleTop: Float,
        val capsuleHeight: Float,
        val labelLineY: Float,
        val specLineY: Float,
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
    private val outerPath = Path()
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

    private fun computeLayoutMetrics(logicalW: Float, state: HudTelemetryState): CapsuleLayoutMetrics {
        val spacing = state.customization.spacingScale.coerceIn(0.85f, 1.15f)
        val frameLeft = 10f
        val frameRight = logicalW - 10f
        val maxChamberH = (BASE_H - 12f) * 0.955f
        val chamberH = min(maxChamberH, logicalW / 2.40f).coerceAtLeast(620f)
        val frameTop = (BASE_H - chamberH) * 0.5f
        val frameBottom = frameTop + chamberH

        val edgePadX = (44f * spacing).coerceIn(32f, 56f)
        val edgePadY = (30f * spacing).coerceIn(24f, 40f)
        val contentLeft = frameLeft + edgePadX
        val contentRight = frameRight - edgePadX
        val contentTop = frameTop + edgePadY
        val contentBottom = frameBottom - 22f
        val innerW = (contentRight - contentLeft).coerceAtLeast(980f)
        val innerH = (contentBottom - contentTop).coerceAtLeast(540f)

        // Bottom row: 4 horizontal capsules + title line + telemetry spec line
        val capsuleHeight = (innerH * 0.132f).coerceIn(76f, 92f)
        val labelGap = 34f
        val specGap = 33f
        val specLineY = contentBottom - 6f
        val labelLineY = specLineY - specGap
        val capsuleTop = labelLineY - labelGap - capsuleHeight

        // Upper zone: Flip Clock on left, open integrated Weather on right
        val upperBottom = capsuleTop - 22f
        val upperH = (upperBottom - contentTop).coerceAtLeast(360f)
        val tileH = (upperH * 0.58f).coerceIn(220f, 296f)
        val tileW = (innerW * 0.195f).coerceIn(216f, 360f)
        val clockLeft = contentLeft
        val clockTop = contentTop + 4f
        val clockRight = clockLeft + tileW * 2f + CLOCK_COLON_GAP

        val weatherLeft = (clockRight + 32f).coerceAtMost(contentRight - 440f)
        val weatherTop = contentTop + 34f
        val weatherZone = RectF(weatherLeft, weatherTop, contentRight, upperBottom - 10f)
        val sceneScale = 1.98f * (weatherZone.height() / 365f).coerceIn(0.86f, 1.14f)

        return CapsuleLayoutMetrics(
            logicalW = logicalW,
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
            clockLeft = clockLeft,
            clockTop = clockTop,
            tileW = tileW,
            tileH = tileH,
            clockRight = clockRight,
            weatherZone = weatherZone,
            capsuleTop = capsuleTop,
            capsuleHeight = capsuleHeight,
            labelLineY = labelLineY,
            specLineY = specLineY,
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
        val wz = layout.weatherZone
        outerPath.reset()
        outerPath.addRoundRect(wz, 24f, 24f, Path.Direction.CW)
        outerClipBounds.set(
            wz.left,
            wz.top,
            (m.tempX - 2f).coerceAtLeast(wz.left + 160f),
            wz.bottom
        )

        canvas.save()
        canvas.translate(offsetX, offsetY)
        canvas.scale(scale, scale)
        canvas.clipPath(outerPath)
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

        // 1. Unified Rounded Liquid Glass Card Shell
        val shellBounds = RectF(layout.frameLeft, layout.frameTop, layout.frameRight, layout.frameBottom)
        val shellCorner = com.example.model.WidgetCornerRadius.toLogicalRadius(
            cornerRadiusDp = state.customization.widgetCornerRadiusDp,
            logicalHeight = BASE_H,
            maxRadius = minOf(shellBounds.width(), shellBounds.height()) * 0.48f
        )
        outerPath.reset()
        outerPath.addRoundRect(shellBounds, shellCorner, shellCorner, Path.Direction.CW)

        val customBg = state.customization.backgroundTintArgb
        val isCustomBg = customBg != 0xFF0A1220.toInt()
        val topShell = if (isCustomBg) customBg else Color.rgb(255, 255, 255)
        val botShell = if (isCustomBg) {
            HudTelemetryMetrics.lerpRgb(customBg, Color.BLACK, 0.28f)
        } else {
            Color.rgb(244, 247, 252)
        }

        val renderAnimatedFx = includeWeatherLayer && includeWeatherEffects
        val effectiveTime = if (renderAnimatedFx) animTimeSec else 0f

        LiquidGlassEffects.drawLiquidGlassChamber(
            canvas = canvas,
            path = outerPath,
            bounds = shellBounds,
            baseTopColor = topShell,
            baseBottomColor = botShell,
            accentColor = state.customization.accentColorArgb,
            opacity = state.panelOpacity,
            animTimeSec = 0f,
            cornerBevelWidth = 1.45f,
            isOuterShell = true
        )

        canvas.save()
        canvas.clipPath(outerPath)
        WeatherAnimationEngine.drawAtmosphereBackdrop(
            canvas = canvas,
            bounds = shellBounds,
            effect = state.weatherEffect,
            isDay = state.isDay,
            animTimeSec = 0f,
            drawStaticPart = true,
            drawAnimatedPart = false
        )
        canvas.restore()

        // 2. Flip Clock (supporting all ClockStyle modes & seconds toggle)
        drawFlipClock(canvas, layout, state, fonts, 0f, clockFlipProgress)

        // 3. Gregorian Date, Lunar Date & Location below Flip Clock
        drawDateLunarAndLocation(canvas, layout, state, fonts)

        // 4. Open Weather Scene + Clipped Effects (under icon/temp/pills) + 3D Liquid Glass Temp + Pills
        if (state.customization.showWeatherSection) {
            canvas.save()
            canvas.clipPath(outerPath)
            drawOpenWeatherSection(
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
            drawWeatherRefreshPill(canvas, layout.contentRight, layout.contentTop - 4f, state, fonts)
        }

        // 5. Bottom 4 Glowing Liquid Glass Capsule Progress Bars + Tab Labels & Specs
        drawBottomCapsuleModules(canvas, layout, state, fonts, 0f)

        canvas.restore()
        canvas.drawFilter = prevFilter
    }

    private fun drawFlipClock(
        canvas: Canvas,
        layout: CapsuleLayoutMetrics,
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
            val glassPath = Path().apply { addRoundRect(glassRect, 24f, 24f, Path.Direction.CW) }
            LiquidGlassEffects.drawGlassTileSurface(
                canvas = canvas,
                rect = glassRect,
                cornerRadius = 24f,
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
        drawFlipColon(canvas, colonX, topY + tileH * 0.5f, tileH)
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
                color = Color.argb(46, 0, 0, 0),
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
        pStroke.color = Color.argb(115, 0, 0, 0)
        pStroke.strokeWidth = 2.4f
        canvas.drawLine(x + 2f, midY, x + w - 2f, midY, pStroke)

        pStroke.color = Color.argb(110, 255, 255, 255)
        pStroke.strokeWidth = 1.15f
        canvas.drawLine(x + 2f, midY + 1.5f, x + w - 2f, midY + 1.5f, pStroke)

        drawHingePin(canvas, x + 5f, midY - 15f, 10f, 30f)
        drawHingePin(canvas, x + w - 15f, midY - 15f, 10f, 30f)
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
        val tileTint = (state.panelOpacity * 90f).roundToInt().coerceIn(10, 32)

        flipTopRect.set(x, y, x + w, y + h * 0.5f)
        flipBotRect.set(x, y + h * 0.5f, x + w, y + h)

        pFlipTop.reset()
        pFlipTop.isAntiAlias = true
        pFlipTop.shader = MemoryManagementEngine.getOrCreateTwoColorLinearGradient(
            x, y, x, y + h * 0.5f,
            Color.argb(tileTint, 255, 255, 255),
            Color.argb((tileTint * 0.48f).roundToInt(), 248, 250, 255),
            Shader.TileMode.CLAMP
        )
        pFlipBot.reset()
        pFlipBot.isAntiAlias = true
        pFlipBot.shader = MemoryManagementEngine.getOrCreateTwoColorLinearGradient(
            x, y + h * 0.5f, x, y + h,
            Color.argb((tileTint * 0.55f).roundToInt(), 242, 246, 252),
            Color.argb((tileTint + 6).coerceAtMost(30), 236, 240, 248),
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

    private fun drawFlipColon(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        tileH: Float
    ) {
        val dy = (tileH * 0.195f).coerceIn(38f, 56f)
        LiquidGlassEffects.drawLiquidGlassColonDot(canvas, cx, cy - dy, 10.5f)
        LiquidGlassEffects.drawLiquidGlassColonDot(canvas, cx, cy + dy, 10.5f)
    }

    private fun drawDateLunarAndLocation(
        canvas: Canvas,
        layout: CapsuleLayoutMetrics,
        state: HudTelemetryState,
        fonts: HudFonts
    ) {
        val leftX = layout.clockLeft + 4f
        val maxTextW = (layout.weatherZone.left - leftX - 20f).coerceAtLeast(480f)
        val zoneTop = layout.clockTop + layout.tileH + 14f
        val zoneBot = layout.capsuleTop - 16f
        val zoneH = (zoneBot - zoneTop).coerceAtLeast(110f)
        val fontScale = state.customization.fontScale.coerceIn(0.86f, 1.14f)
        val shadowColor = Color.argb(95, 0, 0, 0)

        val datePaint = Paint(CRISP_TEXT_FLAGS).apply {
            color = Color.WHITE
            textSize = (zoneH * 0.28f).coerceIn(34f, 46f) * fontScale
            typeface = fonts.vietnam
            setShadowLayer(4f, 0f, 1.5f, shadowColor)
        }
        val dateW = datePaint.measureText(state.gregorianDateText)
        if (dateW > maxTextW && dateW > 0f) {
            datePaint.textSize *= (maxTextW / dateW)
        }

        val subSize = (zoneH * 0.22f).coerceIn(27f, 36f) * fontScale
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

        val showLunar = state.customization.showLunarDate
        val dateY = zoneTop + zoneH * (if (showLunar) 0.28f else 0.36f)
        canvas.drawText(state.gregorianDateText, leftX, dateY, datePaint)

        if (showLunar) {
            val lunarY = zoneTop + zoneH * 0.58f
            val lunarW = lunarPaint.measureText(state.lunarDateText)
            if (lunarW > maxTextW && lunarW > 0f) {
                lunarPaint.textSize *= (maxTextW / lunarW)
            }
            canvas.drawText(state.lunarDateText, leftX, lunarY, lunarPaint)
        }

        val locY = zoneTop + zoneH * (if (showLunar) 0.88f else 0.72f)
        val pinR = (subSize * 0.39f).coerceIn(11f, 15.5f)
        val pinCx = leftX + pinR
        val pinCy = locY - subSize * 0.30f
        drawLocationPin(canvas, pinCx, pinCy, pinR)

        val cityX = pinCx + pinR + 11f
        val availCityW = (leftX + maxTextW - cityX).coerceAtLeast(180f)
        val actualCityW = cityPaint.measureText(state.locationName)
        if (actualCityW > availCityW && actualCityW > 0f) {
            cityPaint.textSize *= (availCityW / actualCityW)
        }
        canvas.drawText(state.locationName, cityX, locY, cityPaint)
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
        layout: CapsuleLayoutMetrics
    ): WeatherReadoutMetrics {
        val unitLabel = if (state.useFahrenheit) "F" else "C"
        val currentVal = state.currentTempC?.let { formatDisplayTemp(it, state.useFahrenheit) } ?: "--"
        val highVal = state.highTempC?.let { formatDisplayTemp(it, state.useFahrenheit) } ?: "--"
        val lowVal = state.lowTempC?.let { formatDisplayTemp(it, state.useFahrenheit) } ?: "--"

        val mainTempText = "${currentVal}°"
        val highText = "${highVal}°"
        val lowText = "${lowVal}°"
        val shadowColor = Color.argb(95, 0, 0, 0)

        val zone = layout.weatherZone
        val padX = (zone.width() * 0.025f).coerceIn(14f, 28f)
        val safeLeft = zone.left + padX
        val safeRight = zone.right - 4f
        val safeW = (safeRight - safeLeft).coerceAtLeast(360f)
        val safeH = zone.height().coerceAtLeast(220f)

        var weatherScale = (safeH / 260f).coerceIn(0.86f, 1.24f)
        val maxReadoutW = safeW * 0.56f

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
            tempPaint.textSize = 148f * scale
            unitPaint.textSize = 38f * scale
            hiLoPaint.textSize = 35f * scale
            val mainNumW = tempPaint.measureText(mainTempText)
            val unitW = unitPaint.measureText(unitLabel)
            val unitOverlap = 9f * scale
            val tempBlockW = (mainNumW - unitOverlap).coerceAtLeast(mainNumW * 0.7f) + unitW
            val hiLoTextW = maxOf(hiLoPaint.measureText(highText), hiLoPaint.measureText(lowText))
            val boxPadX = 14f * scale
            val arrowColW = 18f * scale
            val arrowToNumGap = 7f * scale
            val boxW = boxPadX * 2f + arrowColW + arrowToNumGap + hiLoTextW
            val gapToCard = 18f * scale
            return tempBlockW + gapToCard + boxW
        }

        val initialW = measureTotalWidth(weatherScale)
        if (initialW > maxReadoutW && initialW > 0f) {
            weatherScale = (weatherScale * (maxReadoutW / initialW)).coerceAtLeast(0.68f)
        }

        tempPaint.textSize = 148f * weatherScale
        unitPaint.textSize = 38f * weatherScale
        hiLoPaint.textSize = 35f * weatherScale

        val mainNumW = tempPaint.measureText(mainTempText)
        val unitW = unitPaint.measureText(unitLabel)
        val unitOverlap = 9f * weatherScale
        val tempBlockW = (mainNumW - unitOverlap).coerceAtLeast(mainNumW * 0.7f) + unitW
        val hiLoTextW = maxOf(hiLoPaint.measureText(highText), hiLoPaint.measureText(lowText))

        val boxPadX = 14f * weatherScale
        val arrowColW = 18f * weatherScale
        val arrowToNumGap = 7f * weatherScale
        val boxW = boxPadX * 2f + arrowColW + arrowToNumGap + hiLoTextW
        val gapToCard = 18f * weatherScale
        val readoutGroupW = tempBlockW + gapToCard + boxW

        val iconToTempGap = (26f * weatherScale).coerceIn(18f, 36f)
        val availIconW = (safeW - readoutGroupW - iconToTempGap).coerceAtLeast(180f)
        val fittedScale = minOf(
            layout.sceneScale,
            safeH / 205f,
            availIconW / 224f
        ).coerceIn(1.12f, 1.82f)
        val iconVisualW = 224f * fittedScale
        val totalContentW = iconVisualW + iconToTempGap + readoutGroupW
        val groupLeft = safeLeft + ((safeW - totalContentW).coerceAtLeast(0f) * 0.5f)

        val digitBounds = android.graphics.Rect()
        tempPaint.getTextBounds("88", 0, 2, digitBounds)
        val capHeight = (-digitBounds.top.toFloat()).coerceAtLeast(tempPaint.textSize * 0.68f)

        val readoutCenterY = zone.centerY() - 10f * weatherScale
        val tempBaselineY = readoutCenterY + capHeight * 0.5f

        val tempX = groupLeft + iconVisualW + iconToTempGap
        val unitX = tempX + (mainNumW - unitOverlap).coerceAtLeast(mainNumW * 0.7f)

        val boxH = (capHeight + 16f * weatherScale).coerceIn(88f, 166f)
        val boxLeft = tempX + tempBlockW + gapToCard
        val boxRight = boxLeft + boxW
        val boxTop = readoutCenterY - boxH * 0.5f
        val boxBottom = readoutCenterY + boxH * 0.5f
        val boxRect = RectF(boxLeft, boxTop, boxRight, boxBottom)

        val sceneCx = groupLeft + iconVisualW * 0.5f
        val sceneCy = zone.centerY() + 6f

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
            padX = boxPadX,
            arrowColW = arrowColW,
            sceneCx = sceneCx,
            sceneCy = sceneCy,
            sceneScale = fittedScale
        )
    }

    private fun drawOpenWeatherSection(
        canvas: Canvas,
        layout: CapsuleLayoutMetrics,
        state: HudTelemetryState,
        fonts: HudFonts,
        animTimeSec: Float,
        includeWeatherScene: Boolean,
        includeWeatherEffects: Boolean = state.customization.enableWidgetWeatherAnimation
    ) {
        val m = computeWeatherReadoutMetrics(state, fonts, layout)
        val s = m.weatherScale
        val wz = layout.weatherZone
        tmpPath.reset()
        tmpPath.addRoundRect(wz, 24f, 24f, Path.Direction.CW)

        if (includeWeatherEffects) {
            canvas.save()
            canvas.clipPath(tmpPath)
            WeatherAnimationEngine.drawAtmosphereBackdrop(
                canvas = canvas,
                bounds = wz,
                effect = state.weatherEffect,
                isDay = state.isDay,
                animTimeSec = animTimeSec,
                drawStaticPart = false,
                drawAnimatedPart = true
            )
            WeatherAnimationEngine.drawWeatherParticlesOverlay(
                canvas = canvas,
                bounds = wz,
                effect = state.weatherEffect,
                animTimeSec = animTimeSec
            )
            canvas.restore()
        }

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

        // Two separate borderless translucent color-matched pills for ↑ and ↓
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
        val stripRightBound = layout.weatherZone.right
        val stripMaxW = (stripRightBound - stripLeftBound).coerceAtLeast(180f)
        val stripCx = ((m.tempX + box.right) * 0.5f).coerceAtLeast(stripLeftBound + stripMaxW * 0.48f)
        val stripCy = (box.bottom + 26f * s).coerceAtMost(layout.weatherZone.bottom - 14f)
        LiquidGlassEffects.drawWeatherSecondaryMetricsRow(
            canvas = canvas,
            centerX = stripCx,
            centerY = stripCy,
            maxWidth = stripMaxW,
            baseTextSize = (28.5f * s).coerceIn(20f, 34f),
            state = state,
            typeface = fonts.vietnam
        )

        // Compact refresh status pill at top-right
        drawWeatherRefreshPill(canvas, layout.contentRight, layout.contentTop - 4f, state, fonts)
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
        val pillH = 29f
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
        pFill.color = Color.argb(if (state.isWeatherLoading) 68 else 38, 255, 255, 255)

        pStroke.reset()
        pStroke.isAntiAlias = true
        pStroke.style = Paint.Style.STROKE
        pStroke.strokeWidth = 1.4f
        pStroke.color = Color.argb(if (state.isWeatherLoading) 185 else 125, 255, 255, 255)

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

    private fun drawBottomCapsuleModules(
        canvas: Canvas,
        layout: CapsuleLayoutMetrics,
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

        val availSpan = layout.contentRight - layout.contentLeft
        val gap = (availSpan * 0.021f).coerceIn(22f, 36f)
        val standardW = ((availSpan - gap * 3f) / 4f).coerceAtLeast(240f)
        val capW = if (enabledTabs.size == 4) {
            standardW
        } else {
            min(standardW * 1.18f, (availSpan - gap * (enabledTabs.size - 1)) / enabledTabs.size.toFloat())
        }
        val groupW = capW * enabledTabs.size + gap * (enabledTabs.size - 1).coerceAtLeast(0)
        val startLeft = (layout.contentLeft + layout.contentRight) * 0.5f - groupW * 0.5f
        val capTop = layout.capsuleTop
        val capBot = capTop + layout.capsuleHeight

        enabledTabs.forEachIndexed { idx, tabKind ->
            val left = startLeft + idx * (capW + gap)
            val capRect = RectF(left, capTop, left + capW, capBot)
            when (tabKind) {
                0 -> {
                    val batColor = HudTelemetryMetrics.resolveBatteryColorArgb(state.batteryPercent)
                    val batHi = HudTelemetryMetrics.resolveBatteryHighlightArgb(state.batteryPercent)
                    drawCapsuleModule(
                        canvas = canvas,
                        capRect = capRect,
                        labelLineY = layout.labelLineY,
                        specLineY = layout.specLineY,
                        ratio = (state.batteryPercent / 100f).coerceIn(0f, 1f),
                        accentColor = batColor,
                        highlightColor = batHi,
                        valueText = "${state.batteryPercent}%",
                        titleText = "PIN",
                        specText = if (state.isCharging) "Đang sạc" else null,
                        specColor = batHi,
                        animTimeSec = animTimeSec,
                        fonts = fonts
                    ) { iconCx, iconCy, orbR ->
                        drawCapsuleBatteryIcon(canvas, iconCx, iconCy, orbR, state.batteryPercent, state.isCharging)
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
                    drawCapsuleModule(
                        canvas = canvas,
                        capRect = capRect,
                        labelLineY = layout.labelLineY,
                        specLineY = layout.specLineY,
                        ratio = (tempC / 50f).coerceIn(0.05f, 1f),
                        accentColor = tempColor,
                        highlightColor = tempHi,
                        valueText = tempDisplay,
                        titleText = "NHIỆT ĐỘ",
                        specText = thermalStatus,
                        specColor = tempHi,
                        animTimeSec = animTimeSec,
                        fonts = fonts
                    ) { iconCx, iconCy, orbR ->
                        drawCapsuleThermometerIcon(canvas, iconCx, iconCy, orbR)
                    }
                }
                2 -> {
                    val purple = Color.parseColor("#B967FF")
                    val purpleHi = Color.parseColor("#F1C9FF")
                    val ramRatio = HudTelemetryMetrics.formatCapacityRatio(state.ramUsedGb, state.ramTotalGb)
                    drawCapsuleModule(
                        canvas = canvas,
                        capRect = capRect,
                        labelLineY = layout.labelLineY,
                        specLineY = layout.specLineY,
                        ratio = (state.ramUsedPercent / 100f).coerceIn(0f, 1f),
                        accentColor = purple,
                        highlightColor = purpleHi,
                        valueText = "${state.ramUsedPercent}%",
                        titleText = "RAM",
                        specText = ramRatio,
                        specColor = Color.parseColor("#F4E5FF"),
                        animTimeSec = animTimeSec,
                        fonts = fonts
                    ) { iconCx, iconCy, orbR ->
                        drawCapsuleCpuIcon(canvas, iconCx, iconCy, orbR)
                    }
                }
                3 -> {
                    val cyan = Color.parseColor("#24CEFF")
                    val cyanHi = Color.parseColor("#C2F7FF")
                    val storageRatio = HudTelemetryMetrics.formatCapacityRatio(state.storageUsedGb, state.storageTotalGb)
                    drawCapsuleModule(
                        canvas = canvas,
                        capRect = capRect,
                        labelLineY = layout.labelLineY,
                        specLineY = layout.specLineY,
                        ratio = (state.storageUsedPercent / 100f).coerceIn(0f, 1f),
                        accentColor = cyan,
                        highlightColor = cyanHi,
                        valueText = "${state.storageUsedPercent}%",
                        titleText = "BỘ NHỚ",
                        specText = storageRatio,
                        specColor = Color.parseColor("#DCF9FF"),
                        animTimeSec = animTimeSec,
                        fonts = fonts
                    ) { iconCx, iconCy, orbR ->
                        drawCapsuleStorageIcon(canvas, iconCx, iconCy, orbR)
                    }
                }
            }
        }
    }

    private inline fun drawCapsuleModule(
        canvas: Canvas,
        capRect: RectF,
        labelLineY: Float,
        specLineY: Float,
        ratio: Float,
        accentColor: Int,
        highlightColor: Int,
        valueText: String,
        titleText: String,
        specText: String?,
        specColor: Int,
        animTimeSec: Float,
        fonts: HudFonts,
        drawIcon: (iconCx: Float, iconCy: Float, orbR: Float) -> Unit
    ) {
        val glass = 0.85f
        val capH = capRect.height()
        val capR = capH * 0.5f

        // 1. Subtle drop shadow lifting the capsule track
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            tmpPath.reset()
            tmpPath.addRoundRect(capRect, capR, capR, Path.Direction.CW)
            canvas.save()
            canvas.clipOutPath(tmpPath)
            canvas.translate(0f, 2.5f)
            com.example.graphics.StaticGlassRenderer.drawSoftGlowRoundRect(
                canvas = canvas,
                rect = capRect,
                cornerRadius = capR,
                baseStrokeWidth = 4f,
                color = Color.argb((64 * glass).roundToInt(), 0, 0, 0),
                paint = pGlow,
                blurRadiusPx = 6f
            )
            canvas.restore()
        }

        // 2. Dark translucent glass capsule track body
        pFill.reset()
        pFill.isAntiAlias = true
        pFill.style = Paint.Style.FILL
        pFill.shader = MemoryManagementEngine.getOrCreateLinearGradient(
            capRect.left, capRect.top, capRect.left, capRect.bottom,
            intArrayOf(
                Color.argb(122, 22, 30, 44),
                Color.argb(136, 15, 22, 34),
                Color.argb(114, 24, 33, 48)
            ),
            floatArrayOf(0f, 0.5f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(capRect, capR, capR, pFill)
        pFill.shader = null

        // 3. Glowing colored progress fill pill inside the capsule track
        val barInset = 5.5f
        val barH = (capH - barInset * 2f).coerceAtLeast(48f)
        val barR = barH * 0.5f
        val maxBarW = (capRect.width() - barInset * 2f).coerceAtLeast(barH)
        val barW = (maxBarW * ratio.coerceIn(0f, 1f)).coerceIn(barH, maxBarW)
        val barLeft = capRect.left + barInset
        val barTop = capRect.top + barInset
        val barRect = RectF(barLeft, barTop, barLeft + barW, barTop + barH)

        // Soft neon aura behind progress bar
        com.example.graphics.StaticGlassRenderer.drawSoftGlowFillRoundRect(
            canvas = canvas,
            rect = barRect,
            cornerRadius = barR,
            color = HudTelemetryMetrics.withAlpha(accentColor, (120 * glass).roundToInt()),
            paint = pGlow,
            blurRadiusPx = 10f
        )

        // Vivid gradient progress bar fill
        pFill.reset()
        pFill.isAntiAlias = true
        pFill.style = Paint.Style.FILL
        pFill.shader = MemoryManagementEngine.getOrCreateLinearGradient(
            barRect.left, barRect.top, barRect.right, barRect.bottom,
            intArrayOf(
                accentColor,
                HudTelemetryMetrics.lerpRgb(accentColor, highlightColor, 0.55f),
                highlightColor
            ),
            floatArrayOf(0f, 0.6f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(barRect, barR, barR, pFill)
        pFill.shader = null

        // Upper liquid specular meniscus inside progress fill bar
        val barClipPath = Path().apply { addRoundRect(barRect, barR, barR, Path.Direction.CW) }
        canvas.save()
        canvas.clipPath(barClipPath)
        pFill.reset()
        pFill.isAntiAlias = true
        pFill.shader = MemoryManagementEngine.getOrCreateTwoColorLinearGradient(
            barRect.left, barRect.top, barRect.left, barRect.top + barH * 0.45f,
            Color.argb((118 * glass).roundToInt(), 255, 255, 255),
            Color.TRANSPARENT,
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(barRect.left, barRect.top, barRect.right, barRect.top + barH * 0.45f, pFill)
        pFill.shader = null

        // Subtle moving crystal shimmer across active bar
        val glintPos = ((animTimeSec * 0.14f) % 2.0f) - 0.5f
        val glintX = barRect.left + barRect.width() * glintPos
        pFill.shader = MemoryManagementEngine.getOrCreateLinearGradient(
            glintX - barH * 0.7f, barRect.top, glintX + barH * 0.7f, barRect.bottom,
            intArrayOf(
                Color.TRANSPARENT,
                Color.argb((45 * glass).roundToInt(), 255, 255, 255),
                Color.TRANSPARENT
            ),
            floatArrayOf(0f, 0.5f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(barRect, pFill)
        pFill.shader = null
        canvas.restore()

        // 4. Circular glowing glass orb + icon on the left cap inside the bar
        val iconCx = barLeft + barH * 0.5f
        val iconCy = capRect.centerY()
        val orbR = barH * 0.37f

        pFill.reset()
        pFill.isAntiAlias = true
        pFill.style = Paint.Style.FILL
        pFill.color = Color.argb((68 * glass).roundToInt(), 255, 255, 255)
        canvas.drawCircle(iconCx, iconCy, orbR, pFill)

        pStroke.reset()
        pStroke.isAntiAlias = true
        pStroke.style = Paint.Style.STROKE
        pStroke.strokeWidth = 1.5f
        pStroke.color = Color.argb((175 * glass).roundToInt(), 255, 255, 255)
        canvas.drawCircle(iconCx, iconCy, orbR, pStroke)

        drawIcon(iconCx, iconCy, orbR)

        // 5. Crisp Liquid Glass rim on the outer capsule track (drawn above fill edge for 3D depth)
        pStroke.reset()
        pStroke.isAntiAlias = true
        pStroke.style = Paint.Style.STROKE
        pStroke.strokeWidth = 1.85f
        pStroke.shader = MemoryManagementEngine.getOrCreateLinearGradient(
            capRect.left, capRect.top, capRect.left, capRect.bottom,
            intArrayOf(
                Color.argb((180 * glass).roundToInt(), 255, 255, 255),
                Color.argb((78 * glass).roundToInt(), 220, 232, 248),
                Color.argb((135 * glass).roundToInt(), 255, 255, 255)
            ),
            floatArrayOf(0f, 0.52f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(capRect, capR, capR, pStroke)
        pStroke.shader = null

        // 6. Primary telemetry value inside right side of the capsule (guaranteed legible over any bar width)
        val textRightX = capRect.right - 22f
        val maxValW = (capRect.right - (iconCx + orbR + 14f) - 22f).coerceAtLeast(80f)
        pText.reset()
        pText.flags = CRISP_TEXT_FLAGS
        pText.color = Color.WHITE
        pText.textSize = (capH * 0.385f).coerceIn(28f, 36f)
        pText.typeface = fonts.orbitron
        pText.textAlign = Paint.Align.RIGHT
        val valW = pText.measureText(valueText)
        if (valW > maxValW && valW > 0f) {
            pText.textSize *= (maxValW / valW)
        }
        pText.setShadowLayer(7f, 0f, 1.5f, Color.argb(195, 0, 0, 0))
        val fmVal = pText.fontMetrics
        val valBaseline = capRect.centerY() - (fmVal.ascent + fmVal.descent) * 0.5f
        canvas.drawText(valueText, textRightX, valBaseline, pText)

        // 7. Centered Tab Title underneath the capsule (PIN, NHIỆT ĐỘ, RAM, BỘ NHỚ)
        val cx = capRect.centerX()
        val maxSubW = capRect.width() - 12f
        pText.reset()
        pText.flags = CRISP_TEXT_FLAGS
        pText.color = Color.parseColor("#E4E4E7")
        pText.textSize = 23.5f
        pText.typeface = fonts.chakra
        pText.textAlign = Paint.Align.CENTER
        pText.letterSpacing = 0.04f
        val titleW = pText.measureText(titleText)
        if (titleW > maxSubW && titleW > 0f) {
            pText.textSize *= (maxSubW / titleW)
        }
        pText.setShadowLayer(3.5f, 0f, 1.2f, Color.argb(135, 0, 0, 0))
        canvas.drawText(titleText, cx, labelLineY, pText)

        // 8. Centered Secondary Telemetry Spec badge directly below tab title
        if (!specText.isNullOrBlank()) {
            pText.reset()
            pText.flags = CRISP_TEXT_FLAGS
            pText.color = specColor
            pText.textSize = 20.5f
            pText.typeface = fonts.chakra
            pText.textAlign = Paint.Align.CENTER
            val specW = pText.measureText(specText)
            if (specW > maxSubW - 18f && specW > 0f) {
                pText.textSize *= ((maxSubW - 18f) / specW)
            }
            val pillW = (pText.measureText(specText) + 22f).coerceAtMost(maxSubW)
            val pillH = 26f
            val pillCy = specLineY - 7f
            tmpRect.set(cx - pillW * 0.5f, pillCy - pillH * 0.5f, cx + pillW * 0.5f, pillCy + pillH * 0.5f)
            pFill.reset()
            pFill.isAntiAlias = true
            pFill.style = Paint.Style.FILL
            pFill.color = HudTelemetryMetrics.withAlpha(accentColor, 34)
            canvas.drawRoundRect(tmpRect, pillH * 0.5f, pillH * 0.5f, pFill)

            pStroke.reset()
            pStroke.isAntiAlias = true
            pStroke.style = Paint.Style.STROKE
            pStroke.strokeWidth = 1.0f
            pStroke.color = HudTelemetryMetrics.withAlpha(highlightColor, 95)
            canvas.drawRoundRect(tmpRect, pillH * 0.5f, pillH * 0.5f, pStroke)

            val fmSpec = pText.fontMetrics
            val specBaseline = pillCy - (fmSpec.ascent + fmSpec.descent) * 0.5f
            pText.setShadowLayer(3f, 0f, 1f, Color.argb(145, 0, 0, 0))
            canvas.drawText(specText, cx, specBaseline, pText)
        }
    }

    private fun drawCapsuleBatteryIcon(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        orbR: Float,
        percent: Int,
        isCharging: Boolean
    ) {
        val scale = (orbR / 28f).coerceIn(0.75f, 1.15f)
        canvas.save()
        canvas.translate(cx, cy)
        canvas.scale(scale, scale)

        val bw = 28f
        val bh = 16f
        val left = -bw * 0.5f - 1.5f
        val top = -bh * 0.5f
        tmpRect.set(left, top, left + bw, top + bh)

        pStroke.reset()
        pStroke.isAntiAlias = true
        pStroke.style = Paint.Style.STROKE
        pStroke.strokeWidth = 2.0f
        pStroke.color = Color.WHITE
        canvas.drawRoundRect(tmpRect, 4.5f, 4.5f, pStroke)

        pFill.reset()
        pFill.isAntiAlias = true
        pFill.style = Paint.Style.FILL
        pFill.color = Color.WHITE
        tmpRect2.set(left + bw + 1f, -3.5f, left + bw + 3.8f, 3.5f)
        canvas.drawRoundRect(tmpRect2, 1.5f, 1.5f, pFill)

        val fillFrac = (percent / 100f).coerceIn(0.18f, 1f)
        val pad = 3.0f
        tmpRect2.set(left + pad, top + pad, left + pad + (bw - pad * 2f) * fillFrac, top + bh - pad)
        canvas.drawRoundRect(tmpRect2, 2f, 2f, pFill)

        if (isCharging) {
            tmpPath.reset()
            tmpPath.moveTo(1.5f, -6f)
            tmpPath.lineTo(-3f, 0.8f)
            tmpPath.lineTo(0.8f, 0.8f)
            tmpPath.lineTo(-1.5f, 6f)
            tmpPath.lineTo(3.8f, -0.8f)
            tmpPath.lineTo(0f, -0.8f)
            tmpPath.close()
            pFill.color = Color.argb(225, 20, 40, 28)
            canvas.drawPath(tmpPath, pFill)
        }
        canvas.restore()
    }

    private fun drawCapsuleThermometerIcon(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        orbR: Float
    ) {
        val scale = (orbR / 28f).coerceIn(0.75f, 1.15f)
        canvas.save()
        canvas.translate(cx, cy)
        canvas.scale(scale, scale)

        pStroke.reset()
        pStroke.isAntiAlias = true
        pStroke.style = Paint.Style.STROKE
        pStroke.strokeWidth = 2.1f
        pStroke.color = Color.WHITE
        tmpRect.set(-3.8f, -13f, 3.8f, 4f)
        canvas.drawRoundRect(tmpRect, 3.8f, 3.8f, pStroke)
        canvas.drawCircle(0f, 8f, 6.2f, pStroke)

        pFill.reset()
        pFill.isAntiAlias = true
        pFill.style = Paint.Style.FILL
        pFill.color = Color.WHITE
        canvas.drawCircle(0f, 8f, 3.8f, pFill)
        canvas.drawRect(-1.5f, -5f, 1.5f, 6f, pFill)

        pStroke.strokeWidth = 1.5f
        canvas.drawLine(6.2f, -8.5f, 9.6f, -8.5f, pStroke)
        canvas.drawLine(6.2f, -4f, 8.8f, -4f, pStroke)
        canvas.drawLine(6.2f, 0.5f, 9.6f, 0.5f, pStroke)
        canvas.restore()
    }

    private fun drawCapsuleCpuIcon(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        orbR: Float
    ) {
        val scale = (orbR / 28f).coerceIn(0.75f, 1.15f)
        canvas.save()
        canvas.translate(cx, cy)
        canvas.scale(scale, scale)

        val half = 9.5f
        pStroke.reset()
        pStroke.isAntiAlias = true
        pStroke.style = Paint.Style.STROKE
        pStroke.strokeWidth = 1.8f
        pStroke.color = Color.WHITE
        for (i in -1..1) {
            val off = i * 5.2f
            canvas.drawLine(off, -half - 4f, off, -half, pStroke)
            canvas.drawLine(off, half, off, half + 4f, pStroke)
            canvas.drawLine(-half - 4f, off, -half, off, pStroke)
            canvas.drawLine(half, off, half + 4f, off, pStroke)
        }
        tmpRect.set(-half, -half, half, half)
        pFill.reset()
        pFill.isAntiAlias = true
        pFill.color = Color.argb(65, 255, 255, 255)
        canvas.drawRoundRect(tmpRect, 3.2f, 3.2f, pFill)
        pStroke.strokeWidth = 2.0f
        canvas.drawRoundRect(tmpRect, 3.2f, 3.2f, pStroke)

        tmpRect2.set(-4f, -4f, 4f, 4f)
        pFill.color = Color.WHITE
        canvas.drawRoundRect(tmpRect2, 1.5f, 1.5f, pFill)
        canvas.restore()
    }

    private fun drawCapsuleStorageIcon(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        orbR: Float
    ) {
        val scale = (orbR / 28f).coerceIn(0.75f, 1.15f)
        canvas.save()
        canvas.translate(cx, cy)
        canvas.scale(scale, scale)

        // Compact hardware drive / stacked storage badge matching reference icon
        val w = 24f
        val h = 15f
        tmpPath.reset()
        tmpPath.moveTo(-w * 0.36f, -h * 0.5f)
        tmpPath.lineTo(w * 0.36f, -h * 0.5f)
        tmpPath.lineTo(w * 0.5f, 0f)
        tmpPath.lineTo(w * 0.5f, h * 0.5f)
        tmpPath.lineTo(-w * 0.5f, h * 0.5f)
        tmpPath.lineTo(-w * 0.5f, 0f)
        tmpPath.close()

        pFill.reset()
        pFill.isAntiAlias = true
        pFill.style = Paint.Style.FILL
        pFill.color = Color.argb(72, 255, 255, 255)
        canvas.drawPath(tmpPath, pFill)

        pStroke.reset()
        pStroke.isAntiAlias = true
        pStroke.style = Paint.Style.STROKE
        pStroke.strokeWidth = 1.9f
        pStroke.strokeJoin = Paint.Join.ROUND
        pStroke.color = Color.WHITE
        canvas.drawPath(tmpPath, pStroke)

        // Horizontal bay line + status LED dots
        canvas.drawLine(-w * 0.45f, 1.2f, w * 0.45f, 1.2f, pStroke)
        pFill.color = Color.WHITE
        canvas.drawCircle(-4.5f, 4.5f, 1.4f, pFill)
        canvas.drawCircle(4.5f, 4.5f, 1.4f, pFill)
        canvas.restore()
    }

    private fun formatDisplayTemp(tempC: Int, useFahrenheit: Boolean): String {
        return if (useFahrenheit) ((tempC * 9f / 5f) + 32f).roundToInt().toString() else tempC.toString()
    }
}
