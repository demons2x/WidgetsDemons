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
import android.util.SizeF
import android.widget.RemoteViews
import androidx.core.content.FileProvider
import com.example.MainActivity
import com.example.R
import com.example.data.HudPreferencesRepository
import com.example.graphics.ConditionalRenderingEngine
import com.example.model.HudTelemetryState
import com.example.model.WidgetPresetStyle
import com.example.weather.WeatherFxActivity
import com.example.weather.WeatherIcons
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.roundToInt

/**
 * Coordinates rendering, FileProvider URI sharing, pinning, and multi-provider updates
 * across all widget styles (Combo 5x2, HTC Flip, Hex Glass 5x2, and Capsule Glass 5x2).
 */
object WidgetCoordinator {

    private const val HUD_RENDER_DIR = "hud_widget_render"
    private val seqCounter = AtomicLong(0L)
    private val coordinatorMutex = Mutex()
    private val lastPresetSignatures = ConcurrentHashMap<WidgetPresetStyle, String>()
    private val lastPresetClockEpochMinutes = ConcurrentHashMap<WidgetPresetStyle, Long>()
    private val lastPresetIdsKeys = ConcurrentHashMap<WidgetPresetStyle, String>()

    private fun comboHosts(): List<ComboHudWidgetHost> = listOf(
        SystemHudWidgetProvider.host,
        HexHudWidgetProvider.host,
        CapsuleHudWidgetProvider.host,
        SplitHudWidgetProvider.host,
        SCurveHudWidgetProvider.host,
        RingGridHudWidgetProvider.host,
        BevelHudWidgetProvider.host,
        CircuitArchHudWidgetProvider.host,
        OrbGlassHudWidgetProvider.host,
        BentoHudWidgetProvider.host,
        PanelPillHudWidgetProvider.host
    )

    fun providerClassFor(preset: WidgetPresetStyle): Class<*> = when (preset) {
        WidgetPresetStyle.COMBO_5X2 -> SystemHudWidgetProvider::class.java
        WidgetPresetStyle.HTC_FLIP -> HtcFlipWidgetProvider::class.java
        WidgetPresetStyle.HEX_GLASS_5X2 -> HexHudWidgetProvider::class.java
        WidgetPresetStyle.CAPSULE_GLASS_5X2 -> CapsuleHudWidgetProvider::class.java
        WidgetPresetStyle.SPLIT_GLASS_5X2 -> SplitHudWidgetProvider::class.java
        WidgetPresetStyle.S_CURVE_GLASS_5X2 -> SCurveHudWidgetProvider::class.java
        WidgetPresetStyle.RING_GRID_GLASS_5X2 -> RingGridHudWidgetProvider::class.java
        WidgetPresetStyle.BEVEL_GLASS_5X2 -> BevelHudWidgetProvider::class.java
        WidgetPresetStyle.CIRCUIT_ARCH_GLASS_5X2 -> CircuitArchHudWidgetProvider::class.java
        WidgetPresetStyle.TRIPLE_ORB_GLASS_5X2 -> OrbGlassHudWidgetProvider::class.java
        WidgetPresetStyle.BENTO_GLASS_5X2 -> BentoHudWidgetProvider::class.java
        WidgetPresetStyle.PANEL_PILL_GLASS_5X2 -> PanelPillHudWidgetProvider::class.java
    }

    suspend fun updateAllWidgetProviders(
        context: Context,
        forceWeatherRefresh: Boolean = false,
        allowNetworkWeatherFetch: Boolean = forceWeatherRefresh,
        preloadedState: HudTelemetryState? = null
    ): Unit = coordinatorMutex.withLock {
        val appCtx = context.applicationContext
        val manager = AppWidgetManager.getInstance(appCtx)
        val activeComboHosts = comboHosts().filter { host ->
            manager.getAppWidgetIds(ComponentName(appCtx, host.providerClass)).isNotEmpty()
        }
        val hasHtc = manager.getAppWidgetIds(ComponentName(appCtx, HtcFlipWidgetProvider::class.java)).isNotEmpty()
        if (activeComboHosts.isEmpty() && !hasHtc) {
            WidgetScheduleManager.cancelAllWhenNoWidgets(appCtx)
            return
        }

        val sharedState = preloadedState ?: runCatching {
            HudPreferencesRepository(appCtx).buildCurrentHudState(
                forceWeatherRefresh = forceWeatherRefresh,
                allowNetworkWeatherFetch = allowNetworkWeatherFetch
            )
        }.getOrElse { HudPreferencesRepository(appCtx).buildInstantLocalState() }

        for (host in activeComboHosts) {
            host.updateAllWidgets(
                context = appCtx,
                forceWeatherRefresh = forceWeatherRefresh,
                allowNetworkWeatherFetch = false,
                preloadedState = sharedState
            )
        }
        if (hasHtc) {
            updatePresetProvider(
                context = appCtx,
                providerClass = HtcFlipWidgetProvider::class.java,
                preset = WidgetPresetStyle.HTC_FLIP,
                preloadedState = sharedState,
                forceRender = forceWeatherRefresh
            )
        }
    }

