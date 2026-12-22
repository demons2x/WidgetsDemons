package com.example.model

import com.squareup.moshi.JsonClass
import java.util.Locale
import kotlin.math.roundToInt

enum class WeatherEffectType(
    val displayName: String
) {
    CLEAR_SKY("Trời quang"),
    PARTLY_CLOUDY("Ít mây"),
    CLOUDY("Nhiều mây"),
    FOG("Sương mù"),
    DRIZZLE("Mưa phùn"),
    RAIN("Mưa vừa"),
    HEAVY_RAIN("Mưa lớn"),
    THUNDERSTORM("Giông bão"),
    SNOW("Tuyết rơi"),
    NIGHT_SKY("Trời đêm");

    companion object {
        fun fromWmoCode(code: Int, isDay: Boolean): WeatherEffectType {
            return when (code) {
                0 -> if (isDay) CLEAR_SKY else NIGHT_SKY
                1, 2 -> PARTLY_CLOUDY
                3 -> CLOUDY
                45, 48 -> FOG
                51, 53, 55, 56, 57 -> DRIZZLE
                61, 63, 80, 81 -> RAIN
                65, 66, 67, 82 -> HEAVY_RAIN
                71, 73, 75, 77, 85, 86 -> SNOW
                95, 96, 99 -> THUNDERSTORM
                else -> if (isDay) PARTLY_CLOUDY else NIGHT_SKY
            }
        }
    }
}

enum class WindSpeedUnit(val label: String) {
    KMH("km/h"),
    MS("m/s"),
    MPH("mph");

    fun formatFromKmh(kmh: Float?): String {
        if (kmh == null) return "--"
        val converted = when (this) {
            KMH -> kmh
            MS -> kmh / 3.6f
            MPH -> kmh * 0.621371f
        }
        return String.format(Locale.US, "%.1f %s", converted, label)
    }
}

enum class AppThemeMode(val displayName: String) {
    DARK("Đen (Dark Mode)"),
    LIGHT("Sáng (Light Mode)")
}

enum class ClockStyle(val displayName: String) {
    CLOCK_WEATHER_COMBO("Combo Đồng hồ & Thời tiết"),
    HTC_FLIP("HTC Flip 3D"),
    FLIP_ANIMATED("Lật động Liquid"),
    DIGITAL("Kỹ thuật số tối giản")
}

