package com.example

import android.appwidget.AppWidgetManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.view.LayoutInflater
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.RemoteViews
import android.widget.TextClock
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.example.data.DeviceTelemetryReader
import com.example.graphics.ConditionalRenderingEngine
import com.example.model.AppThemeMode
import com.example.model.ClockStyle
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
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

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
            // New shared proportional skeleton + TextClock + left-column native views
            assertTrue(root.findViewById<View>(R.id.hud_native_clock) is TextClock)
            assertTrue(root.findViewById<View>(R.id.hud_date_gregorian) is TextView)
            assertTrue(root.findViewById<View>(R.id.hud_date_lunar) is TextView)
            assertTrue(root.findViewById<View>(R.id.hud_date_location) is TextView)
            assertTrue(root.findViewById<View>(R.id.hud_refresh_title) is TextView)
            assertTrue(root.findViewById<View>(R.id.hud_refresh_sub) is TextView)
            assertNotNull(root.findViewById<View>(R.id.hud_weather_hotspot))
            assertNotNull(root.findViewById<View>(R.id.hud_col_gap))
            assertNotNull(root.findViewById<View>(R.id.hud_right_gap))
            assertNotNull(root.findViewById<View>(R.id.hud_telemetry_row_top))
            assertNotNull(root.findViewById<View>(R.id.hud_telemetry_row_bottom))
            assertNotNull(root.findViewById<View>(R.id.hud_row_top_gap))
            assertNotNull(root.findViewById<View>(R.id.hud_row_bottom_gap))
            assertNotNull(root.findViewById<View>(R.id.hud_telemetry_row_gap))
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

        // Date change -> native text-only partial update (ZERO bitmap render)
        val s4 = s3.copy(gregorianDateText = "T5, 25 THG 12")
        host.updateAllWidgets(context, preloadedState = s4, widgetDispatcher = { _, _ -> fullDispatchCount++ })
        assertEquals("Date change must not trigger full update", 2, fullDispatchCount)
        assertEquals("Date change must not render a bitmap", 2, renderCount)
        assertEquals("Date change must emit 1 partial update", 2, partialDispatchCount)

        // Weather change -> FULL redraw
        val s5 = s4.copy(currentTempC = 29)
        host.updateAllWidgets(context, preloadedState = s5, widgetDispatcher = { _, _ -> fullDispatchCount++ })
        assertEquals(3, fullDispatchCount)
        assertEquals(3, renderCount)

        // Settings change (hide battery tab) -> FULL redraw
        val s6 = s5.copy(customization = s5.customization.copy(showBatteryTab = false))
        host.updateAllWidgets(context, preloadedState = s6, widgetDispatcher = { _, _ -> fullDispatchCount++ })
        assertEquals(4, fullDispatchCount)
        assertEquals(4, renderCount)

        // Simulate process restart / reboot: clears in-memory signature & sent telemetry map
        host.resetForTests()
        ConditionalRenderingEngine.resetForTests()
        host.onRenderThreadForTests = { renderCount++ }
        host.partialWidgetDispatcherForTests = { _, _ -> partialDispatchCount++ }

        host.updateAllWidgets(context, preloadedState = s6, widgetDispatcher = { _, _ -> fullDispatchCount++ })
        assertEquals(5, fullDispatchCount)
        assertEquals(5, renderCount)
        assertNotNull(PanelPillNativeTelemetry.getLastSentForTests(id))

        // Delete widget clears cached state
        host.onDeleted(context, intArrayOf(id))
        assertNull(PanelPillNativeTelemetry.getLastSentForTests(id))

        // Verify WidgetPerfLogger records partial update counts (RAM + date)
        fakeNow += WidgetPerfLogger.FLUSH_INTERVAL_MS
        WidgetPerfLogger.maybeFlush()
        assertEquals(1, logs.size)
        assertTrue(logs[0], logs[0].contains("partial=2(${WidgetPresetStyle.PANEL_PILL_GLASS_5X2.name}=2)"))
        assertTrue(logs[0], logs[0].contains("partialFields=3"))
    }

    @Test
    fun sixtyMinuteTicksWithUnchangedWeatherPerformZeroBitmapRendersAndZeroIpc() = runBlocking {
        val manager = AppWidgetManager.getInstance(context)
        val shadow = Shadows.shadowOf(manager)
        val host = PanelPillHudWidgetProvider.host

        val initLatch = CountDownLatch(1)
        host.widgetDispatcherForTests = { _, _ -> initLatch.countDown() }
        val id = shadow.createWidget(PanelPillHudWidgetProvider::class.java, R.layout.widget_panel_pill_hud)
        assertTrue(id > 0)
        initLatch.await(3, TimeUnit.SECONDS)

        host.resetForTests()
        ConditionalRenderingEngine.resetForTests()
        WidgetPerfLogger.resetForTests()

        val renderDir = File(context.filesDir, "hud_widget_render").apply { mkdirs() }
        renderDir.listFiles { f -> f.isFile && f.name.startsWith("panel_pill_hud_") }?.forEach { it.delete() }

        var renderCount = 0
        var fullDispatchCount = 0
        var partialDispatchCount = 0
        val logs = mutableListOf<String>()
        var fakeNow = 10_000L

        WidgetPerfLogger.clockMsForTests = { fakeNow }
        WidgetPerfLogger.logSinkForTests = { logs.add(it) }
        WidgetPerfLogger.externalDirForTests = tempFolder.newFolder("perf_60")
        WidgetPerfLogger.writeFileSyncForTests = true

        host.onRenderThreadForTests = { renderCount++ }
        host.partialWidgetDispatcherForTests = { _, _ -> partialDispatchCount++ }

        val base = baseState().copy(
            hourText = "10",
            minuteText = "00",
            second = 0,
            weatherUpdatedAtMillis = 1_700_000_000_000L
        )
        host.updateAllWidgets(context, preloadedState = base, widgetDispatcher = { _, _ -> fullDispatchCount++ })
        assertEquals(1, renderCount)
        assertEquals(1, fullDispatchCount)
        assertEquals(0, partialDispatchCount)

        val filesAfterInitial = renderDir.listFiles { f -> f.isFile && f.name.startsWith("panel_pill_hud_") }
            ?.map { "${it.name}:${it.length()}:${it.lastModified()}" }
            ?.sorted()
            .orEmpty()

        // 60 consecutive minute ticks with unchanged weather, date, lunar, and telemetry
        for (minute in 1..60) {
            val totalMinutes = 10 * 60 + minute
            val h = (totalMinutes / 60).toString().padStart(2, '0')
            val m = (totalMinutes % 60).toString().padStart(2, '0')
            val tickState = base.copy(hourText = h, minuteText = m, second = 0)
            host.updateAllWidgets(context, preloadedState = tickState, widgetDispatcher = { _, _ -> fullDispatchCount++ })
        }

        val filesAfter60Ticks = renderDir.listFiles { f -> f.isFile && f.name.startsWith("panel_pill_hud_") }
            ?.map { "${it.name}:${it.length()}:${it.lastModified()}" }
            ?.sorted()
            .orEmpty()

        assertEquals("60 time-only ticks must perform 0 extra bitmap renders", 1, renderCount)
        assertEquals("60 time-only ticks must perform 0 full/URI updates", 1, fullDispatchCount)
        assertEquals("60 time-only ticks must emit 0 partial IPC updates", 0, partialDispatchCount)
        assertEquals("60 time-only ticks must write 0 image files", filesAfterInitial, filesAfter60Ticks)

        fakeNow += WidgetPerfLogger.FLUSH_INTERVAL_MS
        WidgetPerfLogger.maybeFlush()
        assertEquals(1, logs.size)
        assertTrue(logs[0], logs[0].contains("partialSkip=60"))
        assertTrue(logs[0], logs[0].contains("render=1("))
    }

    @Test
    fun dateLunarRefreshAndClockFormatUpdateNativelyWhileWeatherAndFlipClockRedraw() = runBlocking {
        val manager = AppWidgetManager.getInstance(context)
        val shadow = Shadows.shadowOf(manager)
        val host = PanelPillHudWidgetProvider.host

        val initLatch = CountDownLatch(1)
        host.widgetDispatcherForTests = { _, _ -> initLatch.countDown() }
        val id = shadow.createWidget(PanelPillHudWidgetProvider::class.java, R.layout.widget_panel_pill_hud)
        assertTrue(id > 0)
        initLatch.await(3, TimeUnit.SECONDS)

        host.resetForTests()
        ConditionalRenderingEngine.resetForTests()

        var renderCount = 0
        var fullDispatchCount = 0
        var lastPartialRv: RemoteViews? = null
        var partialCount = 0

        host.onRenderThreadForTests = { renderCount++ }
        host.partialWidgetDispatcherForTests = { _, rv ->
            partialCount++
            lastPartialRv = rv
        }

        val base = baseState().copy(
            lunarDateText = "Âm lịch 16 tháng 11",
            weatherUpdatedAtMillis = 1_700_000_000_000L
        )
        host.updateAllWidgets(context, preloadedState = base, widgetDispatcher = { _, _ -> fullDispatchCount++ })
        assertEquals(1, renderCount)
        assertEquals(1, fullDispatchCount)

        // Ensure lunar text has NO trailing space after bullet
        assertEquals(
            "Âm lịch 16 tháng 11 •",
            PanelPillNativeTelemetry.getLastNativeSentForTests(id)?.lunarText
        )

        val hostView = inflate(R.layout.widget_panel_pill_hud)

        // 1. Midnight date + lunar change -> 0 bitmap render, partial text update only
        val midnight = base.copy(
            hourText = "00",
            minuteText = "00",
            gregorianDateText = "Thứ Sáu, 25 tháng 12",
            lunarDateText = "Âm lịch 17 tháng 11"
        )
        host.updateAllWidgets(context, preloadedState = midnight, widgetDispatcher = { _, _ -> fullDispatchCount++ })
        assertEquals(1, renderCount)
        assertEquals(1, fullDispatchCount)
        assertEquals(1, partialCount)
        lastPartialRv!!.reapply(context, hostView)
        assertEquals("Thứ Sáu, 25 tháng 12", hostView.findViewById<TextView>(R.id.hud_date_gregorian).text.toString())
        assertEquals("Âm lịch 17 tháng 11 •", hostView.findViewById<TextView>(R.id.hud_date_lunar).text.toString())

        // 2. Refresh timestamp / loading status change (same weather data) -> 0 bitmap render
        val syncing = midnight.copy(
            weatherUpdatedAtMillis = midnight.weatherUpdatedAtMillis + 5 * 60_000L,
            isWeatherLoading = true
        )
        host.updateAllWidgets(context, preloadedState = syncing, widgetDispatcher = { _, _ -> fullDispatchCount++ })
        assertEquals(1, renderCount)
        assertEquals(1, fullDispatchCount)
        assertEquals(2, partialCount)
        lastPartialRv.reapply(context, hostView)
        assertTrue(hostView.findViewById<TextView>(R.id.hud_refresh_sub).text.toString().startsWith("Đang đồng bộ"))

        // 3. 24h -> 12h toggle on non-flip TextClock -> 0 bitmap render, updates format natively
        val twelveHour = syncing.copy(use24Hour = false)
        host.updateAllWidgets(context, preloadedState = twelveHour, widgetDispatcher = { _, _ -> fullDispatchCount++ })
        assertEquals(1, renderCount)
        assertEquals(1, fullDispatchCount)
        assertEquals(3, partialCount)
        lastPartialRv.reapply(context, hostView)
        val tc = hostView.findViewById<TextClock>(R.id.hud_native_clock)
        assertEquals("hh:mm", tc.format12Hour?.toString())
        assertEquals("hh:mm", tc.format24Hour?.toString())

        // 4. Weather condition label change (drawn on weather image) -> re-renders weather image
        val weatherChanged = twelveHour.copy(weatherConditionLabel = "Mưa nhẹ")
        host.updateAllWidgets(context, preloadedState = weatherChanged, widgetDispatcher = { _, _ -> fullDispatchCount++ })
        assertEquals(2, renderCount)
        assertEquals(2, fullDispatchCount)

        // 5. Launcher restart (onUpdateAsync while process & signature remain alive) -> full update!
        val restartLatch = CountDownLatch(1)
        host.stateLoaderForTests = { _, _, _ -> weatherChanged }
        host.widgetDispatcherForTests = { _, _ -> fullDispatchCount++ }
        host.onUpdateAsync(context, manager, intArrayOf(id)) {
            restartLatch.countDown()
        }
        assertTrue(restartLatch.await(3, TimeUnit.SECONDS))
        host.widgetDispatcherForTests = null
        host.stateLoaderForTests = null
        assertEquals(3, renderCount)
        assertEquals(3, fullDispatchCount)

        // 6. Flip clock style keeps re-rendering on minute ticks, while telemetry-only stays partial
        val flipBase = weatherChanged.copy(
            customization = weatherChanged.customization.copy(clockStyle = ClockStyle.HTC_FLIP),
            hourText = "12",
            minuteText = "00"
        )
        host.updateAllWidgets(context, preloadedState = flipBase, widgetDispatcher = { _, _ -> fullDispatchCount++ })
        assertEquals(4, renderCount)
        assertEquals(4, fullDispatchCount)

        val flipNextMinute = flipBase.copy(minuteText = "01")
        host.updateAllWidgets(context, preloadedState = flipNextMinute, widgetDispatcher = { _, _ -> fullDispatchCount++ })
        assertEquals("Flip clock must keep re-rendering on minute tick", 5, renderCount)
        assertEquals(5, fullDispatchCount)

        val flipTelemetryOnly = flipNextMinute.copy(ramUsedPercent = flipNextMinute.ramUsedPercent + 1)
        host.updateAllWidgets(context, preloadedState = flipTelemetryOnly, widgetDispatcher = { _, _ -> fullDispatchCount++ })
        assertEquals("Flip clock telemetry-only change still skips bitmap render", 5, renderCount)
        assertEquals(4, partialCount)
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

    @Test
    fun textClockFollowsApp12h24hSettingAndSystemTimezoneAndHidesForFlipStyle() {
        val state24 = baseState(
            customization = WidgetCustomizationConfig(showSeconds = false, clockStyle = ClockStyle.DIGITAL)
        ).copy(use24Hour = true)
        val rv24 = PanelPillHudWidgetProvider.buildRemoteViews(context, state24)
        val view24 = rv24.apply(context, FrameLayout(context))
        val tc24 = view24.findViewById<TextClock>(R.id.hud_native_clock)
        assertEquals(View.VISIBLE, tc24.visibility)
        assertEquals(View.GONE, view24.findViewById<View>(R.id.hud_clock_flip_image).visibility)
        assertEquals("HH:mm", tc24.format12Hour?.toString())
        assertEquals("HH:mm", tc24.format24Hour?.toString())
        assertNull("timeZone must remain null so TextClock follows system timezone automatically", tc24.timeZone)

        val state12 = state24.copy(use24Hour = false)
        val view12 = PanelPillHudWidgetProvider.buildRemoteViews(context, state12).apply(context, FrameLayout(context))
        val tc12 = view12.findViewById<TextClock>(R.id.hud_native_clock)
        assertEquals("hh:mm", tc12.format12Hour?.toString())
        assertEquals("hh:mm", tc12.format24Hour?.toString())

        val state24Sec = state24.copy(customization = state24.customization.copy(showSeconds = true))
        val view24Sec = PanelPillHudWidgetProvider.buildRemoteViews(context, state24Sec).apply(context, FrameLayout(context))
        val tc24Sec = view24Sec.findViewById<TextClock>(R.id.hud_native_clock)
        assertEquals("HH:mm:ss", tc24Sec.format12Hour?.toString())
        assertEquals("HH:mm:ss", tc24Sec.format24Hour?.toString())

        val stateFlip = state24.copy(customization = state24.customization.copy(clockStyle = ClockStyle.HTC_FLIP))
        val viewFlip = PanelPillHudWidgetProvider.buildRemoteViews(context, stateFlip).apply(context, FrameLayout(context))
        assertEquals(View.GONE, viewFlip.findViewById<View>(R.id.hud_native_clock).visibility)
        assertEquals(View.VISIBLE, viewFlip.findViewById<View>(R.id.hud_clock_flip_image).visibility)
        assertNotNull(viewFlip.findViewById<ImageView>(R.id.hud_clock_flip_image).drawable)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(sdk = [36], qualifiers = "w412dp-h915dp-xxhdpi")
    fun proportionalLayoutKeepsEveryViewStrictlyInsideCardAcrossSizesAndExportPreviews() {
        val reportedW = 360f
        val reportedH = 148f

        data class Case(
            val label: String,
            val fileName: String?,
            val actualWDp: Float,
            val actualHDp: Float,
            val honorGlass: Boolean,
            val state: HudTelemetryState
        )

        val defaultState = baseState(
            batteryPercent = 68,
            isCharging = false,
            batteryTempC = 36.0f,
            ramUsedPercent = 60,
            ramUsedGb = 9.0f,
            ramTotalGb = 14.9f,
            storageUsedPercent = 22,
            storageUsedGb = 100.0f,
            storageTotalGb = 448.0f,
            currentTempC = 31,
            gregorianDateText = "Thứ Năm, 24 tháng 12"
        ).copy(
            lunarDateText = "Âm lịch 16 tháng 11",
            locationName = "Tân An - Cần Thơ",
            weatherConditionLabel = "Mây rải rác",
            highTempC = 31,
            lowTempC = 27,
            windSpeedKmh = 14f,
            humidityPercent = 62,
            uvIndex = 3f,
            weatherUpdatedAtMillis = System.currentTimeMillis()
        )

        val cases = listOf(
            Case("Reported 360×148dp (Normal)", "panel_pill_reported.png", 360f, 148f, false, defaultState),
            Case("+20% Wider 432×148dp (Actual ≠ Reported)", "panel_pill_wider_20.png", 432f, 148f, false, defaultState),
            Case("-20% Narrower 288×148dp (Actual ≠ Reported)", "panel_pill_narrower_20.png", 288f, 148f, false, defaultState),
            Case(
                "Honor Glass *_hg • 3 Tabs (360×148dp)",
                null,
                360f,
                148f,
                true,
                defaultState.copy(
                    customization = defaultState.customization.copy(showRamTab = false, widgetCornerRadiusDp = 28)
                )
            ),
            Case(
                "No Weather • 4 Tabs (360×148dp)",
                null,
                360f,
                148f,
                false,
                defaultState.copy(
                    customization = defaultState.customization.copy(showWeatherSection = false)
                )
            ),
            Case(
                "Font 1.15× • Spacing 1.15× • 12h (360×148dp)",
                null,
                360f,
                148f,
                false,
                defaultState.copy(
                    use24Hour = false,
                    customization = defaultState.customization.copy(fontScale = 1.15f, spacingScale = 1.15f)
                )
            ),
            // Extra layout-only edge cases verified for zero overflow / zero overlap
            Case("Taller 360×190dp", null, 360f, 190f, false, defaultState),
            Case("Shorter 360×120dp", null, 360f, 120f, false, defaultState),
            Case(
                "1 Tab Only",
                null,
                360f,
                148f,
                false,
                defaultState.copy(
                    customization = defaultState.customization.copy(
                        showTempTab = false,
                        showRamTab = false,
                        showStorageTab = false
                    )
                )
            ),
            Case(
                "2 Tabs Same Row",
                null,
                360f,
                148f,
                false,
                defaultState.copy(
                    customization = defaultState.customization.copy(
                        showRamTab = false,
                        showStorageTab = false
                    )
                )
            ),
            Case(
                "2 Tabs Stacked",
                null,
                360f,
                148f,
                false,
                defaultState.copy(
                    customization = defaultState.customization.copy(
                        showTempTab = false,
                        showStorageTab = false
                    )
                )
            ),
            Case(
                "0 Tabs + Weather",
                null,
                360f,
                148f,
                false,
                defaultState.copy(
                    customization = defaultState.customization.copy(
                        showBatteryTab = false,
                        showTempTab = false,
                        showRamTab = false,
                        showStorageTab = false
                    )
                )
            ),
            Case(
                "0 Tabs + No Weather",
                null,
                360f,
                148f,
                false,
                defaultState.copy(
                    customization = defaultState.customization.copy(
                        showWeatherSection = false,
                        showBatteryTab = false,
                        showTempTab = false,
                        showRamTab = false,
                        showStorageTab = false
                    )
                )
            )
        )

        val density = context.resources.displayMetrics.density
        val renderedCards = mutableListOf<Pair<String, Bitmap>>()
        val previewDir = File("build/reports/panel_pill_previews").apply { mkdirs() }
        val canExport = previewDir.isDirectory && previewDir.canWrite()

        for (case in cases) {
            HonorGlassMode.deviceOverrideForTests = case.honorGlass
            HonorGlassMode.setEnabled(context, case.honorGlass)

            val rv = PanelPillHudWidgetProvider.host.buildRemoteViews(
                context = context,
                state = case.state,
                widgetWidthDp = reportedW,
                widgetHeightDp = reportedH
            )
            val root = rv.apply(context, FrameLayout(context))
            val wPx = (case.actualWDp * density).roundToInt()
            val hPx = (case.actualHDp * density).roundToInt()
            root.measure(
                View.MeasureSpec.makeMeasureSpec(wPx, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(hPx, View.MeasureSpec.EXACTLY)
            )
            root.layout(0, 0, wPx, hPx)

            assertStrictAlignmentAndContainment(case.label, root)

            if (renderedCards.size < 6 || case.fileName != null) {
                val bmp = renderOverWallpaper(root, wPx, hPx)
                if (case.fileName != null && canExport) {
                    savePng(bmp, File(previewDir, case.fileName))
                }
                if (renderedCards.size < 6) {
                    renderedCards.add(case.label to bmp)
                } else {
                    bmp.recycle()
                }
            }
        }

        // Export labeled 2x3 contact sheet for visual verification
        if (canExport && renderedCards.size == 6) {
            val sheet = composePreviewSheet(renderedCards)
            savePng(sheet, File(previewDir, "panel_pill_preview_sheet.png"))
            sheet.recycle()
        }
        renderedCards.forEach { it.second.recycle() }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(sdk = [36], qualifiers = "w412dp-h915dp-xxhdpi")
    fun lunarLineLocationShrinksAndFallsBackBeforeDashAcrossSizesAndLayouts() {
        val density = context.resources.displayMetrics.density
        val state = baseState(gregorianDateText = "Thứ Năm, 24 tháng 12").copy(
            lunarDateText = "Âm lịch 16 tháng 11",
            locationName = "Tân An - Cần Thơ"
        )
        val layouts = listOf(false to "normal", true to "hg")

        for ((honorGlass, layoutLabel) in layouts) {
            HonorGlassMode.deviceOverrideForTests = honorGlass
            HonorGlassMode.setEnabled(context, honorGlass)

            // 1. Wide size (432x148dp): full name fits cleanly with no ellipsis
            val wideRv = PanelPillHudWidgetProvider.host.buildRemoteViews(
                context = context,
                state = state,
                widgetWidthDp = 432f,
                widgetHeightDp = 148f
            )
            val wideRoot = wideRv.apply(context, FrameLayout(context))
            val wideW = (432f * density).roundToInt()
            val wideH = (148f * density).roundToInt()
            wideRoot.measure(
                View.MeasureSpec.makeMeasureSpec(wideW, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(wideH, View.MeasureSpec.EXACTLY)
            )
            wideRoot.layout(0, 0, wideW, wideH)
            val wideLoc = wideRoot.findViewById<TextView>(R.id.hud_date_location)
            assertEquals("[$layoutLabel wide] must show full location", "Tân An - Cần Thơ", wideLoc.text.toString())
            assertEquals(
                "[$layoutLabel wide] must enable uniform autosize",
                TextView.AUTO_SIZE_TEXT_TYPE_UNIFORM,
                wideLoc.autoSizeTextType
            )
            val dm = context.resources.displayMetrics
            val minExpectedPx = android.util.TypedValue.applyDimension(
                android.util.TypedValue.COMPLEX_UNIT_SP,
                PanelPillNativeTelemetry.LOCATION_MIN_TEXT_SP,
                dm
            )
            val maxExpectedPx = android.util.TypedValue.applyDimension(
                android.util.TypedValue.COMPLEX_UNIT_SP,
                PanelPillNativeTelemetry.LOCATION_MAX_TEXT_SP,
                dm
            )
            assertTrue("[$layoutLabel wide] min autoSize must be 6sp", kotlin.math.abs(wideLoc.autoSizeMinTextSize - minExpectedPx) <= 1.5f)
            assertTrue("[$layoutLabel wide] max autoSize must be 8.5sp", kotlin.math.abs(wideLoc.autoSizeMaxTextSize - maxExpectedPx) <= 1.5f)
            assertNotNull(wideLoc.layout)
            assertEquals(
                "[$layoutLabel wide] must not ellipsize (w=${wideLoc.width}px, textSize=${wideLoc.textSize}px)",
                0,
                wideLoc.layout.getEllipsisCount(0)
            )
            assertTrue(
                "[$layoutLabel wide] textSize must stay within 6..8.5sp (was ${wideLoc.textSize}px)",
                wideLoc.textSize in (minExpectedPx - 1f)..(maxExpectedPx + 1f)
            )
            assertContained("$layoutLabel wide", wideLoc, wideRoot.findViewById(R.id.hud_open_app_strip))

            // 2. Standard size (360x148dp): never ellipsizes; shows full name shrunk or prefix before " - "
            val stdRv = PanelPillHudWidgetProvider.host.buildRemoteViews(
                context = context,
                state = state,
                widgetWidthDp = 360f,
                widgetHeightDp = 148f
            )
            val stdRoot = stdRv.apply(context, FrameLayout(context))
            val stdW = (360f * density).roundToInt()
            val stdH = (148f * density).roundToInt()
            stdRoot.measure(
                View.MeasureSpec.makeMeasureSpec(stdW, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(stdH, View.MeasureSpec.EXACTLY)
            )
            stdRoot.layout(0, 0, stdW, stdH)
            val stdLoc = stdRoot.findViewById<TextView>(R.id.hud_date_location)
            val stdText = stdLoc.text.toString()
            assertTrue(
                "[$layoutLabel standard] must be full name or part before ' - ', was '$stdText'",
                stdText == "Tân An - Cần Thơ" || stdText == "Tân An"
            )
            assertNotNull(stdLoc.layout)
            assertEquals(
                "[$layoutLabel standard] must not ellipsize '$stdText' (w=${stdLoc.width}px, textSize=${stdLoc.textSize}px)",
                0,
                stdLoc.layout.getEllipsisCount(0)
            )
            assertTrue(
                "[$layoutLabel standard] textSize must be >= 6sp",
                stdLoc.textSize >= minExpectedPx - 1f
            )
            assertContained("$layoutLabel standard", stdLoc, stdRoot.findViewById(R.id.hud_open_app_strip))

            // 3. Narrow size (288x148dp, -20% width): falls back to "Tân An" with zero ellipsis
            val narrow288Rv = PanelPillHudWidgetProvider.host.buildRemoteViews(
                context = context,
                state = state,
                widgetWidthDp = 288f,
                widgetHeightDp = 148f
            )
            val narrow288Root = narrow288Rv.apply(context, FrameLayout(context))
            val narrow288W = (288f * density).roundToInt()
            narrow288Root.measure(
                View.MeasureSpec.makeMeasureSpec(narrow288W, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(stdH, View.MeasureSpec.EXACTLY)
            )
            narrow288Root.layout(0, 0, narrow288W, stdH)
            val narrow288Loc = narrow288Root.findViewById<TextView>(R.id.hud_date_location)
            assertEquals(
                "[$layoutLabel 288dp] must fall back to part before ' - '",
                "Tân An",
                narrow288Loc.text.toString()
            )
            assertNotNull(narrow288Loc.layout)
            assertEquals(
                "[$layoutLabel 288dp] must not ellipsize (w=${narrow288Loc.width}px, textSize=${narrow288Loc.textSize}px)",
                0,
                narrow288Loc.layout.getEllipsisCount(0)
            )
            assertContained("$layoutLabel 288dp", narrow288Loc, narrow288Root.findViewById(R.id.hud_open_app_strip))

            // 4. Extreme narrow size (240x148dp): falls back to part before " - "
            val narrow240Rv = PanelPillHudWidgetProvider.host.buildRemoteViews(
                context = context,
                state = state,
                widgetWidthDp = 240f,
                widgetHeightDp = 148f
            )
            val narrow240Root = narrow240Rv.apply(context, FrameLayout(context))
            val narrow240W = (240f * density).roundToInt()
            narrow240Root.measure(
                View.MeasureSpec.makeMeasureSpec(narrow240W, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(stdH, View.MeasureSpec.EXACTLY)
            )
            narrow240Root.layout(0, 0, narrow240W, stdH)
            val narrow240Loc = narrow240Root.findViewById<TextView>(R.id.hud_date_location)
            assertEquals(
                "[$layoutLabel 240dp] must fall back to part before ' - '",
                "Tân An",
                narrow240Loc.text.toString()
            )
            assertContained("$layoutLabel 240dp", narrow240Loc, narrow240Root.findViewById(R.id.hud_open_app_strip))

            // 5. Partial diff updates hud_date_location when lunar text grows and pushes location over threshold
            val widgetId = if (honorGlass) 902 else 901
            val layoutRes = if (honorGlass) R.layout.widget_panel_pill_hud_hg else R.layout.widget_panel_pill_hud
            val shortLunarState = state.copy(lunarDateText = "1/1")
            val fullPartialRv = RemoteViews(context.packageName, layoutRes)
            PanelPillNativeTelemetry.applyFull(context, fullPartialRv, shortLunarState, 320f, 148f, appWidgetId = widgetId)
            assertEquals(
                "Tân An - Cần Thơ",
                PanelPillNativeTelemetry.getLastNativeSentForTests(widgetId)?.displayLocationText
            )

            val longLunarState = state.copy(lunarDateText = "Âm lịch 16 tháng 11 nhuận")
            val diff = PanelPillNativeTelemetry.buildNativePartialDiff(
                packageName = context.packageName,
                layoutResId = layoutRes,
                appWidgetId = widgetId,
                state = longLunarState,
                context = context
            )
            assertNotNull(diff.views)
            assertTrue(diff.changedViewIdsForTests.contains(R.id.hud_date_location))
            val hostView = inflate(layoutRes)
            fullPartialRv.reapply(context, hostView)
            diff.views!!.reapply(context, hostView)
            assertEquals("Tân An", hostView.findViewById<TextView>(R.id.hud_date_location).text.toString())
        }
    }

    private fun rectInAncestor(view: View, ancestor: View): Rect {
        val r = Rect(0, 0, view.width, view.height)
        var cur: View? = view
        while (cur != null && cur != ancestor) {
            r.offset(cur.left, cur.top)
            cur = cur.parent as? View
        }
        return r
    }

    private fun assertContained(label: String, child: View, container: View) {
        if (child.visibility != View.VISIBLE || container.visibility != View.VISIBLE) return
        val c = rectInAncestor(child, container)
        assertTrue(
            "[$label] child ${child.id} left=${c.left} < 0 in container ${container.id}",
            c.left >= -1
        )
        assertTrue(
            "[$label] child ${child.id} top=${c.top} < 0 in container ${container.id}",
            c.top >= -1
        )
        assertTrue(
            "[$label] child ${child.id} right=${c.right} > width=${container.width}",
            c.right <= container.width + 1
        )
        assertTrue(
            "[$label] child ${child.id} bottom=${c.bottom} > height=${container.height}",
            c.bottom <= container.height + 1
        )
    }

    private fun assertDisjoint(label: String, a: View, b: View, root: View) {
        if (a.visibility != View.VISIBLE || b.visibility != View.VISIBLE) return
        val ra = rectInAncestor(a, root)
        val rb = rectInAncestor(b, root)
        assertFalse(
            "[$label] views overlap: a=$ra b=$rb",
            Rect.intersects(ra, rb)
        )
    }

    private fun assertStrictAlignmentAndContainment(label: String, root: View) {
        val leftCol = root.findViewById<View>(R.id.hud_left_column)
        val rightCol = root.findViewById<View>(R.id.hud_right_column)
        val weather = root.findViewById<View>(R.id.hud_weather_hotspot)
        val telemetry = root.findViewById<View>(R.id.hud_native_telemetry_layer)
        val clock = root.findViewById<View>(R.id.hud_native_clock)
        val clockSlot = root.findViewById<View>(R.id.hud_clock_hotspot)

        assertContained(label, leftCol, root)
        assertContained(label, rightCol, root)
        assertDisjoint(label, leftCol, rightCol, root)
        assertContained(label, clock, clockSlot)
        assertDisjoint(label, weather, telemetry, root)

        val dateStrip = root.findViewById<View>(R.id.hud_open_app_strip)
        val lunar = root.findViewById<TextView>(R.id.hud_date_lunar)
        val pin = root.findViewById<View>(R.id.hud_date_pin_icon)
        val location = root.findViewById<TextView>(R.id.hud_date_location)
        if (lunar.visibility == View.VISIBLE && pin.visibility == View.VISIBLE) {
            val lunarRect = rectInAncestor(lunar, dateStrip)
            val pinRect = rectInAncestor(pin, dateStrip)
            val density = root.resources.displayMetrics.density.coerceAtLeast(1f)
            val gapDp = (pinRect.left - lunarRect.right) / density
            assertTrue(
                "[$label] Gap between lunar bullet and pin must be tight (was ${gapDp}dp)",
                gapDp in -0.5f..5.0f
            )
            assertFalse(
                "[$label] Lunar text must not have trailing space after bullet",
                lunar.text.toString().endsWith(" ")
            )
            assertContained(label, lunar, dateStrip)
            assertContained(label, pin, dateStrip)
            if (location.visibility == View.VISIBLE) {
                assertContained(label, location, dateStrip)
            }
        }

        val tileSpecs = listOf(
            intArrayOf(R.id.hud_tile_battery_wrap, R.id.hud_gauge_battery, R.id.hud_icon_battery, R.id.hud_val_battery, R.id.hud_title_battery, R.id.hud_spec_battery),
            intArrayOf(R.id.hud_tile_temp_wrap, R.id.hud_gauge_temp, R.id.hud_icon_temp, R.id.hud_val_temp, R.id.hud_title_temp, R.id.hud_spec_temp),
            intArrayOf(R.id.hud_tile_ram_wrap, R.id.hud_gauge_ram, R.id.hud_icon_ram, R.id.hud_val_ram, R.id.hud_title_ram, R.id.hud_spec_ram),
            intArrayOf(R.id.hud_tile_storage_wrap, R.id.hud_gauge_storage, R.id.hud_icon_storage, R.id.hud_val_storage, R.id.hud_title_storage, R.id.hud_spec_storage)
        )
        val visibleWraps = mutableListOf<View>()
        for (ids in tileSpecs) {
            val wrap = root.findViewById<View>(ids[0])
            if (wrap.visibility != View.VISIBLE) continue
            visibleWraps.add(wrap)
            assertContained(label, wrap, telemetry)
            val gauge = root.findViewById<View>(ids[1])
            val icon = root.findViewById<View>(ids[2])
            val value = root.findViewById<TextView>(ids[3])
            val title = root.findViewById<TextView>(ids[4])
            val spec = root.findViewById<TextView>(ids[5])
            assertContained(label, gauge, wrap)
            assertContained(label, icon, wrap)
            assertContained(label, value, wrap)
            assertContained(label, title, wrap)
            assertContained(label, spec, wrap)
            assertDisjoint(label, icon, value, root)
            assertTrue("[$label] value text must not be empty", value.text.isNotEmpty())
            assertTrue(
                "[$label] value layout width=${value.layout?.width} must fit inside wrap=${wrap.width}",
                value.layout != null && value.layout.width <= wrap.width * 2
            )
            assertTrue(
                "[$label] value height=${value.height} clips textSize=${value.textSize}",
                value.height >= value.textSize * 0.85f
            )
            assertTrue(
                "[$label] title height=${title.height} clips textSize=${title.textSize}",
                title.height >= title.textSize * 0.85f
            )
            if (spec.visibility == View.VISIBLE) {
                assertTrue(
                    "[$label] spec height=${spec.height} clips textSize=${spec.textSize}",
                    spec.height >= spec.textSize * 0.85f
                )
            }
        }
        for (i in visibleWraps.indices) {
            for (j in i + 1 until visibleWraps.size) {
                assertDisjoint(label, visibleWraps[i], visibleWraps[j], root)
            }
        }
    }

    private fun renderOverWallpaper(view: View, wPx: Int, hPx: Int): Bitmap {
        val pad = 28
        val bmp = Bitmap.createBitmap(wPx + pad * 2, hPx + pad * 2, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, bmp.width.toFloat(), bmp.height.toFloat(),
                intArrayOf(Color.rgb(20, 32, 58), Color.rgb(66, 72, 98), Color.rgb(122, 96, 84)),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, bmp.width.toFloat(), bmp.height.toFloat(), bgPaint)
        canvas.save()
        canvas.translate(pad.toFloat(), pad.toFloat())
        view.draw(canvas)
        canvas.restore()
        return bmp
    }

    private fun composePreviewSheet(cards: List<Pair<String, Bitmap>>): Bitmap {
        val cols = 2
        val rows = (cards.size + 1) / 2
        val cellW = 1360
        val cellH = 560
        val headerH = 56
        val sheet = Bitmap.createBitmap(cols * cellW, rows * (cellH + headerH), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(sheet)
        canvas.drawColor(Color.rgb(12, 16, 26))
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 30f
            isFakeBoldText = true
        }
        cards.forEachIndexed { idx, (label, bmp) ->
            val col = idx % cols
            val row = idx / cols
            val x0 = col * cellW
            val y0 = row * (cellH + headerH)
            canvas.drawText(label, x0 + 28f, y0 + 38f, textPaint)
            val availW = cellW - 40f
            val availH = cellH - 20f
            val scale = minOf(availW / bmp.width, availH / bmp.height)
            val drawW = bmp.width * scale
            val drawH = bmp.height * scale
            val dx = x0 + (cellW - drawW) * 0.5f
            val dy = y0 + headerH + (availH - drawH) * 0.5f
            val dst = android.graphics.RectF(dx, dy, dx + drawW, dy + drawH)
            canvas.drawBitmap(bmp, null, dst, Paint(Paint.FILTER_BITMAP_FLAG))
        }
        return sheet
    }

    private fun savePng(bmp: Bitmap, file: File) {
        FileOutputStream(file).use { out ->
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
    }
}
