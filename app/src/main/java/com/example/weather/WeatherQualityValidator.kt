package com.example.weather

import android.util.Log
import com.example.model.FullWeatherBundle
import com.example.model.WeatherDataSource
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

sealed interface WeatherParseResult<out T> {
    data class Success<T>(val value: T) : WeatherParseResult<T>
    data class Failure(val reason: String) : WeatherParseResult<Nothing>
}

sealed interface WeatherValidationResult {
    data class Valid(val bundle: FullWeatherBundle) : WeatherValidationResult
    data class Invalid(val reason: String) : WeatherValidationResult
}

/**
 * Validates weather bundles before accepting a primary or fallback provider.
 * Rejects missing/implausible values, unsupported WMO codes, coordinate mismatches,
 * and stale or overly future-skewed timestamps without logging raw GPS coordinates.
 */
object WeatherQualityValidator {

    private const val TAG = "WeatherQualityValidator"

    const val MIN_VALID_TEMP_C = -60
    const val MAX_VALID_TEMP_C = 60
    const val MAX_MODEL_GRID_DISTANCE_KM = 35.0
    const val SAME_WEATHER_AREA_MAX_KM = 5.0

    const val FORECAST_MAX_PAST_AGE_MS = 3L * 3600_000L
    const val FORECAST_MAX_FUTURE_LEAD_MS = 90L * 60_000L
    const val OBSERVATION_MAX_PAST_AGE_MS = 3L * 3600_000L
    const val OBSERVATION_MAX_FUTURE_LEAD_MS = 15L * 60_000L
    const val OFFLINE_SYSTEM_MAX_PAST_AGE_MS = 6L * 3600_000L

    val SUPPORTED_WMO_CODES: Set<Int> = setOf(
        0, 1, 2, 3,
        45, 48,
        51, 53, 55, 56, 57,
        61, 63, 65, 66, 67,
        71, 73, 75, 77,
        80, 81, 82, 85, 86,
        95, 96, 99
    )

    fun isSupportedWmoCode(code: Int): Boolean = code in SUPPORTED_WMO_CODES

    fun validateBundle(
        bundle: FullWeatherBundle,
        requestedLatitude: Double?,
        requestedLongitude: Double?,
        nowMillis: Long,
        maxGridDistanceKm: Double = MAX_MODEL_GRID_DISTANCE_KM
    ): WeatherValidationResult {
        if (bundle.source == WeatherDataSource.UNAVAILABLE) {
            return WeatherValidationResult.Invalid("Nguồn thời tiết ở trạng thái UNAVAILABLE")
        }
        if (bundle.currentTempC !in MIN_VALID_TEMP_C..MAX_VALID_TEMP_C) {
            return WeatherValidationResult.Invalid("Nhiệt độ hiện tại ngoài ngưỡng hợp lệ (${bundle.currentTempC}°C)")
        }
        if (!isSupportedWmoCode(bundle.weatherCode)) {
            return WeatherValidationResult.Invalid("Mã thời tiết WMO không được hỗ trợ (${bundle.weatherCode})")
        }
        if (bundle.conditionLabel.isBlank()) {
            return WeatherValidationResult.Invalid("Thiếu mô tả trạng thái thời tiết")
        }

        val hi = bundle.highTempC
        val lo = bundle.lowTempC
        if (hi != null) {
            if (hi !in MIN_VALID_TEMP_C..MAX_VALID_TEMP_C) {
                return WeatherValidationResult.Invalid("Nhiệt độ cao nhất ngoài ngưỡng hợp lệ ($hi°C)")
            }
            if (bundle.currentTempC > hi + 2) {
                return WeatherValidationResult.Invalid("Nhiệt độ hiện tại vượt quá nhiệt độ cao nhất")
            }
        }
        if (lo != null) {
            if (lo !in MIN_VALID_TEMP_C..MAX_VALID_TEMP_C) {
                return WeatherValidationResult.Invalid("Nhiệt độ thấp nhất ngoài ngưỡng hợp lệ ($lo°C)")
            }
            if (bundle.currentTempC < lo - 2) {
                return WeatherValidationResult.Invalid("Nhiệt độ hiện tại thấp hơn nhiệt độ thấp nhất")
            }
        }
        if (hi != null && lo != null && hi < lo) {
            return WeatherValidationResult.Invalid("Nhiệt độ cao nhất nhỏ hơn thấp nhất ($hi < $lo)")
        }

        bundle.apparentTempC?.let { at ->
            if (!at.isFinite() || at !in -75f..75f) {
                return WeatherValidationResult.Invalid("Nhiệt độ cảm giác không hợp lệ")
            }
        }
        bundle.humidityPercent?.let { hum ->
            if (hum !in 0..100) {
                return WeatherValidationResult.Invalid("Độ ẩm ngoài ngưỡng 0..100% ($hum)")
            }
        }
        bundle.windSpeedKmh?.let { wind ->
            if (!wind.isFinite() || wind !in 0f..250f) {
                return WeatherValidationResult.Invalid("Tốc độ gió ngoài ngưỡng hợp lệ")
            }
        }
        bundle.surfacePressureHpa?.let { pressure ->
            if (!pressure.isFinite() || pressure !in 850f..1085f) {
                return WeatherValidationResult.Invalid("Áp suất khí quyển ngoài ngưỡng hợp lệ")
            }
        }
        bundle.uvIndex?.let { uv ->
            if (!uv.isFinite() || uv !in 0f..18f) {
                return WeatherValidationResult.Invalid("Chỉ số UV ngoài ngưỡng hợp lệ")
            }
        }
        bundle.precipitationProbPercent?.let { prob ->
            if (prob !in 0..100) {
                return WeatherValidationResult.Invalid("Xác suất mưa ngoài ngưỡng 0..100%")
            }
        }
        bundle.precipitationMm?.let { mm ->
            if (!mm.isFinite() || mm !in 0f..500f) {
                return WeatherValidationResult.Invalid("Lượng mưa ngoài ngưỡng hợp lệ")
            }
        }

        val respLat = bundle.latitude
        val respLon = bundle.longitude
        if (respLat != null && respLon != null &&
            requestedLatitude != null && requestedLongitude != null &&
            requestedLatitude.isFinite() && requestedLongitude.isFinite()
        ) {
            if (!respLat.isFinite() || !respLon.isFinite() ||
                respLat !in -90.0..90.0 || respLon !in -180.0..180.0
            ) {
                return WeatherValidationResult.Invalid("Tọa độ phản hồi không hợp lệ")
            }
            val distKm = haversineKm(requestedLatitude, requestedLongitude, respLat, respLon)
            if (distKm > maxGridDistanceKm) {
                return WeatherValidationResult.Invalid("Tọa độ phản hồi lệch quá xa vị trí yêu cầu (${distKm.toInt()} km)")
            }
        }

        if (bundle.validAtMillis <= 0L) {
            return WeatherValidationResult.Invalid("Thiếu thời gian hiệu lực (validAt) của dữ liệu thời tiết")
        }

        val (maxPastAgeMs, maxFutureLeadMs) = when (bundle.source) {
            WeatherDataSource.WEATHER_API_PRIMARY,
            WeatherDataSource.MET_NORWAY_PRIMARY,
            WeatherDataSource.OPEN_METEO_FALLBACK,
            WeatherDataSource.LIVE_OPEN_METEO,
            WeatherDataSource.FORECAST_FALLBACK,
            WeatherDataSource.MULTI_SOURCE_CONSENSUS ->
                FORECAST_MAX_PAST_AGE_MS to FORECAST_MAX_FUTURE_LEAD_MS
            WeatherDataSource.WTTR_FALLBACK,
            WeatherDataSource.METAR_OBSERVATION ->
                OBSERVATION_MAX_PAST_AGE_MS to OBSERVATION_MAX_FUTURE_LEAD_MS
            WeatherDataSource.HONOR_SYSTEM_WEATHER ->
                OFFLINE_SYSTEM_MAX_PAST_AGE_MS to OBSERVATION_MAX_FUTURE_LEAD_MS
            WeatherDataSource.CACHED_OFFLINE,
            WeatherDataSource.UNAVAILABLE ->
                FORECAST_MAX_PAST_AGE_MS to OBSERVATION_MAX_FUTURE_LEAD_MS
        }

        val ageMs = nowMillis - bundle.validAtMillis
        if (ageMs > maxPastAgeMs) {
            val mins = ageMs / 60_000L
            return WeatherValidationResult.Invalid("Dữ liệu quá cũ (${mins} phút trước)")
        }
        val futureLeadMs = bundle.validAtMillis - nowMillis
        if (futureLeadMs > maxFutureLeadMs) {
            val mins = futureLeadMs / 60_000L
            return WeatherValidationResult.Invalid("Thời gian dữ liệu nằm quá xa ở tương lai (+${mins} phút)")
        }

        return WeatherValidationResult.Valid(bundle)
    }

