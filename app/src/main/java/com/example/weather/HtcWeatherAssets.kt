package com.example.weather

import android.content.ComponentCallbacks2
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Looper
import android.util.LruCache
import com.example.R
import com.example.model.WeatherEffectType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.ConcurrentHashMap

/**
 * On-demand lazy in-memory sprite cache for the upscaled 3D weather icon & motion sprites.
 * Only decodes the sprites actually used by the active weather condition to keep RAM & startup fast,
 * and trims stale condition bitmaps automatically to minimize memory footprint.
 */
object HtcWeatherAssets {

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var lastEffectKey: String? = null

    private val _spriteReadyEpoch = MutableStateFlow(0)
    val spriteReadyEpoch: StateFlow<Int> = _spriteReadyEpoch.asStateFlow()

    private const val MAX_SPRITE_CACHE_BYTES = 10 * 1024 * 1024 // 10 MB hard cap

    private val cache = object : LruCache<Int, Bitmap>(MAX_SPRITE_CACHE_BYTES) {
        override fun sizeOf(key: Int, value: Bitmap): Int = value.allocationByteCount.coerceAtLeast(1)
    }
    private val decodeLocks = ConcurrentHashMap<Int, Any>()
    private val inFlightKeys = ConcurrentHashMap.newKeySet<String>()
    private val decodeAttemptCount = java.util.concurrent.atomic.AtomicInteger(0)
    private val mainThreadDecodeSkipCount = java.util.concurrent.atomic.AtomicInteger(0)
    private val preloadCallCount = java.util.concurrent.atomic.AtomicInteger(0)
    private val preloadWorkCount = java.util.concurrent.atomic.AtomicInteger(0)

    internal fun clearCacheForTests() {
        cache.evictAll()
        decodeLocks.clear()
        inFlightKeys.clear()
        lastEffectKey = null
        decodeAttemptCount.set(0)
        mainThreadDecodeSkipCount.set(0)
        preloadCallCount.set(0)
        preloadWorkCount.set(0)
    }

    internal fun isIconCached(effect: WeatherEffectType, isDay: Boolean): Boolean {
        val effectiveDay = if (effect == WeatherEffectType.NIGHT_SKY) false else isDay
        val resId = iconResIdFor(effect, effectiveDay)
        return resId != 0 && cache.get(resId) != null
    }

    internal fun getDecodeAttemptCountForTests(): Int = decodeAttemptCount.get()
    internal fun getMainThreadDecodeSkipCountForTests(): Int = mainThreadDecodeSkipCount.get()
    internal fun getPreloadCallCountForTests(): Int = preloadCallCount.get()
    internal fun getPreloadWorkCountForTests(): Int = preloadWorkCount.get()

    internal fun putBitmapForTests(resId: Int, bitmap: Bitmap) {
        cache.put(resId, bitmap)
    }

    internal fun cachedCountForTests(): Int = cache.snapshot().size

    fun ensureLoaded(context: Context) {
        if (appContext == null) {
            appContext = context.applicationContext
        }
    }

    private fun isMainThread(): Boolean {
        return runCatching {
            val main = Looper.getMainLooper()
            main != null && Looper.myLooper() === main
        }.getOrDefault(false)
    }

    fun trimMemory(level: Int) {
        // Clear cached references without calling bitmap.recycle() so any in-flight Canvas draw
        // finishes safely without crashing, letting GC reclaim unused bitmaps immediately.
        @Suppress("DEPRECATION")
        val shouldClear = level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND ||
            level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL ||
            level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW
        if (shouldClear) {
            cache.evictAll()
            lastEffectKey = null
            inFlightKeys.clear()
        }
    }

