package com.example

import android.appwidget.AppWidgetManager
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.LayoutInflater
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.RemoteViews
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.example.data.DeviceTelemetryReader
import com.example.graphics.ConditionalRenderingEngine
import com.example.model.AppThemeMode
import com.example.model.HudTelemetryState
import com.example.model.WidgetCustomizationConfig
import com.example.model.WidgetPresetStyle
import com.example.system.StorageInfo
import com.example.widget.HonorGlassMode
import com.example.widget.PanelPillHudWidgetProvider
import com.example.widget.PanelPillHudWidgetRenderer
import com.example.widget.PanelPillNativeTelemetry
import com.example.widget.WidgetPerfLogger
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PanelPillNativeTelemetryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        HonorGlassMode.resetForTests()
        HonorGlassMode.setEnabled(context, false)
        ConditionalRenderingEngine.resetForTests()
        PanelPillHudWidgetProvider.host.resetForTests()
        PanelPillNativeTelemetry.clearAll()
        WidgetPerfLogger.resetForTests()
        DeviceTelemetryReader.resetCachesForTests()
        clearFileProviderCache()
    }

    private fun clearFileProviderCache() {
        runCatching {
            val field = androidx.core.content.FileProvider::class.java.getDeclaredField("sCache")
            field.isAccessible = true
            (field.get(null) as? MutableMap<*, *>)?.clear()
        }
    }

    @After
    fun tearDown() {
        HonorGlassMode.resetForTests()
        ConditionalRenderingEngine.resetForTests()
        PanelPillHudWidgetProvider.host.resetForTests()
        PanelPillNativeTelemetry.clearAll()
        WidgetPerfLogger.resetForTests()
        DeviceTelemetryReader.resetCachesForTests()
    }

    private fun baseState(
        batteryPercent: Int = 82,
        isCharging: Boolean = false,
        batteryTempC: Float = 31.5f,
        useFahrenheit: Boolean = false,
        ramUsedPercent: Int = 54,
        ramUsedGb: Float = 6.5f,
        ramTotalGb: Float = 12.0f,
        storageUsedPercent: Int = 48,
        storageUsedGb: Float = 122.0f,
        storageTotalGb: Float = 256.0f,
        currentTempC: Int = 27,
        gregorianDateText: String = "T4, 24 THG 12",
        themeMode: AppThemeMode = AppThemeMode.DARK,
        customization: WidgetCustomizationConfig = WidgetCustomizationConfig(
            showBatteryTab = true,
            showTempTab = true,
            showRamTab = true,
            showStorageTab = true
        )
    ): HudTelemetryState = HudTelemetryState(
        hourText = "10",
        minuteText = "24",
        second = 15,
        use24Hour = true,
        gregorianDateText = gregorianDateText,
        lunarDateText = "15/11 AL",
        locationName = "TP. Hồ Chí Minh",
        currentTempC = currentTempC,
        highTempC = 32,
        lowTempC = 24,
        useFahrenheit = useFahrenheit,
        weatherCode = 2,
        weatherConditionLabel = "Có mây",
        isDay = true,
        batteryPercent = batteryPercent,
        isCharging = isCharging,
        batteryTempC = batteryTempC,
        ramUsedPercent = ramUsedPercent,
        ramUsedGb = ramUsedGb,
        ramTotalGb = ramTotalGb,
        storageUsedPercent = storageUsedPercent,
        storageUsedGb = storageUsedGb,
        storageTotalGb = storageTotalGb,
        themeMode = themeMode,
        customization = customization
    )

    private fun inflate(layoutRes: Int): View {
        return LayoutInflater.from(context).inflate(layoutRes, FrameLayout(context), false)
    }

    @Test
    fun normalAndHgLayoutsContainAllFourNativeTelemetryGaugesAndTexts() {
        val layouts = listOf(R.layout.widget_panel_pill_hud, R.layout.widget_panel_pill_hud_hg)
        for (layoutRes in layouts) {
            val root = inflate(layoutRes)
            assertNotNull(root.findViewById<View>(R.id.hud_native_telemetry_layer))
            assertTrue(root.findViewById<View>(R.id.hud_gauge_battery) is ProgressBar)
            assertTrue(root.findViewById<View>(R.id.hud_gauge_temp) is ProgressBar)
            assertTrue(root.findViewById<View>(R.id.hud_gauge_ram) is ProgressBar)
            assertTrue(root.findViewById<View>(R.id.hud_gauge_storage) is ProgressBar)
            assertTrue(root.findViewById<View>(R.id.hud_val_battery) is TextView)
            assertTrue(root.findViewById<View>(R.id.hud_val_temp) is TextView)
            assertTrue(root.findViewById<View>(R.id.hud_val_ram) is TextView)
            assertTrue(root.findViewById<View>(R.id.hud_val_storage) is TextView)
            assertTrue(root.findViewById<View>(R.id.hud_title_battery) is TextView)
            assertTrue(root.findViewById<View>(R.id.hud_title_temp) is TextView)
            assertTrue(root.findViewById<View>(R.id.hud_title_ram) is TextView)
            assertTrue(root.findViewById<View>(R.id.hud_title_storage) is TextView)
            assertTrue(root.findViewById<View>(R.id.hud_spec_battery) is TextView)
            assertTrue(root.findViewById<View>(R.id.hud_spec_temp) is TextView)
            assertTrue(root.findViewById<View>(R.id.hud_spec_ram) is TextView)
            assertTrue(root.findViewById<View>(R.id.hud_spec_storage) is TextView)
            assertTrue(root.findViewById<View>(R.id.hud_icon_battery) is ImageView)
            assertTrue(root.findViewById<View>(R.id.hud_icon_temp) is ImageView)
            assertTrue(root.findViewById<View>(R.id.hud_icon_ram) is ImageView)
            assertTrue(root.findViewById<View>(R.id.hud_icon_storage) is ImageView)
            // Keep click hotspots present
            assertNotNull(root.findViewById<View>(R.id.hud_tab_pin))
            assertNotNull(root.findViewById<View>(R.id.hud_tab_temp))
            assertNotNull(root.findViewById<View>(R.id.hud_tab_ram))
            assertNotNull(root.findViewById<View>(R.id.hud_tab_storage))
        }
    }

    @Test
    fun otherTwentyTwoLayoutsDoNotContainNativeTelemetryIds() {
        val otherLayouts = listOf(
            R.layout.widget_system_hud, R.layout.widget_system_hud_hg,
            R.layout.widget_style_simple, R.layout.widget_style_simple_hg,
            R.layout.widget_hex_hud, R.layout.widget_hex_hud_hg,
            R.layout.widget_capsule_hud, R.layout.widget_capsule_hud_hg,
            R.layout.widget_split_hud, R.layout.widget_split_hud_hg,
            R.layout.widget_s_curve_hud, R.layout.widget_s_curve_hud_hg,
            R.layout.widget_ring_grid_hud, R.layout.widget_ring_grid_hud_hg,
            R.layout.widget_bevel_hud, R.layout.widget_bevel_hud_hg,
            R.layout.widget_circuit_arch_hud, R.layout.widget_circuit_arch_hud_hg,
            R.layout.widget_orb_glass_hud, R.layout.widget_orb_glass_hud_hg,
            R.layout.widget_bento_hud, R.layout.widget_bento_hud_hg
        )
        for (layoutRes in otherLayouts) {
            val root = inflate(layoutRes)
            assertNull("Layout $layoutRes must not have hud_native_telemetry_layer", root.findViewById(R.id.hud_native_telemetry_layer))
            assertNull("Layout $layoutRes must not have hud_gauge_battery", root.findViewById(R.id.hud_gauge_battery))
            assertNull("Layout $layoutRes must not have hud_gauge_ram", root.findViewById(R.id.hud_gauge_ram))
        }
    }

    @Test
    fun buildRemoteViewsPopulatesAllGaugesAndHonorGlassRootRemainsIntact() {
        HonorGlassMode.deviceOverrideForTests = true
        HonorGlassMode.setEnabled(context, true)
        val state = baseState(
            batteryPercent = 76,
            isCharging = true,
            batteryTempC = 35.0f,
            useFahrenheit = true,
            ramUsedPercent = 63,
            storageUsedPercent = 41,
            customization = WidgetCustomizationConfig(
                widgetCornerRadiusDp = 36,
                showBatteryTab = true,
                showTempTab = true,
                showRamTab = false,
                showStorageTab = true
            )
        )
        val rv = PanelPillHudWidgetProvider.buildRemoteViews(context, state)
        val applied = rv.apply(context, FrameLayout(context))

        val rootBg = applied.background as GradientDrawable
        assertTrue(applied.clipToOutline)
        assertTrue(rootBg.cornerRadius > 0f)

        assertEquals(76, applied.findViewById<ProgressBar>(R.id.hud_gauge_battery).progress)
        assertEquals("+76%", applied.findViewById<TextView>(R.id.hud_val_battery).text.toString())
        assertEquals("Đang sạc", applied.findViewById<TextView>(R.id.hud_spec_battery).text.toString())
        assertEquals(View.VISIBLE, applied.findViewById<TextView>(R.id.hud_spec_battery).visibility)

        assertEquals("95.0°F", applied.findViewById<TextView>(R.id.hud_val_temp).text.toString())
        assertEquals(View.GONE, applied.findViewById<View>(R.id.hud_tile_ram_wrap).visibility)
        assertEquals(View.VISIBLE, applied.findViewById<View>(R.id.hud_tile_storage_wrap).visibility)
        assertEquals(41, applied.findViewById<ProgressBar>(R.id.hud_gauge_storage).progress)
        assertEquals("41%", applied.findViewById<TextView>(R.id.hud_val_storage).text.toString())
    }

    @Test
    fun partialDiffEmitsOnlyChangedFieldsAndZeroIpcWhenUnchanged() {
        val id = 42
        val initial = baseState(batteryPercent = 80, ramUsedPercent = 50, ramUsedGb = 6.0f)
        val fullRv = RemoteViews(context.packageName, R.layout.widget_panel_pill_hud)
        PanelPillNativeTelemetry.applyFull(context, fullRv, initial, 360f, 150f, appWidgetId = id)

        // No change -> null views, zero changed fields (zero IPC)
        val noChange = PanelPillNativeTelemetry.buildPartialDiff(
            packageName = context.packageName,
            layoutResId = R.layout.widget_panel_pill_hud,
            appWidgetId = id,
            state = initial
        )
        assertNull(noChange.views)
        assertEquals(0, noChange.changedFieldCount)

        // Only RAM percent changed -> only RAM gauge + RAM value updated
        val ramOnly = initial.copy(ramUsedPercent = 51)
        val ramDiff = PanelPillNativeTelemetry.buildPartialDiff(
            packageName = context.packageName,
            layoutResId = R.layout.widget_panel_pill_hud,
            appWidgetId = id,
            state = ramOnly
        )
        assertNotNull(ramDiff.views)
        assertEquals(2, ramDiff.changedFieldCount)
        assertEquals(setOf(R.id.hud_gauge_ram, R.id.hud_val_ram), ramDiff.changedViewIdsForTests)

        // Verify applying diff updates ONLY RAM view without crashing
        val hostView = inflate(R.layout.widget_panel_pill_hud)
        fullRv.reapply(context, hostView)
        ramDiff.views!!.reapply(context, hostView)
        assertEquals(51, hostView.findViewById<ProgressBar>(R.id.hud_gauge_ram).progress)
        assertEquals("51%", hostView.findViewById<TextView>(R.id.hud_val_ram).text.toString())
        assertEquals(80, hostView.findViewById<ProgressBar>(R.id.hud_gauge_battery).progress)
    }

    @Test
    fun telemetryOnlyUpdateSkipsBitmapRenderAndEncodeAndFullRedrawTriggersOnSettingsOrRestart() = runBlocking {
        val manager = AppWidgetManager.getInstance(context)
        val shadow = Shadows.shadowOf(manager)
        val host = PanelPillHudWidgetProvider.host

        // Drain the asynchronous onUpdate fired by ShadowAppWidgetManager.createWidget
        val initialBroadcastLatch = CountDownLatch(1)
        host.widgetDispatcherForTests = { _, _ -> initialBroadcastLatch.countDown() }
        val id = shadow.createWidget(PanelPillHudWidgetProvider::class.java, R.layout.widget_panel_pill_hud)
        assertTrue(id > 0)
        initialBroadcastLatch.await(3, TimeUnit.SECONDS)

        // Start from a clean state with no prior render
        host.resetForTests()
        ConditionalRenderingEngine.resetForTests()
        WidgetPerfLogger.resetForTests()

        var renderCount = 0
        var fullDispatchCount = 0
        var partialDispatchCount = 0
        val logs = mutableListOf<String>()
        var fakeNow = 10_000L

        WidgetPerfLogger.clockMsForTests = { fakeNow }
        WidgetPerfLogger.logSinkForTests = { logs.add(it) }
        WidgetPerfLogger.externalDirForTests = tempFolder.newFolder("perf")
        WidgetPerfLogger.writeFileSyncForTests = true

        host.onRenderThreadForTests = { renderCount++ }
        host.partialWidgetDispatcherForTests = { _, _ -> partialDispatchCount++ }

        val s1 = baseState(batteryPercent = 85, ramUsedPercent = 40)
        host.updateAllWidgets(context, preloadedState = s1, widgetDispatcher = { _, _ -> fullDispatchCount++ })
        assertEquals(1, fullDispatchCount)
        assertEquals(1, renderCount)
        assertEquals(0, partialDispatchCount)

        // Telemetry-only change: RAM % changes -> ZERO bitmap render, 1 partial update!
        val s2 = s1.copy(ramUsedPercent = 42)
        host.updateAllWidgets(context, preloadedState = s2, widgetDispatcher = { _, _ -> fullDispatchCount++ })
        assertEquals("Telemetry change must not trigger full update", 1, fullDispatchCount)
        assertEquals("Telemetry change must not render a bitmap", 1, renderCount)
        assertEquals("Telemetry change must emit 1 partial update", 1, partialDispatchCount)

        // Identical state -> ZERO IPC, ZERO bitmap render
        host.updateAllWidgets(context, preloadedState = s2, widgetDispatcher = { _, _ -> fullDispatchCount++ })
        assertEquals(1, fullDispatchCount)
        assertEquals(1, renderCount)
        assertEquals(1, partialDispatchCount)

        // Theme change -> FULL redraw
        val s3 = s2.copy(themeMode = AppThemeMode.LIGHT)
        host.updateAllWidgets(context, preloadedState = s3, widgetDispatcher = { _, _ -> fullDispatchCount++ })
        assertEquals(2, fullDispatchCount)
        assertEquals(2, renderCount)

        // Date change -> FULL redraw
        val s4 = s3.copy(gregorianDateText = "T5, 25 THG 12")
        host.updateAllWidgets(context, preloadedState = s4, widgetDispatcher = { _, _ -> fullDispatchCount++ })
        assertEquals(3, fullDispatchCount)
        assertEquals(3, renderCount)

        // Weather change -> FULL redraw
        val s5 = s4.copy(currentTempC = 29)
        host.updateAllWidgets(context, preloadedState = s5, widgetDispatcher = { _, _ -> fullDispatchCount++ })
        assertEquals(4, fullDispatchCount)
        assertEquals(4, renderCount)

        // Settings change (hide battery tab) -> FULL redraw
        val s6 = s5.copy(customization = s5.customization.copy(showBatteryTab = false))
        host.updateAllWidgets(context, preloadedState = s6, widgetDispatcher = { _, _ -> fullDispatchCount++ })
        assertEquals(5, fullDispatchCount)
        assertEquals(5, renderCount)

        // Simulate process restart / reboot: clears in-memory signature & sent telemetry map
        host.resetForTests()
        ConditionalRenderingEngine.resetForTests()
        host.onRenderThreadForTests = { renderCount++ }
        host.partialWidgetDispatcherForTests = { _, _ -> partialDispatchCount++ }

        host.updateAllWidgets(context, preloadedState = s6, widgetDispatcher = { _, _ -> fullDispatchCount++ })
        assertEquals(6, fullDispatchCount)
        assertEquals(6, renderCount)
        assertNotNull(PanelPillNativeTelemetry.getLastSentForTests(id))

        // Delete widget clears cached state
        host.onDeleted(context, intArrayOf(id))
        assertNull(PanelPillNativeTelemetry.getLastSentForTests(id))

        // Verify WidgetPerfLogger records partial update counts
        fakeNow += WidgetPerfLogger.FLUSH_INTERVAL_MS
        WidgetPerfLogger.maybeFlush()
        assertEquals(1, logs.size)
        assertTrue(logs[0], logs[0].contains("partial=1(${WidgetPresetStyle.PANEL_PILL_GLASS_5X2.name}=1)"))
        assertTrue(logs[0], logs[0].contains("partialFields=2"))
    }

    @Test
    fun storageStatsCacheReusesReadingWithinTtlAndRefreshesAfterExpiry() {
        var reads = 0
        DeviceTelemetryReader.storageReaderForTests = {
            reads++
            StorageInfo(totalBytes = 256L, availBytes = 128L - reads, usedBytes = 128L + reads, usedPercent = 50)
        }

        val first = DeviceTelemetryReader.readStorageStatsCached(maxAgeMs = 60_000L, nowElapsedMs = 1_000L)
        val second = DeviceTelemetryReader.readStorageStatsCached(maxAgeMs = 60_000L, nowElapsedMs = 30_000L)
        val third = DeviceTelemetryReader.readStorageStatsCached(maxAgeMs = 60_000L, nowElapsedMs = 61_000L)

        assertNotNull(first)
        assertEquals(first, second)
        assertEquals(2, reads)
        assertEquals(128L + 2, third?.usedBytes)
        assertEquals(2L, DeviceTelemetryReader.getStorageStatFsReadCount())
    }

    @Test
    fun perfLoggerRecordsPartialAndSkippedCounters() {
        val logs = mutableListOf<String>()
        var now = 5_000L
        WidgetPerfLogger.clockMsForTests = { now }
        WidgetPerfLogger.logSinkForTests = { logs.add(it) }
        WidgetPerfLogger.externalDirForTests = tempFolder.newFolder("perf2")
        WidgetPerfLogger.writeFileSyncForTests = true

        WidgetPerfLogger.recordPartialUpdate("PANEL_PILL_GLASS_5X2", 3)
        WidgetPerfLogger.recordPartialSkipped("PANEL_PILL_GLASS_5X2")
        WidgetPerfLogger.recordPartialSkipped("PANEL_PILL_GLASS_5X2")

        now += WidgetPerfLogger.FLUSH_INTERVAL_MS
        WidgetPerfLogger.maybeFlush()
        assertEquals(1, logs.size)
        assertTrue(logs[0], logs[0].contains("partial=1(PANEL_PILL_GLASS_5X2=1)"))
        assertTrue(logs[0], logs[0].contains("partialFields=3"))
        assertTrue(logs[0], logs[0].contains("partialSkip=2"))
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun rendererWithDrawTelemetryContentFalseKeepsCardShellWithoutPaintedGaugeBar() {
        val state = baseState(batteryPercent = 90, ramUsedPercent = 70, storageUsedPercent = 60)
        val withContent = PanelPillHudWidgetRenderer.renderBitmap(
            context = context,
            state = state,
            widthPx = 720,
            heightPx = 300,
            drawTelemetryContent = true
        )
        val withoutContent = PanelPillHudWidgetRenderer.renderBitmap(
            context = context,
            state = state,
            widthPx = 720,
            heightPx = 300,
            drawTelemetryContent = false
        )

        var differingPixelsInTelemetryZone = 0
        val startX = (withoutContent.width * 0.48f).toInt()
        val startY = (withoutContent.height * 0.52f).toInt()
        for (y in startY until withoutContent.height - 10) {
            for (x in startX until withoutContent.width - 10) {
                if (withContent.getPixel(x, y) != withoutContent.getPixel(x, y)) {
                    differingPixelsInTelemetryZone++
                }
            }
        }
        assertTrue(
            "Expected painted telemetry bar/text pixels to differ when drawTelemetryContent=false",
            differingPixelsInTelemetryZone > 200
        )

        // Left zone (clock) must remain identical
        var differingLeftPixels = 0
        val leftEndX = (withoutContent.width * 0.40f).toInt()
        for (y in 20 until withoutContent.height - 20) {
            for (x in 20 until leftEndX) {
                if (withContent.getPixel(x, y) != withoutContent.getPixel(x, y)) {
                    differingLeftPixels++
                }
            }
        }
        assertEquals(0, differingLeftPixels)

        // Bottom-right tile background card must still be non-transparent (Liquid Glass chamber drawn)
        val layout = PanelPillHudWidgetRenderer.computeNativeTelemetryLayout(
            state = state,
            containerWidth = withoutContent.width.toFloat(),
            containerHeight = withoutContent.height.toFloat()
        )
        val batTile = layout.tiles[0]!!
        val sampleX = ((batTile.leftNorm + batTile.rightNorm) * 0.5f * withoutContent.width).toInt()
        val sampleY = ((batTile.topNorm + batTile.bottomNorm) * 0.5f * withoutContent.height).toInt()
        assertTrue(Color.alpha(withoutContent.getPixel(sampleX, sampleY)) > 0)

        withContent.recycle()
        withoutContent.recycle()
        assertFalse(false)
    }
}
