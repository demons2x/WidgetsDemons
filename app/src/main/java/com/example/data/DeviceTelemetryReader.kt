package com.example.data

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.HardwarePropertiesManager
import android.os.PowerManager
import android.os.StatFs
import android.os.SystemClock
import com.example.system.BatteryInfo
import com.example.system.CpuTempResult
import com.example.system.MetricSource
import com.example.system.RamInfo
import com.example.system.StorageInfo
import com.example.system.SystemMonitorEngine
import com.example.system.ThermalApiResult
import java.io.File
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.roundToInt

data class DeviceTelemetrySnapshot(
    val batteryPercent: Int,
    val isCharging: Boolean,
    val batteryTempC: Float,
    val batteryVoltageMv: Int,
    val batteryTechnology: String = "",
    val batteryHealthLabel: String = "Không xác định",
    val chargeSourceLabel: String = "Không xác định",
    val socTempC: Float? = null,
    val deviceTempLabel: String = "Android OS giới hạn đọc cảm biến SoC trực tiếp",
    val thermalStatusLabel: String = "Không khả dụng",
    val ramUsedPercent: Int,
    val ramUsedGb: Float,
    val ramTotalGb: Float,
    val ramFreeGb: Float = 0f,
    val isLowRamState: Boolean = false,
    val storageUsedPercent: Int,
    val storageUsedGb: Float,
    val storageTotalGb: Float,
    val storageFreeGb: Float = 0f,
    val batteryAvailable: Boolean = true,
    val batteryTempAvailable: Boolean = true,
    val ramAvailable: Boolean = true,
    val storageAvailable: Boolean = true,
    val thermalStatusAvailable: Boolean = false,
    val batteryLastUpdatedMs: Long = 0L,
    val tempLastUpdatedMs: Long = 0L,
    val ramLastUpdatedMs: Long = 0L,
    val storageLastUpdatedMs: Long = 0L,
    val batterySourceLabel: String = "",
    val cpuTempSourceLabel: String = "",
    val ramSourceLabel: String = "",
    val storageSourceLabel: String = "",
    val isBatteryStale: Boolean = false,
    val isTempStale: Boolean = false,
    val isRamStale: Boolean = false,
    val isStorageStale: Boolean = false,
    val monitorModeLabel: String = ""
)

/**
 * Low-level, zero-fabrication hardware telemetry readers used by [SystemMonitorEngine].
 * - Never invents 85%, 37°C, or 0 for missing/denied sensors.
 * - Never infers CPU/SoC temperature from battery temperature.
 * - Caches valid sysfs thermal zone node once; permanently skips denied/missing nodes.
 */
object DeviceTelemetryReader {

    @Volatile
    private var hpmSupported: Boolean = true

    @Volatile
    private var cachedThermalZoneIndex: Int = -1

    @Volatile
    private var cachedThermalZoneLabel: String = ""

    @Volatile
    private var sysfsProbeExhausted: Boolean = false

    internal const val STORAGE_CACHE_TTL_MS = 60_000L

    @Volatile
    private var cachedStorageInfo: StorageInfo? = null

    @Volatile
    private var cachedStorageAtElapsedMs: Long = -1L

    private val storageCacheLock = Any()
    private val storageStatFsReadCount = AtomicLong(0L)

    @Volatile
    internal var storageReaderForTests: (() -> StorageInfo?)? = null

    private val sysfsProbeCount = AtomicLong(0L)

    fun getSysfsProbeCount(): Long = sysfsProbeCount.get()

    internal fun getStorageStatFsReadCount(): Long = storageStatFsReadCount.get()

    internal fun resetCachesForTests() {
        hpmSupported = true
        cachedThermalZoneIndex = -1
        cachedThermalZoneLabel = ""
        sysfsProbeExhausted = false
        sysfsProbeCount.set(0L)
        synchronized(storageCacheLock) {
            cachedStorageInfo = null
            cachedStorageAtElapsedMs = -1L
        }
        storageStatFsReadCount.set(0L)
        storageReaderForTests = null
    }

    /**
     * Delegates to the single shared [SystemMonitorEngine] cache.
     * Avoids redundant sticky broadcast queries, StatFs calls, and sysfs rescans.
     */
    fun readSnapshot(context: Context): DeviceTelemetrySnapshot {
        val engine = SystemMonitorEngine.getInstance(context)
        val cached = engine.getCurrentSnapshot()
        if (cached.snapshotUpdatedAtMs > 0L) {
            return SystemMonitorEngine.toLegacySnapshot(cached)
        }
        return readImmediateUnverifiedFallback(context)
    }

