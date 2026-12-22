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
 * Renders the 3-column Split Glass HUD 5x2 widget ([com.example.model.WidgetPresetStyle.SPLIT_GLASS_5X2]):
 * - Left column: 4 stacked Liquid Glass telemetry cards (PIN, NHIỆT ĐỘ, RAM, BỘ NHỚ) with glowing neon bars
 * - Center column: Bold geometric clock, Gregorian date, Vietnamese lunar date + location, & bottom sync bar
 * - Right column: Dedicated Liquid Glass weather card with 48-frame animated weather scene,
 *   large temperature, condition label, red/green ↑↓ pills, & bottom secondary weather metrics strip.
 */
object SplitHudWidgetRenderer {

    private const val DEFAULT_LOGICAL_W = 1935f
    private const val BASE_H = 780f

    private data class SplitLayout(
        val logicalW: Float,
        val shell: RectF,
        val leftCol: RectF,
        val centerCol: RectF,
        val rightCard: RectF,
        val divider1X: Float,
        val divider2X: Float,
        val footerLineY: Float,
        val cardBottomDividerY: Float,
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
    private val outerClipBounds = RectF()

    private val timeFmtThreadLocal = object : ThreadLocal<SimpleDateFormat>() {
        override fun initialValue(): SimpleDateFormat = SimpleDateFormat("HH:mm", Locale.US)
    }

    private fun computeLogicalWidth(width: Float, height: Float): Float {
        if (height <= 0f) return DEFAULT_LOGICAL_W
        return (BASE_H * (width / height)).coerceIn(1210f, 2400f)
    }

    private fun computeLayout(logicalW: Float, state: HudTelemetryState): SplitLayout {
        val spacing = state.customization.spacingScale.coerceIn(0.85f, 1.15f)
        val frameLeft = 10f
        val frameRight = logicalW - 10f
        val maxChamberH = (BASE_H - 12f) * 0.955f
        val chamberH = min(maxChamberH, logicalW / 2.38f).coerceAtLeast(620f)
        val frameTop = (BASE_H - chamberH) * 0.5f
        val frameBottom = frameTop + chamberH
        val shell = RectF(frameLeft, frameTop, frameRight, frameBottom)

        val padX = (36f * spacing).coerceIn(24f, 48f)
        val padY = (28f * spacing).coerceIn(20f, 38f)
        val cLeft = frameLeft + padX
        val cRight = frameRight - padX
        val cTop = frameTop + padY
        val cBot = frameBottom - padY
        val innerW = (cRight - cLeft).coerceAtLeast(980f)

        val divGap = (22f * spacing).coerceIn(14f, 30f)
        val hasWeather = state.customization.showWeatherSection

        val leftW = if (hasWeather) (innerW * 0.285f).coerceIn(330f, 540f) else (innerW * 0.34f)
        val rightW = if (hasWeather) (innerW * 0.312f).coerceIn(370f, 595f) else 0f

        val leftCol = RectF(cLeft, cTop, cLeft + leftW, cBot)
        val divider1X = leftCol.right + divGap

        val rightCard = if (hasWeather) {
            RectF(cRight - rightW, cTop, cRight, cBot)
        } else {
            RectF(cRight, cTop, cRight, cBot)
        }
        val divider2X = if (hasWeather) rightCard.left - divGap else cRight
        val centerCol = RectF(
            divider1X + divGap,
            cTop,
            (divider2X - if (hasWeather) divGap else 0f).coerceAtLeast(divider1X + divGap + 240f),
            cBot
        )

        val footerLineY = cBot - 64f
        val cardBottomDividerY = rightCard.bottom - 58f
        val sceneCx = rightCard.centerX()
        val sceneCy = rightCard.top + rightCard.height() * 0.225f
        val sceneScale = minOf(
            rightCard.width() / 295f,
            rightCard.height() / 465f
        ).coerceIn(1.02f, 1.56f)

        return SplitLayout(
            logicalW = logicalW,
            shell = shell,
            leftCol = leftCol,
            centerCol = centerCol,
            rightCard = rightCard,
            divider1X = divider1X,
            divider2X = divider2X,
            footerLineY = footerLineY,
            cardBottomDividerY = cardBottomDividerY,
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

        if (state.customization.showWeatherSection) {
            tmpPath.reset()
            tmpPath.addRoundRect(layout.rightCard, 32f, 32f, Path.Direction.CW)

            canvas.save()
            canvas.translate(offsetX, offsetY)
            canvas.scale(scale, scale)
            canvas.clipPath(tmpPath)
            WeatherAnimationEngine.drawWidgetAnimatedWeatherLayer(
                canvas = canvas,
                bounds = layout.rightCard,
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
        return (layout.sceneCx / 4f).roundToInt() * 4 + (if (state.customization.showWeatherSection) 1 else 0)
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
        @Suppress("UNUSED_PARAMETER") clockFlipProgress: Float = 1f,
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

        // 1. Outer Liquid Glass Chamber
        val shellCorner = com.example.model.WidgetCornerRadius.toLogicalRadius(
            cornerRadiusDp = state.customization.widgetCornerRadiusDp,
            logicalHeight = BASE_H,
            maxRadius = minOf(layout.shell.width(), layout.shell.height()) * 0.48f
        )
        outerPath.reset()
        outerPath.addRoundRect(layout.shell, shellCorner, shellCorner, Path.Direction.CW)

        val customBg = state.customization.backgroundTintArgb
        val isCustomBg = customBg != 0xFF0A1220.toInt()
        val topShell = if (isCustomBg) customBg else Color.rgb(255, 255, 255)
        val botShell = if (isCustomBg) HudTelemetryMetrics.lerpRgb(customBg, Color.BLACK, 0.28f) else Color.rgb(242, 246, 252)

        LiquidGlassEffects.drawLiquidGlassChamber(
            canvas = canvas,
            path = outerPath,
            bounds = layout.shell,
            baseTopColor = topShell,
            baseBottomColor = botShell,
            accentColor = state.customization.accentColorArgb,
            opacity = state.panelOpacity,
            animTimeSec = 0f,
            cornerBevelWidth = 1.6f,
            isOuterShell = true
        )

        canvas.save()
        canvas.clipPath(outerPath)
        WeatherAnimationEngine.drawAtmosphereBackdrop(
            canvas = canvas,
            bounds = layout.shell,
            effect = state.weatherEffect,
            isDay = state.isDay,
            animTimeSec = animTimeSec,
            drawStaticPart = true,
            drawAnimatedPart = false
        )

        // 2. Vertical Dividers separating the 3 columns
        drawHairlineDivider(canvas, layout.divider1X, layout.leftCol.top + 8f, layout.divider1X, layout.leftCol.bottom - 8f)
        if (state.customization.showWeatherSection) {
            drawHairlineDivider(canvas, layout.divider2X, layout.leftCol.top + 8f, layout.divider2X, layout.leftCol.bottom - 8f)
        }

        // 3. Left Column: 4 Stacked Telemetry Cards
        drawLeftTelemetryCards(canvas, layout, state, fonts, 0f)

        // 4. Center Column: Bold Clock, Gregorian Date, Lunar & Location, Sync Footer
        drawCenterClockColumn(canvas, layout, state, fonts)

        // 5. Right Column: Liquid Glass Weather Card (weather overlays clipped strictly inside card under content)
        if (state.customization.showWeatherSection) {
            drawRightWeatherCard(canvas, layout, state, fonts, animTimeSec, includeWeatherLayer, includeWeatherEffects)
        }
        canvas.restore()

        canvas.restore()
        canvas.drawFilter = prevFilter
    }

    private fun drawHairlineDivider(canvas: Canvas, x1: Float, y1: Float, x2: Float, y2: Float) {
        pStroke.reset()
        pStroke.isAntiAlias = true
        pStroke.style = Paint.Style.STROKE
        pStroke.strokeWidth = 1.5f
        pStroke.shader = MemoryManagementEngine.getOrCreateLinearGradient(
            x1, y1, x2, y2,
            intArrayOf(
                Color.argb(12, 255, 255, 255),
                Color.argb(72, 226, 236, 248),
                Color.argb(72, 226, 236, 248),
                Color.argb(12, 255, 255, 255)
            ),
            floatArrayOf(0f, 0.16f, 0.84f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawLine(x1, y1, x2, y2, pStroke)
        pStroke.shader = null
    }

    private fun drawLeftTelemetryCards(
        canvas: Canvas,
        layout: SplitLayout,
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

        val col = layout.leftCol
        val gap = 18f
        val maxCardH = (col.height() - gap * 3f) / 4f
        val cardH = min(maxCardH, (col.height() - gap * (enabledTabs.size - 1)) / enabledTabs.size.toFloat())
        val totalH = cardH * enabledTabs.size + gap * (enabledTabs.size - 1).coerceAtLeast(0)
        val startTop = col.centerY() - totalH * 0.5f

        enabledTabs.forEachIndexed { idx, tabKind ->
            val top = startTop + idx * (cardH + gap)
            val cardRect = RectF(col.left, top, col.right, top + cardH)
            when (tabKind) {
                0 -> {
                    val c = HudTelemetryMetrics.resolveBatteryColorArgb(state.batteryPercent)
                    val hi = HudTelemetryMetrics.resolveBatteryHighlightArgb(state.batteryPercent)
                    drawTelemetryCard(
                        canvas = canvas,
                        rect = cardRect,
                        label = "PIN:",
                        value = "${state.batteryPercent}%",
                        ratio = (state.batteryPercent / 100f).coerceIn(0f, 1f),
                        accent = c,
                        highlight = hi,
                        specText = if (state.isCharging) "Đang sạc" else null,
                        specColor = hi,
                        state = state,
                        fonts = fonts,
                        animTimeSec = animTimeSec
                    ) { cx, cy -> drawBatteryOutlineIcon(canvas, cx, cy, c, state.isCharging) }
                }
                1 -> {
                    val tempC = state.batteryTempC
                    val c = HudTelemetryMetrics.resolveTemperatureColorArgb(tempC)
                    val hi = HudTelemetryMetrics.resolveTemperatureHighlightArgb(tempC)
                    val tempStr = if (state.useFahrenheit) {
                        String.format(Locale.US, "%.1f°F", (tempC * 9f / 5f) + 32f)
                    } else {
                        String.format(Locale.US, "%.1f°C", tempC)
                    }
                    val thermalStatus = HudTelemetryMetrics.resolveTemperatureStatusLabel(tempC)
                    drawTelemetryCard(
                        canvas = canvas,
                        rect = cardRect,
                        label = "NHIỆT ĐỘ",
                        value = tempStr,
                        ratio = (tempC / 50f).coerceIn(0.06f, 1f),
                        accent = c,
                        highlight = hi,
                        specText = thermalStatus,
                        specColor = hi,
                        state = state,
                        fonts = fonts,
                        animTimeSec = animTimeSec
                    ) { cx, cy -> drawThermometerOutlineIcon(canvas, cx, cy, c) }
                }
                2 -> {
                    val c = Color.parseColor("#B967FF")
                    val hi = Color.parseColor("#E9B8FF")
                    val ramSpec = HudTelemetryMetrics.formatCapacityRatio(state.ramUsedGb, state.ramTotalGb)
                    drawTelemetryCard(
                        canvas = canvas,
                        rect = cardRect,
                        label = "RAM:",
                        value = "${state.ramUsedPercent}%",
                        ratio = (state.ramUsedPercent / 100f).coerceIn(0f, 1f),
                        accent = c,
                        highlight = hi,
                        specText = ramSpec,
                        specColor = Color.parseColor("#F4E5FF"),
                        state = state,
                        fonts = fonts,
                        animTimeSec = animTimeSec
                    ) { cx, cy -> drawCpuOutlineIcon(canvas, cx, cy, c) }
                }
                3 -> {
                    val c = Color.parseColor("#24CEFF")
                    val hi = Color.parseColor("#9EF0FF")
                    val storageSpec = HudTelemetryMetrics.formatCapacityRatio(state.storageUsedGb, state.storageTotalGb)
                    drawTelemetryCard(
                        canvas = canvas,
                        rect = cardRect,
                        label = "BỘ NHỚ:",
                        value = "${state.storageUsedPercent}%",
                        ratio = (state.storageUsedPercent / 100f).coerceIn(0f, 1f),
                        accent = c,
                        highlight = hi,
                        specText = storageSpec,
                        specColor = Color.parseColor("#DCF9FF"),
                        state = state,
                        fonts = fonts,
                        animTimeSec = animTimeSec
                    ) { cx, cy -> drawStorageOutlineIcon(canvas, cx, cy, c) }
                }
            }
        }
    }

    private inline fun drawTelemetryCard(
        canvas: Canvas,
        rect: RectF,
        label: String,
        value: String,
        ratio: Float,
        accent: Int,
        highlight: Int,
        specText: String?,
        specColor: Int,
        state: HudTelemetryState,
        fonts: HudFonts,
        animTimeSec: Float,
        drawIcon: (cx: Float, cy: Float) -> Unit
    ) {
        val radius = 22f
        val glass = 0.85f

        // Subtle dark translucent inner glass panel
        val panelAlpha = (72 + state.panelOpacity * 86f).roundToInt().coerceIn(58, 148)
        pFill.reset()
        pFill.isAntiAlias = true
        pFill.style = Paint.Style.FILL
        pFill.shader = MemoryManagementEngine.getOrCreateLinearGradient(
            rect.left, rect.top, rect.right, rect.bottom,
            intArrayOf(
                Color.argb(panelAlpha, 44, 54, 70),
                Color.argb((panelAlpha * 0.92f).roundToInt(), 28, 37, 50)
            ),
            null,
            Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(rect, radius, radius, pFill)
        pFill.shader = null

        LiquidGlassEffects.drawGlassTileSurface(
            canvas = canvas,
            rect = rect,
            cornerRadius = radius,
            animTimeSec = animTimeSec
        )

        // Icon on left
        val iconCx = rect.left + 44f
        val iconCy = rect.centerY()
        drawIcon(iconCx, iconCy)

        // Top row text: Label (left) + Numeric Value (right)
        val hasSpec = !specText.isNullOrBlank()
        val contentLeft = rect.left + 84f
        val contentRight = rect.right - 22f
        val contentWidth = (contentRight - contentLeft).coerceAtLeast(100f)
        val fontScale = state.customization.fontScale.coerceIn(0.85f, 1.15f)
        val topBaseline = rect.top + rect.height() * if (hasSpec) 0.34f else 0.44f

        pText.reset()
        pText.flags = CRISP_TEXT_FLAGS
        pText.color = Color.parseColor("#E8EEF6")
        pText.textSize = ((if (hasSpec) 20.5f else 22f) * fontScale).coerceIn(17f, 26f)
        pText.typeface = fonts.vietnam
        pText.textAlign = Paint.Align.LEFT
        pText.setShadowLayer(3f, 0f, 1f, Color.argb(120, 0, 0, 0))
        canvas.drawText(label, contentLeft, topBaseline, pText)

        pText.color = Color.WHITE
        pText.textSize = ((if (hasSpec) 23.5f else 25f) * fontScale).coerceIn(19f, 29f)
        pText.typeface = fonts.chakra
        pText.textAlign = Paint.Align.RIGHT
        canvas.drawText(value, contentRight, topBaseline, pText)
        pText.clearShadowLayer()

        // Progress bar
        val barH = if (hasSpec) 11.5f else 14f
        val barR = barH * 0.5f
        val barTop = rect.top + rect.height() * if (hasSpec) 0.485f else 0.64f
        val trackRect = RectF(contentLeft, barTop, contentRight, barTop + barH)

        pFill.reset()
        pFill.isAntiAlias = true
        pFill.style = Paint.Style.FILL
        pFill.color = Color.argb(128, 12, 18, 28)
        canvas.drawRoundRect(trackRect, barR, barR, pFill)

        val fillW = (trackRect.width() * ratio.coerceIn(0.05f, 1f)).coerceAtLeast(barH * 1.1f)
        val fillRect = RectF(trackRect.left, trackRect.top, trackRect.left + fillW, trackRect.bottom)

        com.example.graphics.StaticGlassRenderer.drawSoftGlowFillRoundRect(
            canvas = canvas,
            rect = fillRect,
            cornerRadius = barR,
            color = HudTelemetryMetrics.withAlpha(accent, (135 * glass).roundToInt()),
            paint = pGlow,
            blurRadiusPx = 8f
        )

        pFill.reset()
        pFill.isAntiAlias = true
        pFill.style = Paint.Style.FILL
        pFill.shader = MemoryManagementEngine.getOrCreateLinearGradient(
            fillRect.left, fillRect.top, fillRect.right, fillRect.bottom,
            intArrayOf(accent, highlight),
            null,
            Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(fillRect, barR, barR, pFill)
        pFill.shader = null

        // Secondary spec badge (e.g. Mát/Ấm/Nóng, RAM used/total, Storage used/total, Đang sạc)
        if (!specText.isNullOrBlank()) {
            pText.reset()
            pText.flags = CRISP_TEXT_FLAGS
            pText.color = specColor
            pText.textSize = (18.5f * fontScale).coerceIn(15.5f, 22f)
            pText.typeface = fonts.chakra
            pText.textAlign = Paint.Align.CENTER
            val maxTextW = (contentWidth - 22f).coerceAtLeast(48f)
            val measuredSpecW = pText.measureText(specText)
            if (measuredSpecW > maxTextW && measuredSpecW > 0f) {
                pText.textSize *= (maxTextW / measuredSpecW)
            }
            val pillW = (pText.measureText(specText) + 22f).coerceAtMost(contentWidth)
            val pillH = (rect.height() * 0.19f).coerceIn(22f, 27f)
            val pillCy = rect.top + rect.height() * 0.785f
            tmpRect.set(
                contentLeft,
                pillCy - pillH * 0.5f,
                contentLeft + pillW,
                pillCy + pillH * 0.5f
            )

            pFill.reset()
            pFill.isAntiAlias = true
            pFill.style = Paint.Style.FILL
            pFill.color = HudTelemetryMetrics.withAlpha(accent, 34)
            canvas.drawRoundRect(tmpRect, pillH * 0.5f, pillH * 0.5f, pFill)

            pStroke.reset()
            pStroke.isAntiAlias = true
            pStroke.style = Paint.Style.STROKE
            pStroke.strokeWidth = 1.0f
            pStroke.color = HudTelemetryMetrics.withAlpha(highlight, 95)
            canvas.drawRoundRect(tmpRect, pillH * 0.5f, pillH * 0.5f, pStroke)

            val fmSpec = pText.fontMetrics
            val specBaseline = pillCy - (fmSpec.ascent + fmSpec.descent) * 0.5f
            pText.setShadowLayer(2.5f, 0f, 1f, Color.argb(145, 0, 0, 0))
            canvas.drawText(specText, tmpRect.centerX(), specBaseline, pText)
            pText.clearShadowLayer()
        }
    }

    private fun drawCenterClockColumn(
        canvas: Canvas,
        layout: SplitLayout,
        state: HudTelemetryState,
        fonts: HudFonts
    ) {
        val col = layout.centerCol
        val cx = col.centerX()
        val fontScale = state.customization.fontScale.coerceIn(0.85f, 1.15f)
        val availW = (col.width() - 18f).coerceAtLeast(220f)

        val hourStr = state.hourText.padStart(2, '0').take(2)
        val minStr = state.minuteText.padStart(2, '0').take(2)
        val timeText = if (state.customization.showSeconds) {
            "$hourStr:$minStr:${state.second.toString().padStart(2, '0')}"
        } else {
            "$hourStr:$minStr"
        }

        // Main bold clock centered in upper ~75% of center column
        val upperCenterY = (col.top + layout.footerLineY) * 0.5f - 18f
        pText.reset()
        pText.flags = CRISP_TEXT_FLAGS
        pText.color = Color.WHITE
        pText.textSize = (if (state.customization.showSeconds) 120f else 156f) * fontScale
        pText.typeface = fonts.chakra
        pText.textAlign = Paint.Align.CENTER
        pText.letterSpacing = -0.02f
        val timeW = pText.measureText(timeText)
        if (timeW > availW && timeW > 0f) {
            pText.textSize *= (availW / timeW)
        }
        pText.setShadowLayer(12f, 0f, 4f, Color.argb(120, 0, 0, 0))
        val clockBaseline = upperCenterY - 10f
        canvas.drawText(timeText, cx, clockBaseline, pText)

        // Gregorian date line
        pText.reset()
        pText.flags = CRISP_TEXT_FLAGS
        pText.color = Color.parseColor("#F1F5F9")
        pText.textSize = 40f * fontScale
        pText.typeface = fonts.chakra
        pText.textAlign = Paint.Align.CENTER
        val dateW = pText.measureText(state.gregorianDateText)
        if (dateW > availW && dateW > 0f) {
            pText.textSize *= (availW / dateW)
        }
        pText.setShadowLayer(4f, 0f, 1.5f, Color.argb(110, 0, 0, 0))
        val dateBaseline = clockBaseline + 78f
        canvas.drawText(state.gregorianDateText, cx, dateBaseline, pText)

        // Lunar date + location pin line
        val prefix = if (state.customization.showLunarDate) "${state.lunarDateText}  •  " else ""
        pText.reset()
        pText.flags = CRISP_TEXT_FLAGS
        pText.color = Color.parseColor("#CBD5E1")
        pText.textSize = 28f * fontScale
        pText.typeface = fonts.vietnam
        pText.textAlign = Paint.Align.LEFT
        pText.setShadowLayer(3f, 0f, 1f, Color.argb(105, 0, 0, 0))

        val pinW = 20f * fontScale
        val pinGap = 8f
        val fullSubW = pText.measureText(prefix) + pinW + pinGap + pText.measureText(state.locationName)
        if (fullSubW > availW && fullSubW > 0f) {
            pText.textSize *= (availW / fullSubW)
        }
        val prefixW = pText.measureText(prefix)
        val cityW = pText.measureText(state.locationName)
        val totalLineW = prefixW + pinW + pinGap + cityW
        val lineStartX = cx - totalLineW * 0.5f
        val subBaseline = dateBaseline + 54f

        if (prefix.isNotEmpty()) {
            canvas.drawText(prefix, lineStartX, subBaseline, pText)
        }
        val pinCx = lineStartX + prefixW + pinW * 0.5f
        val pinCy = subBaseline - pText.textSize * 0.34f
        drawSimplePinIcon(canvas, pinCx, pinCy, pinW * 0.44f, Color.parseColor("#E2E8F0"))
        canvas.drawText(state.locationName, lineStartX + prefixW + pinW + pinGap, subBaseline, pText)
        pText.clearShadowLayer()

        // Horizontal hairline divider above footer
        drawHairlineDivider(canvas, col.left + 12f, layout.footerLineY, col.right - 12f, layout.footerLineY)

        // Bottom refresh status strip
        val statusLabel = when {
            state.isWeatherLoading -> "Đang đồng bộ dữ liệu..."
            state.weatherUpdatedAtMillis > 0L -> {
                val timeStr = timeFmtThreadLocal.get()!!.format(Date(state.weatherUpdatedAtMillis))
                "Cập nhật lúc $timeStr • Đã đồng bộ"
            }
            else -> "Chạm để đồng bộ dữ liệu"
        }
        pText.reset()
        pText.flags = CRISP_TEXT_FLAGS
        pText.color = Color.parseColor("#CBD5E1")
        pText.textSize = (24.5f * fontScale).coerceIn(19f, 29f)
        pText.typeface = fonts.vietnam
        pText.textAlign = Paint.Align.LEFT
        pText.setShadowLayer(3f, 0f, 1f, Color.argb(100, 0, 0, 0))
        val iconR = 11f
        val iconGap = 12f
        val maxSyncW = availW - iconR * 2f - iconGap
        val syncTextW = pText.measureText(statusLabel)
        if (syncTextW > maxSyncW && syncTextW > 0f) {
            pText.textSize *= (maxSyncW / syncTextW)
        }
        val totalSyncW = iconR * 2f + iconGap + pText.measureText(statusLabel)
        val syncLeft = cx - totalSyncW * 0.5f
        val syncCy = (layout.footerLineY + col.bottom) * 0.5f + 4f
        drawRefreshGlyph(canvas, syncLeft + iconR, syncCy, iconR, Color.parseColor("#CBD5E1"))
        val fmSync = pText.fontMetrics
        val syncBaseline = syncCy - (fmSync.ascent + fmSync.descent) * 0.5f
        canvas.drawText(statusLabel, syncLeft + iconR * 2f + iconGap, syncBaseline, pText)
        pText.clearShadowLayer()
    }

    private fun drawRightWeatherCard(
        canvas: Canvas,
        layout: SplitLayout,
        state: HudTelemetryState,
        fonts: HudFonts,
        animTimeSec: Float,
        includeWeatherScene: Boolean,
        includeWeatherEffects: Boolean
    ) {
        val card = layout.rightCard
        val radius = 32f
        val glass = 0.85f

        // Subtle inner card backing + Liquid Glass rim
        val cardAlpha = (56 + state.panelOpacity * 72f).roundToInt().coerceIn(44, 126)
        pFill.reset()
        pFill.isAntiAlias = true
        pFill.style = Paint.Style.FILL
        pFill.shader = MemoryManagementEngine.getOrCreateLinearGradient(
            card.left, card.top, card.left, card.bottom,
            intArrayOf(
                Color.argb(cardAlpha, 52, 66, 86),
                Color.argb((cardAlpha * 0.90f).roundToInt(), 30, 40, 56)
            ),
            null,
            Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(card, radius, radius, pFill)
        pFill.shader = null

        LiquidGlassEffects.drawGlassTileSurface(
            canvas = canvas,
            rect = card,
            cornerRadius = radius,
            animTimeSec = 0f
        )

        // Weather atmosphere & particles clipped strictly to the weather card, drawn under icon & text
        if (includeWeatherEffects && includeWeatherScene) {
            tmpPath.reset()
            tmpPath.addRoundRect(card, radius, radius, Path.Direction.CW)
            canvas.save()
            canvas.clipPath(tmpPath)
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

        // Weather hero scene inside top of card
        if (includeWeatherScene) {
            tmpPath.reset()
            tmpPath.addRoundRect(card, radius, radius, Path.Direction.CW)
            canvas.save()
            canvas.clipPath(tmpPath)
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
            canvas.restore()
        }

        val cx = card.centerX()
        val fontScale = state.customization.fontScale.coerceIn(0.85f, 1.15f)
        val cardAvailW = (card.width() - 30f).coerceAtLeast(220f)

        // Big Temperature ("30°")
        val tempText = state.currentTempC?.let { "${formatTemp(it, state.useFahrenheit)}°" } ?: "--°"
        pText.reset()
        pText.flags = CRISP_TEXT_FLAGS
        pText.color = Color.WHITE
        pText.textSize = (118f * fontScale).coerceIn(88f, 134f)
        pText.typeface = fonts.chakra
        pText.textAlign = Paint.Align.CENTER
        pText.setShadowLayer(8f, 0f, 3f, Color.argb(120, 0, 0, 0))
        val tempBaseline = card.top + card.height() * 0.56f
        canvas.drawText(tempText, cx, tempBaseline, pText)

        // "Cần Thơ • Có mây rải rác"
        val condLine = "${state.locationName} • ${state.weatherConditionLabel}"
        pText.reset()
        pText.flags = CRISP_TEXT_FLAGS
        pText.color = Color.parseColor("#E2E8F0")
        pText.textSize = (28f * fontScale).coerceIn(21f, 32f)
        pText.typeface = fonts.vietnam
        pText.textAlign = Paint.Align.CENTER
        val condW = pText.measureText(condLine)
        if (condW > cardAvailW && condW > 0f) {
            pText.textSize *= (cardAvailW / condW)
        }
        pText.setShadowLayer(3f, 0f, 1f, Color.argb(105, 0, 0, 0))
        val condBaseline = tempBaseline + 48f
        canvas.drawText(condLine, cx, condBaseline, pText)

        // Two solid red/green pills ("↑ 31°" and "↓ 25°")
        val hiText = state.highTempC?.let { "↑ ${formatTemp(it, state.useFahrenheit)}°" } ?: "↑ --"
        val loText = state.lowTempC?.let { "↓ ${formatTemp(it, state.useFahrenheit)}°" } ?: "↓ --"
        val pillH = 46f
        val pillGap = 16f
        val pillW = min(148f, (cardAvailW - pillGap) * 0.48f)
        val pillTop = (condBaseline + 26f).coerceAtMost(layout.cardBottomDividerY - pillH - 18f)
        val hiRect = RectF(cx - pillGap * 0.5f - pillW, pillTop, cx - pillGap * 0.5f, pillTop + pillH)
        val loRect = RectF(cx + pillGap * 0.5f, pillTop, cx + pillGap * 0.5f + pillW, pillTop + pillH)

        drawHiLoSolidPill(canvas, hiRect, hiText, Color.parseColor("#F25C54"), Color.parseColor("#E03E3E"), fonts)
        drawHiLoSolidPill(canvas, loRect, loText, Color.parseColor("#34D37B"), Color.parseColor("#1FA85B"), fonts)

        // Horizontal divider + bottom weather secondary metrics row
        drawHairlineDivider(canvas, card.left + 16f, layout.cardBottomDividerY, card.right - 16f, layout.cardBottomDividerY)

        LiquidGlassEffects.drawWeatherSecondaryMetricsRow(
            canvas = canvas,
            centerX = cx,
            centerY = (layout.cardBottomDividerY + card.bottom) * 0.5f + 1f,
            maxWidth = card.width() - 28f,
            baseTextSize = (24.5f * fontScale).coerceIn(18f, 28f),
            state = state,
            typeface = fonts.vietnam
        )
    }

    private fun drawHiLoSolidPill(
        canvas: Canvas,
        rect: RectF,
        text: String,
        topColor: Int,
        bottomColor: Int,
        fonts: HudFonts
    ) {
        val r = rect.height() * 0.5f
        com.example.graphics.StaticGlassRenderer.drawSoftGlowFillRoundRect(
            canvas = canvas,
            rect = rect,
            cornerRadius = r,
            color = HudTelemetryMetrics.withAlpha(topColor, 80),
            paint = pGlow,
            blurRadiusPx = 5f
        )

        pFill.reset()
        pFill.isAntiAlias = true
        pFill.style = Paint.Style.FILL
        pFill.shader = MemoryManagementEngine.getOrCreateTwoColorLinearGradient(
            rect.left, rect.top, rect.left, rect.bottom,
            topColor, bottomColor, Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(rect, r, r, pFill)
        pFill.shader = null

        pText.reset()
        pText.flags = CRISP_TEXT_FLAGS
        pText.color = Color.WHITE
        pText.textSize = 27f
        pText.typeface = fonts.chakra
        pText.textAlign = Paint.Align.CENTER
        pText.setShadowLayer(2f, 0f, 1f, Color.argb(90, 0, 0, 0))
        val fm = pText.fontMetrics
        val baseline = rect.centerY() - (fm.ascent + fm.descent) * 0.5f
        canvas.drawText(text, rect.centerX(), baseline, pText)
        pText.clearShadowLayer()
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
        canvas.drawCircle(cx, cy + 10f, 7.5f, pStroke)

        pFill.reset()
        pFill.isAntiAlias = true
        pFill.color = color
        canvas.drawCircle(cx, cy + 10f, 4.2f, pFill)
        canvas.drawRect(cx - 1.8f, cy - 6f, cx + 1.8f, cy + 7f, pFill)
        pStroke.clearShadowLayer()
    }

    private fun drawCpuOutlineIcon(canvas: Canvas, cx: Float, cy: Float, color: Int) {
        val half = 11.5f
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
        canvas.drawRoundRect(tmpRect, 3.8f, 3.8f, pStroke)
        tmpRect2.set(cx - 4.5f, cy - 4.5f, cx + 4.5f, cy + 4.5f)
        canvas.drawRoundRect(tmpRect2, 1.8f, 1.8f, pStroke)
        pStroke.clearShadowLayer()
    }

    private fun drawStorageOutlineIcon(canvas: Canvas, cx: Float, cy: Float, color: Int) {
        val w = 30f
        val h = 19f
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
        pStroke.strokeWidth = 2.5f
        pStroke.strokeJoin = Paint.Join.ROUND
        pStroke.color = color
        pStroke.setShadowLayer(6f, 0f, 0f, HudTelemetryMetrics.withAlpha(color, 175))
        canvas.drawPath(tmpPath, pStroke)
        canvas.drawLine(cx - w * 0.45f, cy + 1.5f, cx + w * 0.45f, cy + 1.5f, pStroke)
        pFill.reset()
        pFill.isAntiAlias = true
        pFill.color = color
        canvas.drawCircle(cx - 5.5f, cy + 5.5f, 1.8f, pFill)
        canvas.drawCircle(cx + 5.5f, cy + 5.5f, 1.8f, pFill)
        pStroke.clearShadowLayer()
    }

    private fun drawSimplePinIcon(canvas: Canvas, cx: Float, cy: Float, r: Float, color: Int) {
        tmpPath.reset()
        tmpPath.moveTo(cx, cy + r * 1.25f)
        tmpPath.cubicTo(cx - r * 0.85f, cy + r * 0.35f, cx - r, cy - r * 0.1f, cx - r, cy - r * 0.35f)
        tmpPath.arcTo(RectF(cx - r, cy - r * 1.35f, cx + r, cy + r * 0.65f), 180f, 180f, false)
        tmpPath.cubicTo(cx + r, cy - r * 0.1f, cx + r * 0.85f, cy + r * 0.35f, cx, cy + r * 1.25f)
        tmpPath.close()

        pFill.reset()
        pFill.isAntiAlias = true
        pFill.style = Paint.Style.FILL
        pFill.color = color
        canvas.drawPath(tmpPath, pFill)
        pFill.color = Color.argb(190, 24, 34, 48)
        canvas.drawCircle(cx, cy - r * 0.35f, r * 0.36f, pFill)
    }

    private fun drawRefreshGlyph(canvas: Canvas, cx: Float, cy: Float, r: Float, color: Int) {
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

    private fun formatTemp(tempC: Int, useFahrenheit: Boolean): String {
        return if (useFahrenheit) ((tempC * 9f / 5f) + 32f).roundToInt().toString() else tempC.toString()
    }
}
