package com.example.data

import android.content.Context
import com.example.model.CityOption
import com.example.model.DailyForecastPoint
import com.example.model.FullWeatherBundle
import com.example.model.HourlyForecastPoint
import com.example.model.WeatherDataSource
import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import okhttp3.Cache
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import java.io.File
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.Query
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToInt

import com.example.weather.WeatherParseResult
import com.example.weather.WeatherQualityValidator

// ==================== MET Norway Locationforecast 2.0 DTOs ====================

@JsonClass(generateAdapter = true)
data class MetNorwayGeometryDto(
    val type: String? = null,
    val coordinates: List<Double>? = null
)

@JsonClass(generateAdapter = true)
data class MetNorwayForecastResponse(
    val geometry: MetNorwayGeometryDto? = null,
    val properties: MetNorwayPropertiesDto? = null
)

@JsonClass(generateAdapter = true)
data class MetNorwayPropertiesDto(
    val timeseries: List<MetNorwayTimeStepDto>? = null
)

@JsonClass(generateAdapter = true)
data class MetNorwayTimeStepDto(
    val time: String? = null,
    val data: MetNorwayStepDataDto? = null
)

@JsonClass(generateAdapter = true)
data class MetNorwayStepDataDto(
    val instant: MetNorwayInstantDto? = null,
    @Json(name = "next_1_hours") val next1Hours: MetNorwayNextHoursDto? = null,
    @Json(name = "next_6_hours") val next6Hours: MetNorwayNextHoursDto? = null,
    @Json(name = "next_12_hours") val next12Hours: MetNorwayNextHoursDto? = null
)

@JsonClass(generateAdapter = true)
data class MetNorwayInstantDto(
    val details: MetNorwayInstantDetailsDto? = null
)

@JsonClass(generateAdapter = true)
data class MetNorwayInstantDetailsDto(
    @Json(name = "air_temperature") val airTemperature: Double? = null,
    @Json(name = "cloud_area_fraction") val cloudAreaFraction: Double? = null,
    @Json(name = "relative_humidity") val relativeHumidity: Double? = null,
    @Json(name = "wind_speed") val windSpeed: Double? = null,
    @Json(name = "wind_from_direction") val windFromDirection: Double? = null,
    @Json(name = "air_pressure_at_sea_level") val airPressureAtSeaLevel: Double? = null,
    @Json(name = "ultraviolet_index_clear_sky") val ultravioletIndexClearSky: Double? = null
)

@JsonClass(generateAdapter = true)
data class MetNorwayNextHoursDto(
    val summary: MetNorwaySummaryDto? = null,
    val details: MetNorwayPeriodDetailsDto? = null
)

@JsonClass(generateAdapter = true)
data class MetNorwaySummaryDto(
    @Json(name = "symbol_code") val symbolCode: String? = null
)

@JsonClass(generateAdapter = true)
data class MetNorwayPeriodDetailsDto(
    @Json(name = "air_temperature_max") val airTemperatureMax: Double? = null,
    @Json(name = "air_temperature_min") val airTemperatureMin: Double? = null,
    @Json(name = "precipitation_amount") val precipitationAmount: Double? = null
)

// ==================== OpenStreetMap Nominatim City Search DTOs ====================

@JsonClass(generateAdapter = true)
data class NominatimPlaceDto(
    val lat: String,
    val lon: String,
    @Json(name = "display_name") val displayName: String,
    val name: String? = null,
    val address: NominatimAddressDto? = null
)

@JsonClass(generateAdapter = true)
data class NominatimAddressDto(
    val quarter: String? = null,
    val suburb: String? = null,
    val neighbourhood: String? = null,
    val hamlet: String? = null,
    val road: String? = null,
    val city: String? = null,
    val town: String? = null,
    val village: String? = null,
    val municipality: String? = null,
    @Json(name = "city_district") val cityDistrict: String? = null,
    val county: String? = null,
    val state: String? = null,
    val country: String? = null
)

// ==================== BigDataCloud Reverse Geocoding DTOs ====================

@JsonClass(generateAdapter = true)
data class BigDataCloudAdminDto(
    val name: String? = null,
    val description: String? = null,
    val order: Int? = null,
    val adminLevel: Int? = null
)

@JsonClass(generateAdapter = true)
data class BigDataCloudLocalityInfoDto(
    val administrative: List<BigDataCloudAdminDto>? = null
)

@JsonClass(generateAdapter = true)
data class BigDataCloudReverseGeocodeDto(
    val latitude: Double? = null,
    val longitude: Double? = null,
    val localityLanguageRequested: String? = null,
    val countryName: String? = null,
    val countryCode: String? = null,
    val principalSubdivision: String? = null,
    val city: String? = null,
    val locality: String? = null,
    val localityInfo: BigDataCloudLocalityInfoDto? = null
)

interface MetNorwayForecastApi {
    @GET("weatherapi/locationforecast/2.0/compact")
    suspend fun getForecast(
        @Query("lat") latitude: String,
        @Query("lon") longitude: String,
        @Header("Cache-Control") cacheControl: String? = null
    ): MetNorwayForecastResponse
}

interface NominatimGeocodingApi {
    @GET("search")
    suspend fun searchCities(
        @Query("q") query: String,
        @Query("format") format: String = "json",
        @Query("addressdetails") addressDetails: Int = 1,
        @Query("limit") limit: Int = 8,
        @Query("accept-language") acceptLanguage: String = "vi"
    ): List<NominatimPlaceDto>

