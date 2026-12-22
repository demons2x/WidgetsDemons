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

/**
 * Renders the 10th widget style ([com.example.model.WidgetPresetStyle.TRIPLE_ORB_GLASS_5X2]):
 * Three interlocking circular & hexagonal Liquid Glass chambers:
 * - Left Glass Disc: double-bezel glowing cyan-white ring with digital clock (or 3D flip tiles),
 *   Gregorian Date, Lunar Date, and Location capsule pill
 * - Right Glass Disc: symmetrical glass circle housing the 2x2 neon progress rings
 *   (Battery, Temperature, RAM, Storage) with centered outline icons and single-line Title + Spec Pills
 * - Center Weather Pod: taller rounded-trapezoid bridge layered cleanly over glowing cyan side beams,
 *   containing the 3D Snow-Globe Weather Orb on a frosted glass pedestal, side-by-side ↑ [Temp°] ↓ row,
 *   location • condition line, and mandatory secondary weather metrics row.
 */
object OrbGlassHudWidgetRenderer {

    private const val DEFAULT_LOGICAL_W = 1920f
    private const val BASE_H = 780f

    private data class OrbLayout(
        val logicalW: Float,
        val leftCx: Float,
        val rightCx: Float,
        val discCy: Float,
        val discR: Float,
        val podBounds: RectF,
        val orbCx: Float,
        val orbCy: Float,
        val orbR: Float,
        val sceneScale: Float,
        val hasWeather: Boolean,
        val hasRightDisc: Boolean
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
    private val leftDiscPath = Path()
    private val rightDiscPath = Path()
    private val podPath = Path()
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

    private fun computeLayout(logicalW: Float, state: HudTelemetryState): OrbLayout {
        val spacing = state.customization.spacingScale.coerceIn(0.85f, 1.15f)
        val outerPad = (18f * spacing).coerceIn(12f, 24f)
        val availW = (logicalW - outerPad * 2f).coerceAtLeast(1200f)
        val availH = BASE_H - outerPad * 2f

        val cfg = state.customization
        val hasWeather = cfg.showWeatherSection
        val hasRightDisc = cfg.showBatteryTab || cfg.showTempTab || cfg.showRamTab || cfg.showStorageTab

        val discCy = BASE_H * 0.50f
        val maxDiscR: Float
        val leftCx: Float
        val rightCx: Float
        val podCx: Float
        val orbR: Float

        when {
            hasWeather && hasRightDisc -> {
                podCx = logicalW * 0.50f
                maxDiscR = min(availH * 0.422f, availW * 0.168f).coerceIn(230f, 314f)
                leftCx = outerPad + maxDiscR
                rightCx = logicalW - outerPad - maxDiscR
                val centerSpan = ((rightCx - maxDiscR) - (leftCx + maxDiscR)).coerceAtLeast(280f)
                val maxOrbFromSpan = (centerSpan * 0.5f - 34f).coerceAtLeast(124f)
                orbR = min(availH * 0.252f, maxOrbFromSpan).coerceIn(124f, 189f)
            }
            hasWeather && !hasRightDisc -> {
                maxDiscR = min(availH * 0.432f, availW * 0.195f).coerceIn(240f, 324f)
                leftCx = logicalW * 0.28f
                podCx = logicalW * 0.67f
                rightCx = logicalW
                orbR = min(availH * 0.256f, availW * 0.122f).coerceIn(136f, 192f)
            }
            !hasWeather && hasRightDisc -> {
                maxDiscR = min(availH * 0.438f, availW * 0.205f).coerceIn(245f, 330f)
                leftCx = logicalW * 0.30f
                rightCx = logicalW * 0.70f
                podCx = logicalW * 0.50f
                orbR = 0f
            }
            else -> {
                maxDiscR = min(availH * 0.445f, availW * 0.22f).coerceIn(250f, 336f)
                leftCx = logicalW * 0.50f
                rightCx = logicalW
                podCx = logicalW
                orbR = 0f
            }
        }

        val podTop = outerPad
        val podBot = BASE_H - outerPad
        val podBounds = if (hasWeather) {
            val podHalfW = if (hasRightDisc) {
                (podCx - leftCx).coerceAtLeast(orbR * 1.45f)
            } else {
                (availW * 0.22f).coerceAtLeast(orbR * 1.55f)
            }
            RectF(podCx - podHalfW, podTop, podCx + podHalfW, podBot)
        } else {
            RectF()
        }

        val orbCx = if (hasWeather) podCx else 0f
        val orbCy = if (hasWeather) podTop + (podBot - podTop) * 0.375f else 0f
        val sceneScale = ((orbR * 0.80f) / 108f).coerceIn(0.95f, 1.42f)

        return OrbLayout(
            logicalW = logicalW,
            leftCx = leftCx,
            rightCx = rightCx,
            discCy = discCy,
            discR = maxDiscR,
            podBounds = podBounds,
            orbCx = orbCx,
            orbCy = orbCy,
            orbR = orbR,
            sceneScale = sceneScale,
            hasWeather = hasWeather,
            hasRightDisc = hasRightDisc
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
        return (layout.orbCx.roundToInt() * 7) +
            (layout.orbCy.roundToInt() * 13) +
            (layout.orbR.roundToInt() * 31) +
            (if (layout.hasWeather) 1 else 0) +
            (if (layout.hasRightDisc) 2 else 0)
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

        // 1. Horizontal glass bridge wing & glowing cyan beams behind the 3 chambers
        drawHorizontalBridgeBeams(canvas, layout, state)

        // 2. Center Rounded-Flare Weather Pod drawn behind the 2 side discs with disc junctions carved out
        if (layout.hasWeather) {
            drawCenterWeatherPod(canvas, layout, state, fonts, animTimeSec, includeWeatherLayer, includeWeatherEffects)
        }

        // 3. Left Circular Glass Clock & Date Disc (100% complete unbroken circle on top)
        drawLeftClockDisc(canvas, layout, state, fonts, animTimeSec, clockFlipProgress)

        // 4. Right Circular Glass 2x2 Hardware Monitor Disc (100% complete unbroken circle on top)
        if (layout.hasRightDisc) {
            drawRightRingsDisc(canvas, layout, state, fonts, animTimeSec)
        }

        canvas.restore()
        canvas.drawFilter = prevFilter
    }

    private fun drawHorizontalBridgeBeams(canvas: Canvas, layout: OrbLayout, state: HudTelemetryState) {
        val glass = 0.85f
        val accent = state.customization.accentColorArgb
        val topNeckY = layout.discCy - layout.discR * 0.74f
        val botNeckY = layout.discCy + layout.discR * 0.74f

        if (layout.hasWeather) {
            val leftStart = layout.leftCx + layout.discR * 0.42f
            val podTopFlatHalf = (layout.orbR * 0.88f).coerceIn(132f, 174f)
            val leftPodEnd = layout.orbCx - podTopFlatHalf * 0.85f

            drawBridgeGlassWing(canvas, leftStart, topNeckY, leftPodEnd, botNeckY, layout, glass)
            drawNeonBeamSegment(canvas, leftStart, topNeckY, leftPodEnd, topNeckY, accent, glass)
            drawNeonBeamSegment(canvas, leftStart, botNeckY, leftPodEnd, botNeckY, accent, glass)

            if (layout.hasRightDisc) {
                val rightPodStart = layout.orbCx + podTopFlatHalf * 0.85f
                val rightEnd = layout.rightCx - layout.discR * 0.42f
                drawBridgeGlassWing(canvas, rightPodStart, topNeckY, rightEnd, botNeckY, layout, glass)
                drawNeonBeamSegment(canvas, rightPodStart, topNeckY, rightEnd, topNeckY, accent, glass)
                drawNeonBeamSegment(canvas, rightPodStart, botNeckY, rightEnd, botNeckY, accent, glass)
            }
        } else if (layout.hasRightDisc) {
            val leftStart = layout.leftCx + layout.discR * 0.62f
            val rightEnd = layout.rightCx - layout.discR * 0.62f
            drawBridgeGlassWing(canvas, leftStart, topNeckY, rightEnd, botNeckY, layout, glass)
            drawNeonBeamSegment(canvas, leftStart, topNeckY, rightEnd, topNeckY, accent, glass)
            drawNeonBeamSegment(canvas, leftStart, botNeckY, rightEnd, botNeckY, accent, glass)
        }
    }

    private fun drawBridgeGlassWing(
        canvas: Canvas,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        layout: OrbLayout,
        glass: Float
    ) {
        if (right <= left) return
        tmpPath.reset()
        tmpPath.addRect(left, top, right, bottom, Path.Direction.CW)
        leftDiscPath.reset()
        leftDiscPath.addCircle(layout.leftCx, layout.discCy, layout.discR, Path.Direction.CW)
        tmpPath.op(leftDiscPath, Path.Op.DIFFERENCE)
        if (layout.hasRightDisc) {
            rightDiscPath.reset()
            rightDiscPath.addCircle(layout.rightCx, layout.discCy, layout.discR, Path.Direction.CW)
            tmpPath.op(rightDiscPath, Path.Op.DIFFERENCE)
        }

        pFill.reset()
        pFill.isAntiAlias = true
        pFill.style = Paint.Style.FILL
        pFill.shader = MemoryManagementEngine.getOrCreateLinearGradient(
            left, top, left, bottom,
            intArrayOf(
                Color.argb((38 * glass).roundToInt(), 175, 210, 245),
                Color.argb((14 * glass).roundToInt(), 45, 70, 105),
                Color.argb((32 * glass).roundToInt(), 160, 200, 238)
            ),
            floatArrayOf(0f, 0.5f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawPath(tmpPath, pFill)
        pFill.shader = null
    }

    private fun drawNeonBeamSegment(
        canvas: Canvas,
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float,
        accent: Int,
        glass: Float
    ) {
        com.example.graphics.StaticGlassRenderer.drawSoftGlowLine(
            canvas = canvas,
            startX = x1,
            startY = y1,
            endX = x2,
            endY = y2,
            baseStrokeWidth = 6f,
            color = HudTelemetryMetrics.withAlpha(accent, (150 * glass).roundToInt()),
            paint = pGlow,
            blurRadiusPx = 9f
        )

        pStroke.reset()
        pStroke.isAntiAlias = true
        pStroke.style = Paint.Style.STROKE
        pStroke.strokeWidth = 3.2f
        pStroke.shader = MemoryManagementEngine.getOrCreateLinearGradient(
            x1, y1, x2, y2,
            intArrayOf(
                Color.TRANSPARENT,
                Color.argb((220 * glass).roundToInt(), 215, 248, 255),
                HudTelemetryMetrics.withAlpha(accent, (210 * glass).roundToInt()),
                Color.TRANSPARENT
            ),
            floatArrayOf(0f, 0.32f, 0.68f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawLine(x1, y1, x2, y2, pStroke)
        pStroke.shader = null
    }

    private fun buildCenterPodPath(layout: OrbLayout, out: Path, outerCornerRadius: Float) {
        val b = layout.podBounds
        val cx = b.centerX()
        val top = b.top
        val bot = b.bottom
        val topFlatHalfW = (layout.orbR * 0.88f).coerceIn(132f, 174f)
        val cornerR = outerCornerRadius.coerceIn(0f, minOf(topFlatHalfW * 0.65f, b.height() * 0.24f))
        val neckTopY = layout.discCy - layout.discR * 0.56f
        val neckBotY = layout.discCy + layout.discR * 0.56f

        val leftAnchorX = (layout.leftCx + layout.discR * 0.44f).coerceAtMost(cx - topFlatHalfW - 60f)
        val rightAnchorX = if (layout.hasRightDisc) {
            (layout.rightCx - layout.discR * 0.44f).coerceAtLeast(cx + topFlatHalfW + 60f)
        } else {
            cx + topFlatHalfW + 108f
        }

        val topRightCornerStartX = cx + topFlatHalfW
        val topLeftCornerStartX = cx - topFlatHalfW
        val topCornerEndY = top + cornerR

        out.reset()
        out.moveTo(topLeftCornerStartX, top)
        out.lineTo(topRightCornerStartX, top)

        if (layout.hasRightDisc) {
            val shoulderEndX = topRightCornerStartX + cornerR
            val flarePullX = ((rightAnchorX - shoulderEndX) * 0.44f).coerceIn(72f, 136f)
            out.quadTo(topRightCornerStartX + cornerR * 0.72f, top, shoulderEndX, topCornerEndY)
            out.cubicTo(
                shoulderEndX + 26f, top + 118f,
                shoulderEndX + flarePullX, neckTopY - 4f,
                rightAnchorX, neckTopY
            )
            out.lineTo(rightAnchorX, neckBotY)
            out.cubicTo(
                shoulderEndX + flarePullX, neckBotY + 4f,
                shoulderEndX + 26f, bot - 118f,
                shoulderEndX, bot - cornerR
            )
            out.quadTo(topRightCornerStartX + cornerR * 0.72f, bot, topRightCornerStartX, bot)
        } else {
            out.quadTo(rightAnchorX, top, rightAnchorX, top + b.height() * 0.5f)
            out.quadTo(rightAnchorX, bot, topRightCornerStartX, bot)
        }

        out.lineTo(topLeftCornerStartX, bot)

        val leftShoulderEndX = topLeftCornerStartX - cornerR
        val leftFlarePullX = ((leftShoulderEndX - leftAnchorX) * 0.44f).coerceIn(72f, 136f)
        out.quadTo(topLeftCornerStartX - cornerR * 0.72f, bot, leftShoulderEndX, bot - cornerR)
        out.cubicTo(
            leftShoulderEndX - 26f, bot - 118f,
            leftShoulderEndX - leftFlarePullX, neckBotY + 4f,
            leftAnchorX, neckBotY
        )
        out.lineTo(leftAnchorX, neckTopY)
        out.cubicTo(
            leftShoulderEndX - leftFlarePullX, neckTopY - 4f,
            leftShoulderEndX - 26f, top + 118f,
            leftShoulderEndX, topCornerEndY
        )
        out.quadTo(topLeftCornerStartX - cornerR * 0.72f, top, topLeftCornerStartX, top)
        out.close()

        // Carve out the left & right circular disc footprints so both side circles stay 100% clean & unbroken
        leftDiscPath.reset()
        leftDiscPath.addCircle(layout.leftCx, layout.discCy, layout.discR, Path.Direction.CW)
        out.op(leftDiscPath, Path.Op.DIFFERENCE)

        if (layout.hasRightDisc) {
            rightDiscPath.reset()
            rightDiscPath.addCircle(layout.rightCx, layout.discCy, layout.discR, Path.Direction.CW)
            out.op(rightDiscPath, Path.Op.DIFFERENCE)
        }
    }

    private fun drawLeftClockDisc(
        canvas: Canvas,
        layout: OrbLayout,
        state: HudTelemetryState,
        fonts: HudFonts,
        animTimeSec: Float,
        clockFlipProgress: Float
    ) {
        val cx = layout.leftCx
        val cy = layout.discCy
        val r = layout.discR
        val discBounds = RectF(cx - r, cy - r, cx + r, cy + r)
        leftDiscPath.reset()
        leftDiscPath.addCircle(cx, cy, r, Path.Direction.CW)

        val customBg = state.customization.backgroundTintArgb
        val isCustomBg = customBg != 0xFF0A1220.toInt()
        val topShell = if (isCustomBg) customBg else Color.rgb(255, 255, 255)
        val botShell = if (isCustomBg) HudTelemetryMetrics.lerpRgb(customBg, Color.BLACK, 0.28f) else Color.rgb(242, 246, 252)

        LiquidGlassEffects.drawLiquidGlassChamber(
            canvas = canvas,
            path = leftDiscPath,
            bounds = discBounds,
            baseTopColor = topShell,
            baseBottomColor = botShell,
            accentColor = state.customization.accentColorArgb,
            opacity = state.panelOpacity,
            animTimeSec = animTimeSec,
            cornerBevelWidth = 2.0f,
            isOuterShell = true
        )

        canvas.save()
        canvas.clipPath(leftDiscPath)
        WeatherAnimationEngine.drawAtmosphereBackdrop(
            canvas = canvas,
            bounds = discBounds,
            effect = state.weatherEffect,
            isDay = state.isDay,
            animTimeSec = animTimeSec,
            drawStaticPart = true,
            drawAnimatedPart = false
        )
        canvas.restore()

        val glass = 0.85f
        val accent = state.customization.accentColorArgb

        // Concentric inner glowing cyan-white bezel ring inside Left Disc
        val ringR = r * 0.855f
        pFill.reset()
        pFill.isAntiAlias = true
        pFill.style = Paint.Style.FILL
        pFill.shader = MemoryManagementEngine.getOrCreateRadialGradient(
            cx, cy - ringR * 0.22f, ringR * 1.18f,
            intArrayOf(
                Color.argb((68 * glass).roundToInt(), 115, 148, 185),
                Color.argb((96 * glass).roundToInt(), 36, 52, 74)
            ),
            null,
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, ringR, pFill)
        pFill.shader = null

        // Smooth diagonal upper-right glossy glass cut sheen inside ring (no vertical box seam)
        tmpPath.reset()
        tmpPath.addCircle(cx, cy, ringR - 2f, Path.Direction.CW)
        canvas.save()
        canvas.clipPath(tmpPath)
        tmpPath.reset()
        tmpPath.moveTo(cx - ringR * 0.25f, cy - ringR)
        tmpPath.lineTo(cx + ringR, cy - ringR)
        tmpPath.lineTo(cx + ringR, cy + ringR * 0.25f)
        tmpPath.close()
        pFill.reset()
        pFill.isAntiAlias = true
        pFill.style = Paint.Style.FILL
        pFill.shader = MemoryManagementEngine.getOrCreateLinearGradient(
            cx + ringR * 0.12f, cy - ringR * 0.85f,
            cx + ringR * 0.72f, cy + ringR * 0.12f,
            intArrayOf(
                Color.argb((38 * glass).roundToInt(), 255, 255, 255),
                Color.argb((12 * glass).roundToInt(), 220, 242, 255),
                Color.TRANSPARENT
            ),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawPath(tmpPath, pFill)
        pFill.shader = null
        canvas.restore()

        // Glowing neon outer ring around the inner clock circle
        com.example.graphics.StaticGlassRenderer.drawSoftGlowCircle(
            canvas = canvas,
            cx = cx,
            cy = cy,
            radius = ringR,
            baseStrokeWidth = 6f,
            color = HudTelemetryMetrics.withAlpha(accent, (135 * glass).roundToInt()),
            paint = pGlow,
            blurRadiusPx = 9f
        )

        pStroke.reset()
        pStroke.isAntiAlias = true
        pStroke.style = Paint.Style.STROKE
        pStroke.strokeWidth = 5.5f
        pStroke.shader = MemoryManagementEngine.getOrCreateLinearGradient(
            cx - ringR, cy - ringR, cx + ringR, cy + ringR,
            intArrayOf(
                Color.argb((240 * glass).roundToInt(), 238, 250, 255),
                HudTelemetryMetrics.withAlpha(accent, (215 * glass).roundToInt()),
                Color.argb((185 * glass).roundToInt(), 200, 232, 255),
                Color.argb((235 * glass).roundToInt(), 235, 248, 255)
            ),
            floatArrayOf(0f, 0.35f, 0.7f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, ringR, pStroke)
        pStroke.shader = null

        // Content inside Left Disc: Clock + Date + Lunar + Location Pill
        val fontScale = state.customization.fontScale.coerceIn(0.85f, 1.15f)
        val hourPair = state.hourText.padStart(2, '0').take(2)
        val minPair = state.minuteText.padStart(2, '0').take(2)
        val innerMaxW = ringR * 1.56f

        if (state.customization.clockStyle == ClockStyle.HTC_FLIP ||
            state.customization.clockStyle == ClockStyle.FLIP_ANIMATED
        ) {
            val tileW = (innerMaxW * 0.43f).coerceIn(120f, 185f)
            val tileH = (ringR * 0.56f).coerceIn(115f, 165f)
            val colonGap = 28f
            val totalClockW = tileW * 2f + colonGap
            val clockLeft = cx - totalClockW * 0.5f
            val clockTop = cy - ringR * 0.46f
            val oldH = state.prevHourText.ifBlank { hourPair }.padStart(2, '0').take(2)
            val oldM = state.prevMinuteText.ifBlank { minPair }.padStart(2, '0').take(2)
            val effProg = if (state.customization.clockStyle == ClockStyle.HTC_FLIP) 1f else clockFlipProgress

            drawFlipTile(canvas, clockLeft, clockTop, tileW, tileH, oldH, hourPair, effProg, fonts, state, animTimeSec)
            LiquidGlassEffects.drawLiquidGlassColonDot(canvas, cx, clockTop + tileH * 0.36f, 7f)
            LiquidGlassEffects.drawLiquidGlassColonDot(canvas, cx, clockTop + tileH * 0.64f, 7f)
            drawFlipTile(canvas, clockLeft + tileW + colonGap, clockTop, tileW, tileH, oldM, minPair, effProg, fonts, state, animTimeSec)
        } else {
            val timeStr = if (state.customization.showSeconds) {
                "$hourPair:$minPair:${state.second.toString().padStart(2, '0')}"
            } else {
                "$hourPair:$minPair"
            }
            pText.reset()
            pText.flags = CRISP_TEXT_FLAGS
            pText.textSize = (ringR * 0.54f * fontScale).coerceIn(104f, 166f)
            pText.typeface = fonts.vietnam
            pText.textAlign = Paint.Align.CENTER
            pText.letterSpacing = -0.01f
            val tw = pText.measureText(timeStr)
            if (tw > innerMaxW && tw > 0f) {
                pText.textSize *= (innerMaxW / tw)
            }
            val clockCy = cy - ringR * 0.14f
            val fm = pText.fontMetrics
            val baseline = clockCy - (fm.ascent + fm.descent) * 0.5f
            pText.shader = MemoryManagementEngine.getOrCreateLinearGradient(
                cx - innerMaxW * 0.5f, baseline - pText.textSize,
                cx - innerMaxW * 0.5f, baseline,
                intArrayOf(Color.WHITE, Color.rgb(220, 246, 255), Color.rgb(168, 228, 255)),
                floatArrayOf(0f, 0.56f, 1f),
                Shader.TileMode.CLAMP
            )
            pText.setShadowLayer(10f, 0f, 3f, Color.argb(120, 48, 175, 255))
            canvas.drawText(timeStr, cx, baseline, pText)
            pText.shader = null
            pText.clearShadowLayer()
        }

        // Gregorian Date
        var infoY = cy + ringR * 0.24f
        val dateMaxW = ringR * 1.48f
        pText.reset()
        pText.flags = CRISP_TEXT_FLAGS
        pText.color = Color.WHITE
        pText.textSize = (32f * fontScale).coerceIn(24f, 38f)
        pText.typeface = fonts.vietnam
        pText.textAlign = Paint.Align.CENTER
        val dw = pText.measureText(state.gregorianDateText)
        if (dw > dateMaxW && dw > 0f) {
            pText.textSize *= (dateMaxW / dw)
        }
        pText.setShadowLayer(4f, 0f, 1.5f, Color.argb(120, 0, 0, 0))
        canvas.drawText(state.gregorianDateText, cx, infoY, pText)
        infoY += 38f

        if (state.customization.showLunarDate) {
            pText.reset()
            pText.flags = CRISP_TEXT_FLAGS
            pText.color = Color.parseColor("#CBD8E8")
            pText.textSize = (24.5f * fontScale).coerceIn(18f, 28f)
            pText.typeface = fonts.vietnam
            pText.textAlign = Paint.Align.CENTER
            val lw = pText.measureText(state.lunarDateText)
            if (lw > dateMaxW * 0.92f && lw > 0f) {
                pText.textSize *= ((dateMaxW * 0.92f) / lw)
            }
            pText.setShadowLayer(3f, 0f, 1f, Color.argb(105, 0, 0, 0))
            canvas.drawText(state.lunarDateText, cx, infoY, pText)
            infoY += 20f
        } else {
            infoY += 8f
        }
        pText.clearShadowLayer()

        // Location Pill
        val pillH = 42f
        val pillTop = infoY.coerceAtMost(cy + ringR - pillH - 22f)
        pText.reset()
        pText.flags = CRISP_TEXT_FLAGS
        pText.color = Color.parseColor("#EAF2FA")
        pText.textSize = (22.5f * fontScale).coerceIn(17f, 26f)
        pText.typeface = fonts.vietnam
        pText.textAlign = Paint.Align.LEFT
        val maxCityW = (ringR * 1.18f - 64f).coerceAtLeast(90f)
        val rawCityW = pText.measureText(state.locationName)
        if (rawCityW > maxCityW && rawCityW > 0f) {
            pText.textSize *= (maxCityW / rawCityW)
        }
        val pillW = (pText.measureText(state.locationName) + 66f).coerceAtMost(ringR * 1.24f)
        tmpRect.set(cx - pillW * 0.5f, pillTop, cx + pillW * 0.5f, pillTop + pillH)

        pFill.reset()
        pFill.isAntiAlias = true
        pFill.style = Paint.Style.FILL
        pFill.color = Color.argb((68 * glass).roundToInt().coerceIn(44, 92), 255, 255, 255)
        canvas.drawRoundRect(tmpRect, pillH * 0.5f, pillH * 0.5f, pFill)

        pStroke.reset()
        pStroke.isAntiAlias = true
        pStroke.style = Paint.Style.STROKE
        pStroke.strokeWidth = 1.2f
        pStroke.color = Color.argb((125 * glass).roundToInt(), 215, 232, 250)
        canvas.drawRoundRect(tmpRect, pillH * 0.5f, pillH * 0.5f, pStroke)

        drawLocationPinIcon(canvas, tmpRect.left + 23f, tmpRect.centerY(), 9f, Color.parseColor("#E2E8F0"))
        val fmCity = pText.fontMetrics
        val cityBase = tmpRect.centerY() - (fmCity.ascent + fmCity.descent) * 0.5f
        canvas.drawText(state.locationName, tmpRect.left + 40f, cityBase, pText)
    }

    private fun drawCenterWeatherPod(
        canvas: Canvas,
        layout: OrbLayout,
        state: HudTelemetryState,
        fonts: HudFonts,
        animTimeSec: Float,
        includeWeatherScene: Boolean,
        includeWeatherEffects: Boolean
    ) {
        val w = layout.podBounds
        val outerCorner = com.example.model.WidgetCornerRadius.toLogicalRadius(
            cornerRadiusDp = state.customization.widgetCornerRadiusDp,
            logicalHeight = BASE_H
        )
        buildCenterPodPath(layout, podPath, outerCorner)
        val glassBounds = RectF(
            layout.orbCx - layout.orbR * 1.65f,
            w.top,
            layout.orbCx + layout.orbR * 1.65f,
            w.bottom
        )

        val customBg = state.customization.backgroundTintArgb
        val isCustomBg = customBg != 0xFF0A1220.toInt()
        val topShell = if (isCustomBg) customBg else Color.rgb(255, 255, 255)
        val botShell = if (isCustomBg) HudTelemetryMetrics.lerpRgb(customBg, Color.BLACK, 0.28f) else Color.rgb(242, 246, 252)

        LiquidGlassEffects.drawLiquidGlassChamber(
            canvas = canvas,
            path = podPath,
            bounds = glassBounds,
            baseTopColor = topShell,
            baseBottomColor = botShell,
            accentColor = state.customization.accentColorArgb,
            opacity = state.panelOpacity,
            animTimeSec = animTimeSec,
            cornerBevelWidth = 2.0f,
            isOuterShell = true
        )

        canvas.save()
        canvas.clipPath(podPath)
        WeatherAnimationEngine.drawAtmosphereBackdrop(
            canvas = canvas,
            bounds = w,
            effect = state.weatherEffect,
            isDay = state.isDay,
            animTimeSec = animTimeSec,
            drawStaticPart = true,
            drawAnimatedPart = includeWeatherScene && includeWeatherEffects
        )
        if (includeWeatherScene && includeWeatherEffects) {
            WeatherAnimationEngine.drawWeatherParticlesOverlay(
                canvas = canvas,
                bounds = w,
                effect = state.weatherEffect,
                animTimeSec = animTimeSec
            )
        }
        canvas.restore()

        // 3D Snow-Globe Weather Orb on frosted glass pedestal
        drawSnowGlobeWeatherOrb(canvas, layout, state, animTimeSec, includeWeatherScene, includeWeatherEffects)

        // Readout below pedestal: [ ↑ 31° ]   30°   [ ↓ 25° ]
        val fontScale = state.customization.fontScale.coerceIn(0.85f, 1.15f)
        val cx = w.centerX()
        val rowCy = layout.orbCy + layout.orbR + 82f
        val availW = (layout.orbR * 2.38f).coerceIn(320f, 460f)
        val bottomAvailW = (layout.orbR * 2.02f).coerceIn(280f, 388f)

        val tempText = state.currentTempC?.let { "${formatTemp(it, state.useFahrenheit)}°" } ?: "--°"
        pText.reset()
        pText.flags = CRISP_TEXT_FLAGS
        pText.color = Color.WHITE
        pText.textSize = (102f * fontScale).coerceIn(78f, 118f)
        pText.typeface = fonts.chakra
        pText.textAlign = Paint.Align.CENTER
        pText.setShadowLayer(8f, 0f, 3f, Color.argb(120, 0, 0, 0))
        val fmTemp = pText.fontMetrics
        val tempBase = rowCy - (fmTemp.ascent + fmTemp.descent) * 0.5f
        val tempW = pText.measureText(tempText)
        canvas.drawText(tempText, cx, tempBase, pText)
        pText.clearShadowLayer()

        val pillW = ((availW - tempW - 36f) * 0.5f).coerceIn(88f, 126f)
        val pillH = 42f
        val gapFromTemp = 16f
        val hiText = state.highTempC?.let { "↑ ${formatTemp(it, state.useFahrenheit)}°" } ?: "↑ --"
        val loText = state.lowTempC?.let { "↓ ${formatTemp(it, state.useFahrenheit)}°" } ?: "↓ --"

        val hiLeft = cx - tempW * 0.5f - gapFromTemp - pillW
        val loLeft = cx + tempW * 0.5f + gapFromTemp
        drawTintedHiLoPill(canvas, RectF(hiLeft, rowCy - pillH * 0.5f, hiLeft + pillW, rowCy + pillH * 0.5f), hiText, Color.parseColor("#FF7A70"), Color.parseColor("#FCA5A5"), fonts)
        drawTintedHiLoPill(canvas, RectF(loLeft, rowCy - pillH * 0.5f, loLeft + pillW, rowCy + pillH * 0.5f), loText, Color.parseColor("#34D399"), Color.parseColor("#6EE7B7"), fonts)

        // Location • Condition line
        val condLine = "${state.locationName} • ${state.weatherConditionLabel}"
        pText.reset()
        pText.flags = CRISP_TEXT_FLAGS
        pText.color = Color.parseColor("#E6EFF8")
        pText.textSize = (24f * fontScale).coerceIn(18f, 28f)
        pText.typeface = fonts.vietnam
        pText.textAlign = Paint.Align.CENTER
        val cw = pText.measureText(condLine)
        if (cw > bottomAvailW && cw > 0f) {
            pText.textSize *= (bottomAvailW / cw)
        }
        pText.setShadowLayer(3f, 0f, 1f, Color.argb(115, 0, 0, 0))
        canvas.drawText(condLine, cx, w.bottom - 58f, pText)
        pText.clearShadowLayer()

        // Mandatory Secondary Weather Metrics Row (Wind • Humidity • UV)
        LiquidGlassEffects.drawWeatherSecondaryMetricsRow(
            canvas = canvas,
            centerX = cx,
            centerY = w.bottom - 26f,
            maxWidth = bottomAvailW,
            baseTextSize = (19.5f * fontScale).coerceIn(15f, 22f),
            state = state,
            typeface = fonts.vietnam
        )
    }

    private fun drawSnowGlobeWeatherOrb(
        canvas: Canvas,
        layout: OrbLayout,
        state: HudTelemetryState,
        animTimeSec: Float,
        includeWeatherScene: Boolean,
        includeWeatherEffects: Boolean
    ) {
        val cx = layout.orbCx
        val cy = layout.orbCy
        val r = layout.orbR
        val glass = 0.85f

        // 3D Frosted Glass Pedestal Stand under the globe
        val pedW = r * 1.38f
        val pedTopY = cy + r * 0.80f
        val pedH = 38f

        tmpRect.set(cx - pedW * 0.52f, pedTopY + 8f, cx + pedW * 0.52f, pedTopY + pedH + 10f)
        com.example.graphics.StaticGlassRenderer.drawSoftGlowFillOval(
            canvas = canvas,
            rect = tmpRect,
            color = Color.argb((95 * glass).roundToInt(), 0, 0, 0),
            paint = pGlow,
            blurRadiusPx = 14f
        )

        // Pedestal lower cylindrical base
        pFill.reset()
        pFill.isAntiAlias = true
        pFill.style = Paint.Style.FILL
        pFill.shader = MemoryManagementEngine.getOrCreateLinearGradient(
            cx - pedW * 0.5f, pedTopY,
            cx + pedW * 0.5f, pedTopY,
            intArrayOf(
                Color.argb((95 * glass).roundToInt(), 110, 140, 175),
                Color.argb((155 * glass).roundToInt(), 210, 232, 255),
                Color.argb((85 * glass).roundToInt(), 100, 130, 165)
            ),
            floatArrayOf(0f, 0.5f, 1f),
            Shader.TileMode.CLAMP
        )
        tmpRect.set(cx - pedW * 0.5f, pedTopY, cx + pedW * 0.5f, pedTopY + pedH)
        canvas.drawRoundRect(tmpRect, pedH * 0.5f, pedH * 0.5f, pFill)
        pFill.shader = null

        // Pedestal top rim plate
        tmpRect2.set(cx - pedW * 0.48f, pedTopY - 6f, cx + pedW * 0.48f, pedTopY + 18f)
        pFill.color = Color.argb((95 * glass).roundToInt(), 195, 224, 250)
        canvas.drawOval(tmpRect2, pFill)
        pStroke.reset()
        pStroke.isAntiAlias = true
        pStroke.style = Paint.Style.STROKE
        pStroke.strokeWidth = 1.6f
        pStroke.color = Color.argb((180 * glass).roundToInt(), 230, 245, 255)
        canvas.drawOval(tmpRect2, pStroke)

        // Glass Orb Drop Shadow
        com.example.graphics.StaticGlassRenderer.drawSoftGlowFillCircle(
            canvas = canvas,
            cx = cx + 2f,
            cy = cy + 8f,
            radius = r,
            color = Color.argb((85 * glass).roundToInt(), 0, 0, 0),
            paint = pGlow,
            blurRadiusPx = 14f
        )

        // Orb Crystal Volume
        pFill.reset()
        pFill.isAntiAlias = true
        pFill.style = Paint.Style.FILL
        pFill.shader = MemoryManagementEngine.getOrCreateRadialGradient(
            cx - r * 0.25f, cy - r * 0.28f, r * 1.32f,
            intArrayOf(
                Color.argb((96 * glass).roundToInt(), 215, 238, 255),
                Color.argb((42 * glass).roundToInt(), 105, 142, 182),
                Color.argb((112 * glass).roundToInt(), 198, 230, 255)
            ),
            floatArrayOf(0f, 0.58f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, r, pFill)
        pFill.shader = null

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

        // Specular reflection arc & bottom caustic inside globe
        canvas.save()
        canvas.clipPath(orbPath)
        pFill.reset()
        pFill.isAntiAlias = true
        pFill.style = Paint.Style.FILL
        pFill.shader = MemoryManagementEngine.getOrCreateLinearGradient(
            cx - r * 0.65f, cy - r,
            cx + r * 0.3f, cy,
            intArrayOf(
                Color.argb((132 * glass).roundToInt(), 255, 255, 255),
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
        pStroke.strokeWidth = 2.6f
        pStroke.shader = MemoryManagementEngine.getOrCreateLinearGradient(
            cx - r, cy - r, cx + r, cy + r,
            intArrayOf(
                Color.argb((240 * glass).roundToInt(), 255, 255, 255),
                Color.argb((140 * glass).roundToInt(), 185, 228, 255),
                Color.argb((90 * glass).roundToInt(), 195, 208, 235),
                Color.argb((215 * glass).roundToInt(), 230, 244, 255)
            ),
            floatArrayOf(0f, 0.34f, 0.68f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, r, pStroke)
        pStroke.shader = null
    }

    private fun drawRightRingsDisc(
        canvas: Canvas,
        layout: OrbLayout,
        state: HudTelemetryState,
        fonts: HudFonts,
        animTimeSec: Float
    ) {
        val cx = layout.rightCx
        val cy = layout.discCy
        val r = layout.discR
        val discBounds = RectF(cx - r, cy - r, cx + r, cy + r)
        rightDiscPath.reset()
        rightDiscPath.addCircle(cx, cy, r, Path.Direction.CW)

        val customBg = state.customization.backgroundTintArgb
        val isCustomBg = customBg != 0xFF0A1220.toInt()
        val topShell = if (isCustomBg) customBg else Color.rgb(255, 255, 255)
        val botShell = if (isCustomBg) HudTelemetryMetrics.lerpRgb(customBg, Color.BLACK, 0.28f) else Color.rgb(242, 246, 252)

        LiquidGlassEffects.drawLiquidGlassChamber(
            canvas = canvas,
            path = rightDiscPath,
            bounds = discBounds,
            baseTopColor = topShell,
            baseBottomColor = botShell,
            accentColor = state.customization.accentColorArgb,
            opacity = state.panelOpacity,
            animTimeSec = animTimeSec,
            cornerBevelWidth = 2.0f,
            isOuterShell = true
        )

        val glass = 0.85f

        // Concentric inner glass bezel circle inside Right Disc
        val innerR = r * 0.905f
        pStroke.reset()
        pStroke.isAntiAlias = true
        pStroke.style = Paint.Style.STROKE
        pStroke.strokeWidth = 1.6f
        pStroke.color = Color.argb((110 * glass).roundToInt(), 210, 232, 252)
        canvas.drawCircle(cx, cy, innerR, pStroke)

        val enabledTabs = buildList {
            if (state.customization.showBatteryTab) add(0)
            if (state.customization.showTempTab) add(1)
            if (state.customization.showRamTab) add(2)
            if (state.customization.showStorageTab) add(3)
        }
        if (enabledTabs.isEmpty()) return

        val ringR: Float
        val positions: List<Pair<Float, Float>>
        when (enabledTabs.size) {
            1 -> {
                ringR = (r * 0.38f).coerceIn(82f, 118f)
                positions = listOf(cx to (cy - r * 0.07f))
            }
            2 -> {
                ringR = (r * 0.27f).coerceIn(64f, 86f)
                val dx = r * 0.38f
                positions = listOf((cx - dx) to (cy - r * 0.06f), (cx + dx) to (cy - r * 0.06f))
            }
            else -> {
                ringR = (r * 0.215f).coerceIn(48f, 68f)
                val dx = r * 0.345f
                val dyTop = cy - r * 0.385f
                val dyBot = cy + r * 0.265f
                positions = listOf(
                    (cx - dx) to dyTop,
                    (cx + dx) to dyTop,
                    (cx - dx) to dyBot,
                    (cx + dx) to dyBot
                )
            }
        }

        val fontScale = state.customization.fontScale.coerceIn(0.85f, 1.15f)
        val strokeW = (ringR * 0.145f).coerceIn(7f, 11f)
        val outerBorderR = ringR + strokeW * 0.72f
        val labelGap = (r * 0.056f).coerceIn(13f, 20f)
        val baseLabelTextSize = (r * 0.055f * fontScale).coerceIn(12.5f, 18.5f)
        val maxPillHalfH = (baseLabelTextSize * 1.42f).coerceIn(18f, 27f) * 0.5f
        val safeDiscR = innerR - (r * 0.032f).coerceIn(8f, 12f)
        val centerMargin = (r * 0.025f).coerceIn(6f, 10f)

        canvas.save()
        canvas.clipPath(rightDiscPath)
        enabledTabs.forEachIndexed { idx, tabKind ->
            val (rx, ry) = positions[idx]
            val labelY = ry + outerBorderR + labelGap
            val worstYOffset = maxOf(
                kotlin.math.abs((labelY + maxPillHalfH) - cy),
                kotlin.math.abs((labelY - maxPillHalfH) - cy)
            )
            val chordHalfW = if (worstYOffset < safeDiscR) {
                kotlin.math.sqrt((safeDiscR * safeDiscR - worstYOffset * worstYOffset).toDouble()).toFloat()
            } else {
                ringR
            }
            val (safeMinX, safeMaxX) = when {
                rx < cx - 1f -> (cx - chordHalfW) to (cx - centerMargin)
                rx > cx + 1f -> (cx + centerMargin) to (cx + chordHalfW)
                else -> (cx - chordHalfW) to (cx + chordHalfW)
            }
            when (tabKind) {
                0 -> {
                    val accent = HudTelemetryMetrics.resolveBatteryColorArgb(state.batteryPercent)
                    val hi = HudTelemetryMetrics.resolveBatteryHighlightArgb(state.batteryPercent)
                    drawDiscRingGauge(
                        canvas = canvas,
                        cx = rx,
                        cy = ry,
                        ringR = ringR,
                        strokeW = strokeW,
                        outerBorderR = outerBorderR,
                        labelY = labelY,
                        baseLabelTextSize = baseLabelTextSize,
                        safeMinX = safeMinX,
                        safeMaxX = safeMaxX,
                        ratio = (state.batteryPercent / 100f).coerceIn(0f, 1f),
                        accent = accent,
                        highlight = hi,
                        valueText = if (state.isCharging) "+${state.batteryPercent}%" else "${state.batteryPercent}%",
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
                    drawDiscRingGauge(
                        canvas = canvas,
                        cx = rx,
                        cy = ry,
                        ringR = ringR,
                        strokeW = strokeW,
                        outerBorderR = outerBorderR,
                        labelY = labelY,
                        baseLabelTextSize = baseLabelTextSize,
                        safeMinX = safeMinX,
                        safeMaxX = safeMaxX,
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
                    drawDiscRingGauge(
                        canvas = canvas,
                        cx = rx,
                        cy = ry,
                        ringR = ringR,
                        strokeW = strokeW,
                        outerBorderR = outerBorderR,
                        labelY = labelY,
                        baseLabelTextSize = baseLabelTextSize,
                        safeMinX = safeMinX,
                        safeMaxX = safeMaxX,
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
                    drawDiscRingGauge(
                        canvas = canvas,
                        cx = rx,
                        cy = ry,
                        ringR = ringR,
                        strokeW = strokeW,
                        outerBorderR = outerBorderR,
                        labelY = labelY,
                        baseLabelTextSize = baseLabelTextSize,
                        safeMinX = safeMinX,
                        safeMaxX = safeMaxX,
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
        canvas.restore()
    }

    private inline fun drawDiscRingGauge(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        ringR: Float,
        strokeW: Float,
        outerBorderR: Float,
        labelY: Float,
        baseLabelTextSize: Float,
        safeMinX: Float,
        safeMaxX: Float,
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

        // Outer glass halo ring matching the image's double-bezel ring look
        pStroke.reset()
        pStroke.isAntiAlias = true
        pStroke.style = Paint.Style.STROKE
        pStroke.strokeWidth = 1.6f
        pStroke.color = HudTelemetryMetrics.withAlpha(accent, (125 * glass).roundToInt())
        canvas.drawCircle(cx, cy, outerBorderR, pStroke)

        // Inner radial disc fill
        pFill.reset()
        pFill.isAntiAlias = true
        pFill.style = Paint.Style.FILL
        pFill.shader = MemoryManagementEngine.getOrCreateRadialGradient(
            cx, cy - ringR * 0.18f, ringR * 1.15f,
            intArrayOf(
                Color.argb(140, 22, 32, 46),
                Color.argb(170, 10, 16, 26)
            ),
            null,
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, ringR, pFill)
        pFill.shader = null

        // Background track
        pStroke.reset()
        pStroke.isAntiAlias = true
        pStroke.style = Paint.Style.STROKE
        pStroke.strokeWidth = strokeW
        pStroke.color = HudTelemetryMetrics.withAlpha(accent, 42)
        canvas.drawCircle(cx, cy, ringR, pStroke)

        val sweep = (ratio.coerceIn(0.05f, 1f) * 360f)
        tmpRect.set(cx - ringR, cy - ringR, cx + ringR, cy + ringR)

        com.example.graphics.StaticGlassRenderer.drawSoftGlowArc(
            canvas = canvas,
            rect = tmpRect,
            startAngle = -90f,
            sweepAngle = sweep,
            baseStrokeWidth = strokeW + 2.5f,
            color = HudTelemetryMetrics.withAlpha(accent, (150 * glass).roundToInt()),
            paint = pGlow,
            blurRadiusPx = 6f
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

        drawIcon(cx, cy - ringR * 0.29f)

        pText.reset()
        pText.flags = CRISP_TEXT_FLAGS
        pText.color = Color.WHITE
        pText.textSize = (ringR * 0.38f * fontScale).coerceIn(19f, 30f)
        pText.typeface = fonts.chakra
        pText.textAlign = Paint.Align.CENTER
        val maxValW = ringR * 1.42f
        val vw = pText.measureText(valueText)
        if (vw > maxValW && vw > 0f) {
            pText.textSize *= (maxValW / vw)
        }
        pText.setShadowLayer(6f, 0f, 1.5f, Color.argb(175, 0, 0, 0))
        val fmVal = pText.fontMetrics
        val valBase = cy + ringR * 0.28f - (fmVal.ascent + fmVal.descent) * 0.5f
        canvas.drawText(valueText, cx, valBase, pText)

        // Single-line Title + Tab-Colored Spec Pill cleanly beneath the ring & inside the disc chord
        val specVal = specText?.takeIf { it.isNotBlank() }
        val maxRowW = (safeMaxX - safeMinX).coerceAtLeast(48f)

        pText.reset()
        pText.flags = CRISP_TEXT_FLAGS
        pText.textSize = baseLabelTextSize
        pText.typeface = fonts.chakra
        pText.textAlign = Paint.Align.LEFT
        pText.letterSpacing = 0.015f

        var pillPadX = (baseLabelTextSize * 0.72f).coerceIn(10f, 15f)
        var gap = if (specVal != null) (baseLabelTextSize * 0.34f).coerceIn(4.5f, 7f) else 0f
        val rawTitleW = pText.measureText(titleText)
        val rawSpecTextW = if (specVal != null) pText.measureText(specVal) else 0f
        val rawTotalW = rawTitleW + gap + (if (specVal != null) rawSpecTextW + pillPadX else 0f)
        if (rawTotalW > maxRowW && rawTotalW > 0f) {
            val shrink = (maxRowW / rawTotalW).coerceIn(0.42f, 1f)
            pText.textSize *= shrink
            pillPadX *= shrink
            gap *= shrink
        }

        val titleW = pText.measureText(titleText)
        val specTextW = if (specVal != null) pText.measureText(specVal) else 0f
        val pillW = if (specVal != null) (specTextW + pillPadX).coerceAtMost((maxRowW - titleW - gap).coerceAtLeast(0f)) else 0f
        val totalLineW = titleW + gap + pillW
        val lineStartX = (cx - totalLineW * 0.5f).coerceIn(safeMinX, (safeMaxX - totalLineW).coerceAtLeast(safeMinX))
        val fmRow = pText.fontMetrics
        val rowBase = labelY - (fmRow.ascent + fmRow.descent) * 0.5f

        pText.color = Color.parseColor("#E4E8EE")
        pText.setShadowLayer(3f, 0f, 1f, Color.argb(135, 0, 0, 0))
        canvas.drawText(titleText, lineStartX, rowBase, pText)

        if (specVal != null && pillW > 14f) {
            val pillLeft = lineStartX + titleW + gap
            val pillH = (pText.textSize * 1.42f).coerceIn(18f, 27f)
            tmpRect2.set(pillLeft, labelY - pillH * 0.5f, pillLeft + pillW, labelY + pillH * 0.5f)
            val pillR = pillH * 0.5f

            pFill.reset()
            pFill.isAntiAlias = true
            pFill.style = Paint.Style.FILL
            pFill.color = HudTelemetryMetrics.withAlpha(accent, (62 * glass).roundToInt().coerceIn(38, 86))
            canvas.drawRoundRect(tmpRect2, pillR, pillR, pFill)

            pStroke.reset()
            pStroke.isAntiAlias = true
            pStroke.style = Paint.Style.STROKE
            pStroke.strokeWidth = 1.2f
            pStroke.color = HudTelemetryMetrics.withAlpha(accent, (185 * glass).roundToInt().coerceIn(115, 225))
            canvas.drawRoundRect(tmpRect2, pillR, pillR, pStroke)

            pText.color = specColor
            pText.textAlign = Paint.Align.CENTER
            pText.letterSpacing = 0.01f
            pText.setShadowLayer(2f, 0f, 1f, Color.argb(115, 0, 0, 0))
            canvas.drawText(specVal, tmpRect2.centerX(), rowBase, pText)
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
        pText.textSize = 24f
        pText.typeface = fonts.chakra
        pText.textAlign = Paint.Align.CENTER
        pText.setShadowLayer(2f, 0f, 1f, Color.argb(120, 0, 0, 0))
        val fm = pText.fontMetrics
        val baseline = rect.centerY() - (fm.ascent + fm.descent) * 0.5f
        canvas.drawText(text, rect.centerX(), baseline, pText)
        pText.clearShadowLayer()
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
        val radius = 18f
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
        pFlipText.textSize = h * 0.64f * state.customization.fontScale.coerceIn(0.85f, 1.15f)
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
        val bw = 27f
        val bh = 16f
        val left = cx - bw * 0.5f - 1.5f
        val top = cy - bh * 0.5f
        tmpRect.set(left, top, left + bw, top + bh)

        pStroke.reset()
        pStroke.isAntiAlias = true
        pStroke.style = Paint.Style.STROKE
        pStroke.strokeWidth = 2.2f
        pStroke.color = color
        pStroke.setShadowLayer(6f, 0f, 0f, HudTelemetryMetrics.withAlpha(color, 175))
        canvas.drawRoundRect(tmpRect, 4.2f, 4.2f, pStroke)

        pFill.reset()
        pFill.isAntiAlias = true
        pFill.color = color
        tmpRect2.set(left + bw + 1.5f, cy - 3.6f, left + bw + 4.2f, cy + 3.6f)
        canvas.drawRoundRect(tmpRect2, 1.6f, 1.6f, pFill)

        tmpRect2.set(left + 3.6f, top + 3.6f, left + bw - 6.5f, top + bh - 3.6f)
        canvas.drawRoundRect(tmpRect2, 2f, 2f, pFill)
        if (isCharging) {
            pFill.color = Color.WHITE
            canvas.drawCircle(cx, cy, 2.8f, pFill)
        }
        pStroke.clearShadowLayer()
    }

    private fun drawThermometerOutlineIcon(canvas: Canvas, cx: Float, cy: Float, color: Int) {
        pStroke.reset()
        pStroke.isAntiAlias = true
        pStroke.style = Paint.Style.STROKE
        pStroke.strokeWidth = 2.2f
        pStroke.color = color
        pStroke.setShadowLayer(6f, 0f, 0f, HudTelemetryMetrics.withAlpha(color, 175))
        tmpRect.set(cx - 3.6f, cy - 12.5f, cx + 3.6f, cy + 3.5f)
        canvas.drawRoundRect(tmpRect, 3.6f, 3.6f, pStroke)
        canvas.drawCircle(cx, cy + 8f, 6f, pStroke)

        pFill.reset()
        pFill.isAntiAlias = true
        pFill.color = color
        canvas.drawCircle(cx, cy + 8f, 3.3f, pFill)
        canvas.drawRect(cx - 1.4f, cy - 4.5f, cx + 1.4f, cy + 5.2f, pFill)
        pStroke.clearShadowLayer()
    }

    private fun drawCpuOutlineIcon(canvas: Canvas, cx: Float, cy: Float, color: Int) {
        val half = 9.5f
        pStroke.reset()
        pStroke.isAntiAlias = true
        pStroke.style = Paint.Style.STROKE
        pStroke.strokeWidth = 2.0f
        pStroke.color = color
        pStroke.setShadowLayer(6f, 0f, 0f, HudTelemetryMetrics.withAlpha(color, 175))
        for (i in -1..1) {
            val off = i * 5.0f
            canvas.drawLine(cx + off, cy - half - 4f, cx + off, cy - half, pStroke)
            canvas.drawLine(cx + off, cy + half, cx + off, cy + half + 4f, pStroke)
            canvas.drawLine(cx - half - 4f, cy + off, cx - half, cy + off, pStroke)
            canvas.drawLine(cx + half, cy + off, cx + half + 4f, cy + off, pStroke)
        }
        tmpRect.set(cx - half, cy - half, cx + half, cy + half)
        canvas.drawRoundRect(tmpRect, 3.2f, 3.2f, pStroke)
        tmpRect2.set(cx - 3.5f, cy - 3.5f, cx + 3.5f, cy + 3.5f)
        canvas.drawRoundRect(tmpRect2, 1.4f, 1.4f, pStroke)
        pStroke.clearShadowLayer()
    }

    private fun drawStorageOutlineIcon(canvas: Canvas, cx: Float, cy: Float, color: Int) {
        val w = 24f
        val h = 15f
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
        pStroke.strokeWidth = 2.2f
        pStroke.strokeJoin = Paint.Join.ROUND
        pStroke.color = color
        pStroke.setShadowLayer(6f, 0f, 0f, HudTelemetryMetrics.withAlpha(color, 175))
        canvas.drawPath(tmpPath, pStroke)
        canvas.drawLine(cx - w * 0.44f, cy + 1.5f, cx + w * 0.44f, cy + 1.5f, pStroke)

        pFill.reset()
        pFill.isAntiAlias = true
        pFill.color = color
        canvas.drawCircle(cx + w * 0.25f, cy + h * 0.26f, 1.6f, pFill)
        pStroke.clearShadowLayer()
    }

    private fun formatTemp(tempC: Int, useFahrenheit: Boolean): Int {
        return if (useFahrenheit) ((tempC * 9f / 5f) + 32f).roundToInt() else tempC
    }
}