enum class WidgetPresetStyle(
    val displayName: String,
    val sizeLabel: String,
    val description: String
) {
    COMBO_5X2(
        displayName = "Combo HUD 5×2",
        sizeLabel = "5×2 • Chính",
        description = "Đồng hồ lật 3D, Âm lịch, Thời tiết động & 4 vòng Pin, Nhiệt độ, RAM, Bộ nhớ."
    ),
    HTC_FLIP(
        displayName = "HTC Flip Clock",
        sizeLabel = "4×2 / 5×2 • Cổ điển",
        description = "Thẻ lật đồng hồ 3D biểu tượng kết hợp thời tiết ngày đêm và nhiệt độ Cao/Thấp."
    ),
    HEX_GLASS_5X2(
        displayName = "Hex Glass HUD 5×2",
        sizeLabel = "5×2 • Lục giác kính",
        description = "Khung kính vát cạnh 3D, đồng hồ lật lớn, thời tiết động & 4 mô-đun lục giác Pin, Nhiệt độ, RAM, Bộ nhớ."
    ),
    CAPSULE_GLASS_5X2(
        displayName = "Capsule Glass HUD 5×2",
        sizeLabel = "5×2 • Thanh kính",
        description = "Khung kính bo tròn nguyên khối với đồng hồ lật 3D, Âm lịch, thời tiết động & 4 thanh tiến trình Pin, Nhiệt độ, RAM, Bộ nhớ."
    ),
    SPLIT_GLASS_5X2(
        displayName = "Split Glass HUD 5×2",
        sizeLabel = "5×2 • 3 cột kính",
        description = "Bố cục 3 cột cân đối: 4 thẻ tiến trình phát sáng bên trái, đồng hồ số & lịch ở giữa, thẻ thời tiết động kính lỏng bên phải."
    ),
    S_CURVE_GLASS_5X2(
        displayName = "S-Curve Glass HUD 5×2",
        sizeLabel = "5×2 • Kính cong",
        description = "Bố cục kính lỏng uốn cong S-curve với đồng hồ phát sáng bên trái, quả cầu thời tiết 3D bên phải & 4 viên thuốc tiến trình ở đáy."
    ),
    RING_GRID_GLASS_5X2(
        displayName = "Ring Grid Glass HUD 5×2",
        sizeLabel = "5×2 • Lưới vòng kính",
        description = "Bố cục kính lỏng chia đôi đường cong: đồng hồ phát sáng & quả cầu thời tiết 3D bên trái, lưới 2×2 vòng tròn Pin, Nhiệt độ, RAM, Bộ nhớ bên phải."
    ),
    BEVEL_GLASS_5X2(
        displayName = "Bevel Glass HUD 5×2",
        sizeLabel = "5×2 • Vát chéo kính",
        description = "Khung kính vát cạnh khuyết đỉnh: đồng hồ phát sáng chia cắt chéo với thẻ thời tiết halftone động & 4 thẻ bình hành Pin, Nhiệt độ, RAM, Bộ nhớ ở đáy."
    ),
    CIRCUIT_ARCH_GLASS_5X2(
        displayName = "Circuit Arch HUD 5×2",
        sizeLabel = "5×2 • Mạch kính 3 khối",
        description = "3 mô-đun kính nổi nối bằng đường mạch phát sáng: đồng hồ xếp dọc bên trái, vòm cầu thời tiết 3D ở giữa & lưới 2×2 Pin, Nhiệt độ, RAM, Bộ nhớ bên phải."
    ),
    TRIPLE_ORB_GLASS_5X2(
        displayName = "Triple Orb HUD 5×2",
        sizeLabel = "5×2 • 3 cầu kính",
        description = "2 đĩa kính phát sáng đối xứng (đồng hồ & lưới 2×2 Pin, Nhiệt độ, RAM, Bộ nhớ) kẹp giữa cầu tuyết thời tiết 3D đặt trên bệ kính."
    ),
    BENTO_GLASS_5X2(
        displayName = "Bento Glass HUD 5×2",
        sizeLabel = "5×2 • Lưới Bento",
        description = "Bố cục Bento hiện đại: thẻ đồng hồ kính lớn bên trái, thẻ thời tiết động phía trên phải & lưới 2×2 thẻ Pin, Nhiệt độ, RAM, Bộ nhớ bên dưới."
    ),
    PANEL_PILL_GLASS_5X2(
        displayName = "Panel Pill HUD 5×2",
        sizeLabel = "5×2 • Thẻ thanh kính",
        description = "Khung kính lỏng hợp nhất: đồng hồ lớn & viên thuốc đồng bộ bên trái, thẻ thời tiết động & 4 thanh tiến trình Pin, Nhiệt độ, RAM, Bộ nhớ bên phải."
    )
}

enum class WeatherDataSource(
    val label: String,
    val isForecastModel: Boolean = false
) {
    WEATHER_API_PRIMARY("Dự báo chính (WeatherAPI.com)", isForecastModel = true),
    MET_NORWAY_PRIMARY("Dự báo phụ 1 (MET Norway)", isForecastModel = true),
    OPEN_METEO_FALLBACK("Dự báo phụ 2 (Open-Meteo)", isForecastModel = true),
    CACHED_OFFLINE("Dữ liệu lưu đệm cũ (Ngoại tuyến)", isForecastModel = false),
    UNAVAILABLE("Chưa có dữ liệu thời tiết", isForecastModel = false),

    // Legacy aliases retained ONLY for safe backward-compatible cache deserialization
    HONOR_SYSTEM_WEATHER("Thời tiết hệ thống (Lưu trữ cũ)", isForecastModel = false),
    LIVE_OPEN_METEO("Dự báo phụ 2 (Open-Meteo)", isForecastModel = true),
    FORECAST_FALLBACK("Dự báo phụ 1 (MET Norway)", isForecastModel = true),
    MULTI_SOURCE_CONSENSUS("Tổng hợp mô hình dự báo", isForecastModel = true),
    WTTR_FALLBACK("Dự phòng cũ (wttr.in)", isForecastModel = true),
    METAR_OBSERVATION("Quan trắc cũ (METAR)", isForecastModel = false)
}