    @GET("reverse")
    suspend fun reversePlace(
        @Query("lat") latitude: Double,
        @Query("lon") longitude: Double,
        @Query("format") format: String = "json",
        @Query("addressdetails") addressDetails: Int = 1,
        @Query("zoom") zoom: Int = 18,
        @Query("accept-language") acceptLanguage: String = "vi"
    ): NominatimPlaceDto
}

interface BigDataCloudReverseGeocodeApi {
    @GET("data/reverse-geocode-client")
    suspend fun reverseGeocode(
        @Query("latitude") latitude: Double,
        @Query("longitude") longitude: Double,
        @Query("localityLanguage") localityLanguage: String = "vi"
    ): BigDataCloudReverseGeocodeDto
}

data class WeatherResult(
    val currentTempC: Int,
    val highTempC: Int?,
    val lowTempC: Int?,
    val weatherCode: Int,
    val isDay: Boolean,
    val conditionLabel: String
)

object WeatherServiceClient {

    // MET Norway and OSM Nominatim both require an explicit identifying User-Agent header.
    private const val APP_USER_AGENT =
        "HUDWidgetAndroid/1.0 (https://github.com/hud-widget/android; support@hudwidget.app)"

    @Volatile
    private var cacheDirRef: File? = null

    @Synchronized
    fun initCache(context: Context) {
        if (cacheDirRef == null) {
            cacheDirRef = File(context.applicationContext.cacheDir, "met_http_cache")
        }
    }

    internal fun isCacheInitialized(): Boolean = cacheDirRef != null

    internal fun cacheDirPathForTests(): String? = cacheDirRef?.absolutePath

    private val moshi: Moshi by lazy {
        Moshi.Builder()
            .addLast(KotlinJsonAdapterFactory())
            .build()
    }

    private val userAgentInterceptor = Interceptor { chain ->
        val request = chain.request().newBuilder()
            .header("User-Agent", APP_USER_AGENT)
            .header("Accept", "application/json")
            .build()
        chain.proceed(request)
    }

    private val okHttpClient: OkHttpClient by lazy {
        val builder = OkHttpClient.Builder()
            .addInterceptor(userAgentInterceptor)
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
        cacheDirRef?.let { dir ->
            runCatching { builder.cache(Cache(dir, 2L * 1024L * 1024L)) }
        }
        builder.build()
    }

    private val forecastApi: MetNorwayForecastApi by lazy {
        Retrofit.Builder()
            .baseUrl("https://api.met.no/")
            .client(okHttpClient)
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()
            .create(MetNorwayForecastApi::class.java)
    }

    private val geocodingApi: NominatimGeocodingApi by lazy {
        Retrofit.Builder()
            .baseUrl("https://nominatim.openstreetmap.org/")
            .client(okHttpClient)
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()
            .create(NominatimGeocodingApi::class.java)
    }

    private val bigDataCloudApi: BigDataCloudReverseGeocodeApi by lazy {
        Retrofit.Builder()
            .baseUrl("https://api.bigdatacloud.net/")
            .client(okHttpClient)
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()
            .create(BigDataCloudReverseGeocodeApi::class.java)
    }

    suspend fun fetchWeather(latitude: Double, longitude: Double, forceRefresh: Boolean = false): WeatherResult {
        // MET Norway requires coordinates rounded to <= 4 decimal places.
        val formattedLat = String.format(Locale.US, "%.4f", latitude)
        val formattedLon = String.format(Locale.US, "%.4f", longitude)
        val response = forecastApi.getForecast(
            latitude = formattedLat,
            longitude = formattedLon,
            cacheControl = if (forceRefresh) "no-cache" else null
        )
        return parseMetNorwayForecast(response)
    }

    data class MetNorwayFetchedData(
        val bundle: FullWeatherBundle,
        val currentCloudCoverPercent: Float?
    )

    suspend fun fetchWeatherBundle(
        latitude: Double,
        longitude: Double,
        forceRefresh: Boolean = false
    ): FullWeatherBundle {
        return fetchWeatherBundleWithMetadata(latitude, longitude, forceRefresh).bundle
    }

    suspend fun fetchWeatherBundleWithMetadata(
        latitude: Double,
        longitude: Double,
        forceRefresh: Boolean = false,
        nowMillis: Long = System.currentTimeMillis()
    ): MetNorwayFetchedData {
        val formattedLat = String.format(Locale.US, "%.4f", latitude)
        val formattedLon = String.format(Locale.US, "%.4f", longitude)
        val response = forecastApi.getForecast(
            latitude = formattedLat,
            longitude = formattedLon,
            cacheControl = if (forceRefresh) "no-cache" else null
        )
        val bundle = when (val parsed = parseMetNorwayBundleStrict(
            response = response,
            requestedLatitude = latitude,
            requestedLongitude = longitude,
            nowMillis = nowMillis
        )) {
            is WeatherParseResult.Success -> parsed.value
            is WeatherParseResult.Failure -> throw IllegalStateException(parsed.reason)
        }
        val series = response.properties?.timeseries.orEmpty()
        val currentCloud = if (series.isNotEmpty()) {
            val idx = selectClosestTimeStepIndex(series, nowMillis)
            if (idx >= 0) {
                series[idx].data?.instant?.details?.cloudAreaFraction?.toFloat()?.coerceIn(0f, 100f)
            } else null
        } else null
        return MetNorwayFetchedData(bundle = bundle, currentCloudCoverPercent = currentCloud)
    }

