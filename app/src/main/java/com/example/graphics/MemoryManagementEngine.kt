package com.example.graphics

import android.content.ComponentCallbacks2
import android.graphics.Bitmap
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.util.LruCache
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.roundToInt

/**
 * Module E — Memory Management Engine.
 *
 * Centralizes capped bitmap caching, reusable geometry/color-keyed shader caching,
 * thread-local scratch graphic primitives ([Paint], [Path], [RectF], [Rect]), and
 * lifecycle memory trimming with zero Context/Activity references.
 */
object MemoryManagementEngine {

    private const val MAX_SHADER_CACHE_ENTRIES = 512
    private const val MAX_BITMAP_CACHE_BYTES_CAP = 16 * 1024 * 1024 // 16 MB hard cap

    private val computedMaxBitmapBytes: Int = run {
        val heapShare = (Runtime.getRuntime().maxMemory() / 8L)
            .coerceIn(4L * 1024L * 1024L, MAX_BITMAP_CACHE_BYTES_CAP.toLong())
        heapShare.toInt()
    }

    private val bitmapEvictions = AtomicInteger(0)
    private val bitmapHits = AtomicLong(0L)
    private val bitmapMisses = AtomicLong(0L)

    private val shaderHits = AtomicLong(0L)
    private val shaderMisses = AtomicLong(0L)
    private val shaderEvictions = AtomicInteger(0)

    private val trimEvents = AtomicInteger(0)
    private val configInvalidations = AtomicInteger(0)
    private val duplicatePutSkips = AtomicLong(0L)

    private val bitmapCache = object : LruCache<String, Bitmap>(computedMaxBitmapBytes) {
        override fun sizeOf(key: String, value: Bitmap): Int {
            return value.allocationByteCount.coerceAtLeast(1)
        }

        override fun entryRemoved(
            evicted: Boolean,
            key: String,
            oldValue: Bitmap,
            newValue: Bitmap?
        ) {
            // Do not call oldValue.recycle() so any in-flight Canvas draw completes safely;
            // releasing references allows GC to reclaim the memory promptly.
            if (evicted) {
                bitmapEvictions.incrementAndGet()
            }
        }
    }

    private val shaderCache = object : LruCache<String, Shader>(MAX_SHADER_CACHE_ENTRIES) {
        override fun entryRemoved(
            evicted: Boolean,
            key: String,
            oldValue: Shader,
            newValue: Shader?
        ) {
            if (evicted) {
                shaderEvictions.incrementAndGet()
            }
        }
    }

