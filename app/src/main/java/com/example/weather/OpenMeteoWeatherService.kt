package com.example.weather

import android.content.Context
import com.example.data.WeatherServiceClient
import com.example.model.CityOption
import com.example.model.DailyForecastPoint
import com.example.model.FullWeatherBundle
import com.example.model.HourlyForecastPoint
import com.example.model.WeatherDataSource
import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import okhttp3.Cache
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.Query
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

// ==================== Open-Meteo API DTOs ====================

@JsonClass(generateAdapter = true)
data class OpenMeteoForecastResponse(
    val latitude: Double? = null,
    val longitude: Double? = null,
    @Json(name = "utc_offset_seconds") val utcOffsetSeconds: Int? = null,
    val timezone: String? = null,
    val current: OpenMeteoCurrentDto? = null,
    val hourly: OpenMeteoHourlyDto? = null,
    val daily: OpenMeteoDailyDto? = null
)

@JsonClass(generateAdapter = true)
data class OpenMeteoCurrentDto(
    val time: String? = null,
    @Json(name = "temperature_2m") val temperature2m: Double? = null,
    @Json(name = "apparent_temperature") val apparentTemperature: Double? = null,
    @Json(name = "relative_humidity_2m") val relativeHumidity2m: Int? = null,
    val precipitation: Double? = null,
    val rain: Double? = null,
    val showers: Double? = null,
    @Json(name = "weather_code") val weatherCode: Int? = null,
    @Json(name = "cloud_cover") val cloudCover: Int? = null,
    @Json(name = "is_day") val isDay: Int? = null,
    @Json(name = "surface_pressure") val surfacePressure: Double? = null,
    @Json(name = "wind_speed_10m") val windSpeed10m: Double? = null,
    @Json(name = "wind_direction_10m") val windDirection10m: Int? = null,
    @Json(name = "uv_index") val uvIndex: Double? = null
)

@JsonClass(generateAdapter = true)
data class OpenMeteoHourlyDto(
    val time: List<String>? = null,
    @Json(name = "temperature_2m") val temperature2m: List<Double?>? = null,
    @Json(name = "apparent_temperature") val apparentTemperature: List<Double?>? = null,
    @Json(name = "relative_humidity_2m") val relativeHumidity2m: List<Int?>? = null,
    @Json(name = "precipitation_probability") val precipitationProbability: List<Int?>? = null,
    val precipitation: List<Double?>? = null,
    val rain: List<Double?>? = null,
    val showers: List<Double?>? = null,
    @Json(name = "weather_code") val weatherCode: List<Int?>? = null,
    @Json(name = "cloud_cover") val cloudCover: List<Int?>? = null,
    @Json(name = "wind_speed_10m") val windSpeed10m: List<Double?>? = null,
    @Json(name = "uv_index") val uvIndex: List<Double?>? = null,
    @Json(name = "is_day") val isDay: List<Int?>? = null
)

@JsonClass(generateAdapter = true)
data class OpenMeteoDailyDto(
    val time: List<String>? = null,
    @Json(name = "weather_code") val weatherCode: List<Int?>? = null,
    @Json(name = "temperature_2m_max") val temperature2mMax: List<Double?>? = null,
    @Json(name = "temperature_2m_min") val temperature2mMin: List<Double?>? = null,
    val sunrise: List<String>? = null,
    val sunset: List<String>? = null,
    @Json(name = "uv_index_max") val uvIndexMax: List<Double?>? = null,
    @Json(name = "precipitation_probability_max") val precipitationProbabilityMax: List<Int?>? = null,
    @Json(name = "precipitation_sum") val precipitationSum: List<Double?>? = null,
    @Json(name = "wind_speed_10m_max") val windSpeedMaxKmh: List<Double?>? = null
)

data class OpenMeteoFetchedData(
    val bundle: FullWeatherBundle,
    val currentCloudCoverPercent: Float?,
    val modelName: String
)

