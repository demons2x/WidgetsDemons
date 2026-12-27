package com.example.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.AddToHomeScreen
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.Brightness2
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.PushPin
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
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.example.R
import com.example.data.WeatherServiceClient
import com.example.model.AppThemeMode
import com.example.model.CityOption
import com.example.model.HudTelemetryMetrics
import com.example.model.HudTelemetryState
import com.example.model.WeatherDataSource
import com.example.model.WeatherEffectType
import com.example.model.WidgetPresetStyle
import com.example.ui.components.GlassPillChip
import com.example.ui.components.GlassPrimaryButton
import com.example.ui.components.GlassProgressBar
import com.example.ui.components.GlassSecondaryButton
import com.example.ui.components.LiquidGlassSurfaceCard
import com.example.ui.components.WidgetPresetLiveCanvas
import com.example.ui.components.WmoWeatherIcon
import com.example.ui.components.widgetPresetAspectRatio
import com.example.ui.components.widgetPresetSizeOnly
import com.example.ui.theme.HudCornerRadius
import com.example.ui.theme.HudShape
import com.example.ui.theme.LocalHudGlassTokens
import com.example.weather.HtcWeatherAssets
import com.example.widget.HudFonts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

@Immutable
private data class QuickShortcutItem(
    val id: String,
    val label: String,
    val icon: ImageVector,
    val onClick: () -> Unit
)

