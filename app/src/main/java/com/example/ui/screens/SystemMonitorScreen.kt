package com.example.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Thermostat
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.model.HudTelemetryMetrics
import com.example.model.HudTelemetryState
import com.example.ui.components.GlassCircleIconButton
import com.example.ui.components.GlassProgressBar
import com.example.ui.components.GlassTintedIconBadge
import com.example.ui.components.LiquidGlassSurfaceCard
import com.example.ui.theme.LocalHudGlassTokens
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun SystemMonitorScreen(
    hudState: HudTelemetryState,
    onRefreshAll: () -> Unit
) {
    val tokens = LocalHudGlassTokens.current
    val batColor = if (hudState.batteryAvailable) {
        Color(HudTelemetryMetrics.resolveBatteryColorArgb(hudState.batteryPercent))
    } else {
        tokens.glassTextSecondary
    }
    val tempColor = if (hudState.batteryTempAvailable) {
        Color(HudTelemetryMetrics.resolveTemperatureColorArgb(hudState.batteryTempC))
    } else {
        tokens.glassTextSecondary
    }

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
            Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                Text(
                    text = "Giám sát phần cứng",
                    style = MaterialTheme.typography.titleLarge,
                    color = tokens.glassTextPrimary,
                    fontWeight = FontWeight.Bold
                )
                val subtitle = if (hudState.monitorModeLabel.isNotBlank()) {
                    "Thông số thực Android • Chế độ: ${hudState.monitorModeLabel}"
                } else {
                    "Thông số thực từ hệ điều hành Android"
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.glassTextSecondary
                )
            }
            GlassCircleIconButton(
                onClick = onRefreshAll,
                accentTint = tokens.accentCyan,
                modifier = Modifier.testTag("system_monitor_refresh")
            ) {
                Icon(
                    imageVector = Icons.Default.Refresh,
                    contentDescription = "Làm mới thông số phần cứng",
                    tint = tokens.accentCyan,
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        // 1. Battery Monitor (Event-driven via ACTION_BATTERY_CHANGED)
        LiquidGlassSurfaceCard(
            cornerRadius = 24.dp,
            accentColor = batColor,
            strongTint = true
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                GlassTintedIconBadge(accent = batColor) {
                    Icon(
                        imageVector = Icons.Default.BatteryChargingFull,
                        contentDescription = "Pin",
                        tint = batColor,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column {
                    Text(
                        text = "Battery Monitor",
                        style = MaterialTheme.typography.titleMedium,
                        color = tokens.glassTextPrimary,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Tình trạng hệ thống: ${hudState.batteryHealthLabel}",
                        style = MaterialTheme.typography.bodySmall,
                        color = tokens.glassTextSecondary
                    )
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom
            ) {
                val batteryText = if (hudState.batteryAvailable) "${hudState.batteryPercent}%" else "--"
                Text(
                    text = batteryText,
                    style = MaterialTheme.typography.displaySmall,
                    color = tokens.glassTextPrimary,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = if (!hudState.batteryAvailable) {
                        "Không khả dụng"
                    } else if (hudState.isCharging) {
                        "Đang sạc (${hudState.chargeSourceLabel})"
                    } else {
                        "Đang xả (${hudState.chargeSourceLabel})"
                    },
                    style = MaterialTheme.typography.titleSmall,
                    color = batColor,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            GlassProgressBar(
                progress = if (hudState.batteryAvailable) (hudState.batteryPercent / 100f).coerceIn(0f, 1f) else 0f,
                startColor = batColor.copy(alpha = 0.78f),
                endColor = batColor,
                height = 7.dp
            )
            Spacer(modifier = Modifier.height(10.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                val voltLabel = if (hudState.batteryVoltageMv > 0) "${hudState.batteryVoltageMv} mV" else "Không cung cấp"
                val techLabel = hudState.batteryTechnology.ifBlank { "Không cung cấp" }
                Text("Điện áp: $voltLabel", style = MaterialTheme.typography.bodyMedium, color = tokens.glassTextSecondary)
                Text("Công nghệ: $techLabel", style = MaterialTheme.typography.bodyMedium, color = tokens.glassTextSecondary)
            }
            FreshnessCaption(
                source = hudState.batterySourceLabel.ifBlank { "ACTION_BATTERY_CHANGED" },
                lastUpdatedMs = hudState.batteryLastUpdatedMs,
                isStale = hudState.isBatteryStale,
                isAvailable = hudState.batteryAvailable
            )
        }

        // 2. Temperature Monitor (Strict separation: battery temp vs CPU/SoC vs Thermal API)
        LiquidGlassSurfaceCard(
            cornerRadius = 24.dp,
            accentColor = tempColor,
            strongTint = true
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                GlassTintedIconBadge(accent = tempColor) {
                    Icon(
                        imageVector = Icons.Default.Thermostat,
                        contentDescription = "Nhiệt độ",
                        tint = tempColor,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column {
                    Text(
                        text = "Temperature Monitor",
                        style = MaterialTheme.typography.titleMedium,
                        color = tokens.glassTextPrimary,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Nguồn cảm biến: ${hudState.deviceTempLabel}",
                        style = MaterialTheme.typography.bodySmall,
                        color = tokens.glassTextSecondary
                    )
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
            MetricRow(
                label = "Nhiệt độ Pin (BatteryManager)",
                value = if (hudState.batteryTempAvailable) {
                    formatSensorTemp(hudState.batteryTempC, hudState.useFahrenheit) + " • ${HudTelemetryMetrics.resolveTemperatureStatusLabel(hudState.batteryTempC)}"
                } else {
                    "Không khả dụng"
                },
                valueColor = tempColor
            )
            MetricRow(
                label = "Nhiệt độ CPU / SoC",
                value = hudState.socTempC?.let { formatSensorTemp(it, hudState.useFahrenheit) } ?: "Thiết bị giới hạn quyền đọc cảm biến SoC",
                valueColor = tokens.glassTextPrimary
            )
            MetricRow(
                label = "Nhiệt độ thiết bị (Thermal API)",
                value = if (hudState.thermalStatusAvailable) hudState.thermalStatusLabel else "Không khả dụng trên thiết bị/API này",
                valueColor = tokens.glassTextSecondary
            )
            FreshnessCaption(
                source = hudState.cpuTempSourceLabel.ifBlank { "Battery / Thermal API" },
                lastUpdatedMs = hudState.tempLastUpdatedMs,
                isStale = hudState.isTempStale,
                isAvailable = hudState.batteryTempAvailable || hudState.socTempC != null || hudState.thermalStatusAvailable
            )
        }

        // 3. RAM Monitor
        LiquidGlassSurfaceCard(
            cornerRadius = 24.dp,
            accentColor = tokens.accentPurple,
            strongTint = true
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                GlassTintedIconBadge(accent = tokens.accentPurple) {
                    Icon(
                        imageVector = Icons.Default.Memory,
                        contentDescription = "RAM",
                        tint = tokens.accentPurple,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = "RAM Monitor (ActivityManager.MemoryInfo)",
                    style = MaterialTheme.typography.titleMedium,
                    color = tokens.glassTextPrimary,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom
            ) {
                val ramHeadline = if (hudState.ramAvailable) "${hudState.ramUsedPercent}% đã dùng" else "--"
                Text(
                    text = ramHeadline,
                    style = MaterialTheme.typography.headlineSmall,
                    color = tokens.glassTextPrimary,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = when {
                        !hudState.ramAvailable -> "Không khả dụng"
                        hudState.isLowRamState -> "Cảnh báo thiếu RAM"
                        else -> "Ổn định"
                    },
                    style = MaterialTheme.typography.labelLarge,
                    color = if (hudState.isLowRamState) tokens.accentOrange else tokens.accentGreen,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            GlassProgressBar(
                progress = if (hudState.ramAvailable) (hudState.ramUsedPercent / 100f).coerceIn(0f, 1f) else 0f,
                startColor = tokens.accentIndigo,
                endColor = tokens.accentPurple,
                height = 7.dp
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Tổng: ${if (hudState.ramAvailable) "${HudTelemetryMetrics.formatGbValue(hudState.ramTotalGb)} GB" else "--"}", style = MaterialTheme.typography.bodySmall, color = tokens.glassTextSecondary)
                Text("Đang dùng: ${if (hudState.ramAvailable) "${HudTelemetryMetrics.formatGbValue(hudState.ramUsedGb)} GB" else "--"}", style = MaterialTheme.typography.bodySmall, color = tokens.glassTextPrimary)
                Text("Còn trống: ${if (hudState.ramAvailable) "${HudTelemetryMetrics.formatGbValue(hudState.ramFreeGb)} GB" else "--"}", style = MaterialTheme.typography.bodySmall, color = tokens.accentGreen)
            }
            if (hudState.ramHistory.size >= 2) {
                Spacer(modifier = Modifier.height(10.dp))
                RamSparkline(samples = hudState.ramHistory, lineColor = tokens.accentPurple)
            }
            FreshnessCaption(
                source = hudState.ramSourceLabel.ifBlank { "ActivityManager.MemoryInfo" },
                lastUpdatedMs = hudState.ramLastUpdatedMs,
                isStale = hudState.isRamStale,
                isAvailable = hudState.ramAvailable
            )
        }

        // 4. Storage Monitor
        LiquidGlassSurfaceCard(
            cornerRadius = 24.dp,
            accentColor = tokens.accentCyan,
            strongTint = true
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                GlassTintedIconBadge(accent = tokens.accentCyan) {
                    Icon(
                        imageVector = Icons.Default.Storage,
                        contentDescription = "Bộ nhớ",
                        tint = tokens.accentCyan,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = "Storage Monitor (StatFs)",
                    style = MaterialTheme.typography.titleMedium,
                    color = tokens.glassTextPrimary,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            val storageHeadline = if (hudState.storageAvailable) "${hudState.storageUsedPercent}% đã sử dụng" else "--"
            Text(
                text = storageHeadline,
                style = MaterialTheme.typography.headlineSmall,
                color = tokens.glassTextPrimary,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(8.dp))
            GlassProgressBar(
                progress = if (hudState.storageAvailable) (hudState.storageUsedPercent / 100f).coerceIn(0f, 1f) else 0f,
                startColor = tokens.accentBlue,
                endColor = tokens.accentCyan,
                height = 7.dp
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Tổng: ${if (hudState.storageAvailable) "${HudTelemetryMetrics.formatGbValue(hudState.storageTotalGb)} GB" else "--"}", style = MaterialTheme.typography.bodySmall, color = tokens.glassTextSecondary)
                Text("Đã dùng: ${if (hudState.storageAvailable) "${HudTelemetryMetrics.formatGbValue(hudState.storageUsedGb)} GB" else "--"}", style = MaterialTheme.typography.bodySmall, color = tokens.glassTextPrimary)
                Text("Còn trống: ${if (hudState.storageAvailable) "${HudTelemetryMetrics.formatGbValue(hudState.storageFreeGb)} GB" else "--"}", style = MaterialTheme.typography.bodySmall, color = tokens.accentGreen)
            }
            FreshnessCaption(
                source = hudState.storageSourceLabel.ifBlank { "StatFs" },
                lastUpdatedMs = hudState.storageLastUpdatedMs,
                isStale = hudState.isStorageStale,
                isAvailable = hudState.storageAvailable
            )
        }
    }
}

@Composable
private fun FreshnessCaption(
    source: String,
    lastUpdatedMs: Long,
    isStale: Boolean,
    isAvailable: Boolean
) {
    val tokens = LocalHudGlassTokens.current
    val timeText = if (lastUpdatedMs > 0L) {
        SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(lastUpdatedMs))
    } else {
        null
    }
    val statusText = when {
        !isAvailable -> "Không khả dụng"
        isStale -> "Dữ liệu cũ"
        timeText != null -> "Cập nhật $timeText"
        else -> "Chờ dữ liệu"
    }
    Spacer(modifier = Modifier.height(8.dp))
    Text(
        text = "$source • $statusText",
        style = MaterialTheme.typography.labelSmall,
        color = if (isStale) tokens.accentOrange else tokens.glassTextSecondary
    )
}

@Composable
private fun MetricRow(label: String, value: String, valueColor: Color) {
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
            color = tokens.glassTextSecondary,
            modifier = Modifier.weight(1f)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            color = valueColor,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
private fun RamSparkline(samples: List<Float>, lineColor: Color) {
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(64.dp)
    ) {
        val stepX = size.width / (samples.size - 1).coerceAtLeast(1)
        val path = Path()
        val fill = Path()
        samples.forEachIndexed { idx, pct ->
            val x = idx * stepX
            val y = size.height - ((pct.coerceIn(0f, 100f) / 100f) * size.height)
            if (idx == 0) {
                path.moveTo(x, y)
                fill.moveTo(x, size.height)
                fill.lineTo(x, y)
            } else {
                path.lineTo(x, y)
                fill.lineTo(x, y)
            }
            if (idx == samples.lastIndex) {
                fill.lineTo(x, size.height)
                fill.close()
            }
        }
        drawPath(
            path = fill,
            brush = Brush.verticalGradient(listOf(lineColor.copy(alpha = 0.28f), Color.Transparent))
        )
        drawPath(
            path = path,
            color = lineColor,
            style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round)
        )
    }
}

private fun formatSensorTemp(tempC: Float, useFahrenheit: Boolean): String {
    return if (useFahrenheit) {
        String.format(Locale.US, "%.1f°F", (tempC * 9f / 5f) + 32f)
    } else {
        String.format(Locale.US, "%.1f°C", tempC)
    }
}
