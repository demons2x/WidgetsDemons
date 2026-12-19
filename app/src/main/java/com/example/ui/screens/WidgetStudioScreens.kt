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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.AddToHomeScreen
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.model.ClockStyle
import com.example.model.HudTelemetryState
import com.example.model.WidgetCustomizationConfig
import com.example.model.WidgetPresetStyle
import com.example.ui.components.LiquidGlassSurfaceCard
import com.example.ui.theme.LocalHudGlassTokens
import com.example.weather.HtcWeatherAssets
import com.example.widget.HudFonts
import com.example.widget.PresetWidgetRenderer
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
        hudState.isDay,
        hudState.customization.enableWidgetWeatherAnimation,
        hudState.customization.showWeatherSection
    ) {
        if (!hudState.customization.showWeatherSection) return@LaunchedEffect
        withContext(Dispatchers.IO) {
            HtcWeatherAssets.preloadForEffect(
                context = context,
                effect = hudState.weatherEffect,
                isDay = hudState.isDay,
                includeAnimationFrames = hudState.customization.enableWidgetWeatherAnimation
            )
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
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Thư viện Widget", style = MaterialTheme.typography.titleLarge, color = tokens.glassTextPrimary, fontWeight = FontWeight.Bold)
                Text("${WidgetPresetStyle.entries.size} phong cách Liquid Glass & HTC có thể ghim và kéo giãn", style = MaterialTheme.typography.bodySmall, color = tokens.glassTextSecondary)
            }
            OutlinedButton(
                onClick = onOpenCustomizer,
                modifier = Modifier.testTag("gallery_open_customizer")
            ) {
                Icon(Icons.Default.Tune, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Tùy chỉnh")
            }
        }

        WidgetPresetStyle.entries.forEach { preset ->
            LiquidGlassSurfaceCard(accentColor = tokens.accentCyan) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(preset.displayName, style = MaterialTheme.typography.titleMedium, color = tokens.glassTextPrimary, fontWeight = FontWeight.Bold)
                        Text(preset.sizeLabel, style = MaterialTheme.typography.labelMedium, color = tokens.accentCyan)
                    }
                    Button(
                        onClick = { onPinWidgetStyle(preset) },
                        modifier = Modifier.testTag("pin_preset_${preset.name.lowercase()}"),
                        colors = ButtonDefaults.buttonColors(containerColor = tokens.accentCyan)
                    ) {
                        Icon(Icons.AutoMirrored.Filled.AddToHomeScreen, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Ghim")
                    }
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(preset.description, style = MaterialTheme.typography.bodySmall, color = tokens.glassTextSecondary)
                Spacer(modifier = Modifier.height(10.dp))

                WidgetPresetLiveCanvas(
                    state = hudState,
                    preset = preset,
                    fonts = fonts,
                    onTapClock = onOpenClock,
                    onTapWeather = onOpenWeatherApp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(
                            if (preset == WidgetPresetStyle.COMBO_5X2 ||
                                preset == WidgetPresetStyle.HEX_GLASS_5X2 ||
                                preset == WidgetPresetStyle.CAPSULE_GLASS_5X2 ||
                                preset == WidgetPresetStyle.SPLIT_GLASS_5X2 ||
                                preset == WidgetPresetStyle.S_CURVE_GLASS_5X2 ||
                                preset == WidgetPresetStyle.RING_GRID_GLASS_5X2 ||
                                preset == WidgetPresetStyle.BEVEL_GLASS_5X2 ||
                                preset == WidgetPresetStyle.CIRCUIT_ARCH_GLASS_5X2 ||
                                preset == WidgetPresetStyle.TRIPLE_ORB_GLASS_5X2 ||
                                preset == WidgetPresetStyle.BENTO_GLASS_5X2 ||
                                preset == WidgetPresetStyle.PANEL_PILL_GLASS_5X2
                            ) {
                                2.48f
                            } else {
                                2.08f
                            }
                        )
                )
            }
        }
    }
}

