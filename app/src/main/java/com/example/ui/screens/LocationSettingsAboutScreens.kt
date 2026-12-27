package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddLocationAlt
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.InstallMobile
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.BuildConfig
import com.example.R
import com.example.data.AppUpdateCheckResult
import com.example.data.WeatherServiceClient
import com.example.model.AppThemeMode
import com.example.model.CityOption
import com.example.model.HudTelemetryState
import com.example.model.WidgetCornerRadius
import com.example.model.WidgetCustomizationConfig
import com.example.model.WindSpeedUnit
import com.example.ui.HudDashboardUiState
import com.example.ui.components.GlassPillChip
import com.example.ui.components.GlassPrimaryButton
import com.example.ui.components.GlassProgressBar
import com.example.ui.components.GlassSecondaryButton
import com.example.ui.components.LiquidGlassSurfaceCard
import com.example.ui.theme.HudCornerRadius
import com.example.ui.theme.LocalHudGlassTokens
import com.example.weather.WeatherApiKeyStatus
import java.util.Locale

@Composable
private fun glassSwitchColors() = SwitchDefaults.colors(
    checkedThumbColor = LocalHudGlassTokens.current.accentGreen,
    checkedTrackColor = LocalHudGlassTokens.current.accentBlue.copy(alpha = 0.42f),
    checkedBorderColor = LocalHudGlassTokens.current.accentGreen.copy(alpha = 0.70f),
    uncheckedThumbColor = LocalHudGlassTokens.current.glassTextSecondary,
    uncheckedTrackColor = if (LocalHudGlassTokens.current.isDark) {
        Color.White.copy(alpha = 0.10f)
    } else {
        Color(0x180B192C)
    },
    uncheckedBorderColor = LocalHudGlassTokens.current.glassBorderHighlight.copy(alpha = 0.28f)
)

