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

/**
 * Renders the 12th widget style ([com.example.model.WidgetPresetStyle.PANEL_PILL_GLASS_5X2]):
 * Unified outer Liquid Glass shell featuring:
 * - Left Zone: Large bold clock (or 3D flip tiles), Gregorian & Lunar + Location line,
 *   horizontal glass divider, and bottom rounded "Cập nhật lúc HH:mm" status & sync capsule pill
 * - Top Right: Glass Weather sub-card with animated 3D weather scene, big temperature,
 *   stacked solid coral/mint ↑/↓ pills, location • condition, and secondary weather metrics row
 * - Bottom Right: 2x2 glass modules with horizontal glowing capsule progress bars (left outline icon,
 *   right metric value) and centered single-line Title + Tab-Colored Spec Pill underneath.
 */
object PanelPillHudWidgetRenderer {

    private const val DEFAULT_LOGICAL_W = 1920f
    private const val BASE_H = 780f

    private data class PanelPillLayout(
        val logicalW: Float,
        val shellBounds: RectF,
        val leftZone: RectF,
        val weatherCard: RectF,
        val tileRects: List<Pair<Int, RectF>>,
        val sceneCx: Float,
        val sceneCy: Float,
        val sceneScale: Float,
        val hasWeather: Boolean,
        val hasRightGrid: Boolean
    )

    internal data class NativeTileBounds(
        val tabKind: Int,
        val leftNorm: Float,
        val topNorm: Float,
        val rightNorm: Float,
        val bottomNorm: Float,
        val barHeightFraction: Float,
        val barPadXFraction: Float,
        val valTextSizeLogical: Float,
        val rowTextSizeLogical: Float,
        val scaleToLogical: Float
    )

    internal data class NativeTelemetryLayout(
        val tiles: Map<Int, NativeTileBounds>,
        val logicalToContainerScale: Float
    )

    internal fun computeNativeTelemetryLayout(
        state: HudTelemetryState,
        containerWidth: Float,
        containerHeight: Float
    ): NativeTelemetryLayout {
        val safeW = containerWidth.coerceAtLeast(1f)
        val safeH = containerHeight.coerceAtLeast(1f)
        val bmpAspect = (safeW / safeH).coerceIn(1.55f, 2.95f)
        val bmpW = 1000f * bmpAspect
        val bmpH = 1000f
        val fitScale = min(safeW / bmpW, safeH / bmpH)
        val fitOffX = (safeW - bmpW * fitScale) * 0.5f
        val fitOffY = (safeH - bmpH * fitScale) * 0.5f

        val logicalW = computeLogicalWidth(bmpW, bmpH)
        val layout = computeLayout(logicalW, state)
        val innerScale = min(bmpW / logicalW, bmpH / BASE_H)
        val innerOffX = (bmpW - logicalW * innerScale) * 0.5f
        val innerOffY = (bmpH - BASE_H * innerScale) * 0.5f

        val totalScale = innerScale * fitScale
        val totalOffX = fitOffX + innerOffX * fitScale
        val totalOffY = fitOffY + innerOffY * fitScale

        val fontScale = state.customization.fontScale.coerceIn(0.85f, 1.15f)
        val map = LinkedHashMap<Int, NativeTileBounds>(4)
        for ((tabKind, tile) in layout.tileRects) {
            val l = ((totalOffX + tile.left * totalScale) / safeW).coerceIn(0f, 1f)
            val t = ((totalOffY + tile.top * totalScale) / safeH).coerceIn(0f, 1f)
            val r = ((totalOffX + tile.right * totalScale) / safeW).coerceIn(0f, 1f)
            val b = ((totalOffY + tile.bottom * totalScale) / safeH).coerceIn(0f, 1f)
            val barH = (tile.height() * 0.36f).coerceIn(42f, 58f)
            val tileW = tile.width().coerceAtLeast(1f)
            val tileH = tile.height().coerceAtLeast(1f)
            map[tabKind] = NativeTileBounds(
                tabKind = tabKind,
                leftNorm = l,
                topNorm = t,
                rightNorm = r,
                bottomNorm = b,
                barHeightFraction = (barH / tileH).coerceIn(0.24f, 0.50f),
                barPadXFraction = (24f / tileW).coerceIn(0.04f, 0.14f),
                valTextSizeLogical = (barH * 0.56f * fontScale).coerceIn(22f, 34f),
                rowTextSizeLogical = (23f * fontScale).coerceIn(17f, 26f),
                scaleToLogical = totalScale
            )
        }
        return NativeTelemetryLayout(
            tiles = map,
            logicalToContainerScale = totalScale
        )
    }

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
    private val barRect = RectF()
    private val iconRect = RectF()
    private val iconRect2 = RectF()
    private val tmpPath = Path()
    private val shellPath = Path()
    private val weatherPath = Path()
    private val tilePath = Path()
    private val barPath = Path()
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

