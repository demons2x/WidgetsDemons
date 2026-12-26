package com.example

import android.graphics.Bitmap
import com.example.data.HudStoredSettings
import com.example.data.MetNorwayForecastResponse
import com.example.data.MetNorwayGeometryDto
import com.example.data.MetNorwayInstantDetailsDto
import com.example.data.MetNorwayInstantDto
import com.example.data.MetNorwayNextHoursDto
import com.example.data.MetNorwayPeriodDetailsDto
import com.example.data.MetNorwayPropertiesDto
import com.example.data.MetNorwayStepDataDto
import com.example.data.MetNorwaySummaryDto
import com.example.data.MetNorwayTimeStepDto
import com.example.data.WeatherServiceClient
import com.example.graphics.ConditionalRenderingEngine
import com.example.graphics.PreRenderedAssetEngine
import com.example.model.DailyForecastPoint
import com.example.model.FullWeatherBundle
import com.example.model.HourlyForecastPoint
import com.example.model.HudTelemetryState
import com.example.model.WeatherDataSource
import com.example.weather.OpenMeteoCurrentDto
import com.example.weather.OpenMeteoDailyDto
import com.example.weather.OpenMeteoForecastResponse
import com.example.weather.OpenMeteoHourlyDto
import com.example.weather.OpenMeteoWeatherClient
import com.example.weather.WeatherApiComClient
import com.example.weather.WeatherApiConditionDto
import com.example.weather.WeatherApiCurrentDto
import com.example.weather.WeatherApiDayDto
import com.example.weather.WeatherApiForecastDayDto
import com.example.weather.WeatherApiForecastDto
import com.example.weather.WeatherApiForecastResponse
import com.example.weather.WeatherApiHourDto
import com.example.weather.WeatherApiLocationDto
import com.example.weather.WeatherEngine
import com.example.weather.WeatherFusionEngine
import com.example.weather.WeatherParseResult
import com.example.weather.WeatherProviderSnapshot
import com.example.weather.WeatherSourceSignal
import com.example.widget.PanelPillNativeTelemetry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Regression guards for Master Audit findings, restored UV index display,
 * and nullable precipitation probability across parsers, reconciliation, blending, and cache.
 */
@RunWith(RobolectricTestRunner::class)
class MasterAuditRegressionTest {

    @Test
    fun uvRestored_uvChangesInvalidatePanelPillWeatherKeyAndSnapshot() {
        val base = HudTelemetryState(
            currentTempC = 30,
            highTempC = 33,
            lowTempC = 26,
            humidityPercent = 70,
            windSpeedKmh = 12f,
            uvIndex = 1f
        )
        val changedUv = base.copy(uvIndex = 11f)

        val keyA = PanelPillNativeTelemetry.buildWeatherImageKey(base, 2.2f, honorGlassActive = false)
        val keyB = PanelPillNativeTelemetry.buildWeatherImageKey(changedUv, 2.2f, honorGlassActive = false)
        assertTrue("Panel Pill key must include uv=", keyA.contains("|uv=1"))
        assertTrue("Panel Pill key must include updated uv=", keyB.contains("|uv=11"))
        assertNotEquals("Panel Pill weather cache key must change when UV changes", keyA, keyB)

        val snapA = ConditionalRenderingEngine.WidgetStateSnapshot.from(base, aspectRatio = 2.2f)
        val snapB = ConditionalRenderingEngine.WidgetStateSnapshot.from(changedUv, aspectRatio = 2.2f)
        assertNotEquals("Snapshot windUvKey must change when UV changes", snapA.windUvKey, snapB.windUvKey)
        assertNotEquals(snapA.toSignatureString("panel_pill"), snapB.toSignatureString("panel_pill"))
    }

