package com.example.widget

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import com.example.graphics.MemoryManagementEngine
import com.example.graphics.StaticGlassRenderer
import com.example.model.HudTelemetryState
import com.example.model.WindSpeedUnit
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Facade delegating crystal-clear 3D Liquid Glass rendering to the Lightweight Liquid Engine
 * ([StaticGlassRenderer] + [MemoryManagementEngine]).
 *
 * Uses ZERO BlurMaskFilter / real-time Gaussian blur and caches all LinearGradient/RadialGradient
 * shaders via [MemoryManagementEngine] to eliminate per-frame allocations while preserving
 * the exact MagicOS clear-glass visual geometry, bevel depth, and catchlights.
 */
object LiquidGlassEffects {

    private val STOPS_EVEN_3 = StaticGlassRenderer.Tokens.STOPS_EVEN_3
    private val STOPS_TILE_RIM_4 = StaticGlassRenderer.Tokens.STOPS_TILE_RIM_4
    private val STOPS_DIGIT_RIM_4 = StaticGlassRenderer.Tokens.STOPS_DIGIT_RIM_4
    private val STOPS_DOT_4 = StaticGlassRenderer.Tokens.STOPS_DOT_4

    fun drawLiquidGlassChamber(
        canvas: Canvas,
        path: Path,
        bounds: RectF,
        baseTopColor: Int,
        baseBottomColor: Int,
        accentColor: Int,
        opacity: Float,
        animTimeSec: Float,
        cornerBevelWidth: Float = 1.25f,
        isOuterShell: Boolean = false
    ) {
        StaticGlassRenderer.drawGlassSlab(
            canvas = canvas,
            path = path,
            bounds = bounds,
            baseTopColor = baseTopColor,
            baseBottomColor = baseBottomColor,
            opacity = opacity,
            cornerBevelWidth = cornerBevelWidth,
            isOuterShell = isOuterShell
        )
    }

    fun drawGlassTileSurface(
        canvas: Canvas,
        rect: RectF,
        cornerRadius: Float,
        animTimeSec: Float
    ) {
        StaticGlassRenderer.drawGlassTile(
            canvas = canvas,
            rect = rect,
            cornerRadius = cornerRadius
        )
    }