    private fun computeLayout(logicalW: Float, state: HudTelemetryState): PanelPillLayout {
        val spacing = state.customization.spacingScale.coerceIn(0.85f, 1.15f)
        val margin = (14f * spacing).coerceIn(10f, 22f)
        val shellBounds = RectF(margin, margin, logicalW - margin, BASE_H - margin)

        val innerPadX = (34f * spacing).coerceIn(22f, 44f)
        val innerPadY = (28f * spacing).coerceIn(18f, 38f)
        val colGap = (32f * spacing).coerceIn(20f, 42f)
        val rowGap = (20f * spacing).coerceIn(12f, 28f)
        val tileGap = (16f * spacing).coerceIn(10f, 22f)

        val innerLeft = shellBounds.left + innerPadX
        val innerTop = shellBounds.top + innerPadY
        val innerRight = shellBounds.right - innerPadX
        val innerBot = shellBounds.bottom - innerPadY
        val innerW = (innerRight - innerLeft).coerceAtLeast(880f)
        val innerH = (innerBot - innerTop).coerceAtLeast(460f)

        val cfg = state.customization
        val enabledTabs = buildList {
            if (cfg.showBatteryTab) add(0)
            if (cfg.showTempTab) add(1)
            if (cfg.showRamTab) add(2)
            if (cfg.showStorageTab) add(3)
        }
        val hasWeather = cfg.showWeatherSection
        val hasRightGrid = enabledTabs.isNotEmpty()
        val hasRightCol = hasWeather || hasRightGrid

        val leftZone: RectF
        val rightLeft: Float
        if (hasRightCol) {
            val leftW = (innerW * 0.435f).coerceIn(450f, 840f)
            leftZone = RectF(innerLeft, innerTop, innerLeft + leftW, innerBot)
            rightLeft = leftZone.right + colGap
        } else {
            leftZone = RectF(innerLeft, innerTop, innerRight, innerBot)
            rightLeft = innerRight
        }

        val weatherCard: RectF
        val gridArea: RectF
        when {
            hasWeather && hasRightGrid -> {
                val weatherH = (innerH * 0.475f).coerceIn(210f, 360f)
                weatherCard = RectF(rightLeft, innerTop, innerRight, innerTop + weatherH)
                gridArea = RectF(rightLeft, weatherCard.bottom + rowGap, innerRight, innerBot)
            }
            hasWeather && !hasRightGrid -> {
                weatherCard = RectF(rightLeft, innerTop, innerRight, innerBot)
                gridArea = RectF()
            }
            !hasWeather && hasRightGrid -> {
                weatherCard = RectF()
                gridArea = RectF(rightLeft, innerTop, innerRight, innerBot)
            }
            else -> {
                weatherCard = RectF()
                gridArea = RectF()
            }
        }

        val tileRects = ArrayList<Pair<Int, RectF>>(4)
        if (hasRightGrid) {
            val gw = gridArea.width()
            val gh = gridArea.height()
            val halfW = (gw - tileGap) * 0.5f
            val halfH = (gh - tileGap) * 0.5f

            when (enabledTabs.size) {
                1 -> tileRects += enabledTabs[0] to RectF(gridArea)
                2 -> {
                    if (gh > gw * 0.62f) {
                        tileRects += enabledTabs[0] to RectF(gridArea.left, gridArea.top, gridArea.right, gridArea.top + halfH)
                        tileRects += enabledTabs[1] to RectF(gridArea.left, gridArea.top + halfH + tileGap, gridArea.right, gridArea.bottom)
                    } else {
                        tileRects += enabledTabs[0] to RectF(gridArea.left, gridArea.top, gridArea.left + halfW, gridArea.bottom)
                        tileRects += enabledTabs[1] to RectF(gridArea.left + halfW + tileGap, gridArea.top, gridArea.right, gridArea.bottom)
                    }
                }
                3 -> {
                    tileRects += enabledTabs[0] to RectF(gridArea.left, gridArea.top, gridArea.left + halfW, gridArea.top + halfH)
                    tileRects += enabledTabs[1] to RectF(gridArea.left + halfW + tileGap, gridArea.top, gridArea.right, gridArea.top + halfH)
                    tileRects += enabledTabs[2] to RectF(gridArea.left, gridArea.top + halfH + tileGap, gridArea.right, gridArea.bottom)
                }
                else -> {
                    tileRects += enabledTabs[0] to RectF(gridArea.left, gridArea.top, gridArea.left + halfW, gridArea.top + halfH)
                    tileRects += enabledTabs[1] to RectF(gridArea.left + halfW + tileGap, gridArea.top, gridArea.right, gridArea.top + halfH)
                    tileRects += enabledTabs[2] to RectF(gridArea.left, gridArea.top + halfH + tileGap, gridArea.left + halfW, gridArea.bottom)
                    tileRects += enabledTabs[3] to RectF(gridArea.left + halfW + tileGap, gridArea.top + halfH + tileGap, gridArea.right, gridArea.bottom)
                }
            }
        }

        val sceneCx = if (hasWeather) weatherCard.left + weatherCard.width() * 0.215f else 0f
        val sceneCy = if (hasWeather) weatherCard.centerY() - 6f else 0f
        val sceneScale = if (hasWeather) {
            min(weatherCard.width() * 0.34f, weatherCard.height() * 0.86f)
                .let { (it / 235f).coerceIn(0.92f, 1.48f) }
        } else {
            1f
        }

        return PanelPillLayout(
            logicalW = logicalW,
            shellBounds = shellBounds,
            leftZone = leftZone,
            weatherCard = weatherCard,
            tileRects = tileRects,
            sceneCx = sceneCx,
            sceneCy = sceneCy,
            sceneScale = sceneScale,
            hasWeather = hasWeather,
            hasRightGrid = hasRightGrid
        )
    }