    @Test
    fun uvRestored_sourceSummaryIncludesUvProviderTextWhenFilledBySecondary() {
        val now = System.currentTimeMillis()
        val met = WeatherProviderSnapshot(
            source = WeatherDataSource.MET_NORWAY_PRIMARY,
            providerName = "MET Norway",
            bundle = FullWeatherBundle(
                currentTempC = 30,
                humidityPercent = 65,
                windSpeedKmh = 10f,
                uvIndex = null,
                weatherCode = 2,
                isDay = true,
                conditionLabel = "Có mây",
                source = WeatherDataSource.MET_NORWAY_PRIMARY,
                validAtMillis = now,
                fetchedAtMillis = now
            )
        )
        val om = WeatherProviderSnapshot(
            source = WeatherDataSource.OPEN_METEO_FALLBACK,
            providerName = "Open-Meteo",
            bundle = FullWeatherBundle(
                currentTempC = 30,
                humidityPercent = 66,
                windSpeedKmh = 11f,
                uvIndex = 8.5f,
                weatherCode = 2,
                isDay = true,
                conditionLabel = "Có mây",
                source = WeatherDataSource.OPEN_METEO_FALLBACK,
                validAtMillis = now,
                fetchedAtMillis = now
            )
        )
        val report = WeatherFusionEngine.reconcileSnapshotsWithReport(
            primaryMet = met,
            secondaryWeatherApi = null,
            tertiaryOpenMeteo = om,
            nowMillis = now
        )
        assertTrue(
            "sourceSummary must include UV provider label: ${report.bundle.sourceSummary}",
            report.bundle.sourceSummary.orEmpty().contains("UV: Open-Meteo")
        )
    }

    @Test
    fun uvRestored_uiSourceFilesContainUvDisplayAndNullRainFallback() {
        val root = File("src/main/java/com/example")
        val effectsSrc = File(root, "widget/LiquidGlassEffects.kt").readText()
        assertTrue("drawWeatherSecondaryMetricsRow must format UV", effectsSrc.contains("\"UV \${it.roundToInt()}\""))
        assertTrue("drawWeatherSecondaryMetricsRow must draw uvText", effectsSrc.contains("canvas.drawText(uvText"))

        val weatherScreensSrc = File(root, "ui/screens/WeatherScreens.kt").readText()
        assertTrue("WeatherScreens must display Chỉ số UV", weatherScreensSrc.contains("Chỉ số UV"))
        assertTrue("DailyForecastCard must display UV label", weatherScreensSrc.contains("\"UV \${String.format"))
        assertTrue(
            "Hourly/Daily UI must display '--' when precipitation probability is null",
            weatherScreensSrc.contains("pt.precipitationProbPercent?.let { \"\$it%\" } ?: \"--\"") &&
                weatherScreensSrc.contains("point.precipitationProbMax?.let { \"\$it%\" } ?: \"--\"") &&
                weatherScreensSrc.contains("point.precipitationProbPercent?.let { \"\$it%\" } ?: \"--\"")
        )
    }

    @Test(expected = CancellationException::class)
    fun f005_weatherApiTestApiKey_rethrowsCancellationException() = runTest {
        WeatherApiComClient.testApiKey(
            rawKey = "abc1234567890",
            fetcher = { _, _ -> throw CancellationException("cancelled") }
        )
    }

    @Test
    fun f006_metNorwayCompact_returnsNullPrecipitationProbabilityNotZero() {
        val now = 1_760_000_000_000L
        val utcFmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val met = MetNorwayForecastResponse(
            geometry = MetNorwayGeometryDto(coordinates = listOf(105.7469, 10.0452, 2.0)),
            properties = MetNorwayPropertiesDto(
                timeseries = listOf(
                    MetNorwayTimeStepDto(
                        time = utcFmt.format(Date(now)),
                        data = MetNorwayStepDataDto(
                            instant = MetNorwayInstantDto(
                                details = MetNorwayInstantDetailsDto(
                                    airTemperature = 29.0,
                                    relativeHumidity = 75.0,
                                    windSpeed = 2.5
                                )
                            ),
                            next1Hours = MetNorwayNextHoursDto(
                                summary = MetNorwaySummaryDto(symbolCode = "rain"),
                                details = MetNorwayPeriodDetailsDto(precipitationAmount = 2.4)
                            )
                        )
                    )
                )
            )
        )
        val parsed = WeatherServiceClient.parseMetNorwayBundleStrict(met, nowMillis = now)
        assertTrue(parsed is WeatherParseResult.Success)
        val bundle = (parsed as WeatherParseResult.Success).value
        assertNull(bundle.precipitationProbPercent)
        assertTrue(bundle.hourly.all { it.precipitationProbPercent == null })
        assertTrue(bundle.daily.all { it.precipitationProbMax == null })
    }

