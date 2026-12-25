package com.example.graphics

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.os.Build
import kotlin.math.roundToInt

/**
 * Module A — Static Glass Renderer.
 *
 * Implements the 6-layer MagicOS-inspired Liquid Glass pipeline purely with
 * hardware-accelerated Canvas 2D primitives, cached gradients, and layered translucent strokes:
 *   Layer 1: Background / floating contact shadow
 *   Layer 2: Translucent glass base
 *   Layer 3: Subtle gradient & molded meniscus cushion
 *   Layer 4: Inner highlight / caustic bounce
 *   Layer 5: Glass border (micro-contour + perimeter hairline)
 *   Layer 6: Specular corner catchlights
 *
 * ZERO real-time blur, ZERO BlurMaskFilter, ZERO real-time refraction shaders.
 */
object StaticGlassRenderer {

    /**
     * Centralized MagicOS Liquid Glass visual tokens.
     */
    object Tokens {
        const val OUTER_SHELL_BASE_FLOOR = 4
        const val INNER_PANEL_BASE_FLOOR = 3
        const val OUTER_SHELL_MAX_TINT = 36f
        const val INNER_PANEL_MAX_TINT = 28f

        // Shared location pin green (#22C55E) used by all 12 widget renderers and XML vector icons.
        const val LOCATION_PIN_COLOR_ARGB: Int = 0xFF22C55E.toInt()

        // Softer glass border stroke opacities (~50% of original alpha) for smooth AA edges with zero new effects.
        const val OUTER_DARK_CONTOUR_ALPHA = 38
        const val INNER_DARK_CONTOUR_ALPHA = 22
        val OUTER_INNER_RIDGE_ALPHAS = intArrayOf(102, 36, 18, 38, 99)
        val INNER_INNER_RIDGE_ALPHAS = intArrayOf(80, 26, 13, 28, 77)
        val OUTER_SPECULAR_RIM_ALPHAS = intArrayOf(112, 66, 36, 68, 108)
        val INNER_SPECULAR_RIM_ALPHAS = intArrayOf(91, 49, 26, 51, 88)
        val TILE_SPECULAR_RIM_ALPHAS = intArrayOf(91, 41, 28, 43, 83)

        val SKY_SHEEN_TOP = Color.rgb(214, 228, 248)
        val CAUSTIC_BOTTOM_TINT = Color.rgb(220, 214, 228)
        val MENISCUS_TOP_COLOR = Color.rgb(226, 238, 255)
        val MENISCUS_BOTTOM_COLOR = Color.rgb(255, 248, 254)
        val REFRACTION_WALL_DARK = Color.rgb(4, 8, 16)

        val STOPS_EVEN_3 = floatArrayOf(0f, 0.5f, 1f)
        val STOPS_TILE_RIM_4 = floatArrayOf(0f, 0.34f, 0.68f, 1f)
        val STOPS_CORNER_4 = floatArrayOf(0f, 0.22f, 0.78f, 1f)
        val STOPS_RIM_5 = floatArrayOf(0f, 0.18f, 0.50f, 0.82f, 1f)
        val STOPS_WALL_5 = floatArrayOf(0f, 0.16f, 0.50f, 0.84f, 1f)
        val STOPS_MENISCUS_5 = floatArrayOf(0f, 0.16f, 0.50f, 0.84f, 1f)
        val STOPS_DIGIT_RIM_4 = floatArrayOf(0f, 0.32f, 0.68f, 1f)
        val STOPS_DOT_4 = floatArrayOf(0f, 0.45f, 0.78f, 1f)
        val STOPS_SOFT_RADIAL_3 = floatArrayOf(0f, 0.45f, 1f)
    }

    /**
     * Renders the complete 6-layer crystal-clear static Liquid Glass slab with zero blur filters.
     */
    fun drawGlassSlab(
        canvas: Canvas,
        path: Path,
        bounds: RectF,
        baseTopColor: Int,
        baseBottomColor: Int,
        opacity: Float,
        cornerBevelWidth: Float = 1.25f,
        isOuterShell: Boolean = false
    ) {
        if (bounds.isEmpty) return
        if (isOuterShell && com.example.widget.HonorGlassMode.isOuterGlassSuppressed()) return
        val scratch = MemoryManagementEngine.acquireScratch()
        val fillPaint = scratch.fillPaint
        val borderPaint = scratch.strokePaint
        val tintScale = opacity.coerceIn(0f, 1f)
        val minDim = minOf(bounds.width(), bounds.height())

        // Layer 1 — Background / soft floating contact shadow (layered translucent strokes, no blur)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && isOuterShell) {
            canvas.save()
            canvas.clipOutPath(path)
            canvas.translate(0f, 4.5f)
            borderPaint.reset()
            borderPaint.isAntiAlias = true
            borderPaint.style = Paint.Style.STROKE
            borderPaint.strokeJoin = Paint.Join.ROUND
            borderPaint.strokeCap = Paint.Cap.ROUND
            drawSoftFeatheredPathStroke(
                canvas = canvas,
                path = path,
                coreWidth = 10f,
                spreadWidth = 22f,
                color = Color.argb(66, 0, 0, 0),
                paint = borderPaint
            )
            canvas.restore()
        }

