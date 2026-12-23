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
 * Shared 5x2 Liquid Glass widget engine powering all 11 animated HUD widget providers
 * with supersampled FileProvider PNG rendering, 24-frame ViewFlipper weather animation,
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
    private val filePrefix: String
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
    private var lastBoundFlipperKey: String? = null

    @Volatile
    private var lastBoundIdsKey: String? = null

    private val requestCodeTick get() = requestCodeBase + 1
    private val requestCodeOpenApp get() = requestCodeBase + 2
    private val requestCodeRefresh get() = requestCodeBase + 3
    private val requestCodeClock get() = requestCodeBase + 4
    private val requestCodeWeather get() = requestCodeBase + 5

    fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        if (appWidgetIds.isEmpty()) return
        ClockSyncManager.ensureRegistered(context.applicationContext)

        if (lastRenderedSignature == null) {
            runCatching {
                val quickState = HudPreferencesRepository(context.applicationContext).buildInstantLocalState()
                val targetAspect = resolveTargetAspect(context, appWidgetManager, appWidgetIds)
                val views = buildRemoteViews(context, quickState, targetAspect = targetAspect)
                appWidgetManager.updateAppWidget(appWidgetIds, views)
            }
        }

        WidgetScheduleManager.syncScheduleState(context.applicationContext)

        scope.launch {
            runCatching {
                val currentIdsKey = appWidgetIds.joinToString(",")
                val needsFull = lastRenderedSignature == null || lastBoundIdsKey != currentIdsKey
                performUpdate(
                    context = context,
                    appWidgetManager = appWidgetManager,
                    appWidgetIds = appWidgetIds,
                    forceWeatherRefresh = false,
                    allowNetworkWeatherFetch = false,
                    requireFullUpdate = needsFull
                )
            }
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
        ClockSyncManager.ensureRegistered(context.applicationContext)

        if (lastRenderedSignature == null) {
            runCatching {
                val quickState = HudPreferencesRepository(context.applicationContext).buildInstantLocalState()
                val targetAspect = resolveTargetAspect(context, appWidgetManager, appWidgetIds)
                val views = buildRemoteViews(context, quickState, targetAspect = targetAspect)
                appWidgetManager.updateAppWidget(appWidgetIds, views)
            }
        }

        WidgetScheduleManager.syncScheduleState(context.applicationContext)

        scope.launch {
            try {
                val currentIdsKey = appWidgetIds.joinToString(",")
                val needsFull = lastRenderedSignature == null || lastBoundIdsKey != currentIdsKey
                performUpdate(
                    context = context,
                    appWidgetManager = appWidgetManager,
                    appWidgetIds = appWidgetIds,
                    forceWeatherRefresh = false,
                    allowNetworkWeatherFetch = false,
                    requireFullUpdate = needsFull
                )
            } catch (_: Throwable) {
            } finally {
                onFinish()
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

    fun handleReceive(
        context: Context,
        intent: Intent,
        goAsyncBlock: () -> android.content.BroadcastReceiver.PendingResult
    ) {
        ClockSyncManager.ensureRegistered(context.applicationContext)
        val action = intent.action ?: return
        val appCtx = context.applicationContext
        if (action == actionRefresh) {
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
                    pendingResult.finish()
                }
            }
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
        lastBoundFlipperKey = null
        lastBoundIdsKey = null
        WidgetScheduleManager.syncScheduleState(appCtx)
        scope.launch {
            val interval = runCatching {
                HudPreferencesRepository(appCtx).getSettings().autoRefreshIntervalMinutes
            }.getOrDefault(60)
            HudBackgroundSyncWorker.scheduleOrCancel(appCtx, interval)
        }
    }

    fun onDisabled(context: Context) {
        val appCtx = context.applicationContext
        lastRenderedSignature = null
        lastRenderedEpochMinute = -1L
        lastBoundFlipperKey = null
        lastBoundIdsKey = null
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
                forceRender = forceWeatherRefresh,
                allowNetworkWeatherFetch = allowNetworkWeatherFetch,
                preloadedState = preloadedState,
                isClockOnly = false,
                widgetDispatcher = widgetDispatcher
            )
        }
    }

    suspend fun syncClockOnly(
        context: Context,
        preloadedState: HudTelemetryState? = null,
        widgetDispatcher: ((IntArray, RemoteViews) -> Unit)? = null
    ) {
        if (ClockRedrawGuard.shouldSkipClockTick(
                lastRenderedEpochMinute = lastRenderedEpochMinute,
                nowMillis = System.currentTimeMillis(),
                hasRenderedOnce = lastRenderedSignature != null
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
                forceRender = false,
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
        val (renderW, renderH) = resolveRenderSize(targetAspect)
        val bitmap = renderBaseBitmap(
            context = appContext,
            state = state,
            widthPx = renderW,
            heightPx = renderH,
            includeWeatherInBase = true,
            clockFlipProgress = 1f
        )
        return RemoteViews(appContext.packageName, layoutResId).apply {
            setImageViewBitmap(R.id.hud_widget_image, bitmap)
            setViewVisibility(R.id.hud_weather_flipper, View.GONE)
        }
    }

    fun buildRemoteViews(
        context: Context,
        state: HudTelemetryState,
        cachedAnimUris: List<Uri>? = null,
        clockFlipProgress: Float = 1f,
        targetAspect: Float = 2.45f,
        renderedImageUri: Uri? = null
    ): RemoteViews {
        val appContext = context.applicationContext
        val animAllowed = WidgetAnimationPolicy.isDeviceAnimAllowed(appContext, state)
        val animUris = if (animAllowed) {
            cachedAnimUris ?: WidgetWeatherAnimator.getCachedFrameUrisIfReady(
                appContext,
                state,
                targetAspect,
                preset
            )
        } else {
            null
        }
        val honorActive = HonorGlassMode.isActive(appContext)
        val resolvedLayoutRes = HonorGlassMode.resolveLayoutRes(appContext, layoutResId, appOnly = false)
        val useAnimatedFlipper = animUris != null && animUris.size == ANIM_FRAME_IDS.size
        val fallbackBitmap = if (renderedImageUri == null) {
            val (renderW, renderH) = resolveRenderSize(targetAspect)
            renderBaseBitmap(
                context = appContext,
                state = state,
                widthPx = renderW,
                heightPx = renderH,
                includeWeatherInBase = !useAnimatedFlipper,
                clockFlipProgress = clockFlipProgress,
                suppressOuterGlass = honorActive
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

        val refreshIntent = Intent(appContext, providerClass).apply {
            action = actionRefresh
        }
        val refreshPending = PendingIntent.getBroadcast(
            appContext,
            requestCodeRefresh,
            refreshIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return RemoteViews(appContext.packageName, resolvedLayoutRes).apply {
            if (honorActive) {
                HonorGlassMode.applyRootCornerBackground(this, state.customization.widgetCornerRadiusDp)
            }
            if (renderedImageUri != null) {
                setImageViewUri(R.id.hud_widget_image, renderedImageUri)
            } else if (fallbackBitmap != null) {
                setImageViewBitmap(R.id.hud_widget_image, fallbackBitmap)
            }
            if (animUris != null && animUris.size == ANIM_FRAME_IDS.size) {
                setViewVisibility(R.id.hud_weather_flipper, View.VISIBLE)
                for (i in ANIM_FRAME_IDS.indices) {
                    setImageViewUri(ANIM_FRAME_IDS[i], animUris[i])
                }
            } else {
                setViewVisibility(R.id.hud_weather_flipper, View.GONE)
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
        includeWeatherInBase: Boolean,
        clockFlipProgress: Float,
        suppressOuterGlass: Boolean = false
    ): Bitmap = HonorGlassMode.withOuterGlassSuppressed(suppressOuterGlass) {
        val renderStartNs = System.nanoTime()
        val bitmap = when (preset) {
            WidgetPresetStyle.HEX_GLASS_5X2 -> HexHudWidgetRenderer.renderBitmap(
                context = context,
                state = state,
                widthPx = widthPx,
                heightPx = heightPx,
                includeWeatherInBase = includeWeatherInBase,
                clockFlipProgress = clockFlipProgress
            )
            WidgetPresetStyle.CAPSULE_GLASS_5X2 -> CapsuleHudWidgetRenderer.renderBitmap(
                context = context,
                state = state,
                widthPx = widthPx,
                heightPx = heightPx,
                includeWeatherInBase = includeWeatherInBase,
                clockFlipProgress = clockFlipProgress
            )
            WidgetPresetStyle.SPLIT_GLASS_5X2 -> SplitHudWidgetRenderer.renderBitmap(
                context = context,
                state = state,
                widthPx = widthPx,
                heightPx = heightPx,
                includeWeatherInBase = includeWeatherInBase,
                clockFlipProgress = clockFlipProgress
            )
            WidgetPresetStyle.S_CURVE_GLASS_5X2 -> SCurveHudWidgetRenderer.renderBitmap(
                context = context,
                state = state,
                widthPx = widthPx,
                heightPx = heightPx,
                includeWeatherInBase = includeWeatherInBase,
                clockFlipProgress = clockFlipProgress
            )
            WidgetPresetStyle.RING_GRID_GLASS_5X2 -> RingGridHudWidgetRenderer.renderBitmap(
                context = context,
                state = state,
                widthPx = widthPx,
                heightPx = heightPx,
                includeWeatherInBase = includeWeatherInBase,
                clockFlipProgress = clockFlipProgress
            )
            WidgetPresetStyle.BEVEL_GLASS_5X2 -> BevelHudWidgetRenderer.renderBitmap(
                context = context,
                state = state,
                widthPx = widthPx,
                heightPx = heightPx,
                includeWeatherInBase = includeWeatherInBase,
                clockFlipProgress = clockFlipProgress
            )
            WidgetPresetStyle.CIRCUIT_ARCH_GLASS_5X2 -> CircuitArchHudWidgetRenderer.renderBitmap(
                context = context,
                state = state,
                widthPx = widthPx,
                heightPx = heightPx,
                includeWeatherInBase = includeWeatherInBase,
                clockFlipProgress = clockFlipProgress
            )
            WidgetPresetStyle.TRIPLE_ORB_GLASS_5X2 -> OrbGlassHudWidgetRenderer.renderBitmap(
                context = context,
                state = state,
                widthPx = widthPx,
                heightPx = heightPx,
                includeWeatherInBase = includeWeatherInBase,
                clockFlipProgress = clockFlipProgress
            )
            WidgetPresetStyle.BENTO_GLASS_5X2 -> BentoHudWidgetRenderer.renderBitmap(
                context = context,
                state = state,
                widthPx = widthPx,
                heightPx = heightPx,
                includeWeatherInBase = includeWeatherInBase,
                clockFlipProgress = clockFlipProgress
            )
            WidgetPresetStyle.PANEL_PILL_GLASS_5X2 -> PanelPillHudWidgetRenderer.renderBitmap(
                context = context,
                state = state,
                widthPx = widthPx,
                heightPx = heightPx,
                includeWeatherInBase = includeWeatherInBase,
                clockFlipProgress = clockFlipProgress
            )
            else -> HudWidgetRenderer.renderBitmap(
                context = context,
                state = state,
                widthPx = widthPx,
                heightPx = heightPx,
                includeWeatherInBase = includeWeatherInBase,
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
        includeWeatherInBase: Boolean,
        clockFlipProgress: Float,
        targetAspect: Float
    ): Uri? {
        return runCatching {
            val (widthPx, heightPx) = resolveHighResRenderSize(appContext, targetAspect)
            val bitmap = renderBaseBitmap(
                context = appContext,
                state = state,
                widthPx = widthPx,
                heightPx = heightPx,
                includeWeatherInBase = includeWeatherInBase,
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
            if (!encoded.success) return@runCatching null
            com.example.graphics.PreRenderedAssetEngine.cleanupStaleWidgetFiles(dir, filePrefix, keepCount = 3)
            val authority = "${appContext.packageName}.widgetfileprovider"
            val uri = FileProvider.getUriForFile(appContext, authority, outFile)
            WidgetWeatherAnimator.grantLauncherPermissions(appContext, listOf(uri))
            uri
        }.getOrNull()
    }

    private suspend fun applyWidgetRender(
        appContext: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
        state: HudTelemetryState,
        animUris: List<Uri>?,
        clockFlipProgress: Float,
        targetAspect: Float,
        requireFullUpdate: Boolean,
        widgetDispatcher: ((IntArray, RemoteViews) -> Unit)? = null
    ) {
        val honorActive = HonorGlassMode.isActive(appContext)
        val currentIdsKey = appWidgetIds.joinToString(",")
        val currentFlipperKey = buildFlipperKey(state, animUris, targetAspect, honorActive)
        val useAnimatedFlipper = animUris != null && animUris.size == ANIM_FRAME_IDS.size
        val highResUri = if (clockFlipProgress >= 0.99f) {
            withContext(Dispatchers.Default) {
                renderHighResWidgetUri(
                    appContext = appContext,
                    state = state,
                    includeWeatherInBase = !useAnimatedFlipper,
                    clockFlipProgress = clockFlipProgress,
                    targetAspect = targetAspect
                )
            }
        } else {
            null
        }
        val canPartialUpdate = !requireFullUpdate &&
            lastBoundIdsKey == currentIdsKey &&
            lastBoundFlipperKey != null &&
            lastBoundFlipperKey == currentFlipperKey

        if (canPartialUpdate) {
            val resolvedLayoutRes = HonorGlassMode.resolveLayoutRes(appContext, layoutResId, appOnly = false)
            var fallbackBitmap: Bitmap? = null
            try {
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
                            includeWeatherInBase = !useAnimatedFlipper,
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
            } finally {
                fallbackBitmap?.let { if (!it.isRecycled) it.recycle() }
            }
        } else {
            val views = buildRemoteViews(
                context = appContext,
                state = state,
                cachedAnimUris = animUris,
                clockFlipProgress = clockFlipProgress,
                targetAspect = targetAspect,
                renderedImageUri = highResUri
            )
            lastBoundFlipperKey = currentFlipperKey
            lastBoundIdsKey = currentIdsKey
            if (widgetDispatcher != null) {
                widgetDispatcher.invoke(appWidgetIds, views)
            } else {
                for (appWidgetId in appWidgetIds) {
                    appWidgetManager.updateAppWidget(appWidgetId, views)
                }
            }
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
    ) = updateMutex.withLock {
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

        val appContext = context.applicationContext
        val targetAspect = resolveTargetAspect(appContext, appWidgetManager, appWidgetIds)
        val repo = HudPreferencesRepository(appContext)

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
                val cachedLoadingUris = if (WidgetAnimationPolicy.isDeviceAnimAllowed(appContext, loadingState)) {
                    WidgetWeatherAnimator.getCachedFrameUrisIfReady(
                        appContext,
                        loadingState,
                        targetAspect,
                        preset
                    )
                } else {
                    null
                }
                applyWidgetRender(
                    appContext = appContext,
                    appWidgetManager = appWidgetManager,
                    appWidgetIds = appWidgetIds,
                    state = loadingState,
                    animUris = cachedLoadingUris,
                    clockFlipProgress = 1f,
                    targetAspect = targetAspect,
                    requireFullUpdate = requireFullUpdate
                )
            }
        }

        val state = when {
            preloadedState != null -> preloadedState
            isClockOnly -> repo.buildClockOnlyState(nowMillis)
            allowNetworkWeatherFetch || forceWeatherRefresh -> {
                withTimeoutOrNull(10_500L) {
                    repo.buildCurrentHudState(
                        forceWeatherRefresh = forceWeatherRefresh,
                        allowNetworkWeatherFetch = allowNetworkWeatherFetch
                    )
                } ?: runCatching {
                    repo.buildCurrentHudState(
                        forceWeatherRefresh = false,
                        allowNetworkWeatherFetch = false
                    )
                }.getOrElse { repo.buildInstantLocalState() }
            }
            else -> repo.buildCurrentHudState(
                forceWeatherRefresh = false,
                allowNetworkWeatherFetch = false
            )
        }

        val animAllowed = WidgetAnimationPolicy.isDeviceAnimAllowed(appContext, state)
        val (animUris, newlyGenerated) = when {
            !animAllowed -> null to false
            isClockOnly -> WidgetWeatherAnimator.getCachedFrameUrisIfReady(
                appContext,
                state,
                targetAspect,
                preset
            ) to false
            else -> withContext(Dispatchers.Default) {
                WidgetWeatherAnimator.ensureFramesReady(appContext, state, targetAspect, preset)
            }
        }

        val honorActive = HonorGlassMode.isActive(appContext)
        val epochMinute = ClockRedrawGuard.epochMinute(nowMillis)
        val sig = stateSignature(state, hasAnimOverlay = animUris != null, targetAspect = targetAspect, honorGlassActive = honorActive)
        val currentIdsKey = appWidgetIds.joinToString(",")
        val idsChanged = lastBoundIdsKey != currentIdsKey
        val surfaceId = "widget_${preset.name}"
        val snapshot = com.example.graphics.ConditionalRenderingEngine.WidgetStateSnapshot.from(
            state = state,
            aspectRatio = targetAspect,
            hasAnimOverlay = animUris != null,
            honorGlassActive = honorActive
        )
        val updateDecision = com.example.graphics.ConditionalRenderingEngine.evaluateSnapshotUpdate(
            surfaceId = surfaceId,
            snapshot = snapshot,
            force = forceRender || newlyGenerated || requireFullUpdate || idsChanged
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
        applyWidgetRender(
            appContext = appContext,
            appWidgetManager = appWidgetManager,
            appWidgetIds = appWidgetIds,
            state = settledState,
            animUris = animUris,
            clockFlipProgress = 1f,
            targetAspect = targetAspect,
            requireFullUpdate = requireFullUpdate,
            widgetDispatcher = widgetDispatcher
        )
        com.example.graphics.ConditionalRenderingEngine.commitSnapshot(
            surfaceId = surfaceId,
            snapshot = snapshot,
            signature = "$currentIdsKey|$sig"
        )
        lastRenderedSignature = sig
        lastRenderedEpochMinute = epochMinute
    }

    private fun buildFlipperKey(
        state: HudTelemetryState,
        animUris: List<Uri>?,
        targetAspect: Float,
        honorGlassActive: Boolean
    ): String {
        val uriTag = if (animUris != null && animUris.size == ANIM_FRAME_IDS.size) {
            animUris.firstOrNull()?.toString().orEmpty()
        } else {
            "static"
        }
        val crDp = com.example.model.WidgetCornerRadius.clampDp(state.customization.widgetCornerRadiusDp)
        val wxIconNum = WeatherIcons.iconNumber(state.weatherCode, state.isDay)
        return "${preset.name}|${state.weatherEffect.name}|wx=$wxIconNum|${state.isDay}|ws=${state.customization.showWeatherSection}|${(targetAspect * 100f).roundToInt()}|hg=$honorGlassActive|cr=$crDp|$uriTag"
    }

    private fun stateSignature(
        state: HudTelemetryState,
        hasAnimOverlay: Boolean,
        targetAspect: Float,
        honorGlassActive: Boolean
    ): String {
        return buildString(120) {
            append(preset.name).append('|')
            append(state.hourText).append(':')
            append(state.minuteText).append('|')
            append(state.gregorianDateText).append('|')
            append(state.locationName).append('|')
            append(state.currentTempC).append('|')
            append(state.highTempC).append('|')
            append(state.lowTempC).append('|')
            append(state.humidityPercent).append('|')
            append(state.windSpeedKmh?.roundToInt()).append('|')
            append(state.uvIndex?.roundToInt()).append('|')
            append(state.windSpeedUnit.name).append('|')
            append(state.weatherCode).append('|')
            append(state.isDay).append('|')
            append(state.isWeatherLoading).append('|')
            append(state.weatherSource.name).append('|')
            append(state.weatherConditionLabel).append('|')
            append(state.isWeatherStale).append('|')
            append(state.weatherValidAtMillis / 60_000L).append('|')
            append(state.weatherUpdatedAtMillis / 60_000L).append('|')
            append(state.batteryPercent).append('|')
            append(state.batteryAvailable).append('|')
            append(state.isCharging).append('|')
            append((state.batteryTempC * 10f).toInt()).append('|')
            append(state.batteryTempAvailable).append('|')
            append(state.ramUsedPercent).append('|')
            append(state.ramAvailable).append('|')
            append((state.ramUsedGb * 10f).roundToInt()).append('|')
            append(state.storageUsedPercent).append('|')
            append(state.storageAvailable).append('|')
            append((state.storageUsedGb * 10f).roundToInt()).append('|')
            append(state.useFahrenheit).append('|')
            append((state.panelOpacity * 100f).toInt()).append('|')
            append(state.customization.clockStyle.name).append('|')
            append(state.customization.accentColorArgb).append('|')
            append(state.customization.backgroundTintArgb).append('|')
            append((state.customization.fontScale * 100f).roundToInt()).append('|')
            append((state.customization.spacingScale * 100f).roundToInt()).append('|')
            append("cr=").append(com.example.model.WidgetCornerRadius.clampDp(state.customization.widgetCornerRadiusDp)).append('|')
            append(state.customization.showSeconds).append('|')
            append(state.customization.showLunarDate).append('|')
            append(state.customization.showWeatherSection).append('|')
            append(state.customization.showBatteryTab).append('|')
            append(state.customization.showTempTab).append('|')
            append(state.customization.showRamTab).append('|')
            append(state.customization.showStorageTab).append('|')
            append(state.customization.enableWidgetWeatherAnimation).append('|')
            append((targetAspect * 100f).roundToInt()).append('|')
            append(hasAnimOverlay).append('|')
            append("hg=").append(honorGlassActive)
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

        private val ANIM_FRAME_IDS = intArrayOf(
            R.id.hud_anim_frame_0,
            R.id.hud_anim_frame_1,
            R.id.hud_anim_frame_2,
            R.id.hud_anim_frame_3,
            R.id.hud_anim_frame_4,
            R.id.hud_anim_frame_5,
            R.id.hud_anim_frame_6,
            R.id.hud_anim_frame_7,
            R.id.hud_anim_frame_8,
            R.id.hud_anim_frame_9,
            R.id.hud_anim_frame_10,
            R.id.hud_anim_frame_11
        )
    }
}
