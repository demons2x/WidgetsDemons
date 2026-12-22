package com.example

import com.example.model.FullWeatherBundle
import com.example.model.WeatherDataSource
import com.example.weather.OpenMeteoCurrentDto
import com.example.weather.OpenMeteoForecastResponse
import com.example.weather.OpenMeteoHourlyDto
import com.example.weather.OpenMeteoWeatherClient
import com.example.weather.WeatherApiAstroDto
import com.example.weather.WeatherApiComClient
import com.example.weather.WeatherApiConditionDto
import com.example.weather.WeatherApiCurrentDto
import com.example.weather.WeatherApiDayDto
import com.example.weather.WeatherApiForecastDayDto
import com.example.weather.WeatherApiForecastDto
import com.example.weather.WeatherApiForecastResponse
import com.example.weather.WeatherApiHourDto
import com.example.weather.WeatherApiLocationDto
import com.example.weather.WeatherFusionEngine
import com.example.weather.WeatherParseResult
import com.example.weather.WeatherQualityValidator
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class WeatherApiComFusionTest {

    private val baseNowMs = 1_765_000_000_000L
    private val baseNowSec = baseNowMs / 1000L

    @Before
    fun setUp() {
        WeatherFusionEngine.clearCacheForTests()
    }

    private fun sampleBundle(
        temp: Int,
        wmo: Int = 2,
        source: WeatherDataSource,
        lat: Double = 10.0452,
        lon: Double = 105.7469,
        validAt: Long = baseNowMs,
        fetchedAt: Long = baseNowMs
    ) = FullWeatherBundle(
        currentTempC = temp,
        apparentTempC = temp + 2f,
        highTempC = temp + 3,
        lowTempC = temp - 4,
        humidityPercent = 72,
        windSpeedKmh = 11f,
        windDirectionDeg = 135,
        surfacePressureHpa = 1011f,
        precipitationProbPercent = 20,
        precipitationMm = 0f,
        uvIndex = 6f,
        sunriseLabel = "05:55",
        sunsetLabel = "17:45",
        weatherCode = wmo,
        isDay = true,
        conditionLabel = "Mây rải rác",
        source = source,
        sourceSummary = source.label,
        hourly = emptyList(),
        daily = emptyList(),
        latitude = lat,
        longitude = lon,
        validAtMillis = validAt,
        fetchedAtMillis = fetchedAt
    )

    private fun sampleWeatherApiResponse(
        tempC: Double = 30.4,
        conditionCode: Int = 1003,
        conditionText: String = "Có mây rải rác",
        isDay: Int = 1,
        precipMm: Double = 0.0,
        chanceOfRain: Int = 85,
        lastUpdatedEpoch: Long = baseNowSec - 300L,
        lat: Double = 10.0452,
        lon: Double = 105.7469
    ) = WeatherApiForecastResponse(
        location = WeatherApiLocationDto(
            name = "Can Tho",
            region = "Can Tho",
            country = "Vietnam",
            lat = lat,
            lon = lon,
            tzId = "Asia/Ho_Chi_Minh",
            localtimeEpoch = baseNowSec
        ),
        current = WeatherApiCurrentDto(
            lastUpdatedEpoch = lastUpdatedEpoch,
            lastUpdated = "2025-12-06 14:00",
            tempC = tempC,
            isDay = isDay,
            condition = WeatherApiConditionDto(text = conditionText, code = conditionCode),
            windKph = 12.6,
            windDegree = 140,
            pressureMb = 1010.0,
            precipMm = precipMm,
            humidity = 75,
            cloud = 50,
            feelslikeC = 34.2,
            visKm = 10.0,
            uv = 7.0
        ),
        forecast = WeatherApiForecastDto(
            forecastday = listOf(
                WeatherApiForecastDayDto(
                    date = "2025-12-06",
                    day = WeatherApiDayDto(
                        maxtempC = 33.0,
                        mintempC = 24.5,
                        maxwindKph = 16.0,
                        totalprecipMm = 1.2,
                        dailyWillItRain = 1,
                        dailyChanceOfRain = chanceOfRain,
                        condition = WeatherApiConditionDto(text = "Mưa rào nhẹ", code = 1180),
                        uv = 8.0
                    ),
                    astro = WeatherApiAstroDto(sunrise = "06:02 AM", sunset = "05:41 PM"),
                    hour = listOf(
                        WeatherApiHourDto(
                            timeEpoch = lastUpdatedEpoch,
                            time = "2025-12-06 14:00",
                            tempC = 30.4,
                            isDay = 1,
                            condition = WeatherApiConditionDto(text = "Có mây", code = 1003),
                            windKph = 12.6,
                            precipMm = 0.0,
                            humidity = 75,
                            cloud = 50,
                            feelslikeC = 34.2,
                            willItRain = 1,
                            chanceOfRain = chanceOfRain,
                            visKm = 10.0,
                            uv = 7.0
                        )
                    )
                )
            )
        )
    )

    // Scenario 1: WeatherAPI.com primary succeeds -> stops immediately, does not call MET Norway or Open-Meteo
    @Test
    fun scenario1_primaryWeatherApiSuccess_skipsSecondaryAndTertiary() = runTest {
        var primaryCalls = 0
        var metCalls = 0
        var omCalls = 0

        val result = WeatherFusionEngine.fetchSequentialWithFallback(
            latitude = 10.0452,
            longitude = 105.7469,
            forceRefresh = true,
            nowMillis = { baseNowMs },
            primaryWeatherApi = {
                primaryCalls++
                sampleBundle(temp = 31, wmo = 1, source = WeatherDataSource.WEATHER_API_PRIMARY)
            },
            secondaryMetNorway = {
                metCalls++
                sampleBundle(temp = 28, wmo = 61, source = WeatherDataSource.MET_NORWAY_PRIMARY)
            },
            tertiaryOpenMeteo = {
                omCalls++
                sampleBundle(temp = 26, wmo = 95, source = WeatherDataSource.OPEN_METEO_FALLBACK)
            },
            weatherApiConfigured = true
        )

        assertEquals(1, primaryCalls)
        assertEquals(0, metCalls)
        assertEquals(0, omCalls)
        assertEquals(WeatherDataSource.WEATHER_API_PRIMARY, result.source)
        assertEquals(31, result.currentTempC)
        assertEquals(1, result.weatherCode)
        assertEquals("WeatherAPI.com", result.sourceSummary)
    }

    // Scenario 2: WeatherAPI.com fails -> falls back to MET Norway, skips Open-Meteo
    @Test
    fun scenario2_primaryFails_fallsBackToMetNorway() = runTest {
        var metCalls = 0
        var omCalls = 0

        val result = WeatherFusionEngine.fetchSequentialWithFallback(
            latitude = 10.0452,
            longitude = 105.7469,
            forceRefresh = true,
            nowMillis = { baseNowMs },
            primaryWeatherApi = { null },
            secondaryMetNorway = {
                metCalls++
                sampleBundle(temp = 29, wmo = 2, source = WeatherDataSource.MET_NORWAY_PRIMARY)
            },
            tertiaryOpenMeteo = {
                omCalls++
                sampleBundle(temp = 27, wmo = 3, source = WeatherDataSource.OPEN_METEO_FALLBACK)
            },
            weatherApiConfigured = true
        )

        assertEquals(1, metCalls)
        assertEquals(0, omCalls)
        assertEquals(WeatherDataSource.MET_NORWAY_PRIMARY, result.source)
        assertEquals(29, result.currentTempC)
    }

    // Scenario 3: WeatherAPI.com + MET Norway fail -> falls back to Open-Meteo
    @Test
    fun scenario3_primaryAndSecondaryFail_fallsBackToOpenMeteo() = runTest {
        val result = WeatherFusionEngine.fetchSequentialWithFallback(
            latitude = 10.0452,
            longitude = 105.7469,
            forceRefresh = true,
            nowMillis = { baseNowMs },
            primaryWeatherApi = { null },
            secondaryMetNorway = { null },
            tertiaryOpenMeteo = {
                sampleBundle(temp = 27, wmo = 53, source = WeatherDataSource.OPEN_METEO_FALLBACK)
            },
            weatherApiConfigured = true
        )

        assertEquals(WeatherDataSource.OPEN_METEO_FALLBACK, result.source)
        assertEquals(27, result.currentTempC)
        assertEquals(53, result.weatherCode)
    }

    // Scenario 4: All 3 providers fail -> throws sanitized exception so repository falls back to cache/UNAVAILABLE
    @Test
    fun scenario4_allThreeProvidersFail_throwsException() = runTest {
        var threw = false
        try {
            WeatherFusionEngine.fetchSequentialWithFallback(
                latitude = 10.0452,
                longitude = 105.7469,
                forceRefresh = true,
                nowMillis = { baseNowMs },
                primaryWeatherApi = { null },
                secondaryMetNorway = { null },
                tertiaryOpenMeteo = { null },
                weatherApiConfigured = true
            )
        } catch (ex: IllegalStateException) {
            threw = true
            assertTrue(ex.message.orEmpty().contains("WeatherAPI.com"))
            assertTrue(ex.message.orEmpty().contains("MET Norway"))
            assertTrue(ex.message.orEmpty().contains("Open-Meteo"))
        }
        assertTrue(threw)
    }

    // Scenario 5: Cache TTLs are strictly 30m (WeatherAPI) / 60m (MET Norway) / 60m (Open-Meteo)
    @Test
    fun scenario5_cacheTtlsEnforcedPerSource() = runTest {
        assertEquals(30L * 60_000L, WeatherFusionEngine.cacheTtlForSource(WeatherDataSource.WEATHER_API_PRIMARY))
        assertEquals(60L * 60_000L, WeatherFusionEngine.cacheTtlForSource(WeatherDataSource.MET_NORWAY_PRIMARY))
        assertEquals(60L * 60_000L, WeatherFusionEngine.cacheTtlForSource(WeatherDataSource.OPEN_METEO_FALLBACK))

        var clock = baseNowMs
        var primaryCalls = 0
        var metCalls = 0

        // Seed WeatherAPI cache at T=0
        WeatherFusionEngine.fetchSequentialWithFallback(
            latitude = 10.0452,
            longitude = 105.7469,
            forceRefresh = false,
            nowMillis = { clock },
            primaryWeatherApi = {
                primaryCalls++
                sampleBundle(temp = 30, source = WeatherDataSource.WEATHER_API_PRIMARY, validAt = clock, fetchedAt = clock)
            },
            secondaryMetNorway = { metCalls++; null },
            tertiaryOpenMeteo = { null }
        )
        assertEquals(1, primaryCalls)

        // At T+29m -> still served from cache
        clock = baseNowMs + 29L * 60_000L
        val hit = WeatherFusionEngine.fetchSequentialWithFallback(
            latitude = 10.0452,
            longitude = 105.7469,
            forceRefresh = false,
            nowMillis = { clock },
            primaryWeatherApi = {
                primaryCalls++
                sampleBundle(temp = 32, source = WeatherDataSource.WEATHER_API_PRIMARY, validAt = clock, fetchedAt = clock)
            },
            secondaryMetNorway = { null },
            tertiaryOpenMeteo = { null }
        )
        assertEquals(1, primaryCalls)
        assertEquals(30, hit.currentTempC)

        // At T+31m -> WeatherAPI cache expired, refetches
        clock = baseNowMs + 31L * 60_000L
        val refreshed = WeatherFusionEngine.fetchSequentialWithFallback(
            latitude = 10.0452,
            longitude = 105.7469,
            forceRefresh = false,
            nowMillis = { clock },
            primaryWeatherApi = {
                primaryCalls++
                sampleBundle(temp = 32, source = WeatherDataSource.WEATHER_API_PRIMARY, validAt = clock, fetchedAt = clock)
            },
            secondaryMetNorway = { null },
            tertiaryOpenMeteo = { null }
        )
        assertEquals(2, primaryCalls)
        assertEquals(32, refreshed.currentTempC)

        // Now verify MET Norway stays cached for 59m (expires at 60m)
        WeatherFusionEngine.clearCacheForTests()
        clock = baseNowMs
        WeatherFusionEngine.fetchSequentialWithFallback(
            latitude = 10.0452,
            longitude = 105.7469,
            forceRefresh = false,
            nowMillis = { clock },
            primaryWeatherApi = { null },
            secondaryMetNorway = {
                metCalls++
                sampleBundle(temp = 29, source = WeatherDataSource.MET_NORWAY_PRIMARY, validAt = clock, fetchedAt = clock)
            },
            tertiaryOpenMeteo = { null },
            weatherApiConfigured = false
        )
        val metCallsAfterSeed = metCalls
        clock = baseNowMs + 59L * 60_000L
        val metCacheHit = WeatherFusionEngine.fetchSequentialWithFallback(
            latitude = 10.0452,
            longitude = 105.7469,
            forceRefresh = false,
            nowMillis = { clock },
            primaryWeatherApi = { null },
            secondaryMetNorway = {
                metCalls++
                sampleBundle(temp = 33, source = WeatherDataSource.MET_NORWAY_PRIMARY, validAt = clock, fetchedAt = clock)
            },
            tertiaryOpenMeteo = { null },
            weatherApiConfigured = false
        )
        assertEquals(metCallsAfterSeed, metCalls)
        assertEquals(29, metCacheHit.currentTempC)
    }

    // Scenario 6: Backoff skips failing WeatherAPI briefly, then automatically returns to WeatherAPI when recovered
    @Test
    fun scenario6_weatherApiBackoffAndAutomaticRecovery() = runTest {
        var clock = baseNowMs
        var primaryCalls = 0
        var primaryHealthy = false

        // T=0: WeatherAPI fails -> recorded in 60s backoff, falls back to MET Norway
        val first = WeatherFusionEngine.fetchSequentialWithFallback(
            latitude = 10.0452,
            longitude = 105.7469,
            forceRefresh = true,
            nowMillis = { clock },
            primaryWeatherApi = {
                primaryCalls++
                if (primaryHealthy) sampleBundle(temp = 34, source = WeatherDataSource.WEATHER_API_PRIMARY, validAt = clock, fetchedAt = clock)
                else null
            },
            secondaryMetNorway = {
                sampleBundle(temp = 28, source = WeatherDataSource.MET_NORWAY_PRIMARY, validAt = clock, fetchedAt = clock)
            },
            tertiaryOpenMeteo = { null }
        )
        assertEquals(1, primaryCalls)
        assertEquals(WeatherDataSource.MET_NORWAY_PRIMARY, first.source)

        // T+30s: Invalidate coordinate cache to simulate new area; WeatherAPI still in 60s backoff so skipped
        WeatherFusionEngine.invalidateCoordinateCache()
        clock = baseNowMs + 30_000L
        primaryHealthy = true
        val duringBackoff = WeatherFusionEngine.fetchSequentialWithFallback(
            latitude = 10.2537,
            longitude = 105.9722,
            forceRefresh = false,
            nowMillis = { clock },
            primaryWeatherApi = {
                primaryCalls++
                sampleBundle(temp = 34, lat = 10.2537, lon = 105.9722, source = WeatherDataSource.WEATHER_API_PRIMARY, validAt = clock, fetchedAt = clock)
            },
            secondaryMetNorway = {
                sampleBundle(temp = 28, lat = 10.2537, lon = 105.9722, source = WeatherDataSource.MET_NORWAY_PRIMARY, validAt = clock, fetchedAt = clock)
            },
            tertiaryOpenMeteo = { null }
        )
        assertEquals(1, primaryCalls)
        assertEquals(WeatherDataSource.MET_NORWAY_PRIMARY, duringBackoff.source)

        // T+65s: Backoff expired -> automatically retries WeatherAPI and switches back to PRIMARY
        WeatherFusionEngine.invalidateCoordinateCache()
        clock = baseNowMs + 65_000L
        val recovered = WeatherFusionEngine.fetchSequentialWithFallback(
            latitude = 10.2537,
            longitude = 105.9722,
            forceRefresh = false,
            nowMillis = { clock },
            primaryWeatherApi = {
                primaryCalls++
                sampleBundle(temp = 34, lat = 10.2537, lon = 105.9722, source = WeatherDataSource.WEATHER_API_PRIMARY, validAt = clock, fetchedAt = clock)
            },
            secondaryMetNorway = {
                sampleBundle(temp = 28, lat = 10.2537, lon = 105.9722, source = WeatherDataSource.MET_NORWAY_PRIMARY, validAt = clock, fetchedAt = clock)
            },
            tertiaryOpenMeteo = { null }
        )
        assertEquals(2, primaryCalls)
        assertEquals(WeatherDataSource.WEATHER_API_PRIMARY, recovered.source)
        assertEquals(34, recovered.currentTempC)
    }

    // Scenario 7: Inconsistent 3 sources -> NEVER averaged, strictly keeps winning single source
    @Test
    fun scenario7_inconsistentThreeSources_preservesPrimaryWithoutAveraging() = runTest {
        val result = WeatherFusionEngine.fetchSequentialWithFallback(
            latitude = 10.0452,
            longitude = 105.7469,
            forceRefresh = true,
            nowMillis = { baseNowMs },
            primaryWeatherApi = { sampleBundle(temp = 35, wmo = 0, source = WeatherDataSource.WEATHER_API_PRIMARY) },
            secondaryMetNorway = { sampleBundle(temp = 20, wmo = 65, source = WeatherDataSource.MET_NORWAY_PRIMARY) },
            tertiaryOpenMeteo = { sampleBundle(temp = 25, wmo = 95, source = WeatherDataSource.OPEN_METEO_FALLBACK) }
        )
        assertEquals(35, result.currentTempC) // Not average (~26.7)
        assertEquals(0, result.weatherCode)
        assertEquals(WeatherDataSource.WEATHER_API_PRIMARY, result.source)
    }

    // Scenario 8: Parser separates current weather from chance_of_rain, handles astro 12h->24h, rejects invalid payloads
    @Test
    fun scenario8_weatherApiParser_noRainFromProbability_andRejectsInvalidPayloads() {
        val valid = WeatherApiComClient.parseWeatherApiResponseStrict(
            response = sampleWeatherApiResponse(
                tempC = 30.4,
                conditionCode = 1003,
                precipMm = 0.0,
                chanceOfRain = 95
            ),
            requestedLatitude = 10.0452,
            requestedLongitude = 105.7469,
            nowMillis = baseNowMs
        )
        assertTrue(valid is WeatherParseResult.Success)
        val bundle = (valid as WeatherParseResult.Success).value
        assertEquals(30, bundle.currentTempC)
        assertEquals(2, bundle.weatherCode) // High chance_of_rain (95%) MUST NOT override partly cloudy (1003 -> WMO 2)
        assertEquals(0f, bundle.precipitationMm!!, 0.001f)
        assertEquals(95, bundle.precipitationProbPercent)
        assertEquals("06:02", bundle.sunriseLabel)
        assertEquals("17:41", bundle.sunsetLabel)
        assertEquals(WeatherDataSource.WEATHER_API_PRIMARY, bundle.source)

        // Missing temp_c
        val missingTemp = sampleWeatherApiResponse().copy(
            current = sampleWeatherApiResponse().current!!.copy(tempC = null)
        )
        assertTrue(WeatherApiComClient.parseWeatherApiResponseStrict(missingTemp, nowMillis = baseNowMs) is WeatherParseResult.Failure)

        // Missing last_updated_epoch
        val missingEpoch = sampleWeatherApiResponse().copy(
            current = sampleWeatherApiResponse().current!!.copy(lastUpdatedEpoch = null)
        )
        assertTrue(WeatherApiComClient.parseWeatherApiResponseStrict(missingEpoch, nowMillis = baseNowMs) is WeatherParseResult.Failure)

        // Unsupported condition code
        val unknownCode = sampleWeatherApiResponse(conditionCode = 9999)
        assertTrue(WeatherApiComClient.parseWeatherApiResponseStrict(unknownCode, nowMillis = baseNowMs) is WeatherParseResult.Failure)

        // Coordinate mismatch (>35 km)
        val farCoords = sampleWeatherApiResponse(lat = 21.0285, lon = 105.8542)
        assertTrue(
            WeatherApiComClient.parseWeatherApiResponseStrict(
                response = farCoords,
                requestedLatitude = 10.0452,
                requestedLongitude = 105.7469,
                nowMillis = baseNowMs
            ) is WeatherParseResult.Failure
        )
    }

    // Scenario 9: Missing or placeholder WEATHER_API_KEY skips WeatherAPI cleanly without HTTP call
    @Test
    fun scenario9_unconfiguredKeySkippedCleanly_andKeyRedactedFromDiagnostics() = runTest {
        assertFalse(WeatherApiComClient.isKeyConfigured(""))
        assertFalse(WeatherApiComClient.isKeyConfigured("   "))
        assertFalse(WeatherApiComClient.isKeyConfigured("MY_WEATHER_API_KEY"))
        assertFalse(WeatherApiComClient.isKeyConfigured("YOUR_WEATHER_API_KEY"))
        assertTrue(WeatherApiComClient.isKeyConfigured("abc123validkey"))

        var primaryCalls = 0
        val res = WeatherFusionEngine.fetchSequentialWithFallback(
            latitude = 10.0452,
            longitude = 105.7469,
            forceRefresh = true,
            nowMillis = { baseNowMs },
            primaryWeatherApi = {
                primaryCalls++
                sampleBundle(temp = 33, source = WeatherDataSource.WEATHER_API_PRIMARY)
            },
            secondaryMetNorway = {
                sampleBundle(temp = 29, source = WeatherDataSource.MET_NORWAY_PRIMARY)
            },
            tertiaryOpenMeteo = { null },
            weatherApiConfigured = false
        )
        assertEquals(0, primaryCalls)
        assertEquals(WeatherDataSource.MET_NORWAY_PRIMARY, res.source)

        val leaked = "Failed GET https://api.weatherapi.com/v1/forecast.json?key=TOPSECRET999&q=10.0452,105.7469&days=3"
        val clean = WeatherQualityValidator.sanitizeDiagnosticMessage(leaked)
        assertFalse(clean.contains("TOPSECRET999"))
        assertFalse(clean.contains("10.0452"))
        assertFalse(clean.contains("105.7469"))
    }

    // Scenario 10: Coordinate change invalidates cache; Open-Meteo sums rain + showers when precipitation is null
    @Test
    fun scenario10_coordinateChangeAndOpenMeteoShowersSupport() = runTest {
        // Seed Can Tho
        WeatherFusionEngine.fetchSequentialWithFallback(
            latitude = 10.0452,
            longitude = 105.7469,
            forceRefresh = false,
            nowMillis = { baseNowMs },
            primaryWeatherApi = {
                sampleBundle(temp = 31, lat = 10.0452, lon = 105.7469, source = WeatherDataSource.WEATHER_API_PRIMARY)
            },
            secondaryMetNorway = { null },
            tertiaryOpenMeteo = { null }
        )
        // Request Hanoi (~1,200 km away) -> must NOT return Can Tho cache
        var hanoiCalls = 0
        val hanoi = WeatherFusionEngine.fetchSequentialWithFallback(
            latitude = 21.0285,
            longitude = 105.8542,
            forceRefresh = false,
            nowMillis = { baseNowMs + 60_000L },
            primaryWeatherApi = {
                hanoiCalls++
                sampleBundle(
                    temp = 19,
                    lat = 21.0285,
                    lon = 105.8542,
                    source = WeatherDataSource.WEATHER_API_PRIMARY,
                    validAt = baseNowMs + 60_000L,
                    fetchedAt = baseNowMs + 60_000L
                )
            },
            secondaryMetNorway = { null },
            tertiaryOpenMeteo = { null }
        )
        assertEquals(1, hanoiCalls)
        assertEquals(19, hanoi.currentTempC)

        // Open-Meteo showers + rain fallback when precipitation field is null
        val omResp = OpenMeteoForecastResponse(
            latitude = 10.0452,
            longitude = 105.7469,
            timezone = "Asia/Ho_Chi_Minh",
            current = OpenMeteoCurrentDto(
                time = "2025-12-06T14:00",
                temperature2m = 28.0,
                precipitation = null,
                rain = 1.4,
                showers = 0.6,
                weatherCode = 80,
                isDay = 1
            ),
            hourly = OpenMeteoHourlyDto(
                time = listOf("2025-12-06T14:00"),
                temperature2m = listOf(28.0),
                precipitation = listOf(null),
                rain = listOf(0.8),
                showers = listOf(1.2),
                weatherCode = listOf(80),
                isDay = listOf(1)
            )
        )
        val parsedOm = OpenMeteoWeatherClient.parseOpenMeteoResponseStrict(omResp, nowMillis = baseNowMs)
        assertTrue(parsedOm is WeatherParseResult.Success)
        val omBundle = (parsedOm as WeatherParseResult.Success).value
        assertEquals(2.0f, omBundle.precipitationMm!!, 0.001f)
        assertEquals(2.0f, omBundle.hourly.first().precipitationMm, 0.001f)
        assertEquals(WeatherDataSource.OPEN_METEO_FALLBACK, omBundle.source)
    }
}