    fun renderBitmap(
        context: Context,
        state: HudTelemetryState,
        widthPx: Int = 716,
        heightPx: Int = 292,
        animTimeSec: Float = 0f,
        includeWeatherInBase: Boolean = true,
        clockFlipProgress: Float = 1f,
        drawTelemetryContent: Boolean = true
    ): Bitmap {
        val safeW = widthPx.coerceIn(320, 2240)
        val safeH = heightPx.coerceIn(180, 1080)
        val bitmap = Bitmap.createBitmap(safeW, safeH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val fonts = HudFonts.load(context)
        HtcWeatherAssets.ensureLoaded(context)
        HtcWeatherAssets.preloadForEffect(
            context = context,
            effect = state.weatherEffect,
            isDay = state.isDay,
            wmoCode = state.weatherCode
        )
        drawHud(
            canvas = canvas,
            width = safeW.toFloat(),
            height = safeH.toFloat(),
            state = state,
            fonts = fonts,
            animTimeSec = 0f,
            includeWeatherLayer = includeWeatherInBase,
            clockFlipProgress = clockFlipProgress,
            includeWeatherEffects = false,
            drawTelemetryContent = drawTelemetryContent
        )
        return bitmap
    }

    /**
     * Renders ONLY the weather card interior (static 3D scene, big temperature, high/low pills,
     * location • condition, and secondary metrics row) onto a transparent canvas with NO outer
     * shell and NO card border. The native [R.id.hud_weather_hotspot] container supplies the
     * Liquid Glass card background so positioning stays aligned at any launcher size.
     */
    @Synchronized
    fun renderWeatherCardContentBitmap(
        context: Context,
        state: HudTelemetryState,
        widthPx: Int = 560,
        heightPx: Int = 270
    ): Bitmap {
        val safeW = widthPx.coerceIn(220, 1280)
        val safeH = heightPx.coerceIn(120, 900)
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

        // Map card pixels onto the same logical coordinate proportions as drawWeatherCard()
        val aspect = (safeW.toFloat() / safeH.toFloat()).coerceIn(0.85f, 3.2f)
        val cardH = 320f
        val cardW = (cardH * aspect).coerceIn(360f, 1020f)
        val scale = min(safeW / cardW, safeH / cardH)
        val offX = (safeW - cardW * scale) * 0.5f
        val offY = (safeH - cardH * scale) * 0.5f

        val cardRect = RectF(0f, 0f, cardW, cardH)
        val sceneCx = cardRect.left + cardRect.width() * 0.215f
        val sceneCy = cardRect.centerY() - 6f
        val sceneScale = min(cardRect.width() * 0.34f, cardRect.height() * 0.86f)
            .let { (it / 235f).coerceIn(0.88f, 1.48f) }

        canvas.save()
        canvas.translate(offX, offY)
        canvas.scale(scale, scale)
        drawWeatherCardContent(
            canvas = canvas,
            w = cardRect,
            state = state,
            fonts = fonts,
            sceneCx = sceneCx,
            sceneCy = sceneCy,
            sceneScale = sceneScale,
            includeWeatherScene = true
        )
        canvas.restore()
        canvas.drawFilter = prevFilter
        return bitmap
    }

    /**
     * Renders ONLY the 3D flip clock tiles and colon dots onto a transparent canvas for
     * HTC_FLIP / FLIP_ANIMATED clock styles inside the proportional clock slot.
     */
    @Synchronized
    fun renderFlipClockBitmap(
        context: Context,
        state: HudTelemetryState,
        widthPx: Int = 440,
        heightPx: Int = 200,
        clockFlipProgress: Float = 1f
    ): Bitmap {
        val safeW = widthPx.coerceIn(180, 960)
        val safeH = heightPx.coerceIn(90, 480)
        val bitmap = Bitmap.createBitmap(safeW, safeH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val prevFilter = canvas.drawFilter
        canvas.drawFilter = crispDrawFilter

        val fonts = HudFonts.load(context)
        val hourPair = state.hourText.padStart(2, '0').take(2)
        val minPair = state.minuteText.padStart(2, '0').take(2)
        val oldH = state.prevHourText.ifBlank { hourPair }.padStart(2, '0').take(2)
        val oldM = state.prevMinuteText.ifBlank { minPair }.padStart(2, '0').take(2)
        val effProg = if (state.customization.clockStyle == ClockStyle.HTC_FLIP) 1f else clockFlipProgress

        val logicalH = 220f
        val logicalW = (logicalH * (safeW.toFloat() / safeH.toFloat())).coerceIn(360f, 640f)
        val scale = min(safeW / logicalW, safeH / logicalH)
        val offX = (safeW - logicalW * scale) * 0.5f
        val offY = (safeH - logicalH * scale) * 0.5f

        val padX = 12f
        val padY = 10f
        val colonGap = 28f
        val tileW = ((logicalW - padX * 2f - colonGap) * 0.5f).coerceAtLeast(100f)
        val tileH = (logicalH - padY * 2f).coerceAtLeast(100f)

        canvas.save()
        canvas.translate(offX, offY)
        canvas.scale(scale, scale)
        drawFlipTile(canvas, padX, padY, tileW, tileH, oldH, hourPair, effProg, fonts, state, 0f)
        LiquidGlassEffects.drawLiquidGlassColonDot(canvas, padX + tileW + colonGap * 0.5f, padY + tileH * 0.36f, 8.5f)
        LiquidGlassEffects.drawLiquidGlassColonDot(canvas, padX + tileW + colonGap * 0.5f, padY + tileH * 0.64f, 8.5f)
        drawFlipTile(canvas, padX + tileW + colonGap, padY, tileW, tileH, oldM, minPair, effProg, fonts, state, 0f)
        canvas.restore()
        canvas.drawFilter = prevFilter
        return bitmap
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
        includeWeatherEffects: Boolean = false,
        drawTelemetryContent: Boolean = true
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

        // 1. Unified Outer Liquid Glass Shell
        val shellCorner = com.example.model.WidgetCornerRadius.toLogicalRadius(
            cornerRadiusDp = state.customization.widgetCornerRadiusDp,
            logicalHeight = BASE_H,
            maxRadius = minOf(layout.shellBounds.width(), layout.shellBounds.height()) * 0.48f
        )
        shellPath.reset()
        shellPath.addRoundRect(layout.shellBounds, shellCorner, shellCorner, Path.Direction.CW)

        val customBg = state.customization.backgroundTintArgb
        val isCustomBg = customBg != 0xFF0A1220.toInt()
        val topShell = if (isCustomBg) customBg else Color.rgb(255, 255, 255)
        val botShell = if (isCustomBg) HudTelemetryMetrics.lerpRgb(customBg, Color.BLACK, 0.28f) else Color.rgb(242, 246, 252)

        LiquidGlassEffects.drawLiquidGlassChamber(
            canvas = canvas,
            path = shellPath,
            bounds = layout.shellBounds,
            baseTopColor = topShell,
            baseBottomColor = botShell,
            accentColor = state.customization.accentColorArgb,
            opacity = state.panelOpacity,
            animTimeSec = animTimeSec,
            cornerBevelWidth = 2.0f,
            isOuterShell = true
        )

        canvas.save()
        canvas.clipPath(shellPath)

        // 2. Left Clock, Date/Location, Divider & Refresh Status Capsule
        drawLeftZone(canvas, layout, state, fonts, animTimeSec, clockFlipProgress)

        // 3. Top Right Weather Sub-Card
        if (layout.hasWeather) {
            drawWeatherCard(canvas, layout, state, fonts, animTimeSec, includeWeatherLayer, includeWeatherEffects)
        }

        // 4. Bottom Right 2x2 Pill-Bar Hardware Cards
        if (layout.hasRightGrid) {
            drawBottomRightPillGrid(canvas, layout, state, fonts, animTimeSec, drawTelemetryContent)
        }

        canvas.restore()
        canvas.restore()
        canvas.drawFilter = prevFilter
    }

    private fun drawLeftZone(
        canvas: Canvas,
        layout: PanelPillLayout,
        state: HudTelemetryState,
        fonts: HudFonts,
        animTimeSec: Float,
        clockFlipProgress: Float
    ) {
        val z = layout.leftZone
        val glass = 0.85f
        val fontScale = state.customization.fontScale.coerceIn(0.85f, 1.15f)
        val padLeft = (22f * state.customization.spacingScale).coerceIn(14f, 34f)
        val textLeft = z.left + padLeft
        val maxW = (z.right - textLeft - 14f).coerceAtLeast(300f)

        val hourPair = state.hourText.padStart(2, '0').take(2)
        val minPair = state.minuteText.padStart(2, '0').take(2)

        if (state.customization.clockStyle == ClockStyle.HTC_FLIP ||
            state.customization.clockStyle == ClockStyle.FLIP_ANIMATED
        ) {
            val tileW = (maxW * 0.43f).coerceIn(135f, 245f)
            val tileH = (z.height() * 0.34f).coerceIn(160f, 232f)
            val colonGap = 28f
            val clockTop = z.top + 14f
            val oldH = state.prevHourText.ifBlank { hourPair }.padStart(2, '0').take(2)
            val oldM = state.prevMinuteText.ifBlank { minPair }.padStart(2, '0').take(2)
            val effProg = if (state.customization.clockStyle == ClockStyle.HTC_FLIP) 1f else clockFlipProgress

            drawFlipTile(canvas, textLeft, clockTop, tileW, tileH, oldH, hourPair, effProg, fonts, state, animTimeSec)
            LiquidGlassEffects.drawLiquidGlassColonDot(canvas, textLeft + tileW + colonGap * 0.5f, clockTop + tileH * 0.36f, 8.5f)
            LiquidGlassEffects.drawLiquidGlassColonDot(canvas, textLeft + tileW + colonGap * 0.5f, clockTop + tileH * 0.64f, 8.5f)
            drawFlipTile(canvas, textLeft + tileW + colonGap, clockTop, tileW, tileH, oldM, minPair, effProg, fonts, state, animTimeSec)
        } else {
            val timeStr = if (state.customization.showSeconds) {
                "$hourPair:$minPair:${state.second.toString().padStart(2, '0')}"
            } else {
                "$hourPair:$minPair"
            }
            pText.reset()
            pText.flags = CRISP_TEXT_FLAGS
            pText.color = Color.WHITE
            pText.textSize = (242f * fontScale).coerceIn(160f, 275f)
            pText.typeface = fonts.vietnam
            pText.textAlign = Paint.Align.LEFT
            pText.letterSpacing = -0.02f
            val tw = pText.measureText(timeStr)
            if (tw > maxW && tw > 0f) {
                pText.textSize *= (maxW / tw)
            }
            val clockCy = z.top + z.height() * 0.24f
            val fm = pText.fontMetrics
            val baseline = clockCy - (fm.ascent + fm.descent) * 0.5f
            pText.setShadowLayer(12f, 0f, 3f, Color.argb(125, 0, 0, 0))
            canvas.drawText(timeStr, textLeft, baseline, pText)
            pText.clearShadowLayer()
        }

        // Gregorian Date line
        val dateY = z.top + z.height() * 0.51f
        pText.reset()
        pText.flags = CRISP_TEXT_FLAGS
        pText.color = Color.WHITE
        pText.textSize = (42f * fontScale).coerceIn(28f, 48f)
        pText.typeface = fonts.vietnam
        pText.textAlign = Paint.Align.LEFT
        val dw = pText.measureText(state.gregorianDateText)
        if (dw > maxW && dw > 0f) {
            pText.textSize *= (maxW / dw)
        }
        pText.setShadowLayer(4f, 0f, 1.5f, Color.argb(120, 0, 0, 0))
        canvas.drawText(state.gregorianDateText, textLeft, dateY, pText)

        // Sub line: "Âm lịch ... • 📍 Cần Thơ"
        val subY = dateY + 52f
        var cursorX = textLeft
        pText.reset()
        pText.flags = CRISP_TEXT_FLAGS
        pText.color = Color.parseColor("#D4DFEC")
        pText.textSize = (31f * fontScale).coerceIn(21f, 35f)
        pText.typeface = fonts.vietnam
        pText.textAlign = Paint.Align.LEFT

        val lunarPrefix = if (state.customization.showLunarDate) "${state.lunarDateText} • " else ""
        val neededW = pText.measureText(lunarPrefix) + 34f + pText.measureText(state.locationName)
        if (neededW > maxW && neededW > 0f) {
            pText.textSize *= (maxW / neededW)
        }
        pText.setShadowLayer(3f, 0f, 1f, Color.argb(110, 0, 0, 0))

        if (lunarPrefix.isNotEmpty()) {
            canvas.drawText(lunarPrefix, cursorX, subY, pText)
            cursorX += pText.measureText(lunarPrefix)
        }
        drawLocationPinIcon(canvas, cursorX + 11f, subY - 9f, 9.5f, com.example.graphics.StaticGlassRenderer.Tokens.LOCATION_PIN_COLOR_ARGB)
        canvas.drawText(state.locationName, cursorX + 30f, subY, pText)
        pText.clearShadowLayer()

        // Horizontal subtle glass divider line
        val divY = z.top + z.height() * 0.695f
        pStroke.reset()
        pStroke.isAntiAlias = true
        pStroke.style = Paint.Style.STROKE
        pStroke.strokeWidth = 1.6f
        pStroke.shader = MemoryManagementEngine.getOrCreateLinearGradient(
            textLeft, divY, z.right - 16f, divY,
            intArrayOf(
                Color.argb((120 * glass).roundToInt(), 210, 228, 248),
                Color.argb((75 * glass).roundToInt(), 210, 228, 248),
                Color.TRANSPARENT
            ),
            floatArrayOf(0f, 0.72f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawLine(textLeft, divY, z.right - 16f, divY, pStroke)
        pStroke.shader = null

        // Bottom Sync / Refresh Capsule Pill ("Cập nhật lúc HH:mm" / "Đang đồng bộ • Cần Thơ")
        val pillH = 104f
        val pillTop = (divY + (z.bottom - divY - pillH) * 0.52f).coerceAtMost(z.bottom - pillH - 4f)
        val syncStampMillis = if (state.weatherUpdatedAtMillis > 0L) state.weatherUpdatedAtMillis else state.lastUpdatedMillis
        val updatedTimeStr = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(syncStampMillis))
        val topStatusText = "Cập nhật lúc $updatedTimeStr"
        val subStatusText = if (state.isWeatherLoading) {
            "Đang đồng bộ • ${state.locationName}"
        } else {
            "${state.weatherSource.label} • ${state.locationName}"
        }

        val maxPillW = (z.right - textLeft - 14f).coerceAtLeast(320f)
        pText.reset()
        pText.flags = CRISP_TEXT_FLAGS
        pText.textSize = (28f * fontScale).coerceIn(21f, 32f)
        pText.typeface = fonts.vietnam
        val topTextW = pText.measureText(topStatusText)
        pText.textSize = (22f * fontScale).coerceIn(17f, 25f)
        val subTextW = pText.measureText(subStatusText)
        val pillW = (maxOf(topTextW, subTextW) + 126f).coerceIn(320f, maxPillW)

        tmpRect.set(textLeft, pillTop, textLeft + pillW, pillTop + pillH)
        val pillR = pillH * 0.5f

        pFill.reset()
        pFill.isAntiAlias = true
        pFill.style = Paint.Style.FILL
        pFill.shader = MemoryManagementEngine.getOrCreateLinearGradient(
            tmpRect.left, tmpRect.top, tmpRect.left, tmpRect.bottom,
            intArrayOf(
                Color.argb((42 * glass).roundToInt(), 180, 208, 238),
                Color.argb((24 * glass).roundToInt(), 30, 44, 68)
            ),
            null,
            Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(tmpRect, pillR, pillR, pFill)
        pFill.shader = null

        pStroke.reset()
        pStroke.isAntiAlias = true
        pStroke.style = Paint.Style.STROKE
        pStroke.strokeWidth = 1.6f
        pStroke.color = if (state.isWeatherLoading) {
            HudTelemetryMetrics.withAlpha(state.customization.accentColorArgb, 210)
        } else {
            Color.argb((125 * glass).roundToInt(), 210, 228, 248)
        }
        canvas.drawRoundRect(tmpRect, pillR, pillR, pStroke)

        // Sync arrows icon on the left side of the capsule
        val iconCx = tmpRect.left + 52f
        val iconCy = tmpRect.centerY()
        val syncColor = if (state.isWeatherLoading) state.customization.accentColorArgb else Color.parseColor("#E2E8F0")
        drawRefreshArrowsIcon(canvas, iconCx, iconCy, 19f, syncColor)

        val statusTextLeft = tmpRect.left + 94f
        val statusMaxW = (tmpRect.right - 28f - statusTextLeft).coerceAtLeast(150f)

        pText.reset()
        pText.flags = CRISP_TEXT_FLAGS
        pText.color = Color.WHITE
        pText.textSize = (28f * fontScale).coerceIn(20f, 32f)
        pText.typeface = fonts.vietnam
        pText.textAlign = Paint.Align.LEFT
        val tw1 = pText.measureText(topStatusText)
        if (tw1 > statusMaxW && tw1 > 0f) {
            pText.textSize *= (statusMaxW / tw1)
        }
        pText.setShadowLayer(2.5f, 0f, 1f, Color.argb(120, 0, 0, 0))
        canvas.drawText(topStatusText, statusTextLeft, tmpRect.centerY() - 6f, pText)

        pText.reset()
        pText.flags = CRISP_TEXT_FLAGS
        pText.color = Color.parseColor("#B8C7D9")
        pText.textSize = (21.5f * fontScale).coerceIn(16f, 24.5f)
        pText.typeface = fonts.vietnam
        pText.textAlign = Paint.Align.LEFT
        val tw2 = pText.measureText(subStatusText)
        if (tw2 > statusMaxW && tw2 > 0f) {
            pText.textSize *= (statusMaxW / tw2)
        }
        pText.setShadowLayer(2f, 0f, 1f, Color.argb(105, 0, 0, 0))
        canvas.drawText(subStatusText, statusTextLeft, tmpRect.centerY() + 26f, pText)
        pText.clearShadowLayer()
    }

    private fun drawWeatherCard(
        canvas: Canvas,
        layout: PanelPillLayout,
        state: HudTelemetryState,
        fonts: HudFonts,
        animTimeSec: Float,
        includeWeatherScene: Boolean,
        includeWeatherEffects: Boolean
    ) {
        val w = layout.weatherCard
        val corner = 26f
        weatherPath.reset()
        weatherPath.addRoundRect(w, corner, corner, Path.Direction.CW)

        val customBg = state.customization.backgroundTintArgb
        val isCustomBg = customBg != 0xFF0A1220.toInt()
        val topShell = if (isCustomBg) customBg else Color.rgb(255, 255, 255)
        val botShell = if (isCustomBg) HudTelemetryMetrics.lerpRgb(customBg, Color.BLACK, 0.28f) else Color.rgb(242, 246, 252)

        LiquidGlassEffects.drawLiquidGlassChamber(
            canvas = canvas,
            path = weatherPath,
            bounds = w,
            baseTopColor = topShell,
            baseBottomColor = botShell,
            accentColor = state.customization.accentColorArgb,
            opacity = state.panelOpacity,
            animTimeSec = animTimeSec,
            cornerBevelWidth = 1.8f,
            isOuterShell = false
        )

        canvas.save()
        canvas.clipPath(weatherPath)
        drawWeatherCardContent(
            canvas = canvas,
            w = w,
            state = state,
            fonts = fonts,
            sceneCx = layout.sceneCx,
            sceneCy = layout.sceneCy,
            sceneScale = layout.sceneScale,
            includeWeatherScene = includeWeatherScene
        )
        canvas.restore()
    }

    private fun drawWeatherCardContent(
        canvas: Canvas,
        w: RectF,
        state: HudTelemetryState,
        fonts: HudFonts,
        sceneCx: Float,
        sceneCy: Float,
        sceneScale: Float,
        includeWeatherScene: Boolean
    ) {
        if (includeWeatherScene) {
            WeatherAnimationEngine.drawWeatherScene(
                canvas = canvas,
                cx = sceneCx,
                cy = sceneCy,
                effect = state.weatherEffect,
                isDay = state.isDay,
                scaleMultiplier = sceneScale,
                wmoCode = state.weatherCode
            )
        }

        // Right-side temperature, solid ↑ / ↓ pills, location • condition, and secondary metrics row
        val fontScale = state.customization.fontScale.coerceIn(0.85f, 1.15f)
        val infoLeft = w.left + w.width() * 0.405f
        val infoRight = w.right - 28f
        val infoMaxW = (infoRight - infoLeft).coerceAtLeast(180f)

        val pillW = (infoMaxW * 0.28f).coerceIn(88f, 128f)
        val pillH = (w.height() * 0.14f).coerceIn(34f, 44f)
        val tempMaxW = (infoMaxW - pillW - 16f).coerceAtLeast(90f)
        val tempText = state.currentTempC?.let { "${formatTemp(it, state.useFahrenheit)}°" } ?: "--°"

        pText.reset()
        pText.flags = CRISP_TEXT_FLAGS
        pText.color = Color.WHITE
        pText.textSize = (min(132f, w.height() * 0.42f) * fontScale).coerceIn(76f, 150f)
        pText.typeface = fonts.chakra
        pText.textAlign = Paint.Align.LEFT
        val rawTempW = pText.measureText(tempText)
        if (rawTempW > tempMaxW && rawTempW > 0f) {
            pText.textSize *= (tempMaxW / rawTempW)
        }
        val tempW = pText.measureText(tempText)
        val tempCy = w.top + w.height() * 0.365f
        val fmTemp = pText.fontMetrics
        val tempBase = tempCy - (fmTemp.ascent + fmTemp.descent) * 0.5f
        pText.setShadowLayer(8f, 0f, 3f, Color.argb(120, 0, 0, 0))
        canvas.drawText(tempText, infoLeft, tempBase, pText)
        pText.clearShadowLayer()

        // Solid Coral-Red ↑ and Mint-Green ↓ Pills stacked vertically to the right of main temperature
        val pillsLeft = (infoLeft + tempW + 14f).coerceAtMost(infoRight - pillW)
        val hiText = state.highTempC?.let { "↑ ${formatTemp(it, state.useFahrenheit)}°" } ?: "↑ --"
        val loText = state.lowTempC?.let { "↓ ${formatTemp(it, state.useFahrenheit)}°" } ?: "↓ --"

        drawSolidExtremePill(
            canvas = canvas,
            rect = RectF(pillsLeft, tempCy - pillH - 6f, pillsLeft + pillW, tempCy - 6f),
            text = hiText,
            fillColor = Color.parseColor("#E85D60"),
            fonts = fonts
        )
        drawSolidExtremePill(
            canvas = canvas,
            rect = RectF(pillsLeft, tempCy + 6f, pillsLeft + pillW, tempCy + pillH + 6f),
            text = loText,
            fillColor = Color.parseColor("#29C98A"),
            fonts = fonts
        )

        // Location • Condition line
        val condLine = "${state.locationName} • ${state.weatherConditionLabel}"
        pText.reset()
        pText.flags = CRISP_TEXT_FLAGS
        pText.color = Color.parseColor("#E6EFF8")
        pText.textSize = (28f * fontScale).coerceIn(20f, 32f)
        pText.typeface = fonts.vietnam
        pText.textAlign = Paint.Align.LEFT
        val cw = pText.measureText(condLine)
        if (cw > infoMaxW && cw > 0f) {
            pText.textSize *= (infoMaxW / cw)
        }
        pText.setShadowLayer(3f, 0f, 1f, Color.argb(115, 0, 0, 0))
        canvas.drawText(condLine, infoLeft, w.bottom - 68f, pText)
        pText.clearShadowLayer()

        // Mandatory Secondary Weather Metrics Row (Wind • Humidity • UV)
        LiquidGlassEffects.drawWeatherSecondaryMetricsRow(
            canvas = canvas,
            centerX = infoLeft + infoMaxW * 0.5f,
            centerY = w.bottom - 29f,
            maxWidth = infoMaxW,
            baseTextSize = (20.5f * fontScale).coerceIn(15.5f, 23f),
            state = state,
            typeface = fonts.vietnam
        )
    }

    private fun drawBottomRightPillGrid(
        canvas: Canvas,
        layout: PanelPillLayout,
        state: HudTelemetryState,
        fonts: HudFonts,
        animTimeSec: Float,
        drawTelemetryContent: Boolean = true
    ) {
        layout.tileRects.forEach { (tabKind, tile) ->
            when (tabKind) {
                0 -> {
                    val accent = HudTelemetryMetrics.resolveBatteryColorArgb(state.batteryPercent)
                    val hi = HudTelemetryMetrics.resolveBatteryHighlightArgb(state.batteryPercent)
                    drawPillBarCard(
                        canvas = canvas,
                        tile = tile,
                        ratio = (state.batteryPercent / 100f).coerceIn(0f, 1f),
                        accent = accent,
                        highlight = hi,
                        valueText = if (state.isCharging) "+${state.batteryPercent}%" else "${state.batteryPercent}%",
                        titleText = "PIN",
                        specText = if (state.isCharging) "Đang sạc" else null,
                        specColor = hi,
                        state = state,
                        fonts = fonts,
                        animTimeSec = animTimeSec,
                        drawTelemetryContent = drawTelemetryContent
                    ) { icx, icy -> drawBatteryOutlineIcon(canvas, icx, icy, Color.WHITE, state.isCharging) }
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
                    drawPillBarCard(
                        canvas = canvas,
                        tile = tile,
                        ratio = (tempC / 50f).coerceIn(0.06f, 1f),
                        accent = accent,
                        highlight = hi,
                        valueText = tempVal,
                        titleText = "NHIỆT ĐỘ",
                        specText = status,
                        specColor = hi,
                        state = state,
                        fonts = fonts,
                        animTimeSec = animTimeSec,
                        drawTelemetryContent = drawTelemetryContent
                    ) { icx, icy -> drawThermometerOutlineIcon(canvas, icx, icy, Color.WHITE) }
                }
                2 -> {
                    val purple = Color.parseColor("#B967FF")
                    val purpleHi = Color.parseColor("#E9B8FF")
                    val ramSpec = HudTelemetryMetrics.formatCapacityRatio(state.ramUsedGb, state.ramTotalGb)
                    drawPillBarCard(
                        canvas = canvas,
                        tile = tile,
                        ratio = (state.ramUsedPercent / 100f).coerceIn(0f, 1f),
                        accent = purple,
                        highlight = purpleHi,
                        valueText = "${state.ramUsedPercent}%",
                        titleText = "RAM",
                        specText = ramSpec,
                        specColor = Color.parseColor("#F4E5FF"),
                        state = state,
                        fonts = fonts,
                        animTimeSec = animTimeSec,
                        drawTelemetryContent = drawTelemetryContent
                    ) { icx, icy -> drawCpuOutlineIcon(canvas, icx, icy, Color.WHITE) }
                }
                3 -> {
                    val cyan = Color.parseColor("#24CEFF")
                    val cyanHi = Color.parseColor("#9EF0FF")
                    val storageSpec = HudTelemetryMetrics.formatCapacityRatio(state.storageUsedGb, state.storageTotalGb)
                    drawPillBarCard(
                        canvas = canvas,
                        tile = tile,
                        ratio = (state.storageUsedPercent / 100f).coerceIn(0f, 1f),
                        accent = cyan,
                        highlight = cyanHi,
                        valueText = "${state.storageUsedPercent}%",
                        titleText = "BỘ NHỚ",
                        specText = storageSpec,
                        specColor = Color.parseColor("#DCF9FF"),
                        state = state,
                        fonts = fonts,
                        animTimeSec = animTimeSec,
                        drawTelemetryContent = drawTelemetryContent
                    ) { icx, icy -> drawStorageOutlineIcon(canvas, icx, icy, Color.WHITE) }
                }
            }
        }
    }

    private inline fun drawPillBarCard(
        canvas: Canvas,
        tile: RectF,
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
        drawTelemetryContent: Boolean = true,
        drawIcon: (cx: Float, cy: Float) -> Unit
    ) {
        val corner = 24f
        tilePath.reset()
        tilePath.addRoundRect(tile, corner, corner, Path.Direction.CW)

        val customBg = state.customization.backgroundTintArgb
        val isCustomBg = customBg != 0xFF0A1220.toInt()
        val topShell = if (isCustomBg) customBg else Color.rgb(255, 255, 255)
        val botShell = if (isCustomBg) HudTelemetryMetrics.lerpRgb(customBg, Color.BLACK, 0.28f) else Color.rgb(242, 246, 252)

        LiquidGlassEffects.drawLiquidGlassChamber(
            canvas = canvas,
            path = tilePath,
            bounds = tile,
            baseTopColor = topShell,
            baseBottomColor = botShell,
            accentColor = accent,
            opacity = state.panelOpacity,
            animTimeSec = animTimeSec,
            cornerBevelWidth = 1.6f,
            isOuterShell = false
        )

        if (!drawTelemetryContent) {
            return
        }

        val glass = 0.85f
        val fontScale = state.customization.fontScale.coerceIn(0.85f, 1.15f)
        val padX = 24f
        val barTop = tile.top + 20f
        val barH = (tile.height() * 0.36f).coerceIn(42f, 58f)
        val barR = barH * 0.5f

        barRect.set(tile.left + padX, barTop, tile.right - padX, barTop + barH)
        barPath.reset()
        barPath.addRoundRect(barRect, barR, barR, Path.Direction.CW)

        // Recessed capsule track
        pFill.reset()
        pFill.isAntiAlias = true
        pFill.style = Paint.Style.FILL
        pFill.color = Color.argb(128, 12, 18, 30)
        canvas.drawRoundRect(barRect, barR, barR, pFill)

        pStroke.reset()
        pStroke.isAntiAlias = true
        pStroke.style = Paint.Style.STROKE
        pStroke.strokeWidth = 1.4f
        pStroke.color = Color.argb((48 * glass).roundToInt(), 185, 212, 242)
        canvas.drawRoundRect(barRect, barR, barR, pStroke)

        // Glowing filled progress bar clipped inside track
        val fillW = (barH + (barRect.width() - barH) * ratio.coerceIn(0.04f, 1f)).coerceIn(barH, barRect.width())
        tmpRect2.set(barRect.left, barRect.top, barRect.left + fillW, barRect.bottom)

        com.example.graphics.StaticGlassRenderer.drawSoftGlowFillRoundRect(
            canvas = canvas,
            rect = tmpRect2,
            cornerRadius = barR,
            color = HudTelemetryMetrics.withAlpha(accent, (125 * glass).roundToInt()),
            paint = pGlow,
            blurRadiusPx = 6f
        )

        canvas.save()
        canvas.clipPath(barPath)
        pFill.reset()
        pFill.isAntiAlias = true
        pFill.style = Paint.Style.FILL
        pFill.shader = MemoryManagementEngine.getOrCreateLinearGradient(
            tmpRect2.left, tmpRect2.top, tmpRect2.right, tmpRect2.top,
            intArrayOf(accent, highlight),
            null,
            Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(tmpRect2, barR, barR, pFill)
        pFill.shader = null
        canvas.restore()

        // White outline icon inside left end of bar
        drawIcon(barRect.left + barH * 0.62f, barRect.centerY())

        // Crisp white value inside right end of bar
        pText.reset()
        pText.flags = CRISP_TEXT_FLAGS
        pText.color = Color.WHITE
        pText.textSize = (barH * 0.56f * fontScale).coerceIn(22f, 34f)
        pText.typeface = fonts.chakra
        pText.textAlign = Paint.Align.RIGHT
        val maxValW = (barRect.width() - barH - 28f).coerceAtLeast(80f)
        val vw = pText.measureText(valueText)
        if (vw > maxValW && vw > 0f) {
            pText.textSize *= (maxValW / vw)
        }
        pText.setShadowLayer(5f, 0f, 1.5f, Color.argb(195, 0, 0, 0))
        val fmVal = pText.fontMetrics
        val valBase = barRect.centerY() - (fmVal.ascent + fmVal.descent) * 0.5f
        canvas.drawText(valueText, barRect.right - 20f, valBase, pText)

        // Centered single-line Title + Tab-Colored Spec Pill directly below the bar
        val labelY = barRect.bottom + ((tile.bottom - barRect.bottom) * 0.52f)
        val maxRowW = (tile.width() - 32f).coerceAtLeast(160f)
        val specVal = specText?.takeIf { it.isNotBlank() }

        pText.reset()
        pText.flags = CRISP_TEXT_FLAGS
        pText.textSize = (23f * fontScale).coerceIn(17f, 26f)
        pText.typeface = fonts.chakra
        pText.textAlign = Paint.Align.LEFT
        pText.letterSpacing = 0.02f

        val pillPadX = 16f
        val gap = if (specVal != null) 8f else 0f
        val rawTitleW = pText.measureText(titleText)
        val rawSpecW = if (specVal != null) pText.measureText(specVal) + pillPadX else 0f
        val rawTotalW = rawTitleW + gap + rawSpecW
        if (rawTotalW > maxRowW && rawTotalW > 0f) {
            val shrink = ((maxRowW - gap - (if (specVal != null) pillPadX else 0f)) /
                (rawTitleW + if (specVal != null) pText.measureText(specVal) else 0f)).coerceIn(0.58f, 1f)
            pText.textSize *= shrink
        }

        val titleW = pText.measureText(titleText)
        val specTextW = if (specVal != null) pText.measureText(specVal) else 0f
        val pillW = if (specVal != null) (specTextW + pillPadX).coerceAtMost(maxRowW - titleW - gap) else 0f
        val totalLineW = titleW + gap + pillW
        val lineStartX = tile.centerX() - totalLineW * 0.5f
        val fmRow = pText.fontMetrics
        val rowBase = labelY - (fmRow.ascent + fmRow.descent) * 0.5f

        pText.color = Color.parseColor("#E4E8EE")
        pText.setShadowLayer(3f, 0f, 1f, Color.argb(135, 0, 0, 0))
        canvas.drawText(titleText, lineStartX, rowBase, pText)

        if (specVal != null && pillW > 18f) {
            val pillLeft = lineStartX + titleW + gap
            val pillH = (pText.textSize * 1.44f).coerceIn(24f, 34f)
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

    private fun drawSolidExtremePill(
        canvas: Canvas,
        rect: RectF,
        text: String,
        fillColor: Int,
        fonts: HudFonts
    ) {
        val r = rect.height() * 0.5f
        pFill.reset()
        pFill.isAntiAlias = true
        pFill.style = Paint.Style.FILL
        pFill.color = fillColor
        pFill.setShadowLayer(6f, 0f, 2f, HudTelemetryMetrics.withAlpha(fillColor, 110))
        canvas.drawRoundRect(rect, r, r, pFill)
        pFill.clearShadowLayer()

        pText.reset()
        pText.flags = CRISP_TEXT_FLAGS
        pText.color = Color.WHITE
        pText.textSize = 25.5f
        pText.typeface = fonts.chakra
        pText.textAlign = Paint.Align.CENTER
        pText.setShadowLayer(2f, 0f, 1f, Color.argb(95, 0, 0, 0))
        val fm = pText.fontMetrics
        val base = rect.centerY() - (fm.ascent + fm.descent) * 0.5f
        canvas.drawText(text, rect.centerX(), base, pText)
        pText.clearShadowLayer()
    }

    private fun drawRefreshArrowsIcon(canvas: Canvas, cx: Float, cy: Float, radius: Float, color: Int) {
        pStroke.reset()
        pStroke.isAntiAlias = true
        pStroke.style = Paint.Style.STROKE
        pStroke.strokeCap = Paint.Cap.ROUND
        pStroke.strokeWidth = 3.2f
        pStroke.color = color
        tmpRect2.set(cx - radius, cy - radius, cx + radius, cy + radius)
        canvas.drawArc(tmpRect2, -155f, 130f, false, pStroke)
        canvas.drawArc(tmpRect2, 25f, 130f, false, pStroke)

        // Small arrowheads
        pStroke.strokeJoin = Paint.Join.ROUND
        // Top-right arrowhead
        canvas.drawLine(cx + radius * 0.88f, cy - radius * 0.42f, cx + radius * 0.96f, cy - radius * 0.90f, pStroke)
        canvas.drawLine(cx + radius * 0.88f, cy - radius * 0.42f, cx + radius * 0.42f, cy - radius * 0.42f, pStroke)
        // Bottom-left arrowhead
        canvas.drawLine(cx - radius * 0.88f, cy + radius * 0.42f, cx - radius * 0.96f, cy + radius * 0.90f, pStroke)
        canvas.drawLine(cx - radius * 0.88f, cy + radius * 0.42f, cx - radius * 0.42f, cy + radius * 0.42f, pStroke)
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
        val radius = 20f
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
        iconRect.set(left, top, left + bw, top + bh)

        pStroke.reset()
        pStroke.isAntiAlias = true
        pStroke.style = Paint.Style.STROKE
        pStroke.strokeWidth = 2.2f
        pStroke.color = color
        pStroke.setShadowLayer(4f, 0f, 1f, Color.argb(145, 0, 0, 0))
        canvas.drawRoundRect(iconRect, 4.2f, 4.2f, pStroke)

        pFill.reset()
        pFill.isAntiAlias = true
        pFill.color = color
        iconRect2.set(left + bw + 1.5f, cy - 3.6f, left + bw + 4.2f, cy + 3.6f)
        canvas.drawRoundRect(iconRect2, 1.6f, 1.6f, pFill)

        iconRect2.set(left + 3.6f, top + 3.6f, left + bw - 6.5f, top + bh - 3.6f)
        canvas.drawRoundRect(iconRect2, 2f, 2f, pFill)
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
        pStroke.setShadowLayer(4f, 0f, 1f, Color.argb(145, 0, 0, 0))
        iconRect.set(cx - 3.6f, cy - 12.5f, cx + 3.6f, cy + 3.5f)
        canvas.drawRoundRect(iconRect, 3.6f, 3.6f, pStroke)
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
        pStroke.setShadowLayer(4f, 0f, 1f, Color.argb(145, 0, 0, 0))
        for (i in -1..1) {
            val off = i * 5.0f
            canvas.drawLine(cx + off, cy - half - 4f, cx + off, cy - half, pStroke)
            canvas.drawLine(cx + off, cy + half, cx + off, cy + half + 4f, pStroke)
            canvas.drawLine(cx - half - 4f, cy + off, cx - half, cy + off, pStroke)
            canvas.drawLine(cx + half, cy + off, cx + half + 4f, cy + off, pStroke)
        }
        iconRect.set(cx - half, cy - half, cx + half, cy + half)
        canvas.drawRoundRect(iconRect, 3.2f, 3.2f, pStroke)
        iconRect2.set(cx - 3.5f, cy - 3.5f, cx + 3.5f, cy + 3.5f)
        canvas.drawRoundRect(iconRect2, 1.4f, 1.4f, pStroke)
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
        pStroke.setShadowLayer(4f, 0f, 1f, Color.argb(145, 0, 0, 0))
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
