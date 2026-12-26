package com.example.weather

import android.content.Context
import com.example.model.DailyForecastPoint
import com.example.model.FullWeatherBundle
import com.example.model.HourlyForecastPoint
import com.example.model.WeatherDataSource
import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import okhttp3.OkHttpClient
import retrofit2.HttpException
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.Query
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

// ==================== WeatherAPI.com Forecast DTOs ====================

@JsonClass(generateAdapter = true)
data class WeatherApiForecastResponse(
    val location: WeatherApiLocationDto? = null,
    val current: WeatherApiCurrentDto? = null,
    val forecast: WeatherApiForecastDto? = null,
    val alerts: WeatherApiAlertsWrapperDto? = null
)

@JsonClass(generateAdapter = true)
data class WeatherApiLocationDto(
    val name: String? = null,
    val region: String? = null,
    val country: String? = null,
    val lat: Double? = null,
    val lon: Double? = null,
    @Json(name = "tz_id") val tzId: String? = null,
    @Json(name = "localtime_epoch") val localtimeEpoch: Long? = null
)

@JsonClass(generateAdapter = true)
data class WeatherApiConditionDto(
    val text: String? = null,
    val icon: String? = null,
    val code: Int? = null
)

@JsonClass(generateAdapter = true)
data class WeatherApiCurrentDto(
    @Json(name = "last_updated_epoch") val lastUpdatedEpoch: Long? = null,
    @Json(name = "last_updated") val lastUpdated: String? = null,
    @Json(name = "temp_c") val tempC: Double? = null,
    @Json(name = "is_day") val isDay: Int? = null,
    val condition: WeatherApiConditionDto? = null,
    @Json(name = "wind_kph") val windKph: Double? = null,
    @Json(name = "wind_degree") val windDegree: Int? = null,
    @Json(name = "pressure_mb") val pressureMb: Double? = null,
    @Json(name = "precip_mm") val precipMm: Double? = null,
    val humidity: Int? = null,
    val cloud: Int? = null,
    @Json(name = "feelslike_c") val feelslikeC: Double? = null,
    @Json(name = "vis_km") val visKm: Double? = null,
    val uv: Double? = null
)

@JsonClass(generateAdapter = true)
data class WeatherApiForecastDto(
    val forecastday: List<WeatherApiForecastDayDto>? = null
)

@JsonClass(generateAdapter = true)
data class WeatherApiForecastDayDto(
    val date: String? = null,
    val day: WeatherApiDayDto? = null,
    val astro: WeatherApiAstroDto? = null,
    val hour: List<WeatherApiHourDto>? = null
)

@JsonClass(generateAdapter = true)
data class WeatherApiDayDto(
    @Json(name = "maxtemp_c") val maxtempC: Double? = null,
    @Json(name = "mintemp_c") val mintempC: Double? = null,
    @Json(name = "maxwind_kph") val maxwindKph: Double? = null,
    @Json(name = "totalprecip_mm") val totalprecipMm: Double? = null,
    @Json(name = "daily_will_it_rain") val dailyWillItRain: Int? = null,
    @Json(name = "daily_chance_of_rain") val dailyChanceOfRain: Int? = null,
    val condition: WeatherApiConditionDto? = null,
    val uv: Double? = null
)

@JsonClass(generateAdapter = true)
data class WeatherApiAstroDto(
    val sunrise: String? = null,
    val sunset: String? = null
)

@JsonClass(generateAdapter = true)
data class WeatherApiHourDto(
    @Json(name = "time_epoch") val timeEpoch: Long? = null,
    val time: String? = null,
    @Json(name = "temp_c") val tempC: Double? = null,
    @Json(name = "is_day") val isDay: Int? = null,
    val condition: WeatherApiConditionDto? = null,
    @Json(name = "wind_kph") val windKph: Double? = null,
    @Json(name = "precip_mm") val precipMm: Double? = null,
    val humidity: Int? = null,
    val cloud: Int? = null,
    @Json(name = "feelslike_c") val feelslikeC: Double? = null,
    @Json(name = "will_it_rain") val willItRain: Int? = null,
    @Json(name = "chance_of_rain") val chanceOfRain: Int? = null,
    @Json(name = "vis_km") val visKm: Double? = null,
    val uv: Double? = null
)