    @Test
    fun rainProb_metNullPlusTwoSourcesAt80_returns80InReconcileAndBlend() {
        val now = 1_760_000_000_000L
        fun hourly(prob: Int?) = listOf(
            HourlyForecastPoint(
                isoTime = "2026-12-26T12:00",
                hourLabel = "12:00",
                tempC = 30f,
                apparentTempC = 32f,
                humidityPercent = 80,
                precipitationProbPercent = prob,
                precipitationMm = 1.5f,
                weatherCode = 61,
                windSpeedKmh = 10f,
                uvIndex = 4f,
                isDay = true
            )
        )
        fun daily(probMax: Int?) = listOf(
            DailyForecastPoint(
                isoDate = "2026-12-26",
                dayLabel = "Hôm nay",
                weatherCode = 61,
                maxTempC = 32f,
                minTempC = 26f,
                sunriseLabel = "06:00",
                sunsetLabel = "18:00",
                uvIndexMax = 7f,
                precipitationProbMax = probMax,
                precipitationSumMm = 5f,
                windSpeedMaxKmh = 15f
            )
        )
        fun bundle(source: WeatherDataSource, prob: Int?) = FullWeatherBundle(
            currentTempC = 30,
            humidityPercent = 80,
            windSpeedKmh = 10f,
            precipitationProbPercent = prob,
            weatherCode = 61,
            isDay = true,
            conditionLabel = "Mưa nhẹ",
            source = source,
            hourly = hourly(prob),
            daily = daily(prob),
            validAtMillis = now,
            fetchedAtMillis = now
        )

        val metBundle = bundle(WeatherDataSource.MET_NORWAY_PRIMARY, null)
        val wapiBundle = bundle(WeatherDataSource.WEATHER_API_PRIMARY, 80)
        val omBundle = bundle(WeatherDataSource.OPEN_METEO_FALLBACK, 80)

        // Reconciliation path: MET null + WeatherAPI 80 + Open-Meteo 80 -> 80
        val reconciled = WeatherFusionEngine.reconcileSnapshotsWithReport(
            primaryMet = WeatherProviderSnapshot(WeatherDataSource.MET_NORWAY_PRIMARY, "MET Norway", metBundle),
            secondaryWeatherApi = WeatherProviderSnapshot(WeatherDataSource.WEATHER_API_PRIMARY, "WeatherAPI.com", wapiBundle),
            tertiaryOpenMeteo = WeatherProviderSnapshot(WeatherDataSource.OPEN_METEO_FALLBACK, "Open-Meteo", omBundle),
            nowMillis = now
        ).bundle
        assertEquals(80, reconciled.precipitationProbPercent)
        assertEquals(80, reconciled.hourly.first().precipitationProbPercent)
        assertEquals(80, reconciled.daily.first().precipitationProbMax)

        // Blending path: MET null + WeatherAPI 80 + Open-Meteo 80 -> 80 (not dragged down to 34-51%)
        val fused = WeatherFusionEngine.fuseWeatherData(
            signals = listOf(
                WeatherSourceSignal("MET", 1.5f, tempC = 30f, precipProbPercent = null, weatherCode = 61, isDay = true),
                WeatherSourceSignal("WAPI", 1.6f, tempC = 30f, precipProbPercent = 80, weatherCode = 61, isDay = true),
                WeatherSourceSignal("OM", 1.1f, tempC = 30f, precipProbPercent = 80, weatherCode = 61, isDay = true)
            ),
            ecmwfBundle = wapiBundle,
            metNorwayBundle = metBundle,
            openMeteoBestBundle = omBundle,
            nowMillis = now
        )
        assertEquals(80, fused.precipitationProbPercent)
        assertEquals(80, fused.hourly.first().precipitationProbPercent)
        assertEquals(80, fused.daily.first().precipitationProbMax)

        // Only MET (null everywhere) -> stays null so UI renders "--"
        val onlyMet = WeatherFusionEngine.reconcileSnapshotsWithReport(
            primaryMet = WeatherProviderSnapshot(WeatherDataSource.MET_NORWAY_PRIMARY, "MET Norway", metBundle),
            secondaryWeatherApi = null,
            tertiaryOpenMeteo = null,
            nowMillis = now
        ).bundle
        assertNull(onlyMet.precipitationProbPercent)
        assertNull(onlyMet.hourly.first().precipitationProbPercent)
        assertNull(onlyMet.daily.first().precipitationProbMax)
    }

