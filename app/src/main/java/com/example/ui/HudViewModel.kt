package com.example.ui

import android.app.Application
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.BuildConfig
import com.example.background.HudBackgroundSyncWorker
import com.example.data.ApkInstallLaunchResult
import com.example.data.AppUpdateCheckResult
import com.example.data.AppUpdateChecker
import com.example.data.HudPreferencesRepository
import com.example.data.WeatherServiceClient
import com.example.model.AppThemeMode
import com.example.model.CityOption
import com.example.model.HudTelemetryState
import com.example.model.WeatherDataSource
import com.example.model.WeatherEffectType
import com.example.model.WidgetCornerRadius
import com.example.model.WidgetCustomizationConfig
import com.example.model.WidgetPresetStyle
import com.example.model.WindSpeedUnit
import com.example.system.SystemMonitorEngine
import com.example.util.DeviceAppLauncher
import com.example.util.VietnameseLunarCalendar
import com.example.weather.HtcWeatherAssets
import com.example.weather.WeatherApiComClient
import com.example.weather.WeatherApiKeyStatus
import com.example.weather.WeatherApiKeyStore
import com.example.weather.WeatherApiKeyTestResult
import com.example.weather.WeatherFusionEngine
import com.example.widget.HonorGlassMode
import com.example.widget.SystemHudWidgetProvider
import com.example.widget.WidgetCoordinator
import com.example.widget.WidgetScheduleManager
import com.example.widget.WidgetUpdateScheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Calendar
import java.util.Locale
import kotlin.math.abs

data class HudDashboardUiState(
    val hudState: HudTelemetryState = HudTelemetryState(),
    val previewWeatherOverride: WeatherEffectType? = null,
    val previewIsDayOverride: Boolean? = null,
    val searchQuery: String = "",
    val searchResults: List<CityOption> = emptyList(),
    val isSearching: Boolean = false,
    val isRefreshingWeather: Boolean = false,
    val isPinSupported: Boolean = false,
    val statusMessage: String? = null,
    val statusActionLocationSettings: Boolean = false,
    val statusActionAppSettings: Boolean = false,
    val githubUpdateRepo: String = "",
    val isCheckingAppUpdate: Boolean = false,
    val appUpdateResult: AppUpdateCheckResult? = null,
    val isDownloadingAppUpdate: Boolean = false,
    val appUpdateDownloadProgress: Int = 0,
    val downloadedUpdateApkPath: String? = null,
    val downloadedUpdateApkSha256: String? = null,
    val honorLauncherGlass: Boolean = false,
    val isHonorDevice: Boolean = false,
    val weatherApiKeyStatus: WeatherApiKeyStatus = WeatherApiKeyStatus.NOT_CONFIGURED,
    val weatherApiKeyMasked: String = "",
    val weatherApiKeyStatusMessage: String? = null,
    val isTestingWeatherApiKey: Boolean = false,
    val selectedWidgetPreset: WidgetPresetStyle = WidgetPresetStyle.COMBO_5X2,
    val pinnedPresets: Set<WidgetPresetStyle> = emptySet()
)

class HudViewModel(application: Application) : AndroidViewModel(application) {

    private val repo = HudPreferencesRepository(application)
    private val _uiState = MutableStateFlow(HudDashboardUiState())
    val uiState: StateFlow<HudDashboardUiState> = _uiState.asStateFlow()

    private var tickerJob: Job? = null
    private var searchJob: Job? = null
    private var resumeLocationJob: Job? = null
    private var apkDownloadJob: Job? = null
    private var isForegroundActive = false

    @Volatile
    private var lastWidgetClockSyncEpochMinute: Long = -1L

    @Volatile
    private var lastTelemetryReadElapsedMs: Long = 0L

    @Volatile
    private var lastResumeGpsCheckElapsedMs: Long = 0L

    private var cornerRadiusPersistJob: Job? = null

    @Volatile
    private var pendingCornerRadiusDp: Int? = null

    init {
        val cal = Calendar.getInstance()
        val hourOfDay = cal.get(Calendar.HOUR_OF_DAY)
        val isDayNow = hourOfDay in 6..17
        val initialClockState = HudTelemetryState(
            hourText = String.format(Locale.US, "%02d", hourOfDay),
            minuteText = String.format(Locale.US, "%02d", cal.get(Calendar.MINUTE)),
            second = cal.get(Calendar.SECOND),
            use24Hour = true,
            gregorianDateText = VietnameseLunarCalendar.formatGregorianVietnamese(cal),
            lunarDateText = VietnameseLunarCalendar.formatLunarVietnamese(cal),
            isDay = isDayNow,
            weatherEffect = if (isDayNow) WeatherEffectType.PARTLY_CLOUDY else WeatherEffectType.NIGHT_SKY
        )
        _uiState.value = HudDashboardUiState(
            hudState = initialClockState,
            honorLauncherGlass = HonorGlassMode.isEnabled(application),
            isHonorDevice = HonorGlassMode.isHonorDeviceNow(),
            weatherApiKeyStatus = WeatherApiKeyStore.getStatus(application),
            weatherApiKeyMasked = WeatherApiKeyStore.getMaskedPreview(application),
            weatherApiKeyStatusMessage = WeatherApiKeyStore.getStatusMessage(application)
        )

        observeSettings()
        observeSystemTelemetry()
        SystemMonitorEngine.getInstance(application).start()
        viewModelScope.launch {
            val initResult = withContext(Dispatchers.IO) {
                HtcWeatherAssets.ensureLoaded(application)
                val manager = AppWidgetManager.getInstance(application)
                val pinSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                    manager.isRequestPinAppWidgetSupported
                val pinned = queryPinnedPresets(application)
                val instantLocal = runCatching { repo.buildInstantLocalState() }.getOrNull()
                Triple(instantLocal, pinSupported, pinned)
            }
            val (instantLocal, pinSupported, pinned) = initResult
            if (instantLocal != null) {
                lastTelemetryReadElapsedMs = SystemClock.elapsedRealtime()
            }
            _uiState.update { current ->
                val cur = current.hudState
                val nextHud = if (instantLocal != null) {
                    cur.copy(
                        batteryPercent = instantLocal.batteryPercent,
                        isCharging = instantLocal.isCharging,
                        batteryTempC = instantLocal.batteryTempC,
                        batteryVoltageMv = instantLocal.batteryVoltageMv,
                        batteryTechnology = instantLocal.batteryTechnology,
                        batteryHealthLabel = instantLocal.batteryHealthLabel,
                        chargeSourceLabel = instantLocal.chargeSourceLabel,
                        socTempC = instantLocal.socTempC,
                        deviceTempLabel = instantLocal.deviceTempLabel,
                        thermalStatusLabel = instantLocal.thermalStatusLabel,
                        ramUsedPercent = instantLocal.ramUsedPercent,
                        ramUsedGb = instantLocal.ramUsedGb,
                        ramTotalGb = instantLocal.ramTotalGb,
                        ramFreeGb = instantLocal.ramFreeGb,
                        isLowRamState = instantLocal.isLowRamState,
                        storageUsedPercent = instantLocal.storageUsedPercent,
                        storageUsedGb = instantLocal.storageUsedGb,
                        storageFreeGb = instantLocal.storageFreeGb,
                        storageTotalGb = instantLocal.storageTotalGb,
                        batteryAvailable = instantLocal.batteryAvailable,
                        batteryTempAvailable = instantLocal.batteryTempAvailable,
                        ramAvailable = instantLocal.ramAvailable,
                        storageAvailable = instantLocal.storageAvailable,
                        thermalStatusAvailable = instantLocal.thermalStatusAvailable,
                        batteryLastUpdatedMs = instantLocal.batteryLastUpdatedMs,
                        tempLastUpdatedMs = instantLocal.tempLastUpdatedMs,
                        ramLastUpdatedMs = instantLocal.ramLastUpdatedMs,
                        storageLastUpdatedMs = instantLocal.storageLastUpdatedMs,
                        batterySourceLabel = instantLocal.batterySourceLabel,
                        cpuTempSourceLabel = instantLocal.cpuTempSourceLabel,
                        ramSourceLabel = instantLocal.ramSourceLabel,
                        storageSourceLabel = instantLocal.storageSourceLabel,
                        isBatteryStale = instantLocal.isBatteryStale,
                        isTempStale = instantLocal.isTempStale,
                        isRamStale = instantLocal.isRamStale,
                        isStorageStale = instantLocal.isStorageStale,
                        monitorModeLabel = instantLocal.monitorModeLabel
                    )
                } else {
                    cur
                }
                current.copy(
                    hudState = nextHud,
                    isPinSupported = pinSupported,
                    pinnedPresets = pinned
                )
            }
            refreshAll(forceWeather = false)
        }
    }

