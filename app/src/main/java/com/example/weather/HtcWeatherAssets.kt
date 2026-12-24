package com.example.weather

import android.content.ComponentCallbacks2
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Looper
import android.util.LruCache
import com.example.model.WeatherEffectType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * On-demand lazy in-memory cache for static weather icons (`htc_wx_*`).
 * Only decodes the single icon matching the active weather condition off the main thread.
 */
object HtcWeatherAssets {

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var lastEffectKey: String? = null

    private val _spriteReadyEpoch = MutableStateFlow(0)
    val spriteReadyEpoch: StateFlow<Int> = _spriteReadyEpoch.asStateFlow()

    private const val MAX_ICON_CACHE_BYTES = 4 * 1024 * 1024 // 4 MB cap for static icons

    private val cache = object : LruCache<Int, Bitmap>(MAX_ICON_CACHE_BYTES) {
        override fun sizeOf(key: Int, value: Bitmap): Int = value.allocationByteCount.coerceAtLeast(1)
    }
    private val decodeLocks = ConcurrentHashMap<Int, Any>()
    private val inFlightKeys = ConcurrentHashMap.newKeySet<String>()
    private val decodeAttemptCount = AtomicInteger(0)
    private val mainThreadDecodeSkipCount = AtomicInteger(0)
    private val preloadCallCount = AtomicInteger(0)
    private val preloadWorkCount = AtomicInteger(0)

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
     * Preloads the single static weather icon for the given condition off the main thread.
     * Returns immediately if already cached or if called on the main thread.
     */
    fun preloadForEffect(
        context: Context,
        effect: WeatherEffectType,
        isDay: Boolean,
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
        val key = "${effect.name}_wx${iconNum}_${effectiveDay}_icon"
        val iconId = WeatherIcons.drawableId(context, effectiveWmo, effectiveDay)
        if (iconId == 0) return

        // Fast path: icon already cached
        if (cache.get(iconId) != null) {
            lastEffectKey = key
            return
        }

        if (!inFlightKeys.add(key)) {
            return
        }
        preloadWorkCount.incrementAndGet()
        try {
            if (lastEffectKey != key) {
                lastEffectKey = key
                val cachedKeys = cache.snapshot().keys
                for (resId in cachedKeys) {
                    if (resId != iconId) {
                        cache.remove(resId)
                    }
                }
            }
            if (cache.get(iconId) == null && getOrDecode(iconId) != null) {
                _spriteReadyEpoch.update { it + 1 }
            }
        } finally {
            inFlightKeys.remove(key)
        }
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
            }
            val decoded = runCatching {
                BitmapFactory.decodeResource(ctx.resources, resId, opts)
            }.getOrNull()
            if (decoded != null) {
                cache.put(resId, decoded)
            }
            return decoded
        }
    }
}