    @Test
    fun rainProb_missingFieldsInWeatherApiAndOpenMeteo_stayNullNotZero() {
        val now = 1_760_000_000_000L
        val fmtLocal = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("Asia/Ho_Chi_Minh")
        }
        val dateOnly = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("Asia/Ho_Chi_Minh")
        }
        val isoHour = fmtLocal.format(Date(now)).replace(' ', 'T')
        val isoDate = dateOnly.format(Date(now))

        val wapiResp = WeatherApiForecastResponse(
            location = WeatherApiLocationDto(
                name = "Cần Thơ",
                lat = 10.0452,
                lon = 105.7469,
                tzId = "Asia/Ho_Chi_Minh"
            ),
            current = WeatherApiCurrentDto(
                lastUpdatedEpoch = now / 1000L,
                tempC = 30.0,
                humidity = 70,
                windKph = 12.0,
                isDay = 1,
                condition = WeatherApiConditionDto(text = "Có mây", code = 1003)
            ),
            forecast = WeatherApiForecastDto(
                forecastday = listOf(
                    WeatherApiForecastDayDto(
                        date = isoDate,
                        day = WeatherApiDayDto(
                            maxtempC = 33.0,
                            mintempC = 26.0,
                            dailyChanceOfRain = null,
                            condition = WeatherApiConditionDto(text = "Có mây", code = 1003)
                        ),
                        hour = listOf(
                            WeatherApiHourDto(
                                timeEpoch = now / 1000L,
                                time = fmtLocal.format(Date(now)),
                                tempC = 30.0,
                                humidity = 70,
                                chanceOfRain = null,
                                isDay = 1,
                                condition = WeatherApiConditionDto(text = "Có mây", code = 1003)
                            )
                        )
                    )
                )
            )
        )
        val wapiParsed = WeatherApiComClient.parseWeatherApiResponseStrict(wapiResp, nowMillis = now)
        assertTrue(wapiParsed is WeatherParseResult.Success)
        val wapiBundle = (wapiParsed as WeatherParseResult.Success).value
        assertNull(wapiBundle.precipitationProbPercent)
        assertTrue(wapiBundle.hourly.all { it.precipitationProbPercent == null })
        assertTrue(wapiBundle.daily.all { it.precipitationProbMax == null })

        val omResp = OpenMeteoForecastResponse(
            latitude = 10.0452,
            longitude = 105.7469,
            timezone = "Asia/Ho_Chi_Minh",
            current = OpenMeteoCurrentDto(
                time = isoHour,
                temperature2m = 30.0,
                weatherCode = 2,
                isDay = 1
            ),
            hourly = OpenMeteoHourlyDto(
                time = listOf(isoHour),
                temperature2m = listOf(30.0),
                weatherCode = listOf(2),
                precipitationProbability = listOf(null)
            ),
            daily = OpenMeteoDailyDto(
                time = listOf(isoDate),
                weatherCode = listOf(2),
                temperature2mMax = listOf(33.0),
                temperature2mMin = listOf(26.0),
                precipitationProbabilityMax = listOf(null)
            )
        )
        val omParsed = OpenMeteoWeatherClient.parseOpenMeteoResponseStrict(omResp, nowMillis = now)
        assertTrue(omParsed is WeatherParseResult.Success)
        val omBundle = (omParsed as WeatherParseResult.Success).value
        assertNull(omBundle.precipitationProbPercent)
        assertTrue(omBundle.hourly.all { it.precipitationProbPercent == null })
        assertTrue(omBundle.daily.all { it.precipitationProbMax == null })
    }

    @Test
    fun rainProb_oldCachedBundleJsonWithIntAndOmittedFields_stillLoads() {
        val oldWithIntJson = """
            {
              "currentTempC": 31,
              "precipitationProbPercent": 65,
              "weatherCode": 2,
              "isDay": true,
              "conditionLabel": "Có mây",
              "source": "OPEN_METEO_FALLBACK",
              "hourly": [
                {
                  "isoTime": "2026-12-26T12:00",
                  "hourLabel": "12:00",
                  "tempC": 31.0,
                  "apparentTempC": 34.0,
                  "humidityPercent": 70,
                  "precipitationProbPercent": 65,
                  "precipitationMm": 0.4,
                  "weatherCode": 2,
                  "windSpeedKmh": 12.0,
                  "uvIndex": 6.0,
                  "isDay": true
                }
              ],
              "daily": [
                {
                  "isoDate": "2026-12-26",
                  "dayLabel": "Hôm nay",
                  "weatherCode": 2,
                  "maxTempC": 33.0,
                  "minTempC": 26.0,
                  "sunriseLabel": "06:00",
                  "sunsetLabel": "18:00",
                  "uvIndexMax": 8.0,
                  "precipitationProbMax": 70,
                  "precipitationSumMm": 1.2,
                  "windSpeedMaxKmh": 16.0
                }
              ]
            }
        """.trimIndent()
        val loadedInt = WeatherEngine.deserializeBundle(oldWithIntJson)
        assertNotNull(loadedInt)
        assertEquals(65, loadedInt!!.precipitationProbPercent)
        assertEquals(65, loadedInt.hourly.first().precipitationProbPercent)
        assertEquals(70, loadedInt.daily.first().precipitationProbMax)

        val oldOmittedJson = """
            {
              "currentTempC": 29,
              "weatherCode": 3,
              "isDay": true,
              "conditionLabel": "Nhiều mây",
              "source": "MET_NORWAY_PRIMARY",
              "hourly": [
                {
                  "isoTime": "2026-12-26T12:00",
                  "hourLabel": "12:00",
                  "tempC": 29.0,
                  "apparentTempC": 31.0,
                  "humidityPercent": 75,
                  "precipitationMm": 0.0,
                  "weatherCode": 3,
                  "windSpeedKmh": 10.0,
                  "uvIndex": 0.0,
                  "isDay": true
                }
              ],
              "daily": [
                {
                  "isoDate": "2026-12-26",
                  "dayLabel": "Hôm nay",
                  "weatherCode": 3,
                  "maxTempC": 31.0,
                  "minTempC": 25.0,
                  "sunriseLabel": "--:--",
                  "sunsetLabel": "--:--",
                  "uvIndexMax": 0.0,
                  "precipitationSumMm": 0.0,
                  "windSpeedMaxKmh": 12.0
                }
              ]
            }
        """.trimIndent()
        val loadedNull = WeatherEngine.deserializeBundle(oldOmittedJson)
        assertNotNull(loadedNull)
        assertNull(loadedNull!!.precipitationProbPercent)
        assertNull(loadedNull.hourly.first().precipitationProbPercent)
        assertNull(loadedNull.daily.first().precipitationProbMax)
    }

    @Test
    fun f008_defaultTelemetryAndStoredSettings_containNoFabricatedValues() {
        val state = HudTelemetryState()
        assertEquals(0, state.batteryPercent)
        assertEquals(0f, state.batteryTempC, 0.001f)
        assertEquals(0, state.ramUsedPercent)
        assertEquals(0, state.storageUsedPercent)
        assertTrue(state.ramHistory.isEmpty())
        assertFalse(state.batteryAvailable)
        assertFalse(state.batteryTempAvailable)
        assertFalse(state.ramAvailable)
        assertFalse(state.storageAvailable)

        val stored = HudStoredSettings()
        assertTrue(stored.ramHistory.isEmpty())
    }

    @Test
    fun f017_writeBitmapAtomically_replacesExistingFileWithoutTempLeftover() {
        val dir = kotlin.io.path.createTempDirectory("hud_atomic_test").toFile()
        try {
            val target = File(dir, "card.webp")
            val tmp = File(dir, "card.webp.tmp")
            target.writeText("old")

            val bmp = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
            val result = PreRenderedAssetEngine.writeBitmapAtomically(bmp, target, tmp)
            assertTrue(result.success)
            assertTrue(target.exists())
            assertTrue(target.length() > 0L)
            assertFalse(tmp.exists())
        } finally {
            dir.deleteRecursively()
        }
    }
}