    private fun readImmediateUnverifiedFallback(context: Context): DeviceTelemetrySnapshot {
        val appCtx = context.applicationContext
        val stickyIntent = runCatching {
            appCtx.registerReceiver(null, android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        }.getOrNull()
        val bat = parseBatteryIntent(appCtx, stickyIntent)
        val cpu = readCpuTempCached(appCtx)
        val thermal = readThermalApiStatus(appCtx)
        val ram = readRamInfo(appCtx)
        val storage = readStorageStatsCached()
        val bytesToGb = 1024f * 1024f * 1024f
        val now = System.currentTimeMillis()
        return DeviceTelemetrySnapshot(
            batteryPercent = bat?.percent ?: 0,
            isCharging = bat?.isCharging ?: false,
            batteryTempC = bat?.tempC ?: 0f,
            batteryVoltageMv = bat?.voltageMv ?: 0,
            batteryTechnology = bat?.technology ?: "--",
            batteryHealthLabel = bat?.healthLabel ?: "Không xác định",
            chargeSourceLabel = bat?.chargeSourceLabel ?: "Không xác định",
            socTempC = cpu.tempC,
            deviceTempLabel = cpu.detailLabel,
            thermalStatusLabel = thermal.statusLabel ?: "Không khả dụng",
            ramUsedPercent = ram?.usedPercent ?: 0,
            ramUsedGb = (ram?.usedBytes ?: 0L) / bytesToGb,
            ramTotalGb = (ram?.totalBytes ?: 0L) / bytesToGb,
            ramFreeGb = (ram?.availBytes ?: 0L) / bytesToGb,
            isLowRamState = ram?.isLowMemory ?: false,
            storageUsedPercent = storage?.usedPercent ?: 0,
            storageUsedGb = (storage?.usedBytes ?: 0L) / bytesToGb,
            storageTotalGb = (storage?.totalBytes ?: 0L) / bytesToGb,
            storageFreeGb = (storage?.availBytes ?: 0L) / bytesToGb,
            batteryAvailable = bat?.percent != null,
            batteryTempAvailable = bat?.tempC != null,
            ramAvailable = ram != null,
            storageAvailable = storage != null,
            thermalStatusAvailable = thermal.statusLabel != null,
            batteryLastUpdatedMs = if (bat != null) now else 0L,
            tempLastUpdatedMs = if (bat?.tempC != null || cpu.tempC != null || thermal.statusLabel != null) now else 0L,
            ramLastUpdatedMs = if (ram != null) now else 0L,
            storageLastUpdatedMs = if (storage != null) now else 0L,
            batterySourceLabel = if (bat != null) MetricSource.BATTERY_BROADCAST.label else MetricSource.NONE.label,
            cpuTempSourceLabel = cpu.source.label,
            ramSourceLabel = if (ram != null) MetricSource.ACTIVITY_MANAGER.label else MetricSource.NONE.label,
            storageSourceLabel = if (storage != null) MetricSource.STAT_FS.label else MetricSource.NONE.label
        )
    }

    fun parseBatteryIntent(context: Context, batteryIntent: Intent?): BatteryInfo? {
        if (batteryIntent == null) return null
        val level = batteryIntent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = batteryIntent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        val batteryPct = if (level >= 0 && scale > 0) {
            ((level * 100f) / scale).roundToInt().coerceIn(0, 100)
        } else {
            val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
            val prop = runCatching { bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) }.getOrNull()
            prop?.takeIf { it in 0..100 }
        }

        val status = batteryIntent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL

        val plugged = batteryIntent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
        val chargeSourceLabel = when {
            status == BatteryManager.BATTERY_STATUS_FULL -> "Đã sạc đầy"
            plugged == BatteryManager.BATTERY_PLUGGED_AC -> "Đang sạc AC"
            plugged == BatteryManager.BATTERY_PLUGGED_USB -> "Đang sạc USB"
            plugged == BatteryManager.BATTERY_PLUGGED_WIRELESS -> "Sạc không dây"
            isCharging -> "Đang sạc"
            status == BatteryManager.BATTERY_STATUS_DISCHARGING ||
                status == BatteryManager.BATTERY_STATUS_NOT_CHARGING -> "Dùng pin"
            else -> "Không xác định"
        }

        val rawTemp = batteryIntent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
        val tempC = if (rawTemp != Int.MIN_VALUE && rawTemp > -200 && rawTemp < 1200) {
            (rawTemp / 10f).takeIf { it in -20f..110f }
        } else {
            null
        }

        val rawVoltage = batteryIntent.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1)
        val voltageMv = rawVoltage.takeIf { it > 0 }
        val batteryTech = batteryIntent.getStringExtra(BatteryManager.EXTRA_TECHNOLOGY)?.takeIf { it.isNotBlank() }

