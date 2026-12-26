package com.example

import android.graphics.Bitmap
import com.example.data.HudStoredSettings
import com.example.data.MetNorwayForecastResponse
import com.example.data.MetNorwayGeometryDto
import com.example.data.MetNorwayInstantDetailsDto
import com.example.data.MetNorwayInstantDto
import com.example.data.MetNorwayPeriodDetailsDto
import com.example.data.MetNorwayNextHoursDto
import com.example.data.MetNorwayPropertiesDto
import com.example.data.MetNorwayStepDataDto
import com.example.data.MetNorwaySummaryDto
import com.example.data.MetNorwayTimeStepDto
import com.example.weather.WeatherParseResult
import com.example.data.WeatherServiceClient
import com.example.graphics.ConditionalRenderingEngine
import com.example.graphics.PreRenderedAssetEngine
import com.example.model.FullWeatherBundle
import com.example.model.HudTelemetryState
import com.example.model.WeatherDataSource
import com.example.weather.WeatherApiComClient
import com.example.weather.WeatherFusionEngine
import com.example.weather.WeatherProviderSnapshot
import com.example.widget.PanelPillNativeTelemetry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
 * Regression guards for Master Audit findings F-003, F-005, F-006, F-008, and F-017.
 */
@RunWith(RobolectricTestRunner::class)
class MasterAuditRegressionTest {

    @Test
    fun f003_uvChanges_neverInvalidatePanelPillWeatherKeyOrSnapshot() {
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
        assertEquals("Panel Pill weather cache key must ignore UV changes", keyA, keyB)
        assertFalse("Panel Pill key must not include uv=", keyA.contains("|uv="))

        val snapA = ConditionalRenderingEngine.WidgetStateSnapshot.from(base, aspectRatio = 2.2f)
        val snapB = ConditionalRenderingEngine.WidgetStateSnapshot.from(changedUv, aspectRatio = 2.2f)
        assertEquals("Snapshot signature must ignore UV changes", snapA.windUvKey, snapB.windUvKey)
        assertEquals(snapA.toSignatureString("panel_pill"), snapB.toSignatureString("panel_pill"))
    }

    @Test
    fun f003_sourceSummary_neverContainsUvProviderText() {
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
        assertFalse(
            "sourceSummary must not mention UV: ${report.bundle.sourceSummary}",
            report.bundle.sourceSummary.orEmpty().contains("UV", ignoreCase = true)
        )
    }

    @Test
    fun f003_uiSourceFiles_containNoVisibleUvStrings() {
        val root = File("src/main/java/com/example")
        val effectsSrc = File(root, "widget/LiquidGlassEffects.kt").readText()
        assertFalse("drawWeatherSecondaryMetricsRow must not format UV", effectsSrc.contains("\"UV "))

        val weatherScreensSrc = File(root, "ui/screens/WeatherScreens.kt").readText()
        assertFalse("WeatherScreens must not display Chỉ số UV", weatherScreensSrc.contains("Chỉ số UV"))
        assertFalse("WeatherScreens must not display UV label", weatherScreensSrc.contains("\"UV "))
    }

    @Test(expected = CancellationException::class)
    fun f005_weatherApiTestApiKey_rethrowsCancellationException() = runTest {
        WeatherApiComClient.testApiKey(
            rawKey = "abc1234567890",
            fetcher = { _, _ -> throw CancellationException("cancelled") }
        )
    }

    @Test
    fun f006_metNorwayCompact_neverFabricatesPrecipitationProbability() {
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
        assertEquals(0, bundle.precipitationProbPercent)
        assertTrue(bundle.hourly.all { it.precipitationProbPercent == 0 })
        assertTrue(bundle.daily.all { it.precipitationProbMax == 0 })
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
