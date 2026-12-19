package com.example.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Widgets
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.R
import com.example.model.AppThemeMode
import com.example.ui.components.LiquidGlassBackdrop
import com.example.ui.screens.AboutScreen
import com.example.ui.screens.DailyForecastScreen
import com.example.ui.screens.HourlyForecastScreen
import com.example.ui.screens.LocationManagementScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.SystemMonitorScreen
import com.example.ui.screens.WeatherDetailsScreen
import com.example.ui.screens.WidgetCustomizeScreen
import com.example.ui.screens.WidgetGalleryScreen
import com.example.ui.theme.LocalHudGlassTokens

object HudRoutes {
    const val HOME = "home"
    const val WEATHER_DETAILS = "weather_details"
    const val HOURLY_FORECAST = "hourly_forecast"
    const val DAILY_FORECAST = "daily_forecast"
    const val SYSTEM_MONITOR = "system_monitor"
    const val WIDGET_GALLERY = "widget_gallery"
    const val WIDGET_CUSTOMIZE = "widget_customize"
    const val LOCATION_MANAGER = "location_manager"
    const val SETTINGS = "settings"
    const val ABOUT = "about"
}

private data class TopNavItem(
    val route: String,
    val label: String,
    val icon: ImageVector,
    val relatedRoutes: Set<String>
)