@JsonClass(generateAdapter = true)
data class WeatherApiAlertsWrapperDto(
    val alert: List<WeatherApiAlertDto>? = null
)

@JsonClass(generateAdapter = true)
data class WeatherApiAlertDto(
    val headline: String? = null,
    val severity: String? = null,
    val event: String? = null
)

data class WeatherApiFetchedData(
    val bundle: FullWeatherBundle,
    val currentCloudCoverPercent: Float?,
    val visibilityKm: Float?,
    val alertCount: Int
)

class WeatherApiFetchException(
    val httpCode: Int? = null,
    message: String
) : IllegalStateException(message)

sealed class WeatherApiKeyTestResult {
    data object Valid : WeatherApiKeyTestResult()
    data class Invalid(val httpCode: Int? = null, val reason: String) : WeatherApiKeyTestResult()
    data class NetworkError(val reason: String) : WeatherApiKeyTestResult()
}

interface WeatherApiComForecastApi {
    @GET("v1/forecast.json")
    suspend fun getForecast(
        @Query("key") apiKey: String,
        @Query("q") queryCoords: String,
        @Query("days") days: Int = 3,
        @Query("aqi") aqi: String = "no",
        @Query("alerts") alerts: String = "yes",
        @Query("lang") lang: String = "vi",
        @Header("Cache-Control") cacheControl: String? = null
    ): WeatherApiForecastResponse
}

/**
 * Secondary weather provider 1 client for WeatherAPI.com Forecast API.
 * Strictly maps WeatherAPI condition codes into existing WMO codes supported by
 * [WeatherQualityValidator] and [com.example.model.WeatherEffectType], without
 * using precipitation probability to infer active rainfall.
 */
object WeatherApiComClient {

    private val PLACEHOLDER_KEYS = setOf(
        "MY_WEATHER_API_KEY",
        "YOUR_WEATHER_API_KEY",
        "WEATHER_API_KEY",
        "REPLACE_ME"
    )

    internal const val LEGACY_CACHE_DIR_NAME = "weather_api_http_cache"

    @Volatile
    private var legacyCachePurged: Boolean = false

    /**
     * WeatherAPI.com authenticates via a URL query parameter (`?key=...`), so OkHttp disk
     * caching is intentionally disabled to prevent persisting the API key in plain text.
     * Calling this removes any legacy cache directory left by older builds.
     * In-app weather caching in WeatherFusionEngine and HudPreferencesRepository stays active.
     */
    @Synchronized
    fun initCache(context: Context) {
        purgeLegacyHttpCache(context)
    }

    @Synchronized
    fun purgeLegacyHttpCache(context: Context): Boolean {
        val dir = File(context.applicationContext.cacheDir, LEGACY_CACHE_DIR_NAME)
        val removed = if (dir.exists()) {
            runCatching { dir.deleteRecursively() }.getOrDefault(false)
        } else {
            true
        }
        legacyCachePurged = removed
        return removed
    }

    internal fun isCacheInitialized(): Boolean = legacyCachePurged

    internal fun hasHttpCache(): Boolean = okHttpClient.cache != null

    internal fun cacheDirPathForTests(): String? = null

    private val moshi: Moshi by lazy {
        Moshi.Builder().build()
    }

