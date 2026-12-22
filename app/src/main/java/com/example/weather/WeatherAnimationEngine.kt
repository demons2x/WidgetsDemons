package com.example.weather

import com.example.graphics.MemoryManagementEngine

import android.content.Context
import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import com.example.model.WeatherEffectType
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * High-resolution 3D Volumetric Live Weather Engine.
 * Renders all 10 weather states and 8 serene motion effects (Clouds, Drizzle, Rain, Fog, Snow,
 * Night Stars, Thunderstorm flash + forked lightning, Sunlight corona + star rays) with slow,
 * smooth, relaxing pacing across both the in-app Canvas and 48-frame Home Screen Widgets.
 */
object WeatherAnimationEngine {

    private const val STAR_COUNT = 44
    private const val SPARKLE_COUNT = 6
    private const val MOTE_COUNT = 18
    private const val RAIN_COUNT = 76
    private const val SNOW_COUNT = 46
    private const val WEATHER_ICON_BASE_WIDTH = 212f
    private const val WEATHER_ICON_HEIGHT_RATIO = 0.936f
    private const val HWI_DIR = "hwi"
    private const val HWI_META_FILE = "hwi/meta.csv"

    private data class HwiMeta(val x: Float, val y: Float, val w: Float, val h: Float)

    @Volatile
    private var cachedHwiMeta: Map<Int, HwiMeta>? = null

    // Pre-allocated deterministic particle arrays (zero per-frame GC allocation)
    private val starX = FloatArray(STAR_COUNT)
    private val starY = FloatArray(STAR_COUNT)
    private val starPhase = FloatArray(STAR_COUNT)
    private val starSize = FloatArray(STAR_COUNT)

    private val sparkleX = FloatArray(SPARKLE_COUNT)
    private val sparkleY = FloatArray(SPARKLE_COUNT)
    private val sparklePhase = FloatArray(SPARKLE_COUNT)
    private val sparkleSize = FloatArray(SPARKLE_COUNT)

    private val moteX = FloatArray(MOTE_COUNT)
    private val moteY = FloatArray(MOTE_COUNT)
    private val moteSpeed = FloatArray(MOTE_COUNT)

    private val rainX = FloatArray(RAIN_COUNT)
    private val rainY = FloatArray(RAIN_COUNT)
    private val rainSpeed = FloatArray(RAIN_COUNT)
    private val rainLen = FloatArray(RAIN_COUNT)

    private val snowX = FloatArray(SNOW_COUNT)
    private val snowY = FloatArray(SNOW_COUNT)
    private val snowSpeed = FloatArray(SNOW_COUNT)
    private val snowPhase = FloatArray(SNOW_COUNT)
    private val snowSize = FloatArray(SNOW_COUNT)

    // Reused drawing objects
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val skyWashPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val celestialPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rayPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val cloudPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val particlePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val sunMaskPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val clearXfer = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
    private val dstInXfer = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
    private val reusableRect = RectF()
    private val rayPath = Path()

    private val sunMaskShader: RadialGradient by lazy {
        MemoryManagementEngine.getOrCreateRadialGradient(
            0f,
            0f,
            345f,
            intArrayOf(
                Color.argb(255, 255, 255, 255),
                Color.argb(235, 255, 255, 255),
                Color.argb(145, 255, 255, 255),
                Color.argb(48, 255, 255, 255),
                Color.TRANSPARENT
            ),
            floatArrayOf(0f, 0.24f, 0.52f, 0.78f, 1.0f),
            Shader.TileMode.CLAMP
        )
    }

    private val nightTintFilter: ColorMatrixColorFilter by lazy {
        ColorMatrixColorFilter(
            ColorMatrix(
                floatArrayOf(
                    0.76f, 0f, 0f, 0f, 0f,
                    0f, 0.82f, 0f, 0f, 6f,
                    0f, 0f, 0.96f, 0f, 18f,
                    0f, 0f, 0f, 1f, 0f
                )
            )
        )
    }

    init {
        for (i in 0 until STAR_COUNT) {
            starX[i] = hashFloat(i * 17 + 3)
            starY[i] = hashFloat(i * 31 + 7) * 0.62f
            starPhase[i] = hashFloat(i * 43 + 11) * (2f * PI.toFloat())
            starSize[i] = 1.1f + hashFloat(i * 59 + 13) * 1.9f
        }
        for (i in 0 until SPARKLE_COUNT) {
            sparkleX[i] = 0.08f + hashFloat(i * 37 + 19) * 0.84f
            sparkleY[i] = 0.08f + hashFloat(i * 53 + 23) * 0.48f
            sparklePhase[i] = hashFloat(i * 67 + 29) * (2f * PI.toFloat())
            sparkleSize[i] = 18f + hashFloat(i * 83 + 31) * 16f
        }
        for (i in 0 until MOTE_COUNT) {
            moteX[i] = hashFloat(i * 23 + 5)
            moteY[i] = hashFloat(i * 37 + 9) * 0.68f
            moteSpeed[i] = 0.010f + hashFloat(i * 61 + 2) * 0.018f
        }
        for (i in 0 until RAIN_COUNT) {
            rainX[i] = hashFloat(i * 29 + 1)
            rainY[i] = hashFloat(i * 41 + 19)
            rainSpeed[i] = 0.65f + hashFloat(i * 67 + 3) * 0.45f
            rainLen[i] = 16f + hashFloat(i * 73 + 5) * 22f
        }
        for (i in 0 until SNOW_COUNT) {
            snowX[i] = hashFloat(i * 19 + 4)
            snowY[i] = hashFloat(i * 53 + 8)
            snowSpeed[i] = 0.042f + hashFloat(i * 79 + 6) * 0.048f
            snowPhase[i] = hashFloat(i * 83 + 10) * (2f * PI.toFloat())
            snowSize[i] = 15f + hashFloat(i * 97 + 12) * 20f
        }
    }

    private fun hashFloat(seed: Int): Float {
        var x = seed
        x = (x shl 13) xor x
        val res = 1.0f - ((x * (x * x * 15731 + 789221) + 1376312589) and 0x7fffffff) / 1073741824.0f
        return ((res + 1f) * 0.5f).coerceIn(0.01f, 0.99f)
    }

    fun resolveAtmosphereColors(effect: WeatherEffectType, isDay: Boolean): Pair<Int, Int> {
        val effectiveDay = if (effect == WeatherEffectType.NIGHT_SKY) false else isDay
        return when (effect) {
            WeatherEffectType.CLEAR_SKY -> if (effectiveDay) {
                Color.parseColor("#11345C") to Color.parseColor("#0A1D38")
            } else {
                Color.parseColor("#081129") to Color.parseColor("#060D1E")
            }
            WeatherEffectType.PARTLY_CLOUDY -> if (effectiveDay) {
                Color.parseColor("#112D4E") to Color.parseColor("#0B1A32")
            } else {
                Color.parseColor("#09142B") to Color.parseColor("#071022")
            }
            WeatherEffectType.CLOUDY -> if (effectiveDay) {
                Color.parseColor("#182B42") to Color.parseColor("#0E1A2C")
            } else {
                Color.parseColor("#0C1628") to Color.parseColor("#08101E")
            }
            WeatherEffectType.FOG -> if (effectiveDay) {
                Color.parseColor("#1E3144") to Color.parseColor("#122130")
            } else {
                Color.parseColor("#111D2C") to Color.parseColor("#0A131E")
            }
            WeatherEffectType.DRIZZLE -> if (effectiveDay) {
                Color.parseColor("#132840") to Color.parseColor("#0B192B")
            } else {
                Color.parseColor("#0A1526") to Color.parseColor("#070F1C")
            }
            WeatherEffectType.RAIN -> if (effectiveDay) {
                Color.parseColor("#10243C") to Color.parseColor("#091628")
            } else {
                Color.parseColor("#081224") to Color.parseColor("#050C18")
            }
            WeatherEffectType.HEAVY_RAIN -> if (effectiveDay) {
                Color.parseColor("#0D1E34") to Color.parseColor("#071222")
            } else {
                Color.parseColor("#060E1D") to Color.parseColor("#040914")
            }
            WeatherEffectType.THUNDERSTORM -> Color.parseColor("#0D152B") to Color.parseColor("#060A18")
            WeatherEffectType.SNOW -> if (effectiveDay) {
                Color.parseColor("#183454") to Color.parseColor("#0E2138")
            } else {
                Color.parseColor("#0C1B33") to Color.parseColor("#081224")
            }
            WeatherEffectType.NIGHT_SKY -> Color.parseColor("#070E24") to Color.parseColor("#050A18")
        }
    }

