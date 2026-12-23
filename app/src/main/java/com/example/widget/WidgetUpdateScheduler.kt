package com.example.widget

import android.content.Context
import com.example.model.HudTelemetryState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicLong

/**
 * Shared debounced, single-flight widget update scheduler.
 *
 * Prevents overlapping widget renders and coalesces burst triggers
 * (e.g. ACTION_BATTERY_CHANGED + ACTION_POWER_SAVE_MODE_CHANGED + ACTION_SCREEN_ON,
 * or TIME_SET + TIMEZONE_CHANGED + DATE_CHANGED) into a single render pass.
 */
object WidgetUpdateScheduler {

    private const val DEFAULT_DEBOUNCE_MS = 250L
    private const val NETWORK_FETCH_TIMEOUT_MS = 10_500L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val stateLock = Any()
    private val executionMutex = Mutex()

    private var debounceJob: Job? = null
    private var pendingFullUpdate: Boolean = false
    private var pendingClockOnly: Boolean = false
    private var pendingForceWeather: Boolean = false
    private var pendingAllowNetwork: Boolean = false
    private var pendingForceRender: Boolean = false
    private var pendingPreloadedState: HudTelemetryState? = null
    private var pendingAppContext: Context? = null

    private val requestCount = AtomicLong(0L)
    private val executedCount = AtomicLong(0L)
    private val coalescedCount = AtomicLong(0L)
    private val skippedNoWidgetsCount = AtomicLong(0L)

    @Volatile
    internal var debounceWindowMs: Long = DEFAULT_DEBOUNCE_MS

    /**
     * Optional override hook used strictly by JVM/Robolectric tests to verify
     * coalescing/debouncing behavior without rendering bitmaps.
     */
    @Volatile
    internal var testUpdateHandler: (suspend (fullUpdate: Boolean, forceWeather: Boolean) -> Unit)? = null

    @Volatile
    internal var lastExecutedForceRenderForTests: Boolean = false

    @Volatile
    internal var networkStateFetcherForTests: (suspend (Context, Boolean, Boolean) -> HudTelemetryState?)? = null

    fun requestWidgetUpdate(
        context: Context,
        forceWeatherRefresh: Boolean = false,
        allowNetworkWeatherFetch: Boolean = forceWeatherRefresh,
        preloadedState: HudTelemetryState? = null,
        reason: String = "",
        forceRender: Boolean = false
    ) {
        val appCtx = context.applicationContext
        requestCount.incrementAndGet()
        WidgetPerfLogger.init(appCtx)
        WidgetPerfLogger.recordUpdateRequest(reason.ifBlank { "update" })
        synchronized(stateLock) {
            if (pendingFullUpdate || pendingClockOnly) {
                coalescedCount.incrementAndGet()
            }
            pendingAppContext = appCtx
            pendingFullUpdate = true
            pendingForceWeather = pendingForceWeather || forceWeatherRefresh
            pendingAllowNetwork = pendingAllowNetwork || allowNetworkWeatherFetch
            pendingForceRender = pendingForceRender || forceRender || forceWeatherRefresh
            if (preloadedState != null) {
                pendingPreloadedState = preloadedState
            }
            scheduleFlushLocked()
        }
    }

    fun requestClockSync(
        context: Context,
        reason: String = "",
        forceRender: Boolean = false
    ) {
        requestClockSyncJob(context, reason, forceRender)
    }

    internal fun requestClockSyncJob(
        context: Context,
        reason: String = "",
        forceRender: Boolean = false
    ): Job? {
        val appCtx = context.applicationContext
        requestCount.incrementAndGet()
        WidgetPerfLogger.init(appCtx)
        WidgetPerfLogger.recordUpdateRequest(reason.ifBlank { "clock_sync" })
        return synchronized(stateLock) {
            if (pendingClockOnly || pendingFullUpdate) {
                coalescedCount.incrementAndGet()
            }
            pendingAppContext = appCtx
            pendingClockOnly = true
            pendingForceRender = pendingForceRender || forceRender
            scheduleFlushLocked()
        }
    }

    suspend fun requestWidgetUpdateNow(
        context: Context,
        forceWeatherRefresh: Boolean = false,
        allowNetworkWeatherFetch: Boolean = forceWeatherRefresh,
        preloadedState: HudTelemetryState? = null,
        forceRender: Boolean = false
    ) {
        val appCtx = context.applicationContext
        requestCount.incrementAndGet()
        WidgetPerfLogger.init(appCtx)
        WidgetPerfLogger.recordUpdateRequest("update_now")
        synchronized(stateLock) {
            pendingAppContext = appCtx
            pendingFullUpdate = true
            pendingForceWeather = pendingForceWeather || forceWeatherRefresh
            pendingAllowNetwork = pendingAllowNetwork || allowNetworkWeatherFetch
            pendingForceRender = pendingForceRender || forceRender || forceWeatherRefresh
            if (preloadedState != null) {
                pendingPreloadedState = preloadedState
            }
            debounceJob?.cancel()
            debounceJob = null
        }
        flushPending()
    }