    /**
     * Renders a flip-clock digit Path as crystal-clear 3D Liquid Glass using cached shaders
     * and zero blur filters.
     */
    fun drawLiquidGlassDigit(
        canvas: Canvas,
        digitPath: Path,
        tileRect: RectF,
        panelOpacity: Float,
        animTimeSec: Float
    ) {
        val scratch = MemoryManagementEngine.acquireScratch()
        val fillPaint = scratch.fillPaint
        val borderPaint = scratch.strokePaint
        val digitBounds = scratch.rectA
        val tempRect = scratch.rectB

        val tint = panelOpacity.coerceIn(0.0f, 1.0f)
        digitPath.computeBounds(digitBounds, true)
        if (digitBounds.isEmpty) return

        // Layer 1 — Subtle elevation shadow behind the glass digit
        canvas.save()
        canvas.translate(0f, 2.5f)
        fillPaint.reset()
        fillPaint.isAntiAlias = true
        fillPaint.style = Paint.Style.FILL
        fillPaint.color = Color.argb(68, 0, 0, 0)
        canvas.drawPath(digitPath, fillPaint)
        canvas.restore()

        // Layer 2 — Clean sculpted clear-glass interior fill
        val topAlpha = (62 + tint * 34f).roundToInt().coerceIn(52, 108)
        val midAlpha = (18 + tint * 18f).roundToInt().coerceIn(14, 46)
        val botAlpha = (48 + tint * 28f).roundToInt().coerceIn(38, 88)
        fillPaint.reset()
        fillPaint.isAntiAlias = true
        fillPaint.style = Paint.Style.FILL
        fillPaint.shader = MemoryManagementEngine.getOrCreateLinearGradient(
            digitBounds.left, digitBounds.top, digitBounds.right, digitBounds.bottom,
            intArrayOf(
                Color.argb(topAlpha, 255, 255, 255),
                Color.argb(midAlpha, 238, 245, 255),
                Color.argb(botAlpha, 255, 255, 255)
            ),
            STOPS_EVEN_3
        )
        canvas.drawPath(digitPath, fillPaint)
        fillPaint.shader = null

        // Layers 3 & 4 — Inner curved highlight + bottom caustic bounce
        canvas.save()
        canvas.clipPath(digitPath)
        val topGlossH = digitBounds.height() * 0.34f
        fillPaint.shader = MemoryManagementEngine.getOrCreateTwoColorLinearGradient(
            digitBounds.left, digitBounds.top,
            digitBounds.left, digitBounds.top + topGlossH,
            Color.argb(92, 255, 255, 255),
            Color.TRANSPARENT
        )
        tempRect.set(digitBounds.left, digitBounds.top, digitBounds.right, digitBounds.top + topGlossH)
        canvas.drawRect(tempRect, fillPaint)
        fillPaint.shader = null

        borderPaint.reset()
        borderPaint.isAntiAlias = true
        borderPaint.style = Paint.Style.STROKE
        borderPaint.strokeWidth = 3.2f
        borderPaint.shader = MemoryManagementEngine.getOrCreateLinearGradient(
            digitBounds.left, digitBounds.top, digitBounds.left, digitBounds.bottom,
            intArrayOf(
                Color.argb(128, 255, 255, 255),
                Color.argb(24, 210, 228, 250),
                Color.argb(110, 255, 255, 255)
            ),
            STOPS_EVEN_3
        )
        canvas.drawPath(digitPath, borderPaint)
        canvas.restore()

        // Layer 5 — Crisp beveled white outer rim
        borderPaint.reset()
        borderPaint.isAntiAlias = true
        borderPaint.style = Paint.Style.STROKE
        borderPaint.strokeWidth = 1.9f
        borderPaint.shader = MemoryManagementEngine.getOrCreateLinearGradient(
            digitBounds.left, digitBounds.top, digitBounds.right, digitBounds.bottom,
            intArrayOf(
                Color.argb(215, 255, 255, 255),
                Color.argb(115, 232, 242, 255),
                Color.argb(85, 210, 224, 242),
                Color.argb(190, 255, 255, 255)
            ),
            STOPS_DIGIT_RIM_4
        )
        canvas.drawPath(digitPath, borderPaint)
        borderPaint.shader = null
    }

    /**
     * Renders a crystal-clear 3D Liquid Glass sphere (used for the flip-clock colon dots).
     */
    fun drawLiquidGlassColonDot(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        radius: Float
    ) {
        val scratch = MemoryManagementEngine.acquireScratch()
        val fillPaint = scratch.fillPaint
        val borderPaint = scratch.strokePaint

        fillPaint.reset()
        fillPaint.isAntiAlias = true
        fillPaint.shader = null
        fillPaint.style = Paint.Style.FILL
        fillPaint.color = Color.argb(66, 0, 0, 0)
        canvas.drawCircle(cx, cy + 2f, radius * 1.05f, fillPaint)

        fillPaint.shader = MemoryManagementEngine.getOrCreateRadialGradient(
            cx - radius * 0.34f,
            cy - radius * 0.36f,
            radius * 1.4f,
            intArrayOf(
                Color.argb(215, 255, 255, 255),
                Color.argb(64, 225, 238, 255),
                Color.argb(38, 12, 20, 34),
                Color.argb(150, 245, 248, 255)
            ),
            STOPS_DOT_4
        )
        canvas.drawCircle(cx, cy, radius, fillPaint)
        fillPaint.shader = null

        fillPaint.color = Color.argb(235, 255, 255, 255)
        canvas.drawCircle(cx - radius * 0.32f, cy - radius * 0.34f, (radius * 0.24f).coerceAtLeast(1.4f), fillPaint)

        borderPaint.reset()
        borderPaint.isAntiAlias = true
        borderPaint.style = Paint.Style.STROKE
        borderPaint.strokeWidth = 1.4f
        borderPaint.color = Color.argb(165, 255, 255, 255)
        canvas.drawCircle(cx, cy, radius, borderPaint)
    }