    fun setForegroundActive(active: Boolean) {
        if (isForegroundActive == active) return
        isForegroundActive = active
        SystemMonitorEngine.getInstance(getApplication()).setUiForegroundActive(active)
        if (active) {
            startLiveTicker()
        } else {
            tickerJob?.cancel()
            tickerJob = null
        }
    }

    fun syncClockNow() {
        val context = getApplication<Application>()
        WidgetScheduleManager.syncScheduleState(context)
        SystemMonitorEngine.getInstance(context).onAppResume()
        refreshPinnedPresets()

        val cal = Calendar.getInstance()
        val currentHud = _uiState.value.hudState
        val hour = if (currentHud.use24Hour) {
            cal.get(Calendar.HOUR_OF_DAY)
        } else {
            val h = cal.get(Calendar.HOUR)
            if (h == 0) 12 else h
        }
        val minute = cal.get(Calendar.MINUTE)
        val nextHourText = String.format(Locale.US, "%02d", hour)
        val nextMinuteText = String.format(Locale.US, "%02d", minute)
        val nextGregorian = VietnameseLunarCalendar.formatGregorianVietnamese(cal)
        val nextLunar = VietnameseLunarCalendar.formatLunarVietnamese(cal)

        val clockChanged = nextHourText != currentHud.hourText ||
            nextMinuteText != currentHud.minuteText ||
            nextGregorian != currentHud.gregorianDateText ||
            nextLunar != currentHud.lunarDateText

        if (clockChanged) {
            _uiState.update { state ->
                val nextHud = withClockFlipTransition(
                    current = state.hudState,
                    next = state.hudState.copy(
                        hourText = nextHourText,
                        minuteText = nextMinuteText,
                        gregorianDateText = nextGregorian,
                        lunarDateText = nextLunar
                    )
                )
                state.copy(hudState = nextHud)
            }
        }

        syncWidgetClocksForCurrentMinute(context)
        val nowElapsed = SystemClock.elapsedRealtime()
        if (currentHud.useGpsLocation &&
            resumeLocationJob?.isActive != true &&
            (lastResumeGpsCheckElapsedMs <= 0L || (nowElapsed - lastResumeGpsCheckElapsedMs) >= RESUME_GPS_THROTTLE_MS)
        ) {
            lastResumeGpsCheckElapsedMs = nowElapsed
            resumeLocationJob = viewModelScope.launch {
                val outcome = runCatching {
                    repo.resolveDeviceLocationWithOutcome(force = false)
                }.getOrNull()
                if (outcome is HudPreferencesRepository.LocationResolveOutcome.Updated && outcome.moved) {
                    refreshAll(forceWeather = true, skipGpsCheck = true)
                }
            }
        }
    }

    private fun syncWidgetClocksForCurrentMinute(context: Context) {
        val epochMinute = System.currentTimeMillis() / 60_000L
        if (lastWidgetClockSyncEpochMinute == epochMinute) return
        lastWidgetClockSyncEpochMinute = epochMinute
        WidgetUpdateScheduler.requestClockSync(context, reason = "viewmodel_minute_tick")
    }