    private val okHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .build()
    }

    private val api: WeatherApiComForecastApi by lazy {
        Retrofit.Builder()
            .baseUrl("https://api.weatherapi.com/")
            .client(okHttpClient)
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()
            .create(WeatherApiComForecastApi::class.java)
    }

    fun isKeyConfigured(rawKey: String = WeatherApiKeyStore.getCachedKey()): Boolean {
        val trimmed = rawKey.trim()
        return trimmed.isNotEmpty() && trimmed.uppercase(Locale.US) !in PLACEHOLDER_KEYS
    }

    suspend fun testApiKey(
        rawKey: String,
        latitude: Double = 21.0285,
        longitude: Double = 105.8542,
        fetcher: suspend (key: String, queryCoords: String) -> WeatherApiForecastResponse = { key, coords ->
            api.getForecast(
                apiKey = key,
                queryCoords = coords,
                days = 1,
                aqi = "no",
                alerts = "no",
                lang = "vi",
                cacheControl = "no-cache"
            )
        }
    ): WeatherApiKeyTestResult {
        val trimmed = rawKey.trim()
        if (!isKeyConfigured(trimmed)) {
            return WeatherApiKeyTestResult.Invalid(httpCode = 401, reason = "Khóa rỗng hoặc không hợp lệ")
        }
        val queryCoords = String.format(Locale.US, "%.4f,%.4f", latitude, longitude)
        return try {
            val response = fetcher(trimmed, queryCoords)
            if (response.current?.tempC != null && response.current.condition?.code != null) {
                WeatherApiKeyTestResult.Valid
            } else {
                WeatherApiKeyTestResult.NetworkError("Phản hồi thiếu dữ liệu thời tiết hiện tại")
            }
        } catch (httpErr: HttpException) {
            val code = httpErr.code()
            if (code == 401 || code == 403) {
                WeatherApiKeyTestResult.Invalid(httpCode = code, reason = "HTTP $code")
            } else {
                WeatherApiKeyTestResult.NetworkError("HTTP $code")
            }
        } catch (err: WeatherApiFetchException) {
            val safe = WeatherApiKeyStore.sanitizeMessage(err.message, trimmed)
            if (err.httpCode == 401 || err.httpCode == 403) {
                WeatherApiKeyTestResult.Invalid(httpCode = err.httpCode, reason = safe)
            } else {
                WeatherApiKeyTestResult.NetworkError(safe.ifBlank { "Lỗi máy chủ" })
            }
        } catch (cancel: kotlinx.coroutines.CancellationException) {
            throw cancel
        } catch (err: Throwable) {
            val safe = WeatherApiKeyStore.sanitizeMessage(err.message, trimmed)
                .ifBlank { err.javaClass.simpleName }
            WeatherApiKeyTestResult.NetworkError(safe)
        }
    }

    suspend fun fetchForecastWithMetadata(
        latitude: Double,
        longitude: Double,
        forceRefresh: Boolean = false,
        apiKey: String = WeatherApiKeyStore.getCachedKey()
    ): WeatherApiFetchedData {
        if (!isKeyConfigured(apiKey)) {
            throw WeatherApiFetchException(httpCode = 401, message = "Khóa WeatherAPI.com chưa được cấu hình")
        }
        val trimmedKey = apiKey.trim()
        val queryCoords = String.format(Locale.US, "%.4f,%.4f", latitude, longitude)
        val response = try {
            api.getForecast(
                apiKey = trimmedKey,
                queryCoords = queryCoords,
                days = 3,
                aqi = "no",
                alerts = "yes",
                lang = "vi",
                cacheControl = if (forceRefresh) "no-cache" else null
            )
        } catch (httpErr: HttpException) {
            throw WeatherApiFetchException(
                httpCode = httpErr.code(),
                message = "WeatherAPI.com HTTP ${httpErr.code()}"
            )
        } catch (cancel: kotlinx.coroutines.CancellationException) {
            throw cancel
        } catch (err: Throwable) {
            val safe = WeatherApiKeyStore.sanitizeMessage(err.message, trimmedKey)
                .ifBlank { err.javaClass.simpleName }
            throw WeatherApiFetchException(message = "WeatherAPI.com lỗi kết nối: $safe")
        }
        val now = System.currentTimeMillis()
        val parsed = parseWeatherApiResponseStrict(
            response = response,
            requestedLatitude = latitude,
            requestedLongitude = longitude,
            nowMillis = now
        )
        val bundle = when (parsed) {
            is WeatherParseResult.Success -> parsed.value
            is WeatherParseResult.Failure -> throw WeatherApiFetchException(message = parsed.reason)
        }
        val cloud = response.current?.cloud?.toFloat()?.coerceIn(0f, 100f)
        val visKm = response.current?.visKm?.toFloat()?.takeIf { it.isFinite() && it >= 0f }
        val alertCount = response.alerts?.alert?.size ?: 0
        return WeatherApiFetchedData(
            bundle = bundle,
            currentCloudCoverPercent = cloud,
            visibilityKm = visKm,
            alertCount = alertCount
        )
    }

    fun parseWeatherApiResponseStrict(
        response: WeatherApiForecastResponse,
        requestedLatitude: Double? = null,
        requestedLongitude: Double? = null,
        nowMillis: Long = System.currentTimeMillis()
    ): WeatherParseResult<FullWeatherBundle> {
        val current = response.current
            ?: return WeatherParseResult.Failure("WeatherAPI.com thiếu đối tượng current")

        val rawTemp = current.tempC
        if (rawTemp == null || !rawTemp.isFinite()) {
            return WeatherParseResult.Failure("WeatherAPI.com thiếu nhiệt độ hiện tại")
        }
        val currentTemp = rawTemp.roundToInt()
        if (currentTemp !in WeatherQualityValidator.MIN_VALID_TEMP_C..WeatherQualityValidator.MAX_VALID_TEMP_C) {
            return WeatherParseResult.Failure("WeatherAPI.com nhiệt độ ngoài ngưỡng ($currentTemp°C)")
        }

        val conditionCode = current.condition?.code
            ?: return WeatherParseResult.Failure("WeatherAPI.com thiếu condition.code")
        val wmoCode = mapWeatherApiCodeToWmoOrNull(conditionCode)
            ?: return WeatherParseResult.Failure("WeatherAPI.com mã thời tiết không hỗ trợ ($conditionCode)")

        val lastUpdatedEpoch = current.lastUpdatedEpoch
            ?: return WeatherParseResult.Failure("WeatherAPI.com thiếu last_updated_epoch")
        val validAtMillis = lastUpdatedEpoch * 1000L

        val respLat = response.location?.lat?.takeIf { it.isFinite() && it in -90.0..90.0 }
        val respLon = response.location?.lon?.takeIf { it.isFinite() && it in -180.0..180.0 }
        if (respLat != null && respLon != null &&
            requestedLatitude != null && requestedLongitude != null &&
            requestedLatitude.isFinite() && requestedLongitude.isFinite()
        ) {
            val distKm = WeatherQualityValidator.haversineKm(
                requestedLatitude,
                requestedLongitude,
                respLat,
                respLon
            )
            if (distKm > WeatherQualityValidator.MAX_MODEL_GRID_DISTANCE_KM) {
                return WeatherParseResult.Failure("WeatherAPI.com tọa độ phản hồi lệch quá xa (${distKm.toInt()} km)")
            }
        }

        val tz = resolveTimeZone(response.location?.tzId)
        val forecastDays = response.forecast?.forecastday.orEmpty()
        val hourlyList = parseHourlyPoints(forecastDays, validAtMillis, tz)
        val dailyList = parseDailyPoints(forecastDays, tz)
        val todayDaily = dailyList.firstOrNull()
        val nextForecastHour = hourlyList.firstOrNull()

        val isDay = current.isDay?.let { it == 1 } ?: run {
            val cal = Calendar.getInstance(tz).apply { timeInMillis = validAtMillis }
            cal.get(Calendar.HOUR_OF_DAY) in 6..17
        }

        // Current observation values stay strictly sourced from `current` (no forecast rain override)
        val apparentTemp = current.feelslikeC?.toFloat()?.takeIf { it.isFinite() }
        val humidity = current.humidity?.takeIf { it in 0..100 }
        val windSpeed = current.windKph?.toFloat()?.takeIf { it.isFinite() && it >= 0f }
        val windDir = current.windDegree?.let { ((it % 360) + 360) % 360 }
        val pressure = current.pressureMb?.toFloat()?.takeIf { it.isFinite() && it in 850f..1085f }
        val currentPrecipMm = current.precipMm?.toFloat()?.takeIf { it.isFinite() && it >= 0f }
        val uvIndex = current.uv?.takeIf { it.isFinite() && it in 0.0..18.0 }?.toFloat()

        // Rain probability is strictly forecast data (never used to decide current raining condition)
        val forecastPrecipProb = (nextForecastHour?.precipitationProbPercent ?: todayDaily?.precipitationProbMax)
            ?.coerceIn(0, 100)

        val rawHigh = todayDaily?.maxTempC?.roundToInt()
            ?: hourlyList.take(24).takeIf { it.isNotEmpty() }?.maxOfOrNull { it.tempC.roundToInt() }
        val rawLow = todayDaily?.minTempC?.roundToInt()
            ?: hourlyList.take(24).takeIf { it.isNotEmpty() }?.minOfOrNull { it.tempC.roundToInt() }

        val label = current.condition.text?.trim()?.takeIf { it.isNotBlank() }
            ?: OpenMeteoWeatherClient.mapWmoCodeToVietnamese(wmoCode, isDay)

        val bundle = FullWeatherBundle(
            currentTempC = currentTemp,
            apparentTempC = apparentTemp,
            highTempC = rawHigh?.let { maxOf(currentTemp, it) },
            lowTempC = rawLow?.let { minOf(currentTemp, it) },
            humidityPercent = humidity,
            windSpeedKmh = windSpeed,
            windDirectionDeg = windDir,
            surfacePressureHpa = pressure,
            precipitationProbPercent = forecastPrecipProb,
            precipitationMm = currentPrecipMm,
            uvIndex = uvIndex,
            sunriseLabel = todayDaily?.sunriseLabel ?: "--:--",
            sunsetLabel = todayDaily?.sunsetLabel ?: "--:--",
            weatherCode = wmoCode,
            isDay = isDay,
            conditionLabel = label,
            source = WeatherDataSource.WEATHER_API_PRIMARY,
            sourceSummary = "WeatherAPI.com",
            hourly = hourlyList,
            daily = dailyList,
            latitude = respLat,
            longitude = respLon,
            validAtMillis = validAtMillis,
            fetchedAtMillis = nowMillis
        )
        return WeatherParseResult.Success(bundle)
    }

    private fun parseHourlyPoints(
        forecastDays: List<WeatherApiForecastDayDto>,
        referenceMillis: Long,
        tz: TimeZone
    ): List<HourlyForecastPoint> {
        val allHours = forecastDays.flatMap { it.hour.orEmpty() }
        if (allHours.isEmpty()) return emptyList()

        // Start from the active hour slot [T, T+1h)
        val startEpochSec = (referenceMillis / 1000L) - 3599L
        val startIdx = allHours.indexOfFirst { (it.timeEpoch ?: Long.MIN_VALUE) >= startEpochSec }
            .takeIf { it >= 0 } ?: 0

        val result = ArrayList<HourlyForecastPoint>(24)
        for (i in startIdx until allHours.size) {
            if (result.size >= 24) break
            val h = allHours[i]
            val temp = h.tempC?.takeIf { it.isFinite() } ?: continue
            val wmo = mapWeatherApiCodeToWmoOrNull(h.condition?.code) ?: continue
            val rawTime = h.time.orEmpty()
            val iso = if (rawTime.contains(' ')) rawTime.replace(' ', 'T') else rawTime
            val hourLabel = iso.substringAfter('T', iso).take(5).ifBlank { iso }
            val fallbackDay = h.timeEpoch?.let {
                Calendar.getInstance(tz).apply { timeInMillis = it * 1000L }.get(Calendar.HOUR_OF_DAY) in 6..17
            } ?: true
            result.add(
                HourlyForecastPoint(
                    isoTime = iso,
                    hourLabel = hourLabel,
                    tempC = temp.toFloat(),
                    apparentTempC = (h.feelslikeC?.takeIf { it.isFinite() } ?: temp).toFloat(),
                    humidityPercent = h.humidity?.coerceIn(0, 100) ?: 0,
                    precipitationProbPercent = h.chanceOfRain?.coerceIn(0, 100) ?: 0,
                    precipitationMm = (h.precipMm?.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0).toFloat(),
                    weatherCode = wmo,
                    windSpeedKmh = (h.windKph?.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0).toFloat(),
                    uvIndex = (h.uv?.takeIf { it.isFinite() && it in 0.0..18.0 } ?: 0.0).toFloat(),
                    isDay = h.isDay?.let { it == 1 } ?: fallbackDay
                )
            )
        }
        return result
    }

    private fun parseDailyPoints(
        forecastDays: List<WeatherApiForecastDayDto>,
        tz: TimeZone
    ): List<DailyForecastPoint> {
        if (forecastDays.isEmpty()) return emptyList()
        val parser = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            timeZone = tz
            isLenient = false
        }
        val cal = Calendar.getInstance(tz)
        val result = ArrayList<DailyForecastPoint>(forecastDays.size)
        for (item in forecastDays) {
            val dateStr = item.date?.trim().orEmpty()
            if (dateStr.isBlank()) continue
            val day = item.day ?: continue
            val maxT = day.maxtempC?.takeIf { it.isFinite() } ?: continue
            val minT = day.mintempC?.takeIf { it.isFinite() } ?: continue
            val wmo = mapWeatherApiCodeToWmoOrNull(day.condition?.code) ?: continue
            val dayLabel = if (result.isEmpty()) {
                "Hôm nay"
            } else {
                runCatching {
                    val d = parser.parse(dateStr)
                    if (d != null) {
                        cal.time = d
                        val dow = when (cal.get(Calendar.DAY_OF_WEEK)) {
                            Calendar.SUNDAY -> "CN"
                            Calendar.MONDAY -> "Thứ 2"
                            Calendar.TUESDAY -> "Thứ 3"
                            Calendar.WEDNESDAY -> "Thứ 4"
                            Calendar.THURSDAY -> "Thứ 5"
                            Calendar.FRIDAY -> "Thứ 6"
                            Calendar.SATURDAY -> "Thứ 7"
                            else -> ""
                        }
                        "$dow (${cal.get(Calendar.DAY_OF_MONTH)}/${cal.get(Calendar.MONTH) + 1})"
                    } else dateStr
                }.getOrDefault(dateStr)
            }
            result.add(
                DailyForecastPoint(
                    isoDate = dateStr,
                    dayLabel = dayLabel,
                    weatherCode = wmo,
                    maxTempC = maxOf(maxT, minT).toFloat(),
                    minTempC = minOf(maxT, minT).toFloat(),
                    sunriseLabel = formatAstroTo24Hour(item.astro?.sunrise),
                    sunsetLabel = formatAstroTo24Hour(item.astro?.sunset),
                    uvIndexMax = (day.uv?.takeIf { it.isFinite() && it in 0.0..18.0 } ?: 0.0).toFloat(),
                    precipitationProbMax = day.dailyChanceOfRain?.coerceIn(0, 100) ?: 0,
                    precipitationSumMm = (day.totalprecipMm?.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0).toFloat(),
                    windSpeedMaxKmh = (day.maxwindKph?.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0).toFloat()
                )
            )
        }
        return result
    }

    internal fun formatAstroTo24Hour(raw: String?): String {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isBlank()) return "--:--"
        val parsed = runCatching {
            SimpleDateFormat("hh:mm a", Locale.US).apply { isLenient = false }.parse(trimmed)
        }.getOrNull() ?: return if (trimmed.matches(Regex("\\d{2}:\\d{2}"))) trimmed else "--:--"
        return SimpleDateFormat("HH:mm", Locale.US).format(parsed)
    }

    private fun resolveTimeZone(tzId: String?): TimeZone {
        val id = tzId?.trim()
        if (!id.isNullOrBlank()) {
            val tz = TimeZone.getTimeZone(id)
            if (tz.id.equals(id, ignoreCase = true) || id.equals("UTC", true) || id.equals("GMT", true)) {
                return tz
            }
        }
        return TimeZone.getDefault()
    }

    /**
     * Maps official WeatherAPI.com condition codes into existing WMO codes
     * supported by [WeatherQualityValidator.SUPPORTED_WMO_CODES].
     * Never creates new weather states or inspects rain probability.
     */
    fun mapWeatherApiCodeToWmoOrNull(code: Int?): Int? {
        return when (code) {
            1000 -> 0 // Sunny / Clear
            1003 -> 2 // Partly cloudy
            1006 -> 3 // Cloudy
            1009 -> 3 // Overcast
            1030, 1135 -> 45 // Mist / Fog
            1147 -> 48 // Freezing fog
            1063, 1150, 1153, 1180, 1183, 1240 -> 53 // Patchy/light rain or drizzle
            1168, 1171 -> 56 // Freezing drizzle
            1186, 1189 -> 61 // Moderate rain
            1243 -> 81 // Moderate or heavy rain shower
            1192, 1195 -> 65 // Heavy rain
            1198 -> 66 // Light freezing rain
            1201 -> 67 // Moderate/heavy freezing rain
            1246 -> 82 // Torrential rain shower
            1066, 1069, 1072, 1114, 1204, 1207, 1210, 1213, 1249, 1252, 1255, 1261 -> 71 // Light snow / sleet
            1216, 1219, 1258, 1264 -> 73 // Moderate snow
            1117, 1222, 1225, 1237 -> 75 // Heavy snow / blizzard / ice pellets
            1087, 1273, 1276 -> 95 // Thundery outbreaks / rain with thunder
            1279, 1282 -> 96 // Snow with thunder
            else -> null
        }
    }
}