    /**
     * Preloads sprites for the given weather condition off the main thread.
     * When [includeAnimationFrames] is false, decodes only the static weather icon sprite
     * (never decoding 40+ frame sprites when animations are disabled).
     * Returns immediately if all needed sprites are already cached or if called on the main thread.
     */
    fun preloadForEffect(
        context: Context,
        effect: WeatherEffectType,
        isDay: Boolean,
        includeAnimationFrames: Boolean = true,
        wmoCode: Int? = null
    ) {
        ensureLoaded(context)
        preloadCallCount.incrementAndGet()
        if (isMainThread()) {
            mainThreadDecodeSkipCount.incrementAndGet()
            return
        }
        val effectiveDay = if (effect == WeatherEffectType.NIGHT_SKY) false else isDay
        val effectiveWmo = wmoCode ?: fallbackWmoForEffect(effect, effectiveDay)
        val iconNum = WeatherIcons.iconNumber(effectiveWmo, effectiveDay)
        val modeTag = if (includeAnimationFrames) "full" else "icon"
        val key = "${effect.name}_wx${iconNum}_${effectiveDay}_$modeTag"
        val iconId = WeatherIcons.drawableId(context, effectiveWmo, effectiveDay)
        val neededIds = if (includeAnimationFrames) {
            collectNeededResIds(effect, effectiveDay, iconId)
        } else {
            if (iconId != 0) setOf(iconId) else emptySet()
        }

        // Fast path: all needed bitmaps are already cached -> do nothing, never bump epoch
        if (neededIds.all { cache.get(it) != null }) {
            lastEffectKey = key
            return
        }

        // Deduplicate concurrent preloads for the exact same (effect, isDay, mode)
        if (!inFlightKeys.add(key)) {
            return
        }
        preloadWorkCount.incrementAndGet()
        try {
            if (lastEffectKey != key) {
                lastEffectKey = key
                // Drop sprites from previously previewed/active weather states when condition/mode changes
                val cachedKeys = cache.snapshot().keys
                for (resId in cachedKeys) {
                    if (resId !in neededIds) {
                        cache.remove(resId)
                    }
                }
            }
            var decodedAny = false
            for (resId in neededIds) {
                val wasMissing = cache.get(resId) == null
                if (wasMissing && getOrDecode(resId) != null) {
                    decodedAny = true
                }
            }
            if (decodedAny) {
                _spriteReadyEpoch.update { it + 1 }
            }
        } finally {
            inFlightKeys.remove(key)
        }
    }

    private fun collectNeededResIds(
        effect: WeatherEffectType,
        effectiveDay: Boolean,
        iconResId: Int
    ): Set<Int> {
        val ids = HashSet<Int>(44)
        if (iconResId != 0) {
            ids.add(iconResId)
        }
        if (effectiveDay) {
            if (effect == WeatherEffectType.CLEAR_SKY ||
                effect == WeatherEffectType.PARTLY_CLOUDY ||
                effect == WeatherEffectType.FOG ||
                effect == WeatherEffectType.DRIZZLE ||
                effect == WeatherEffectType.RAIN ||
                effect == WeatherEffectType.HEAVY_RAIN ||
                effect == WeatherEffectType.SNOW
            ) {
                for (f in sunrayFrameIds) ids.add(f)
            }
        } else {
            if (effect == WeatherEffectType.CLEAR_SKY ||
                effect == WeatherEffectType.NIGHT_SKY ||
                effect == WeatherEffectType.PARTLY_CLOUDY
            ) {
                ids.add(R.drawable.htc_moon_glow)
                for (f in starFrameIds) ids.add(f)
            }
        }
        when (effect) {
            WeatherEffectType.CLEAR_SKY,
            WeatherEffectType.NIGHT_SKY -> Unit
            WeatherEffectType.PARTLY_CLOUDY,
            WeatherEffectType.CLOUDY -> {
                for (f in fogFrameIds) ids.add(f)
                for (f in cloudFrameIds) ids.add(f)
            }
            WeatherEffectType.FOG -> {
                for (f in fogFrameIds) ids.add(f)
                ids.add(R.drawable.htc_fog_bank)
                ids.add(R.drawable.htc_fog_mist)
            }
            WeatherEffectType.DRIZZLE -> {
                for (f in cloudFrameIds) ids.add(f)
                ids.add(R.drawable.wx3d_drizzle_drop)
                ids.add(R.drawable.wx3d_rain_splash)
            }
            WeatherEffectType.RAIN -> {
                for (f in cloudFrameIds) ids.add(f)
                ids.add(R.drawable.htc_rain_sheet_a)
                ids.add(R.drawable.htc_rain_streak)
                ids.add(R.drawable.wx3d_rain_splash)
            }
            WeatherEffectType.HEAVY_RAIN, WeatherEffectType.THUNDERSTORM -> {
                for (f in cloudFrameIds) ids.add(f)
                ids.add(R.drawable.htc_rain_sheet_a)
                ids.add(R.drawable.htc_rain_sheet_b)
                ids.add(R.drawable.htc_rain_streak)
                ids.add(R.drawable.wx3d_rain_splash)
            }
            WeatherEffectType.SNOW -> {
                ids.add(R.drawable.htc_snow_crystal)
                ids.add(R.drawable.htc_snow_white)
                ids.add(R.drawable.wx3d_snow_bokeh)
            }
        }
        return ids
    }

