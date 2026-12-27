package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.location.GpsSession
import com.example.location.GpsSessionOutcome
import com.example.location.LocFix
import com.example.location.LocFixSelector
import com.example.model.AppThemeMode
import com.example.model.CityOption
import com.example.model.ClockStyle
import com.example.model.FullWeatherBundle
import com.example.model.HudTelemetryState
import com.example.model.WeatherDataSource
import com.example.model.WeatherEffectType
import com.example.model.WidgetCornerRadius
import com.example.model.WidgetCustomizationConfig
import com.example.model.WidgetPresetStyle
import com.example.model.WindSpeedUnit
import com.example.util.VietnameseLunarCalendar
import com.example.weather.WeatherEngine
import com.example.weather.WeatherFusionEngine
import com.example.weather.WeatherQualityValidator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.util.Calendar
import java.util.Locale
import kotlin.math.abs
import kotlin.math.hypot

private val Context.hudDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "hud_widget_prefs",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() }
)

data class HudStoredSettings(
    val cityName: String = "Cần Thơ",
    val latitude: Double = 10.0452,
    val longitude: Double = 105.7469,
    val useGpsLocation: Boolean = false,
    val savedLocations: List<CityOption> = emptyList(),
    val use24Hour: Boolean = true,
    val useFahrenheit: Boolean = false,
    val windSpeedUnit: WindSpeedUnit = WindSpeedUnit.KMH,
    val themeMode: AppThemeMode = AppThemeMode.DARK,
    val panelOpacity: Float = 0.10f,
    val cachedTempC: Int? = null,
    val cachedHighC: Int? = null,
    val cachedLowC: Int? = null,
    val cachedWeatherCode: Int = 2,
    val cachedIsDay: Boolean = true,
    val cachedConditionLabel: String = "Chưa có dữ liệu",
    val cachedWeatherBundle: FullWeatherBundle? = null,
    val cachedWeatherSource: String? = null,
    val cachedLatitude: Double? = null,
    val cachedLongitude: Double? = null,
    val weatherValidAtMillis: Long = 0L,
    val weatherUpdatedAtMillis: Long = 0L,
    val autoRefreshIntervalMinutes: Int = 60,
    val ramHistory: List<Float> = emptyList(),
    val customization: WidgetCustomizationConfig = WidgetCustomizationConfig(),
    val selectedWidgetPreset: WidgetPresetStyle = WidgetPresetStyle.COMBO_5X2,
    val githubUpdateRepo: String = ""
)

