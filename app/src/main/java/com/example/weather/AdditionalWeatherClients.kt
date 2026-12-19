package com.example.weather

import android.content.Context
import com.example.model.WeatherDataSource
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import okhttp3.Cache
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.Path
import retrofit2.http.Query
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

// ==================== Aviation Weather Center (METAR) DTOs ====================

@JsonClass(generateAdapter = true)
data class MetarCloudDto(
    val cover: String? = null,
    val base: Int? = null
)

@JsonClass(generateAdapter = true)
data class MetarStationDto(
    val icaoId: String? = null,
    val obsTime: Long? = null,
    val temp: Double? = null,
    val dewp: Double? = null,
    val wdir: Any? = null,
    val wspd: Double? = null,
    val slp: Double? = null,
    val altim: Double? = null,
    val wxString: String? = null,
    val rawOb: String? = null,
    val lat: Double? = null,
    val lon: Double? = null,
    val clouds: List<MetarCloudDto>? = null
)

interface AviationWeatherMetarApi {
    @GET("api/data/metar")
    suspend fun getNearbyMetars(
        @Query("bbox") bbox: String,
        @Query("hours") hours: Int = 2,
        @Query("format") format: String = "json",
        @Header("Cache-Control") cacheControl: String? = null
    ): List<MetarStationDto>
}

data class MetarParsedObservation(
    val stationId: String,
    val distanceKm: Double,
    val ageMinutes: Long,
    val weight: Float,
    val tempC: Float?,
    val humidityPercent: Int?,
    val windSpeedKmh: Float?,
    val windDirectionDeg: Int?,
    val pressureHpa: Float?,
    val weatherCode: Int,
    val cloudCoverPercent: Float?,
    val hasActiveWx: Boolean
)

object MetarObservationClient {

    @Volatile
    private var cacheDirRef: File? = null

    fun initCache(context: Context) {
        if (cacheDirRef == null) {
            cacheDirRef = File(context.applicationContext.cacheDir, "metar_http_cache")
        }
    }

    private val moshi: Moshi by lazy {
        Moshi.Builder()
            .addLast(KotlinJsonAdapterFactory())
            .build()
    }

    private val okHttpClient: OkHttpClient by lazy {
        val builder = OkHttpClient.Builder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(4, TimeUnit.SECONDS)
        cacheDirRef?.let { dir ->
            runCatching { builder.cache(Cache(dir, 1024L * 1024L)) }
        }
        builder.build()
    }

    private val api: AviationWeatherMetarApi by lazy {
        Retrofit.Builder()
            .baseUrl("https://aviationweather.gov/")
            .client(okHttpClient)
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()
            .create(AviationWeatherMetarApi::class.java)
    }

    suspend fun fetchNearestObservation(
        latitude: Double,
        longitude: Double,
        forceRefresh: Boolean = false,
        nowMillis: Long = System.currentTimeMillis()
    ): MetarParsedObservation? {
        val latDelta = 0.95
        val lonDelta = 0.95 / cos(Math.toRadians(latitude)).coerceAtLeast(0.25)
        val bbox = String.format(
            Locale.US,
            "%.4f,%.4f,%.4f,%.4f",
            (latitude - latDelta).coerceIn(-89.9, 89.9),
            (longitude - lonDelta).coerceIn(-179.9, 179.9),
            (latitude + latDelta).coerceIn(-89.9, 89.9),
            (longitude + lonDelta).coerceIn(-179.9, 179.9)
        )
        val stations = api.getNearbyMetars(
            bbox = bbox,
            hours = 2,
            format = "json",
            cacheControl = if (forceRefresh) "no-cache" else null
        )
        return selectBestMetarStation(stations, latitude, longitude, nowMillis)
    }