    fun drawLiquidGlassNeonPill(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        width: Float,
        height: Float,
        accentColor: Int,
        highlightColor: Int,
        animTimeSec: Float
    ) {
        val scratch = MemoryManagementEngine.acquireScratch()
        val fillPaint = scratch.fillPaint
        val borderPaint = scratch.strokePaint
        val tempRect = scratch.rectA
        val workPath = scratch.workPath

        val halfW = width * 0.5f
        val halfH = height * 0.5f
        val left = cx - halfW
        val top = cy - halfH
        val right = cx + halfW
        val bottom = cy + halfH
        val radius = halfH
        tempRect.set(left, top, right, bottom)

        fillPaint.reset()
        fillPaint.isAntiAlias = true
        fillPaint.shader = null
        fillPaint.style = Paint.Style.FILL
        fillPaint.color = Color.argb(56, 0, 0, 0)
        tempRect.offset(0f, 2f)
        canvas.drawRoundRect(tempRect, radius, radius, fillPaint)
        tempRect.offset(0f, -2f)

        fillPaint.shader = MemoryManagementEngine.getOrCreateLinearGradient(
            left, top, left, bottom,
            intArrayOf(
                StaticGlassRenderer.withAlpha(highlightColor, 48),
                StaticGlassRenderer.withAlpha(accentColor, 16),
                StaticGlassRenderer.withAlpha(accentColor, 42)
            ),
            STOPS_EVEN_3
        )
        canvas.drawRoundRect(tempRect, radius, radius, fillPaint)

        workPath.reset()
        workPath.addRoundRect(tempRect, radius, radius, Path.Direction.CW)
        canvas.save()
        canvas.clipPath(workPath)
        fillPaint.shader = MemoryManagementEngine.getOrCreateTwoColorLinearGradient(
            left, top, left, top + height * 0.44f,
            Color.argb(88, 255, 255, 255),
            Color.TRANSPARENT
        )
        canvas.drawRect(left, top, right, top + height * 0.44f, fillPaint)
        canvas.restore()
        fillPaint.shader = null

        borderPaint.reset()
        borderPaint.isAntiAlias = true
        borderPaint.style = Paint.Style.STROKE
        borderPaint.strokeWidth = 2.0f
        borderPaint.shader = MemoryManagementEngine.getOrCreateLinearGradient(
            left, top, right, bottom,
            intArrayOf(
                StaticGlassRenderer.withAlpha(Color.WHITE, 235),
                StaticGlassRenderer.withAlpha(highlightColor, 240),
                StaticGlassRenderer.withAlpha(accentColor, 225),
                StaticGlassRenderer.withAlpha(highlightColor, 240)
            ),
            STOPS_TILE_RIM_4
        )
        canvas.drawRoundRect(tempRect, radius, radius, borderPaint)
        borderPaint.shader = null
    }

