package com.example.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.PowerManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.AddToHomeScreen
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.Brightness2
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Thermostat
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material.icons.filled.Widgets
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.example.R
import com.example.data.WeatherServiceClient
import com.example.graphics.LightweightAnimationEngine
import com.example.model.AppThemeMode
import com.example.model.CityOption
import com.example.model.HudTelemetryMetrics
import com.example.model.HudTelemetryState
import com.example.model.WeatherDataSource
import com.example.model.WeatherEffectType
import com.example.ui.components.GlassPillChip
import com.example.ui.components.GlassPrimaryButton
import com.example.ui.components.GlassProgressBar
import com.example.ui.components.GlassSecondaryButton
import com.example.ui.components.GlassTintedIconBadge
import com.example.ui.components.LiquidGlassSurfaceCard
import com.example.ui.components.WmoWeatherIcon
import com.example.ui.theme.LocalHudGlassTokens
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

private const val PREVIEW_EFFECT_MAX_DURATION_MS = 6_000L

@Immutable
private data class QuickShortcutItem(
    val id: String,
    val label: String,
    val icon: ImageVector,
    val onClick: () -> Unit
)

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

    // Track user-triggered weather effect preview burst (strictly capped at ~6 seconds, zero infinite loop)
    var effectPlayToken by remember { mutableIntStateOf(0) }
    val previewOverride = uiState.previewWeatherOverride
    val shouldRunLimitedPreview = previewOverride != null &&
        effectPlayToken > 0 &&
        uiState.hudState.customization.showWeatherSection

    // Preload weather icon off the main thread; load animation frames only during user-triggered preview
    LaunchedEffect(
        uiState.hudState.weatherEffect,
        uiState.hudState.weatherCode,
        uiState.hudState.isDay,
        shouldRunLimitedPreview,
        uiState.hudState.customization.showWeatherSection
    ) {
        if (!uiState.hudState.customization.showWeatherSection) return@LaunchedEffect
        withContext(Dispatchers.IO) {
            HtcWeatherAssets.preloadForEffect(
                context = context,
                effect = uiState.hudState.weatherEffect,
                isDay = uiState.hudState.isDay,
                includeAnimationFrames = shouldRunLimitedPreview,
                wmoCode = uiState.hudState.weatherCode
            )
        }
    }

    // Finite preview animation clock: starts ONLY when user taps a weather effect chip,
    // stops after ~6s, when leaving tab, or on ON_PAUSE.
    val animTimeState = remember { mutableFloatStateOf(0f) }
    val latestBatteryPercent by rememberUpdatedState(uiState.hudState.batteryPercent)
    val latestIsCharging by rememberUpdatedState(uiState.hudState.isCharging)
    val latestBatteryTemp by rememberUpdatedState(uiState.hudState.batteryTempC)
    LaunchedEffect(lifecycleOwner, effectPlayToken, previewOverride) {
        if (previewOverride == null || effectPlayToken <= 0) {
            animTimeState.floatValue = 0f
            return@LaunchedEffect
        }
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val animId = "dashboard_preview_oneshot"
        val frameIntervalMs = LightweightAnimationEngine.resolveIntervalMs(
            LightweightAnimationEngine.AnimationMode.CALM_WEATHER
        )
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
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
                return@repeatOnLifecycle
            }
            LightweightAnimationEngine.registerActive(animId)
            try {
                val startMs = System.currentTimeMillis()
                while (isActive) {
                    val elapsedMs = System.currentTimeMillis() - startMs
                    if (elapsedMs >= PREVIEW_EFFECT_MAX_DURATION_MS) {
                        animTimeState.floatValue = 0f
                        break
                    }
                    animTimeState.floatValue = (elapsedMs / 1_000f) * 0.78f
                    delay(frameIntervalMs)
                }
            } finally {
                animTimeState.floatValue = 0f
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

    val shortcuts = remember(
        onNavigateWeatherDetails,
        onNavigateHourly,
        onNavigateDaily,
        onNavigateSystemMonitor,
        onNavigateWidgetGallery,
        onNavigateWidgetCustomizer,
        onNavigateLocations,
        onNavigateSettings,
        onNavigateAbout
    ) {
        listOf(
            QuickShortcutItem("weather", "Thời tiết chi tiết", Icons.Default.Schedule, onNavigateWeatherDetails),
            QuickShortcutItem("hourly", "Theo giờ 24h", Icons.Default.Schedule, onNavigateHourly),
            QuickShortcutItem("daily", "7 ngày", Icons.Default.CalendarMonth, onNavigateDaily),
            QuickShortcutItem("system", "Phần cứng", Icons.Default.Settings, onNavigateSystemMonitor),
            QuickShortcutItem("gallery", "Kho Widget", Icons.Default.Widgets, onNavigateWidgetGallery),
            QuickShortcutItem("customize", "Tùy chỉnh", Icons.Default.Tune, onNavigateWidgetCustomizer),
            QuickShortcutItem("locations", "Địa điểm", Icons.Default.LocationOn, onNavigateLocations),
            QuickShortcutItem("settings", "Cài đặt", Icons.Default.Settings, onNavigateSettings),
            QuickShortcutItem("about", "Giới thiệu", Icons.Outlined.Info, onNavigateAbout)
        )
    }

    val hudState = uiState.hudState

    LazyColumn(
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = 860.dp),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item(key = "hud_preview") {
            LiveHudPreviewSection(
                hudState = hudState,
                hudFonts = hudFonts,
                isPlayingEffect = shouldRunLimitedPreview,
                animTimeProvider = { animTimeState.floatValue },
                onTapClock = onOpenClock,
                onTapWeather = onOpenWeatherApp,
                onTapRefreshAll = onSyncWidget,
                onPinWidget = onPinWidget,
                onSyncWidget = onSyncWidget,
                isPinSupported = uiState.isPinSupported
            )
        }

        item(key = "quick_shortcuts") {
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(items = shortcuts, key = { it.id }) { item ->
                    GlassPillChip(
                        selected = false,
                        onClick = item.onClick,
                        cornerRadius = 18.dp,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                    ) {
                        Icon(
                            imageVector = item.icon,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = item.label,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium
                            ),
                            maxLines = 1
                        )
                    }
                }
            }
        }

        item(key = "weather_effects") {
            WeatherEffectSelectorCard(
                isDay = hudState.isDay,
                previewOverride = previewOverride,
                onSelectEffect = { effect ->
                    onSelectWeatherEffect(effect)
                    if (effect != null) {
                        effectPlayToken++
                    } else {
                        effectPlayToken = 0
                    }
                },
                onToggleDayNight = { nextIsDay ->
                    onToggleDayNight(nextIsDay)
                    if (previewOverride != null) {
                        effectPlayToken++
                    }
                }
            )
        }

        item(key = "telemetry_grid") {
            TelemetrySummaryGrid(
                batteryPercent = hudState.batteryPercent,
                isCharging = hudState.isCharging,
                batteryVoltageMv = hudState.batteryVoltageMv,
                batteryTempC = hudState.batteryTempC,
                ramUsedGb = hudState.ramUsedGb,
                ramTotalGb = hudState.ramTotalGb,
                ramUsedPercent = hudState.ramUsedPercent,
                storageUsedGb = hudState.storageUsedGb,
                storageTotalGb = hudState.storageTotalGb,
                storageUsedPercent = hudState.storageUsedPercent,
                onRefreshAll = onSyncWidget
            )
        }

        item(key = "weather_refresh") {
            WeatherRefreshCard(
                locationName = hudState.locationName,
                conditionLabel = hudState.weatherConditionLabel,
                weatherCode = hudState.weatherCode,
                isDay = hudState.isDay,
                currentTempC = hudState.currentTempC,
                highTempC = hudState.highTempC,
                lowTempC = hudState.lowTempC,
                useFahrenheit = hudState.useFahrenheit,
                weatherSource = hudState.weatherSource,
                weatherValidAtMillis = hudState.weatherValidAtMillis,
                weatherUpdatedAtMillis = hudState.weatherUpdatedAtMillis,
                isWeatherStale = hudState.isWeatherStale,
                weatherError = hudState.weatherError,
                autoRefreshIntervalMinutes = hudState.autoRefreshIntervalMinutes,
                isRefreshingWeather = uiState.isRefreshingWeather,
                onRefreshWeather = onRefreshWeather,
                onSelectInterval = onAutoRefreshIntervalChange
            )
        }

        item(key = "location_config") {
            LocationConfigCard(
                locationName = hudState.locationName,
                useGpsLocation = hudState.useGpsLocation,
                weatherSource = hudState.weatherSource,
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
        }

        item(key = "display_settings") {
            DisplaySettingsCard(
                themeMode = hudState.themeMode,
                use24Hour = hudState.use24Hour,
                useFahrenheit = hudState.useFahrenheit,
                onThemeModeChange = onThemeModeChange,
                onToggle24Hour = onToggle24Hour,
                onToggleFahrenheit = onToggleFahrenheit
            )
        }

        item(key = "bottom_spacer") {
            Spacer(modifier = Modifier.height(10.dp))
        }
    }
}

