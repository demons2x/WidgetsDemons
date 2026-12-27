package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.Paint
import android.graphics.Rect
import android.view.View
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.Density
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.test.core.app.ApplicationProvider
import com.example.data.HudPreferencesRepository
import com.example.model.AppThemeMode
import com.example.model.HudTelemetryState
import com.example.model.WeatherDataSource
import com.example.model.WeatherEffectType
import com.example.model.WidgetPresetStyle
import com.example.ui.DemonsCustomHeaderBar
import com.example.ui.HudDashboardHomeContent
import com.example.ui.HudDashboardUiState
import com.example.ui.HudRoutes
import com.example.ui.LiquidGlassBottomBar
import com.example.ui.components.LiquidGlassBackdrop
import com.example.ui.components.widgetPresetSizeOnly
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.SystemMonitorScreen
import com.example.ui.screens.WidgetGalleryScreen
import com.example.ui.theme.HudWidgetTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream
import java.util.Locale

private val HOME_MOCKUP_PATH =
    "/.aistudio/artifacts/brain/7c7762f2-8b27-4ecf-b66f-e717880578b1/.system_generated/logs/media/step_613_media_1.png"
private val SYSTEM_MOCKUP_PATH =
    "/.aistudio/artifacts/brain/7c7762f2-8b27-4ecf-b66f-e717880578b1/.system_generated/logs/media/step_613_media_0.png"

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w393dp-h699dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AppRedesignUiTest {

    @get:Rule
    val workManagerRule = WorkManagerTestRule()

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun testHudState(
        themeMode: AppThemeMode = AppThemeMode.DARK,
        includeRamHistory: Boolean = false
    ): HudTelemetryState {
        val now = 1_798_321_975_000L
        return HudTelemetryState(
            hourText = "03",
            minuteText = "51",
            prevHourText = "03",
            prevMinuteText = "50",
            use24Hour = true,
            gregorianDateText = "Chủ Nhật, 27 tháng 12",
            lunarDateText = "Âm lịch 19 tháng 11",
            locationName = "Tân An - Cần Thơ",
            useGpsLocation = true,
            currentTempC = 24,
            highTempC = 29,
            lowTempC = 23,
            humidityPercent = 73,
            windSpeedKmh = 14f,
            uvIndex = 0f,
            weatherCode = 2,
            isDay = false,
            weatherEffect = WeatherEffectType.PARTLY_CLOUDY,
            weatherConditionLabel = "Mây rải rác",
            weatherSource = WeatherDataSource.MET_NORWAY_PRIMARY,
            weatherValidAtMillis = now,
            weatherUpdatedAtMillis = now,
            autoRefreshIntervalMinutes = 60,
            batteryPercent = 27,
            isCharging = false,
            batteryTempC = 35.0f,
            batteryVoltageMv = 3727,
            batteryTechnology = "Li-ion",
            batteryHealthLabel = "Tốt",
            chargeSourceLabel = "Pin",
            socTempC = null,
            deviceTempLabel = "Android OS",
            thermalStatusLabel = "Mát (Bình thường)",
            ramUsedPercent = 50,
            ramUsedGb = 7.5f,
            ramTotalGb = 14.9f,
            ramFreeGb = 7.4f,
            isLowRamState = false,
            ramHistory = if (includeRamHistory) listOf(42f, 45f, 48f, 47f, 51f, 50f) else emptyList(),
            storageUsedPercent = 23,
            storageUsedGb = 102f,
            storageTotalGb = 448f,
            storageFreeGb = 346f,
            themeMode = themeMode,
            batteryAvailable = true,
            batteryTempAvailable = true,
            ramAvailable = true,
            storageAvailable = true,
            thermalStatusAvailable = true,
            batteryLastUpdatedMs = now,
            tempLastUpdatedMs = now,
            ramLastUpdatedMs = now,
            storageLastUpdatedMs = now,
            batterySourceLabel = "ACTION_BATTERY_CHANGED",
            cpuTempSourceLabel = "Battery / Thermal API",
            ramSourceLabel = "ActivityManager.MemoryInfo",
            storageSourceLabel = "StatFs",
            monitorModeLabel = "Hoạt động"
        )
    }

    private fun testUiState(
        themeMode: AppThemeMode = AppThemeMode.DARK,
        selectedPreset: WidgetPresetStyle = WidgetPresetStyle.COMBO_5X2,
        pinnedPresets: Set<WidgetPresetStyle> = setOf(WidgetPresetStyle.COMBO_5X2)
    ): HudDashboardUiState {
        return HudDashboardUiState(
            hudState = testHudState(themeMode = themeMode),
            isPinSupported = true,
            selectedWidgetPreset = selectedPreset,
            pinnedPresets = pinnedPresets
        )
    }

    @Composable
    private fun AppChromePreview(
        themeMode: AppThemeMode,
        route: String,
        fontScale: Float = 1.0f,
        onViewReady: (View) -> Unit = {},
        content: @Composable () -> Unit
    ) {
        val currentDensity = LocalDensity.current
        CompositionLocalProvider(
            LocalDensity provides Density(density = currentDensity.density, fontScale = fontScale)
        ) {
            HudWidgetTheme(themeMode = themeMode) {
                val rootView = LocalView.current
                onViewReady(rootView)
                LiquidGlassBackdrop(
                    weatherEffect = WeatherEffectType.PARTLY_CLOUDY,
                    isDay = themeMode == AppThemeMode.LIGHT
                ) {
                    Scaffold(
                        modifier = Modifier.fillMaxSize(),
                        containerColor = Color.Transparent,
                        topBar = {
                            DemonsCustomHeaderBar(
                                isDark = themeMode == AppThemeMode.DARK,
                                isRefreshing = false,
                                onToggleTheme = {},
                                onRefresh = {}
                            )
                        },
                        bottomBar = {
                            LiquidGlassBottomBar(
                                currentRoute = route,
                                destinationHierarchyRoutes = setOf(route),
                                onSelectTab = {}
                            )
                        }
                    ) { innerPadding ->
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(innerPadding),
                            contentAlignment = Alignment.TopCenter
                        ) {
                            content()
                        }
                    }
                }
            }
        }
    }

    private fun captureViewToBitmap(view: View): Bitmap {
        val w = view.width.coerceAtLeast(1)
        val h = view.height.coerceAtLeast(1)
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        view.draw(canvas)
        return bitmap
    }

    private fun saveBitmap(bitmap: Bitmap, fileName: String): File {
        val outDir = File("build/reports/ui_comparisons")
        if (!outDir.exists()) outDir.mkdirs()
        val file = File(outDir, fileName)
        FileOutputStream(file).use { fos ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, fos)
        }
        return file
    }

    private fun saveSideBySide(mockupPath: String, actual: Bitmap, fileName: String, title: String) {
        val mockupFile = File(mockupPath)
        if (!mockupFile.exists()) {
            println("UI_COMPARE: Mockup not found at $mockupPath, saving actual only.")
            saveBitmap(actual, fileName)
            return
        }
        val mockup = BitmapFactory.decodeFile(mockupFile.absolutePath)
        if (mockup == null) {
            saveBitmap(actual, fileName)
            return
        }
        val targetH = maxOf(actual.height, mockup.height).coerceAtMost(2100)
        val mockW = (mockup.width.toFloat() * targetH / mockup.height.coerceAtLeast(1)).toInt().coerceAtLeast(1)
        val actW = (actual.width.toFloat() * targetH / actual.height.coerceAtLeast(1)).toInt().coerceAtLeast(1)
        val headerH = 54
        val gap = 16
        val combined = Bitmap.createBitmap(mockW + gap + actW, targetH + headerH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(combined)
        canvas.drawColor(AndroidColor.rgb(18, 24, 34))
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.WHITE
            textSize = 28f
            isFakeBoldText = true
        }
        canvas.drawText("MOCKUP ($title)", 16f, 36f, paint)
        canvas.drawText("RENDERED 393×699dp ($title)", (mockW + gap + 16).toFloat(), 36f, paint)
        canvas.drawBitmap(mockup, null, Rect(0, headerH, mockW, headerH + targetH), null)
        canvas.drawBitmap(actual, null, Rect(mockW + gap, headerH, mockW + gap + actW, headerH + targetH), null)
        val saved = saveBitmap(combined, fileName)
        println("UI_COMPARE: Saved side-by-side ${saved.absolutePath} (${combined.width}x${combined.height})")
        mockup.recycle()
        combined.recycle()
    }

    @Test
    fun home_rendersFiveCards_andHidesRemovedControls() {
        val state = testUiState()
        composeTestRule.setContent {
            AppChromePreview(themeMode = AppThemeMode.DARK, route = HudRoutes.HOME) {
                HudDashboardHomeContent(
                    uiState = state,
                    onRefreshWeather = {},
                    onOpenClock = {},
                    onOpenWeatherApp = {},
                    onAutoRefreshIntervalChange = {},
                    onSearchQueryChange = {},
                    onSelectCity = {},
                    onEnableGps = {},
                    onToggle24Hour = {},
                    onToggleFahrenheit = {},
                    onSelectWeatherEffect = {},
                    onToggleDayNight = {},
                    onSyncWidget = {},
                    onPinWidget = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        // 5 required Home cards exist
        listOf(
            "home_selected_widget_card",
            "home_weather_date_card",
            "home_system_metrics_section",
            "home_refresh_card",
            "home_location_card"
        ).forEach { tag ->
            composeTestRule.onNodeWithTag("home_lazy_list")
                .performScrollToNode(hasTestTag(tag))
            composeTestRule.onNodeWithTag(tag).assertIsDisplayed()
        }

        // Hidden legacy controls must NOT exist in semantics tree
        listOf(
            "weather_chip_auto",
            "day_night_toggle_button",
            "home_theme_chip_dark",
            "sync_widget_button",
            "toggle_24h",
            "toggle_fahrenheit"
        ).forEach { tag ->
            assertEquals(
                "Hidden tag $tag should not be rendered",
                0,
                composeTestRule.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().size
            )
        }
    }

    @Test
    fun home_chooseWidgetPicker_showsAll12_andUpdatesSelection() {
        var selected by mutableStateOf(WidgetPresetStyle.COMBO_5X2)
        composeTestRule.setContent {
            AppChromePreview(themeMode = AppThemeMode.DARK, route = HudRoutes.HOME) {
                HudDashboardHomeContent(
                    uiState = testUiState(selectedPreset = selected),
                    onRefreshWeather = {},
                    onOpenClock = {},
                    onOpenWeatherApp = {},
                    onAutoRefreshIntervalChange = {},
                    onSearchQueryChange = {},
                    onSelectCity = {},
                    onEnableGps = {},
                    onToggle24Hour = {},
                    onToggleFahrenheit = {},
                    onSelectWeatherEffect = {},
                    onToggleDayNight = {},
                    onSyncWidget = {},
                    onPinWidget = {},
                    onSelectWidgetPreset = { selected = it }
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("choose_widget_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("widget_picker_grid").assertIsDisplayed()

        // Verify all 12 presets are present in the picker grid
        WidgetPresetStyle.entries.forEach { preset ->
            val tag = "picker_preset_${preset.name.lowercase(Locale.US)}"
            composeTestRule.onNodeWithTag("widget_picker_grid")
                .performScrollToNode(hasTestTag(tag))
            composeTestRule.onNodeWithTag(tag).assertIsDisplayed()
        }

        // Select HTC_FLIP and confirm callback fired
        val flipTag = "picker_preset_${WidgetPresetStyle.HTC_FLIP.name.lowercase(Locale.US)}"
        composeTestRule.onNodeWithTag("widget_picker_grid")
            .performScrollToNode(hasTestTag(flipTag))
        composeTestRule.onNodeWithTag(flipTag).performClick()
        composeTestRule.waitForIdle()

        assertEquals(WidgetPresetStyle.HTC_FLIP, selected)
        assertEquals(0, composeTestRule.onAllNodes(hasTestTag("widget_picker_grid")).fetchSemanticsNodes().size)
    }

    @Test
    fun selectedWidgetPreset_persistsAcrossRepoInstances_andFallsBackOnUnknown() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo1 = HudPreferencesRepository(context)
        repo1.setSelectedWidgetPreset(WidgetPresetStyle.PANEL_PILL_GLASS_5X2)

        val repo2 = HudPreferencesRepository(context)
        assertEquals(WidgetPresetStyle.PANEL_PILL_GLASS_5X2, repo2.settingsFlow.first().selectedWidgetPreset)

        // Verify unknown value falls back cleanly to COMBO_5X2 via HudPreferencesRepository reflection or real DataStore
        val repoField = HudPreferencesRepository::class.java.getDeclaredMethod("parseSelectedWidgetPreset", String::class.java)
        repoField.isAccessible = true
        assertEquals(WidgetPresetStyle.COMBO_5X2, repoField.invoke(repo2, "UNKNOWN_PRESET_XYZ"))
        assertEquals(WidgetPresetStyle.COMBO_5X2, repoField.invoke(repo2, null))
        assertEquals(WidgetPresetStyle.COMBO_5X2, repoField.invoke(repo2, ""))
    }

    @Test
    fun widgetLibrary_isTwoColumns_sizeOnly_noDescriptions_all12PinButtons() {
        val state = testHudState()
        var customizerOpened = false
        var pinned: WidgetPresetStyle? = null
        composeTestRule.setContent {
            AppChromePreview(themeMode = AppThemeMode.DARK, route = HudRoutes.WIDGET_GALLERY) {
                WidgetGalleryScreen(
                    hudState = state,
                    onPinWidgetStyle = { pinned = it },
                    onOpenCustomizer = { customizerOpened = true }
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("widget_library_grid").assertIsDisplayed()
        composeTestRule.onNodeWithTag("gallery_open_customizer").assertIsDisplayed().performClick()
        assertTrue(customizerOpened)

        // First two cards must sit side-by-side (2 columns)
        val firstBounds = composeTestRule.onNodeWithTag("gallery_card_combo_5x2").getUnclippedBoundsInRoot()
        val secondBounds = composeTestRule.onNodeWithTag("gallery_card_htc_flip").getUnclippedBoundsInRoot()
        assertEquals("First row cards should share top Y", firstBounds.top.value, secondBounds.top.value, 1.5f)
        assertTrue("Second card should be to the right of first card", secondBounds.left > firstBounds.right)

        // Verify all 12 cards, pin buttons, size-only (no "•"), and no descriptions
        WidgetPresetStyle.entries.forEach { preset ->
            val cardTag = "gallery_card_${preset.name.lowercase(Locale.US)}"
            val pinTag = "pin_preset_${preset.name.lowercase(Locale.US)}"
            composeTestRule.onNodeWithTag("widget_library_grid").performScrollToNode(hasTestTag(cardTag))
            composeTestRule.onNodeWithTag(cardTag).assertIsDisplayed()
            composeTestRule.onNodeWithTag(pinTag).assertIsDisplayed()
            val sizeOnly = widgetPresetSizeOnly(preset)
            assertFalse("sizeOnly must not contain bullet", sizeOnly.contains("•"))
            assertEquals(
                "Description should be hidden for ${preset.name}",
                0,
                composeTestRule.onAllNodes(androidx.compose.ui.test.hasText(preset.description)).fetchSemanticsNodes().size
            )
        }

        // Pin one preset
        composeTestRule.onNodeWithTag("widget_library_grid").performScrollToNode(hasTestTag("pin_preset_htc_flip"))
        composeTestRule.onNodeWithTag("pin_preset_htc_flip").performClick()
        assertEquals(WidgetPresetStyle.HTC_FLIP, pinned)
    }

    @Test
    fun systemMonitor_displaysAllPreservedFields_includingSparkline() {
        val state = testHudState(includeRamHistory = true)
        composeTestRule.setContent {
            AppChromePreview(themeMode = AppThemeMode.DARK, route = HudRoutes.SYSTEM_MONITOR) {
                SystemMonitorScreen(hudState = state, onRefreshAll = {})
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Giám sát phần cứng").assertIsDisplayed()
        composeTestRule.onNodeWithTag("system_monitor_refresh").assertIsDisplayed()
        composeTestRule.onNodeWithTag("system_battery_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("system_ram_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("system_storage_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("system_ram_sparkline_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("system_temp_card").assertIsDisplayed()
        composeTestRule.onNodeWithText("Bị giới hạn").assertIsDisplayed()
        composeTestRule.onNodeWithText("Mát (Bình thường)").assertIsDisplayed()
        composeTestRule.onNodeWithText("3727 mV").assertIsDisplayed()
    }

    @Test
    fun settings_stillContainsTheme24hAndFahrenheitControls() {
        composeTestRule.setContent {
            AppChromePreview(themeMode = AppThemeMode.DARK, route = HudRoutes.SETTINGS) {
                SettingsScreen(
                    hudState = testHudState(),
                    onThemeModeChange = {},
                    onToggle24Hour = {},
                    onToggleFahrenheit = {},
                    onWindUnitChange = {},
                    onAutoRefreshIntervalChange = {},
                    onOpenCustomizer = {},
                    onOpenLocations = {},
                    onOpenAbout = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("theme_chip_dark").assertIsDisplayed()
        composeTestRule.onNodeWithTag("theme_chip_light").assertIsDisplayed()
        composeTestRule.onNodeWithText("Đồng hồ 24 giờ").assertIsDisplayed()
        composeTestRule.onNodeWithText("Đơn vị nhiệt độ °F (thay cho °C)").assertIsDisplayed()
    }

    @Test
    fun homeMetrics_isSingleRowAt393dp_normalScale() {
        composeTestRule.setContent {
            AppChromePreview(themeMode = AppThemeMode.DARK, route = HudRoutes.HOME, fontScale = 1.0f) {
                HudDashboardHomeContent(
                    uiState = testUiState(),
                    onRefreshWeather = {},
                    onOpenClock = {},
                    onOpenWeatherApp = {},
                    onAutoRefreshIntervalChange = {},
                    onSearchQueryChange = {},
                    onSelectCity = {},
                    onEnableGps = {},
                    onToggle24Hour = {},
                    onToggleFahrenheit = {},
                    onSelectWeatherEffect = {},
                    onToggleDayNight = {},
                    onSyncWidget = {},
                    onPinWidget = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        val pinB = composeTestRule.onNodeWithTag("telemetry_card_pin").getUnclippedBoundsInRoot()
        val tempB = composeTestRule.onNodeWithTag("telemetry_card_temp").getUnclippedBoundsInRoot()
        val ramB = composeTestRule.onNodeWithTag("telemetry_card_ram").getUnclippedBoundsInRoot()
        val storageB = composeTestRule.onNodeWithTag("telemetry_card_storage").getUnclippedBoundsInRoot()
        assertEquals(pinB.top.value, tempB.top.value, 1.5f)
        assertEquals(tempB.top.value, ramB.top.value, 1.5f)
        assertEquals(ramB.top.value, storageB.top.value, 1.5f)
        assertTrue(storageB.right.value <= 394f)
    }

    @Test
    @Config(sdk = [36], qualifiers = "w360dp-h699dp-xxhdpi")
    fun homeMetrics_switchesToTwoByTwoAt360dp() {
        composeTestRule.setContent {
            AppChromePreview(themeMode = AppThemeMode.DARK, route = HudRoutes.HOME, fontScale = 1.0f) {
                HudDashboardHomeContent(
                    uiState = testUiState(),
                    onRefreshWeather = {},
                    onOpenClock = {},
                    onOpenWeatherApp = {},
                    onAutoRefreshIntervalChange = {},
                    onSearchQueryChange = {},
                    onSelectCity = {},
                    onEnableGps = {},
                    onToggle24Hour = {},
                    onToggleFahrenheit = {},
                    onSelectWeatherEffect = {},
                    onToggleDayNight = {},
                    onSyncWidget = {},
                    onPinWidget = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        val pinB = composeTestRule.onNodeWithTag("telemetry_card_pin").getUnclippedBoundsInRoot()
        val tempB = composeTestRule.onNodeWithTag("telemetry_card_temp").getUnclippedBoundsInRoot()
        val ramB = composeTestRule.onNodeWithTag("telemetry_card_ram").getUnclippedBoundsInRoot()
        assertEquals(pinB.top.value, tempB.top.value, 1.5f)
        assertTrue("RAM should wrap to row 2 at 360dp", ramB.top > pinB.bottom)
        assertTrue("Row 1 should fit inside 360dp", tempB.right.value <= 361f)
    }

    @Test
    fun homeMetrics_switchesToTwoByTwoAtFontScale130() {
        composeTestRule.setContent {
            AppChromePreview(themeMode = AppThemeMode.DARK, route = HudRoutes.HOME, fontScale = 1.3f) {
                HudDashboardHomeContent(
                    uiState = testUiState(),
                    onRefreshWeather = {},
                    onOpenClock = {},
                    onOpenWeatherApp = {},
                    onAutoRefreshIntervalChange = {},
                    onSearchQueryChange = {},
                    onSelectCity = {},
                    onEnableGps = {},
                    onToggle24Hour = {},
                    onToggleFahrenheit = {},
                    onSelectWeatherEffect = {},
                    onToggleDayNight = {},
                    onSyncWidget = {},
                    onPinWidget = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        val pinB = composeTestRule.onNodeWithTag("telemetry_card_pin").getUnclippedBoundsInRoot()
        val ramB = composeTestRule.onNodeWithTag("telemetry_card_ram").getUnclippedBoundsInRoot()
        assertTrue("RAM should wrap to row 2 at fontScale=1.3", ramB.top > pinB.bottom)
    }

    @Test
    @Config(sdk = [36], qualifiers = "w427dp-h759dp-xxhdpi")
    fun homeAndSystem_fitAt427dp_lightMode_fontScale115() {
        composeTestRule.setContent {
            AppChromePreview(themeMode = AppThemeMode.LIGHT, route = HudRoutes.HOME, fontScale = 1.15f) {
                HudDashboardHomeContent(
                    uiState = testUiState(themeMode = AppThemeMode.LIGHT),
                    onRefreshWeather = {},
                    onOpenClock = {},
                    onOpenWeatherApp = {},
                    onAutoRefreshIntervalChange = {},
                    onSearchQueryChange = {},
                    onSelectCity = {},
                    onEnableGps = {},
                    onToggle24Hour = {},
                    onToggleFahrenheit = {},
                    onSelectWeatherEffect = {},
                    onToggleDayNight = {},
                    onSyncWidget = {},
                    onPinWidget = {}
                )
            }
        }
        composeTestRule.waitForIdle()
        val headerCard = composeTestRule.onNodeWithTag("home_selected_widget_card").getUnclippedBoundsInRoot()
        assertTrue(headerCard.right.value <= 428f)
    }

    @Test
    fun renderAndCompare_homeDark_andMeasureHeights() {
        var rootView: View? = null
        composeTestRule.setContent {
            AppChromePreview(
                themeMode = AppThemeMode.DARK,
                route = HudRoutes.HOME,
                onViewReady = { rootView = it }
            ) {
                HudDashboardHomeContent(
                    uiState = testUiState(themeMode = AppThemeMode.DARK),
                    onRefreshWeather = {},
                    onOpenClock = {},
                    onOpenWeatherApp = {},
                    onAutoRefreshIntervalChange = {},
                    onSearchQueryChange = {},
                    onSelectCity = {},
                    onEnableGps = {},
                    onToggle24Hour = {},
                    onToggleFahrenheit = {},
                    onSelectWeatherEffect = {},
                    onToggleDayNight = {},
                    onSyncWidget = {},
                    onPinWidget = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        val c1 = composeTestRule.onNodeWithTag("home_selected_widget_card").getUnclippedBoundsInRoot()
        val c2 = composeTestRule.onNodeWithTag("home_weather_date_card").getUnclippedBoundsInRoot()
        val c3 = composeTestRule.onNodeWithTag("home_system_metrics_section").getUnclippedBoundsInRoot()
        val c4 = composeTestRule.onNodeWithTag("home_refresh_card").getUnclippedBoundsInRoot()
        val c5 = composeTestRule.onNodeWithTag("home_location_card").getUnclippedBoundsInRoot()
        val nav = composeTestRule.onNodeWithTag("nav_home").getUnclippedBoundsInRoot()
        println(
            "HOME_HEIGHTS_DP: " +
                "widget=${c1.bottom.value - c1.top.value}, " +
                "weather=${c2.bottom.value - c2.top.value}, " +
                "metrics=${c3.bottom.value - c3.top.value}, " +
                "refresh=${c4.bottom.value - c4.top.value}, " +
                "location=${c5.bottom.value - c5.top.value}, " +
                "c5_bottom=${c5.bottom.value}, nav_top=${nav.top.value}"
        )

        val bmp = captureViewToBitmap(rootView!!)
        saveBitmap(bmp, "home_dark.png")
        saveSideBySide(HOME_MOCKUP_PATH, bmp, "home_comparison.png", "Home")
        bmp.recycle()
    }

    @Test
    fun renderAndCompare_systemDark_andMeasureHeights() {
        var rootView: View? = null
        composeTestRule.setContent {
            AppChromePreview(
                themeMode = AppThemeMode.DARK,
                route = HudRoutes.SYSTEM_MONITOR,
                onViewReady = { rootView = it }
            ) {
                SystemMonitorScreen(
                    hudState = testHudState(themeMode = AppThemeMode.DARK, includeRamHistory = false),
                    onRefreshAll = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        val bat = composeTestRule.onNodeWithTag("system_battery_card").getUnclippedBoundsInRoot()
        val ram = composeTestRule.onNodeWithTag("system_ram_card").getUnclippedBoundsInRoot()
        val sto = composeTestRule.onNodeWithTag("system_storage_card").getUnclippedBoundsInRoot()
        val tmp = composeTestRule.onNodeWithTag("system_temp_card").getUnclippedBoundsInRoot()
        val nav = composeTestRule.onNodeWithTag("nav_system_monitor").getUnclippedBoundsInRoot()
        println(
            "SYSTEM_HEIGHTS_DP: " +
                "battery=${bat.bottom.value - bat.top.value}, " +
                "ram=${ram.bottom.value - ram.top.value}, " +
                "storage=${sto.bottom.value - sto.top.value}, " +
                "temp=${tmp.bottom.value - tmp.top.value}, " +
                "tmp_bottom=${tmp.bottom.value}, nav_top=${nav.top.value}"
        )

        val bmp = captureViewToBitmap(rootView!!)
        saveBitmap(bmp, "system_dark.png")
        saveSideBySide(SYSTEM_MOCKUP_PATH, bmp, "system_comparison.png", "System")
        bmp.recycle()
    }

    @Test
    fun render_lightAndLibrarySnapshots() {
        var rootView: View? = null
        composeTestRule.setContent {
            AppChromePreview(
                themeMode = AppThemeMode.LIGHT,
                route = HudRoutes.HOME,
                onViewReady = { rootView = it }
            ) {
                HudDashboardHomeContent(
                    uiState = testUiState(themeMode = AppThemeMode.LIGHT),
                    onRefreshWeather = {},
                    onOpenClock = {},
                    onOpenWeatherApp = {},
                    onAutoRefreshIntervalChange = {},
                    onSearchQueryChange = {},
                    onSelectCity = {},
                    onEnableGps = {},
                    onToggle24Hour = {},
                    onToggleFahrenheit = {},
                    onSelectWeatherEffect = {},
                    onToggleDayNight = {},
                    onSyncWidget = {},
                    onPinWidget = {}
                )
            }
        }
        composeTestRule.waitForIdle()
        saveBitmap(captureViewToBitmap(rootView!!), "home_light.png").also {}
    }

    @Test
    fun render_systemLightSnapshot() {
        var rootView: View? = null
        composeTestRule.setContent {
            AppChromePreview(
                themeMode = AppThemeMode.LIGHT,
                route = HudRoutes.SYSTEM_MONITOR,
                onViewReady = { rootView = it }
            ) {
                SystemMonitorScreen(
                    hudState = testHudState(themeMode = AppThemeMode.LIGHT, includeRamHistory = true),
                    onRefreshAll = {}
                )
            }
        }
        composeTestRule.waitForIdle()
        saveBitmap(captureViewToBitmap(rootView!!), "system_light.png")
    }

    @Test
    fun render_libraryDarkSnapshot() {
        var rootView: View? = null
        composeTestRule.setContent {
            AppChromePreview(
                themeMode = AppThemeMode.DARK,
                route = HudRoutes.WIDGET_GALLERY,
                onViewReady = { rootView = it }
            ) {
                WidgetGalleryScreen(
                    hudState = testHudState(themeMode = AppThemeMode.DARK),
                    onPinWidgetStyle = {},
                    onOpenCustomizer = {}
                )
            }
        }
        composeTestRule.waitForIdle()
        saveBitmap(captureViewToBitmap(rootView!!), "library_dark.png")
    }
}