    fun drawWeatherSecondaryMetricsRow(
        canvas: Canvas,
        centerX: Float,
        centerY: Float,
        maxWidth: Float,
        baseTextSize: Float,
        state: HudTelemetryState,
        typeface: Typeface,
        alignRight: Boolean = false,
        rightX: Float = centerX
    ) {
        val scratch = MemoryManagementEngine.acquireScratch()
        val metricTextPaint = scratch.fillPaint
        val metricStrokePaint = scratch.strokePaint
        val metricTextBounds = scratch.boundsRect
        val metricDropPath = scratch.workPath
        val metricDropArcRect = scratch.rectA

        val windText = formatCompactWindSpeed(state.windSpeedKmh, state.windSpeedUnit)
        val humidityText = state.humidityPercent?.let { "$it%" } ?: "--%"
        val uvText = state.uvIndex?.let { "UV ${it.roundToInt()}" } ?: "UV --"
        val dotChar = "•"

        val shadowColor = Color.argb(115, 0, 0, 0)
        val textColor = Color.argb(236, 232, 240, 250)
        val dotColor = Color.argb(185, 208, 222, 240)

        fun configureTextPaint(ts: Float, color: Int) {
            metricTextPaint.reset()
            metricTextPaint.flags = Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG or Paint.LINEAR_TEXT_FLAG
            metricTextPaint.color = color
            metricTextPaint.textSize = ts
            metricTextPaint.typeface = typeface
            metricTextPaint.setShadowLayer(3f, 0f, 1f, shadowColor)
        }

        data class RowMetrics(
            val ts: Float,
            val windIconW: Float,
            val windIconH: Float,
            val dropIconW: Float,
            val dropIconH: Float,
            val iconTextGap: Float,
            val dotGap: Float,
            val dotW: Float,
            val windW: Float,
            val humW: Float,
            val uvW: Float,
            val totalW: Float
        )

        fun measure(ts: Float): RowMetrics {
            configureTextPaint(ts * 0.92f, dotColor)
            val dotW = metricTextPaint.measureText(dotChar)
            configureTextPaint(ts, textColor)
            val windIconW = ts * 1.14f
            val windIconH = ts * 0.88f
            val dropIconW = ts * 0.62f
            val dropIconH = ts * 0.84f
            val iconTextGap = ts * 0.25f
            val dotGap = ts * 0.36f
            val windW = metricTextPaint.measureText(windText)
            val humW = metricTextPaint.measureText(humidityText)
            val uvW = metricTextPaint.measureText(uvText)
            val totalW = windIconW + iconTextGap + windW +
                dotGap + dotW + dotGap +
                dropIconW + iconTextGap + humW +
                dotGap + dotW + dotGap +
                uvW
            return RowMetrics(
                ts = ts,
                windIconW = windIconW,
                windIconH = windIconH,
                dropIconW = dropIconW,
                dropIconH = dropIconH,
                iconTextGap = iconTextGap,
                dotGap = dotGap,
                dotW = dotW,
                windW = windW,
                humW = humW,
                uvW = uvW,
                totalW = totalW
            )
        }

        var rm = measure(baseTextSize)
        if (maxWidth > 40f && rm.totalW > maxWidth) {
            val shrink = (maxWidth / rm.totalW).coerceIn(0.62f, 1f)
            rm = measure(baseTextSize * shrink)
        }

        val fm = metricTextPaint.fontMetrics
        val baseline = centerY - (fm.ascent + fm.descent) * 0.5f
        metricTextPaint.getTextBounds("78%", 0, 3, metricTextBounds)
        val visualIconCy = baseline + (metricTextBounds.top + metricTextBounds.bottom) * 0.5f

        var cursorX = if (alignRight) rightX - rm.totalW else centerX - rm.totalW * 0.5f

        drawWindVectorIcon(
            canvas = canvas,
            left = cursorX,
            centerY = visualIconCy,
            width = rm.windIconW,
            height = rm.windIconH,
            color = textColor,
            shadowColor = shadowColor,
            strokePaint = metricStrokePaint,
            arcRect = metricDropArcRect
        )
        cursorX += rm.windIconW + rm.iconTextGap
        canvas.drawText(windText, cursorX, baseline, metricTextPaint)
        cursorX += rm.windW + rm.dotGap

        configureTextPaint(rm.ts * 0.92f, dotColor)
        canvas.drawText(dotChar, cursorX, baseline, metricTextPaint)
        cursorX += rm.dotW + rm.dotGap

        drawDropletVectorIcon(
            canvas = canvas,
            centerX = cursorX + rm.dropIconW * 0.5f,
            centerY = visualIconCy,
            width = rm.dropIconW,
            height = rm.dropIconH,
            shadowColor = shadowColor,
            fillPaint = metricTextPaint,
            strokePaint = metricStrokePaint,
            dropPath = metricDropPath,
            arcRect = metricDropArcRect
        )
        cursorX += rm.dropIconW + rm.iconTextGap
        configureTextPaint(rm.ts, textColor)
        canvas.drawText(humidityText, cursorX, baseline, metricTextPaint)
        cursorX += rm.humW + rm.dotGap

        configureTextPaint(rm.ts * 0.92f, dotColor)
        canvas.drawText(dotChar, cursorX, baseline, metricTextPaint)
        cursorX += rm.dotW + rm.dotGap

        configureTextPaint(rm.ts, textColor)
        canvas.drawText(uvText, cursorX, baseline, metricTextPaint)

        metricTextPaint.clearShadowLayer()
    }