    fun selectBestMetarStation(
        stations: List<MetarStationDto>,
        targetLat: Double,
        targetLon: Double,
        nowMillis: Long = System.currentTimeMillis()
    ): MetarParsedObservation? {
        if (stations.isEmpty()) return null
        val nowSec = nowMillis / 1000L
        var best: MetarParsedObservation? = null
        var bestScore = Float.MAX_VALUE

        for (st in stations) {
            val stLat = st.lat?.takeIf { it.isFinite() && it in -90.0..90.0 } ?: continue
            val stLon = st.lon?.takeIf { it.isFinite() && it in -180.0..180.0 } ?: continue
            val obsTime = st.obsTime ?: continue
            // Reject future-dated METAR observations beyond 15 minutes clock skew
            if (obsTime > nowSec + 15L * 60L) continue
            val ageSec = (nowSec - obsTime).coerceAtLeast(0L)
            if (ageSec > 3L * 3600L) continue

            val distKm = haversineKm(targetLat, targetLon, stLat, stLon)
            if (distKm > 110.0) continue

            val parsed = parseMetarStation(st, distKm, ageSec / 60L) ?: continue
            // Favor close & recent stations; 1 min counts ~0.4 km equivalent
            val score = distKm.toFloat() + (ageSec / 60f) * 0.4f
            if (score < bestScore) {
                bestScore = score
                best = parsed
            }
        }
        return best
    }

    fun parseMetarStation(
        station: MetarStationDto,
        distanceKm: Double,
        ageMinutes: Long
    ): MetarParsedObservation? {
        val tempC = station.temp?.takeIf { it.isFinite() }?.toFloat()
            ?.takeIf { it in -60f..60f }
        val dewpC = station.dewp?.takeIf { it.isFinite() }?.toFloat()
        val humidity = if (tempC != null && dewpC != null) {
            computeHumidityFromDewPoint(tempC, dewpC)
        } else null

        val windKmh = station.wspd?.takeIf { it.isFinite() && it >= 0.0 }?.let { (it * 1.852).toFloat() }
        val windDir = when (val raw = station.wdir) {
            is Number -> ((raw.toInt() % 360) + 360) % 360
            is String -> raw.trim().toIntOrNull()?.let { ((it % 360) + 360) % 360 }
            else -> null
        }

        val pressureHpa = (station.slp ?: station.altim)?.takeIf { it.isFinite() }?.let { raw ->
            // Aviation altim in North America can be inHg (~29.92) while international/AWC METAR uses hPa (~1012)
            if (raw < 100.0) (raw * 33.8639).toFloat() else raw.toFloat()
        }?.takeIf { it in 850f..1085f }

        val skyInfo = resolveMetarSkyAndWeather(station.wxString, station.clouds, station.rawOb)
        val resolvedWmo = skyInfo.wmoCode ?: return null
        if (tempC == null && !skyInfo.hasActiveWx) {
            return null
        }

        val distFactor = when {
            distanceKm <= 25.0 -> 2.1f
            distanceKm <= 55.0 -> 1.75f
            distanceKm <= 85.0 -> 1.3f
            else -> 0.95f
        }
        val ageFactor = when {
            ageMinutes <= 45L -> 1.0f
            ageMinutes <= 90L -> 0.85f
            else -> 0.65f
        }

        return MetarParsedObservation(
            stationId = station.icaoId.orEmpty().ifBlank { "METAR" },
            distanceKm = distanceKm,
            ageMinutes = ageMinutes,
            weight = (distFactor * ageFactor).coerceIn(0.6f, 2.1f),
            tempC = tempC,
            humidityPercent = humidity,
            windSpeedKmh = windKmh,
            windDirectionDeg = windDir,
            pressureHpa = pressureHpa,
            weatherCode = resolvedWmo,
            cloudCoverPercent = skyInfo.cloudCoverPercent,
            hasActiveWx = skyInfo.hasActiveWx
        )
    }

    private data class MetarSkyInfo(
        val wmoCode: Int?,
        val cloudCoverPercent: Float?,
        val hasActiveWx: Boolean
    )

