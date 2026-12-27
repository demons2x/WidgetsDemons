package com.example.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.HudTelemetryMetrics
import com.example.model.HudTelemetryState
import com.example.ui.AutoShrinkSingleLineText
import com.example.ui.components.GlassCircleIconButton
import com.example.ui.components.GlassTintedIconBadge
import com.example.ui.components.LiquidGlassSurfaceCard
import com.example.ui.theme.HudCornerRadius
import com.example.ui.theme.HudShape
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
    val batteryChargeState = when {
        !hudState.batteryAvailable -> "Không khả dụng"
        hudState.isCharging -> "Đang sạc"
        else -> "Đang xả"
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = 860.dp)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .testTag("system_monitor_scroll"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Section Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                Text(
                    text = "Giám sát phần cứng",
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        lineHeight = 19.sp
                    ),
                    color = tokens.glassTextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val subtitle = if (hudState.monitorModeLabel.isNotBlank()) {
                    "Thông số thực Android • Chế độ: ${hudState.monitorModeLabel}"
                } else {
                    "Thông số thực từ hệ điều hành Android"
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontSize = 10.sp,
                        lineHeight = 13.sp
                    ),
                    color = tokens.glassTextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            GlassCircleIconButton(
                onClick = onRefreshAll,
                accentTint = tokens.accentCyan,
                visualSize = 30.dp,
                cornerRadius = HudCornerRadius,
                modifier = Modifier.testTag("system_monitor_refresh")
            ) {
                Icon(
                    imageVector = Icons.Default.Refresh,
                    contentDescription = "Làm mới thông số phần cứng",
                    tint = tokens.accentCyan,
                    modifier = Modifier.size(16.dp)
                )
            }
        }

        // 1. Battery Monitor card (~132dp, full width, warm accent)
        LiquidGlassSurfaceCard(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 132.dp)
                .testTag("system_battery_card"),
            cornerRadius = HudCornerRadius,
            accentColor = batColor,
            strongTint = true,
            contentPadding = 12.dp
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                GlassTintedIconBadge(
                    accent = batColor,
                    size = 24.dp,
                    cornerRadius = HudCornerRadius
                ) {
                    Icon(
                        imageVector = Icons.Default.BatteryChargingFull,
                        contentDescription = "Pin",
                        tint = batColor,
                        modifier = Modifier.size(15.dp)
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Battery Monitor • Tình trạng: ${hudState.batteryHealthLabel} ($batteryChargeState)",
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        lineHeight = 15.sp
                    ),
                    color = tokens.glassTextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                StaticArcRing(
                    progress = if (hudState.batteryAvailable) (hudState.batteryPercent / 100f).coerceIn(0f, 1f) else 0f,
                    ringSize = 68.dp,
                    strokeWidth = 6.dp,
                    accentColor = batColor,
                    trackColor = batColor.copy(alpha = if (tokens.isDark) 0.22f else 0.16f)
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            imageVector = Icons.Default.BatteryChargingFull,
                            contentDescription = null,
                            tint = tokens.glassTextPrimary.copy(alpha = 0.85f),
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = if (hudState.batteryAvailable) "${hudState.batteryPercent}%" else "--",
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                lineHeight = 15.sp
                            ),
                            color = tokens.glassTextPrimary,
                            maxLines = 1
                        )
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    val voltLabel = if (hudState.batteryVoltageMv > 0) "${hudState.batteryVoltageMv} mV" else "Không cung cấp"
                    val techLabel = hudState.batteryTechnology.ifBlank { "Không cung cấp" }
                    val chargeDetail = if (hudState.batteryAvailable && hudState.chargeSourceLabel.isNotBlank()) {
                        " • ${hudState.chargeSourceLabel}"
                    } else {
                        ""
                    }
                    LabeledInlineText(label = "Điện áp: ", value = voltLabel)
                    LabeledInlineText(label = "Công nghệ: ", value = "$techLabel$chargeDetail")
                    LabeledInlineText(
                        label = "Nhiệt độ: ",
                        value = if (hudState.batteryTempAvailable) {
                            "${formatSensorTemp(hudState.batteryTempC, hudState.useFahrenheit)} • ${HudTelemetryMetrics.resolveTemperatureStatusLabel(hudState.batteryTempC)}"
                        } else {
                            "Không khả dụng"
                        }
                    )
                    FreshnessCaption(
                        source = hudState.batterySourceLabel.ifBlank { "ACTION_BATTERY_CHANGED" },
                        lastUpdatedMs = hudState.batteryLastUpdatedMs,
                        isStale = hudState.isBatteryStale,
                        isAvailable = hudState.batteryAvailable
                    )
                }
            }
        }

        // 2. Two equal cards: RAM Monitor & Storage Monitor (~150dp)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Max),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            val ramStatus = when {
                !hudState.ramAvailable -> "Không khả dụng"
                hudState.isLowRamState -> "Thiếu RAM"
                else -> "Ổn định"
            }
            val ramStatusColor = when {
                !hudState.ramAvailable -> tokens.glassTextSecondary
                hudState.isLowRamState -> tokens.accentOrange
                else -> tokens.accentGreen
            }
            CompactRingMonitorCard(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .heightIn(min = 150.dp)
                    .testTag("system_ram_card"),
                accent = tokens.accentPurple,
                icon = Icons.Default.Memory,
                iconDesc = "RAM",
                title = "RAM Monitor",
                subtitle = "(ActivityManager.MemoryInfo)",
                headline = if (hudState.ramAvailable) "${hudState.ramUsedPercent}% đã dùng" else "--",
                statusLabel = ramStatus,
                statusColor = ramStatusColor,
                progress = if (hudState.ramAvailable) (hudState.ramUsedPercent / 100f).coerceIn(0f, 1f) else 0f,
                ringLabel = if (hudState.ramAvailable) "${hudState.ramUsedPercent}%" else "--",
                usedLine = if (hudState.ramAvailable) {
                    "Dùng: ${HudTelemetryMetrics.formatGbValue(hudState.ramUsedGb)} GB /\n${HudTelemetryMetrics.formatGbValue(hudState.ramTotalGb)} GB"
                } else {
                    "Dùng: --"
                },
                freeLine = if (hudState.ramAvailable) {
                    "Trống: ${HudTelemetryMetrics.formatGbValue(hudState.ramFreeGb)} GB"
                } else {
                    "Trống: --"
                },
                source = hudState.ramSourceLabel.ifBlank { "ActivityManager.MemoryInfo" },
                lastUpdatedMs = hudState.ramLastUpdatedMs,
                isStale = hudState.isRamStale,
                isAvailable = hudState.ramAvailable
            )

            val storageStatus = when {
                !hudState.storageAvailable -> "Không khả dụng"
                hudState.storageUsedPercent >= 85 -> "Sắp đầy"
                else -> "Tốt"
            }
            val storageStatusColor = when {
                !hudState.storageAvailable -> tokens.glassTextSecondary
                hudState.storageUsedPercent >= 85 -> tokens.accentOrange
                else -> tokens.accentGreen
            }
            CompactRingMonitorCard(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .heightIn(min = 150.dp)
                    .testTag("system_storage_card"),
                accent = tokens.accentCyan,
                icon = Icons.Default.Storage,
                iconDesc = "Bộ nhớ",
                title = "Storage Monitor",
                subtitle = "(StatFs)",
                headline = if (hudState.storageAvailable) "${hudState.storageUsedPercent}% đã sử dụng" else "--",
                statusLabel = storageStatus,
                statusColor = storageStatusColor,
                progress = if (hudState.storageAvailable) (hudState.storageUsedPercent / 100f).coerceIn(0f, 1f) else 0f,
                ringLabel = if (hudState.storageAvailable) "${hudState.storageUsedPercent}%" else "--",
                usedLine = if (hudState.storageAvailable) {
                    "Dùng: ${HudTelemetryMetrics.formatGbValue(hudState.storageUsedGb)} GB /\n${HudTelemetryMetrics.formatGbValue(hudState.storageTotalGb)} GB"
                } else {
                    "Dùng: --"
                },
                freeLine = if (hudState.storageAvailable) {
                    "Trống: ${HudTelemetryMetrics.formatGbValue(hudState.storageFreeGb)} GB"
                } else {
                    "Trống: --"
                },
                source = hudState.storageSourceLabel.ifBlank { "StatFs" },
                lastUpdatedMs = hudState.storageLastUpdatedMs,
                isStale = hudState.isStorageStale,
                isAvailable = hudState.storageAvailable
            )
        }

        // Preserve RAM history chart when ramHistory.size >= 2
        if (hudState.ramHistory.size >= 2) {
            LiquidGlassSurfaceCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("system_ram_sparkline_card"),
                cornerRadius = HudCornerRadius,
                accentColor = tokens.accentPurple,
                contentPadding = 10.dp
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Biến động RAM gần đây",
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold
                        ),
                        color = tokens.glassTextPrimary
                    )
                    Text(
                        text = "${hudState.ramHistory.size} mẫu",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = tokens.glassTextSecondary
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                RamSparkline(samples = hudState.ramHistory, lineColor = tokens.accentPurple)
            }
        }

        // 3. Temperature Monitor card (~135dp)
        LiquidGlassSurfaceCard(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 135.dp)
                .testTag("system_temp_card"),
            cornerRadius = HudCornerRadius,
            accentColor = tokens.accentTeal,
            strongTint = true,
            contentPadding = 12.dp
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                GlassTintedIconBadge(
                    accent = tokens.accentTeal,
                    size = 24.dp,
                    cornerRadius = HudCornerRadius
                ) {
                    Icon(
                        imageVector = Icons.Default.Thermostat,
                        contentDescription = "Nhiệt độ",
                        tint = tokens.accentTeal,
                        modifier = Modifier.size(15.dp)
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Temperature Monitor • Nguồn: ${hudState.deviceTempLabel}",
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        lineHeight = 15.sp
                    ),
                    color = tokens.glassTextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Max),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TempSensorChip(
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    label = "Nhiệt độ Pin",
                    value = if (hudState.batteryTempAvailable) {
                        "${formatSensorTemp(hudState.batteryTempC, hudState.useFahrenheit)} • ${HudTelemetryMetrics.resolveTemperatureStatusLabel(hudState.batteryTempC)}"
                    } else {
                        "Không khả dụng"
                    },
                    valueColor = if (hudState.batteryTempAvailable) tempColor else tokens.glassTextSecondary
                )
                TempSensorChip(
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    label = "CPU / SoC",
                    value = hudState.socTempC?.let { formatSensorTemp(it, hudState.useFahrenheit) }
                        ?: "Bị giới hạn",
                    valueColor = if (hudState.socTempC != null) tokens.glassTextPrimary else tokens.glassTextSecondary
                )
                TempSensorChip(
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    label = "Thiết bị",
                    value = if (hudState.thermalStatusAvailable) {
                        hudState.thermalStatusLabel
                    } else {
                        "Không khả dụng"
                    },
                    valueColor = if (hudState.thermalStatusAvailable) tokens.glassTextPrimary else tokens.glassTextSecondary
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                FreshnessCaption(
                    source = hudState.cpuTempSourceLabel.ifBlank { "Battery / Thermal API" },
                    lastUpdatedMs = hudState.tempLastUpdatedMs,
                    isStale = hudState.isTempStale,
                    isAvailable = hudState.batteryTempAvailable || hudState.socTempC != null || hudState.thermalStatusAvailable
                )
            }
        }

        Spacer(modifier = Modifier.height(4.dp))
    }
}