@JsonClass(generateAdapter = true)
data class HourlyForecastPoint(
    val isoTime: String,
    val hourLabel: String,
    val tempC: Float,
    val apparentTempC: Float,
    val humidityPercent: Int,
    val precipitationProbPercent: Int,
    val precipitationMm: Float,
    val weatherCode: Int,
    val windSpeedKmh: Float,
    val uvIndex: Float,
    val isDay: Boolean
)

@JsonClass(generateAdapter = true)
data class DailyForecastPoint(
    val isoDate: String,
    val dayLabel: String,
    val weatherCode: Int,
    val maxTempC: Float,
    val minTempC: Float,
    val sunriseLabel: String,
    val sunsetLabel: String,
    val uvIndexMax: Float,
    val precipitationProbMax: Int,
    val precipitationSumMm: Float,
    val windSpeedMaxKmh: Float
)

@JsonClass(generateAdapter = true)
data class FullWeatherBundle(
    val currentTempC: Int,
    val apparentTempC: Float? = null,
    val highTempC: Int? = null,
    val lowTempC: Int? = null,
    val humidityPercent: Int? = null,
    val windSpeedKmh: Float? = null,
    val windDirectionDeg: Int? = null,
    val surfacePressureHpa: Float? = null,
    val precipitationProbPercent: Int? = null,
    val precipitationMm: Float? = null,
    val uvIndex: Float? = null,
    val sunriseLabel: String = "--:--",
    val sunsetLabel: String = "--:--",
    val weatherCode: Int,
    val isDay: Boolean,
    val conditionLabel: String,
    val source: WeatherDataSource,
    val sourceSummary: String? = null,
    val hourly: List<HourlyForecastPoint> = emptyList(),
    val daily: List<DailyForecastPoint> = emptyList(),
    val latitude: Double? = null,
    val longitude: Double? = null,
    val validAtMillis: Long = 0L,
    val fetchedAtMillis: Long = 0L
)

object WidgetCornerRadius {
    const val MIN_DP = 0
    const val MAX_DP = 48
    const val STEP_DP = 1
    const val DEFAULT_DP = 24
    private const val REFERENCE_WIDGET_HEIGHT_DP = 160f

    fun clampDp(valueDp: Float): Int {
        if (!valueDp.isFinite()) return DEFAULT_DP
        return kotlin.math.round(valueDp).toInt().coerceIn(MIN_DP, MAX_DP)
    }

    fun clampDp(valueDp: Int): Int {
        return valueDp.coerceIn(MIN_DP, MAX_DP)
    }

    fun snapDp(valueDp: Float): Int = clampDp(valueDp)

    fun toLogicalRadius(
        cornerRadiusDp: Int,
        logicalHeight: Float = 780f,
        maxRadius: Float = Float.MAX_VALUE
    ): Float {
        val clamped = clampDp(cornerRadiusDp)
        if (clamped == 0) return 0f
        val raw = clamped * (logicalHeight / REFERENCE_WIDGET_HEIGHT_DP)
        return raw.coerceIn(0f, maxRadius.coerceAtLeast(0f))
    }
}

data class WidgetCustomizationConfig(
    val accentColorArgb: Int = 0xFF00E5FF.toInt(),
    val backgroundTintArgb: Int = 0xFF0A1220.toInt(),
    val fontScale: Float = 1.0f,
    val spacingScale: Float = 1.0f,
    val widgetCornerRadiusDp: Int = WidgetCornerRadius.DEFAULT_DP,
    val clockStyle: ClockStyle = ClockStyle.CLOCK_WEATHER_COMBO,
    val showSeconds: Boolean = false,
    val showLunarDate: Boolean = true,
    val showWeatherSection: Boolean = true,
    val enableWidgetWeatherAnimation: Boolean = false,
    val showBatteryTab: Boolean = true,
    val showTempTab: Boolean = true,
    val showRamTab: Boolean = true,
    val showStorageTab: Boolean = true
)

data class LunarDate(
    val day: Int,
    val month: Int,
    val year: Int,
    val isLeap: Boolean
)

@JsonClass(generateAdapter = true)
data class CityOption(
    val name: String,
    val region: String,
    val country: String,
    val latitude: Double,
    val longitude: Double
) {
    val displaySubtitle: String
        get() = listOf(region, country).filter { it.isNotBlank() }.joinToString(", ")
}