    private fun resolveMetarSkyAndWeather(
        wxString: String?,
        clouds: List<MetarCloudDto>?,
        rawOb: String?
    ): MetarSkyInfo {
        val cloudCover = resolveCloudCoverFromLayers(clouds, rawOb)
        val skyWmo = when {
            cloudCover == null -> null
            cloudCover < 16f -> 0
            cloudCover < 38f -> 1
            cloudCover < 73f -> 2
            else -> 3
        }

        val wxUpper = wxString.orEmpty().uppercase(Locale.US).trim()
        if (wxUpper.isNotBlank()) {
            val activeWmo = when {
                wxUpper.contains("TS") -> 95
                wxUpper.contains("SN") || wxUpper.contains("SG") ||
                    wxUpper.contains("PL") || wxUpper.contains("GS") || wxUpper.contains("GR") -> 73
                wxUpper.contains("FG") -> 45
                wxUpper.contains("BR") && (cloudCover == null || cloudCover >= 50f) -> 45
                wxUpper.contains("+RA") || wxUpper.contains("+SHRA") -> 65
                wxUpper.contains("-RA") || wxUpper.contains("-SHRA") || wxUpper.contains("DZ") -> 53
                wxUpper.contains("RA") || wxUpper.contains("SH") -> 61
                else -> null
            }
            if (activeWmo != null) {
                return MetarSkyInfo(
                    wmoCode = activeWmo,
                    cloudCoverPercent = cloudCover,
                    hasActiveWx = true
                )
            }
        }

        return MetarSkyInfo(
            wmoCode = skyWmo,
            cloudCoverPercent = cloudCover,
            hasActiveWx = false
        )
    }

    private fun resolveCloudCoverFromLayers(
        clouds: List<MetarCloudDto>?,
        rawOb: String?
    ): Float? {
        if (!clouds.isNullOrEmpty()) {
            var maxCover = -1f
            for (layer in clouds) {
                val c = when (layer.cover?.uppercase(Locale.US)?.trim()) {
                    "OVC", "VV" -> 95f
                    "BKN" -> 76f
                    "SCT" -> 45f
                    "FEW" -> 20f
                    "CLR", "SKC", "NSC", "NCD", "CAVOK" -> 5f
                    else -> -1f
                }
                if (c > maxCover) maxCover = c
            }
            if (maxCover >= 0f) return maxCover
        }

        val raw = rawOb.orEmpty().uppercase(Locale.US)
        return when {
            raw.contains("CAVOK") || raw.contains(" SKC") || raw.contains(" CLR") || raw.contains(" NSC") -> 5f
            raw.contains(" OVC") || raw.contains(" VV") -> 95f
            raw.contains(" BKN") -> 76f
            raw.contains(" SCT") -> 45f
            raw.contains(" FEW") -> 20f
            else -> null
        }
    }

    private fun computeHumidityFromDewPoint(tempC: Float, dewpC: Float): Int {
        val es = exp((17.625 * tempC) / (243.04 + tempC))
        val e = exp((17.625 * dewpC) / (243.04 + dewpC))
        return ((e / es) * 100.0).roundToInt().coerceIn(5, 100)
    }

    fun haversineKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6371.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2).pow(2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2).pow(2)
        val c = 2 * atan2(sqrt(a), sqrt(1 - a))
        return r * c
    }
}

// ==================== wttr.in JSON Client ====================

@JsonClass(generateAdapter = true)
data class WttrNearestAreaDto(
    val latitude: String? = null,
    val longitude: String? = null
)

@JsonClass(generateAdapter = true)
data class WttrForecastResponse(
    val current_condition: List<WttrCurrentDto>? = null,
    val nearest_area: List<WttrNearestAreaDto>? = null
)

@JsonClass(generateAdapter = true)
data class WttrCurrentDto(
    val temp_C: String? = null,
    val FeelsLikeC: String? = null,
    val humidity: String? = null,
    val windspeedKmph: String? = null,
    val winddirDegree: String? = null,
    val pressure: String? = null,
    val cloudcover: String? = null,
    val precipMM: String? = null,
    val uvIndex: String? = null,
    val weatherCode: String? = null,
    val observation_time: String? = null,
    val localObsDateTime: String? = null
)