interface OpenMeteoForecastApi {
    @GET("v1/forecast")
    suspend fun getForecast(
        @Query("latitude") latitude: Double,
        @Query("longitude") longitude: Double,
        @Query("models") models: String = "best_match",
        @Query("timezone") timezone: String = "auto",
        @Query("forecast_days") forecastDays: Int = 7,
        @Query("temperature_unit") temperatureUnit: String = "celsius",
        @Query("wind_speed_unit") windSpeedUnit: String = "kmh",
        @Query("precipitation_unit") precipitationUnit: String = "mm",
        @Query("current") current: String =
            "temperature_2m,apparent_temperature,relative_humidity_2m,precipitation,rain,showers,weather_code,cloud_cover,is_day,surface_pressure,wind_speed_10m,wind_direction_10m,uv_index",
        @Query("hourly") hourly: String =
            "temperature_2m,apparent_temperature,relative_humidity_2m,precipitation_probability,precipitation,rain,showers,weather_code,cloud_cover,wind_speed_10m,uv_index,is_day",
        @Query("daily") daily: String =
            "weather_code,temperature_2m_max,temperature_2m_min,sunrise,sunset,uv_index_max,precipitation_probability_max,precipitation_sum,wind_speed_10m_max",
        @Header("Cache-Control") cacheControl: String? = null
    ): OpenMeteoForecastResponse
}

object OpenMeteoWeatherClient {

    @Volatile
    private var cacheDirRef: File? = null

    @Synchronized
    fun initCache(context: Context) {
        if (cacheDirRef == null) {
            cacheDirRef = File(context.applicationContext.cacheDir, "open_meteo_http_cache")
        }
    }

    internal fun isCacheInitialized(): Boolean = cacheDirRef != null

    internal fun cacheDirPathForTests(): String? = cacheDirRef?.absolutePath

    val moshi: Moshi by lazy {
        Moshi.Builder()
            .addLast(KotlinJsonAdapterFactory())
            .build()
    }

    private val okHttpClient: OkHttpClient by lazy {
        val builder = OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
        cacheDirRef?.let { dir ->
            runCatching { builder.cache(Cache(dir, 4L * 1024L * 1024L)) }
        }
        builder.build()
    }

    private val api: OpenMeteoForecastApi by lazy {
        Retrofit.Builder()
            .baseUrl("https://api.open-meteo.com/")
            .client(okHttpClient)
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()
            .create(OpenMeteoForecastApi::class.java)
    }

    suspend fun fetchOpenMeteo(
        latitude: Double,
        longitude: Double,
        forceRefresh: Boolean = false,
        model: String = "best_match"
    ): FullWeatherBundle {
        return fetchOpenMeteoWithMetadata(latitude, longitude, forceRefresh, model).bundle
    }

    suspend fun fetchOpenMeteoWithMetadata(
        latitude: Double,
        longitude: Double,
        forceRefresh: Boolean = false,
        model: String = "best_match"
    ): OpenMeteoFetchedData {
        val response = api.getForecast(
            latitude = latitude,
            longitude = longitude,
            models = model,
            cacheControl = if (forceRefresh) "no-cache" else null
        )
        val now = System.currentTimeMillis()
        val parsed = parseOpenMeteoResponseStrict(
            response = response,
            requestedLatitude = latitude,
            requestedLongitude = longitude,
            nowMillis = now
        )
        val bundle = when (parsed) {
            is WeatherParseResult.Success -> parsed.value
            is WeatherParseResult.Failure -> throw IllegalStateException(parsed.reason)
        }
        val cloud = response.current?.cloudCover?.toFloat()?.coerceIn(0f, 100f)
        return OpenMeteoFetchedData(
            bundle = bundle,
            currentCloudCoverPercent = cloud,
            modelName = model
        )
    }