    fun isSameWeatherArea(
        lat1: Double?,
        lon1: Double?,
        lat2: Double?,
        lon2: Double?,
        maxKm: Double = SAME_WEATHER_AREA_MAX_KM
    ): Boolean {
        if (lat1 == null || lon1 == null || lat2 == null || lon2 == null) return false
        if (!lat1.isFinite() || !lon1.isFinite() || !lat2.isFinite() || !lon2.isFinite()) return false
        return haversineKm(lat1, lon1, lat2, lon2) <= maxKm
    }

    fun haversineKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val earthRadiusKm = 6371.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2).pow(2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2).pow(2)
        val c = 2 * atan2(sqrt(a), sqrt(1 - a))
        return earthRadiusKm * c
    }

    private val QUERY_COORD_REGEX =
        Regex("(lat|lon|latitude|longitude|q)=[-+]?\\d+(?:\\.\\d+)?(?:,[-+]?\\d+(?:\\.\\d+)?)?", RegexOption.IGNORE_CASE)
    private val QUERY_SECRET_REGEX =
        Regex("(key|api_key|apikey|appid|token)=[^&\\s]+", RegexOption.IGNORE_CASE)
    private val URL_QUERY_REGEX =
        Regex("(https?://[^\\s?]+)\\?[^\\s]+", RegexOption.IGNORE_CASE)

    fun sanitizeDiagnosticMessage(raw: String?): String {
        val text = raw?.trim().orEmpty()
        if (text.isBlank()) return "lỗi không xác định"
        return text
            .replace(URL_QUERY_REGEX) { "${it.groupValues[1]}?[redacted]" }
            .replace(QUERY_SECRET_REGEX) { "${it.groupValues[1]}=[redacted]" }
            .replace(QUERY_COORD_REGEX) { "${it.groupValues[1]}=[redacted]" }
    }

    fun logRejection(sourceName: String, reason: String) {
        val safeReason = sanitizeDiagnosticMessage(reason)
        runCatching {
            Log.w(TAG, "Rejected weather source=$sourceName reason=$safeReason")
        }
    }
}
