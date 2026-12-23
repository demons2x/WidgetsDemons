package com.example.system

/**
 * Data source origin for each monitored hardware metric.
 * Clearly differentiates broadcast events, Android system APIs, and sysfs nodes.
 */
enum class MetricSource(val label: String) {
    BATTERY_BROADCAST("ACTION_BATTERY_CHANGED"),
    BATTERY_MANAGER("BatteryManager"),
    HARDWARE_PROPERTIES_MANAGER("HardwarePropertiesManager"),
    SYSFS_THERMAL_ZONE("sysfs thermal_zone"),
    POWER_MANAGER_THERMAL("PowerManager Thermal API"),
    ACTIVITY_MANAGER("ActivityManager.MemoryInfo"),
    STAT_FS("StatFs"),
    NONE("Không khả dụng")
}

/**
 * Freshness & validity state of a metric reading.
 * Never converts errors or missing hardware support into 0 or fabricated defaults.
 */
enum class MetricStatus(val label: String) {
    LIVE("Trực tiếp"),
    CACHED("Lưu đệm"),
    STALE("Dữ liệu cũ"),
    UNAVAILABLE("Không khả dụng")
}

/**
 * Timestamped wrapper carrying full provenance and staleness information.
 */
data class MetricReading<T>(
    val value: T? = null,
    val lastUpdatedMs: Long = 0L,
    val source: MetricSource = MetricSource.NONE,
    val status: MetricStatus = MetricStatus.UNAVAILABLE,
    val isStale: Boolean = false
) {
    val isAvailable: Boolean get() = value != null

    fun markStale(): MetricReading<T> = if (value != null) {
        copy(status = MetricStatus.STALE, isStale = true)
    } else {
        copy(status = MetricStatus.UNAVAILABLE, isStale = false)
    }

    fun markCached(): MetricReading<T> = if (value != null && !isStale) {
        copy(status = MetricStatus.CACHED)
    } else {
        this
    }
}

data class BatteryInfo(
    val percent: Int?,
    val isCharging: Boolean,
    val chargeSourceLabel: String,
    val healthLabel: String,
    val voltageMv: Int?,
    val technology: String?,
    val tempC: Float?
)

data class BatteryMetrics(
    val percent: MetricReading<Int> = MetricReading(),
    val isCharging: Boolean = false,
    val chargeSourceLabel: String = "Không xác định",
    val healthLabel: String = "Không xác định",
    val voltageMv: MetricReading<Int> = MetricReading(),
    val technology: String? = null,
    val tempC: MetricReading<Float> = MetricReading()
) {
    val lastUpdatedMs: Long
        get() = maxOf(percent.lastUpdatedMs, tempC.lastUpdatedMs, voltageMv.lastUpdatedMs)

    fun hasDisplayedChangeFrom(other: BatteryMetrics): Boolean {
        return percent.value != other.percent.value ||
            isCharging != other.isCharging ||
            chargeSourceLabel != other.chargeSourceLabel ||
            healthLabel != other.healthLabel ||
            tempC.value != other.tempC.value
    }

    fun hasAnyChangeFrom(other: BatteryMetrics): Boolean {
        return hasDisplayedChangeFrom(other) ||
            voltageMv.value != other.voltageMv.value ||
            technology != other.technology ||
            percent.status != other.percent.status ||
            tempC.status != other.tempC.status
    }
}

data class CpuTempResult(
    val tempC: Float?,
    val source: MetricSource,
    val detailLabel: String,
    val permanentUnavailable: Boolean = false,
    val readFailed: Boolean = false
)

data class ThermalApiResult(
    val statusLabel: String?,
    val thermalLevel: Int? = null,
    val source: MetricSource = MetricSource.POWER_MANAGER_THERMAL
)

data class TemperatureMetrics(
    val batteryTempC: MetricReading<Float> = MetricReading(),
    val cpuTempC: MetricReading<Float> = MetricReading(),
    val cpuSensorDetail: String = "Android OS giới hạn đọc cảm biến SoC trực tiếp",
    val deviceThermalStatus: MetricReading<String> = MetricReading()
) {
    val lastUpdatedMs: Long
        get() = maxOf(
            batteryTempC.lastUpdatedMs,
            cpuTempC.lastUpdatedMs,
            deviceThermalStatus.lastUpdatedMs
        )

    fun hasDisplayedChangeFrom(other: TemperatureMetrics): Boolean {
        return batteryTempC.value != other.batteryTempC.value ||
            cpuTempC.value != other.cpuTempC.value ||
            deviceThermalStatus.value != other.deviceThermalStatus.value ||
            cpuSensorDetail != other.cpuSensorDetail
    }
}

data class RamInfo(
    val totalBytes: Long,
    val availBytes: Long,
    val usedBytes: Long,
    val usedPercent: Int,
    val isLowMemory: Boolean
)