@Composable
private fun LiveHudPreviewSection(
    hudState: HudTelemetryState,
    hudFonts: HudFonts,
    isPlayingEffect: Boolean,
    animTimeProvider: () -> Float,
    onTapClock: () -> Unit,
    onTapWeather: () -> Unit,
    onTapRefreshAll: () -> Unit,
    onPinWidget: () -> Unit,
    onSyncWidget: () -> Unit,
    isPinSupported: Boolean
) {
    val tokens = LocalHudGlassTokens.current
    val previewTitle = remember(tokens.accentCyan, tokens.glassTextPrimary) {
        buildAnnotatedString {
            withStyle(SpanStyle(color = tokens.glassTextPrimary, fontWeight = FontWeight.Bold)) {
                append("LIQUID GLASS HUD ")
            }
            withStyle(SpanStyle(color = tokens.accentCyan, fontWeight = FontWeight.Bold)) {
                append("• 5x2")
            }
        }
    }

    LiquidGlassSurfaceCard(
        cornerRadius = 24.dp,
        contentPadding = 16.dp
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = previewTitle,
                style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.sp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "${hudState.weatherConditionLabel} • ${if (hudState.isDay) "Ban ngày" else "Ban đêm"}",
                style = MaterialTheme.typography.bodySmall.copy(
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium
                ),
                color = tokens.glassTextPrimary.copy(alpha = 0.84f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Spacer(modifier = Modifier.height(12.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2.45f)
                .clip(RoundedCornerShape(16.dp))
                .drawWithCache {
                    val bgBrush = Brush.linearGradient(
                        colors = if (tokens.isDark) {
                            listOf(Color(0xFF0A1626), Color(0xFF17273D), Color(0xFF0C1728))
                        } else {
                            listOf(Color(0xFF19283D), Color(0xFF283B54), Color(0xFF142235))
                        }
                    )
                    val rimStroke = Stroke(width = 1.dp.toPx())
                    val cr = 16.dp.toPx()
                    val rimBrush = Brush.linearGradient(
                        colors = listOf(
                            Color.White.copy(alpha = 0.30f),
                            Color.White.copy(alpha = 0.08f),
                            Color.White.copy(alpha = 0.20f)
                        )
                    )
                    onDrawBehind {
                        drawRoundRect(brush = bgBrush, cornerRadius = CornerRadius(cr, cr))
                        drawRoundRect(
                            brush = rimBrush,
                            cornerRadius = CornerRadius(cr, cr),
                            style = rimStroke
                        )
                    }
                }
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
            val spriteEpoch by HtcWeatherAssets.spriteReadyEpoch.collectAsStateWithLifecycle()
            Canvas(modifier = Modifier.fillMaxSize()) {
                val readyEpoch = spriteEpoch
                val t = if (isPlayingEffect) animTimeProvider() else 0f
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
                            includeWeatherEffects = isPlayingEffect
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            GlassPrimaryButton(
                onClick = onPinWidget,
                modifier = Modifier
                    .weight(1f)
                    .testTag("pin_widget_button"),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 13.dp)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.AddToHomeScreen,
                    contentDescription = stringResource(R.string.cd_pin_widget),
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (isPinSupported) "Ghim ra màn hình (5x2)" else "Hướng dẫn thêm Widget 5x2",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            GlassSecondaryButton(
                onClick = onSyncWidget,
                modifier = Modifier.testTag("sync_widget_button"),
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 13.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Refresh,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(text = "Đồng bộ", maxLines = 1)
            }
        }
    }
}

@Composable
private fun WeatherEffectSelectorCard(
    isDay: Boolean,
    previewOverride: WeatherEffectType?,
    onSelectEffect: (WeatherEffectType?) -> Unit,
    onToggleDayNight: (Boolean) -> Unit
) {
    val tokens = LocalHudGlassTokens.current
    val effects = remember { WeatherEffectType.entries.toList() }

    LiquidGlassSurfaceCard(
        cornerRadius = 24.dp,
        contentPadding = 16.dp
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                Text(
                    text = "HIỆU ỨNG THỜI TIẾT (10 TRẠNG THÁI)",
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    color = tokens.glassTextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = if (previewOverride == null) {
                        "Đang chạy tự động theo thời tiết thực tế"
                    } else {
                        "Đang xem thử (6s): ${previewOverride.displayName}"
                    },
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                    color = tokens.glassTextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            GlassSecondaryButton(
                onClick = { onToggleDayNight(!isDay) },
                accentColor = if (isDay) tokens.accentCyan else tokens.accentBlue,
                active = true,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                modifier = Modifier.testTag("day_night_toggle_button")
            ) {
                Icon(
                    imageVector = if (isDay) Icons.Default.WbSunny else Icons.Default.Brightness2,
                    contentDescription = null,
                    tint = if (isDay) tokens.accentAmber else tokens.accentBlue,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = if (isDay) "Ngày" else "Đêm",
                    color = tokens.glassTextPrimary,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item(key = "effect_auto") {
                val autoSelected = previewOverride == null
                GlassPillChip(
                    selected = autoSelected,
                    onClick = { onSelectEffect(null) },
                    cornerRadius = 14.dp,
                    selectedAccent = tokens.accentGreen,
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 11.dp),
                    modifier = Modifier.testTag("weather_chip_auto")
                ) {
                    Text(text = "Tự động", maxLines = 1)
                }
            }
            items(items = effects, key = { it.name }) { effect ->
                val selected = previewOverride == effect
                GlassPillChip(
                    selected = selected,
                    onClick = { onSelectEffect(effect) },
                    cornerRadius = 14.dp,
                    selectedAccent = tokens.accentCyan,
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 11.dp),
                    modifier = Modifier.testTag("weather_chip_${effect.name.lowercase(Locale.US)}")
                ) {
                    Text(text = effect.displayName, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun TelemetrySummaryGrid(
    batteryPercent: Int,
    isCharging: Boolean,
    batteryVoltageMv: Int,
    batteryTempC: Float,
    ramUsedGb: Float,
    ramTotalGb: Float,
    ramUsedPercent: Int,
    storageUsedGb: Float,
    storageTotalGb: Float,
    storageUsedPercent: Int,
    onRefreshAll: () -> Unit
) {
    val tokens = LocalHudGlassTokens.current
    val tempProgress = ((batteryTempC - 20f) / 30f).coerceIn(0.08f, 1f)
    val batteryAccent = tokens.accentGreen
    val tempAccent = Color(HudTelemetryMetrics.resolveTemperatureColorArgb(batteryTempC))
    val ramAccent = tokens.accentPurple
    val storageAccent = tokens.accentCyan

    EqualTelemetryGrid(modifier = Modifier.fillMaxWidth()) {
        TelemetryTileCard(
            modifier = Modifier.testTag("telemetry_card_pin"),
            title = "PIN",
            value = "$batteryPercent%",
            subtitle = if (isCharging) "Đang sạc • ${batteryVoltageMv}mV" else "Dùng pin • ${batteryVoltageMv}mV",
            accent = batteryAccent,
            progress = batteryPercent / 100f,
            barStartColor = batteryAccent.copy(alpha = 0.72f),
            barEndColor = batteryAccent,
            icon = Icons.Default.BatteryChargingFull,
            onClick = onRefreshAll
        )
        TelemetryTileCard(
            modifier = Modifier.testTag("telemetry_card_temp"),
            title = "NHIỆT ĐỘ",
            value = String.format(Locale.US, "%.1f°C", batteryTempC),
            subtitle = "${HudTelemetryMetrics.resolveTemperatureStatusLabel(batteryTempC)} • Cảm biến pin",
            accent = tempAccent,
            progress = tempProgress,
            barStartColor = tokens.accentBlue,
            barEndColor = tempAccent,
            icon = Icons.Default.Thermostat,
            onClick = onRefreshAll
        )
        TelemetryTileCard(
            modifier = Modifier.testTag("telemetry_card_ram"),
            title = "RAM",
            value = HudTelemetryMetrics.formatCapacityRatio(ramUsedGb, ramTotalGb),
            subtitle = "Đang dùng $ramUsedPercent% RAM",
            accent = ramAccent,
            progress = ramUsedPercent / 100f,
            barStartColor = tokens.accentIndigo,
            barEndColor = Color(0xFFC084FC),
            icon = Icons.Default.Memory,
            onClick = onRefreshAll
        )
        TelemetryTileCard(
            modifier = Modifier.testTag("telemetry_card_storage"),
            title = "BỘ NHỚ",
            value = HudTelemetryMetrics.formatCapacityRatio(storageUsedGb, storageTotalGb),
            subtitle = "Đang dùng $storageUsedPercent% bộ nhớ",
            accent = storageAccent,
            progress = storageUsedPercent / 100f,
            barStartColor = Color(0xFF0EA5E9),
            barEndColor = Color(0xFF67E8F9),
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
    Layout(modifier = modifier, content = content) { measurables, constraints ->
        val spacingPx = 10.dp.roundToPx()
        val columns = if (constraints.maxWidth >= 680.dp.roundToPx() && measurables.size == 4) 4 else 2
        val totalGapW = spacingPx * (columns - 1)
        val cellWidth = ((constraints.maxWidth - totalGapW) / columns).coerceAtLeast(1)
        val minHeightPx = 112.dp.roundToPx()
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
                placeable.placeRelative(
                    col * (cellWidth + spacingPx),
                    row * (cellHeight + spacingPx)
                )
            }
        }
    }
}

@Composable
private fun TelemetryTileCard(
    modifier: Modifier = Modifier,
    title: String,
    value: String,
    subtitle: String,
    accent: Color,
    progress: Float,
    barStartColor: Color,
    barEndColor: Color,
    icon: ImageVector,
    onClick: () -> Unit
) {
    val tokens = LocalHudGlassTokens.current
    LiquidGlassSurfaceCard(
        modifier = modifier.fillMaxSize(),
        cornerRadius = 20.dp,
        accentColor = accent,
        strongTint = true,
        contentPadding = 13.dp,
        onClick = onClick
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            GlassTintedIconBadge(accent = accent, size = 40.dp, cornerRadius = 12.dp) {
                Icon(
                    imageVector = icon,
                    contentDescription = title,
                    tint = accent,
                    modifier = Modifier.size(21.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.6.sp
                    ),
                    color = accent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = value,
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontSize = 19.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    color = tokens.glassTextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp),
                    color = tokens.glassTextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Spacer(modifier = Modifier.weight(1f))
        Spacer(modifier = Modifier.height(10.dp))
        GlassProgressBar(
            progress = progress,
            startColor = barStartColor,
            endColor = barEndColor,
            height = 6.dp
        )
    }
}

@Composable
private fun WeatherRefreshCard(
    locationName: String,
    conditionLabel: String,
    weatherCode: Int,
    isDay: Boolean,
    currentTempC: Int?,
    highTempC: Int?,
    lowTempC: Int?,
    useFahrenheit: Boolean,
    weatherSource: WeatherDataSource,
    weatherValidAtMillis: Long,
    weatherUpdatedAtMillis: Long,
    isWeatherStale: Boolean,
    weatherError: String?,
    autoRefreshIntervalMinutes: Int,
    isRefreshingWeather: Boolean,
    onRefreshWeather: () -> Unit,
    onSelectInterval: (Int) -> Unit
) {
    val tokens = LocalHudGlassTokens.current
    val unitSuffix = if (useFahrenheit) "°F" else "°C"
    fun formatTemp(tempC: Int?): String {
        if (tempC == null) return "--"
        val converted = if (useFahrenheit) ((tempC * 9f / 5f) + 32f).roundToInt() else tempC
        return "$converted$unitSuffix"
    }

    val updatedText = remember(weatherValidAtMillis, weatherUpdatedAtMillis, weatherSource, isWeatherStale) {
        if (weatherUpdatedAtMillis <= 0L && weatherValidAtMillis <= 0L) {
            "Chưa có dữ liệu thời tiết cho vị trí hiện tại"
        } else {
            val fmt = SimpleDateFormat("HH:mm • dd/MM", Locale.forLanguageTag("vi-VN"))
            val parts = mutableListOf<String>()
            if (weatherValidAtMillis > 0L) {
                parts.add("Dữ liệu lúc ${fmt.format(Date(weatherValidAtMillis))}")
            }
            if (weatherUpdatedAtMillis > 0L) {
                parts.add("Tải lúc ${fmt.format(Date(weatherUpdatedAtMillis))}")
            }
            val prefix = if (isWeatherStale) "Lưu đệm cũ • " else ""
            "$prefix${weatherSource.label} • ${parts.joinToString(" • ")}"
        }
    }

    val intervalOptions = remember {
        listOf(
            15 to "15 phút",
            30 to "30 phút",
            60 to "60 phút",
            0 to "Thủ công"
        )
    }

    LiquidGlassSurfaceCard(cornerRadius = 24.dp, contentPadding = 16.dp) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                Text(
                    text = "LÀM MỚI DỮ LIỆU THỜI TIẾT",
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    color = tokens.glassTextPrimary
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = updatedText,
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                    color = tokens.glassTextSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            GlassPrimaryButton(
                onClick = onRefreshWeather,
                enabled = !isRefreshingWeather,
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                modifier = Modifier.testTag("refresh_weather_button")
            ) {
                if (isRefreshingWeather) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = tokens.primaryButtonContent
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Đang tải...")
                } else {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = stringResource(R.string.cd_refresh_data),
                        modifier = Modifier.size(17.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Làm mới", maxLines = 1)
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(tokens.glassPanelTint)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                Text(
                    text = "$locationName • $conditionLabel",
                    style = MaterialTheme.typography.bodyLarge.copy(
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold
                    ),
                    color = tokens.glassTextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "Cao ${formatTemp(highTempC)}  •  Thấp ${formatTemp(lowTempC)}",
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                    color = tokens.glassTextSecondary
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                WmoWeatherIcon(
                    wmoCode = weatherCode,
                    isDay = isDay,
                    modifier = Modifier.size(28.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = formatTemp(currentTempC),
                    style = MaterialTheme.typography.headlineSmall.copy(
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    color = tokens.glassTextPrimary
                )
            }
        }

        if (!weatherError.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "Lỗi đồng bộ: $weatherError",
                style = MaterialTheme.typography.bodySmall,
                color = tokens.accentOrange
            )
        }

        Spacer(modifier = Modifier.height(12.dp))

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Schedule,
                contentDescription = null,
                tint = tokens.glassTextPrimary.copy(alpha = 0.90f),
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = "Chu kỳ tự động làm mới",
                style = MaterialTheme.typography.labelLarge.copy(
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                ),
                color = tokens.glassTextPrimary
            )
        }

        Spacer(modifier = Modifier.height(8.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            intervalOptions.forEach { (minutes, label) ->
                val selected = autoRefreshIntervalMinutes == minutes
                GlassPillChip(
                    selected = selected,
                    onClick = { onSelectInterval(minutes) },
                    cornerRadius = 14.dp,
                    selectedAccent = tokens.accentIndigo,
                    useSolidSelectedFill = true,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("auto_refresh_chip_$minutes")
                ) {
                    Text(text = label, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun LocationConfigCard(
    locationName: String,
    useGpsLocation: Boolean,
    weatherSource: WeatherDataSource,
    searchQuery: String,
    searchResults: List<CityOption>,
    isSearching: Boolean,
    onSearchQueryChange: (String) -> Unit,
    onSelectCity: (CityOption) -> Unit,
    onRequestGps: () -> Unit
) {
    val tokens = LocalHudGlassTokens.current
    val sourceHint = if (weatherSource == WeatherDataSource.UNAVAILABLE) "Chưa đồng bộ" else weatherSource.label
    val cities = remember { WeatherServiceClient.presetVietnamCities }

    LiquidGlassSurfaceCard(cornerRadius = 24.dp, contentPadding = 16.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Default.LocationOn,
                contentDescription = null,
                tint = tokens.glassTextPrimary,
                modifier = Modifier.size(19.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = "KHU VỰC THỜI TIẾT: $locationName",
                style = MaterialTheme.typography.titleMedium.copy(
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold
                ),
                color = tokens.glassTextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(modifier = Modifier.height(3.dp))
        Text(
            text = if (useGpsLocation) {
                "Định vị GPS tự động đang bật • $sourceHint"
            } else {
                "Đang dùng khu vực chọn thủ công • $sourceHint"
            },
            style = MaterialTheme.typography.bodySmall.copy(
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium
            ),
            color = if (useGpsLocation) tokens.accentGreen else tokens.glassTextSecondary
        )

        Spacer(modifier = Modifier.height(12.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = onSearchQueryChange,
                placeholder = {
                    Text(
                        text = "Tìm thành phố (vd: Cần Thơ, Hà Nội)...",
                        style = MaterialTheme.typography.bodyMedium,
                        color = tokens.glassTextSecondary,
                        maxLines = 2
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = stringResource(R.string.cd_location_search),
                        tint = tokens.glassTextPrimary.copy(alpha = 0.85f)
                    )
                },
                trailingIcon = {
                    if (isSearching) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = tokens.accentCyan
                        )
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = tokens.accentCyan.copy(alpha = 0.72f),
                    unfocusedBorderColor = if (tokens.isDark) Color.White.copy(alpha = 0.20f) else Color(0x300B192C),
                    focusedTextColor = tokens.glassTextPrimary,
                    unfocusedTextColor = tokens.glassTextPrimary,
                    focusedContainerColor = tokens.glassPanelTint,
                    unfocusedContainerColor = tokens.glassPanelTint,
                    cursorColor = tokens.accentCyan
                ),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 56.dp)
                    .testTag("city_search_input")
            )

            if (useGpsLocation) {
                GlassPrimaryButton(
                    onClick = onRequestGps,
                    startColor = Color(0xFF10B981),
                    endColor = Color(0xFF2CE68E),
                    contentColor = Color(0xFF052316),
                    borderColor = Color(0xFF86EFAC).copy(alpha = 0.8f),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                    modifier = Modifier.testTag("gps_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.MyLocation,
                        contentDescription = stringResource(R.string.cd_use_gps),
                        tint = Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "GPS • Bật",
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                }
            } else {
                GlassSecondaryButton(
                    onClick = onRequestGps,
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                    modifier = Modifier.testTag("gps_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.MyLocation,
                        contentDescription = stringResource(R.string.cd_use_gps),
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(text = "GPS", maxLines = 1)
                }
            }
        }

        AnimatedVisibility(visible = searchResults.isNotEmpty()) {
            Column(
                modifier = Modifier
                    .padding(top = 10.dp)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(tokens.glassPanelTint)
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
                                    style = MaterialTheme.typography.bodySmall,
                                    color = tokens.glassTextSecondary
                                )
                            }
                        }
                        Text(
                            text = "Chọn",
                            style = MaterialTheme.typography.labelMedium,
                            color = tokens.accentCyan
                        )
                    }
                    if (index < searchResults.lastIndex) {
                        HorizontalDivider(color = tokens.glassBorderShadow)
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(items = cities, key = { it.name }) { city ->
                val selected = city.name.equals(locationName, ignoreCase = true)
                GlassPillChip(
                    selected = selected,
                    onClick = { onSelectCity(city) },
                    cornerRadius = 14.dp,
                    selectedAccent = tokens.accentCyan,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.LocationOn,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(text = city.name, fontSize = 12.5.sp, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun DisplaySettingsCard(
    themeMode: AppThemeMode,
    use24Hour: Boolean,
    useFahrenheit: Boolean,
    onThemeModeChange: (AppThemeMode) -> Unit,
    onToggle24Hour: (Boolean) -> Unit,
    onToggleFahrenheit: (Boolean) -> Unit
) {
    val tokens = LocalHudGlassTokens.current
    val modes = remember { AppThemeMode.entries.toList() }

    LiquidGlassSurfaceCard(cornerRadius = 24.dp, contentPadding = 16.dp) {
        Text(
            text = "HIỂN THỊ WIDGET",
            style = MaterialTheme.typography.titleMedium.copy(
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold
            ),
            color = tokens.glassTextPrimary
        )

        Spacer(modifier = Modifier.height(10.dp))

        Text(
            text = "Chế độ nền ứng dụng",
            style = MaterialTheme.typography.bodyMedium.copy(
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium
            ),
            color = tokens.glassTextPrimary.copy(alpha = 0.90f)
        )
        Spacer(modifier = Modifier.height(8.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            modes.forEach { mode ->
                val selected = themeMode == mode
                GlassPillChip(
                    selected = selected,
                    onClick = { onThemeModeChange(mode) },
                    cornerRadius = 14.dp,
                    selectedAccent = tokens.accentIndigo,
                    useSolidSelectedFill = false,
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                    modifier = Modifier.testTag("home_theme_chip_${mode.name.lowercase(Locale.US)}")
                ) {
                    Text(
                        text = mode.displayName,
                        color = if (selected) tokens.glassTextPrimary else tokens.glassTextSecondary,
                        maxLines = 1
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(14.dp))
        HorizontalDivider(color = tokens.glassBorderShadow)
        Spacer(modifier = Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                Text(
                    text = "Đồng hồ 24 giờ",
                    style = MaterialTheme.typography.bodyLarge.copy(
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.SemiBold
                    ),
                    color = tokens.glassTextPrimary
                )
                Text(
                    text = "Hiển thị định dạng 00:00 – 23:59",
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                    color = tokens.glassTextSecondary
                )
            }
            Switch(
                checked = use24Hour,
                onCheckedChange = onToggle24Hour,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = tokens.accentGreen,
                    checkedTrackColor = Color(0xFF0E6C6C),
                    checkedBorderColor = tokens.accentGreen.copy(alpha = 0.55f),
                    uncheckedThumbColor = tokens.glassTextSecondary,
                    uncheckedTrackColor = tokens.glassPanelTint
                ),
                modifier = Modifier.testTag("toggle_24h")
            )
        }

        Spacer(modifier = Modifier.height(10.dp))
        HorizontalDivider(color = tokens.glassBorderShadow)
        Spacer(modifier = Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                Text(
                    text = "Đơn vị độ F (°F)",
                    style = MaterialTheme.typography.bodyLarge.copy(
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.SemiBold
                    ),
                    color = tokens.glassTextPrimary
                )
                Text(
                    text = "Mặc định dùng độ C (°C) cho thời tiết & thiết bị",
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                    color = tokens.glassTextSecondary
                )
            }
            Switch(
                checked = useFahrenheit,
                onCheckedChange = onToggleFahrenheit,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Color.White,
                    checkedTrackColor = tokens.accentOrange,
                    uncheckedThumbColor = tokens.glassTextSecondary,
                    uncheckedTrackColor = tokens.glassPanelTint
                ),
                modifier = Modifier.testTag("toggle_fahrenheit")
            )
        }
    }
}