        val health = batteryIntent.getIntExtra(BatteryManager.EXTRA_HEALTH, BatteryManager.BATTERY_HEALTH_UNKNOWN)
        val healthLabel = when (health) {
            BatteryManager.BATTERY_HEALTH_GOOD -> "Tốt"
            BatteryManager.BATTERY_HEALTH_OVERHEAT -> "Quá nhiệt"
            BatteryManager.BATTERY_HEALTH_DEAD -> "Pin yếu / Cần kiểm tra"
            BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> "Quá điện áp"
            BatteryManager.BATTERY_HEALTH_COLD -> "Quá lạnh"
            else -> "Không xác định"
        }

        return BatteryInfo(
            percent = batteryPct,
            isCharging = isCharging,
            chargeSourceLabel = chargeSourceLabel,
            healthLabel = healthLabel,
            voltageMv = voltageMv,
            technology = batteryTech,
            tempC = tempC
        )
    }

    fun readRamInfo(context: Context): RamInfo? {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return null
        val memInfo = ActivityManager.MemoryInfo()
        return runCatching {
            am.getMemoryInfo(memInfo)
            val totalBytes = memInfo.totalMem
            if (totalBytes <= 0L) return@runCatching null
            val availBytes = memInfo.availMem.coerceIn(0L, totalBytes)
            val usedBytes = (totalBytes - availBytes).coerceAtLeast(0L)
            val usedPercent = ((usedBytes.toDouble() / totalBytes.toDouble()) * 100.0)
                .roundToInt()
                .coerceIn(0, 100)
            RamInfo(
                totalBytes = totalBytes,
                availBytes = availBytes,
                usedBytes = usedBytes,
                usedPercent = usedPercent,
                isLowMemory = memInfo.lowMemory
            )
        }.getOrNull()
    }

    fun readStorageStatsCached(
        maxAgeMs: Long = STORAGE_CACHE_TTL_MS,
        nowElapsedMs: Long = SystemClock.elapsedRealtime()
    ): StorageInfo? {
        val safeMaxAge = maxAgeMs.coerceAtLeast(0L)
        synchronized(storageCacheLock) {
            val cached = cachedStorageInfo
            val lastAt = cachedStorageAtElapsedMs
            if (cached != null && lastAt >= 0L && (nowElapsedMs - lastAt) in 0L until safeMaxAge) {
                return cached
            }
        }
        val fresh = readStorageStats()
        if (fresh != null) {
            synchronized(storageCacheLock) {
                cachedStorageInfo = fresh
                cachedStorageAtElapsedMs = nowElapsedMs
            }
        }
        return fresh ?: cachedStorageInfo
    }

    fun readStorageStats(): StorageInfo? {
        storageStatFsReadCount.incrementAndGet()
        val testReader = storageReaderForTests
        if (testReader != null) {
            return testReader()
        }
        return runCatching {
            val statFs = StatFs(Environment.getDataDirectory().path)
            val totalBytes = statFs.totalBytes
            if (totalBytes <= 0L) return@runCatching null
            val availBytes = statFs.availableBytes.coerceIn(0L, totalBytes)
            val usedBytes = (totalBytes - availBytes).coerceAtLeast(0L)
            val usedPercent = ((usedBytes.toDouble() / totalBytes.toDouble()) * 100.0)
                .roundToInt()
                .coerceIn(0, 100)
            StorageInfo(
                totalBytes = totalBytes,
                availBytes = availBytes,
                usedBytes = usedBytes,
                usedPercent = usedPercent
            )
        }.getOrNull()
    }

    /**
     * Reads official Android Thermal API status only (API 29+).
     * Never falls back to battery temperature thresholds.
     */
    fun readThermalApiStatus(context: Context): ThermalApiResult {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
            if (pm != null) {
                val level = runCatching { pm.currentThermalStatus }.getOrNull()
                if (level != null) {
                    val label = when (level) {
                        PowerManager.THERMAL_STATUS_NONE -> "Mát (Bình thường)"
                        PowerManager.THERMAL_STATUS_LIGHT -> "Hơi ấm"
                        PowerManager.THERMAL_STATUS_MODERATE -> "Ấm (Tải vừa)"
                        PowerManager.THERMAL_STATUS_SEVERE -> "Nóng (Giảm xung nhẹ)"
                        PowerManager.THERMAL_STATUS_CRITICAL,
                        PowerManager.THERMAL_STATUS_EMERGENCY,
                        PowerManager.THERMAL_STATUS_SHUTDOWN -> "Quá nhiệt nghiêm trọng"
                        else -> "Không xác định"
                    }
                    return ThermalApiResult(
                        statusLabel = label,
                        thermalLevel = level,
                        source = MetricSource.POWER_MANAGER_THERMAL
                    )
                }
            }
        }
        return ThermalApiResult(
            statusLabel = null,
            thermalLevel = null,
            source = MetricSource.NONE
        )
    }

    /**
     * Reads CPU/SoC temperature via HardwarePropertiesManager or a single cached sysfs node.
     * Permanently stops probing sysfs once denied/missing to eliminate repeated filesystem I/O.
     * Never infers CPU temp from battery temperature.
     */
    fun readCpuTempCached(context: Context): CpuTempResult {
        if (hpmSupported && Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            var hpmAccessible = false
            val hpmTemp = runCatching {
                val hpm = context.getSystemService(Context.HARDWARE_PROPERTIES_SERVICE) as? HardwarePropertiesManager
                if (hpm != null) {
                    val temps = hpm.getDeviceTemperatures(
                        HardwarePropertiesManager.DEVICE_TEMPERATURE_CPU,
                        HardwarePropertiesManager.TEMPERATURE_CURRENT
                    )
                    if (temps.isNotEmpty()) {
                        hpmAccessible = true
                    }
                    temps.firstOrNull { it in 10f..115f }
                } else {
                    null
                }
            }.getOrNull()
            if (hpmTemp != null) {
                return CpuTempResult(
                    tempC = hpmTemp,
                    source = MetricSource.HARDWARE_PROPERTIES_MANAGER,
                    detailLabel = "Cảm biến CPU hệ thống (HardwarePropertiesManager)"
                )
            }
            if (!hpmAccessible) {
                hpmSupported = false
            }
        }

        val knownIdx = cachedThermalZoneIndex
        if (knownIdx >= 0) {
            val rawVal = runCatching {
                File("/sys/class/thermal/thermal_zone$knownIdx/temp")
                    .takeIf { it.canRead() }
                    ?.readText()
                    ?.trim()
                    ?.toFloatOrNull()
            }.getOrNull()
            val celsius = rawVal?.let { if (it > 200f) it / 1000f else it }
            if (celsius != null && celsius in 15f..110f) {
                return CpuTempResult(
                    tempC = celsius,
                    source = MetricSource.SYSFS_THERMAL_ZONE,
                    detailLabel = cachedThermalZoneLabel
                )
            }
            // Previously readable node stopped working; mark permanently unavailable to prevent loops
            cachedThermalZoneIndex = -1
            sysfsProbeExhausted = true
            return CpuTempResult(
                tempC = null,
                source = MetricSource.SYSFS_THERMAL_ZONE,
                detailLabel = "Cảm biến SoC tạm không đọc được",
                permanentUnavailable = true,
                readFailed = true
            )
        }

        if (sysfsProbeExhausted) {
            return CpuTempResult(
                tempC = null,
                source = MetricSource.NONE,
                detailLabel = "Android OS giới hạn đọc cảm biến SoC trực tiếp",
                permanentUnavailable = true
            )
        }

        // One-time safe probe across Linux thermal zones (no repeated scans on denied OEMs)
        sysfsProbeCount.incrementAndGet()
        for (i in 0..16) {
            val zoneType = runCatching {
                File("/sys/class/thermal/thermal_zone$i/type")
                    .takeIf { it.canRead() }
                    ?.readText()
                    ?.trim()
                    ?.lowercase()
            }.getOrNull() ?: continue
            val isRelevant = zoneType.contains("cpu") ||
                zoneType.contains("soc") ||
                zoneType.contains("tsens") ||
                zoneType.contains("ap") ||
                zoneType.contains("skin") ||
                zoneType.contains("mtk")
            if (!isRelevant) continue
            val rawVal = runCatching {
                File("/sys/class/thermal/thermal_zone$i/temp")
                    .takeIf { it.canRead() }
                    ?.readText()
                    ?.trim()
                    ?.toFloatOrNull()
            }.getOrNull() ?: continue
            val celsius = if (rawVal > 200f) rawVal / 1000f else rawVal
            if (celsius in 15f..110f) {
                cachedThermalZoneIndex = i
                cachedThermalZoneLabel = "Zone $i ($zoneType)"
                return CpuTempResult(
                    tempC = celsius,
                    source = MetricSource.SYSFS_THERMAL_ZONE,
                    detailLabel = cachedThermalZoneLabel
                )
            }
        }
        sysfsProbeExhausted = true
        return CpuTempResult(
            tempC = null,
            source = MetricSource.NONE,
            detailLabel = "Android OS giới hạn đọc cảm biến SoC trực tiếp",
            permanentUnavailable = true
        )
    }
}