    fun parseOpenMeteoResponseStrict(
        response: OpenMeteoForecastResponse,
        requestedLatitude: Double? = null,
        requestedLongitude: Double? = null,
        nowMillis: Long = System.currentTimeMillis()
    ): WeatherParseResult<FullWeatherBundle> {
        val current = response.current
            ?: return WeatherParseResult.Failure("Open-Meteo thiếu đối tượng current")

        val rawTemp = current.temperature2m
        if (rawTemp == null || !rawTemp.isFinite()) {
            return WeatherParseResult.Failure("Open-Meteo thiếu nhiệt độ hiện tại")
        }
        val currentTemp = rawTemp.roundToInt()
        if (currentTemp !in WeatherQualityValidator.MIN_VALID_TEMP_C..WeatherQualityValidator.MAX_VALID_TEMP_C) {
            return WeatherParseResult.Failure("Open-Meteo nhiệt độ ngoài ngưỡng ($currentTemp°C)")
        }

        val wmoCode = current.weatherCode
            ?: return WeatherParseResult.Failure("Open-Meteo thiếu mã thời tiết WMO")
        if (!WeatherQualityValidator.isSupportedWmoCode(wmoCode)) {
            return WeatherParseResult.Failure("Open-Meteo mã WMO không hợp lệ ($wmoCode)")
        }

        val tz = resolveTimeZone(response.timezone, response.utcOffsetSeconds)
            ?: return WeatherParseResult.Failure("Open-Meteo thiếu timezone hợp lệ")
        val currentTimeStr = current.time
        val validAtMillis = parseOpenMeteoIsoTime(currentTimeStr, tz)
            ?: return WeatherParseResult.Failure("Open-Meteo thiếu hoặc sai định dạng thời gian current.time")

        if (response.latitude != null && response.longitude != null &&
            requestedLatitude != null && requestedLongitude != null &&
            requestedLatitude.isFinite() && requestedLongitude.isFinite()
        ) {
            val distKm = WeatherQualityValidator.haversineKm(
                requestedLatitude,
                requestedLongitude,
                response.latitude,
                response.longitude
            )
            if (distKm > WeatherQualityValidator.MAX_MODEL_GRID_DISTANCE_KM) {
                return WeatherParseResult.Failure("Open-Meteo tọa độ phản hồi lệch quá xa (${distKm.toInt()} km)")
            }
        }

        val hourlyList = parseHourlyPoints(response.hourly, currentTimeStr, tz, nowMillis)
        val dailyList = parseDailyPoints(response.daily, tz)
        val firstHour = hourlyList.firstOrNull()

        val isDay = current.isDay?.let { it == 1 }
            ?: firstHour?.isDay
            ?: run {
                val cal = Calendar.getInstance(tz).apply { timeInMillis = validAtMillis }
                cal.get(Calendar.HOUR_OF_DAY) in 6..17
            }

        val apparentTemp = (current.apparentTemperature ?: firstHour?.apparentTempC?.toDouble())
            ?.toFloat()
            ?.takeIf { it.isFinite() }
        val humidity = (current.relativeHumidity2m ?: firstHour?.humidityPercent)
            ?.takeIf { it in 0..100 }
        val windSpeed = (current.windSpeed10m ?: firstHour?.windSpeedKmh?.toDouble())
            ?.toFloat()
            ?.takeIf { it.isFinite() && it >= 0f }
        val windDir = current.windDirection10m?.let { ((it % 360) + 360) % 360 }
        val pressure = current.surfacePressure?.toFloat()?.takeIf { it.isFinite() && it in 850f..1085f }
        val fallbackLiquidSum = listOfNotNull(
            current.rain?.takeIf { it.isFinite() && it >= 0.0 },
            current.showers?.takeIf { it.isFinite() && it >= 0.0 }
        ).takeIf { it.isNotEmpty() }?.sum()
        val precipMm = (current.precipitation ?: fallbackLiquidSum ?: firstHour?.precipitationMm?.toDouble())
            ?.toFloat()
            ?.takeIf { it.isFinite() && it >= 0f }
        val rawStartHourIdx = resolveStartHourIndex(response.hourly, currentTimeStr, tz, nowMillis)
        val rawFirstHourUv = response.hourly?.uvIndex
            ?.getOrNull(rawStartHourIdx)
            ?.takeIf { it.isFinite() && it in 0.0..18.0 }
        val uvIndex = (current.uvIndex?.takeIf { it.isFinite() && it in 0.0..18.0 } ?: rawFirstHourUv)
            ?.toFloat()

        val todayDaily = dailyList.firstOrNull()
        val rawHigh = todayDaily?.maxTempC?.roundToInt()
            ?: hourlyList.take(24).takeIf { it.isNotEmpty() }?.maxOfOrNull { it.tempC.roundToInt() }
        val rawLow = todayDaily?.minTempC?.roundToInt()
            ?: hourlyList.take(24).takeIf { it.isNotEmpty() }?.minOfOrNull { it.tempC.roundToInt() }

        val currentPrecipProb = (firstHour?.precipitationProbPercent ?: todayDaily?.precipitationProbMax)
            ?.coerceIn(0, 100)

        val bundle = FullWeatherBundle(
            currentTempC = currentTemp,
            apparentTempC = apparentTemp,
            highTempC = rawHigh?.let { maxOf(currentTemp, it) },
            lowTempC = rawLow?.let { minOf(currentTemp, it) },
            humidityPercent = humidity,
            windSpeedKmh = windSpeed,
            windDirectionDeg = windDir,
            surfacePressureHpa = pressure,
            precipitationProbPercent = currentPrecipProb,
            precipitationMm = precipMm,
            uvIndex = uvIndex,
            sunriseLabel = todayDaily?.sunriseLabel ?: "--:--",
            sunsetLabel = todayDaily?.sunsetLabel ?: "--:--",
            weatherCode = wmoCode,
            isDay = isDay,
            conditionLabel = mapWmoCodeToVietnamese(wmoCode, isDay),
            source = WeatherDataSource.OPEN_METEO_FALLBACK,
            sourceSummary = "Open-Meteo best_match",
            hourly = hourlyList,
            daily = dailyList,
            latitude = response.latitude,
            longitude = response.longitude,
            validAtMillis = validAtMillis,
            fetchedAtMillis = nowMillis
        )
        return WeatherParseResult.Success(bundle)
    }

