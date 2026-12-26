package com.example.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.util.SizeF
import android.view.View
import android.widget.RemoteViews
import androidx.annotation.LayoutRes
import androidx.core.content.FileProvider
import com.example.ClockSyncManager
import com.example.MainActivity
import com.example.R
import com.example.WidgetShortcutActivity
import com.example.background.HudBackgroundSyncWorker
import com.example.data.HudPreferencesRepository
import com.example.model.ClockStyle
import com.example.model.HudTelemetryState
import com.example.model.WidgetPresetStyle
import com.example.weather.WeatherFxActivity
import com.example.weather.WeatherIcons
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.roundToInt

/**
 * Shared 5x2 Liquid Glass widget engine powering all 11 HUD widget providers
 * with supersampled FileProvider WebP rendering, static weather icon rendering,
 * zero flip-burst clock rendering, and same-minute duplicate redraw prevention.
 */
internal class ComboHudWidgetHost(
    internal val providerClass: Class<*>,
    private val preset: WidgetPresetStyle,
    @LayoutRes private val layoutResId: Int,
    private val actionRefresh: String,
    private val actionTick: String,
    private val requestCodeBase: Int,
    @Suppress("unused") private val clockPrefsName: String,
    private val filePrefix: String,
    private val usesNativeTelemetry: Boolean = false
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val updateMutex = Mutex()
    private val isManualRefreshInFlight = AtomicBoolean(false)
    private val renderSeq = AtomicLong(0L)

    @Volatile
    private var lastRenderedSignature: String? = null

    @Volatile
    private var lastRenderedEpochMinute: Long = -1L

    @Volatile
    private var lastBoundLayoutKey: String? = null

    @Volatile
    private var lastBoundIdsKey: String? = null

    @Volatile
    private var lastWeatherImageKey: String? = null

    private val requestCodeTick get() = requestCodeBase + 1
    private val requestCodeOpenApp get() = requestCodeBase + 2
    private val requestCodeRefresh get() = requestCodeBase + 3
    private val requestCodeClock get() = requestCodeBase + 4
    private val requestCodeWeather get() = requestCodeBase + 5

    @Volatile
    internal var stateLoaderForTests: (suspend (Context, Boolean, Boolean) -> HudTelemetryState)? = null

    @Volatile
    internal var onRenderThreadForTests: ((String) -> Unit)? = null

    @Volatile
    internal var widgetDispatcherForTests: ((IntArray, RemoteViews) -> Unit)? = null

    @Volatile
    internal var partialWidgetDispatcherForTests: ((Int, RemoteViews) -> Unit)? = null

    @Volatile
    internal var lastRenderedSnapshotForTests: com.example.graphics.ConditionalRenderingEngine.WidgetStateSnapshot? = null

    internal fun resetForTests() {
        lastRenderedSignature = null
        lastRenderedEpochMinute = -1L
        lastBoundLayoutKey = null
        lastBoundIdsKey = null
        lastWeatherImageKey = null
        stateLoaderForTests = null
        onRenderThreadForTests = null
        widgetDispatcherForTests = null
        partialWidgetDispatcherForTests = null
        lastRenderedSnapshotForTests = null
        if (usesNativeTelemetry) {
            PanelPillNativeTelemetry.clearAll()
        }
    }

    fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        if (appWidgetIds.isEmpty()) return
        val appCtx = context.applicationContext
        ClockSyncManager.ensureRegistered(appCtx)
        WidgetScheduleManager.syncScheduleState(appCtx)

        scope.launch {
            runUpdateFromBroadcast(appCtx, appWidgetManager, appWidgetIds)
        }
    }

    fun onUpdateAsync(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
        onFinish: () -> Unit
    ) {
        if (appWidgetIds.isEmpty()) {
            onFinish()
            return
        }
        val appCtx = context.applicationContext
        ClockSyncManager.ensureRegistered(appCtx)
        WidgetScheduleManager.syncScheduleState(appCtx)

        scope.launch {
            try {
                runUpdateFromBroadcast(appCtx, appWidgetManager, appWidgetIds)
            } finally {
                onFinish()
            }
        }
    }

    private suspend fun runUpdateFromBroadcast(
        appCtx: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        try {
            val currentIdsKey = appWidgetIds.joinToString(",")
            val needsFull = lastRenderedSignature == null ||
                lastBoundIdsKey != currentIdsKey ||
                usesNativeTelemetry
            performUpdate(
                context = appCtx,
                appWidgetManager = appWidgetManager,
                appWidgetIds = appWidgetIds,
                forceWeatherRefresh = false,
                allowNetworkWeatherFetch = false,
                requireFullUpdate = needsFull
            )
        } catch (_: Throwable) {
            if (lastRenderedSignature == null) {
                pushFallbackViewsOffMain(appCtx, appWidgetManager, appWidgetIds)
            }
        }
    }

    private suspend fun pushFallbackViewsOffMain(
        appCtx: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        runCatching {
            val fallbackState = WidgetCoordinator.buildLocalStateFallback(appCtx)
            val targetAspect = resolveTargetAspect(appCtx, appWidgetManager, appWidgetIds)
            val views = buildRemoteViews(appCtx, fallbackState, targetAspect = targetAspect)
            val dispatcher = widgetDispatcherForTests
            if (dispatcher != null) {
                dispatcher.invoke(appWidgetIds, views)
            } else {
                appWidgetManager.updateAppWidget(appWidgetIds, views)
            }
        }
    }

    fun onAppWidgetOptionsChangedAsync(
        context: Context,
        appWidgetId: Int,
        onFinish: () -> Unit
    ) {
        scope.launch {
            try {
                val appWidgetManager = AppWidgetManager.getInstance(context)
                performUpdate(
                    context = context,
                    appWidgetManager = appWidgetManager,
                    appWidgetIds = intArrayOf(appWidgetId),
                    forceWeatherRefresh = false,
                    forceRender = true,
                    requireFullUpdate = true
                )
            } catch (_: Throwable) {
            } finally {
                onFinish()
            }
        }
    }

    internal fun triggerRefreshFromInternalReceiver(
        context: Context,
        goAsyncBlock: () -> android.content.BroadcastReceiver.PendingResult?
    ) {
        val appCtx = context.applicationContext
        ClockSyncManager.ensureRegistered(appCtx)
        val manager = AppWidgetManager.getInstance(appCtx)
        val ids = manager.getAppWidgetIds(ComponentName(appCtx, providerClass))
        if (ids.isEmpty()) return
        if (!isManualRefreshInFlight.compareAndSet(false, true)) return
        val pendingResult = goAsyncBlock()
        scope.launch {
            try {
                performUpdate(
                    context = appCtx,
                    appWidgetManager = manager,
                    appWidgetIds = ids,
                    forceWeatherRefresh = true,
                    forceRender = true,
                    allowNetworkWeatherFetch = true,
                    showLoadingStateFirst = true,
                    isClockOnly = false
                )
            } catch (_: Throwable) {
            } finally {
                isManualRefreshInFlight.set(false)
                pendingResult?.finish()
            }
        }
    }

    fun handleReceive(
        context: Context,
        intent: Intent,
        goAsyncBlock: () -> android.content.BroadcastReceiver.PendingResult
    ) {
        ClockSyncManager.ensureRegistered(context.applicationContext)
        val action = intent.action ?: return
        val appCtx = context.applicationContext
        if (action == actionRefresh) {
            // R5: Reject custom refresh actions delivered to the exported widget provider.
            // Legitimate launcher taps are routed through non-exported WidgetRefreshReceiver.
            return
        }

        if (action == actionTick) {
            if (!isScreenInteractive(appCtx)) {
                WidgetScheduleManager.cancelClockSync(appCtx)
                return
            }
            if (ClockRedrawGuard.shouldSkipClockTick(
                    lastRenderedEpochMinute = lastRenderedEpochMinute,
                    nowMillis = System.currentTimeMillis(),
                    hasRenderedOnce = lastRenderedSignature != null
                )
            ) {
                return
            }
            val manager = AppWidgetManager.getInstance(appCtx)
            val ids = manager.getAppWidgetIds(ComponentName(appCtx, providerClass))
            if (ids.isEmpty()) {
                WidgetScheduleManager.cancelAllWhenNoWidgetsIfEmpty(appCtx)
                return
            }
            val pendingResult = goAsyncBlock()
            scope.launch {
                try {
                    performUpdate(
                        context = appCtx,
                        appWidgetManager = manager,
                        appWidgetIds = ids,
                        forceWeatherRefresh = false,
                        forceRender = false,
                        allowNetworkWeatherFetch = false,
                        isClockOnly = true
                    )
                } catch (_: Throwable) {
                } finally {
                    pendingResult.finish()
                }
            }
        }
    }

    fun onEnabled(context: Context) {
        val appCtx = context.applicationContext
        ClockSyncManager.ensureRegistered(appCtx)
        lastRenderedSignature = null
        lastRenderedEpochMinute = -1L
        lastBoundLayoutKey = null
        lastBoundIdsKey = null
        lastWeatherImageKey = null
        if (usesNativeTelemetry) {
            PanelPillNativeTelemetry.clearAll()
        }
        WidgetScheduleManager.syncScheduleState(appCtx)
        scope.launch {
            val interval = runCatching {
                HudPreferencesRepository(appCtx).getSettings().autoRefreshIntervalMinutes
            }.getOrDefault(60)
            HudBackgroundSyncWorker.scheduleOrCancel(appCtx, interval)
        }
    }

    fun onDeleted(context: Context, appWidgetIds: IntArray) {
        if (usesNativeTelemetry) {
            for (id in appWidgetIds) {
                PanelPillNativeTelemetry.clearWidget(id)
            }
        }
    }

    fun onDisabled(context: Context) {
        val appCtx = context.applicationContext
        lastRenderedSignature = null
        lastRenderedEpochMinute = -1L
        lastBoundLayoutKey = null
        lastBoundIdsKey = null
        lastWeatherImageKey = null
        if (usesNativeTelemetry) {
            PanelPillNativeTelemetry.clearAll()
        }
        WidgetScheduleManager.cancelAllWhenNoWidgetsIfEmpty(appCtx)
        runCatching {
            val dir = File(appCtx.filesDir, HUD_RENDER_DIR)
            dir.listFiles { f -> f.isFile && f.name.startsWith(filePrefix) }?.forEach { it.delete() }
        }
    }

    suspend fun updateAllWidgets(
        context: Context,
        forceWeatherRefresh: Boolean = false,
        allowNetworkWeatherFetch: Boolean = forceWeatherRefresh,
        preloadedState: HudTelemetryState? = null,
        forceRender: Boolean = forceWeatherRefresh,
        widgetDispatcher: ((IntArray, RemoteViews) -> Unit)? = null
    ) {
        val appCtx = context.applicationContext
        val manager = AppWidgetManager.getInstance(appCtx)
        val ids = manager.getAppWidgetIds(ComponentName(appCtx, providerClass))
        if (ids.isNotEmpty()) {
            performUpdate(
                context = appCtx,
                appWidgetManager = manager,
                appWidgetIds = ids,
                forceWeatherRefresh = forceWeatherRefresh,
                forceRender = forceRender,
                allowNetworkWeatherFetch = allowNetworkWeatherFetch,
                preloadedState = preloadedState,
                isClockOnly = false,
                widgetDispatcher = widgetDispatcher
            )
        }
    }

    internal fun willSkipClockTick(nowMillis: Long): Boolean {
        return ClockRedrawGuard.shouldSkipClockTick(
            lastRenderedEpochMinute = lastRenderedEpochMinute,
            nowMillis = nowMillis,
            hasRenderedOnce = lastRenderedSignature != null
        )
    }

    suspend fun syncClockOnly(
        context: Context,
        preloadedState: HudTelemetryState? = null,
        forceRender: Boolean = false,
        widgetDispatcher: ((IntArray, RemoteViews) -> Unit)? = null
    ) {
        if (ClockRedrawGuard.shouldSkipClockTick(
                lastRenderedEpochMinute = lastRenderedEpochMinute,
                nowMillis = System.currentTimeMillis(),
                hasRenderedOnce = lastRenderedSignature != null,
                forceRender = forceRender
            )
        ) {
            return
        }
        val appCtx = context.applicationContext
        val manager = AppWidgetManager.getInstance(appCtx)
        val ids = manager.getAppWidgetIds(ComponentName(appCtx, providerClass))
        if (ids.isNotEmpty()) {
            performUpdate(
                context = appCtx,
                appWidgetManager = manager,
                appWidgetIds = ids,
                forceWeatherRefresh = false,
                forceRender = forceRender,
                allowNetworkWeatherFetch = false,
                preloadedState = preloadedState,
                isClockOnly = true,
                widgetDispatcher = widgetDispatcher
            )
        }
    }

    fun onSystemClockChanged(context: Context, reasonAction: String) {
        val appCtx = context.applicationContext
        if (reasonAction == Intent.ACTION_TIME_TICK && !isScreenInteractive(appCtx)) {
            return
        }
        if (reasonAction == Intent.ACTION_TIME_TICK && ClockRedrawGuard.shouldSkipClockTick(
                lastRenderedEpochMinute = lastRenderedEpochMinute,
                nowMillis = System.currentTimeMillis(),
                hasRenderedOnce = lastRenderedSignature != null
            )
        ) {
            return
        }
        scope.launch {
            runCatching {
                syncClockOnly(appCtx)
            }
        }
    }

    fun buildPinPreviewRemoteViews(
        context: Context,
        state: HudTelemetryState,
        targetAspect: Float = 2.45f
    ): RemoteViews {
        val appContext = context.applicationContext
        val bitmap = if (usesNativeTelemetry && !state.customization.showWeatherSection) {
            null
        } else if (usesNativeTelemetry) {
            val (w, h) = resolveNativeWeatherCardSize(state, targetAspect, highRes = false)
            renderBaseBitmap(
                context = appContext,
                state = state,
                widthPx = w,
                heightPx = h,
                clockFlipProgress = 1f
            )
        } else {
            val (renderW, renderH) = resolveRenderSize(targetAspect)
            renderBaseBitmap(
                context = appContext,
                state = state,
                widthPx = renderW,
                heightPx = renderH,
                clockFlipProgress = 1f
            )
        }
        val flipClockBitmap = if (usesNativeTelemetry && PanelPillNativeTelemetry.isFlipClockStyle(state)) {
            PanelPillHudWidgetRenderer.renderFlipClockBitmap(appContext, state)
        } else {
            null
        }
        return RemoteViews(appContext.packageName, layoutResId).apply {
            if (bitmap != null) {
                setImageViewBitmap(R.id.hud_widget_image, bitmap)
            }
            if (flipClockBitmap != null) {
                setImageViewBitmap(R.id.hud_clock_flip_image, flipClockBitmap)
            }
            if (usesNativeTelemetry) {
                val safeAspect = targetAspect.coerceIn(1.55f, 2.95f)
                val previewWidthDp = 360f
                val previewHeightDp = (previewWidthDp / safeAspect).coerceAtLeast(100f)
                PanelPillNativeTelemetry.applyFull(
                    context = appContext,
                    views = this,
                    state = state,
                    widgetWidthDp = previewWidthDp,
                    widgetHeightDp = previewHeightDp,
                    appWidgetId = null
                )
            }
        }
    }

    fun buildRemoteViews(
        context: Context,
        state: HudTelemetryState,
        clockFlipProgress: Float = 1f,
        targetAspect: Float = 2.45f,
        renderedImageUri: Uri? = null,
        widgetWidthDp: Float? = null,
        widgetHeightDp: Float? = null,
        appWidgetId: Int? = null
    ): RemoteViews {
        val appContext = context.applicationContext
        val honorActive = HonorGlassMode.isActive(appContext)
        val resolvedLayoutRes = HonorGlassMode.resolveLayoutRes(appContext, layoutResId, appOnly = false)
        val needsWeatherBitmap = !usesNativeTelemetry || state.customization.showWeatherSection
        val fallbackBitmap = if (renderedImageUri == null && needsWeatherBitmap) {
            val (renderW, renderH) = if (usesNativeTelemetry) {
                resolveNativeWeatherCardSize(state, targetAspect, highRes = false)
            } else {
                resolveRenderSize(targetAspect)
            }
            renderBaseBitmap(
                context = appContext,
                state = state,
                widthPx = renderW,
                heightPx = renderH,
                clockFlipProgress = clockFlipProgress,
                suppressOuterGlass = honorActive
            )
        } else {
            null
        }
        val flipClockBitmap = if (usesNativeTelemetry && PanelPillNativeTelemetry.isFlipClockStyle(state)) {
            PanelPillHudWidgetRenderer.renderFlipClockBitmap(
                context = appContext,
                state = state,
                clockFlipProgress = clockFlipProgress
            )
        } else {
            null
        }

        val openAppIntent = Intent(appContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openAppPending = PendingIntent.getActivity(
            appContext,
            requestCodeOpenApp,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val clockIntent = Intent(appContext, WidgetShortcutActivity::class.java).apply {
            action = "com.example.ACTION_WIDGET_SHORTCUT_CLOCK_${preset.name}"
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(SystemHudWidgetProvider.EXTRA_WIDGET_SHORTCUT, SystemHudWidgetProvider.SHORTCUT_CLOCK)
        }
        val clockPending = PendingIntent.getActivity(
            appContext,
            requestCodeClock,
            clockIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val weatherIntent = if (state.customization.showWeatherSection) {
            WeatherFxActivity.intent(
                appContext,
                WeatherIcons.iconNumber(state.weatherCode, state.isDay)
            )
        } else {
            Intent(appContext, WidgetShortcutActivity::class.java).apply {
                action = "com.example.ACTION_WIDGET_SHORTCUT_WEATHER_${preset.name}"
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(SystemHudWidgetProvider.EXTRA_WIDGET_SHORTCUT, SystemHudWidgetProvider.SHORTCUT_WEATHER)
            }
        }
        val weatherPending = PendingIntent.getActivity(
            appContext,
            requestCodeWeather,
            weatherIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val refreshIntent = WidgetRefreshReceiver.createRefreshIntent(
            context = appContext,
            providerClass = providerClass,
            actionTag = actionRefresh
        )
        val refreshPending = PendingIntent.getBroadcast(
            appContext,
            requestCodeRefresh,
            refreshIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return RemoteViews(appContext.packageName, resolvedLayoutRes).apply {
            if (honorActive) {
                HonorGlassMode.applyRootCornerBackground(this, state.customization.widgetCornerRadiusDp)
            } else if (usesNativeTelemetry) {
                PanelPillNativeTelemetry.applyShellCornerBackground(this, state.customization.widgetCornerRadiusDp)
            }
            if (renderedImageUri != null && needsWeatherBitmap) {
                setImageViewUri(R.id.hud_widget_image, renderedImageUri)
            } else if (fallbackBitmap != null) {
                setImageViewBitmap(R.id.hud_widget_image, fallbackBitmap)
            }
            if (flipClockBitmap != null) {
                setImageViewBitmap(R.id.hud_clock_flip_image, flipClockBitmap)
            }
            setOnClickPendingIntent(R.id.widget_root, openAppPending)
            setOnClickPendingIntent(R.id.hud_open_app_strip, openAppPending)
            setOnClickPendingIntent(R.id.hud_clock_hotspot, clockPending)
            setOnClickPendingIntent(R.id.hud_weather_hotspot, weatherPending)
            setOnClickPendingIntent(R.id.hud_refresh_hotspot, refreshPending)
            setOnClickPendingIntent(R.id.hud_tab_pin, refreshPending)
            setOnClickPendingIntent(R.id.hud_tab_temp, refreshPending)
            setOnClickPendingIntent(R.id.hud_tab_ram, refreshPending)
            setOnClickPendingIntent(R.id.hud_tab_storage, refreshPending)
            if (usesNativeTelemetry) {
                val safeAspect = targetAspect.coerceIn(1.55f, 2.95f)
                val resolvedW = widgetWidthDp ?: 360f
                val resolvedH = widgetHeightDp ?: (resolvedW / safeAspect).coerceAtLeast(100f)
                PanelPillNativeTelemetry.applyFull(
                    context = appContext,
                    views = this,
                    state = state,
                    widgetWidthDp = resolvedW,
                    widgetHeightDp = resolvedH,
                    appWidgetId = appWidgetId
                )
            }
        }
    }

    fun scheduleTickAlarm(context: Context) {
        WidgetScheduleManager.syncScheduleState(context.applicationContext)
    }

    fun cancelTickAlarm(context: Context) {
        WidgetScheduleManager.cancelAllWhenNoWidgetsIfEmpty(context.applicationContext)
    }

    private fun renderBaseBitmap(
        context: Context,
        state: HudTelemetryState,
        widthPx: Int,
        heightPx: Int,
        clockFlipProgress: Float,
        suppressOuterGlass: Boolean = false
    ): Bitmap = HonorGlassMode.withOuterGlassSuppressed(suppressOuterGlass) {
        onRenderThreadForTests?.invoke(Thread.currentThread().name)
        val renderStartNs = System.nanoTime()
        val bitmap = when (preset) {
            WidgetPresetStyle.HEX_GLASS_5X2 -> HexHudWidgetRenderer.renderBitmap(
                context = context,
                state = state,
                widthPx = widthPx,
                heightPx = heightPx,
                clockFlipProgress = clockFlipProgress
            )
            WidgetPresetStyle.CAPSULE_GLASS_5X2 -> CapsuleHudWidgetRenderer.renderBitmap(
                context = context,
                state = state,
                widthPx = widthPx,
                heightPx = heightPx,
                clockFlipProgress = clockFlipProgress
            )
            WidgetPresetStyle.SPLIT_GLASS_5X2 -> SplitHudWidgetRenderer.renderBitmap(
                context = context,
                state = state,
                widthPx = widthPx,
                heightPx = heightPx,
                clockFlipProgress = clockFlipProgress
            )
            WidgetPresetStyle.S_CURVE_GLASS_5X2 -> SCurveHudWidgetRenderer.renderBitmap(
                context = context,
                state = state,
                widthPx = widthPx,
                heightPx = heightPx,
                clockFlipProgress = clockFlipProgress
            )
            WidgetPresetStyle.RING_GRID_GLASS_5X2 -> RingGridHudWidgetRenderer.renderBitmap(
                context = context,
                state = state,
                widthPx = widthPx,
                heightPx = heightPx,
                clockFlipProgress = clockFlipProgress
            )
            WidgetPresetStyle.BEVEL_GLASS_5X2 -> BevelHudWidgetRenderer.renderBitmap(
                context = context,
                state = state,
                widthPx = widthPx,
                heightPx = heightPx,
                clockFlipProgress = clockFlipProgress
            )
            WidgetPresetStyle.CIRCUIT_ARCH_GLASS_5X2 -> CircuitArchHudWidgetRenderer.renderBitmap(
                context = context,
                state = state,
                widthPx = widthPx,
                heightPx = heightPx,
                clockFlipProgress = clockFlipProgress
            )
            WidgetPresetStyle.TRIPLE_ORB_GLASS_5X2 -> OrbGlassHudWidgetRenderer.renderBitmap(
                context = context,
                state = state,
                widthPx = widthPx,
                heightPx = heightPx,
                clockFlipProgress = clockFlipProgress
            )
            WidgetPresetStyle.BENTO_GLASS_5X2 -> BentoHudWidgetRenderer.renderBitmap(
                context = context,
                state = state,
                widthPx = widthPx,
                heightPx = heightPx,
                clockFlipProgress = clockFlipProgress
            )
            WidgetPresetStyle.PANEL_PILL_GLASS_5X2 -> if (usesNativeTelemetry) {
                PanelPillHudWidgetRenderer.renderWeatherCardContentBitmap(
                    context = context,
                    state = state,
                    widthPx = widthPx,
                    heightPx = heightPx
                )
            } else {
                PanelPillHudWidgetRenderer.renderBitmap(
                    context = context,
                    state = state,
                    widthPx = widthPx,
                    heightPx = heightPx,
                    clockFlipProgress = clockFlipProgress,
                    drawTelemetryContent = true
                )
            }
            else -> HudWidgetRenderer.renderBitmap(
                context = context,
                state = state,
                widthPx = widthPx,
                heightPx = heightPx,
                clockFlipProgress = clockFlipProgress
            )
        }
        val renderElapsedMs = ((System.nanoTime() - renderStartNs) / 1_000_000L).coerceAtLeast(0L)
        WidgetPerfLogger.init(context)
        WidgetPerfLogger.recordBitmapRender(preset.name, renderElapsedMs)
        bitmap
    }

    private fun renderHighResWidgetUri(
        appContext: Context,
        state: HudTelemetryState,
        clockFlipProgress: Float,
        targetAspect: Float
    ): Uri? {
        if (usesNativeTelemetry && !state.customization.showWeatherSection) {
            return null
        }
        return runCatching {
            val (widthPx, heightPx) = if (usesNativeTelemetry) {
                resolveNativeWeatherCardSize(state, targetAspect, highRes = true)
            } else {
                resolveHighResRenderSize(appContext, targetAspect)
            }
            val bitmap = renderBaseBitmap(
                context = appContext,
                state = state,
                widthPx = widthPx,
                heightPx = heightPx,
                clockFlipProgress = clockFlipProgress,
                suppressOuterGlass = HonorGlassMode.isActive(appContext)
            )
            val dir = File(appContext.filesDir, HUD_RENDER_DIR).apply { mkdirs() }
            val seq = renderSeq.incrementAndGet()
            val ext = com.example.graphics.PreRenderedAssetEngine.IMAGE_EXTENSION
            val outFile = File(dir, "${filePrefix}${seq}_${System.currentTimeMillis()}.$ext")
            val tmpFile = File(dir, "tmp_${filePrefix}${seq}.$ext")
            val encoded = try {
                com.example.graphics.PreRenderedAssetEngine.writeBitmapAtomically(
                    bitmap = bitmap,
                    targetFile = outFile,
                    tmpFile = tmpFile,
                    lossless = true
                )
            } finally {
                if (!bitmap.isRecycled) bitmap.recycle()
            }
            if (!encoded.success) {
                return@runCatching null
            }
            com.example.graphics.PreRenderedAssetEngine.cleanupStaleWidgetFiles(dir, filePrefix, keepCount = 3)
            val authority = "${appContext.packageName}.widgetfileprovider"
            val uri = FileProvider.getUriForFile(appContext, authority, outFile)
            WidgetUriPermissions.grantLauncherPermissions(appContext, listOf(uri))
            uri
        }.getOrNull()
    }

    private suspend fun applyWidgetRender(
        appContext: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
        state: HudTelemetryState,
        clockFlipProgress: Float,
        targetAspect: Float,
        requireFullUpdate: Boolean,
        widgetDispatcher: ((IntArray, RemoteViews) -> Unit)? = null
    ) {
        val honorActive = HonorGlassMode.isActive(appContext)
        val currentIdsKey = appWidgetIds.joinToString(",")
        val currentLayoutKey = buildLayoutKey(state, targetAspect, honorActive)
        val highResUri = if (clockFlipProgress >= 0.99f) {
            withContext(Dispatchers.Default) {
                renderHighResWidgetUri(
                    appContext = appContext,
                    state = state,
                    clockFlipProgress = clockFlipProgress,
                    targetAspect = targetAspect
                )
            }
        } else {
            null
        }
        val canPartialUpdate = !requireFullUpdate &&
            lastBoundIdsKey == currentIdsKey &&
            lastBoundLayoutKey != null &&
            lastBoundLayoutKey == currentLayoutKey

        if (canPartialUpdate) {
            val resolvedLayoutRes = HonorGlassMode.resolveLayoutRes(appContext, layoutResId, appOnly = false)
            var fallbackBitmap: Bitmap? = null
            try {
                if (usesNativeTelemetry) {
                    val needsWeatherBitmap = state.customization.showWeatherSection
                    val bitmapFallback = if (highResUri == null && needsWeatherBitmap) {
                        val (renderW, renderH) = resolveNativeWeatherCardSize(state, targetAspect, highRes = false)
                        renderBaseBitmap(
                            context = appContext,
                            state = state,
                            widthPx = renderW,
                            heightPx = renderH,
                            clockFlipProgress = clockFlipProgress,
                            suppressOuterGlass = honorActive
                        ).also { fallbackBitmap = it }
                    } else {
                        null
                    }
                    val flipClockBitmap = if (PanelPillNativeTelemetry.isFlipClockStyle(state)) {
                        PanelPillHudWidgetRenderer.renderFlipClockBitmap(
                            context = appContext,
                            state = state,
                            clockFlipProgress = clockFlipProgress
                        )
                    } else {
                        null
                    }
                    for (appWidgetId in appWidgetIds) {
                        val (wDp, hDp) = resolveWidgetSizeDp(appContext, appWidgetManager, appWidgetId, targetAspect)
                        val partialViews = RemoteViews(appContext.packageName, resolvedLayoutRes).apply {
                            if (honorActive) {
                                HonorGlassMode.applyRootCornerBackground(this, state.customization.widgetCornerRadiusDp)
                            } else {
                                PanelPillNativeTelemetry.applyShellCornerBackground(this, state.customization.widgetCornerRadiusDp)
                            }
                            if (highResUri != null && needsWeatherBitmap) {
                                setImageViewUri(R.id.hud_widget_image, highResUri)
                            } else if (bitmapFallback != null) {
                                setImageViewBitmap(R.id.hud_widget_image, bitmapFallback)
                            }
                            if (flipClockBitmap != null) {
                                setImageViewBitmap(R.id.hud_clock_flip_image, flipClockBitmap)
                            }
                            PanelPillNativeTelemetry.applyFull(
                                context = appContext,
                                views = this,
                                state = state,
                                widgetWidthDp = wDp,
                                widgetHeightDp = hDp,
                                appWidgetId = appWidgetId
                            )
                        }
                        if (widgetDispatcher != null) {
                            widgetDispatcher.invoke(intArrayOf(appWidgetId), partialViews)
                        } else {
                            appWidgetManager.partiallyUpdateAppWidget(appWidgetId, partialViews)
                        }
                    }
                    flipClockBitmap?.let { if (!it.isRecycled) it.recycle() }
                } else {
                    val partialViews = RemoteViews(appContext.packageName, resolvedLayoutRes).apply {
                        if (honorActive) {
                            HonorGlassMode.applyRootCornerBackground(this, state.customization.widgetCornerRadiusDp)
                        }
                        if (highResUri != null) {
                            setImageViewUri(R.id.hud_widget_image, highResUri)
                        } else {
                            val (renderW, renderH) = resolveRenderSize(targetAspect)
                            val bitmap = renderBaseBitmap(
                                context = appContext,
                                state = state,
                                widthPx = renderW,
                                heightPx = renderH,
                                clockFlipProgress = clockFlipProgress,
                                suppressOuterGlass = honorActive
                            )
                            fallbackBitmap = bitmap
                            setImageViewBitmap(R.id.hud_widget_image, bitmap)
                        }
                    }
                    if (widgetDispatcher != null) {
                        widgetDispatcher.invoke(appWidgetIds, partialViews)
                    } else {
                        for (appWidgetId in appWidgetIds) {
                            appWidgetManager.partiallyUpdateAppWidget(appWidgetId, partialViews)
                        }
                    }
                }
            } finally {
                fallbackBitmap?.let { if (!it.isRecycled) it.recycle() }
            }
        } else {
            if (usesNativeTelemetry) {
                for (appWidgetId in appWidgetIds) {
                    val (wDp, hDp) = resolveWidgetSizeDp(appContext, appWidgetManager, appWidgetId, targetAspect)
                    val views = buildRemoteViews(
                        context = appContext,
                        state = state,
                        clockFlipProgress = clockFlipProgress,
                        targetAspect = targetAspect,
                        renderedImageUri = highResUri,
                        widgetWidthDp = wDp,
                        widgetHeightDp = hDp,
                        appWidgetId = appWidgetId
                    )
                    if (widgetDispatcher != null) {
                        widgetDispatcher.invoke(intArrayOf(appWidgetId), views)
                    } else {
                        appWidgetManager.updateAppWidget(appWidgetId, views)
                    }
                }
            } else {
                val views = buildRemoteViews(
                    context = appContext,
                    state = state,
                    clockFlipProgress = clockFlipProgress,
                    targetAspect = targetAspect,
                    renderedImageUri = highResUri
                )
                if (widgetDispatcher != null) {
                    widgetDispatcher.invoke(appWidgetIds, views)
                } else {
                    for (appWidgetId in appWidgetIds) {
                        appWidgetManager.updateAppWidget(appWidgetId, views)
                    }
                }
            }
            lastBoundLayoutKey = currentLayoutKey
            lastBoundIdsKey = currentIdsKey
        }
    }

    private suspend fun performUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
        forceWeatherRefresh: Boolean,
        forceRender: Boolean = false,
        allowNetworkWeatherFetch: Boolean = true,
        requireFullUpdate: Boolean = false,
        showLoadingStateFirst: Boolean = false,
        preloadedState: HudTelemetryState? = null,
        isClockOnly: Boolean = false,
        widgetDispatcher: ((IntArray, RemoteViews) -> Unit)? = null
    ) {
        val checkNowMillis = System.currentTimeMillis()
        if (isClockOnly && ClockRedrawGuard.shouldSkipClockTick(
                lastRenderedEpochMinute = lastRenderedEpochMinute,
                nowMillis = checkNowMillis,
                hasRenderedOnce = lastRenderedSignature != null,
                forceRender = forceRender || requireFullUpdate || forceWeatherRefresh
            )
        ) {
            return
        }

        val appContext = context.applicationContext
        val targetAspect = resolveTargetAspect(appContext, appWidgetManager, appWidgetIds)
        val repo = HudPreferencesRepository(appContext)
        val activeDispatcher = widgetDispatcher ?: widgetDispatcherForTests

        if (showLoadingStateFirst && !isClockOnly) {
            runCatching {
                val loadingState = repo.buildCurrentHudState(
                    forceWeatherRefresh = false,
                    allowNetworkWeatherFetch = false
                ).let { local ->
                    local.copy(
                        prevHourText = local.hourText,
                        prevMinuteText = local.minuteText,
                        isWeatherLoading = true
                    )
                }
                updateMutex.withLock {
                    applyWidgetRender(
                        appContext = appContext,
                        appWidgetManager = appWidgetManager,
                        appWidgetIds = appWidgetIds,
                        state = loadingState,
                        clockFlipProgress = 1f,
                        targetAspect = targetAspect,
                        requireFullUpdate = requireFullUpdate,
                        widgetDispatcher = activeDispatcher
                    )
                }
            }
        }

        // R2: Fetch state (including any network weather fetch) OUTSIDE updateMutex
        // so slow network I/O never blocks or delays minute clock tick renders.
        val loader = stateLoaderForTests
        val state = when {
            preloadedState != null -> preloadedState
            loader != null -> loader(appContext, forceWeatherRefresh, allowNetworkWeatherFetch)
            isClockOnly -> {
                WidgetCoordinator.refreshTelemetrySnapshotForClockTick(appContext)
                repo.buildClockOnlyState(System.currentTimeMillis())
            }
            allowNetworkWeatherFetch || forceWeatherRefresh -> {
                withTimeoutOrNull(12_000L) {
                    repo.buildCurrentHudState(
                        forceWeatherRefresh = forceWeatherRefresh,
                        allowNetworkWeatherFetch = allowNetworkWeatherFetch
                    )
                } ?: WidgetCoordinator.buildLocalStateFallback(appContext)
            }
            else -> {
                // R3: If cold-start sticky battery arrived before async RAM/storage init finished,
                // await/complete the initial read once before building the first widget state.
                if (lastRenderedSignature == null) {
                    WidgetCoordinator.ensureInitialTelemetryIfRamMissing(appContext)
                }
                repo.buildCurrentHudState(
                    forceWeatherRefresh = false,
                    allowNetworkWeatherFetch = false
                )
            }
        }

        updateMutex.withLock {
            val nowMillis = System.currentTimeMillis()
            if (isClockOnly && ClockRedrawGuard.shouldSkipClockTick(
                    lastRenderedEpochMinute = lastRenderedEpochMinute,
                    nowMillis = nowMillis,
                    hasRenderedOnce = lastRenderedSignature != null,
                    forceRender = forceRender || requireFullUpdate || forceWeatherRefresh
                )
            ) {
                return@withLock
            }

            val honorActive = HonorGlassMode.isActive(appContext)
            val epochMinute = ClockRedrawGuard.epochMinute(nowMillis)
            val currentIdsKey = appWidgetIds.joinToString(",")
            val idsChanged = lastBoundIdsKey != currentIdsKey
            val surfaceId = "widget_${preset.name}"
            val snapshot = com.example.graphics.ConditionalRenderingEngine.WidgetStateSnapshot.from(
                state = state,
                aspectRatio = targetAspect,
                honorGlassActive = honorActive
            )
            val sig = snapshot.toSignatureString(preset.name)
            val updateDecision = com.example.graphics.ConditionalRenderingEngine.evaluateSnapshotUpdate(
                surfaceId = surfaceId,
                snapshot = snapshot,
                force = forceRender || requireFullUpdate || idsChanged
            )
            if (!updateDecision.shouldRender) {
                lastRenderedEpochMinute = epochMinute
                return@withLock
            }

            val settledState = state.copy(
                prevHourText = state.hourText,
                prevMinuteText = state.minuteText,
                clockFlipStartNs = 0L
            )

            // Native fast path (PANEL_PILL_GLASS_5X2 only):
            // - For non-flip TextClock mode, skip weather bitmap rendering/encoding/file writes/URI
            //   updates whenever the weather image inputs are unchanged (clock ticks, date/lunar
            //   changes, refresh status updates, 12h/24h toggles, and telemetry changes).
            // - For flip clock mode, keep rendering flip digits on clock ticks and use partial
            //   updates only for telemetry-only changes.
            // - Zero changed native fields emits zero IPC.
            val currentWeatherImageKey = if (usesNativeTelemetry) {
                PanelPillNativeTelemetry.buildWeatherImageKey(
                    state = settledState,
                    targetAspect = targetAspect,
                    honorGlassActive = honorActive
                )
            } else {
                null
            }
            val isFlipClock = usesNativeTelemetry && PanelPillNativeTelemetry.isFlipClockStyle(settledState)
            val isTelemetryOnly = usesNativeTelemetry &&
                PanelPillNativeTelemetry.isTelemetryOnlyChange(updateDecision.changedFields)
            val weatherImageUnchanged = usesNativeTelemetry &&
                !isFlipClock &&
                lastWeatherImageKey != null &&
                lastWeatherImageKey == currentWeatherImageKey
            val canNativeOnlyPartial = usesNativeTelemetry &&
                !forceRender &&
                !requireFullUpdate &&
                !idsChanged &&
                lastRenderedSignature != null &&
                PanelPillNativeTelemetry.hasCommittedStateForAll(appWidgetIds) &&
                (isTelemetryOnly || weatherImageUnchanged)

            if (canNativeOnlyPartial) {
                val resolvedLayoutRes = HonorGlassMode.resolveLayoutRes(appContext, layoutResId, appOnly = false)
                val partialDispatcher = partialWidgetDispatcherForTests
                WidgetPerfLogger.init(appContext)
                for (appWidgetId in appWidgetIds) {
                    val diff = if (isFlipClock) {
                        PanelPillNativeTelemetry.buildPartialDiff(
                            packageName = appContext.packageName,
                            layoutResId = resolvedLayoutRes,
                            appWidgetId = appWidgetId,
                            state = settledState
                        )
                    } else {
                        PanelPillNativeTelemetry.buildNativePartialDiff(
                            packageName = appContext.packageName,
                            layoutResId = resolvedLayoutRes,
                            appWidgetId = appWidgetId,
                            state = settledState,
                            context = appContext
                        )
                    }
                    if (diff.views != null) {
                        if (partialDispatcher != null) {
                            partialDispatcher.invoke(appWidgetId, diff.views)
                        } else if (activeDispatcher != null) {
                            activeDispatcher.invoke(intArrayOf(appWidgetId), diff.views)
                        } else {
                            appWidgetManager.partiallyUpdateAppWidget(appWidgetId, diff.views)
                        }
                        WidgetPerfLogger.recordPartialUpdate(preset.name, diff.changedFieldCount)
                    } else {
                        // Zero fields changed visually -> zero IPC
                        WidgetPerfLogger.recordPartialSkipped(preset.name)
                    }
                }
                com.example.graphics.ConditionalRenderingEngine.commitSnapshot(
                    surfaceId = surfaceId,
                    snapshot = snapshot,
                    signature = "$currentIdsKey|$sig"
                )
                lastRenderedSnapshotForTests = snapshot
                lastRenderedSignature = sig
                lastRenderedEpochMinute = epochMinute
                return@withLock
            }

            applyWidgetRender(
                appContext = appContext,
                appWidgetManager = appWidgetManager,
                appWidgetIds = appWidgetIds,
                state = settledState,
                clockFlipProgress = 1f,
                targetAspect = targetAspect,
                requireFullUpdate = requireFullUpdate,
                widgetDispatcher = activeDispatcher
            )
            com.example.graphics.ConditionalRenderingEngine.commitSnapshot(
                surfaceId = surfaceId,
                snapshot = snapshot,
                signature = "$currentIdsKey|$sig"
            )
            lastRenderedSnapshotForTests = snapshot
            lastRenderedSignature = sig
            if (usesNativeTelemetry) {
                lastWeatherImageKey = currentWeatherImageKey
            }
            lastRenderedEpochMinute = epochMinute
        }
    }

    private fun buildLayoutKey(
        state: HudTelemetryState,
        targetAspect: Float,
        honorGlassActive: Boolean
    ): String {
        val cfg = state.customization
        val crDp = com.example.model.WidgetCornerRadius.clampDp(cfg.widgetCornerRadiusDp)
        val wxIconNum = WeatherIcons.iconNumber(state.weatherCode, state.isDay)
        val base = "${preset.name}|${state.weatherEffect.name}|wx=$wxIconNum|${state.isDay}|ws=${cfg.showWeatherSection}|${(targetAspect * 100f).roundToInt()}|hg=$honorGlassActive|cr=$crDp"
        if (!usesNativeTelemetry) return base
        return "$base|h24=${state.use24Hour}|cs=${cfg.clockStyle.name}|sec=${cfg.showSeconds}|tabs=${cfg.showBatteryTab},${cfg.showTempTab},${cfg.showRamTab},${cfg.showStorageTab}|fs=${(cfg.fontScale * 100).roundToInt()}|sp=${(cfg.spacingScale * 100).roundToInt()}"
    }

    private fun resolveNativeWeatherCardSize(
        state: HudTelemetryState,
        targetAspect: Float,
        highRes: Boolean
    ): Pair<Int, Int> {
        val cfg = state.customization
        val hasRightGrid = cfg.showBatteryTab || cfg.showTempTab || cfg.showRamTab || cfg.showStorageTab
        val safeWidgetAspect = targetAspect.coerceIn(1.55f, 2.95f)
        val cardAspect = if (hasRightGrid) {
            (safeWidgetAspect * (0.565f / 0.435f)).coerceIn(1.65f, 3.2f)
        } else {
            (safeWidgetAspect * 0.565f).coerceIn(0.95f, 2.1f)
        }
        return if (highRes) {
            val widthPx = (if (hasRightGrid) 860 else 720).coerceIn(520, 1080)
            val heightPx = (widthPx / cardAspect).roundToInt().coerceIn(240, 680)
            widthPx to heightPx
        } else {
            val widthPx = 560
            val heightPx = (widthPx / cardAspect).roundToInt().coerceIn(180, 520)
            widthPx to heightPx
        }
    }

    private fun resolveTargetAspect(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ): Float {
        val isLandscape = context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        for (id in appWidgetIds) {
            val options = runCatching { appWidgetManager.getAppWidgetOptions(id) }.getOrNull() ?: continue
            val sizes = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val raw = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    options.getParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES, SizeF::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    options.getParcelableArrayList<SizeF>(AppWidgetManager.OPTION_APPWIDGET_SIZES)
                }
                raw?.map { it.width to it.height }.orEmpty()
            } else {
                emptyList()
            }
            val minW = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0)
            val maxH = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0)
            val maxW = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, 0)
            val minH = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0)
            if (sizes.isNotEmpty() || (minW > 0 && maxH > 0)) {
                return SystemHudWidgetProvider.resolveWidgetAspectRatio(
                    sizesDp = sizes,
                    minWidthDp = minW,
                    maxHeightDp = maxH,
                    maxWidthDp = maxW,
                    minHeightDp = minH,
                    isLandscape = isLandscape
                )
            }
        }
        return 2.45f
    }

    private fun resolveWidgetSizeDp(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        fallbackAspect: Float
    ): Pair<Float, Float> {
        val safeAspect = fallbackAspect.coerceIn(1.55f, 2.95f)
        val isLandscape = context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val options = runCatching { appWidgetManager.getAppWidgetOptions(appWidgetId) }.getOrNull()
        if (options != null) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val raw = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    options.getParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES, SizeF::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    options.getParcelableArrayList<SizeF>(AppWidgetManager.OPTION_APPWIDGET_SIZES)
                }
                val valid = raw?.filter { it.width > 10f && it.height > 10f }.orEmpty()
                if (valid.isNotEmpty()) {
                    val chosen = if (isLandscape) {
                        valid.maxByOrNull { it.width / it.height }
                    } else {
                        valid.minByOrNull { it.width / it.height }
                    }
                    if (chosen != null) return chosen.width to chosen.height
                }
            }
            val minW = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0)
            val maxH = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0)
            val maxW = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, 0)
            val minH = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0)
            val w = (if (isLandscape && maxW > 0) maxW else minW).toFloat()
            val h = (if (isLandscape && minH > 0) minH else maxH).toFloat()
            if (w > 10f && h > 10f) return w to h
        }
        return 360f to (360f / safeAspect).coerceAtLeast(100f)
    }

    private fun resolveRenderSize(targetAspect: Float): Pair<Int, Int> {
        val safeAspect = targetAspect.coerceIn(1.55f, 2.95f)
        val maxPixels = 208_500f
        val heightPx = kotlin.math.sqrt(maxPixels / safeAspect).toInt().coerceIn(240, 355)
        val widthPx = (heightPx * safeAspect).roundToInt().coerceIn(460, 756)
        return widthPx to heightPx
    }

    private fun resolveHighResRenderSize(context: Context, targetAspect: Float): Pair<Int, Int> {
        val safeAspect = targetAspect.coerceIn(1.55f, 2.95f)
        val dm = context.resources.displayMetrics
        val shortEdge = minOf(dm.widthPixels, dm.heightPixels).coerceAtLeast(720)
        val desiredW = (shortEdge * 1.15f).roundToInt().coerceIn(1080, 1440)
        val heightPx = (desiredW / safeAspect).roundToInt().coerceIn(420, 720)
        val widthPx = (heightPx * safeAspect).roundToInt().coerceIn(960, 1440)
        return widthPx to heightPx
    }

    private fun isScreenInteractive(context: Context): Boolean {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return true
        return pm.isInteractive
    }

    companion object {
        private const val HUD_RENDER_DIR = "hud_widget_render"
    }
}