    suspend fun syncAllClocks(context: Context): Unit = coordinatorMutex.withLock {
        val appCtx = context.applicationContext
        val manager = AppWidgetManager.getInstance(appCtx)
        val activeComboHosts = comboHosts().filter { host ->
            manager.getAppWidgetIds(ComponentName(appCtx, host.providerClass)).isNotEmpty()
        }
        val hasHtc = manager.getAppWidgetIds(ComponentName(appCtx, HtcFlipWidgetProvider::class.java)).isNotEmpty()
        if (activeComboHosts.isEmpty() && !hasHtc) {
            WidgetScheduleManager.cancelAllWhenNoWidgets(appCtx)
            return
        }

        val clockState = HudPreferencesRepository(appCtx).buildClockOnlyState()
        for (host in activeComboHosts) {
            host.syncClockOnly(appCtx, preloadedState = clockState)
        }
        if (hasHtc) {
            updatePresetProvider(
                context = appCtx,
                providerClass = HtcFlipWidgetProvider::class.java,
                preset = WidgetPresetStyle.HTC_FLIP,
                preloadedState = clockState,
                forceRender = false,
                isClockTick = true
            )
        }
    }

    suspend fun syncPresetClocksOnly(context: Context) {
        val appCtx = context.applicationContext
        val manager = AppWidgetManager.getInstance(appCtx)
        val hasHtc = manager.getAppWidgetIds(ComponentName(appCtx, HtcFlipWidgetProvider::class.java)).isNotEmpty()
        if (!hasHtc) return
        val clockState = HudPreferencesRepository(appCtx).buildClockOnlyState()
        updatePresetProvider(
            context = appCtx,
            providerClass = HtcFlipWidgetProvider::class.java,
            preset = WidgetPresetStyle.HTC_FLIP,
            preloadedState = clockState,
            forceRender = false,
            isClockTick = true
        )
    }

    fun clearPresetCache(context: Context, preset: WidgetPresetStyle) {
        lastPresetSignatures.remove(preset)
        lastPresetClockEpochMinutes.remove(preset)
        lastPresetIdsKeys.remove(preset)
        runCatching {
            val prefix = "preset_${preset.name.lowercase()}_"
            val dir = File(context.applicationContext.filesDir, HUD_RENDER_DIR)
            dir.listFiles { f -> f.isFile && f.name.startsWith(prefix) }?.forEach { it.delete() }
        }
    }