    /**
     * Calm, serene sky atmosphere: slowly twinkling pinpoint + 4-point star sparkles,
     * gentle golden sun rays, drifting light motes, slow gliding background clouds, and subtle thunder glow.
     */
    @Synchronized
    fun drawAtmosphereBackdrop(
        canvas: Canvas,
        bounds: RectF,
        effect: WeatherEffectType,
        isDay: Boolean,
        animTimeSec: Float,
        drawStaticPart: Boolean = true,
        drawAnimatedPart: Boolean = true
    ) {
        val effectiveDay = if (effect == WeatherEffectType.NIGHT_SKY) false else isDay

        // Animated 16-frame starfield ONLY for Clear Night & Partly Cloudy Night (Partly Cloudy Night = 20% lower opacity)
        if (drawAnimatedPart && !effectiveDay && (
                effect == WeatherEffectType.NIGHT_SKY ||
                effect == WeatherEffectType.CLEAR_SKY ||
                effect == WeatherEffectType.PARTLY_CLOUDY
            )
        ) {
            val cycleProgress = (((animTimeSec / 7.5f) % 1f) + 1f) % 1f
            drawAnimatedStarsBackdrop(
                canvas = canvas,
                bounds = bounds,
                effect = effect,
                loopProgress = cycleProgress,
                crossFade = true
            )
        }

        if (drawStaticPart && effect == WeatherEffectType.THUNDERSTORM) {
            val flash = computeThunderEnvelope(animTimeSec)
            if (flash > 0.04f) {
                val glowCenterX = bounds.left + bounds.width() * 0.63f
                val glowCenterY = bounds.top + bounds.height() * 0.24f
                skyWashPaint.reset()
                skyWashPaint.isAntiAlias = true
                skyWashPaint.shader = MemoryManagementEngine.getOrCreateTwoColorRadialGradient(
                    glowCenterX,
                    glowCenterY,
                    bounds.width() * 0.36f,
                    Color.argb((flash * 78f).roundToInt(), 255, 232, 185),
                    Color.TRANSPARENT,
                    Shader.TileMode.CLAMP
                )
                canvas.drawRect(bounds, skyWashPaint)
            }
        }

        if (!drawAnimatedPart) return

        // Calm slow-drifting sunlit motes on Clear Day
        if (effectiveDay && effect == WeatherEffectType.CLEAR_SKY) {
            for (i in 0 until MOTE_COUNT) {
                val mx = bounds.left + ((moteX[i] + animTimeSec * moteSpeed[i] * 0.35f) % 1.0f) * bounds.width()
                val my = bounds.top + moteY[i] * bounds.height() + sin(animTimeSec * 0.42f + i) * 5.5f
                val alpha = (56 + 34 * sin(animTimeSec * 0.55f + i)).roundToInt().coerceIn(18, 100)
                particlePaint.reset()
                particlePaint.isAntiAlias = true
                particlePaint.color = Color.argb(alpha, 255, 236, 175)
                canvas.drawCircle(mx, my, 1.8f + (i % 3) * 0.9f, particlePaint)
            }
        }

        // Layer 1: Continuous 16-frame fog/mist backdrop ONLY for Partly Cloudy, Cloudy (+20%), and Fog (+20%)
        if (effect == WeatherEffectType.PARTLY_CLOUDY ||
            effect == WeatherEffectType.CLOUDY ||
            effect == WeatherEffectType.FOG
        ) {
            val cycleProgress = (((animTimeSec / 7.8f) % 1f) + 1f) % 1f
            drawAnimatedCloudBackdrop(
                canvas = canvas,
                bounds = bounds,
                effect = effect,
                effectiveDay = effectiveDay,
                loopProgress = cycleProgress,
                crossFade = true
            )
        }

        // Layer 2: Continuous 16-frame cloud motion layer (fx_clouds) for Partly Cloudy, Cloudy, Drizzle, Rain, Heavy Rain, Thunderstorm
        if (usesSecondCloudLayer(effect)) {
            val cloudCycle = (((animTimeSec / 9.6f) % 1f) + 1f) % 1f
            drawAnimatedCloudLayer2(
                canvas = canvas,
                bounds = bounds,
                effect = effect,
                effectiveDay = effectiveDay,
                loopProgress = cloudCycle,
                crossFade = true
            )
        }
    }

    /**
     * Draws the primary crisp 3D Weather Icon inside the widget/app weather chamber
     * with calm, graceful, smooth motion for all 10 weather states.
     */
    @Synchronized
    fun drawWeatherScene(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        effect: WeatherEffectType,
        isDay: Boolean,
        animTimeSec: Float,
        scaleMultiplier: Float = 1.92f,
        drawEffects: Boolean = true,
        wmoCode: Int? = null,
        context: Context? = null
    ) {
        val effectiveDay = if (effect == WeatherEffectType.NIGHT_SKY) false else isDay
        drawUnifiedWeatherIconScene(
            canvas = canvas,
            cx = cx,
            cy = cy,
            effect = effect,
            effectiveDay = effectiveDay,
            phaseAngle = if (drawEffects) animTimeSec * 0.45f else 0f,
            animProgress = if (drawEffects) animTimeSec else 0f,
            isSeamlessLoop = false,
            scaleMultiplier = scaleMultiplier,
            drawEffects = drawEffects,
            wmoCode = wmoCode,
            context = context,
            useHwiFrames = false
        )
    }

    /**
     * Full-panel glass weather atmosphere overlays:
     * Calm slow-drifting rain curtains & gentle ripples, smooth floating crystal snowflakes,
     * and silky undulating horizontal fog wisps.
     */
    @Synchronized
    fun drawWeatherParticlesOverlay(
        canvas: Canvas,
        bounds: RectF,
        effect: WeatherEffectType,
        animTimeSec: Float
    ) {
        when (effect) {
            WeatherEffectType.FOG -> {
                val fogBank = HtcWeatherAssets.fogBank
                val fogMist = HtcWeatherAssets.fogMist
                if (fogBank != null || fogMist != null) {
                    for (band in 0 until 3) {
                        val bmp = if (band % 2 == 0) (fogMist ?: fogBank) else (fogBank ?: fogMist)
                        if (bmp != null) {
                            val dir = if (band % 2 == 0) 1f else -1f
                            val shift = sin(animTimeSec * (0.12f + band * 0.03f) + band * 1.4f) * 44f * dir
                            val bx = bounds.centerX() + shift + (band - 1) * 230f
                            val by = bounds.top + bounds.height() * (0.30f + band * 0.22f)
                            drawBitmapCentered(canvas, bmp, bx, by, targetWidth = 580f, alpha = 66)
                        }
                    }
                } else {
                    drawFallbackOverlayFog(canvas, bounds, animTimeSec)
                }
            }

            WeatherEffectType.DRIZZLE,
            WeatherEffectType.RAIN,
            WeatherEffectType.HEAVY_RAIN,
            WeatherEffectType.THUNDERSTORM -> {
                val sheetBmp = if (effect == WeatherEffectType.HEAVY_RAIN || effect == WeatherEffectType.THUNDERSTORM) {
                    HtcWeatherAssets.rainSheetB ?: HtcWeatherAssets.rainSheetA
                } else {
                    HtcWeatherAssets.rainSheetA
                }
                if (sheetBmp != null) {
                    val sheetAlpha = when (effect) {
                        WeatherEffectType.DRIZZLE -> 46
                        WeatherEffectType.RAIN -> 108
                        WeatherEffectType.HEAVY_RAIN -> 154
                        WeatherEffectType.THUNDERSTORM -> 142
                    }
                    val sheetSpeed = when (effect) {
                        WeatherEffectType.DRIZZLE -> 0.16f
                        WeatherEffectType.RAIN -> 0.24f
                        else -> 0.34f
                    }
                    val yOff = ((animTimeSec * sheetSpeed) % 1.0f) * bounds.height()
                    for (col in 0..3) {
                        val sx = bounds.left + bounds.width() * (0.12f + col * 0.25f)
                        drawBitmapCentered(canvas, sheetBmp, sx, bounds.top + yOff, targetWidth = 540f, alpha = sheetAlpha)
                        drawBitmapCentered(canvas, sheetBmp, sx - 28f, bounds.top + yOff - bounds.height(), targetWidth = 540f, alpha = sheetAlpha)
                    }
                }

                val activeCount = when (effect) {
                    WeatherEffectType.DRIZZLE -> 28
                    WeatherEffectType.RAIN -> 48
                    WeatherEffectType.HEAVY_RAIN -> RAIN_COUNT
                    WeatherEffectType.THUNDERSTORM -> 62
                }
                val speedMul = when (effect) {
                    WeatherEffectType.DRIZZLE -> 0.19f
                    WeatherEffectType.RAIN -> 0.35f
                    WeatherEffectType.HEAVY_RAIN -> 0.50f
                    WeatherEffectType.THUNDERSTORM -> 0.44f
                }
                val slantPx = when (effect) {
                    WeatherEffectType.DRIZZLE -> -6f
                    WeatherEffectType.RAIN -> -11f
                    WeatherEffectType.HEAVY_RAIN -> -17f
                    WeatherEffectType.THUNDERSTORM -> -15f
                }
                val lenScale = when (effect) {
                    WeatherEffectType.DRIZZLE -> 0.66f
                    WeatherEffectType.RAIN -> 1.15f
                    WeatherEffectType.HEAVY_RAIN -> 1.38f
                    WeatherEffectType.THUNDERSTORM -> 1.28f
                }
                val baseAlpha = when (effect) {
                    WeatherEffectType.DRIZZLE -> 122
                    WeatherEffectType.RAIN -> 156
                    WeatherEffectType.HEAVY_RAIN -> 182
                    WeatherEffectType.THUNDERSTORM -> 174
                }

                particlePaint.reset()
                particlePaint.isAntiAlias = true
                particlePaint.strokeCap = Paint.Cap.ROUND
                for (i in 0 until activeCount) {
                    val yNorm = (rainY[i] + animTimeSec * rainSpeed[i] * speedMul) % 1.0f
                    val fade = smoothVerticalFade(yNorm)
                    val xShift = yNorm * slantPx * 2.2f
                    val px = bounds.left + ((rainX[i] * bounds.width() + xShift + bounds.width()) % bounds.width())
                    val py = bounds.top + yNorm * bounds.height()
                    val len = rainLen[i] * lenScale
                    val isForeground = (i % 3 == 0)
                    val a = ((baseAlpha + (i % 54)) * fade).roundToInt().coerceIn(0, 240)
                    if (a > 4) {
                        particlePaint.color = if (isForeground) {
                            Color.argb(a, 236, 248, 255)
                        } else {
                            Color.argb(a, 204, 236, 255)
                        }
                        particlePaint.strokeWidth = when (effect) {
                            WeatherEffectType.DRIZZLE -> if (isForeground) 1.9f else 1.5f
                            WeatherEffectType.RAIN -> if (isForeground) 2.5f else 2.0f
                            else -> if (isForeground) 3.0f else 2.3f
                        }
                        canvas.drawLine(px, py, px + slantPx * 0.45f, py + len, particlePaint)
                    }
                }

                // Soft atmospheric flash across glass on Thunderstorm
                if (effect == WeatherEffectType.THUNDERSTORM) {
                    val flash = computeThunderEnvelope(animTimeSec)
                    if (flash > 0.04f) {
                        skyWashPaint.reset()
                        skyWashPaint.isAntiAlias = true
                        skyWashPaint.color = Color.argb((flash * 48).roundToInt(), 218, 236, 255)
                        canvas.drawRect(bounds, skyWashPaint)
                    }
                }
            }

            WeatherEffectType.SNOW -> {
                val crystal = HtcWeatherAssets.snowCrystal
                val simple = HtcWeatherAssets.snowWhite ?: crystal
                val bokeh = HtcWeatherAssets.snowBokeh
                for (i in 0 until SNOW_COUNT) {
                    val yNorm = (snowY[i] + animTimeSec * snowSpeed[i] * 0.30f) % 1.0f
                    val sway = sin(animTimeSec * 0.38f + snowPhase[i]) * 14f
                    val px = bounds.left + ((snowX[i] * bounds.width() + sway + bounds.width()) % bounds.width())
                    val py = bounds.top + yNorm * bounds.height()
                    val size = snowSize[i]
                    val rot = (animTimeSec * 8f + i * 24f) % 360f
                    val verticalFade = smoothVerticalFade(yNorm)
                    val bmp = when {
                        i % 4 == 0 && bokeh != null -> bokeh
                        i % 2 == 0 && crystal != null -> crystal
                        else -> simple
                    }
                    val alpha = ((if (bmp === bokeh) 215 else 252) * verticalFade).roundToInt().coerceIn(0, 255)
                    if (alpha > 4) {
                        if (bmp != null) {
                            drawBitmapCentered(canvas, bmp, px, py, targetWidth = size, alpha = alpha, rotationDeg = rot)
                        } else {
                            particlePaint.reset()
                            particlePaint.isAntiAlias = true
                            particlePaint.color = Color.argb(alpha, 245, 252, 255)
                            canvas.drawCircle(px, py, size * 0.26f, particlePaint)
                        }
                    }
                }
            }

            else -> Unit
        }
    }

