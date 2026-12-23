package com.example.system

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import com.example.data.DeviceTelemetryReader
import com.example.data.DeviceTelemetrySnapshot
import com.example.widget.WidgetScheduleManager
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * Abstraction for platform hardware reads so JVM/Robolectric tests can verify
 * all adaptive polling, error-handling, and sensor-unavailable scenarios deterministically.
 */
interface SystemHardwareDataSource {
    fun readBatteryFromIntent(intent: Intent?): BatteryInfo?
    fun readStickyBatteryIntent(): Intent?
    fun readCpuTemp(): CpuTempResult
    fun readThermalApiStatus(): ThermalApiResult
    fun readRam(): RamInfo?
    fun readStorage(): StorageInfo?
    fun isScreenInteractive(): Boolean
    fun isPowerSaveMode(): Boolean
    fun hasActiveWidgets(): Boolean
    fun getSysfsProbeCount(): Long
}

class AndroidSystemHardwareDataSource(
    context: Context
) : SystemHardwareDataSource {
    private val appContext = context.applicationContext

    override fun readBatteryFromIntent(intent: Intent?): BatteryInfo? =
        DeviceTelemetryReader.parseBatteryIntent(appContext, intent)

    override fun readStickyBatteryIntent(): Intent? =
        runCatching {
            appContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        }.getOrNull()

    override fun readCpuTemp(): CpuTempResult =
        DeviceTelemetryReader.readCpuTempCached(appContext)

    override fun readThermalApiStatus(): ThermalApiResult =
        DeviceTelemetryReader.readThermalApiStatus(appContext)

    override fun readRam(): RamInfo? =
        DeviceTelemetryReader.readRamInfo(appContext)

    override fun readStorage(): StorageInfo? =
        DeviceTelemetryReader.readStorageStats()

    override fun isScreenInteractive(): Boolean {
        val pm = appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return true
        return pm.isInteractive
    }

    override fun isPowerSaveMode(): Boolean {
        val pm = appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return false
        return pm.isPowerSaveMode
    }

    override fun hasActiveWidgets(): Boolean =
        WidgetScheduleManager.hasAnyInstalledWidgets(appContext)

    override fun getSysfsProbeCount(): Long =
        DeviceTelemetryReader.getSysfsProbeCount()
}

private object DefaultSystemClockProvider : SystemClockProvider {
    override fun elapsedRealtimeMs(): Long = SystemClock.elapsedRealtime()
    override fun wallTimeMs(): Long = System.currentTimeMillis()
}