data class HudTelemetryState(
    val hourText: String = "10",
    val minuteText: String = "33",
    val prevHourText: String = "10",
    val prevMinuteText: String = "33",
    val clockFlipStartNs: Long = 0L,
    val second: Int = 0,
    val use24Hour: Boolean = true,
    val gregorianDateText: String = "Thứ Sáu, 4 tháng 12",
    val lunarDateText: String = "Âm lịch 26 tháng 10",
    val locationName: String = "Cần Thơ",
    val latitude: Double = 10.0452,
    val longitude: Double = 105.7469,
    val useGpsLocation: Boolean = false,
    val savedLocations: List<CityOption> = emptyList(),
    val currentTempC: Int? = null,
    val apparentTempC: Float? = null,
    val highTempC: Int? = null,
    val lowTempC: Int? = null,
    val humidityPercent: Int? = null,
    val windSpeedKmh: Float? = null,
    val windDirectionDeg: Int? = null,
    val surfacePressureHpa: Float? = null,
    val precipitationProbPercent: Int? = null,
    val precipitationMm: Float? = null,
    val uvIndex: Float? = null,
    val sunriseLabel: String = "--:--",
    val sunsetLabel: String = "--:--",
    val weatherCode: Int = 2,
    val isDay: Boolean = true,
    val weatherEffect: WeatherEffectType = WeatherEffectType.PARTLY_CLOUDY,
    val weatherConditionLabel: String = "Chưa có dữ liệu",
    val weatherSource: WeatherDataSource = WeatherDataSource.UNAVAILABLE,
    val weatherSourceSummary: String = "",
    val hourlyForecast: List<HourlyForecastPoint> = emptyList(),
    val dailyForecast: List<DailyForecastPoint> = emptyList(),
    val isWeatherLoading: Boolean = false,
    val weatherError: String? = null,
    val weatherValidAtMillis: Long = 0L,
    val weatherUpdatedAtMillis: Long = 0L,
    val isWeatherStale: Boolean = false,
    val isWeatherFromCache: Boolean = false,
    val autoRefreshIntervalMinutes: Int = 60,
    val batteryPercent: Int = 85,
    val isCharging: Boolean = false,
    val batteryTempC: Float = 37.0f,
    val batteryVoltageMv: Int = 0,
    val batteryTechnology: String = "",
    val batteryHealthLabel: String = "Tốt",
    val chargeSourceLabel: String = "Pin",
    val socTempC: Float? = null,
    val deviceTempLabel: String = "Không hỗ trợ cảm biến ngoài",
    val thermalStatusLabel: String = "Bình thường",
    val ramUsedPercent: Int = 52,
    val ramUsedGb: Float = 0f,
    val ramTotalGb: Float = 0f,
    val ramFreeGb: Float = 0f,
    val isLowRamState: Boolean = false,
    val ramHistory: List<Float> = listOf(38f, 44f, 41f, 56f, 48f, 62f, 46f, 54f, 49f, 58f, 51f, 52f),
    val storageUsedPercent: Int = 20,
    val storageUsedGb: Float = 0f,
    val storageFreeGb: Float = 0f,
    val storageTotalGb: Float = 0f,
    val useFahrenheit: Boolean = false,
    val windSpeedUnit: WindSpeedUnit = WindSpeedUnit.KMH,
    val themeMode: AppThemeMode = AppThemeMode.DARK,
    val panelOpacity: Float = 0.10f,
    val customization: WidgetCustomizationConfig = WidgetCustomizationConfig(),
    val lastUpdatedMillis: Long = System.currentTimeMillis(),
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

object HudTelemetryMetrics {

    private val BAT_GREEN = rgb(44, 230, 118)   // 100%
    private val BAT_YELLOW = rgb(250, 204, 21)  // 50%
    private val BAT_RED = rgb(239, 68, 68)      // 1%

    private val TEMP_DEEP_BLUE = rgb(22, 82, 232) // < 32.0°C (deepest blue)
    private val TEMP_YELLOW = rgb(250, 204, 21)   // 36.0°C (warm mid-point)
    private val TEMP_RED = rgb(255, 59, 48)       // >= 40.0°C (hot red)

    fun resolveBatteryColorArgb(percent: Int): Int {
        val p = percent.coerceIn(1, 100)
        return if (p >= 50) {
            val t = (100 - p) / 50f
            lerpRgb(BAT_GREEN, BAT_YELLOW, t)
        } else {
            val t = (50 - p) / 49f
            lerpRgb(BAT_YELLOW, BAT_RED, t)
        }
    }

    fun resolveBatteryHighlightArgb(percent: Int): Int {
        return lerpRgb(resolveBatteryColorArgb(percent), 0xFFFFFFFF.toInt(), 0.42f)
    }

    fun resolveTemperatureColorArgb(tempC: Float): Int {
        return when {
            tempC < 32.0f -> TEMP_DEEP_BLUE
            tempC <= 36.0f -> {
                val t = ((tempC - 32.0f) / 4.0f).coerceIn(0f, 1f)
                lerpRgb(TEMP_DEEP_BLUE, TEMP_YELLOW, t)
            }
            tempC < 40.0f -> {
                val t = ((tempC - 36.0f) / 4.0f).coerceIn(0f, 1f)
                lerpRgb(TEMP_YELLOW, TEMP_RED, t)
            }
            else -> TEMP_RED
        }
    }

    fun resolveTemperatureHighlightArgb(tempC: Float): Int {
        val base = resolveTemperatureColorArgb(tempC)
        return if (tempC < 32.0f) {
            lerpRgb(base, rgb(165, 220, 255), 0.52f)
        } else {
            lerpRgb(base, 0xFFFFFFFF.toInt(), 0.40f)
        }
    }

    fun resolveTemperatureStatusLabel(tempC: Float): String {
        val tenths = (tempC * 10f).roundToInt()
        return when {
            tenths < 320 -> "Mát"
            tenths <= 399 -> "Ấm"
            else -> "Nóng"
        }
    }

    fun formatWindDirection(degrees: Int?): String {
        if (degrees == null) return "--"
        val normalized = ((degrees % 360) + 360) % 360
        val dirs = arrayOf("Bắc", "Đông Bắc", "Đông", "Đông Nam", "Nam", "Tây Nam", "Tây", "Tây Bắc")
        val index = ((normalized + 22.5f) / 45f).toInt() % 8
        return "${dirs[index]} ($normalized°)"
    }

    fun formatUvCategory(uv: Float?): String {
        if (uv == null) return "--"
        return when {
            uv < 3f -> "Thấp"
            uv < 6f -> "Trung bình"
            uv < 8f -> "Cao"
            uv < 11f -> "Rất cao"
            else -> "Nguy hại"
        }
    }

    fun formatGbValue(gb: Float): String {
        if (gb <= 0f) return "0"
        return if (gb >= 100f) {
            gb.roundToInt().toString()
        } else {
            val tenths = (gb * 10f).roundToInt()
            if (tenths % 10 == 0) {
                (tenths / 10).toString()
            } else {
                String.format(Locale.US, "%.1f", tenths / 10f)
            }
        }
    }

    fun formatCapacityRatio(usedGb: Float, totalGb: Float): String {
        if (totalGb <= 0f) return "--/--G"
        return "${formatGbValue(usedGb)}/${formatGbValue(totalGb)}G"
    }

    fun lerpRgb(fromColor: Int, toColor: Int, fraction: Float): Int {
        val t = fraction.coerceIn(0f, 1f)
        val inv = 1f - t
        val r = (red(fromColor) * inv + red(toColor) * t).roundToInt().coerceIn(0, 255)
        val g = (green(fromColor) * inv + green(toColor) * t).roundToInt().coerceIn(0, 255)
        val b = (blue(fromColor) * inv + blue(toColor) * t).roundToInt().coerceIn(0, 255)
        return rgb(r, g, b)
    }

    fun withAlpha(color: Int, alpha: Int): Int {
        val a = alpha.coerceIn(0, 255)
        return (a shl 24) or (color and 0x00FFFFFF)
    }

    private fun rgb(r: Int, g: Int, b: Int): Int {
        return (0xFF shl 24) or ((r and 0xFF) shl 16) or ((g and 0xFF) shl 8) or (b and 0xFF)
    }

    private fun red(color: Int): Int = (color ushr 16) and 0xFF
    private fun green(color: Int): Int = (color ushr 8) and 0xFF
    private fun blue(color: Int): Int = color and 0xFF
}