        // Layer 2 — Translucent Glass Base (clear center, gentle tint from opacity)
        fillPaint.reset()
        fillPaint.isAntiAlias = true
        fillPaint.style = Paint.Style.FILL
        val maxAlpha = if (isOuterShell) Tokens.OUTER_SHELL_MAX_TINT else Tokens.INNER_PANEL_MAX_TINT
        val baseFloor = if (isOuterShell) Tokens.OUTER_SHELL_BASE_FLOOR else Tokens.INNER_PANEL_BASE_FLOOR
        val topAlpha = (baseFloor + tintScale * maxAlpha).roundToInt().coerceIn(3, 42)
        val midAlpha = (baseFloor * 0.35f + tintScale * maxAlpha * 0.22f).roundToInt().coerceIn(1, 18)
        val botAlpha = (baseFloor + 1 + tintScale * maxAlpha * 0.80f).roundToInt().coerceIn(4, 38)

        val topTint = blendColors(baseTopColor, Tokens.SKY_SHEEN_TOP, 0.24f)
        val midTint = blendColors(baseTopColor, baseBottomColor, 0.5f)
        val botTint = blendColors(baseBottomColor, Tokens.CAUSTIC_BOTTOM_TINT, 0.16f)
        fillPaint.shader = MemoryManagementEngine.getOrCreateLinearGradient(
            bounds.left, bounds.top, bounds.left, bounds.bottom,
            intArrayOf(
                withAlpha(topTint, topAlpha),
                withAlpha(midTint, midAlpha),
                withAlpha(botTint, botAlpha)
            ),
            Tokens.STOPS_EVEN_3
        )
        canvas.drawPath(path, fillPaint)
        fillPaint.shader = null

        // Layers 3, 4 & 6 clipped cleanly inside the slab contour
        canvas.save()
        canvas.clipPath(path)

        borderPaint.reset()
        borderPaint.isAntiAlias = true
        borderPaint.style = Paint.Style.STROKE
        borderPaint.strokeJoin = Paint.Join.ROUND
        borderPaint.strokeCap = Paint.Cap.ROUND

        // Layer 3 — Subtle gradient meniscus cushion + dark molded glass thickness wall
        val meniscusBaseW = (minDim * if (isOuterShell) 0.068f else 0.052f).coerceIn(16f, 48f)
        val meniscusShader = MemoryManagementEngine.getOrCreateLinearGradient(
            bounds.left, bounds.top, bounds.left, bounds.bottom,
            intArrayOf(
                Color.argb(if (isOuterShell) 86 else 64, 226, 238, 255),
                Color.argb(if (isOuterShell) 18 else 12, 208, 224, 246),
                Color.TRANSPARENT,
                Color.argb(if (isOuterShell) 16 else 12, 232, 224, 238),
                Color.argb(if (isOuterShell) 76 else 56, 255, 248, 254)
            ),
            Tokens.STOPS_MENISCUS_5
        )
        borderPaint.shader = meniscusShader
        drawLayeredShaderPath(canvas, path, meniscusBaseW, borderPaint, floatArrayOf(1.45f, 1.0f, 0.58f), floatArrayOf(0.22f, 0.36f, 0.42f))

        val wallBaseW = (minDim * if (isOuterShell) 0.036f else 0.028f).coerceIn(10f, 26f)
        val wallShader = MemoryManagementEngine.getOrCreateLinearGradient(
            bounds.left, bounds.top, bounds.left, bounds.bottom,
            intArrayOf(
                Color.argb(if (isOuterShell) 34 else 24, 255, 255, 255),
                Color.argb(if (isOuterShell) 88 else 62, 4, 8, 16),
                Color.argb(if (isOuterShell) 104 else 72, 4, 8, 16),
                Color.argb(if (isOuterShell) 92 else 64, 6, 8, 16),
                Color.argb(if (isOuterShell) 32 else 22, 255, 250, 255)
            ),
            Tokens.STOPS_WALL_5
        )
        borderPaint.shader = wallShader
        drawLayeredShaderPath(canvas, path, wallBaseW, borderPaint, floatArrayOf(1.38f, 0.96f, 0.54f), floatArrayOf(0.24f, 0.38f, 0.44f))

