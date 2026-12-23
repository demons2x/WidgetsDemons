package com.example

import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.example.data.DeviceTelemetryReader
import com.example.data.HudPreferencesRepository
import com.example.graphics.ConditionalRenderingEngine
import com.example.model.HudTelemetryState
import com.example.model.WidgetCustomizationConfig
import com.example.model.WidgetPresetStyle
import com.example.system.BatteryInfo
import com.example.system.CpuTempResult
import com.example.system.MetricSource
import com.example.system.RamInfo
import com.example.system.StorageInfo
import com.example.system.SystemClockProvider
import com.example.system.SystemHardwareDataSource
import com.example.system.SystemMonitorEngine
import com.example.system.ThermalApiResult
import com.example.widget.ClockRedrawGuard
import com.example.widget.WidgetAnimationPolicy
import com.example.widget.WidgetUpdateScheduler
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase2BTelemetryAndSignatureTest {

    private class FakeClock(
        var elapsedMs: Long = 10_000L,
        var wallMs: Long = 1_765_000_020_000L
    ) : SystemClockProvider {
        override fun elapsedRealtimeMs(): Long = elapsedMs
        override fun wallTimeMs(): Long = wallMs
        fun advance(ms: Long) {
            elapsedMs += ms
            wallMs += ms
        }
    }

    private class FakeHardwareDataSource : SystemHardwareDataSource {
        var interactive: Boolean = true
        var powerSave: Boolean = false
        var widgetsActive: Boolean = true
        var batteryInfo: BatteryInfo? = BatteryInfo(
            percent = 80,
            isCharging = false,
            chargeSourceLabel = "Dùng pin",
            healthLabel = "Tốt",
            voltageMv = 4120,
            technology = "Li-ion",
            tempC = 31.0f
        )
        var cpuTempResult: CpuTempResult = CpuTempResult(
            tempC = 41.0f,
            source = MetricSource.SYSFS_THERMAL_ZONE,
            detailLabel = "Zone 0"
        )
        var thermalApiResult: ThermalApiResult = ThermalApiResult(
            statusLabel = "Mát",
            thermalLevel = 0,
            source = MetricSource.POWER_MANAGER_THERMAL
        )
        var ramInfo: RamInfo? = RamInfo(
            totalBytes = 12L * 1024 * 1024 * 1024,
            availBytes = 6L * 1024 * 1024 * 1024,
            usedBytes = 6L * 1024 * 1024 * 1024,
            usedPercent = 50,
            isLowMemory = false
        )
        var storageInfo: StorageInfo? = StorageInfo(
            totalBytes = 256L * 1024 * 1024 * 1024,
            availBytes = 153L * 1024 * 1024 * 1024,
            usedBytes = 103L * 1024 * 1024 * 1024,
            usedPercent = 40
        )

        override fun readBatteryFromIntent(intent: Intent?): BatteryInfo? = batteryInfo
        override fun readStickyBatteryIntent(): Intent? = Intent(Intent.ACTION_BATTERY_CHANGED)
        override fun readCpuTemp(): CpuTempResult = cpuTempResult
        override fun readThermalApiStatus(): ThermalApiResult = thermalApiResult
        override fun readRam(): RamInfo? = ramInfo
        override fun readStorage(): StorageInfo? = storageInfo
        override fun isScreenInteractive(): Boolean = interactive
        override fun isPowerSaveMode(): Boolean = powerSave
        override fun hasActiveWidgets(): Boolean = widgetsActive
        override fun getSysfsProbeCount(): Long = 0L
    }

    @Before
    fun setUp() {
        DeviceTelemetryReader.resetCachesForTests()
        SystemMonitorEngine.resetInstanceForTests()
        HudPreferencesRepository.clearInMemoryCachesForTests()
        ConditionalRenderingEngine.resetForTests()
        WidgetUpdateScheduler.resetForTests()
    }

    @After
    fun tearDown() {
        SystemMonitorEngine.resetInstanceForTests()
        HudPreferencesRepository.clearInMemoryCachesForTests()
        ConditionalRenderingEngine.resetForTests()
        WidgetUpdateScheduler.resetForTests()
    }

    @Test
    fun pollingStopsWithWidgetsActiveWhenNoUiCollector_andResumesForUi() {
        val clock = FakeClock()
        val ds = FakeHardwareDataSource().apply {
            interactive = true
            powerSave = false
            widgetsActive = true
        }
        val engine = SystemMonitorEngine(
            dataSource = ds,
            clock = clock
        )

        // No UI collector, widgets installed, screen ON -> must NOT run 5s polling loop
        assertNull(engine.computeNextDelayMs())

        // In-app monitor screen opens -> polling resumes at existing cadence
        engine.setUiForegroundActive(true)
        assertNotNull(engine.computeNextDelayMs())
        assertEquals(5_000L, engine.getActiveIntervals().ramMs)
        assertEquals(5_000L, engine.getActiveIntervals().tempMs)

        // User closes app while widgets remain installed -> polling stops again
        engine.setUiForegroundActive(false)
        assertNull(engine.computeNextDelayMs())
    }

    @Test
    fun ramStorageAndTemperatureChangesAlone_requestNoWidgetUpdate() = runTest {
        val clock = FakeClock()
        val ds = FakeHardwareDataSource()
        val widgetRequests = AtomicInteger(0)
        val engine = SystemMonitorEngine(
            dataSource = ds,
            clock = clock,
            ioDispatcher = StandardTestDispatcher(testScheduler),
            onWidgetRelevantChange = { widgetRequests.incrementAndGet() }
        )

        // Seed initial battery & metrics without notifying
        engine.refreshForClockTick()
        assertEquals(0, widgetRequests.get())

        // RAM, storage, and CPU temp change dramatically
        clock.advance(10_000L)
        ds.ramInfo = ds.ramInfo!!.copy(
            availBytes = 2L * 1024 * 1024 * 1024,
            usedBytes = 10L * 1024 * 1024 * 1024,
            usedPercent = 83
        )
        ds.storageInfo = ds.storageInfo!!.copy(
            availBytes = 100L * 1024 * 1024 * 1024,
            usedBytes = 156L * 1024 * 1024 * 1024,
            usedPercent = 61
        )
        ds.cpuTempResult = ds.cpuTempResult.copy(tempC = 65.0f)
        engine.evaluateDueMetricsForTest(forceAll = true, forceStorage = true, notifyWidget = true)
        assertEquals(0, widgetRequests.get())

        // Battery temperature, charge source label, health label, and voltage change (percent & charging unchanged)
        ds.batteryInfo = ds.batteryInfo!!.copy(
            tempC = 41.5f,
            voltageMv = 3980,
            chargeSourceLabel = "Không xác định",
            healthLabel = "Quá nhiệt"
        )
        engine.onBatteryChangedIntent(Intent(Intent.ACTION_BATTERY_CHANGED))
        assertEquals(0, widgetRequests.get())
    }

    @Test
    fun batteryPercentChange_triggersExactlyOneWidgetUpdate_andDuplicateSkipped() = runTest {
        val clock = FakeClock()
        val ds = FakeHardwareDataSource()
        val widgetRequests = AtomicInteger(0)
        val engine = SystemMonitorEngine(
            dataSource = ds,
            clock = clock,
            ioDispatcher = StandardTestDispatcher(testScheduler),
            onWidgetRelevantChange = { widgetRequests.incrementAndGet() }
        )

        // Seed baseline (80%, discharging)
        engine.refreshForClockTick()
        assertEquals(0, widgetRequests.get())

        // Percent drops 80 -> 79 -> exactly 1 widget update request
        ds.batteryInfo = ds.batteryInfo!!.copy(percent = 79)
        engine.onBatteryChangedIntent(Intent(Intent.ACTION_BATTERY_CHANGED))
        assertEquals(1, widgetRequests.get())

        // Duplicate sticky broadcast with same 79% -> skipped
        engine.onBatteryChangedIntent(Intent(Intent.ACTION_BATTERY_CHANGED))
        assertEquals(1, widgetRequests.get())

        // Charging state flips false -> true at same 79% -> triggers 1 widget update request
        ds.batteryInfo = ds.batteryInfo!!.copy(isCharging = true, chargeSourceLabel = "Đang sạc AC")
        engine.onBatteryChangedIntent(Intent(Intent.ACTION_BATTERY_CHANGED))
        assertEquals(2, widgetRequests.get())
    }

    @Test
    fun minuteTick_readsFreshBatteryRamAndTemperatureOnce_andDisablesOverheatAnim() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val clock = FakeClock()
        val ds = FakeHardwareDataSource()
        val widgetRequests = AtomicInteger(0)
        val engine = SystemMonitorEngine(
            dataSource = ds,
            clock = clock,
            ioDispatcher = StandardTestDispatcher(testScheduler),
            onWidgetRelevantChange = { widgetRequests.incrementAndGet() }
        )

        // Initial seed
        val initial = engine.refreshForClockTick()
        HudPreferencesRepository.recordTelemetrySnapshot(SystemMonitorEngine.toLegacySnapshot(initial))

        // Values change before the next minute tick (including crossing 40°C overheat threshold)
        clock.advance(60_000L)
        ds.batteryInfo = ds.batteryInfo!!.copy(percent = 74, tempC = 40.5f)
        ds.ramInfo = ds.ramInfo!!.copy(
            availBytes = 3L * 1024 * 1024 * 1024,
            usedBytes = 9L * 1024 * 1024 * 1024,
            usedPercent = 75
        )
        ds.storageInfo = ds.storageInfo!!.copy(
            availBytes = 128L * 1024 * 1024 * 1024,
            usedBytes = 128L * 1024 * 1024 * 1024,
            usedPercent = 50
        )

        val fresh = engine.refreshForClockTick()
        HudPreferencesRepository.recordTelemetrySnapshot(SystemMonitorEngine.toLegacySnapshot(fresh))

        // No extra out-of-band widget update callback from refreshForClockTick
        assertEquals(0, widgetRequests.get())

        val clockState = HudPreferencesRepository(context).buildClockOnlyState(nowMillis = clock.wallMs)
        assertEquals(74, clockState.batteryPercent)
        assertEquals(75, clockState.ramUsedPercent)
        assertEquals(40.5f, clockState.batteryTempC, 0.01f)
        assertEquals(50, clockState.storageUsedPercent)
        assertFalse(
            WidgetAnimationPolicy.shouldAnimateWidget(
                enableWidgetWeatherAnimation = true,
                showWeatherSection = true,
                isScreenInteractive = true,
                isPowerSaveMode = false,
                batteryPercent = clockState.batteryPercent,
                isCharging = clockState.isCharging,
                batteryTempC = clockState.batteryTempC
            )
        )
    }

    @Test
    fun coldStartMinuteTick_producesValidTelemetryValues() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val clock = FakeClock()
        val ds = FakeHardwareDataSource()
        val engine = SystemMonitorEngine(
            dataSource = ds,
            clock = clock,
            ioDispatcher = StandardTestDispatcher(testScheduler)
        )

        // Fresh process: no prior reads and lastKnownTelemetrySnapshot is null
        val fresh = engine.refreshForClockTick()
        HudPreferencesRepository.recordTelemetrySnapshot(SystemMonitorEngine.toLegacySnapshot(fresh))
        val coldClockState = HudPreferencesRepository(context).buildClockOnlyState(nowMillis = clock.wallMs)

        assertTrue(coldClockState.batteryAvailable)
        assertEquals(80, coldClockState.batteryPercent)
        assertTrue(coldClockState.batteryTempAvailable)
        assertEquals(31.0f, coldClockState.batteryTempC, 0.01f)
        assertTrue(coldClockState.ramAvailable)
        assertEquals(50, coldClockState.ramUsedPercent)
        assertTrue(coldClockState.storageAvailable)
        assertEquals(40, coldClockState.storageUsedPercent)
    }

    @Test
    fun minuteTickAndBatteryEventCloseTogether_coalesceIntoSingleRender() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val executed = AtomicInteger(0)
        val sawFull = AtomicBoolean(false)
        WidgetUpdateScheduler.debounceWindowMs = 100L
        WidgetUpdateScheduler.testUpdateHandler = { fullUpdate, _ ->
            executed.incrementAndGet()
            sawFull.set(fullUpdate)
        }

        // Minute tick followed immediately by battery percent change
        WidgetUpdateScheduler.requestClockSync(context, reason = "time_tick")
        WidgetUpdateScheduler.requestWidgetUpdate(context, reason = "telemetry_changed")
        advanceTimeBy(150L)
        runCurrent()
        WidgetUpdateScheduler.flushPending()

        assertEquals(1, executed.get())
        assertTrue(sawFull.get())
        assertEquals(1L, WidgetUpdateScheduler.getStats().coalescedCount)

        // Same-minute tick arriving after battery event already rendered is skipped
        val renderMillis = 1_765_000_020_000L
        assertTrue(
            ClockRedrawGuard.shouldSkipClockTick(
                lastRenderedEpochMinute = ClockRedrawGuard.epochMinute(renderMillis),
                nowMillis = renderMillis + 2_000L,
                hasRenderedOnce = true
            )
        )
    }

    @Test
    fun v7SingleSignatureSource_tracksAllDrawnFieldsAndSkipsUnchanged() {
        val base = HudTelemetryState(
            hourText = "10",
            minuteText = "15",
            second = 10,
            gregorianDateText = "Thứ Hai, 22 tháng 12",
            lunarDateText = "Âm lịch 13 tháng 11",
            locationName = "Cần Thơ",
            currentTempC = 30,
            highTempC = 33,
            lowTempC = 25,
            weatherCode = 1,
            isDay = true,
            weatherConditionLabel = "Ít mây",
            weatherUpdatedAtMillis = 1_765_000_020_000L,
            batteryPercent = 80,
            isCharging = false,
            batteryTempC = 32.0f,
            ramUsedPercent = 50,
            ramUsedGb = 6.0f,
            ramTotalGb = 12.0f,
            storageUsedPercent = 40,
            storageUsedGb = 100.0f,
            storageTotalGb = 256.0f,
            customization = WidgetCustomizationConfig(showSeconds = false)
        )

        fun snapshot(state: HudTelemetryState, aspect: Float = 2.4f) =
            ConditionalRenderingEngine.WidgetStateSnapshot.from(state, aspectRatio = aspect)

        val comboSurface = "widget_${WidgetPresetStyle.COMBO_5X2.name}"
        val presetSurface = "preset_${WidgetPresetStyle.HTC_FLIP.name}"
        val baseSnap = snapshot(base)
        ConditionalRenderingEngine.commitSnapshot(
            comboSurface,
            baseSnap,
            baseSnap.toSignatureString(WidgetPresetStyle.COMBO_5X2.name)
        )
        ConditionalRenderingEngine.commitSnapshot(
            presetSurface,
            baseSnap,
            baseSnap.toSignatureString(WidgetPresetStyle.HTC_FLIP.name)
        )

        // Non-visible changes must produce ZERO extra renders
        val nonVisibleChanges = listOf(
            base.copy(second = 45), // showSeconds = false
            base.copy(weatherUpdatedAtMillis = base.weatherUpdatedAtMillis + 15_000L), // same minute
            base.copy(lastUpdatedMillis = base.lastUpdatedMillis + 999_999L),
            base.copy(batteryVoltageMv = 3900),
            base.copy(ramFreeGb = 4.5f),
            base.copy(storageFreeGb = 99.0f),
            base.copy(chargeSourceLabel = "Đang sạc USB"),
            base.copy(batteryHealthLabel = "Tốt"),
            base.copy(socTempC = 55.0f),
            base.copy(thermalStatusLabel = "Nóng"),
            base.copy(weatherValidAtMillis = 123_456_789L)
        )
        for (unchanged in nonVisibleChanges) {
            val s = snapshot(unchanged)
            assertEquals(
                ConditionalRenderingEngine.RenderDecision.SKIP_UNCHANGED,
                ConditionalRenderingEngine.evaluateSnapshotUpdate(comboSurface, s).decision
            )
            assertEquals(
                ConditionalRenderingEngine.RenderDecision.SKIP_UNCHANGED,
                ConditionalRenderingEngine.evaluateSnapshotUpdate(presetSurface, s).decision
            )
            assertEquals(
                baseSnap.toSignatureString(WidgetPresetStyle.COMBO_5X2.name),
                s.toSignatureString(WidgetPresetStyle.COMBO_5X2.name)
            )
            assertEquals(
                baseSnap.toSignatureString(WidgetPresetStyle.HTC_FLIP.name),
                s.toSignatureString(WidgetPresetStyle.HTC_FLIP.name)
            )
        }

        // Each V7 field must trigger exactly 1 render on BOTH combo and preset paths
        val visibleChanges = listOf(
            "weatherConditionLabel" to base.copy(weatherConditionLabel = "Nhiều mây"),
            "weatherUpdatedAtMillis_newMinute" to base.copy(weatherUpdatedAtMillis = base.weatherUpdatedAtMillis + 60_000L),
            "showSeconds_toggle" to base.copy(customization = base.customization.copy(showSeconds = true)),
            "isWeatherLoading" to base.copy(isWeatherLoading = true),
            "ramTotalGb" to base.copy(ramTotalGb = 16.0f),
            "storageTotalGb" to base.copy(storageTotalGb = 512.0f),
            "enableWidgetWeatherAnimation" to base.copy(
                customization = base.customization.copy(enableWidgetWeatherAnimation = true)
            )
        )
        for ((label, changed) in visibleChanges) {
            val s = snapshot(changed)
            assertEquals(
                "Combo must render on $label",
                ConditionalRenderingEngine.RenderDecision.RENDER,
                ConditionalRenderingEngine.evaluateSnapshotUpdate(comboSurface, s).decision
            )
            assertEquals(
                "Preset must render on $label",
                ConditionalRenderingEngine.RenderDecision.RENDER,
                ConditionalRenderingEngine.evaluateSnapshotUpdate(presetSurface, s).decision
            )
            assertFalse(
                "Combo signature must change on $label",
                baseSnap.toSignatureString(WidgetPresetStyle.COMBO_5X2.name) ==
                    s.toSignatureString(WidgetPresetStyle.COMBO_5X2.name)
            )
            assertFalse(
                "Preset signature must change on $label",
                baseSnap.toSignatureString(WidgetPresetStyle.HTC_FLIP.name) ==
                    s.toSignatureString(WidgetPresetStyle.HTC_FLIP.name)
            )
        }

        // When showSeconds == true, changing second triggers 1 render
        val secBase = base.copy(customization = base.customization.copy(showSeconds = true), second = 10)
        val secSnap = snapshot(secBase)
        ConditionalRenderingEngine.commitSnapshot(
            comboSurface,
            secSnap,
            secSnap.toSignatureString(WidgetPresetStyle.COMBO_5X2.name)
        )
        val secNext = snapshot(secBase.copy(second = 11))
        val secDecision = ConditionalRenderingEngine.evaluateSnapshotUpdate(comboSurface, secNext)
        assertEquals(ConditionalRenderingEngine.RenderDecision.RENDER, secDecision.decision)
        assertEquals(setOf(ConditionalRenderingEngine.StateField.CLOCK), secDecision.changedFields)
    }
}