@OptIn(ExperimentalMaterial3Api::class)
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
    @Suppress("UNUSED_PARAMETER") onToggle24Hour: (Boolean) -> Unit,
    @Suppress("UNUSED_PARAMETER") onToggleFahrenheit: (Boolean) -> Unit,
    @Suppress("UNUSED_PARAMETER") onSelectWeatherEffect: (WeatherEffectType?) -> Unit,
    @Suppress("UNUSED_PARAMETER") onToggleDayNight: (Boolean) -> Unit,
    @Suppress("UNUSED_PARAMETER") onThemeModeChange: (AppThemeMode) -> Unit = {},
    onSyncWidget: () -> Unit,
    onPinWidget: () -> Unit,
    onSelectWidgetPreset: (WidgetPresetStyle) -> Unit = {},
    onNavigateWeatherDetails: () -> Unit = {},
    onNavigateHourly: () -> Unit = {},
    onNavigateDaily: () -> Unit = {},
    @Suppress("UNUSED_PARAMETER") onNavigateSystemMonitor: () -> Unit = {},
    @Suppress("UNUSED_PARAMETER") onNavigateWidgetGallery: () -> Unit = {},
    @Suppress("UNUSED_PARAMETER") onNavigateWidgetCustomizer: () -> Unit = {},
    @Suppress("UNUSED_PARAMETER") onNavigateLocations: () -> Unit = {},
    @Suppress("UNUSED_PARAMETER") onNavigateSettings: () -> Unit = {},
    @Suppress("UNUSED_PARAMETER") onNavigateAbout: () -> Unit = {}
) {
    val context = LocalContext.current
    val hudFonts by produceState(initialValue = HudFonts.fallback(), key1 = context) {
        value = HudFonts.loadAsync(context)
    }

    var showPresetPicker by remember { mutableStateOf(false) }

    // Preload only the static weather icon off the main thread
    LaunchedEffect(
        uiState.hudState.weatherEffect,
        uiState.hudState.weatherCode,
        uiState.hudState.isDay,
        uiState.hudState.customization.showWeatherSection
    ) {
        if (!uiState.hudState.customization.showWeatherSection) return@LaunchedEffect
        withContext(Dispatchers.IO) {
            HtcWeatherAssets.preloadForEffect(
                context = context,
                effect = uiState.hudState.weatherEffect,
                isDay = uiState.hudState.isDay,
                wmoCode = uiState.hudState.weatherCode
            )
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

    val hudState = uiState.hudState
    val selectedPreset = uiState.selectedWidgetPreset
    val isSelectedPinned = selectedPreset in uiState.pinnedPresets

    LazyColumn(
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = 860.dp)
            .testTag("home_lazy_list"),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 3.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        // 1. Selected-widget card
        item(key = "hud_preview") {
            SelectedWidgetPreviewCard(
                hudState = hudState,
                hudFonts = hudFonts,
                selectedPreset = selectedPreset,
                isPinnedOnLauncher = isSelectedPinned,
                isPinSupported = uiState.isPinSupported,
                onOpenPicker = { showPresetPicker = true },
                onPinWidget = onPinWidget,
                onTapClock = onOpenClock,
                onTapWeather = onOpenWeatherApp,
                onTapSync = onSyncWidget
            )
        }

        // 2. CURRENT WEATHER & DATE
        item(key = "current_weather_date") {
            CurrentWeatherDateCard(
                hudState = hudState,
                onNavigateWeatherDetails = onNavigateWeatherDetails,
                onNavigateHourly = onNavigateHourly,
                onNavigateDaily = onNavigateDaily
            )
        }

        // 3. SYSTEM METRICS (single row 4 cards on >=360dp and fontScale<=1.15)
        item(key = "telemetry_grid") {
            HomeSystemMetricsSection(
                hudState = hudState,
                onRefreshAll = onSyncWidget
            )
        }

        // 4. LÀM MỚI DỮ LIỆU
        item(key = "weather_refresh") {
            CompactWeatherRefreshCard(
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

        // 5. KHU VỰC THEO DÕI & GPS
        item(key = "location_config") {
            CompactLocationConfigCard(
                locationName = hudState.locationName,
                useGpsLocation = hudState.useGpsLocation,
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

        item(key = "bottom_spacer") {
            Spacer(modifier = Modifier.height(4.dp))
        }
    }

    if (showPresetPicker) {
        WidgetPresetPickerSheet(
            hudState = hudState,
            hudFonts = hudFonts,
            selectedPreset = selectedPreset,
            pinnedPresets = uiState.pinnedPresets,
            onSelectPreset = { preset ->
                onSelectWidgetPreset(preset)
                showPresetPicker = false
            },
            onDismiss = { showPresetPicker = false }
        )
    }
}

@Composable
private fun SelectedWidgetPreviewCard(
    hudState: HudTelemetryState,
    hudFonts: HudFonts,
    selectedPreset: WidgetPresetStyle,
    isPinnedOnLauncher: Boolean,
    @Suppress("UNUSED_PARAMETER") isPinSupported: Boolean,
    onOpenPicker: () -> Unit,
    onPinWidget: () -> Unit,
    onTapClock: () -> Unit,
    onTapWeather: () -> Unit,
    onTapSync: () -> Unit
) {
    val tokens = LocalHudGlassTokens.current
    val statusColor = if (isPinnedOnLauncher) tokens.accentGreen else tokens.glassTextSecondary
    val statusLabel = if (isPinnedOnLauncher) "Đang hoạt động" else "Chưa ghim"
    val realRatio = widgetPresetAspectRatio(selectedPreset)

    LiquidGlassSurfaceCard(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("home_selected_widget_card"),
        cornerRadius = HudCornerRadius,
        accentColor = tokens.accentCyan,
        strongTint = true,
        contentPaddingValues = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
    ) {
        // Header row: title + status left, 2 compact buttons right
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 6.dp)
            ) {
                Text(
                    text = "Widget đang chọn",
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        lineHeight = 14.sp
                    ),
                    color = tokens.glassTextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(5.dp)
                            .clip(CircleShape)
                            .background(statusColor)
                    )
                    Text(
                        text = statusLabel,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Medium,
                            lineHeight = 12.sp
                        ),
                        color = statusColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("selected_widget_status")
                    )
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                GlassPrimaryButton(
                    onClick = onOpenPicker,
                    minHeight = 28.dp,
                    cornerRadius = HudCornerRadius,
                    startColor = tokens.accentCyan.copy(alpha = if (tokens.isDark) 0.90f else 1f),
                    endColor = tokens.accentBlue,
                    contentColor = Color.White,
                    borderColor = tokens.accentCyan.copy(alpha = 0.65f),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    modifier = Modifier
                        .height(28.dp)
                        .testTag("choose_widget_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.GridView,
                        contentDescription = null,
                        modifier = Modifier.size(13.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "Chọn widget",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                }

                GlassSecondaryButton(
                    onClick = onPinWidget,
                    minHeight = 28.dp,
                    cornerRadius = HudCornerRadius,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    modifier = Modifier
                        .height(28.dp)
                        .testTag("pin_widget_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.PushPin,
                        contentDescription = stringResource(R.string.cd_pin_widget),
                        tint = tokens.accentCyan,
                        modifier = Modifier.size(12.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "Ghim nhanh",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        // Preview at real aspect ratio strictly within bounds (no vertical or horizontal overflow)
        BoxWithConstraints(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            val previewH = minOf(124.dp, maxWidth / realRatio)
            WidgetPresetLiveCanvas(
                state = hudState,
                preset = selectedPreset,
                fonts = hudFonts,
                onTapClock = onTapClock,
                onTapWeather = onTapWeather,
                onTapSync = onTapSync,
                minuteGranularThrottle = false,
                modifier = Modifier
                    .height(previewH)
                    .width(previewH * realRatio)
                    .testTag("hud_live_preview_canvas")
            )
        }

        Spacer(modifier = Modifier.height(5.dp))

        // Footer row: taps open picker
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(HudShape)
                .clickable(onClick = onOpenPicker)
                .testTag("selected_widget_footer"),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "${selectedPreset.displayName} • ${widgetPresetSizeOnly(selectedPreset)}",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Medium,
                    lineHeight = 12.sp
                ),
                color = tokens.glassTextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false).padding(end = 6.dp)
            )
            Text(
                text = "Chạm để đổi widget khác từ Thư viện (12 kiểu)",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 10.sp,
                    lineHeight = 12.sp
                ),
                color = tokens.glassTextSecondary.copy(alpha = 0.85f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun CurrentWeatherDateCard(
    hudState: HudTelemetryState,
    onNavigateWeatherDetails: () -> Unit,
    onNavigateHourly: () -> Unit,
    onNavigateDaily: () -> Unit
) {
    val tokens = LocalHudGlassTokens.current
    val unitSuffix = if (hudState.useFahrenheit) "°F" else "°C"
    fun formatTemp(tempC: Int?, withUnit: Boolean = false): String {
        if (tempC == null) return "--"
        val converted = if (hudState.useFahrenheit) ((tempC * 9f / 5f) + 32f).roundToInt() else tempC
        return if (withUnit) "$converted$unitSuffix" else "$converted°"
    }

    LiquidGlassSurfaceCard(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("home_weather_date_card"),
        cornerRadius = HudCornerRadius,
        contentPaddingValues = PaddingValues(horizontal = 10.dp, vertical = 7.dp)
    ) {
        Text(
            text = "CURRENT WEATHER & DATE",
            style = MaterialTheme.typography.titleSmall.copy(
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.3.sp,
                lineHeight = 14.sp
            ),
            color = tokens.glassTextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )

        Spacer(modifier = Modifier.height(3.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f).padding(end = 8.dp)
            ) {
                WmoWeatherIcon(
                    wmoCode = hudState.weatherCode,
                    isDay = hudState.isDay,
                    modifier = Modifier.size(38.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Column {
                    Text(
                        text = hudState.locationName,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            lineHeight = 13.sp
                        ),
                        color = tokens.glassTextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = formatTemp(hudState.currentTempC, withUnit = true),
                        style = MaterialTheme.typography.headlineMedium.copy(
                            fontSize = 24.sp,
                            fontWeight = FontWeight.Bold,
                            lineHeight = 25.sp
                        ),
                        color = tokens.glassTextPrimary,
                        maxLines = 1
                    )
                    Text(
                        text = "${hudState.weatherConditionLabel} • ${formatTemp(hudState.highTempC)} / ${formatTemp(hudState.lowTempC)}",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 10.sp,
                            lineHeight = 12.sp
                        ),
                        color = tokens.glassTextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = hudState.gregorianDateText,
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        lineHeight = 14.sp
                    ),
                    color = tokens.glassTextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (hudState.lunarDateText.isNotBlank()) {
                    Text(
                        text = hudState.lunarDateText,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 10.sp,
                            lineHeight = 13.sp
                        ),
                        color = tokens.glassTextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(5.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            CompactActionBtn(
                icon = Icons.Filled.Cloud,
                iconTint = tokens.accentCyan,
                label = "Thời tiết chi tiết",
                onClick = onNavigateWeatherDetails,
                modifier = Modifier
                    .weight(1.12f)
                    .testTag("home_btn_weather_details")
            )
            CompactActionBtn(
                icon = Icons.Filled.Schedule,
                iconTint = tokens.accentCyan,
                label = "Theo giờ 24h",
                onClick = onNavigateHourly,
                modifier = Modifier
                    .weight(0.96f)
                    .testTag("home_btn_hourly")
            )
            CompactActionBtn(
                icon = Icons.Filled.CalendarMonth,
                iconTint = tokens.accentCyan,
                label = "Dự báo 7 ngày",
                onClick = onNavigateDaily,
                modifier = Modifier
                    .weight(0.96f)
                    .testTag("home_btn_daily")
            )
        }
    }
}

@Composable
private fun CompactActionBtn(
    icon: ImageVector,
    iconTint: Color,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = LocalHudGlassTokens.current
    GlassSecondaryButton(
        onClick = onClick,
        minHeight = 28.dp,
        cornerRadius = HudCornerRadius,
        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
        modifier = modifier.height(28.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(12.dp)
        )
        Spacer(modifier = Modifier.width(3.dp))
        AutoShrinkSingleLineText(
            text = label,
            maxFontSize = 10.sp,
            minFontSize = 8.sp,
            fontWeight = FontWeight.Medium,
            color = tokens.glassTextPrimary
        )
    }
}

@Composable
private fun HomeSystemMetricsSection(
    hudState: HudTelemetryState,
    onRefreshAll: () -> Unit
) {
    val tokens = LocalHudGlassTokens.current
    val fontScale = LocalDensity.current.fontScale
    val tempProgress = ((hudState.batteryTempC - 20f) / 30f).coerceIn(0.08f, 1f)
    val batteryAccent = tokens.accentGreen
    val tempAccent = Color(HudTelemetryMetrics.resolveTemperatureColorArgb(hudState.batteryTempC))
    val ramAccent = tokens.accentPurple
    val storageAccent = tokens.accentCyan

    val tempValueText = if (hudState.useFahrenheit) {
        String.format(Locale.US, "%.1f°F", (hudState.batteryTempC * 9f / 5f) + 32f)
    } else {
        String.format(Locale.US, "%.1f°C", hudState.batteryTempC)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("home_system_metrics_section")
    ) {
        Text(
            text = "SYSTEM METRICS",
            style = MaterialTheme.typography.titleSmall.copy(
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.3.sp,
                lineHeight = 14.sp
            ),
            color = tokens.glassTextPrimary,
            maxLines = 1
        )
        Spacer(modifier = Modifier.height(4.dp))

        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val useTwoByTwo = maxWidth < 360.dp || fontScale > 1.15f
            val columns = if (useTwoByTwo) 2 else 4
            val gap = 6.dp
            val cards = listOf(
                Triple(
                    "telemetry_card_pin",
                    Triple("PIN", if (hudState.batteryAvailable) "${hudState.batteryPercent}%" else "--", if (hudState.batteryAvailable) {
                        val mV = if (hudState.batteryVoltageMv > 0) "${hudState.batteryVoltageMv}mV • " else ""
                        mV + if (hudState.isCharging) "Sạc" else "Dùng"
                    } else "Không khả dụng"),
                    Triple(batteryAccent, Icons.Default.BatteryChargingFull, if (hudState.batteryAvailable) hudState.batteryPercent / 100f else 0f)
                ),
                Triple(
                    "telemetry_card_temp",
                    Triple("NHIỆT ĐỘ", if (hudState.batteryTempAvailable) tempValueText else "--", if (hudState.batteryTempAvailable) {
                        "${HudTelemetryMetrics.resolveTemperatureStatusLabel(hudState.batteryTempC)} • Cảm biến pin"
                    } else "Không khả dụng"),
                    Triple(tempAccent, Icons.Default.Thermostat, if (hudState.batteryTempAvailable) tempProgress else 0f)
                ),
                Triple(
                    "telemetry_card_ram",
                    Triple("RAM", if (hudState.ramAvailable) HudTelemetryMetrics.formatCapacityRatio(hudState.ramUsedGb, hudState.ramTotalGb) else "--", if (hudState.ramAvailable) {
                        "Đang dùng ${hudState.ramUsedPercent}%"
                    } else "Không khả dụng"),
                    Triple(ramAccent, Icons.Default.Memory, if (hudState.ramAvailable) hudState.ramUsedPercent / 100f else 0f)
                ),
                Triple(
                    "telemetry_card_storage",
                    Triple("BỘ NHỚ", if (hudState.storageAvailable) HudTelemetryMetrics.formatCapacityRatio(hudState.storageUsedGb, hudState.storageTotalGb) else "--", if (hudState.storageAvailable) {
                        "Đang dùng ${hudState.storageUsedPercent}%"
                    } else "Không khả dụng"),
                    Triple(storageAccent, Icons.Default.Storage, if (hudState.storageAvailable) hudState.storageUsedPercent / 100f else 0f)
                )
            )

            Layout(
                modifier = Modifier.fillMaxWidth(),
                content = {
                    cards.forEach { (tag, texts, visual) ->
                        val (label, value, detail) = texts
                        val (accent, icon, progress) = visual
                        val barEnd = when (tag) {
                            "telemetry_card_temp" -> tokens.accentOrange
                            "telemetry_card_ram" -> Color(0xFFC084FC)
                            "telemetry_card_storage" -> Color(0xFF67E8F9)
                            else -> accent
                        }
                        CompactMetricTile(
                            modifier = Modifier.testTag(tag),
                            label = label,
                            value = value,
                            detail = detail,
                            accent = accent,
                            barEnd = barEnd,
                            icon = icon,
                            progress = progress,
                            onClick = onRefreshAll
                        )
                    }
                }
            ) { measurables, constraints ->
                val spacingPx = gap.roundToPx()
                val totalGapW = spacingPx * (columns - 1)
                val cellWidth = ((constraints.maxWidth - totalGapW) / columns).coerceAtLeast(1)
                val minCellH = 62.dp.roundToPx()
                val maxIntrinsicH = measurables.maxOfOrNull { it.maxIntrinsicHeight(cellWidth) } ?: minCellH
                val cellHeight = maxOf(minCellH, maxIntrinsicH)
                val childConstraints = Constraints.fixed(width = cellWidth, height = cellHeight)
                val placeables = measurables.map { it.measure(childConstraints) }
                val rows = (placeables.size + columns - 1) / columns
                val totalHeight = cellHeight * rows + spacingPx * (rows - 1).coerceAtLeast(0)
                layout(constraints.maxWidth, totalHeight) {
                    placeables.forEachIndexed { idx, placeable ->
                        val c = idx % columns
                        val r = idx / columns
                        placeable.placeRelative(
                            x = c * (cellWidth + spacingPx),
                            y = r * (cellHeight + spacingPx)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CompactMetricTile(
    modifier: Modifier = Modifier,
    label: String,
    value: String,
    detail: String,
    accent: Color,
    barEnd: Color,
    icon: ImageVector,
    progress: Float,
    onClick: () -> Unit
) {
    val tokens = LocalHudGlassTokens.current
    LiquidGlassSurfaceCard(
        modifier = modifier.fillMaxSize(),
        cornerRadius = HudCornerRadius,
        accentColor = accent,
        strongTint = false,
        contentPaddingValues = PaddingValues(horizontal = 7.dp, vertical = 5.dp),
        onClick = onClick
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = accent,
                modifier = Modifier.size(11.dp)
            )
            AutoShrinkSingleLineText(
                text = label,
                maxFontSize = 9.5.sp,
                minFontSize = 7.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = tokens.glassTextSecondary
            )
        }
        Spacer(modifier = Modifier.height(2.dp))
        AutoShrinkSingleLineText(
            text = value,
            maxFontSize = 13.5.sp,
            minFontSize = 9.sp,
            fontWeight = FontWeight.Bold,
            color = tokens.glassTextPrimary
        )
        Spacer(modifier = Modifier.height(1.dp))
        AutoShrinkSingleLineText(
            text = detail,
            maxFontSize = 9.sp,
            minFontSize = 6.8.sp,
            fontWeight = FontWeight.Normal,
            color = tokens.glassTextSecondary
        )
        Spacer(modifier = Modifier.weight(1f))
        Spacer(modifier = Modifier.height(3.dp))
        GlassProgressBar(
            progress = progress,
            startColor = accent.copy(alpha = 0.80f),
            endColor = barEnd,
            height = 4.dp
        )
    }
}

@Composable
private fun CompactWeatherRefreshCard(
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
    val subtitleText = remember(weatherValidAtMillis, weatherUpdatedAtMillis, weatherSource, isWeatherStale) {
        if (weatherUpdatedAtMillis <= 0L && weatherValidAtMillis <= 0L) {
            "Chưa có dữ liệu thời tiết cho vị trí hiện tại"
        } else {
            val fmt = SimpleDateFormat("HH:mm • dd/MM", Locale.forLanguageTag("vi-VN"))
            val refTs = weatherUpdatedAtMillis.takeIf { it > 0L } ?: weatherValidAtMillis
            val stalePrefix = if (isWeatherStale) "Dữ liệu cũ • " else ""
            val shortSource = when (weatherSource) {
                WeatherDataSource.MET_NORWAY_PRIMARY,
                WeatherDataSource.FORECAST_FALLBACK -> "MET Norway"
                WeatherDataSource.WEATHER_API_PRIMARY -> "WeatherAPI"
                WeatherDataSource.OPEN_METEO_FALLBACK,
                WeatherDataSource.LIVE_OPEN_METEO -> "Open-Meteo"
                WeatherDataSource.CACHED_OFFLINE -> "Ngoại tuyến"
                else -> weatherSource.label
            }
            "${stalePrefix}Cập nhật ($shortSource) • Lúc ${fmt.format(Date(refTs))}"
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

    LiquidGlassSurfaceCard(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("home_refresh_card"),
        cornerRadius = HudCornerRadius,
        contentPaddingValues = PaddingValues(horizontal = 10.dp, vertical = 7.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                Text(
                    text = "LÀM MỚI DỮ LIỆU",
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.3.sp,
                        lineHeight = 14.sp
                    ),
                    color = tokens.glassTextPrimary,
                    maxLines = 1
                )
                Text(
                    text = subtitleText,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 10.sp,
                        lineHeight = 12.sp
                    ),
                    color = if (isWeatherStale) tokens.accentOrange else tokens.glassTextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            GlassSecondaryButton(
                onClick = onRefreshWeather,
                enabled = !isRefreshingWeather,
                minHeight = 28.dp,
                cornerRadius = HudCornerRadius,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                modifier = Modifier
                    .height(28.dp)
                    .testTag("refresh_weather_button")
            ) {
                if (isRefreshingWeather) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(12.dp),
                        strokeWidth = 1.6.dp,
                        color = tokens.accentCyan
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Đang tải...", fontSize = 10.sp, maxLines = 1)
                } else {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = stringResource(R.string.cd_refresh_data),
                        tint = tokens.accentCyan,
                        modifier = Modifier.size(13.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Làm mới", fontSize = 10.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
            }
        }

        if (!weatherError.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(3.dp))
            Text(
                text = "Lỗi đồng bộ: $weatherError",
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                color = tokens.accentOrange,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Spacer(modifier = Modifier.height(5.dp))

        // Segmented control: 32dp tall, 8dp corner
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(32.dp)
                .clip(HudShape)
                .background(if (tokens.isDark) Color(0x660A1525) else Color(0x180B192C))
                .border(
                    width = 1.dp,
                    color = if (tokens.isDark) Color.White.copy(alpha = 0.14f) else Color(0x240B192C),
                    shape = HudShape
                )
                .padding(2.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            intervalOptions.forEach { (minutes, label) ->
                val selected = autoRefreshIntervalMinutes == minutes
                val bgBrush = if (selected) {
                    Brush.verticalGradient(
                        listOf(
                            tokens.accentBlue.copy(alpha = if (tokens.isDark) 0.90f else 0.92f),
                            tokens.accentCyan.copy(alpha = if (tokens.isDark) 0.72f else 0.80f)
                        )
                    )
                } else {
                    SolidColor(Color.Transparent)
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShapeCompat)
                        .background(bgBrush)
                        .clickable(
                            role = Role.RadioButton,
                            interactionSource = remember { MutableInteractionSource() },
                            indication = ripple(bounded = true, color = tokens.accentCyan.copy(alpha = 0.25f)),
                            onClick = { onSelectInterval(minutes) }
                        )
                        .testTag("auto_refresh_chip_$minutes"),
                    contentAlignment = Alignment.Center
                ) {
                    AutoShrinkSingleLineText(
                        text = label,
                        maxFontSize = 10.5.sp,
                        minFontSize = 8.5.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        color = if (selected) Color.White else tokens.glassTextSecondary
                    )
                }
            }
        }
    }
}

private val RoundedCornerShapeCompat = HudShape

@Composable
private fun CompactLocationConfigCard(
    locationName: String,
    useGpsLocation: Boolean,
    searchQuery: String,
    searchResults: List<CityOption>,
    isSearching: Boolean,
    onSearchQueryChange: (String) -> Unit,
    onSelectCity: (CityOption) -> Unit,
    onRequestGps: () -> Unit
) {
    val tokens = LocalHudGlassTokens.current
    val cities = remember { WeatherServiceClient.presetVietnamCities }

    LiquidGlassSurfaceCard(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("home_location_card"),
        cornerRadius = HudCornerRadius,
        contentPaddingValues = PaddingValues(horizontal = 10.dp, vertical = 7.dp)
    ) {
        Text(
            text = "KHU VỰC THEO DÕI & GPS",
            style = MaterialTheme.typography.titleSmall.copy(
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.3.sp,
                lineHeight = 14.sp
            ),
            color = tokens.glassTextPrimary,
            maxLines = 1
        )

        Spacer(modifier = Modifier.height(4.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Compact 32dp search field with 8dp corner
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(32.dp)
                    .clip(HudShape)
                    .background(if (tokens.isDark) Color(0x70101D30) else Color(0xD8FFFFFF))
                    .border(
                        width = 1.dp,
                        color = if (tokens.isDark) Color.White.copy(alpha = 0.16f) else Color(0x280B192C),
                        shape = HudShape
                    )
                    .padding(horizontal = 8.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = stringResource(R.string.cd_location_search),
                        tint = tokens.glassTextSecondary,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        if (searchQuery.isEmpty()) {
                            Text(
                                text = "Tìm thành phố (vd: Cần Thơ, Hà Nội)...",
                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 10.5.sp),
                                color = tokens.glassTextSecondary.copy(alpha = 0.78f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        BasicTextField(
                            value = searchQuery,
                            onValueChange = onSearchQueryChange,
                            singleLine = true,
                            textStyle = TextStyle(
                                color = tokens.glassTextPrimary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Normal
                            ),
                            cursorBrush = SolidColor(tokens.accentCyan),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("city_search_input")
                        )
                    }
                    if (isSearching) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(12.dp),
                            strokeWidth = 1.6.dp,
                            color = tokens.accentCyan
                        )
                    }
                }
            }

            // GPS toggle button (28-32dp tall, 8dp corner)
            if (useGpsLocation) {
                GlassPrimaryButton(
                    onClick = onRequestGps,
                    minHeight = 32.dp,
                    cornerRadius = HudCornerRadius,
                    startColor = Color(0xFF0E6B47),
                    endColor = Color(0xFF0A4E34),
                    contentColor = Color(0xFFA7F3D0),
                    borderColor = Color(0xFF22C55E).copy(alpha = 0.78f),
                    contentPadding = PaddingValues(horizontal = 9.dp, vertical = 2.dp),
                    modifier = Modifier
                        .height(32.dp)
                        .testTag("gps_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.MyLocation,
                        contentDescription = stringResource(R.string.cd_use_gps),
                        tint = Color(0xFF4ADE80),
                        modifier = Modifier.size(13.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "GPS • Bật",
                        color = Color(0xFFDCFCE7),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                }
            } else {
                GlassSecondaryButton(
                    onClick = onRequestGps,
                    minHeight = 32.dp,
                    cornerRadius = HudCornerRadius,
                    contentPadding = PaddingValues(horizontal = 9.dp, vertical = 2.dp),
                    modifier = Modifier
                        .height(32.dp)
                        .testTag("gps_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.MyLocation,
                        contentDescription = stringResource(R.string.cd_use_gps),
                        tint = tokens.glassTextSecondary,
                        modifier = Modifier.size(13.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "GPS • Tắt",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1
                    )
                }
            }
        }

        AnimatedVisibility(visible = searchResults.isNotEmpty()) {
            Column(
                modifier = Modifier
                    .padding(top = 6.dp)
                    .fillMaxWidth()
                    .clip(HudShape)
                    .background(tokens.glassPanelTint)
                    .border(1.dp, tokens.glassBorderShadow, HudShape)
            ) {
                searchResults.forEachIndexed { index, city ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelectCity(city) }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = city.name,
                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp, fontWeight = FontWeight.Medium),
                                color = tokens.glassTextPrimary
                            )
                            if (city.displaySubtitle.isNotBlank()) {
                                Text(
                                    text = city.displaySubtitle,
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                    color = tokens.glassTextSecondary
                                )
                            }
                        }
                        Text(
                            text = "Chọn",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold),
                            color = tokens.accentCyan
                        )
                    }
                    if (index < searchResults.lastIndex) {
                        HorizontalDivider(color = tokens.glassBorderShadow)
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(5.dp))

        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            items(items = cities, key = { it.name }) { city ->
                val selected = city.name.equals(locationName, ignoreCase = true)
                GlassPillChip(
                    selected = selected,
                    onClick = { onSelectCity(city) },
                    cornerRadius = HudCornerRadius,
                    minHeight = 26.dp,
                    selectedAccent = tokens.accentCyan,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                    modifier = Modifier.height(26.dp)
                ) {
                    Text(
                        text = city.name,
                        fontSize = 10.5.sp,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WidgetPresetPickerSheet(
    hudState: HudTelemetryState,
    hudFonts: HudFonts,
    selectedPreset: WidgetPresetStyle,
    pinnedPresets: Set<WidgetPresetStyle>,
    onSelectPreset: (WidgetPresetStyle) -> Unit,
    onDismiss: () -> Unit
) {
    val tokens = LocalHudGlassTokens.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = HudShape,
        containerColor = if (tokens.isDark) Color(0xFF0E1B2D) else Color(0xFFF3F7FC),
        contentColor = tokens.glassTextPrimary,
        dragHandle = null
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Chọn widget hiển thị",
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        color = tokens.glassTextPrimary
                    )
                    Text(
                        text = "12 kiểu • Đang chọn: ${selectedPreset.displayName}",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = tokens.glassTextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = "Đóng",
                        tint = tokens.glassTextSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp)
                    .testTag("widget_picker_grid")
            ) {
                items(items = WidgetPresetStyle.entries, key = { it.name }) { preset ->
                    val isSelected = preset == selectedPreset
                    val isPinned = preset in pinnedPresets
                    LiquidGlassSurfaceCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("picker_preset_${preset.name.lowercase(Locale.US)}"),
                        cornerRadius = HudCornerRadius,
                        accentColor = if (isSelected) tokens.accentCyan else null,
                        strongTint = isSelected,
                        contentPadding = 8.dp,
                        onClick = { onSelectPreset(preset) }
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = preset.displayName,
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    lineHeight = 13.sp
                                ),
                                color = tokens.glassTextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f).padding(end = 4.dp)
                            )
                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Filled.CheckCircle,
                                    contentDescription = "Đang chọn",
                                    tint = tokens.accentCyan,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }
                        Text(
                            text = widgetPresetSizeOnly(preset) + if (isPinned) " • Đã ghim" else "",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 9.5.sp,
                                lineHeight = 11.sp
                            ),
                            color = if (isPinned) tokens.accentGreen else tokens.accentCyan,
                            maxLines = 1
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(2.48f),
                            contentAlignment = Alignment.Center
                        ) {
                            WidgetPresetLiveCanvas(
                                state = hudState,
                                preset = preset,
                                fonts = hudFonts,
                                minuteGranularThrottle = true,
                                modifier = Modifier
                                    .aspectRatio(widgetPresetAspectRatio(preset), matchHeightConstraintsFirst = true)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun AutoShrinkSingleLineText(
    text: String,
    maxFontSize: TextUnit,
    minFontSize: TextUnit,
    fontWeight: FontWeight,
    color: Color,
    modifier: Modifier = Modifier
) {
    var fontSize by remember(text, maxFontSize) { mutableStateOf(maxFontSize) }
    Text(
        text = text,
        color = color,
        fontSize = fontSize,
        fontWeight = fontWeight,
        lineHeight = (fontSize.value + 2f).sp,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Ellipsis,
        onTextLayout = { result ->
            if (result.hasVisualOverflow && fontSize.value > minFontSize.value) {
                val next = (fontSize.value - 0.5f).coerceAtLeast(minFontSize.value)
                fontSize = next.sp
            }
        },
        modifier = modifier
    )
}

/* ============================================================================
 * Retained legacy Home UI components (hidden from Home per redesign spec;
 * code preserved intact as requested).
 * ============================================================================ */

@Suppress("unused")
@Composable
private fun RetainedQuickShortcutsRow(
    onNavigateWeatherDetails: () -> Unit,
    onNavigateHourly: () -> Unit,
    onNavigateDaily: () -> Unit,
    onNavigateSystemMonitor: () -> Unit,
    onNavigateWidgetGallery: () -> Unit,
    onNavigateWidgetCustomizer: () -> Unit,
    onNavigateLocations: () -> Unit,
    onNavigateSettings: () -> Unit,
    onNavigateAbout: () -> Unit
) {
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
    LazyRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(items = shortcuts, key = { it.id }) { item ->
            GlassPillChip(selected = false, onClick = item.onClick) {
                Icon(imageVector = item.icon, contentDescription = null, modifier = Modifier.size(14.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text(text = item.label, fontSize = 11.sp, maxLines = 1)
            }
        }
    }
}

@Suppress("unused")
@Composable
private fun WeatherEffectSelectorCard(
    isDay: Boolean,
    previewOverride: WeatherEffectType?,
    onSelectEffect: (WeatherEffectType?) -> Unit,
    onToggleDayNight: (Boolean) -> Unit
) {
    val tokens = LocalHudGlassTokens.current
    val effects = remember { WeatherEffectType.entries.toList() }

    LiquidGlassSurfaceCard(cornerRadius = HudCornerRadius, contentPadding = 10.dp) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                Text(
                    text = "HIỆU ỨNG THỜI TIẾT (10 TRẠNG THÁI)",
                    style = MaterialTheme.typography.titleMedium.copy(fontSize = 12.sp, fontWeight = FontWeight.Bold),
                    color = tokens.glassTextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (previewOverride == null) {
                        "Đang chạy tự động theo thời tiết thực tế"
                    } else {
                        "Đang xem thử (tĩnh): ${previewOverride.displayName}"
                    },
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 10.sp),
                    color = tokens.glassTextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            GlassSecondaryButton(
                onClick = { onToggleDayNight(!isDay) },
                accentColor = if (isDay) tokens.accentCyan else tokens.accentBlue,
                active = true,
                modifier = Modifier.testTag("day_night_toggle_button")
            ) {
                Icon(
                    imageVector = if (isDay) Icons.Default.WbSunny else Icons.Default.Brightness2,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(text = if (isDay) "Ngày" else "Đêm", fontSize = 10.sp, maxLines = 1)
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            item(key = "effect_auto") {
                GlassPillChip(
                    selected = previewOverride == null,
                    onClick = { onSelectEffect(null) },
                    selectedAccent = tokens.accentGreen,
                    modifier = Modifier.testTag("weather_chip_auto")
                ) {
                    Text(text = "Tự động", fontSize = 10.sp, maxLines = 1)
                }
            }
            items(items = effects, key = { it.name }) { effect ->
                GlassPillChip(
                    selected = previewOverride == effect,
                    onClick = { onSelectEffect(effect) },
                    selectedAccent = tokens.accentCyan,
                    modifier = Modifier.testTag("weather_chip_${effect.name.lowercase(Locale.US)}")
                ) {
                    Text(text = effect.displayName, fontSize = 10.sp, maxLines = 1)
                }
            }
        }
    }
}

@Suppress("unused")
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

    LiquidGlassSurfaceCard(cornerRadius = HudCornerRadius, contentPadding = 10.dp) {
        Text(
            text = "HIỂN THỊ WIDGET",
            style = MaterialTheme.typography.titleMedium.copy(fontSize = 12.sp, fontWeight = FontWeight.Bold),
            color = tokens.glassTextPrimary
        )
        Spacer(modifier = Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            modes.forEach { mode ->
                GlassPillChip(
                    selected = themeMode == mode,
                    onClick = { onThemeModeChange(mode) },
                    selectedAccent = tokens.accentIndigo,
                    modifier = Modifier.testTag("home_theme_chip_${mode.name.lowercase(Locale.US)}")
                ) {
                    Text(text = mode.displayName, fontSize = 10.5.sp, maxLines = 1)
                }
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        HorizontalDivider(color = tokens.glassBorderShadow)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Đồng hồ 24 giờ", fontSize = 11.sp, color = tokens.glassTextPrimary)
            Switch(
                checked = use24Hour,
                onCheckedChange = onToggle24Hour,
                colors = SwitchDefaults.colors(checkedThumbColor = tokens.accentGreen),
                modifier = Modifier.testTag("toggle_24h")
            )
        }
        HorizontalDivider(color = tokens.glassBorderShadow)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Đơn vị độ F (°F)", fontSize = 11.sp, color = tokens.glassTextPrimary)
            Switch(
                checked = useFahrenheit,
                onCheckedChange = onToggleFahrenheit,
                colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = tokens.accentOrange),
                modifier = Modifier.testTag("toggle_fahrenheit")
            )
        }
    }
}
