package com.example

import android.app.AlarmManager
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.view.View
import android.widget.FrameLayout
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.example.background.HudBackgroundSyncWorker
import com.example.data.CoordinateReverseGeocoder
import com.example.data.HudPreferencesRepository
import com.example.data.WeatherRepository
import com.example.model.CityOption
import com.example.model.FullWeatherBundle
import com.example.model.HudTelemetryState
import com.example.model.WeatherDataSource
import com.example.model.WidgetCustomizationConfig
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import com.example.model.WeatherEffectType
import com.example.model.WidgetPresetStyle
import com.example.weather.HtcWeatherAssets
import com.example.weather.WeatherAnimationEngine
import com.example.weather.WeatherProvider
import com.example.widget.BevelHudWidgetRenderer
import com.example.widget.CapsuleHudWidgetRenderer
import com.example.widget.HexHudWidgetRenderer
import com.example.widget.HudFonts
import com.example.widget.HudWidgetRenderer
import com.example.widget.PresetWidgetRenderer
import com.example.widget.RingGridHudWidgetRenderer
import com.example.widget.SCurveHudWidgetRenderer
import com.example.widget.SplitHudWidgetRenderer
import com.example.widget.SystemHudWidgetProvider
import com.example.widget.WidgetScheduleManager
import com.example.widget.WidgetUriPermissions
import java.util.concurrent.Executors
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import android.os.Looper
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @Test
    fun readStringFromContext_matchesHudWidget() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("Demons Custom", appName)
    }

    @Test
    fun defaultPreferences_use60MinuteSyncInterval() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val settings = HudPreferencesRepository(context).getSettings()
        assertEquals(60, settings.autoRefreshIntervalMinutes)
    }

    @Test
    fun buildClockOnlyState_avoidsTelemetryGpsAndWeatherIO() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        HudPreferencesRepository.clearInMemoryCachesForTests()
        val telemetryReads = AtomicInteger(0)
        val weatherFetches = AtomicInteger(0)
        val countingRepo = WeatherRepository(
            context = context,
            weatherProvider = object : WeatherProvider {
                override suspend fun fetchWeatherByCoordinates(
                    latitude: Double,
                    longitude: Double,
                    forceRefresh: Boolean
                ): FullWeatherBundle {
                    weatherFetches.incrementAndGet()
                    error("Weather network fetch must not run on clock-only sync")
                }
            },
            reverseGeocoder = CoordinateReverseGeocoder { _, _ -> null },
            networkAvailabilityCheck = { false }
        )
        val repo = HudPreferencesRepository(
            context = context,
            weatherRepository = countingRepo,
            telemetryReader = {
                telemetryReads.incrementAndGet()
                error("Telemetry sensor reader must not run on clock-only sync")
            }
        )

        val fixedMillis = 1_764_819_180_000L // deterministic timestamp
        val clockState = repo.buildClockOnlyState(nowMillis = fixedMillis)

        assertEquals(0, telemetryReads.get())
        assertEquals(0, weatherFetches.get())
        assertEquals(2, clockState.hourText.length)
        assertEquals(2, clockState.minuteText.length)
        assertTrue(clockState.gregorianDateText.isNotBlank())
        assertTrue(clockState.lunarDateText.isNotBlank())
    }

    @Test
    fun widgetRemoteViews_inflatesWithoutFlipperAndGeneratesNoAnimFrames() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val animDir = File(context.filesDir, "weather_anim")
        animDir.deleteRecursively()

        val sampleState = HudTelemetryState(
            hourText = "10",
            minuteText = "33",
            gregorianDateText = "Thứ Sáu, 4 tháng 12",
            lunarDateText = "Âm lịch 26 tháng 10",
            locationName = "Cần Thơ",
            currentTempC = 30,
            highTempC = 31,
            lowTempC = 25
        )
        val bitmap = HudWidgetRenderer.renderBitmap(context, sampleState)
        assertTrue(
            "Widget bitmap byteCount (${bitmap.byteCount}) must stay well below 1MB Binder limit",
            bitmap.byteCount <= 850_000
        )

        val remoteViews = SystemHudWidgetProvider.buildRemoteViews(context, sampleState)
        val hostParent = FrameLayout(context)
        val inflated = remoteViews.apply(context, hostParent)
        assertNotNull(inflated)

        val flipperId = context.resources.getIdentifier("hud_weather_flipper", "id", context.packageName)
        assertEquals("hud_weather_flipper id must be removed", 0, flipperId)
        assertFalse("Inflated widget must not contain any ViewFlipper", containsViewFlipper(inflated))
        assertFalse(animDir.exists() && (animDir.listFiles()?.isNotEmpty() == true))
    }

    private fun containsViewFlipper(view: View): Boolean {
        if (view is android.widget.ViewFlipper) return true
        if (view is android.view.ViewGroup) {
            for (i in 0 until view.childCount) {
                if (containsViewFlipper(view.getChildAt(i))) return true
            }
        }
        return false
    }

    @Test
    fun cleanupLegacyWeatherAnimCache_deletesAnimFramesAndPreservesActiveWidgetBitmaps() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val legacyAnimFile = File(context.filesDir, "weather_anim/v39_test/f_00.webp").apply {
            parentFile?.mkdirs()
            writeBytes(byteArrayOf(1, 2, 3, 4))
        }
        val activeWidgetFile = File(context.filesDir, "hud_widget_render/active.webp").apply {
            parentFile?.mkdirs()
            writeBytes(byteArrayOf(5, 6, 7, 8))
        }

        val deleted = WidgetUriPermissions.cleanupLegacyWeatherAnimCache(context)
        assertTrue(deleted)
        assertFalse(legacyAnimFile.exists())
        assertFalse(File(context.filesDir, "weather_anim").exists())
        assertTrue(activeWidgetFile.exists())
        activeWidgetFile.delete()
    }

    @Test
    fun widgetScheduleManager_andBackgroundWorker_cancelWhenZeroWidgets() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        runCatching {
            WorkManager.initialize(context, Configuration.Builder().build())
        }

        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val shadowAlarm = Shadows.shadowOf(alarmManager)

        // Enqueue periodic work assuming widgets exist, then verify cancellation when 0 widgets remain
        HudBackgroundSyncWorker.scheduleOrCancel(context, intervalMinutes = 60, hasWidgetsOverride = true)
        alarmManager.set(AlarmManager.RTC, System.currentTimeMillis() + 60_000L, WidgetScheduleManager.buildClockPendingIntent(context))
        assertTrue(shadowAlarm.scheduledAlarms.isNotEmpty())

        WidgetScheduleManager.cancelAllWhenNoWidgets(context)
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertTrue(shadowAlarm.scheduledAlarms.isEmpty())

        val workInfos = WorkManager.getInstance(context)
            .getWorkInfosForUniqueWork(HudBackgroundSyncWorker.UNIQUE_WORK_NAME)
            .get()
        assertTrue(workInfos.all { it.state == WorkInfo.State.CANCELLED })
    }

    @Test
    fun comboHudWidgetHost_skipsRedundantReRenderWhenStateUnchanged() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val renderDir = File(context.filesDir, "hud_widget_render")
        renderDir.deleteRecursively()

        val manager = AppWidgetManager.getInstance(context)
        val shadowManager = Shadows.shadowOf(manager)
        val providerComponent = ComponentName(context, SystemHudWidgetProvider::class.java)
        shadowManager.bindAppWidgetId(42, providerComponent)

        val fixedState = HudTelemetryState(
            hourText = "10",
            minuteText = "33",
            gregorianDateText = "Thứ Sáu, 4 tháng 12",
            lunarDateText = "Âm lịch 26 tháng 10",
            locationName = "Cần Thơ",
            currentTempC = 30,
            highTempC = 31,
            lowTempC = 25,
            weatherUpdatedAtMillis = 1_764_819_000_000L
        )

        val dispatchCount = AtomicInteger(0)
        val dispatcher: (IntArray, android.widget.RemoteViews) -> Unit = { _, _ ->
            dispatchCount.incrementAndGet()
        }

        SystemHudWidgetProvider.host.updateAllWidgets(
            context = context,
            forceWeatherRefresh = false,
            allowNetworkWeatherFetch = false,
            preloadedState = fixedState,
            widgetDispatcher = dispatcher
        )
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        val firstPassFiles = renderDir.listFiles()?.map { it.name }?.sorted().orEmpty()
        assertEquals(1, dispatchCount.get())
        assertEquals(1, firstPassFiles.size)

        // Repeating update with identical state signature must skip re-rendering
        SystemHudWidgetProvider.host.updateAllWidgets(
            context = context,
            forceWeatherRefresh = false,
            allowNetworkWeatherFetch = false,
            preloadedState = fixedState,
            widgetDispatcher = dispatcher
        )
        // Same-minute clock sync must also skip re-rendering
        SystemHudWidgetProvider.host.syncClockOnly(
            context = context,
            preloadedState = fixedState,
            widgetDispatcher = dispatcher
        )
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        val secondPassFiles = renderDir.listFiles()?.map { it.name }?.sorted().orEmpty()
        assertEquals(1, dispatchCount.get())
        assertEquals(firstPassFiles, secondPassFiles)
    }

    @Test
    fun citySwitch_clearsOldWeatherCacheAndNeverShowsOldCityWeatherOnFetchFailure() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        HudPreferencesRepository.clearInMemoryCachesForTests()
        com.example.weather.WeatherFusionEngine.invalidateCoordinateCache()

        val failingWeatherRepo = WeatherRepository(
            context = context,
            weatherProvider = object : WeatherProvider {
                override suspend fun fetchWeatherByCoordinates(
                    latitude: Double,
                    longitude: Double,
                    forceRefresh: Boolean
                ): FullWeatherBundle {
                    throw IllegalStateException("Network unavailable")
                }
            },
            reverseGeocoder = CoordinateReverseGeocoder { _, _ -> null },
            networkAvailabilityCheck = { false }
        )
        val repo = HudPreferencesRepository(
            context = context,
            weatherRepository = failingWeatherRepo
        )

        val now = System.currentTimeMillis()
        val canTho = CityOption("Cần Thơ", "Cần Thơ", "Việt Nam", 10.0452, 105.7469)
        repo.saveCity(canTho)
        repo.saveWeatherBundleCache(
            bundle = FullWeatherBundle(
                currentTempC = 32,
                weatherCode = 1,
                isDay = true,
                conditionLabel = "Ít mây",
                source = WeatherDataSource.LIVE_OPEN_METEO,
                latitude = canTho.latitude,
                longitude = canTho.longitude,
                validAtMillis = now - 10L * 60_000L,
                fetchedAtMillis = now - 5L * 60_000L
            ),
            targetLatitude = canTho.latitude,
            targetLongitude = canTho.longitude
        )

        // Switch city to Đà Lạt (~320 km away) -> old Cần Thơ weather must be invalidated
        val daLat = CityOption("Đà Lạt", "Lâm Đồng", "Việt Nam", 11.9404, 108.4583)
        repo.saveCity(daLat)

        val clockState = repo.buildClockOnlyState(nowMillis = now)
        assertEquals("Đà Lạt", clockState.locationName)
        assertEquals(null, clockState.currentTempC)
        assertEquals(WeatherDataSource.UNAVAILABLE, clockState.weatherSource)

        val failedState = repo.buildCurrentHudState(
            forceWeatherRefresh = true,
            allowNetworkWeatherFetch = true,
            skipGpsCheck = true
        )
        assertEquals("Đà Lạt", failedState.locationName)
        assertEquals(null, failedState.currentTempC)
        assertEquals("Chưa có dữ liệu", failedState.weatherConditionLabel)
        assertEquals(WeatherDataSource.UNAVAILABLE, failedState.weatherSource)
        assertEquals(0L, failedState.weatherValidAtMillis)
    }

    @Test
    fun sameLocationFailedRefresh_retainsStaleCacheWithoutOverwritingValidAt() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        HudPreferencesRepository.clearInMemoryCachesForTests()
        com.example.weather.WeatherFusionEngine.invalidateCoordinateCache()

        val failingWeatherRepo = WeatherRepository(
            context = context,
            weatherProvider = object : WeatherProvider {
                override suspend fun fetchWeatherByCoordinates(
                    latitude: Double,
                    longitude: Double,
                    forceRefresh: Boolean
                ): FullWeatherBundle {
                    throw IllegalStateException("Timeout")
                }
            },
            reverseGeocoder = CoordinateReverseGeocoder { _, _ -> null },
            networkAvailabilityCheck = { false }
        )
        val repo = HudPreferencesRepository(
            context = context,
            weatherRepository = failingWeatherRepo
        )

        val now = System.currentTimeMillis()
        val validAt = now - 4L * 3600_000L
        val fetchedAt = now - 2L * 3600_000L
        val canTho = CityOption("Cần Thơ", "Cần Thơ", "Việt Nam", 10.0452, 105.7469)
        repo.saveCity(canTho)
        repo.saveWeatherBundleCache(
            bundle = FullWeatherBundle(
                currentTempC = 31,
                highTempC = 33,
                lowTempC = 24,
                weatherCode = 2,
                isDay = true,
                conditionLabel = "Mây rải rác",
                source = WeatherDataSource.LIVE_OPEN_METEO,
                latitude = canTho.latitude,
                longitude = canTho.longitude,
                validAtMillis = validAt,
                fetchedAtMillis = fetchedAt
            ),
            targetLatitude = canTho.latitude,
            targetLongitude = canTho.longitude
        )

        val state = repo.buildCurrentHudState(
            forceWeatherRefresh = true,
            allowNetworkWeatherFetch = true,
            skipGpsCheck = true
        )
        assertEquals("Cần Thơ", state.locationName)
        assertEquals(31, state.currentTempC)
        assertEquals(WeatherDataSource.CACHED_OFFLINE, state.weatherSource)
        assertTrue(state.isWeatherStale)
        assertTrue(state.isWeatherFromCache)
        assertEquals(validAt, state.weatherValidAtMillis)
        assertEquals(fetchedAt, state.weatherUpdatedAtMillis)
    }

    @Test
    fun failedOnlineRefresh_keepsSameLocationCache_andReturnsUnavailableWhenNoCache() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        HudPreferencesRepository.clearInMemoryCachesForTests()
        com.example.weather.WeatherFusionEngine.invalidateCoordinateCache()

        val failingOnlineRepo = WeatherRepository(
            context = context,
            weatherProvider = object : WeatherProvider {
                override suspend fun fetchWeatherByCoordinates(
                    latitude: Double,
                    longitude: Double,
                    forceRefresh: Boolean
                ): FullWeatherBundle {
                    throw IllegalStateException("HTTP 503 from https://api.weatherapi.com/v1/forecast.json?key=SECRET123&q=$latitude,$longitude")
                }
            },
            reverseGeocoder = CoordinateReverseGeocoder { _, _ -> null },
            networkAvailabilityCheck = { true }
        )
        val repo = HudPreferencesRepository(
            context = context,
            weatherRepository = failingOnlineRepo
        )

        val now = System.currentTimeMillis()
        val canTho = CityOption("Cần Thơ", "Cần Thơ", "Việt Nam", 10.0452, 105.7469)
        repo.saveCity(canTho)
        val cachedValidAt = now - 4L * 3600_000L
        val cachedFetchedAt = now - 2L * 3600_000L
        repo.saveWeatherBundleCache(
            bundle = FullWeatherBundle(
                currentTempC = 31,
                highTempC = 34,
                lowTempC = 24,
                weatherCode = 1,
                isDay = true,
                conditionLabel = "Ít mây",
                source = WeatherDataSource.WEATHER_API_PRIMARY,
                sourceSummary = "WeatherAPI.com",
                latitude = canTho.latitude,
                longitude = canTho.longitude,
                validAtMillis = cachedValidAt,
                fetchedAtMillis = cachedFetchedAt
            ),
            targetLatitude = canTho.latitude,
            targetLongitude = canTho.longitude
        )

        // Case A: Online fails AND same-coordinate cache exists -> must keep CACHED_OFFLINE and redact secrets/coords
        val cachedFirstState = repo.buildCurrentHudState(
            forceWeatherRefresh = true,
            allowNetworkWeatherFetch = true,
            skipGpsCheck = true
        )
        assertEquals(31, cachedFirstState.currentTempC)
        assertEquals(WeatherDataSource.CACHED_OFFLINE, cachedFirstState.weatherSource)
        assertTrue(cachedFirstState.isWeatherStale)
        assertTrue(cachedFirstState.isWeatherFromCache)
        val sanitizedErr = requireNotNull(cachedFirstState.weatherError)
        assertFalse(sanitizedErr.contains("SECRET123"))
        assertFalse(sanitizedErr.contains("10.0452"))
        assertFalse(sanitizedErr.contains("105.7469"))

        // Case B: Switch to another city without cache & online fails -> UNAVAILABLE (no unapproved provider fallback)
        val vinhLong = CityOption("Vĩnh Long", "Vĩnh Long", "Việt Nam", 10.2537, 105.9722)
        repo.saveCity(vinhLong)
        val unavailableState = repo.buildCurrentHudState(
            forceWeatherRefresh = true,
            allowNetworkWeatherFetch = true,
            skipGpsCheck = true
        )
        assertEquals(null, unavailableState.currentTempC)
        assertEquals(WeatherDataSource.UNAVAILABLE, unavailableState.weatherSource)
        assertNotNull(unavailableState.weatherError)
    }

    @Test
    fun legacyCacheMissingCoordsOrTimestamps_isRejectedSafely() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        HudPreferencesRepository.clearInMemoryCachesForTests()
        com.example.weather.WeatherFusionEngine.invalidateCoordinateCache()

        val failingRepo = WeatherRepository(
            context = context,
            weatherProvider = object : WeatherProvider {
                override suspend fun fetchWeatherByCoordinates(
                    latitude: Double,
                    longitude: Double,
                    forceRefresh: Boolean
                ): FullWeatherBundle {
                    throw IllegalStateException("Offline")
                }
            },
            reverseGeocoder = CoordinateReverseGeocoder { _, _ -> null },
            networkAvailabilityCheck = { false }
        )
        val repo = HudPreferencesRepository(
            context = context,
            weatherRepository = failingRepo
        )

        // Reset clean city entry first
        val daLat = CityOption("Đà Lạt", "Lâm Đồng", "Việt Nam", 11.9404, 108.4583)
        repo.saveCity(daLat)
        val canTho = CityOption("Cần Thơ", "Cần Thơ", "Việt Nam", 10.0452, 105.7469)
        repo.saveCity(canTho)

        // 1. Legacy bundle missing coordinates & timestamps (validAtMillis = 0, fetchedAtMillis = 0)
        repo.saveWeatherBundleCache(
            bundle = FullWeatherBundle(
                currentTempC = 33,
                weatherCode = 2,
                isDay = true,
                conditionLabel = "Mây rải rác",
                source = WeatherDataSource.MET_NORWAY_PRIMARY,
                latitude = null,
                longitude = null,
                validAtMillis = 0L,
                fetchedAtMillis = 0L
            ),
            targetLatitude = null,
            targetLongitude = null
        )

        val clockRejected = repo.buildClockOnlyState()
        assertEquals(null, clockRejected.currentTempC)
        assertEquals(WeatherDataSource.UNAVAILABLE, clockRejected.weatherSource)

        val onlineFailedState = repo.buildCurrentHudState(
            forceWeatherRefresh = true,
            allowNetworkWeatherFetch = true,
            skipGpsCheck = true
        )
        assertEquals(null, onlineFailedState.currentTempC)
        assertEquals(WeatherDataSource.UNAVAILABLE, onlineFailedState.weatherSource)

        // 2. Even with matching coordinates, missing validAt/fetchedAt timestamps must still be rejected
        repo.saveWeatherBundleCache(
            bundle = FullWeatherBundle(
                currentTempC = 33,
                weatherCode = 2,
                isDay = true,
                conditionLabel = "Mây rải rác",
                source = WeatherDataSource.MET_NORWAY_PRIMARY,
                latitude = canTho.latitude,
                longitude = canTho.longitude,
                validAtMillis = 0L,
                fetchedAtMillis = 0L
            ),
            targetLatitude = canTho.latitude,
            targetLongitude = canTho.longitude
        )

        val missingTimestampClock = repo.buildClockOnlyState()
        assertEquals(null, missingTimestampClock.currentTempC)
        assertEquals(WeatherDataSource.UNAVAILABLE, missingTimestampClock.weatherSource)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun fallbackWeatherScene_rendersDistinctIconsForDrizzleRainSnowFogAndThunder() {
        HtcWeatherAssets.clearCacheForTests()

        data class Case(val label: String, val effect: WeatherEffectType, val isDay: Boolean)
        val cases = listOf(
            Case("CLEAR_DAY", WeatherEffectType.CLEAR_SKY, true),
            Case("CLEAR_NIGHT", WeatherEffectType.CLEAR_SKY, false),
            Case("CLOUDY", WeatherEffectType.CLOUDY, true),
            Case("FOG", WeatherEffectType.FOG, true),
            Case("DRIZZLE", WeatherEffectType.DRIZZLE, true),
            Case("RAIN", WeatherEffectType.RAIN, true),
            Case("HEAVY_RAIN", WeatherEffectType.HEAVY_RAIN, true),
            Case("THUNDERSTORM", WeatherEffectType.THUNDERSTORM, true),
            Case("SNOW", WeatherEffectType.SNOW, true)
        )

        val size = 240
        val rendered = cases.map { case ->
            val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            WeatherAnimationEngine.drawFallbackWeatherScene(
                canvas = canvas,
                cx = size * 0.5f,
                cy = size * 0.5f,
                effect = case.effect,
                effectiveDay = case.isDay,
                phaseAngle = 0.5f,
                animProgress = 0.25f,
                isSeamlessLoop = false
            )
            val nonTransparent = countNonTransparentPixels(bmp, 0f, 0f, 1f, 1f)
            assertTrue("${case.label} fallback must render visible pixels", nonTransparent > 200)
            case to bmp
        }

        for (i in rendered.indices) {
            for (j in i + 1 until rendered.size) {
                val (c1, b1) = rendered[i]
                val (c2, b2) = rendered[j]
                val diff = countDifferentPixels(b1, b2, 0f, 0f, 1f, 1f)
                assertTrue(
                    "Fallback icons for ${c1.label} and ${c2.label} must be visually distinct (diff=$diff)",
                    diff > 40
                )
            }
        }
    }

    @Test
    fun htcWeatherAssets_skipsMainThreadDecode_andDeduplicatesIconOnlyPreload() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        HtcWeatherAssets.clearCacheForTests()

        // 1. Main thread must never decode bitmaps synchronously
        assertEquals(null, HtcWeatherAssets.weatherIcon(WeatherEffectType.RAIN, isDay = true))
        HtcWeatherAssets.preloadForEffect(
            context = context,
            effect = WeatherEffectType.RAIN,
            isDay = true
        )
        assertEquals(0, HtcWeatherAssets.getDecodeAttemptCountForTests())
        assertTrue(HtcWeatherAssets.getMainThreadDecodeSkipCountForTests() > 0)
        assertEquals(0, HtcWeatherAssets.cachedCountForTests())

        // 2. Background thread decodes only the 1 static weather icon
        val executor = Executors.newSingleThreadExecutor()
        try {
            executor.submit {
                HtcWeatherAssets.preloadForEffect(
                    context = context,
                    effect = WeatherEffectType.RAIN,
                    isDay = true
                )
            }.get()
            assertTrue(HtcWeatherAssets.isIconCached(WeatherEffectType.RAIN, isDay = true))
            assertEquals(1, HtcWeatherAssets.cachedCountForTests())
            assertNotNull(HtcWeatherAssets.weatherIcon(WeatherEffectType.RAIN, isDay = true))

            val attemptsAfterFirst = HtcWeatherAssets.getDecodeAttemptCountForTests()
            val workAfterFirst = HtcWeatherAssets.getPreloadWorkCountForTests()
            val epochAfterFirst = HtcWeatherAssets.spriteReadyEpoch.value
            assertEquals(1, attemptsAfterFirst)
            assertEquals(1, workAfterFirst)

            // 3. Re-calling preload with the same already-cached key must skip decode & epoch bump
            executor.submit {
                HtcWeatherAssets.preloadForEffect(
                    context = context,
                    effect = WeatherEffectType.RAIN,
                    isDay = true
                )
            }.get()
            assertEquals(attemptsAfterFirst, HtcWeatherAssets.getDecodeAttemptCountForTests())
            assertEquals(workAfterFirst, HtcWeatherAssets.getPreloadWorkCountForTests())
            assertEquals(epochAfterFirst, HtcWeatherAssets.spriteReadyEpoch.value)
        } finally {
            executor.shutdownNow()
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun widgetRenderers_renderStaticWeatherIdenticallyAcrossAnimTimes() {
        val fonts = HudFonts.fallback()
        HtcWeatherAssets.clearCacheForTests()

        val state = HudTelemetryState(
            hourText = "10",
            minuteText = "24",
            gregorianDateText = "Thứ Sáu, 18/12/2026",
            lunarDateText = "10/11 Âm lịch",
            locationName = "Phường Tân An - Cần Thơ",
            currentTempC = 28,
            highTempC = 32,
            lowTempC = 24,
            weatherCode = 65,
            weatherConditionLabel = "Mưa to",
            weatherEffect = WeatherEffectType.HEAVY_RAIN,
            isDay = true,
            batteryPercent = 82,
            batteryTempC = 31.5f,
            ramUsedPercent = 58,
            storageUsedPercent = 44,
            customization = WidgetCustomizationConfig(showWeatherSection = true)
        )

        val w = 640
        val h = 260
        val failures = mutableListOf<String>()

        fun assertStaticAcrossTime(
            name: String,
            width: Int,
            height: Int,
            weatherZone: FloatArray,
            draw: (Canvas, Float, Boolean) -> Unit
        ) {
            draw(Canvas(Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)), 0f, false)

            val bmpT0 = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val bmpT1 = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            draw(Canvas(bmpT0), 0f, false)
            draw(Canvas(bmpT1), 1.8f, true)

            val diff = countDifferentPixels(bmpT0, bmpT1, 0f, 0f, 1f, 1f)
            if (diff > 0) {
                failures.add("$name differed across animTimeSec/includeWeatherEffects: diff=$diff first=${firstDifferentPixel(bmpT0, bmpT1, 0f, 0f, 1f, 1f)}")
            }
            val insideWeather = countNonTransparentPixels(
                bmpT0,
                weatherZone[0],
                weatherZone[1],
                weatherZone[2],
                weatherZone[3]
            )
            if (insideWeather <= 200) {
                failures.add("$name static weather zone appears empty: nonTransparent=$insideWeather")
            }
        }

        assertStaticAcrossTime("HUD", w, h, floatArrayOf(0.49f, 0.10f, 0.95f, 0.56f)) { c, t, fx ->
            HudWidgetRenderer.drawHud(c, w.toFloat(), h.toFloat(), state, fonts, animTimeSec = t, includeWeatherEffects = fx)
        }
        assertStaticAcrossTime("HEX", w, h, floatArrayOf(0.49f, 0.10f, 0.95f, 0.52f)) { c, t, fx ->
            HexHudWidgetRenderer.drawHud(c, w.toFloat(), h.toFloat(), state, fonts, animTimeSec = t, includeWeatherEffects = fx)
        }
        assertStaticAcrossTime("CAPSULE", w, h, floatArrayOf(0.49f, 0.10f, 0.95f, 0.52f)) { c, t, fx ->
            CapsuleHudWidgetRenderer.drawHud(c, w.toFloat(), h.toFloat(), state, fonts, animTimeSec = t, includeWeatherEffects = fx)
        }
        assertStaticAcrossTime("SPLIT", w, h, floatArrayOf(0.70f, 0.10f, 0.95f, 0.88f)) { c, t, fx ->
            SplitHudWidgetRenderer.drawHud(c, w.toFloat(), h.toFloat(), state, fonts, animTimeSec = t, includeWeatherEffects = fx)
        }
        assertStaticAcrossTime("SCURVE", w, h, floatArrayOf(0.60f, 0.24f, 0.95f, 0.58f)) { c, t, fx ->
            SCurveHudWidgetRenderer.drawHud(c, w.toFloat(), h.toFloat(), state, fonts, animTimeSec = t, includeWeatherEffects = fx)
        }
        assertStaticAcrossTime("BEVEL", w, h, floatArrayOf(0.55f, 0.14f, 0.95f, 0.60f)) { c, t, fx ->
            BevelHudWidgetRenderer.drawHud(c, w.toFloat(), h.toFloat(), state, fonts, animTimeSec = t, includeWeatherEffects = fx)
        }
        assertStaticAcrossTime("RINGGRID", w, h, floatArrayOf(0.43f, 0.12f, 0.58f, 0.44f)) { c, t, fx ->
            RingGridHudWidgetRenderer.drawHud(c, w.toFloat(), h.toFloat(), state, fonts, animTimeSec = t, includeWeatherEffects = fx)
        }
        assertStaticAcrossTime("HTC_FLIP", 640, 300, floatArrayOf(0.52f, 0.10f, 0.94f, 0.88f)) { c, t, _ ->
            PresetWidgetRenderer.drawPreset(c, 640f, 300f, state, WidgetPresetStyle.HTC_FLIP, fonts, animTimeSec = t)
        }

        assertTrue("Static weather renderer failures:\n${failures.joinToString("\n")}", failures.isEmpty())
    }

    private fun countNonTransparentPixels(
        bmp: Bitmap,
        x0Frac: Float,
        y0Frac: Float,
        x1Frac: Float,
        y1Frac: Float
    ): Int {
        val x0 = (bmp.width * x0Frac).toInt().coerceIn(0, bmp.width)
        val y0 = (bmp.height * y0Frac).toInt().coerceIn(0, bmp.height)
        val x1 = (bmp.width * x1Frac).toInt().coerceIn(0, bmp.width)
        val y1 = (bmp.height * y1Frac).toInt().coerceIn(0, bmp.height)
        var count = 0
        for (y in y0 until y1) {
            for (x in x0 until x1) {
                if (Color.alpha(bmp.getPixel(x, y)) > 0) count++
            }
        }
        return count
    }

    private fun countDifferentPixels(
        a: Bitmap,
        b: Bitmap,
        x0Frac: Float,
        y0Frac: Float,
        x1Frac: Float,
        y1Frac: Float
    ): Int {
        val x0 = (a.width * x0Frac).toInt().coerceIn(0, a.width)
        val y0 = (a.height * y0Frac).toInt().coerceIn(0, a.height)
        val x1 = (a.width * x1Frac).toInt().coerceIn(0, a.width)
        val y1 = (a.height * y1Frac).toInt().coerceIn(0, a.height)
        var count = 0
        for (y in y0 until y1) {
            for (x in x0 until x1) {
                if (a.getPixel(x, y) != b.getPixel(x, y)) count++
            }
        }
        return count
    }

    private fun firstDifferentPixel(
        a: Bitmap,
        b: Bitmap,
        x0Frac: Float,
        y0Frac: Float,
        x1Frac: Float,
        y1Frac: Float
    ): String {
        val x0 = (a.width * x0Frac).toInt().coerceIn(0, a.width)
        val y0 = (a.height * y0Frac).toInt().coerceIn(0, a.height)
        val x1 = (a.width * x1Frac).toInt().coerceIn(0, a.width)
        val y1 = (a.height * y1Frac).toInt().coerceIn(0, a.height)
        for (y in y0 until y1) {
            for (x in x0 until x1) {
                val pa = a.getPixel(x, y)
                val pb = b.getPixel(x, y)
                if (pa != pb) {
                    return "($x,$y) off=#${Integer.toHexString(pa)} on=#${Integer.toHexString(pb)}"
                }
            }
        }
        return "none"
    }
}