        // Layer 4 — Inner caustic reflection band + crisp wet-glass inner ridge highlight
        val causticBaseW = (minDim * if (isOuterShell) 0.014f else 0.011f).coerceIn(4.5f, 10.5f)
        val causticShader = MemoryManagementEngine.getOrCreateLinearGradient(
            bounds.left, bounds.top, bounds.left, bounds.bottom,
            intArrayOf(
                Color.argb(if (isOuterShell) 156 else 118, 240, 248, 255),
                Color.argb(if (isOuterShell) 42 else 30, 214, 232, 252),
                Color.argb(if (isOuterShell) 24 else 18, 206, 222, 242),
                Color.argb(if (isOuterShell) 46 else 32, 242, 234, 246),
                Color.argb(if (isOuterShell) 148 else 112, 255, 248, 255)
            ),
            Tokens.STOPS_RIM_5
        )
        borderPaint.shader = causticShader
        drawLayeredShaderPath(canvas, path, causticBaseW, borderPaint, floatArrayOf(1.5f, 0.85f), floatArrayOf(0.32f, 0.68f))

        // Layer 6 — Specular diagonal corner catchlight arcs
        val diagMainShader = MemoryManagementEngine.getOrCreateLinearGradient(
            bounds.left, bounds.top, bounds.right, bounds.bottom,
            intArrayOf(
                Color.argb(if (isOuterShell) 216 else 172, 255, 255, 255),
                Color.TRANSPARENT,
                Color.TRANSPARENT,
                Color.argb(if (isOuterShell) 196 else 156, 255, 250, 255)
            ),
            Tokens.STOPS_CORNER_4
        )
        borderPaint.shader = diagMainShader
        drawLayeredShaderPath(
            canvas, path, if (isOuterShell) 4.2f else 3.2f, borderPaint,
            floatArrayOf(1.35f, 0.82f), floatArrayOf(0.34f, 0.72f)
        )

        val diagCrossShader = MemoryManagementEngine.getOrCreateLinearGradient(
            bounds.right, bounds.top, bounds.left, bounds.bottom,
            intArrayOf(
                Color.argb(if (isOuterShell) 168 else 132, 232, 244, 255),
                Color.TRANSPARENT,
                Color.TRANSPARENT,
                Color.argb(if (isOuterShell) 162 else 128, 252, 242, 250)
            ),
            Tokens.STOPS_CORNER_4
        )
        borderPaint.shader = diagCrossShader
        drawLayeredShaderPath(
            canvas, path, if (isOuterShell) 4.0f else 3.0f, borderPaint,
            floatArrayOf(1.3f, 0.80f), floatArrayOf(0.32f, 0.68f)
        )

        // Crisp inner wet-glass ridge highlight right inside the rim (halved opacity)
        val ridgeAlphas = if (isOuterShell) Tokens.OUTER_INNER_RIDGE_ALPHAS else Tokens.INNER_INNER_RIDGE_ALPHAS
        borderPaint.alpha = 255
        borderPaint.strokeWidth = if (isOuterShell) 2.4f else 1.8f
        borderPaint.shader = MemoryManagementEngine.getOrCreateLinearGradient(
            bounds.left, bounds.top, bounds.left, bounds.bottom,
            intArrayOf(
                Color.argb(ridgeAlphas[0], 255, 255, 255),
                Color.argb(ridgeAlphas[1], 215, 232, 250),
                Color.argb(ridgeAlphas[2], 200, 216, 238),
                Color.argb(ridgeAlphas[3], 240, 234, 248),
                Color.argb(ridgeAlphas[4], 255, 252, 255)
            ),
            Tokens.STOPS_RIM_5
        )
        canvas.drawPath(path, borderPaint)
        canvas.restore()

        // Layer 5 — Soft glass border (outer dark micro-contour + silver-white specular perimeter hairline)
        val rimAlphas = if (isOuterShell) Tokens.OUTER_SPECULAR_RIM_ALPHAS else Tokens.INNER_SPECULAR_RIM_ALPHAS
        borderPaint.reset()
        borderPaint.isAntiAlias = true
        borderPaint.style = Paint.Style.STROKE
        borderPaint.strokeJoin = Paint.Join.ROUND
        borderPaint.strokeWidth = (cornerBevelWidth + 1.4f).coerceIn(2.4f, 3.6f)
        borderPaint.color = Color.argb(
            if (isOuterShell) Tokens.OUTER_DARK_CONTOUR_ALPHA else Tokens.INNER_DARK_CONTOUR_ALPHA,
            0, 0, 0
        )
        canvas.drawPath(path, borderPaint)