    fun parseOpenMeteoResponse(
        response: OpenMeteoForecastResponse,
        nowMillis: Long = System.currentTimeMillis()
    ): FullWeatherBundle {
        return when (val res = parseOpenMeteoResponseStrict(response, nowMillis = nowMillis)) {
            is WeatherParseResult.Success -> res.value
            is WeatherParseResult.Failure -> throw IllegalArgumentException(res.reason)
        }
    }

    private fun resolveTimeZone(timezoneId: String?, utcOffsetSeconds: Int?): TimeZone? {
        val id = timezoneId?.trim()
        if (!id.isNullOrBlank()) {
            if (id.equals("GMT", ignoreCase = true) || id.equals("UTC", ignoreCase = true)) {
                return TimeZone.getTimeZone(id)
            }
            val tz = TimeZone.getTimeZone(id)
            if (tz.id.equals(id, ignoreCase = true)) {
                return tz
            }
        }
        if (utcOffsetSeconds != null && utcOffsetSeconds in -43_200..50_400) {
            return java.util.SimpleTimeZone(utcOffsetSeconds * 1000, "OFFSET_$utcOffsetSeconds")
        }
        return null
    }

    internal fun parseOpenMeteoIsoTime(isoTime: String?, timeZone: TimeZone): Long? {
        if (isoTime.isNullOrBlank()) return null
        val trimmed = isoTime.trim()
        val formats = listOf("yyyy-MM-dd'T'HH:mm", "yyyy-MM-dd'T'HH:mm:ss")
        for (pattern in formats) {
            val parsed = runCatching {
                SimpleDateFormat(pattern, Locale.US).apply {
                    this.timeZone = timeZone
                    isLenient = false
                }.parse(trimmed)?.time
            }.getOrNull()
            if (parsed != null) return parsed
        }
        return null
    }