    private fun drawWindVectorIcon(
        canvas: Canvas,
        left: Float,
        centerY: Float,
        width: Float,
        height: Float,
        color: Int,
        shadowColor: Int,
        strokePaint: Paint,
        arcRect: RectF
    ) {
        val strokeW = (height * 0.115f).coerceIn(1.8f, 3.4f)
        strokePaint.reset()
        strokePaint.isAntiAlias = true
        strokePaint.style = Paint.Style.STROKE
        strokePaint.strokeCap = Paint.Cap.ROUND
        strokePaint.strokeJoin = Paint.Join.ROUND
        strokePaint.strokeWidth = strokeW
        strokePaint.color = color
        strokePaint.setShadowLayer(2.5f, 0f, 1f, shadowColor)

        val rTop = height * 0.165f
        val yTop = centerY - height * 0.15f
        val endTop = left + width * 0.64f
        canvas.drawLine(left + width * 0.14f, yTop, endTop, yTop, strokePaint)
        arcRect.set(endTop - rTop, yTop - rTop * 2f, endTop + rTop, yTop)
        canvas.drawArc(arcRect, 90f, -240f, false, strokePaint)

        val rMid = height * 0.16f
        val yMid = centerY + height * 0.05f
        val endMid = left + width * 0.84f
        canvas.drawLine(left, yMid, endMid, yMid, strokePaint)
        arcRect.set(endMid - rMid, yMid - rMid * 2f, endMid + rMid, yMid)
        canvas.drawArc(arcRect, 90f, -235f, false, strokePaint)

        val rBot = height * 0.16f
        val yBot = centerY + height * 0.25f
        val endBot = left + width * 0.56f
        canvas.drawLine(left + width * 0.20f, yBot, endBot, yBot, strokePaint)
        arcRect.set(endBot - rBot, yBot, endBot + rBot, yBot + rBot * 2f)
        canvas.drawArc(arcRect, -90f, 240f, false, strokePaint)

        strokePaint.clearShadowLayer()
    }

    private fun drawDropletVectorIcon(
        canvas: Canvas,
        centerX: Float,
        centerY: Float,
        width: Float,
        height: Float,
        shadowColor: Int,
        fillPaint: Paint,
        strokePaint: Paint,
        dropPath: Path,
        arcRect: RectF
    ) {
        val topY = centerY - height * 0.5f
        val botY = centerY + height * 0.5f
        val rx = width * 0.5f
        val bulbCy = botY - rx

        dropPath.reset()
        dropPath.moveTo(centerX, topY)
        dropPath.cubicTo(
            centerX + rx * 0.38f, topY + height * 0.28f,
            centerX + rx, bulbCy - rx * 0.55f,
            centerX + rx, bulbCy
        )
        arcRect.set(centerX - rx, bulbCy - rx, centerX + rx, bulbCy + rx)
        dropPath.arcTo(arcRect, 0f, 180f, false)
        dropPath.cubicTo(
            centerX - rx, bulbCy - rx * 0.55f,
            centerX - rx * 0.38f, topY + height * 0.28f,
            centerX, topY
        )
        dropPath.close()

        fillPaint.reset()
        fillPaint.isAntiAlias = true
        fillPaint.style = Paint.Style.FILL
        fillPaint.setShadowLayer(2.5f, 0f, 1f, shadowColor)
        fillPaint.shader = MemoryManagementEngine.getOrCreateTwoColorLinearGradient(
            centerX - rx * 0.5f, topY,
            centerX + rx * 0.6f, botY,
            Color.rgb(224, 242, 254),
            Color.rgb(147, 197, 253),
            Shader.TileMode.CLAMP
        )
        canvas.drawPath(dropPath, fillPaint)
        fillPaint.shader = null
        fillPaint.clearShadowLayer()

        strokePaint.reset()
        strokePaint.isAntiAlias = true
        strokePaint.style = Paint.Style.STROKE
        strokePaint.strokeCap = Paint.Cap.ROUND
        strokePaint.strokeWidth = (width * 0.14f).coerceIn(1.4f, 2.5f)
        strokePaint.color = Color.argb(175, 22, 58, 95)
        val inset = rx * 0.36f
        arcRect.set(
            centerX - rx + inset,
            bulbCy - rx + inset,
            centerX + rx - inset,
            bulbCy + rx - inset
        )
        canvas.drawArc(arcRect, 120f, 68f, false, strokePaint)
    }

    private fun formatCompactWindSpeed(windKmh: Float?, unit: WindSpeedUnit): String {
        if (windKmh == null) return "-- ${unit.label}"
        return when (unit) {
            WindSpeedUnit.KMH -> "${windKmh.roundToInt()} km/h"
            WindSpeedUnit.MPH -> "${(windKmh * 0.621371f).roundToInt()} mph"
            WindSpeedUnit.MS -> String.format(Locale.US, "%.1f m/s", windKmh / 3.6f)
        }
    }
}