@Composable
fun WidgetCustomizeScreen(
    hudState: HudTelemetryState,
    onUpdateCustomization: (WidgetCustomizationConfig) -> Unit,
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
        hudState.isDay,
        hudState.customization.enableWidgetWeatherAnimation,
        hudState.customization.showWeatherSection
    ) {
        if (!hudState.customization.showWeatherSection) return@LaunchedEffect
        withContext(Dispatchers.IO) {
            HtcWeatherAssets.preloadForEffect(
                context = context,
                effect = hudState.weatherEffect,
                isDay = hudState.isDay,
                includeAnimationFrames = hudState.customization.enableWidgetWeatherAnimation
            )
        }
    }
    var previewPreset by remember { mutableStateOf(WidgetPresetStyle.COMBO_5X2) }
    val cfg = hudState.customization

    val accentSwatches = listOf(
        0xFF00E5FF.toInt(),
        0xFF4ADE80.toInt(),
        0xFFB967FF.toInt(),
        0xFFFF8A65.toInt(),
        0xFF38BDF8.toInt(),
        0xFFFACC15.toInt()
    )
    val bgSwatches = listOf(
        0xFF0A1220.toInt(),
        0xFF0E1B34.toInt(),
        0xFF1A1033.toInt(),
        0xFF092226.toInt(),
        0xFF24131E.toInt()
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = 860.dp)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            ScreenHeaderBar(
                title = "Tùy chỉnh Widget",
                subtitle = "Áp dụng trực tiếp cho widget màn hình chính",
                onBack = onBack
            )
        }

        // Live Preview Switcher
        LiquidGlassSurfaceCard(accentColor = tokens.accentCyan) {
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                WidgetPresetStyle.entries.forEach { preset ->
                    FilterChip(
                        selected = previewPreset == preset,
                        onClick = { previewPreset = preset },
                        label = { Text(preset.displayName) }
                    )
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
            WidgetPresetLiveCanvas(
                state = hudState,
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
        LiquidGlassSurfaceCard(accentColor = tokens.accentCyan) {
            Text("Kiểu đồng hồ", style = MaterialTheme.typography.titleMedium, color = tokens.glassTextPrimary)
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ClockStyle.entries.forEach { style ->
                    FilterChip(
                        selected = cfg.clockStyle == style,
                        onClick = { onUpdateCustomization(cfg.copy(clockStyle = style)) },
                        label = { Text(style.displayName) }
                    )
                }
            }
        }

        // Colors & Glass Sliders
        LiquidGlassSurfaceCard(accentColor = tokens.accentPurple) {
            Text("Màu nhấn & Màu nền kính", style = MaterialTheme.typography.titleMedium, color = tokens.glassTextPrimary)
            Spacer(modifier = Modifier.height(8.dp))
            Text("Màu nhấn Neon", style = MaterialTheme.typography.labelMedium, color = tokens.glassTextSecondary)
            Spacer(modifier = Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                accentSwatches.forEach { argb ->
                    val selected = cfg.accentColorArgb == argb
                    Box(
                        modifier = Modifier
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
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                bgSwatches.forEach { argb ->
                    val selected = cfg.backgroundTintArgb == argb
                    Box(
                        modifier = Modifier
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
                valueRange = 0.85f..1.16f
            )

            Text("Khoảng cách bố cục: ${(cfg.spacingScale * 100f).roundToInt()}%", color = tokens.glassTextPrimary)
            Slider(
                value = cfg.spacingScale,
                onValueChange = { onUpdateCustomization(cfg.copy(spacingScale = it)) },
                valueRange = 0.85f..1.16f
            )
        }

        // Visibility Toggles
        LiquidGlassSurfaceCard(accentColor = tokens.accentGreen) {
            Text("Hiển thị / Ẩn thành phần", style = MaterialTheme.typography.titleMedium, color = tokens.glassTextPrimary)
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

        OutlinedButton(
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
private fun WidgetPresetLiveCanvas(
    state: HudTelemetryState,
    preset: WidgetPresetStyle,
    fonts: HudFonts,
    onTapClock: (() -> Unit)? = null,
    onTapWeather: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val tapModifier = if (onTapClock != null || onTapWeather != null) {
        Modifier.pointerInput(preset, state.customization.showWeatherSection, onTapClock, onTapWeather) {
            detectTapGestures { offset ->
                val normX = offset.x / size.width.toFloat().coerceAtLeast(1f)
                val normY = offset.y / size.height.toFloat().coerceAtLeast(1f)
                when (preset) {
                    WidgetPresetStyle.COMBO_5X2,
                    WidgetPresetStyle.HEX_GLASS_5X2,
                    WidgetPresetStyle.CAPSULE_GLASS_5X2 -> {
                        if (normX <= 0.48f && normY <= 0.62f) {
                            onTapClock?.invoke()
                        } else if (normX > 0.48f && normY <= 0.62f && state.customization.showWeatherSection) {
                            onTapWeather?.invoke()
                        }
                    }
                    WidgetPresetStyle.SPLIT_GLASS_5X2 -> {
                        if (normX in 0.30f..0.68f && normY <= 0.80f) {
                            onTapClock?.invoke()
                        } else if (normX > 0.68f && state.customization.showWeatherSection) {
                            onTapWeather?.invoke()
                        }
                    }
                    WidgetPresetStyle.S_CURVE_GLASS_5X2 -> {
                        if (normX <= 0.46f && normY <= 0.64f) {
                            onTapClock?.invoke()
                        } else if (normX > 0.46f && normY in 0.16f..0.64f && state.customization.showWeatherSection) {
                            onTapWeather?.invoke()
                        }
                    }
                    WidgetPresetStyle.RING_GRID_GLASS_5X2 -> {
                        if (normX <= 0.41f) {
                            onTapClock?.invoke()
                        } else if (normX in 0.41f..0.62f && state.customization.showWeatherSection) {
                            onTapWeather?.invoke()
                        }
                    }
                    WidgetPresetStyle.BEVEL_GLASS_5X2 -> {
                        if (normX <= 0.48f && normY <= 0.68f) {
                            onTapClock?.invoke()
                        } else if (normX > 0.48f && normY <= 0.68f && state.customization.showWeatherSection) {
                            onTapWeather?.invoke()
                        }
                    }
                    WidgetPresetStyle.CIRCUIT_ARCH_GLASS_5X2 -> {
                        if (normX <= 0.42f) {
                            onTapClock?.invoke()
                        } else if (normX in 0.42f..0.67f && state.customization.showWeatherSection) {
                            onTapWeather?.invoke()
                        }
                    }
                    WidgetPresetStyle.TRIPLE_ORB_GLASS_5X2 -> {
                        if (normX <= 0.33f) {
                            onTapClock?.invoke()
                        } else if (normX in 0.33f..0.67f && state.customization.showWeatherSection) {
                            onTapWeather?.invoke()
                        }
                    }
                    WidgetPresetStyle.BENTO_GLASS_5X2 -> {
                        if (normX <= 0.45f) {
                            onTapClock?.invoke()
                        } else if (normX > 0.45f && normY <= 0.48f && state.customization.showWeatherSection) {
                            onTapWeather?.invoke()
                        }
                    }
                    WidgetPresetStyle.PANEL_PILL_GLASS_5X2 -> {
                        if (normX <= 0.44f && normY <= 0.68f) {
                            onTapClock?.invoke()
                        } else if (normX > 0.44f && normY <= 0.48f && state.customization.showWeatherSection) {
                            onTapWeather?.invoke()
                        }
                    }
                    WidgetPresetStyle.HTC_FLIP -> {
                        if (normX <= 0.50f && normY <= 0.66f) {
                            onTapClock?.invoke()
                        } else if (normX > 0.50f && state.customization.showWeatherSection) {
                            onTapWeather?.invoke()
                        }
                    }
                }
            }
        }
    } else {
        Modifier
    }

    val tokens = LocalHudGlassTokens.current
    val previewBackdropColors = if (tokens.isDark) {
        listOf(Color(0xFF09090B), Color(0xFF18181B), Color(0xFF0C0C0E))
    } else {
        listOf(Color(0xFF1F2024), Color(0xFF2E3036), Color(0xFF18181C))
    }
    val spriteEpoch by HtcWeatherAssets.spriteReadyEpoch.collectAsStateWithLifecycle()
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(Brush.linearGradient(previewBackdropColors))
            .then(tapModifier)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val readyEpoch = spriteEpoch
            if (readyEpoch >= 0) {
                drawIntoCanvas { canvas ->
                    PresetWidgetRenderer.drawPreset(
                        canvas = canvas.nativeCanvas,
                        width = size.width,
                        height = size.height,
                        state = state,
                        preset = preset,
                        fonts = fonts,
                        animTimeSec = if (state.customization.enableWidgetWeatherAnimation) 1.2f else 0f
                    )
                }
            }
        }
    }
}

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
            modifier = if (testTag != null) Modifier.testTag(testTag) else Modifier
        )
    }
}