    suspend fun updatePresetProvider(
        context: Context,
        providerClass: Class<*>,
        preset: WidgetPresetStyle,
        preloadedState: HudTelemetryState? = null,
        forceRender: Boolean = false,
        isClockTick: Boolean = false
    ) {
        val appCtx = context.applicationContext
        val manager = AppWidgetManager.getInstance(appCtx)
        val ids = manager.getAppWidgetIds(ComponentName(appCtx, providerClass))
        if (ids.isEmpty()) return

        if (isClockTick && ClockRedrawGuard.shouldSkipClockTick(
                lastRenderedEpochMinute = lastPresetClockEpochMinutes[preset] ?: -1L,
                nowMillis = System.currentTimeMillis(),
                hasRenderedOnce = lastPresetSignatures[preset] != null,
                forceRender = forceRender
            )
        ) {
            return
        }

        val state = preloadedState ?: if (isClockTick) {
            HudPreferencesRepository(appCtx).buildClockOnlyState()
        } else {
            runCatching {
                HudPreferencesRepository(appCtx).buildCurrentHudState(
                    forceWeatherRefresh = false,
                    allowNetworkWeatherFetch = false
                )
            }.getOrElse { HudPreferencesRepository(appCtx).buildInstantLocalState() }
        }

        val honorActive = HonorGlassMode.isActive(appCtx)
        val aspect = resolveTargetAspect(appCtx, manager, ids, defaultAspect = 2.05f)
        val signature = buildPresetSignature(preset, state, aspect, honorActive)
        val idsKey = ids.joinToString(",")
        val idsChanged = lastPresetIdsKeys[preset] != idsKey
        val epochMinute = ClockRedrawGuard.epochMinute(System.currentTimeMillis())
        val surfaceId = "preset_${preset.name}"
        val snapshot = ConditionalRenderingEngine.WidgetStateSnapshot.from(
            state = state,
            aspectRatio = aspect,
            hasAnimOverlay = false,
            honorGlassActive = honorActive
        )
        val decision = ConditionalRenderingEngine.evaluateSnapshotUpdate(
            surfaceId = surfaceId,
            snapshot = snapshot,
            force = forceRender || idsChanged
        )
        if (!forceRender && !idsChanged && !decision.shouldRender && signature == lastPresetSignatures[preset]) {
            lastPresetClockEpochMinutes[preset] = epochMinute
            return
        }

        val uri = withContext(Dispatchers.Default) {
            renderPresetToFileProviderUri(appCtx, state, preset, aspect)
        }
        val views = buildPresetRemoteViews(appCtx, providerClass, preset, state, aspect, uri)
        for (id in ids) {
            manager.updateAppWidget(id, views)
        }
        if (uri != null) {
            ConditionalRenderingEngine.commitSnapshot(surfaceId, snapshot, "$idsKey|$signature")
            lastPresetSignatures[preset] = signature
            lastPresetClockEpochMinutes[preset] = epochMinute
            lastPresetIdsKeys[preset] = idsKey
        }
    }

    private fun buildPresetSignature(
        preset: WidgetPresetStyle,
        state: HudTelemetryState,
        aspect: Float,
        honorGlassActive: Boolean
    ): String {
        return buildString(120) {
            append(preset.name).append('|')
            append(state.hourText).append(':').append(state.minuteText).append('|')
            append(state.use24Hour).append('|')
            append(state.gregorianDateText).append('|')
            append(state.locationName).append('|')
            append(state.currentTempC).append('|')
            append(state.highTempC).append('|')
            append(state.lowTempC).append('|')
            append(state.humidityPercent).append('|')
            append(state.windSpeedKmh?.roundToInt()).append('|')
            append(state.uvIndex?.roundToInt()).append('|')
            append(state.weatherCode).append('|')
            append(state.isDay).append('|')
            append(state.weatherSource.name).append('|')
            append(state.weatherConditionLabel).append('|')
            append(state.isWeatherStale).append('|')
            append(state.weatherValidAtMillis / 60_000L).append('|')
            append(state.weatherUpdatedAtMillis / 60_000L).append('|')
            append(state.batteryPercent).append('|')
            append(state.batteryAvailable).append('|')
            append(state.isCharging).append('|')
            append((state.batteryTempC * 10f).roundToInt()).append('|')
            append(state.batteryTempAvailable).append('|')
            append(state.ramUsedPercent).append('|')
            append(state.ramAvailable).append('|')
            append((state.ramUsedGb * 10f).roundToInt()).append('|')
            append(state.storageUsedPercent).append('|')
            append(state.storageAvailable).append('|')
            append((state.storageUsedGb * 10f).roundToInt()).append('|')
            append(state.useFahrenheit).append('|')
            append(state.windSpeedUnit.name).append('|')
            append(state.themeMode.name).append('|')
            append((state.panelOpacity * 100f).toInt()).append('|')
            append(state.customization.clockStyle.name).append('|')
            append(state.customization.accentColorArgb).append('|')
            append(state.customization.backgroundTintArgb).append('|')
            append((state.customization.fontScale * 100f).roundToInt()).append('|')
            append((state.customization.spacingScale * 100f).roundToInt()).append('|')
            append("cr=").append(com.example.model.WidgetCornerRadius.clampDp(state.customization.widgetCornerRadiusDp)).append('|')
            append(state.customization.showLunarDate).append('|')
            append(state.customization.showWeatherSection).append('|')
            append(state.customization.showBatteryTab).append('|')
            append(state.customization.showTempTab).append('|')
            append(state.customization.showRamTab).append('|')
            append(state.customization.showStorageTab).append('|')
            append((aspect * 100f).roundToInt()).append('|')
            append("hg=").append(honorGlassActive)
        }
    }