data class RamMetrics(
    val totalBytes: Long? = null,
    val availBytes: Long? = null,
    val usedBytes: Long? = null,
    val usedPercent: MetricReading<Int> = MetricReading(),
    val isLowMemory: Boolean = false
) {
    val totalGb: Float get() = totalBytes?.let { it / BYTES_PER_GB } ?: 0f
    val freeGb: Float get() = availBytes?.let { it / BYTES_PER_GB } ?: 0f
    val usedGb: Float get() = usedBytes?.let { it / BYTES_PER_GB } ?: 0f
    val lastUpdatedMs: Long get() = usedPercent.lastUpdatedMs

    fun hasDisplayedChangeFrom(other: RamMetrics): Boolean {
        val thisTenths = (usedGb * 10f).toInt()
        val otherTenths = (other.usedGb * 10f).toInt()
        return usedPercent.value != other.usedPercent.value ||
            thisTenths != otherTenths ||
            isLowMemory != other.isLowMemory
    }
}

data class StorageInfo(
    val totalBytes: Long,
    val availBytes: Long,
    val usedBytes: Long,
    val usedPercent: Int
)

data class StorageMetrics(
    val totalBytes: Long? = null,
    val availBytes: Long? = null,
    val usedBytes: Long? = null,
    val usedPercent: MetricReading<Int> = MetricReading()
) {
    val totalGb: Float get() = totalBytes?.let { it / BYTES_PER_GB } ?: 0f
    val freeGb: Float get() = availBytes?.let { it / BYTES_PER_GB } ?: 0f
    val usedGb: Float get() = usedBytes?.let { it / BYTES_PER_GB } ?: 0f
    val lastUpdatedMs: Long get() = usedPercent.lastUpdatedMs

    fun hasDisplayedChangeFrom(other: StorageMetrics): Boolean {
        val thisTenths = (usedGb * 10f).toInt()
        val otherTenths = (other.usedGb * 10f).toInt()
        return usedPercent.value != other.usedPercent.value ||
            thisTenths != otherTenths
    }
}

enum class SystemMonitorMode(val label: String) {
    SCREEN_ON("Hoạt động"),
    SCREEN_OFF("Màn hình tắt"),
    POWER_SAVE("Tiết kiệm pin")
}

data class PollingIntervals(
    val tempMs: Long,
    val ramMs: Long,
    val storageMs: Long
) {
    companion object {
        val SCREEN_ON = PollingIntervals(
            tempMs = 5_000L,
            ramMs = 5_000L,
            storageMs = 60_000L
        )
        val SCREEN_OFF = PollingIntervals(
            tempMs = 60_000L,
            ramMs = 60_000L,
            storageMs = 10L * 60_000L
        )
        val POWER_SAVE = PollingIntervals(
            tempMs = 120_000L,
            ramMs = 120_000L,
            storageMs = 15L * 60_000L
        )

        fun forMode(mode: SystemMonitorMode): PollingIntervals = when (mode) {
            SystemMonitorMode.POWER_SAVE -> POWER_SAVE
            SystemMonitorMode.SCREEN_OFF -> SCREEN_OFF
            SystemMonitorMode.SCREEN_ON -> SCREEN_ON
        }
    }
}

data class SystemTelemetrySnapshot(
    val battery: BatteryMetrics = BatteryMetrics(),
    val temperature: TemperatureMetrics = TemperatureMetrics(),
    val ram: RamMetrics = RamMetrics(),
    val storage: StorageMetrics = StorageMetrics(),
    val mode: SystemMonitorMode = SystemMonitorMode.SCREEN_ON,
    val isScreenInteractive: Boolean = true,
    val isPowerSaveMode: Boolean = false,
    val hasActiveWidgets: Boolean = false,
    val snapshotUpdatedAtMs: Long = 0L
) {
    /**
     * Immediate widget update filter (V2): only battery percent or charging state changes
     * may trigger an out-of-band widget render. RAM, storage, and temperature changes are
     * refreshed on the next minute clock tick.
     */
    fun hasDisplayedWidgetChangeFrom(other: SystemTelemetrySnapshot): Boolean {
        return battery.percent.value != other.battery.percent.value ||
            battery.isCharging != other.battery.isCharging
    }

    fun hasDisplayedUiChangeFrom(other: SystemTelemetrySnapshot): Boolean {
        return battery.hasAnyChangeFrom(other.battery) ||
            temperature.hasDisplayedChangeFrom(other.temperature) ||
            ram.hasDisplayedChangeFrom(other.ram) ||
            storage.hasDisplayedChangeFrom(other.storage) ||
            mode != other.mode ||
            isPowerSaveMode != other.isPowerSaveMode
    }
}

data class SystemMonitorStats(
    val batteryEventCount: Long = 0L,
    val batteryChangedEmitCount: Long = 0L,
    val tempReadCount: Long = 0L,
    val ramReadCount: Long = 0L,
    val storageReadCount: Long = 0L,
    val batchReadCount: Long = 0L,
    val sysfsProbeCount: Long = 0L,
    val sensorErrorCount: Long = 0L,
    val skippedUnchangedEmitCount: Long = 0L,
    val lastBatchLatencyMs: Long = 0L,
    val lastBatchReadElapsedMs: Long = 0L,
    val activeUiCollectors: Int = 0,
    val mode: SystemMonitorMode = SystemMonitorMode.SCREEN_ON
)

interface SystemClockProvider {
    fun elapsedRealtimeMs(): Long
    fun wallTimeMs(): Long
}

internal const val BYTES_PER_GB = 1024f * 1024f * 1024f
