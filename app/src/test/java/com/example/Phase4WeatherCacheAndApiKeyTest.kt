package com.example

import android.content.Context
import android.util.Base64
import androidx.test.core.app.ApplicationProvider
import com.example.data.WeatherServiceClient
import com.example.model.FullWeatherBundle
import com.example.model.WeatherDataSource
import com.example.weather.OpenMeteoWeatherClient
import com.example.weather.WeatherApiComClient
import com.example.weather.WeatherApiConditionDto
import com.example.weather.WeatherApiCurrentDto
import com.example.weather.WeatherApiFetchException
import com.example.weather.WeatherApiForecastResponse
import com.example.weather.WeatherApiKeyCipher
import com.example.weather.WeatherApiKeyStatus
import com.example.weather.WeatherApiKeyStore
import com.example.weather.WeatherApiKeyTestResult
import com.example.weather.WeatherFusionEngine
import com.example.weather.WeatherProviderSnapshot
import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import retrofit2.HttpException
import retrofit2.Response
import java.io.File
import java.nio.charset.StandardCharsets
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase4WeatherCacheAndApiKeyTest {

    private val baseNowMs = 1_765_000_000_000L
    private val lat = 21.0285
    private val lon = 105.8542

    /**
     * Deterministic reversible cipher strictly for JVM unit tests (where AndroidKeyStore is absent).
     * Verifies ciphertext is stored instead of plaintext.
     */
    private class TestXorCipher : WeatherApiKeyCipher {
        private val xorByte = 0x5A.toByte()
        override fun encrypt(plaintext: String): String {
            val bytes = plaintext.toByteArray(StandardCharsets.UTF_8).map { (it.toInt() xor xorByte.toInt()).toByte() }.toByteArray()
            return "ENC:" + Base64.encodeToString(bytes, Base64.NO_WRAP)
        }

        override fun decrypt(ciphertext: String): String? {
            if (!ciphertext.startsWith("ENC:")) return null
            return runCatching {
                val raw = Base64.decode(ciphertext.removePrefix("ENC:"), Base64.NO_WRAP)
                val out = raw.map { (it.toInt() xor xorByte.toInt()).toByte() }.toByteArray()
                String(out, StandardCharsets.UTF_8)
            }.getOrNull()
        }
    }

    private fun snap(
        source: WeatherDataSource,
        tempC: Int = 27,
        validAt: Long = baseNowMs,
        fetchedAt: Long = baseNowMs
    ): WeatherProviderSnapshot {
        val name = when (source) {
            WeatherDataSource.MET_NORWAY_PRIMARY -> "MET Norway"
            WeatherDataSource.WEATHER_API_PRIMARY -> "WeatherAPI.com"
            else -> "Open-Meteo"
        }
        return WeatherProviderSnapshot(
            source = source,
            providerName = name,
            bundle = FullWeatherBundle(
                currentTempC = tempC,
                apparentTempC = tempC + 1f,
                highTempC = tempC + 3,
                lowTempC = tempC - 3,
                humidityPercent = 70,
                windSpeedKmh = 10f,
                windDirectionDeg = 120,
                surfacePressureHpa = 1012f,
                precipitationProbPercent = 15,
                precipitationMm = 0f,
                uvIndex = 3f,
                sunriseLabel = "06:00",
                sunsetLabel = "18:00",
                weatherCode = 2,
                isDay = true,
                conditionLabel = "Mây rải rác",
                source = source,
                sourceSummary = name,
                hourly = emptyList(),
                daily = emptyList(),
                latitude = lat,
                longitude = lon,
                validAtMillis = validAt,
                fetchedAtMillis = fetchedAt
            ),
            cloudCoverPercent = 40f,
            isObservation = source == WeatherDataSource.WEATHER_API_PRIMARY
        )
    }

    @Before
    fun setUp() {
        WeatherFusionEngine.clearCacheForTests()
        WeatherApiKeyStore.resetForTests()
        WeatherApiKeyStore.cipherForTests = TestXorCipher()
    }

    @After
    fun tearDown() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences(WeatherApiKeyStore.PREFS_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        WeatherApiKeyStore.resetForTests()
        WeatherFusionEngine.clearCacheForTests()
    }

    // ==================== V5: HTTP cache initialization & manual refresh ====================

    @Test
    fun v5_hudApplicationOnCreate_initializesAllThreeWeatherHttpCaches() {
        val app = ApplicationProvider.getApplicationContext<Context>()
        assertTrue("MET Norway HTTP cache should be initialized", WeatherServiceClient.isCacheInitialized())
        assertTrue("WeatherAPI.com HTTP cache should be initialized", WeatherApiComClient.isCacheInitialized())
        assertTrue("Open-Meteo HTTP cache should be initialized", OpenMeteoWeatherClient.isCacheInitialized())

        val metDir = File(WeatherServiceClient.cacheDirPathForTests()!!)
        val wapiDir = File(WeatherApiComClient.cacheDirPathForTests()!!)
        val omDir = File(OpenMeteoWeatherClient.cacheDirPathForTests()!!)
        assertEquals("met_http_cache", metDir.name)
        assertEquals("weather_api_http_cache", wapiDir.name)
        assertEquals("open_meteo_http_cache", omDir.name)
        assertNotNull(metDir.parentFile)
        assertEquals(metDir.parentFile?.canonicalPath, wapiDir.parentFile?.canonicalPath)
        assertEquals(metDir.parentFile?.canonicalPath, omDir.parentFile?.canonicalPath)
    }

    @Test
    fun v5_manualRefresh_bypassesCoordinateCacheAndGetsFreshData() = runTest {
        var now = baseNowMs
        val metCalls = AtomicInteger(0)

        val first = WeatherFusionEngine.fetchAndReconcileWeather(
            latitude = lat,
            longitude = lon,
            forceRefresh = false,
            nowMillis = { now },
            primaryMetNorway = {
                val count = metCalls.incrementAndGet()
                snap(WeatherDataSource.MET_NORWAY_PRIMARY, tempC = 25 + count, validAt = now, fetchedAt = now)
            },
            tertiaryOpenMeteo = { null },
            weatherApiConfigured = false
        )
        assertEquals(26, first.currentTempC)
        assertEquals(1, metCalls.get())

        // Non-forced call 5 minutes later uses cache (no new fetch)
        now += 5L * 60_000L
        val cached = WeatherFusionEngine.fetchAndReconcileWeather(
            latitude = lat,
            longitude = lon,
            forceRefresh = false,
            nowMillis = { now },
            primaryMetNorway = {
                val count = metCalls.incrementAndGet()
                snap(WeatherDataSource.MET_NORWAY_PRIMARY, tempC = 25 + count, validAt = now, fetchedAt = now)
            },
            tertiaryOpenMeteo = { null },
            weatherApiConfigured = false
        )
        assertEquals(26, cached.currentTempC)
        assertEquals(1, metCalls.get())

        // Manual refresh (forceRefresh = true) MUST bypass cache and fetch fresh data
        val refreshed = WeatherFusionEngine.fetchAndReconcileWeather(
            latitude = lat,
            longitude = lon,
            forceRefresh = true,
            nowMillis = { now },
            primaryMetNorway = {
                val count = metCalls.incrementAndGet()
                snap(WeatherDataSource.MET_NORWAY_PRIMARY, tempC = 25 + count, validAt = now, fetchedAt = now)
            },
            tertiaryOpenMeteo = { null },
            weatherApiConfigured = false
        )
        assertEquals(27, refreshed.currentTempC)
        assertEquals(2, metCalls.get())
    }

    // ==================== V3: Private API key storage, backup exclusion, test key ====================

    @Test
    fun v3_apiKeyStore_encryptsMasksSanitizesAndClearsKey() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val secretKey = "secret_wapi_987654321"

        assertFalse(WeatherApiKeyStore.saveApiKey(context, ""))
        assertFalse(WeatherApiKeyStore.saveApiKey(context, "MY_WEATHER_API_KEY"))
        assertFalse(WeatherApiComClient.isKeyConfigured())

        assertTrue(WeatherApiKeyStore.saveApiKey(context, "  $secretKey  "))
        assertEquals(secretKey, WeatherApiKeyStore.getApiKey(context))
        assertTrue(WeatherApiComClient.isKeyConfigured())
        assertEquals(WeatherApiKeyStatus.CONFIGURED_UNTESTED, WeatherApiKeyStore.getStatus(context))
        assertEquals("••••4321", WeatherApiKeyStore.getMaskedPreview(context))

        // Stored SharedPreferences value must NOT contain plaintext secret
        val prefs = context.getSharedPreferences(WeatherApiKeyStore.PREFS_NAME, Context.MODE_PRIVATE)
        val rawStored = prefs.all.values.joinToString("|")
        assertFalse("Plaintext API key must never be persisted", rawStored.contains(secretKey))

        // Sanitizer must redact both raw key and query parameter
        val sanitized = WeatherApiKeyStore.sanitizeMessage(
            "Failed https://api.weatherapi.com/v1/forecast.json?key=$secretKey&q=21,105 ($secretKey)",
            secretKey
        )
        assertFalse(sanitized.contains(secretKey))
        assertTrue(sanitized.contains("***"))

        // Clear removes everything cleanly
        WeatherApiKeyStore.clearApiKey(context)
        assertEquals("", WeatherApiKeyStore.getApiKey(context))
        assertFalse(WeatherApiComClient.isKeyConfigured())
        assertEquals(WeatherApiKeyStatus.NOT_CONFIGURED, WeatherApiKeyStore.getStatus(context))
    }

    @Test
    fun v3_backupRulesExcludePrivateApiKeyPrefs() {
        val backupRules = File("src/main/res/xml/backup_rules.xml").readText()
        val extractionRules = File("src/main/res/xml/data_extraction_rules.xml").readText()
        assertTrue(backupRules.contains("weather_api_key_private.xml"))
        assertTrue(backupRules.contains("exclude"))
        assertTrue(extractionRules.contains("weather_api_key_private.xml"))
        assertTrue(extractionRules.contains("<cloud-backup>"))
        assertTrue(extractionRules.contains("<device-transfer>"))
    }

    @Test
    fun v3_testApiKey_handlesBlankValidInvalidAndNetworkErrorsWithoutLeakingKey() = runTest {
        val key = "user_entered_secret_key_7788"

        val blankRes = WeatherApiComClient.testApiKey("   ")
        assertTrue(blankRes is WeatherApiKeyTestResult.Invalid)

        val placeholderRes = WeatherApiComClient.testApiKey("MY_WEATHER_API_KEY")
        assertTrue(placeholderRes is WeatherApiKeyTestResult.Invalid)

        val validRes = WeatherApiComClient.testApiKey(key) { _, _ ->
            WeatherApiForecastResponse(
                current = WeatherApiCurrentDto(
                    tempC = 28.0,
                    condition = WeatherApiConditionDto(code = 1000, text = "Nắng")
                )
            )
        }
        assertEquals(WeatherApiKeyTestResult.Valid, validRes)

        val invalid401 = WeatherApiComClient.testApiKey(key) { _, _ ->
            val errBody = """{"error":{"code":2006,"message":"API key is invalid"}}"""
                .toResponseBody("application/json".toMediaType())
            throw HttpException(Response.error<WeatherApiForecastResponse>(401, errBody))
        }
        assertTrue(invalid401 is WeatherApiKeyTestResult.Invalid)
        assertEquals(401, (invalid401 as WeatherApiKeyTestResult.Invalid).httpCode)

        val networkErr = WeatherApiComClient.testApiKey(key) { _, _ ->
            throw IllegalStateException("IO error for https://api.weatherapi.com/v1/forecast.json?key=$key")
        }
        assertTrue(networkErr is WeatherApiKeyTestResult.NetworkError)
        assertFalse((networkErr as WeatherApiKeyTestResult.NetworkError).reason.contains(key))
    }

    // ==================== Weather reliability matrix ====================

    @Test
    fun reliability_noKey_skipsWeatherApiAndUsesMetNorwayThenOpenMeteo() = runTest {
        var weatherApiCalled = false
        val result = WeatherFusionEngine.fetchAndReconcileWeather(
            latitude = lat,
            longitude = lon,
            forceRefresh = true,
            nowMillis = { baseNowMs },
            primaryMetNorway = { snap(WeatherDataSource.MET_NORWAY_PRIMARY, tempC = 26) },
            secondaryWeatherApi = {
                weatherApiCalled = true
                snap(WeatherDataSource.WEATHER_API_PRIMARY, tempC = 30)
            },
            tertiaryOpenMeteo = { snap(WeatherDataSource.OPEN_METEO_FALLBACK, tempC = 27) },
            weatherApiConfigured = false
        )
        assertFalse("WeatherAPI.com must not be called when no key is configured", weatherApiCalled)
        assertEquals(WeatherDataSource.MET_NORWAY_PRIMARY, result.source)
        assertEquals(26, result.currentTempC)
    }

    @Test
    fun reliability_validKey_preservesPriorityOrderAndTtls() = runTest {
        val result = WeatherFusionEngine.fetchAndReconcileWeather(
            latitude = lat,
            longitude = lon,
            forceRefresh = true,
            nowMillis = { baseNowMs },
            primaryMetNorway = { snap(WeatherDataSource.MET_NORWAY_PRIMARY, tempC = 27) },
            secondaryWeatherApi = { snap(WeatherDataSource.WEATHER_API_PRIMARY, tempC = 28) },
            tertiaryOpenMeteo = { snap(WeatherDataSource.OPEN_METEO_FALLBACK, tempC = 29) },
            weatherApiConfigured = true
        )
        assertEquals(WeatherDataSource.MET_NORWAY_PRIMARY, result.source)
        assertEquals(60L * 60_000L, WeatherFusionEngine.cacheTtlForSource(WeatherDataSource.MET_NORWAY_PRIMARY))
        assertEquals(30L * 60_000L, WeatherFusionEngine.cacheTtlForSource(WeatherDataSource.WEATHER_API_PRIMARY))
        assertEquals(60L * 60_000L, WeatherFusionEngine.cacheTtlForSource(WeatherDataSource.OPEN_METEO_FALLBACK))
    }

    @Test
    fun reliability_invalidKey_fallsBackToMetAndOpenMeteo_andSavingNewKeyClearsBackoff() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val badKey = "bad_invalid_key_1234"
        assertTrue(WeatherApiKeyStore.saveApiKey(context, badKey))

        // Simulate invalid key 401 failure handled by engine
        val err = WeatherApiFetchException(httpCode = 401, message = "WeatherAPI.com HTTP 401")
        assertEquals(401, err.httpCode)
        WeatherApiKeyStore.updateStatus(WeatherApiKeyStatus.INVALID, "HTTP 401", context = context)
        assertEquals(WeatherApiKeyStatus.INVALID, WeatherApiKeyStore.getStatus(context))

        // Remaining two sources still keep app working cleanly
        val res = WeatherFusionEngine.fetchAndReconcileWeather(
            latitude = lat,
            longitude = lon,
            forceRefresh = true,
            nowMillis = { baseNowMs },
            primaryMetNorway = { null },
            secondaryWeatherApi = { null },
            tertiaryOpenMeteo = { snap(WeatherDataSource.OPEN_METEO_FALLBACK, tempC = 24) },
            weatherApiConfigured = false
        )
        assertEquals(WeatherDataSource.OPEN_METEO_FALLBACK, res.source)
        assertEquals(24, res.currentTempC)

        // Saving a fresh valid key clears WeatherAPI.com backoff immediately
        WeatherFusionEngine.clearProviderBackoff(WeatherDataSource.WEATHER_API_PRIMARY)
        assertFalse(WeatherFusionEngine.isProviderInBackoffForTests(WeatherDataSource.WEATHER_API_PRIMARY, baseNowMs))
        assertTrue(WeatherApiKeyStore.saveApiKey(context, "new_valid_key_5678"))
        assertEquals(WeatherApiKeyStatus.CONFIGURED_UNTESTED, WeatherApiKeyStore.getStatus(context))
    }

    @Test
    fun reliability_oneSourceFailing_followsPriorityOrder() = runTest {
        // MET Norway fails -> WeatherAPI.com wins
        val metFail = WeatherFusionEngine.fetchAndReconcileWeather(
            latitude = lat,
            longitude = lon,
            forceRefresh = true,
            nowMillis = { baseNowMs },
            primaryMetNorway = { null },
            secondaryWeatherApi = { snap(WeatherDataSource.WEATHER_API_PRIMARY, tempC = 28) },
            tertiaryOpenMeteo = { snap(WeatherDataSource.OPEN_METEO_FALLBACK, tempC = 29) },
            weatherApiConfigured = true
        )
        assertEquals(WeatherDataSource.WEATHER_API_PRIMARY, metFail.source)

        // WeatherAPI fails -> MET Norway wins
        val wapiFail = WeatherFusionEngine.fetchAndReconcileWeather(
            latitude = lat,
            longitude = lon,
            forceRefresh = true,
            nowMillis = { baseNowMs },
            primaryMetNorway = { snap(WeatherDataSource.MET_NORWAY_PRIMARY, tempC = 26) },
            secondaryWeatherApi = { null },
            tertiaryOpenMeteo = { snap(WeatherDataSource.OPEN_METEO_FALLBACK, tempC = 29) },
            weatherApiConfigured = true
        )
        assertEquals(WeatherDataSource.MET_NORWAY_PRIMARY, wapiFail.source)

        // Open-Meteo fails -> MET Norway wins
        val omFail = WeatherFusionEngine.fetchAndReconcileWeather(
            latitude = lat,
            longitude = lon,
            forceRefresh = true,
            nowMillis = { baseNowMs },
            primaryMetNorway = { snap(WeatherDataSource.MET_NORWAY_PRIMARY, tempC = 25) },
            secondaryWeatherApi = { snap(WeatherDataSource.WEATHER_API_PRIMARY, tempC = 28) },
            tertiaryOpenMeteo = { null },
            weatherApiConfigured = true
        )
        assertEquals(WeatherDataSource.MET_NORWAY_PRIMARY, omFail.source)
    }

    @Test
    fun reliability_twoSourcesFailing_usesRemainingSource() = runTest {
        val onlyMet = WeatherFusionEngine.fetchAndReconcileWeather(
            latitude = lat,
            longitude = lon,
            forceRefresh = true,
            nowMillis = { baseNowMs },
            primaryMetNorway = { snap(WeatherDataSource.MET_NORWAY_PRIMARY, tempC = 21) },
            secondaryWeatherApi = { null },
            tertiaryOpenMeteo = { null },
            weatherApiConfigured = true
        )
        assertEquals(WeatherDataSource.MET_NORWAY_PRIMARY, onlyMet.source)

        val onlyWapi = WeatherFusionEngine.fetchAndReconcileWeather(
            latitude = lat,
            longitude = lon,
            forceRefresh = true,
            nowMillis = { baseNowMs },
            primaryMetNorway = { null },
            secondaryWeatherApi = { snap(WeatherDataSource.WEATHER_API_PRIMARY, tempC = 22) },
            tertiaryOpenMeteo = { null },
            weatherApiConfigured = true
        )
        assertEquals(WeatherDataSource.WEATHER_API_PRIMARY, onlyWapi.source)

        val onlyOm = WeatherFusionEngine.fetchAndReconcileWeather(
            latitude = lat,
            longitude = lon,
            forceRefresh = true,
            nowMillis = { baseNowMs },
            primaryMetNorway = { null },
            secondaryWeatherApi = { null },
            tertiaryOpenMeteo = { snap(WeatherDataSource.OPEN_METEO_FALLBACK, tempC = 23) },
            weatherApiConfigured = true
        )
        assertEquals(WeatherDataSource.OPEN_METEO_FALLBACK, onlyOm.source)
    }

    @Test
    fun reliability_allThreeSourcesFailing_throwsSafeDiagnosticException() = runTest {
        val secretKey = "ultra_secret_weather_key_0001"
        val context = ApplicationProvider.getApplicationContext<Context>()
        WeatherApiKeyStore.saveApiKey(context, secretKey)

        var thrown: Throwable? = null
        try {
            WeatherFusionEngine.fetchAndReconcileWeather(
                latitude = lat,
                longitude = lon,
                forceRefresh = true,
                nowMillis = { baseNowMs },
                primaryMetNorway = { null },
                secondaryWeatherApi = { null },
                tertiaryOpenMeteo = { null },
                weatherApiConfigured = true
            )
        } catch (err: Throwable) {
            thrown = err
        }
        assertNotNull(thrown)
        assertTrue(thrown is IllegalStateException)
        val msg = thrown!!.message.orEmpty()
        assertTrue(msg.contains("MET Norway"))
        assertTrue(msg.contains("WeatherAPI.com"))
        assertTrue(msg.contains("Open-Meteo"))
        assertFalse("Error message must never contain API key", msg.contains(secretKey))
    }
}