    fun requestPinPresetWidget(
        context: Context,
        preset: WidgetPresetStyle,
        state: HudTelemetryState
    ): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false
        val appCtx = context.applicationContext
        val manager = AppWidgetManager.getInstance(appCtx)
        if (!manager.isRequestPinAppWidgetSupported) return false

        val providerClass = providerClassFor(preset)
        val layoutRes = R.layout.widget_style_simple
        val previewViews = when (preset) {
            WidgetPresetStyle.COMBO_5X2 -> SystemHudWidgetProvider.buildPinPreviewRemoteViews(appCtx, state)
            WidgetPresetStyle.HEX_GLASS_5X2 -> HexHudWidgetProvider.buildPinPreviewRemoteViews(appCtx, state)
            WidgetPresetStyle.CAPSULE_GLASS_5X2 -> CapsuleHudWidgetProvider.buildPinPreviewRemoteViews(appCtx, state)
            WidgetPresetStyle.SPLIT_GLASS_5X2 -> SplitHudWidgetProvider.buildPinPreviewRemoteViews(appCtx, state)
            WidgetPresetStyle.S_CURVE_GLASS_5X2 -> SCurveHudWidgetProvider.buildPinPreviewRemoteViews(appCtx, state)
            WidgetPresetStyle.RING_GRID_GLASS_5X2 -> RingGridHudWidgetProvider.buildPinPreviewRemoteViews(appCtx, state)
            WidgetPresetStyle.BEVEL_GLASS_5X2 -> BevelHudWidgetProvider.buildPinPreviewRemoteViews(appCtx, state)
            WidgetPresetStyle.CIRCUIT_ARCH_GLASS_5X2 -> CircuitArchHudWidgetProvider.buildPinPreviewRemoteViews(appCtx, state)
            WidgetPresetStyle.TRIPLE_ORB_GLASS_5X2 -> OrbGlassHudWidgetProvider.buildPinPreviewRemoteViews(appCtx, state)
            WidgetPresetStyle.BENTO_GLASS_5X2 -> BentoHudWidgetProvider.buildPinPreviewRemoteViews(appCtx, state)
            WidgetPresetStyle.PANEL_PILL_GLASS_5X2 -> PanelPillHudWidgetProvider.buildPinPreviewRemoteViews(appCtx, state)
            else -> {
                val bmp = PresetWidgetRenderer.renderPresetBitmap(
                    context = appCtx,
                    state = state,
                    preset = preset,
                    widthPx = 640,
                    heightPx = 312
                )
                RemoteViews(appCtx.packageName, layoutRes).apply {
                    setImageViewBitmap(R.id.style_widget_image, bmp)
                }
            }
        }
        val extras = Bundle().apply {
            putParcelable(AppWidgetManager.EXTRA_APPWIDGET_PREVIEW, previewViews)
        }
        return runCatching {
            manager.requestPinAppWidget(ComponentName(appCtx, providerClass), extras, null)
        }.getOrDefault(false)
    }

    internal fun buildPresetRemoteViews(
        appContext: Context,
        providerClass: Class<*>,
        preset: WidgetPresetStyle,
        state: HudTelemetryState,
        targetAspect: Float,
        renderedUri: Uri?
    ): RemoteViews {
        val openAppIntent = Intent(appContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(
            appContext,
            8100 + preset.ordinal,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val refreshIntent = Intent(appContext, providerClass).apply {
            action = SystemHudWidgetProvider.ACTION_REFRESH
        }
        val refreshPending = PendingIntent.getBroadcast(
            appContext,
            8200 + preset.ordinal,
            refreshIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val clockIntent = Intent(appContext, com.example.WidgetShortcutActivity::class.java).apply {
            action = "com.example.ACTION_WIDGET_SHORTCUT_CLOCK_${preset.name}"
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(SystemHudWidgetProvider.EXTRA_WIDGET_SHORTCUT, SystemHudWidgetProvider.SHORTCUT_CLOCK)
        }
        val clockPending = PendingIntent.getActivity(
            appContext,
            8300 + preset.ordinal,
            clockIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val weatherIntent = WeatherFxActivity.intent(
            appContext,
            WeatherIcons.iconNumber(state.weatherCode, state.isDay)
        )
        val weatherPending = PendingIntent.getActivity(
            appContext,
            8400 + preset.ordinal,
            weatherIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val honorActive = HonorGlassMode.isActive(appContext)
        val layoutRes = HonorGlassMode.resolveLayoutRes(appContext, R.layout.widget_style_simple, appOnly = false)
        val weatherActive = state.customization.showWeatherSection

        return RemoteViews(appContext.packageName, layoutRes).apply {
            if (honorActive) {
                HonorGlassMode.applyRootCornerBackground(this, state.customization.widgetCornerRadiusDp)
            }
            if (renderedUri != null) {
                setImageViewUri(R.id.style_widget_image, renderedUri)
            } else {
                val safeW = 640
                val safeH = (safeW / targetAspect.coerceIn(1.35f, 2.95f)).roundToInt().coerceIn(220, 420)
                val bmp = HonorGlassMode.withOuterGlassSuppressed(honorActive) {
                    PresetWidgetRenderer.renderPresetBitmap(
                        context = appContext,
                        state = state,
                        preset = preset,
                        widthPx = safeW,
                        heightPx = safeH
                    )
                }
                setImageViewBitmap(R.id.style_widget_image, bmp)
            }
            setOnClickPendingIntent(R.id.style_widget_root, openPending)
            setOnClickPendingIntent(R.id.style_widget_open_app_hotspot, openPending)
            setOnClickPendingIntent(R.id.style_widget_clock_hotspot, clockPending)
            setOnClickPendingIntent(
                R.id.style_widget_weather_hotspot,
                if (weatherActive) weatherPending else openPending
            )
            setOnClickPendingIntent(R.id.style_widget_refresh_hotspot, refreshPending)
        }
    }

    private fun renderPresetToFileProviderUri(
        appContext: Context,
        state: HudTelemetryState,
        preset: WidgetPresetStyle,
        targetAspect: Float
    ): Uri? {
        return runCatching {
            val dm = appContext.resources.displayMetrics
            val shortEdge = minOf(dm.widthPixels, dm.heightPixels).coerceAtLeast(720)
            val safeAspect = targetAspect.coerceIn(1.35f, 2.95f)
            val widthPx = (shortEdge * 1.40f).roundToInt().coerceIn(1240, 2048)
            val heightPx = (widthPx / safeAspect).roundToInt().coerceIn(540, 1020)

            val renderStartNs = System.nanoTime()
            val bitmap = HonorGlassMode.withOuterGlassSuppressed(HonorGlassMode.isActive(appContext)) {
                PresetWidgetRenderer.renderPresetBitmap(
                    context = appContext,
                    state = state,
                    preset = preset,
                    widthPx = widthPx,
                    heightPx = heightPx
                )
            }
            val renderElapsedMs = ((System.nanoTime() - renderStartNs) / 1_000_000L).coerceAtLeast(0L)
            WidgetPerfLogger.init(appContext)
            WidgetPerfLogger.recordBitmapRender(preset.name, renderElapsedMs)
            val dir = File(appContext.filesDir, HUD_RENDER_DIR).apply { mkdirs() }
            val prefix = "preset_${preset.name.lowercase()}_"
            val seq = seqCounter.incrementAndGet()
            val ext = com.example.graphics.PreRenderedAssetEngine.IMAGE_EXTENSION
            val outFile = File(dir, "${prefix}${seq}_${System.currentTimeMillis()}.$ext")
            val tmpFile = File(dir, "tmp_${prefix}${seq}.$ext")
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

            com.example.graphics.PreRenderedAssetEngine.cleanupStaleWidgetFiles(dir, prefix, keepCount = 3)
            val authority = "${appContext.packageName}.widgetfileprovider"
            val uri = FileProvider.getUriForFile(appContext, authority, outFile)
            WidgetWeatherAnimator.grantLauncherPermissions(appContext, listOf(uri))
            uri
        }.getOrNull()
    }

    private fun resolveTargetAspect(
        context: Context,
        manager: AppWidgetManager,
        ids: IntArray,
        defaultAspect: Float
    ): Float {
        val isLandscape = context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        for (id in ids) {
            val options = runCatching { manager.getAppWidgetOptions(id) }.getOrNull() ?: continue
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
        return defaultAspect
    }
}