    private fun observeSystemTelemetry() {
        val engine = SystemMonitorEngine.getInstance(getApplication())
        viewModelScope.launch {
            engine.telemetryFlow.collect { rawSnapshot ->
                if (rawSnapshot.snapshotUpdatedAtMs == 0L) return@collect
                val legacy = SystemMonitorEngine.toLegacySnapshot(rawSnapshot)
                HudPreferencesRepository.recordTelemetrySnapshot(legacy)
                lastTelemetryReadElapsedMs = SystemClock.elapsedRealtime()
                _uiState.update { state ->
                    val base = state.hudState
                    val ramSampleChanged = legacy.ramAvailable &&
                        (base.ramHistory.isEmpty() ||
                            abs(base.ramHistory.last() - legacy.ramUsedPercent.toFloat()) >= 1f)
                    val newHistory = if (ramSampleChanged) {
                        val list = base.ramHistory.toMutableList()
                        list.add(legacy.ramUsedPercent.toFloat())
                        while (list.size > 16) list.removeAt(0)
                        list
                    } else {
                        base.ramHistory
                    }
                    state.copy(
                        hudState = base.copy(
                            batteryPercent = legacy.batteryPercent,
                            isCharging = legacy.isCharging,
                            batteryTempC = legacy.batteryTempC,
                            batteryVoltageMv = legacy.batteryVoltageMv,
                            batteryTechnology = legacy.batteryTechnology,
                            batteryHealthLabel = legacy.batteryHealthLabel,
                            chargeSourceLabel = legacy.chargeSourceLabel,
                            socTempC = legacy.socTempC,
                            deviceTempLabel = legacy.deviceTempLabel,
                            thermalStatusLabel = legacy.thermalStatusLabel,
                            ramUsedPercent = legacy.ramUsedPercent,
                            ramUsedGb = legacy.ramUsedGb,
                            ramTotalGb = legacy.ramTotalGb,
                            ramFreeGb = legacy.ramFreeGb,
                            isLowRamState = legacy.isLowRamState,
                            ramHistory = newHistory,
                            storageUsedPercent = legacy.storageUsedPercent,
                            storageUsedGb = legacy.storageUsedGb,
                            storageFreeGb = legacy.storageFreeGb,
                            storageTotalGb = legacy.storageTotalGb,
                            batteryAvailable = legacy.batteryAvailable,
                            batteryTempAvailable = legacy.batteryTempAvailable,
                            ramAvailable = legacy.ramAvailable,
                            storageAvailable = legacy.storageAvailable,
                            thermalStatusAvailable = legacy.thermalStatusAvailable,
                            batteryLastUpdatedMs = legacy.batteryLastUpdatedMs,
                            tempLastUpdatedMs = legacy.tempLastUpdatedMs,
                            ramLastUpdatedMs = legacy.ramLastUpdatedMs,
                            storageLastUpdatedMs = legacy.storageLastUpdatedMs,
                            batterySourceLabel = legacy.batterySourceLabel,
                            cpuTempSourceLabel = legacy.cpuTempSourceLabel,
                            ramSourceLabel = legacy.ramSourceLabel,
                            storageSourceLabel = legacy.storageSourceLabel,
                            isBatteryStale = legacy.isBatteryStale,
                            isTempStale = legacy.isTempStale,
                            isRamStale = legacy.isRamStale,
                            isStorageStale = legacy.isStorageStale,
                            monitorModeLabel = legacy.monitorModeLabel
                        )
                    )
                }
            }
        }
    }

    private fun observeSettings() {
        viewModelScope.launch {
            repo.settingsFlow.collect { settings ->
                val cal = Calendar.getInstance()
                val hour = if (settings.use24Hour) {
                    cal.get(Calendar.HOUR_OF_DAY)
                } else {
                    val h = cal.get(Calendar.HOUR)
                    if (h == 0) 12 else h
                }
                val nextHourText = String.format(Locale.US, "%02d", hour)
                val nextMinuteText = String.format(Locale.US, "%02d", cal.get(Calendar.MINUTE))
                val nextGregorian = VietnameseLunarCalendar.formatGregorianVietnamese(cal)
                val nextLunar = VietnameseLunarCalendar.formatLunarVietnamese(cal)

                val scoped = repo.resolveCoordinateScopedCache(settings, System.currentTimeMillis())
                val scopedBundle = scoped.activeBundle

                _uiState.update { current ->
                    val realEffect = WeatherEffectType.fromWmoCode(
                        scoped.weatherCode,
                        scoped.isDay
                    )
                    val activeIsDay = scoped.isDay
                    val activeEffect = realEffect
                    val activeLabel = scoped.conditionLabel

                    current.copy(
                        previewWeatherOverride = null,
                        previewIsDayOverride = null,
                        selectedWidgetPreset = settings.selectedWidgetPreset,
                        hudState = current.hudState.copy(
                            hourText = nextHourText,
                            minuteText = nextMinuteText,
                            gregorianDateText = nextGregorian,
                            lunarDateText = nextLunar,
                            locationName = settings.cityName,
                            latitude = settings.latitude,
                            longitude = settings.longitude,
                            useGpsLocation = settings.useGpsLocation,
                            savedLocations = settings.savedLocations,
                            use24Hour = settings.use24Hour,
                            useFahrenheit = settings.useFahrenheit,
                            windSpeedUnit = settings.windSpeedUnit,
                            themeMode = settings.themeMode,
                            panelOpacity = settings.panelOpacity,
                            customization = pendingCornerRadiusDp?.let { pending ->
                                settings.customization.copy(widgetCornerRadiusDp = pending)
                            } ?: settings.customization,
                            currentTempC = scoped.tempC,
                            apparentTempC = scopedBundle?.apparentTempC,
                            highTempC = scoped.highC,
                            lowTempC = scoped.lowC,
                            humidityPercent = scopedBundle?.humidityPercent,
                            windSpeedKmh = scopedBundle?.windSpeedKmh,
                            windDirectionDeg = scopedBundle?.windDirectionDeg,
                            surfacePressureHpa = scopedBundle?.surfacePressureHpa,
                            precipitationProbPercent = scopedBundle?.precipitationProbPercent,
                            precipitationMm = scopedBundle?.precipitationMm,
                            uvIndex = scopedBundle?.uvIndex,
                            sunriseLabel = scopedBundle?.sunriseLabel ?: "--:--",
                            sunsetLabel = scopedBundle?.sunsetLabel ?: "--:--",
                            hourlyForecast = scopedBundle?.hourly.orEmpty(),
                            dailyForecast = scopedBundle?.daily.orEmpty(),
                            weatherCode = scoped.weatherCode,
                            isDay = activeIsDay,
                            weatherEffect = activeEffect,
                            weatherConditionLabel = activeLabel,
                            weatherSource = scoped.weatherSource,
                            weatherSourceSummary = scopedBundle?.sourceSummary.orEmpty(),
                            weatherValidAtMillis = scoped.validAtMillis,
                            weatherUpdatedAtMillis = scoped.updatedAtMillis,
                            isWeatherStale = scoped.isStale,
                            isWeatherFromCache = scoped.isFromCache,
                            autoRefreshIntervalMinutes = settings.autoRefreshIntervalMinutes,
                            ramHistory = settings.ramHistory
                        ),
                        githubUpdateRepo = current.githubUpdateRepo
                            .ifBlank { settings.githubUpdateRepo }
                            .ifBlank { BuildConfig.GITHUB_UPDATE_REPO }
                    )
                }
            }
        }
    }