@Composable
fun LocationManagementScreen(
    uiState: HudDashboardUiState,
    onSearchQueryChange: (String) -> Unit,
    onSelectCity: (CityOption) -> Unit,
    onAddSavedCity: (CityOption) -> Unit,
    onRemoveSavedCity: (String) -> Unit,
    onEnableGps: () -> Unit,
    onLocationPermissionDenied: () -> Unit = {},
    onBack: () -> Unit
) {
    val tokens = LocalHudGlassTokens.current
    val context = LocalContext.current
    val hudState = uiState.hudState
    var askedFineLocationThisSession by remember { mutableStateOf(false) }
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val ok = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true ||
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.ACCESS_FINE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.ACCESS_COARSE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
        if (ok) {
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
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        ScreenHeaderBar(
            title = "Quản lý địa điểm",
            subtitle = "Định vị GPS chính xác & chuyển đổi nhiều thành phố",
            onBack = onBack
        )

        LiquidGlassSurfaceCard(cornerRadius = HudCornerRadius, accentColor = tokens.accentGreen, strongTint = true) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                    Text("Khu vực hiện tại", style = MaterialTheme.typography.labelMedium, color = tokens.glassTextSecondary)
                    Text(
                        hudState.locationName,
                        style = MaterialTheme.typography.headlineSmall,
                        color = tokens.glassTextPrimary,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        String.format(Locale.US, "%.4f, %.4f", hudState.latitude, hudState.longitude) +
                            if (hudState.useGpsLocation) " • GPS Tự động" else " • Thủ công",
                        style = MaterialTheme.typography.bodySmall,
                        color = tokens.glassTextSecondary
                    )
                }
                GlassPrimaryButton(
                    onClick = {
                        val hasFine = ContextCompat.checkSelfPermission(
                            context, Manifest.permission.ACCESS_FINE_LOCATION
                        ) == PackageManager.PERMISSION_GRANTED
                        val hasCoarse = ContextCompat.checkSelfPermission(
                            context, Manifest.permission.ACCESS_COARSE_LOCATION
                        ) == PackageManager.PERMISSION_GRANTED
                        if (hasFine || (hasCoarse && askedFineLocationThisSession)) {
                            onEnableGps()
                        } else {
                            askedFineLocationThisSession = true
                            permissionLauncher.launch(
                                arrayOf(
                                    Manifest.permission.ACCESS_FINE_LOCATION,
                                    Manifest.permission.ACCESS_COARSE_LOCATION
                                )
                            )
                        }
                    },
                    startColor = Color(0xFF1CC87E),
                    endColor = Color(0xFF0FA968),
                    contentColor = Color.White,
                    borderColor = Color(0xFF6CF2B8).copy(alpha = 0.72f),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                    modifier = Modifier.testTag("location_gps_button")
                ) {
                    Icon(Icons.Default.MyLocation, contentDescription = "Định vị GPS", modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Lấy GPS")
                }
            }
        }

        // Search box
        LiquidGlassSurfaceCard(cornerRadius = HudCornerRadius, accentColor = tokens.accentCyan) {
            Text(
                "Tìm kiếm thành phố",
                style = MaterialTheme.typography.titleMedium,
                color = tokens.glassTextPrimary,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedTextField(
                value = uiState.searchQuery,
                onValueChange = onSearchQueryChange,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("location_search_input"),
                placeholder = {
                    Text("Nhập tên tỉnh/thành phố...", color = tokens.glassTextSecondary.copy(alpha = 0.8f))
                },
                leadingIcon = {
                    Icon(Icons.Default.Search, contentDescription = null, tint = tokens.glassTextSecondary)
                },
                trailingIcon = {
                    if (uiState.isSearching) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = tokens.accentCyan
                        )
                    }
                },
                shape = RoundedCornerShape(HudCornerRadius),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = if (tokens.isDark) Color.White.copy(alpha = 0.08f) else Color.White.copy(alpha = 0.85f),
                    unfocusedContainerColor = if (tokens.isDark) Color.White.copy(alpha = 0.06f) else Color.White.copy(alpha = 0.65f),
                    focusedBorderColor = tokens.accentCyan.copy(alpha = 0.75f),
                    unfocusedBorderColor = Color.White.copy(alpha = if (tokens.isDark) 0.18f else 0.7f),
                    focusedTextColor = tokens.glassTextPrimary,
                    unfocusedTextColor = tokens.glassTextPrimary,
                    cursorColor = tokens.accentCyan
                ),
                singleLine = true
            )

            if (uiState.searchResults.isNotEmpty()) {
                Spacer(modifier = Modifier.height(8.dp))
                uiState.searchResults.forEach { city ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clickable { onSelectCity(city) }
                            .padding(vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(city.name, style = MaterialTheme.typography.titleSmall, color = tokens.glassTextPrimary)
                            if (city.displaySubtitle.isNotBlank()) {
                                Text(city.displaySubtitle, style = MaterialTheme.typography.bodySmall, color = tokens.glassTextSecondary)
                            }
                        }
                        IconButton(onClick = { onAddSavedCity(city) }, modifier = Modifier.size(48.dp)) {
                            Icon(Icons.Default.AddLocationAlt, contentDescription = "Lưu thành phố", tint = tokens.accentCyan)
                        }
                    }
                    HorizontalDivider(color = tokens.glassBorderShadow)
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            Text("Tỉnh thành phổ biến", style = MaterialTheme.typography.labelMedium, color = tokens.glassTextSecondary)
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                WeatherServiceClient.presetVietnamCities.forEach { preset ->
                    GlassPillChip(
                        selected = hudState.locationName.equals(preset.name, ignoreCase = true),
                        onClick = { onSelectCity(preset) },
                        selectedAccent = tokens.accentCyan,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Text(preset.name)
                    }
                }
            }
        }

        // Saved Locations List
        LiquidGlassSurfaceCard(cornerRadius = HudCornerRadius, accentColor = tokens.accentPurple) {
            Text(
                "Danh sách địa điểm đã lưu (${hudState.savedLocations.size})",
                style = MaterialTheme.typography.titleMedium,
                color = tokens.glassTextPrimary,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(8.dp))
            if (hudState.savedLocations.isEmpty()) {
                Text("Chưa có địa điểm nào được lưu thêm.", style = MaterialTheme.typography.bodySmall, color = tokens.glassTextSecondary)
            } else {
                hudState.savedLocations.forEach { saved ->
                    val isActive = saved.name.equals(hudState.locationName, ignoreCase = true)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clickable { onSelectCity(saved) }
                            .padding(vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                            Icon(
                                Icons.Default.LocationOn,
                                contentDescription = null,
                                tint = if (isActive) tokens.accentGreen else tokens.glassTextSecondary
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column {
                                Text(
                                    saved.name + if (isActive) " (Đang chọn)" else "",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = tokens.glassTextPrimary,
                                    fontWeight = if (isActive) FontWeight.Bold else FontWeight.Normal
                                )
                                Text(
                                    String.format(Locale.US, "%.2f, %.2f", saved.latitude, saved.longitude),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = tokens.glassTextSecondary
                                )
                            }
                        }
                        if (!isActive) {
                            IconButton(
                                onClick = { onRemoveSavedCity(saved.name) },
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(Icons.Default.DeleteOutline, contentDescription = "Xóa địa điểm", tint = tokens.accentOrange)
                            }
                        }
                    }
                    HorizontalDivider(color = tokens.glassBorderShadow)
                }
            }
        }
    }
}

