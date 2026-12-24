package com.example.weather

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Shader
import com.example.graphics.MemoryManagementEngine
import com.example.model.WeatherEffectType
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Static weather icon renderer for widgets and in-app previews.
 * Renders the crisp cached `htc_wx_*` icon for the active condition with
 * lightweight procedural fallbacks when a drawable cannot be decoded.
 */
object WeatherAnimationEngine {

    private const val WEATHER_ICON_BASE_WIDTH = 212f
    private const val WEATHER_ICON_HEIGHT_RATIO = 0.936f

    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val celestialPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val cloudPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val particlePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val clearXfer = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
    private val reusableRect = RectF()
    private val rayPath = Path()

    /**
     * Draws the static weather icon for [effect] / [wmoCode] centered at ([cx], [cy]).
     */
    @Synchronized
    fun drawWeatherScene(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        effect: WeatherEffectType,
        isDay: Boolean,
        scaleMultiplier: Float = 1.92f,
        wmoCode: Int? = null,
        context: Context? = null
    ) {
        val effectiveDay = if (effect == WeatherEffectType.NIGHT_SKY) false else isDay
        canvas.save()
        canvas.translate(cx, cy)
        canvas.scale(scaleMultiplier, scaleMultiplier)
        canvas.translate(-cx, -cy)

        val iconBmp = if (context != null && wmoCode != null) {
            HtcWeatherAssets.weatherIcon(context, wmoCode, effectiveDay)
        } else if (wmoCode != null) {
            HtcWeatherAssets.weatherIcon(wmoCode, effectiveDay)
        } else {
            HtcWeatherAssets.weatherIcon(effect, effectiveDay)
        }

        if (iconBmp != null) {
            drawStaticWeatherIconCentered(
                canvas = canvas,
                bmp = iconBmp,
                cx = cx,
                cy = cy,
                targetWidth = WEATHER_ICON_BASE_WIDTH,
                alpha = 255
            )
        } else {
            drawFallbackWeatherScene(
                canvas = canvas,
                cx = cx,
                cy = cy,
                effect = effect,
                effectiveDay = effectiveDay,
                phaseAngle = 0f,
                animProgress = 0f,
                isSeamlessLoop = false
            )
        }
        canvas.restore()
    }

    private fun drawStaticWeatherIconCentered(
        canvas: Canvas,
        bmp: Bitmap,
        cx: Float,
        cy: Float,
        targetWidth: Float,
        alpha: Int = 255
    ) {
        val w = targetWidth
        val h = targetWidth * WEATHER_ICON_HEIGHT_RATIO
        bitmapPaint.reset()
        bitmapPaint.isAntiAlias = true
        bitmapPaint.isFilterBitmap = true
        bitmapPaint.alpha = alpha.coerceIn(0, 255)
        bitmapPaint.colorFilter = null
        reusableRect.set(cx - w * 0.5f, cy - h * 0.5f, cx + w * 0.5f, cy + h * 0.5f)
        canvas.drawBitmap(bmp, null, reusableRect, bitmapPaint)
    }