    fun parseMetNorwayBundleStrict(
        response: MetNorwayForecastResponse,
        requestedLatitude: Double? = null,
        requestedLongitude: Double? = null,
        nowMillis: Long = System.currentTimeMillis(),
        fallbackHourOfDay: Int? = null,
        displayTimeZone: TimeZone = TimeZone.getDefault()
    ): WeatherParseResult<FullWeatherBundle> {
        val series = response.properties?.timeseries.orEmpty()
        if (series.isEmpty()) {
            return WeatherParseResult.Failure("MET Norway trả về timeseries rỗng")
        }

        val coords = response.geometry?.coordinates
        val respLon = coords?.getOrNull(0)?.takeIf { it.isFinite() && it in -180.0..180.0 }
        val respLat = coords?.getOrNull(1)?.takeIf { it.isFinite() && it in -90.0..90.0 }
        if (respLat != null && respLon != null &&
            requestedLatitude != null && requestedLongitude != null &&
            requestedLatitude.isFinite() && requestedLongitude.isFinite()
        ) {
            val distKm = WeatherQualityValidator.haversineKm(requestedLatitude, requestedLongitude, respLat, respLon)
            if (distKm > WeatherQualityValidator.MAX_MODEL_GRID_DISTANCE_KM) {
                return WeatherParseResult.Failure("MET Norway tọa độ phản hồi lệch quá xa (${distKm.toInt()} km)")
            }
        }

        val currentIdx = selectClosestTimeStepIndex(series, nowMillis)
        if (currentIdx < 0) {
            return WeatherParseResult.Failure("MET Norway không có mốc thời gian hợp lệ")
        }
        val currentStep = series[currentIdx]
        val validAtMillis = parseMetUtcMillis(currentStep.time)
            ?: return WeatherParseResult.Failure("MET Norway thiếu hoặc sai định dạng thời gian timestep")

        val instant = currentStep.data?.instant?.details
        val rawAirTemp = instant?.airTemperature?.takeIf { it.isFinite() }
            ?: return WeatherParseResult.Failure("MET Norway thiếu air_temperature ở bước hiện tại")
        val tempC = rawAirTemp.toFloat()
        val currentTempInt = rawAirTemp.roundToInt()
        if (currentTempInt !in WeatherQualityValidator.MIN_VALID_TEMP_C..WeatherQualityValidator.MAX_VALID_TEMP_C) {
            return WeatherParseResult.Failure("MET Norway nhiệt độ ngoài ngưỡng ($currentTempInt°C)")
        }

        val currentStepData = currentStep.data
        val symbolCode = currentStepData.next1Hours?.summary?.symbolCode
            ?: currentStepData.next6Hours?.summary?.symbolCode
            ?: currentStepData.next12Hours?.summary?.symbolCode
            ?: return WeatherParseResult.Failure("MET Norway thiếu symbol_code")

        val wmoCode = mapMetSymbolToWmoCodeOrNull(symbolCode)
            ?: return WeatherParseResult.Failure("MET Norway symbol_code không được hỗ trợ ($symbolCode)")
        val resolvedFallbackHour = fallbackHourOfDay ?: Calendar.getInstance(displayTimeZone).apply {
            timeInMillis = validAtMillis
        }.get(Calendar.HOUR_OF_DAY)
        val isDay = resolveIsDayFromSymbol(symbolCode, resolvedFallbackHour)
        val conditionLabel = mapMetSymbolToVietnamese(symbolCode, isDay)

        val endHighLowIdx = minOf(series.size, currentIdx + 24)
        val temps = mutableListOf<Double>()
        for (idx in currentIdx until endHighLowIdx) {
            val stepData = series[idx].data ?: continue
            stepData.instant?.details?.airTemperature?.takeIf { it.isFinite() }?.let { temps.add(it) }
            if (idx < currentIdx + 18) {
                stepData.next6Hours?.details?.airTemperatureMax?.takeIf { it.isFinite() }?.let { temps.add(it) }
                stepData.next6Hours?.details?.airTemperatureMin?.takeIf { it.isFinite() }?.let { temps.add(it) }
            }
        }
        val highTemp = temps.maxOrNull()?.roundToInt()?.let { maxOf(currentTempInt, it) }
        val lowTemp = temps.minOrNull()?.roundToInt()?.let { minOf(currentTempInt, it) }

        val humidity = instant.relativeHumidity?.takeIf { it.isFinite() }?.roundToInt()?.takeIf { it in 0..100 }
        val windMs = instant.windSpeed?.takeIf { it.isFinite() && it >= 0.0 }?.toFloat()
        val windKmh = windMs?.let { it * 3.6f }
        val windDir = instant.windFromDirection?.takeIf { it.isFinite() }?.roundToInt()?.let { ((it % 360) + 360) % 360 }
        val pressure = instant.airPressureAtSeaLevel?.takeIf { it.isFinite() && it in 850.0..1085.0 }?.toFloat()
        val precipMm = (currentStep.data.next1Hours?.details?.precipitationAmount
            ?: currentStep.data.next6Hours?.details?.precipitationAmount)
            ?.takeIf { it.isFinite() && it >= 0.0 }
            ?.toFloat()
        val apparentTemp = if (humidity != null && windMs != null) {
            computeApparentTempC(tempC, humidity, windMs)
        } else null

        val hourFmt = SimpleDateFormat("HH:mm", Locale.US).apply { timeZone = displayTimeZone }
        val localIsoFmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm", Locale.US).apply { timeZone = displayTimeZone }
        val dateFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = displayTimeZone }
        val cal = Calendar.getInstance(displayTimeZone)