@Composable
private fun CompactRingMonitorCard(
    modifier: Modifier = Modifier,
    accent: Color,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    iconDesc: String,
    title: String,
    subtitle: String,
    headline: String,
    statusLabel: String,
    statusColor: Color,
    progress: Float,
    ringLabel: String,
    usedLine: String,
    freeLine: String,
    source: String,
    lastUpdatedMs: Long,
    isStale: Boolean,
    isAvailable: Boolean
) {
    val tokens = LocalHudGlassTokens.current
    LiquidGlassSurfaceCard(
        modifier = modifier,
        cornerRadius = HudCornerRadius,
        accentColor = accent,
        strongTint = true,
        contentPadding = 10.dp
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            GlassTintedIconBadge(
                accent = accent,
                size = 24.dp,
                cornerRadius = HudCornerRadius
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = iconDesc,
                    tint = accent,
                    modifier = Modifier.size(14.dp)
                )
            }
            Spacer(modifier = Modifier.width(6.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold,
                        lineHeight = 13.sp
                    ),
                    color = tokens.glassTextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                AutoShrinkSingleLineText(
                    text = subtitle,
                    maxFontSize = 9.sp,
                    minFontSize = 7.5.sp,
                    fontWeight = FontWeight.Normal,
                    color = tokens.glassTextSecondary
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(modifier = Modifier.weight(1f).padding(end = 4.dp)) {
                AutoShrinkSingleLineText(
                    text = headline,
                    maxFontSize = 12.sp,
                    minFontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                    color = tokens.glassTextPrimary
                )
            }
            Text(
                text = statusLabel,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    lineHeight = 12.sp
                ),
                color = statusColor,
                maxLines = 1
            )
        }

        Spacer(modifier = Modifier.height(8.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            StaticArcRing(
                progress = progress,
                ringSize = 48.dp,
                strokeWidth = 5.dp,
                accentColor = accent,
                trackColor = accent.copy(alpha = if (tokens.isDark) 0.22f else 0.16f)
            ) {
                Text(
                    text = ringLabel,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold,
                        lineHeight = 12.sp
                    ),
                    color = tokens.glassTextPrimary,
                    maxLines = 1
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = usedLine,
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontSize = 10.sp,
                        lineHeight = 13.sp
                    ),
                    color = tokens.glassTextPrimary.copy(alpha = 0.90f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = freeLine,
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontSize = 10.sp,
                        lineHeight = 13.sp,
                        fontWeight = FontWeight.Medium
                    ),
                    color = tokens.accentGreen,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Spacer(modifier = Modifier.weight(1f))
        Spacer(modifier = Modifier.height(6.dp))
        FreshnessCaption(
            source = source,
            lastUpdatedMs = lastUpdatedMs,
            isStale = isStale,
            isAvailable = isAvailable
        )
    }
}

@Composable
private fun TempSensorChip(
    label: String,
    value: String,
    valueColor: Color,
    modifier: Modifier = Modifier
) {
    val tokens = LocalHudGlassTokens.current
    Column(
        modifier = modifier
            .clip(HudShape)
            .background(if (tokens.isDark) Color(0x52122236) else Color(0xB8F1F6FC))
            .border(
                width = 1.dp,
                color = if (tokens.isDark) Color.White.copy(alpha = 0.14f) else Color(0x220B192C),
                shape = HudShape
            )
            .padding(horizontal = 8.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 10.sp,
                lineHeight = 13.sp
            ),
            color = tokens.glassTextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(3.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium.copy(
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                lineHeight = 14.sp
            ),
            color = valueColor,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
    }
}

/**
 * Purely static Canvas arc ring — zero animation per redesign rules.
 */
@Composable
private fun StaticArcRing(
    progress: Float,
    ringSize: Dp,
    strokeWidth: Dp,
    accentColor: Color,
    trackColor: Color,
    centerContent: @Composable () -> Unit
) {
    Box(
        modifier = Modifier.size(ringSize),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.matchParentSize()) {
            val strokePx = strokeWidth.toPx()
            val inset = strokePx * 0.5f
            val arcSize = Size(
                (size.width - strokePx).coerceAtLeast(1f),
                (size.height - strokePx).coerceAtLeast(1f)
            )
            val topLeft = Offset(inset, inset)
            val stroke = Stroke(width = strokePx, cap = StrokeCap.Round)
            drawArc(
                color = trackColor,
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = stroke
            )
            val clamped = progress.coerceIn(0f, 1f)
            if (clamped > 0f) {
                drawArc(
                    color = accentColor,
                    startAngle = -90f,
                    sweepAngle = 360f * clamped,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = stroke
                )
            }
        }
        centerContent()
    }
}

@Composable
private fun LabeledInlineText(label: String, value: String) {
    val tokens = LocalHudGlassTokens.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp, lineHeight = 14.sp),
            color = tokens.glassTextSecondary,
            maxLines = 1
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall.copy(
                fontSize = 11.sp,
                lineHeight = 14.sp,
                fontWeight = FontWeight.SemiBold
            ),
            color = tokens.glassTextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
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
        timeText != null -> timeText
        else -> "Chờ dữ liệu"
    }
    AutoShrinkSingleLineText(
        text = "$source • $statusText",
        maxFontSize = 10.sp,
        minFontSize = 7.5.sp,
        fontWeight = FontWeight.Normal,
        color = if (isStale) tokens.accentOrange else tokens.glassTextSecondary
    )
}

@Composable
private fun RamSparkline(samples: List<Float>, lineColor: Color) {
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp)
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
            style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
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
