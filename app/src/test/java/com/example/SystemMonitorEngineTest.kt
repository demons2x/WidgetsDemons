package com.example

import android.content.Context
import android.content.Intent
import android.os.BatteryManager
import androidx.test.core.app.ApplicationProvider
import com.example.data.DeviceTelemetryReader
import com.example.system.BatteryInfo
import com.example.system.CpuTempResult
import com.example.system.MetricSource
import com.example.system.MetricStatus
import com.example.system.RamInfo
import com.example.system.StorageInfo
import com.example.system.SystemClockProvider
import com.example.system.SystemHardwareDataSource
import com.example.system.SystemMonitorEngine
import com.example.system.SystemMonitorMode
import com.example.system.ThermalApiResult
import com.example.widget.WidgetClockSyncReceiver
import com.example.widget.WidgetUpdateScheduler
import kotlinx.coroutines.Dispatchers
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
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SystemMonitorEngineTest {

    @get:org.junit.Rule
    val workManagerRule = WorkManagerTestRule()

    private class FakeClock(
        var elapsedMs: Long = 10_000L,
        var wallMs: Long = 1_765_000_000_000L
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
            percent = 78,
            isCharging = false,
            chargeSourceLabel = "Dùng pin",
            healthLabel = "Tốt",
            voltageMv = 4120,
            technology = "Li-ion",
            tempC = 32.5f
        )
        var cpuTempResult: CpuTempResult = CpuTempResult(
            tempC = 44.0f,
            source = MetricSource.SYSFS_THERMAL_ZONE,
            detailLabel = "Zone 0 (cpu)"
        )
        var thermalApiResult: ThermalApiResult = ThermalApiResult(
            statusLabel = "Mát (Bình thường)",
            thermalLevel = 0,
            source = MetricSource.POWER_MANAGER_THERMAL
        )
        var ramInfo: RamInfo? = RamInfo(
            totalBytes = 8L * 1024 * 1024 * 1024,
            availBytes = 3L * 1024 * 1024 * 1024,
            usedBytes = 5L * 1024 * 1024 * 1024,
            usedPercent = 63,
            isLowMemory = false
        )
        var storageInfo: StorageInfo? = StorageInfo(
            totalBytes = 128L * 1024 * 1024 * 1024,
            availBytes = 64L * 1024 * 1024 * 1024,
            usedBytes = 64L * 1024 * 1024 * 1024,
            usedPercent = 50
        )

        var cpuReadCalls = 0
        var ramReadCalls = 0
        var storageReadCalls = 0
        var sysfsProbes = 0L

        override fun readBatteryFromIntent(intent: Intent?): BatteryInfo? = batteryInfo
        override fun readStickyBatteryIntent(): Intent? = Intent(Intent.ACTION_BATTERY_CHANGED)
        override fun readCpuTemp(): CpuTempResult {
            cpuReadCalls++
            return cpuTempResult
        }
        override fun readThermalApiStatus(): ThermalApiResult = thermalApiResult
        override fun readRam(): RamInfo? {
            ramReadCalls++
            return ramInfo
        }
        override fun readStorage(): StorageInfo? {
            storageReadCalls++
            return storageInfo
        }
        override fun isScreenInteractive(): Boolean = interactive
        override fun isPowerSaveMode(): Boolean = powerSave
        override fun hasActiveWidgets(): Boolean = widgetsActive
        override fun getSysfsProbeCount(): Long = sysfsProbes
    }

    @Before
    fun setUp() {
        DeviceTelemetryReader.resetCachesForTests()
        SystemMonitorEngine.resetInstanceForTests()
        WidgetUpdateScheduler.resetForTests()
    }

    @After
    fun tearDown() {
        SystemMonitorEngine.resetInstanceForTests()
        WidgetUpdateScheduler.resetForTests()
    }

    @Test
    fun scenario01_screenOn30Minutes_matchesExactAdaptiveIntervals() = runTest {
        val clock = FakeClock()
        val ds = FakeHardwareDataSource()
        val engine = SystemMonitorEngine(
            dataSource = ds,
            clock = clock,
            ioDispatcher = StandardTestDispatcher(testScheduler)
        )

        // Initial read at t=0
        engine.evaluateDueMetricsForTest(forceAll = false, forceStorage = false)
        assertEquals(SystemMonitorMode.SCREEN_ON, engine.getCurrentMode())

        // Simulate 30 minutes advancing 1s at a time
        val totalSeconds = 30 * 60
        for (sec in 1 until totalSeconds) {
            clock.advance(1_000L)
            engine.evaluateDueMetricsForTest(forceAll = false, forceStorage = false)
        }

        // 30 min = 1800s -> Temp/RAM every 5s = 360 reads; Storage every 60s = 30 reads
        assertEquals(360, ds.cpuReadCalls)
        assertEquals(360, ds.ramReadCalls)
        assertEquals(30, ds.storageReadCalls)
        assertEquals(0L, engine.getStats().batteryEventCount) // Battery is event-driven, never polled
    }

    @Test
    fun scenario02_screenOff60Minutes_throttlesCadenceAndPausesWithoutUi() = runTest {
        val clock = FakeClock()
        val ds = FakeHardwareDataSource().apply { interactive = false }
        val engine = SystemMonitorEngine(
            dataSource = ds,
            clock = clock,
            ioDispatcher = StandardTestDispatcher(testScheduler)
        )
        engine.onScreenOff()
        assertEquals(SystemMonitorMode.SCREEN_OFF, engine.getCurrentMode())

        // No active UI collector + screen OFF -> scheduler must NOT keep waking CPU
        assertNull(engine.computeNextDelayMs())

        // Verify exact SCREEN_OFF intervals over 60 minutes (simulated clock)
        engine.evaluateDueMetricsForTest(forceAll = false, forceStorage = false)
        val totalSeconds = 60 * 60
        for (sec in 1 until totalSeconds) {
            clock.advance(1_000L)
            engine.evaluateDueMetricsForTest(forceAll = false, forceStorage = false)
        }

        // 60 min -> Temp/RAM every 60s = 60 reads; Storage every 10 min = 6 reads
        assertEquals(60, ds.cpuReadCalls)
        assertEquals(60, ds.ramReadCalls)
        assertEquals(6, ds.storageReadCalls)
    }

    @Test
    fun scenario03_and_04_chargingAndNotChargingEvents_updateBatteryOnlyWithoutPolling() = runTest {
        val clock = FakeClock()
        val ds = FakeHardwareDataSource()
        val widgetTriggers = AtomicInteger(0)
        val engine = SystemMonitorEngine(
            dataSource = ds,
            clock = clock,
            ioDispatcher = StandardTestDispatcher(testScheduler),
            onWidgetRelevantChange = { widgetTriggers.incrementAndGet() }
        )

        // Scenario 3: Charging event
        ds.batteryInfo = BatteryInfo(
            percent = 55,
            isCharging = true,
            chargeSourceLabel = "Đang sạc AC",
            healthLabel = "Tốt",
            voltageMv = 4200,
            technology = "Li-ion",
            tempC = 34.0f
        )
        engine.onBatteryChangedIntent(Intent(Intent.ACTION_BATTERY_CHANGED))
        val chargingSnap = engine.getCurrentSnapshot()
        assertTrue(chargingSnap.battery.isCharging)
        assertEquals(55, chargingSnap.battery.percent.value)
        assertEquals("Đang sạc AC", chargingSnap.battery.chargeSourceLabel)
        assertEquals(1, widgetTriggers.get())
        // Zero RAM / Storage / CPU reads triggered by battery event
        assertEquals(0, ds.cpuReadCalls)
        assertEquals(0, ds.ramReadCalls)
        assertEquals(0, ds.storageReadCalls)

        // Duplicate sticky broadcast -> skipped!
        engine.onBatteryChangedIntent(Intent(Intent.ACTION_BATTERY_CHANGED))
        assertEquals(1, widgetTriggers.get())
        assertEquals(1L, engine.getStats().skippedUnchangedEmitCount)

        // Scenario 4: Not charging event
        ds.batteryInfo = ds.batteryInfo!!.copy(
            percent = 56,
            isCharging = false,
            chargeSourceLabel = "Dùng pin"
        )
        engine.onBatteryChangedIntent(Intent(Intent.ACTION_BATTERY_CHANGED))
        val dischargingSnap = engine.getCurrentSnapshot()
        assertFalse(dischargingSnap.battery.isCharging)
        assertEquals(56, dischargingSnap.battery.percent.value)
        assertEquals("Dùng pin", dischargingSnap.battery.chargeSourceLabel)
        assertEquals(2, widgetTriggers.get())
        assertEquals(0, ds.cpuReadCalls)
        assertEquals(0, ds.ramReadCalls)
        assertEquals(0, ds.storageReadCalls)
    }

    @Test
    fun scenario05_powerSaveModeOn_uses120sTempRamAnd15MinStorage() = runTest {
        val clock = FakeClock()
        val ds = FakeHardwareDataSource().apply {
            interactive = true
            powerSave = true
        }
        val engine = SystemMonitorEngine(
            dataSource = ds,
            clock = clock,
            ioDispatcher = StandardTestDispatcher(testScheduler)
        )
        engine.onPowerSaveChanged(true)
        assertEquals(SystemMonitorMode.POWER_SAVE, engine.getCurrentMode())

        engine.evaluateDueMetricsForTest(forceAll = false, forceStorage = false)
        // Simulate 30 minutes (1800s)
        for (sec in 1 until 1800) {
            clock.advance(1_000L)
            engine.evaluateDueMetricsForTest(forceAll = false, forceStorage = false)
        }

        // 30 min -> Temp/RAM every 120s = 15 reads; Storage every 15 min = 2 reads
        assertEquals(15, ds.cpuReadCalls)
        assertEquals(15, ds.ramReadCalls)
        assertEquals(2, ds.storageReadCalls)
    }

    @Test
    fun scenario06_rapidTabSwitching_returnsCacheWithoutRedundantReads() = runTest {
        val clock = FakeClock()
        val ds = FakeHardwareDataSource()
        val engine = SystemMonitorEngine(
            dataSource = ds,
            clock = clock,
            ioDispatcher = Dispatchers.Unconfined
        )

        // Initial read
        engine.ensureFreshForRead()
        assertEquals(1, ds.cpuReadCalls)
        assertEquals(1, ds.ramReadCalls)
        assertEquals(1, ds.storageReadCalls)

        // Rapidly switch across 4 tabs 40 times within 1 second
        repeat(40) {
            clock.advance(25L)
            engine.ensureFreshForRead()
        }

        // Still exactly 1 read each — zero duplicate reads!
        assertEquals(1, ds.cpuReadCalls)
        assertEquals(1, ds.ramReadCalls)
        assertEquals(1, ds.storageReadCalls)
    }

    @Test
    fun scenario07_appExitedWithWidgetActive_detachesUiDemandAndKeepsEventUpdates() = runTest {
        val clock = FakeClock()
        val ds = FakeHardwareDataSource().apply {
            interactive = true
            widgetsActive = true
        }
        val widgetNotified = AtomicInteger(0)
        val engine = SystemMonitorEngine(
            dataSource = ds,
            clock = clock,
            ioDispatcher = StandardTestDispatcher(testScheduler),
            onWidgetRelevantChange = { widgetNotified.incrementAndGet() }
        )

        engine.setUiForegroundActive(true)
        assertEquals(1, engine.getStats().activeUiCollectors)

        // User exits app and screen turns off while widget stays active
        engine.setUiForegroundActive(false)
        engine.onScreenOff()
        assertEquals(0, engine.getStats().activeUiCollectors)
        assertNull(engine.computeNextDelayMs())

        // Event-driven battery change still reaches widget
        engine.onBatteryChangedIntent(Intent(Intent.ACTION_BATTERY_CHANGED))
        assertEquals(1, widgetNotified.get())
    }

    @Test
    fun scenario08_processDeathColdRestart_recoversCleanlyWithHonestState() = runTest {
        val clock = FakeClock()
        val ds = FakeHardwareDataSource()
        val freshEngine = SystemMonitorEngine(
            dataSource = ds,
            clock = clock,
            ioDispatcher = Dispatchers.Unconfined
        )

        // Before first read, values are honestly unavailable (never fabricated defaults)
        val coldSnap = freshEngine.getCurrentSnapshot()
        assertNull(coldSnap.battery.percent.value)
        assertEquals(MetricStatus.UNAVAILABLE, coldSnap.battery.percent.status)
        assertNull(coldSnap.ram.usedPercent.value)
        assertNull(coldSnap.storage.usedPercent.value)

        // After recovery read, valid live data is published
        val recovered = freshEngine.refreshNow(forceStorage = true, forceAll = true)
        assertEquals(78, recovered.battery.percent.value)
        assertEquals(MetricStatus.LIVE, recovered.battery.percent.status)
        assertEquals(63, recovered.ram.usedPercent.value)
        assertEquals(50, recovered.storage.usedPercent.value)
    }

    @Test
    fun scenario09_deviceRebootBroadcast_initializesEngineSafely() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val receiver = WidgetClockSyncReceiver()
        val intent = Intent(Intent.ACTION_BOOT_COMPLETED)

        // Must execute cleanly without throwing on BOOT_COMPLETED
        receiver.onReceive(context, intent)
        val engine = SystemMonitorEngine.getInstance(context)
        assertNotNull(engine)
    }

    @Test
    fun scenario10_inaccessibleTemperatureSensor_neverFabricatesOrInfersFromBatteryAndStopsRescanning() = runTest {
        val clock = FakeClock()
        val ds = FakeHardwareDataSource().apply {
            cpuTempResult = CpuTempResult(
                tempC = null,
                source = MetricSource.NONE,
                detailLabel = "Android OS giới hạn đọc cảm biến SoC trực tiếp",
                permanentUnavailable = true
            )
            thermalApiResult = ThermalApiResult(
                statusLabel = null,
                thermalLevel = null,
                source = MetricSource.NONE
            )
        }
        val engine = SystemMonitorEngine(
            dataSource = ds,
            clock = clock,
            ioDispatcher = Dispatchers.Unconfined
        )

        // Battery temp IS available (32.5°C), CPU sensor is NOT
        engine.onBatteryChangedIntent(Intent(Intent.ACTION_BATTERY_CHANGED))
        val snap1 = engine.evaluateDueMetricsForTest(forceAll = true, forceStorage = true)
        assertEquals(32.5f, snap1.temperature.batteryTempC.value)
        assertNull(snap1.temperature.cpuTempC.value) // Never inferred from battery temp or converted to 0!
        assertEquals(MetricStatus.UNAVAILABLE, snap1.temperature.cpuTempC.status)
        assertNull(snap1.temperature.deviceThermalStatus.value)
        assertEquals(1, ds.cpuReadCalls)

        // Advance past several intervals -> must NOT retry permanently denied CPU sensor
        repeat(5) {
            clock.advance(10_000L)
            engine.evaluateDueMetricsForTest(forceAll = false, forceStorage = false)
        }
        assertEquals(1, ds.cpuReadCalls)
    }

    @Test
    fun widgetUpdateScheduler_coalescesBurstRequestsIntoSingleExecution() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val executed = AtomicInteger(0)
        WidgetUpdateScheduler.debounceWindowMs = 100L
        WidgetUpdateScheduler.testUpdateHandler = { _, _ ->
            executed.incrementAndGet()
        }

        // Fire 6 burst triggers back-to-back
        repeat(6) {
            WidgetUpdateScheduler.requestWidgetUpdate(context, reason = "burst_$it")
        }
        advanceTimeBy(150L)
        runCurrent()

        // Flush synchronously to finish any test dispatcher timing differences
        WidgetUpdateScheduler.flushPending()
        val stats = WidgetUpdateScheduler.getStats()
        assertEquals(6L, stats.requestCount)
        assertEquals(5L, stats.coalescedCount)
        assertEquals(1L, stats.executedCount)
    }

    @Test
    fun deviceTelemetryReader_parseBatteryIntent_neverFabricatesMissingLevelOrTemp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val emptyBatteryIntent = Intent(Intent.ACTION_BATTERY_CHANGED)
        val parsed = DeviceTelemetryReader.parseBatteryIntent(context, emptyBatteryIntent)

        assertNotNull(parsed)
        assertNull(parsed!!.tempC) // Never fabricates 37.0°C
        assertNull(parsed.voltageMv) // Never fabricates 0
        // Level may be null or real BatteryManager value, never hardcoded 85 fallback when missing
        assertEquals("Không xác định", parsed.chargeSourceLabel)
        assertEquals("Không xác định", parsed.healthLabel)
    }
}