    private fun startLiveTicker() {
        tickerJob?.cancel()
        tickerJob = viewModelScope.launch {
            val context = getApplication<Application>()
            // Clock-only UI ticker; hardware telemetry is managed exclusively by SystemMonitorEngine
            while (isActive && isForegroundActive) {
                val cal = Calendar.getInstance()
                val currentHud = _uiState.value.hudState
                val hour = if (currentHud.use24Hour) {
                    cal.get(Calendar.HOUR_OF_DAY)
                } else {
                    val h = cal.get(Calendar.HOUR)
                    if (h == 0) 12 else h
                }
                val minute = cal.get(Calendar.MINUTE)
                val second = cal.get(Calendar.SECOND)
                val nextHourText = String.format(Locale.US, "%02d", hour)
                val nextMinuteText = String.format(Locale.US, "%02d", minute)
                val nextGregorian = VietnameseLunarCalendar.formatGregorianVietnamese(cal)
                val nextLunar = VietnameseLunarCalendar.formatLunarVietnamese(cal)

                val clockMinuteChanged = nextHourText != currentHud.hourText ||
                    nextMinuteText != currentHud.minuteText ||
                    nextGregorian != currentHud.gregorianDateText ||
                    nextLunar != currentHud.lunarDateText
                val secondChanged = currentHud.customization.showSeconds && second != currentHud.second

                if (clockMinuteChanged || secondChanged) {
                    _uiState.update { state ->
                        val base = state.hudState
                        val updatedClock = base.copy(
                            hourText = nextHourText,
                            minuteText = nextMinuteText,
                            second = second,
                            gregorianDateText = nextGregorian,
                            lunarDateText = nextLunar
                        )
                        state.copy(hudState = withClockFlipTransition(base, updatedClock))
                    }
                    if (clockMinuteChanged) {
                        syncWidgetClocksForCurrentMinute(context)
                    }
                }

                val msToNextMinute = 60_000L - (System.currentTimeMillis() % 60_000L)
                val nextDelayMs = if (currentHud.customization.showSeconds) {
                    val msToNextSecond = 1_000L - (System.currentTimeMillis() % 1_000L)
                    msToNextSecond.coerceIn(200L, 1_050L)
                } else {
                    (msToNextMinute + 25L).coerceIn(1_000L, 60_050L)
                }
                delay(nextDelayMs)
            }
        }
    }

    private fun withClockFlipTransition(
        @Suppress("UNUSED_PARAMETER") current: HudTelemetryState,
        next: HudTelemetryState
    ): HudTelemetryState {
        return next.copy(
            prevHourText = next.hourText,
            prevMinuteText = next.minuteText,
            clockFlipStartNs = 0L
        )
    }