interface WttrWeatherApi {
    @GET("{coords}")
    suspend fun getWeather(
        @Path("coords", encoded = true) coords: String,
        @Query("format") format: String = "j1",
        @Header("Cache-Control") cacheControl: String? = null
    ): WttrForecastResponse
}

data class WttrParsedCondition(
    val tempC: Float,
    val apparentTempC: Float?,
    val humidityPercent: Int?,
    val windSpeedKmh: Float?,
    val windDirectionDeg: Int?,
    val pressureHpa: Float?,
    val cloudCoverPercent: Float?,
    val precipMm: Float?,
    val uvIndex: Float?,
    val weatherCode: Int,
    val validAtMillis: Long? = null,
    val latitude: Double? = null,
    val longitude: Double? = null
)

object WttrWeatherClient {

    @Volatile
    private var cacheDirRef: File? = null

    fun initCache(context: Context) {
        if (cacheDirRef == null) {
            cacheDirRef = File(context.applicationContext.cacheDir, "wttr_http_cache")
        }
    }

    private val moshi: Moshi by lazy {
        Moshi.Builder()
            .addLast(KotlinJsonAdapterFactory())
            .build()
    }

    private val okHttpClient: OkHttpClient by lazy {
        val builder = OkHttpClient.Builder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(4, TimeUnit.SECONDS)
        cacheDirRef?.let { dir ->
            runCatching { builder.cache(Cache(dir, 1024L * 1024L)) }
        }
        builder.build()
    }

    private val api: WttrWeatherApi by lazy {
        Retrofit.Builder()
            .baseUrl("https://wttr.in/")
            .client(okHttpClient)
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()
            .create(WttrWeatherApi::class.java)
    }

    suspend fun fetchCurrentCondition(
        latitude: Double,
        longitude: Double,
        forceRefresh: Boolean = false,
        nowMillis: Long = System.currentTimeMillis()
    ): WttrParsedCondition? {
        val coords = String.format(Locale.US, "%.4f,%.4f", latitude, longitude)
        val response = api.getWeather(
            coords = coords,
            format = "j1",
            cacheControl = if (forceRefresh) "no-cache" else null
        )
        val current = response.current_condition?.firstOrNull() ?: return null
        val area = response.nearest_area?.firstOrNull()
        val areaLat = area?.latitude?.toDoubleOrNull()?.takeIf { it.isFinite() && it in -90.0..90.0 }
        val areaLon = area?.longitude?.toDoubleOrNull()?.takeIf { it.isFinite() && it in -180.0..180.0 }
        return parseWttrCurrent(
            dto = current,
            areaLatitude = areaLat,
            areaLongitude = areaLon,
            nowMillis = nowMillis
        )
    }

