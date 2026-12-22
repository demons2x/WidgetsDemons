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
 * Renders the 9th widget style ([com.example.model.WidgetPresetStyle.CIRCUIT_ARCH_GLASS_5X2]):
 * Three distinct floating Liquid Glass chambers linked by glowing cyan circuit traces:
 * - Left chamfered-nose chamber: stacked vertical 2-row Clock Card (with micro-grid & horizontal colon dots,
 *   or 3D flip tiles in flip mode), Gregorian date, Lunar date, and Location capsule pill
 * - Center domed-arch Weather Card: concentric outer halo, 3D Weather Glass Orb with animated weather,
 *   large temperature, stacked ↑↓ pills, location • condition, and mandatory secondary weather metrics row
 * - Right 2x2 rounded-square glass tile grid: Battery, Temperature, RAM, and Storage circular neon rings
 *   with single-line title + tab-colored telemetry pills.
 */
object CircuitArchHudWidgetRenderer {

    private const val DEFAULT_LOGICAL_W = 1920f
    private const val BASE_H = 780f

    private data class CircuitLayout(
        val logicalW: Float,
        val leftBounds: RectF,
        val clockCardRect: RectF,
        val weatherBounds: RectF,
        val gridBounds: RectF,
        val hasWeather: Boolean,
        val hasRightGrid: Boolean,
        val chamferShoulderX: Float,
        val archRadius: Float,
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
    private val leftChamberPath = Path()
    private val weatherArchPath = Path()
    private val gridShellPath = Path()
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

    private fun computeLayout(logicalW: Float, state: HudTelemetryState): CircuitLayout {
        val spacing = state.customization.spacingScale.coerceIn(0.85f, 1.15f)
        val outerPad = (18f * spacing).coerceIn(14f, 24f)
        val leftX = outerPad
        val rightX = logicalW - outerPad
        val innerW = (rightX - leftX).coerceAtLeast(1200f)

        val topY = outerPad + 10f
        val botY = BASE_H - outerPad - 10f

        val cfg = state.customization
        val hasWeather = cfg.showWeatherSection
        val hasRightGrid = cfg.showBatteryTab || cfg.showTempTab || cfg.showRamTab || cfg.showStorageTab

        val gapBetweenModules = (24f * spacing).coerceIn(18f, 34f)
        val leftFrac = when {
            hasWeather && hasRightGrid -> 0.415f
            hasWeather && !hasRightGrid -> 0.60f
            !hasWeather && hasRightGrid -> 0.54f
            else -> 1.0f
        }
        val weatherFrac = if (hasWeather && hasRightGrid) 0.228f else if (hasWeather) 0.36f else 0f

        val leftW = (innerW * leftFrac).coerceAtLeast(520f)
        val leftBounds = RectF(leftX, topY, (leftX + leftW).coerceAtMost(rightX), botY)
        val chamferShoulderX = leftBounds.left + leftBounds.width() * 0.72f

        val clockCardW = if (hasWeather || hasRightGrid) {
            (leftBounds.width() * 0.415f).coerceIn(240f, 360f)
        } else {
            (leftBounds.width() * 0.32f).coerceIn(280f, 440f)
        }
        val clockCardRect = RectF(
            leftBounds.left + 26f,
            leftBounds.top + 26f,
            leftBounds.left + 26f + clockCardW,
            leftBounds.bottom - 26f
        )

        val weatherLeft = leftBounds.right + gapBetweenModules
        val weatherW = if (hasWeather) {
            if (hasRightGrid) {
                (innerW * weatherFrac).coerceIn(320f, 460f)
            } else {
                (rightX - weatherLeft).coerceAtLeast(360f)
            }
        } else {
            0f
        }
        val weatherBounds = if (hasWeather) {
            RectF(weatherLeft, topY + 26f, weatherLeft + weatherW, botY - 4f)
        } else {
            RectF()
        }

        val gridLeft = if (hasWeather) {
            weatherBounds.right + gapBetweenModules
        } else {
            leftBounds.right + gapBetweenModules
        }
        val gridBounds = if (hasRightGrid) {
            RectF(gridLeft, topY, rightX, botY)
        } else {
            RectF()
        }

        val archRadius = if (hasWeather) weatherBounds.width() * 0.5f else 0f
        val orbCx = if (hasWeather) weatherBounds.centerX() else 0f
        val orbCy = if (hasWeather) weatherBounds.top + archRadius else 0f
        val orbR = if (hasWeather) (archRadius * 0.78f).coerceIn(112f, 166f) else 0f
        val sceneScale = ((orbR * 0.78f) / 108f).coerceIn(0.84f, 1.18f)

        return CircuitLayout(
            logicalW = logicalW,
            leftBounds = leftBounds,
            clockCardRect = clockCardRect,
            weatherBounds = weatherBounds,
            gridBounds = gridBounds,
            hasWeather = hasWeather,
            hasRightGrid = hasRightGrid,
            chamferShoulderX = chamferShoulderX,
            archRadius = archRadius,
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
        return (layout.orbCx / 4f).roundToInt() * 4 +
            (if (layout.hasWeather) 1 else 0) +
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

        // 1. Glowing cyan circuit lines & nodes linking the 3 floating modules
        drawCircuitConnectors(canvas, layout, state)

        // 2. Left Chamfered Clock & Date Module
        drawLeftClockModule(canvas, layout, state, fonts, animTimeSec, clockFlipProgress)

        // 3. Center Domed Arch Weather Module + 3D Glass Orb
        if (layout.hasWeather) {
            drawCenterArchWeatherModule(canvas, layout, state, fonts, animTimeSec, includeWeatherLayer, includeWeatherEffects)
        }

        // 4. Right 2x2 Tile Grid Hardware Monitor Module
        if (layout.hasRightGrid) {
            drawRightGridModule(canvas, layout, state, fonts, animTimeSec)
        }

        canvas.restore()
        canvas.drawFilter = prevFilter
    }

    private fun drawCircuitConnectors(canvas: Canvas, layout: CircuitLayout, state: HudTelemetryState) {
        val glass = 0.85f
        val accent = state.customization.accentColorArgb
        val lineCol = HudTelemetryMetrics.withAlpha(accent, (155 * glass).roundToInt())
        val glowCol = HudTelemetryMetrics.withAlpha(accent, (125 * glass).roundToInt())

        val cc = layout.clockCardRect
        val lb = layout.leftBounds

        if (layout.hasWeather) {
            val wb = layout.weatherBounds
            val haloR = layout.archRadius + 22f

            // Outer concentric halo arc over the weather dome
            tmpRect.set(
                layout.orbCx - haloR,
                layout.orbCy - haloR,
                layout.orbCx + haloR,
                layout.orbCy + haloR
            )
            pStroke.reset()
            pStroke.isAntiAlias = true
            pStroke.style = Paint.Style.STROKE
            pStroke.strokeWidth = 1.8f
            pStroke.shader = MemoryManagementEngine.getOrCreateLinearGradient(
                tmpRect.left, tmpRect.top, tmpRect.right, tmpRect.top + haloR,
                intArrayOf(
                    Color.TRANSPARENT,
                    HudTelemetryMetrics.withAlpha(accent, (165 * glass).roundToInt()),
                    Color.argb((195 * glass).roundToInt(), 186, 244, 255),
                    HudTelemetryMetrics.withAlpha(accent, (140 * glass).roundToInt()),
                    Color.TRANSPARENT
                ),
                floatArrayOf(0f, 0.25f, 0.5f, 0.78f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawArc(tmpRect, 195f, 150f, false, pStroke)
            pStroke.shader = null

            // Upper trace: from Clock Card upper-right border -> steps up-right -> terminates with glowing node beside Weather dome
            val startY1 = cc.top + 82f
            val elbow1X = cc.right + 148f
            val highY1 = lb.top + 86f
            val endX1 = wb.left + 8f
            tmpPath.reset()
            tmpPath.moveTo(cc.right, startY1)
            tmpPath.lineTo(elbow1X, startY1)
            tmpPath.lineTo(elbow1X + 46f, highY1)
            tmpPath.lineTo(endX1, highY1)

            drawGlowingTracePath(canvas, tmpPath, lineCol, glowCol)
            drawCircuitNode(canvas, cc.right, startY1, 5.5f, accent, glass)
            drawCircuitNode(canvas, endX1, highY1, 7.5f, accent, glass)

            // Secondary lower branch into center nose
            val branchY = startY1 + 52f
            val branchEndX = lb.right - 14f
            tmpPath.reset()
            tmpPath.moveTo(elbow1X + 46f, highY1)
            tmpPath.lineTo(elbow1X + 102f, branchY)
            tmpPath.lineTo(branchEndX + 90f, branchY)
            drawGlowingTracePath(canvas, tmpPath, HudTelemetryMetrics.withAlpha(accent, (105 * glass).roundToInt()), glowCol)

            // Lower trace: Clock Card lower-right -> down-right -> bottom channel under weather card
            val startY2 = cc.bottom - 94f
            val lowY2 = lb.bottom - 38f
            val botNodeX = layout.orbCx
            val botBarY = wb.bottom + 14f
            tmpPath.reset()
            tmpPath.moveTo(cc.right, startY2)
            tmpPath.lineTo(elbow1X, startY2)
            tmpPath.lineTo(elbow1X + 54f, lowY2)
            tmpPath.lineTo(wb.left + 40f, lowY2)
            tmpPath.lineTo(wb.left + 72f, botBarY)
            tmpPath.lineTo(wb.right - 40f, botBarY)
            drawGlowingTracePath(canvas, tmpPath, HudTelemetryMetrics.withAlpha(accent, (130 * glass).roundToInt()), glowCol)
            drawCircuitNode(canvas, cc.right, startY2, 5.5f, accent, glass)
            drawCircuitNode(canvas, botNodeX, botBarY, 7.0f, accent, glass)

            if (layout.hasRightGrid) {
                val gb = layout.gridBounds
                // Trace from upper-right of weather dome -> diagonally up-right -> top of Right Grid
                val archNodeX = layout.orbCx + haloR * 0.707f
                val archNodeY = layout.orbCy - haloR * 0.707f
                val topTraceY = gb.top - 16f
                tmpPath.reset()
                tmpPath.moveTo(archNodeX, archNodeY)
                tmpPath.lineTo(gb.left + 12f, topTraceY)
                tmpPath.lineTo(gb.left + 210f, topTraceY)
                drawGlowingTracePath(canvas, tmpPath, lineCol, glowCol)
                drawCircuitNode(canvas, archNodeX, archNodeY, 6.5f, accent, glass)

                // Lower trace up into bottom-left of Right Grid
                tmpPath.reset()
                tmpPath.moveTo(wb.right - 40f, botBarY)
                tmpPath.lineTo(gb.left + 42f, botBarY)
                tmpPath.lineTo(gb.left + 74f, gb.bottom - 18f)
                drawGlowingTracePath(canvas, tmpPath, HudTelemetryMetrics.withAlpha(accent, (115 * glass).roundToInt()), glowCol)
            }
        }
    }

    private fun drawGlowingTracePath(canvas: Canvas, path: Path, lineCol: Int, glowCol: Int) {
        com.example.graphics.StaticGlassRenderer.drawSoftGlowPath(
            canvas = canvas,
            path = path,
            baseStrokeWidth = 3.6f,
            color = glowCol,
            paint = pGlow,
            blurRadiusPx = 7f
        )

        pStroke.reset()
        pStroke.isAntiAlias = true
        pStroke.style = Paint.Style.STROKE
        pStroke.strokeWidth = 1.8f
        pStroke.strokeJoin = Paint.Join.ROUND
        pStroke.color = lineCol
        canvas.drawPath(path, pStroke)
    }

    private fun drawCircuitNode(canvas: Canvas, cx: Float, cy: Float, r: Float, accent: Int, glass: Float) {
        com.example.graphics.StaticGlassRenderer.drawSoftGlowFillCircle(
            canvas = canvas,
            cx = cx,
            cy = cy,
            radius = r * 1.4f,
            color = HudTelemetryMetrics.withAlpha(accent, (165 * glass).roundToInt()),
            paint = pGlow,
            blurRadiusPx = 8f
        )

        pFill.reset()
        pFill.isAntiAlias = true
        pFill.style = Paint.Style.FILL
        pFill.color = Color.argb((235 * glass).roundToInt(), 215, 248, 255)
        canvas.drawCircle(cx, cy, r, pFill)
    }

    private fun buildLeftModulePath(layout: CircuitLayout, out: Path, outerCornerRadius: Float) {
        val b = layout.leftBounds
        val chamferR = 24f
        val maxSafeR = if (layout.hasWeather || layout.hasRightGrid) {
            minOf(b.height() * 0.48f, (layout.chamferShoulderX - b.left - chamferR - 12f).coerceAtLeast(12f))
        } else {
            minOf(b.width(), b.height()) * 0.48f
        }
        val r = outerCornerRadius.coerceIn(0f, maxSafeR)
        out.reset()
        if (layout.hasWeather || layout.hasRightGrid) {
            val shoulderX = layout.chamferShoulderX
            val noseTopY = b.top + b.height() * 0.255f
            val noseBotY = b.top + b.height() * 0.745f

            out.moveTo(b.left + r, b.top)
            out.lineTo(shoulderX - chamferR, b.top)
            out.quadTo(shoulderX + 6f, b.top, shoulderX + 26f, b.top + 16f)
            out.lineTo(b.right - 20f, noseTopY - 16f)
            out.quadTo(b.right, noseTopY, b.right, noseTopY + 26f)
            out.lineTo(b.right, noseBotY - 26f)
            out.quadTo(b.right, noseBotY, b.right - 20f, noseBotY + 16f)
            out.lineTo(shoulderX + 26f, b.bottom - 16f)
            out.quadTo(shoulderX + 6f, b.bottom, shoulderX - chamferR, b.bottom)
            out.lineTo(b.left + r, b.bottom)
            out.quadTo(b.left, b.bottom, b.left, b.bottom - r)
            out.lineTo(b.left, b.top + r)
            out.quadTo(b.left, b.top, b.left + r, b.top)
            out.close()
        } else {
            out.addRoundRect(b, r, r, Path.Direction.CW)
        }
    }

    private fun buildWeatherArchPath(layout: CircuitLayout, out: Path, outerCornerRadius: Float) {
        val w = layout.weatherBounds
        val archR = layout.archRadius
        val botR = outerCornerRadius.coerceIn(0f, minOf(w.width() * 0.48f, (w.height() - archR).coerceAtLeast(12f)))
        out.reset()
        out.moveTo(w.left, w.top + archR)
        tmpRect.set(w.left, w.top, w.left + archR * 2f, w.top + archR * 2f)
        out.arcTo(tmpRect, 180f, 180f, false)
        out.lineTo(w.right, w.bottom - botR)
        out.quadTo(w.right, w.bottom, w.right - botR, w.bottom)
        out.lineTo(w.left + botR, w.bottom)
        out.quadTo(w.left, w.bottom, w.left, w.bottom - botR)
        out.close()
    }

    private fun drawLeftClockModule(
        canvas: Canvas,
        layout: CircuitLayout,
        state: HudTelemetryState,
        fonts: HudFonts,
        animTimeSec: Float,
        clockFlipProgress: Float
    ) {
        val outerCorner = com.example.model.WidgetCornerRadius.toLogicalRadius(
            cornerRadiusDp = state.customization.widgetCornerRadiusDp,
            logicalHeight = BASE_H
        )
        buildLeftModulePath(layout, leftChamberPath, outerCorner)
        val b = layout.leftBounds
        val customBg = state.customization.backgroundTintArgb
        val isCustomBg = customBg != 0xFF0A1220.toInt()
        val topShell = if (isCustomBg) customBg else Color.rgb(255, 255, 255)
        val botShell = if (isCustomBg) HudTelemetryMetrics.lerpRgb(customBg, Color.BLACK, 0.28f) else Color.rgb(242, 246, 252)

        LiquidGlassEffects.drawLiquidGlassChamber(
            canvas = canvas,
            path = leftChamberPath,
            bounds = b,
            baseTopColor = topShell,
            baseBottomColor = botShell,
            accentColor = state.customization.accentColorArgb,
            opacity = state.panelOpacity,
            animTimeSec = animTimeSec,
            cornerBevelWidth = 1.8f,
            isOuterShell = true
        )
        canvas.save()
        canvas.clipPath(leftChamberPath)
        WeatherAnimationEngine.drawAtmosphereBackdrop(
            canvas = canvas,
            bounds = b,
            effect = state.weatherEffect,
            isDay = state.isDay,
            animTimeSec = animTimeSec,
            drawStaticPart = true,
            drawAnimatedPart = false
        )

        val glass = 0.85f
        drawSpecularStreak(canvas, b.left + b.width() * 0.40f, b.top, 160f, state.customization.accentColorArgb, glass)

        // Stacked vertical Clock Card inside the left half
        val cc = layout.clockCardRect
        val ccR = 28f
        val panelAlpha = (54 + state.panelOpacity * 74f).roundToInt().coerceIn(44, 128)
        pFill.reset()
        pFill.isAntiAlias = true
        pFill.style = Paint.Style.FILL
        pFill.shader = MemoryManagementEngine.getOrCreateLinearGradient(
            cc.left, cc.top, cc.right, cc.bottom,
            intArrayOf(
                Color.argb(panelAlpha, 96, 114, 138),
                Color.argb((panelAlpha * 0.85f).roundToInt(), 42, 54, 72)
            ),
            null,
            Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(cc, ccR, ccR, pFill)
        pFill.shader = null

        // Subtle micro-grid lines behind the clock card
        tmpPath.reset()
        tmpPath.addRoundRect(cc, ccR, ccR, Path.Direction.CW)
        canvas.save()
        canvas.clipPath(tmpPath)
        drawClockMicroGrid(canvas, cc, glass)
        canvas.restore()

        LiquidGlassEffects.drawGlassTileSurface(
            canvas = canvas,
            rect = cc,
            cornerRadius = ccR,
            animTimeSec = animTimeSec
        )

        val fontScale = state.customization.fontScale.coerceIn(0.85f, 1.15f)
        val hourPair = state.hourText.padStart(2, '0').take(2)
        val minPair = state.minuteText.padStart(2, '0').take(2)

        if (state.customization.clockStyle == ClockStyle.HTC_FLIP ||
            state.customization.clockStyle == ClockStyle.FLIP_ANIMATED
        ) {
            val padX = 22f
            val padY = 26f
            val tileW = (cc.width() - padX * 2f).coerceAtLeast(160f)
            val colonBand = 38f
            val tileH = ((cc.height() - padY * 2f - colonBand) * 0.5f).coerceAtLeast(150f)
            val tileX = cc.centerX() - tileW * 0.5f
            val oldH = state.prevHourText.ifBlank { hourPair }.padStart(2, '0').take(2)
            val oldM = state.prevMinuteText.ifBlank { minPair }.padStart(2, '0').take(2)
            val effProg = if (state.customization.clockStyle == ClockStyle.HTC_FLIP) 1f else clockFlipProgress

            drawFlipTile(canvas, tileX, cc.top + padY, tileW, tileH, oldH, hourPair, effProg, fonts, state, animTimeSec)
            LiquidGlassEffects.drawLiquidGlassColonDot(canvas, cc.centerX() - 26f, cc.centerY(), 8.5f)
            LiquidGlassEffects.drawLiquidGlassColonDot(canvas, cc.centerX() + 26f, cc.centerY(), 8.5f)
            drawFlipTile(canvas, tileX, cc.bottom - padY - tileH, tileW, tileH, oldM, minPair, effProg, fonts, state, animTimeSec)
        } else {
            // Stacked 2-row luminous digits ("10" over "• •" over "33")
            val digitSize = (cc.height() * 0.34f * fontScale).coerceIn(138f, 218f)
            pText.reset()
            pText.flags = CRISP_TEXT_FLAGS
            pText.textSize = digitSize
            pText.typeface = fonts.vietnam
            pText.textAlign = Paint.Align.CENTER
            pText.letterSpacing = -0.02f
            val maxW = cc.width() - 32f
            val mw = maxOf(pText.measureText(hourPair), pText.measureText(minPair))
            if (mw > maxW && mw > 0f) {
                pText.textSize *= (maxW / mw)
            }

            val topCy = cc.top + cc.height() * 0.255f
            val botCy = cc.top + cc.height() * 0.745f
            val fm = pText.fontMetrics
            val topBase = topCy - (fm.ascent + fm.descent) * 0.5f
            val botBase = botCy - (fm.ascent + fm.descent) * 0.5f

            pText.shader = MemoryManagementEngine.getOrCreateLinearGradient(
                cc.left, topBase - pText.textSize,
                cc.left, topBase,
                intArrayOf(Color.WHITE, Color.rgb(220, 246, 255), Color.rgb(164, 224, 255)),
                floatArrayOf(0f, 0.58f, 1f),
                Shader.TileMode.CLAMP
            )
            pText.setShadowLayer(12f, 0f, 3f, Color.argb(120, 48, 175, 255))
            canvas.drawText(hourPair, cc.centerX(), topBase, pText)

            pText.shader = MemoryManagementEngine.getOrCreateLinearGradient(
                cc.left, botBase - pText.textSize,
                cc.left, botBase,
                intArrayOf(Color.WHITE, Color.rgb(220, 246, 255), Color.rgb(164, 224, 255)),
                floatArrayOf(0f, 0.58f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawText(minPair, cc.centerX(), botBase, pText)
            pText.shader = null
            pText.clearShadowLayer()

            // Horizontal Liquid Glass colon dots between "10" and "33"
            LiquidGlassEffects.drawLiquidGlassColonDot(canvas, cc.centerX() - 28f, cc.centerY(), 8.5f)
            LiquidGlassEffects.drawLiquidGlassColonDot(canvas, cc.centerX() + 28f, cc.centerY(), 8.5f)
        }

        if (state.customization.showSeconds) {
            pText.reset()
            pText.flags = CRISP_TEXT_FLAGS
            pText.color = Color.parseColor("#CCF0FF")
            pText.textSize = 24f
            pText.typeface = fonts.orbitron
            pText.textAlign = Paint.Align.RIGHT
            canvas.drawText(":${state.second.toString().padStart(2, '0')}", cc.right - 18f, cc.bottom - 18f, pText)
        }

        // Right-half chamfered section: 2-line Gregorian Date, Lunar Date, Location Pill
        val infoLeft = cc.right + 30f
        val infoRight = (b.right - 28f).coerceAtLeast(infoLeft + 200f)
        val infoMaxW = (infoRight - infoLeft).coerceAtLeast(180f)

        val dateParts = splitGregorianDate(state.gregorianDateText)
        pText.reset()
        pText.flags = CRISP_TEXT_FLAGS
        pText.color = Color.WHITE
        pText.textSize = (42f * fontScale).coerceIn(30f, 48f)
        pText.typeface = fonts.vietnam
        pText.textAlign = Paint.Align.LEFT
        val widestLine = maxOf(pText.measureText(dateParts.first), dateParts.second?.let { pText.measureText(it) } ?: 0f)
        if (widestLine > infoMaxW && widestLine > 0f) {
            pText.textSize *= (infoMaxW / widestLine)
        }
        pText.setShadowLayer(4f, 0f, 1.5f, Color.argb(115, 0, 0, 0))
        val line1Y = b.top + b.height() * 0.365f
        canvas.drawText(dateParts.first, infoLeft, line1Y, pText)
        var nextY = line1Y + 52f
        val secondLine = dateParts.second
        if (secondLine != null) {
            canvas.drawText(secondLine, infoLeft, line1Y + 50f, pText)
            nextY = line1Y + 104f
        }

        if (state.customization.showLunarDate) {
            pText.reset()
            pText.flags = CRISP_TEXT_FLAGS
            pText.color = Color.parseColor("#D4E1F0")
            pText.textSize = (28f * fontScale).coerceIn(21f, 33f)
            pText.typeface = fonts.vietnam
            pText.textAlign = Paint.Align.LEFT
            val lw = pText.measureText(state.lunarDateText)
            if (lw > infoMaxW && lw > 0f) {
                pText.textSize *= (infoMaxW / lw)
            }
            pText.setShadowLayer(3f, 0f, 1f, Color.argb(105, 0, 0, 0))
            canvas.drawText(state.lunarDateText, infoLeft, nextY, pText)
            nextY += 36f
        }
        pText.clearShadowLayer()

        // Location Pill ("📍 Cần Thơ")
        val pillH = 46f
        val pillTop = (nextY + 8f).coerceAtMost(b.bottom - pillH - 42f)
        pText.reset()
        pText.flags = CRISP_TEXT_FLAGS
        pText.color = Color.parseColor("#EAF2FA")
        pText.textSize = (24.5f * fontScale).coerceIn(19f, 28f)
        pText.typeface = fonts.vietnam
        pText.textAlign = Paint.Align.LEFT
        val maxCityW = (infoMaxW - 64f).coerceAtLeast(100f)
        val rawCityW = pText.measureText(state.locationName)
        if (rawCityW > maxCityW && rawCityW > 0f) {
            pText.textSize *= (maxCityW / rawCityW)
        }
        val cityTextW = pText.measureText(state.locationName)
        val pillW = (cityTextW + 70f).coerceAtMost(infoMaxW)
        tmpRect.set(infoLeft, pillTop, infoLeft + pillW, pillTop + pillH)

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

        drawLocationPinIcon(canvas, tmpRect.left + 25f, tmpRect.centerY(), 10f, Color.parseColor("#E2E8F0"))

        val fmCity = pText.fontMetrics
        val cityBaseline = tmpRect.centerY() - (fmCity.ascent + fmCity.descent) * 0.5f
        canvas.drawText(state.locationName, tmpRect.left + 43f, cityBaseline, pText)
        canvas.restore()
    }

    private fun drawClockMicroGrid(canvas: Canvas, rect: RectF, glass: Float) {
        val step = 28f
        pStroke.reset()
        pStroke.isAntiAlias = true
        pStroke.style = Paint.Style.STROKE
        pStroke.strokeWidth = 1f
        pStroke.color = Color.argb((22 * glass).roundToInt(), 180, 224, 255)

        val gridPad = 24f
        val xStart = rect.left + gridPad
        val xEnd = rect.right - gridPad
        val yStart = rect.centerY() - step * 3.5f
        val yEnd = rect.centerY() + step * 3.5f

        var x = xStart
        while (x <= xEnd) {
            canvas.drawLine(x, yStart, x, yEnd, pStroke)
            x += step
        }
        var y = yStart
        while (y <= yEnd) {
            canvas.drawLine(xStart, y, xEnd, y, pStroke)
            y += step
        }
    }

    private fun drawCenterArchWeatherModule(
        canvas: Canvas,
        layout: CircuitLayout,
        state: HudTelemetryState,
        fonts: HudFonts,
        animTimeSec: Float,
        includeWeatherScene: Boolean,
        includeWeatherEffects: Boolean
    ) {
        val outerCorner = com.example.model.WidgetCornerRadius.toLogicalRadius(
            cornerRadiusDp = state.customization.widgetCornerRadiusDp,
            logicalHeight = BASE_H
        )
        buildWeatherArchPath(layout, weatherArchPath, outerCorner)
        val w = layout.weatherBounds
        val customBg = state.customization.backgroundTintArgb
        val isCustomBg = customBg != 0xFF0A1220.toInt()
        val topShell = if (isCustomBg) customBg else Color.rgb(255, 255, 255)
        val botShell = if (isCustomBg) HudTelemetryMetrics.lerpRgb(customBg, Color.BLACK, 0.28f) else Color.rgb(242, 246, 252)

        LiquidGlassEffects.drawLiquidGlassChamber(
            canvas = canvas,
            path = weatherArchPath,
            bounds = w,
            baseTopColor = topShell,
            baseBottomColor = botShell,
            accentColor = state.customization.accentColorArgb,
            opacity = state.panelOpacity,
            animTimeSec = animTimeSec,
            cornerBevelWidth = 1.8f,
            isOuterShell = true
        )
        canvas.save()
        canvas.clipPath(weatherArchPath)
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

        // 3D Glass Weather Orb inside the upper dome
        draw3DWeatherGlassOrb(canvas, layout, state, animTimeSec, includeWeatherScene, includeWeatherEffects)

        // Readout inside lower rectangular half of the arch card
        val readLeft = w.left + 26f
        val readRight = w.right - 26f
        val readAvailW = (readRight - readLeft).coerceAtLeast(220f)
        val fontScale = state.customization.fontScale.coerceIn(0.85f, 1.15f)

        val rowTop = layout.orbCy + layout.orbR + 22f
        val pillsW = min(132f, readAvailW * 0.36f)
        val pillsLeft = readRight - pillsW
        val tempAvailW = (pillsLeft - readLeft - 14f).coerceAtLeast(100f)

        val tempText = state.currentTempC?.let { "${formatTemp(it, state.useFahrenheit)}°" } ?: "--°"
        pText.reset()
        pText.flags = CRISP_TEXT_FLAGS
        pText.color = Color.WHITE
        pText.textSize = (126f * fontScale).coerceIn(88f, 142f)
        pText.typeface = fonts.chakra
        pText.textAlign = Paint.Align.LEFT
        val tW = pText.measureText(tempText)
        if (tW > tempAvailW && tW > 0f) {
            pText.textSize *= (tempAvailW / tW)
        }
        pText.setShadowLayer(8f, 0f, 3f, Color.argb(120, 0, 0, 0))
        val topRowCy = rowTop + 62f
        val fmTemp = pText.fontMetrics
        val tempBaseline = topRowCy - (fmTemp.ascent + fmTemp.descent) * 0.5f
        canvas.drawText(tempText, readLeft, tempBaseline, pText)

        // Stacked ↑/↓ pills
        val pillH = 42f
        val pillGap = 10f
        val stackTop = topRowCy - (pillH * 2f + pillGap) * 0.5f
        val hiText = state.highTempC?.let { "↑ ${formatTemp(it, state.useFahrenheit)}°" } ?: "↑ --"
        val loText = state.lowTempC?.let { "↓ ${formatTemp(it, state.useFahrenheit)}°" } ?: "↓ --"
        drawTintedHiLoPill(canvas, RectF(pillsLeft, stackTop, readRight, stackTop + pillH), hiText, Color.parseColor("#FF7A70"), Color.parseColor("#FCA5A5"), fonts)
        drawTintedHiLoPill(canvas, RectF(pillsLeft, stackTop + pillH + pillGap, readRight, stackTop + pillH * 2f + pillGap), loText, Color.parseColor("#34D399"), Color.parseColor("#6EE7B7"), fonts)

        // Location • Condition line
        val condLine = "${state.locationName} • ${state.weatherConditionLabel}"
        pText.reset()
        pText.flags = CRISP_TEXT_FLAGS
        pText.color = Color.parseColor("#E6EFF8")
        pText.textSize = (24.5f * fontScale).coerceIn(18f, 28f)
        pText.typeface = fonts.vietnam
        pText.textAlign = Paint.Align.CENTER
        val cw = pText.measureText(condLine)
        if (cw > readAvailW && cw > 0f) {
            pText.textSize *= (readAvailW / cw)
        }
        pText.setShadowLayer(3f, 0f, 1f, Color.argb(115, 0, 0, 0))
        val condY = w.bottom - 62f
        canvas.drawText(condLine, w.centerX(), condY, pText)
        pText.clearShadowLayer()

        // Mandatory Secondary Weather Metrics Row (Wind • Humidity • UV)
        LiquidGlassEffects.drawWeatherSecondaryMetricsRow(
            canvas = canvas,
            centerX = w.centerX(),
            centerY = w.bottom - 28f,
            maxWidth = readAvailW,
            baseTextSize = (20.5f * fontScale).coerceIn(15.5f, 23f),
            state = state,
            typeface = fonts.vietnam
        )
    }

    private fun draw3DWeatherGlassOrb(
        canvas: Canvas,
        layout: CircuitLayout,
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

    private fun drawRightGridModule(
        canvas: Canvas,
        layout: CircuitLayout,
        state: HudTelemetryState,
        fonts: HudFonts,
        animTimeSec: Float
    ) {
        val g = layout.gridBounds
        val gridCorner = com.example.model.WidgetCornerRadius.toLogicalRadius(
            cornerRadiusDp = state.customization.widgetCornerRadiusDp,
            logicalHeight = BASE_H,
            maxRadius = minOf(g.width(), g.height()) * 0.48f
        )
        gridShellPath.reset()
        gridShellPath.addRoundRect(g, gridCorner, gridCorner, Path.Direction.CW)

        val customBg = state.customization.backgroundTintArgb
        val isCustomBg = customBg != 0xFF0A1220.toInt()
        val topShell = if (isCustomBg) customBg else Color.rgb(255, 255, 255)
        val botShell = if (isCustomBg) HudTelemetryMetrics.lerpRgb(customBg, Color.BLACK, 0.28f) else Color.rgb(242, 246, 252)

        LiquidGlassEffects.drawLiquidGlassChamber(
            canvas = canvas,
            path = gridShellPath,
            bounds = g,
            baseTopColor = topShell,
            baseBottomColor = botShell,
            accentColor = state.customization.accentColorArgb,
            opacity = state.panelOpacity,
            animTimeSec = animTimeSec,
            cornerBevelWidth = 1.8f,
            isOuterShell = true
        )

        val enabledTabs = buildList {
            if (state.customization.showBatteryTab) add(0)
            if (state.customization.showTempTab) add(1)
            if (state.customization.showRamTab) add(2)
            if (state.customization.showStorageTab) add(3)
        }
        if (enabledTabs.isEmpty()) return

        canvas.save()
        canvas.clipPath(gridShellPath)
        val pad = 22f
        val cellGap = 14f
        val cols = if (enabledTabs.size == 1) 1 else 2
        val rows = if (enabledTabs.size <= 2) 1 else 2
        val innerW = (g.width() - pad * 2f).coerceAtLeast(240f)
        val innerH = (g.height() - pad * 2f).coerceAtLeast(240f)
        val cellW = (innerW - cellGap * (cols - 1)) / cols.toFloat()
        val cellH = (innerH - cellGap * (rows - 1)) / rows.toFloat()

        enabledTabs.forEachIndexed { idx, tabKind ->
            val col = idx % cols
            val row = idx / cols
            val left = g.left + pad + col * (cellW + cellGap)
            val top = g.top + pad + row * (cellH + cellGap)
            val tileRect = RectF(left, top, left + cellW, top + cellH)
            when (tabKind) {
                0 -> {
                    val accent = HudTelemetryMetrics.resolveBatteryColorArgb(state.batteryPercent)
                    val hi = HudTelemetryMetrics.resolveBatteryHighlightArgb(state.batteryPercent)
                    drawGridRingTile(
                        canvas = canvas,
                        tileRect = tileRect,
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
                    drawGridRingTile(
                        canvas = canvas,
                        tileRect = tileRect,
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
                    ) { icx, icy -> drawThermometerOutlineIcon(canvas, icx, icy, accent) }
                }
                2 -> {
                    val purple = Color.parseColor("#B967FF")
                    val purpleHi = Color.parseColor("#E9B8FF")
                    val ramSpec = HudTelemetryMetrics.formatCapacityRatio(state.ramUsedGb, state.ramTotalGb)
                    drawGridRingTile(
                        canvas = canvas,
                        tileRect = tileRect,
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
                    ) { icx, icy -> drawCpuOutlineIcon(canvas, icx, icy, purple) }
                }
                3 -> {
                    val cyan = Color.parseColor("#24CEFF")
                    val cyanHi = Color.parseColor("#9EF0FF")
                    val storageSpec = HudTelemetryMetrics.formatCapacityRatio(state.storageUsedGb, state.storageTotalGb)
                    drawGridRingTile(
                        canvas = canvas,
                        tileRect = tileRect,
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
                    ) { icx, icy -> drawStorageOutlineIcon(canvas, icx, icy, cyan) }
                }
            }
        }
        canvas.restore()
    }

    private inline fun drawGridRingTile(
        canvas: Canvas,
        tileRect: RectF,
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
        val fontScale = state.customization.fontScale.coerceIn(0.85f, 1.15f)
        val tileR = 26f
        val tileAlpha = (56 + state.panelOpacity * 74f).roundToInt().coerceIn(46, 130)

        pFill.reset()
        pFill.isAntiAlias = true
        pFill.style = Paint.Style.FILL
        pFill.shader = MemoryManagementEngine.getOrCreateLinearGradient(
            tileRect.left, tileRect.top, tileRect.right, tileRect.bottom,
            intArrayOf(
                Color.argb(tileAlpha, 54, 68, 88),
                Color.argb((tileAlpha * 0.88f).roundToInt(), 28, 38, 54)
            ),
            null,
            Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(tileRect, tileR, tileR, pFill)
        pFill.shader = null

        LiquidGlassEffects.drawGlassTileSurface(
            canvas = canvas,
            rect = tileRect,
            cornerRadius = tileR,
            animTimeSec = animTimeSec
        )

        val cx = tileRect.centerX()
        val ringR = min(tileRect.width() * 0.30f, tileRect.height() * 0.31f).coerceIn(60f, 102f)
        val ringCy = tileRect.top + tileRect.height() * 0.405f
        val labelY = ringCy + ringR + 40f
        val strokeW = (ringR * 0.145f).coerceIn(9.5f, 14f)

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

        pStroke.reset()
        pStroke.isAntiAlias = true
        pStroke.style = Paint.Style.STROKE
        pStroke.strokeWidth = strokeW
        pStroke.color = HudTelemetryMetrics.withAlpha(accent, 44)
        canvas.drawCircle(cx, ringCy, ringR, pStroke)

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

        drawIcon(cx, ringCy - ringR * 0.28f)

        pText.reset()
        pText.flags = CRISP_TEXT_FLAGS
        pText.color = Color.WHITE
        pText.textSize = (ringR * 0.39f * fontScale).coerceIn(24f, 38f)
        pText.typeface = fonts.chakra
        pText.textAlign = Paint.Align.CENTER
        val maxValW = ringR * 1.46f
        val vw = pText.measureText(valueText)
        if (vw > maxValW && vw > 0f) {
            pText.textSize *= (maxValW / vw)
        }
        pText.setShadowLayer(6f, 0f, 1.5f, Color.argb(175, 0, 0, 0))
        val fmVal = pText.fontMetrics
        val valBaseline = ringCy + ringR * 0.30f - (fmVal.ascent + fmVal.descent) * 0.5f
        canvas.drawText(valueText, cx, valBaseline, pText)

        // Single-line centered Title + Tab-Colored Spec Pill inside tile
        val maxRowW = (tileRect.width() - 20f).coerceAtLeast(120f)
        val specVal = specText?.takeIf { it.isNotBlank() }

        pText.reset()
        pText.flags = CRISP_TEXT_FLAGS
        pText.textSize = (21.5f * fontScale).coerceIn(16f, 24.5f)
        pText.typeface = fonts.chakra
        pText.textAlign = Paint.Align.LEFT
        pText.letterSpacing = 0.03f

        val pillPadX = 18f
        val gap = if (specVal != null) 8f else 0f
        val rawTitleW = pText.measureText(titleText)
        val rawSpecW = if (specVal != null) pText.measureText(specVal) + pillPadX else 0f
        val rawTotalW = rawTitleW + gap + rawSpecW
        if (rawTotalW > maxRowW && rawTotalW > 0f) {
            val shrink = ((maxRowW - gap - (if (specVal != null) pillPadX else 0f)) /
                (rawTitleW + if (specVal != null) pText.measureText(specVal) else 0f)).coerceIn(0.60f, 1f)
            pText.textSize *= shrink
        }

        val titleW = pText.measureText(titleText)
        val specTextW = if (specVal != null) pText.measureText(specVal) else 0f
        val pillW = if (specVal != null) (specTextW + pillPadX).coerceAtMost(maxRowW - titleW - gap) else 0f
        val totalLineW = titleW + gap + pillW
        val lineStartX = cx - totalLineW * 0.5f
        val fmRow = pText.fontMetrics
        val rowBaseline = labelY - (fmRow.ascent + fmRow.descent) * 0.5f

        pText.color = Color.parseColor("#E4E8EE")
        pText.setShadowLayer(3f, 0f, 1f, Color.argb(135, 0, 0, 0))
        canvas.drawText(titleText, lineStartX, rowBaseline, pText)

        if (specVal != null && pillW > 18f) {
            val pillLeft = lineStartX + titleW + gap
            val pillH = (pText.textSize * 1.46f).coerceIn(24f, 34f)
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

    private fun splitGregorianDate(dateText: String): Pair<String, String?> {
        val commaIdx = dateText.indexOf(',')
        if (commaIdx in 1 until dateText.length - 2) {
            val first = dateText.substring(0, commaIdx + 1).trim()
            val second = dateText.substring(commaIdx + 1).trim()
            if (second.isNotEmpty()) return first to second
        }
        return dateText to null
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
        val radius = 24f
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