    fun fallbackWmoForEffect(effect: WeatherEffectType, isDay: Boolean): Int {
        return when (effect) {
            WeatherEffectType.CLEAR_SKY -> 0
            WeatherEffectType.NIGHT_SKY -> 0
            WeatherEffectType.PARTLY_CLOUDY -> 2
            WeatherEffectType.CLOUDY -> 3
            WeatherEffectType.FOG -> 45
            WeatherEffectType.DRIZZLE -> 51
            WeatherEffectType.RAIN -> 61
            WeatherEffectType.HEAVY_RAIN -> 65
            WeatherEffectType.THUNDERSTORM -> 95
            WeatherEffectType.SNOW -> 71
        }
    }

    fun iconResIdFor(context: Context, wmoCode: Int, isDay: Boolean): Int {
        ensureLoaded(context)
        return WeatherIcons.drawableId(context, wmoCode, isDay)
    }

    fun iconResIdFor(effect: WeatherEffectType, isDay: Boolean): Int {
        val effectiveDay = if (effect == WeatherEffectType.NIGHT_SKY) false else isDay
        val ctx = appContext ?: return 0
        return WeatherIcons.drawableId(ctx, fallbackWmoForEffect(effect, effectiveDay), effectiveDay)
    }

    fun weatherIcon(context: Context, wmoCode: Int, isDay: Boolean): Bitmap? {
        val resId = iconResIdFor(context, wmoCode, isDay)
        if (resId == 0) return null
        return getOrDecode(resId)
    }

    fun weatherIcon(wmoCode: Int, isDay: Boolean): Bitmap? {
        val ctx = appContext ?: return null
        val resId = WeatherIcons.drawableId(ctx, wmoCode, isDay)
        if (resId == 0) return null
        return getOrDecode(resId)
    }

    fun weatherIcon(effect: WeatherEffectType, isDay: Boolean): Bitmap? {
        val effectiveDay = if (effect == WeatherEffectType.NIGHT_SKY) false else isDay
        val resId = iconResIdFor(effect, effectiveDay)
        if (resId == 0) return null
        return getOrDecode(resId)
    }

    private fun getOrDecode(resId: Int): Bitmap? {
        cache.get(resId)?.let { return it }
        // Never decode bitmaps on the Main UI thread
        if (isMainThread()) {
            mainThreadDecodeSkipCount.incrementAndGet()
            return null
        }
        val ctx = appContext ?: return null
        val lock = decodeLocks.computeIfAbsent(resId) { Any() }
        synchronized(lock) {
            cache.get(resId)?.let { return it }
            decodeAttemptCount.incrementAndGet()
            val opts = BitmapFactory.Options().apply {
                inScaled = false
                inPreferredConfig = Bitmap.Config.ARGB_8888
                inSampleSize = sampleSizeForSprite(resId)
            }
            // Decode pre-rendered WebP sprites directly without allocating temporary blur buffers
            val decoded = runCatching {
                BitmapFactory.decodeResource(ctx.resources, resId, opts)
            }.getOrNull()
            if (decoded != null) {
                cache.put(resId, decoded)
            }
            return decoded
        }
    }

    // Removed expensive 2-pass CPU box blur (sharpenCloudBitmap) that previously allocated
    // 11 full-image temporary arrays per cloud frame; pre-rendered WebP assets are used directly.

    private val fogFrameIds = intArrayOf(
        R.drawable.fx_fog_00,
        R.drawable.fx_fog_01,
        R.drawable.fx_fog_02,
        R.drawable.fx_fog_03,
        R.drawable.fx_fog_04,
        R.drawable.fx_fog_05,
        R.drawable.fx_fog_06,
        R.drawable.fx_fog_07,
        R.drawable.fx_fog_08,
        R.drawable.fx_fog_09,
        R.drawable.fx_fog_10,
        R.drawable.fx_fog_11,
        R.drawable.fx_fog_12,
        R.drawable.fx_fog_13,
        R.drawable.fx_fog_14,
        R.drawable.fx_fog_15
    )

    private val cloudFrameIds = intArrayOf(
        R.drawable.fx_clouds_00,
        R.drawable.fx_clouds_01,
        R.drawable.fx_clouds_02,
        R.drawable.fx_clouds_03,
        R.drawable.fx_clouds_04,
        R.drawable.fx_clouds_05,
        R.drawable.fx_clouds_06,
        R.drawable.fx_clouds_07,
        R.drawable.fx_clouds_08,
        R.drawable.fx_clouds_09,
        R.drawable.fx_clouds_10,
        R.drawable.fx_clouds_11,
        R.drawable.fx_clouds_12,
        R.drawable.fx_clouds_13,
        R.drawable.fx_clouds_14,
        R.drawable.fx_clouds_15
    )