class HudPreferencesRepository(
    context: Context,
    private val gpsSession: GpsSession = GpsSession(context),
    private val weatherRepository: WeatherRepository = WeatherRepository(context),
    private val telemetryReader: (Context) -> DeviceTelemetrySnapshot = {
        DeviceTelemetryReader.readSnapshot(it)
    }
) {

    private val appContext = context.applicationContext

    init {
        WeatherEngine.init(appContext)
    }

    data class LocationFixCandidate(
        val latitude: Double,
        val longitude: Double,
        val timeMillis: Long,
        val accuracyMeters: Float
    )

    sealed interface LocationResolveOutcome {
        data class Updated(val city: CityOption, val moved: Boolean) : LocationResolveOutcome
        data object PermissionMissing : LocationResolveOutcome
        data object BackgroundPermissionMissing : LocationResolveOutcome
        data object LocationDisabled : LocationResolveOutcome
        data object FixUnavailable : LocationResolveOutcome
    }

    companion object {
        private const val RAM_PERSIST_INTERVAL_MS = 15L * 60_000L
        private const val WEATHER_FAILURE_BACKOFF_MS = 5L * 60_000L

        @Volatile
        private var inMemoryRamHistory: MutableList<Float>? = null

        @Volatile
        private var lastRamPersistAtMillis: Long = 0L

        @Volatile
        private var lastWeatherAttemptAtMillis: Long = 0L

        @Volatile
        private var lastKnownTelemetrySnapshot: DeviceTelemetrySnapshot? = null

        fun recordTelemetrySnapshot(snapshot: DeviceTelemetrySnapshot) {
            lastKnownTelemetrySnapshot = snapshot
        }

        internal fun clearInMemoryCachesForTests() {
            inMemoryRamHistory = null
            lastRamPersistAtMillis = 0L
            lastWeatherAttemptAtMillis = 0L
            lastKnownTelemetrySnapshot = null
        }

        fun isValidCoordinateValues(latitude: Double, longitude: Double): Boolean {
            return LocFixSelector.isValidCoordinateValues(latitude, longitude)
        }

        fun selectFreshestCandidate(
            candidates: List<LocationFixCandidate>,
            nowMillis: Long = System.currentTimeMillis()
        ): LocationFixCandidate? {
            val best = LocFixSelector.selectBestFix(
                candidates = candidates.map {
                    LocFix(
                        latitude = it.latitude,
                        longitude = it.longitude,
                        accuracyMeters = it.accuracyMeters,
                        provider = "candidate",
                        timeMillis = it.timeMillis
                    )
                },
                nowMillis = nowMillis
            ) ?: return null
            return LocationFixCandidate(
                latitude = best.latitude,
                longitude = best.longitude,
                timeMillis = best.timeMillis,
                accuracyMeters = best.accuracyMeters
            )
        }
    }

    private object Keys {
        val CITY_NAME = stringPreferencesKey("city_name")
        val LATITUDE = doublePreferencesKey("latitude")
        val LONGITUDE = doublePreferencesKey("longitude")
        val USE_GPS = booleanPreferencesKey("use_gps")
        val SAVED_LOCATIONS_JSON = stringPreferencesKey("saved_locations_json")
        val USE_24_HOUR = booleanPreferencesKey("use_24_hour")
        val USE_FAHRENHEIT = booleanPreferencesKey("use_fahrenheit")
        val WIND_SPEED_UNIT = stringPreferencesKey("wind_speed_unit")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val PANEL_OPACITY = floatPreferencesKey("panel_opacity")
        val CACHED_TEMP_C = intPreferencesKey("cached_temp_c")
        val CACHED_HIGH_C = intPreferencesKey("cached_high_c")
        val CACHED_LOW_C = intPreferencesKey("cached_low_c")
        val CACHED_WEATHER_CODE = intPreferencesKey("cached_weather_code")
        val CACHED_IS_DAY = booleanPreferencesKey("cached_is_day")
        val CACHED_CONDITION_LABEL = stringPreferencesKey("cached_condition_label")
        val CACHED_WEATHER_BUNDLE_JSON = stringPreferencesKey("cached_weather_bundle_json")
        val CACHED_WEATHER_SOURCE = stringPreferencesKey("cached_weather_source")
        val CACHED_LATITUDE = doublePreferencesKey("cached_latitude")
        val CACHED_LONGITUDE = doublePreferencesKey("cached_longitude")
        val WEATHER_VALID_AT = longPreferencesKey("weather_valid_at")
        val WEATHER_UPDATED_AT = longPreferencesKey("weather_updated_at")
        val AUTO_REFRESH_MINUTES = intPreferencesKey("auto_refresh_minutes")
        val RAM_HISTORY = stringPreferencesKey("ram_history")
        val CUSTOM_ACCENT_ARGB = intPreferencesKey("custom_accent_argb")
        val CUSTOM_BG_TINT_ARGB = intPreferencesKey("custom_bg_tint_argb")
        val CUSTOM_FONT_SCALE = floatPreferencesKey("custom_font_scale")
        val CUSTOM_SPACING_SCALE = floatPreferencesKey("custom_spacing_scale")
        val CUSTOM_CORNER_RADIUS_DP = intPreferencesKey("custom_corner_radius_dp")
        val CUSTOM_CLOCK_STYLE = stringPreferencesKey("custom_clock_style")
        val CUSTOM_SHOW_SECONDS = booleanPreferencesKey("custom_show_seconds")
        val CUSTOM_SHOW_LUNAR = booleanPreferencesKey("custom_show_lunar")
        val CUSTOM_SHOW_WEATHER = booleanPreferencesKey("custom_show_weather")
        val CUSTOM_SHOW_BATTERY = booleanPreferencesKey("custom_show_battery")
        val CUSTOM_SHOW_TEMP = booleanPreferencesKey("custom_show_temp")
        val CUSTOM_SHOW_RAM = booleanPreferencesKey("custom_show_ram")
        val CUSTOM_SHOW_STORAGE = booleanPreferencesKey("custom_show_storage")
        val SELECTED_WIDGET_PRESET = stringPreferencesKey("selected_widget_preset")
        val GITHUB_UPDATE_REPO = stringPreferencesKey("github_update_repo")
    }

    val settingsFlow: Flow<HudStoredSettings> = appContext.hudDataStore.data.map { prefs ->
        val historyStr = prefs[Keys.RAM_HISTORY]
        val history = historyStr
            ?.split(",")
            ?.mapNotNull { it.toFloatOrNull() }
            ?.takeIf { it.isNotEmpty() }
            ?: emptyList()

        val currentCity = CityOption(
            name = prefs[Keys.CITY_NAME] ?: "Cần Thơ",
            region = "",
            country = "Việt Nam",
            latitude = prefs[Keys.LATITUDE] ?: 10.0452,
            longitude = prefs[Keys.LONGITUDE] ?: 105.7469
        )
        val savedCities = WeatherEngine.deserializeCities(prefs[Keys.SAVED_LOCATIONS_JSON])
            .ifEmpty { listOf(currentCity) }

        val windUnit = prefs[Keys.WIND_SPEED_UNIT]?.let { raw ->
            runCatching { WindSpeedUnit.valueOf(raw) }.getOrNull()
        } ?: WindSpeedUnit.KMH

        val themeMode = prefs[Keys.THEME_MODE]?.let { raw ->
            runCatching { AppThemeMode.valueOf(raw) }.getOrNull()
        } ?: AppThemeMode.DARK

        val clockStyle = prefs[Keys.CUSTOM_CLOCK_STYLE]?.let { raw ->
            runCatching { ClockStyle.valueOf(raw) }.getOrNull()
        } ?: ClockStyle.CLOCK_WEATHER_COMBO

        val customization = WidgetCustomizationConfig(
            accentColorArgb = prefs[Keys.CUSTOM_ACCENT_ARGB] ?: 0xFF00E5FF.toInt(),
            backgroundTintArgb = prefs[Keys.CUSTOM_BG_TINT_ARGB] ?: 0xFF0A1220.toInt(),
            fontScale = prefs[Keys.CUSTOM_FONT_SCALE] ?: 1.0f,
            spacingScale = prefs[Keys.CUSTOM_SPACING_SCALE] ?: 1.0f,
            widgetCornerRadiusDp = WidgetCornerRadius.clampDp(
                prefs[Keys.CUSTOM_CORNER_RADIUS_DP] ?: WidgetCornerRadius.DEFAULT_DP
            ),
            clockStyle = clockStyle,
            showSeconds = prefs[Keys.CUSTOM_SHOW_SECONDS] ?: false,
            showLunarDate = prefs[Keys.CUSTOM_SHOW_LUNAR] ?: true,
            showWeatherSection = prefs[Keys.CUSTOM_SHOW_WEATHER] ?: true,
            showBatteryTab = prefs[Keys.CUSTOM_SHOW_BATTERY] ?: true,
            showTempTab = prefs[Keys.CUSTOM_SHOW_TEMP] ?: true,
            showRamTab = prefs[Keys.CUSTOM_SHOW_RAM] ?: true,
            showStorageTab = prefs[Keys.CUSTOM_SHOW_STORAGE] ?: true
        )

        val cachedBundle = WeatherEngine.deserializeBundle(prefs[Keys.CACHED_WEATHER_BUNDLE_JSON])
        HudStoredSettings(
            cityName = currentCity.name,
            latitude = currentCity.latitude,
            longitude = currentCity.longitude,
            useGpsLocation = prefs[Keys.USE_GPS] ?: false,
            savedLocations = savedCities,
            use24Hour = prefs[Keys.USE_24_HOUR] ?: true,
            useFahrenheit = prefs[Keys.USE_FAHRENHEIT] ?: false,
            windSpeedUnit = windUnit,
            themeMode = themeMode,
            panelOpacity = 0.10f,
            cachedTempC = prefs[Keys.CACHED_TEMP_C],
            cachedHighC = prefs[Keys.CACHED_HIGH_C],
            cachedLowC = prefs[Keys.CACHED_LOW_C],
            cachedWeatherCode = prefs[Keys.CACHED_WEATHER_CODE] ?: 2,
            cachedIsDay = prefs[Keys.CACHED_IS_DAY] ?: true,
            cachedConditionLabel = prefs[Keys.CACHED_CONDITION_LABEL] ?: "Chưa có dữ liệu",
            cachedWeatherBundle = cachedBundle,
            cachedWeatherSource = prefs[Keys.CACHED_WEATHER_SOURCE] ?: cachedBundle?.source?.name,
            cachedLatitude = prefs[Keys.CACHED_LATITUDE] ?: cachedBundle?.latitude,
            cachedLongitude = prefs[Keys.CACHED_LONGITUDE] ?: cachedBundle?.longitude,
            weatherValidAtMillis = prefs[Keys.WEATHER_VALID_AT] ?: cachedBundle?.validAtMillis ?: 0L,
            weatherUpdatedAtMillis = prefs[Keys.WEATHER_UPDATED_AT] ?: cachedBundle?.fetchedAtMillis ?: 0L,
            autoRefreshIntervalMinutes = prefs[Keys.AUTO_REFRESH_MINUTES] ?: 60,
            ramHistory = history,
            customization = customization,
            selectedWidgetPreset = parseSelectedWidgetPreset(prefs[Keys.SELECTED_WIDGET_PRESET]),
            githubUpdateRepo = prefs[Keys.GITHUB_UPDATE_REPO] ?: ""
        )
    }

    private fun parseSelectedWidgetPreset(raw: String?): WidgetPresetStyle {
        if (raw.isNullOrBlank()) return WidgetPresetStyle.COMBO_5X2
        return WidgetPresetStyle.entries.firstOrNull { it.name == raw } ?: WidgetPresetStyle.COMBO_5X2
    }

    suspend fun getSettings(): HudStoredSettings = runCatching { settingsFlow.first() }
        .getOrDefault(HudStoredSettings())

    private fun clearWeatherCachePrefs(prefs: androidx.datastore.preferences.core.MutablePreferences) {
        prefs.remove(Keys.CACHED_TEMP_C)
        prefs.remove(Keys.CACHED_HIGH_C)
        prefs.remove(Keys.CACHED_LOW_C)
        prefs.remove(Keys.CACHED_WEATHER_CODE)
        prefs.remove(Keys.CACHED_IS_DAY)
        prefs.remove(Keys.CACHED_CONDITION_LABEL)
        prefs.remove(Keys.CACHED_WEATHER_BUNDLE_JSON)
        prefs.remove(Keys.CACHED_WEATHER_SOURCE)
        prefs.remove(Keys.CACHED_LATITUDE)
        prefs.remove(Keys.CACHED_LONGITUDE)
        prefs[Keys.WEATHER_VALID_AT] = 0L
        prefs[Keys.WEATHER_UPDATED_AT] = 0L
    }

    suspend fun saveCity(city: CityOption) {
        appContext.hudDataStore.edit { prefs ->
            val prevLat = prefs[Keys.CACHED_LATITUDE] ?: prefs[Keys.LATITUDE]
            val prevLon = prefs[Keys.CACHED_LONGITUDE] ?: prefs[Keys.LONGITUDE]
            val sameArea = WeatherQualityValidator.isSameWeatherArea(
                prevLat,
                prevLon,
                city.latitude,
                city.longitude
            )
            prefs[Keys.CITY_NAME] = city.name
            prefs[Keys.LATITUDE] = city.latitude
            prefs[Keys.LONGITUDE] = city.longitude
            prefs[Keys.USE_GPS] = false
            if (!sameArea) {
                clearWeatherCachePrefs(prefs)
            } else {
                prefs[Keys.WEATHER_UPDATED_AT] = 0L
            }

            val existing = WeatherEngine.deserializeCities(prefs[Keys.SAVED_LOCATIONS_JSON]).toMutableList()
            existing.removeAll { it.name.equals(city.name, ignoreCase = true) }
            existing.add(0, city)
            prefs[Keys.SAVED_LOCATIONS_JSON] = WeatherEngine.serializeCities(existing.take(12))
        }
        WeatherFusionEngine.invalidateCoordinateCache()
        lastWeatherAttemptAtMillis = 0L
    }

    suspend fun addSavedLocation(city: CityOption) {
        appContext.hudDataStore.edit { prefs ->
            val existing = WeatherEngine.deserializeCities(prefs[Keys.SAVED_LOCATIONS_JSON]).toMutableList()
            if (existing.none { it.name.equals(city.name, ignoreCase = true) }) {
                existing.add(city)
                prefs[Keys.SAVED_LOCATIONS_JSON] = WeatherEngine.serializeCities(existing.take(12))
            }
        }
    }

    suspend fun removeSavedLocation(cityName: String) {
        appContext.hudDataStore.edit { prefs ->
            val existing = WeatherEngine.deserializeCities(prefs[Keys.SAVED_LOCATIONS_JSON]).toMutableList()
            existing.removeAll { it.name.equals(cityName, ignoreCase = true) }
            prefs[Keys.SAVED_LOCATIONS_JSON] = WeatherEngine.serializeCities(existing)
        }
    }

    suspend fun setUseGps(enabled: Boolean) {
        appContext.hudDataStore.edit { prefs ->
            prefs[Keys.USE_GPS] = enabled
        }
    }

    suspend fun setUse24Hour(use24: Boolean) {
        appContext.hudDataStore.edit { prefs ->
            prefs[Keys.USE_24_HOUR] = use24
        }
    }

    suspend fun setUseFahrenheit(useFahrenheit: Boolean) {
        appContext.hudDataStore.edit { prefs ->
            prefs[Keys.USE_FAHRENHEIT] = useFahrenheit
        }
    }

    suspend fun setWindSpeedUnit(unit: WindSpeedUnit) {
        appContext.hudDataStore.edit { prefs ->
            prefs[Keys.WIND_SPEED_UNIT] = unit.name
        }
    }

    suspend fun setThemeMode(mode: AppThemeMode) {
        appContext.hudDataStore.edit { prefs ->
            prefs[Keys.THEME_MODE] = mode.name
        }
    }

    suspend fun updateCustomization(config: WidgetCustomizationConfig) {
        appContext.hudDataStore.edit { prefs ->
            prefs[Keys.CUSTOM_ACCENT_ARGB] = config.accentColorArgb
            prefs[Keys.CUSTOM_BG_TINT_ARGB] = config.backgroundTintArgb
            prefs[Keys.CUSTOM_FONT_SCALE] = config.fontScale.coerceIn(0.85f, 1.20f)
            prefs[Keys.CUSTOM_SPACING_SCALE] = config.spacingScale.coerceIn(0.85f, 1.20f)
            prefs[Keys.CUSTOM_CORNER_RADIUS_DP] = WidgetCornerRadius.clampDp(config.widgetCornerRadiusDp)
            prefs[Keys.CUSTOM_CLOCK_STYLE] = config.clockStyle.name
            prefs[Keys.CUSTOM_SHOW_SECONDS] = config.showSeconds
            prefs[Keys.CUSTOM_SHOW_LUNAR] = config.showLunarDate
            prefs[Keys.CUSTOM_SHOW_WEATHER] = config.showWeatherSection
            prefs[Keys.CUSTOM_SHOW_BATTERY] = config.showBatteryTab
            prefs[Keys.CUSTOM_SHOW_TEMP] = config.showTempTab
            prefs[Keys.CUSTOM_SHOW_RAM] = config.showRamTab
            prefs[Keys.CUSTOM_SHOW_STORAGE] = config.showStorageTab
        }
    }

    suspend fun updateWidgetCornerRadius(cornerRadiusDp: Int) {
        val clamped = WidgetCornerRadius.clampDp(cornerRadiusDp)
        appContext.hudDataStore.edit { prefs ->
            prefs[Keys.CUSTOM_CORNER_RADIUS_DP] = clamped
        }
    }

    suspend fun setAutoRefreshIntervalMinutes(minutes: Int) {
        appContext.hudDataStore.edit { prefs ->
            prefs[Keys.AUTO_REFRESH_MINUTES] = minutes.coerceAtLeast(0)
        }
    }

    suspend fun setSelectedWidgetPreset(preset: WidgetPresetStyle) {
        appContext.hudDataStore.edit { prefs ->
            prefs[Keys.SELECTED_WIDGET_PRESET] = preset.name
        }
    }

    suspend fun setGithubUpdateRepo(repo: String) {
        appContext.hudDataStore.edit { prefs ->
            prefs[Keys.GITHUB_UPDATE_REPO] = repo.trim()
        }
    }

    suspend fun saveWeatherBundleCache(
        bundle: FullWeatherBundle,
        targetLatitude: Double? = bundle.latitude,
        targetLongitude: Double? = bundle.longitude
    ) {
        val json = WeatherEngine.serializeBundle(bundle)
        appContext.hudDataStore.edit { prefs ->
            prefs[Keys.CACHED_TEMP_C] = bundle.currentTempC
            if (bundle.highTempC != null) {
                prefs[Keys.CACHED_HIGH_C] = bundle.highTempC
            } else {
                prefs.remove(Keys.CACHED_HIGH_C)
            }
            if (bundle.lowTempC != null) {
                prefs[Keys.CACHED_LOW_C] = bundle.lowTempC
            } else {
                prefs.remove(Keys.CACHED_LOW_C)
            }
            prefs[Keys.CACHED_WEATHER_CODE] = bundle.weatherCode
            prefs[Keys.CACHED_IS_DAY] = bundle.isDay
            prefs[Keys.CACHED_CONDITION_LABEL] = bundle.conditionLabel
            prefs[Keys.CACHED_WEATHER_SOURCE] = bundle.source.name
            prefs[Keys.WEATHER_VALID_AT] = bundle.validAtMillis
            prefs[Keys.WEATHER_UPDATED_AT] = bundle.fetchedAtMillis
            if (targetLatitude != null && targetLongitude != null &&
                targetLatitude.isFinite() && targetLongitude.isFinite()
            ) {
                prefs[Keys.CACHED_LATITUDE] = targetLatitude
                prefs[Keys.CACHED_LONGITUDE] = targetLongitude
            }
            if (json.isNotBlank()) {
                prefs[Keys.CACHED_WEATHER_BUNDLE_JSON] = json
            }
        }
    }

    suspend fun saveWeatherCache(
        weather: WeatherResult,
        targetLatitude: Double? = null,
        targetLongitude: Double? = null,
        validAtMillis: Long = System.currentTimeMillis(),
        fetchedAtMillis: Long = System.currentTimeMillis()
    ) {
        appContext.hudDataStore.edit { prefs ->
            prefs[Keys.CACHED_TEMP_C] = weather.currentTempC
            if (weather.highTempC != null) {
                prefs[Keys.CACHED_HIGH_C] = weather.highTempC
            } else {
                prefs.remove(Keys.CACHED_HIGH_C)
            }
            if (weather.lowTempC != null) {
                prefs[Keys.CACHED_LOW_C] = weather.lowTempC
            } else {
                prefs.remove(Keys.CACHED_LOW_C)
            }
            prefs[Keys.CACHED_WEATHER_CODE] = weather.weatherCode
            prefs[Keys.CACHED_IS_DAY] = weather.isDay
            prefs[Keys.CACHED_CONDITION_LABEL] = weather.conditionLabel
            prefs[Keys.WEATHER_VALID_AT] = validAtMillis
            prefs[Keys.WEATHER_UPDATED_AT] = fetchedAtMillis
            if (targetLatitude != null && targetLongitude != null &&
                targetLatitude.isFinite() && targetLongitude.isFinite()
            ) {
                prefs[Keys.CACHED_LATITUDE] = targetLatitude
                prefs[Keys.CACHED_LONGITUDE] = targetLongitude
            }
        }
    }

    private suspend fun recordRamSampleThrottled(ramPercent: Float, seedHistory: List<Float>): List<Float> {
        val list = inMemoryRamHistory ?: seedHistory.toMutableList().also { inMemoryRamHistory = it }
        val clamped = ramPercent.coerceIn(0f, 100f)
        if (list.isEmpty() || abs(list.last() - clamped) >= 1f) {
            list.add(clamped)
            while (list.size > 16) {
                list.removeAt(0)
            }
        }
        val now = System.currentTimeMillis()
        if (now - lastRamPersistAtMillis >= RAM_PERSIST_INTERVAL_MS) {
            lastRamPersistAtMillis = now
            val serialized = list.joinToString(",") { it.toInt().toString() }
            appContext.hudDataStore.edit { prefs ->
                prefs[Keys.RAM_HISTORY] = serialized
            }
        }
        return list.toList()
    }

    fun hasForegroundLocationPermission(): Boolean = gpsSession.hasForegroundPermission()

    fun hasBackgroundLocationPermission(): Boolean = gpsSession.hasBackgroundPermission()

    suspend fun resolveDeviceLocationIfPermitted(
        force: Boolean = false,
        currentSettings: HudStoredSettings? = null,
        isBackground: Boolean = false
    ): CityOption? {
        return when (
            val outcome = resolveDeviceLocationWithOutcome(
                force = force,
                currentSettings = currentSettings,
                isBackground = isBackground
            )
        ) {
            is LocationResolveOutcome.Updated -> outcome.city
            else -> null
        }
    }

    /**
     * Pipeline step 1-3:
     * Android (GPS / Network / Passive) -> LocFix + GpsSession -> WeatherRepository BigDataCloud reverse geocoding.
     */
    suspend fun resolveDeviceLocationWithOutcome(
        force: Boolean = false,
        currentSettings: HudStoredSettings? = null,
        activeTimeoutOverrideMs: Long? = null,
        isBackground: Boolean = false
    ): LocationResolveOutcome = withContext(Dispatchers.IO) {
        val fixOutcome = gpsSession.acquireFix(
            force = force,
            activeTimeoutOverrideMs = activeTimeoutOverrideMs,
            isBackground = isBackground
        )
        val fix = when (fixOutcome) {
            is GpsSessionOutcome.Acquired -> fixOutcome.fix
            GpsSessionOutcome.PermissionMissing -> return@withContext LocationResolveOutcome.PermissionMissing
            GpsSessionOutcome.BackgroundPermissionMissing -> return@withContext LocationResolveOutcome.BackgroundPermissionMissing
            GpsSessionOutcome.LocationDisabled -> return@withContext LocationResolveOutcome.LocationDisabled
            GpsSessionOutcome.FixUnavailable -> return@withContext LocationResolveOutcome.FixUnavailable
        }

        val base = currentSettings ?: getSettings()
        val movedSignificantly = abs(fix.latitude - base.latitude) > 0.003 ||
            abs(fix.longitude - base.longitude) > 0.003
        val farMoved = abs(fix.latitude - base.latitude) > 0.035 ||
            abs(fix.longitude - base.longitude) > 0.035
        val unresolvedName = base.cityName.isBlank() || base.cityName == "Vị trí hiện tại"
        val needsGranularUpgrade = base.useGpsLocation && !WeatherRepository.hasGranularPlaceLabel(base.cityName)

        if (!force && !movedSignificantly && !unresolvedName && !needsGranularUpgrade) {
            return@withContext LocationResolveOutcome.Updated(
                city = CityOption(
                    name = base.cityName,
                    region = "",
                    country = "",
                    latitude = base.latitude,
                    longitude = base.longitude
                ),
                moved = false
            )
        }

        // Convert coordinates (latitude, longitude) -> Vietnamese place name via BigDataCloud
        val geocodedName = weatherRepository.resolvePlaceNameByCoordinates(fix.latitude, fix.longitude)
        val cityName = geocodedName
            ?: findNearestPresetCity(fix.latitude, fix.longitude)
            ?: if (farMoved) {
                "Vị trí hiện tại"
            } else {
                base.cityName.ifBlank { "Vị trí hiện tại" }
            }

        val resolved = CityOption(
            name = cityName,
            region = "",
            country = "",
            latitude = fix.latitude,
            longitude = fix.longitude
        )
        val nameChanged = !resolved.name.equals(base.cityName, ignoreCase = true)
        val cacheAreaChanged = !WeatherQualityValidator.isSameWeatherArea(
            base.cachedLatitude ?: base.latitude,
            base.cachedLongitude ?: base.longitude,
            resolved.latitude,
            resolved.longitude
        )
        appContext.hudDataStore.edit { prefs ->
            prefs[Keys.CITY_NAME] = resolved.name
            prefs[Keys.LATITUDE] = resolved.latitude
            prefs[Keys.LONGITUDE] = resolved.longitude
            if (farMoved || cacheAreaChanged) {
                clearWeatherCachePrefs(prefs)
            } else if (movedSignificantly) {
                prefs[Keys.WEATHER_UPDATED_AT] = 0L
            }
        }
        if (farMoved || cacheAreaChanged) {
            WeatherFusionEngine.invalidateCoordinateCache()
            lastWeatherAttemptAtMillis = 0L
        }
        LocationResolveOutcome.Updated(
            city = resolved,
            moved = movedSignificantly || nameChanged
        )
    }

    private fun findNearestPresetCity(lat: Double, lon: Double): String? {
        var bestCity: String? = null
        var bestDistDeg = Double.MAX_VALUE
        for (preset in WeatherServiceClient.presetVietnamCities) {
            val dist = hypot(preset.latitude - lat, preset.longitude - lon)
            if (dist < bestDistDeg) {
                bestDistDeg = dist
                bestCity = preset.name
            }
        }
        // ~0.20 degrees ≈ 22 km radius
        return if (bestDistDeg <= 0.20) bestCity else null
    }

    fun buildInstantLocalState(): HudTelemetryState {
        val snapshot = telemetryReader(appContext).also { lastKnownTelemetrySnapshot = it }
        val cal = Calendar.getInstance()
        val hour = cal.get(Calendar.HOUR_OF_DAY)
        val minute = cal.get(Calendar.MINUTE)
        val second = cal.get(Calendar.SECOND)
        val hourOfDay = cal.get(Calendar.HOUR_OF_DAY)
        val isDayNow = hourOfDay in 6..17
        return HudTelemetryState(
            hourText = String.format(Locale.US, "%02d", hour),
            minuteText = String.format(Locale.US, "%02d", minute),
            second = second,
            use24Hour = true,
            gregorianDateText = VietnameseLunarCalendar.formatGregorianVietnamese(cal),
            lunarDateText = VietnameseLunarCalendar.formatLunarVietnamese(cal),
            isDay = isDayNow,
            weatherEffect = if (isDayNow) WeatherEffectType.PARTLY_CLOUDY else WeatherEffectType.NIGHT_SKY,
            batteryPercent = snapshot.batteryPercent,
            isCharging = snapshot.isCharging,
            batteryTempC = snapshot.batteryTempC,
            batteryVoltageMv = snapshot.batteryVoltageMv,
            batteryTechnology = snapshot.batteryTechnology,
            batteryHealthLabel = snapshot.batteryHealthLabel,
            chargeSourceLabel = snapshot.chargeSourceLabel,
            socTempC = snapshot.socTempC,
            deviceTempLabel = snapshot.deviceTempLabel,
            thermalStatusLabel = snapshot.thermalStatusLabel,
            ramUsedPercent = snapshot.ramUsedPercent,
            ramUsedGb = snapshot.ramUsedGb,
            ramTotalGb = snapshot.ramTotalGb,
            ramFreeGb = snapshot.ramFreeGb,
            isLowRamState = snapshot.isLowRamState,
            storageUsedPercent = snapshot.storageUsedPercent,
            storageUsedGb = snapshot.storageUsedGb,
            storageFreeGb = snapshot.storageFreeGb,
            storageTotalGb = snapshot.storageTotalGb,
            batteryAvailable = snapshot.batteryAvailable,
            batteryTempAvailable = snapshot.batteryTempAvailable,
            ramAvailable = snapshot.ramAvailable,
            storageAvailable = snapshot.storageAvailable,
            thermalStatusAvailable = snapshot.thermalStatusAvailable,
            batteryLastUpdatedMs = snapshot.batteryLastUpdatedMs,
            tempLastUpdatedMs = snapshot.tempLastUpdatedMs,
            ramLastUpdatedMs = snapshot.ramLastUpdatedMs,
            storageLastUpdatedMs = snapshot.storageLastUpdatedMs,
            batterySourceLabel = snapshot.batterySourceLabel,
            cpuTempSourceLabel = snapshot.cpuTempSourceLabel,
            ramSourceLabel = snapshot.ramSourceLabel,
            storageSourceLabel = snapshot.storageSourceLabel,
            isBatteryStale = snapshot.isBatteryStale,
            isTempStale = snapshot.isTempStale,
            isRamStale = snapshot.isRamStale,
            isStorageStale = snapshot.isStorageStale,
            monitorModeLabel = snapshot.monitorModeLabel
        )
    }

    internal data class ResolvedCachedWeather(
        val activeBundle: FullWeatherBundle?,
        val tempC: Int?,
        val highC: Int?,
        val lowC: Int?,
        val weatherCode: Int,
        val isDay: Boolean,
        val conditionLabel: String,
        val weatherSource: WeatherDataSource,
        val validAtMillis: Long,
        val updatedAtMillis: Long,
        val isStale: Boolean,
        val isFromCache: Boolean
    )

    internal fun resolveCoordinateScopedCache(
        settings: HudStoredSettings,
        nowMillis: Long
    ): ResolvedCachedWeather {
        val rawBundle = settings.cachedWeatherBundle
        val cacheLat = settings.cachedLatitude ?: rawBundle?.latitude
        val cacheLon = settings.cachedLongitude ?: rawBundle?.longitude
        val matchesArea = WeatherQualityValidator.isSameWeatherArea(
            cacheLat,
            cacheLon,
            settings.latitude,
            settings.longitude
        )
        val fetchedAt = settings.weatherUpdatedAtMillis.takeIf { it > 0L }
            ?: rawBundle?.fetchedAtMillis?.takeIf { it > 0L }
            ?: 0L
        val validAt = rawBundle?.validAtMillis?.takeIf { it > 0L }
            ?: settings.weatherValidAtMillis.takeIf { it > 0L }
            ?: 0L

        val tempCandidate = settings.cachedTempC ?: rawBundle?.currentTempC
        // Safe legacy schema rule: reject old cache lacking reliable coordinates or timestamps
        if (!matchesArea || tempCandidate == null || validAt <= 0L || fetchedAt <= 0L) {
            return ResolvedCachedWeather(
                activeBundle = null,
                tempC = null,
                highC = null,
                lowC = null,
                weatherCode = 2,
                isDay = true,
                conditionLabel = "Chưa có dữ liệu",
                weatherSource = WeatherDataSource.UNAVAILABLE,
                validAtMillis = 0L,
                updatedAtMillis = 0L,
                isStale = false,
                isFromCache = false
            )
        }

        val fetchAgeMs = nowMillis - fetchedAt
        val validAgeMs = nowMillis - validAt
        val staleWindowMs = maxOf(
            settings.autoRefreshIntervalMinutes.coerceAtLeast(15) * 60_000L,
            45L * 60_000L
        )
        val isStale = fetchAgeMs < 0L ||
            fetchAgeMs > staleWindowMs ||
            validAgeMs > WeatherQualityValidator.FORECAST_MAX_PAST_AGE_MS
        val isFromCache = fetchAgeMs > 15L * 60_000L || isStale

        val savedEnumSource = rawBundle?.source ?: settings.cachedWeatherSource?.let { name ->
            runCatching { WeatherDataSource.valueOf(name) }.getOrNull()
        }
        val resolvedSource = when {
            isStale -> WeatherDataSource.CACHED_OFFLINE
            savedEnumSource != null && savedEnumSource != WeatherDataSource.UNAVAILABLE -> savedEnumSource
            else -> WeatherDataSource.CACHED_OFFLINE
        }

        return ResolvedCachedWeather(
            activeBundle = rawBundle,
            tempC = tempCandidate,
            highC = settings.cachedHighC ?: rawBundle?.highTempC,
            lowC = settings.cachedLowC ?: rawBundle?.lowTempC,
            weatherCode = rawBundle?.weatherCode ?: settings.cachedWeatherCode,
            isDay = rawBundle?.isDay ?: settings.cachedIsDay,
            conditionLabel = rawBundle?.conditionLabel ?: settings.cachedConditionLabel,
            weatherSource = resolvedSource,
            validAtMillis = validAt,
            updatedAtMillis = fetchedAt,
            isStale = isStale,
            isFromCache = isFromCache
        )
    }

    /**
     * Pure clock-only state builder for minute ticks and clock/date/timezone syncs.
     * Makes ZERO network calls, ZERO GPS calls, ZERO telemetryReader reads, and ZERO DataStore writes.
     */
    suspend fun buildClockOnlyState(nowMillis: Long = System.currentTimeMillis()): HudTelemetryState {
        val settings = getSettings()
        val cal = Calendar.getInstance().apply { timeInMillis = nowMillis }
        val hour = if (settings.use24Hour) {
            cal.get(Calendar.HOUR_OF_DAY)
        } else {
            val h = cal.get(Calendar.HOUR)
            if (h == 0) 12 else h
        }
        val minute = cal.get(Calendar.MINUTE)
        val second = cal.get(Calendar.SECOND)

        val scopedCache = resolveCoordinateScopedCache(settings, nowMillis)
        val activeBundle = scopedCache.activeBundle

        val snapshot = lastKnownTelemetrySnapshot
        val ramHistory = inMemoryRamHistory?.toList() ?: settings.ramHistory

        return HudTelemetryState(
            hourText = String.format(Locale.US, "%02d", hour),
            minuteText = String.format(Locale.US, "%02d", minute),
            second = second,
            use24Hour = settings.use24Hour,
            gregorianDateText = VietnameseLunarCalendar.formatGregorianVietnamese(cal),
            lunarDateText = VietnameseLunarCalendar.formatLunarVietnamese(cal),
            locationName = settings.cityName,
            latitude = settings.latitude,
            longitude = settings.longitude,
            useGpsLocation = settings.useGpsLocation,
            savedLocations = settings.savedLocations,
            currentTempC = scopedCache.tempC,
            apparentTempC = activeBundle?.apparentTempC,
            highTempC = scopedCache.highC,
            lowTempC = scopedCache.lowC,
            humidityPercent = activeBundle?.humidityPercent,
            windSpeedKmh = activeBundle?.windSpeedKmh,
            windDirectionDeg = activeBundle?.windDirectionDeg,
            surfacePressureHpa = activeBundle?.surfacePressureHpa,
            precipitationProbPercent = activeBundle?.precipitationProbPercent,
            precipitationMm = activeBundle?.precipitationMm,
            uvIndex = activeBundle?.uvIndex,
            sunriseLabel = activeBundle?.sunriseLabel ?: "--:--",
            sunsetLabel = activeBundle?.sunsetLabel ?: "--:--",
            weatherCode = scopedCache.weatherCode,
            isDay = scopedCache.isDay,
            weatherEffect = WeatherEffectType.fromWmoCode(scopedCache.weatherCode, scopedCache.isDay),
            weatherConditionLabel = scopedCache.conditionLabel,
            weatherSource = scopedCache.weatherSource,
            weatherSourceSummary = activeBundle?.sourceSummary.orEmpty(),
            hourlyForecast = activeBundle?.hourly.orEmpty(),
            dailyForecast = activeBundle?.daily.orEmpty(),
            weatherValidAtMillis = scopedCache.validAtMillis,
            weatherUpdatedAtMillis = scopedCache.updatedAtMillis,
            isWeatherStale = scopedCache.isStale,
            isWeatherFromCache = scopedCache.isFromCache,
            autoRefreshIntervalMinutes = settings.autoRefreshIntervalMinutes,
            batteryPercent = snapshot?.batteryPercent ?: 0,
            isCharging = snapshot?.isCharging ?: false,
            batteryTempC = snapshot?.batteryTempC ?: 0f,
            batteryVoltageMv = snapshot?.batteryVoltageMv ?: 0,
            batteryTechnology = snapshot?.batteryTechnology ?: "--",
            batteryHealthLabel = snapshot?.batteryHealthLabel ?: "Không xác định",
            chargeSourceLabel = snapshot?.chargeSourceLabel ?: "Không xác định",
            socTempC = snapshot?.socTempC,
            deviceTempLabel = snapshot?.deviceTempLabel ?: "Android OS giới hạn đọc cảm biến SoC trực tiếp",
            thermalStatusLabel = snapshot?.thermalStatusLabel ?: "Không khả dụng",
            ramUsedPercent = snapshot?.ramUsedPercent ?: 0,
            ramUsedGb = snapshot?.ramUsedGb ?: 0f,
            ramTotalGb = snapshot?.ramTotalGb ?: 0f,
            ramFreeGb = snapshot?.ramFreeGb ?: 0f,
            isLowRamState = snapshot?.isLowRamState ?: false,
            ramHistory = ramHistory,
            storageUsedPercent = snapshot?.storageUsedPercent ?: 0,
            storageUsedGb = snapshot?.storageUsedGb ?: 0f,
            storageFreeGb = snapshot?.storageFreeGb ?: 0f,
            storageTotalGb = snapshot?.storageTotalGb ?: 0f,
            useFahrenheit = settings.useFahrenheit,
            windSpeedUnit = settings.windSpeedUnit,
            themeMode = settings.themeMode,
            panelOpacity = settings.panelOpacity,
            customization = settings.customization,
            lastUpdatedMillis = nowMillis,
            batteryAvailable = snapshot?.batteryAvailable ?: false,
            batteryTempAvailable = snapshot?.batteryTempAvailable ?: false,
            ramAvailable = snapshot?.ramAvailable ?: false,
            storageAvailable = snapshot?.storageAvailable ?: false,
            thermalStatusAvailable = snapshot?.thermalStatusAvailable ?: false,
            batteryLastUpdatedMs = snapshot?.batteryLastUpdatedMs ?: 0L,
            tempLastUpdatedMs = snapshot?.tempLastUpdatedMs ?: 0L,
            ramLastUpdatedMs = snapshot?.ramLastUpdatedMs ?: 0L,
            storageLastUpdatedMs = snapshot?.storageLastUpdatedMs ?: 0L,
            batterySourceLabel = snapshot?.batterySourceLabel.orEmpty(),
            cpuTempSourceLabel = snapshot?.cpuTempSourceLabel.orEmpty(),
            ramSourceLabel = snapshot?.ramSourceLabel.orEmpty(),
            storageSourceLabel = snapshot?.storageSourceLabel.orEmpty(),
            isBatteryStale = snapshot?.isBatteryStale ?: false,
            isTempStale = snapshot?.isTempStale ?: false,
            isRamStale = snapshot?.isRamStale ?: false,
            isStorageStale = snapshot?.isStorageStale ?: false,
            monitorModeLabel = snapshot?.monitorModeLabel.orEmpty()
        )
    }

    suspend fun buildCurrentHudState(
        forceWeatherRefresh: Boolean = false,
        allowNetworkWeatherFetch: Boolean = true,
        skipGpsCheck: Boolean = false,
        isBackground: Boolean = false
    ): HudTelemetryState {
        var settings = getSettings()
        var locationChanged = false
        if (allowNetworkWeatherFetch && settings.useGpsLocation && !skipGpsCheck) {
            val outcome = runCatching {
                resolveDeviceLocationWithOutcome(
                    force = forceWeatherRefresh,
                    currentSettings = settings,
                    isBackground = isBackground
                )
            }.getOrNull()
            if (outcome is LocationResolveOutcome.Updated) {
                if (outcome.moved) {
                    locationChanged = true
                    settings = getSettings()
                } else {
                    settings = settings.copy(
                        cityName = outcome.city.name,
                        latitude = outcome.city.latitude,
                        longitude = outcome.city.longitude
                    )
                }
            }
        }

        val snapshot = withContext(Dispatchers.Default) {
            telemetryReader(appContext).also { lastKnownTelemetrySnapshot = it }
        }
        val ramHistory = recordRamSampleThrottled(snapshot.ramUsedPercent.toFloat(), settings.ramHistory)

        val now = System.currentTimeMillis()
        val scopedCache = resolveCoordinateScopedCache(settings, now)
        var activeBundle = scopedCache.activeBundle
        var tempC = scopedCache.tempC
        var highC = scopedCache.highC
        var lowC = scopedCache.lowC
        var weatherCode = scopedCache.weatherCode
        var isDay = scopedCache.isDay
        var conditionLabel = scopedCache.conditionLabel
        var weatherValidAt = scopedCache.validAtMillis
        var weatherUpdatedAt = scopedCache.updatedAtMillis
        var weatherSource = scopedCache.weatherSource
        var isWeatherStale = scopedCache.isStale
        var isWeatherFromCache = scopedCache.isFromCache
        var weatherError: String? = null

        val weatherAgeMs = if (weatherUpdatedAt > 0L) now - weatherUpdatedAt else Long.MAX_VALUE
        val shouldAutoRefresh = settings.autoRefreshIntervalMinutes > 0 &&
            weatherAgeMs > settings.autoRefreshIntervalMinutes * 60_000L
        val backoffElapsed = (now - lastWeatherAttemptAtMillis) >= WEATHER_FAILURE_BACKOFF_MS
        val needsWeatherFetch = forceWeatherRefresh ||
            locationChanged ||
            (allowNetworkWeatherFetch && (tempC == null || activeBundle == null || shouldAutoRefresh) && backoffElapsed)

        if (needsWeatherFetch) {
            lastWeatherAttemptAtMillis = now
            weatherRepository.fetchWeatherByCoordinates(
                latitude = settings.latitude,
                longitude = settings.longitude,
                forceRefresh = forceWeatherRefresh,
                allowNetwork = allowNetworkWeatherFetch
            ).onSuccess { bundle ->
                activeBundle = bundle
                tempC = bundle.currentTempC
                highC = bundle.highTempC
                lowC = bundle.lowTempC
                weatherCode = bundle.weatherCode
                isDay = bundle.isDay
                conditionLabel = bundle.conditionLabel
                weatherSource = bundle.source
                weatherValidAt = bundle.validAtMillis
                weatherUpdatedAt = bundle.fetchedAtMillis
                isWeatherStale = false
                isWeatherFromCache = false
                saveWeatherBundleCache(
                    bundle = bundle,
                    targetLatitude = settings.latitude,
                    targetLongitude = settings.longitude
                )
            }.onFailure { err ->
                val onlineErr = WeatherQualityValidator.sanitizeDiagnosticMessage(
                    err.localizedMessage ?: err.message ?: "Không thể tải dữ liệu thời tiết"
                )
                weatherError = onlineErr
                if (tempC != null) {
                    // All 3 online sources failed: keep transparent same-coordinate stale cache
                    weatherSource = WeatherDataSource.CACHED_OFFLINE
                    isWeatherStale = true
                    isWeatherFromCache = true
                } else {
                    activeBundle = null
                    tempC = null
                    highC = null
                    lowC = null
                    weatherCode = 2
                    isDay = true
                    conditionLabel = "Chưa có dữ liệu"
                    weatherSource = WeatherDataSource.UNAVAILABLE
                    weatherValidAt = 0L
                    weatherUpdatedAt = 0L
                    isWeatherStale = false
                    isWeatherFromCache = false
                }
            }
        }

        val cal = Calendar.getInstance()
        val hour = if (settings.use24Hour) {
            cal.get(Calendar.HOUR_OF_DAY)
        } else {
            val h = cal.get(Calendar.HOUR)
            if (h == 0) 12 else h
        }
        val minute = cal.get(Calendar.MINUTE)
        val second = cal.get(Calendar.SECOND)

        return HudTelemetryState(
            hourText = String.format(Locale.US, "%02d", hour),
            minuteText = String.format(Locale.US, "%02d", minute),
            second = second,
            use24Hour = settings.use24Hour,
            gregorianDateText = VietnameseLunarCalendar.formatGregorianVietnamese(cal),
            lunarDateText = VietnameseLunarCalendar.formatLunarVietnamese(cal),
            locationName = settings.cityName,
            latitude = settings.latitude,
            longitude = settings.longitude,
            useGpsLocation = settings.useGpsLocation,
            savedLocations = settings.savedLocations,
            currentTempC = tempC,
            apparentTempC = activeBundle?.apparentTempC,
            highTempC = highC,
            lowTempC = lowC,
            humidityPercent = activeBundle?.humidityPercent,
            windSpeedKmh = activeBundle?.windSpeedKmh,
            windDirectionDeg = activeBundle?.windDirectionDeg,
            surfacePressureHpa = activeBundle?.surfacePressureHpa,
            precipitationProbPercent = activeBundle?.precipitationProbPercent,
            precipitationMm = activeBundle?.precipitationMm,
            uvIndex = activeBundle?.uvIndex,
            sunriseLabel = activeBundle?.sunriseLabel ?: "--:--",
            sunsetLabel = activeBundle?.sunsetLabel ?: "--:--",
            weatherCode = weatherCode,
            isDay = isDay,
            weatherEffect = WeatherEffectType.fromWmoCode(weatherCode, isDay),
            weatherConditionLabel = conditionLabel,
            weatherSource = weatherSource,
            weatherSourceSummary = activeBundle?.sourceSummary.orEmpty(),
            hourlyForecast = activeBundle?.hourly.orEmpty(),
            dailyForecast = activeBundle?.daily.orEmpty(),
            weatherError = weatherError,
            weatherValidAtMillis = weatherValidAt,
            weatherUpdatedAtMillis = weatherUpdatedAt,
            isWeatherStale = isWeatherStale,
            isWeatherFromCache = isWeatherFromCache,
            autoRefreshIntervalMinutes = settings.autoRefreshIntervalMinutes,
            batteryPercent = snapshot.batteryPercent,
            isCharging = snapshot.isCharging,
            batteryTempC = snapshot.batteryTempC,
            batteryVoltageMv = snapshot.batteryVoltageMv,
            batteryTechnology = snapshot.batteryTechnology,
            batteryHealthLabel = snapshot.batteryHealthLabel,
            chargeSourceLabel = snapshot.chargeSourceLabel,
            socTempC = snapshot.socTempC,
            deviceTempLabel = snapshot.deviceTempLabel,
            thermalStatusLabel = snapshot.thermalStatusLabel,
            ramUsedPercent = snapshot.ramUsedPercent,
            ramUsedGb = snapshot.ramUsedGb,
            ramTotalGb = snapshot.ramTotalGb,
            ramFreeGb = snapshot.ramFreeGb,
            isLowRamState = snapshot.isLowRamState,
            ramHistory = ramHistory,
            storageUsedPercent = snapshot.storageUsedPercent,
            storageUsedGb = snapshot.storageUsedGb,
            storageFreeGb = snapshot.storageFreeGb,
            storageTotalGb = snapshot.storageTotalGb,
            useFahrenheit = settings.useFahrenheit,
            windSpeedUnit = settings.windSpeedUnit,
            themeMode = settings.themeMode,
            panelOpacity = settings.panelOpacity,
            customization = settings.customization,
            lastUpdatedMillis = now,
            batteryAvailable = snapshot.batteryAvailable,
            batteryTempAvailable = snapshot.batteryTempAvailable,
            ramAvailable = snapshot.ramAvailable,
            storageAvailable = snapshot.storageAvailable,
            thermalStatusAvailable = snapshot.thermalStatusAvailable,
            batteryLastUpdatedMs = snapshot.batteryLastUpdatedMs,
            tempLastUpdatedMs = snapshot.tempLastUpdatedMs,
            ramLastUpdatedMs = snapshot.ramLastUpdatedMs,
            storageLastUpdatedMs = snapshot.storageLastUpdatedMs,
            batterySourceLabel = snapshot.batterySourceLabel,
            cpuTempSourceLabel = snapshot.cpuTempSourceLabel,
            ramSourceLabel = snapshot.ramSourceLabel,
            storageSourceLabel = snapshot.storageSourceLabel,
            isBatteryStale = snapshot.isBatteryStale,
            isTempStale = snapshot.isTempStale,
            isRamStale = snapshot.isRamStale,
            isStorageStale = snapshot.isStorageStale,
            monitorModeLabel = snapshot.monitorModeLabel
        )
    }
}
