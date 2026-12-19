package com.example.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.AddToHomeScreen
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.Brightness2
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Thermostat
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.example.R
import com.example.data.WeatherServiceClient
import com.example.model.AppThemeMode
import com.example.model.CityOption
import com.example.model.HudTelemetryMetrics
import com.example.model.HudTelemetryState
import com.example.model.WeatherDataSource
import com.example.model.WeatherEffectType
import com.example.ui.theme.HudGreenAccent
import com.example.ui.theme.HudIceBlue
import com.example.ui.theme.HudOrangeAccent
import com.example.ui.theme.HudPurpleAccent
import com.example.ui.theme.LocalHudGlassTokens
import com.example.graphics.LightweightAnimationEngine
import com.example.weather.HtcWeatherAssets
import com.example.widget.HudFonts
import com.example.widget.HudWidgetRenderer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun HudDashboardHomeContent(
    uiState: HudDashboardUiState,
    onRefreshWeather: () -> Unit,
    onOpenClock: () -> Unit,
    onOpenWeatherApp: () -> Unit,
    onAutoRefreshIntervalChange: (Int) -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onSelectCity: (CityOption) -> Unit,
    onEnableGps: () -> Unit,
    onLocationPermissionDenied: () -> Unit = {},
    onToggle24Hour: (Boolean) -> Unit,
    onToggleFahrenheit: (Boolean) -> Unit,
    onSelectWeatherEffect: (WeatherEffectType?) -> Unit,
    onToggleDayNight: (Boolean) -> Unit,
    onThemeModeChange: (AppThemeMode) -> Unit = {},
    onSyncWidget: () -> Unit,
    onPinWidget: () -> Unit,
    onNavigateWeatherDetails: () -> Unit = {},
    onNavigateHourly: () -> Unit = {},
    onNavigateDaily: () -> Unit = {},
    onNavigateSystemMonitor: () -> Unit = {},
    onNavigateWidgetGallery: () -> Unit = {},
    onNavigateWidgetCustomizer: () -> Unit = {},
    onNavigateLocations: () -> Unit = {},
    onNavigateSettings: () -> Unit = {},
    onNavigateAbout: () -> Unit = {}
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val hudFonts by produceState(initialValue = HudFonts.fallback(), key1 = context) {
        value = HudFonts.loadAsync(context)
    }

    val enablePreviewAnim = uiState.hudState.customization.enableWidgetWeatherAnimation &&
        uiState.hudState.customization.showWeatherSection

    // Preload weather icon off the main thread even in static mode; decode full animation frames only when enabled
    LaunchedEffect(
        uiState.hudState.weatherEffect,
        uiState.hudState.isDay,
        enablePreviewAnim,
        uiState.hudState.customization.showWeatherSection
    ) {
        if (!uiState.hudState.customization.showWeatherSection) return@LaunchedEffect
        withContext(Dispatchers.IO) {
            HtcWeatherAssets.preloadForEffect(
                context = context,
                effect = uiState.hudState.weatherEffect,
                isDay = uiState.hudState.isDay,
                includeAnimationFrames = enablePreviewAnim
            )
        }
    }

    // Zero-recomposition animation clock: disabled by default when widget animation is off,
    // automatically paused on ON_STOP, and suppressed under Battery Saver / low battery / >= 40C.
    val animTimeState = remember { mutableFloatStateOf(0f) }
    val latestBatteryPercent by rememberUpdatedState(uiState.hudState.batteryPercent)
    val latestIsCharging by rememberUpdatedState(uiState.hudState.isCharging)
    val latestBatteryTemp by rememberUpdatedState(uiState.hudState.batteryTempC)
    LaunchedEffect(lifecycleOwner, enablePreviewAnim) {
        if (!enablePreviewAnim) {
            animTimeState.floatValue = 0f
            return@LaunchedEffect
        }
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val animId = "dashboard_preview"
        val frameIntervalMs = LightweightAnimationEngine.resolveIntervalMs(
            LightweightAnimationEngine.AnimationMode.CALM_WEATHER
        )
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            LightweightAnimationEngine.registerActive(animId)
            try {
                val startNs = System.nanoTime()
                while (isActive) {
                    val allowed = LightweightAnimationEngine.isAnimationAllowed(
                        enableWidgetWeatherAnimation = true,
                        showWeatherSection = true,
                        isVisible = true,
                        isReducedMotion = LightweightAnimationEngine.isReducedMotionEnabled(context),
                        isScreenInteractive = powerManager?.isInteractive ?: true,
                        isPowerSaveMode = powerManager?.isPowerSaveMode ?: false,
                        batteryPercent = latestBatteryPercent,
                        isCharging = latestIsCharging,
                        batteryTempC = latestBatteryTemp
                    )
                    if (!allowed) {
                        animTimeState.floatValue = 0f
                        delay(LightweightAnimationEngine.SUPPRESSED_RECHECK_DELAY_MS)
                    } else {
                        val nowNs = System.nanoTime()
                        animTimeState.floatValue = ((nowNs - startNs) / 1_000_000_000f) * 0.78f
                        delay(frameIntervalMs)
                    }
                }
            } finally {
                LightweightAnimationEngine.unregisterActive(animId)
            }
        }
    }

    var askedFineLocationThisSession by remember { mutableStateOf(false) }
    val locationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val anyGranted = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true ||
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.ACCESS_FINE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.ACCESS_COARSE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
        if (anyGranted) {
            onEnableGps()
        } else {
            onLocationPermissionDenied()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = 860.dp)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Live 16:9 Liquid Glass HUD Widget Preview
        LiveHudPreviewSection(
            hudState = uiState.hudState,
            hudFonts = hudFonts,
            animTimeProvider = { animTimeState.floatValue },
            onTapClock = onOpenClock,
            onTapWeather = onOpenWeatherApp,
            onTapRefreshAll = onSyncWidget,
            onPinWidget = onPinWidget,
            onSyncWidget = onSyncWidget,
            isPinSupported = uiState.isPinSupported
        )

        // Quick Module Shortcuts to all 10 Ecosystem Screens
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            val shortcuts = listOf(
                "Thời tiết chi tiết" to onNavigateWeatherDetails,
                "Theo giờ 24h" to onNavigateHourly,
                "7 ngày" to onNavigateDaily,
                "Phần cứng" to onNavigateSystemMonitor,
                "Kho Widget" to onNavigateWidgetGallery,
                "Tùy chỉnh" to onNavigateWidgetCustomizer,
                "Địa điểm" to onNavigateLocations,
                "Cài đặt" to onNavigateSettings,
                "Giới thiệu" to onNavigateAbout
            )
            shortcuts.forEach { (label, action) ->
                FilterChip(
                    selected = false,
                    onClick = action,
                    label = { Text(label) }
                )
            }
        }

                // Weather Animation Engine Showcase & Mode Selector (All 10 states + Day/Night)
                WeatherEffectSelectorCard(
                    hudState = uiState.hudState,
                    previewOverride = uiState.previewWeatherOverride,
                    onSelectEffect = onSelectWeatherEffect,
                    onToggleDayNight = onToggleDayNight
                )

                // Live Telemetry Breakdown Row (tap any card to refresh all widget & HUD data)
                TelemetrySummaryGrid(
                    hudState = uiState.hudState,
                    onRefreshAll = onSyncWidget
                )

                // Dedicated Weather Data Refresh Section
                WeatherRefreshCard(
                    hudState = uiState.hudState,
                    isRefreshingWeather = uiState.isRefreshingWeather,
                    onRefreshWeather = onRefreshWeather,
                    onSelectInterval = onAutoRefreshIntervalChange
                )

                // Location & Weather Settings
                LocationConfigCard(
                    hudState = uiState.hudState,
                    searchQuery = uiState.searchQuery,
                    searchResults = uiState.searchResults,
                    isSearching = uiState.isSearching,
                    onSearchQueryChange = onSearchQueryChange,
                    onSelectCity = onSelectCity,
                    onRequestGps = {
                        val hasCoarse = ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.ACCESS_COARSE_LOCATION
                        ) == PackageManager.PERMISSION_GRANTED
                        val hasFine = ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.ACCESS_FINE_LOCATION
                        ) == PackageManager.PERMISSION_GRANTED
                        if (hasFine || (hasCoarse && askedFineLocationThisSession)) {
                            onEnableGps()
                        } else {
                            askedFineLocationThisSession = true
                            locationPermissionLauncher.launch(
                                arrayOf(
                                    Manifest.permission.ACCESS_FINE_LOCATION,
                                    Manifest.permission.ACCESS_COARSE_LOCATION
                                )
                            )
                        }
                    }
                )

                // Display Preferences
                DisplaySettingsCard(
                    hudState = uiState.hudState,
                    onThemeModeChange = onThemeModeChange,
                    onToggle24Hour = onToggle24Hour,
                    onToggleFahrenheit = onToggleFahrenheit
                )

        Spacer(modifier = Modifier.height(16.dp))
    }
}

