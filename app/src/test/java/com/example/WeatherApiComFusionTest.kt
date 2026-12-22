package com.example

import com.example.data.MetNorwayForecastResponse
import com.example.data.MetNorwayGeometryDto
import com.example.data.MetNorwayInstantDetailsDto
import com.example.data.MetNorwayInstantDto
import com.example.data.MetNorwayNextHoursDto
import com.example.data.MetNorwayPropertiesDto
import com.example.data.MetNorwayStepDataDto
import com.example.data.MetNorwaySummaryDto
import com.example.data.MetNorwayTimeStepDto
import com.example.data.WeatherServiceClient
import com.example.model.FullWeatherBundle
import com.example.model.WeatherDataSource
import com.example.weather.OpenMeteoCurrentDto
import com.example.weather.OpenMeteoForecastResponse
import com.example.weather.OpenMeteoHourlyDto
import com.example.weather.OpenMeteoWeatherClient
import com.example.weather.ReconciliationOutcome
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
import com.example.weather.WeatherProviderSnapshot
import com.example.weather.WeatherQualityValidator
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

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
        uvIndex: Float? = null,
        sunrise: String = "--:--",
        sunset: String = "--:--",
        humidity: Int = 72,
        windKmh: Float = 11f,
        windDeg: Int = 135,
        pressureHpa: Float = 1011f,
        precipMm: Float = 0f,
        precipProb: Int = 20,
        validAt: Long = baseNowMs,
        fetchedAt: Long = baseNowMs
    ) = FullWeatherBundle(
        currentTempC = temp,
        apparentTempC = temp + 2f,
        highTempC = temp + 3,
        lowTempC = temp - 4,
        humidityPercent = humidity,
        windSpeedKmh = windKmh,
        windDirectionDeg = windDeg,
        surfacePressureHpa = pressureHpa,
        precipitationProbPercent = precipProb,
        precipitationMm = precipMm,
        uvIndex = uvIndex,
        sunriseLabel = sunrise,
        sunsetLabel = sunset,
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

    private fun sampleSnap(
        temp: Int,
        wmo: Int = 2,
        source: WeatherDataSource,
        name: String = when (source) {
            WeatherDataSource.MET_NORWAY_PRIMARY -> "MET Norway"
            WeatherDataSource.WEATHER_API_PRIMARY -> "WeatherAPI.com"
            else -> "Open-Meteo"
        },
        lat: Double = 10.0452,
        lon: Double = 105.7469,
        uvIndex: Float? = null,
        cloudCover: Float? = 50f,
        sunrise: String = "--:--",
        sunset: String = "--:--",
        humidity: Int = 72,
        windKmh: Float = 11f,
        windDeg: Int = 135,
        pressureHpa: Float = 1011f,
        precipMm: Float = 0f,
        precipProb: Int = 20,
        validAt: Long = baseNowMs,
        fetchedAt: Long = baseNowMs,
        isObservation: Boolean = (source == WeatherDataSource.WEATHER_API_PRIMARY)
    ) = WeatherProviderSnapshot(
        source = source,
        providerName = name,
        bundle = sampleBundle(
            temp = temp,
            wmo = wmo,
            source = source,
            lat = lat,
            lon = lon,
            uvIndex = uvIndex,
            sunrise = sunrise,
            sunset = sunset,
            humidity = humidity,
            windKmh = windKmh,
            windDeg = windDeg,
            pressureHpa = pressureHpa,
            precipMm = precipMm,
            precipProb = precipProb,
            validAt = validAt,
            fetchedAt = fetchedAt
        ),
        cloudCoverPercent = cloudCover,
        isObservation = isObservation
    )

    private fun sampleWeatherApiResponse(
        tempC: Double = 30.4,
        conditionCode: Int = 1003,
        conditionText: String = "Có mây rải rác",
        isDay: Int = 1,
        precipMm: Double = 0.0,
        chanceOfRain: Int = 85,
        uv: Double? = 7.0,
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
            uv = uv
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
                            uv = uv
                        )
                    )
                )
            )
        )
    )

    // Case 1: All 3 sources agree -> MET Norway chosen as Primary
    @Test
    fun reconciliationCase1_allThreeAgree_usesMetNorway() {
        val report = WeatherFusionEngine.reconcileSnapshotsWithReport(
            primaryMet = sampleSnap(temp = 30, wmo = 2, source = WeatherDataSource.MET_NORWAY_PRIMARY, cloudCover = 55f),
            secondaryWeatherApi = sampleSnap(temp = 31, wmo = 2, source = WeatherDataSource.WEATHER_API_PRIMARY, uvIndex = 7.5f, sunrise = "06:00", sunset = "17:40", cloudCover = 50f),
            tertiaryOpenMeteo = sampleSnap(temp = 30, wmo = 2, source = WeatherDataSource.OPEN_METEO_FALLBACK, uvIndex = 6.8f, sunrise = "06:02", sunset = "17:42", cloudCover = 60f),
            nowMillis = baseNowMs
        )

        assertEquals(WeatherDataSource.MET_NORWAY_PRIMARY, report.bundle.source)
        assertEquals(30, report.bundle.currentTempC)
        assertEquals(ReconciliationOutcome.ALL_THREE_AGREE, report.fieldOutcomes["tempC"])
        assertEquals(ReconciliationOutcome.ALL_THREE_AGREE, report.fieldOutcomes["weatherCondition"])
        assertEquals(ReconciliationOutcome.ALL_THREE_AGREE, report.fieldOutcomes["cloudCoverPercent"])
        assertEquals(7.5f, report.bundle.uvIndex!!, 0.001f)
        assertEquals(WeatherDataSource.WEATHER_API_PRIMARY, report.uvSource)
        assertEquals("06:00", report.bundle.sunriseLabel)
        assertEquals("17:40", report.bundle.sunsetLabel)
    }

    // Case 2: MET Norway + 1 secondary agree -> prefer MET Norway
    @Test
    fun reconciliationCase2_primaryAndOneSecondaryAgree_prefersMetNorway() {
        val report = WeatherFusionEngine.reconcileSnapshotsWithReport(
            primaryMet = sampleSnap(temp = 31, wmo = 3, source = WeatherDataSource.MET_NORWAY_PRIMARY),
            secondaryWeatherApi = sampleSnap(temp = 32, wmo = 3, source = WeatherDataSource.WEATHER_API_PRIMARY),
            tertiaryOpenMeteo = sampleSnap(temp = 24, wmo = 65, source = WeatherDataSource.OPEN_METEO_FALLBACK),
            nowMillis = baseNowMs
        )

        assertEquals(WeatherDataSource.MET_NORWAY_PRIMARY, report.bundle.source)
        assertEquals(31, report.bundle.currentTempC)
        assertEquals(3, report.bundle.weatherCode)
        assertEquals(ReconciliationOutcome.PRIMARY_WITH_SECONDARY_AGREEMENT, report.fieldOutcomes["tempC"])
        assertTrue(report.discrepancies.any { it.contains("Open-Meteo") })
    }

    // Case 3a: Both secondaries agree & differ from MET Norway, BUT MET Norway is fresh -> keep MET Norway
    @Test
    fun reconciliationCase3a_secondariesAgreePrimaryFresh_keepsMetNorway() {
        val report = WeatherFusionEngine.reconcileSnapshotsWithReport(
            primaryMet = sampleSnap(temp = 31, wmo = 2, source = WeatherDataSource.MET_NORWAY_PRIMARY, validAt = baseNowMs - 20L * 60_000L),
            secondaryWeatherApi = sampleSnap(temp = 26, wmo = 61, source = WeatherDataSource.WEATHER_API_PRIMARY, validAt = baseNowMs - 5L * 60_000L),
            tertiaryOpenMeteo = sampleSnap(temp = 27, wmo = 61, source = WeatherDataSource.OPEN_METEO_FALLBACK, validAt = baseNowMs - 10L * 60_000L),
            nowMillis = baseNowMs
        )

        assertEquals(31, report.bundle.currentTempC)
        assertEquals(2, report.bundle.weatherCode)
        assertEquals(ReconciliationOutcome.SECONDARIES_AGREE_PRIMARY_KEPT_FRESH, report.fieldOutcomes["tempC"])
        assertNull(report.replacedFields["tempC"])
    }

    // Case 3b: Both secondaries agree & differ from MET Norway, AND MET Norway is stale (>90m) -> replace with verified secondary
    @Test
    fun reconciliationCase3b_secondariesAgreePrimaryStale_replacesSpecificField() {
        val report = WeatherFusionEngine.reconcileSnapshotsWithReport(
            primaryMet = sampleSnap(temp = 31, wmo = 2, source = WeatherDataSource.MET_NORWAY_PRIMARY, validAt = baseNowMs - 120L * 60_000L),
            secondaryWeatherApi = sampleSnap(temp = 26, wmo = 61, source = WeatherDataSource.WEATHER_API_PRIMARY, validAt = baseNowMs - 5L * 60_000L),
            tertiaryOpenMeteo = sampleSnap(temp = 27, wmo = 61, source = WeatherDataSource.OPEN_METEO_FALLBACK, validAt = baseNowMs - 10L * 60_000L),
            nowMillis = baseNowMs
        )

        assertEquals(26, report.bundle.currentTempC)
        assertEquals(61, report.bundle.weatherCode)
        assertEquals(ReconciliationOutcome.SECONDARIES_AGREE_PRIMARY_REPLACED, report.fieldOutcomes["tempC"])
        assertEquals(WeatherDataSource.WEATHER_API_PRIMARY, report.replacedFields["tempC"])
        assertEquals(WeatherDataSource.MET_NORWAY_PRIMARY, report.bundle.source)
    }

    // Case 4: All 3 differ significantly -> NO mechanical averaging, selects single valid fresh value
    @Test
    fun reconciliationCase4_allThreeDiffer_noMechanicalAveraging() {
        val report = WeatherFusionEngine.reconcileSnapshotsWithReport(
            primaryMet = sampleSnap(temp = 35, wmo = 0, source = WeatherDataSource.MET_NORWAY_PRIMARY),
            secondaryWeatherApi = sampleSnap(temp = 20, wmo = 65, source = WeatherDataSource.WEATHER_API_PRIMARY),
            tertiaryOpenMeteo = sampleSnap(temp = 27, wmo = 95, source = WeatherDataSource.OPEN_METEO_FALLBACK),
            nowMillis = baseNowMs
        )

        assertEquals(35, report.bundle.currentTempC) // NOT average (27.3)
        assertEquals(0, report.bundle.weatherCode)
        assertEquals(ReconciliationOutcome.ALL_DIFFER_BEST_VALID_SELECTED, report.fieldOutcomes["tempC"])
        assertEquals(WeatherDataSource.MET_NORWAY_PRIMARY, report.bundle.source)
    }

    // Case 5: 1 or 2 APIs fail -> working sources succeed following priority order
    @Test
    fun reconciliationCase5_partialFailures_followPriorityOrder() = runTest {
        val metFails = WeatherFusionEngine.fetchAndReconcileWeather(
            latitude = 10.0452,
            longitude = 105.7469,
            forceRefresh = true,
            nowMillis = { baseNowMs },
            primaryMetNorway = { null },
            secondaryWeatherApi = { sampleSnap(temp = 29, wmo = 2, source = WeatherDataSource.WEATHER_API_PRIMARY, uvIndex = 5f) },
            tertiaryOpenMeteo = { sampleSnap(temp = 27, wmo = 3, source = WeatherDataSource.OPEN_METEO_FALLBACK, uvIndex = 4f) }
        )
        assertEquals(WeatherDataSource.WEATHER_API_PRIMARY, metFails.source)
        assertEquals(29, metFails.currentTempC)
        assertEquals(5f, metFails.uvIndex!!, 0.001f)

        val twoFail = WeatherFusionEngine.fetchAndReconcileWeather(
            latitude = 10.0452,
            longitude = 105.7469,
            forceRefresh = true,
            nowMillis = { baseNowMs },
            primaryMetNorway = { null },
            secondaryWeatherApi = { null },
            tertiaryOpenMeteo = { sampleSnap(temp = 27, wmo = 53, source = WeatherDataSource.OPEN_METEO_FALLBACK, uvIndex = 3.2f) }
        )
        assertEquals(WeatherDataSource.OPEN_METEO_FALLBACK, twoFail.source)
        assertEquals(27, twoFail.currentTempC)
        assertEquals(3.2f, twoFail.uvIndex!!, 0.001f)
    }

    // Case 6: All 3 providers fail -> throws sanitized exception so repository retains stale cache marked CACHED_OFFLINE
    @Test
    fun reconciliationCase6_allThreeFail_throwsException() = runTest {
        var threw = false
        try {
            WeatherFusionEngine.fetchAndReconcileWeather(
                latitude = 10.0452,
                longitude = 105.7469,
                forceRefresh = true,
                nowMillis = { baseNowMs },
                primaryMetNorway = { null },
                secondaryWeatherApi = { null },
                tertiaryOpenMeteo = { null }
            )
        } catch (ex: IllegalStateException) {
            threw = true
            assertTrue(ex.message.orEmpty().contains("MET Norway"))
            assertTrue(ex.message.orEmpty().contains("WeatherAPI.com"))
            assertTrue(ex.message.orEmpty().contains("Open-Meteo"))
        }
        assertTrue(threw)
    }

    // UV strict priority: MET Norway -> WeatherAPI.com -> Open-Meteo -> null (never 0 when missing!)
    @Test
    fun uvPriority_metNorwayThenWeatherApiThenOpenMeteoThenNull() {
        val fromMet = WeatherFusionEngine.reconcileSnapshotsWithReport(
            primaryMet = sampleSnap(temp = 30, source = WeatherDataSource.MET_NORWAY_PRIMARY, uvIndex = 9.1f),
            secondaryWeatherApi = sampleSnap(temp = 30, source = WeatherDataSource.WEATHER_API_PRIMARY, uvIndex = 7.0f),
            tertiaryOpenMeteo = sampleSnap(temp = 30, source = WeatherDataSource.OPEN_METEO_FALLBACK, uvIndex = 6.5f),
            nowMillis = baseNowMs
        )
        assertEquals(9.1f, fromMet.bundle.uvIndex!!, 0.001f)
        assertEquals(WeatherDataSource.MET_NORWAY_PRIMARY, fromMet.uvSource)

        val fromWapi = WeatherFusionEngine.reconcileSnapshotsWithReport(
            primaryMet = sampleSnap(temp = 30, source = WeatherDataSource.MET_NORWAY_PRIMARY, uvIndex = null),
            secondaryWeatherApi = sampleSnap(temp = 30, source = WeatherDataSource.WEATHER_API_PRIMARY, uvIndex = 7.0f),
            tertiaryOpenMeteo = sampleSnap(temp = 30, source = WeatherDataSource.OPEN_METEO_FALLBACK, uvIndex = 6.5f),
            nowMillis = baseNowMs
        )
        assertEquals(7.0f, fromWapi.bundle.uvIndex!!, 0.001f)
        assertEquals(WeatherDataSource.WEATHER_API_PRIMARY, fromWapi.uvSource)

        val fromOm = WeatherFusionEngine.reconcileSnapshotsWithReport(
            primaryMet = sampleSnap(temp = 30, source = WeatherDataSource.MET_NORWAY_PRIMARY, uvIndex = null),
            secondaryWeatherApi = null,
            tertiaryOpenMeteo = sampleSnap(temp = 30, source = WeatherDataSource.OPEN_METEO_FALLBACK, uvIndex = 6.5f),
            nowMillis = baseNowMs
        )
        assertEquals(6.5f, fromOm.bundle.uvIndex!!, 0.001f)
        assertEquals(WeatherDataSource.OPEN_METEO_FALLBACK, fromOm.uvSource)
        assertTrue(fromOm.bundle.sourceSummary.orEmpty().contains("UV: Open-Meteo"))

        val allMissing = WeatherFusionEngine.reconcileSnapshotsWithReport(
            primaryMet = sampleSnap(temp = 30, source = WeatherDataSource.MET_NORWAY_PRIMARY, uvIndex = null),
            secondaryWeatherApi = sampleSnap(temp = 30, source = WeatherDataSource.WEATHER_API_PRIMARY, uvIndex = null),
            tertiaryOpenMeteo = sampleSnap(temp = 30, source = WeatherDataSource.OPEN_METEO_FALLBACK, uvIndex = null),
            nowMillis = baseNowMs
        )
        assertNull(allMissing.bundle.uvIndex)
        assertNull(allMissing.uvSource)
    }

    // Regression test: Open-Meteo missing uv_index MUST stay null (never coerced to 0.0f)
    @Test
    fun openMeteoMissingUv_returnsNullNotZero() {
        val omResp = OpenMeteoForecastResponse(
            latitude = 10.0452,
            longitude = 105.7469,
            timezone = "Asia/Ho_Chi_Minh",
            current = OpenMeteoCurrentDto(
                time = "2025-12-06T14:00",
                temperature2m = 29.0,
                weatherCode = 2,
                isDay = 1,
                uvIndex = null
            ),
            hourly = OpenMeteoHourlyDto(
                time = listOf("2025-12-06T14:00"),
                temperature2m = listOf(29.0),
                weatherCode = listOf(2),
                isDay = listOf(1),
                uvIndex = listOf(null)
            )
        )
        val parsed = OpenMeteoWeatherClient.parseOpenMeteoResponseStrict(omResp, nowMillis = baseNowMs)
        assertTrue(parsed is WeatherParseResult.Success)
        val bundle = (parsed as WeatherParseResult.Success).value
        assertNull(bundle.uvIndex)
    }

    // MET Norway parses ultraviolet_index_clear_sky when supplied and keeps null when omitted by compact
    @Test
    fun metNorwayUvParsing_handlesPresentAndAbsent() {
        val utcFmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val iso = utcFmt.format(Date(baseNowMs))

        fun buildMet(uv: Double?) = MetNorwayForecastResponse(
            geometry = MetNorwayGeometryDto(coordinates = listOf(105.7469, 10.0452, 2.0)),
            properties = MetNorwayPropertiesDto(
                timeseries = listOf(
                    MetNorwayTimeStepDto(
                        time = iso,
                        data = MetNorwayStepDataDto(
                            instant = MetNorwayInstantDto(
                                details = MetNorwayInstantDetailsDto(
                                    airTemperature = 30.5,
                                    relativeHumidity = 65.0,
                                    windSpeed = 3.0,
                                    ultravioletIndexClearSky = uv
                                )
                            ),
                            next1Hours = MetNorwayNextHoursDto(
                                summary = MetNorwaySummaryDto(symbolCode = "partlycloudy_day")
                            )
                        )
                    )
                )
            )
        )

        val compact = WeatherServiceClient.parseMetNorwayBundleStrict(buildMet(null), nowMillis = baseNowMs)
        assertTrue(compact is WeatherParseResult.Success)
        assertNull((compact as WeatherParseResult.Success).value.uvIndex)

        val withUv = WeatherServiceClient.parseMetNorwayBundleStrict(buildMet(8.4), nowMillis = baseNowMs)
        assertTrue(withUv is WeatherParseResult.Success)
        assertEquals(8.4f, (withUv as WeatherParseResult.Success).value.uvIndex!!, 0.001f)
    }

    // Cache TTLs enforced per source: MET Norway 60m, WeatherAPI 30m, Open-Meteo 60m
    @Test
    fun cacheTtlsEnforcedPerSource_andBackoffRecovers() = runTest {
        assertEquals(60L * 60_000L, WeatherFusionEngine.cacheTtlForSource(WeatherDataSource.MET_NORWAY_PRIMARY))
        assertEquals(30L * 60_000L, WeatherFusionEngine.cacheTtlForSource(WeatherDataSource.WEATHER_API_PRIMARY))
        assertEquals(60L * 60_000L, WeatherFusionEngine.cacheTtlForSource(WeatherDataSource.OPEN_METEO_FALLBACK))

        var clock = baseNowMs
        var metCalls = 0
        var metHealthy = false

        // T=0: MET Norway fails -> backoff, falls back to WeatherAPI.com
        val first = WeatherFusionEngine.fetchAndReconcileWeather(
            latitude = 10.0452,
            longitude = 105.7469,
            forceRefresh = true,
            nowMillis = { clock },
            primaryMetNorway = {
                metCalls++
                if (metHealthy) sampleSnap(temp = 34, source = WeatherDataSource.MET_NORWAY_PRIMARY, validAt = clock, fetchedAt = clock)
                else null
            },
            secondaryWeatherApi = {
                sampleSnap(temp = 28, source = WeatherDataSource.WEATHER_API_PRIMARY, validAt = clock, fetchedAt = clock)
            },
            tertiaryOpenMeteo = { null }
        )
        assertEquals(1, metCalls)
        assertEquals(WeatherDataSource.WEATHER_API_PRIMARY, first.source)

        // T+30s: MET Norway still in 60s backoff
        WeatherFusionEngine.invalidateCoordinateCache()
        clock = baseNowMs + 30_000L
        metHealthy = true
        val duringBackoff = WeatherFusionEngine.fetchAndReconcileWeather(
            latitude = 10.2537,
            longitude = 105.9722,
            forceRefresh = false,
            nowMillis = { clock },
            primaryMetNorway = {
                metCalls++
                sampleSnap(temp = 34, lat = 10.2537, lon = 105.9722, source = WeatherDataSource.MET_NORWAY_PRIMARY, validAt = clock, fetchedAt = clock)
            },
            secondaryWeatherApi = {
                sampleSnap(temp = 28, lat = 10.2537, lon = 105.9722, source = WeatherDataSource.WEATHER_API_PRIMARY, validAt = clock, fetchedAt = clock)
            },
            tertiaryOpenMeteo = { null }
        )
        assertEquals(1, metCalls)
        assertEquals(WeatherDataSource.WEATHER_API_PRIMARY, duringBackoff.source)

        // T+65s: Backoff elapsed -> automatically returns to MET Norway Primary
        WeatherFusionEngine.invalidateCoordinateCache()
        clock = baseNowMs + 65_000L
        val recovered = WeatherFusionEngine.fetchAndReconcileWeather(
            latitude = 10.2537,
            longitude = 105.9722,
            forceRefresh = false,
            nowMillis = { clock },
            primaryMetNorway = {
                metCalls++
                sampleSnap(temp = 34, lat = 10.2537, lon = 105.9722, source = WeatherDataSource.MET_NORWAY_PRIMARY, validAt = clock, fetchedAt = clock)
            },
            secondaryWeatherApi = {
                sampleSnap(temp = 28, lat = 10.2537, lon = 105.9722, source = WeatherDataSource.WEATHER_API_PRIMARY, validAt = clock, fetchedAt = clock)
            },
            tertiaryOpenMeteo = { null }
        )
        assertEquals(2, metCalls)
        assertEquals(WeatherDataSource.MET_NORWAY_PRIMARY, recovered.source)
        assertEquals(34, recovered.currentTempC)
    }

    // WeatherAPI.com parser separates current weather from chance_of_rain & rejects invalid payloads
    @Test
    fun weatherApiParser_noRainFromProbability_andRejectsInvalidPayloads() {
        val valid = WeatherApiComClient.parseWeatherApiResponseStrict(
            response = sampleWeatherApiResponse(
                tempC = 30.4,
                conditionCode = 1003,
                precipMm = 0.0,
                chanceOfRain = 95,
                uv = 7.0
            ),
            requestedLatitude = 10.0452,
            requestedLongitude = 105.7469,
            nowMillis = baseNowMs
        )
        assertTrue(valid is WeatherParseResult.Success)
        val bundle = (valid as WeatherParseResult.Success).value
        assertEquals(30, bundle.currentTempC)
        assertEquals(2, bundle.weatherCode)
        assertEquals(0f, bundle.precipitationMm!!, 0.001f)
        assertEquals(95, bundle.precipitationProbPercent)
        assertEquals(7.0f, bundle.uvIndex!!, 0.001f)
        assertEquals("06:02", bundle.sunriseLabel)
        assertEquals("17:41", bundle.sunsetLabel)
        assertEquals(WeatherDataSource.WEATHER_API_PRIMARY, bundle.source)

        val missingUv = WeatherApiComClient.parseWeatherApiResponseStrict(
            response = sampleWeatherApiResponse(uv = null),
            nowMillis = baseNowMs
        )
        assertTrue(missingUv is WeatherParseResult.Success)
        assertNull((missingUv as WeatherParseResult.Success).value.uvIndex)

        val missingTemp = sampleWeatherApiResponse().copy(
            current = sampleWeatherApiResponse().current!!.copy(tempC = null)
        )
        assertTrue(WeatherApiComClient.parseWeatherApiResponseStrict(missingTemp, nowMillis = baseNowMs) is WeatherParseResult.Failure)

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

    // Unconfigured WEATHER_API_KEY skips WeatherAPI cleanly and fills UV & astro from Open-Meteo
    @Test
    fun unconfiguredKeySkippedCleanly_andOpenMeteoProvidesUvAndAstro() = runTest {
        assertFalse(WeatherApiComClient.isKeyConfigured(""))
        assertFalse(WeatherApiComClient.isKeyConfigured("MY_WEATHER_API_KEY"))
        assertTrue(WeatherApiComClient.isKeyConfigured("abc123validkey"))

        var wapiCalls = 0
        val res = WeatherFusionEngine.fetchAndReconcileWeather(
            latitude = 10.0452,
            longitude = 105.7469,
            forceRefresh = true,
            nowMillis = { baseNowMs },
            primaryMetNorway = { sampleSnap(temp = 31, source = WeatherDataSource.MET_NORWAY_PRIMARY, uvIndex = null) },
            secondaryWeatherApi = {
                wapiCalls++
                sampleSnap(temp = 33, source = WeatherDataSource.WEATHER_API_PRIMARY, uvIndex = 9f)
            },
            tertiaryOpenMeteo = {
                sampleSnap(temp = 30, source = WeatherDataSource.OPEN_METEO_FALLBACK, uvIndex = 6.2f, sunrise = "06:01", sunset = "17:39")
            },
            weatherApiConfigured = false
        )
        assertEquals(0, wapiCalls)
        assertEquals(WeatherDataSource.MET_NORWAY_PRIMARY, res.source)
        assertEquals(31, res.currentTempC)
        assertEquals(6.2f, res.uvIndex!!, 0.001f)
        assertEquals("06:01", res.sunriseLabel)
        assertEquals("17:39", res.sunsetLabel)

        val leaked = "Failed GET https://api.weatherapi.com/v1/forecast.json?key=TOPSECRET999&q=10.0452,105.7469&days=3"
        val clean = WeatherQualityValidator.sanitizeDiagnosticMessage(leaked)
        assertFalse(clean.contains("TOPSECRET999"))
        assertFalse(clean.contains("10.0452"))
    }

    // Coordinate change (Can Tho -> Hanoi) must NEVER reuse or overwrite wrong location cache
    @Test
    fun coordinateChange_neverLeaksCanThoCacheToHanoi() = runTest {
        WeatherFusionEngine.fetchAndReconcileWeather(
            latitude = 10.0452,
            longitude = 105.7469,
            forceRefresh = false,
            nowMillis = { baseNowMs },
            primaryMetNorway = {
                sampleSnap(temp = 31, lat = 10.0452, lon = 105.7469, source = WeatherDataSource.MET_NORWAY_PRIMARY)
            },
            secondaryWeatherApi = { null },
            tertiaryOpenMeteo = { null }
        )
        var hanoiCalls = 0
        val hanoi = WeatherFusionEngine.fetchAndReconcileWeather(
            latitude = 21.0285,
            longitude = 105.8542,
            forceRefresh = false,
            nowMillis = { baseNowMs + 60_000L },
            primaryMetNorway = {
                hanoiCalls++
                sampleSnap(
                    temp = 19,
                    lat = 21.0285,
                    lon = 105.8542,
                    source = WeatherDataSource.MET_NORWAY_PRIMARY,
                    validAt = baseNowMs + 60_000L,
                    fetchedAt = baseNowMs + 60_000L
                )
            },
            secondaryWeatherApi = { null },
            tertiaryOpenMeteo = { null }
        )
        assertEquals(1, hanoiCalls)
        assertEquals(19, hanoi.currentTempC)

        // Verify Open-Meteo sums rain + showers when precipitation field is null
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
