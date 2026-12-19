package com.example.data

import android.annotation.SuppressLint
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.example.location.LocFix
import com.example.location.LocFixSelector
import com.example.model.FullWeatherBundle
import com.example.weather.DefaultCoordinateWeatherProvider
import com.example.weather.HonorSystemWeatherReader
import com.example.weather.WeatherProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs

fun interface CoordinateReverseGeocoder {
    suspend fun reverseGeocode(latitude: Double, longitude: Double): String?
}

object BigDataCloudReverseGeocoder : CoordinateReverseGeocoder {
    override suspend fun reverseGeocode(latitude: Double, longitude: Double): String? {
        return WeatherServiceClient.reverseGeocodeBigDataCloud(latitude, longitude)
    }
}

data class CoordinateWeatherData(
    val fix: LocFix,
    val placeName: String?,
    val weatherBundle: FullWeatherBundle?,
    val weatherError: String? = null
)

/**
 * Coordinates weather telemetry and place-name resolution from raw (latitude, longitude)
 * or [LocFix] coordinates:
 * - Branch 1: Weather data by coordinates via pluggable [WeatherProvider]
 * - Branch 2: Reverse Geocoding by coordinates via BigDataCloud ([CoordinateReverseGeocoder])
 *
 * Swapping [WeatherProvider] never requires modifying GPS / [com.example.location.GpsSession].
 */
class WeatherRepository(
    context: Context? = null,
    private val weatherProvider: WeatherProvider = requireNotNull(context) {
        "Context is required when using default WeatherProvider"
    }.let(::DefaultCoordinateWeatherProvider),
    private val reverseGeocoder: CoordinateReverseGeocoder = BigDataCloudReverseGeocoder,
    private val offlineWeatherReader: (Long) -> FullWeatherBundle? = { now ->
        context?.applicationContext?.let { HonorSystemWeatherReader.readFromSystemWeather(it, now) }
    },
    private val networkAvailabilityCheck: () -> Boolean = {
        context?.applicationContext?.let(::checkNetworkAvailable) ?: true
    }
) {
    private val cacheLock = Any()

    @Volatile
    private var cachedGeocodeLat: Double = Double.NaN

    @Volatile
    private var cachedGeocodeLon: Double = Double.NaN

    @Volatile
    private var cachedGeocodeCity: String? = null

    suspend fun fetchWeatherByCoordinates(
        latitude: Double,
        longitude: Double,
        forceRefresh: Boolean = false,
        allowNetwork: Boolean = true
    ): Result<FullWeatherBundle> {
        if (!LocFixSelector.isValidCoordinateValues(latitude, longitude)) {
            return Result.failure(IllegalArgumentException("Tọa độ không hợp lệ"))
        }
        val canUseNetwork = forceRefresh || (allowNetwork && networkAvailabilityCheck())
        if (!canUseNetwork) {
            return Result.failure(IllegalStateException("Không có kết nối mạng để tải dự báo trực tuyến"))
        }
        return runCatching {
            weatherProvider.fetchWeatherByCoordinates(
                latitude = latitude,
                longitude = longitude,
                forceRefresh = forceRefresh
            )
        }
    }

    fun fetchOfflineSystemWeather(
        latitude: Double,
        longitude: Double
    ): Result<FullWeatherBundle> {
        if (!LocFixSelector.isValidCoordinateValues(latitude, longitude)) {
            return Result.failure(IllegalArgumentException("Tọa độ không hợp lệ"))
        }
        val now = System.currentTimeMillis()
        val offline = runCatching { offlineWeatherReader(now) }.getOrNull()
            ?: return Result.failure(IllegalStateException("Không có dữ liệu thời tiết hệ thống ngoại tuyến"))
        val normalized = offline.copy(
            source = com.example.model.WeatherDataSource.HONOR_SYSTEM_WEATHER,
            sourceSummary = "Honor/Huawei (Ngoại tuyến)",
            fetchedAtMillis = now
        )
        return when (val check = com.example.weather.WeatherQualityValidator.validateBundle(
            bundle = normalized,
            requestedLatitude = latitude,
            requestedLongitude = longitude,
            nowMillis = now
        )) {
            is com.example.weather.WeatherValidationResult.Valid -> Result.success(check.bundle)
            is com.example.weather.WeatherValidationResult.Invalid -> {
                com.example.weather.WeatherQualityValidator.logRejection("Honor System", check.reason)
                Result.failure(IllegalStateException("Dữ liệu ngoại tuyến không hợp lệ: ${check.reason}"))
            }
        }
    }

    suspend fun resolvePlaceNameByCoordinates(
        latitude: Double,
        longitude: Double,
        timeoutMs: Long = 4_500L
    ): String? {
        if (!LocFixSelector.isValidCoordinateValues(latitude, longitude)) return null

        synchronized(cacheLock) {
            val cached = cachedGeocodeCity
            if (!cached.isNullOrBlank() &&
                hasGranularPlaceLabel(cached) &&
                cachedGeocodeLat.isFinite() &&
                cachedGeocodeLon.isFinite() &&
                abs(latitude - cachedGeocodeLat) <= GEOCODE_CACHE_DELTA_DEG &&
                abs(longitude - cachedGeocodeLon) <= GEOCODE_CACHE_DELTA_DEG
            ) {
                return cached
            }
        }

        val resolved = withContext(Dispatchers.IO) {
            withTimeoutOrNull(timeoutMs) {
                reverseGeocoder.reverseGeocode(latitude, longitude)
            }
        }?.trim()?.takeIf { it.isNotBlank() }

        if (resolved != null) {
            synchronized(cacheLock) {
                cachedGeocodeLat = latitude
                cachedGeocodeLon = longitude
                cachedGeocodeCity = resolved
            }
        }
        return resolved
    }

    suspend fun fetchForFix(
        fix: LocFix,
        forceRefresh: Boolean = false,
        allowNetwork: Boolean = true
    ): CoordinateWeatherData = coroutineScope {
        val weatherDeferred = async {
            fetchWeatherByCoordinates(
                latitude = fix.latitude,
                longitude = fix.longitude,
                forceRefresh = forceRefresh,
                allowNetwork = allowNetwork
            )
        }
        val placeDeferred = async {
            resolvePlaceNameByCoordinates(fix.latitude, fix.longitude)
        }
        val weatherResult = weatherDeferred.await()
        CoordinateWeatherData(
            fix = fix,
            placeName = placeDeferred.await(),
            weatherBundle = weatherResult.getOrNull(),
            weatherError = weatherResult.exceptionOrNull()?.localizedMessage
        )
    }

    companion object {
        private const val GEOCODE_CACHE_DELTA_DEG = 0.002

        fun hasGranularPlaceLabel(name: String?): Boolean {
            val trimmed = name?.trim().orEmpty()
            if (trimmed.isBlank()) return false
            return trimmed.contains(" - ") ||
                WeatherServiceClient.isGranularWardName(trimmed) ||
                WeatherServiceClient.isDistrictLevelName(trimmed)
        }

        @SuppressLint("MissingPermission")
        private fun checkNetworkAvailable(appContext: Context): Boolean {
            val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return true
            val network = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(network) ?: return false
            return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        }
    }
}