@Composable
private fun LiveHudPreviewSection(
    hudState: HudTelemetryState,
    hudFonts: HudFonts,
    animTimeProvider: () -> Float,
    onTapClock: () -> Unit,
    onTapWeather: () -> Unit,
    onTapRefreshAll: () -> Unit,
    onPinWidget: () -> Unit,
    onSyncWidget: () -> Unit,
    isPinSupported: Boolean
) {
    val tokens = LocalHudGlassTokens.current
    val scheme = MaterialTheme.colorScheme
    Card(
        colors = CardDefaults.cardColors(containerColor = scheme.surface),
        border = BorderStroke(1.dp, scheme.outline),
        shape = RoundedCornerShape(18.dp)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "LIQUID GLASS HUD • 5x2",
                    style = MaterialTheme.typography.titleMedium,
                    color = tokens.glassTextPrimary
                )
                Text(
                    text = "${hudState.weatherConditionLabel} • ${if (hudState.isDay) "Ban ngày" else "Ban đêm"}",
                    style = MaterialTheme.typography.labelMedium,
                    color = tokens.glassTextSecondary
                )
            }

            val previewBg = if (tokens.isDark) {
                listOf(Color(0xFF09090B), Color(0xFF18181B), Color(0xFF0C0C0E))
            } else {
                listOf(Color(0xFF1F2024), Color(0xFF2E3036), Color(0xFF18181C))
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(2.45f)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Brush.linearGradient(previewBg))
                    .pointerInput(onTapClock, onTapWeather, onTapRefreshAll) {
                        detectTapGestures { offset ->
                            val normX = offset.x / size.width.toFloat().coerceAtLeast(1f)
                            val normY = offset.y / size.height.toFloat().coerceAtLeast(1f)
                            when {
                                normX >= 0.80f && normY <= 0.13f -> onTapRefreshAll()
                                normX <= 0.48f && normY <= 0.62f -> onTapClock()
                                normX > 0.48f && normY <= 0.62f -> onTapWeather()
                                else -> onTapRefreshAll()
                            }
                        }
                    }
                    .testTag("hud_live_preview_canvas")
            ) {
                Box(
                    modifier = Modifier.fillMaxSize()
                ) {
                    Box(
                        modifier = Modifier
                            .size(160.dp)
                            .offset(x = 18.dp, y = 12.dp)
                            .clip(CircleShape)
                            .background(
                                Brush.radialGradient(
                                    listOf(
                                        Color.White.copy(alpha = 0.14f),
                                        Color.Transparent
                                    )
                                )
                            )
                    )
                    Box(
                        modifier = Modifier
                            .size(175.dp)
                            .align(Alignment.TopEnd)
                            .offset(x = (-16).dp, y = 8.dp)
                            .clip(CircleShape)
                            .background(
                                Brush.radialGradient(
                                    listOf(
                                        Color(0xFFE4E4E7).copy(alpha = 0.12f),
                                        Color.Transparent
                                    )
                                )
                            )
                    )
                    Box(
                        modifier = Modifier
                            .size(165.dp)
                            .align(Alignment.BottomCenter)
                            .clip(CircleShape)
                            .background(
                                Brush.radialGradient(
                                    listOf(
                                        Color(0xFFA1A1AA).copy(alpha = 0.10f),
                                        Color.Transparent
                                    )
                                )
                            )
                    )
                }

                val spriteEpoch by HtcWeatherAssets.spriteReadyEpoch.collectAsStateWithLifecycle()
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val readyEpoch = spriteEpoch
                    val enableFx = hudState.customization.enableWidgetWeatherAnimation
                    val t = if (enableFx) animTimeProvider() else 0f
                    if (readyEpoch >= 0) {
                        drawIntoCanvas { canvas ->
                            HudWidgetRenderer.drawHud(
                                canvas = canvas.nativeCanvas,
                                width = size.width,
                                height = size.height,
                                state = hudState,
                                fonts = hudFonts,
                                animTimeSec = t,
                                clockFlipProgress = 1f,
                                includeWeatherEffects = enableFx
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = onPinWidget,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = scheme.primary,
                        contentColor = scheme.onPrimary
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("pin_widget_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.AddToHomeScreen,
                        contentDescription = stringResource(R.string.cd_pin_widget),
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (isPinSupported) "Ghim ra màn hình (5x2)" else "Hướng dẫn thêm Widget 5x2",
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                OutlinedButton(
                    onClick = onSyncWidget,
                    border = BorderStroke(1.dp, tokens.glassTextPrimary.copy(alpha = 0.55f)),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("sync_widget_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = null,
                        tint = tokens.glassTextPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Đồng bộ",
                        color = tokens.glassTextPrimary
                    )
                }
            }
        }
    }
}

@Composable
private fun WeatherEffectSelectorCard(
    hudState: HudTelemetryState,
    previewOverride: WeatherEffectType?,
    onSelectEffect: (WeatherEffectType?) -> Unit,
    onToggleDayNight: (Boolean) -> Unit
) {
    val tokens = LocalHudGlassTokens.current
    val scheme = MaterialTheme.colorScheme
    Card(
        colors = CardDefaults.cardColors(containerColor = scheme.surface),
        border = BorderStroke(1.dp, scheme.outline),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "HIỆU ỨNG THỜI TIẾT (10 TRẠNG THÁI)",
                        style = MaterialTheme.typography.titleMedium,
                        color = tokens.glassTextPrimary
                    )
                    Text(
                        text = if (previewOverride == null) {
                            "Đang chạy tự động theo thời tiết thực tế"
                        } else {
                            "Đang xem thử hiệu ứng: ${previewOverride.displayName}"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = tokens.glassTextSecondary
                    )
                }

                OutlinedButton(
                    onClick = { onToggleDayNight(!hudState.isDay) },
                    border = BorderStroke(1.dp, scheme.outline),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("day_night_toggle_button")
                ) {
                    Icon(
                        imageVector = if (hudState.isDay) Icons.Default.WbSunny else Icons.Default.Brightness2,
                        contentDescription = null,
                        tint = if (hudState.isDay) HudOrangeAccent else HudIceBlue,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (hudState.isDay) "Ngày" else "Đêm",
                        color = tokens.glassTextPrimary
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val autoSelected = previewOverride == null
                FilterChip(
                    selected = autoSelected,
                    onClick = { onSelectEffect(null) },
                    label = { Text("Tự động") },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = tokens.accentGreen.copy(alpha = 0.22f),
                        selectedLabelColor = tokens.accentGreen,
                        containerColor = scheme.surfaceVariant.copy(alpha = 0.55f),
                        labelColor = tokens.glassTextSecondary
                    ),
                    border = FilterChipDefaults.filterChipBorder(
                        enabled = true,
                        selected = autoSelected,
                        borderColor = scheme.outline,
                        selectedBorderColor = tokens.accentGreen
                    ),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("weather_chip_auto")
                )

                WeatherEffectType.entries.forEach { effect ->
                    val selected = previewOverride == effect
                    FilterChip(
                        selected = selected,
                        onClick = { onSelectEffect(effect) },
                        label = { Text(effect.displayName) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = scheme.primary.copy(alpha = 0.16f),
                            selectedLabelColor = tokens.glassTextPrimary,
                            containerColor = scheme.surfaceVariant.copy(alpha = 0.55f),
                            labelColor = tokens.glassTextSecondary
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = selected,
                            borderColor = scheme.outline,
                            selectedBorderColor = tokens.glassTextPrimary
                        ),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("weather_chip_${effect.name.lowercase(Locale.US)}")
                    )
                }
            }
        }
    }
}

