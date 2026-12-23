package com.example.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.R
import com.example.model.AppThemeMode
import com.example.ui.components.GlassCircleIconButton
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

@Immutable
private data class BottomNavTab(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val relatedRoutes: Set<String>
)

private val PrimaryBottomTabs = listOf(
    BottomNavTab(
        route = HudRoutes.HOME,
        label = "Trang chủ",
        selectedIcon = Icons.Filled.Home,
        unselectedIcon = Icons.Outlined.Home,
        relatedRoutes = setOf(HudRoutes.HOME)
    ),
    BottomNavTab(
        route = HudRoutes.WEATHER_DETAILS,
        label = "Thời tiết",
        selectedIcon = Icons.Filled.Cloud,
        unselectedIcon = Icons.Outlined.Cloud,
        relatedRoutes = setOf(HudRoutes.WEATHER_DETAILS, HudRoutes.HOURLY_FORECAST, HudRoutes.DAILY_FORECAST)
    ),
    BottomNavTab(
        route = HudRoutes.SYSTEM_MONITOR,
        label = "Hệ thống",
        selectedIcon = Icons.Filled.Memory,
        unselectedIcon = Icons.Outlined.Memory,
        relatedRoutes = setOf(HudRoutes.SYSTEM_MONITOR)
    ),
    BottomNavTab(
        route = HudRoutes.WIDGET_GALLERY,
        label = "Widget",
        selectedIcon = Icons.Filled.GridView,
        unselectedIcon = Icons.Outlined.GridView,
        relatedRoutes = setOf(HudRoutes.WIDGET_GALLERY, HudRoutes.WIDGET_CUSTOMIZE)
    ),
    BottomNavTab(
        route = HudRoutes.SETTINGS,
        label = "Cài đặt",
        selectedIcon = Icons.Filled.Settings,
        unselectedIcon = Icons.Outlined.Settings,
        relatedRoutes = setOf(HudRoutes.SETTINGS, HudRoutes.LOCATION_MANAGER, HudRoutes.ABOUT)
    )
)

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
                    DemonsCustomHeaderBar(
                        isDark = uiState.hudState.themeMode == AppThemeMode.DARK,
                        isRefreshing = uiState.isRefreshingWeather,
                        onToggleTheme = {
                            val isDark = uiState.hudState.themeMode == AppThemeMode.DARK
                            viewModel.setThemeMode(
                                if (isDark) AppThemeMode.LIGHT else AppThemeMode.DARK
                            )
                        },
                        onRefresh = { viewModel.refreshAll(forceWeather = true) }
                    )
                },
                bottomBar = {
                    if (!useRail) {
                        LiquidGlassBottomBar(
                            currentRoute = currentRoute,
                            destinationHierarchyRoutes = backStackEntry?.destination?.hierarchy
                                ?.mapNotNull { it.route }
                                ?.toSet()
                                .orEmpty(),
                            onSelectTab = ::navigateTopTab
                        )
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
                            containerColor = tokens.navBarContainer
                        ) {
                            Spacer(modifier = Modifier.weight(0.2f))
                            PrimaryBottomTabs.forEach { tab ->
                                val selected = currentRoute in tab.relatedRoutes
                                NavigationRailItem(
                                    selected = selected,
                                    onClick = { navigateTopTab(tab.route) },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                            contentDescription = tab.label
                                        )
                                    },
                                    label = { Text(tab.label) },
                                    colors = NavigationRailItemDefaults.colors(
                                        selectedIconColor = tokens.accentCyan,
                                        selectedTextColor = tokens.accentCyan,
                                        unselectedIconColor = tokens.glassTextSecondary,
                                        unselectedTextColor = tokens.glassTextSecondary,
                                        indicatorColor = tokens.accentCyan.copy(alpha = 0.22f)
                                    ),
                                    modifier = Modifier.testTag("rail_${tab.route}")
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
                            startDestination = HudRoutes.HOME,
                            enterTransition = { fadeIn(tween(180)) },
                            exitTransition = { fadeOut(tween(140)) }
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
                                    onUpdateWidgetCornerRadius = viewModel::updateWidgetCornerRadius,
                                    onResetWidgetCornerRadius = viewModel::resetWidgetCornerRadius,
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
                                    weatherApiKeyStatus = uiState.weatherApiKeyStatus,
                                    weatherApiKeyMasked = uiState.weatherApiKeyMasked,
                                    weatherApiKeyStatusMessage = uiState.weatherApiKeyStatusMessage,
                                    isTestingWeatherApiKey = uiState.isTestingWeatherApiKey,
                                    onSaveWeatherApiKey = viewModel::saveWeatherApiKey,
                                    onTestWeatherApiKey = viewModel::testWeatherApiKey,
                                    onClearWeatherApiKey = viewModel::clearWeatherApiKey,
                                    onThemeModeChange = viewModel::setThemeMode,
                                    onToggle24Hour = viewModel::toggle24Hour,
                                    onToggleFahrenheit = viewModel::toggleFahrenheit,
                                    onWindUnitChange = viewModel::setWindSpeedUnit,
                                    onAutoRefreshIntervalChange = viewModel::setAutoRefreshInterval,
                                    onToggleHonorLauncherGlass = viewModel::setHonorLauncherGlass,
                                    onUpdateCustomization = viewModel::updateCustomization,
                                    onUpdateWidgetCornerRadius = viewModel::updateWidgetCornerRadius,
                                    onResetWidgetCornerRadius = viewModel::resetWidgetCornerRadius,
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

@Composable
private fun DemonsCustomHeaderBar(
    isDark: Boolean,
    isRefreshing: Boolean,
    onToggleTheme: () -> Unit,
    onRefresh: () -> Unit
) {
    val tokens = LocalHudGlassTokens.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(start = 18.dp, end = 14.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.weight(1f)
        ) {
            Icon(
                imageVector = Icons.Filled.GridView,
                contentDescription = null,
                tint = tokens.accentCyan,
                modifier = Modifier.size(28.dp)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column {
                Text(
                    text = "Demons Custom",
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    color = tokens.glassTextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "Đồng hồ • Âm lịch • Thời tiết • Hệ thống",
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium
                    ),
                    color = tokens.accentCyan,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            GlassCircleIconButton(
                onClick = onToggleTheme,
                accentTint = if (isDark) tokens.accentCyan else tokens.accentAmber,
                modifier = Modifier.testTag("theme_toggle_button")
            ) {
                Icon(
                    imageVector = if (isDark) Icons.Filled.WbSunny else Icons.Filled.DarkMode,
                    contentDescription = if (isDark) "Chuyển sang chế độ Sáng" else "Chuyển sang chế độ Đen",
                    tint = if (isDark) tokens.accentCyan else tokens.glassTextPrimary,
                    modifier = Modifier.size(20.dp)
                )
            }
            GlassCircleIconButton(
                onClick = onRefresh,
                accentTint = Color.White,
                modifier = Modifier.testTag("refresh_button")
            ) {
                if (isRefreshing) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = tokens.accentCyan
                    )
                } else {
                    Icon(
                        imageVector = Icons.Filled.Refresh,
                        contentDescription = stringResource(R.string.cd_refresh_data),
                        tint = tokens.glassTextPrimary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun LiquidGlassBottomBar(
    currentRoute: String,
    destinationHierarchyRoutes: Set<String>,
    onSelectTab: (String) -> Unit
) {
    val tokens = LocalHudGlassTokens.current
    val topLineColor = if (tokens.isDark) Color.White.copy(alpha = 0.14f) else Color(0x220B192C)
    val barTop = if (tokens.isDark) Color(0xD90A1728) else Color(0xEBF4F8FD)
    val barBottom = if (tokens.isDark) Color(0xF5050C17) else Color(0xF5EBF3FA)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .drawWithCache {
                val bgBrush = Brush.verticalGradient(colors = listOf(barTop, barBottom))
                val lineBrush = Brush.horizontalGradient(
                    colors = listOf(
                        Color.Transparent,
                        topLineColor,
                        topLineColor,
                        Color.Transparent
                    )
                )
                onDrawBehind {
                    drawRect(brush = bgBrush)
                    drawLine(
                        brush = lineBrush,
                        start = Offset.Zero,
                        end = Offset(size.width, 0f),
                        strokeWidth = 1.dp.toPx()
                    )
                }
            }
            .navigationBarsPadding()
            .padding(horizontal = 6.dp, vertical = 8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            PrimaryBottomTabs.forEach { tab ->
                val selected = tab.relatedRoutes.any { it in destinationHierarchyRoutes } ||
                    currentRoute in tab.relatedRoutes
                val contentTint by animateColorAsState(
                    targetValue = if (selected) tokens.accentCyan else tokens.glassTextSecondary,
                    animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing),
                    label = "tab_tint_${tab.route}"
                )
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(16.dp))
                        .clickable(
                            role = Role.Tab,
                            interactionSource = remember { MutableInteractionSource() },
                            indication = ripple(bounded = false, color = tokens.accentCyan.copy(alpha = 0.25f)),
                            onClick = { onSelectTab(tab.route) }
                        )
                        .padding(vertical = 2.dp)
                        .testTag("nav_${tab.route}"),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Box(
                        modifier = Modifier
                            .width(56.dp)
                            .height(34.dp)
                            .clip(RoundedCornerShape(17.dp))
                            .drawWithCache {
                                val cr = CornerRadius(size.height * 0.5f, size.height * 0.5f)
                                val strokePx = 1.dp.toPx()
                                val inset = strokePx * 0.5f
                                val fill = Brush.verticalGradient(
                                    colors = listOf(
                                        tokens.accentCyan.copy(alpha = if (tokens.isDark) 0.34f else 0.20f),
                                        tokens.accentBlue.copy(alpha = if (tokens.isDark) 0.16f else 0.10f)
                                    )
                                )
                                val rim = Brush.verticalGradient(
                                    colors = listOf(
                                        tokens.accentCyan.copy(alpha = 0.90f),
                                        tokens.accentCyan.copy(alpha = 0.36f)
                                    )
                                )
                                onDrawBehind {
                                    if (selected) {
                                        drawRoundRect(brush = fill, cornerRadius = cr)
                                        drawRoundRect(
                                            brush = rim,
                                            topLeft = Offset(inset, inset),
                                            size = Size(
                                                (size.width - strokePx).coerceAtLeast(1f),
                                                (size.height - strokePx).coerceAtLeast(1f)
                                            ),
                                            cornerRadius = CornerRadius(
                                                (size.height * 0.5f - inset).coerceAtLeast(0f),
                                                (size.height * 0.5f - inset).coerceAtLeast(0f)
                                            ),
                                            style = Stroke(width = strokePx)
                                        )
                                    }
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                            contentDescription = tab.label,
                            tint = contentTint,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(3.dp))
                    Text(
                        text = tab.label,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 11.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                        ),
                        color = contentTint,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}