@Composable
fun SettingsScreen(
    hudState: HudTelemetryState,
    githubUpdateRepo: String = "",
    isCheckingAppUpdate: Boolean = false,
    appUpdateResult: AppUpdateCheckResult? = null,
    isDownloadingAppUpdate: Boolean = false,
    appUpdateDownloadProgress: Int = 0,
    hasDownloadedUpdateApk: Boolean = false,
    honorLauncherGlass: Boolean = false,
    isHonorDevice: Boolean = false,
    weatherApiKeyStatus: WeatherApiKeyStatus = WeatherApiKeyStatus.NOT_CONFIGURED,
    weatherApiKeyMasked: String = "",
    weatherApiKeyStatusMessage: String? = null,
    isTestingWeatherApiKey: Boolean = false,
    onSaveWeatherApiKey: (String) -> Unit = {},
    onTestWeatherApiKey: (String) -> Unit = {},
    onClearWeatherApiKey: () -> Unit = {},
    onThemeModeChange: (AppThemeMode) -> Unit,
    onToggle24Hour: (Boolean) -> Unit,
    onToggleFahrenheit: (Boolean) -> Unit,
    onWindUnitChange: (WindSpeedUnit) -> Unit,
    onAutoRefreshIntervalChange: (Int) -> Unit,
    onToggleHonorLauncherGlass: (Boolean) -> Unit = {},
    onUpdateCustomization: (WidgetCustomizationConfig) -> Unit = {},
    onUpdateWidgetCornerRadius: (Int, Boolean) -> Unit = { dp, _ ->
        onUpdateCustomization(hudState.customization.copy(widgetCornerRadiusDp = dp))
    },
    onResetWidgetCornerRadius: () -> Unit = {
        onUpdateCustomization(hudState.customization.copy(widgetCornerRadiusDp = WidgetCornerRadius.DEFAULT_DP))
    },
    onGithubUpdateRepoChange: (String) -> Unit = {},
    onCheckAppUpdate: () -> Unit = {},
    onDownloadAndInstallUpdate: (String) -> Unit = {},
    onInstallDownloadedApk: () -> Unit = {},
    onOpenUpdateDownload: (String) -> Unit = {},
    onOpenCustomizer: () -> Unit,
    onOpenLocations: () -> Unit,
    onOpenAbout: () -> Unit
) {
    val tokens = LocalHudGlassTokens.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = 860.dp)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            "Cài đặt hệ thống",
            style = MaterialTheme.typography.titleLarge,
            color = tokens.glassTextPrimary,
            fontWeight = FontWeight.Bold
        )

        // Theme Mode
        LiquidGlassSurfaceCard(cornerRadius = HudCornerRadius, accentColor = tokens.accentCyan) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Palette, contentDescription = null, tint = tokens.accentCyan)
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    "Chủ đề giao diện Liquid Glass",
                    style = MaterialTheme.typography.titleMedium,
                    color = tokens.glassTextPrimary,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AppThemeMode.entries.forEach { mode ->
                    GlassPillChip(
                        selected = hudState.themeMode == mode,
                        onClick = { onThemeModeChange(mode) },
                        selectedAccent = tokens.accentIndigo,
                        useSolidSelectedFill = true,
                        modifier = Modifier.testTag("theme_chip_${mode.name.lowercase()}")
                    ) {
                        Text(mode.displayName)
                    }
                }
            }
        }

        // Units & Clock
        LiquidGlassSurfaceCard(cornerRadius = HudCornerRadius, accentColor = tokens.accentGreen) {
            Text(
                "Đơn vị đo & Định dạng đồng hồ",
                style = MaterialTheme.typography.titleMedium,
                color = tokens.glassTextPrimary,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Đồng hồ 24 giờ", style = MaterialTheme.typography.bodyMedium, color = tokens.glassTextPrimary)
                Switch(
                    checked = hudState.use24Hour,
                    onCheckedChange = onToggle24Hour,
                    colors = glassSwitchColors()
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Đơn vị nhiệt độ °F (thay cho °C)", style = MaterialTheme.typography.bodyMedium, color = tokens.glassTextPrimary)
                Switch(
                    checked = hudState.useFahrenheit,
                    onCheckedChange = onToggleFahrenheit,
                    colors = glassSwitchColors()
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text("Đơn vị tốc độ gió", style = MaterialTheme.typography.labelMedium, color = tokens.glassTextSecondary)
            Spacer(modifier = Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                WindSpeedUnit.entries.forEach { unit ->
                    GlassPillChip(
                        selected = hudState.windSpeedUnit == unit,
                        onClick = { onWindUnitChange(unit) },
                        selectedAccent = tokens.accentCyan
                    ) {
                        Text(unit.label)
                    }
                }
            }
        }

        // Background Sync
        LiquidGlassSurfaceCard(cornerRadius = HudCornerRadius, accentColor = tokens.accentPurple) {
            Text(
                "Đồng bộ chạy nền (WorkManager)",
                style = MaterialTheme.typography.titleMedium,
                color = tokens.glassTextPrimary,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val options = listOf(0 to "Thủ công", 15 to "15 phút", 30 to "30 phút", 60 to "60 phút")
                options.forEach { (mins, label) ->
                    GlassPillChip(
                        selected = hudState.autoRefreshIntervalMinutes == mins,
                        onClick = { onAutoRefreshIntervalChange(mins) },
                        selectedAccent = tokens.accentIndigo,
                        useSolidSelectedFill = true
                    ) {
                        Text(label)
                    }
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "Đồng hồ dùng một lịch chung tiết kiệm pin khi bật màn hình (không đánh thức máy khi tắt màn hình).",
                style = MaterialTheme.typography.bodySmall,
                color = tokens.glassTextSecondary
            )
        }

        // WeatherAPI.com API key (optional, stored privately & excluded from backups)
        var apiKeyInput by remember { mutableStateOf("") }
        var showApiKey by remember { mutableStateOf(false) }
        val statusLabel = when (weatherApiKeyStatus) {
            WeatherApiKeyStatus.NOT_CONFIGURED -> stringResource(R.string.weather_api_key_status_none)
            WeatherApiKeyStatus.CONFIGURED_UNTESTED -> stringResource(
                R.string.weather_api_key_status_untested,
                weatherApiKeyMasked.ifBlank { "••••" }
            )
            WeatherApiKeyStatus.VALID -> stringResource(
                R.string.weather_api_key_status_valid,
                weatherApiKeyMasked.ifBlank { "••••" }
            )
            WeatherApiKeyStatus.INVALID -> stringResource(R.string.weather_api_key_status_invalid)
            WeatherApiKeyStatus.ERROR -> stringResource(
                R.string.weather_api_key_status_error,
                weatherApiKeyStatusMessage ?: "lỗi mạng"
            )
        }
        val statusColor = when (weatherApiKeyStatus) {
            WeatherApiKeyStatus.VALID -> tokens.accentGreen
            WeatherApiKeyStatus.INVALID,
            WeatherApiKeyStatus.ERROR -> tokens.accentOrange
            WeatherApiKeyStatus.CONFIGURED_UNTESTED -> tokens.accentCyan
            WeatherApiKeyStatus.NOT_CONFIGURED -> tokens.glassTextSecondary
        }
        LiquidGlassSurfaceCard(cornerRadius = HudCornerRadius, accentColor = tokens.accentBlue) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Key, contentDescription = null, tint = tokens.accentBlue)
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.weather_api_key_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = tokens.glassTextPrimary,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.weather_api_key_desc),
                style = MaterialTheme.typography.bodySmall,
                color = tokens.glassTextSecondary
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = statusLabel,
                style = MaterialTheme.typography.labelSmall,
                color = statusColor,
                modifier = Modifier.testTag("weather_api_key_status")
            )
            Spacer(modifier = Modifier.height(10.dp))
            OutlinedTextField(
                value = apiKeyInput,
                onValueChange = { apiKeyInput = it },
                label = { Text(stringResource(R.string.weather_api_key_input_label)) },
                singleLine = true,
                visualTransformation = if (showApiKey) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                    IconButton(
                        onClick = { showApiKey = !showApiKey },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("weather_api_key_visibility_toggle")
                    ) {
                        Icon(
                            imageVector = if (showApiKey) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                            contentDescription = stringResource(R.string.cd_weather_api_key_toggle_visibility),
                            tint = tokens.glassTextSecondary
                        )
                    }
                },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = tokens.accentCyan,
                    unfocusedBorderColor = tokens.glassBorderShadow,
                    focusedTextColor = tokens.glassTextPrimary,
                    unfocusedTextColor = tokens.glassTextPrimary,
                    cursorColor = tokens.accentCyan,
                    focusedLabelColor = tokens.accentCyan,
                    unfocusedLabelColor = tokens.glassTextSecondary
                ),
                shape = RoundedCornerShape(HudCornerRadius),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("weather_api_key_input")
            )
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                GlassPrimaryButton(
                    onClick = {
                        onSaveWeatherApiKey(apiKeyInput)
                        apiKeyInput = ""
                        showApiKey = false
                    },
                    enabled = apiKeyInput.isNotBlank() && !isTestingWeatherApiKey,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("weather_api_key_save_button")
                ) {
                    Text(stringResource(R.string.weather_api_key_save), maxLines = 1)
                }
                GlassSecondaryButton(
                    onClick = {
                        apiKeyInput = ""
                        showApiKey = false
                        onClearWeatherApiKey()
                    },
                    enabled = !isTestingWeatherApiKey && (apiKeyInput.isNotBlank() || weatherApiKeyMasked.isNotBlank()),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("weather_api_key_clear_button")
                ) {
                    Text(stringResource(R.string.weather_api_key_clear), maxLines = 1)
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            GlassSecondaryButton(
                onClick = { onTestWeatherApiKey(apiKeyInput) },
                enabled = !isTestingWeatherApiKey && (apiKeyInput.isNotBlank() || weatherApiKeyMasked.isNotBlank()),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("weather_api_key_test_button")
            ) {
                if (isTestingWeatherApiKey) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = tokens.glassTextPrimary
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.weather_api_key_testing), maxLines = 1)
                } else {
                    Text(stringResource(R.string.weather_api_key_test), maxLines = 1)
                }
            }
        }

        // Honor Launcher Glass Mode (experimental)
        LiquidGlassSurfaceCard(cornerRadius = HudCornerRadius, accentColor = tokens.accentCyan) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(
                        text = stringResource(R.string.honor_glass_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = tokens.glassTextPrimary,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = stringResource(R.string.honor_glass_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = tokens.glassTextSecondary
                    )
                }
                Switch(
                    checked = honorLauncherGlass,
                    onCheckedChange = onToggleHonorLauncherGlass,
                    colors = glassSwitchColors(),
                    modifier = Modifier.testTag("honor_launcher_glass_switch")
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = stringResource(
                    if (isHonorDevice) {
                        R.string.honor_glass_device_supported
                    } else {
                        R.string.honor_glass_device_unsupported
                    }
                ),
                style = MaterialTheme.typography.labelSmall,
                color = if (isHonorDevice) tokens.accentGreen else tokens.glassTextSecondary
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.honor_glass_note),
                style = MaterialTheme.typography.bodySmall,
                color = tokens.glassTextSecondary
            )
        }

        // KÍCH THƯỚC & GÓC (0 dp - 48 dp, continuous Slider, - / + 1 dp, Đặt lại)
        val savedCornerDp = WidgetCornerRadius.clampDp(hudState.customization.widgetCornerRadiusDp)
        var settingsPreviewCornerDp by remember(savedCornerDp) {
            mutableIntStateOf(savedCornerDp)
        }
        LiquidGlassSurfaceCard(cornerRadius = HudCornerRadius, accentColor = tokens.accentCyan) {
            WidgetCornerRadiusControl(
                cornerRadiusDp = settingsPreviewCornerDp,
                onCornerRadiusPreview = { dp -> settingsPreviewCornerDp = dp },
                onCornerRadiusCommit = { dp, immediate ->
                    settingsPreviewCornerDp = dp
                    onUpdateWidgetCornerRadius(dp, immediate)
                },
                onReset = {
                    settingsPreviewCornerDp = WidgetCornerRadius.DEFAULT_DP
                    onResetWidgetCornerRadius()
                },
                testTagPrefix = "settings_corner_radius"
            )
        }

        // App Update via GitHub Releases
        LiquidGlassSurfaceCard(cornerRadius = HudCornerRadius, accentColor = tokens.accentCyan) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.SystemUpdate, contentDescription = null, tint = tokens.accentCyan)
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    "Cập nhật ứng dụng (GitHub Releases)",
                    style = MaterialTheme.typography.titleMedium,
                    color = tokens.glassTextPrimary,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                "Phiên bản hiện tại: v${BuildConfig.VERSION_NAME}",
                style = MaterialTheme.typography.bodySmall,
                color = tokens.glassTextSecondary
            )
            Spacer(modifier = Modifier.height(10.dp))
            GlassPrimaryButton(
                onClick = onCheckAppUpdate,
                enabled = !isCheckingAppUpdate,
                startColor = Color(0xFF1CC87E),
                endColor = Color(0xFF0FA968),
                contentColor = Color.White,
                borderColor = Color(0xFF6CF2B8).copy(alpha = 0.72f),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("check_app_update_button")
            ) {
                if (isCheckingAppUpdate) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = Color.White
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Đang kiểm tra bản mới...")
                } else {
                    Text("Kiểm tra cập nhật")
                }
            }

            when (appUpdateResult) {
                is AppUpdateCheckResult.UpToDate -> {
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        "Bạn đang dùng bản mới nhất (${appUpdateResult.latestTag}).",
                        style = MaterialTheme.typography.bodySmall,
                        color = tokens.accentGreen
                    )
                }
                is AppUpdateCheckResult.UpdateAvailable -> {
                    Spacer(modifier = Modifier.height(10.dp))
                    val sizeText = appUpdateResult.apkSizeMb?.let { mb ->
                        String.format(Locale.US, " • %.1f MB", mb)
                    }.orEmpty()
                    Text(
                        "Có bản mới ${appUpdateResult.latestTag}$sizeText",
                        style = MaterialTheme.typography.titleSmall,
                        color = tokens.accentCyan,
                        fontWeight = FontWeight.Bold
                    )
                    if (appUpdateResult.releaseNotes.isNotBlank()) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            appUpdateResult.releaseNotes,
                            style = MaterialTheme.typography.bodySmall,
                            color = tokens.glassTextSecondary,
                            maxLines = 4
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    if (isDownloadingAppUpdate) {
                        GlassProgressBar(
                            progress = appUpdateDownloadProgress.coerceIn(0, 100) / 100f,
                            startColor = tokens.accentBlue,
                            endColor = tokens.accentCyan,
                            height = 7.dp
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            "Đang tải bản APK cập nhật... $appUpdateDownloadProgress%",
                            style = MaterialTheme.typography.bodySmall,
                            color = tokens.accentCyan
                        )
                    } else if (hasDownloadedUpdateApk) {
                        GlassPrimaryButton(
                            onClick = onInstallDownloadedApk,
                            startColor = Color(0xFF1CC87E),
                            endColor = Color(0xFF0FA968),
                            contentColor = Color.White,
                            borderColor = Color(0xFF6CF2B8).copy(alpha = 0.72f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("install_downloaded_apk_button")
                        ) {
                            Icon(
                                Icons.Default.InstallMobile,
                                contentDescription = "Cài đặt bản APK đã tải",
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Cài đặt bản APK đã tải")
                        }
                    } else if (!appUpdateResult.apkDownloadUrl.isNullOrBlank()) {
                        GlassPrimaryButton(
                            onClick = { onDownloadAndInstallUpdate(appUpdateResult.apkDownloadUrl) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("download_install_app_update_button")
                        ) {
                            Icon(
                                Icons.Default.Download,
                                contentDescription = "Tải và cài đặt APK ngay",
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Tải & Cài đặt ngay")
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        GlassSecondaryButton(
                            onClick = { onOpenUpdateDownload(appUpdateResult.downloadUrl) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("download_app_update_button")
                        ) {
                            Icon(
                                Icons.Default.OpenInBrowser,
                                contentDescription = "Mở trình duyệt tải APK",
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Mở trình duyệt tải thủ công")
                        }
                    } else {
                        GlassPrimaryButton(
                            onClick = { onOpenUpdateDownload(appUpdateResult.downloadUrl) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("download_app_update_button")
                        ) {
                            Icon(
                                Icons.Default.OpenInBrowser,
                                contentDescription = "Mở trình duyệt xem bản phát hành",
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Mở trình duyệt xem bản phát hành")
                        }
                    }
                }
                is AppUpdateCheckResult.Error -> {
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        appUpdateResult.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = tokens.accentOrange
                    )
                }
                null -> Unit
            }
        }

        // Navigation shortcuts
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GlassSecondaryButton(
                onClick = onOpenLocations,
                modifier = Modifier.weight(1f)
            ) {
                Text("Địa điểm (${hudState.savedLocations.size})")
            }
            GlassSecondaryButton(
                onClick = onOpenCustomizer,
                modifier = Modifier.weight(1f)
            ) {
                Text("Tùy chỉnh Widget")
            }
        }

        GlassPrimaryButton(
            onClick = onOpenAbout,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("settings_open_about")
        ) {
            Icon(Icons.Default.Info, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text("Giới thiệu, Kiến trúc & Quyền ứng dụng")
        }
    }
}

@Composable
fun AboutScreen(
    onBack: () -> Unit
) {
    val tokens = LocalHudGlassTokens.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = 860.dp)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        ScreenHeaderBar(
            title = "Giới thiệu & Phiên bản",
            subtitle = "HUD Weather & System Monitor Widgets",
            onBack = onBack
        )

        LiquidGlassSurfaceCard(cornerRadius = HudCornerRadius, accentColor = tokens.accentCyan) {
            Text(
                "Phiên bản 2.0 • Build Production",
                style = MaterialTheme.typography.titleMedium,
                color = tokens.glassTextPrimary,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                "Hệ sinh thái widget & giám sát hệ thống hợp nhất: Dự báo thời tiết đa nguồn (WeatherAPI.com, MET Norway, Open-Meteo), Đồng hồ lật 3D HTC & Liquid Glass, Âm lịch Việt Nam, Giám sát Pin / Nhiệt độ / RAM / Bộ nhớ thực tế.",
                style = MaterialTheme.typography.bodyMedium,
                color = tokens.glassTextSecondary
            )
        }

        LiquidGlassSurfaceCard(cornerRadius = HudCornerRadius, accentColor = tokens.accentGreen) {
            Text(
                "Nguồn dữ liệu & API sử dụng",
                style = MaterialTheme.typography.titleMedium,
                color = tokens.glassTextPrimary,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text("1. WeatherAPI.com — Nguồn dự báo chính (PRIMARY)", style = MaterialTheme.typography.bodySmall, color = tokens.glassTextSecondary)
            Text("2. MET Norway Locationforecast 2.0 (api.met.no) — Nguồn dự phòng thứ nhất (SECONDARY)", style = MaterialTheme.typography.bodySmall, color = tokens.glassTextSecondary)
            Text("3. Open-Meteo (api.open-meteo.com) — Nguồn dự phòng thứ hai (TERTIARY)", style = MaterialTheme.typography.bodySmall, color = tokens.glassTextSecondary)
            Text("4. BigDataCloud Reverse Geocoding & OSM Nominatim — Chuyển tọa độ sang địa danh tiếng Việt & tìm kiếm thủ công", style = MaterialTheme.typography.bodySmall, color = tokens.glassTextSecondary)
        }

        LiquidGlassSurfaceCard(cornerRadius = HudCornerRadius, accentColor = tokens.accentPurple) {
            Text(
                "Minh bạch quyền Android",
                style = MaterialTheme.typography.titleMedium,
                color = tokens.glassTextPrimary,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text("• INTERNET & ACCESS_NETWORK_STATE: Tải dữ liệu thời tiết & tìm kiếm địa điểm.", style = MaterialTheme.typography.bodySmall, color = tokens.glassTextSecondary)
            Text("• ACCESS_FINE_LOCATION, ACCESS_COARSE_LOCATION & ACCESS_BACKGROUND_LOCATION: Định vị qua Android LocationManager (GPS/Network/Passive) khi được cho phép.", style = MaterialTheme.typography.bodySmall, color = tokens.glassTextSecondary)
            Text("• RECEIVE_BOOT_COMPLETED: Khôi phục đồng bộ định kỳ khi có widget đang gắn sau khởi động lại.", style = MaterialTheme.typography.bodySmall, color = tokens.glassTextSecondary)
            Text("• Không dùng exact wakeup alarm hay Foreground Service giữ máy thức; đồng bộ chỉ chạy theo điều kiện pin & mạng.", style = MaterialTheme.typography.bodySmall, color = tokens.accentGreen)
        }
    }
}