@Composable
private fun TelemetrySummaryGrid(
    hudState: HudTelemetryState,
    onRefreshAll: () -> Unit
) {
    EqualTelemetryGrid(
        modifier = Modifier.fillMaxWidth()
    ) {
        TelemetryMiniCard(
            modifier = Modifier.testTag("telemetry_card_pin"),
            title = "PIN",
            value = "${hudState.batteryPercent}%",
            subtitle = if (hudState.isCharging) "Đang sạc • ${hudState.batteryVoltageMv}mV"
            else "Dùng pin • ${hudState.batteryVoltageMv}mV",
            accent = Color(HudTelemetryMetrics.resolveBatteryColorArgb(hudState.batteryPercent)),
            icon = Icons.Default.BatteryChargingFull,
            onClick = onRefreshAll
        )
        TelemetryMiniCard(
            modifier = Modifier.testTag("telemetry_card_temp"),
            title = "NHIỆT ĐỘ",
            value = String.format(Locale.US, "%.1f°C", hudState.batteryTempC),
            subtitle = "${HudTelemetryMetrics.resolveTemperatureStatusLabel(hudState.batteryTempC)} • Cảm biến pin",
            accent = Color(HudTelemetryMetrics.resolveTemperatureColorArgb(hudState.batteryTempC)),
            icon = Icons.Default.Thermostat,
            onClick = onRefreshAll
        )
        TelemetryMiniCard(
            modifier = Modifier.testTag("telemetry_card_ram"),
            title = "RAM",
            value = HudTelemetryMetrics.formatCapacityRatio(hudState.ramUsedGb, hudState.ramTotalGb),
            subtitle = "Đang dùng ${hudState.ramUsedPercent}% RAM",
            accent = HudPurpleAccent,
            icon = Icons.Default.Memory,
            onClick = onRefreshAll
        )
        TelemetryMiniCard(
            modifier = Modifier.testTag("telemetry_card_storage"),
            title = "BỘ NHỚ",
            value = HudTelemetryMetrics.formatCapacityRatio(hudState.storageUsedGb, hudState.storageTotalGb),
            subtitle = "Đang dùng ${hudState.storageUsedPercent}% bộ nhớ",
            accent = HudIceBlue,
            icon = Icons.Default.Storage,
            onClick = onRefreshAll
        )
    }
}

