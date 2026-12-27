package com.example.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Air
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Compress
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.NightsStay
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Umbrella
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material.icons.filled.WbTwilight
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.DailyForecastPoint
import com.example.model.HourlyForecastPoint
import com.example.model.HudTelemetryMetrics
import com.example.model.HudTelemetryState
import com.example.model.WeatherDataSource
import com.example.ui.components.GlassCircleIconButton
import com.example.ui.components.GlassSecondaryButton
import com.example.ui.components.LiquidGlassSurfaceCard
import com.example.ui.components.WmoWeatherIcon
import com.example.ui.theme.HudCornerRadius
import com.example.ui.theme.LocalHudGlassTokens
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun WeatherDetailsScreen(
    hudState: HudTelemetryState,
    isRefreshing: Boolean,
    onRefreshWeather: () -> Unit,
    onOpenHourly: () -> Unit,
    onOpenDaily: () -> Unit,
    onOpenLocations: () -> Unit
) {
    val tokens = LocalHudGlassTokens.current
    val next12Hours = remember(hudState.hourlyForecast) { hudState.hourlyForecast.take(12) }

    LazyColumn(
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = 860.dp),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item(key = "weather_hero") {
            LiquidGlassSurfaceCard(
                cornerRadius = HudCornerRadius,
                accentColor = tokens.accentCyan,
                contentPadding = 18.dp
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.LocationOn,
                                contentDescription = null,
                                tint = tokens.accentCyan,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = hudState.locationName,
                                style = MaterialTheme.typography.titleLarge.copy(
                                    fontSize = 20.sp,
                                    fontWeight = FontWeight.Bold
                                ),
                                color = tokens.glassTextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "${hudState.weatherConditionLabel} • ${if (hudState.isDay) "Ban ngày" else "Ban đêm"}",
                            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp),
                            color = tokens.glassTextSecondary
                        )
                    }
                    GlassCircleIconButton(
                        onClick = onRefreshWeather,
                        accentTint = Color.White,
                        modifier = Modifier.testTag("weather_details_refresh")
                    ) {
                        if (isRefreshing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = tokens.accentCyan
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = "Làm mới thời tiết",
                                tint = tokens.glassTextPrimary.copy(alpha = 0.88f),
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        WmoWeatherIcon(
                            wmoCode = hudState.weatherCode,
                            isDay = hudState.isDay,
                            modifier = Modifier.size(66.dp)
                        )
                        Spacer(modifier = Modifier.width(14.dp))
                        val mainTemp = hudState.currentTempC?.let { formatTempValue(it, hudState.useFahrenheit) } ?: "--"
                        val unit = if (hudState.useFahrenheit) "°F" else "°C"
                        Text(
                            text = "$mainTemp$unit",
                            style = MaterialTheme.typography.displayMedium.copy(
                                fontSize = 44.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            color = tokens.glassTextPrimary
                        )
                    }

                    Column(horizontalAlignment = Alignment.End) {
                        val hi = hudState.highTempC?.let { "${formatTempValue(it, hudState.useFahrenheit)}°" } ?: "--"
                        val lo = hudState.lowTempC?.let { "${formatTempValue(it, hudState.useFahrenheit)}°" } ?: "--"
                        val feels = hudState.apparentTempC?.let { "${formatTempValue(it.roundToInt(), hudState.useFahrenheit)}°" } ?: "--"
                        Text(
                            text = "Cao $hi / Thấp $lo",
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold
                            ),
                            color = tokens.glassTextPrimary
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "Cảm giác thực: $feels",
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp),
                            color = tokens.glassTextSecondary
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                DataSourceBadge(
                    source = hudState.weatherSource,
                    sourceSummary = hudState.weatherSourceSummary,
                    validAtMillis = hudState.weatherValidAtMillis,
                    updatedAtMillis = hudState.weatherUpdatedAtMillis,
                    isStale = hudState.isWeatherStale
                )

                if (!hudState.weatherError.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Lỗi cập nhật: ${hudState.weatherError}",
                        style = MaterialTheme.typography.bodySmall,
                        color = tokens.accentOrange
                    )
                }

                Spacer(modifier = Modifier.height(14.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    GlassSecondaryButton(
                        onClick = onOpenHourly,
                        active = true,
                        showActiveUnderline = true,
                        accentColor = tokens.accentCyan,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("open_hourly_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Schedule,
                            contentDescription = null,
                            tint = tokens.accentCyan,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Theo giờ (24h)",
                            color = tokens.glassTextPrimary,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                    }
                    GlassSecondaryButton(
                        onClick = onOpenDaily,
                        active = false,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("open_daily_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.CalendarMonth,
                            contentDescription = null,
                            tint = tokens.accentCyan.copy(alpha = 0.85f),
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "7 ngày tới",
                            color = tokens.glassTextPrimary,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                    }
                }
            }
        }

        item(key = "metric_row_1") {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                WeatherDetailTile(
                    icon = Icons.Default.WaterDrop,
                    label = "Độ ẩm",
                    value = hudState.humidityPercent?.let { "$it%" } ?: "--",
                    subValue = " ",
                    accent = tokens.accentBlue,
                    modifier = Modifier.weight(1f)
                )
                WeatherDetailTile(
                    icon = Icons.Default.Air,
                    label = "Gió",
                    value = hudState.windSpeedUnit.formatFromKmh(hudState.windSpeedKmh),
                    subValue = HudTelemetryMetrics.formatWindDirection(hudState.windDirectionDeg),
                    windDirectionDeg = hudState.windDirectionDeg,
                    accent = tokens.accentTeal,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        item(key = "metric_row_2") {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                WeatherDetailTile(
                    icon = Icons.Default.Compress,
                    label = "Áp suất khí quyển",
                    value = hudState.surfacePressureHpa?.let { String.format(Locale.US, "%.0f hPa", it) } ?: "--",
                    subValue = " ",
                    accent = tokens.accentPurple,
                    modifier = Modifier.weight(1f)
                )
                WeatherDetailTile(
                    icon = Icons.Default.Umbrella,
                    label = "Xác suất & Lượng mưa",
                    value = hudState.precipitationProbPercent?.let { "$it%" } ?: "--",
                    subValue = hudState.precipitationMm?.let { String.format(Locale.US, "%.1f mm", it) } ?: "0.0 mm",
                    accent = tokens.accentBlue,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        item(key = "metric_row_3") {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                WeatherDetailTile(
                    icon = Icons.Default.WbSunny,
                    label = "Chỉ số UV",
                    value = hudState.uvIndex?.let { String.format(Locale.US, "%.1f", it) } ?: "--",
                    subValue = if (hudState.uvIndex != null) HudTelemetryMetrics.formatUvCategory(hudState.uvIndex) else "--",
                    accent = tokens.accentAmber,
                    modifier = Modifier.weight(1f)
                )
                SunTimesTile(
                    sunriseLabel = hudState.sunriseLabel,
                    sunsetLabel = hudState.sunsetLabel,
                    accent = tokens.accentAmber,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        if (next12Hours.isNotEmpty()) {
            item(key = "next_12h") {
                LiquidGlassSurfaceCard(
                    cornerRadius = HudCornerRadius,
                    contentPadding = 16.dp
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Diễn biến 12 giờ tới",
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            color = tokens.glassTextPrimary
                        )
                        GlassSecondaryButton(
                            onClick = onOpenHourly,
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                        ) {
                            Text(text = "Chi tiết", maxLines = 1)
                            Spacer(modifier = Modifier.width(2.dp))
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    LazyRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(items = next12Hours, key = { it.isoTime }) { pt ->
                            HourlyCompactChip(point = pt, useFahrenheit = hudState.useFahrenheit)
                        }
                    }
                }
            }
        }

        item(key = "manage_locations") {
            GlassSecondaryButton(
                onClick = onOpenLocations,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("weather_manage_locations_btn")
            ) {
                Icon(
                    imageVector = Icons.Default.LocationOn,
                    contentDescription = null,
                    tint = tokens.accentCyan,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("Quản lý nhiều địa điểm (${hudState.savedLocations.size} đã lưu)")
            }
        }

        item(key = "bottom_spacer") {
            Spacer(modifier = Modifier.height(10.dp))
        }
    }
}

@Composable
fun HourlyForecastScreen(
    hudState: HudTelemetryState,
    onBack: () -> Unit
) {
    val tokens = LocalHudGlassTokens.current
    val hours = hudState.hourlyForecast
    LazyColumn(
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = 860.dp),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "hourly_header") {
            ScreenHeaderBar(
                title = "Dự báo 24 giờ • ${hudState.locationName}",
                subtitle = hudState.weatherSourceSummary.takeIf { it.isNotBlank() }?.let { "${hudState.weatherSource.label}: $it" }
                    ?: hudState.weatherSource.label,
                onBack = onBack
            )
        }

        if (hours.isEmpty()) {
            item(key = "hourly_empty") {
                LiquidGlassSurfaceCard {
                    Text(
                        "Chưa có dữ liệu dự báo theo giờ. Hãy chạm Làm mới để tải dự báo mới nhất.",
                        color = tokens.glassTextSecondary
                    )
                }
            }
        } else {
            item(key = "hourly_chart") {
                LiquidGlassSurfaceCard(accentColor = tokens.accentCyan, strongTint = true) {
                    Text(
                        "Biểu đồ nhiệt độ 24 giờ",
                        style = MaterialTheme.typography.titleMedium,
                        color = tokens.glassTextPrimary,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    HourlyTempChart(points = hours, useFahrenheit = hudState.useFahrenheit)
                }
            }

            items(items = hours, key = { it.isoTime }) { pt ->
                LiquidGlassSurfaceCard(cornerRadius = HudCornerRadius, contentPadding = 12.dp) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1.1f)) {
                            Text(pt.hourLabel, style = MaterialTheme.typography.titleMedium, color = tokens.glassTextPrimary)
                            Spacer(modifier = Modifier.width(12.dp))
                            WmoWeatherIcon(pt.weatherCode, pt.isDay, modifier = Modifier.size(28.dp))
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(0.9f)) {
                            Icon(
                                imageVector = Icons.Default.WaterDrop,
                                contentDescription = null,
                                tint = tokens.accentBlue,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(3.dp))
                            Text(
                                text = pt.precipitationProbPercent?.let { "$it%" } ?: "--",
                                style = MaterialTheme.typography.bodyMedium,
                                color = tokens.accentBlue
                            )
                        }
                        Text(
                            text = hudState.windSpeedUnit.formatFromKmh(pt.windSpeedKmh),
                            style = MaterialTheme.typography.bodySmall,
                            color = tokens.glassTextSecondary,
                            modifier = Modifier.weight(1.1f)
                        )
                        Text(
                            text = "${formatTempValue(pt.tempC.roundToInt(), hudState.useFahrenheit)}°",
                            style = MaterialTheme.typography.titleLarge,
                            color = tokens.glassTextPrimary,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun DailyForecastScreen(
    hudState: HudTelemetryState,
    onBack: () -> Unit
) {
    val tokens = LocalHudGlassTokens.current
    val days = hudState.dailyForecast
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = 860.dp)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        ScreenHeaderBar(
            title = "Dự báo 7 ngày • ${hudState.locationName}",
            subtitle = hudState.weatherSourceSummary.takeIf { it.isNotBlank() }?.let { "${hudState.weatherSource.label}: $it" }
                ?: hudState.weatherSource.label,
            onBack = onBack
        )

        if (days.isEmpty()) {
            LiquidGlassSurfaceCard {
                Text(
                    "Chưa có dữ liệu 7 ngày. Hãy làm mới thời tiết khi có kết nối mạng.",
                    color = tokens.glassTextSecondary
                )
            }
            return
        }

        val globalMin = days.minOf { it.minTempC }
        val globalMax = days.maxOf { it.maxTempC }.coerceAtLeast(globalMin + 1f)

        days.forEach { day ->
            DailyForecastCard(
                point = day,
                globalMin = globalMin,
                globalMax = globalMax,
                useFahrenheit = hudState.useFahrenheit,
                windSpeedFormatted = hudState.windSpeedUnit.formatFromKmh(day.windSpeedMaxKmh)
            )
        }
    }
}

@Composable
private fun DailyForecastCard(
    point: DailyForecastPoint,
    globalMin: Float,
    globalMax: Float,
    useFahrenheit: Boolean,
    windSpeedFormatted: String
) {
    val tokens = LocalHudGlassTokens.current
    LiquidGlassSurfaceCard(cornerRadius = HudCornerRadius, contentPadding = 14.dp, accentColor = tokens.accentBlue) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1.2f)) {
                WmoWeatherIcon(point.weatherCode, isDay = true, modifier = Modifier.size(30.dp))
                Spacer(modifier = Modifier.width(10.dp))
                Column {
                    Text(point.dayLabel, style = MaterialTheme.typography.titleMedium, color = tokens.glassTextPrimary)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.WbSunny, contentDescription = null, tint = tokens.accentAmber, modifier = Modifier.size(12.dp))
                        Spacer(modifier = Modifier.width(3.dp))
                        Text(point.sunriseLabel, style = MaterialTheme.typography.bodySmall, color = tokens.glassTextSecondary)
                        Text("  •  ", style = MaterialTheme.typography.bodySmall, color = tokens.glassTextSecondary)
                        Icon(Icons.Default.NightsStay, contentDescription = null, tint = tokens.accentAmber, modifier = Modifier.size(12.dp))
                        Spacer(modifier = Modifier.width(3.dp))
                        Text(point.sunsetLabel, style = MaterialTheme.typography.bodySmall, color = tokens.glassTextSecondary)
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "${formatTempValue(point.minTempC.roundToInt(), useFahrenheit)}°",
                    color = tokens.accentCyan,
                    style = MaterialTheme.typography.titleMedium
                )
                Spacer(modifier = Modifier.width(8.dp))
                val range = (globalMax - globalMin).coerceAtLeast(1f)
                val startFrac = ((point.minTempC - globalMin) / range).coerceIn(0f, 1f)
                val endFrac = ((point.maxTempC - globalMin) / range).coerceIn(startFrac + 0.08f, 1f)
                Box(
                    modifier = Modifier
                        .width(72.dp)
                        .height(8.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(tokens.glassBorderShadow)
                ) {
                    Canvas(modifier = Modifier.matchParentSize()) {
                        drawLine(
                            brush = Brush.horizontalGradient(listOf(tokens.accentCyan, tokens.accentOrange)),
                            start = Offset(size.width * startFrac, size.height * 0.5f),
                            end = Offset(size.width * endFrac, size.height * 0.5f),
                            strokeWidth = size.height,
                            cap = StrokeCap.Round
                        )
                    }
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    "${formatTempValue(point.maxTempC.roundToInt(), useFahrenheit)}°",
                    color = tokens.accentOrange,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                "Mưa: ${point.precipitationProbMax?.let { "$it%" } ?: "--"} (${String.format(Locale.US, "%.1fmm", point.precipitationSumMm)})",
                style = MaterialTheme.typography.bodySmall,
                color = tokens.glassTextSecondary
            )
            Text(
                if (point.uvIndexMax > 0f) {
                    "UV ${String.format(Locale.US, "%.1f", point.uvIndexMax)} • Gió $windSpeedFormatted"
                } else {
                    "UV -- • Gió $windSpeedFormatted"
                },
                style = MaterialTheme.typography.bodySmall,
                color = tokens.glassTextSecondary
            )
        }
    }
}

@Composable
private fun HourlyCompactChip(point: HourlyForecastPoint, useFahrenheit: Boolean) {
    val tokens = LocalHudGlassTokens.current
    LiquidGlassSurfaceCard(
        modifier = Modifier.width(66.dp),
        cornerRadius = HudCornerRadius,
        contentPadding = 10.dp
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Text(
                text = point.hourLabel,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Medium
                ),
                color = tokens.glassTextSecondary,
                maxLines = 1
            )
            WmoWeatherIcon(point.weatherCode, point.isDay, modifier = Modifier.size(30.dp))
            Text(
                text = "${formatTempValue(point.tempC.roundToInt(), useFahrenheit)}°",
                style = MaterialTheme.typography.titleMedium.copy(
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold
                ),
                color = tokens.glassTextPrimary,
                maxLines = 1
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Icon(
                    imageVector = Icons.Default.WaterDrop,
                    contentDescription = null,
                    tint = tokens.accentBlue,
                    modifier = Modifier.size(11.dp)
                )
                Spacer(modifier = Modifier.width(2.dp))
                Text(
                    text = point.precipitationProbPercent?.let { "$it%" } ?: "--",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                    color = tokens.glassTextSecondary,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun HourlyTempChart(points: List<HourlyForecastPoint>, useFahrenheit: Boolean) {
    val tokens = LocalHudGlassTokens.current
    val temps = remember(points, useFahrenheit) {
        points.map { formatTempValue(it.tempC.roundToInt(), useFahrenheit).toFloat() }
    }
    val minT = temps.minOrNull() ?: 20f
    val maxT = (temps.maxOrNull() ?: 35f).coerceAtLeast(minT + 1f)
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(110.dp)
    ) {
        if (temps.size < 2) return@Canvas
        val path = Path()
        val fillPath = Path()
        val padY = 14.dp.toPx()
        val usableH = (size.height - padY * 2f).coerceAtLeast(10f)
        val stepX = size.width / (temps.size - 1).toFloat()

        temps.forEachIndexed { idx, t ->
            val x = idx * stepX
            val norm = (t - minT) / (maxT - minT)
            val y = (size.height - padY) - norm * usableH
            if (idx == 0) {
                path.moveTo(x, y)
                fillPath.moveTo(x, size.height)
                fillPath.lineTo(x, y)
            } else {
                path.lineTo(x, y)
                fillPath.lineTo(x, y)
            }
            if (idx == temps.lastIndex) {
                fillPath.lineTo(x, size.height)
                fillPath.close()
            }
        }
        drawPath(
            path = fillPath,
            brush = Brush.verticalGradient(listOf(tokens.accentCyan.copy(alpha = 0.35f), Color.Transparent))
        )
        drawPath(
            path = path,
            brush = Brush.horizontalGradient(listOf(tokens.accentCyan, tokens.accentOrange)),
            style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round)
        )
    }
}

@Composable
private fun WeatherDetailTile(
    icon: ImageVector,
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier,
    subValue: String? = null,
    windDirectionDeg: Int? = null
) {
    val tokens = LocalHudGlassTokens.current
    LiquidGlassSurfaceCard(
        modifier = modifier,
        cornerRadius = HudCornerRadius,
        accentColor = accent,
        strongTint = true,
        contentPadding = 14.dp
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = label, tint = accent, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium
                ),
                color = tokens.glassTextPrimary.copy(alpha = 0.85f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(modifier = Modifier.height(10.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.titleLarge.copy(
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold
            ),
            color = tokens.glassTextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (!subValue.isNullOrEmpty()) {
            Spacer(modifier = Modifier.height(3.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = subValue,
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                    color = tokens.glassTextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (windDirectionDeg != null) {
                    Spacer(modifier = Modifier.width(5.dp))
                    Icon(
                        imageVector = Icons.Default.Navigation,
                        contentDescription = null,
                        tint = tokens.glassTextSecondary,
                        modifier = Modifier
                            .size(12.dp)
                            .rotate(windDirectionDeg.toFloat())
                    )
                }
            }
        }
    }
}

@Composable
private fun SunTimesTile(
    sunriseLabel: String,
    sunsetLabel: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    val tokens = LocalHudGlassTokens.current
    LiquidGlassSurfaceCard(
        modifier = modifier,
        cornerRadius = HudCornerRadius,
        accentColor = accent,
        strongTint = true,
        contentPadding = 14.dp
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.WbTwilight, contentDescription = "Mặt trời", tint = accent, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = "Mặt trời",
                style = MaterialTheme.typography.labelMedium.copy(
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium
                ),
                color = tokens.glassTextPrimary.copy(alpha = 0.85f),
                maxLines = 1
            )
        }
        Spacer(modifier = Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Default.WbSunny,
                contentDescription = "Bình minh",
                tint = accent,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = sunriseLabel.ifBlank { "--:--" },
                style = MaterialTheme.typography.titleLarge.copy(
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold
                ),
                color = tokens.glassTextPrimary,
                maxLines = 1
            )
        }
        Spacer(modifier = Modifier.height(3.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Default.NightsStay,
                contentDescription = "Hoàng hôn",
                tint = accent.copy(alpha = 0.85f),
                modifier = Modifier.size(14.dp)
            )
            Spacer(modifier = Modifier.width(5.dp))
            Text(
                text = sunsetLabel.ifBlank { "--:--" },
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                color = tokens.glassTextSecondary,
                maxLines = 1
            )
        }
    }
}

@Composable
fun DataSourceBadge(
    source: WeatherDataSource,
    updatedAtMillis: Long,
    validAtMillis: Long = 0L,
    isStale: Boolean = false,
    sourceSummary: String = ""
) {
    val tokens = LocalHudGlassTokens.current
    val fmt = remember { SimpleDateFormat("HH:mm dd/MM", Locale.getDefault()) }
    val timePart = when {
        source == WeatherDataSource.UNAVAILABLE -> "Chưa đồng bộ"
        validAtMillis > 0L && updatedAtMillis > 0L && validAtMillis != updatedAtMillis ->
            "Hiệu lực ${fmt.format(Date(validAtMillis))} • Tải lúc ${fmt.format(Date(updatedAtMillis))}"
        validAtMillis > 0L ->
            "Hiệu lực ${fmt.format(Date(validAtMillis))}"
        updatedAtMillis > 0L ->
            "Tải lúc ${fmt.format(Date(updatedAtMillis))}"
        else -> "Chưa đồng bộ"
    }
    val sourceText = if (sourceSummary.isNotBlank() &&
        source != WeatherDataSource.UNAVAILABLE &&
        !source.label.contains(sourceSummary, ignoreCase = true)
    ) {
        "${source.label} ($sourceSummary)"
    } else {
        source.label
    }
    val staleSuffix = if (isStale && source != WeatherDataSource.UNAVAILABLE) " • Dữ liệu cũ" else ""
    val badgeRim = if (isStale || source == WeatherDataSource.UNAVAILABLE) {
        tokens.accentOrange.copy(alpha = 0.55f)
    } else {
        Color.White.copy(alpha = if (tokens.isDark) 0.24f else 0.65f)
    }
    val badgeTextColor = if (isStale || source == WeatherDataSource.UNAVAILABLE) {
        tokens.accentOrange
    } else {
        tokens.glassTextPrimary.copy(alpha = 0.88f)
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(HudCornerRadius))
            .drawWithCache {
                val strokePx = 1.dp.toPx()
                val cr = HudCornerRadius.toPx()
                onDrawBehind {
                    drawRoundRect(
                        color = tokens.glassPanelTint,
                        cornerRadius = CornerRadius(cr, cr)
                    )
                    drawRoundRect(
                        color = badgeRim,
                        topLeft = Offset(strokePx * 0.5f, strokePx * 0.5f),
                        size = Size((size.width - strokePx).coerceAtLeast(1f), (size.height - strokePx).coerceAtLeast(1f)),
                        cornerRadius = CornerRadius((cr - strokePx * 0.5f).coerceAtLeast(0f), (cr - strokePx * 0.5f).coerceAtLeast(0f)),
                        style = Stroke(width = strokePx)
                    )
                }
            }
            .padding(horizontal = 14.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        Text(
            text = "$sourceText$staleSuffix • $timePart",
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp),
            color = badgeTextColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun ScreenHeaderBar(
    title: String,
    subtitle: String? = null,
    onBack: (() -> Unit)? = null
) {
    val tokens = LocalHudGlassTokens.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (onBack != null) {
            IconButton(
                onClick = onBack,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("screen_back_button")
            ) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Quay lại",
                    tint = tokens.glassTextPrimary
                )
            }
            Spacer(modifier = Modifier.width(4.dp))
        }
        Column {
            Text(
                title,
                style = MaterialTheme.typography.titleLarge,
                color = tokens.glassTextPrimary,
                fontWeight = FontWeight.Bold
            )
            if (!subtitle.isNullOrBlank()) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = tokens.glassTextSecondary)
            }
        }
    }
}

private fun formatTempValue(tempC: Int, useFahrenheit: Boolean): Int {
    return if (useFahrenheit) ((tempC * 9f / 5f) + 32f).roundToInt() else tempC
}
