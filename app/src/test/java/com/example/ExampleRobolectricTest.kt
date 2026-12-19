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
import java.util.concurrent.Executors
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
    fun defaultPreferences_disableWidgetAnimationAndUse60MinuteSyncInterval() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val settings = HudPreferencesRepository(context).getSettings()
        assertFalse(settings.customization.enableWidgetWeatherAnimation)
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
            offlineWeatherReader = { null },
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
    fun widgetRemoteViews_inflatesWithoutErrorAndHidesFlipperWhenAnimationDisabled() {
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
            lowTempC = 25,
            customization = WidgetCustomizationConfig(enableWidgetWeatherAnimation = false)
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

        val flipper = inflated.findViewById<View>(R.id.hud_weather_flipper)
        assertEquals(View.GONE, flipper.visibility)
        assertFalse(animDir.exists() && (animDir.listFiles()?.isNotEmpty() == true))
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
            weatherUpdatedAtMillis = 1_764_819_000_000L,
            customization = WidgetCustomizationConfig(enableWidgetWeatherAnimation = false)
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
            offlineWeatherReader = { null },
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
            offlineWeatherReader = { null },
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
    fun sameLocationCacheTakesPrecedenceOverHonorOffline_andHonorUsedOnlyWhenNoCache() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        HudPreferencesRepository.clearInMemoryCachesForTests()
        com.example.weather.WeatherFusionEngine.invalidateCoordinateCache()

        val now = System.currentTimeMillis()
        var honorReaderCalls = 0
        val honorOfflineBundle = FullWeatherBundle(
            currentTempC = 27,
            highTempC = 32,
            lowTempC = 23,
            weatherCode = 3,
            isDay = true,
            conditionLabel = "Nhiều mây",
            source = WeatherDataSource.HONOR_SYSTEM_WEATHER,
            sourceSummary = "Honor/Huawei (Ngoại tuyến)",
            latitude = 10.0452,
            longitude = 105.7469,
            validAtMillis = now - 30L * 60_000L,
            fetchedAtMillis = now
        )
        val failingOnlineWithHonorOfflineRepo = WeatherRepository(
            context = context,
            weatherProvider = object : WeatherProvider {
                override suspend fun fetchWeatherByCoordinates(
                    latitude: Double,
                    longitude: Double,
                    forceRefresh: Boolean
                ): FullWeatherBundle {
                    throw IllegalStateException("HTTP 503 from https://api.met.no/weatherapi/locationforecast/2.0/compact?lat=$latitude&lon=$longitude")
                }
            },
            reverseGeocoder = CoordinateReverseGeocoder { _, _ -> null },
            offlineWeatherReader = {
                honorReaderCalls++
                honorOfflineBundle
            },
            networkAvailabilityCheck = { true }
        )
        val repo = HudPreferencesRepository(
            context = context,
            weatherRepository = failingOnlineWithHonorOfflineRepo
        )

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
                source = WeatherDataSource.MET_NORWAY_PRIMARY,
                sourceSummary = "MET Norway",
                latitude = canTho.latitude,
                longitude = canTho.longitude,
                validAtMillis = cachedValidAt,
                fetchedAtMillis = cachedFetchedAt
            ),
            targetLatitude = canTho.latitude,
            targetLongitude = canTho.longitude
        )

        // Case A: Online fails AND same-coordinate cache exists -> must keep CACHED_OFFLINE, never call Honor offline
        val cachedFirstState = repo.buildCurrentHudState(
            forceWeatherRefresh = true,
            allowNetworkWeatherFetch = true,
            skipGpsCheck = true
        )
        assertEquals(31, cachedFirstState.currentTempC)
        assertEquals(WeatherDataSource.CACHED_OFFLINE, cachedFirstState.weatherSource)
        assertTrue(cachedFirstState.isWeatherStale)
        assertTrue(cachedFirstState.isWeatherFromCache)
        assertEquals(0, honorReaderCalls)
        val sanitizedErr = requireNotNull(cachedFirstState.weatherError)
        assertFalse(sanitizedErr.contains("10.0452"))
        assertFalse(sanitizedErr.contains("105.7469"))

        // Case B: Switch to another city without cache & online fails -> Honor offline used as last resort
        val vinhLong = CityOption("Vĩnh Long", "Vĩnh Long", "Việt Nam", 10.2537, 105.9722)
        repo.saveCity(vinhLong)
        val honorFallbackState = repo.buildCurrentHudState(
            forceWeatherRefresh = true,
            allowNetworkWeatherFetch = true,
            skipGpsCheck = true
        )
        assertEquals(1, honorReaderCalls)
        assertEquals(27, honorFallbackState.currentTempC)
        assertEquals(WeatherDataSource.HONOR_SYSTEM_WEATHER, honorFallbackState.weatherSource)
        assertFalse(honorFallbackState.isWeatherStale)
        assertFalse(honorFallbackState.isWeatherFromCache)
        assertNotNull(honorFallbackState.weatherError)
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
            offlineWeatherReader = { null },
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
            isDay = true,
            includeAnimationFrames = false
        )
        assertEquals(0, HtcWeatherAssets.getDecodeAttemptCountForTests())
        assertTrue(HtcWeatherAssets.getMainThreadDecodeSkipCountForTests() > 0)
        assertEquals(0, HtcWeatherAssets.cachedCountForTests())

        // 2. Background thread with includeAnimationFrames=false decodes only the 1 static weather icon
        val executor = Executors.newSingleThreadExecutor()
        try {
            executor.submit {
                HtcWeatherAssets.preloadForEffect(
                    context = context,
                    effect = WeatherEffectType.RAIN,
                    isDay = true,
                    includeAnimationFrames = false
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
                    isDay = true,
                    includeAnimationFrames = false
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
    fun widgetRenderers_confineWeatherOverlayToWeatherChamber_animationOnAndOff() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val fonts = HudFonts.fallback()
        HtcWeatherAssets.clearCacheForTests()

        val animatedState = HudTelemetryState(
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
            customization = WidgetCustomizationConfig(
                enableWidgetWeatherAnimation = true,
                showWeatherSection = true
            )
        )

        val w = 640
        val h = 260

        // 1. Animated ViewFlipper overlay bitmaps must be 100% transparent outside each weather chamber
        data class OverlayCheck(
            val name: String,
            val bmp: Bitmap,
            val forbiddenZones: List<FloatArray>,
            val weatherZone: FloatArray
        )
        val overlayChecks = listOf(
            OverlayCheck(
                name = "HUD",
                bmp = HudWidgetRenderer.renderAnimatedWeatherOverlayBitmap(context, animatedState, w, h, 0.45f),
                forbiddenZones = listOf(
                    floatArrayOf(0.04f, 0.12f, 0.42f, 0.54f), // clock tiles
                    floatArrayOf(0.05f, 0.72f, 0.95f, 0.92f)  // bottom gauges
                ),
                weatherZone = floatArrayOf(0.49f, 0.10f, 0.78f, 0.56f)
            ),
            OverlayCheck(
                name = "HEX",
                bmp = HexHudWidgetRenderer.renderAnimatedWeatherOverlayBitmap(context, animatedState, w, h, 0.45f),
                forbiddenZones = listOf(
                    floatArrayOf(0.04f, 0.10f, 0.38f, 0.52f), // clock
                    floatArrayOf(0.10f, 0.78f, 0.90f, 0.93f)  // bottom hex gauges
                ),
                weatherZone = floatArrayOf(0.49f, 0.10f, 0.80f, 0.48f)
            ),
            OverlayCheck(
                name = "CAPSULE",
                bmp = CapsuleHudWidgetRenderer.renderAnimatedWeatherOverlayBitmap(context, animatedState, w, h, 0.45f),
                forbiddenZones = listOf(
                    floatArrayOf(0.04f, 0.10f, 0.38f, 0.52f), // clock
                    floatArrayOf(0.08f, 0.78f, 0.92f, 0.93f)  // bottom capsule gauges
                ),
                weatherZone = floatArrayOf(0.49f, 0.10f, 0.80f, 0.52f)
            ),
            OverlayCheck(
                name = "SPLIT",
                bmp = SplitHudWidgetRenderer.renderAnimatedWeatherOverlayBitmap(context, animatedState, w, h, 0.45f),
                forbiddenZones = listOf(
                    floatArrayOf(0.04f, 0.10f, 0.28f, 0.90f), // left telemetry column
                    floatArrayOf(0.34f, 0.12f, 0.62f, 0.88f)  // center clock column
                ),
                weatherZone = floatArrayOf(0.70f, 0.10f, 0.95f, 0.88f)
            )
        )

        overlayChecks.forEach { check ->
            check.forbiddenZones.forEach { z ->
                val leaked = countNonTransparentPixels(check.bmp, z[0], z[1], z[2], z[3])
                assertEquals("${check.name} animated overlay leaked $leaked px outside weather chamber", 0, leaked)
            }
            val inside = countNonTransparentPixels(
                check.bmp,
                check.weatherZone[0],
                check.weatherZone[1],
                check.weatherZone[2],
                check.weatherZone[3]
            )
            assertTrue("${check.name} animated overlay must draw inside weather chamber", inside > 200)
        }

        // 2. Full drawHud/drawPreset: toggling weather effects ON vs OFF with identical weatherEffect & animTimeSec
        //    must produce 0 pixel changes over clock/date/gauge zones while updating the weather chamber.
        val failures = mutableListOf<String>()
        fun assertNoEffectLeak(
            name: String,
            width: Int,
            height: Int,
            forbiddenZones: List<FloatArray>,
            weatherZone: FloatArray,
            draw: (Canvas, HudTelemetryState, Boolean) -> Unit
        ) {
            // Warm up native Skia glyph/shadow caches once so first-call rasterization cannot mask real leaks
            draw(Canvas(Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)), animatedState, false)

            val bmpOff = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val bmpOff2 = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val bmpOn = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            draw(Canvas(bmpOff), animatedState, false)
            draw(Canvas(bmpOff2), animatedState, false)
            draw(Canvas(bmpOn), animatedState, true)

            forbiddenZones.forEachIndexed { idx, z ->
                val selfDiff = countDifferentPixels(bmpOff, bmpOff2, z[0], z[1], z[2], z[3])
                val diff = countDifferentPixels(bmpOff, bmpOn, z[0], z[1], z[2], z[3])
                if (diff > 0 || selfDiff > 0) {
                    val sample = firstDifferentPixel(bmpOff, bmpOn, z[0], z[1], z[2], z[3])
                    failures.add(
                        "$name zone#$idx (${z.joinToString(",")}) diffOffOn=$diff selfDiff=$selfDiff first=$sample"
                    )
                }
            }
            val weatherDiff = countDifferentPixels(
                bmpOff,
                bmpOn,
                weatherZone[0],
                weatherZone[1],
                weatherZone[2],
                weatherZone[3]
            )
            if (weatherDiff <= 100) {
                failures.add("$name weather chamber diff=$weatherDiff <= 100")
            }
        }

        assertNoEffectLeak(
            "HUD", w, h,
            listOf(floatArrayOf(0.04f, 0.12f, 0.42f, 0.54f), floatArrayOf(0.05f, 0.72f, 0.95f, 0.92f)),
            floatArrayOf(0.49f, 0.10f, 0.95f, 0.56f)
        ) { c, s, fx -> HudWidgetRenderer.drawHud(c, w.toFloat(), h.toFloat(), s, fonts, animTimeSec = 1.8f, includeWeatherEffects = fx) }

        assertNoEffectLeak(
            "HEX", w, h,
            listOf(floatArrayOf(0.04f, 0.10f, 0.38f, 0.52f), floatArrayOf(0.10f, 0.78f, 0.90f, 0.93f)),
            floatArrayOf(0.49f, 0.10f, 0.95f, 0.52f)
        ) { c, s, fx -> HexHudWidgetRenderer.drawHud(c, w.toFloat(), h.toFloat(), s, fonts, animTimeSec = 1.8f, includeWeatherEffects = fx) }

        assertNoEffectLeak(
            "CAPSULE", w, h,
            listOf(floatArrayOf(0.04f, 0.10f, 0.38f, 0.52f), floatArrayOf(0.08f, 0.78f, 0.92f, 0.93f)),
            floatArrayOf(0.49f, 0.10f, 0.95f, 0.52f)
        ) { c, s, fx -> CapsuleHudWidgetRenderer.drawHud(c, w.toFloat(), h.toFloat(), s, fonts, animTimeSec = 1.8f, includeWeatherEffects = fx) }

        assertNoEffectLeak(
            "SPLIT", w, h,
            listOf(floatArrayOf(0.04f, 0.10f, 0.28f, 0.90f), floatArrayOf(0.34f, 0.12f, 0.62f, 0.88f)),
            floatArrayOf(0.70f, 0.10f, 0.95f, 0.88f)
        ) { c, s, fx -> SplitHudWidgetRenderer.drawHud(c, w.toFloat(), h.toFloat(), s, fonts, animTimeSec = 1.8f, includeWeatherEffects = fx) }

        assertNoEffectLeak(
            "SCURVE", w, h,
            listOf(floatArrayOf(0.04f, 0.10f, 0.38f, 0.56f), floatArrayOf(0.05f, 0.72f, 0.95f, 0.94f)),
            floatArrayOf(0.60f, 0.24f, 0.95f, 0.58f)
        ) { c, s, fx -> SCurveHudWidgetRenderer.drawHud(c, w.toFloat(), h.toFloat(), s, fonts, animTimeSec = 1.8f, includeWeatherEffects = fx) }

        assertNoEffectLeak(
            "BEVEL", w, h,
            listOf(floatArrayOf(0.04f, 0.12f, 0.36f, 0.56f), floatArrayOf(0.05f, 0.74f, 0.95f, 0.94f)),
            floatArrayOf(0.55f, 0.14f, 0.95f, 0.60f)
        ) { c, s, fx -> BevelHudWidgetRenderer.drawHud(c, w.toFloat(), h.toFloat(), s, fonts, animTimeSec = 1.8f, includeWeatherEffects = fx) }

        assertNoEffectLeak(
            "RINGGRID", w, h,
            listOf(floatArrayOf(0.04f, 0.12f, 0.36f, 0.88f), floatArrayOf(0.64f, 0.10f, 0.95f, 0.90f)),
            floatArrayOf(0.43f, 0.12f, 0.58f, 0.44f)
        ) { c, s, fx -> RingGridHudWidgetRenderer.drawHud(c, w.toFloat(), h.toFloat(), s, fonts, animTimeSec = 1.8f, includeWeatherEffects = fx) }

        // 3. PresetWidgetRenderer (HTC_FLIP): animation OFF vs ON must leave clock cards & date clean
        val htcW = 640
        val htcH = 300
        val htcOffState = animatedState.copy(
            customization = animatedState.customization.copy(enableWidgetWeatherAnimation = false)
        )
        val htcOff = Bitmap.createBitmap(htcW, htcH, Bitmap.Config.ARGB_8888)
        val htcOn = Bitmap.createBitmap(htcW, htcH, Bitmap.Config.ARGB_8888)
        PresetWidgetRenderer.drawPreset(Canvas(htcOff), htcW.toFloat(), htcH.toFloat(), htcOffState, WidgetPresetStyle.HTC_FLIP, fonts, animTimeSec = 1.8f)
        PresetWidgetRenderer.drawPreset(Canvas(htcOn), htcW.toFloat(), htcH.toFloat(), animatedState, WidgetPresetStyle.HTC_FLIP, fonts, animTimeSec = 1.8f)
        val htcDiff0 = countDifferentPixels(htcOff, htcOn, 0.05f, 0.10f, 0.44f, 0.60f)
        val htcDiff1 = countDifferentPixels(htcOff, htcOn, 0.05f, 0.72f, 0.44f, 0.92f)
        val htcWeatherDiff = countDifferentPixels(htcOff, htcOn, 0.52f, 0.10f, 0.94f, 0.88f)
        if (htcDiff0 > 0) failures.add("HTC_FLIP zone#0 diff=$htcDiff0 first=${firstDifferentPixel(htcOff, htcOn, 0.05f, 0.10f, 0.44f, 0.60f)}")
        if (htcDiff1 > 0) failures.add("HTC_FLIP zone#1 diff=$htcDiff1 first=${firstDifferentPixel(htcOff, htcOn, 0.05f, 0.72f, 0.44f, 0.92f)}")
        if (htcWeatherDiff <= 100) failures.add("HTC_FLIP weather chamber diff=$htcWeatherDiff <= 100")

        assertTrue("Weather overlay isolation failures:\n${failures.joinToString("\n")}", failures.isEmpty())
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