    internal fun drawFallbackWeatherScene(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        effect: WeatherEffectType,
        effectiveDay: Boolean,
        phaseAngle: Float,
        animProgress: Float,
        isSeamlessLoop: Boolean
    ) {
        when (effect) {
            WeatherEffectType.CLEAR_SKY -> {
                if (effectiveDay) {
                    drawFallbackSun(canvas, cx, cy - 2f, 64f)
                } else {
                    drawFallbackCrescentMoon(canvas, cx, cy - 2f, 62f)
                }
            }
            WeatherEffectType.NIGHT_SKY -> drawFallbackCrescentMoon(canvas, cx, cy - 2f, 62f)
            WeatherEffectType.PARTLY_CLOUDY -> {
                if (effectiveDay) drawFallbackSun(canvas, cx + 22f, cy - 18f, 42f)
                else drawFallbackCrescentMoon(canvas, cx + 22f, cy - 18f, 40f)
                drawFallbackCloud(canvas, cx - 2f, cy + 12f, 1.15f, !effectiveDay)
            }
            WeatherEffectType.CLOUDY -> {
                drawFallbackCloud(canvas, cx + 20f, cy - 18f, 0.92f, true)
                drawFallbackCloud(canvas, cx - 8f, cy + 10f, 1.18f, !effectiveDay)
            }
            WeatherEffectType.FOG -> {
                drawFallbackCloud(canvas, cx, cy - 18f, 1.05f, !effectiveDay)
                drawFallbackFogRibbons(canvas, cx, cy + 24f)
            }
            WeatherEffectType.DRIZZLE -> {
                drawFallbackCloud(canvas, cx, cy - 20f, 1.14f, !effectiveDay)
                drawFallbackDrizzleDrops(canvas, cx, cy + 32f)
            }
            WeatherEffectType.RAIN -> {
                drawFallbackCloud(canvas, cx, cy - 22f, 1.18f, true)
                drawFallbackRainStreaks(canvas, cx, cy + 28f, count = 4, length = 34f, strokeWidth = 7f, slant = -10f)
            }
            WeatherEffectType.HEAVY_RAIN -> {
                drawFallbackCloud(canvas, cx, cy - 24f, 1.24f, true, darkStormTint = true)
                drawFallbackRainStreaks(canvas, cx, cy + 26f, count = 5, length = 44f, strokeWidth = 8.5f, slant = -14f)
            }
            WeatherEffectType.THUNDERSTORM -> {
                drawFallbackRainStreaks(canvas, cx - 4f, cy + 26f, count = 4, length = 38f, strokeWidth = 6.5f, slant = -12f)
                drawFallbackLightningBolt(canvas, cx + 2f, cy + 4f, 0.85f)
                drawFallbackCloud(canvas, cx, cy - 24f, 1.24f, true, darkStormTint = true)
            }
            WeatherEffectType.SNOW -> {
                drawFallbackCloud(canvas, cx, cy - 22f, 1.14f, !effectiveDay, coolSnowTint = true)
                drawFallbackSnowflakes(canvas, cx, cy + 40f)
            }
        }
    }

    // ==================== STATIC PROCEDURAL FALLBACKS ====================