        borderPaint.strokeWidth = (cornerBevelWidth * 1.25f).coerceIn(1.5f, 2.3f)
        borderPaint.shader = MemoryManagementEngine.getOrCreateLinearGradient(
            bounds.left, bounds.top, bounds.left, bounds.bottom,
            intArrayOf(
                Color.argb(rimAlphas[0], 255, 255, 255),
                Color.argb(rimAlphas[1], 222, 238, 255),
                Color.argb(rimAlphas[2], 198, 216, 238),
                Color.argb(rimAlphas[3], 240, 234, 248),
                Color.argb(rimAlphas[4], 255, 252, 255)
            ),
            Tokens.STOPS_RIM_5
        )
        canvas.drawPath(path, borderPaint)
        borderPaint.shader = null
    }

    private val tileLayerHits = java.util.concurrent.atomic.AtomicLong(0L)
    private val tileLayerMisses = java.util.concurrent.atomic.AtomicLong(0L)

    data class GlassCacheStats(
        val tileLayerHits: Long,
        val tileLayerMisses: Long
    )

    fun cacheStats(): GlassCacheStats = GlassCacheStats(
        tileLayerHits = tileLayerHits.get(),
        tileLayerMisses = tileLayerMisses.get()
    )

    internal fun resetCacheStatsForTests() {
        tileLayerHits.set(0L)
        tileLayerMisses.set(0L)
    }

    /**
     * Renders a raised glass tile surface by blitting a pre-rendered cached transparent texture
     * (single `drawBitmap` call on cache hits; zero blur filters, zero repeated bevel strokes).
     */
    fun drawGlassTile(
        canvas: Canvas,
        rect: RectF,
        cornerRadius: Float
    ) {
        if (rect.isEmpty) return
        val pad = 12
        val wPx = rect.width().roundToInt().coerceAtLeast(16)
        val hPx = rect.height().roundToInt().coerceAtLeast(16)
        val texW = wPx + pad * 2
        val texH = hPx + pad * 2
        val key = "glass_tile_${wPx}x${hPx}_r${(cornerRadius * 2f).roundToInt()}"

        val cached = MemoryManagementEngine.getBitmap(key)
        if (cached != null) {
            tileLayerHits.incrementAndGet()
            canvas.drawBitmap(cached, rect.left - pad, rect.top - pad, null)
            return
        }

        tileLayerMisses.incrementAndGet()
        val canCache = texW <= 1024 && texH <= 1024
        if (!canCache) {
            drawGlassTileDirect(canvas, rect, cornerRadius)
            return
        }

        val tex = runCatching {
            android.graphics.Bitmap.createBitmap(
                texW,
                texH,
                MemoryManagementEngine.recommendBitmapConfig(hasAlpha = true, preserveColorFidelity = true)
            )
        }.getOrNull()
        if (tex == null) {
            drawGlassTileDirect(canvas, rect, cornerRadius)
            return
        }

        val texCanvas = Canvas(tex)
        val localRect = RectF(pad.toFloat(), pad.toFloat(), (pad + wPx).toFloat(), (pad + hPx).toFloat())
        drawGlassTileDirect(texCanvas, localRect, cornerRadius)
        MemoryManagementEngine.putBitmap(key, tex)
        canvas.drawBitmap(tex, rect.left - pad, rect.top - pad, null)
    }

    private fun drawGlassTileDirect(
        canvas: Canvas,
        rect: RectF,
        cornerRadius: Float
    ) {
        if (rect.isEmpty) return
        val scratch = MemoryManagementEngine.acquireScratch()
        val borderPaint = scratch.strokePaint
        val workPath = scratch.workPath
        val minDim = minOf(rect.width(), rect.height())

        workPath.reset()
        workPath.addRoundRect(rect, cornerRadius, cornerRadius, Path.Direction.CW)

        // Layer 1 — Soft outer floating shadow (zero blur)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            canvas.save()
            canvas.clipOutPath(workPath)
            canvas.translate(0f, 2.5f)
            borderPaint.reset()
            borderPaint.isAntiAlias = true
            borderPaint.style = Paint.Style.STROKE
            drawSoftGlowRoundRect(
                canvas = canvas,
                rect = rect,
                cornerRadius = cornerRadius,
                baseStrokeWidth = 5.5f,
                color = Color.argb(56, 0, 0, 0),
                paint = borderPaint
            )
            canvas.restore()
        }

        // Layers 3, 4 & 6 — Clipped refractive bevel & diagonal corner catchlights
        canvas.save()
        canvas.clipPath(workPath)
        borderPaint.reset()
        borderPaint.isAntiAlias = true
        borderPaint.style = Paint.Style.STROKE

        val bevelW = (minDim * 0.042f).coerceIn(5.5f, 14f)
        borderPaint.shader = MemoryManagementEngine.getOrCreateLinearGradient(
            rect.left, rect.top, rect.left, rect.bottom,
            intArrayOf(
                Color.argb(64, 255, 255, 255),
                Color.argb(38, 6, 10, 18),
                Color.argb(46, 6, 10, 18),
                Color.argb(56, 255, 252, 255)
            ),
            Tokens.STOPS_TILE_RIM_4
        )
        drawLayeredShaderRoundRect(canvas, rect, cornerRadius, bevelW, borderPaint, floatArrayOf(1.42f, 0.86f), floatArrayOf(0.32f, 0.68f))

        borderPaint.shader = MemoryManagementEngine.getOrCreateLinearGradient(
            rect.left, rect.top, rect.right, rect.bottom,
            intArrayOf(
                Color.argb(172, 255, 255, 255),
                Color.TRANSPARENT,
                Color.TRANSPARENT,
                Color.argb(148, 255, 250, 255)
            ),
            Tokens.STOPS_CORNER_4
        )
        drawLayeredShaderRoundRect(canvas, rect, cornerRadius, 2.6f, borderPaint, floatArrayOf(1.35f, 0.82f), floatArrayOf(0.32f, 0.72f))
        canvas.restore()

        // Layer 5 — Soft specular outer hairline rim (halved opacity)
        val tileRim = Tokens.TILE_SPECULAR_RIM_ALPHAS
        borderPaint.reset()
        borderPaint.isAntiAlias = true
        borderPaint.style = Paint.Style.STROKE
        borderPaint.strokeWidth = 1.5f
        borderPaint.shader = MemoryManagementEngine.getOrCreateLinearGradient(
            rect.left, rect.top, rect.left, rect.bottom,
            intArrayOf(
                Color.argb(tileRim[0], 255, 255, 255),
                Color.argb(tileRim[1], 224, 236, 250),
                Color.argb(tileRim[2], 200, 216, 238),
                Color.argb(tileRim[3], 238, 234, 248),
                Color.argb(tileRim[4], 255, 255, 255)
            ),
            Tokens.STOPS_RIM_5
        )
        canvas.drawRoundRect(rect, cornerRadius, cornerRadius, borderPaint)
        borderPaint.shader = null
    }

    /**
     * Zero-blur soft feathered stroke helper for replacing `BlurMaskFilter` on widget [Path] glows.
     * Draws 3 concentric low-alpha passes for smooth optical falloff on hardware-accelerated Canvas.
     */
    fun drawSoftGlowPath(
        canvas: Canvas,
        path: Path,
        baseStrokeWidth: Float,
        color: Int,
        paint: Paint,
        blurRadiusPx: Float = 8f
    ) {
        val baseAlpha = Color.alpha(color)
        if (baseAlpha <= 0) return
        val rgb = color and 0x00FFFFFF
        val prevStyle = paint.style
        val prevMask = paint.maskFilter
        val prevShader = paint.shader
        val prevWidth = paint.strokeWidth
        paint.maskFilter = null
        paint.shader = null
        paint.style = Paint.Style.STROKE
        paint.strokeJoin = Paint.Join.ROUND
        paint.strokeCap = Paint.Cap.ROUND

        val wOuter = baseStrokeWidth + blurRadiusPx * 1.45f
        val wMid = baseStrokeWidth + blurRadiusPx * 0.75f
        val wCore = baseStrokeWidth

        paint.strokeWidth = wOuter
        paint.color = ((baseAlpha * 0.16f).roundToInt().coerceIn(0, 255) shl 24) or rgb
        canvas.drawPath(path, paint)

        paint.strokeWidth = wMid
        paint.color = ((baseAlpha * 0.28f).roundToInt().coerceIn(0, 255) shl 24) or rgb
        canvas.drawPath(path, paint)

        paint.strokeWidth = wCore
        paint.color = ((baseAlpha * 0.56f).roundToInt().coerceIn(0, 255) shl 24) or rgb
        canvas.drawPath(path, paint)

        paint.style = prevStyle
        paint.maskFilter = prevMask
        paint.shader = prevShader
        paint.strokeWidth = prevWidth
    }

    /**
     * Zero-blur soft feathered stroke helper when [paint] already carries a [Shader] gradient.
     */
    fun drawSoftGlowShaderPath(
        canvas: Canvas,
        path: Path,
        baseStrokeWidth: Float,
        paint: Paint,
        blurRadiusPx: Float = 8f
    ) {
        val prevStyle = paint.style
        val prevMask = paint.maskFilter
        val prevAlpha = paint.alpha
        val prevWidth = paint.strokeWidth
        paint.maskFilter = null
        paint.style = Paint.Style.STROKE
        paint.strokeJoin = Paint.Join.ROUND
        paint.strokeCap = Paint.Cap.ROUND

        paint.strokeWidth = baseStrokeWidth + blurRadiusPx * 1.4f
        paint.alpha = (prevAlpha * 0.18f).roundToInt().coerceIn(0, 255)
        canvas.drawPath(path, paint)

        paint.strokeWidth = baseStrokeWidth + blurRadiusPx * 0.7f
        paint.alpha = (prevAlpha * 0.30f).roundToInt().coerceIn(0, 255)
        canvas.drawPath(path, paint)

        paint.strokeWidth = baseStrokeWidth
        paint.alpha = (prevAlpha * 0.56f).roundToInt().coerceIn(0, 255)
        canvas.drawPath(path, paint)

        paint.style = prevStyle
        paint.maskFilter = prevMask
        paint.alpha = prevAlpha
        paint.strokeWidth = prevWidth
    }

    fun drawSoftGlowRoundRect(
        canvas: Canvas,
        rect: RectF,
        cornerRadius: Float,
        baseStrokeWidth: Float,
        color: Int,
        paint: Paint,
        blurRadiusPx: Float = 6f
    ) {
        val baseAlpha = Color.alpha(color)
        if (baseAlpha <= 0) return
        val rgb = color and 0x00FFFFFF
        val prevStyle = paint.style
        val prevMask = paint.maskFilter
        val prevShader = paint.shader
        val prevWidth = paint.strokeWidth
        paint.maskFilter = null
        paint.shader = null
        paint.style = Paint.Style.STROKE

        paint.strokeWidth = baseStrokeWidth + blurRadiusPx * 1.35f
        paint.color = ((baseAlpha * 0.18f).roundToInt().coerceIn(0, 255) shl 24) or rgb
        canvas.drawRoundRect(rect, cornerRadius, cornerRadius, paint)

        paint.strokeWidth = baseStrokeWidth + blurRadiusPx * 0.65f
        paint.color = ((baseAlpha * 0.30f).roundToInt().coerceIn(0, 255) shl 24) or rgb
        canvas.drawRoundRect(rect, cornerRadius, cornerRadius, paint)

        paint.strokeWidth = baseStrokeWidth
        paint.color = ((baseAlpha * 0.54f).roundToInt().coerceIn(0, 255) shl 24) or rgb
        canvas.drawRoundRect(rect, cornerRadius, cornerRadius, paint)

        paint.style = prevStyle
        paint.maskFilter = prevMask
        paint.shader = prevShader
        paint.strokeWidth = prevWidth
    }

    fun drawSoftGlowCircle(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        radius: Float,
        baseStrokeWidth: Float,
        color: Int,
        paint: Paint,
        blurRadiusPx: Float = 8f
    ) {
        val baseAlpha = Color.alpha(color)
        if (baseAlpha <= 0) return
        val rgb = color and 0x00FFFFFF
        val prevStyle = paint.style
        val prevMask = paint.maskFilter
        val prevShader = paint.shader
        val prevWidth = paint.strokeWidth
        paint.maskFilter = null
        paint.shader = null
        paint.style = Paint.Style.STROKE

        paint.strokeWidth = baseStrokeWidth + blurRadiusPx * 1.4f
        paint.color = ((baseAlpha * 0.16f).roundToInt().coerceIn(0, 255) shl 24) or rgb
        canvas.drawCircle(cx, cy, radius, paint)

        paint.strokeWidth = baseStrokeWidth + blurRadiusPx * 0.7f
        paint.color = ((baseAlpha * 0.28f).roundToInt().coerceIn(0, 255) shl 24) or rgb
        canvas.drawCircle(cx, cy, radius, paint)

        paint.strokeWidth = baseStrokeWidth
        paint.color = ((baseAlpha * 0.54f).roundToInt().coerceIn(0, 255) shl 24) or rgb
        canvas.drawCircle(cx, cy, radius, paint)

        paint.style = prevStyle
        paint.maskFilter = prevMask
        paint.shader = prevShader
        paint.strokeWidth = prevWidth
    }

    fun drawSoftGlowArc(
        canvas: Canvas,
        rect: RectF,
        startAngle: Float,
        sweepAngle: Float,
        baseStrokeWidth: Float,
        color: Int,
        paint: Paint,
        blurRadiusPx: Float = 6f
    ) {
        val baseAlpha = Color.alpha(color)
        if (baseAlpha <= 0) return
        val rgb = color and 0x00FFFFFF
        val prevStyle = paint.style
        val prevMask = paint.maskFilter
        val prevShader = paint.shader
        val prevWidth = paint.strokeWidth
        paint.maskFilter = null
        paint.shader = null
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND

        paint.strokeWidth = baseStrokeWidth + blurRadiusPx * 1.35f
        paint.color = ((baseAlpha * 0.17f).roundToInt().coerceIn(0, 255) shl 24) or rgb
        canvas.drawArc(rect, startAngle, sweepAngle, false, paint)

        paint.strokeWidth = baseStrokeWidth + blurRadiusPx * 0.68f
        paint.color = ((baseAlpha * 0.29f).roundToInt().coerceIn(0, 255) shl 24) or rgb
        canvas.drawArc(rect, startAngle, sweepAngle, false, paint)

        paint.strokeWidth = baseStrokeWidth
        paint.color = ((baseAlpha * 0.56f).roundToInt().coerceIn(0, 255) shl 24) or rgb
        canvas.drawArc(rect, startAngle, sweepAngle, false, paint)

        paint.style = prevStyle
        paint.maskFilter = prevMask
        paint.shader = prevShader
        paint.strokeWidth = prevWidth
    }

    fun drawSoftGlowLine(
        canvas: Canvas,
        startX: Float,
        startY: Float,
        endX: Float,
        endY: Float,
        baseStrokeWidth: Float,
        color: Int,
        paint: Paint,
        blurRadiusPx: Float = 4f
    ) {
        val baseAlpha = Color.alpha(color)
        if (baseAlpha <= 0) return
        val rgb = color and 0x00FFFFFF
        val prevStyle = paint.style
        val prevMask = paint.maskFilter
        val prevShader = paint.shader
        val prevWidth = paint.strokeWidth
        paint.maskFilter = null
        paint.shader = null
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND

        paint.strokeWidth = baseStrokeWidth + blurRadiusPx * 1.25f
        paint.color = ((baseAlpha * 0.20f).roundToInt().coerceIn(0, 255) shl 24) or rgb
        canvas.drawLine(startX, startY, endX, endY, paint)

        paint.strokeWidth = baseStrokeWidth + blurRadiusPx * 0.55f
        paint.color = ((baseAlpha * 0.34f).roundToInt().coerceIn(0, 255) shl 24) or rgb
        canvas.drawLine(startX, startY, endX, endY, paint)

        paint.strokeWidth = baseStrokeWidth
        paint.color = ((baseAlpha * 0.62f).roundToInt().coerceIn(0, 255) shl 24) or rgb
        canvas.drawLine(startX, startY, endX, endY, paint)

        paint.style = prevStyle
        paint.maskFilter = prevMask
        paint.shader = prevShader
        paint.strokeWidth = prevWidth
    }

    fun drawSoftGlowFillRoundRect(
        canvas: Canvas,
        rect: RectF,
        cornerRadius: Float,
        color: Int,
        paint: Paint,
        blurRadiusPx: Float = 8f
    ) {
        val baseAlpha = Color.alpha(color)
        if (baseAlpha <= 0) return
        val rgb = color and 0x00FFFFFF
        val scratch = MemoryManagementEngine.acquireScratch().rectB
        val prevStyle = paint.style
        val prevMask = paint.maskFilter
        val prevShader = paint.shader
        paint.maskFilter = null
        paint.shader = null
        paint.style = Paint.Style.FILL

        val pad1 = blurRadiusPx * 0.72f
        scratch.set(rect.left - pad1, rect.top - pad1, rect.right + pad1, rect.bottom + pad1)
        paint.color = ((baseAlpha * 0.22f).roundToInt().coerceIn(0, 255) shl 24) or rgb
        canvas.drawRoundRect(scratch, cornerRadius + pad1, cornerRadius + pad1, paint)

        val pad2 = blurRadiusPx * 0.34f
        scratch.set(rect.left - pad2, rect.top - pad2, rect.right + pad2, rect.bottom + pad2)
        paint.color = ((baseAlpha * 0.36f).roundToInt().coerceIn(0, 255) shl 24) or rgb
        canvas.drawRoundRect(scratch, cornerRadius + pad2, cornerRadius + pad2, paint)

        paint.color = ((baseAlpha * 0.62f).roundToInt().coerceIn(0, 255) shl 24) or rgb
        canvas.drawRoundRect(rect, cornerRadius, cornerRadius, paint)

        paint.style = prevStyle
        paint.maskFilter = prevMask
        paint.shader = prevShader
    }

    fun drawSoftGlowFillCircle(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        radius: Float,
        color: Int,
        paint: Paint,
        blurRadiusPx: Float = 10f
    ) {
        val baseAlpha = Color.alpha(color)
        if (baseAlpha <= 0 || radius <= 0f) return
        val rgb = color and 0x00FFFFFF
        val prevStyle = paint.style
        val prevMask = paint.maskFilter
        val prevShader = paint.shader
        paint.maskFilter = null
        paint.style = Paint.Style.FILL
        val outerR = radius + blurRadiusPx * 1.15f
        paint.shader = MemoryManagementEngine.getOrCreateRadialGradient(
            cx = cx,
            cy = cy,
            radius = outerR,
            colors = intArrayOf(
                ((baseAlpha * 0.78f).roundToInt().coerceIn(0, 255) shl 24) or rgb,
                ((baseAlpha * 0.42f).roundToInt().coerceIn(0, 255) shl 24) or rgb,
                Color.TRANSPARENT
            ),
            positions = Tokens.STOPS_SOFT_RADIAL_3
        )
        canvas.drawCircle(cx, cy, outerR, paint)
        paint.style = prevStyle
        paint.maskFilter = prevMask
        paint.shader = prevShader
    }

    fun drawSoftGlowFillOval(
        canvas: Canvas,
        rect: RectF,
        color: Int,
        paint: Paint,
        blurRadiusPx: Float = 10f
    ) {
        val baseAlpha = Color.alpha(color)
        if (baseAlpha <= 0 || rect.isEmpty) return
        val rgb = color and 0x00FFFFFF
        val scratch = MemoryManagementEngine.acquireScratch().rectB
        val prevStyle = paint.style
        val prevMask = paint.maskFilter
        val prevShader = paint.shader
        paint.maskFilter = null
        paint.shader = null
        paint.style = Paint.Style.FILL

        val p1 = blurRadiusPx * 0.72f
        scratch.set(rect.left - p1, rect.top - p1 * 0.65f, rect.right + p1, rect.bottom + p1 * 0.65f)
        paint.color = ((baseAlpha * 0.22f).roundToInt().coerceIn(0, 255) shl 24) or rgb
        canvas.drawOval(scratch, paint)

        val p2 = blurRadiusPx * 0.34f
        scratch.set(rect.left - p2, rect.top - p2 * 0.65f, rect.right + p2, rect.bottom + p2 * 0.65f)
        paint.color = ((baseAlpha * 0.36f).roundToInt().coerceIn(0, 255) shl 24) or rgb
        canvas.drawOval(scratch, paint)

        paint.color = ((baseAlpha * 0.62f).roundToInt().coerceIn(0, 255) shl 24) or rgb
        canvas.drawOval(rect, paint)

        paint.style = prevStyle
        paint.maskFilter = prevMask
        paint.shader = prevShader
    }

    /**
     * Helper to build a lightweight static glass [GradientDrawable] for standard Android Views.
     */
    fun createStaticGlassDrawable(
        cornerRadiusPx: Float,
        topColor: Int = Color.argb(38, 214, 228, 248),
        bottomColor: Int = Color.argb(32, 220, 214, 228),
        borderColor: Int = Color.argb(160, 255, 255, 255),
        borderWidthPx: Int = 2
    ): GradientDrawable = GradientDrawable(
        GradientDrawable.Orientation.TOP_BOTTOM,
        intArrayOf(topColor, Color.argb(12, 255, 255, 255), bottomColor)
    ).apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = cornerRadiusPx
        setStroke(borderWidthPx, borderColor)
    }

    private fun drawSoftFeatheredPathStroke(
        canvas: Canvas,
        path: Path,
        coreWidth: Float,
        spreadWidth: Float,
        color: Int,
        paint: Paint
    ) {
        val alpha = Color.alpha(color)
        val rgb = color and 0x00FFFFFF
        paint.strokeWidth = spreadWidth
        paint.color = ((alpha * 0.24f).roundToInt().coerceIn(0, 255) shl 24) or rgb
        canvas.drawPath(path, paint)

        paint.strokeWidth = (coreWidth + spreadWidth) * 0.5f
        paint.color = ((alpha * 0.38f).roundToInt().coerceIn(0, 255) shl 24) or rgb
        canvas.drawPath(path, paint)

        paint.strokeWidth = coreWidth
        paint.color = ((alpha * 0.62f).roundToInt().coerceIn(0, 255) shl 24) or rgb
        canvas.drawPath(path, paint)
    }

    private fun drawLayeredShaderPath(
        canvas: Canvas,
        path: Path,
        baseWidth: Float,
        paint: Paint,
        widthFactors: FloatArray,
        alphaFactors: FloatArray
    ) {
        for (i in widthFactors.indices) {
            paint.strokeWidth = baseWidth * widthFactors[i]
            paint.alpha = (alphaFactors[i] * 255f).roundToInt().coerceIn(0, 255)
            canvas.drawPath(path, paint)
        }
        paint.alpha = 255
    }

    private fun drawLayeredShaderRoundRect(
        canvas: Canvas,
        rect: RectF,
        cornerRadius: Float,
        baseWidth: Float,
        paint: Paint,
        widthFactors: FloatArray,
        alphaFactors: FloatArray
    ) {
        for (i in widthFactors.indices) {
            paint.strokeWidth = baseWidth * widthFactors[i]
            paint.alpha = (alphaFactors[i] * 255f).roundToInt().coerceIn(0, 255)
            canvas.drawRoundRect(rect, cornerRadius, cornerRadius, paint)
        }
        paint.alpha = 255
    }

    fun withAlpha(color: Int, alpha: Int): Int {
        return Color.argb(alpha.coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color))
    }

    fun blendColors(c1: Int, c2: Int, ratio: Float): Int {
        val inv = 1f - ratio
        val r = (Color.red(c1) * inv + Color.red(c2) * ratio).roundToInt()
        val g = (Color.green(c1) * inv + Color.green(c2) * ratio).roundToInt()
        val b = (Color.blue(c1) * inv + Color.blue(c2) * ratio).roundToInt()
        return Color.rgb(r, g, b)
    }
}
