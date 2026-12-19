package com.example.weather

import android.content.Context
import com.example.model.FullWeatherBundle

/**
 * Pluggable weather source contract that depends ONLY on coordinates (latitude, longitude).
 * Swapping or modifying weather APIs here requires zero changes to [com.example.location.LocFix]
 * or [com.example.location.GpsSession].
 */
interface WeatherProvider {
    suspend fun fetchWeatherByCoordinates(
        latitude: Double,
        longitude: Double,
        forceRefresh: Boolean = false
    ): FullWeatherBundle
}

class DefaultCoordinateWeatherProvider(context: Context) : WeatherProvider {
    private val appContext = context.applicationContext

    init {
        WeatherEngine.init(appContext)
    }

    override suspend fun fetchWeatherByCoordinates(
        latitude: Double,
        longitude: Double,
        forceRefresh: Boolean
    ): FullWeatherBundle {
        return WeatherEngine.fetchBestWeather(
            latitude = latitude,
            longitude = longitude,
            forceRefresh = forceRefresh
        )
    }
}
