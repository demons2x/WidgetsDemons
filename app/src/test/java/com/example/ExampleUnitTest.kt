package com.example

import com.example.data.BigDataCloudAdminDto
import com.example.data.BigDataCloudLocalityInfoDto
import com.example.data.BigDataCloudReverseGeocodeDto
import com.example.data.HudPreferencesRepository
import com.example.data.MetNorwayForecastResponse
import com.example.data.MetNorwayInstantDetailsDto
import com.example.data.MetNorwayInstantDto
import com.example.data.MetNorwayNextHoursDto
import com.example.data.MetNorwayPeriodDetailsDto
import com.example.data.MetNorwayPropertiesDto
import com.example.data.MetNorwayStepDataDto
import com.example.data.MetNorwaySummaryDto
import com.example.data.MetNorwayTimeStepDto
import com.example.data.NominatimAddressDto
import com.example.data.NominatimPlaceDto
import com.example.data.WeatherServiceClient
import com.example.model.CityOption
import com.example.model.HudTelemetryMetrics
import com.example.model.WeatherDataSource
import com.example.model.WeatherEffectType
import com.example.model.WindSpeedUnit
import com.example.util.VietnameseLunarCalendar
import com.example.weather.OpenMeteoCurrentDto
import com.example.weather.OpenMeteoDailyDto
import com.example.weather.OpenMeteoForecastResponse
import com.example.weather.OpenMeteoHourlyDto
import com.example.weather.OpenMeteoWeatherClient
import com.example.weather.WeatherEngine
import com.example.widget.SystemHudWidgetProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class ExampleUnitTest {
    @Test
    fun lunarCalendar_dec4_2026_matchesReferenceDesign() {
        val cal = Calendar.getInstance(TimeZone.getTimeZone("Asia/Ho_Chi_Minh")).apply {
            set(2026, Calendar.DECEMBER, 4, 10, 33, 0)
        }
        assertEquals("Thứ Sáu, 4 tháng 12", VietnameseLunarCalendar.formatGregorianVietnamese(cal))
        val lunar = VietnameseLunarCalendar.convertSolarToLunar(4, 12, 2026)
        assertEquals(26, lunar.day)
        assertEquals(10, lunar.month)
        assertEquals(2026, lunar.year)
        assertEquals(false, lunar.isLeap)
        assertEquals("Âm lịch 26 tháng 10", VietnameseLunarCalendar.formatLunarVietnamese(cal))
    }

    @Test
    fun weatherEffectMapping_supportsAll10StatesAndDayNight() {
        assertEquals(WeatherEffectType.CLEAR_SKY, WeatherEffectType.fromWmoCode(0, isDay = true))
        assertEquals(WeatherEffectType.NIGHT_SKY, WeatherEffectType.fromWmoCode(0, isDay = false))
        assertEquals(WeatherEffectType.PARTLY_CLOUDY, WeatherEffectType.fromWmoCode(2, isDay = true))
        assertEquals(WeatherEffectType.CLOUDY, WeatherEffectType.fromWmoCode(3, isDay = true))
        assertEquals(WeatherEffectType.FOG, WeatherEffectType.fromWmoCode(45, isDay = true))
        assertEquals(WeatherEffectType.DRIZZLE, WeatherEffectType.fromWmoCode(53, isDay = true))
        assertEquals(WeatherEffectType.RAIN, WeatherEffectType.fromWmoCode(61, isDay = true))
        assertEquals(WeatherEffectType.HEAVY_RAIN, WeatherEffectType.fromWmoCode(65, isDay = true))
        assertEquals(WeatherEffectType.SNOW, WeatherEffectType.fromWmoCode(73, isDay = false))
        assertEquals(WeatherEffectType.THUNDERSTORM, WeatherEffectType.fromWmoCode(95, isDay = false))
        assertEquals(10, WeatherEffectType.entries.size)
    }

    @Test
    fun metNorwayParser_extractsCurrentSymbolAnd24HourExtremes() {
        val nowCal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            set(2026, Calendar.DECEMBER, 9, 6, 15, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val response = MetNorwayForecastResponse(
            properties = MetNorwayPropertiesDto(
                timeseries = listOf(
                    MetNorwayTimeStepDto(
                        time = "2026-12-09T05:00:00Z",
                        data = MetNorwayStepDataDto(
                            instant = MetNorwayInstantDto(MetNorwayInstantDetailsDto(airTemperature = 27.1)),
                            next1Hours = MetNorwayNextHoursDto(summary = MetNorwaySummaryDto("cloudy"))
                        )
                    ),
                    MetNorwayTimeStepDto(
                        time = "2026-12-09T06:00:00Z",
                        data = MetNorwayStepDataDto(
                            instant = MetNorwayInstantDto(MetNorwayInstantDetailsDto(airTemperature = 29.6)),
                            next1Hours = MetNorwayNextHoursDto(summary = MetNorwaySummaryDto("heavyrainshowers_day")),
                            next6Hours = MetNorwayNextHoursDto(
                                summary = MetNorwaySummaryDto("rain_day"),
                                details = MetNorwayPeriodDetailsDto(airTemperatureMax = 33.4, airTemperatureMin = 24.8)
                            )
                        )
                    ),
                    MetNorwayTimeStepDto(
                        time = "2026-12-09T07:00:00Z",
                        data = MetNorwayStepDataDto(
                            instant = MetNorwayInstantDto(MetNorwayInstantDetailsDto(airTemperature = 31.2)),
                            next1Hours = MetNorwayNextHoursDto(summary = MetNorwaySummaryDto("rain"))
                        )
                    )
                )
            )
        )

        val parsed = WeatherServiceClient.parseMetNorwayForecast(
            response = response,
            nowMillis = nowCal.timeInMillis,
            fallbackHourOfDay = 13
        )

        assertEquals(30, parsed.currentTempC)
        assertEquals(33, parsed.highTempC)
        assertEquals(25, parsed.lowTempC)
        assertEquals(65, parsed.weatherCode)
        assertTrue(parsed.isDay)
        assertEquals("Mưa lớn", parsed.conditionLabel)
    }

    @Test
    fun metNorwaySymbolMapping_handlesDayNightAndThunderstorm() {
        assertFalse(WeatherServiceClient.resolveIsDayFromSymbol("clearsky_night", fallbackHourOfDay = 12))
        assertTrue(WeatherServiceClient.resolveIsDayFromSymbol("fair_day", fallbackHourOfDay = 22))
        assertFalse(WeatherServiceClient.resolveIsDayFromSymbol("cloudy", fallbackHourOfDay = 22))
        assertEquals(95, WeatherServiceClient.mapMetSymbolToWmoCode("heavyrainandthunder"))
        assertEquals("Giông bão", WeatherServiceClient.mapMetSymbolToVietnamese("rainshowersandthunder_night", false))
        assertEquals("Trời đêm", WeatherServiceClient.mapMetSymbolToVietnamese("clearsky_night", false))
    }

    @Test
    fun batteryGradient_transitionsGreenToYellowToRed() {
        val c100 = HudTelemetryMetrics.resolveBatteryColorArgb(100)
        val c50 = HudTelemetryMetrics.resolveBatteryColorArgb(50)
        val c1 = HudTelemetryMetrics.resolveBatteryColorArgb(1)
        val c75 = HudTelemetryMetrics.resolveBatteryColorArgb(75)
        val c25 = HudTelemetryMetrics.resolveBatteryColorArgb(25)

        // 100% is green-dominant, 50% is yellow (high R & G), 1% is red-dominant
        assertTrue(((c100 ushr 8) and 0xFF) > (c100 and 0xFF))
        assertTrue(((c100 ushr 8) and 0xFF) > ((c100 ushr 16) and 0xFF))
        assertTrue(((c50 ushr 16) and 0xFF) >= 240 && ((c50 ushr 8) and 0xFF) >= 190)
        assertTrue(((c1 ushr 16) and 0xFF) > ((c1 ushr 8) and 0xFF) * 2)

        // Intermediate points progress smoothly in red/green channels
        assertTrue(((c75 ushr 16) and 0xFF) > ((c100 ushr 16) and 0xFF))
        assertTrue(((c25 ushr 8) and 0xFF) < ((c50 ushr 8) and 0xFF))
    }

    @Test
    fun temperatureMetrics_handleGradientAndThermalStatuses() {
        assertEquals("Mát", HudTelemetryMetrics.resolveTemperatureStatusLabel(31.9f))
        assertEquals("Mát", HudTelemetryMetrics.resolveTemperatureStatusLabel(28.0f))
        assertEquals("Ấm", HudTelemetryMetrics.resolveTemperatureStatusLabel(32.0f))
        assertEquals("Ấm", HudTelemetryMetrics.resolveTemperatureStatusLabel(39.9f))
        assertEquals("Nóng", HudTelemetryMetrics.resolveTemperatureStatusLabel(40.0f))
        assertEquals("Nóng", HudTelemetryMetrics.resolveTemperatureStatusLabel(43.5f))

        val cool = HudTelemetryMetrics.resolveTemperatureColorArgb(30.0f)
        val coolEdge = HudTelemetryMetrics.resolveTemperatureColorArgb(31.9f)
        val warmMid = HudTelemetryMetrics.resolveTemperatureColorArgb(36.0f)
        val hot = HudTelemetryMetrics.resolveTemperatureColorArgb(40.0f)

        // Below 32°C stays deepest blue
        assertEquals(cool, coolEdge)
        assertTrue((cool and 0xFF) > ((cool ushr 16) and 0xFF) * 4)
        // 36°C reaches yellow
        assertTrue(((warmMid ushr 16) and 0xFF) >= 240 && ((warmMid ushr 8) and 0xFF) >= 190)
        // >= 40°C reaches red
        assertTrue(((hot ushr 16) and 0xFF) >= 250 && (hot and 0xFF) <= 60)
    }

    @Test
    fun capacityRatioFormatting_matchesCompactUsedOverTotalG() {
        assertEquals("9/16G", HudTelemetryMetrics.formatCapacityRatio(9.0f, 16.0f))
        assertEquals("8.5/16G", HudTelemetryMetrics.formatCapacityRatio(8.5f, 16.0f))
        assertEquals("42.3/128G", HudTelemetryMetrics.formatCapacityRatio(42.3f, 128.0f))
        assertEquals("42.3/64G", HudTelemetryMetrics.formatCapacityRatio(42.3f, 64.0f))
        assertEquals("--/--G", HudTelemetryMetrics.formatCapacityRatio(0f, 0f))
    }

    @Test
    fun locationCandidateSelection_prefersFreshCityOverOldHighAccuracyFix() {
        val now = 1_700_000_000_000L
        val staleCanThoGps = HudPreferencesRepository.LocationFixCandidate(
            latitude = 10.0452,
            longitude = 105.7469,
            timeMillis = now - 90 * 60_000L, // 90 mins old
            accuracyMeters = 5f
        )
        val freshSocTrangNetwork = HudPreferencesRepository.LocationFixCandidate(
            latitude = 9.6025,
            longitude = 105.9739,
            timeMillis = now - 15_000L, // 15s old
            accuracyMeters = 260f
        )

        val picked = HudPreferencesRepository.selectFreshestCandidate(
            candidates = listOf(staleCanThoGps, freshSocTrangNetwork),
            nowMillis = now
        )
        assertNotNull(picked)
        assertEquals(9.6025, picked!!.latitude, 0.0001)
        assertEquals(105.9739, picked.longitude, 0.0001)

        // When both are recent (within 2 mins), higher accuracy wins
        val freshSocTrangGps = freshSocTrangNetwork.copy(
            timeMillis = now - 40_000L,
            accuracyMeters = 12f
        )
        val pickedNearTie = HudPreferencesRepository.selectFreshestCandidate(
            candidates = listOf(freshSocTrangNetwork, freshSocTrangGps),
            nowMillis = now
        )
        assertEquals(12f, pickedNearTie!!.accuracyMeters, 0.01f)

        // Reject invalid coordinates, NaN, out-of-range, future timestamps, and fixes older than 2 hours
        assertFalse(HudPreferencesRepository.isValidCoordinateValues(0.0, 0.0))
        assertFalse(HudPreferencesRepository.isValidCoordinateValues(Double.NaN, 105.7))
        assertFalse(HudPreferencesRepository.isValidCoordinateValues(95.0, 105.7))
        assertFalse(HudPreferencesRepository.isValidCoordinateValues(10.0, 190.0))
        assertTrue(HudPreferencesRepository.isValidCoordinateValues(10.0452, 105.7469))

        val rejectedAll = HudPreferencesRepository.selectFreshestCandidate(
            candidates = listOf(
                HudPreferencesRepository.LocationFixCandidate(0.0, 0.0, now - 5_000L, 5f),
                HudPreferencesRepository.LocationFixCandidate(Double.NaN, 105.7, now - 5_000L, 5f),
                HudPreferencesRepository.LocationFixCandidate(10.0452, 105.7469, now + 300_000L, 5f), // future
                HudPreferencesRepository.LocationFixCandidate(10.0452, 105.7469, now - 3L * 60L * 60_000L, 5f) // > 2h stale
            ),
            nowMillis = now
        )
        assertNull(rejectedAll)
    }

    @Test
    fun reverseGeocodingNameExtraction_normalizesVietnameseCities() {
        // Provincial city with ward name
        assertEquals(
            "Phường 1 - Thành phố Sóc Trăng",
            WeatherServiceClient.extractBigDataCloudCityName(
                BigDataCloudReverseGeocodeDto(
                    city = "Thành phố Sóc Trăng",
                    principalSubdivision = "Tỉnh Sóc Trăng",
                    locality = "Phường 1",
                    countryName = "Việt Nam"
                )
            )
        )
        // Rural commune falls back to province principalSubdivision
        assertEquals(
            "Xã Đại Tâm - Tỉnh Sóc Trăng",
            WeatherServiceClient.extractBigDataCloudCityName(
                BigDataCloudReverseGeocodeDto(
                    city = "Huyện Mỹ Xuyên",
                    principalSubdivision = "Tỉnh Sóc Trăng",
                    locality = "Xã Đại Tâm",
                    countryName = "Việt Nam"
                )
            )
        )
        // Centrally-governed city includes ward + full city label (e.g. Phường Tân An - Thành phố Cần Thơ)
        assertEquals(
            "Phường Tân An - Thành phố Cần Thơ",
            WeatherServiceClient.extractBigDataCloudCityName(
                BigDataCloudReverseGeocodeDto(
                    city = "Quận Ninh Kiều",
                    principalSubdivision = "Thành phố Cần Thơ",
                    locality = "Phường Tân An",
                    countryName = "Việt Nam"
                )
            )
        )
        // Ho Chi Minh City normalization with ward
        assertEquals(
            "Phường Bến Nghé - TP. Hồ Chí Minh",
            WeatherServiceClient.extractBigDataCloudCityName(
                BigDataCloudReverseGeocodeDto(
                    city = "Quận 1",
                    principalSubdivision = "Thành phố Hồ Chí Minh",
                    locality = "Phường Bến Nghé",
                    countryName = "Việt Nam"
                )
            )
        )
        // Admin level fallback when city & principalSubdivision are missing
        assertEquals(
            "Phường Hàng Trống - Thành phố Hà Nội",
            WeatherServiceClient.extractBigDataCloudCityName(
                BigDataCloudReverseGeocodeDto(
                    locality = "Phường Hàng Trống",
                    localityInfo = BigDataCloudLocalityInfoDto(
                        administrative = listOf(
                            BigDataCloudAdminDto(name = "Quận Hoàn Kiếm", adminLevel = 6),
                            BigDataCloudAdminDto(name = "Thành phố Hà Nội", adminLevel = 4)
                        )
                    )
                )
            )
        )
        // Nominatim reverse geocoding extraction picks ward over district/suburb noise
        assertEquals(
            "Phường Tân An - Thành phố Cần Thơ",
            WeatherServiceClient.extractNominatimPlaceName(
                NominatimPlaceDto(
                    lat = "10.0342",
                    lon = "105.7875",
                    displayName = "Phường Tân An, Quận Ninh Kiều, Thành phố Cần Thơ, Việt Nam",
                    address = NominatimAddressDto(
                        quarter = "Phường Tân An",
                        suburb = "Quận Ninh Kiều",
                        city = "Thành phố Cần Thơ",
                        country = "Việt Nam"
                    )
                )
            )
        )
        // Detailed selector prefers ward+city over coarse city or district+city
        assertEquals(
            "Phường Tân An - Thành phố Cần Thơ",
            WeatherServiceClient.pickMoreDetailedLocationName(
                primary = "Phường Tân An - Thành phố Cần Thơ",
                secondary = "Quận Ninh Kiều - Thành phố Cần Thơ"
            )
        )
        assertTrue(WeatherServiceClient.isDistrictLevelName("Quận Ninh Kiều"))
        assertTrue(WeatherServiceClient.isDistrictLevelName("Huyện Mỹ Xuyên"))
        assertFalse(WeatherServiceClient.isDistrictLevelName("Thành phố Cần Thơ"))
        assertEquals(
            "TP. Hồ Chí Minh",
            WeatherServiceClient.cleanVietnamesePlaceName("Thành phố Hồ Chí Minh")
        )
        assertEquals(
            "Soc Trang",
            WeatherServiceClient.cleanVietnamesePlaceName("Soc Trang Province")
        )
        assertEquals(
            "Can Tho",
            WeatherServiceClient.cleanVietnamesePlaceName("Can Tho City")
        )
    }

    @Test
    fun widgetAspectRatio_usesExactOptionSizesAndProtects5x2Bounds() {
        // Portrait picks smaller-width SizeF; landscape picks wider SizeF
        val honor5x2Sizes = listOf(352f to 176f, 520f to 180f)
        val portraitAspect = SystemHudWidgetProvider.resolveWidgetAspectRatio(
            sizesDp = honor5x2Sizes,
            minWidthDp = 340,
            maxHeightDp = 180,
            maxWidthDp = 520,
            minHeightDp = 115,
            isLandscape = false
        )
        assertEquals(2.0f, portraitAspect, 0.01f)

        val landscapeAspect = SystemHudWidgetProvider.resolveWidgetAspectRatio(
            sizesDp = honor5x2Sizes,
            minWidthDp = 340,
            maxHeightDp = 180,
            maxWidthDp = 520,
            minHeightDp = 115,
            isLandscape = true
        )
        assertEquals(2.888f, landscapeAspect, 0.01f)

        // Clamped safely to 1.55f..2.95f when host sizes are unusually tall or narrow
        val tallAspect = SystemHudWidgetProvider.resolveWidgetAspectRatio(
            sizesDp = listOf(320f to 240f),
            minWidthDp = 320,
            maxHeightDp = 240,
            maxWidthDp = 320,
            minHeightDp = 240,
            isLandscape = false
        )
        assertEquals(1.55f, tallAspect, 0.01f)
    }

    @Test
    fun openMeteoParser_extractsCurrentHourlyAndDailyForecast() {
        val response = OpenMeteoForecastResponse(
            latitude = 10.0452,
            longitude = 105.7469,
            timezone = "Asia/Ho_Chi_Minh",
            current = OpenMeteoCurrentDto(
                time = "2026-12-11T14:00",
                temperature2m = 31.6,
                apparentTemperature = 35.2,
                relativeHumidity2m = 74,
                precipitation = 0.4,
                weatherCode = 61,
                isDay = 1,
                surfacePressure = 1009.8,
                windSpeed10m = 14.4,
                windDirection10m = 135,
                uvIndex = 6.5
            ),
            hourly = OpenMeteoHourlyDto(
                time = listOf("2026-12-11T13:00", "2026-12-11T14:00", "2026-12-11T15:00"),
                temperature2m = listOf(30.0, 31.6, 30.8),
                apparentTemperature = listOf(33.5, 35.2, 34.0),
                relativeHumidity2m = listOf(78, 74, 76),
                precipitationProbability = listOf(20, 65, 50),
                precipitation = listOf(0.0, 0.4, 0.2),
                weatherCode = listOf(2, 61, 80),
                windSpeed10m = listOf(11.0, 14.4, 12.5),
                uvIndex = listOf(7.0, 6.5, 4.2),
                isDay = listOf(1, 1, 1)
            ),
            daily = OpenMeteoDailyDto(
                time = listOf("2026-12-11", "2026-12-12"),
                weatherCode = listOf(61, 2),
                temperature2mMax = listOf(33.2, 34.0),
                temperature2mMin = listOf(24.1, 23.8),
                sunrise = listOf("2026-12-11T06:04", "2026-12-12T06:05"),
                sunset = listOf("2026-12-11T17:38", "2026-12-12T17:39"),
                uvIndexMax = listOf(8.2, 9.0),
                precipitationProbabilityMax = listOf(70, 20),
                precipitationSum = listOf(4.6, 0.0),
                windSpeedMaxKmh = listOf(18.5, 14.0)
            )
        )

        val bundle = OpenMeteoWeatherClient.parseOpenMeteoResponse(response, nowMillis = 123456789L)
        assertEquals(32, bundle.currentTempC)
        assertEquals(35.2f, bundle.apparentTempC!!, 0.01f)
        assertEquals(33, bundle.highTempC)
        assertEquals(24, bundle.lowTempC)
        assertEquals(74, bundle.humidityPercent)
        assertEquals(14.4f, bundle.windSpeedKmh!!, 0.01f)
        assertEquals(135, bundle.windDirectionDeg)
        assertEquals(1009.8f, bundle.surfacePressureHpa!!, 0.1f)
        assertEquals(65, bundle.precipitationProbPercent)
        assertEquals("06:04", bundle.sunriseLabel)
        assertEquals("17:38", bundle.sunsetLabel)
        assertEquals("Mưa nhẹ", bundle.conditionLabel)
        assertEquals(WeatherDataSource.OPEN_METEO_FALLBACK, bundle.source)
        assertEquals(2, bundle.hourly.size)
        assertEquals("14:00", bundle.hourly.first().hourLabel)
        assertEquals(2, bundle.daily.size)
        assertEquals("Hôm nay", bundle.daily.first().dayLabel)

        // Verify Moshi serialization round-trip
        val json = WeatherEngine.serializeBundle(bundle)
        assertTrue(json.isNotBlank())
        val restored = WeatherEngine.deserializeBundle(json)
        assertNotNull(restored)
        assertEquals(bundle.currentTempC, restored!!.currentTempC)
        assertEquals(bundle.hourly.size, restored.hourly.size)
        assertEquals(bundle.daily.size, restored.daily.size)
    }

    @Test
    fun windUnitsAndWeatherHelpers_formatAccurately() {
        assertEquals("36.0 km/h", WindSpeedUnit.KMH.formatFromKmh(36f))
        assertEquals("10.0 m/s", WindSpeedUnit.MS.formatFromKmh(36f))
        assertEquals("22.4 mph", WindSpeedUnit.MPH.formatFromKmh(36f))
        assertEquals("--", WindSpeedUnit.KMH.formatFromKmh(null))

        assertEquals("Bắc (0°)", HudTelemetryMetrics.formatWindDirection(0))
        assertEquals("Đông Nam (135°)", HudTelemetryMetrics.formatWindDirection(135))
        assertEquals("Thấp", HudTelemetryMetrics.formatUvCategory(2.0f))
        assertEquals("Cao", HudTelemetryMetrics.formatUvCategory(7.2f))
        assertEquals("Nguy hại", HudTelemetryMetrics.formatUvCategory(11.5f))

        val cities = listOf(
            CityOption("Cần Thơ", "Cần Thơ", "Việt Nam", 10.0452, 105.7469),
            CityOption("Đà Lạt", "Lâm Đồng", "Việt Nam", 11.9404, 108.4583)
        )
        val restoredCities = WeatherEngine.deserializeCities(WeatherEngine.serializeCities(cities))
        assertEquals(2, restoredCities.size)
        assertEquals("Đà Lạt", restoredCities[1].name)
    }

    @Test
    fun widgetPresets_includeAll12StylesAndProviderMappings() {
        val presets = com.example.model.WidgetPresetStyle.entries
        assertEquals(12, presets.size)
        assertTrue(presets.contains(com.example.model.WidgetPresetStyle.COMBO_5X2))
        assertTrue(presets.contains(com.example.model.WidgetPresetStyle.HTC_FLIP))
        assertTrue(presets.contains(com.example.model.WidgetPresetStyle.HEX_GLASS_5X2))
        assertTrue(presets.contains(com.example.model.WidgetPresetStyle.CAPSULE_GLASS_5X2))
        assertTrue(presets.contains(com.example.model.WidgetPresetStyle.SPLIT_GLASS_5X2))
        assertTrue(presets.contains(com.example.model.WidgetPresetStyle.S_CURVE_GLASS_5X2))
        assertTrue(presets.contains(com.example.model.WidgetPresetStyle.RING_GRID_GLASS_5X2))
        assertTrue(presets.contains(com.example.model.WidgetPresetStyle.BEVEL_GLASS_5X2))
        assertTrue(presets.contains(com.example.model.WidgetPresetStyle.CIRCUIT_ARCH_GLASS_5X2))
        assertTrue(presets.contains(com.example.model.WidgetPresetStyle.TRIPLE_ORB_GLASS_5X2))
        assertTrue(presets.contains(com.example.model.WidgetPresetStyle.BENTO_GLASS_5X2))
        assertTrue(presets.contains(com.example.model.WidgetPresetStyle.PANEL_PILL_GLASS_5X2))
        assertEquals(
            com.example.widget.SystemHudWidgetProvider::class.java,
            com.example.widget.WidgetCoordinator.providerClassFor(com.example.model.WidgetPresetStyle.COMBO_5X2)
        )
        assertEquals(
            com.example.widget.HtcFlipWidgetProvider::class.java,
            com.example.widget.WidgetCoordinator.providerClassFor(com.example.model.WidgetPresetStyle.HTC_FLIP)
        )
        assertEquals(
            com.example.widget.HexHudWidgetProvider::class.java,
            com.example.widget.WidgetCoordinator.providerClassFor(com.example.model.WidgetPresetStyle.HEX_GLASS_5X2)
        )
        assertEquals(
            com.example.widget.CapsuleHudWidgetProvider::class.java,
            com.example.widget.WidgetCoordinator.providerClassFor(com.example.model.WidgetPresetStyle.CAPSULE_GLASS_5X2)
        )
        assertEquals(
            com.example.widget.SplitHudWidgetProvider::class.java,
            com.example.widget.WidgetCoordinator.providerClassFor(com.example.model.WidgetPresetStyle.SPLIT_GLASS_5X2)
        )
        assertEquals(
            com.example.widget.SCurveHudWidgetProvider::class.java,
            com.example.widget.WidgetCoordinator.providerClassFor(com.example.model.WidgetPresetStyle.S_CURVE_GLASS_5X2)
        )
        assertEquals(
            com.example.widget.RingGridHudWidgetProvider::class.java,
            com.example.widget.WidgetCoordinator.providerClassFor(com.example.model.WidgetPresetStyle.RING_GRID_GLASS_5X2)
        )
        assertEquals(
            com.example.widget.BevelHudWidgetProvider::class.java,
            com.example.widget.WidgetCoordinator.providerClassFor(com.example.model.WidgetPresetStyle.BEVEL_GLASS_5X2)
        )
        assertEquals(
            com.example.widget.CircuitArchHudWidgetProvider::class.java,
            com.example.widget.WidgetCoordinator.providerClassFor(com.example.model.WidgetPresetStyle.CIRCUIT_ARCH_GLASS_5X2)
        )
        assertEquals(
            com.example.widget.OrbGlassHudWidgetProvider::class.java,
            com.example.widget.WidgetCoordinator.providerClassFor(com.example.model.WidgetPresetStyle.TRIPLE_ORB_GLASS_5X2)
        )
        assertEquals(
            com.example.widget.BentoHudWidgetProvider::class.java,
            com.example.widget.WidgetCoordinator.providerClassFor(com.example.model.WidgetPresetStyle.BENTO_GLASS_5X2)
        )
        assertEquals(
            com.example.widget.PanelPillHudWidgetProvider::class.java,
            com.example.widget.WidgetCoordinator.providerClassFor(com.example.model.WidgetPresetStyle.PANEL_PILL_GLASS_5X2)
        )
    }

    @Test
    fun themeModes_onlyExposeDarkAndLight() {
        val modes = com.example.model.AppThemeMode.entries
        assertEquals(2, modes.size)
        assertEquals(
            listOf(com.example.model.AppThemeMode.DARK, com.example.model.AppThemeMode.LIGHT),
            modes
        )
    }

    @Test
    fun metNorwayBundle_extractsHumidityWindPressureHourlyAndDaily() {
        val nowCal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            set(2026, Calendar.DECEMBER, 12, 6, 15, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val response = MetNorwayForecastResponse(
            properties = MetNorwayPropertiesDto(
                timeseries = listOf(
                    MetNorwayTimeStepDto(
                        time = "2026-12-12T06:00:00Z",
                        data = MetNorwayStepDataDto(
                            instant = MetNorwayInstantDto(
                                MetNorwayInstantDetailsDto(
                                    airTemperature = 29.4,
                                    relativeHumidity = 78.2,
                                    windSpeed = 4.0,
                                    windFromDirection = 135.0,
                                    airPressureAtSeaLevel = 1011.2
                                )
                            ),
                            next1Hours = MetNorwayNextHoursDto(
                                summary = MetNorwaySummaryDto("partlycloudy_day"),
                                details = MetNorwayPeriodDetailsDto(precipitationAmount = 0.0)
                            ),
                            next6Hours = MetNorwayNextHoursDto(
                                summary = MetNorwaySummaryDto("rain_day"),
                                details = MetNorwayPeriodDetailsDto(airTemperatureMax = 33.0, airTemperatureMin = 24.5)
                            )
                        )
                    ),
                    MetNorwayTimeStepDto(
                        time = "2026-12-13T06:00:00Z",
                        data = MetNorwayStepDataDto(
                            instant = MetNorwayInstantDto(
                                MetNorwayInstantDetailsDto(
                                    airTemperature = 30.8,
                                    relativeHumidity = 72.0,
                                    windSpeed = 5.0,
                                    windFromDirection = 90.0,
                                    airPressureAtSeaLevel = 1010.0
                                )
                            ),
                            next1Hours = MetNorwayNextHoursDto(
                                summary = MetNorwaySummaryDto("lightrain_day"),
                                details = MetNorwayPeriodDetailsDto(precipitationAmount = 0.6)
                            )
                        )
                    )
                )
            )
        )

        val bundle = WeatherServiceClient.parseMetNorwayBundle(
            response = response,
            nowMillis = nowCal.timeInMillis,
            fallbackHourOfDay = 13,
            displayTimeZone = TimeZone.getTimeZone("Asia/Ho_Chi_Minh")
        )
        assertEquals(29, bundle.currentTempC)
        assertEquals(78, bundle.humidityPercent)
        assertEquals(14.4f, bundle.windSpeedKmh!!, 0.1f)
        assertEquals(135, bundle.windDirectionDeg)
        assertEquals(1011.2f, bundle.surfacePressureHpa!!, 0.1f)
        assertEquals(WeatherDataSource.MET_NORWAY_PRIMARY, bundle.source)
        assertEquals(2, bundle.hourly.size)
        assertEquals("13:00", bundle.hourly.first().hourLabel)
        assertEquals(2, bundle.daily.size)
        assertEquals("Hôm nay", bundle.daily.first().dayLabel)
    }

    @Test
    fun honorSystemWeatherParser_mapsTotemWeatherColumnsAndUnits() {
        val parsed = com.example.weather.HonorSystemWeatherReader.parseTotemWeatherRow(
            columns = mapOf(
                "current_temperature" to "28.4°C",
                "high_temp" to "33",
                "low_temp" to "24",
                "humidity" to "81%",
                "wind_speed" to "11.5",
                "weather_desc" to "Mưa nhẹ",
                "is_day" to "1"
            ),
            isDayFallback = false,
            nowMillis = 987654321L
        )
        assertNotNull(parsed)
        assertEquals(28, parsed!!.currentTempC)
        assertEquals(33, parsed.highTempC)
        assertEquals(24, parsed.lowTempC)
        assertEquals(81, parsed.humidityPercent)
        assertEquals(11.5f, parsed.windSpeedKmh!!, 0.01f)
        assertEquals(53, parsed.weatherCode)
        assertTrue(parsed.isDay)
        assertEquals("Mưa phùn", parsed.conditionLabel)
        assertEquals(WeatherDataSource.HONOR_SYSTEM_WEATHER, parsed.source)

        // Verify tenths / Fahrenheit fallback conversion
        val fahrenheitRow = com.example.weather.HonorSystemWeatherReader.parseTotemWeatherRow(
            columns = mapOf(
                "temperature" to "86",
                "temp_unit" to "F",
                "weather_icon" to "0",
                "is_day" to "0"
            )
        )
        assertNotNull(fahrenheitRow)
        assertEquals(30, fahrenheitRow!!.currentTempC)
        assertFalse(fahrenheitRow.isDay)
        assertEquals("Trời đêm", fahrenheitRow.conditionLabel)
    }

    @Test
    fun widgetWeatherAnimator_uses12SmoothFramesUnder7MbAndPreservesIconResolution() {
        assertEquals(12, com.example.widget.WidgetWeatherAnimator.FRAME_COUNT)
        val res1080p = com.example.widget.WidgetWeatherAnimator.resolveFrameResolutionForMetrics(
            screenWidthPixels = 1080,
            screenHeightPixels = 2400,
            targetAspect = 2.45f
        )
        val decodedBytes = com.example.widget.WidgetWeatherAnimator.estimateDecodedMemoryBytes(
            resolution = res1080p,
            frameCount = com.example.widget.WidgetWeatherAnimator.FRAME_COUNT
        )
        assertTrue(decodedBytes <= com.example.widget.WidgetWeatherAnimator.MAX_DECODED_ANIM_BYTES)
        // Keeps crisp icon resolution (>= 195px tall for 1080p screens)
        assertTrue(res1080p.height >= 195)
        // Weather icon stays at full native resolution (inSampleSize = 1), backdrop sheets downsampled 2x
        assertEquals(1, com.example.weather.HtcWeatherAssets.sampleSizeForSprite(R.drawable.wx3d_icon_clear_day))
        assertEquals(2, com.example.weather.HtcWeatherAssets.sampleSizeForSprite(R.drawable.fx_clouds_00))
    }

    @Test
    fun clockRedrawGuard_blocksDuplicateRedrawsWithinSameMinute() {
        val minuteBaseMs = 28_000_000L * 60_000L
        val lastEpoch = com.example.widget.ClockRedrawGuard.epochMinute(minuteBaseMs + 100L)

        // Duplicate tick within the exact same minute is blocked once rendered
        assertTrue(
            com.example.widget.ClockRedrawGuard.shouldSkipClockTick(
                lastRenderedEpochMinute = lastEpoch,
                nowMillis = minuteBaseMs + 35_000L,
                hasRenderedOnce = true,
                forceRender = false
            )
        )
        // Explicit forced render is never blocked
        assertFalse(
            com.example.widget.ClockRedrawGuard.shouldSkipClockTick(
                lastRenderedEpochMinute = lastEpoch,
                nowMillis = minuteBaseMs + 35_000L,
                hasRenderedOnce = true,
                forceRender = true
            )
        )
        // Next minute tick is allowed
        assertFalse(
            com.example.widget.ClockRedrawGuard.shouldSkipClockTick(
                lastRenderedEpochMinute = lastEpoch,
                nowMillis = minuteBaseMs + 60_050L,
                hasRenderedOnce = true,
                forceRender = false
            )
        )
    }

    @Test
    fun decoupledLocFixAndWeatherRepository_swapsWeatherProviderAndUsesBigDataCloud() = kotlinx.coroutines.test.runTest {
        val now = 1_750_000_000_000L
        val gpsFix = com.example.location.LocFix(
            latitude = 10.0342,
            longitude = 105.7875,
            accuracyMeters = 12f,
            provider = "gps",
            timeMillis = now - 5_000L
        )
        val networkFix = com.example.location.LocFix(
            latitude = 10.0400,
            longitude = 105.7800,
            accuracyMeters = 220f,
            provider = "network",
            timeMillis = now - 3_000L
        )
        val bestFix = com.example.location.LocFixSelector.selectBestFix(listOf(networkFix, gpsFix), now)
        assertNotNull(bestFix)
        assertEquals("gps", bestFix!!.provider)
        assertEquals(10.0342, bestFix.latitude, 0.0001)

        var capturedLat = Double.NaN
        var capturedLon = Double.NaN
        val customWeatherProvider = object : com.example.weather.WeatherProvider {
            override suspend fun fetchWeatherByCoordinates(
                latitude: Double,
                longitude: Double,
                forceRefresh: Boolean
            ): com.example.model.FullWeatherBundle {
                capturedLat = latitude
                capturedLon = longitude
                return com.example.model.FullWeatherBundle(
                    currentTempC = 31,
                    apparentTempC = 35f,
                    highTempC = 34,
                    lowTempC = 25,
                    humidityPercent = 72,
                    windSpeedKmh = 12f,
                    windDirectionDeg = 120,
                    surfacePressureHpa = 1010f,
                    precipitationProbPercent = 20,
                    precipitationMm = 0f,
                    uvIndex = 7f,
                    sunriseLabel = "05:45",
                    sunsetLabel = "18:05",
                    weatherCode = 2,
                    isDay = true,
                    conditionLabel = "Ít mây",
                    source = WeatherDataSource.FORECAST_FALLBACK,
                    sourceSummary = "Custom Provider Test",
                    hourly = emptyList(),
                    daily = emptyList(),
                    fetchedAtMillis = now
                )
            }
        }
        val mockBigDataCloudGeocoder = com.example.data.CoordinateReverseGeocoder { lat, lon ->
            if (lat in 10.0..10.1 && lon in 105.7..105.8) {
                "Phường Tân An - Thành phố Cần Thơ"
            } else {
                null
            }
        }
        val repo = com.example.data.WeatherRepository(
            context = null,
            weatherProvider = customWeatherProvider,
            reverseGeocoder = mockBigDataCloudGeocoder,
            offlineWeatherReader = { null },
            networkAvailabilityCheck = { true }
        )

        val result = repo.fetchForFix(bestFix, forceRefresh = true)
        assertEquals(10.0342, capturedLat, 0.0001)
        assertEquals(105.7875, capturedLon, 0.0001)
        assertEquals("Phường Tân An - Thành phố Cần Thơ", result.placeName)
        assertEquals(31, result.weatherBundle?.currentTempC)
    }

    @Test
    fun metarObservationClient_selectsClosestStationAndMapsWxClouds() {
        val nowMs = 1_750_000_000_000L
        val nowSec = nowMs / 1000L
        val farStation = com.example.weather.MetarStationDto(
            icaoId = "VVNB",
            obsTime = nowSec - 300L,
            temp = 22.0,
            dewp = 18.0,
            wdir = "VRB",
            wspd = 12.0,
            wxString = "FG",
            lat = 21.2212,
            lon = 105.8072
        )
        val closeStation = com.example.weather.MetarStationDto(
            icaoId = "VVCT",
            obsTime = nowSec - 600L,
            temp = 30.0,
            dewp = 24.0,
            wdir = 140.0,
            wspd = 10.0, // 18.52 km/h
            slp = 1010.4,
            wxString = "-RA",
            clouds = listOf(com.example.weather.MetarCloudDto(cover = "BKN", base = 2000)),
            lat = 10.0851,
            lon = 105.7119
        )

        val picked = com.example.weather.MetarObservationClient.selectBestMetarStation(
            stations = listOf(farStation, closeStation),
            targetLat = 10.0452,
            targetLon = 105.7469,
            nowMillis = nowMs
        )
        assertNotNull(picked)
        assertEquals("VVCT", picked!!.stationId)
        assertTrue(picked.distanceKm < 10.0)
        assertEquals(53, picked.weatherCode)
        assertTrue(picked.hasActiveWx)
        assertEquals(18.52f, picked.windSpeedKmh!!, 0.05f)
        assertEquals(140, picked.windDirectionDeg)
        assertEquals(70, picked.humidityPercent)
    }

    @Test
    fun wttrWeatherClient_mapsWwoCodesAndSuppressesDryPatchyRain() {
        val dryPatchy = com.example.weather.WttrWeatherClient.parseWttrCurrent(
            com.example.weather.WttrCurrentDto(
                temp_C = "29",
                FeelsLikeC = "33",
                humidity = "74",
                windspeedKmph = "11",
                winddirDegree = "90",
                pressure = "1011",
                cloudcover = "50",
                precipMM = "0.0",
                uvIndex = "5",
                weatherCode = "176"
            )
        )
        assertNotNull(dryPatchy)
        assertEquals(29f, dryPatchy!!.tempC, 0.01f)
        assertEquals(2, dryPatchy.weatherCode) // 50% cloud + 0.0mm -> scattered clouds, not rain

        assertEquals(95, com.example.weather.WttrWeatherClient.mapWwoCodeToWmo(389))
        assertEquals(61, com.example.weather.WttrWeatherClient.mapWwoCodeToWmo(302))
        assertEquals(0, com.example.weather.WttrWeatherClient.mapWwoCodeToWmo(113))
    }

    @Test
    fun weatherFusionEngine_correctsOpenMeteoMistakesAndBlendsForecasts() {
        // Scenario 1: Open-Meteo best_match erroneously says clear (0), while METAR + MET Norway + ECMWF report rain
        val rainConsensus = com.example.weather.WeatherFusionEngine.fuseWeatherData(
            signals = listOf(
                com.example.weather.WeatherSourceSignal(
                    sourceId = "ECMWF",
                    weight = 1.6f,
                    tempC = 28.0f,
                    windDirectionDeg = 350,
                    weatherCode = 61,
                    cloudCoverPercent = 90f,
                    precipMm = 1.8f,
                    precipProbPercent = 75,
                    isDay = true
                ),
                com.example.weather.WeatherSourceSignal(
                    sourceId = "MET Norway",
                    weight = 1.5f,
                    tempC = 28.5f,
                    windDirectionDeg = 10,
                    weatherCode = 61,
                    cloudCoverPercent = 88f,
                    precipMm = 1.2f,
                    precipProbPercent = 70,
                    isDay = true
                ),
                com.example.weather.WeatherSourceSignal(
                    sourceId = "METAR VVTS",
                    weight = 1.9f,
                    isObservation = true,
                    tempC = 27.8f,
                    weatherCode = 61,
                    cloudCoverPercent = 95f,
                    isCloseRecentMetarWithWx = true
                ),
                com.example.weather.WeatherSourceSignal(
                    sourceId = "Open-Meteo",
                    weight = 1.1f,
                    tempC = 41.0f, // extreme outlier temp should be trimmed
                    weatherCode = 0,
                    cloudCoverPercent = 10f,
                    isDay = true
                )
            )
        )
        assertEquals(WeatherDataSource.MULTI_SOURCE_CONSENSUS, rainConsensus.source)
        assertEquals(61, rainConsensus.weatherCode)
        assertEquals(28, rainConsensus.currentTempC) // 41°C outlier trimmed!
        assertTrue(rainConsensus.windDirectionDeg!! in 0..5 || rainConsensus.windDirectionDeg >= 355) // 350° + 10° -> ~0°

        // Scenario 2: Open-Meteo hallucinates drizzle (51) with 0.05mm, while 3 others agree on ~25% clouds dry
        val dryConsensus = com.example.weather.WeatherFusionEngine.fuseWeatherData(
            signals = listOf(
                com.example.weather.WeatherSourceSignal(
                    sourceId = "Open-Meteo",
                    weight = 1.1f,
                    tempC = 30.0f,
                    weatherCode = 51,
                    cloudCoverPercent = 30f,
                    precipMm = 0.05f,
                    precipProbPercent = 20,
                    isDay = true
                ),
                com.example.weather.WeatherSourceSignal(
                    sourceId = "ECMWF",
                    weight = 1.6f,
                    tempC = 30.5f,
                    weatherCode = 1,
                    cloudCoverPercent = 22f,
                    isDay = true
                ),
                com.example.weather.WeatherSourceSignal(
                    sourceId = "MET Norway",
                    weight = 1.5f,
                    tempC = 30.2f,
                    weatherCode = 1,
                    cloudCoverPercent = 24f,
                    isDay = true
                ),
                com.example.weather.WeatherSourceSignal(
                    sourceId = "METAR VVCT",
                    weight = 1.8f,
                    isObservation = true,
                    tempC = 30.0f,
                    weatherCode = 1,
                    cloudCoverPercent = 20f
                )
            )
        )
        assertEquals(1, dryConsensus.weatherCode)
        assertEquals("Ít mây", dryConsensus.conditionLabel)
    }

    @Test
    fun appUpdateChecker_parsesGitHubRepoAndComparesReleaseVersions() {
        assertEquals("octocat" to "hud-widget", com.example.data.AppUpdateChecker.parseOwnerRepo("octocat/hud-widget"))
        assertEquals(
            "octocat" to "hud-widget",
            com.example.data.AppUpdateChecker.parseOwnerRepo("https://github.com/octocat/hud-widget.git")
        )
        assertEquals(
            "octocat" to "hud-widget",
            com.example.data.AppUpdateChecker.parseOwnerRepo("github.com/octocat/hud-widget/releases")
        )
        assertNull(com.example.data.AppUpdateChecker.parseOwnerRepo("just-a-repo"))
        assertNull(com.example.data.AppUpdateChecker.parseOwnerRepo("   "))

        assertTrue(com.example.data.AppUpdateChecker.isRemoteReleaseNewer("v2.1", "2.0"))
        assertTrue(com.example.data.AppUpdateChecker.isRemoteReleaseNewer("v2.0.1", "2.0"))
        assertTrue(com.example.data.AppUpdateChecker.isRemoteReleaseNewer("v2.0-b5", "2.0"))
        assertTrue(com.example.data.AppUpdateChecker.isRemoteReleaseNewer("v2.0-b6", "2.0", lastSeenBuildSuffix = 5))
        assertFalse(com.example.data.AppUpdateChecker.isRemoteReleaseNewer("v2.0-b5", "2.0", lastSeenBuildSuffix = 5))
        assertFalse(com.example.data.AppUpdateChecker.isRemoteReleaseNewer("v2.0", "2.0"))
        assertFalse(com.example.data.AppUpdateChecker.isRemoteReleaseNewer("v1.9", "2.0"))
    }

    @Test
    fun widgetAnimationPolicy_enforcesDefaultOffBatteryThermalAndScreenOffRules() {
        // Default customization turns widget weather animation OFF
        val defaultCustomization = com.example.model.WidgetCustomizationConfig()
        assertFalse(defaultCustomization.enableWidgetWeatherAnimation)

        // Healthy interactive device with animation enabled -> allowed
        assertTrue(
            com.example.widget.WidgetAnimationPolicy.shouldAnimateWidget(
                enableWidgetWeatherAnimation = true,
                showWeatherSection = true,
                isScreenInteractive = true,
                isPowerSaveMode = false,
                batteryPercent = 65,
                isCharging = false,
                batteryTempC = 33.5f,
                thermalStatus = 0
            )
        )

        // Suppressed when toggle is OFF or weather section hidden
        assertFalse(
            com.example.widget.WidgetAnimationPolicy.shouldAnimateWidget(
                enableWidgetWeatherAnimation = false,
                showWeatherSection = true,
                isScreenInteractive = true,
                isPowerSaveMode = false,
                batteryPercent = 90,
                isCharging = true,
                batteryTempC = 30.0f
            )
        )
        assertFalse(
            com.example.widget.WidgetAnimationPolicy.shouldAnimateWidget(
                enableWidgetWeatherAnimation = true,
                showWeatherSection = false,
                isScreenInteractive = true,
                isPowerSaveMode = false,
                batteryPercent = 90,
                isCharging = true,
                batteryTempC = 30.0f
            )
        )

        // Suppressed on screen off, battery saver, <=15% non-charging, or >=40°C
        assertFalse(
            com.example.widget.WidgetAnimationPolicy.shouldAnimateWidget(
                enableWidgetWeatherAnimation = true,
                showWeatherSection = true,
                isScreenInteractive = false,
                isPowerSaveMode = false,
                batteryPercent = 80,
                isCharging = false,
                batteryTempC = 32.0f
            )
        )
        assertFalse(
            com.example.widget.WidgetAnimationPolicy.shouldAnimateWidget(
                enableWidgetWeatherAnimation = true,
                showWeatherSection = true,
                isScreenInteractive = true,
                isPowerSaveMode = true,
                batteryPercent = 80,
                isCharging = false,
                batteryTempC = 32.0f
            )
        )
        assertFalse(
            com.example.widget.WidgetAnimationPolicy.shouldAnimateWidget(
                enableWidgetWeatherAnimation = true,
                showWeatherSection = true,
                isScreenInteractive = true,
                isPowerSaveMode = false,
                batteryPercent = 15,
                isCharging = false,
                batteryTempC = 32.0f
            )
        )
        // Charging at 15% still permits animation if thermal/power-save are healthy
        assertTrue(
            com.example.widget.WidgetAnimationPolicy.shouldAnimateWidget(
                enableWidgetWeatherAnimation = true,
                showWeatherSection = true,
                isScreenInteractive = true,
                isPowerSaveMode = false,
                batteryPercent = 15,
                isCharging = true,
                batteryTempC = 32.0f
            )
        )
        assertFalse(
            com.example.widget.WidgetAnimationPolicy.shouldAnimateWidget(
                enableWidgetWeatherAnimation = true,
                showWeatherSection = true,
                isScreenInteractive = true,
                isPowerSaveMode = false,
                batteryPercent = 80,
                isCharging = false,
                batteryTempC = 40.0f
            )
        )
    }

    @Test
    fun widgetScheduleManager_decisionsRespectWidgetCountAndInteractiveState() {
        assertEquals(
            com.example.widget.WidgetScheduleManager.ScheduleDecision.CANCEL_NO_WIDGETS,
            com.example.widget.WidgetScheduleManager.resolveScheduleDecision(hasWidgets = false, isInteractive = true)
        )
        assertEquals(
            com.example.widget.WidgetScheduleManager.ScheduleDecision.CANCEL_NO_WIDGETS,
            com.example.widget.WidgetScheduleManager.resolveScheduleDecision(hasWidgets = false, isInteractive = false)
        )
        assertEquals(
            com.example.widget.WidgetScheduleManager.ScheduleDecision.CANCEL_SCREEN_OFF,
            com.example.widget.WidgetScheduleManager.resolveScheduleDecision(hasWidgets = true, isInteractive = false)
        )
        assertEquals(
            com.example.widget.WidgetScheduleManager.ScheduleDecision.ARM_SHARED_NON_WAKING,
            com.example.widget.WidgetScheduleManager.resolveScheduleDecision(hasWidgets = true, isInteractive = true)
        )
    }

    @Test
    fun weatherFusionEngine_cacheFirstAndSequentialFallbackBehavior() = kotlinx.coroutines.test.runTest {
        com.example.weather.WeatherFusionEngine.clearCacheForTests()
        var currentNow = 1_760_000_000_000L

        fun makeBundle(temp: Int, source: WeatherDataSource, summary: String) = com.example.model.FullWeatherBundle(
            currentTempC = temp,
            apparentTempC = temp.toFloat(),
            highTempC = temp + 2,
            lowTempC = temp - 4,
            humidityPercent = 70,
            windSpeedKmh = 10f,
            windDirectionDeg = 90,
            surfacePressureHpa = 1011f,
            precipitationProbPercent = 10,
            precipitationMm = 0f,
            uvIndex = 5f,
            sunriseLabel = "05:50",
            sunsetLabel = "18:00",
            weatherCode = 1,
            isDay = true,
            conditionLabel = "Ít mây",
            source = source,
            sourceSummary = summary,
            hourly = emptyList(),
            daily = emptyList(),
            validAtMillis = currentNow,
            fetchedAtMillis = currentNow
        )

        var metCalls = 0
        var omBestCalls = 0

        // 1. Primary (MET Norway) succeeds -> 0 fallback calls
        val first = com.example.weather.WeatherFusionEngine.fetchSequentialWithFallback(
            latitude = 10.0452,
            longitude = 105.7469,
            forceRefresh = false,
            nowMillis = { currentNow },
            primaryMetNorway = {
                metCalls++
                makeBundle(29, WeatherDataSource.MET_NORWAY_PRIMARY, "MET Norway")
            },
            fallbackOpenMeteoBest = { omBestCalls++; null }
        )
        assertEquals(29, first.currentTempC)
        assertEquals("MET Norway", first.sourceSummary)
        assertEquals(1, metCalls)
        assertEquals(0, omBestCalls)

        // 2. Within 15-min TTL -> returns cache with 0 network calls
        currentNow += 5L * 60_000L
        val cached = com.example.weather.WeatherFusionEngine.fetchSequentialWithFallback(
            latitude = 10.0452,
            longitude = 105.7469,
            forceRefresh = false,
            nowMillis = { currentNow },
            primaryMetNorway = { metCalls++; null },
            fallbackOpenMeteoBest = { omBestCalls++; null }
        )
        assertEquals(29, cached.currentTempC)
        assertEquals(1, metCalls)
        assertEquals(0, omBestCalls)

        // 3. After TTL expires and MET Norway fails -> falls back to Open-Meteo best_match cleanly
        currentNow += 20L * 60_000L
        val fallbackResult = com.example.weather.WeatherFusionEngine.fetchSequentialWithFallback(
            latitude = 10.0452,
            longitude = 105.7469,
            forceRefresh = false,
            nowMillis = { currentNow },
            primaryMetNorway = { metCalls++; null },
            fallbackOpenMeteoBest = {
                omBestCalls++
                makeBundle(31, WeatherDataSource.OPEN_METEO_FALLBACK, "Open-Meteo best_match")
            }
        )
        assertEquals(31, fallbackResult.currentTempC)
        assertEquals("Open-Meteo best_match", fallbackResult.sourceSummary)
        assertEquals(2, metCalls)
        assertEquals(1, omBestCalls)
    }

    @Test
    fun openMeteoStrictParser_rejectsMissingFieldsAndSeparatesValidAtFromFetchedAt() {
        val missingTempResponse = OpenMeteoForecastResponse(
            latitude = 10.0452,
            longitude = 105.7469,
            timezone = "Asia/Ho_Chi_Minh",
            current = OpenMeteoCurrentDto(
                time = "2026-12-11T14:00",
                temperature2m = null,
                weatherCode = 2
            )
        )
        assertTrue(
            OpenMeteoWeatherClient.parseOpenMeteoResponseStrict(missingTempResponse) is
                com.example.weather.WeatherParseResult.Failure
        )

        val missingWmoResponse = OpenMeteoForecastResponse(
            latitude = 10.0452,
            longitude = 105.7469,
            timezone = "Asia/Ho_Chi_Minh",
            current = OpenMeteoCurrentDto(
                time = "2026-12-11T14:00",
                temperature2m = 30.0,
                weatherCode = null
            )
        )
        assertTrue(
            OpenMeteoWeatherClient.parseOpenMeteoResponseStrict(missingWmoResponse) is
                com.example.weather.WeatherParseResult.Failure
        )

        val unsupportedWmoResponse = OpenMeteoForecastResponse(
            latitude = 10.0452,
            longitude = 105.7469,
            timezone = "Asia/Ho_Chi_Minh",
            current = OpenMeteoCurrentDto(
                time = "2026-12-11T14:00",
                temperature2m = 30.0,
                weatherCode = 999
            )
        )
        assertTrue(
            OpenMeteoWeatherClient.parseOpenMeteoResponseStrict(unsupportedWmoResponse) is
                com.example.weather.WeatherParseResult.Failure
        )

        val badTimeResponse = OpenMeteoForecastResponse(
            latitude = 10.0452,
            longitude = 105.7469,
            timezone = "Asia/Ho_Chi_Minh",
            current = OpenMeteoCurrentDto(
                time = "not-a-timestamp",
                temperature2m = 30.0,
                weatherCode = 1
            )
        )
        assertTrue(
            OpenMeteoWeatherClient.parseOpenMeteoResponseStrict(badTimeResponse) is
                com.example.weather.WeatherParseResult.Failure
        )

        // Valid response keeps validAtMillis distinct from fetchedAtMillis and omits incomplete forecast rows
        val fetchedAt = 1_797_000_999_000L
        val validResponse = OpenMeteoForecastResponse(
            latitude = 10.0452,
            longitude = 105.7469,
            timezone = "Asia/Ho_Chi_Minh",
            current = OpenMeteoCurrentDto(
                time = "2026-12-11T14:00",
                temperature2m = 31.0,
                weatherCode = 1
            ),
            hourly = OpenMeteoHourlyDto(
                time = listOf("2026-12-11T14:00", "2026-12-11T15:00"),
                temperature2m = listOf(31.0, null),
                weatherCode = listOf(1, 2)
            ),
            daily = OpenMeteoDailyDto(
                time = listOf("2026-12-11", "2026-12-12"),
                weatherCode = listOf(1, 2),
                temperature2mMax = listOf(33.0, null),
                temperature2mMin = listOf(24.0, 23.0)
            )
        )
        val parsed = OpenMeteoWeatherClient.parseOpenMeteoResponseStrict(
            response = validResponse,
            requestedLatitude = 10.0452,
            requestedLongitude = 105.7469,
            nowMillis = fetchedAt
        )
        assertTrue(parsed is com.example.weather.WeatherParseResult.Success)
        val bundle = (parsed as com.example.weather.WeatherParseResult.Success).value
        assertEquals(fetchedAt, bundle.fetchedAtMillis)
        assertTrue(bundle.validAtMillis != bundle.fetchedAtMillis)
        assertEquals(1, bundle.hourly.size)
        assertEquals(1, bundle.daily.size)
        assertEquals(WeatherDataSource.OPEN_METEO_FALLBACK, bundle.source)
        assertTrue(WeatherDataSource.OPEN_METEO_FALLBACK.isForecastModel)
        assertFalse(WeatherDataSource.OPEN_METEO_FALLBACK.label.contains("thực tế", ignoreCase = true))
        assertTrue(WeatherDataSource.MET_NORWAY_PRIMARY.isForecastModel)
    }

    @Test
    fun metNorwayAndWttrStrictParsers_rejectMissingFieldsInsteadOfFabricatingDefaults() {
        val emptyMet = MetNorwayForecastResponse(properties = MetNorwayPropertiesDto(emptyList()))
        assertTrue(
            WeatherServiceClient.parseMetNorwayBundleStrict(emptyMet) is
                com.example.weather.WeatherParseResult.Failure
        )

        val missingSymbolMet = MetNorwayForecastResponse(
            properties = MetNorwayPropertiesDto(
                timeseries = listOf(
                    MetNorwayTimeStepDto(
                        time = "2026-12-12T06:00:00Z",
                        data = MetNorwayStepDataDto(
                            instant = MetNorwayInstantDto(MetNorwayInstantDetailsDto(airTemperature = 29.0))
                        )
                    )
                )
            )
        )
        assertTrue(
            WeatherServiceClient.parseMetNorwayBundleStrict(missingSymbolMet) is
                com.example.weather.WeatherParseResult.Failure
        )

        // With GeoJSON geometry [lon, lat], coordinates are preserved
        val validMet = MetNorwayForecastResponse(
            geometry = com.example.data.MetNorwayGeometryDto(coordinates = listOf(105.75, 10.04, 2.0)),
            properties = MetNorwayPropertiesDto(
                timeseries = listOf(
                    MetNorwayTimeStepDto(
                        time = "2026-12-12T06:00:00Z",
                        data = MetNorwayStepDataDto(
                            instant = MetNorwayInstantDto(MetNorwayInstantDetailsDto(airTemperature = 29.0)),
                            next1Hours = com.example.data.MetNorwayNextHoursDto(
                                summary = MetNorwaySummaryDto("clearsky_day")
                            )
                        )
                    )
                )
            )
        )
        val parsedMet = WeatherServiceClient.parseMetNorwayBundleStrict(
            response = validMet,
            nowMillis = 1_797_058_000_000L
        )
        assertTrue(parsedMet is com.example.weather.WeatherParseResult.Success)
        val metBundle = (parsedMet as com.example.weather.WeatherParseResult.Success).value
        assertEquals(10.04, metBundle.latitude!!, 0.001)
        assertEquals(105.75, metBundle.longitude!!, 0.001)
        assertNull(metBundle.humidityPercent)
        assertNull(metBundle.surfacePressureHpa)

        // wttr missing temp_C or weatherCode returns null instead of fake WWO 116 / WMO 2
        assertNull(
            com.example.weather.WttrWeatherClient.parseWttrCurrent(
                com.example.weather.WttrCurrentDto(temp_C = null, weatherCode = "113")
            )
        )
        assertNull(
            com.example.weather.WttrWeatherClient.parseWttrCurrent(
                com.example.weather.WttrCurrentDto(temp_C = "30", weatherCode = null)
            )
        )
    }

    @Test
    fun metarClient_rejectsFutureObservationAndMissingSkyCondition() {
        val nowMs = 1_750_000_000_000L
        val nowSec = nowMs / 1000L
        val futureStation = com.example.weather.MetarStationDto(
            icaoId = "VVCT",
            obsTime = nowSec + 30L * 60L, // 30 minutes in future (> 15m tolerance)
            temp = 30.0,
            wxString = "-RA",
            lat = 10.0851,
            lon = 105.7119
        )
        assertNull(
            com.example.weather.MetarObservationClient.selectBestMetarStation(
                stations = listOf(futureStation),
                targetLat = 10.0452,
                targetLon = 105.7469,
                nowMillis = nowMs
            )
        )

        val noSkyStation = com.example.weather.MetarStationDto(
            icaoId = "VVCT",
            obsTime = nowSec - 600L,
            temp = 30.0,
            lat = 10.0851,
            lon = 105.7119
        )
        val picked = com.example.weather.MetarObservationClient.selectBestMetarStation(
            stations = listOf(noSkyStation),
            targetLat = 10.0452,
            targetLon = 105.7469,
            nowMillis = nowMs
        )
        assertNull(picked)
    }

    @Test
    fun weatherFusionEngine_rejectsInvalidPrimaryAndFallsThroughSequentially() = kotlinx.coroutines.test.runTest {
        com.example.weather.WeatherFusionEngine.clearCacheForTests()
        val now = 1_760_000_000_000L

        fun makeBundle(
            temp: Int = 30,
            wmo: Int = 1,
            validAt: Long = now,
            lat: Double = 10.0452,
            lon: Double = 105.7469,
            source: WeatherDataSource = WeatherDataSource.MET_NORWAY_PRIMARY
        ) = com.example.model.FullWeatherBundle(
            currentTempC = temp,
            apparentTempC = null,
            highTempC = temp + 2,
            lowTempC = temp - 4,
            humidityPercent = null,
            windSpeedKmh = null,
            windDirectionDeg = null,
            surfacePressureHpa = null,
            precipitationProbPercent = null,
            precipitationMm = null,
            uvIndex = null,
            sunriseLabel = "--:--",
            sunsetLabel = "--:--",
            weatherCode = wmo,
            isDay = true,
            conditionLabel = "Ít mây",
            source = source,
            sourceSummary = source.label,
            hourly = emptyList(),
            daily = emptyList(),
            latitude = lat,
            longitude = lon,
            validAtMillis = validAt,
            fetchedAtMillis = now
        )

        // 1. Stale MET Norway (5 hours old) -> rejected -> falls back to valid Open-Meteo best_match
        val resAfterStale = com.example.weather.WeatherFusionEngine.fetchSequentialWithFallback(
            latitude = 10.0452,
            longitude = 105.7469,
            forceRefresh = true,
            nowMillis = { now },
            primaryMetNorway = { makeBundle(validAt = now - 5L * 3600_000L) },
            fallbackOpenMeteoBest = { makeBundle(temp = 31, source = WeatherDataSource.OPEN_METEO_FALLBACK) }
        )
        assertEquals(31, resAfterStale.currentTempC)
        assertEquals(WeatherDataSource.OPEN_METEO_FALLBACK, resAfterStale.source)

        // 2. Mismatched response coordinates (200+ km away) or unsupported WMO -> rejected -> falls back to Open-Meteo best_match
        val resAfterCoordMismatch = com.example.weather.WeatherFusionEngine.fetchSequentialWithFallback(
            latitude = 10.0452,
            longitude = 105.7469,
            forceRefresh = true,
            nowMillis = { now },
            primaryMetNorway = { makeBundle(lat = 21.0285, lon = 105.8542) },
            fallbackOpenMeteoBest = { makeBundle(temp = 28, source = WeatherDataSource.OPEN_METEO_FALLBACK) }
        )
        assertEquals(28, resAfterCoordMismatch.currentTempC)
        assertEquals(WeatherDataSource.OPEN_METEO_FALLBACK, resAfterCoordMismatch.source)
    }

    @Test
    fun metNorwayParser_handlesUtcOffsetAndRejectsUnsupportedSymbolOrMissingTimezoneInOpenMeteo() {
        // Unsupported symbol_code must fail strictly instead of defaulting to WMO 2
        val unsupportedSymbolMet = MetNorwayForecastResponse(
            geometry = com.example.data.MetNorwayGeometryDto(coordinates = listOf(105.75, 10.04, 2.0)),
            properties = MetNorwayPropertiesDto(
                timeseries = listOf(
                    MetNorwayTimeStepDto(
                        time = "2026-12-12T06:00:00Z",
                        data = MetNorwayStepDataDto(
                            instant = MetNorwayInstantDto(MetNorwayInstantDetailsDto(airTemperature = 29.0)),
                            next1Hours = MetNorwayNextHoursDto(
                                summary = MetNorwaySummaryDto("unknown_alien_weather")
                            )
                        )
                    )
                )
            )
        )
        assertTrue(
            WeatherServiceClient.parseMetNorwayBundleStrict(
                response = unsupportedSymbolMet,
                nowMillis = 1_797_058_000_000L
            ) is com.example.weather.WeatherParseResult.Failure
        )

        // Verify UTC-to-local timezone formatting & active timestep selection
        val calUtc = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            set(2026, Calendar.DECEMBER, 12, 6, 20, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val activeMet = MetNorwayForecastResponse(
            geometry = com.example.data.MetNorwayGeometryDto(coordinates = listOf(105.75, 10.04, 2.0)),
            properties = MetNorwayPropertiesDto(
                timeseries = listOf(
                    MetNorwayTimeStepDto(
                        time = "2026-12-12T06:00:00Z",
                        data = MetNorwayStepDataDto(
                            instant = MetNorwayInstantDto(MetNorwayInstantDetailsDto(airTemperature = 30.0)),
                            next1Hours = MetNorwayNextHoursDto(summary = MetNorwaySummaryDto("clearsky_day"))
                        )
                    ),
                    MetNorwayTimeStepDto(
                        time = "2026-12-12T10:00:00+00:00",
                        data = MetNorwayStepDataDto(
                            instant = MetNorwayInstantDto(MetNorwayInstantDetailsDto(airTemperature = 33.0)),
                            next1Hours = MetNorwayNextHoursDto(summary = MetNorwaySummaryDto("fair_day"))
                        )
                    )
                )
            )
        )
        val metResult = WeatherServiceClient.parseMetNorwayBundleStrict(
            response = activeMet,
            nowMillis = calUtc.timeInMillis,
            displayTimeZone = TimeZone.getTimeZone("Asia/Ho_Chi_Minh")
        )
        assertTrue(metResult is com.example.weather.WeatherParseResult.Success)
        val metBundle = (metResult as com.example.weather.WeatherParseResult.Success).value
        assertEquals(30, metBundle.currentTempC)
        assertEquals("13:00", metBundle.hourly.first().hourLabel)
        assertEquals(WeatherDataSource.MET_NORWAY_PRIMARY, metBundle.source)

        // Open-Meteo missing both timezone and utc_offset_seconds must fail strictly
        val missingTzOpenMeteo = OpenMeteoForecastResponse(
            latitude = 10.0452,
            longitude = 105.7469,
            timezone = null,
            utcOffsetSeconds = null,
            current = OpenMeteoCurrentDto(
                time = "2026-12-11T14:00",
                temperature2m = 30.0,
                weatherCode = 1
            )
        )
        assertTrue(
            OpenMeteoWeatherClient.parseOpenMeteoResponseStrict(missingTzOpenMeteo) is
                com.example.weather.WeatherParseResult.Failure
        )

        // Open-Meteo with valid utc_offset_seconds (+07:00 = 25200s) succeeds
        val offsetTzOpenMeteo = OpenMeteoForecastResponse(
            latitude = 10.0452,
            longitude = 105.7469,
            timezone = null,
            utcOffsetSeconds = 25_200,
            current = OpenMeteoCurrentDto(
                time = "2026-12-11T14:00",
                temperature2m = 30.0,
                weatherCode = 1
            )
        )
        assertTrue(
            OpenMeteoWeatherClient.parseOpenMeteoResponseStrict(offsetTzOpenMeteo) is
                com.example.weather.WeatherParseResult.Success
        )
    }

    @Test
    fun weatherQualityValidator_redactsCoordinatesFromDiagnosticLogsAndErrors() {
        val raw = "HTTP 504 from https://api.met.no/weatherapi/locationforecast/2.0/compact?lat=10.0452&lon=105.7469"
        val sanitized = com.example.weather.WeatherQualityValidator.sanitizeDiagnosticMessage(raw)
        assertFalse(sanitized.contains("10.0452"))
        assertFalse(sanitized.contains("105.7469"))
        assertTrue(sanitized.contains("HTTP 504"))
        assertTrue(sanitized.contains("api.met.no"))
    }

    @Test
    fun weatherFusionEngine_throwsWhenBothMetNorwayAndOpenMeteoFail() = kotlinx.coroutines.test.runTest {
        com.example.weather.WeatherFusionEngine.clearCacheForTests()
        var thrown: Throwable? = null
        try {
            com.example.weather.WeatherFusionEngine.fetchSequentialWithFallback(
                latitude = 10.0452,
                longitude = 105.7469,
                forceRefresh = true,
                nowMillis = { 1_760_000_000_000L },
                primaryMetNorway = { null },
                fallbackOpenMeteoBest = { null }
            )
        } catch (t: Throwable) {
            thrown = t
        }
        assertNotNull(thrown)
        assertTrue(thrown is IllegalStateException)
    }
}