    fun parseWttrCurrent(
        dto: WttrCurrentDto,
        areaLatitude: Double? = null,
        areaLongitude: Double? = null,
        nowMillis: Long = System.currentTimeMillis()
    ): WttrParsedCondition? {
        val tempC = dto.temp_C?.trim()?.toFloatOrNull()
            ?.takeIf { it.isFinite() && it in -60f..60f }
            ?: return null
        val wwoCode = dto.weatherCode?.trim()?.toIntOrNull() ?: return null
        val cloud = dto.cloudcover?.trim()?.toFloatOrNull()?.takeIf { it.isFinite() }?.coerceIn(0f, 100f)
        val precipMm = dto.precipMM?.trim()?.toFloatOrNull()?.takeIf { it.isFinite() && it >= 0f }
        val mappedWmo = mapWwoCodeToWmoOrNull(wwoCode, cloud, precipMm) ?: return null
        val validAtMillis = parseWttrUtcObservationTime(dto.observation_time, nowMillis)

        return WttrParsedCondition(
            tempC = tempC,
            apparentTempC = dto.FeelsLikeC?.trim()?.toFloatOrNull()?.takeIf { it.isFinite() && it in -75f..75f },
            humidityPercent = dto.humidity?.trim()?.toIntOrNull()?.takeIf { it in 0..100 },
            windSpeedKmh = dto.windspeedKmph?.trim()?.toFloatOrNull()?.takeIf { it.isFinite() && it in 0f..250f },
            windDirectionDeg = dto.winddirDegree?.trim()?.toIntOrNull()?.let { ((it % 360) + 360) % 360 },
            pressureHpa = dto.pressure?.trim()?.toFloatOrNull()?.takeIf { it.isFinite() && it in 850f..1085f },
            cloudCoverPercent = cloud,
            precipMm = precipMm,
            uvIndex = dto.uvIndex?.trim()?.toFloatOrNull()?.takeIf { it.isFinite() && it in 0f..18f },
            weatherCode = mappedWmo,
            validAtMillis = validAtMillis,
            latitude = areaLatitude,
            longitude = areaLongitude
        )
    }

    private fun parseWttrUtcObservationTime(obsTime: String?, nowMillis: Long): Long? {
        if (obsTime.isNullOrBlank()) return null
        val trimmed = obsTime.trim()
        val utcTz = TimeZone.getTimeZone("UTC")
        val timeFmt = runCatching {
            SimpleDateFormat("hh:mm a", Locale.US).apply {
                timeZone = utcTz
                isLenient = false
            }.parse(trimmed)
        }.getOrNull() ?: return null

        val parsedCal = Calendar.getInstance(utcTz).apply { time = timeFmt }
        val candidateCal = Calendar.getInstance(utcTz).apply {
            timeInMillis = nowMillis
            set(Calendar.HOUR_OF_DAY, parsedCal.get(Calendar.HOUR_OF_DAY))
            set(Calendar.MINUTE, parsedCal.get(Calendar.MINUTE))
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        // If UTC clock just crossed midnight relative to observation_time, check previous day
        if (candidateCal.timeInMillis - nowMillis > 6L * 3600_000L) {
            candidateCal.add(Calendar.DAY_OF_MONTH, -1)
        }
        return candidateCal.timeInMillis
    }

    fun mapWwoCodeToWmoOrNull(
        wwoCode: Int,
        cloudCoverPercent: Float? = null,
        precipMm: Float? = null
    ): Int? {
        return when (wwoCode) {
            113 -> 0
            116 -> if ((cloudCoverPercent ?: 35f) < 30f) 1 else 2
            119, 122 -> 3
            143, 248, 260 -> 45
            176 -> {
                // "Patchy rain possible": treat as rain only when precipitation is non-trivial
                if ((precipMm ?: 0f) >= 0.2f) 53
                else when {
                    (cloudCoverPercent ?: 50f) >= 73f -> 3
                    (cloudCoverPercent ?: 50f) >= 38f -> 2
                    else -> 1
                }
            }
            263, 266, 281, 284, 293, 296, 311, 353 -> 53
            299, 302, 356 -> 61
            305, 308, 314, 359 -> 65
            179, 182, 185, 227, 230, 317, 320, 323, 326, 329, 332, 335, 338, 350,
            362, 365, 368, 371, 374, 377 -> 73
            200, 386, 389, 392, 395 -> 95
            else -> when {
                cloudCoverPercent == null -> null
                cloudCoverPercent < 16f -> 0
                cloudCoverPercent < 38f -> 1
                cloudCoverPercent < 73f -> 2
                else -> 3
            }
        }
    }

    fun mapWwoCodeToWmo(
        wwoCode: Int,
        cloudCoverPercent: Float? = null,
        precipMm: Float? = null
    ): Int {
        return mapWwoCodeToWmoOrNull(wwoCode, cloudCoverPercent, precipMm) ?: 2
    }
}