    private fun resolveStartHourIndex(
        dto: OpenMeteoHourlyDto?,
        currentIsoPrefix: String?,
        tz: TimeZone,
        nowMillis: Long
    ): Int {
        val times = dto?.time.orEmpty()
        if (times.isEmpty()) return 0
        val targetHourPrefix = currentIsoPrefix?.take(13)?.takeIf { it.length >= 13 } ?: run {
            SimpleDateFormat("yyyy-MM-dd'T'HH", Locale.US).apply { timeZone = tz }.format(Date(nowMillis))
        }
        return times.indexOfFirst { it.startsWith(targetHourPrefix) }.takeIf { it >= 0 } ?: 0
    }

    private fun parseHourlyPoints(
        dto: OpenMeteoHourlyDto?,
        currentIsoPrefix: String?,
        tz: TimeZone,
        nowMillis: Long
    ): List<HourlyForecastPoint> {
        val times = dto?.time.orEmpty()
        if (times.isEmpty()) return emptyList()

        val startIdx = resolveStartHourIndex(dto, currentIsoPrefix, tz, nowMillis)

        val endIdx = minOf(times.size, startIdx + 24)
        val result = ArrayList<HourlyForecastPoint>(endIdx - startIdx)
        for (i in startIdx until endIdx) {
            val iso = times[i]
            val temp = dto?.temperature2m?.getOrNull(i)?.takeIf { it.isFinite() } ?: continue
            val code = dto.weatherCode?.getOrNull(i)
                ?.takeIf { WeatherQualityValidator.isSupportedWmoCode(it) }
                ?: continue
            val hourLabel = iso.substringAfter('T', iso).take(5).ifBlank { iso }
            result.add(
                HourlyForecastPoint(
                    isoTime = iso,
                    hourLabel = hourLabel,
                    tempC = temp.toFloat(),
                    apparentTempC = (dto.apparentTemperature?.getOrNull(i)?.takeIf { it.isFinite() } ?: temp).toFloat(),
                    humidityPercent = dto.relativeHumidity2m?.getOrNull(i)?.coerceIn(0, 100) ?: 0,
                    precipitationProbPercent = dto.precipitationProbability?.getOrNull(i)?.coerceIn(0, 100) ?: 0,
                    precipitationMm = (
                        dto.precipitation?.getOrNull(i)?.takeIf { it.isFinite() && it >= 0.0 }
                            ?: listOfNotNull(
                                dto.rain?.getOrNull(i)?.takeIf { it.isFinite() && it >= 0.0 },
                                dto.showers?.getOrNull(i)?.takeIf { it.isFinite() && it >= 0.0 }
                            ).takeIf { it.isNotEmpty() }?.sum()
                            ?: 0.0
                        ).toFloat(),
                    weatherCode = code,
                    windSpeedKmh = (dto.windSpeed10m?.getOrNull(i)?.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0).toFloat(),
                    uvIndex = (dto.uvIndex?.getOrNull(i)?.takeIf { it.isFinite() && it in 0.0..18.0 } ?: 0.0).toFloat(),
                    isDay = (dto.isDay?.getOrNull(i) ?: 1) == 1
                )
            )
        }
        return result
    }