private val PrimaryNavItems = listOf(
    TopNavItem(HudRoutes.HOME, "Trang chủ", Icons.Default.Dashboard, setOf(HudRoutes.HOME)),
    TopNavItem(
        HudRoutes.WEATHER_DETAILS,
        "Thời tiết",
        Icons.Default.Cloud,
        setOf(HudRoutes.WEATHER_DETAILS, HudRoutes.HOURLY_FORECAST, HudRoutes.DAILY_FORECAST)
    ),
    TopNavItem(HudRoutes.SYSTEM_MONITOR, "Hệ thống", Icons.Default.Memory, setOf(HudRoutes.SYSTEM_MONITOR)),
    TopNavItem(
        HudRoutes.WIDGET_GALLERY,
        "Widget",
        Icons.Default.Widgets,
        setOf(HudRoutes.WIDGET_GALLERY, HudRoutes.WIDGET_CUSTOMIZE)
    ),
    TopNavItem(
        HudRoutes.SETTINGS,
        "Cài đặt",
        Icons.Default.Settings,
        setOf(HudRoutes.SETTINGS, HudRoutes.LOCATION_MANAGER, HudRoutes.ABOUT)
    )
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HudAppShell(
    viewModel: HudViewModel,
    uiState: HudDashboardUiState
) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: HudRoutes.HOME
    val snackbarHostState = remember { SnackbarHostState() }
    val tokens = LocalHudGlassTokens.current

    LaunchedEffect(
        uiState.statusMessage,
        uiState.statusActionLocationSettings,
        uiState.statusActionAppSettings
    ) {
        val msg = uiState.statusMessage ?: return@LaunchedEffect
        val hasAction = uiState.statusActionLocationSettings || uiState.statusActionAppSettings
        val actionLabel = if (hasAction) "Cài đặt" else null
        val result = snackbarHostState.showSnackbar(message = msg, actionLabel = actionLabel)
        if (result == SnackbarResult.ActionPerformed) {
            when {
                uiState.statusActionLocationSettings -> viewModel.openLocationSettings()
                uiState.statusActionAppSettings -> viewModel.openAppPermissionSettings()
            }
        }
        viewModel.clearStatusMessage()
    }

    fun navigateTopTab(route: String) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    LiquidGlassBackdrop(
        weatherEffect = uiState.hudState.weatherEffect,
        isDay = uiState.hudState.isDay
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val useRail = maxWidth >= 720.dp

            Scaffold(
                modifier = Modifier.fillMaxSize(),
                containerColor = Color.Transparent,
                contentWindowInsets = WindowInsets.safeDrawing,
                snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
                topBar = {
                    TopAppBar(
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = tokens.backdropBase.copy(alpha = 0.88f),
                            titleContentColor = tokens.glassTextPrimary
                        ),
                        title = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Default.Widgets,
                                    contentDescription = null,
                                    tint = tokens.accentCyan,
                                    modifier = Modifier.size(22.dp)
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Column {
                                    Text(
                                        text = "Demons Custom",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = tokens.glassTextPrimary
                                    )
                                    Text(
                                        text = "Đồng hồ • Âm lịch • Thời tiết • Hệ thống",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = tokens.glassTextSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        },
                        actions = {
                            val isDark = uiState.hudState.themeMode == AppThemeMode.DARK
                            IconButton(
                                onClick = {
                                    viewModel.setThemeMode(
                                        if (isDark) AppThemeMode.LIGHT else AppThemeMode.DARK
                                    )
                                },
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("theme_toggle_button")
                            ) {
                                Icon(
                                    imageVector = if (isDark) Icons.Default.LightMode else Icons.Default.DarkMode,
                                    contentDescription = if (isDark) "Chuyển sang chế độ Sáng" else "Chuyển sang chế độ Đen",
                                    tint = tokens.glassTextPrimary
                                )
                            }
                            IconButton(
                                onClick = { viewModel.refreshAll(forceWeather = true) },
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("refresh_button")
                            ) {
                                if (uiState.isRefreshingWeather) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(20.dp),
                                        strokeWidth = 2.dp,
                                        color = tokens.accentCyan
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Default.Refresh,
                                        contentDescription = stringResource(R.string.cd_refresh_data),
                                        tint = tokens.accentCyan
                                    )
                                }
                            }
                        }
                    )
                },
                bottomBar = {
                    if (!useRail) {
                        NavigationBar(
                            containerColor = tokens.backdropBase.copy(alpha = 0.94f)
                        ) {
                            PrimaryNavItems.forEach { item ->
                                val selected = backStackEntry?.destination?.hierarchy?.any { dest ->
                                    dest.route in item.relatedRoutes
                                } == true || currentRoute in item.relatedRoutes
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = { navigateTopTab(item.route) },
                                    icon = { Icon(item.icon, contentDescription = item.label) },
                                    label = { Text(item.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = tokens.accentCyan,
                                        selectedTextColor = tokens.accentCyan,
                                        unselectedIconColor = tokens.glassTextSecondary,
                                        unselectedTextColor = tokens.glassTextSecondary,
                                        indicatorColor = tokens.accentCyan.copy(alpha = 0.12f)
                                    ),
                                    modifier = Modifier.testTag("nav_${item.route}")
                                )
                            }
                        }
                    }
                }
            ) { innerPadding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    if (useRail) {
                        NavigationRail(
                            modifier = Modifier.fillMaxHeight(),
                            containerColor = tokens.backdropBase.copy(alpha = 0.90f)
                        ) {
                            Spacer(modifier = Modifier.weight(0.2f))
                            PrimaryNavItems.forEach { item ->
                                val selected = currentRoute in item.relatedRoutes
                                NavigationRailItem(
                                    selected = selected,
                                    onClick = { navigateTopTab(item.route) },
                                    icon = { Icon(item.icon, contentDescription = item.label) },
                                    label = { Text(item.label) },
                                    colors = NavigationRailItemDefaults.colors(
                                        selectedIconColor = tokens.accentCyan,
                                        selectedTextColor = tokens.accentCyan,
                                        unselectedIconColor = tokens.glassTextSecondary,
                                        unselectedTextColor = tokens.glassTextSecondary,
                                        indicatorColor = tokens.accentCyan.copy(alpha = 0.16f)
                                    ),
                                    modifier = Modifier.testTag("rail_${item.route}")
                                )
                            }
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                        contentAlignment = Alignment.TopCenter
                    ) {
                        NavHost(
                            navController = navController,
                            startDestination = HudRoutes.HOME
                        ) {
                            composable(HudRoutes.HOME) {
                                HudDashboardHomeContent(
                                    uiState = uiState,
                                    onRefreshWeather = viewModel::refreshWeatherData,
                                    onOpenClock = viewModel::openDeviceClock,
                                    onOpenWeatherApp = viewModel::openDeviceWeather,
                                    onAutoRefreshIntervalChange = viewModel::setAutoRefreshInterval,
                                    onSearchQueryChange = viewModel::onSearchQueryChanged,
                                    onSelectCity = viewModel::selectCity,
                                    onEnableGps = viewModel::enableGpsLocation,
                                    onLocationPermissionDenied = viewModel::onLocationPermissionDenied,
                                    onToggle24Hour = viewModel::toggle24Hour,
                                    onToggleFahrenheit = viewModel::toggleFahrenheit,
                                    onSelectWeatherEffect = viewModel::setPreviewWeatherEffect,
                                    onToggleDayNight = viewModel::togglePreviewDayNight,
                                    onThemeModeChange = viewModel::setThemeMode,
                                    onSyncWidget = viewModel::syncWidgetNow,
                                    onPinWidget = viewModel::requestPinWidget,
                                    onNavigateWeatherDetails = { navigateTopTab(HudRoutes.WEATHER_DETAILS) },
                                    onNavigateHourly = { navController.navigate(HudRoutes.HOURLY_FORECAST) },
                                    onNavigateDaily = { navController.navigate(HudRoutes.DAILY_FORECAST) },
                                    onNavigateSystemMonitor = { navigateTopTab(HudRoutes.SYSTEM_MONITOR) },
                                    onNavigateWidgetGallery = { navigateTopTab(HudRoutes.WIDGET_GALLERY) },
                                    onNavigateWidgetCustomizer = { navController.navigate(HudRoutes.WIDGET_CUSTOMIZE) },
                                    onNavigateLocations = { navController.navigate(HudRoutes.LOCATION_MANAGER) },
                                    onNavigateSettings = { navigateTopTab(HudRoutes.SETTINGS) },
                                    onNavigateAbout = { navController.navigate(HudRoutes.ABOUT) }
                                )
                            }

                            composable(HudRoutes.WEATHER_DETAILS) {
                                WeatherDetailsScreen(
                                    hudState = uiState.hudState,
                                    isRefreshing = uiState.isRefreshingWeather,
                                    onRefreshWeather = viewModel::refreshWeatherData,
                                    onOpenHourly = { navController.navigate(HudRoutes.HOURLY_FORECAST) },
                                    onOpenDaily = { navController.navigate(HudRoutes.DAILY_FORECAST) },
                                    onOpenLocations = { navController.navigate(HudRoutes.LOCATION_MANAGER) }
                                )
                            }

                            composable(HudRoutes.HOURLY_FORECAST) {
                                HourlyForecastScreen(
                                    hudState = uiState.hudState,
                                    onBack = { navController.popBackStack() }
                                )
                            }

                            composable(HudRoutes.DAILY_FORECAST) {
                                DailyForecastScreen(
                                    hudState = uiState.hudState,
                                    onBack = { navController.popBackStack() }
                                )
                            }

                            composable(HudRoutes.SYSTEM_MONITOR) {
                                SystemMonitorScreen(
                                    hudState = uiState.hudState,
                                    onRefreshAll = viewModel::syncWidgetNow
                                )
                            }

                            composable(HudRoutes.WIDGET_GALLERY) {
                                WidgetGalleryScreen(
                                    hudState = uiState.hudState,
                                    onPinWidgetStyle = viewModel::requestPinWidgetForStyle,
                                    onOpenCustomizer = { navController.navigate(HudRoutes.WIDGET_CUSTOMIZE) },
                                    onOpenClock = viewModel::openDeviceClock,
                                    onOpenWeatherApp = viewModel::openDeviceWeather
                                )
                            }

                            composable(HudRoutes.WIDGET_CUSTOMIZE) {
                                WidgetCustomizeScreen(
                                    hudState = uiState.hudState,
                                    onUpdateCustomization = viewModel::updateCustomization,
                                    onResetCustomization = viewModel::resetCustomization,
                                    onBack = { navController.popBackStack() }
                                )
                            }

                            composable(HudRoutes.LOCATION_MANAGER) {
                                LocationManagementScreen(
                                    uiState = uiState,
                                    onSearchQueryChange = viewModel::onSearchQueryChanged,
                                    onSelectCity = viewModel::selectCity,
                                    onAddSavedCity = viewModel::addSavedLocation,
                                    onRemoveSavedCity = viewModel::removeSavedLocation,
                                    onEnableGps = viewModel::enableGpsLocation,
                                    onLocationPermissionDenied = viewModel::onLocationPermissionDenied,
                                    onBack = { navController.popBackStack() }
                                )
                            }

                            composable(HudRoutes.SETTINGS) {
                                SettingsScreen(
                                    hudState = uiState.hudState,
                                    githubUpdateRepo = uiState.githubUpdateRepo,
                                    isCheckingAppUpdate = uiState.isCheckingAppUpdate,
                                    appUpdateResult = uiState.appUpdateResult,
                                    isDownloadingAppUpdate = uiState.isDownloadingAppUpdate,
                                    appUpdateDownloadProgress = uiState.appUpdateDownloadProgress,
                                    hasDownloadedUpdateApk = uiState.downloadedUpdateApkPath != null,
                                    honorLauncherGlass = uiState.honorLauncherGlass,
                                    isHonorDevice = uiState.isHonorDevice,
                                    onThemeModeChange = viewModel::setThemeMode,
                                    onToggle24Hour = viewModel::toggle24Hour,
                                    onToggleFahrenheit = viewModel::toggleFahrenheit,
                                    onWindUnitChange = viewModel::setWindSpeedUnit,
                                    onAutoRefreshIntervalChange = viewModel::setAutoRefreshInterval,
                                    onToggleHonorLauncherGlass = viewModel::setHonorLauncherGlass,
                                    onGithubUpdateRepoChange = viewModel::onGithubUpdateRepoChanged,
                                    onCheckAppUpdate = viewModel::checkForAppUpdate,
                                    onDownloadAndInstallUpdate = viewModel::downloadAndInstallAppUpdate,
                                    onInstallDownloadedApk = viewModel::installDownloadedApk,
                                    onOpenUpdateDownload = viewModel::openAppUpdateDownload,
                                    onOpenCustomizer = { navController.navigate(HudRoutes.WIDGET_CUSTOMIZE) },
                                    onOpenLocations = { navController.navigate(HudRoutes.LOCATION_MANAGER) },
                                    onOpenAbout = { navController.navigate(HudRoutes.ABOUT) }
                                )
                            }

                            composable(HudRoutes.ABOUT) {
                                AboutScreen(
                                    onBack = { navController.popBackStack() }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
