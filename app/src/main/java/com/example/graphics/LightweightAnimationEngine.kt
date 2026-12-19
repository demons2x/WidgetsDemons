package com.example.graphics

import android.content.Context
import android.provider.Settings
import com.example.widget.WidgetAnimationPolicy
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * Module D — Limited Animation Engine.
 *
 * Strictly enforces static-by-default, bounded, lifecycle-aware, low-FPS animations:
 * - Decorative animation target: 15 FPS (~67 ms interval).
 * - Normal lightweight animation target: 15–24 FPS (18 FPS default, ~56 ms interval).
 * - Calm ambient preview mode: ~5.5 FPS (180 ms interval).
 * - Hard maximum cap: 30 FPS (33 ms interval); never schedules 60 FPS continuous loops.
 * - Respects system reduced-motion ([Settings.Global.ANIMATOR_DURATION_SCALE] == 0f),
 *   Battery Saver, screen interactivity, visibility, low battery, and thermal status.
 */
object LightweightAnimationEngine {

    enum class AnimationMode(val targetFps: Int, val minFrameIntervalMs: Long) {
        OFF(targetFps = 0, minFrameIntervalMs = Long.MAX_VALUE),
        CALM_WEATHER(targetFps = 5, minFrameIntervalMs = 180L),
        DECORATIVE(targetFps = 15, minFrameIntervalMs = 67L),
        NORMAL_LIGHTWEIGHT(targetFps = 18, minFrameIntervalMs = 56L),
        SMOOTH_MAX(targetFps = 30, minFrameIntervalMs = 34L)
    }

    const val DECORATIVE_TARGET_FPS = 15
    const val MIN_LIGHTWEIGHT_FPS = 15
    const val MAX_LIGHTWEIGHT_FPS = 24
    const val HARD_MAX_FPS = 30
    const val HARD_MIN_INTERVAL_MS = 33L // ~30 FPS ceiling
    const val SUPPRESSED_RECHECK_DELAY_MS = 1_000L

    private val activeAnimations = ConcurrentHashMap.newKeySet<String>()
    private val lastFrameTimesMs = ConcurrentHashMap<String, Long>()

    private val framesEmitted = AtomicLong(0L)
    private val framesThrottled = AtomicLong(0L)
    private val pausedByLifecycleCount = AtomicInteger(0)
    private val pausedByReducedMotionCount = AtomicInteger(0)

    fun resolveIntervalMs(mode: AnimationMode): Long {
        if (mode == AnimationMode.OFF) return Long.MAX_VALUE
        return mode.minFrameIntervalMs.coerceAtLeast(HARD_MIN_INTERVAL_MS)
    }

    /**
     * Returns true when the user enabled Android's "Remove animations" / reduced-motion accessibility setting.
     */
    fun isReducedMotionEnabled(context: Context): Boolean {
        val scale = runCatching {
            Settings.Global.getFloat(
                context.applicationContext.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1.0f
            )
        }.getOrDefault(1.0f)
        return scale <= 0.001f
    }

    fun isAnimationAllowed(
        enableWidgetWeatherAnimation: Boolean,
        showWeatherSection: Boolean,
        isVisible: Boolean,
        isReducedMotion: Boolean = false,
        isScreenInteractive: Boolean = true,
        isPowerSaveMode: Boolean = false,
        batteryPercent: Int? = null,
        isCharging: Boolean = false,
        batteryTempC: Float? = null,
        thermalStatus: Int = 0
    ): Boolean {
        if (!isVisible) {
            pausedByLifecycleCount.incrementAndGet()
            return false
        }
        if (isReducedMotion) {
            pausedByReducedMotionCount.incrementAndGet()
            return false
        }
        return WidgetAnimationPolicy.shouldAnimateWidget(
            enableWidgetWeatherAnimation = enableWidgetWeatherAnimation,
            showWeatherSection = showWeatherSection,
            isScreenInteractive = isScreenInteractive,
            isPowerSaveMode = isPowerSaveMode,
            batteryPercent = batteryPercent ?: 100,
            isCharging = isCharging,
            batteryTempC = batteryTempC ?: 30f,
            thermalStatus = thermalStatus
        )
    }

    fun registerActive(animationId: String) {
        activeAnimations.add(animationId)
    }

    fun unregisterActive(animationId: String) {
        activeAnimations.remove(animationId)
        lastFrameTimesMs.remove(animationId)
    }

    /**
     * Returns true when enough elapsed time has passed for [animationId] to emit a new frame.
     * Prevents bursts above the configured FPS budget (always <= 30 FPS).
     */
    fun shouldAdvanceFrame(
        animationId: String,
        nowMs: Long,
        mode: AnimationMode
    ): Boolean {
        if (mode == AnimationMode.OFF) {
            framesThrottled.incrementAndGet()
            return false
        }
        val minInterval = resolveIntervalMs(mode)
        val last = lastFrameTimesMs[animationId]
        if (last != null && (nowMs - last) in 0 until minInterval) {
            framesThrottled.incrementAndGet()
            return false
        }
        lastFrameTimesMs[animationId] = nowMs
        framesEmitted.incrementAndGet()
        return true
    }

    /**
     * Steps a normalized 0..1 progress value across a finite discrete frame sequence.
     */
    fun discreteFrameProgress(frameIndex: Int, totalFrames: Int): Float {
        if (totalFrames <= 1) return 0f
        val safeIdx = ((frameIndex % totalFrames) + totalFrames) % totalFrames
        return safeIdx.toFloat() / totalFrames.toFloat()
    }

    data class AnimationStats(
        val activeCount: Int,
        val framesEmitted: Long,
        val framesThrottled: Long,
        val pausedByLifecycleCount: Int,
        val pausedByReducedMotionCount: Int
    )

    fun stats(): AnimationStats = AnimationStats(
        activeCount = activeAnimations.size,
        framesEmitted = framesEmitted.get(),
        framesThrottled = framesThrottled.get(),
        pausedByLifecycleCount = pausedByLifecycleCount.get(),
        pausedByReducedMotionCount = pausedByReducedMotionCount.get()
    )

    internal fun resetForTests() {
        activeAnimations.clear()
        lastFrameTimesMs.clear()
        framesEmitted.set(0L)
        framesThrottled.set(0L)
        pausedByLifecycleCount.set(0)
        pausedByReducedMotionCount.set(0)
    }
}