    private fun parseDailyPoints(dto: OpenMeteoDailyDto?, tz: TimeZone): List<DailyForecastPoint> {
        val dates = dto?.time.orEmpty()
        if (dates.isEmpty()) return emptyList()
        val parser = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            timeZone = tz
            isLenient = false
        }
        val cal = Calendar.getInstance(tz)
        val result = ArrayList<DailyForecastPoint>(dates.size)
        for (i in dates.indices) {
            val dateStr = dates[i]
            val rawMax = dto?.temperature2mMax?.getOrNull(i)?.takeIf { it.isFinite() } ?: continue
            val rawMin = dto.temperature2mMin?.getOrNull(i)?.takeIf { it.isFinite() } ?: continue
            val code = dto.weatherCode?.getOrNull(i)
                ?.takeIf { WeatherQualityValidator.isSupportedWmoCode(it) }
                ?: continue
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
            val sunrise = dto.sunrise?.getOrNull(i)?.substringAfter('T', "")?.take(5).orEmpty().ifBlank { "--:--" }
            val sunset = dto.sunset?.getOrNull(i)?.substringAfter('T', "")?.take(5).orEmpty().ifBlank { "--:--" }
            result.add(
                DailyForecastPoint(
                    isoDate = dateStr,
                    dayLabel = dayLabel,
                    weatherCode = code,
                    maxTempC = maxOf(rawMax, rawMin).toFloat(),
                    minTempC = minOf(rawMax, rawMin).toFloat(),
                    sunriseLabel = sunrise,
                    sunsetLabel = sunset,
                    uvIndexMax = (dto.uvIndexMax?.getOrNull(i)?.takeIf { it.isFinite() && it in 0.0..18.0 } ?: 0.0).toFloat(),
                    precipitationProbMax = dto.precipitationProbabilityMax?.getOrNull(i)?.coerceIn(0, 100) ?: 0,
                    precipitationSumMm = (dto.precipitationSum?.getOrNull(i)?.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0).toFloat(),
                    windSpeedMaxKmh = (dto.windSpeedMaxKmh?.getOrNull(i)?.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0).toFloat()
                )
            )
        }
        return result
    }

    fun mapWmoCodeToVietnamese(code: Int, isDay: Boolean = true): String {
        return when (code) {
            0 -> if (isDay) "Trời quang" else "Trời đêm"
            1 -> if (isDay) "Ít mây" else "Đêm ít mây"
            2 -> "Mây rải rác"
            3 -> "Nhiều mây"
            45, 48 -> "Sương mù"
            51, 53, 55, 56, 57 -> "Mưa phùn"
            61, 80 -> "Mưa nhẹ"
            63, 81 -> "Mưa vừa"
            65, 66, 67, 82 -> "Mưa lớn"
            71, 73, 75, 77, 85, 86 -> "Tuyết rơi"
            95, 96, 99 -> "Giông bão"
            else -> if (isDay) "Ít mây" else "Trời đêm"
        }
    }
}

/**
 * Coordinate Weather Engine:
 * Primary: MET Norway Locationforecast 2.0
 * Secondary 1: WeatherAPI.com Forecast API
 * Secondary 2: Open-Meteo best_match
 * Reconciles & validates all 3 sources field-by-field without mechanical averaging.
 */
object WeatherEngine {

    @Volatile
    private var appContextRef: Context? = null

    private val bundleAdapter by lazy {
        OpenMeteoWeatherClient.moshi.adapter(FullWeatherBundle::class.java)
    }

    private val cityListType by lazy {
        Types.newParameterizedType(List::class.java, CityOption::class.java)
    }

    private val cityListAdapter by lazy {
        OpenMeteoWeatherClient.moshi.adapter<List<CityOption>>(cityListType)
    }

    fun init(context: Context) {
        val appCtx = context.applicationContext
        appContextRef = appCtx
        WeatherApiComClient.initCache(appCtx)
        OpenMeteoWeatherClient.initCache(appCtx)
        WeatherServiceClient.initCache(appCtx)
    }

    suspend fun fetchBestWeather(
        latitude: Double,
        longitude: Double,
        forceRefresh: Boolean = false
    ): FullWeatherBundle {
        return WeatherFusionEngine.fetchAndFuseWeather(
            latitude = latitude,
            longitude = longitude,
            forceRefresh = forceRefresh,
            appContext = appContextRef
        )
    }

    fun serializeBundle(bundle: FullWeatherBundle): String {
        return runCatching { bundleAdapter.toJson(bundle) }.getOrDefault("")
    }

    fun deserializeBundle(json: String?): FullWeatherBundle? {
        if (json.isNullOrBlank()) return null
        return runCatching { bundleAdapter.fromJson(json) }.getOrNull()
    }

    fun serializeCities(cities: List<CityOption>): String {
        return runCatching { cityListAdapter.toJson(cities) }.getOrDefault("")
    }

    fun deserializeCities(json: String?): List<CityOption> {
        if (json.isNullOrBlank()) return emptyList()
        return runCatching { cityListAdapter.fromJson(json) }.getOrNull().orEmpty()
    }
}
