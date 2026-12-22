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
 * Renders the 6th widget style ([com.example.model.WidgetPresetStyle.S_CURVE_GLASS_5X2]):
 * Asymmetric Liquid Glass S-Curve Bento layout:
 * - Top-left S-curve glass chamber with luminous clock (or 3D flip mode), Gregorian date,
 *   Vietnamese Lunar date, and Location capsule pill
 * - Top-right compact Control/Refresh header bar + Weather glass card with concentric S-cradle
 *   wrapping a 3D Glass Orb containing animated weather, temperature, ↑↓ pills, condition &
 *   mandatory secondary weather metrics (wind, humidity, UV)
 * - Bottom dock chamber with 4 circular-arc Liquid Glass capsule pills (Pin, Nhiệt độ, RAM, Bộ nhớ)
 *   and full mandatory secondary telemetry specs (Đang sạc, Mát/Ấm/Nóng, RAM used/total, Storage used/total).
 */
object SCurveHudWidgetRenderer {

    private const val DEFAULT_LOGICAL_W = 1920f
    private const val BASE_H = 780f

    private data class SCurveLayout(
        val logicalW: Float,
        val hasWeather: Boolean,
        val topBounds: RectF,
        val dockBounds: RectF,
        val leftBotSplitX: Float,
        val headerRect: RectF,
        val weatherRect: RectF,
        val orbCx: Float,
        val orbCy: Float,
        val orbR: Float,
        val cradleR: Float,
        val channelGap: Float,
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
    private val topShellPath = Path()
    private val leftClockPath = Path()
    private val weatherCardPath = Path()
    private val dockPath = Path()
    private val orbPath = Path()
    private val tilePath = Path()
    private val flipTopRect = RectF()
    private val flipBotRect = RectF()
    private val flipDigitPath = Path()
    private val pFlipTop = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pFlipBot = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pFlipText = Paint(Paint.ANTI_ALIAS_FLAG)

    private val timeFmtThreadLocal = object : ThreadLocal<SimpleDateFormat>() {
        override fun initialValue(): SimpleDateFormat = SimpleDateFormat("HH:mm", Locale.US)
    }

    private fun computeLogicalWidth(width: Float, height: Float): Float {
        if (height <= 0f) return DEFAULT_LOGICAL_W
        return (BASE_H * (width / height)).coerceIn(1360f, 2400f)
    }

    private fun computeLayout(logicalW: Float, state: HudTelemetryState): SCurveLayout {
        val spacing = state.customization.spacingScale.coerceIn(0.85f, 1.15f)
        val outerPad = (16f * spacing).coerceIn(12f, 22f)
        val leftX = outerPad
        val rightX = logicalW - outerPad
        val innerW = (rightX - leftX).coerceAtLeast(1200f)

        val topY = outerPad
        val topBot = 494f
        val dockGap = (20f * spacing).coerceIn(14f, 26f)
        val dockTop = topBot + dockGap
        val dockBot = BASE_H - outerPad

        val hasWeather = state.customization.showWeatherSection
        val innerPad = 14f
        val headerBottom = topY + innerPad + 88f
        val weatherTop = headerBottom + 16f
        val weatherBot = topBot - innerPad
        val weatherH = (weatherBot - weatherTop).coerceAtLeast(240f)
        val cradleR = weatherH * 0.5f
        val orbCx = leftX + innerW * 0.548f
        val orbCy = (weatherTop + weatherBot) * 0.5f
        val orbR = (cradleR * 0.81f).coerceIn(106f, 146f)

        val channelGap = 18f
        val wingBottom = weatherTop - channelGap
        val headerRect = RectF(
            orbCx,
            topY,
            rightX - innerPad,
            wingBottom
        )
        val leftBotSplitX = if (hasWeather) (orbCx - (cradleR + channelGap) * 0.50f).coerceAtLeast(leftX + 520f) else rightX

        val weatherRect = RectF(
            orbCx - cradleR,
            weatherTop,
            rightX - innerPad,
            weatherBot
        )

        val sceneScale = ((orbR * 0.78f) / 108f).coerceIn(0.82f, 1.04f)

        return SCurveLayout(
            logicalW = logicalW,
            hasWeather = hasWeather,
            topBounds = RectF(leftX, topY, rightX, topBot),
            dockBounds = RectF(leftX, dockTop, rightX, dockBot),
            leftBotSplitX = leftBotSplitX,
            headerRect = headerRect,
            weatherRect = weatherRect,
            orbCx = orbCx,
            orbCy = orbCy,
            orbR = orbR,
            cradleR = cradleR,
            channelGap = channelGap,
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

        buildWeatherCardPath(layout, weatherCardPath)

        canvas.save()
        canvas.translate(offsetX, offsetY)
        canvas.scale(scale, scale)
        canvas.clipPath(weatherCardPath)
        if (state.customization.showWeatherSection) {
            WeatherAnimationEngine.drawWidgetAnimatedWeatherLayer(
                canvas = canvas,
                bounds = layout.weatherRect,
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
        return (layout.orbCx / 4f).roundToInt() * 4 + (if (state.customization.showWeatherSection) 1 else 0)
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

        // 1. Top outer translucent bridge chamber + atmosphere backdrop
        val topCorner = com.example.model.WidgetCornerRadius.toLogicalRadius(
            cornerRadiusDp = state.customization.widgetCornerRadiusDp,
            logicalHeight = BASE_H,
            maxRadius = minOf(layout.topBounds.width(), layout.topBounds.height()) * 0.48f
        )
        topShellPath.reset()
        topShellPath.addRoundRect(layout.topBounds, topCorner, topCorner, Path.Direction.CW)
        LiquidGlassEffects.drawLiquidGlassChamber(
            canvas = canvas,
            path = topShellPath,
            bounds = layout.topBounds,
            baseTopColor = topShell,
            baseBottomColor = botShell,
            accentColor = state.customization.accentColorArgb,
            opacity = state.panelOpacity,
            animTimeSec = animTimeSec,
            cornerBevelWidth = 1.5f,
            isOuterShell = true
        )
        canvas.save()
        if (topCorner <= 0.5f) {
            canvas.clipRect(layout.topBounds)
        } else {
            canvas.clipPath(topShellPath)
        }
        WeatherAnimationEngine.drawAtmosphereBackdrop(
            canvas = canvas,
            bounds = layout.topBounds,
            effect = state.weatherEffect,
            isDay = state.isDay,
            animTimeSec = animTimeSec,
            drawStaticPart = true,
            drawAnimatedPart = false
        )
        // 3. Left S-Curve Clock Chamber + Clock, Dates, Location Pill
        drawLeftSCurveClockChamber(canvas, layout, state, fonts, animTimeSec, clockFlipProgress)

        // 4. Top-Right Control Header Pill + Right Weather Card with 3D Glass Orb
        drawTopRightHeaderBar(canvas, layout, state, fonts, animTimeSec)
        if (state.customization.showWeatherSection) {
            drawRightWeatherCard(canvas, layout, state, fonts, animTimeSec, includeWeatherLayer, includeWeatherEffects)
        }
        canvas.restore()

        // 2. Bottom dock outer glass chamber + atmosphere tint
        val dockCorner = com.example.model.WidgetCornerRadius.toLogicalRadius(
            cornerRadiusDp = state.customization.widgetCornerRadiusDp,
            logicalHeight = BASE_H,
            maxRadius = minOf(layout.dockBounds.width(), layout.dockBounds.height()) * 0.48f
        )
        dockPath.reset()
        dockPath.addRoundRect(layout.dockBounds, dockCorner, dockCorner, Path.Direction.CW)
        LiquidGlassEffects.drawLiquidGlassChamber(
            canvas = canvas,
            path = dockPath,
            bounds = layout.dockBounds,
            baseTopColor = topShell,
            baseBottomColor = botShell,
            accentColor = state.customization.accentColorArgb,
            opacity = state.panelOpacity,
            animTimeSec = animTimeSec,
            cornerBevelWidth = 1.5f,
            isOuterShell = true
        )
        canvas.save()
        if (dockCorner <= 0.5f) {
            canvas.clipRect(layout.dockBounds)
        } else {
            canvas.clipPath(dockPath)
        }
        WeatherAnimationEngine.drawAtmosphereBackdrop(
            canvas = canvas,
            bounds = layout.dockBounds,
            effect = state.weatherEffect,
            isDay = state.isDay,
            animTimeSec = animTimeSec,
            drawStaticPart = true,
            drawAnimatedPart = false
        )
        // 5. Bottom Dock: 4 Circular-Ring Capsule Pills + Labels + Mandatory Secondary Specs
        drawBottomDockPills(canvas, layout, state, fonts, animTimeSec)
        canvas.restore()

        canvas.restore()
        canvas.drawFilter = prevFilter
    }

    private fun buildLeftClockChamberPath(layout: SCurveLayout, out: Path) {
        val b = layout.topBounds
        val r = 42f
        out.reset()
        if (layout.hasWeather) {
            val outerR = layout.cradleR + layout.channelGap
            val wingBottom = layout.weatherRect.top - layout.channelGap
            val wingR = 30f.coerceAtMost(((wingBottom - b.top) - r - 6f).coerceAtLeast(16f))

            val endAngleDeg = 120f
            val endRad = endAngleDeg * (PI / 180.0)
            val arcEndX = layout.orbCx + (outerR * cos(endRad)).toFloat()
            val arcEndY = layout.orbCy + (outerR * sin(endRad)).toFloat()
            val tanX = sin(endRad).toFloat()
            val tanY = (-cos(endRad)).toFloat().coerceAtLeast(0.25f)
            val dyToBottom = (b.bottom - arcEndY).coerceAtLeast(8f)
            val stepT = (dyToBottom * 0.55f) / tanY
            val botCtrl1X = arcEndX + tanX * stepT
            val botCtrl1Y = (arcEndY + tanY * stepT).coerceAtMost(b.bottom - 1f)
            val noseTipX = (arcEndX + 20f).coerceAtMost(layout.orbCx - 22f)
            val botEndX = (arcEndX - 12f).coerceAtLeast(b.left + r + 40f)

            out.moveTo(b.left + r, b.top)
            out.lineTo(b.right - r, b.top)
            out.quadTo(b.right, b.top, b.right, b.top + r)
            out.lineTo(b.right, wingBottom - wingR)
            out.quadTo(b.right, wingBottom, b.right - wingR, wingBottom)
            out.lineTo(layout.orbCx, wingBottom)
            tmpRect.set(
                layout.orbCx - outerR,
                layout.orbCy - outerR,
                layout.orbCx + outerR,
                layout.orbCy + outerR
            )
            out.arcTo(tmpRect, 270f, endAngleDeg - 270f, false)
            out.cubicTo(
                botCtrl1X, botCtrl1Y,
                noseTipX, b.bottom,
                botEndX, b.bottom
            )
            out.lineTo(b.left + r, b.bottom)
            out.quadTo(b.left, b.bottom, b.left, b.bottom - r)
            out.lineTo(b.left, b.top + r)
            out.quadTo(b.left, b.top, b.left + r, b.top)
            out.close()
        } else {
            out.addRoundRect(b, r, r, Path.Direction.CW)
        }
    }

    private fun buildWeatherCardPath(layout: SCurveLayout, out: Path) {
        val w = layout.weatherRect
        val rightR = 34f
        val leftR = layout.cradleR
        out.reset()
        out.moveTo(w.left + leftR, w.top)
        out.lineTo(w.right - rightR, w.top)
        out.quadTo(w.right, w.top, w.right, w.top + rightR)
        out.lineTo(w.right, w.bottom - rightR)
        out.quadTo(w.right, w.bottom, w.right - rightR, w.bottom)
        out.lineTo(w.left + leftR, w.bottom)
        tmpRect.set(w.left, w.top, w.left + leftR * 2f, w.bottom)
        out.arcTo(tmpRect, 90f, 180f, false)
        out.close()
    }

    private fun drawLeftSCurveClockChamber(
        canvas: Canvas,
        layout: SCurveLayout,
        state: HudTelemetryState,
        fonts: HudFonts,
        animTimeSec: Float,
        clockFlipProgress: Float
    ) {
        buildLeftClockChamberPath(layout, leftClockPath)
        val glass = 0.85f
        val panelAlpha = (54 + state.panelOpacity * 82f).roundToInt().coerceIn(42, 136)
        val b = layout.topBounds

        pFill.reset()
        pFill.isAntiAlias = true
        pFill.style = Paint.Style.FILL
        pFill.shader = MemoryManagementEngine.getOrCreateLinearGradient(
            b.left, b.top, b.right, b.bottom,
            intArrayOf(
                Color.argb(panelAlpha, 54, 68, 88),
                Color.argb((panelAlpha * 0.85f).roundToInt(), 30, 41, 58)
            ),
            null,
            Shader.TileMode.CLAMP
        )
        canvas.drawPath(leftClockPath, pFill)
        pFill.shader = null

        // Crisp beveled rim + cyan catchlight on top & bottom-right curve
        pStroke.reset()
        pStroke.isAntiAlias = true
        pStroke.style = Paint.Style.STROKE
        pStroke.strokeWidth = 2.0f
        pStroke.shader = MemoryManagementEngine.getOrCreateLinearGradient(
            b.left, b.top, b.right, b.bottom,
            intArrayOf(
                Color.argb((195 * glass).roundToInt(), 255, 255, 255),
                Color.argb((155 * glass).roundToInt(), 125, 232, 255),
                Color.argb((80 * glass).roundToInt(), 210, 224, 240),
                Color.argb((175 * glass).roundToInt(), 110, 235, 255)
            ),
            floatArrayOf(0f, 0.35f, 0.68f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawPath(leftClockPath, pStroke)
        pStroke.shader = null

        // Subtle cyan catchlight glow near top and bottom shoulders
        val topStreakX = if (layout.hasWeather) {
            b.left + (layout.orbCx - b.left) * 0.44f
        } else {
            b.centerX()
        }
        drawSpecularStreak(canvas, topStreakX, b.top, 180f, state.customization.accentColorArgb, glass)
        if (state.customization.showWeatherSection) {
            drawSpecularStreak(canvas, layout.leftBotSplitX - 58f, b.bottom, 140f, state.customization.accentColorArgb, glass)
        }

        // Clock & Date content inside left chamber
        val contentLeft = b.left + 44f
        val safeRightAtClock = if (state.customization.showWeatherSection) {
            (layout.orbCx - layout.cradleR - 36f).coerceAtLeast(contentLeft + 340f)
        } else {
            b.right - 44f
        }
        val availClockW = (safeRightAtClock - contentLeft).coerceAtLeast(320f)
        val fontScale = state.customization.fontScale.coerceIn(0.85f, 1.15f)

        val hourPair = state.hourText.padStart(2, '0').take(2)
        val minPair = state.minuteText.padStart(2, '0').take(2)
        val clockBottomY: Float

        if (state.customization.clockStyle == ClockStyle.HTC_FLIP ||
            state.customization.clockStyle == ClockStyle.FLIP_ANIMATED
        ) {
            val tileH = 166f
            val tileW = min(210f, (availClockW - 42f) * 0.46f)
            val colonGap = 32f
            val clockTop = b.top + 38f
            val oldH = state.prevHourText.ifBlank { hourPair }.padStart(2, '0').take(2)
            val oldM = state.prevMinuteText.ifBlank { minPair }.padStart(2, '0').take(2)
            val effProg = if (state.customization.clockStyle == ClockStyle.HTC_FLIP) 1f else clockFlipProgress
            drawFlipTile(canvas, contentLeft, clockTop, tileW, tileH, oldH, hourPair, effProg, fonts, state, animTimeSec)
            LiquidGlassEffects.drawLiquidGlassColonDot(canvas, contentLeft + tileW + colonGap * 0.5f, clockTop + tileH * 0.36f, 8.5f)
            LiquidGlassEffects.drawLiquidGlassColonDot(canvas, contentLeft + tileW + colonGap * 0.5f, clockTop + tileH * 0.64f, 8.5f)
            drawFlipTile(canvas, contentLeft + tileW + colonGap, clockTop, tileW, tileH, oldM, minPair, effProg, fonts, state, animTimeSec)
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
                    clockTop + tileH - 12f,
                    pText
                )
            }
            clockBottomY = clockTop + tileH + 14f
        } else {
            val timeStr = if (state.customization.showSeconds) {
                "$hourPair:$minPair:${state.second.toString().padStart(2, '0')}"
            } else {
                "$hourPair:$minPair"
            }
            pText.reset()
            pText.flags = CRISP_TEXT_FLAGS
            pText.textSize = (if (state.customization.showSeconds) 142f else 192f) * fontScale
            pText.typeface = fonts.vietnam
            pText.textAlign = Paint.Align.LEFT
            pText.letterSpacing = -0.03f
            val measuredClockW = pText.measureText(timeStr)
            if (measuredClockW > availClockW && measuredClockW > 0f) {
                pText.textSize *= (availClockW / measuredClockW)
            }
            val clockBaseline = b.top + 206f
            pText.shader = MemoryManagementEngine.getOrCreateLinearGradient(
                contentLeft, clockBaseline - pText.textSize,
                contentLeft, clockBaseline,
                intArrayOf(
                    Color.WHITE,
                    Color.rgb(225, 244, 255),
                    Color.rgb(168, 224, 255)
                ),
                floatArrayOf(0f, 0.58f, 1f),
                Shader.TileMode.CLAMP
            )
            pText.setShadowLayer(14f, 0f, 4f, Color.argb(120, 48, 175, 255))
            canvas.drawText(timeStr, contentLeft, clockBaseline, pText)
            pText.shader = null
            pText.clearShadowLayer()
            clockBottomY = clockBaseline + 26f
        }

        // Gregorian Date line
        val safeDateW = if (state.customization.showWeatherSection) {
            (layout.orbCx - layout.cradleR - 46f - contentLeft).coerceAtLeast(300f)
        } else {
            b.right - 44f - contentLeft
        }
        val dateBaseline = (clockBottomY + 40f).coerceAtMost(b.bottom - 134f)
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
        var nextY = dateBaseline + 46f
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
            nextY += 30f
        } else {
            nextY -= 12f
        }
        pText.clearShadowLayer()

        // Location Pill ("📍 Cần Thơ")
        val pillH = 44f
        val pillTop = nextY.coerceAtMost(b.bottom - pillH - 22f)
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
        pFill.color = Color.argb((74 * glass).roundToInt().coerceIn(48, 96), 255, 255, 255)
        canvas.drawRoundRect(tmpRect, pillH * 0.5f, pillH * 0.5f, pFill)

        pStroke.reset()
        pStroke.isAntiAlias = true
        pStroke.style = Paint.Style.STROKE
        pStroke.strokeWidth = 1.2f
        pStroke.color = Color.argb((120 * glass).roundToInt(), 220, 236, 252)
        canvas.drawRoundRect(tmpRect, pillH * 0.5f, pillH * 0.5f, pStroke)

        val pinCx = tmpRect.left + 26f
        val pinCy = tmpRect.centerY()
        drawLocationPinIcon(canvas, pinCx, pinCy, 10f, Color.parseColor("#E2E8F0"))

        val fmCity = pText.fontMetrics
        val cityBaseline = tmpRect.centerY() - (fmCity.ascent + fmCity.descent) * 0.5f
        canvas.drawText(state.locationName, tmpRect.left + 44f, cityBaseline, pText)
    }

    private fun drawTopRightHeaderBar(
        canvas: Canvas,
        layout: SCurveLayout,
        state: HudTelemetryState,
        fonts: HudFonts,
        animTimeSec: Float
    ) {
        val bar = if (state.customization.showWeatherSection) {
            layout.headerRect
        } else {
            RectF(layout.topBounds.right - 390f, layout.topBounds.top + 18f, layout.topBounds.right - 22f, layout.topBounds.top + 96f)
        }
        val glass = 0.85f

        // Centered inner badge inside the unified top-right wing ("Cập Nhật Lần Cuối • HH:mm")
        val badgeText = when {
            state.isWeatherLoading -> "Đang đồng bộ dữ liệu..."
            state.weatherUpdatedAtMillis > 0L -> {
                val timeStr = timeFmtThreadLocal.get()!!.format(Date(state.weatherUpdatedAtMillis))
                "Cập Nhật Lần Cuối • $timeStr"
            }
            else -> "Cập Nhật Lần Cuối"
        }
        val fontScale = state.customization.fontScale.coerceIn(0.85f, 1.15f)
        pText.reset()
        pText.flags = CRISP_TEXT_FLAGS
        pText.color = Color.parseColor("#E6EEF8")
        pText.textSize = (22f * fontScale).coerceIn(17f, 25f)
        pText.typeface = fonts.vietnam
        pText.letterSpacing = 0.02f
        pText.textAlign = Paint.Align.LEFT

        val iconW = 30f
        val iconGap = 14f
        val maxTextW = (bar.width() - 84f - iconW - iconGap).coerceAtLeast(120f)
        val measuredW = pText.measureText(badgeText)
        if (measuredW > maxTextW && measuredW > 0f) {
            pText.textSize *= (maxTextW / measuredW)
        }
        val innerPillW = (pText.measureText(badgeText) + iconW + iconGap + 44f).coerceAtMost(bar.width() - 28f)
        val innerPillH = (bar.height() * 0.50f).coerceIn(40f, 52f)
        tmpRect.set(
            bar.centerX() - innerPillW * 0.5f,
            bar.centerY() - innerPillH * 0.5f,
            bar.centerX() + innerPillW * 0.5f,
            bar.centerY() + innerPillH * 0.5f
        )

        pFill.reset()
        pFill.isAntiAlias = true
        pFill.style = Paint.Style.FILL
        pFill.color = Color.argb(62, 18, 28, 42)
        canvas.drawRoundRect(tmpRect, innerPillH * 0.5f, innerPillH * 0.5f, pFill)

        pStroke.reset()
        pStroke.isAntiAlias = true
        pStroke.style = Paint.Style.STROKE
        pStroke.strokeWidth = 1.1f
        pStroke.color = Color.argb((125 * glass).roundToInt(), 186, 224, 255)
        canvas.drawRoundRect(tmpRect, innerPillH * 0.5f, innerPillH * 0.5f, pStroke)

        val contentStart = tmpRect.left + 22f
        drawDualToggleIcon(canvas, contentStart + iconW * 0.5f, tmpRect.centerY(), iconW, Color.parseColor("#BAE6FD"))

        val fm = pText.fontMetrics
        val baseline = tmpRect.centerY() - (fm.ascent + fm.descent) * 0.5f
        pText.setShadowLayer(2f, 0f, 1f, Color.argb(120, 0, 0, 0))
        canvas.drawText(badgeText, contentStart + iconW + iconGap, baseline, pText)
        pText.clearShadowLayer()
    }

    private fun drawRightWeatherCard(
        canvas: Canvas,
        layout: SCurveLayout,
        state: HudTelemetryState,
        fonts: HudFonts,
        animTimeSec: Float,
        includeWeatherScene: Boolean,
        includeWeatherEffects: Boolean
    ) {
        buildWeatherCardPath(layout, weatherCardPath)
        val card = layout.weatherRect
        val glass = 0.85f

        // Subtle dark translucent inner glass panel
        val cardAlpha = (54 + state.panelOpacity * 74f).roundToInt().coerceIn(42, 128)
        pFill.reset()
        pFill.isAntiAlias = true
        pFill.style = Paint.Style.FILL
        pFill.shader = MemoryManagementEngine.getOrCreateLinearGradient(
            card.left, card.top, card.right, card.bottom,
            intArrayOf(
                Color.argb(cardAlpha, 52, 66, 86),
                Color.argb((cardAlpha * 0.88f).roundToInt(), 30, 41, 58)
            ),
            null,
            Shader.TileMode.CLAMP
        )
        canvas.drawPath(weatherCardPath, pFill)
        pFill.shader = null

        // Weather atmosphere & particles clipped strictly to weather card under orb and text
        if (includeWeatherEffects && includeWeatherScene) {
            canvas.save()
            canvas.clipPath(weatherCardPath)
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
            canvas.restore()
        }

        // Beveled rim around the curved weather card
        pStroke.reset()
        pStroke.isAntiAlias = true
        pStroke.style = Paint.Style.STROKE
        pStroke.strokeWidth = 2.0f
        pStroke.shader = MemoryManagementEngine.getOrCreateLinearGradient(
            card.left, card.top, card.right, card.bottom,
            intArrayOf(
                Color.argb((190 * glass).roundToInt(), 255, 255, 255),
                Color.argb((150 * glass).roundToInt(), 255, 212, 150),
                Color.argb((105 * glass).roundToInt(), 200, 224, 248),
                Color.argb((165 * glass).roundToInt(), 185, 165, 255)
            ),
            floatArrayOf(0f, 0.35f, 0.7f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawPath(weatherCardPath, pStroke)
        pStroke.shader = null

        drawSpecularStreak(canvas, card.centerX(), card.top, 140f, Color.rgb(255, 215, 155), glass)
        drawSpecularStreak(canvas, card.centerX(), card.bottom, 150f, Color.rgb(195, 165, 255), glass)

        // 3D Glass Weather Orb on left cradle
        draw3DWeatherGlassOrb(canvas, layout, state, animTimeSec, includeWeatherScene, includeWeatherEffects)

        // Right-side Temperature, ↑↓ Pills, Condition, and Mandatory Secondary Metrics
        val readLeft = layout.orbCx + layout.orbR + 26f
        val readRight = card.right - 26f
        val readAvailW = (readRight - readLeft).coerceAtLeast(220f)
        val fontScale = state.customization.fontScale.coerceIn(0.85f, 1.15f)

        // Top row inside readout: Large Temp ("30°") on left + stacked ↑/↓ pills on right
        val pillH = 44f
        val pillGap = 12f
        val pillW = min(132f, readAvailW * 0.32f)
        val pillsLeft = readRight - pillW
        val tempAvailW = (pillsLeft - readLeft - 14f).coerceAtLeast(120f)

        val tempText = state.currentTempC?.let { "${formatTemp(it, state.useFahrenheit)}°" } ?: "--°"
        pText.reset()
        pText.flags = CRISP_TEXT_FLAGS
        pText.color = Color.WHITE
        pText.textSize = (132f * fontScale).coerceIn(96f, 148f)
        pText.typeface = fonts.chakra
        pText.textAlign = Paint.Align.LEFT
        val tW = pText.measureText(tempText)
        if (tW > tempAvailW && tW > 0f) {
            pText.textSize *= (tempAvailW / tW)
        }
        pText.setShadowLayer(8f, 0f, 3f, Color.argb(120, 0, 0, 0))
        val topRowCy = card.top + card.height() * 0.34f
        val fmTemp = pText.fontMetrics
        val tempBaseline = topRowCy - (fmTemp.ascent + fmTemp.descent) * 0.5f
        canvas.drawText(tempText, readLeft, tempBaseline, pText)

        // Stacked ↑ High / ↓ Low translucent glass pills
        val hiText = state.highTempC?.let { "↑ ${formatTemp(it, state.useFahrenheit)}°" } ?: "↑ --"
        val loText = state.lowTempC?.let { "↓ ${formatTemp(it, state.useFahrenheit)}°" } ?: "↓ --"
        val stackTop = topRowCy - (pillH * 2f + pillGap) * 0.5f
        val hiRect = RectF(pillsLeft, stackTop, readRight, stackTop + pillH)
        val loRect = RectF(pillsLeft, stackTop + pillH + pillGap, readRight, stackTop + pillH * 2f + pillGap)
        drawTintedHiLoPill(canvas, hiRect, hiText, Color.parseColor("#FF7A70"), Color.parseColor("#FCA5A5"), fonts)
        drawTintedHiLoPill(canvas, loRect, loText, Color.parseColor("#34D399"), Color.parseColor("#6EE7B7"), fonts)

        // Row 2: "Cần Thơ • Có mây rải rác"
        val condLine = "${state.locationName} • ${state.weatherConditionLabel}"
        pText.reset()
        pText.flags = CRISP_TEXT_FLAGS
        pText.color = Color.parseColor("#E6EFF8")
        pText.textSize = (28.5f * fontScale).coerceIn(21f, 33f)
        pText.typeface = fonts.vietnam
        pText.textAlign = Paint.Align.LEFT
        val condW = pText.measureText(condLine)
        if (condW > readAvailW && condW > 0f) {
            pText.textSize *= (readAvailW / condW)
        }
        pText.setShadowLayer(3f, 0f, 1f, Color.argb(110, 0, 0, 0))
        val condBaseline = card.top + card.height() * 0.69f
        canvas.drawText(condLine, readLeft, condBaseline, pText)
        pText.clearShadowLayer()

        // Row 3: Mandatory Weather Secondary Metrics Row (Wind • Humidity • UV)
        val readCenterX = (readLeft + readRight) * 0.5f
        LiquidGlassEffects.drawWeatherSecondaryMetricsRow(
            canvas = canvas,
            centerX = readCenterX,
            centerY = card.top + card.height() * 0.855f,
            maxWidth = readAvailW,
            baseTextSize = (24f * fontScale).coerceIn(18f, 27f),
            state = state,
            typeface = fonts.vietnam
        )
    }

    private fun draw3DWeatherGlassOrb(
        canvas: Canvas,
        layout: SCurveLayout,
        state: HudTelemetryState,
        animTimeSec: Float,
        includeWeatherScene: Boolean,
        includeWeatherEffects: Boolean
    ) {
        val cx = layout.orbCx
        val cy = layout.orbCy
        val r = layout.orbR
        val glass = 0.85f

        // 1. Exterior soft shadow under sphere
        com.example.graphics.StaticGlassRenderer.drawSoftGlowFillCircle(
            canvas = canvas,
            cx = cx + 2f,
            cy = cy + 8f,
            radius = r,
            color = Color.argb((85 * glass).roundToInt(), 0, 0, 0),
            paint = pGlow,
            blurRadiusPx = 12f
        )

        // 2. Spherical glass body gradient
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

        // 3. Weather scene inside orb
        orbPath.reset()
        orbPath.addCircle(cx, cy, r - 2f, Path.Direction.CW)
        if (includeWeatherScene) {
            canvas.save()
            canvas.clipPath(orbPath)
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

        // 4. Inner spherical lens sheen (upper-left specular dome + lower-right rim reflection)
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

        // 5. Crisp beveled 3D spherical rim with subtle prismatic sheen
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
        pText.textSize = 25f
        pText.typeface = fonts.chakra
        pText.textAlign = Paint.Align.CENTER
        pText.setShadowLayer(2f, 0f, 1f, Color.argb(120, 0, 0, 0))
        val fm = pText.fontMetrics
        val baseline = rect.centerY() - (fm.ascent + fm.descent) * 0.5f
        canvas.drawText(text, rect.centerX(), baseline, pText)
        pText.clearShadowLayer()
    }

    private fun drawBottomDockPills(
        canvas: Canvas,
        layout: SCurveLayout,
        state: HudTelemetryState,
        fonts: HudFonts,
        animTimeSec: Float
    ) {
        val dock = layout.dockBounds
        val panelAlpha = (52 + state.panelOpacity * 78f).roundToInt().coerceIn(42, 130)
        pFill.reset()
        pFill.isAntiAlias = true
        pFill.style = Paint.Style.FILL
        pFill.shader = MemoryManagementEngine.getOrCreateLinearGradient(
            dock.left, dock.top, dock.left, dock.bottom,
            intArrayOf(
                Color.argb(panelAlpha, 52, 66, 86),
                Color.argb((panelAlpha * 0.90f).roundToInt(), 30, 40, 56)
            ),
            null,
            Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(dock, 40f, 40f, pFill)
        pFill.shader = null

        val enabledTabs = buildList {
            if (state.customization.showBatteryTab) add(0)
            if (state.customization.showTempTab) add(1)
            if (state.customization.showRamTab) add(2)
            if (state.customization.showStorageTab) add(3)
        }
        if (enabledTabs.isEmpty()) return

        val padX = 36f
        val availW = (dock.width() - padX * 2f).coerceAtLeast(600f)
        val gap = (availW * 0.022f).coerceIn(22f, 40f)
        val maxCapW = ((availW - gap * 3f) / 4f).coerceAtLeast(240f)
        val capW = if (enabledTabs.size == 4) {
            maxCapW
        } else {
            min(maxCapW * 1.18f, (availW - gap * (enabledTabs.size - 1)) / enabledTabs.size.toFloat())
        }
        val groupW = capW * enabledTabs.size + gap * (enabledTabs.size - 1).coerceAtLeast(0)
        val startX = dock.centerX() - groupW * 0.5f

        val capTop = dock.top + 30f
        val capH = 114f
        val labelY = capTop + capH + 44f

        enabledTabs.forEachIndexed { idx, tabKind ->
            val left = startX + idx * (capW + gap)
            val capRect = RectF(left, capTop, left + capW, capTop + capH)
            when (tabKind) {
                0 -> {
                    val accent = HudTelemetryMetrics.resolveBatteryColorArgb(state.batteryPercent)
                    val hi = HudTelemetryMetrics.resolveBatteryHighlightArgb(state.batteryPercent)
                    drawDockTelemetryCapsule(
                        canvas = canvas,
                        capRect = capRect,
                        labelY = labelY,
                        ratio = (state.batteryPercent / 100f).coerceIn(0f, 1f),
                        accent = accent,
                        highlight = hi,
                        valueText = "${state.batteryPercent}%",
                        titleText = "PIN",
                        specText = if (state.isCharging) "Đang sạc" else null,
                        specColor = hi,
                        state = state,
                        fonts = fonts,
                        animTimeSec = animTimeSec
                    ) { cx, cy -> drawBatteryOutlineIcon(canvas, cx, cy, accent, state.isCharging) }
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
                    drawDockTelemetryCapsule(
                        canvas = canvas,
                        capRect = capRect,
                        labelY = labelY,
                        ratio = (tempC / 50f).coerceIn(0.06f, 1f),
                        accent = accent,
                        highlight = hi,
                        valueText = tempVal,
                        titleText = "NHIỆT ĐỘ",
                        specText = status,
                        specColor = hi,
                        state = state,
                        fonts = fonts,
                        animTimeSec = animTimeSec
                    ) { cx, cy -> drawThermometerOutlineIcon(canvas, cx, cy, accent) }
                }
                2 -> {
                    val purple = Color.parseColor("#B967FF")
                    val purpleHi = Color.parseColor("#E9B8FF")
                    val ramSpec = HudTelemetryMetrics.formatCapacityRatio(state.ramUsedGb, state.ramTotalGb)
                    drawDockTelemetryCapsule(
                        canvas = canvas,
                        capRect = capRect,
                        labelY = labelY,
                        ratio = (state.ramUsedPercent / 100f).coerceIn(0f, 1f),
                        accent = purple,
                        highlight = purpleHi,
                        valueText = "${state.ramUsedPercent}%",
                        titleText = "RAM",
                        specText = ramSpec,
                        specColor = Color.parseColor("#F4E5FF"),
                        state = state,
                        fonts = fonts,
                        animTimeSec = animTimeSec
                    ) { cx, cy -> drawCpuOutlineIcon(canvas, cx, cy, purple) }
                }
                3 -> {
                    val cyan = Color.parseColor("#24CEFF")
                    val cyanHi = Color.parseColor("#9EF0FF")
                    val storageSpec = HudTelemetryMetrics.formatCapacityRatio(state.storageUsedGb, state.storageTotalGb)
                    drawDockTelemetryCapsule(
                        canvas = canvas,
                        capRect = capRect,
                        labelY = labelY,
                        ratio = (state.storageUsedPercent / 100f).coerceIn(0f, 1f),
                        accent = cyan,
                        highlight = cyanHi,
                        valueText = "${state.storageUsedPercent}%",
                        titleText = "BỘ NHỚ",
                        specText = storageSpec,
                        specColor = Color.parseColor("#DCF9FF"),
                        state = state,
                        fonts = fonts,
                        animTimeSec = animTimeSec
                    ) { cx, cy -> drawStorageOutlineIcon(canvas, cx, cy, cyan) }
                }
            }
        }
    }

    private inline fun drawDockTelemetryCapsule(
        canvas: Canvas,
        capRect: RectF,
        labelY: Float,
        ratio: Float,
        accent: Int,
        highlight: Int,
        valueText: String,
        titleText: String,
        specText: String?,
        specColor: Int,
        state: HudTelemetryState,
        fonts: HudFonts,
        animTimeSec: Float,
        drawIcon: (cx: Float, cy: Float) -> Unit
    ) {
        val glass = 0.85f
        val capH = capRect.height()
        val capR = capH * 0.5f

        // 1. Subtle outer accent glow
        com.example.graphics.StaticGlassRenderer.drawSoftGlowRoundRect(
            canvas = canvas,
            rect = capRect,
            cornerRadius = capR,
            baseStrokeWidth = 4f,
            color = HudTelemetryMetrics.withAlpha(accent, (65 * glass).roundToInt()),
            paint = pGlow,
            blurRadiusPx = 7f
        )

        // 2. Tinted Liquid Glass capsule body
        pFill.reset()
        pFill.isAntiAlias = true
        pFill.style = Paint.Style.FILL
        pFill.shader = MemoryManagementEngine.getOrCreateLinearGradient(
            capRect.left, capRect.top, capRect.right, capRect.bottom,
            intArrayOf(
                HudTelemetryMetrics.withAlpha(accent, (32 * glass).roundToInt().coerceIn(20, 48)),
                Color.argb(95, 22, 32, 46),
                HudTelemetryMetrics.withAlpha(accent, (68 * glass).roundToInt().coerceIn(40, 88))
            ),
            floatArrayOf(0f, 0.45f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(capRect, capR, capR, pFill)
        pFill.shader = null

        LiquidGlassEffects.drawGlassTileSurface(
            canvas = canvas,
            rect = capRect,
            cornerRadius = capR,
            animTimeSec = animTimeSec
        )

        // 3. Tinted luminous rim on capsule
        pStroke.reset()
        pStroke.isAntiAlias = true
        pStroke.style = Paint.Style.STROKE
        pStroke.strokeWidth = 2.0f
        pStroke.shader = MemoryManagementEngine.getOrCreateLinearGradient(
            capRect.left, capRect.top, capRect.right, capRect.bottom,
            intArrayOf(
                HudTelemetryMetrics.withAlpha(highlight, (195 * glass).roundToInt()),
                HudTelemetryMetrics.withAlpha(accent, (125 * glass).roundToInt()),
                HudTelemetryMetrics.withAlpha(highlight, (175 * glass).roundToInt())
            ),
            floatArrayOf(0f, 0.5f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(capRect, capR, capR, pStroke)
        pStroke.shader = null

        // 4. Circular glowing arc progress ring on left cap
        val ringCx = capRect.left + capH * 0.5f
        val ringCy = capRect.centerY()
        val ringR = capH * 0.355f

        pFill.reset()
        pFill.isAntiAlias = true
        pFill.style = Paint.Style.FILL
        pFill.color = Color.argb(148, 12, 18, 28)
        canvas.drawCircle(ringCx, ringCy, ringR, pFill)

        pStroke.reset()
        pStroke.isAntiAlias = true
        pStroke.style = Paint.Style.STROKE
        pStroke.strokeWidth = 7.5f
        pStroke.color = HudTelemetryMetrics.withAlpha(accent, 48)
        canvas.drawCircle(ringCx, ringCy, ringR, pStroke)

        val sweep = (ratio.coerceIn(0.05f, 1f) * 360f)
        tmpRect.set(ringCx - ringR, ringCy - ringR, ringCx + ringR, ringCy + ringR)

        com.example.graphics.StaticGlassRenderer.drawSoftGlowArc(
            canvas = canvas,
            rect = tmpRect,
            startAngle = -90f,
            sweepAngle = sweep,
            baseStrokeWidth = 6.5f,
            color = HudTelemetryMetrics.withAlpha(accent, (135 * glass).roundToInt()),
            paint = pGlow,
            blurRadiusPx = 5f
        )

        pStroke.reset()
        pStroke.isAntiAlias = true
        pStroke.style = Paint.Style.STROKE
        pStroke.strokeCap = Paint.Cap.ROUND
        pStroke.strokeWidth = 7.5f
        pStroke.shader = MemoryManagementEngine.getOrCreateLinearGradient(
            tmpRect.left, tmpRect.top, tmpRect.right, tmpRect.bottom,
            intArrayOf(highlight, accent),
            null,
            Shader.TileMode.CLAMP
        )
        canvas.drawArc(tmpRect, -90f, sweep, false, pStroke)
        pStroke.shader = null

        drawIcon(ringCx, ringCy)

        // 5. Primary value text inside right side of capsule
        val fontScale = state.customization.fontScale.coerceIn(0.85f, 1.15f)
        val valLeft = ringCx + ringR + 14f
        val valRight = capRect.right - 22f
        val valAvailW = (valRight - valLeft).coerceAtLeast(80f)
        pText.reset()
        pText.flags = CRISP_TEXT_FLAGS
        pText.color = Color.WHITE
        pText.textSize = (36f * fontScale).coerceIn(28f, 42f)
        pText.typeface = fonts.chakra
        pText.textAlign = Paint.Align.CENTER
        val vw = pText.measureText(valueText)
        if (vw > valAvailW && vw > 0f) {
            pText.textSize *= (valAvailW / vw)
        }
        pText.setShadowLayer(6f, 0f, 1.5f, Color.argb(175, 0, 0, 0))
        val fmVal = pText.fontMetrics
        val valBaseline = capRect.centerY() - (fmVal.ascent + fmVal.descent) * 0.5f
        canvas.drawText(valueText, (valLeft + valRight) * 0.5f, valBaseline, pText)

        // 6. Single-line centered Tab Title + Tab-colored Spec Pill underneath capsule
        val cx = capRect.centerX()
        val maxSubW = capRect.width() - 12f
        val specVal = specText?.takeIf { it.isNotBlank() }
        val rowCy = labelY

        pText.reset()
        pText.flags = CRISP_TEXT_FLAGS
        pText.textSize = (22.5f * fontScale).coerceIn(17.5f, 25f)
        pText.typeface = fonts.chakra
        pText.textAlign = Paint.Align.LEFT
        pText.letterSpacing = 0.03f

        val pillPadX = 22f
        val gap = if (specVal != null) 10f else 0f
        val rawTitleW = pText.measureText(titleText)
        val rawSpecW = if (specVal != null) pText.measureText(specVal) + pillPadX else 0f
        val rawTotalW = rawTitleW + gap + rawSpecW
        if (rawTotalW > maxSubW && rawTotalW > 0f) {
            val shrink = ((maxSubW - gap - (if (specVal != null) pillPadX else 0f)) /
                (rawTitleW + if (specVal != null) pText.measureText(specVal) else 0f)).coerceIn(0.65f, 1f)
            pText.textSize *= shrink
        }

        val titleW = pText.measureText(titleText)
        val specTextW = if (specVal != null) pText.measureText(specVal) else 0f
        val pillW = if (specVal != null) (specTextW + pillPadX).coerceAtMost(maxSubW - titleW - gap) else 0f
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
                    HudTelemetryMetrics.withAlpha(accent, (72 * glass).roundToInt().coerceIn(42, 92)),
                    HudTelemetryMetrics.withAlpha(accent, (46 * glass).roundToInt().coerceIn(28, 66))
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

    private fun drawSpecularStreak(canvas: Canvas, cx: Float, y: Float, width: Float, color: Int, glass: Float) {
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

    private fun drawDualToggleIcon(canvas: Canvas, cx: Float, cy: Float, width: Float, color: Int) {
        val pillW = width
        val pillH = width * 0.36f
        val r = pillH * 0.5f

        pStroke.reset()
        pStroke.isAntiAlias = true
        pStroke.style = Paint.Style.STROKE
        pStroke.strokeWidth = 1.6f
        pStroke.color = color

        pFill.reset()
        pFill.isAntiAlias = true
        pFill.style = Paint.Style.FILL
        pFill.color = color

        // Top switch
        tmpRect2.set(cx - pillW * 0.5f, cy - pillH - 2f, cx + pillW * 0.5f, cy - 2f)
        canvas.drawRoundRect(tmpRect2, r, r, pStroke)
        canvas.drawCircle(tmpRect2.left + r, tmpRect2.centerY(), r * 0.58f, pFill)

        // Bottom switch
        tmpRect2.set(cx - pillW * 0.5f, cy + 2f, cx + pillW * 0.5f, cy + pillH + 2f)
        canvas.drawRoundRect(tmpRect2, r, r, pStroke)
        canvas.drawCircle(tmpRect2.right - r, tmpRect2.centerY(), r * 0.58f, pFill)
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
        val bw = 30f
        val bh = 18f
        val left = cx - bw * 0.5f - 1.5f
        val top = cy - bh * 0.5f
        tmpRect.set(left, top, left + bw, top + bh)

        pStroke.reset()
        pStroke.isAntiAlias = true
        pStroke.style = Paint.Style.STROKE
        pStroke.strokeWidth = 2.4f
        pStroke.color = color
        pStroke.setShadowLayer(6f, 0f, 0f, HudTelemetryMetrics.withAlpha(color, 175))
        canvas.drawRoundRect(tmpRect, 4.5f, 4.5f, pStroke)

        pFill.reset()
        pFill.isAntiAlias = true
        pFill.color = color
        tmpRect2.set(left + bw + 1.5f, cy - 4f, left + bw + 4.5f, cy + 4f)
        canvas.drawRoundRect(tmpRect2, 1.8f, 1.8f, pFill)

        tmpRect2.set(left + 4f, top + 4f, left + bw - 7f, top + bh - 4f)
        canvas.drawRoundRect(tmpRect2, 2.2f, 2.2f, pFill)
        if (isCharging) {
            pFill.color = Color.WHITE
            canvas.drawCircle(cx, cy, 3f, pFill)
        }
        pStroke.clearShadowLayer()
    }

    private fun drawThermometerOutlineIcon(canvas: Canvas, cx: Float, cy: Float, color: Int) {
        pStroke.reset()
        pStroke.isAntiAlias = true
        pStroke.style = Paint.Style.STROKE
        pStroke.strokeWidth = 2.4f
        pStroke.color = color
        pStroke.setShadowLayer(6f, 0f, 0f, HudTelemetryMetrics.withAlpha(color, 175))
        tmpRect.set(cx - 4f, cy - 14f, cx + 4f, cy + 4f)
        canvas.drawRoundRect(tmpRect, 4f, 4f, pStroke)
        canvas.drawCircle(cx, cy + 9f, 6.8f, pStroke)

        pFill.reset()
        pFill.isAntiAlias = true
        pFill.color = color
        canvas.drawCircle(cx, cy + 9f, 3.8f, pFill)
        canvas.drawRect(cx - 1.6f, cy - 5f, cx + 1.6f, cy + 6f, pFill)
        pStroke.clearShadowLayer()
    }

    private fun drawCpuOutlineIcon(canvas: Canvas, cx: Float, cy: Float, color: Int) {
        val half = 10.5f
        pStroke.reset()
        pStroke.isAntiAlias = true
        pStroke.style = Paint.Style.STROKE
        pStroke.strokeWidth = 2.2f
        pStroke.color = color
        pStroke.setShadowLayer(6f, 0f, 0f, HudTelemetryMetrics.withAlpha(color, 175))
        for (i in -1..1) {
            val off = i * 5.6f
            canvas.drawLine(cx + off, cy - half - 4.5f, cx + off, cy - half, pStroke)
            canvas.drawLine(cx + off, cy + half, cx + off, cy + half + 4.5f, pStroke)
            canvas.drawLine(cx - half - 4.5f, cy + off, cx - half, cy + off, pStroke)
            canvas.drawLine(cx + half, cy + off, cx + half + 4.5f, cy + off, pStroke)
        }
        tmpRect.set(cx - half, cy - half, cx + half, cy + half)
        canvas.drawRoundRect(tmpRect, 3.5f, 3.5f, pStroke)
        tmpRect2.set(cx - 4f, cy - 4f, cx + 4f, cy + 4f)
        canvas.drawRoundRect(tmpRect2, 1.6f, 1.6f, pStroke)
        pStroke.clearShadowLayer()
    }

    private fun drawStorageOutlineIcon(canvas: Canvas, cx: Float, cy: Float, color: Int) {
        val w = 27f
        val h = 17f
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
        pStroke.strokeWidth = 2.4f
        pStroke.strokeJoin = Paint.Join.ROUND
        pStroke.color = color
        pStroke.setShadowLayer(6f, 0f, 0f, HudTelemetryMetrics.withAlpha(color, 175))
        canvas.drawPath(tmpPath, pStroke)
        canvas.drawLine(cx - w * 0.44f, cy + 1.5f, cx + w * 0.44f, cy + 1.5f, pStroke)

        pFill.reset()
        pFill.isAntiAlias = true
        pFill.color = color
        canvas.drawCircle(cx + w * 0.25f, cy + h * 0.26f, 1.8f, pFill)
        pStroke.clearShadowLayer()
    }

    private fun formatTemp(tempC: Int, useFahrenheit: Boolean): Int {
        return if (useFahrenheit) ((tempC * 9f / 5f) + 32f).roundToInt() else tempC
    }
}