    fun refreshAll(forceWeather: Boolean = true, skipGpsCheck: Boolean = false) {
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isRefreshingWeather = true,
                    hudState = it.hudState.copy(isWeatherLoading = true)
                )
            }
            val updated = repo.buildCurrentHudState(
                forceWeatherRefresh = forceWeather,
                allowNetworkWeatherFetch = true,
                skipGpsCheck = skipGpsCheck
            )
            lastTelemetryReadElapsedMs = SystemClock.elapsedRealtime()
            _uiState.update { current ->
                val activeEffect = current.previewWeatherOverride ?: updated.weatherEffect
                val activeIsDay = current.previewIsDayOverride ?: updated.isDay
                val activeLabel = current.previewWeatherOverride?.displayName ?: updated.weatherConditionLabel
                val nextHud = withClockFlipTransition(
                    current = current.hudState,
                    next = updated.copy(
                        weatherEffect = activeEffect,
                        isDay = activeIsDay,
                        weatherConditionLabel = activeLabel,
                        isWeatherLoading = false
                    )
                )
                current.copy(
                    hudState = nextHud,
                    isRefreshingWeather = false,
                    statusMessage = if (updated.weatherError != null) {
                        "Không thể tải thời tiết: ${updated.weatherError}"
                    } else null
                )
            }
            WidgetUpdateScheduler.requestWidgetUpdateNow(
                context = getApplication(),
                forceWeatherRefresh = false,
                allowNetworkWeatherFetch = false,
                preloadedState = updated
            )
        }
    }

    fun refreshWeatherData() {
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isRefreshingWeather = true,
                    hudState = it.hudState.copy(isWeatherLoading = true)
                )
            }
            val updated = repo.buildCurrentHudState(forceWeatherRefresh = true)
            lastTelemetryReadElapsedMs = SystemClock.elapsedRealtime()
            _uiState.update { current ->
                val activeEffect = current.previewWeatherOverride ?: updated.weatherEffect
                val activeIsDay = current.previewIsDayOverride ?: updated.isDay
                val activeLabel = current.previewWeatherOverride?.displayName ?: updated.weatherConditionLabel
                val tempDisplay = updated.currentTempC?.let {
                    if (updated.useFahrenheit) "${((it * 9f / 5f) + 32f).toInt()}°F" else "$it°C"
                } ?: "--"
                val nextHud = withClockFlipTransition(
                    current = current.hudState,
                    next = updated.copy(
                        weatherEffect = activeEffect,
                        isDay = activeIsDay,
                        weatherConditionLabel = activeLabel,
                        isWeatherLoading = false
                    )
                )
                current.copy(
                    hudState = nextHud,
                    isRefreshingWeather = false,
                    statusMessage = if (updated.weatherError != null) {
                        "Không thể làm mới thời tiết: ${updated.weatherError}"
                    } else {
                        "Đã cập nhật thời tiết ${updated.locationName}: $tempDisplay • ${updated.weatherConditionLabel}"
                    }
                )
            }
            WidgetUpdateScheduler.requestWidgetUpdateNow(
                context = getApplication(),
                forceWeatherRefresh = false,
                allowNetworkWeatherFetch = false,
                preloadedState = updated
            )
        }
    }

    fun setAutoRefreshInterval(minutes: Int) {
        viewModelScope.launch {
            repo.setAutoRefreshIntervalMinutes(minutes)
            HudBackgroundSyncWorker.scheduleOrCancel(getApplication(), minutes)
            _uiState.update {
                it.copy(
                    statusMessage = if (minutes > 0) {
                        "Tự động làm mới thời tiết mỗi $minutes phút (WorkManager)"
                    } else {
                        "Đã chuyển sang làm mới thời tiết thủ công"
                    }
                )
            }
        }
    }

    fun setPreviewWeatherEffect(effect: WeatherEffectType?) {
        viewModelScope.launch {
            if (effect == null) {
                val real = repo.getSettings()
                val realEffect = WeatherEffectType.fromWmoCode(real.cachedWeatherCode, real.cachedIsDay)
                _uiState.update {
                    it.copy(
                        previewWeatherOverride = null,
                        previewIsDayOverride = null,
                        hudState = it.hudState.copy(
                            weatherEffect = realEffect,
                            isDay = real.cachedIsDay,
                            weatherConditionLabel = real.cachedConditionLabel
                        )
                    )
                }
            } else {
                val forceNight = effect == WeatherEffectType.NIGHT_SKY
                val effectiveDay = if (forceNight) false else (_uiState.value.previewIsDayOverride ?: _uiState.value.hudState.isDay)
                _uiState.update {
                    it.copy(
                        previewWeatherOverride = effect,
                        previewIsDayOverride = if (forceNight) false else it.previewIsDayOverride,
                        hudState = it.hudState.copy(
                            weatherEffect = effect,
                            isDay = effectiveDay,
                            weatherConditionLabel = effect.displayName
                        )
                    )
                }
            }
        }
    }

    fun togglePreviewDayNight(isDay: Boolean) {
        _uiState.update { current ->
            val nextEffect = if (!isDay && current.hudState.weatherEffect == WeatherEffectType.CLEAR_SKY) {
                WeatherEffectType.NIGHT_SKY
            } else if (isDay && current.hudState.weatherEffect == WeatherEffectType.NIGHT_SKY) {
                WeatherEffectType.CLEAR_SKY
            } else {
                current.hudState.weatherEffect
            }
            current.copy(
                previewIsDayOverride = isDay,
                hudState = current.hudState.copy(
                    isDay = isDay,
                    weatherEffect = nextEffect,
                    weatherConditionLabel = nextEffect.displayName
                )
            )
        }
    }

    fun onSearchQueryChanged(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
        searchJob?.cancel()
        if (query.trim().length < 2) {
            _uiState.update { it.copy(searchResults = emptyList(), isSearching = false) }
            return
        }
        searchJob = viewModelScope.launch {
            delay(350L)
            _uiState.update { it.copy(isSearching = true) }
            val results = runCatching { WeatherServiceClient.searchCities(query) }.getOrDefault(emptyList())
            _uiState.update { it.copy(searchResults = results, isSearching = false) }
        }
    }

    fun selectCity(city: CityOption) {
        viewModelScope.launch {
            repo.saveCity(city)
            _uiState.update {
                it.copy(
                    searchQuery = "",
                    searchResults = emptyList(),
                    previewWeatherOverride = null,
                    previewIsDayOverride = null,
                    statusMessage = "Đã chọn khu vực ${city.name}"
                )
            }
            refreshAll(forceWeather = true)
        }
    }

    fun enableGpsLocation() {
        viewModelScope.launch {
            repo.setUseGps(true)
            _uiState.update {
                it.copy(
                    isRefreshingWeather = true,
                    hudState = it.hudState.copy(useGpsLocation = true)
                )
            }
            when (val outcome = repo.resolveDeviceLocationWithOutcome(force = true, activeTimeoutOverrideMs = 6_000L)) {
                is HudPreferencesRepository.LocationResolveOutcome.Updated -> {
                    val missingBgPermission = !repo.hasBackgroundLocationPermission()
                    val msg = if (missingBgPermission && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        "Đã cập nhật vị trí: ${outcome.city.name}. Để tự định vị chạy nền, bật 'Luôn cho phép' trong Cài đặt."
                    } else {
                        "Đã cập nhật vị trí: ${outcome.city.name}"
                    }
                    _uiState.update {
                        it.copy(
                            statusMessage = msg,
                            statusActionLocationSettings = false,
                            statusActionAppSettings = missingBgPermission && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
                        )
                    }
                    refreshAll(forceWeather = true, skipGpsCheck = true)
                }
                HudPreferencesRepository.LocationResolveOutcome.LocationDisabled -> {
                    _uiState.update {
                        it.copy(
                            isRefreshingWeather = false,
                            statusMessage = "Định vị (GPS/Mạng) trên máy đang tắt. Hãy bật Vị trí để tự động nhận khu vực.",
                            statusActionLocationSettings = true,
                            statusActionAppSettings = false
                        )
                    }
                }
                HudPreferencesRepository.LocationResolveOutcome.PermissionMissing,
                HudPreferencesRepository.LocationResolveOutcome.BackgroundPermissionMissing -> {
                    repo.setUseGps(false)
                    _uiState.update {
                        it.copy(
                            isRefreshingWeather = false,
                            hudState = it.hudState.copy(useGpsLocation = false),
                            statusMessage = "Chưa có quyền Vị trí. Bạn có thể cấp quyền trong Cài đặt hoặc chọn thành phố thủ công.",
                            statusActionLocationSettings = false,
                            statusActionAppSettings = true
                        )
                    }
                }
                HudPreferencesRepository.LocationResolveOutcome.FixUnavailable -> {
                    _uiState.update {
                        it.copy(
                            isRefreshingWeather = false,
                            statusMessage = "Chưa nhận được tín hiệu định vị hiện tại, vui lòng thử lại hoặc chọn thành phố thủ công.",
                            statusActionLocationSettings = false,
                            statusActionAppSettings = false
                        )
                    }
                }
            }
        }
    }

    fun onLocationPermissionDenied() {
        viewModelScope.launch {
            repo.setUseGps(false)
            _uiState.update {
                it.copy(
                    isRefreshingWeather = false,
                    hudState = it.hudState.copy(useGpsLocation = false),
                    statusMessage = "Quyền Vị trí đã bị từ chối. Vẫn giữ nguyên chế độ chọn thành phố thủ công.",
                    statusActionLocationSettings = false,
                    statusActionAppSettings = true
                )
            }
        }
    }

    fun toggle24Hour(use24Hour: Boolean) {
        viewModelScope.launch {
            repo.setUse24Hour(use24Hour)
            refreshAll(forceWeather = false)
        }
    }

    fun toggleFahrenheit(useFahrenheit: Boolean) {
        viewModelScope.launch {
            repo.setUseFahrenheit(useFahrenheit)
            WidgetUpdateScheduler.requestWidgetUpdate(getApplication(), forceWeatherRefresh = false, reason = "unit_temp")
        }
    }

    fun setWindSpeedUnit(unit: WindSpeedUnit) {
        viewModelScope.launch {
            repo.setWindSpeedUnit(unit)
            WidgetUpdateScheduler.requestWidgetUpdate(getApplication(), forceWeatherRefresh = false, reason = "unit_wind")
        }
    }

    fun setThemeMode(mode: AppThemeMode) {
        viewModelScope.launch {
            repo.setThemeMode(mode)
        }
    }

    fun setHonorLauncherGlass(enabled: Boolean) {
        val appCtx = getApplication<Application>()
        HonorGlassMode.setEnabled(appCtx, enabled)
        val isHonor = HonorGlassMode.isHonorDeviceNow()
        _uiState.update {
            it.copy(
                honorLauncherGlass = enabled,
                isHonorDevice = isHonor,
                statusMessage = when {
                    enabled && isHonor -> "Đã bật Chế độ Honor và gửi cập nhật lại tất cả widget. Nếu chưa thấy thay đổi, hãy gỡ rồi thêm lại widget."
                    enabled && !isHonor -> "Đã lưu Chế độ Honor (Tắt tự động vì thiết bị hiện tại không phải HONOR)."
                    else -> "Đã tắt Chế độ Honor và khôi phục nền kính thường cho tất cả widget."
                }
            )
        }
        viewModelScope.launch {
            WidgetUpdateScheduler.requestWidgetUpdateNow(
                context = appCtx,
                forceWeatherRefresh = false,
                allowNetworkWeatherFetch = false
            )
        }
    }

    fun updateCustomization(config: WidgetCustomizationConfig) {
        viewModelScope.launch {
            pendingCornerRadiusDp = null
            cornerRadiusPersistJob?.cancel()
            repo.updateCustomization(config)
            val preloaded = _uiState.value.hudState.copy(customization = config)
            WidgetUpdateScheduler.requestWidgetUpdate(
                context = getApplication(),
                forceWeatherRefresh = false,
                allowNetworkWeatherFetch = false,
                preloadedState = preloaded,
                reason = "customization"
            )
        }
    }

    /**
     * Updates ONLY the global widget corner radius (0..48 dp).
     * Updates UI state immediately for zero-lag feedback, debounces DataStore writes
     * to prevent disk thrashing during rapid taps, and triggers a UI-only widget render
     * (no weather API call, no GPS check, no hardware telemetry poll).
     */
    fun updateWidgetCornerRadius(cornerRadiusDp: Int, immediate: Boolean = false) {
        val clamped = WidgetCornerRadius.clampDp(cornerRadiusDp)
        pendingCornerRadiusDp = clamped
        val updatedHudState = _uiState.value.hudState.let { cur ->
            if (cur.customization.widgetCornerRadiusDp == clamped) cur
            else cur.copy(customization = cur.customization.copy(widgetCornerRadiusDp = clamped))
        }
        _uiState.update { state ->
            state.copy(hudState = updatedHudState)
        }

        cornerRadiusPersistJob?.cancel()
        cornerRadiusPersistJob = viewModelScope.launch {
            if (!immediate) {
                delay(220L)
            }
            repo.updateWidgetCornerRadius(clamped)
            pendingCornerRadiusDp = null
            WidgetUpdateScheduler.requestWidgetUpdate(
                context = getApplication(),
                forceWeatherRefresh = false,
                allowNetworkWeatherFetch = false,
                preloadedState = _uiState.value.hudState,
                reason = "corner_radius"
            )
        }
    }

    fun resetWidgetCornerRadius() {
        updateWidgetCornerRadius(WidgetCornerRadius.DEFAULT_DP, immediate = true)
    }

    fun resetCustomization() {
        updateCustomization(WidgetCustomizationConfig())
    }

    fun addSavedLocation(city: CityOption) {
        viewModelScope.launch {
            repo.addSavedLocation(city)
            _uiState.update {
                it.copy(
                    searchQuery = "",
                    searchResults = emptyList(),
                    statusMessage = "Đã lưu địa điểm ${city.name}"
                )
            }
        }
    }

    fun removeSavedLocation(cityName: String) {
        viewModelScope.launch {
            repo.removeSavedLocation(cityName)
            _uiState.update { it.copy(statusMessage = "Đã xóa $cityName khỏi danh sách") }
        }
    }

    fun syncWidgetNow() {
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isRefreshingWeather = true,
                    hudState = it.hudState.copy(isWeatherLoading = true)
                )
            }
            SystemMonitorEngine.getInstance(getApplication()).refreshNow(
                forceStorage = true,
                forceAll = true
            )
            val updated = repo.buildCurrentHudState(forceWeatherRefresh = true)
            lastTelemetryReadElapsedMs = SystemClock.elapsedRealtime()
            _uiState.update { current ->
                val activeEffect = current.previewWeatherOverride ?: updated.weatherEffect
                val activeIsDay = current.previewIsDayOverride ?: updated.isDay
                val activeLabel = current.previewWeatherOverride?.displayName ?: updated.weatherConditionLabel
                val nextHud = withClockFlipTransition(
                    current = current.hudState,
                    next = updated.copy(
                        weatherEffect = activeEffect,
                        isDay = activeIsDay,
                        weatherConditionLabel = activeLabel,
                        isWeatherLoading = false
                    )
                )
                current.copy(
                    hudState = nextHud,
                    isRefreshingWeather = false,
                    statusMessage = if (updated.weatherError != null) {
                        "Đã làm mới thông số máy • Lỗi thời tiết: ${updated.weatherError}"
                    } else {
                        "Đã làm mới toàn bộ dữ liệu Widget & HUD"
                    }
                )
            }
            WidgetUpdateScheduler.requestWidgetUpdateNow(
                context = getApplication(),
                forceWeatherRefresh = false,
                allowNetworkWeatherFetch = false,
                preloadedState = updated
            )
        }
    }

    fun openDeviceClock() {
        if (!DeviceAppLauncher.openClockSettings(getApplication())) {
            _uiState.update {
                it.copy(statusMessage = "Không tìm thấy ứng dụng Đồng hồ / Báo thức trên thiết bị.")
            }
        }
    }

    fun openDeviceWeather() {
        if (!DeviceAppLauncher.openWeatherApp(getApplication())) {
            _uiState.update {
                it.copy(statusMessage = "Thiết bị chưa cài ứng dụng Thời tiết mặc định.")
            }
        }
    }

    fun handleWidgetShortcut(shortcut: String?) {
        when (shortcut) {
            SystemHudWidgetProvider.SHORTCUT_CLOCK -> openDeviceClock()
            SystemHudWidgetProvider.SHORTCUT_WEATHER -> openDeviceWeather()
        }
    }

    fun selectWidgetPreset(preset: WidgetPresetStyle) {
        _uiState.update { it.copy(selectedWidgetPreset = preset) }
        viewModelScope.launch {
            repo.setSelectedWidgetPreset(preset)
        }
        refreshPinnedPresets()
    }

    fun refreshPinnedPresets() {
        val app = getApplication<Application>()
        viewModelScope.launch {
            val pinned = withContext(Dispatchers.IO) { queryPinnedPresets(app) }
            _uiState.update { current ->
                if (current.pinnedPresets == pinned) current else current.copy(pinnedPresets = pinned)
            }
        }
    }

    private fun queryPinnedPresets(context: Context): Set<WidgetPresetStyle> {
        return runCatching {
            val manager = AppWidgetManager.getInstance(context)
            WidgetPresetStyle.entries.filterTo(mutableSetOf()) { preset ->
                val cls = WidgetCoordinator.providerClassFor(preset)
                manager.getAppWidgetIds(ComponentName(context, cls)).isNotEmpty()
            }
        }.getOrDefault(emptySet())
    }

    fun requestPinWidget() {
        requestPinWidgetForStyle(_uiState.value.selectedWidgetPreset)
    }

    fun requestPinWidgetForStyle(preset: WidgetPresetStyle) {
        val context = getApplication<Application>()
        val success = WidgetCoordinator.requestPinPresetWidget(
            context = context,
            preset = preset,
            state = _uiState.value.hudState
        )
        refreshPinnedPresets()
        _uiState.update {
            it.copy(
                statusMessage = if (success) {
                    "Làm theo hướng dẫn trên màn hình để ghim Widget ${preset.displayName}!"
                } else {
                    "Nhấn giữ màn hình chính → Widget → chọn \"${preset.displayName}\"."
                }
            )
        }
    }

    fun openLocationSettings() {
        val context = getApplication<Application>()
        val intent = Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        runCatching { context.startActivity(intent) }
    }

    fun openAppPermissionSettings() {
        val context = getApplication<Application>()
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.parse("package:${context.packageName}")
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        runCatching { context.startActivity(intent) }
    }

    fun onGithubUpdateRepoChanged(repo: String) {
        _uiState.update {
            it.copy(
                githubUpdateRepo = repo,
                appUpdateResult = null,
                downloadedUpdateApkPath = null,
                downloadedUpdateApkSha256 = null,
                appUpdateDownloadProgress = 0
            )
        }
    }

    fun saveWeatherApiKey(rawKey: String) {
        val app = getApplication<Application>()
        viewModelScope.launch {
            val saved = withContext(Dispatchers.IO) {
                WeatherApiKeyStore.saveApiKey(app, rawKey)
            }
            if (saved) {
                WeatherFusionEngine.clearProviderBackoff(WeatherDataSource.WEATHER_API_PRIMARY)
                WeatherFusionEngine.invalidateCoordinateCache()
                _uiState.update {
                    it.copy(
                        weatherApiKeyStatus = WeatherApiKeyStore.getStatus(app),
                        weatherApiKeyMasked = WeatherApiKeyStore.getMaskedPreview(app),
                        weatherApiKeyStatusMessage = null
                    )
                }
            } else {
                _uiState.update {
                    it.copy(
                        weatherApiKeyStatus = if (WeatherApiKeyStore.getApiKey(app).isBlank()) {
                            WeatherApiKeyStatus.NOT_CONFIGURED
                        } else {
                            WeatherApiKeyStore.getStatus(app)
                        },
                        weatherApiKeyStatusMessage = "Khóa rỗng hoặc không hợp lệ."
                    )
                }
            }
        }
    }

    fun clearWeatherApiKey() {
        val app = getApplication<Application>()
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                WeatherApiKeyStore.clearApiKey(app)
            }
            WeatherFusionEngine.clearProviderBackoff(WeatherDataSource.WEATHER_API_PRIMARY)
            WeatherFusionEngine.invalidateCoordinateCache()
            _uiState.update {
                it.copy(
                    weatherApiKeyStatus = WeatherApiKeyStatus.NOT_CONFIGURED,
                    weatherApiKeyMasked = "",
                    weatherApiKeyStatusMessage = null,
                    isTestingWeatherApiKey = false
                )
            }
        }
    }

    fun testWeatherApiKey(draftKey: String) {
        if (_uiState.value.isTestingWeatherApiKey) return
        val app = getApplication<Application>()
        viewModelScope.launch {
            val storedKey = withContext(Dispatchers.IO) { WeatherApiKeyStore.getApiKey(app) }
            val trimmedDraft = draftKey.trim()
            val candidate = if (trimmedDraft.isNotEmpty()) trimmedDraft else storedKey
            val testingStoredKey = trimmedDraft.isEmpty() || trimmedDraft == storedKey
            if (candidate.isBlank()) {
                _uiState.update {
                    it.copy(
                        weatherApiKeyStatus = WeatherApiKeyStatus.NOT_CONFIGURED,
                        weatherApiKeyStatusMessage = "Chưa có khóa để kiểm tra."
                    )
                }
                return@launch
            }
            _uiState.update { it.copy(isTestingWeatherApiKey = true) }
            val hud = _uiState.value.hudState
            val lat = hud.latitude.takeIf { it.isFinite() && it != 0.0 } ?: 21.0285
            val lon = hud.longitude.takeIf { it.isFinite() && it != 0.0 } ?: 105.8542
            val result = withContext(Dispatchers.IO) {
                WeatherApiComClient.testApiKey(candidate, latitude = lat, longitude = lon)
            }
            val (nextStatus, nextMsg) = when (result) {
                WeatherApiKeyTestResult.Valid -> {
                    if (testingStoredKey) {
                        WeatherApiKeyStore.updateStatus(WeatherApiKeyStatus.VALID, null, context = app)
                        WeatherFusionEngine.clearProviderBackoff(WeatherDataSource.WEATHER_API_PRIMARY)
                        WeatherFusionEngine.invalidateCoordinateCache()
                    }
                    WeatherApiKeyStatus.VALID to null
                }
                is WeatherApiKeyTestResult.Invalid -> {
                    val safeReason = WeatherApiKeyStore.sanitizeMessage(result.reason, candidate)
                        .ifBlank { "HTTP ${result.httpCode ?: 401}" }
                    if (testingStoredKey) {
                        WeatherApiKeyStore.updateStatus(WeatherApiKeyStatus.INVALID, safeReason, context = app)
                    }
                    WeatherApiKeyStatus.INVALID to safeReason
                }
                is WeatherApiKeyTestResult.NetworkError -> {
                    val safeReason = WeatherApiKeyStore.sanitizeMessage(result.reason, candidate)
                        .ifBlank { "Lỗi kết nối" }
                    if (testingStoredKey) {
                        WeatherApiKeyStore.updateStatus(WeatherApiKeyStatus.ERROR, safeReason, context = app)
                    }
                    WeatherApiKeyStatus.ERROR to safeReason
                }
            }
            _uiState.update {
                it.copy(
                    isTestingWeatherApiKey = false,
                    weatherApiKeyStatus = nextStatus,
                    weatherApiKeyMasked = if (testingStoredKey) {
                        WeatherApiKeyStore.getMaskedPreview(app)
                    } else {
                        WeatherApiKeyStore.maskKey(candidate)
                    },
                    weatherApiKeyStatusMessage = nextMsg
                )
            }
        }
    }

    fun checkForAppUpdate() {
        val repoInput = _uiState.value.githubUpdateRepo
            .ifBlank { BuildConfig.GITHUB_UPDATE_REPO }
            .trim()
        viewModelScope.launch {
            repo.setGithubUpdateRepo(repoInput)
            _uiState.update {
                it.copy(
                    githubUpdateRepo = repoInput,
                    isCheckingAppUpdate = true,
                    appUpdateResult = null,
                    downloadedUpdateApkPath = null,
                    downloadedUpdateApkSha256 = null,
                    appUpdateDownloadProgress = 0
                )
            }
            val result = withContext(Dispatchers.IO) {
                AppUpdateChecker.checkLatestRelease(
                    repoInput = repoInput,
                    currentVersionName = BuildConfig.VERSION_NAME,
                    installedBuildNumber = BuildConfig.GITHUB_BUILD_NUMBER
                )
            }
            _uiState.update {
                it.copy(
                    isCheckingAppUpdate = false,
                    appUpdateResult = result
                )
            }
        }
    }

    fun downloadAndInstallAppUpdate(apkUrl: String) {
        if (_uiState.value.isDownloadingAppUpdate) return
        val expectedSha256 = (_uiState.value.appUpdateResult as? AppUpdateCheckResult.UpdateAvailable)?.apkSha256
        apkDownloadJob?.cancel()
        apkDownloadJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isDownloadingAppUpdate = true,
                    appUpdateDownloadProgress = 0,
                    downloadedUpdateApkPath = null,
                    downloadedUpdateApkSha256 = null,
                    statusMessage = "Đang tải tệp APK cập nhật..."
                )
            }
            val downloadResult = withContext(Dispatchers.IO) {
                AppUpdateChecker.downloadApkToCache(
                    context = getApplication(),
                    apkUrl = apkUrl,
                    expectedSha256 = expectedSha256
                ) { pct ->
                    _uiState.update { current ->
                        if (current.appUpdateDownloadProgress == pct) current
                        else current.copy(appUpdateDownloadProgress = pct)
                    }
                }
            }
            downloadResult.fold(
                onSuccess = { apkFile ->
                    _uiState.update {
                        it.copy(
                            isDownloadingAppUpdate = false,
                            appUpdateDownloadProgress = 100,
                            downloadedUpdateApkPath = apkFile.absolutePath,
                            downloadedUpdateApkSha256 = expectedSha256
                        )
                    }
                    launchDownloadedApkFile(apkFile, expectedSha256)
                },
                onFailure = { error ->
                    _uiState.update {
                        it.copy(
                            isDownloadingAppUpdate = false,
                            appUpdateDownloadProgress = 0,
                            downloadedUpdateApkPath = null,
                            downloadedUpdateApkSha256 = null,
                            statusMessage = "Không tải được APK: ${error.localizedMessage ?: "lỗi mạng"}"
                        )
                    }
                }
            )
        }
    }

    fun installDownloadedApk() {
        val state = _uiState.value
        val path = state.downloadedUpdateApkPath ?: return
        launchDownloadedApkFile(File(path), state.downloadedUpdateApkSha256)
    }

    private fun launchDownloadedApkFile(apkFile: File, expectedSha256: String?) {
        when (val result = AppUpdateChecker.launchApkInstaller(getApplication(), apkFile, expectedSha256)) {
            ApkInstallLaunchResult.Launched -> {
                _uiState.update {
                    it.copy(statusMessage = "Đang mở trình cài đặt cập nhật APK...")
                }
            }
            ApkInstallLaunchResult.NeedsUnknownSourcesPermission -> {
                _uiState.update {
                    it.copy(
                        statusMessage = "Hãy bật 'Cho phép từ nguồn này' cho ứng dụng, rồi quay lại bấm 'Cài đặt bản APK đã tải'."
                    )
                }
            }
            is ApkInstallLaunchResult.Failed -> {
                _uiState.update {
                    it.copy(
                        downloadedUpdateApkPath = if (apkFile.exists()) it.downloadedUpdateApkPath else null,
                        downloadedUpdateApkSha256 = if (apkFile.exists()) it.downloadedUpdateApkSha256 else null,
                        statusMessage = result.reason
                    )
                }
            }
        }
    }

    fun openAppUpdateDownload(url: String) {
        val opened = AppUpdateChecker.openUpdateUrlInBrowser(getApplication(), url)
        if (!opened) {
            _uiState.update {
                it.copy(statusMessage = "Không mở được liên kết tải bản cập nhật trên trình duyệt.")
            }
        }
    }

    fun clearStatusMessage() {
        _uiState.update {
            it.copy(
                statusMessage = null,
                statusActionLocationSettings = false,
                statusActionAppSettings = false
            )
        }
    }

    companion object {
        private const val RESUME_GPS_THROTTLE_MS = 10L * 60_000L
    }
}