    private fun drawFallbackSun(canvas: Canvas, cx: Float, cy: Float, radius: Float) {
        celestialPaint.reset()
        celestialPaint.isAntiAlias = true
        celestialPaint.shader = MemoryManagementEngine.getOrCreateRadialGradient(
            cx, cy, radius * 1.65f,
            intArrayOf(Color.argb(165, 255, 224, 108), Color.argb(72, 255, 168, 42), Color.TRANSPARENT),
            floatArrayOf(0.42f, 0.72f, 1.0f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, radius * 1.65f, celestialPaint)

        celestialPaint.reset()
        celestialPaint.isAntiAlias = true
        celestialPaint.shader = MemoryManagementEngine.getOrCreateRadialGradient(
            cx - radius * 0.22f, cy - radius * 0.25f, radius * 1.15f,
            intArrayOf(Color.parseColor("#FFF8C4"), Color.parseColor("#FFD23F"), Color.parseColor("#FF9500")),
            floatArrayOf(0f, 0.62f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, radius, celestialPaint)
    }

    private fun drawFallbackCrescentMoon(canvas: Canvas, cx: Float, cy: Float, radius: Float) {
        val layer = canvas.saveLayer(cx - radius - 16f, cy - radius - 16f, cx + radius + 16f, cy + radius + 16f, null)
        celestialPaint.reset()
        celestialPaint.isAntiAlias = true
        celestialPaint.color = Color.parseColor("#DCEBFF")
        canvas.drawCircle(cx, cy, radius, celestialPaint)
        celestialPaint.xfermode = clearXfer
        canvas.drawCircle(cx + radius * 0.42f, cy - radius * 0.22f, radius * 0.82f, celestialPaint)
        celestialPaint.xfermode = null
        canvas.restoreToCount(layer)
    }

    private fun drawFallbackCloud(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        scale: Float,
        isNight: Boolean,
        darkStormTint: Boolean = false,
        coolSnowTint: Boolean = false
    ) {
        canvas.save()
        canvas.translate(cx, cy)
        canvas.scale(scale, scale)
        cloudPaint.reset()
        cloudPaint.isAntiAlias = true
        cloudPaint.color = when {
            darkStormTint -> Color.rgb(92, 112, 146)
            coolSnowTint -> Color.rgb(214, 232, 248)
            isNight -> Color.rgb(130, 152, 188)
            else -> Color.rgb(245, 250, 255)
        }
        canvas.drawCircle(-44f, 14f, 28f, cloudPaint)
        canvas.drawCircle(-12f, -8f, 41f, cloudPaint)
        canvas.drawCircle(29f, 2f, 32f, cloudPaint)
        reusableRect.set(-64f, 6f, 70f, 40f)
        canvas.drawRoundRect(reusableRect, 20f, 20f, cloudPaint)
        canvas.restore()
    }

    private fun drawFallbackDrizzleDrops(canvas: Canvas, cx: Float, topY: Float) {
        particlePaint.reset()
        particlePaint.isAntiAlias = true
        particlePaint.style = Paint.Style.FILL
        particlePaint.color = Color.argb(235, 138, 214, 255)
        for (i in -1..1) {
            val dx = cx + i * 32f
            val dy = topY + (if (i == 0) 14f else 2f)
            rayPath.reset()
            rayPath.moveTo(dx, dy - 10f)
            rayPath.lineTo(dx - 6f, dy + 6f)
            rayPath.lineTo(dx + 6f, dy + 6f)
            rayPath.close()
            canvas.drawPath(rayPath, particlePaint)
            canvas.drawCircle(dx, dy + 6f, 6.2f, particlePaint)
        }
    }

    private fun drawFallbackRainStreaks(
        canvas: Canvas,
        cx: Float,
        topY: Float,
        count: Int,
        length: Float,
        strokeWidth: Float,
        slant: Float
    ) {
        particlePaint.reset()
        particlePaint.isAntiAlias = true
        particlePaint.strokeCap = Paint.Cap.ROUND
        particlePaint.strokeWidth = strokeWidth
        particlePaint.color = Color.argb(242, 108, 198, 255)
        val span = (count - 1) * 26f
        val startX = cx - span * 0.5f
        for (i in 0 until count) {
            val sx = startX + i * 26f
            val sy = topY + (if (i % 2 == 1) 12f else 0f)
            canvas.drawLine(sx, sy, sx + slant, sy + length, particlePaint)
        }
    }

    private fun drawFallbackSnowflakes(canvas: Canvas, cx: Float, topY: Float) {
        particlePaint.reset()
        particlePaint.isAntiAlias = true
        particlePaint.strokeCap = Paint.Cap.ROUND
        particlePaint.strokeWidth = 5.5f
        particlePaint.color = Color.argb(248, 232, 246, 255)
        for (i in -1..1) {
            val sx = cx + i * 38f
            val sy = topY + (if (i == 0) 16f else 2f)
            val r = if (i == 0) 13f else 10.5f
            for (arm in 0 until 3) {
                val angle = (arm * PI / 3.0).toFloat()
                val dx = cos(angle) * r
                val dy = sin(angle) * r
                canvas.drawLine(sx - dx, sy - dy, sx + dx, sy + dy, particlePaint)
            }
        }
    }

    private fun drawFallbackFogRibbons(canvas: Canvas, cx: Float, cy: Float) {
        particlePaint.reset()
        particlePaint.isAntiAlias = true
        particlePaint.strokeWidth = 8.5f
        particlePaint.strokeCap = Paint.Cap.ROUND
        particlePaint.color = Color.argb(196, 214, 236, 250)
        for (i in 0 until 3) {
            val y = cy + i * 16f
            val halfW = if (i == 1) 66f else 54f
            canvas.drawLine(cx - halfW, y, cx + halfW, y, particlePaint)
        }
    }

    private fun drawFallbackLightningBolt(canvas: Canvas, cx: Float, topY: Float, flash: Float) {
        rayPath.reset()
        rayPath.moveTo(cx + 8f, topY)
        rayPath.lineTo(cx - 18f, topY + 34f)
        rayPath.lineTo(cx + 2f, topY + 34f)
        rayPath.lineTo(cx - 14f, topY + 74f)
        rayPath.lineTo(cx + 25f, topY + 26f)
        rayPath.lineTo(cx + 6f, topY + 26f)
        rayPath.close()
        particlePaint.reset()
        particlePaint.isAntiAlias = true
        particlePaint.color = Color.argb((flash * 255).roundToInt().coerceIn(0, 255), 210, 238, 255)
        canvas.drawPath(rayPath, particlePaint)
    }
}
