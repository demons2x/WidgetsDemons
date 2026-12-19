package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddLocationAlt
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.InstallMobile
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.BuildConfig
import com.example.data.AppUpdateCheckResult
import com.example.data.WeatherServiceClient
import com.example.model.AppThemeMode
import com.example.model.CityOption
import com.example.model.HudTelemetryState
import com.example.model.WindSpeedUnit
import com.example.ui.HudDashboardUiState
import com.example.ui.components.LiquidGlassSurfaceCard
import com.example.ui.theme.LocalHudGlassTokens
import java.util.Locale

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

        LiquidGlassSurfaceCard(accentColor = tokens.accentGreen) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Khu vực hiện tại", style = MaterialTheme.typography.labelMedium, color = tokens.glassTextSecondary)
                    Text(hudState.locationName, style = MaterialTheme.typography.headlineSmall, color = tokens.glassTextPrimary, fontWeight = FontWeight.Bold)
                    Text(
                        String.format(Locale.US, "%.4f, %.4f", hudState.latitude, hudState.longitude) +
                            if (hudState.useGpsLocation) " • GPS Tự động" else " • Thủ công",
                        style = MaterialTheme.typography.bodySmall,
                        color = tokens.glassTextSecondary
                    )
                }
                Button(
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
                    modifier = Modifier.testTag("location_gps_button"),
                    colors = ButtonDefaults.buttonColors(containerColor = tokens.accentGreen)
                ) {
                    Icon(Icons.Default.MyLocation, contentDescription = "Định vị GPS", modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Lấy GPS")
                }
            }
        }

        // Search box
        LiquidGlassSurfaceCard(accentColor = tokens.accentCyan) {
            Text("Tìm kiếm thành phố", style = MaterialTheme.typography.titleMedium, color = tokens.glassTextPrimary)
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedTextField(
                value = uiState.searchQuery,
                onValueChange = onSearchQueryChange,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("location_search_input"),
                placeholder = { Text("Nhập tên tỉnh/thành phố...") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                trailingIcon = {
                    if (uiState.isSearching) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    }
                },
                singleLine = true
            )

            if (uiState.searchResults.isNotEmpty()) {
                Spacer(modifier = Modifier.height(8.dp))
                uiState.searchResults.forEach { city ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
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
                    FilterChip(
                        selected = hudState.locationName.equals(preset.name, ignoreCase = true),
                        onClick = { onSelectCity(preset) },
                        label = { Text(preset.name) }
                    )
                }
            }
        }

        // Saved Locations List
        LiquidGlassSurfaceCard(accentColor = tokens.accentPurple) {
            Text("Danh sách địa điểm đã lưu (${hudState.savedLocations.size})", style = MaterialTheme.typography.titleMedium, color = tokens.glassTextPrimary)
            Spacer(modifier = Modifier.height(8.dp))
            if (hudState.savedLocations.isEmpty()) {
                Text("Chưa có địa điểm nào được lưu thêm.", style = MaterialTheme.typography.bodySmall, color = tokens.glassTextSecondary)
            } else {
                hudState.savedLocations.forEach { saved ->
                    val isActive = saved.name.equals(hudState.locationName, ignoreCase = true)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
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
    onThemeModeChange: (AppThemeMode) -> Unit,
    onToggle24Hour: (Boolean) -> Unit,
    onToggleFahrenheit: (Boolean) -> Unit,
    onWindUnitChange: (WindSpeedUnit) -> Unit,
    onAutoRefreshIntervalChange: (Int) -> Unit,
    onToggleHonorLauncherGlass: (Boolean) -> Unit = {},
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
        Text("Cài đặt hệ thống", style = MaterialTheme.typography.titleLarge, color = tokens.glassTextPrimary, fontWeight = FontWeight.Bold)

        // Theme Mode
        LiquidGlassSurfaceCard(accentColor = tokens.accentCyan) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Palette, contentDescription = null, tint = tokens.accentCyan)
                Spacer(modifier = Modifier.width(8.dp))
                Text("Chủ đề giao diện Liquid Glass", style = MaterialTheme.typography.titleMedium, color = tokens.glassTextPrimary)
            }
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AppThemeMode.entries.forEach { mode ->
                    FilterChip(
                        selected = hudState.themeMode == mode,
                        onClick = { onThemeModeChange(mode) },
                        label = { Text(mode.displayName) },
                        modifier = Modifier.testTag("theme_chip_${mode.name.lowercase()}")
                    )
                }
            }
        }

        // Units & Clock
        LiquidGlassSurfaceCard(accentColor = tokens.accentGreen) {
            Text("Đơn vị đo & Định dạng đồng hồ", style = MaterialTheme.typography.titleMedium, color = tokens.glassTextPrimary)
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Đồng hồ 24 giờ", style = MaterialTheme.typography.bodyMedium, color = tokens.glassTextPrimary)
                Switch(checked = hudState.use24Hour, onCheckedChange = onToggle24Hour)
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Đơn vị nhiệt độ °F (thay cho °C)", style = MaterialTheme.typography.bodyMedium, color = tokens.glassTextPrimary)
                Switch(checked = hudState.useFahrenheit, onCheckedChange = onToggleFahrenheit)
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text("Đơn vị tốc độ gió", style = MaterialTheme.typography.labelMedium, color = tokens.glassTextSecondary)
            Spacer(modifier = Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                WindSpeedUnit.entries.forEach { unit ->
                    FilterChip(
                        selected = hudState.windSpeedUnit == unit,
                        onClick = { onWindUnitChange(unit) },
                        label = { Text(unit.label) }
                    )
                }
            }
        }

        // Background Sync & Exact Alarm
        LiquidGlassSurfaceCard(accentColor = tokens.accentPurple) {
            Text("Đồng bộ chạy nền (WorkManager)", style = MaterialTheme.typography.titleMedium, color = tokens.glassTextPrimary)
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val options = listOf(0 to "Thủ công", 15 to "15 phút", 30 to "30 phút", 60 to "60 phút")
                options.forEach { (mins, label) ->
                    FilterChip(
                        selected = hudState.autoRefreshIntervalMinutes == mins,
                        onClick = { onAutoRefreshIntervalChange(mins) },
                        label = { Text(label) }
                    )
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "Đồng hồ dùng một lịch chung tiết kiệm pin khi bật màn hình (không đánh thức máy khi tắt màn hình).",
                style = MaterialTheme.typography.bodySmall,
                color = tokens.glassTextSecondary
            )
        }

        // Honor Launcher Glass Mode (experimental)
        LiquidGlassSurfaceCard(accentColor = tokens.accentCyan) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(
                        text = androidx.compose.ui.res.stringResource(com.example.R.string.honor_glass_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = tokens.glassTextPrimary
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = androidx.compose.ui.res.stringResource(com.example.R.string.honor_glass_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = tokens.glassTextSecondary
                    )
                }
                Switch(
                    checked = honorLauncherGlass,
                    onCheckedChange = onToggleHonorLauncherGlass,
                    modifier = Modifier.testTag("honor_launcher_glass_switch")
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = androidx.compose.ui.res.stringResource(
                    if (isHonorDevice) {
                        com.example.R.string.honor_glass_device_supported
                    } else {
                        com.example.R.string.honor_glass_device_unsupported
                    }
                ),
                style = MaterialTheme.typography.labelSmall,
                color = if (isHonorDevice) tokens.accentGreen else tokens.glassTextSecondary
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = androidx.compose.ui.res.stringResource(com.example.R.string.honor_glass_note),
                style = MaterialTheme.typography.bodySmall,
                color = tokens.glassTextSecondary
            )
        }

        // App Update via GitHub Releases
        LiquidGlassSurfaceCard(accentColor = tokens.accentCyan) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.SystemUpdate, contentDescription = null, tint = tokens.accentCyan)
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    "Cập nhật ứng dụng (GitHub Releases)",
                    style = MaterialTheme.typography.titleMedium,
                    color = tokens.glassTextPrimary
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                "Phiên bản hiện tại: v${BuildConfig.VERSION_NAME}",
                style = MaterialTheme.typography.bodySmall,
                color = tokens.glassTextSecondary
            )
            Spacer(modifier = Modifier.height(10.dp))
            Button(
                onClick = onCheckAppUpdate,
                enabled = !isCheckingAppUpdate,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("check_app_update_button"),
                colors = ButtonDefaults.buttonColors(containerColor = tokens.accentGreen)
            ) {
                if (isCheckingAppUpdate) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp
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
                        LinearProgressIndicator(
                            progress = { (appUpdateDownloadProgress.coerceIn(0, 100) / 100f) },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            "Đang tải bản APK cập nhật... $appUpdateDownloadProgress%",
                            style = MaterialTheme.typography.bodySmall,
                            color = tokens.accentCyan
                        )
                    } else if (hasDownloadedUpdateApk) {
                        Button(
                            onClick = onInstallDownloadedApk,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("install_downloaded_apk_button"),
                            colors = ButtonDefaults.buttonColors(containerColor = tokens.accentGreen)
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
                        Button(
                            onClick = { onDownloadAndInstallUpdate(appUpdateResult.apkDownloadUrl) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("download_install_app_update_button"),
                            colors = ButtonDefaults.buttonColors(containerColor = tokens.accentCyan)
                        ) {
                            Icon(
                                Icons.Default.Download,
                                contentDescription = "Tải và cài đặt APK ngay",
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Tải & Cài đặt ngay")
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        OutlinedButton(
                            onClick = { onOpenUpdateDownload(appUpdateResult.downloadUrl) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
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
                        Button(
                            onClick = { onOpenUpdateDownload(appUpdateResult.downloadUrl) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("download_app_update_button"),
                            colors = ButtonDefaults.buttonColors(containerColor = tokens.accentCyan)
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
            OutlinedButton(
                onClick = onOpenLocations,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
            ) {
                Text("Địa điểm (${hudState.savedLocations.size})")
            }
            OutlinedButton(
                onClick = onOpenCustomizer,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
            ) {
                Text("Tùy chỉnh Widget")
            }
        }

        Button(
            onClick = onOpenAbout,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .testTag("settings_open_about"),
            colors = ButtonDefaults.buttonColors(containerColor = tokens.accentCyan)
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

        LiquidGlassSurfaceCard(accentColor = tokens.accentCyan) {
            Text("Phiên bản 2.0 • Build Production", style = MaterialTheme.typography.titleMedium, color = tokens.glassTextPrimary, fontWeight = FontWeight.Bold)
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                "Hệ sinh thái widget & giám sát hệ thống hợp nhất: Dự báo thời tiết MET Norway & Open-Meteo, Đồng hồ lật 3D HTC & Liquid Glass, Âm lịch Việt Nam, Giám sát Pin / Nhiệt độ / RAM / Bộ nhớ thực tế.",
                style = MaterialTheme.typography.bodyMedium,
                color = tokens.glassTextSecondary
            )
        }

        LiquidGlassSurfaceCard(accentColor = tokens.accentGreen) {
            Text("Nguồn dữ liệu & API sử dụng", style = MaterialTheme.typography.titleMedium, color = tokens.glassTextPrimary)
            Spacer(modifier = Modifier.height(6.dp))
            Text("1. MET Norway Locationforecast 2.0 (api.met.no) — Nguồn dự báo chính", style = MaterialTheme.typography.bodySmall, color = tokens.glassTextSecondary)
            Text("2. Open-Meteo best_match (api.open-meteo.com) — Nguồn dự phòng trực tuyến duy nhất (chỉ gọi khi MET Norway lỗi hoặc không hợp lệ)", style = MaterialTheme.typography.bodySmall, color = tokens.glassTextSecondary)
            Text("3. Cache cùng tọa độ & Thời tiết hệ thống Honor/Huawei (ngoại tuyến) — Dự phòng cuối cùng khi mất mạng hoặc hai API đều lỗi", style = MaterialTheme.typography.bodySmall, color = tokens.glassTextSecondary)
            Text("4. BigDataCloud Reverse Geocoding & OSM Nominatim — Chuyển tọa độ sang địa danh tiếng Việt & tìm kiếm thủ công", style = MaterialTheme.typography.bodySmall, color = tokens.glassTextSecondary)
        }

        LiquidGlassSurfaceCard(accentColor = tokens.accentPurple) {
            Text("Minh bạch quyền Android", style = MaterialTheme.typography.titleMedium, color = tokens.glassTextPrimary)
            Spacer(modifier = Modifier.height(6.dp))
            Text("• INTERNET & ACCESS_NETWORK_STATE: Tải dữ liệu thời tiết & tìm kiếm địa điểm.", style = MaterialTheme.typography.bodySmall, color = tokens.glassTextSecondary)
            Text("• ACCESS_FINE_LOCATION, ACCESS_COARSE_LOCATION & ACCESS_BACKGROUND_LOCATION: Định vị qua Android LocationManager (GPS/Network/Passive) khi được cho phép.", style = MaterialTheme.typography.bodySmall, color = tokens.glassTextSecondary)
            Text("• RECEIVE_BOOT_COMPLETED: Khôi phục đồng bộ định kỳ khi có widget đang gắn sau khởi động lại.", style = MaterialTheme.typography.bodySmall, color = tokens.glassTextSecondary)
            Text("• Không dùng exact wakeup alarm hay Foreground Service giữ máy thức; đồng bộ chỉ chạy theo điều kiện pin & mạng.", style = MaterialTheme.typography.bodySmall, color = tokens.accentGreen)
        }
    }
}