@Composable
private fun EqualTelemetryGrid(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    Layout(
        modifier = modifier,
        content = content
    ) { measurables, constraints ->
        val spacingPx = 10.dp.roundToPx()
        val columns = if (constraints.maxWidth >= 680.dp.roundToPx() && measurables.size == 4) 4 else 2
        val totalGapW = spacingPx * (columns - 1)
        val cellWidth = ((constraints.maxWidth - totalGapW) / columns).coerceAtLeast(1)
        val minHeightPx = 96.dp.roundToPx()
        val maxChildIntrinsicH = measurables.maxOfOrNull { it.maxIntrinsicHeight(cellWidth) } ?: minHeightPx
        val cellHeight = maxOf(minHeightPx, maxChildIntrinsicH)
        val childConstraints = Constraints.fixed(width = cellWidth, height = cellHeight)
        val placeables = measurables.map { it.measure(childConstraints) }

        val rows = (placeables.size + columns - 1) / columns
        val totalWidth = cellWidth * columns + totalGapW
        val totalHeight = cellHeight * rows + spacingPx * (rows - 1).coerceAtLeast(0)

        layout(totalWidth, totalHeight) {
            placeables.forEachIndexed { index, placeable ->
                val col = index % columns
                val row = index / columns
                val x = col * (cellWidth + spacingPx)
                val y = row * (cellHeight + spacingPx)
                placeable.placeRelative(x, y)
            }
        }
    }
}