    suspend fun requestClockSyncNow(
        context: Context,
        forceRender: Boolean = false
    ) {
        val appCtx = context.applicationContext
        requestCount.incrementAndGet()
        WidgetPerfLogger.init(appCtx)
        WidgetPerfLogger.recordUpdateRequest("clock_sync_now")
        synchronized(stateLock) {
            pendingAppContext = appCtx
            pendingClockOnly = true
            pendingForceRender = pendingForceRender || forceRender
            debounceJob?.cancel()
            debounceJob = null
        }
        flushPending()
    }

    private fun scheduleFlushLocked(): Job {
        debounceJob?.cancel()
        val window = debounceWindowMs
        val job = scope.launch {
            if (window > 0L) {
                delay(window)
            }
            flushPending()
        }
        debounceJob = job
        return job
    }

    internal suspend fun flushPending() {
        val appCtx: Context
        val doFull: Boolean
        val doClock: Boolean
        val forceWeather: Boolean
        val allowNetwork: Boolean
        val doForceRender: Boolean
        val preloaded: HudTelemetryState?

        synchronized(stateLock) {
            appCtx = pendingAppContext ?: return
            doFull = pendingFullUpdate
            doClock = pendingClockOnly
            forceWeather = pendingForceWeather
            allowNetwork = pendingAllowNetwork
            doForceRender = pendingForceRender
            preloaded = pendingPreloadedState

            pendingFullUpdate = false
            pendingClockOnly = false
            pendingForceWeather = false
            pendingAllowNetwork = false
            pendingForceRender = false
            pendingPreloadedState = null
            debounceJob = null
        }

        if (!doFull && !doClock) return

        // R2: Perform network weather fetches BEFORE acquiring executionMutex/coordinatorMutex/updateMutex
        // so slow or failing network requests never stall minute clock ticks.
        val resolvedPreloaded = if (doFull && preloaded == null && (allowNetwork || forceWeather) && testUpdateHandler == null) {
            if (!WidgetScheduleManager.hasAnyInstalledWidgets(appCtx)) {
                skippedNoWidgetsCount.incrementAndGet()
                WidgetScheduleManager.cancelAllWhenNoWidgets(appCtx)
                return
            }
            val customFetcher = networkStateFetcherForTests
            if (customFetcher != null) {
                customFetcher(appCtx, forceWeather, allowNetwork)
            } else {
                withTimeoutOrNull(NETWORK_FETCH_TIMEOUT_MS) {
                    runCatching {
                        com.example.data.HudPreferencesRepository(appCtx).buildCurrentHudState(
                            forceWeatherRefresh = forceWeather,
                            allowNetworkWeatherFetch = allowNetwork
                        )
                    }.getOrNull()
                } ?: WidgetCoordinator.buildLocalStateFallback(appCtx)
            }
        } else {
            preloaded
        }

        executionMutex.withLock {
            val handler = testUpdateHandler
            if (handler != null) {
                executedCount.incrementAndGet()
                lastExecutedForceRenderForTests = doForceRender
                handler(doFull, forceWeather)
                return@withLock
            }

            if (!WidgetScheduleManager.hasAnyInstalledWidgets(appCtx)) {
                skippedNoWidgetsCount.incrementAndGet()
                WidgetScheduleManager.cancelAllWhenNoWidgets(appCtx)
                return@withLock
            }

            executedCount.incrementAndGet()
            lastExecutedForceRenderForTests = doForceRender
            runCatching {
                if (doFull) {
                    WidgetCoordinator.updateAllWidgetProviders(
                        context = appCtx,
                        forceWeatherRefresh = forceWeather,
                        allowNetworkWeatherFetch = false,
                        preloadedState = resolvedPreloaded,
                        forceRender = doForceRender
                    )
                } else {
                    WidgetCoordinator.syncAllClocks(appCtx, forceRender = doForceRender)
                }
            }
            WidgetPerfLogger.maybeFlush()
        }
    }

    data class SchedulerStats(
        val requestCount: Long,
        val executedCount: Long,
        val coalescedCount: Long,
        val skippedNoWidgetsCount: Long
    )

    fun getStats(): SchedulerStats = SchedulerStats(
        requestCount = requestCount.get(),
        executedCount = executedCount.get(),
        coalescedCount = coalescedCount.get(),
        skippedNoWidgetsCount = skippedNoWidgetsCount.get()
    )

    internal fun resetForTests() {
        synchronized(stateLock) {
            debounceJob?.cancel()
            debounceJob = null
            pendingFullUpdate = false
            pendingClockOnly = false
            pendingForceWeather = false
            pendingAllowNetwork = false
            pendingForceRender = false
            pendingPreloadedState = null
            pendingAppContext = null
        }
        requestCount.set(0L)
        executedCount.set(0L)
        coalescedCount.set(0L)
        skippedNoWidgetsCount.set(0L)
        debounceWindowMs = DEFAULT_DEBOUNCE_MS
        testUpdateHandler = null
        lastExecutedForceRenderForTests = false
        networkStateFetcherForTests = null
    }
}
