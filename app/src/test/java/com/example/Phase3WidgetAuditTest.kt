package com.example

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import androidx.test.core.app.ApplicationProvider
import com.example.data.DeviceTelemetryReader
import com.example.data.HudPreferencesRepository
import com.example.graphics.ConditionalRenderingEngine
import com.example.model.CityOption
import com.example.model.FullWeatherBundle
import com.example.model.HudTelemetryState
import com.example.model.WeatherDataSource
import com.example.model.WidgetCustomizationConfig
import com.example.system.BatteryInfo
import com.example.system.CpuTempResult
import com.example.system.MetricSource
import com.example.system.RamInfo
import com.example.system.StorageInfo
import com.example.system.SystemClockProvider
import com.example.system.SystemHardwareDataSource
import com.example.system.SystemMonitorEngine
import com.example.system.ThermalApiResult
import com.example.widget.SystemHudWidgetProvider
import com.example.widget.WidgetCoordinator
import com.example.widget.WidgetUpdateScheduler
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase3WidgetAuditTest {

    @get:org.junit.Rule
    val workManagerRule = WorkManagerTestRule()

    private class FakeClock(
        var elapsedMs: Long = 10_000L,
        var wallMs: Long = 1_765_000_020_000L
    ) : SystemClockProvider {
        override fun elapsedRealtimeMs(): Long = elapsedMs
        override fun wallTimeMs(): Long = wallMs
    }

    private class ColdStartBatteryOnlySource : SystemHardwareDataSource {
        var batteryInfo: BatteryInfo? = BatteryInfo(
            percent = 77,
            isCharging = false,
            chargeSourceLabel = "Dùng pin",
            healthLabel = "Tốt",
            voltageMv = 4100,
            technology = "Li-ion",
            tempC = 31.5f
        )
        var ramInfo: RamInfo? = RamInfo(
            totalBytes = 12L * 1024 * 1024 * 1024,
            availBytes = 5_400L * 1024 * 1024,
            usedBytes = 6_888L * 1024 * 1024,
            usedPercent = 56,
            isLowMemory = false
        )
        var storageInfo: StorageInfo? = StorageInfo(
            totalBytes = 256L * 1024 * 1024 * 1024,
            availBytes = 150L * 1024 * 1024 * 1024,
            usedBytes = 106L * 1024 * 1024 * 1024,
            usedPercent = 41
        )
        override fun readBatteryFromIntent(intent: Intent?): BatteryInfo? = batteryInfo
        override fun readStickyBatteryIntent(): Intent? = Intent(Intent.ACTION_BATTERY_CHANGED)
        override fun readCpuTemp(): CpuTempResult = CpuTempResult(40f, MetricSource.SYSFS_THERMAL_ZONE, "Zone 0")
        override fun readThermalApiStatus(): ThermalApiResult = ThermalApiResult("Mát", 0, MetricSource.POWER_MANAGER_THERMAL)
        override fun readRam(): RamInfo? = ramInfo
        override fun readStorage(): StorageInfo? = storageInfo
        override fun isScreenInteractive(): Boolean = true
        override fun isPowerSaveMode(): Boolean = false
        override fun hasActiveWidgets(): Boolean = true
        override fun getSysfsProbeCount(): Long = 0L
    }

    @Before
    fun setUp() {
        DeviceTelemetryReader.resetCachesForTests()
        SystemMonitorEngine.resetInstanceForTests()
        HudPreferencesRepository.clearInMemoryCachesForTests()
        ConditionalRenderingEngine.resetForTests()
        WidgetUpdateScheduler.resetForTests()
        SystemHudWidgetProvider.host.resetForTests()
    }

    @After
    fun tearDown() {
        SystemHudWidgetProvider.host.resetForTests()
        SystemMonitorEngine.resetInstanceForTests()
        HudPreferencesRepository.clearInMemoryCachesForTests()
        ConditionalRenderingEngine.resetForTests()
        WidgetUpdateScheduler.resetForTests()
    }

    private fun sampleState(
        hour: String = "10",
        minute: String = "15",
        location: String = "Đà Lạt",
        use24Hour: Boolean = false,
        tempC: Int = 21,
        condition: String = "Se lạnh"
    ): HudTelemetryState = HudTelemetryState(
        hourText = hour,
        minuteText = minute,
        use24Hour = use24Hour,
        gregorianDateText = "Thứ Ba, 23 tháng 12",
        lunarDateText = "Âm lịch 14 tháng 11",
        locationName = location,
        currentTempC = tempC,
        highTempC = 24,
        lowTempC = 16,
        weatherCode = 2,
        isDay = true,
        weatherConditionLabel = condition,
        batteryPercent = 80,
        batteryTempC = 32f,
        ramUsedPercent = 50,
        ramUsedGb = 6f,
        ramTotalGb = 12f,
        storageUsedPercent = 40,
        storageUsedGb = 100f,
        storageTotalGb = 256f,
        customization = WidgetCustomizationConfig(showSeconds = false)
    )

    @Test
    fun v4_onUpdateAsync_neverRendersOnMainThread_andUsesSavedSettingsAndCachedWeather() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = HudPreferencesRepository(context)
        val now = System.currentTimeMillis()
        val daLat = CityOption("Đà Lạt", "Lâm Đồng", "Việt Nam", 11.9404, 108.4583)
        repo.saveCity(daLat)
        repo.setUse24Hour(false)
        repo.saveWeatherBundleCache(
            bundle = FullWeatherBundle(
                currentTempC = 21,
                highTempC = 24,
                lowTempC = 16,
                weatherCode = 2,
                isDay = true,
                conditionLabel = "Se lạnh",
                source = WeatherDataSource.MET_NORWAY_PRIMARY,
                latitude = daLat.latitude,
                longitude = daLat.longitude,
                validAtMillis = now - 5L * 60_000L,
                fetchedAtMillis = now - 2L * 60_000L
            ),
            targetLatitude = daLat.latitude,
            targetLongitude = daLat.longitude
        )

        val mainThreadName = Thread.currentThread().name
        val renderThreads = CopyOnWriteArrayList<String>()
        val dispatched = CopyOnWriteArrayList<RemoteViews>()
        val finishLatch = CountDownLatch(1)

        val host = SystemHudWidgetProvider.host
        host.onRenderThreadForTests = { renderThreads.add(it) }
        host.widgetDispatcherForTests = { _, views -> dispatched.add(views) }

        val manager = AppWidgetManager.getInstance(context)
        host.onUpdateAsync(context, manager, intArrayOf(101)) {
            finishLatch.countDown()
        }

        // Immediately upon returning from main-thread callback: ZERO bitmap renders performed on main thread
        assertTrue(
            "Expected no bitmap render synchronously on main thread, got: $renderThreads",
            renderThreads.isEmpty()
        )
        assertTrue(finishLatch.await(10, TimeUnit.SECONDS))
        assertTrue("Expected off-main bitmap render to occur", renderThreads.isNotEmpty())
        assertFalse(
            "Bitmap render must not run on main thread ($mainThreadName), ran on: $renderThreads",
            renderThreads.contains(mainThreadName)
        )
        assertTrue("Expected non-blank RemoteViews dispatched", dispatched.isNotEmpty())

        val firstSnap = host.lastRenderedSnapshotForTests
        assertNotNull(firstSnap)
        assertFalse("First draw must respect saved use24Hour=false", firstSnap!!.use24Hour)
        assertTrue(
            "First draw must use saved city Đà Lạt, got: ${firstSnap.dateAndLocationKey}",
            firstSnap.dateAndLocationKey.contains("Đà Lạt")
        )
        assertEquals(21, firstSnap.currentTempC)
        assertTrue(
            "First draw must use cached weather condition, got: ${firstSnap.weatherConditionKey}",
            firstSnap.weatherConditionKey.contains("Se lạnh")
        )
    }

    @Test
    fun v4_onUpdateAsync_whenBackgroundLoadFails_pushesNonBlankFallbackOffMainThread() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val mainThreadName = Thread.currentThread().name
        val renderThreads = CopyOnWriteArrayList<String>()
        val fallbackDispatched = AtomicInteger(0)
        val finishLatch = CountDownLatch(1)

        val host = SystemHudWidgetProvider.host
        host.stateLoaderForTests = { _, _, _ ->
            throw IllegalStateException("Simulated DataStore failure")
        }
        host.onRenderThreadForTests = { renderThreads.add(it) }
        host.widgetDispatcherForTests = { _, _ -> fallbackDispatched.incrementAndGet() }

        val manager = AppWidgetManager.getInstance(context)
        host.onUpdateAsync(context, manager, intArrayOf(202)) {
            finishLatch.countDown()
        }

        assertTrue("No main-thread render during onUpdateAsync", renderThreads.isEmpty())
        assertTrue(finishLatch.await(10, TimeUnit.SECONDS))
        assertTrue("Fallback must push RemoteViews so widget is not blank", fallbackDispatched.get() >= 1)
        assertFalse(
            "Fallback render must also run off main thread",
            renderThreads.contains(mainThreadName)
        )
    }

    @Test
    fun v6_timeTimezoneDateBroadcasts_coalesceIntoSingleForcedRedrawInSameMinute() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val executed = AtomicInteger(0)
        val lastFull = AtomicBoolean(false)
        WidgetUpdateScheduler.debounceWindowMs = 100L
        WidgetUpdateScheduler.testUpdateHandler = { full, _ ->
            executed.incrementAndGet()
            lastFull.set(full)
        }

        // Burst of TIME_SET + TIMEZONE_CHANGED + DATE_CHANGED arriving together
        WidgetUpdateScheduler.requestClockSync(context, reason = "time_changed", forceRender = true)
        WidgetUpdateScheduler.requestClockSync(context, reason = "timezone_changed", forceRender = true)
        WidgetUpdateScheduler.requestClockSync(context, reason = "date_changed", forceRender = true)
        advanceTimeBy(150L)
        runCurrent()
        WidgetUpdateScheduler.flushPending()

        assertEquals(1, executed.get())
        assertFalse(lastFull.get())
        assertEquals(2L, WidgetUpdateScheduler.getStats().coalescedCount)
        assertTrue(WidgetUpdateScheduler.lastExecutedForceRenderForTests)
    }

    @Test
    fun v6_forceRenderClockSync_bypassesSameMinuteGuardAndRendersOnce() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val manager = AppWidgetManager.getInstance(context)
        val shadowManager = Shadows.shadowOf(manager)
        val initialBroadcastLatch = CountDownLatch(1)
        val dispatchCount = AtomicInteger(0)
        val host = SystemHudWidgetProvider.host
        host.stateLoaderForTests = { _, _, _ -> sampleState(hour = "10", minute = "15") }
        host.widgetDispatcherForTests = { _, _ ->
            dispatchCount.incrementAndGet()
            initialBroadcastLatch.countDown()
        }

        val widgetId = shadowManager.createWidget(SystemHudWidgetProvider::class.java, R.layout.widget_system_hud)
        assertTrue(widgetId > 0)
        // Drain any asynchronous onUpdate triggered by shadowManager.createWidget
        initialBroadcastLatch.await(2, TimeUnit.SECONDS)

        val initial = sampleState(hour = "10", minute = "15")
        host.updateAllWidgets(context, preloadedState = initial)
        val pushesAfterInitial = dispatchCount.get()
        assertTrue(pushesAfterInitial >= 1)

        // Normal clock sync in the SAME epoch minute must be skipped
        host.syncClockOnly(context, preloadedState = initial.copy(hourText = "11"), forceRender = false)
        assertEquals(pushesAfterInitial, dispatchCount.get())

        // Forced clock sync (TIME_SET / TIMEZONE_CHANGED / DATE_CHANGED) in the SAME epoch minute MUST render once
        host.syncClockOnly(context, preloadedState = initial.copy(hourText = "11"), forceRender = true)
        assertEquals(pushesAfterInitial + 1, dispatchCount.get())
    }

    @Test
    fun r2_slowNetworkFetch_doesNotHoldUpdateMutexOrBlockClockSync() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val manager = AppWidgetManager.getInstance(context)
        val shadowManager = Shadows.shadowOf(manager)
        val networkStarted = CompletableDeferred<Unit>()
        val allowNetworkFinish = CompletableDeferred<Unit>()
        val clockDispatched = CompletableDeferred<String>()
        val host = SystemHudWidgetProvider.host
        host.widgetDispatcherForTests = { _, _ -> }
        host.stateLoaderForTests = { _, _, allowNetwork ->
            if (allowNetwork) {
                networkStarted.complete(Unit)
                allowNetworkFinish.await()
                sampleState(hour = "10", minute = "16", tempC = 29, condition = "Nắng")
            } else {
                sampleState(hour = "10", minute = "15")
            }
        }

        val widgetId = shadowManager.createWidget(SystemHudWidgetProvider::class.java, R.layout.widget_system_hud)
        assertTrue(widgetId > 0)

        // Start a slow network refresh
        val networkJob = async(Dispatchers.Default) {
            host.updateAllWidgets(
                context = context,
                forceWeatherRefresh = true,
                allowNetworkWeatherFetch = true
            )
        }
        withTimeout(5_000L) { networkStarted.await() }

        // While the network fetch is suspended, a clock sync MUST complete without waiting for it!
        val clockDone = withTimeout(5_000L) {
            host.syncClockOnly(
                context = context,
                preloadedState = sampleState(hour = "10", minute = "16"),
                forceRender = true,
                widgetDispatcher = { _, _ -> clockDispatched.complete("done") }
            )
            clockDispatched.await()
        }
        assertEquals("done", clockDone)
        assertTrue("Network job should still be blocked on deferred", networkJob.isActive)

        allowNetworkFinish.complete(Unit)
        withTimeout(5_000L) { networkJob.await() }
    }

    @Test
    fun r3_coldStartBatteryBeforeRam_ensuresValidBatteryAndRamValues() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val clock = FakeClock()
        val ds = ColdStartBatteryOnlySource()
        val engine = SystemMonitorEngine(
            dataSource = ds,
            clock = clock,
            ioDispatcher = StandardTestDispatcher(testScheduler)
        )

        // Simulate cold-start race: sticky battery arrived (snapshotUpdatedAtMs > 0), RAM not read yet
        engine.onBatteryChangedIntent(Intent(Intent.ACTION_BATTERY_CHANGED))
        val midColdSnap = engine.getCurrentSnapshot()
        assertTrue(midColdSnap.snapshotUpdatedAtMs > 0L)
        assertTrue(midColdSnap.battery.percent.isAvailable)
        assertFalse(midColdSnap.ram.usedPercent.isAvailable)

        // Running refreshForClockTick populates RAM, storage, and keeps valid battery
        val recovered = engine.refreshForClockTick()
        HudPreferencesRepository.recordTelemetrySnapshot(SystemMonitorEngine.toLegacySnapshot(recovered))
        val state = HudPreferencesRepository(context).buildClockOnlyState(nowMillis = clock.wallMs)

        assertTrue(state.batteryAvailable)
        assertEquals(77, state.batteryPercent)
        assertTrue(state.ramAvailable)
        assertEquals(56, state.ramUsedPercent)
        assertTrue(state.storageAvailable)
        assertEquals(41, state.storageUsedPercent)
    }

    @Test
    fun v6_receiverRoutesTimeTimezoneDate_withForceRenderEnabled() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val manager = AppWidgetManager.getInstance(context)
        val shadowManager = Shadows.shadowOf(manager)
        shadowManager.createWidget(SystemHudWidgetProvider::class.java, R.layout.widget_system_hud)

        val component = ComponentName(context, SystemHudWidgetProvider::class.java)
        assertTrue(manager.getAppWidgetIds(component).isNotEmpty())

        val executed = AtomicInteger(0)
        WidgetUpdateScheduler.debounceWindowMs = 60L
        WidgetUpdateScheduler.testUpdateHandler = { _, _ -> executed.incrementAndGet() }

        val receiver = com.example.widget.WidgetClockSyncReceiver()
        receiver.onReceive(context, Intent(Intent.ACTION_TIME_CHANGED))
        receiver.onReceive(context, Intent(Intent.ACTION_TIMEZONE_CHANGED))
        receiver.onReceive(context, Intent(Intent.ACTION_DATE_CHANGED))

        // Give the debounced coroutine time to finish
        val deadline = System.currentTimeMillis() + 5_000L
        while (executed.get() < 1 && System.currentTimeMillis() < deadline) {
            Thread.sleep(25L)
        }
        assertEquals(1, executed.get())
        assertTrue(WidgetUpdateScheduler.lastExecutedForceRenderForTests)
    }
}