        val hourly = ArrayList<HourlyForecastPoint>(24)
        val endHourIdx = minOf(series.size, currentIdx + 24)
        for (i in currentIdx until endHourIdx) {
            val step = series[i]
            val details = step.data?.instant?.details ?: continue
            val stepTempDouble = details.airTemperature?.takeIf { it.isFinite() } ?: continue
            val sym = step.data.next1Hours?.summary?.symbolCode
                ?: step.data.next6Hours?.summary?.symbolCode
                ?: step.data.next12Hours?.summary?.symbolCode
                ?: continue
            val stepWmo = mapMetSymbolToWmoCodeOrNull(sym) ?: continue
            val tMillis = parseMetUtcMillis(step.time) ?: continue
            val stepDate = Date(tMillis)
            cal.time = stepDate
            val stepHourOfDay = cal.get(Calendar.HOUR_OF_DAY)
            val stepIsDay = resolveIsDayFromSymbol(sym, stepHourOfDay)
            val stepTemp = stepTempDouble.toFloat()
            val stepHum = details.relativeHumidity?.takeIf { it.isFinite() }?.roundToInt()?.coerceIn(0, 100)
                ?: humidity ?: 0
            val stepWindMs = (details.windSpeed?.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0).toFloat()
            val stepPrecip = (step.data.next1Hours?.details?.precipitationAmount
                ?: step.data.next6Hours?.details?.precipitationAmount
                ?: 0.0).takeIf { it.isFinite() && it >= 0.0 }?.toFloat() ?: 0f

            hourly.add(
                HourlyForecastPoint(
                    isoTime = localIsoFmt.format(stepDate),
                    hourLabel = hourFmt.format(stepDate),
                    tempC = stepTemp,
                    apparentTempC = computeApparentTempC(stepTemp, stepHum, stepWindMs),
                    humidityPercent = stepHum,
                    precipitationProbPercent = if (stepPrecip > 0.2f) 65 else if (stepPrecip > 0f) 35 else 10,
                    precipitationMm = stepPrecip,
                    weatherCode = stepWmo,
                    windSpeedKmh = stepWindMs * 3.6f,
                    uvIndex = 0f,
                    isDay = stepIsDay
                )
            )
        }

        // Group future steps by local date to build up to 7 daily forecast entries
        data class DayAccum(
            var minT: Float = Float.MAX_VALUE,
            var maxT: Float = -Float.MAX_VALUE,
            var maxWindKmh: Float = 0f,
            var precipSum: Float = 0f,
            var noonWmo: Int = wmoCode,
            var bestNoonDiff: Int = Int.MAX_VALUE,
            val dateObj: Date
        )
        val dayBuckets = LinkedHashMap<String, DayAccum>()
        for (i in currentIdx until series.size) {
            val step = series[i]
            val tMillis = parseMetUtcMillis(step.time) ?: continue
            val d = Date(tMillis)
            val key = dateFmt.format(d)
            if (dayBuckets.size >= 7 && !dayBuckets.containsKey(key)) break
            val acc = dayBuckets.getOrPut(key) { DayAccum(dateObj = d) }

            val det = step.data?.instant?.details
            det?.airTemperature?.takeIf { it.isFinite() }?.toFloat()?.let { t ->
                if (t < acc.minT) acc.minT = t
                if (t > acc.maxT) acc.maxT = t
            }
            step.data?.next6Hours?.details?.airTemperatureMax?.takeIf { it.isFinite() }?.toFloat()?.let {
                if (it > acc.maxT) acc.maxT = it
            }
            step.data?.next6Hours?.details?.airTemperatureMin?.takeIf { it.isFinite() }?.toFloat()?.let {
                if (it < acc.minT) acc.minT = it
            }
            det?.windSpeed?.takeIf { it.isFinite() && it >= 0.0 }?.toFloat()?.let { wMs ->
                val wKmh = wMs * 3.6f
                if (wKmh > acc.maxWindKmh) acc.maxWindKmh = wKmh
            }
            val p1 = step.data?.next1Hours?.details?.precipitationAmount
                ?.takeIf { it.isFinite() && it >= 0.0 }?.toFloat()
            if (p1 != null) {
                acc.precipSum += p1
            } else if (step.data?.next1Hours == null) {
                val p6 = step.data?.next6Hours?.details?.precipitationAmount
                    ?.takeIf { it.isFinite() && it >= 0.0 }?.toFloat()
                if (p6 != null) {
                    acc.precipSum += p6
                }
            }

            cal.time = d
            val h = cal.get(Calendar.HOUR_OF_DAY)
            val noonDiff = abs(h - 13)
            val sym = step.data?.next1Hours?.summary?.symbolCode
                ?: step.data?.next6Hours?.summary?.symbolCode
                ?: step.data?.next12Hours?.summary?.symbolCode
            val mappedNoonWmo = sym?.let(::mapMetSymbolToWmoCodeOrNull)
            if (mappedNoonWmo != null && noonDiff < acc.bestNoonDiff) {
                acc.bestNoonDiff = noonDiff
                acc.noonWmo = mappedNoonWmo
            }
        }