    // ==================== 3D SPRITE COMPOSITION HELPERS ====================

    private fun loadHwiMeta(assets: AssetManager): Map<Int, HwiMeta> {
        cachedHwiMeta?.let { return it }
        synchronized(this) {
            cachedHwiMeta?.let { return it }
            val map = HashMap<Int, HwiMeta>(24)
            runCatching {
                assets.open(HWI_META_FILE).bufferedReader().useLines { lines ->
                    lines.forEach { raw ->
                        val line = raw.trim()
                        if (line.isEmpty()) return@forEach
                        val parts = line.split(',')
                        if (parts.size >= 5) {
                            val n = parts[0].trim().toIntOrNull() ?: return@forEach
                            val x = parts[1].trim().toFloatOrNull() ?: return@forEach
                            val y = parts[2].trim().toFloatOrNull() ?: return@forEach
                            val w = parts[3].trim().toFloatOrNull() ?: return@forEach
                            val h = parts[4].trim().toFloatOrNull() ?: return@forEach
                            map[n] = HwiMeta(x, y, w, h)
                        }
                    }
                }
            }
            cachedHwiMeta = map
            return map
        }
    }

    private fun drawHwiAnimatedIcon(
        canvas: Canvas,
        context: Context,
        iconNum: Int,
        frameIdx: Int,
        iconCx: Float,
        iconCy: Float,
        iconWidth: Float
    ): Boolean {
        val meta = loadHwiMeta(context.assets)[iconNum] ?: return false
        val safeFrame = ((frameIdx % 16) + 16) % 16
        val assetPath = String.format(Locale.ROOT, "%s/%02d_%02d.webp", HWI_DIR, iconNum, safeFrame)
        val frameBmp = runCatching {
            context.assets.open(assetPath).use { stream ->
                BitmapFactory.decodeStream(stream)
            }
        }.getOrNull() ?: return false
        return try {
            val s = iconWidth / WEATHER_ICON_BASE_WIDTH
            reusableRect.set(
                iconCx + meta.x * s,
                iconCy + meta.y * s,
                iconCx + (meta.x + meta.w) * s,
                iconCy + (meta.y + meta.h) * s
            )
            bitmapPaint.reset()
            bitmapPaint.isAntiAlias = true
            bitmapPaint.isFilterBitmap = true
            bitmapPaint.alpha = 255
            bitmapPaint.colorFilter = null
            canvas.drawBitmap(frameBmp, null, reusableRect, bitmapPaint)
            true
        } finally {
            if (!frameBmp.isRecycled) frameBmp.recycle()
        }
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

    private fun drawUnifiedWeatherIconScene(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        effect: WeatherEffectType,
        effectiveDay: Boolean,
        phaseAngle: Float,
        animProgress: Float,
        isSeamlessLoop: Boolean,
        scaleMultiplier: Float,
        drawEffects: Boolean = true,
        wmoCode: Int? = null,
        context: Context? = null,
        useHwiFrames: Boolean = false
    ) {
        canvas.save()
        canvas.translate(cx, cy)
        canvas.scale(scaleMultiplier, scaleMultiplier)
        canvas.translate(-cx, -cy)

        val effectiveWmo = wmoCode ?: HtcWeatherAssets.fallbackWmoForEffect(effect, effectiveDay)
        val iconBmp = if (context != null && wmoCode != null) {
            HtcWeatherAssets.weatherIcon(context, wmoCode, effectiveDay)
        } else if (wmoCode != null) {
            HtcWeatherAssets.weatherIcon(wmoCode, effectiveDay)
        } else {
            HtcWeatherAssets.weatherIcon(effect, effectiveDay)
        }
        if (iconBmp == null && !(useHwiFrames && context != null)) {
            drawFallbackWeatherScene(
                canvas = canvas,
                cx = cx,
                cy = cy,
                effect = effect,
                effectiveDay = effectiveDay,
                phaseAngle = if (drawEffects) phaseAngle else 0f,
                animProgress = if (drawEffects) animProgress else 0f,
                isSeamlessLoop = isSeamlessLoop
            )
            canvas.restore()
            return
        }

        if (!drawEffects && iconBmp != null) {
            // Static mode: draw only the crisp cached sprite without saveLayer sunrays, glow masks, or extra particles
            drawStaticWeatherIconCentered(
                canvas = canvas,
                bmp = iconBmp,
                cx = cx,
                cy = cy,
                targetWidth = WEATHER_ICON_BASE_WIDTH,
                alpha = 255
            )
            canvas.restore()
            return
        }

        val bobY = sin(phaseAngle) * 2.2f
        val driftWave = if (isSeamlessLoop) sin(phaseAngle) else sin(phaseAngle * 0.7f)
        val driftX = when (effect) {
            WeatherEffectType.PARTLY_CLOUDY,
            WeatherEffectType.CLOUDY,
            WeatherEffectType.FOG -> driftWave * 2.6f
            else -> 0f
        }
        val breatheScale = 1.0f + 0.016f * sin(phaseAngle)

        if (effectiveDay && usesDaySunray(effect)) {
            drawSunrayBehindSun(
                canvas = canvas,
                iconCx = cx + driftX,
                iconCy = cy + bobY,
                breatheScale = breatheScale,
                effect = effect,
                phaseAngle = phaseAngle,
                animProgress = animProgress,
                isSeamlessLoop = isSeamlessLoop
            )
        } else if (!effectiveDay && (
                effect == WeatherEffectType.CLEAR_SKY ||
                effect == WeatherEffectType.NIGHT_SKY ||
                effect == WeatherEffectType.PARTLY_CLOUDY
            )
        ) {
            HtcWeatherAssets.moonGlow?.let { glow ->
                val auraAlpha = (92 + 24 * sin(phaseAngle)).roundToInt().coerceIn(52, 132)
                drawBitmapCentered(
                    canvas,
                    glow,
                    cx - 4f + driftX * 0.3f,
                    cy + bobY,
                    targetWidth = 212f * (1f + 0.025f * sin(phaseAngle)),
                    alpha = auraAlpha
                )
            }
        } else if (effect == WeatherEffectType.THUNDERSTORM) {
            val flash = if (isSeamlessLoop) {
                computeSeamlessThunderEnvelope(animProgress)
            } else {
                computeThunderEnvelope(animProgress)
            }
            if (flash > 0.03f) {
                celestialPaint.reset()
                celestialPaint.isAntiAlias = true
                celestialPaint.shader = MemoryManagementEngine.getOrCreateRadialGradient(
                    cx,
                    cy + 16f,
                    118f,
                    intArrayOf(
                        Color.argb((flash * 140).roundToInt().coerceIn(0, 180), 255, 232, 135),
                        Color.TRANSPARENT
                    ),
                    floatArrayOf(0.15f, 1f),
                    Shader.TileMode.CLAMP
                )
                canvas.drawCircle(cx, cy + 16f, 118f, celestialPaint)
            }
        }

        val iconCx = cx + driftX
        val iconCy = cy + bobY
        val iconW = WEATHER_ICON_BASE_WIDTH * breatheScale
        val drewAnimatedFrame = if (useHwiFrames && context != null) {
            val iconNum = WeatherIcons.iconNumber(effectiveWmo, effectiveDay)
            val frameIdx = (((animProgress * 16f).roundToInt() % 16) + 16) % 16
            drawHwiAnimatedIcon(
                canvas = canvas,
                context = context,
                iconNum = iconNum,
                frameIdx = frameIdx,
                iconCx = iconCx,
                iconCy = iconCy,
                iconWidth = iconW
            )
        } else {
            false
        }
        if (!drewAnimatedFrame) {
            if (iconBmp != null) {
                drawStaticWeatherIconCentered(
                    canvas = canvas,
                    bmp = iconBmp,
                    cx = iconCx,
                    cy = iconCy,
                    targetWidth = iconW,
                    alpha = 255
                )
            } else {
                drawFallbackWeatherScene(
                    canvas = canvas,
                    cx = cx,
                    cy = cy,
                    effect = effect,
                    effectiveDay = effectiveDay,
                    phaseAngle = phaseAngle,
                    animProgress = animProgress,
                    isSeamlessLoop = isSeamlessLoop
                )
            }
        }

        when (effect) {
            WeatherEffectType.DRIZZLE -> {
                val ripplePhase = if (isSeamlessLoop) animProgress else animProgress * 0.44f
                drawSceneSplashRipple(canvas, cx, cy + 78f, ripplePhase, width = 94f, maxAlpha = 122)
            }
            WeatherEffectType.RAIN -> {
                val ripplePhase = if (isSeamlessLoop) animProgress else animProgress * 0.54f
                drawSceneSplashRipple(canvas, cx, cy + 78f, ripplePhase, width = 114f, maxAlpha = 160)
            }
            WeatherEffectType.HEAVY_RAIN -> {
                val ripplePhase = if (isSeamlessLoop) animProgress else animProgress * 0.65f
                drawSceneSplashRipple(canvas, cx, cy + 79f, ripplePhase, width = 124f, maxAlpha = 192)
            }
            WeatherEffectType.THUNDERSTORM -> {
                val ripplePhase = if (isSeamlessLoop) animProgress else animProgress * 0.60f
                drawSceneSplashRipple(canvas, cx, cy + 80f, ripplePhase, width = 120f, maxAlpha = 165)
            }
            WeatherEffectType.FOG -> {
                HtcWeatherAssets.fogMist?.let { mist ->
                    drawBitmapCentered(
                        canvas,
                        mist,
                        cx - driftX * 1.4f,
                        cy + 28f,
                        targetWidth = 190f,
                        alpha = 72
                    )
                }
            }
            WeatherEffectType.SNOW -> {
                drawSceneSnowAccent(canvas, cx, cy + 20f, phaseAngle, animProgress, isSeamlessLoop)
            }
            else -> Unit
        }

        canvas.restore()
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
                    drawFallbackSun(canvas, cx, cy - 2f, 64f, phaseAngle)
                } else {
                    drawFallbackCrescentMoon(canvas, cx, cy - 2f, 62f, phaseAngle)
                }
            }
            WeatherEffectType.NIGHT_SKY -> drawFallbackCrescentMoon(canvas, cx, cy - 2f, 62f, phaseAngle)
            WeatherEffectType.PARTLY_CLOUDY -> {
                if (effectiveDay) drawFallbackSun(canvas, cx + 22f, cy - 18f, 42f, phaseAngle)
                else drawFallbackCrescentMoon(canvas, cx + 22f, cy - 18f, 40f, phaseAngle)
                drawFallbackCloud(canvas, cx - 2f, cy + 12f, 1.15f, !effectiveDay)
            }
            WeatherEffectType.CLOUDY -> {
                drawFallbackCloud(canvas, cx + 20f, cy - 18f, 0.92f, true)
                drawFallbackCloud(canvas, cx - 8f, cy + 10f, 1.18f, !effectiveDay)
            }
            WeatherEffectType.FOG -> {
                drawFallbackCloud(canvas, cx, cy - 18f, 1.05f, !effectiveDay)
                drawFallbackFogRibbons(canvas, cx, cy + 24f, phaseAngle)
            }
            WeatherEffectType.DRIZZLE -> {
                drawFallbackCloud(canvas, cx, cy - 20f, 1.14f, !effectiveDay)
                drawFallbackDrizzleDrops(canvas, cx, cy + 32f, phaseAngle)
            }
            WeatherEffectType.RAIN -> {
                drawFallbackCloud(canvas, cx, cy - 22f, 1.18f, true)
                drawFallbackRainStreaks(canvas, cx, cy + 28f, count = 4, length = 34f, strokeWidth = 7f, slant = -10f, phaseAngle = phaseAngle)
            }
            WeatherEffectType.HEAVY_RAIN -> {
                drawFallbackCloud(canvas, cx, cy - 24f, 1.24f, true, darkStormTint = true)
                drawFallbackRainStreaks(canvas, cx, cy + 26f, count = 5, length = 44f, strokeWidth = 8.5f, slant = -14f, phaseAngle = phaseAngle)
            }
            WeatherEffectType.THUNDERSTORM -> {
                val flash = if (isSeamlessLoop) computeSeamlessThunderEnvelope(animProgress) else computeThunderEnvelope(animProgress)
                val boltStrength = flash.coerceAtLeast(0.72f)
                drawFallbackRainStreaks(canvas, cx - 4f, cy + 26f, count = 4, length = 38f, strokeWidth = 6.5f, slant = -12f, phaseAngle = phaseAngle)
                drawFallbackLightningBolt(canvas, cx + 2f, cy + 4f, boltStrength)
                drawFallbackCloud(canvas, cx, cy - 24f, 1.24f, true, darkStormTint = true)
            }
            WeatherEffectType.SNOW -> {
                drawFallbackCloud(canvas, cx, cy - 22f, 1.14f, !effectiveDay, coolSnowTint = true)
                drawFallbackSnowflakes(canvas, cx, cy + 40f, phaseAngle)
            }
        }
    }

    private fun drawSceneSnowAccent(
        canvas: Canvas,
        cx: Float,
        topY: Float,
        phaseAngle: Float,
        animProgress: Float,
        isSeamlessLoop: Boolean
    ) {
        val crystal = HtcWeatherAssets.snowCrystal
        val simple = HtcWeatherAssets.snowWhite ?: crystal
        val bokeh = HtcWeatherAssets.snowBokeh
        for (i in 0 until 7) {
            val phase = if (isSeamlessLoop) {
                (animProgress + i * 0.145f) % 1.0f
            } else {
                (animProgress * 0.16f + i * 0.145f) % 1.0f
            }
            val fade = smoothVerticalFade(phase)
            val spread = (i / 6f - 0.5f) * 118f
            val sx = cx + spread + sin(phaseAngle + i * 1.3f) * 6f
            val sy = topY + phase * 54f
            val alpha = (fade * 245).roundToInt().coerceIn(0, 255)
            if (alpha <= 6) continue
            val bmp = when {
                i % 3 == 0 && bokeh != null -> bokeh
                i % 2 == 0 && crystal != null -> crystal
                else -> simple
            }
            val size = if (bmp === bokeh) 14f else 18f
            if (bmp != null) {
                drawBitmapCentered(
                    canvas,
                    bmp,
                    sx,
                    sy,
                    targetWidth = size,
                    alpha = alpha,
                    rotationDeg = sin(phaseAngle + i) * 16f
                )
            } else {
                particlePaint.reset()
                particlePaint.isAntiAlias = true
                particlePaint.color = Color.argb(alpha, 245, 252, 255)
                canvas.drawCircle(sx, sy, 4.2f, particlePaint)
            }
        }
    }

    private fun drawSceneSplashRipple(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        phase: Float,
        width: Float,
        maxAlpha: Int
    ) {
        val splashBmp = HtcWeatherAssets.rainSplash ?: return
        val p = phase % 1.0f
        val fade = sin(p * PI.toFloat()).coerceIn(0f, 1f)
        val alpha = (fade * maxAlpha).roundToInt().coerceIn(0, 255)
        if (alpha > 4) {
            drawBitmapCentered(
                canvas, splashBmp,
                cx, cy,
                targetWidth = width * (0.86f + 0.18f * p),
                alpha = alpha
            )
        }
    }



    private fun smoothVerticalFade(t: Float): Float {
        val u = t.coerceIn(0f, 1f)
        return when {
            u < 0.14f -> {
                val k = u / 0.14f
                k * k * (3f - 2f * k)
            }
            u > 0.78f -> {
                val k = (1f - u) / 0.22f
                k * k * (3f - 2f * k)
            }
            else -> 1f
        }.coerceIn(0f, 1f)
    }

    private fun drawBitmapCentered(
        canvas: Canvas,
        bmp: Bitmap,
        cx: Float,
        cy: Float,
        targetWidth: Float,
        alpha: Int = 255,
        rotationDeg: Float = 0f,
        colorFilter: ColorMatrixColorFilter? = null
    ) {
        val aspect = bmp.height.toFloat() / bmp.width.coerceAtLeast(1).toFloat()
        val w = targetWidth
        val h = targetWidth * aspect
        bitmapPaint.reset()
        bitmapPaint.isAntiAlias = true
        bitmapPaint.isFilterBitmap = true
        bitmapPaint.alpha = alpha.coerceIn(0, 255)
        bitmapPaint.colorFilter = colorFilter

        if (rotationDeg == 0f) {
            reusableRect.set(cx - w * 0.5f, cy - h * 0.5f, cx + w * 0.5f, cy + h * 0.5f)
            canvas.drawBitmap(bmp, null, reusableRect, bitmapPaint)
        } else {
            canvas.save()
            canvas.translate(cx, cy)
            canvas.rotate(rotationDeg)
            reusableRect.set(-w * 0.5f, -h * 0.5f, w * 0.5f, h * 0.5f)
            canvas.drawBitmap(bmp, null, reusableRect, bitmapPaint)
            canvas.restore()
        }
    }

    private fun drawBitmapRect(
        canvas: Canvas,
        bmp: Bitmap,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        alpha: Int = 255
    ) {
        bitmapPaint.reset()
        bitmapPaint.isAntiAlias = true
        bitmapPaint.isFilterBitmap = true
        bitmapPaint.alpha = alpha.coerceIn(0, 255)
        reusableRect.set(left, top, right, bottom)
        canvas.drawBitmap(bmp, null, reusableRect, bitmapPaint)
    }

    // ==================== PROCEDURAL FALLBACKS (JVM / UNIT-TEST SAFE) ====================

    private fun drawFallbackSun(canvas: Canvas, cx: Float, cy: Float, radius: Float, animTimeSec: Float) {
        val pulse = 1f + 0.035f * sin(animTimeSec * 0.8f)
        celestialPaint.reset()
        celestialPaint.isAntiAlias = true
        celestialPaint.shader = MemoryManagementEngine.getOrCreateRadialGradient(
            cx, cy, radius * 1.65f * pulse,
            intArrayOf(Color.argb(165, 255, 224, 108), Color.argb(72, 255, 168, 42), Color.TRANSPARENT),
            floatArrayOf(0.42f, 0.72f, 1.0f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, radius * 1.65f * pulse, celestialPaint)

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

    private fun drawFallbackCrescentMoon(canvas: Canvas, cx: Float, cy: Float, radius: Float, animTimeSec: Float) {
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

    private fun drawFallbackDrizzleDrops(canvas: Canvas, cx: Float, topY: Float, phaseAngle: Float) {
        particlePaint.reset()
        particlePaint.isAntiAlias = true
        particlePaint.style = Paint.Style.FILL
        particlePaint.color = Color.argb(235, 138, 214, 255)
        val drift = if (phaseAngle == 0f) 0f else sin(phaseAngle) * 5f
        for (i in -1..1) {
            val dx = cx + i * 32f + drift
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
        slant: Float,
        phaseAngle: Float
    ) {
        particlePaint.reset()
        particlePaint.isAntiAlias = true
        particlePaint.strokeCap = Paint.Cap.ROUND
        particlePaint.strokeWidth = strokeWidth
        particlePaint.color = Color.argb(242, 108, 198, 255)
        val span = (count - 1) * 26f
        val startX = cx - span * 0.5f
        val bob = if (phaseAngle == 0f) 0f else sin(phaseAngle) * 4f
        for (i in 0 until count) {
            val sx = startX + i * 26f
            val sy = topY + (if (i % 2 == 1) 12f else 0f) + bob
            canvas.drawLine(sx, sy, sx + slant, sy + length, particlePaint)
        }
    }

    private fun drawFallbackSnowflakes(canvas: Canvas, cx: Float, topY: Float, phaseAngle: Float) {
        particlePaint.reset()
        particlePaint.isAntiAlias = true
        particlePaint.strokeCap = Paint.Cap.ROUND
        particlePaint.strokeWidth = 5.5f
        particlePaint.color = Color.argb(248, 232, 246, 255)
        val drift = if (phaseAngle == 0f) 0f else sin(phaseAngle) * 4f
        for (i in -1..1) {
            val sx = cx + i * 38f + drift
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

    private fun drawFallbackFogRibbons(canvas: Canvas, cx: Float, cy: Float, animTimeSec: Float) {
        particlePaint.reset()
        particlePaint.isAntiAlias = true
        particlePaint.strokeWidth = 8.5f
        particlePaint.strokeCap = Paint.Cap.ROUND
        particlePaint.color = Color.argb(196, 214, 236, 250)
        for (i in 0 until 3) {
            val shift = if (animTimeSec == 0f) 0f else sin(animTimeSec * 0.6f + i) * 14f
            val y = cy + i * 16f
            val halfW = if (i == 1) 66f else 54f
            canvas.drawLine(cx - halfW + shift, y, cx + halfW + shift, y, particlePaint)
        }
    }

    private fun drawFallbackOverlayFog(canvas: Canvas, bounds: RectF, animTimeSec: Float) {
        particlePaint.reset()
        particlePaint.isAntiAlias = true
        particlePaint.color = Color.argb(38, 215, 235, 250)
        for (band in 0 until 3) {
            val baseY = bounds.top + bounds.height() * (0.28f + band * 0.22f)
            val shift = sin(animTimeSec * 0.3f + band) * 68f
            reusableRect.set(bounds.left - 40f + shift, baseY - 22f, bounds.right + 40f + shift, baseY + 22f)
            canvas.drawRoundRect(reusableRect, 20f, 20f, particlePaint)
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

    /**
     * Smooth sinusoidal thunderstorm flash envelope (Row 7 Bão):
     * gradual build -> warm golden core + electric plasma peak -> gentle soothing fade.
     */
    private fun computeThunderEnvelope(animTimeSec: Float): Float {
        val phase = (animTimeSec * 0.185f) % 1.0f // ~5.4s calm storm arc
        return computeSeamlessThunderEnvelope(phase)
    }

    private fun computeSeamlessThunderEnvelope(loopProgress: Float): Float {
        val p = loopProgress.coerceIn(0f, 1f)
        return when {
            p < 0.14f -> 0f
            p < 0.44f -> {
                val t = (p - 0.14f) / 0.30f
                sin(t * PI.toFloat() * 0.5f).pow(1.4f)
            }
            p < 0.60f -> {
                // Subtle breathing peak across frames 7..10
                val t = (p - 0.44f) / 0.16f
                0.86f + 0.14f * sin(t * PI.toFloat())
            }
            p < 0.86f -> {
                val t = (p - 0.60f) / 0.26f
                cos(t * PI.toFloat() * 0.5f).pow(1.3f)
            }
            else -> 0f
        }.coerceIn(0f, 1f)
    }

    // ==================== SEAMLESS 48-FRAME WIDGET ANIMATION (loopProgress: 0f..1f) ====================

    @Synchronized
    fun drawWidgetAnimatedWeatherLayer(
        canvas: Canvas,
        bounds: RectF,
        sceneCx: Float,
        sceneCy: Float,
        effect: WeatherEffectType,
        isDay: Boolean,
        loopProgress: Float,
        scaleMultiplier: Float = 1.92f,
        context: Context? = null,
        wmoCode: Int? = null
    ) {
        val p = loopProgress.coerceIn(0f, 1f)
        val tau = (2.0 * PI * p).toFloat()
        val effectiveDay = if (effect == WeatherEffectType.NIGHT_SKY) false else isDay

        drawWidgetSkyAccentsSeamless(canvas, bounds, effect, effectiveDay, p, tau)
        drawWidgetSceneSeamless(
            canvas = canvas,
            cx = sceneCx,
            cy = sceneCy,
            effect = effect,
            effectiveDay = effectiveDay,
            loopProgress = p,
            tau = tau,
            scaleMultiplier = scaleMultiplier,
            context = context,
            wmoCode = wmoCode
        )
        drawWidgetParticlesSeamless(canvas, bounds, effect, p, tau)
    }

    private fun drawWidgetSkyAccentsSeamless(
        canvas: Canvas,
        bounds: RectF,
        effect: WeatherEffectType,
        effectiveDay: Boolean,
        loopProgress: Float,
        tau: Float
    ) {
        if (!effectiveDay && (
                effect == WeatherEffectType.NIGHT_SKY ||
                effect == WeatherEffectType.CLEAR_SKY ||
                effect == WeatherEffectType.PARTLY_CLOUDY
            )
        ) {
            drawAnimatedStarsBackdrop(
                canvas = canvas,
                bounds = bounds,
                effect = effect,
                loopProgress = loopProgress,
                crossFade = true
            )
        }

        if (effectiveDay && effect == WeatherEffectType.CLEAR_SKY) {
            for (i in 0 until MOTE_COUNT) {
                val mx = bounds.left + ((moteX[i] + loopProgress) % 1.0f) * bounds.width()
                val my = bounds.top + moteY[i] * bounds.height() + sin(tau + i) * 5.5f
                val alpha = (56 + 34 * sin(tau + i)).roundToInt().coerceIn(18, 100)
                particlePaint.reset()
                particlePaint.isAntiAlias = true
                particlePaint.color = Color.argb(alpha, 255, 236, 175)
                canvas.drawCircle(mx, my, 1.8f + (i % 3) * 0.9f, particlePaint)
            }
        }

        if (effect == WeatherEffectType.PARTLY_CLOUDY ||
            effect == WeatherEffectType.CLOUDY ||
            effect == WeatherEffectType.FOG
        ) {
            drawAnimatedCloudBackdrop(
                canvas = canvas,
                bounds = bounds,
                effect = effect,
                effectiveDay = effectiveDay,
                loopProgress = loopProgress,
                crossFade = true
            )
        }

        if (usesSecondCloudLayer(effect)) {
            drawAnimatedCloudLayer2(
                canvas = canvas,
                bounds = bounds,
                effect = effect,
                effectiveDay = effectiveDay,
                loopProgress = loopProgress,
                crossFade = true
            )
        }
    }

    private fun usesSecondCloudLayer(effect: WeatherEffectType): Boolean {
        return effect == WeatherEffectType.PARTLY_CLOUDY ||
            effect == WeatherEffectType.CLOUDY ||
            effect == WeatherEffectType.DRIZZLE ||
            effect == WeatherEffectType.RAIN ||
            effect == WeatherEffectType.HEAVY_RAIN ||
            effect == WeatherEffectType.THUNDERSTORM
    }

    private fun usesDaySunray(effect: WeatherEffectType): Boolean {
        return effect == WeatherEffectType.CLEAR_SKY ||
            effect == WeatherEffectType.PARTLY_CLOUDY ||
            effect == WeatherEffectType.FOG ||
            effect == WeatherEffectType.DRIZZLE ||
            effect == WeatherEffectType.RAIN ||
            effect == WeatherEffectType.HEAVY_RAIN ||
            effect == WeatherEffectType.SNOW
    }

    private fun drawSunrayBehindSun(
        canvas: Canvas,
        iconCx: Float,
        iconCy: Float,
        breatheScale: Float,
        effect: WeatherEffectType,
        phaseAngle: Float,
        animProgress: Float,
        isSeamlessLoop: Boolean
    ) {
        // Center aligned directly behind the sun sphere inside each daytime icon (512px -> 212f scale)
        val sunOffsetX = when (effect) {
            WeatherEffectType.PARTLY_CLOUDY -> 1.2f
            WeatherEffectType.FOG -> 1.3f
            WeatherEffectType.DRIZZLE -> -0.5f
            WeatherEffectType.RAIN -> 1.5f
            WeatherEffectType.HEAVY_RAIN -> -22.1f
            WeatherEffectType.SNOW -> -1.6f
            else -> 0f
        }
        val sunOffsetY = when (effect) {
            WeatherEffectType.PARTLY_CLOUDY -> -5.9f
            WeatherEffectType.FOG -> -5.1f
            WeatherEffectType.DRIZZLE -> -14.3f
            WeatherEffectType.RAIN -> -15.4f
            WeatherEffectType.HEAVY_RAIN -> -29.5f
            WeatherEffectType.SNOW -> -15.1f
            else -> 0f
        }
        val sunCx = iconCx + sunOffsetX * breatheScale
        val sunCy = iconCy + sunOffsetY * breatheScale

        val sizeScale = when (effect) {
            WeatherEffectType.CLEAR_SKY -> 1.0f
            WeatherEffectType.PARTLY_CLOUDY -> 0.74f
            WeatherEffectType.DRIZZLE -> 0.72f
            WeatherEffectType.FOG, WeatherEffectType.RAIN -> 0.70f
            WeatherEffectType.HEAVY_RAIN, WeatherEffectType.SNOW -> 0.58f
            else -> 0.74f
        }

        // Opacity rules:
        // - CLEAR_SKY: 0.80f
        // - PARTLY_CLOUDY & DRIZZLE: 0.595f (equal)
        // - FOG & RAIN: 10% lower than PARTLY_CLOUDY => 0.595f * 0.90f = 0.5355f (equal)
        // - HEAVY_RAIN & SNOW: weakest => 0.385f
        val partlyOpacity = 0.595f
        val fogAndRainOpacity = partlyOpacity * 0.90f
        val opacityScale = when (effect) {
            WeatherEffectType.CLEAR_SKY -> 0.80f
            WeatherEffectType.PARTLY_CLOUDY,
            WeatherEffectType.DRIZZLE -> partlyOpacity
            WeatherEffectType.FOG,
            WeatherEffectType.RAIN -> fogAndRainOpacity
            WeatherEffectType.HEAVY_RAIN,
            WeatherEffectType.SNOW -> 0.385f
            else -> partlyOpacity
        }

        val pulseA = 0.5f + 0.5f * sin(phaseAngle)
        val pulseB = 0.5f + 0.5f * cos(phaseAngle)
        val maskRadius = 345f

        canvas.save()
        canvas.translate(sunCx, sunCy)
        // Expand sunray frame horizontally (1.38x) while keeping vertical extent compact (0.86x) inside widget borders
        canvas.scale(1.38f * sizeScale, 0.86f * sizeScale)

        val layer = canvas.saveLayer(-maskRadius, -maskRadius, maskRadius, maskRadius, null)

        // Glowing solar core spot (fx_sunray_02) layered for warm center luminosity
        HtcWeatherAssets.sunrayFrame(2)?.let { spotBmp ->
            val spotOuterAlpha = ((230 + 25 * pulseA) * opacityScale).roundToInt().coerceIn(0, 255)
            val spotInnerAlpha = ((210 + 30 * pulseA) * opacityScale).roundToInt().coerceIn(0, 255)
            val breathe = 0.97f + 0.06f * pulseA
            drawBitmapCentered(
                canvas = canvas,
                bmp = spotBmp,
                cx = 0f,
                cy = 0f,
                targetWidth = 500f * breathe,
                alpha = spotOuterAlpha
            )
            drawBitmapCentered(
                canvas = canvas,
                bmp = spotBmp,
                cx = 0f,
                cy = 0f,
                targetWidth = 420f * breathe,
                alpha = spotInnerAlpha
            )
        }

        // Primary 12-ray sunburst (fx_sunray_00, 6-fold rotational symmetry -> 60 deg seamless loop)
        HtcWeatherAssets.sunrayFrame(0)?.let { rayABmp ->
            val rayAOuterAlpha = ((225 + 30 * pulseA) * opacityScale).roundToInt().coerceIn(0, 255)
            val rayAInnerAlpha = ((185 + 35 * pulseA) * opacityScale).roundToInt().coerceIn(0, 255)
            val rotA = if (isSeamlessLoop) animProgress * 60f else (animProgress * 5.2f) % 360f
            val scaleA = 0.98f + 0.04f * pulseA
            drawBitmapCentered(
                canvas = canvas,
                bmp = rayABmp,
                cx = 0f,
                cy = 0f,
                targetWidth = 600f * scaleA,
                alpha = rayAOuterAlpha,
                rotationDeg = rotA
            )
            drawBitmapCentered(
                canvas = canvas,
                bmp = rayABmp,
                cx = 0f,
                cy = 0f,
                targetWidth = 600f * scaleA,
                alpha = rayAOuterAlpha,
                rotationDeg = rotA
            )
            drawBitmapCentered(
                canvas = canvas,
                bmp = rayABmp,
                cx = 0f,
                cy = 0f,
                targetWidth = 540f * scaleA,
                alpha = rayAInnerAlpha,
                rotationDeg = rotA
            )
        }

        // Secondary 8-ray sunburst (fx_sunray_01, 8-fold symmetry -> -45 deg seamless loop)
        HtcWeatherAssets.sunrayFrame(1)?.let { rayBBmp ->
            val rayBOuterAlpha = ((225 + 30 * pulseB) * opacityScale).roundToInt().coerceIn(0, 255)
            val rayBInnerAlpha = ((185 + 35 * pulseB) * opacityScale).roundToInt().coerceIn(0, 255)
            val rotB = if (isSeamlessLoop) -animProgress * 45f else (-animProgress * 3.9f) % 360f
            val scaleB = 0.98f + 0.04f * pulseB
            drawBitmapCentered(
                canvas = canvas,
                bmp = rayBBmp,
                cx = 0f,
                cy = 0f,
                targetWidth = 650f * scaleB,
                alpha = rayBOuterAlpha,
                rotationDeg = rotB
            )
            drawBitmapCentered(
                canvas = canvas,
                bmp = rayBBmp,
                cx = 0f,
                cy = 0f,
                targetWidth = 650f * scaleB,
                alpha = rayBOuterAlpha,
                rotationDeg = rotB
            )
            drawBitmapCentered(
                canvas = canvas,
                bmp = rayBBmp,
                cx = 0f,
                cy = 0f,
                targetWidth = 590f * scaleB,
                alpha = rayBInnerAlpha,
                rotationDeg = rotB
            )
        }

        // Smooth radial falloff: brighter near sun center, gradually fading to 0 toward edges
        sunMaskPaint.reset()
        sunMaskPaint.isAntiAlias = true
        sunMaskPaint.shader = sunMaskShader
        sunMaskPaint.xfermode = dstInXfer
        canvas.drawRect(-maskRadius, -maskRadius, maskRadius, maskRadius, sunMaskPaint)
        sunMaskPaint.xfermode = null
        sunMaskPaint.shader = null

        canvas.restoreToCount(layer)
        canvas.restore()
    }

    private fun drawAnimatedStarsBackdrop(
        canvas: Canvas,
        bounds: RectF,
        effect: WeatherEffectType,
        loopProgress: Float,
        crossFade: Boolean
    ) {
        // Partly Cloudy night opacity is 20% lower than Clear Night
        val opacityScale = if (effect == WeatherEffectType.PARTLY_CLOUDY) 0.80f else 1.0f
        val targetAlpha = (235 * opacityScale).roundToInt().coerceIn(0, 255)

        reusableRect.set(bounds.left, bounds.top, bounds.right, bounds.bottom)

        if (crossFade) {
            val framePos = (((loopProgress % 1f) + 1f) % 1f) * 16f
            val idxA = framePos.toInt() % 16
            val idxB = (idxA + 1) % 16
            val frac = framePos - framePos.toInt()
            val bmpA = HtcWeatherAssets.starFrame(idxA)
            val bmpB = HtcWeatherAssets.starFrame(idxB)
            if (bmpA != null || bmpB != null) {
                val alphaA = (targetAlpha * (1f - frac)).roundToInt().coerceIn(0, 255)
                val alphaB = (targetAlpha * frac).roundToInt().coerceIn(0, 255)
                if (bmpA != null && alphaA > 2) {
                    drawBitmapRect(canvas, bmpA, bounds.left, bounds.top, bounds.right, bounds.bottom, alpha = alphaA)
                }
                if (bmpB != null && alphaB > 2) {
                    drawBitmapRect(canvas, bmpB, bounds.left, bounds.top, bounds.right, bounds.bottom, alpha = alphaB)
                }
                return
            }
        } else {
            val frameIdx = (((loopProgress * 16f).roundToInt() % 16) + 16) % 16
            val bmp = HtcWeatherAssets.starFrame(frameIdx)
            if (bmp != null) {
                drawBitmapRect(canvas, bmp, bounds.left, bounds.top, bounds.right, bounds.bottom, alpha = targetAlpha)
                return
            }
        }

        // Procedural fallback if bitmaps are unavailable (e.g. JVM unit tests)
        val tau = (2.0 * PI * loopProgress).toFloat()
        for (i in 0 until STAR_COUNT) {
            val twinkle = 0.42f + 0.58f * sin(tau + starPhase[i])
            val alpha = (185 * twinkle * opacityScale).roundToInt().coerceIn(20, 215)
            particlePaint.reset()
            particlePaint.isAntiAlias = true
            particlePaint.color = if (i % 4 == 0) {
                Color.argb(alpha, 185, 228, 255)
            } else {
                Color.argb(alpha, 244, 250, 255)
            }
            val sx = bounds.left + starX[i] * bounds.width()
            val sy = bounds.top + starY[i] * bounds.height()
            canvas.drawCircle(sx, sy, starSize[i], particlePaint)
        }
    }

    private fun drawAnimatedCloudBackdrop(
        canvas: Canvas,
        bounds: RectF,
        effect: WeatherEffectType,
        effectiveDay: Boolean,
        loopProgress: Float,
        crossFade: Boolean
    ) {
        val targetAlpha = when (effect) {
            WeatherEffectType.PARTLY_CLOUDY -> 36
            WeatherEffectType.CLOUDY -> 48
            WeatherEffectType.FOG -> 128
            else -> 0
        }
        if (targetAlpha <= 0) return

        val filter = if (!effectiveDay) nightTintFilter else null

        reusableRect.set(bounds.left, bounds.top, bounds.right, bounds.bottom)

        if (crossFade) {
            val framePos = (((loopProgress % 1f) + 1f) % 1f) * 16f
            val idxA = framePos.toInt() % 16
            val idxB = (idxA + 1) % 16
            val frac = framePos - framePos.toInt()
            val bmpA = HtcWeatherAssets.fogFrame(idxA)
            val bmpB = HtcWeatherAssets.fogFrame(idxB)
            if (bmpA != null || bmpB != null) {
                val alphaA = (targetAlpha * (1f - frac)).roundToInt().coerceIn(0, 255)
                val alphaB = (targetAlpha * frac).roundToInt().coerceIn(0, 255)
                if (bmpA != null && alphaA > 2) {
                    bitmapPaint.reset()
                    bitmapPaint.isAntiAlias = true
                    bitmapPaint.isFilterBitmap = true
                    bitmapPaint.alpha = alphaA
                    bitmapPaint.colorFilter = filter
                    canvas.drawBitmap(bmpA, null, reusableRect, bitmapPaint)
                }
                if (bmpB != null && alphaB > 2) {
                    bitmapPaint.reset()
                    bitmapPaint.isAntiAlias = true
                    bitmapPaint.isFilterBitmap = true
                    bitmapPaint.alpha = alphaB
                    bitmapPaint.colorFilter = filter
                    canvas.drawBitmap(bmpB, null, reusableRect, bitmapPaint)
                }
                bitmapPaint.colorFilter = null
            } else {
                drawFallbackOverlayFog(canvas, bounds, loopProgress * 2f * PI.toFloat())
            }
        } else {
            val frameIdx = (((loopProgress * 16f).roundToInt() % 16) + 16) % 16
            val bmp = HtcWeatherAssets.fogFrame(frameIdx)
            if (bmp != null) {
                bitmapPaint.reset()
                bitmapPaint.isAntiAlias = true
                bitmapPaint.isFilterBitmap = true
                bitmapPaint.alpha = targetAlpha
                bitmapPaint.colorFilter = filter
                canvas.drawBitmap(bmp, null, reusableRect, bitmapPaint)
                bitmapPaint.colorFilter = null
            } else {
                drawFallbackOverlayFog(canvas, bounds, loopProgress * 2f * PI.toFloat())
            }
        }
    }

    private fun drawAnimatedCloudLayer2(
        canvas: Canvas,
        bounds: RectF,
        effect: WeatherEffectType,
        effectiveDay: Boolean,
        loopProgress: Float,
        crossFade: Boolean
    ) {
        // Crisp cloud opacity reduced by 15% from previous layer values
        val targetAlpha = when (effect) {
            WeatherEffectType.PARTLY_CLOUDY -> 109
            WeatherEffectType.DRIZZLE -> 119
            WeatherEffectType.RAIN -> 129
            WeatherEffectType.CLOUDY -> 136
            WeatherEffectType.HEAVY_RAIN,
            WeatherEffectType.THUNDERSTORM -> 143
            else -> 0
        }
        if (targetAlpha <= 0) return

        val filter = if (!effectiveDay || effect == WeatherEffectType.THUNDERSTORM) nightTintFilter else null

        if (crossFade) {
            val framePos = (((loopProgress % 1f) + 1f) % 1f) * 16f
            val idxA = framePos.toInt() % 16
            val idxB = (idxA + 1) % 16
            val frac = framePos - framePos.toInt()
            val bmpA = HtcWeatherAssets.cloudFrame(idxA)
            val bmpB = HtcWeatherAssets.cloudFrame(idxB)
            if (bmpA != null || bmpB != null) {
                // Align adjacent 1/16th-shifted cloud frames at the exact sub-pixel midpoint to prevent blur/ghosting
                val stepShift = bounds.width() / 16f
                val alphaA = (targetAlpha * (1f - frac)).roundToInt().coerceIn(0, 255)
                val alphaB = (targetAlpha * frac).roundToInt().coerceIn(0, 255)
                if (bmpA != null && alphaA > 2) {
                    val shiftA = frac * stepShift
                    reusableRect.set(bounds.left + shiftA, bounds.top, bounds.right + shiftA, bounds.bottom)
                    bitmapPaint.reset()
                    bitmapPaint.isAntiAlias = true
                    bitmapPaint.isFilterBitmap = true
                    bitmapPaint.alpha = alphaA
                    bitmapPaint.colorFilter = filter
                    canvas.drawBitmap(bmpA, null, reusableRect, bitmapPaint)
                }
                if (bmpB != null && alphaB > 2) {
                    val shiftB = -(1f - frac) * stepShift
                    reusableRect.set(bounds.left + shiftB, bounds.top, bounds.right + shiftB, bounds.bottom)
                    bitmapPaint.reset()
                    bitmapPaint.isAntiAlias = true
                    bitmapPaint.isFilterBitmap = true
                    bitmapPaint.alpha = alphaB
                    bitmapPaint.colorFilter = filter
                    canvas.drawBitmap(bmpB, null, reusableRect, bitmapPaint)
                }
                bitmapPaint.colorFilter = null
            }
        } else {
            reusableRect.set(bounds.left, bounds.top, bounds.right, bounds.bottom)
            val frameIdx = (((loopProgress * 16f).roundToInt() % 16) + 16) % 16
            val bmp = HtcWeatherAssets.cloudFrame(frameIdx)
            if (bmp != null) {
                bitmapPaint.reset()
                bitmapPaint.isAntiAlias = true
                bitmapPaint.isFilterBitmap = true
                bitmapPaint.alpha = targetAlpha
                bitmapPaint.colorFilter = filter
                canvas.drawBitmap(bmp, null, reusableRect, bitmapPaint)
                bitmapPaint.colorFilter = null
            }
        }
    }

    private fun drawWidgetSceneSeamless(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        effect: WeatherEffectType,
        effectiveDay: Boolean,
        loopProgress: Float,
        tau: Float,
        scaleMultiplier: Float = 1.92f,
        context: Context? = null,
        wmoCode: Int? = null
    ) {
        drawUnifiedWeatherIconScene(
            canvas = canvas,
            cx = cx,
            cy = cy,
            effect = effect,
            effectiveDay = effectiveDay,
            phaseAngle = tau,
            animProgress = loopProgress,
            isSeamlessLoop = true,
            scaleMultiplier = scaleMultiplier,
            wmoCode = wmoCode,
            context = context,
            useHwiFrames = context != null
        )
    }

    private fun drawWidgetParticlesSeamless(
        canvas: Canvas,
        bounds: RectF,
        effect: WeatherEffectType,
        loopProgress: Float,
        tau: Float
    ) {
        when (effect) {
            WeatherEffectType.FOG -> {
                val fogBank = HtcWeatherAssets.fogBank
                val fogMist = HtcWeatherAssets.fogMist
                if (fogBank != null || fogMist != null) {
                    for (band in 0 until 3) {
                        val bmp = if (band % 2 == 0) (fogMist ?: fogBank) else (fogBank ?: fogMist)
                        if (bmp != null) {
                            val dir = if (band % 2 == 0) 1f else -1f
                            val shift = sin(tau + band * 1.4f) * 40f * dir
                            val bx = bounds.centerX() + shift + (band - 1) * 230f
                            val by = bounds.top + bounds.height() * (0.30f + band * 0.22f)
                            drawBitmapCentered(canvas, bmp, bx, by, targetWidth = 580f, alpha = 66)
                        }
                    }
                } else {
                    drawFallbackOverlayFog(canvas, bounds, tau)
                }
            }

            WeatherEffectType.DRIZZLE,
            WeatherEffectType.RAIN,
            WeatherEffectType.HEAVY_RAIN,
            WeatherEffectType.THUNDERSTORM -> {
                val sheetBmp = if (effect == WeatherEffectType.HEAVY_RAIN || effect == WeatherEffectType.THUNDERSTORM) {
                    HtcWeatherAssets.rainSheetB ?: HtcWeatherAssets.rainSheetA
                } else {
                    HtcWeatherAssets.rainSheetA
                }
                if (sheetBmp != null) {
                    val sheetAlpha = when (effect) {
                        WeatherEffectType.DRIZZLE -> 46
                        WeatherEffectType.RAIN -> 108
                        WeatherEffectType.HEAVY_RAIN -> 154
                        WeatherEffectType.THUNDERSTORM -> 142
                    }
                    val yOff = loopProgress * bounds.height()
                    for (col in 0..3) {
                        val sx = bounds.left + bounds.width() * (0.12f + col * 0.25f)
                        drawBitmapCentered(canvas, sheetBmp, sx, bounds.top + yOff, targetWidth = 540f, alpha = sheetAlpha)
                        drawBitmapCentered(canvas, sheetBmp, sx - 28f, bounds.top + yOff - bounds.height(), targetWidth = 540f, alpha = sheetAlpha)
                    }
                }

                val activeCount = when (effect) {
                    WeatherEffectType.DRIZZLE -> 28
                    WeatherEffectType.RAIN -> 48
                    WeatherEffectType.HEAVY_RAIN -> RAIN_COUNT
                    WeatherEffectType.THUNDERSTORM -> 62
                }
                val cycleMul = 1
                val slantPx = when (effect) {
                    WeatherEffectType.DRIZZLE -> -6f
                    WeatherEffectType.RAIN -> -11f
                    WeatherEffectType.HEAVY_RAIN -> -17f
                    WeatherEffectType.THUNDERSTORM -> -15f
                }
                val lenScale = when (effect) {
                    WeatherEffectType.DRIZZLE -> 0.66f
                    WeatherEffectType.RAIN -> 1.15f
                    WeatherEffectType.HEAVY_RAIN -> 1.38f
                    WeatherEffectType.THUNDERSTORM -> 1.28f
                }
                val baseAlpha = when (effect) {
                    WeatherEffectType.DRIZZLE -> 122
                    WeatherEffectType.RAIN -> 156
                    WeatherEffectType.HEAVY_RAIN -> 182
                    WeatherEffectType.THUNDERSTORM -> 174
                }

                particlePaint.reset()
                particlePaint.isAntiAlias = true
                particlePaint.strokeCap = Paint.Cap.ROUND
                for (i in 0 until activeCount) {
                    val yNorm = (rainY[i] + loopProgress * cycleMul) % 1.0f
                    val fade = smoothVerticalFade(yNorm)
                    val xShift = yNorm * slantPx * 2.2f
                    val px = bounds.left + ((rainX[i] * bounds.width() + xShift + bounds.width()) % bounds.width())
                    val py = bounds.top + yNorm * bounds.height()
                    val len = rainLen[i] * lenScale
                    val isForeground = (i % 3 == 0)
                    val a = ((baseAlpha + (i % 54)) * fade).roundToInt().coerceIn(0, 240)
                    if (a > 4) {
                        particlePaint.color = if (isForeground) {
                            Color.argb(a, 236, 248, 255)
                        } else {
                            Color.argb(a, 204, 236, 255)
                        }
                        particlePaint.strokeWidth = when (effect) {
                            WeatherEffectType.DRIZZLE -> if (isForeground) 1.9f else 1.5f
                            WeatherEffectType.RAIN -> if (isForeground) 2.5f else 2.0f
                            else -> if (isForeground) 3.0f else 2.3f
                        }
                        canvas.drawLine(px, py, px + slantPx * 0.45f, py + len, particlePaint)
                    }
                }

                if (effect == WeatherEffectType.THUNDERSTORM) {
                    val flash = computeSeamlessThunderEnvelope(loopProgress)
                    if (flash > 0.04f) {
                        skyWashPaint.reset()
                        skyWashPaint.isAntiAlias = true
                        skyWashPaint.color = Color.argb((flash * 48).roundToInt(), 218, 236, 255)
                        canvas.drawRect(bounds, skyWashPaint)
                    }
                }
            }

            WeatherEffectType.SNOW -> {
                val crystal = HtcWeatherAssets.snowCrystal
                val simple = HtcWeatherAssets.snowWhite ?: crystal
                val bokeh = HtcWeatherAssets.snowBokeh
                for (i in 0 until SNOW_COUNT) {
                    val yNorm = (snowY[i] + loopProgress) % 1.0f
                    val sway = sin(tau + snowPhase[i]) * 13f
                    val px = bounds.left + ((snowX[i] * bounds.width() + sway + bounds.width()) % bounds.width())
                    val py = bounds.top + yNorm * bounds.height()
                    val size = snowSize[i]
                    val rot = sin(tau + i) * 16f
                    val verticalFade = smoothVerticalFade(yNorm)
                    val bmp = when {
                        i % 4 == 0 && bokeh != null -> bokeh
                        i % 2 == 0 && crystal != null -> crystal
                        else -> simple
                    }
                    val alpha = ((if (bmp === bokeh) 215 else 252) * verticalFade).roundToInt().coerceIn(0, 255)
                    if (alpha > 4) {
                        if (bmp != null) {
                            drawBitmapCentered(canvas, bmp, px, py, targetWidth = size, alpha = alpha, rotationDeg = rot)
                        } else {
                            particlePaint.reset()
                            particlePaint.isAntiAlias = true
                            particlePaint.color = Color.argb(alpha, 245, 252, 255)
                            canvas.drawCircle(px, py, size * 0.26f, particlePaint)
                        }
                    }
                }
            }

            else -> Unit
        }
    }
}
