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
 * Renders the 11th widget style ([com.example.model.WidgetPresetStyle.BENTO_GLASS_5X2]):
 * Clean Asymmetric Bento Grid Liquid Glass 5x2 layout:
 * - Left Tall Card: Large glowing digital clock (or 3D flip tiles), Gregorian Date, Lunar Date, and Location pin
 * - Top Right Card: Animated 3D Weather Scene on left, big Temperature + stacked ↑/↓ extremes + Location • Condition + Secondary Metrics on right
 * - Bottom Right 2x2 Bento Cards: 4 rounded glass modules (Battery, Temperature, RAM, Storage) with left neon progress ring + centered icon and right Title + Spec Pill over bold Value.
 */
object BentoHudWidgetRenderer {

    private const val DEFAULT_LOGICAL_W = 1920f
    private const val BASE_H = 780f

    private data class BentoLayout(
        val logicalW: Float,
        val leftCard: RectF,
        val weatherCard: RectF,
        val tileRects: List<Pair<Int, RectF>>,
        val sceneCx: Float,
        val sceneCy: Float,
        val sceneScale: Float,
        val hasWeather: Boolean,
        val hasRightGrid: Boolean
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
    private val leftPath = Path()
    private val weatherPath = Path()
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

    private fun computeLayout(logicalW: Float, state: HudTelemetryState): BentoLayout {
        val spacing = state.customization.spacingScale.coerceIn(0.85f, 1.15f)
        val outerPad = (16f * spacing).coerceIn(10f, 24f)
        val colGap = (20f * spacing).coerceIn(12f, 28f)
        val rowGap = (18f * spacing).coerceIn(10f, 24f)
        val tileGap = (16f * spacing).coerceIn(10f, 22f)

        val contentLeft = outerPad
        val contentTop = outerPad
        val contentRight = logicalW - outerPad
        val contentBot = BASE_H - outerPad
        val contentW = (contentRight - contentLeft).coerceAtLeast(900f)
        val contentH = (contentBot - contentTop).coerceAtLeast(480f)

        val cfg = state.customization
        val enabledTabs = buildList {
            if (cfg.showBatteryTab) add(0)
            if (cfg.showTempTab) add(1)
            if (cfg.showRamTab) add(2)
            if (cfg.showStorageTab) add(3)
        }
        val hasWeather = cfg.showWeatherSection
        val hasRightGrid = enabledTabs.isNotEmpty()
        val hasRightColumn = hasWeather || hasRightGrid

        val leftCard: RectF
        val rightColLeft: Float

        if (hasRightColumn) {
            val leftW = (contentW * 0.445f).coerceIn(480f, 880f)
            leftCard = RectF(contentLeft, contentTop, contentLeft + leftW, contentBot)
            rightColLeft = leftCard.right + colGap
        } else {
            leftCard = RectF(contentLeft, contentTop, contentRight, contentBot)
            rightColLeft = contentRight
        }

        val weatherCard: RectF
        val gridArea: RectF

        when {
            hasWeather && hasRightGrid -> {
                val weatherH = (contentH * 0.47f).coerceIn(220f, 380f)
                weatherCard = RectF(rightColLeft, contentTop, contentRight, contentTop + weatherH)
                gridArea = RectF(rightColLeft, weatherCard.bottom + rowGap, contentRight, contentBot)
            }
            hasWeather && !hasRightGrid -> {
                weatherCard = RectF(rightColLeft, contentTop, contentRight, contentBot)
                gridArea = RectF()
            }
            !hasWeather && hasRightGrid -> {
                weatherCard = RectF()
                gridArea = RectF(rightColLeft, contentTop, contentRight, contentBot)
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

        val sceneCx = if (hasWeather) weatherCard.left + weatherCard.width() * 0.245f else 0f
        val sceneCy = if (hasWeather) weatherCard.centerY() - 6f else 0f
        val sceneScale = if (hasWeather) {
            min(weatherCard.width() * 0.38f, weatherCard.height() * 0.88f)
                .let { (it / 235f).coerceIn(0.95f, 1.55f) }
        } else {
            1f
        }

        return BentoLayout(
            logicalW = logicalW,
            leftCard = leftCard,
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
            weatherPath.reset()
            weatherPath.addRoundRect(layout.weatherCard, 28f, 28f, Path.Direction.CW)

            canvas.save()
            canvas.translate(offsetX, offsetY)
            canvas.scale(scale, scale)
            canvas.clipPath(weatherPath)
            WeatherAnimationEngine.drawWidgetAnimatedWeatherLayer(
                canvas = canvas,
                bounds = layout.weatherCard,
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
        return (layout.sceneCx.roundToInt() * 7) +
            (layout.sceneCy.roundToInt() * 13) +
            (layout.weatherCard.height().roundToInt() * 29) +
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

        // 1. Left Clock, Date & Location Glass Card
        drawLeftClockCard(canvas, layout, state, fonts, animTimeSec, clockFlipProgress)

        // 2. Top-Right Weather Glass Card
        if (layout.hasWeather) {
            drawTopRightWeatherCard(canvas, layout, state, fonts, animTimeSec, includeWeatherLayer, includeWeatherEffects)
        }

        // 3. Bottom-Right 2x2 Hardware Bento Cards
        if (layout.hasRightGrid) {
            drawBottomRightTelemetryCards(canvas, layout, state, fonts, animTimeSec)
        }

        canvas.restore()
        canvas.drawFilter = prevFilter
    }

    private fun drawLeftClockCard(
        canvas: Canvas,
        layout: BentoLayout,
        state: HudTelemetryState,
        fonts: HudFonts,
        animTimeSec: Float,
        clockFlipProgress: Float
    ) {
        val r = layout.leftCard
        val corner = com.example.model.WidgetCornerRadius.toLogicalRadius(
            cornerRadiusDp = state.customization.widgetCornerRadiusDp,
            logicalHeight = BASE_H,
            maxRadius = minOf(r.width(), r.height()) * 0.48f
        )
        leftPath.reset()
        leftPath.addRoundRect(r, corner, corner, Path.Direction.CW)

        val customBg = state.customization.backgroundTintArgb
        val isCustomBg = customBg != 0xFF0A1220.toInt()
        val topShell = if (isCustomBg) customBg else Color.rgb(255, 255, 255)
        val botShell = if (isCustomBg) HudTelemetryMetrics.lerpRgb(customBg, Color.BLACK, 0.28f) else Color.rgb(242, 246, 252)

        LiquidGlassEffects.drawLiquidGlassChamber(
            canvas = canvas,
            path = leftPath,
            bounds = r,
            baseTopColor = topShell,
            baseBottomColor = botShell,
            accentColor = state.customization.accentColorArgb,
            opacity = state.panelOpacity,
            animTimeSec = animTimeSec,
            cornerBevelWidth = 2.0f,
            isOuterShell = true
        )

        canvas.save()
        canvas.clipPath(leftPath)
        WeatherAnimationEngine.drawAtmosphereBackdrop(
            canvas = canvas,
            bounds = r,
            effect = state.weatherEffect,
            isDay = state.isDay,
            animTimeSec = animTimeSec,
            drawStaticPart = true,
            drawAnimatedPart = false
        )

        val glass = 0.85f
        val fontScale = state.customization.fontScale.coerceIn(0.85f, 1.15f)
        val hourPair = state.hourText.padStart(2, '0').take(2)
        val minPair = state.minuteText.padStart(2, '0').take(2)
        val innerPadX = (r.width() * 0.088f).coerceIn(50f, 92f)
        val maxClockW = (r.width() - innerPadX * 1.65f).coerceAtLeast(320f)
        val cx = r.centerX()

        if (state.customization.clockStyle == ClockStyle.HTC_FLIP ||
            state.customization.clockStyle == ClockStyle.FLIP_ANIMATED
        ) {
            val tileW = (maxClockW * 0.43f).coerceIn(145f, 260f)
            val tileH = (r.height() * 0.34f).coerceIn(170f, 248f)
            val colonGap = 32f
            val totalW = tileW * 2f + colonGap
            val clockLeft = cx - totalW * 0.5f
            val clockTop = r.top + r.height() * 0.16f
            val oldH = state.prevHourText.ifBlank { hourPair }.padStart(2, '0').take(2)
            val oldM = state.prevMinuteText.ifBlank { minPair }.padStart(2, '0').take(2)
            val effProg = if (state.customization.clockStyle == ClockStyle.HTC_FLIP) 1f else clockFlipProgress

            drawFlipTile(canvas, clockLeft, clockTop, tileW, tileH, oldH, hourPair, effProg, fonts, state, animTimeSec)
            LiquidGlassEffects.drawLiquidGlassColonDot(canvas, cx, clockTop + tileH * 0.36f, 9f)
            LiquidGlassEffects.drawLiquidGlassColonDot(canvas, cx, clockTop + tileH * 0.64f, 9f)
            drawFlipTile(canvas, clockLeft + tileW + colonGap, clockTop, tileW, tileH, oldM, minPair, effProg, fonts, state, animTimeSec)
        } else {
            val timeStr = if (state.customization.showSeconds) {
                "$hourPair:$minPair:${state.second.toString().padStart(2, '0')}"
            } else {
                "$hourPair:$minPair"
            }
            pText.reset()
            pText.flags = CRISP_TEXT_FLAGS
            pText.textSize = (232f * fontScale).coerceIn(155f, 265f)
            pText.typeface = fonts.vietnam
            pText.textAlign = Paint.Align.CENTER
            pText.letterSpacing = -0.015f
            val tw = pText.measureText(timeStr)
            if (tw > maxClockW && tw > 0f) {
                pText.textSize *= (maxClockW / tw)
            }
            val clockCy = r.top + r.height() * 0.37f
            val fm = pText.fontMetrics
            val baseline = clockCy - (fm.ascent + fm.descent) * 0.5f
            pText.shader = MemoryManagementEngine.getOrCreateLinearGradient(
                cx - maxClockW * 0.5f, baseline - pText.textSize,
                cx - maxClockW * 0.5f, baseline,
                intArrayOf(Color.WHITE, Color.rgb(225, 245, 255), Color.rgb(176, 226, 255)),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP
            )
            pText.setShadowLayer(12f, 0f, 3f, Color.argb(120, 48, 175, 255))
            canvas.drawText(timeStr, cx, baseline, pText)
            pText.shader = null
            pText.clearShadowLayer()
        }

        // Left-aligned Date, Lunar Date & Location below the clock (matching reference mockup)
        val textLeft = r.left + innerPadX
        val maxInfoW = (r.right - textLeft - 34f).coerceAtLeast(260f)
        var infoY = r.top + r.height() * 0.655f

        pText.reset()
        pText.flags = CRISP_TEXT_FLAGS
        pText.color = Color.WHITE
        pText.textSize = (42f * fontScale).coerceIn(30f, 48f)
        pText.typeface = fonts.vietnam
        pText.textAlign = Paint.Align.LEFT
        val dw = pText.measureText(state.gregorianDateText)
        if (dw > maxInfoW && dw > 0f) {
            pText.textSize *= (maxInfoW / dw)
        }
        pText.setShadowLayer(4f, 0f, 1.5f, Color.argb(120, 0, 0, 0))
        canvas.drawText(state.gregorianDateText, textLeft, infoY, pText)
        infoY += 50f

        if (state.customization.showLunarDate) {
            pText.reset()
            pText.flags = CRISP_TEXT_FLAGS
            pText.color = Color.parseColor("#CBD8E8")
            pText.textSize = (32f * fontScale).coerceIn(24f, 37f)
            pText.typeface = fonts.vietnam
            pText.textAlign = Paint.Align.LEFT
            val lw = pText.measureText(state.lunarDateText)
            if (lw > maxInfoW && lw > 0f) {
                pText.textSize *= (maxInfoW / lw)
            }
            pText.setShadowLayer(3f, 0f, 1f, Color.argb(105, 0, 0, 0))
            canvas.drawText(state.lunarDateText, textLeft, infoY, pText)
            infoY += 52f
        } else {
            infoY += 10f
        }

        // Location Pin + City Text
        val locY = infoY.coerceAtMost(r.bottom - 38f)
        drawLocationPinIcon(canvas, textLeft + 12f, locY - 10f, 11.5f, Color.parseColor("#DCE6F2"))
        pText.reset()
        pText.flags = CRISP_TEXT_FLAGS
        pText.color = Color.parseColor("#DCE6F2")
        pText.textSize = (31f * fontScale).coerceIn(22f, 36f)
        pText.typeface = fonts.vietnam
        pText.textAlign = Paint.Align.LEFT
        val cw = pText.measureText(state.locationName)
        if (cw > maxInfoW - 40f && cw > 0f) {
            pText.textSize *= ((maxInfoW - 40f) / cw)
        }
        pText.setShadowLayer(3f, 0f, 1f, Color.argb(105, 0, 0, 0))
        canvas.drawText(state.locationName, textLeft + 38f, locY, pText)
        pText.clearShadowLayer()
        canvas.restore()
    }

    private fun drawTopRightWeatherCard(
        canvas: Canvas,
        layout: BentoLayout,
        state: HudTelemetryState,
        fonts: HudFonts,
        animTimeSec: Float,
        includeWeatherScene: Boolean,
        includeWeatherEffects: Boolean
    ) {
        val w = layout.weatherCard
        val corner = com.example.model.WidgetCornerRadius.toLogicalRadius(
            cornerRadiusDp = state.customization.widgetCornerRadiusDp,
            logicalHeight = BASE_H,
            maxRadius = minOf(w.width(), w.height()) * 0.48f
        )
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
            isOuterShell = true
        )

        canvas.save()
        canvas.clipPath(weatherPath)
        WeatherAnimationEngine.drawAtmosphereBackdrop(
            canvas = canvas,
            bounds = w,
            effect = state.weatherEffect,
            isDay = state.isDay,
            animTimeSec = animTimeSec,
            drawStaticPart = true,
            drawAnimatedPart = includeWeatherScene && includeWeatherEffects
        )
        if (includeWeatherScene) {
            if (includeWeatherEffects) {
                WeatherAnimationEngine.drawWeatherParticlesOverlay(
                    canvas = canvas,
                    bounds = w,
                    effect = state.weatherEffect,
                    animTimeSec = animTimeSec
                )
            }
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

        // Right-side temperature, stacked ↑/↓ extremes, location • condition, and secondary metrics
        val fontScale = state.customization.fontScale.coerceIn(0.85f, 1.15f)
        val infoLeft = w.left + w.width() * 0.455f
        val infoRight = w.right - 34f
        val infoMaxW = (infoRight - infoLeft).coerceAtLeast(240f)

        val tempText = state.currentTempC?.let { "${formatTemp(it, state.useFahrenheit)}°" } ?: "--°"
        pText.reset()
        pText.flags = CRISP_TEXT_FLAGS
        pText.color = Color.WHITE
        pText.textSize = (134f * fontScale).coerceIn(96f, 152f)
        pText.typeface = fonts.chakra
        pText.textAlign = Paint.Align.LEFT
        val rawTempW = pText.measureText(tempText)
        if (rawTempW > infoMaxW * 0.66f && rawTempW > 0f) {
            pText.textSize *= ((infoMaxW * 0.66f) / rawTempW)
        }
        val tempW = pText.measureText(tempText)
        val tempCy = w.top + w.height() * 0.385f
        val fmTemp = pText.fontMetrics
        val tempBase = tempCy - (fmTemp.ascent + fmTemp.descent) * 0.5f
        pText.setShadowLayer(8f, 0f, 3f, Color.argb(120, 0, 0, 0))
        canvas.drawText(tempText, infoLeft, tempBase, pText)
        pText.clearShadowLayer()

        // Stacked ↑ High and ↓ Low directly to the right of main temperature
        val hiText = state.highTempC?.let { "↑ ${formatTemp(it, state.useFahrenheit)}°" } ?: "↑ --"
        val loText = state.lowTempC?.let { "↓ ${formatTemp(it, state.useFahrenheit)}°" } ?: "↓ --"
        val extremeX = (infoLeft + tempW + 22f).coerceAtMost(infoRight - 80f)
        val extremeMaxW = (infoRight - extremeX).coerceAtLeast(64f)

        pText.reset()
        pText.flags = CRISP_TEXT_FLAGS
        pText.textSize = (36f * fontScale).coerceIn(26f, 42f)
        pText.typeface = fonts.chakra
        pText.textAlign = Paint.Align.LEFT
        val maxExtW = maxOf(pText.measureText(hiText), pText.measureText(loText))
        if (maxExtW > extremeMaxW && maxExtW > 0f) {
            pText.textSize *= (extremeMaxW / maxExtW)
        }
        pText.setShadowLayer(3f, 0f, 1f, Color.argb(115, 0, 0, 0))
        pText.color = Color.parseColor("#FCA5A5")
        canvas.drawText(hiText, extremeX, tempCy - 14f, pText)
        pText.color = Color.parseColor("#6EE7B7")
        canvas.drawText(loText, extremeX, tempCy + 34f, pText)
        pText.clearShadowLayer()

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
            baseTextSize = (21f * fontScale).coerceIn(16f, 24f),
            state = state,
            typeface = fonts.vietnam
        )
    }

    private fun drawBottomRightTelemetryCards(
        canvas: Canvas,
        layout: BentoLayout,
        state: HudTelemetryState,
        fonts: HudFonts,
        animTimeSec: Float
    ) {
        layout.tileRects.forEach { (tabKind, tile) ->
            when (tabKind) {
                0 -> {
                    val accent = HudTelemetryMetrics.resolveBatteryColorArgb(state.batteryPercent)
                    val hi = HudTelemetryMetrics.resolveBatteryHighlightArgb(state.batteryPercent)
                    drawBentoStatCard(
                        canvas = canvas,
                        tile = tile,
                        ratio = (state.batteryPercent / 100f).coerceIn(0f, 1f),
                        accent = accent,
                        highlight = hi,
                        titleText = "PIN",
                        specText = if (state.isCharging) "Đang sạc" else null,
                        specColor = hi,
                        valueText = if (state.isCharging) "+${state.batteryPercent}%" else "${state.batteryPercent}%",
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
                    drawBentoStatCard(
                        canvas = canvas,
                        tile = tile,
                        ratio = (tempC / 50f).coerceIn(0.06f, 1f),
                        accent = accent,
                        highlight = hi,
                        titleText = "NHIỆT ĐỘ",
                        specText = status,
                        specColor = hi,
                        valueText = tempVal,
                        state = state,
                        fonts = fonts,
                        animTimeSec = animTimeSec
                    ) { icx, icy -> drawThermometerOutlineIcon(canvas, icx, icy, accent) }
                }
                2 -> {
                    val purple = Color.parseColor("#B967FF")
                    val purpleHi = Color.parseColor("#E9B8FF")
                    val ramSpec = HudTelemetryMetrics.formatCapacityRatio(state.ramUsedGb, state.ramTotalGb)
                    drawBentoStatCard(
                        canvas = canvas,
                        tile = tile,
                        ratio = (state.ramUsedPercent / 100f).coerceIn(0f, 1f),
                        accent = purple,
                        highlight = purpleHi,
                        titleText = "RAM",
                        specText = ramSpec,
                        specColor = Color.parseColor("#F4E5FF"),
                        valueText = "${state.ramUsedPercent}%",
                        state = state,
                        fonts = fonts,
                        animTimeSec = animTimeSec
                    ) { icx, icy -> drawCpuOutlineIcon(canvas, icx, icy, purple) }
                }
                3 -> {
                    val cyan = Color.parseColor("#24CEFF")
                    val cyanHi = Color.parseColor("#9EF0FF")
                    val storageSpec = HudTelemetryMetrics.formatCapacityRatio(state.storageUsedGb, state.storageTotalGb)
                    drawBentoStatCard(
                        canvas = canvas,
                        tile = tile,
                        ratio = (state.storageUsedPercent / 100f).coerceIn(0f, 1f),
                        accent = cyan,
                        highlight = cyanHi,
                        titleText = "BỘ NHỚ",
                        specText = storageSpec,
                        specColor = Color.parseColor("#DCF9FF"),
                        valueText = "${state.storageUsedPercent}%",
                        state = state,
                        fonts = fonts,
                        animTimeSec = animTimeSec
                    ) { icx, icy -> drawStorageOutlineIcon(canvas, icx, icy, cyan) }
                }
            }
        }
    }

    private inline fun drawBentoStatCard(
        canvas: Canvas,
        tile: RectF,
        ratio: Float,
        accent: Int,
        highlight: Int,
        titleText: String,
        specText: String?,
        specColor: Int,
        valueText: String,
        state: HudTelemetryState,
        fonts: HudFonts,
        animTimeSec: Float,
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

        val glass = 0.85f
        val fontScale = state.customization.fontScale.coerceIn(0.85f, 1.15f)
        val ringR = min(tile.height() * 0.305f, tile.width() * 0.145f).coerceIn(36f, 54f)
        val strokeW = (ringR * 0.20f).coerceIn(7.5f, 11.5f)
        val ringCx = tile.left + 26f + ringR
        val ringCy = tile.centerY()

        // Dark radial disc inside ring
        pFill.reset()
        pFill.isAntiAlias = true
        pFill.style = Paint.Style.FILL
        pFill.shader = MemoryManagementEngine.getOrCreateRadialGradient(
            ringCx, ringCy - ringR * 0.15f, ringR * 1.1f,
            intArrayOf(
                Color.argb(135, 22, 32, 46),
                Color.argb(175, 10, 16, 26)
            ),
            null,
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(ringCx, ringCy, ringR, pFill)
        pFill.shader = null

        // Track
        pStroke.reset()
        pStroke.isAntiAlias = true
        pStroke.style = Paint.Style.STROKE
        pStroke.strokeWidth = strokeW
        pStroke.color = HudTelemetryMetrics.withAlpha(accent, 42)
        canvas.drawCircle(ringCx, ringCy, ringR, pStroke)

        // Glowing active sweep arc
        val sweep = (ratio.coerceIn(0.05f, 1f) * 360f)
        tmpRect.set(ringCx - ringR, ringCy - ringR, ringCx + ringR, ringCy + ringR)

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

        // Centered icon inside ring
        drawIcon(ringCx, ringCy)

        // Right side: Single-line Title + Tab-Colored Spec Pill above Bold Primary Value
        val textLeft = ringCx + ringR + 22f
        val maxTextW = (tile.right - 18f - textLeft).coerceAtLeast(110f)
        val topRowY = ringCy - 20f
        val botRowY = ringCy + 24f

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
        if (rawTotalW > maxTextW && rawTotalW > 0f) {
            val shrink = ((maxTextW - gap - (if (specVal != null) pillPadX else 0f)) /
                (rawTitleW + if (specVal != null) pText.measureText(specVal) else 0f)).coerceIn(0.58f, 1f)
            pText.textSize *= shrink
        }

        val titleW = pText.measureText(titleText)
        val specTextW = if (specVal != null) pText.measureText(specVal) else 0f
        val pillW = if (specVal != null) (specTextW + pillPadX).coerceAtMost(maxTextW - titleW - gap) else 0f
        val fmTitle = pText.fontMetrics
        val titleBase = topRowY - (fmTitle.ascent + fmTitle.descent) * 0.5f

        pText.color = Color.parseColor("#CBD5E1")
        pText.setShadowLayer(3f, 0f, 1f, Color.argb(135, 0, 0, 0))
        canvas.drawText(titleText, textLeft, titleBase, pText)

        if (specVal != null && pillW > 18f) {
            val pillLeft = textLeft + titleW + gap
            val pillH = (pText.textSize * 1.44f).coerceIn(24f, 34f)
            tmpRect2.set(pillLeft, topRowY - pillH * 0.5f, pillLeft + pillW, topRowY + pillH * 0.5f)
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
            canvas.drawText(specVal, tmpRect2.centerX(), titleBase, pText)
        }

        // Bold White Primary Value
        pText.reset()
        pText.flags = CRISP_TEXT_FLAGS
        pText.color = Color.WHITE
        pText.textSize = (42f * fontScale).coerceIn(30f, 48f)
        pText.typeface = fonts.chakra
        pText.textAlign = Paint.Align.LEFT
        val vw = pText.measureText(valueText)
        if (vw > maxTextW && vw > 0f) {
            pText.textSize *= (maxTextW / vw)
        }
        pText.setShadowLayer(6f, 0f, 2f, Color.argb(165, 0, 0, 0))
        val fmVal = pText.fontMetrics
        val valBase = botRowY - (fmVal.ascent + fmVal.descent) * 0.5f
        canvas.drawText(valueText, textLeft, valBase, pText)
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