    private val cloudFrameIdSet: Set<Int> = cloudFrameIds.toHashSet()

    private val starFrameIds = intArrayOf(
        R.drawable.fx_stars_00,
        R.drawable.fx_stars_01,
        R.drawable.fx_stars_02,
        R.drawable.fx_stars_03,
        R.drawable.fx_stars_04,
        R.drawable.fx_stars_05,
        R.drawable.fx_stars_06,
        R.drawable.fx_stars_07,
        R.drawable.fx_stars_08,
        R.drawable.fx_stars_09,
        R.drawable.fx_stars_10,
        R.drawable.fx_stars_11,
        R.drawable.fx_stars_12,
        R.drawable.fx_stars_13,
        R.drawable.fx_stars_14,
        R.drawable.fx_stars_15
    )

    private val sunrayFrameIds = intArrayOf(
        R.drawable.fx_sunray_00,
        R.drawable.fx_sunray_01,
        R.drawable.fx_sunray_02
    )

    private val halfSampleSpriteIds: Set<Int> by lazy {
        HashSet<Int>(64).apply {
            for (id in fogFrameIds) add(id)
            for (id in cloudFrameIds) add(id)
            for (id in starFrameIds) add(id)
            for (id in sunrayFrameIds) add(id)
            add(R.drawable.htc_sun_glow)
            add(R.drawable.htc_sun_flare)
            add(R.drawable.htc_moon_glow)
            add(R.drawable.htc_night_stars)
            add(R.drawable.htc_rain_sheet_a)
            add(R.drawable.htc_rain_sheet_b)
            add(R.drawable.htc_rain_streak)
            add(R.drawable.htc_fog_bank)
            add(R.drawable.htc_fog_mist)
        }
    }

    internal fun sampleSizeForSprite(resId: Int): Int {
        // Keep weather icons (wx3d_icon_*) at full native resolution (inSampleSize = 1)
        // while downsampling soft atmospheric backdrop layers 2x to cut RAM by ~75%.
        return if (resId in halfSampleSpriteIds) 2 else 1
    }

    fun fogFrame(index: Int): Bitmap? {
        val safeIdx = ((index % fogFrameIds.size) + fogFrameIds.size) % fogFrameIds.size
        return getOrDecode(fogFrameIds[safeIdx])
    }

    fun cloudFrame(index: Int): Bitmap? {
        val safeIdx = ((index % cloudFrameIds.size) + cloudFrameIds.size) % cloudFrameIds.size
        return getOrDecode(cloudFrameIds[safeIdx])
    }

    fun starFrame(index: Int): Bitmap? {
        val safeIdx = ((index % starFrameIds.size) + starFrameIds.size) % starFrameIds.size
        return getOrDecode(starFrameIds[safeIdx])
    }

    fun sunrayFrame(index: Int): Bitmap? {
        val safeIdx = ((index % sunrayFrameIds.size) + sunrayFrameIds.size) % sunrayFrameIds.size
        return getOrDecode(sunrayFrameIds[safeIdx])
    }

    val sunGlow: Bitmap? get() = getOrDecode(R.drawable.htc_sun_glow)
    val sunFlare: Bitmap? get() = getOrDecode(R.drawable.htc_sun_flare)
    val moonGlow: Bitmap? get() = getOrDecode(R.drawable.htc_moon_glow)
    val nightStars: Bitmap? get() = getOrDecode(R.drawable.htc_night_stars)
    val starSparkle: Bitmap? get() = getOrDecode(R.drawable.wx3d_star_sparkle)

    val rainSheetA: Bitmap? get() = getOrDecode(R.drawable.htc_rain_sheet_a)
    val rainSheetB: Bitmap? get() = getOrDecode(R.drawable.htc_rain_sheet_b)
    val rainStreak: Bitmap? get() = getOrDecode(R.drawable.htc_rain_streak)
    val drizzleDrop: Bitmap? get() = getOrDecode(R.drawable.wx3d_drizzle_drop)
    val rainSplash: Bitmap? get() = getOrDecode(R.drawable.wx3d_rain_splash)

    val snowCrystal: Bitmap? get() = getOrDecode(R.drawable.htc_snow_crystal)
    val snowWhite: Bitmap? get() = getOrDecode(R.drawable.htc_snow_white)
    val snowBokeh: Bitmap? get() = getOrDecode(R.drawable.wx3d_snow_bokeh)

    val fogBank: Bitmap? get() = getOrDecode(R.drawable.htc_fog_bank)
    val fogMist: Bitmap? get() = getOrDecode(R.drawable.htc_fog_mist)
}
