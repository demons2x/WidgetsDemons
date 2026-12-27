package com.example.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.AddToHomeScreen
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.RoundedCorner
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.model.ClockStyle
import com.example.model.HudTelemetryState
import com.example.model.WidgetCornerRadius
import com.example.model.WidgetCustomizationConfig
import com.example.model.WidgetPresetStyle
import com.example.ui.components.GlassCircleIconButton
import com.example.ui.components.GlassPillChip
import com.example.ui.components.GlassPrimaryButton
import com.example.ui.components.GlassSecondaryButton
import com.example.ui.components.LiquidGlassSurfaceCard
import com.example.ui.components.WidgetPresetLiveCanvas
import com.example.ui.components.widgetPresetAspectRatio
import com.example.ui.components.widgetPresetSizeOnly
import com.example.ui.theme.HudCornerRadius
import com.example.ui.theme.LocalHudGlassTokens
import com.example.weather.HtcWeatherAssets
import com.example.widget.HudFonts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

@Composable
fun WidgetGalleryScreen(
    hudState: HudTelemetryState,
    onPinWidgetStyle: (WidgetPresetStyle) -> Unit,
    onOpenCustomizer: () -> Unit,
    onOpenClock: () -> Unit = {},
    onOpenWeatherApp: () -> Unit = {}
) {
    val tokens = LocalHudGlassTokens.current
    val context = LocalContext.current
    val fonts by produceState(initialValue = HudFonts.fallback(), key1 = context) {
        value = HudFonts.loadAsync(context)
    }
    LaunchedEffect(
        hudState.weatherEffect,
        hudState.weatherCode,
        hudState.isDay,
        hudState.customization.showWeatherSection
    ) {
        if (!hudState.customization.showWeatherSection) return@LaunchedEffect
        withContext(Dispatchers.IO) {
            HtcWeatherAssets.preloadForEffect(
                context = context,
                effect = hudState.weatherEffect,
                isDay = hudState.isDay,
                wmoCode = hudState.weatherCode
            )
        }
    }

    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        modifier = Modifier
            .fillMaxSize()
            .widthIn(max = 860.dp)
            .testTag("widget_library_grid"),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item(key = "library_header", span = { GridItemSpan(maxLineSpan) }) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                    Text(
                        text = "Thư viện Widget",
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        color = tokens.glassTextPrimary
                    )
                    Text(
                        text = "${WidgetPresetStyle.entries.size} kiểu Liquid Glass & HTC có thể ghim",
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 10.sp),
                        color = tokens.glassTextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                GlassSecondaryButton(
                    onClick = onOpenCustomizer,
                    minHeight = 28.dp,
                    cornerRadius = HudCornerRadius,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                    modifier = Modifier
                        .height(28.dp)
                        .testTag("gallery_open_customizer")
                ) {
                    Icon(Icons.Default.Tune, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Tùy chỉnh", fontSize = 10.5.sp, maxLines = 1)
                }
            }
        }

        items(items = WidgetPresetStyle.entries, key = { it.name }) { preset ->
            LiquidGlassSurfaceCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("gallery_card_${preset.name.lowercase()}"),
                cornerRadius = HudCornerRadius,
                accentColor = tokens.accentCyan,
                contentPadding = 8.dp
            ) {
                // Name (max 2 lines, consistent height so row heights match)
                Text(
                    text = preset.displayName,
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold,
                        lineHeight = 14.sp
                    ),
                    color = tokens.glassTextPrimary,
                    minLines = 2,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = widgetPresetSizeOnly(preset),
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 10.sp,
                        lineHeight = 12.sp
                    ),
                    color = tokens.accentCyan,
                    maxLines = 1
                )
                Spacer(modifier = Modifier.height(6.dp))
                // Equal-height preview slot preserving each preset's real aspect ratio
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(2.48f),
                    contentAlignment = Alignment.Center
                ) {
                    WidgetPresetLiveCanvas(
                        state = hudState,
                        preset = preset,
                        fonts = fonts,
                        onTapClock = onOpenClock,
                        onTapWeather = onOpenWeatherApp,
                        minuteGranularThrottle = true,
                        modifier = Modifier.aspectRatio(
                            ratio = widgetPresetAspectRatio(preset),
                            matchHeightConstraintsFirst = true
                        )
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                GlassPrimaryButton(
                    onClick = { onPinWidgetStyle(preset) },
                    minHeight = 28.dp,
                    cornerRadius = HudCornerRadius,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(28.dp)
                        .testTag("pin_preset_${preset.name.lowercase()}")
                ) {
                    Icon(
                        Icons.AutoMirrored.Filled.AddToHomeScreen,
                        contentDescription = null,
                        modifier = Modifier.size(13.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Ghim", fontSize = 10.5.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                }
            }
        }
    }
}

@Composable
fun WidgetCustomizeScreen(
    hudState: HudTelemetryState,
    onUpdateCustomization: (WidgetCustomizationConfig) -> Unit,
    onUpdateWidgetCornerRadius: (Int, Boolean) -> Unit = { dp, _ ->
        onUpdateCustomization(hudState.customization.copy(widgetCornerRadiusDp = dp))
    },
    onResetWidgetCornerRadius: () -> Unit = {
        onUpdateCustomization(hudState.customization.copy(widgetCornerRadiusDp = WidgetCornerRadius.DEFAULT_DP))
    },
    onResetCustomization: () -> Unit,
    onBack: () -> Unit
) {
    val tokens = LocalHudGlassTokens.current
    val context = LocalContext.current
    val fonts by produceState(initialValue = HudFonts.fallback(), key1 = context) {
        value = HudFonts.loadAsync(context)
    }
    LaunchedEffect(
        hudState.weatherEffect,
        hudState.weatherCode,
        hudState.isDay,
        hudState.customization.showWeatherSection
    ) {
        if (!hudState.customization.showWeatherSection) return@LaunchedEffect
        withContext(Dispatchers.IO) {
            HtcWeatherAssets.preloadForEffect(
                context = context,
                effect = hudState.weatherEffect,
                isDay = hudState.isDay,
                wmoCode = hudState.weatherCode
            )
        }
    }
    var previewPreset by remember { mutableStateOf(WidgetPresetStyle.COMBO_5X2) }
    val cfg = hudState.customization
    var previewCornerDp by remember(cfg.widgetCornerRadiusDp) {
        mutableIntStateOf(WidgetCornerRadius.clampDp(cfg.widgetCornerRadiusDp))
    }
    val previewHudState = remember(hudState, previewCornerDp) {
        if (previewCornerDp == cfg.widgetCornerRadiusDp) {
            hudState
        } else {
            hudState.copy(customization = cfg.copy(widgetCornerRadiusDp = previewCornerDp))
        }
    }

    val accentSwatches = remember {
        listOf(
            0xFF00E5FF.toInt(),
            0xFF4ADE80.toInt(),
            0xFFB967FF.toInt(),
            0xFFFF8A65.toInt(),
            0xFF38BDF8.toInt(),
            0xFFFACC15.toInt()
        )
    }
    val bgSwatches = remember {
        listOf(
            0xFF0A1220.toInt(),
            0xFF0E1B34.toInt(),
            0xFF1A1033.toInt(),
            0xFF092226.toInt(),
            0xFF24131E.toInt()
        )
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
            title = "Tùy chỉnh Widget",
            subtitle = "Áp dụng trực tiếp cho widget màn hình chính",
            onBack = onBack
        )

        // Live Preview Switcher
        LiquidGlassSurfaceCard(cornerRadius = HudCornerRadius, accentColor = tokens.accentCyan) {
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                WidgetPresetStyle.entries.forEach { preset ->
                    GlassPillChip(
                        selected = previewPreset == preset,
                        onClick = { previewPreset = preset },
                        selectedAccent = tokens.accentCyan,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Text(preset.displayName, style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
            WidgetPresetLiveCanvas(
                state = previewHudState,
                preset = previewPreset,
                fonts = fonts,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(
                        if (previewPreset == WidgetPresetStyle.COMBO_5X2 ||
                            previewPreset == WidgetPresetStyle.HEX_GLASS_5X2 ||
                            previewPreset == WidgetPresetStyle.CAPSULE_GLASS_5X2 ||
                            previewPreset == WidgetPresetStyle.SPLIT_GLASS_5X2 ||
                            previewPreset == WidgetPresetStyle.S_CURVE_GLASS_5X2 ||
                            previewPreset == WidgetPresetStyle.RING_GRID_GLASS_5X2 ||
                            previewPreset == WidgetPresetStyle.BEVEL_GLASS_5X2 ||
                            previewPreset == WidgetPresetStyle.CIRCUIT_ARCH_GLASS_5X2 ||
                            previewPreset == WidgetPresetStyle.TRIPLE_ORB_GLASS_5X2 ||
                            previewPreset == WidgetPresetStyle.BENTO_GLASS_5X2 ||
                            previewPreset == WidgetPresetStyle.PANEL_PILL_GLASS_5X2
                        ) {
                            2.48f
                        } else {
                            2.08f
                        }
                    )
            )
        }

        // Clock Style Selection
        LiquidGlassSurfaceCard(cornerRadius = HudCornerRadius, accentColor = tokens.accentCyan) {
            Text(
                text = "Kiểu đồng hồ",
                style = MaterialTheme.typography.titleMedium,
                color = tokens.glassTextPrimary,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ClockStyle.entries.forEach { style ->
                    GlassPillChip(
                        selected = cfg.clockStyle == style,
                        onClick = { onUpdateCustomization(cfg.copy(clockStyle = style)) },
                        selectedAccent = tokens.accentIndigo,
                        useSolidSelectedFill = true,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 9.dp)
                    ) {
                        Text(style.displayName)
                    }
                }
            }
        }

        // Colors & Glass Sliders
        LiquidGlassSurfaceCard(cornerRadius = HudCornerRadius, accentColor = tokens.accentPurple) {
            Text(
                text = "Màu nhấn & Màu nền kính",
                style = MaterialTheme.typography.titleMedium,
                color = tokens.glassTextPrimary,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text("Màu nhấn Neon", style = MaterialTheme.typography.labelMedium, color = tokens.glassTextSecondary)
            Spacer(modifier = Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                accentSwatches.forEach { argb ->
                    val selected = cfg.accentColorArgb == argb
                    Box(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(Color(argb))
                            .border(
                                width = if (selected) 3.dp else 1.dp,
                                color = if (selected) tokens.glassTextPrimary else tokens.glassTextSecondary.copy(alpha = 0.45f),
                                shape = CircleShape
                            )
                            .clickable { onUpdateCustomization(cfg.copy(accentColorArgb = argb)) }
                    )
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
            Text("Sắc độ nền Liquid Glass", style = MaterialTheme.typography.labelMedium, color = tokens.glassTextSecondary)
            Spacer(modifier = Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                bgSwatches.forEach { argb ->
                    val selected = cfg.backgroundTintArgb == argb
                    Box(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(Color(argb))
                            .border(
                                width = if (selected) 3.dp else 1.dp,
                                color = if (selected) tokens.glassTextPrimary else tokens.glassTextSecondary.copy(alpha = 0.45f),
                                shape = CircleShape
                            )
                            .clickable { onUpdateCustomization(cfg.copy(backgroundTintArgb = argb)) }
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))
            Text("Cỡ chữ: ${(cfg.fontScale * 100f).roundToInt()}%", color = tokens.glassTextPrimary)
            Slider(
                value = cfg.fontScale,
                onValueChange = { onUpdateCustomization(cfg.copy(fontScale = it)) },
                valueRange = 0.85f..1.16f,
                colors = glassSliderColors()
            )

            Text("Khoảng cách bố cục: ${(cfg.spacingScale * 100f).roundToInt()}%", color = tokens.glassTextPrimary)
            Slider(
                value = cfg.spacingScale,
                onValueChange = { onUpdateCustomization(cfg.copy(spacingScale = it)) },
                valueRange = 0.85f..1.16f,
                colors = glassSliderColors()
            )
        }

        // KÍCH THƯỚC & GÓC (0 dp - 48 dp, continuous Slider, - / + 1 dp, Đặt lại)
        LiquidGlassSurfaceCard(cornerRadius = HudCornerRadius, accentColor = tokens.accentCyan) {
            WidgetCornerRadiusControl(
                cornerRadiusDp = previewCornerDp,
                onCornerRadiusPreview = { dp -> previewCornerDp = dp },
                onCornerRadiusCommit = { dp, immediate ->
                    previewCornerDp = dp
                    onUpdateWidgetCornerRadius(dp, immediate)
                },
                onReset = {
                    previewCornerDp = WidgetCornerRadius.DEFAULT_DP
                    onResetWidgetCornerRadius()
                },
                testTagPrefix = "widget_corner_radius"
            )
        }

        // Visibility Toggles
        LiquidGlassSurfaceCard(cornerRadius = HudCornerRadius, accentColor = tokens.accentGreen) {
            Text(
                text = "Hiển thị / Ẩn thành phần",
                style = MaterialTheme.typography.titleMedium,
                color = tokens.glassTextPrimary,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(4.dp))
            ToggleSwitchRow("Hiển thị giây (:ss)", cfg.showSeconds) {
                onUpdateCustomization(cfg.copy(showSeconds = it))
            }
            ToggleSwitchRow("Hiển thị Âm lịch Việt Nam", cfg.showLunarDate) {
                onUpdateCustomization(cfg.copy(showLunarDate = it))
            }
            ToggleSwitchRow("Hiển thị Thời tiết trên Widget", cfg.showWeatherSection) {
                onUpdateCustomization(cfg.copy(showWeatherSection = it))
            }
            ToggleSwitchRow("Tab Pin", cfg.showBatteryTab) {
                onUpdateCustomization(cfg.copy(showBatteryTab = it))
            }
            ToggleSwitchRow("Tab Nhiệt độ", cfg.showTempTab) {
                onUpdateCustomization(cfg.copy(showTempTab = it))
            }
            ToggleSwitchRow("Tab RAM", cfg.showRamTab) {
                onUpdateCustomization(cfg.copy(showRamTab = it))
            }
            ToggleSwitchRow("Tab Bộ nhớ", cfg.showStorageTab) {
                onUpdateCustomization(cfg.copy(showStorageTab = it))
            }
        }

        GlassSecondaryButton(
            onClick = onResetCustomization,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("reset_customization_button")
        ) {
            Icon(Icons.Default.Restore, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text("Khôi phục giao diện mặc định")
        }
    }
}

@Composable
private fun glassSliderColors() = SliderDefaults.colors(
    thumbColor = LocalHudGlassTokens.current.accentCyan,
    activeTrackColor = LocalHudGlassTokens.current.accentCyan,
    inactiveTrackColor = if (LocalHudGlassTokens.current.isDark) {
        Color.White.copy(alpha = 0.16f)
    } else {
        Color(0x240B192C)
    }
)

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
private fun ToggleSwitchRow(
    label: String,
    checked: Boolean,
    testTag: String? = null,
    onCheckedChange: (Boolean) -> Unit
) {
    val tokens = LocalHudGlassTokens.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = tokens.glassTextPrimary,
            modifier = Modifier.weight(1f)
        )
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = glassSwitchColors(),
            modifier = if (testTag != null) Modifier.testTag(testTag) else Modifier
        )
    }
}

@Composable
fun WidgetCornerRadiusControl(
    cornerRadiusDp: Int,
    onCornerRadiusPreview: (Int) -> Unit,
    onCornerRadiusCommit: (dp: Int, immediate: Boolean) -> Unit,
    onReset: () -> Unit,
    testTagPrefix: String = "widget_corner_radius"
) {
    val tokens = LocalHudGlassTokens.current
    val clampedDp = WidgetCornerRadius.clampDp(cornerRadiusDp)
    val previewShape = RoundedCornerShape((clampedDp * 0.45f).coerceIn(0f, 18f).dp)
    val previewDesc = stringResource(R.string.cd_widget_corner_radius_preview, clampedDp)

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f).padding(end = 8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.RoundedCorner,
                    contentDescription = null,
                    tint = tokens.accentCyan,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Column {
                    Text(
                        text = stringResource(R.string.widget_corner_radius_section_title),
                        style = MaterialTheme.typography.titleSmall,
                        color = tokens.glassTextPrimary,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = stringResource(R.string.widget_corner_radius_section_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = tokens.glassTextSecondary
                    )
                }
            }
            GlassSecondaryButton(
                onClick = onReset,
                enabled = clampedDp != WidgetCornerRadius.DEFAULT_DP,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                modifier = Modifier.testTag("${testTagPrefix}_reset")
            ) {
                Icon(
                    imageVector = Icons.Default.Restore,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(stringResource(R.string.widget_corner_radius_reset), style = MaterialTheme.typography.labelMedium)
            }
        }

        Spacer(modifier = Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.widget_corner_radius_title, clampedDp),
                style = MaterialTheme.typography.titleMedium,
                color = tokens.accentCyan,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.testTag("${testTagPrefix}_label")
            )
            Box(
                modifier = Modifier
                    .width(56.dp)
                    .height(34.dp)
                    .clip(previewShape)
                    .background(tokens.accentCyan.copy(alpha = 0.16f))
                    .border(1.5.dp, tokens.accentCyan, previewShape)
                    .semantics { contentDescription = previewDesc },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "$clampedDp dp",
                    style = MaterialTheme.typography.labelSmall,
                    color = tokens.glassTextPrimary,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            GlassCircleIconButton(
                onClick = {
                    val next = WidgetCornerRadius.clampDp(clampedDp - WidgetCornerRadius.STEP_DP)
                    onCornerRadiusCommit(next, false)
                },
                enabled = clampedDp > WidgetCornerRadius.MIN_DP,
                accentTint = if (clampedDp > WidgetCornerRadius.MIN_DP) tokens.accentCyan else tokens.glassTextSecondary,
                modifier = Modifier.testTag("${testTagPrefix}_decrease")
            ) {
                Icon(
                    imageVector = Icons.Default.Remove,
                    contentDescription = stringResource(R.string.cd_widget_corner_radius_decrease),
                    tint = if (clampedDp > WidgetCornerRadius.MIN_DP) tokens.glassTextPrimary else tokens.glassTextSecondary.copy(alpha = 0.4f),
                    modifier = Modifier.size(20.dp)
                )
            }

            var latestSliderDp by androidx.compose.runtime.remember {
                androidx.compose.runtime.mutableIntStateOf(clampedDp)
            }
            latestSliderDp = clampedDp
            Slider(
                value = clampedDp.toFloat(),
                onValueChange = { raw ->
                    val next = WidgetCornerRadius.clampDp(raw)
                    latestSliderDp = next
                    if (next != clampedDp) {
                        onCornerRadiusPreview(next)
                    }
                },
                onValueChangeFinished = {
                    onCornerRadiusCommit(latestSliderDp, true)
                },
                valueRange = WidgetCornerRadius.MIN_DP.toFloat()..WidgetCornerRadius.MAX_DP.toFloat(),
                colors = glassSliderColors(),
                modifier = Modifier
                    .weight(1f)
                    .testTag("${testTagPrefix}_slider")
            )

            GlassCircleIconButton(
                onClick = {
                    val next = WidgetCornerRadius.clampDp(clampedDp + WidgetCornerRadius.STEP_DP)
                    onCornerRadiusCommit(next, false)
                },
                enabled = clampedDp < WidgetCornerRadius.MAX_DP,
                accentTint = if (clampedDp < WidgetCornerRadius.MAX_DP) tokens.accentCyan else tokens.glassTextSecondary,
                modifier = Modifier.testTag("${testTagPrefix}_increase")
            ) {
                Icon(
                    imageVector = Icons.Default.Add,
                    contentDescription = stringResource(R.string.cd_widget_corner_radius_increase),
                    tint = if (clampedDp < WidgetCornerRadius.MAX_DP) tokens.glassTextPrimary else tokens.glassTextSecondary.copy(alpha = 0.4f),
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 56.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = stringResource(R.string.widget_corner_radius_min),
                style = MaterialTheme.typography.labelSmall,
                color = if (clampedDp == WidgetCornerRadius.MIN_DP) tokens.accentCyan else tokens.glassTextSecondary
            )
            Text(
                text = stringResource(R.string.widget_corner_radius_mid),
                style = MaterialTheme.typography.labelSmall,
                color = if (clampedDp == WidgetCornerRadius.DEFAULT_DP) tokens.accentCyan else tokens.glassTextSecondary
            )
            Text(
                text = stringResource(R.string.widget_corner_radius_max),
                style = MaterialTheme.typography.labelSmall,
                color = if (clampedDp == WidgetCornerRadius.MAX_DP) tokens.accentCyan else tokens.glassTextSecondary
            )
        }

        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.widget_corner_radius_guide),
            style = MaterialTheme.typography.bodySmall,
            color = tokens.glassTextSecondary
        )
    }
}