        val daily = dayBuckets.entries.mapNotNull { (_, acc) ->
            if (acc.maxT <= -999f || acc.minT >= 999f) return@mapNotNull null
            cal.time = acc.dateObj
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
            val idxIsToday = dayBuckets.keys.firstOrNull() == dateFmt.format(acc.dateObj)
            val label = if (idxIsToday) "Hôm nay" else "$dow (${cal.get(Calendar.DAY_OF_MONTH)}/${cal.get(Calendar.MONTH) + 1})"
            DailyForecastPoint(
                isoDate = dateFmt.format(acc.dateObj),
                dayLabel = label,
                weatherCode = acc.noonWmo,
                maxTempC = maxOf(acc.maxT, acc.minT),
                minTempC = minOf(acc.maxT, acc.minT),
                sunriseLabel = "--:--",
                sunsetLabel = "--:--",
                uvIndexMax = 0f,
                precipitationProbMax = if (acc.precipSum > 1f) 70 else if (acc.precipSum > 0.1f) 40 else 10,
                precipitationSumMm = acc.precipSum,
                windSpeedMaxKmh = acc.maxWindKmh
            )
        }

        val metUvIndex = instant.ultravioletIndexClearSky
            ?.takeIf { it.isFinite() && it in 0.0..18.0 }
            ?.toFloat()
        val currentPrecipProb = hourly.firstOrNull()?.precipitationProbPercent
        return WeatherParseResult.Success(
            FullWeatherBundle(
                currentTempC = currentTempInt,
                apparentTempC = apparentTemp,
                highTempC = highTemp,
                lowTempC = lowTemp,
                humidityPercent = humidity,
                windSpeedKmh = windKmh,
                windDirectionDeg = windDir,
                surfacePressureHpa = pressure,
                precipitationProbPercent = currentPrecipProb,
                precipitationMm = precipMm,
                uvIndex = metUvIndex,
                sunriseLabel = "--:--",
                sunsetLabel = "--:--",
                weatherCode = wmoCode,
                isDay = isDay,
                conditionLabel = conditionLabel,
                source = WeatherDataSource.MET_NORWAY_PRIMARY,
                sourceSummary = "MET Norway",
                hourly = hourly,
                daily = daily,
                latitude = respLat,
                longitude = respLon,
                validAtMillis = validAtMillis,
                fetchedAtMillis = nowMillis
            )
        )
    }

    fun parseMetNorwayBundle(
        response: MetNorwayForecastResponse,
        nowMillis: Long = System.currentTimeMillis(),
        fallbackHourOfDay: Int? = null,
        displayTimeZone: TimeZone = TimeZone.getDefault()
    ): FullWeatherBundle {
        return when (val res = parseMetNorwayBundleStrict(
            response = response,
            nowMillis = nowMillis,
            fallbackHourOfDay = fallbackHourOfDay,
            displayTimeZone = displayTimeZone
        )) {
            is WeatherParseResult.Success -> res.value
            is WeatherParseResult.Failure -> throw IllegalArgumentException(res.reason)
        }
    }

    private fun computeApparentTempC(tempC: Float, humidityPercent: Int, windSpeedMs: Float): Float {
        // Steadman apparent temperature formula: AT = T + 0.33*e - 0.70*ws - 4.00
        val e = (humidityPercent / 100.0) * 6.105 * exp((17.27 * tempC) / (237.7 + tempC))
        return (tempC + 0.33 * e - 0.70 * windSpeedMs - 4.0).toFloat()
    }

    fun parseMetNorwayForecast(
        response: MetNorwayForecastResponse,
        nowMillis: Long = System.currentTimeMillis(),
        fallbackHourOfDay: Int? = null
    ): WeatherResult {
        val bundle = parseMetNorwayBundle(
            response = response,
            nowMillis = nowMillis,
            fallbackHourOfDay = fallbackHourOfDay
        )
        return WeatherResult(
            currentTempC = bundle.currentTempC,
            highTempC = bundle.highTempC,
            lowTempC = bundle.lowTempC,
            weatherCode = bundle.weatherCode,
            isDay = bundle.isDay,
            conditionLabel = bundle.conditionLabel
        )
    }

    private val isoUtcParser = object : ThreadLocal<SimpleDateFormat>() {
        override fun initialValue(): SimpleDateFormat =
            SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC")
                isLenient = false
            }
    }

    private val isoOffsetParser = object : ThreadLocal<SimpleDateFormat>() {
        override fun initialValue(): SimpleDateFormat =
            SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", Locale.US).apply {
                isLenient = false
            }
    }

    private val isoUtcMillisParser = object : ThreadLocal<SimpleDateFormat>() {
        override fun initialValue(): SimpleDateFormat =
            SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC")
                isLenient = false
            }
    }

    internal fun parseMetUtcMillis(rawTime: String?): Long? {
        val trimmed = rawTime?.trim() ?: return null
        if (trimmed.isBlank()) return null
        runCatching { isoUtcParser.get()?.parse(trimmed)?.time }.getOrNull()?.let { return it }
        runCatching { isoUtcMillisParser.get()?.parse(trimmed)?.time }.getOrNull()?.let { return it }
        return runCatching { isoOffsetParser.get()?.parse(trimmed)?.time }.getOrNull()
    }

    private fun selectClosestTimeStepIndex(
        series: List<MetNorwayTimeStepDto>,
        nowMillis: Long
    ): Int {
        var bestValidIdx = -1
        var bestValidDiff = Long.MAX_VALUE
        var bestFallbackIdx = -1
        var bestFallbackDiff = Long.MAX_VALUE
        val scanLimit = minOf(series.size, 48)
        for (i in 0 until scanLimit) {
            val parsedMillis = parseMetUtcMillis(series[i].time) ?: continue
            val diff = abs(parsedMillis - nowMillis)
            if (diff < bestFallbackDiff) {
                bestFallbackDiff = diff
                bestFallbackIdx = i
            }
            val ageMs = nowMillis - parsedMillis
            val futureMs = parsedMillis - nowMillis
            if (ageMs <= WeatherQualityValidator.FORECAST_MAX_PAST_AGE_MS &&
                futureMs <= WeatherQualityValidator.FORECAST_MAX_FUTURE_LEAD_MS
            ) {
                // Slightly favor the current/active hour slot [T, T+1h) over the next hour when within 45 min
                val effectiveScore = if (ageMs in 0L..45L * 60_000L) diff - 5L * 60_000L else diff
                if (effectiveScore < bestValidDiff) {
                    bestValidDiff = effectiveScore
                    bestValidIdx = i
                }
            }
        }
        return if (bestValidIdx >= 0) bestValidIdx else bestFallbackIdx
    }

    fun resolveIsDayFromSymbol(symbolCode: String, fallbackHourOfDay: Int? = null): Boolean {
        val normalized = symbolCode.lowercase(Locale.US)
        return when {
            normalized.endsWith("_night") -> false
            normalized.endsWith("_day") || normalized.endsWith("_polartwilight") -> true
            else -> {
                val hour = fallbackHourOfDay ?: Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
                hour in 6..17
            }
        }
    }

    fun mapMetSymbolToWmoCodeOrNull(symbolCode: String?): Int? {
        val base = symbolCode?.trim()?.lowercase(Locale.US)?.substringBefore('_').orEmpty()
        if (base.isBlank()) return null
        return when {
            base.contains("thunder") -> 95
            base.contains("snow") || base.contains("sleet") -> 73
            base == "heavyrain" || base == "heavyrainshowers" -> 65
            base == "rain" || base == "rainshowers" -> 61
            base == "lightrain" || base == "lightrainshowers" -> 53
            base == "fog" -> 45
            base == "cloudy" -> 3
            base == "partlycloudy" -> 2
            base == "fair" -> 1
            base == "clearsky" -> 0
            else -> null
        }
    }

    fun mapMetSymbolToWmoCode(symbolCode: String): Int {
        return mapMetSymbolToWmoCodeOrNull(symbolCode) ?: 2
    }

    fun mapMetSymbolToVietnamese(symbolCode: String, isDay: Boolean = true): String {
        val base = symbolCode.lowercase(Locale.US).substringBefore('_')
        return when {
            base.contains("thunder") -> "Giông bão"
            base.contains("sleet") -> "Mưa tuyết"
            base.contains("snow") -> "Tuyết rơi"
            base == "heavyrain" || base == "heavyrainshowers" -> "Mưa lớn"
            base == "rainshowers" -> "Mưa rào"
            base == "rain" -> "Mưa vừa"
            base == "lightrain" || base == "lightrainshowers" -> "Mưa nhẹ"
            base == "fog" -> "Sương mù"
            base == "cloudy" -> "Nhiều mây"
            base == "partlycloudy" -> "Mây rải rác"
            base == "fair" -> if (isDay) "Ít mây" else "Đêm ít mây"
            base == "clearsky" -> if (isDay) "Trời quang" else "Trời đêm"
            else -> if (isDay) "Ít mây" else "Trời đêm"
        }
    }

    suspend fun searchCities(query: String): List<CityOption> {
        val trimmed = query.trim()
        if (trimmed.length < 2) return emptyList()

        val remote = runCatching {
            geocodingApi.searchCities(query = trimmed)
        }.getOrDefault(emptyList())

        val mapped = remote.mapNotNull { dto ->
            val lat = dto.lat.toDoubleOrNull() ?: return@mapNotNull null
            val lon = dto.lon.toDoubleOrNull() ?: return@mapNotNull null
            val cityName = dto.name?.takeIf { it.isNotBlank() }
                ?: dto.address?.city
                ?: dto.address?.town
                ?: dto.address?.village
                ?: dto.address?.municipality
                ?: dto.displayName.substringBefore(",").trim()
            if (cityName.isBlank()) return@mapNotNull null
            val region = dto.address?.state
                ?: dto.address?.county
                ?: dto.address?.cityDistrict
                ?: ""
            val country = dto.address?.country.orEmpty()
            CityOption(
                name = cityName,
                region = region,
                country = country,
                latitude = lat,
                longitude = lon
            )
        }.distinctBy { "${it.name.lowercase(Locale.ROOT)}|${it.region.lowercase(Locale.ROOT)}" }

        if (mapped.isNotEmpty()) return mapped

        // Fallback to local preset Vietnamese cities if offline or query matches closely
        return presetVietnamCities.filter {
            it.name.contains(trimmed, ignoreCase = true) ||
                it.region.contains(trimmed, ignoreCase = true)
        }
    }

    suspend fun reverseGeocodeBigDataCloud(latitude: Double, longitude: Double): String? {
        if (!latitude.isFinite() || !longitude.isFinite()) return null
        if (latitude == 0.0 && longitude == 0.0) return null
        if (latitude !in -90.0..90.0 || longitude !in -180.0..180.0) return null

        return runCatching {
            bigDataCloudApi.reverseGeocode(
                latitude = latitude,
                longitude = longitude,
                localityLanguage = "vi"
            )
        }.getOrNull()?.let { extractBigDataCloudCityName(it) }
    }

    suspend fun reverseGeocodeCity(latitude: Double, longitude: Double): String? {
        if (!latitude.isFinite() || !longitude.isFinite()) return null
        if (latitude == 0.0 && longitude == 0.0) return null
        if (latitude !in -90.0..90.0 || longitude !in -180.0..180.0) return null

        val bigDataCloudName = reverseGeocodeBigDataCloud(latitude, longitude)

        // If BigDataCloud already includes both ward/commune and parent city/province, return immediately
        if (!bigDataCloudName.isNullOrBlank() &&
            bigDataCloudName.contains(" - ") &&
            isGranularWardName(bigDataCloudName.substringBefore(" - "))
        ) {
            return bigDataCloudName
        }

        // Fallback/upgrade via OSM Nominatim /reverse for exact Vietnamese ward/commune resolution
        val nominatimName = runCatching {
            geocodingApi.reversePlace(
                latitude = latitude,
                longitude = longitude
            )
        }.getOrNull()?.let { extractNominatimPlaceName(it) }

        return pickMoreDetailedLocationName(nominatimName, bigDataCloudName)
    }

    internal fun pickMoreDetailedLocationName(primary: String?, secondary: String?): String? {
        val candidates = listOfNotNull(
            primary?.trim()?.takeIf { it.isNotBlank() },
            secondary?.trim()?.takeIf { it.isNotBlank() }
        )
        if (candidates.isEmpty()) return null
        return candidates.maxByOrNull { label ->
            val firstPart = label.substringBefore(" - ").trim()
            var score = 0
            if (isGranularWardName(firstPart)) score += 100
            if (label.contains(" - ")) score += 40
            if (isDistrictLevelName(firstPart)) score += 20
            score
        }
    }

    fun extractNominatimPlaceName(dto: NominatimPlaceDto): String? {
        val addr = dto.address ?: return normalizeAdminDisplayName(dto.displayName.substringBefore(","))
        val allGranularCandidates = listOfNotNull(
            addr.quarter,
            addr.suburb,
            addr.village,
            addr.neighbourhood,
            addr.hamlet,
            addr.town,
            dto.name
        ).map { it.trim() }.filter { it.isNotBlank() }

        val wardName = allGranularCandidates.firstOrNull { isGranularWardName(it) }
            ?: listOfNotNull(addr.quarter, addr.suburb, addr.village, addr.neighbourhood, addr.hamlet)
                .map { it.trim() }
                .firstOrNull { candidate ->
                    candidate.isNotBlank() &&
                        !isDistrictLevelName(candidate) &&
                        !candidate.equals(addr.city, ignoreCase = true) &&
                        !candidate.equals(addr.state, ignoreCase = true) &&
                        !candidate.equals(addr.country, ignoreCase = true)
                }

        val districtName = listOfNotNull(addr.cityDistrict, addr.county, addr.suburb, addr.town)
            .map { it.trim() }
            .firstOrNull { isDistrictLevelName(it) }

        val rawCity = addr.city?.trim()?.takeIf {
            it.isNotBlank() && !isGranularWardName(it) && !isDistrictLevelName(it)
        }
        val rawTownCity = addr.town?.trim()?.takeIf {
            it.startsWith("Thành phố ", ignoreCase = true) ||
                it.startsWith("Thị xã ", ignoreCase = true)
        }
        val cityOrProvince = normalizeAdminDisplayName(rawCity)
            ?: normalizeAdminDisplayName(rawTownCity)
            ?: normalizeAdminDisplayName(addr.state)
            ?: normalizeAdminDisplayName(addr.municipality)
            ?: normalizeAdminDisplayName(addr.country)

        return combineDetailedLocationName(
            granularPart = wardName ?: districtName,
            parentPart = cityOrProvince
        )
    }

    fun extractBigDataCloudCityName(dto: BigDataCloudReverseGeocodeDto): String? {
        val adminList = dto.localityInfo?.administrative.orEmpty()
        val rawLocality = dto.locality?.trim()
        val rawCity = dto.city?.trim()
        val rawSubdivision = dto.principalSubdivision?.trim()

        val wardFromLocality = rawLocality?.takeIf { loc ->
            loc.isNotBlank() &&
                !loc.equals(rawSubdivision, ignoreCase = true) &&
                !loc.equals(dto.countryName, ignoreCase = true) &&
                (isGranularWardName(loc) || (!isDistrictLevelName(loc) && !loc.equals(rawCity, ignoreCase = true)))
        }
        val wardFromAdmin = adminList
            .filter { (it.adminLevel ?: 0) >= 8 }
            .sortedByDescending { it.adminLevel ?: 0 }
            .firstNotNullOfOrNull { admin ->
                val raw = admin.name?.trim()
                if (!raw.isNullOrBlank() &&
                    !isDistrictLevelName(raw) &&
                    !raw.equals(rawSubdivision, ignoreCase = true)
                ) {
                    raw
                } else {
                    null
                }
            }
        val wardName = wardFromLocality ?: wardFromAdmin

        val districtName = rawCity?.takeIf { isDistrictLevelName(it) }
            ?: adminList
                .filter { it.adminLevel == 6 }
                .firstNotNullOfOrNull { admin ->
                    admin.name?.trim()?.takeIf { isDistrictLevelName(it) }
                }

        val cityValid = !rawCity.isNullOrBlank() &&
            !isGranularWardName(rawCity) &&
            !isDistrictLevelName(rawCity)
        val cityFromField = if (cityValid) normalizeAdminDisplayName(rawCity) else null
        val subdivisionName = normalizeAdminDisplayName(rawSubdivision)
        val adminCityOrProvince = adminList
            .filter { it.adminLevel == 6 || it.adminLevel == 4 }
            .sortedByDescending { it.adminLevel ?: 0 }
            .firstNotNullOfOrNull { admin ->
                val rawName = admin.name?.trim()
                if (rawName.isNullOrBlank() || isGranularWardName(rawName) || isDistrictLevelName(rawName)) {
                    null
                } else {
                    normalizeAdminDisplayName(rawName)
                }
            }

        val parentCityOrProvince = cityFromField
            ?: subdivisionName
            ?: adminCityOrProvince
            ?: normalizeAdminDisplayName(rawLocality?.takeIf { !isGranularWardName(it) && !isDistrictLevelName(it) })
            ?: normalizeAdminDisplayName(dto.countryName)

        return combineDetailedLocationName(
            granularPart = wardName ?: districtName,
            parentPart = parentCityOrProvince
        )
    }

    internal fun combineDetailedLocationName(granularPart: String?, parentPart: String?): String? {
        val granular = granularPart?.trim()?.takeIf { it.isNotBlank() }
        val parent = parentPart?.trim()?.takeIf { it.isNotBlank() }
        return when {
            granular != null && parent != null -> {
                val normGranular = cleanVietnamesePlaceName(granular) ?: granular
                val normParent = cleanVietnamesePlaceName(parent) ?: parent
                if (granular.equals(parent, ignoreCase = true) ||
                    normGranular.equals(normParent, ignoreCase = true)
                ) {
                    parent
                } else {
                    "$granular - $parent"
                }
            }
            granular != null -> granular
            else -> parent
        }
    }

    fun normalizeAdminDisplayName(raw: String?): String? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isBlank()) return null
        val lower = trimmed.lowercase(Locale.ROOT)
        if (lower == "thành phố hồ chí minh" || lower == "tp. hồ chí minh" || lower == "tp hcm" || lower == "hồ chí minh") {
            return "TP. Hồ Chí Minh"
        }
        var normalized = trimmed
        val suffixes = listOf(" Province", " Municipality")
        for (suffix in suffixes) {
            if (normalized.endsWith(suffix, ignoreCase = true) && normalized.length > suffix.length + 2) {
                normalized = normalized.substring(0, normalized.length - suffix.length).trim()
                break
            }
        }
        return normalized.takeIf { it.isNotBlank() }
    }

    fun isDistrictLevelName(raw: String?): Boolean {
        val lower = raw?.trim()?.lowercase(Locale.ROOT).orEmpty()
        if (lower.isBlank()) return false
        return lower.startsWith("quận ") ||
            lower.startsWith("huyện ") ||
            lower.startsWith("district ")
    }

    fun cleanVietnamesePlaceName(raw: String?): String? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isBlank()) return null

        val lower = trimmed.lowercase(Locale.ROOT)
        if (lower == "thành phố hồ chí minh" || lower == "tp. hồ chí minh" || lower == "tp hcm" || lower == "hồ chí minh") {
            return "TP. Hồ Chí Minh"
        }
        val prefixes = listOf(
            "Thành phố ",
            "Thị xã ",
            "Tỉnh ",
            "Thị trấn "
        )
        var cleaned = trimmed
        for (prefix in prefixes) {
            if (cleaned.startsWith(prefix, ignoreCase = true)) {
                cleaned = cleaned.substring(prefix.length).trim()
                break
            }
        }
        val suffixes = listOf(
            " Province",
            " Municipality",
            " City"
        )
        for (suffix in suffixes) {
            if (cleaned.endsWith(suffix, ignoreCase = true) && cleaned.length > suffix.length + 2) {
                cleaned = cleaned.substring(0, cleaned.length - suffix.length).trim()
                break
            }
        }
        return cleaned.takeIf { it.isNotBlank() }
    }

    fun isGranularWardName(raw: String?): Boolean {
        val lower = raw?.trim()?.lowercase(Locale.ROOT).orEmpty()
        if (lower.isBlank()) return true
        return lower.startsWith("phường ") ||
            lower.startsWith("xã ") ||
            lower.startsWith("thị trấn ") ||
            lower.startsWith("ấp ") ||
            lower.startsWith("thôn ") ||
            lower.startsWith("tổ ") ||
            lower.startsWith("khu phố ") ||
            lower.startsWith("ward ") ||
            lower.startsWith("commune ")
    }

    val presetVietnamCities = listOf(
        CityOption("Cần Thơ", "Cần Thơ", "Việt Nam", 10.0452, 105.7469),
        CityOption("Sóc Trăng", "Sóc Trăng", "Việt Nam", 9.6025, 105.9739),
        CityOption("TP. Hồ Chí Minh", "Hồ Chí Minh", "Việt Nam", 10.8231, 106.6297),
        CityOption("Hà Nội", "Hà Nội", "Việt Nam", 21.0285, 105.8542),
        CityOption("Đà Nẵng", "Đà Nẵng", "Việt Nam", 16.0544, 108.2022),
        CityOption("Nha Trang", "Khánh Hòa", "Việt Nam", 12.2388, 109.1967),
        CityOption("Đà Lạt", "Lâm Đồng", "Việt Nam", 11.9404, 108.4583),
        CityOption("Huế", "Thừa Thiên Huế", "Việt Nam", 16.4637, 107.5909),
        CityOption("Hải Phòng", "Hải Phòng", "Việt Nam", 20.8449, 106.6881)
    )
}