    /**
     * Thread-local scratch primitives to prevent per-frame object allocations and avoid
     * race conditions when dashboard preview and widget background renders run concurrently.
     */
    class ScratchBuffers {
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG)
        val workPath = Path()
        val rectA = RectF()
        val rectB = RectF()
        val boundsRect = Rect()
    }

    private val scratchBuffers = object : ThreadLocal<ScratchBuffers>() {
        override fun initialValue(): ScratchBuffers = ScratchBuffers()
    }

    fun acquireScratch(): ScratchBuffers = scratchBuffers.get() ?: ScratchBuffers()

    fun getBitmap(key: String): Bitmap? {
        val cached = bitmapCache.get(key)
        if (cached != null && !cached.isRecycled) {
            bitmapHits.incrementAndGet()
            return cached
        }
        if (cached != null && cached.isRecycled) {
            bitmapCache.remove(key)
        }
        bitmapMisses.incrementAndGet()
        return null
    }

    fun putBitmap(key: String, bitmap: Bitmap) {
        if (bitmap.isRecycled) return
        val existing = bitmapCache.get(key)
        if (existing === bitmap) {
            duplicatePutSkips.incrementAndGet()
            return
        }
        val bytes = bitmap.allocationByteCount
        if (bytes <= 0 || bytes > computedMaxBitmapBytes / 2) return
        bitmapCache.put(key, bitmap)
    }

    /**
     * Selects pixel format based on actual transparency and color fidelity needs:
     * - [Bitmap.Config.ARGB_8888] when alpha transparency or crisp color gradients are required.
     * - [Bitmap.Config.RGB_565] for strictly opaque assets without subtle gradient banding risk.
     */
    fun recommendBitmapConfig(
        hasAlpha: Boolean,
        preserveColorFidelity: Boolean = true
    ): Bitmap.Config {
        return if (hasAlpha || preserveColorFidelity) {
            Bitmap.Config.ARGB_8888
        } else {
            Bitmap.Config.RGB_565
        }
    }

    /**
     * Releases stale cached bitmaps and geometry-keyed shaders after orientation, density, or theme changes.
     */
    fun onConfigurationChanged() {
        configInvalidations.incrementAndGet()
        bitmapCache.evictAll()
        shaderCache.evictAll()
    }

    fun removeBitmap(key: String) {
        bitmapCache.remove(key)
    }

    fun getOrCreateLinearGradient(
        x0: Float,
        y0: Float,
        x1: Float,
        y1: Float,
        colors: IntArray,
        positions: FloatArray? = null,
        tileMode: Shader.TileMode = Shader.TileMode.CLAMP
    ): LinearGradient {
        val key = buildLinearKey(x0, y0, x1, y1, colors, positions, tileMode)
        val existing = shaderCache.get(key) as? LinearGradient
        if (existing != null) {
            shaderHits.incrementAndGet()
            return existing
        }
        shaderMisses.incrementAndGet()
        val created = LinearGradient(x0, y0, x1, y1, colors, positions, tileMode)
        shaderCache.put(key, created)
        return created
    }

    fun getOrCreateRadialGradient(
        cx: Float,
        cy: Float,
        radius: Float,
        colors: IntArray,
        positions: FloatArray? = null,
        tileMode: Shader.TileMode = Shader.TileMode.CLAMP
    ): RadialGradient {
        val safeRadius = radius.coerceAtLeast(0.5f)
        val key = buildRadialKey(cx, cy, safeRadius, colors, positions, tileMode)
        val existing = shaderCache.get(key) as? RadialGradient
        if (existing != null) {
            shaderHits.incrementAndGet()
            return existing
        }
        shaderMisses.incrementAndGet()
        val created = RadialGradient(cx, cy, safeRadius, colors, positions, tileMode)
        shaderCache.put(key, created)
        return created
    }

    fun getOrCreateTwoColorLinearGradient(
        x0: Float,
        y0: Float,
        x1: Float,
        y1: Float,
        color0: Int,
        color1: Int,
        tileMode: Shader.TileMode = Shader.TileMode.CLAMP
    ): LinearGradient {
        val key = buildString(64) {
            append("L2|")
            append((x0 * 2f).roundToInt()).append(',')
            append((y0 * 2f).roundToInt()).append(',')
            append((x1 * 2f).roundToInt()).append(',')
            append((y1 * 2f).roundToInt()).append('|')
            append(color0).append(',').append(color1).append('|')
            append(tileMode.ordinal)
        }
        val existing = shaderCache.get(key) as? LinearGradient
        if (existing != null) {
            shaderHits.incrementAndGet()
            return existing
        }
        shaderMisses.incrementAndGet()
        val created = LinearGradient(x0, y0, x1, y1, color0, color1, tileMode)
        shaderCache.put(key, created)
        return created
    }

    fun getOrCreateTwoColorRadialGradient(
        cx: Float,
        cy: Float,
        radius: Float,
        centerColor: Int,
        edgeColor: Int,
        tileMode: Shader.TileMode = Shader.TileMode.CLAMP
    ): RadialGradient {
        val safeRadius = radius.coerceAtLeast(0.5f)
        val key = buildString(64) {
            append("R2|")
            append((cx * 2f).roundToInt()).append(',')
            append((cy * 2f).roundToInt()).append(',')
            append((safeRadius * 2f).roundToInt()).append('|')
            append(centerColor).append(',').append(edgeColor).append('|')
            append(tileMode.ordinal)
        }
        val existing = shaderCache.get(key) as? RadialGradient
        if (existing != null) {
            shaderHits.incrementAndGet()
            return existing
        }
        shaderMisses.incrementAndGet()
        val created = RadialGradient(cx, cy, safeRadius, centerColor, edgeColor, tileMode)
        shaderCache.put(key, created)
        return created
    }

    private fun buildLinearKey(
        x0: Float,
        y0: Float,
        x1: Float,
        y1: Float,
        colors: IntArray,
        positions: FloatArray?,
        tileMode: Shader.TileMode
    ): String = buildString(96) {
        append("L|")
        append((x0 * 2f).roundToInt()).append(',')
        append((y0 * 2f).roundToInt()).append(',')
        append((x1 * 2f).roundToInt()).append(',')
        append((y1 * 2f).roundToInt()).append('|')
        for (i in colors.indices) {
            if (i > 0) append(',')
            append(colors[i])
        }
        append('|')
        if (positions != null) {
            for (i in positions.indices) {
                if (i > 0) append(',')
                append((positions[i] * 1000f).roundToInt())
            }
        }
        append('|').append(tileMode.ordinal)
    }

    private fun buildRadialKey(
        cx: Float,
        cy: Float,
        radius: Float,
        colors: IntArray,
        positions: FloatArray?,
        tileMode: Shader.TileMode
    ): String = buildString(80) {
        append("R|")
        append((cx * 2f).roundToInt()).append(',')
        append((cy * 2f).roundToInt()).append(',')
        append((radius * 2f).roundToInt()).append('|')
        for (i in colors.indices) {
            if (i > 0) append(',')
            append(colors[i])
        }
        append('|')
        if (positions != null) {
            for (i in positions.indices) {
                if (i > 0) append(',')
                append((positions[i] * 1000f).roundToInt())
            }
        }
        append('|').append(tileMode.ordinal)
    }

    fun trimMemory(level: Int) {
        trimEvents.incrementAndGet()
        @Suppress("DEPRECATION")
        when {
            level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND ||
                level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL -> {
                bitmapCache.evictAll()
                shaderCache.evictAll()
            }
            level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN ||
                level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW -> {
                bitmapCache.trimToSize(computedMaxBitmapBytes / 3)
                shaderCache.trimToSize(MAX_SHADER_CACHE_ENTRIES / 2)
            }
            level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE -> {
                bitmapCache.trimToSize((computedMaxBitmapBytes * 2) / 3)
            }
        }
    }

    fun clearAll() {
        bitmapCache.evictAll()
        shaderCache.evictAll()
    }

    data class MemoryStats(
        val bitmapCacheBytes: Int,
        val bitmapCacheMaxBytes: Int,
        val bitmapHits: Long,
        val bitmapMisses: Long,
        val bitmapEvictions: Int,
        val shaderCacheSize: Int,
        val shaderCacheMaxSize: Int,
        val shaderHits: Long,
        val shaderMisses: Long,
        val shaderEvictions: Int,
        val trimEvents: Int,
        val configInvalidations: Int,
        val duplicatePutSkips: Long
    ) {
        val shaderHitRatePercent: Float
            get() {
                val total = shaderHits + shaderMisses
                return if (total == 0L) 0f else (shaderHits * 100f) / total.toFloat()
            }
    }

    fun stats(): MemoryStats = MemoryStats(
        bitmapCacheBytes = bitmapCache.size(),
        bitmapCacheMaxBytes = bitmapCache.maxSize(),
        bitmapHits = bitmapHits.get(),
        bitmapMisses = bitmapMisses.get(),
        bitmapEvictions = bitmapEvictions.get(),
        shaderCacheSize = shaderCache.size(),
        shaderCacheMaxSize = shaderCache.maxSize(),
        shaderHits = shaderHits.get(),
        shaderMisses = shaderMisses.get(),
        shaderEvictions = shaderEvictions.get(),
        trimEvents = trimEvents.get(),
        configInvalidations = configInvalidations.get(),
        duplicatePutSkips = duplicatePutSkips.get()
    )

    internal fun resetStatsForTests() {
        bitmapCache.evictAll()
        shaderCache.evictAll()
        bitmapHits.set(0L)
        bitmapMisses.set(0L)
        bitmapEvictions.set(0)
        shaderHits.set(0L)
        shaderMisses.set(0L)
        shaderEvictions.set(0)
        trimEvents.set(0)
        configInvalidations.set(0)
        duplicatePutSkips.set(0L)
    }
}