/**
 * Single unified, ultra-low-power, event-driven + adaptive polling SystemMonitorEngine.
 *
 * Manages all 4 resource categories in one coordinated engine:
 * - Battery: event-driven via a single ACTION_BATTERY_CHANGED BroadcastReceiver (zero continuous polling).
 * - Temperature: keeps battery temp, CPU/SoC temp, and PowerManager thermal status strictly separated;
 *   never infers CPU temp from battery temp; never rescans denied sysfs nodes.
 * - RAM: ActivityManager.MemoryInfo read at most once per due cycle.
 * - Storage: StatFs read only when due or explicitly refreshed.
 *
 * Adaptive intervals:
 * - Screen ON:      Battery=Event, Temp=5s,   RAM=5s,   Storage=60s
 * - Screen OFF:     Battery=Event, Temp=60s,  RAM=60s,  Storage=10 min
 * - Power Save ON:  Battery=Event, Temp=120s, RAM=120s, Storage=15 min
 *
 * Zero WakeLocks, zero ForegroundService, zero while(true) busy loops, zero Thread.sleep,
 * zero main-thread hardware I/O.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SystemMonitorEngine(
    private val context: Context? = null,
    private val dataSource: SystemHardwareDataSource,
    private val clock: SystemClockProvider = DefaultSystemClockProvider,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO.limitedParallelism(1),
    private val onWidgetRelevantChange: ((SystemTelemetrySnapshot) -> Unit)? = null
) {
    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private val readMutex = Mutex()
    private val schedulerLock = Any()

    private val _telemetryFlow = MutableStateFlow(SystemTelemetrySnapshot())
    val telemetryFlow: StateFlow<SystemTelemetrySnapshot> = _telemetryFlow.asStateFlow()

    private val started = AtomicBoolean(false)
    private val batteryReceiverRegistered = AtomicBoolean(false)
    private val activeUiCollectors = AtomicInteger(0)

    private var schedulerJob: Job? = null

    @Volatile
    private var isScreenInteractive: Boolean = true

    @Volatile
    private var isPowerSaveMode: Boolean = false

    @Volatile
    private var lastTempReadElapsedMs: Long = Long.MIN_VALUE / 2

    @Volatile
    private var lastRamReadElapsedMs: Long = Long.MIN_VALUE / 2

    @Volatile
    private var lastStorageReadElapsedMs: Long = Long.MIN_VALUE / 2

    @Volatile
    private var cpuSensorPermanentlyUnavailable: Boolean = false

    // Lightweight counters for telemetry diagnostics & automated verification
    private val batteryEventCount = AtomicLong(0L)
    private val batteryChangedEmitCount = AtomicLong(0L)
    private val tempReadCount = AtomicLong(0L)
    private val ramReadCount = AtomicLong(0L)
    private val storageReadCount = AtomicLong(0L)
    private val batchReadCount = AtomicLong(0L)
    private val sensorErrorCount = AtomicLong(0L)
    private val skippedUnchangedEmitCount = AtomicLong(0L)
    private val lastBatchLatencyMs = AtomicLong(0L)
    private val lastBatchReadElapsedMs = AtomicLong(0L)

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_BATTERY_CHANGED) {
                onBatteryChangedIntent(intent)
            }
        }
    }

    fun start() {
        if (!started.compareAndSet(false, true)) return
        isScreenInteractive = runCatching { dataSource.isScreenInteractive() }.getOrDefault(true)
        isPowerSaveMode = runCatching { dataSource.isPowerSaveMode() }.getOrDefault(false)
        registerBatteryReceiverOnce()
        // Trigger initial async read off the main thread
        scope.launch {
            refreshDueMetricsInternal(forceAll = true, forceStorage = true, notifyWidget = false)
            rescheduleNextTick()
        }
    }

    fun stop() {
        if (!started.compareAndSet(true, false)) return
        synchronized(schedulerLock) {
            schedulerJob?.cancel()
            schedulerJob = null
        }
        unregisterBatteryReceiverIfNeeded()
    }

    fun getCurrentSnapshot(): SystemTelemetrySnapshot = _telemetryFlow.value

    fun getCurrentMode(): SystemMonitorMode = resolveMode(isScreenInteractive, isPowerSaveMode)

    fun getActiveIntervals(): PollingIntervals = PollingIntervals.forMode(getCurrentMode())

    fun getStats(): SystemMonitorStats = SystemMonitorStats(
        batteryEventCount = batteryEventCount.get(),
        batteryChangedEmitCount = batteryChangedEmitCount.get(),
        tempReadCount = tempReadCount.get(),
        ramReadCount = ramReadCount.get(),
        storageReadCount = storageReadCount.get(),
        batchReadCount = batchReadCount.get(),
        sysfsProbeCount = dataSource.getSysfsProbeCount(),
        sensorErrorCount = sensorErrorCount.get(),
        skippedUnchangedEmitCount = skippedUnchangedEmitCount.get(),
        lastBatchLatencyMs = lastBatchLatencyMs.get(),
        lastBatchReadElapsedMs = lastBatchReadElapsedMs.get(),
        activeUiCollectors = activeUiCollectors.get(),
        mode = getCurrentMode()
    )

    fun setUiForegroundActive(active: Boolean) {
        val count = if (active) {
            activeUiCollectors.incrementAndGet()
        } else {
            activeUiCollectors.updateAndGet { (it - 1).coerceAtLeast(0) }
        }
        if (active && count == 1) {
            isScreenInteractive = runCatching { dataSource.isScreenInteractive() }.getOrDefault(true)
            isPowerSaveMode = runCatching { dataSource.isPowerSaveMode() }.getOrDefault(false)
            scope.launch {
                refreshDueMetricsInternal(forceAll = false, forceStorage = false, notifyWidget = false)
                rescheduleNextTick()
            }
        } else if (!active && count == 0) {
            rescheduleNextTick()
        }
    }

    fun onAppResume() {
        isScreenInteractive = runCatching { dataSource.isScreenInteractive() }.getOrDefault(true)
        isPowerSaveMode = runCatching { dataSource.isPowerSaveMode() }.getOrDefault(false)
        scope.launch {
            refreshBatteryStickyIfNeeded()
            refreshDueMetricsInternal(forceAll = false, forceStorage = false, notifyWidget = false)
            rescheduleNextTick()
        }
    }

    fun onScreenOff() {
        isScreenInteractive = false
        synchronized(schedulerLock) {
            schedulerJob?.cancel()
            schedulerJob = null
        }
        val prev = _telemetryFlow.value
        val nextMode = resolveMode(isScreenInteractive = false, isPowerSaveMode = isPowerSaveMode)
        if (prev.mode != nextMode || prev.isScreenInteractive) {
            _telemetryFlow.value = prev.copy(mode = nextMode, isScreenInteractive = false)
        }
        // Only keep low-frequency background cadence if widgets exist or a collector is active
        rescheduleNextTick()
    }

    fun onScreenOn() {
        isScreenInteractive = true
        isPowerSaveMode = runCatching { dataSource.isPowerSaveMode() }.getOrDefault(false)
        scope.launch {
            refreshBatteryStickyIfNeeded()
            refreshDueMetricsInternal(forceAll = false, forceStorage = false, notifyWidget = false)
            rescheduleNextTick()
        }
    }

    fun onPowerSaveChanged(enabled: Boolean) {
        val changed = isPowerSaveMode != enabled
        isPowerSaveMode = enabled
        val nextMode = resolveMode(isScreenInteractive, enabled)
        val prev = _telemetryFlow.value
        if (prev.mode != nextMode || prev.isPowerSaveMode != enabled) {
            _telemetryFlow.value = prev.copy(mode = nextMode, isPowerSaveMode = enabled)
        }
        if (changed) {
            rescheduleNextTick()
        }
    }

    fun onBatteryChangedIntent(intent: Intent?) {
        if (intent == null) return
        batteryEventCount.incrementAndGet()
        val info = runCatching { dataSource.readBatteryFromIntent(intent) }
            .onFailure { sensorErrorCount.incrementAndGet() }
            .getOrNull() ?: return
        applyBatteryInfo(info, notifyWidget = true)
    }

    /**
     * One-shot check of the sticky battery broadcast (used on resume/power connect/boot recovery),
     * never called on a continuous polling loop.
     */
    fun refreshBatteryStickyIfNeeded() {
        refreshBatteryStickyInternal(notifyWidget = true)
    }

    private fun refreshBatteryStickyInternal(notifyWidget: Boolean) {
        val sticky = runCatching { dataSource.readStickyBatteryIntent() }.getOrNull() ?: return
        batteryEventCount.incrementAndGet()
        val info = runCatching { dataSource.readBatteryFromIntent(sticky) }
            .onFailure { sensorErrorCount.incrementAndGet() }
            .getOrNull() ?: return
        applyBatteryInfo(info, notifyWidget = notifyWidget)
    }

    /**
     * Reads fresh battery (from sticky broadcast) and any due/uninitialized metrics once
     * for a widget minute clock tick, without emitting a separate widget update callback.
     */
    suspend fun refreshForClockTick(): SystemTelemetrySnapshot = withContext(ioDispatcher) {
        refreshBatteryStickyInternal(notifyWidget = false)
        refreshDueMetricsInternal(
            forceAll = false,
            forceStorage = false,
            notifyWidget = false
        )
    }

    suspend fun refreshDueMetricsNow(
        forceAll: Boolean = false,
        forceStorage: Boolean = false,
        notifyWidget: Boolean = false
    ): SystemTelemetrySnapshot = withContext(ioDispatcher) {
        if (forceAll || !_telemetryFlow.value.battery.percent.isAvailable) {
            refreshBatteryStickyIfNeeded()
        }
        refreshDueMetricsInternal(
            forceAll = forceAll,
            forceStorage = forceStorage,
            notifyWidget = notifyWidget
        )
    }

    suspend fun refreshNow(
        forceStorage: Boolean = true,
        forceAll: Boolean = true
    ): SystemTelemetrySnapshot = refreshDueMetricsNow(
        forceAll = forceAll,
        forceStorage = forceStorage,
        notifyWidget = true
    )

    /**
     * Checks cache timestamps without doing I/O when all metrics are fresh.
     * Used on tab switches and lightweight reads.
     */
    suspend fun ensureFreshForRead(): SystemTelemetrySnapshot = withContext(ioDispatcher) {
        refreshDueMetricsInternal(forceAll = false, forceStorage = false, notifyWidget = false)
    }

    /**
     * Deterministic simulated-clock tick helper for unit testing long durations
     * (e.g. 30 min Screen ON, 60 min Screen OFF, Power Save) without sleeping.
     */
    internal suspend fun evaluateDueMetricsForTest(
        forceAll: Boolean = false,
        forceStorage: Boolean = false,
        notifyWidget: Boolean = false
    ): SystemTelemetrySnapshot {
        return refreshDueMetricsInternal(
            forceAll = forceAll,
            forceStorage = forceStorage,
            notifyWidget = notifyWidget
        )
    }

    internal fun computeNextDelayMs(nowElapsedMs: Long = clock.elapsedRealtimeMs()): Long? {
        val hasUi = activeUiCollectors.get() > 0
        // Stop periodic polling whenever no in-app UI collector is active (even if widgets exist).
        // Widgets pull fresh telemetry once per minute tick and receive battery %/charging via broadcast.
        if (!hasUi || !isScreenInteractive) return null

        val intervals = getActiveIntervals()
        val tempWait = (intervals.tempMs - elapsedSince(nowElapsedMs, lastTempReadElapsedMs)).coerceAtLeast(0L)
        val ramWait = (intervals.ramMs - elapsedSince(nowElapsedMs, lastRamReadElapsedMs)).coerceAtLeast(0L)
        val storageWait = (intervals.storageMs - elapsedSince(nowElapsedMs, lastStorageReadElapsedMs)).coerceAtLeast(0L)
        return minOf(tempWait, ramWait, storageWait).coerceAtLeast(1_000L)
    }

    private fun rescheduleNextTick() {
        synchronized(schedulerLock) {
            schedulerJob?.cancel()
            schedulerJob = null
            if (!started.get()) return
            val delayMs = computeNextDelayMs() ?: return
            schedulerJob = scope.launch {
                delay(delayMs)
                if (!isActive || !started.get()) return@launch
                refreshDueMetricsInternal(
                    forceAll = false,
                    forceStorage = false,
                    notifyWidget = false
                )
                rescheduleNextTick()
            }
        }
    }

    private fun registerBatteryReceiverOnce() {
        val appCtx = context?.applicationContext ?: return
        if (!batteryReceiverRegistered.compareAndSet(false, true)) return
        val filter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        val sticky = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                appCtx.registerReceiver(batteryReceiver, filter, Context.RECEIVER_EXPORTED)
            } else {
                @Suppress("DEPRECATION")
                appCtx.registerReceiver(batteryReceiver, filter)
            }
        }.getOrNull()
        if (sticky != null) {
            onBatteryChangedIntent(sticky)
        }
    }

    private fun unregisterBatteryReceiverIfNeeded() {
        val appCtx = context?.applicationContext ?: return
        if (!batteryReceiverRegistered.compareAndSet(true, false)) return
        runCatching { appCtx.unregisterReceiver(batteryReceiver) }
    }

    private fun applyBatteryInfo(info: BatteryInfo, notifyWidget: Boolean) {
        val nowWall = clock.wallTimeMs()
        val previous = _telemetryFlow.value
        val prevBat = previous.battery

        val nextPercent = if (info.percent != null) {
            MetricReading(
                value = info.percent,
                lastUpdatedMs = nowWall,
                source = MetricSource.BATTERY_BROADCAST,
                status = MetricStatus.LIVE,
                isStale = false
            )
        } else {
            prevBat.percent.markStale()
        }

        val nextVoltage = if (info.voltageMv != null && info.voltageMv > 0) {
            MetricReading(
                value = info.voltageMv,
                lastUpdatedMs = nowWall,
                source = MetricSource.BATTERY_BROADCAST,
                status = MetricStatus.LIVE,
                isStale = false
            )
        } else {
            prevBat.voltageMv.markStale()
        }

        val nextBatTemp = if (info.tempC != null) {
            MetricReading(
                value = info.tempC,
                lastUpdatedMs = nowWall,
                source = MetricSource.BATTERY_BROADCAST,
                status = MetricStatus.LIVE,
                isStale = false
            )
        } else {
            prevBat.tempC.markStale()
        }

        val nextBattery = BatteryMetrics(
            percent = nextPercent,
            isCharging = info.isCharging,
            chargeSourceLabel = info.chargeSourceLabel,
            healthLabel = info.healthLabel,
            voltageMv = nextVoltage,
            technology = info.technology?.takeIf { it.isNotBlank() } ?: prevBat.technology,
            tempC = nextBatTemp
        )

        val nextTemperature = previous.temperature.copy(batteryTempC = nextBatTemp)
        val batteryChanged = nextBattery.hasAnyChangeFrom(prevBat) ||
            nextTemperature.batteryTempC.value != previous.temperature.batteryTempC.value ||
            nextTemperature.batteryTempC.status != previous.temperature.batteryTempC.status

        if (!batteryChanged) {
            skippedUnchangedEmitCount.incrementAndGet()
            return
        }

        val updated = previous.copy(
            battery = nextBattery,
            temperature = nextTemperature,
            snapshotUpdatedAtMs = nowWall
        )
        _telemetryFlow.value = updated
        batteryChangedEmitCount.incrementAndGet()

        if (notifyWidget && updated.hasDisplayedWidgetChangeFrom(previous)) {
            onWidgetRelevantChange?.invoke(updated)
        }
    }

    private suspend fun refreshDueMetricsInternal(
        forceAll: Boolean,
        forceStorage: Boolean,
        notifyWidget: Boolean
    ): SystemTelemetrySnapshot = readMutex.withLock {
        val startElapsed = clock.elapsedRealtimeMs()
        val nowWall = clock.wallTimeMs()
        val intervals = getActiveIntervals()
        val mode = getCurrentMode()
        val hasWidgets = runCatching { dataSource.hasActiveWidgets() }.getOrDefault(false)

        val tempDue = forceAll || elapsedSince(startElapsed, lastTempReadElapsedMs) >= intervals.tempMs
        val ramDue = forceAll || elapsedSince(startElapsed, lastRamReadElapsedMs) >= intervals.ramMs
        val storageDue = forceAll || forceStorage ||
            elapsedSince(startElapsed, lastStorageReadElapsedMs) >= intervals.storageMs

        val previous = _telemetryFlow.value
        if (!tempDue && !ramDue && !storageDue) {
            return@withLock previous
        }

        batchReadCount.incrementAndGet()
        var nextTemp = previous.temperature
        var nextRam = previous.ram
        var nextStorage = previous.storage

        if (tempDue) {
            lastTempReadElapsedMs = startElapsed
            tempReadCount.incrementAndGet()

            val nextCpuReading: MetricReading<Float>
            val nextCpuDetail: String
            if (cpuSensorPermanentlyUnavailable) {
                nextCpuReading = previous.temperature.cpuTempC.markStale()
                nextCpuDetail = previous.temperature.cpuSensorDetail
            } else {
                val cpuResult = runCatching { dataSource.readCpuTemp() }
                    .onFailure { sensorErrorCount.incrementAndGet() }
                    .getOrNull()

                if (cpuResult == null) {
                    sensorErrorCount.incrementAndGet()
                    nextCpuReading = previous.temperature.cpuTempC.markStale()
                    nextCpuDetail = previous.temperature.cpuSensorDetail
                } else if (cpuResult.tempC != null) {
                    nextCpuReading = MetricReading(
                        value = cpuResult.tempC,
                        lastUpdatedMs = nowWall,
                        source = cpuResult.source,
                        status = MetricStatus.LIVE,
                        isStale = false
                    )
                    nextCpuDetail = cpuResult.detailLabel
                } else {
                    if (cpuResult.permanentUnavailable) {
                        cpuSensorPermanentlyUnavailable = true
                    }
                    if (cpuResult.readFailed) {
                        sensorErrorCount.incrementAndGet()
                    }
                    nextCpuReading = previous.temperature.cpuTempC.markStale()
                    nextCpuDetail = cpuResult.detailLabel
                }
            }

            val thermalResult = runCatching { dataSource.readThermalApiStatus() }
                .onFailure { sensorErrorCount.incrementAndGet() }
                .getOrNull()
            val nextThermalReading = if (thermalResult?.statusLabel != null) {
                MetricReading(
                    value = thermalResult.statusLabel,
                    lastUpdatedMs = nowWall,
                    source = thermalResult.source,
                    status = MetricStatus.LIVE,
                    isStale = false
                )
            } else {
                previous.temperature.deviceThermalStatus.markStale()
            }

            nextTemp = previous.temperature.copy(
                cpuTempC = nextCpuReading,
                cpuSensorDetail = nextCpuDetail,
                deviceThermalStatus = nextThermalReading
            )
        }

        if (ramDue) {
            lastRamReadElapsedMs = startElapsed
            ramReadCount.incrementAndGet()
            val ramInfo = runCatching { dataSource.readRam() }
                .onFailure { sensorErrorCount.incrementAndGet() }
                .getOrNull()
            nextRam = if (ramInfo != null && ramInfo.totalBytes > 0L) {
                RamMetrics(
                    totalBytes = ramInfo.totalBytes,
                    availBytes = ramInfo.availBytes,
                    usedBytes = ramInfo.usedBytes,
                    usedPercent = MetricReading(
                        value = ramInfo.usedPercent,
                        lastUpdatedMs = nowWall,
                        source = MetricSource.ACTIVITY_MANAGER,
                        status = MetricStatus.LIVE,
                        isStale = false
                    ),
                    isLowMemory = ramInfo.isLowMemory
                )
            } else {
                previous.ram.copy(usedPercent = previous.ram.usedPercent.markStale())
            }
        }

        if (storageDue) {
            lastStorageReadElapsedMs = startElapsed
            storageReadCount.incrementAndGet()
            val storageInfo = runCatching { dataSource.readStorage() }
                .onFailure { sensorErrorCount.incrementAndGet() }
                .getOrNull()
            nextStorage = if (storageInfo != null && storageInfo.totalBytes > 0L) {
                StorageMetrics(
                    totalBytes = storageInfo.totalBytes,
                    availBytes = storageInfo.availBytes,
                    usedBytes = storageInfo.usedBytes,
                    usedPercent = MetricReading(
                        value = storageInfo.usedPercent,
                        lastUpdatedMs = nowWall,
                        source = MetricSource.STAT_FS,
                        status = MetricStatus.LIVE,
                        isStale = false
                    )
                )
            } else {
                previous.storage.copy(usedPercent = previous.storage.usedPercent.markStale())
            }
        }

        val endElapsed = clock.elapsedRealtimeMs()
        lastBatchLatencyMs.set((endElapsed - startElapsed).coerceAtLeast(0L))
        lastBatchReadElapsedMs.set(endElapsed)

        val candidate = previous.copy(
            temperature = nextTemp,
            ram = nextRam,
            storage = nextStorage,
            mode = mode,
            isScreenInteractive = isScreenInteractive,
            isPowerSaveMode = isPowerSaveMode,
            hasActiveWidgets = hasWidgets,
            snapshotUpdatedAtMs = nowWall
        )

        val changed = candidate.hasDisplayedUiChangeFrom(previous) ||
            previous.snapshotUpdatedAtMs == 0L ||
            candidate.temperature.cpuTempC.status != previous.temperature.cpuTempC.status ||
            candidate.ram.usedPercent.status != previous.ram.usedPercent.status ||
            candidate.storage.usedPercent.status != previous.storage.usedPercent.status

        if (!changed) {
            skippedUnchangedEmitCount.incrementAndGet()
            return@withLock previous
        }

        _telemetryFlow.value = candidate
        if (notifyWidget && candidate.hasDisplayedWidgetChangeFrom(previous)) {
            onWidgetRelevantChange?.invoke(candidate)
        }
        return@withLock candidate
    }

    private fun elapsedSince(nowMs: Long, lastMs: Long): Long {
        if (lastMs < 0L) return Long.MAX_VALUE / 2
        return (nowMs - lastMs).coerceAtLeast(0L)
    }

    companion object {
        @Volatile
        private var instance: SystemMonitorEngine? = null

        fun getInstance(context: Context): SystemMonitorEngine {
            return instance ?: synchronized(this) {
                instance ?: run {
                    val appCtx = context.applicationContext
                    SystemMonitorEngine(
                        context = appCtx,
                        dataSource = AndroidSystemHardwareDataSource(appCtx),
                        onWidgetRelevantChange = {
                            if (WidgetScheduleManager.hasAnyInstalledWidgets(appCtx)) {
                                com.example.widget.WidgetUpdateScheduler.requestWidgetUpdate(
                                    context = appCtx,
                                    reason = "telemetry_changed"
                                )
                            }
                        }
                    ).also { instance = it }
                }
            }
        }

        fun resolveMode(isScreenInteractive: Boolean, isPowerSaveMode: Boolean): SystemMonitorMode {
            return when {
                isPowerSaveMode -> SystemMonitorMode.POWER_SAVE
                !isScreenInteractive -> SystemMonitorMode.SCREEN_OFF
                else -> SystemMonitorMode.SCREEN_ON
            }
        }

        fun toLegacySnapshot(snapshot: SystemTelemetrySnapshot): DeviceTelemetrySnapshot {
            val bat = snapshot.battery
            val temp = snapshot.temperature
            val ram = snapshot.ram
            val storage = snapshot.storage
            return DeviceTelemetrySnapshot(
                batteryPercent = bat.percent.value ?: 0,
                isCharging = bat.isCharging,
                batteryTempC = temp.batteryTempC.value ?: 0f,
                batteryVoltageMv = bat.voltageMv.value ?: 0,
                batteryTechnology = bat.technology ?: "--",
                batteryHealthLabel = bat.healthLabel,
                chargeSourceLabel = bat.chargeSourceLabel,
                socTempC = temp.cpuTempC.value,
                deviceTempLabel = temp.cpuSensorDetail,
                thermalStatusLabel = temp.deviceThermalStatus.value ?: "Không khả dụng",
                ramUsedPercent = ram.usedPercent.value ?: 0,
                ramUsedGb = ram.usedGb,
                ramTotalGb = ram.totalGb,
                ramFreeGb = ram.freeGb,
                isLowRamState = ram.isLowMemory,
                storageUsedPercent = storage.usedPercent.value ?: 0,
                storageUsedGb = storage.usedGb,
                storageTotalGb = storage.totalGb,
                storageFreeGb = storage.freeGb,
                batteryAvailable = bat.percent.isAvailable,
                batteryTempAvailable = temp.batteryTempC.isAvailable,
                ramAvailable = ram.usedPercent.isAvailable,
                storageAvailable = storage.usedPercent.isAvailable,
                thermalStatusAvailable = temp.deviceThermalStatus.isAvailable,
                batteryLastUpdatedMs = bat.lastUpdatedMs,
                tempLastUpdatedMs = temp.lastUpdatedMs,
                ramLastUpdatedMs = ram.lastUpdatedMs,
                storageLastUpdatedMs = storage.lastUpdatedMs,
                batterySourceLabel = bat.percent.source.label,
                cpuTempSourceLabel = temp.cpuTempC.source.label,
                ramSourceLabel = ram.usedPercent.source.label,
                storageSourceLabel = storage.usedPercent.source.label,
                isBatteryStale = bat.percent.isStale,
                isTempStale = temp.batteryTempC.isStale || temp.cpuTempC.isStale,
                isRamStale = ram.usedPercent.isStale,
                isStorageStale = storage.usedPercent.isStale,
                monitorModeLabel = snapshot.mode.label
            )
        }

        internal fun resetInstanceForTests() {
            synchronized(this) {
                instance?.stop()
                instance = null
            }
        }
    }
}