@Composable
private fun TelemetryMiniCard(
    modifier: Modifier = Modifier,
    title: String,
    value: String,
    subtitle: String,
    accent: Color,
    icon: ImageVector,
    onClick: () -> Unit
) {
    val tokens = LocalHudGlassTokens.current
    val scheme = MaterialTheme.colorScheme
    Card(
        onClick = onClick,
        modifier = modifier.fillMaxSize(),
        colors = CardDefaults.cardColors(containerColor = scheme.surface),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.45f)),
        shape = RoundedCornerShape(14.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(accent.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = title,
                    tint = accent,
                    modifier = Modifier.size(22.dp)
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelMedium,
                    color = accent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = value,
                    style = MaterialTheme.typography.titleMedium,
                    color = tokens.glassTextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = tokens.glassTextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun WeatherRefreshCard(
    hudState: HudTelemetryState,
    isRefreshingWeather: Boolean,
    onRefreshWeather: () -> Unit,
    onSelectInterval: (Int) -> Unit
) {
    val unitSuffix = if (hudState.useFahrenheit) "°F" else "°C"
    fun formatTemp(tempC: Int?): String {
        if (tempC == null) return "--"
        val converted = if (hudState.useFahrenheit) ((tempC * 9f / 5f) + 32f).roundToInt() else tempC
        return "$converted$unitSuffix"
    }

    val updatedText = remember(
        hudState.weatherValidAtMillis,
        hudState.weatherUpdatedAtMillis,
        hudState.weatherSource,
        hudState.isWeatherStale
    ) {
        if (hudState.weatherUpdatedAtMillis <= 0L && hudState.weatherValidAtMillis <= 0L) {
            "Chưa có dữ liệu thời tiết cho vị trí hiện tại"
        } else {
            val fmt = SimpleDateFormat("HH:mm • dd/MM", Locale.forLanguageTag("vi-VN"))
            val fetchVerb = if (hudState.weatherSource == WeatherDataSource.HONOR_SYSTEM_WEATHER) {
                "Đọc offline lúc"
            } else {
                "Tải lúc"
            }
            val parts = mutableListOf<String>()
            if (hudState.weatherValidAtMillis > 0L) {
                parts.add("Dữ liệu lúc ${fmt.format(Date(hudState.weatherValidAtMillis))}")
            }
            if (hudState.weatherUpdatedAtMillis > 0L) {
                parts.add("$fetchVerb ${fmt.format(Date(hudState.weatherUpdatedAtMillis))}")
            }
            val prefix = if (hudState.isWeatherStale) "Lưu đệm cũ • " else ""
            "$prefix${hudState.weatherSource.label} • ${parts.joinToString(" • ")}"
        }
    }

    val intervalOptions = listOf(
        15 to "15 phút",
        30 to "30 phút",
        60 to "60 phút",
        0 to "Thủ công"
    )

    val tokens = LocalHudGlassTokens.current
    val scheme = MaterialTheme.colorScheme
    Card(
        colors = CardDefaults.cardColors(containerColor = scheme.surface),
        border = BorderStroke(1.dp, scheme.outline),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "LÀM MỚI DỮ LIỆU THỜI TIẾT",
                        style = MaterialTheme.typography.titleMedium,
                        color = tokens.glassTextPrimary
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = updatedText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = tokens.glassTextSecondary
                    )
                }

                Button(
                    onClick = onRefreshWeather,
                    enabled = !isRefreshingWeather,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = scheme.primary,
                        contentColor = scheme.onPrimary,
                        disabledContainerColor = scheme.primary.copy(alpha = 0.55f),
                        disabledContentColor = scheme.onPrimary
                    ),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("refresh_weather_button")
                ) {
                    if (isRefreshingWeather) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = scheme.onPrimary
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Đang tải...",
                            fontWeight = FontWeight.Bold
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = stringResource(R.string.cd_refresh_data),
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Làm mới",
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(scheme.surfaceVariant.copy(alpha = 0.65f))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "${hudState.locationName} • ${hudState.weatherConditionLabel}",
                        style = MaterialTheme.typography.bodyLarge,
                        color = tokens.glassTextPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Cao ${formatTemp(hudState.highTempC)}  •  Thấp ${formatTemp(hudState.lowTempC)}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = tokens.glassTextSecondary
                    )
                }
                Text(
                    text = formatTemp(hudState.currentTempC),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = tokens.glassTextPrimary
                )
            }

            if (!hudState.weatherError.isNullOrBlank()) {
                Text(
                    text = "Lỗi đồng bộ: ${hudState.weatherError}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = tokens.accentOrange
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Schedule,
                        contentDescription = null,
                        tint = tokens.glassTextPrimary,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "Chu kỳ tự động làm mới",
                        style = MaterialTheme.typography.labelLarge,
                        color = tokens.glassTextPrimary
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    intervalOptions.forEach { (minutes, label) ->
                        val selected = hudState.autoRefreshIntervalMinutes == minutes
                        FilterChip(
                            selected = selected,
                            onClick = { onSelectInterval(minutes) },
                            label = { Text(label) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = scheme.primary.copy(alpha = 0.16f),
                                selectedLabelColor = tokens.glassTextPrimary,
                                containerColor = scheme.surfaceVariant.copy(alpha = 0.55f),
                                labelColor = tokens.glassTextSecondary
                            ),
                            border = FilterChipDefaults.filterChipBorder(
                                enabled = true,
                                selected = selected,
                                borderColor = scheme.outline,
                                selectedBorderColor = tokens.glassTextPrimary
                            ),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("auto_refresh_chip_$minutes")
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LocationConfigCard(
    hudState: HudTelemetryState,
    searchQuery: String,
    searchResults: List<CityOption>,
    isSearching: Boolean,
    onSearchQueryChange: (String) -> Unit,
    onSelectCity: (CityOption) -> Unit,
    onRequestGps: () -> Unit
) {
    val tokens = LocalHudGlassTokens.current
    val scheme = MaterialTheme.colorScheme
    Card(
        colors = CardDefaults.cardColors(containerColor = scheme.surface),
        border = BorderStroke(1.dp, scheme.outline),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.LocationOn,
                            contentDescription = null,
                            tint = tokens.glassTextPrimary,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "KHU VỰC THỜI TIẾT: ${hudState.locationName}",
                            style = MaterialTheme.typography.titleMedium,
                            color = tokens.glassTextPrimary
                        )
                    }
                    Spacer(modifier = Modifier.height(2.dp))
                    val sourceHint = if (hudState.weatherSource == WeatherDataSource.UNAVAILABLE) {
                        "MET Norway"
                    } else {
                        hudState.weatherSource.label
                    }
                    Text(
                        text = if (hudState.useGpsLocation) {
                            "Định vị GPS tự động đang bật • $sourceHint"
                        } else {
                            "Đang dùng khu vực chọn thủ công • $sourceHint"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (hudState.useGpsLocation) tokens.accentGreen else tokens.glassTextSecondary
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = onSearchQueryChange,
                    placeholder = { Text("Tìm thành phố (vd: Cần Thơ, Hà Nội)...") },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = stringResource(R.string.cd_location_search),
                            tint = tokens.glassTextPrimary
                        )
                    },
                    trailingIcon = {
                        if (isSearching) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = tokens.glassTextPrimary
                            )
                        }
                    },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = tokens.glassTextPrimary,
                        unfocusedBorderColor = scheme.outline,
                        focusedTextColor = tokens.glassTextPrimary,
                        unfocusedTextColor = tokens.glassTextPrimary,
                        focusedContainerColor = scheme.surfaceVariant.copy(alpha = 0.55f),
                        unfocusedContainerColor = scheme.surfaceVariant.copy(alpha = 0.40f)
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("city_search_input")
                )

                OutlinedButton(
                    onClick = onRequestGps,
                    border = BorderStroke(
                        1.dp,
                        if (hudState.useGpsLocation) tokens.accentGreen else scheme.outline
                    ),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = if (hudState.useGpsLocation) {
                            tokens.accentGreen.copy(alpha = 0.16f)
                        } else {
                            Color.Transparent
                        }
                    ),
                    modifier = Modifier
                        .heightIn(min = 52.dp)
                        .testTag("gps_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.MyLocation,
                        contentDescription = stringResource(R.string.cd_use_gps),
                        tint = if (hudState.useGpsLocation) tokens.accentGreen else tokens.glassTextPrimary,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = if (hudState.useGpsLocation) "GPS • Bật" else "GPS",
                        color = if (hudState.useGpsLocation) tokens.accentGreen else tokens.glassTextPrimary
                    )
                }
            }

            AnimatedVisibility(visible = searchResults.isNotEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(scheme.surfaceVariant.copy(alpha = 0.65f))
                ) {
                    searchResults.forEachIndexed { index, city ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelectCity(city) }
                                .padding(horizontal = 12.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = city.name,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = tokens.glassTextPrimary
                                )
                                if (city.displaySubtitle.isNotBlank()) {
                                    Text(
                                        text = city.displaySubtitle,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = tokens.glassTextSecondary
                                    )
                                }
                            }
                            Text(
                                text = "Chọn",
                                style = MaterialTheme.typography.labelMedium,
                                color = tokens.glassTextPrimary
                            )
                        }
                        if (index < searchResults.lastIndex) {
                            HorizontalDivider(color = scheme.outline.copy(alpha = 0.4f))
                        }
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                WeatherServiceClient.presetVietnamCities.forEach { city ->
                    val selected = city.name.equals(hudState.locationName, ignoreCase = true)
                    FilterChip(
                        selected = selected,
                        onClick = { onSelectCity(city) },
                        label = { Text(city.name) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = scheme.primary.copy(alpha = 0.16f),
                            selectedLabelColor = tokens.glassTextPrimary,
                            containerColor = scheme.surfaceVariant.copy(alpha = 0.55f),
                            labelColor = tokens.glassTextSecondary
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = selected,
                            borderColor = scheme.outline,
                            selectedBorderColor = tokens.glassTextPrimary
                        ),
                        modifier = Modifier.heightIn(min = 48.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun DisplaySettingsCard(
    hudState: HudTelemetryState,
    onThemeModeChange: (AppThemeMode) -> Unit,
    onToggle24Hour: (Boolean) -> Unit,
    onToggleFahrenheit: (Boolean) -> Unit
) {
    val tokens = LocalHudGlassTokens.current
    val scheme = MaterialTheme.colorScheme
    Card(
        colors = CardDefaults.cardColors(containerColor = scheme.surface),
        border = BorderStroke(1.dp, scheme.outline),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "HIỂN THỊ WIDGET",
                style = MaterialTheme.typography.titleMedium,
                color = tokens.glassTextPrimary
            )

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Chế độ nền ứng dụng",
                    style = MaterialTheme.typography.bodyLarge,
                    color = tokens.glassTextPrimary
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AppThemeMode.entries.forEach { mode ->
                        val selected = hudState.themeMode == mode
                        FilterChip(
                            selected = selected,
                            onClick = { onThemeModeChange(mode) },
                            label = { Text(mode.displayName) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = scheme.primary.copy(alpha = 0.18f),
                                selectedLabelColor = tokens.glassTextPrimary,
                                containerColor = scheme.surfaceVariant.copy(alpha = 0.55f),
                                labelColor = tokens.glassTextSecondary
                            ),
                            border = FilterChipDefaults.filterChipBorder(
                                enabled = true,
                                selected = selected,
                                borderColor = scheme.outline,
                                selectedBorderColor = tokens.glassTextPrimary
                            ),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("home_theme_chip_${mode.name.lowercase(Locale.US)}")
                        )
                    }
                }
            }

            HorizontalDivider(color = scheme.outline.copy(alpha = 0.4f))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Đồng hồ 24 giờ",
                        style = MaterialTheme.typography.bodyLarge,
                        color = tokens.glassTextPrimary
                    )
                    Text(
                        text = "Hiển thị định dạng 00:00 – 23:59",
                        style = MaterialTheme.typography.bodyMedium,
                        color = tokens.glassTextSecondary
                    )
                }
                Switch(
                    checked = hudState.use24Hour,
                    onCheckedChange = onToggle24Hour,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = scheme.onPrimary,
                        checkedTrackColor = scheme.primary
                    ),
                    modifier = Modifier.testTag("toggle_24h")
                )
            }

            HorizontalDivider(color = scheme.outline.copy(alpha = 0.4f))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Đơn vị độ F (°F)",
                        style = MaterialTheme.typography.bodyLarge,
                        color = tokens.glassTextPrimary
                    )
                    Text(
                        text = "Mặc định dùng độ C (°C) cho thời tiết & thiết bị",
                        style = MaterialTheme.typography.bodyMedium,
                        color = tokens.glassTextSecondary
                    )
                }
                Switch(
                    checked = hudState.useFahrenheit,
                    onCheckedChange = onToggleFahrenheit,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = tokens.accentOrange
                    ),
                    modifier = Modifier.testTag("toggle_fahrenheit")
                )
            }
        }
    }
}
