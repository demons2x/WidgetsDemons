package com.example.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Air
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Compress
import androidx.compose.material.icons.filled.NightsStay
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Thermostat
import androidx.compose.material.icons.filled.Umbrella
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material.icons.filled.WbTwilight
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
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
import com.example.model.DailyForecastPoint
import com.example.model.HourlyForecastPoint
import com.example.model.HudTelemetryMetrics
import com.example.model.HudTelemetryState
import com.example.model.WeatherDataSource
import com.example.ui.components.LiquidGlassSurfaceCard
import com.example.ui.components.WmoWeatherIcon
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
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = 860.dp)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Hero card
        LiquidGlassSurfaceCard(accentColor = tokens.accentCyan) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = hudState.locationName,
                        style = MaterialTheme.typography.headlineSmall,
                        color = tokens.glassTextPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${hudState.weatherConditionLabel} • ${if (hudState.isDay) "Ban ngày" else "Ban đêm"}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = tokens.glassTextSecondary
                    )
                }
                IconButton(
                    onClick = onRefreshWeather,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("weather_details_refresh")
                ) {
                    if (isRefreshing) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = tokens.accentCyan)
                    } else {
                        Icon(Icons.Default.Refresh, contentDescription = "Làm mới thời tiết", tint = tokens.accentCyan)
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    WmoWeatherIcon(
                        wmoCode = hudState.weatherCode,
                        isDay = hudState.isDay,
                        modifier = Modifier.size(56.dp)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    val mainTemp = hudState.currentTempC?.let { formatTempValue(it, hudState.useFahrenheit) } ?: "--"
                    val unit = if (hudState.useFahrenheit) "°F" else "°C"
                    Text(
                        text = "$mainTemp$unit",
                        style = MaterialTheme.typography.displaySmall,
                        color = tokens.glassTextPrimary,
                        fontWeight = FontWeight.Bold
                    )
                }

                Column(horizontalAlignment = Alignment.End) {
                    val hi = hudState.highTempC?.let { "${formatTempValue(it, hudState.useFahrenheit)}°" } ?: "--"
                    val lo = hudState.lowTempC?.let { "${formatTempValue(it, hudState.useFahrenheit)}°" } ?: "--"
                    val feels = hudState.apparentTempC?.let { "${formatTempValue(it.roundToInt(), hudState.useFahrenheit)}°" } ?: "--"
                    Text("Cao $hi / Thấp $lo", color = tokens.glassTextPrimary, style = MaterialTheme.typography.titleMedium)
                    Text("Cảm giác thực: $feels", color = tokens.glassTextSecondary, style = MaterialTheme.typography.bodySmall)
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            DataSourceBadge(
                source = hudState.weatherSource,
                sourceSummary = hudState.weatherSourceSummary,
                validAtMillis = hudState.weatherValidAtMillis,
                updatedAtMillis = hudState.weatherUpdatedAtMillis,
                isStale = hudState.isWeatherStale
            )
            if (!hudState.weatherError.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Lỗi cập nhật: ${hudState.weatherError}",
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.accentOrange
                )
            }

            Spacer(modifier = Modifier.height(12.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = onOpenHourly,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("open_hourly_button"),
                    colors = ButtonDefaults.buttonColors(containerColor = tokens.accentCyan)
                ) {
                    Icon(Icons.Default.Schedule, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Theo giờ (24h)")
                }
                OutlinedButton(
                    onClick = onOpenDaily,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("open_daily_button")
                ) {
                    Icon(Icons.Default.CalendarMonth, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("7 ngày tới")
                }
            }
        }

        // Core Weather Metrics Grid
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            WeatherDetailTile(
                icon = Icons.Default.WaterDrop,
                label = "Độ ẩm",
                value = hudState.humidityPercent?.let { "$it%" } ?: "--",
                accent = tokens.accentCyan,
                modifier = Modifier.weight(1f)
            )
            WeatherDetailTile(
                icon = Icons.Default.Air,
                label = "Gió",
                value = hudState.windSpeedUnit.formatFromKmh(hudState.windSpeedKmh),
                subValue = HudTelemetryMetrics.formatWindDirection(hudState.windDirectionDeg),
                accent = tokens.accentGreen,
                modifier = Modifier.weight(1f)
            )
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            WeatherDetailTile(
                icon = Icons.Default.Compress,
                label = "Áp suất khí quyển",
                value = hudState.surfacePressureHpa?.let { String.format(Locale.US, "%.0f hPa", it) } ?: "--",
                accent = tokens.accentPurple,
                modifier = Modifier.weight(1f)
            )
            WeatherDetailTile(
                icon = Icons.Default.Umbrella,
                label = "Xác suất & Lượng mưa",
                value = hudState.precipitationProbPercent?.let { "$it%" } ?: "--",
                subValue = hudState.precipitationMm?.let { String.format(Locale.US, "%.1f mm", it) } ?: "0.0 mm",
                accent = tokens.accentCyan,
                modifier = Modifier.weight(1f)
            )
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            WeatherDetailTile(
                icon = Icons.Default.WbSunny,
                label = "Chỉ số UV",
                value = hudState.uvIndex?.let { String.format(Locale.US, "%.1f", it) } ?: "--",
                subValue = HudTelemetryMetrics.formatUvCategory(hudState.uvIndex),
                accent = tokens.accentOrange,
                modifier = Modifier.weight(1f)
            )
            WeatherDetailTile(
                icon = Icons.Default.WbTwilight,
                label = "Mặt trời",
                value = "☀ ${hudState.sunriseLabel}",
                subValue = "🌙 ${hudState.sunsetLabel}",
                accent = tokens.accentOrange,
                modifier = Modifier.weight(1f)
            )
        }

        // Quick 12-hour horizontal strip
        if (hudState.hourlyForecast.isNotEmpty()) {
            LiquidGlassSurfaceCard(accentColor = tokens.accentCyan) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Diễn biến 12 giờ tới", style = MaterialTheme.typography.titleMedium, color = tokens.glassTextPrimary)
                    OutlinedButton(onClick = onOpenHourly) { Text("Chi tiết") }
                }
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    hudState.hourlyForecast.take(12).forEach { pt ->
                        HourlyCompactChip(point = pt, useFahrenheit = hudState.useFahrenheit)
                    }
                }
            }
        }

        OutlinedButton(
            onClick = onOpenLocations,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("weather_manage_locations_btn")
        ) {
            Text("Quản lý nhiều địa điểm (${hudState.savedLocations.size} đã lưu)")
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
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = 860.dp)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        ScreenHeaderBar(
            title = "Dự báo 24 giờ • ${hudState.locationName}",
            subtitle = hudState.weatherSourceSummary.takeIf { it.isNotBlank() }?.let { "${hudState.weatherSource.label}: $it" }
                ?: hudState.weatherSource.label,
            onBack = onBack
        )

        if (hours.isEmpty()) {
            LiquidGlassSurfaceCard {
                Text(
                    "Chưa có dữ liệu dự báo theo giờ. Hãy chạm Làm mới để tải dự báo từ MET Norway.",
                    color = tokens.glassTextSecondary
                )
            }
            return
        }

        // Temperature Curve Canvas Chart
        LiquidGlassSurfaceCard(accentColor = tokens.accentCyan) {
            Text("Biểu đồ nhiệt độ 24 giờ", style = MaterialTheme.typography.titleMedium, color = tokens.glassTextPrimary)
            Spacer(modifier = Modifier.height(10.dp))
            HourlyTempChart(points = hours, useFahrenheit = hudState.useFahrenheit)
        }

        hours.forEach { pt ->
            LiquidGlassSurfaceCard(contentPadding = 12.dp, accentColor = tokens.accentCyan) {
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
                    Text(
                        text = "💧 ${pt.precipitationProbPercent}%",
                        style = MaterialTheme.typography.bodyMedium,
                        color = tokens.accentCyan,
                        modifier = Modifier.weight(0.9f)
                    )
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
    LiquidGlassSurfaceCard(contentPadding = 14.dp, accentColor = tokens.accentCyan) {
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
                    Text(
                        "☀ ${point.sunriseLabel}  •  🌙 ${point.sunsetLabel}",
                        style = MaterialTheme.typography.bodySmall,
                        color = tokens.glassTextSecondary
                    )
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
            Text("Mưa: ${point.precipitationProbMax}% (${String.format(Locale.US, "%.1fmm", point.precipitationSumMm)})", style = MaterialTheme.typography.bodySmall, color = tokens.glassTextSecondary)
            Text("UV ${String.format(Locale.US, "%.1f", point.uvIndexMax)} • Gió $windSpeedFormatted", style = MaterialTheme.typography.bodySmall, color = tokens.glassTextSecondary)
        }
    }
}

@Composable
private fun HourlyCompactChip(point: HourlyForecastPoint, useFahrenheit: Boolean) {
    val tokens = LocalHudGlassTokens.current
    LiquidGlassSurfaceCard(cornerRadius = 16.dp, contentPadding = 10.dp) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(point.hourLabel, style = MaterialTheme.typography.labelMedium, color = tokens.glassTextSecondary)
            WmoWeatherIcon(point.weatherCode, point.isDay, modifier = Modifier.size(24.dp))
            Text(
                "${formatTempValue(point.tempC.roundToInt(), useFahrenheit)}°",
                style = MaterialTheme.typography.titleMedium,
                color = tokens.glassTextPrimary,
                fontWeight = FontWeight.Bold
            )
            Text("💧${point.precipitationProbPercent}%", style = MaterialTheme.typography.labelSmall, color = tokens.accentCyan)
        }
    }
}

@Composable
private fun HourlyTempChart(points: List<HourlyForecastPoint>, useFahrenheit: Boolean) {
    val tokens = LocalHudGlassTokens.current
    val temps = points.map { formatTempValue(it.tempC.roundToInt(), useFahrenheit).toFloat() }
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
    subValue: String? = null
) {
    val tokens = LocalHudGlassTokens.current
    LiquidGlassSurfaceCard(modifier = modifier, accentColor = accent, contentPadding = 14.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = label, tint = accent, modifier = Modifier.size(20.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text(label, style = MaterialTheme.typography.labelMedium, color = tokens.glassTextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(value, style = MaterialTheme.typography.titleLarge, color = tokens.glassTextPrimary, fontWeight = FontWeight.Bold)
        if (!subValue.isNullOrBlank()) {
            Text(subValue, style = MaterialTheme.typography.bodySmall, color = tokens.glassTextSecondary)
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
    val badgeColor = when {
        source == WeatherDataSource.UNAVAILABLE -> tokens.accentOrange
        isStale || source == WeatherDataSource.CACHED_OFFLINE -> tokens.accentOrange
        source == WeatherDataSource.MET_NORWAY_PRIMARY -> tokens.accentCyan
        source == WeatherDataSource.OPEN_METEO_FALLBACK -> tokens.accentPurple
        source == WeatherDataSource.HONOR_SYSTEM_WEATHER -> tokens.accentOrange
        source == WeatherDataSource.MULTI_SOURCE_CONSENSUS -> tokens.accentGreen
        source == WeatherDataSource.LIVE_OPEN_METEO -> tokens.accentPurple
        source == WeatherDataSource.FORECAST_FALLBACK -> tokens.accentCyan
        else -> tokens.accentCyan
    }
    val fmt = SimpleDateFormat("HH:mm dd/MM", Locale.getDefault())
    val fetchVerb = if (source == WeatherDataSource.HONOR_SYSTEM_WEATHER) "Đọc offline" else "Tải"
    val timePart = when {
        source == WeatherDataSource.UNAVAILABLE -> "Chưa đồng bộ"
        validAtMillis > 0L && updatedAtMillis > 0L && validAtMillis != updatedAtMillis ->
            "Hiệu lực ${fmt.format(Date(validAtMillis))} • $fetchVerb ${fmt.format(Date(updatedAtMillis))}"
        validAtMillis > 0L ->
            "Hiệu lực ${fmt.format(Date(validAtMillis))}"
        updatedAtMillis > 0L ->
            "$fetchVerb ${fmt.format(Date(updatedAtMillis))}"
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
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(badgeColor.copy(alpha = 0.16f))
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "$sourceText$staleSuffix • $timePart",
            style = MaterialTheme.typography.labelSmall,
            color = badgeColor,
            maxLines = 2,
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
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Quay lại", tint = tokens.glassTextPrimary)
            }
            Spacer(modifier = Modifier.width(4.dp))
        }
        Column {
            Text(title, style = MaterialTheme.typography.titleLarge, color = tokens.glassTextPrimary, fontWeight = FontWeight.Bold)
            if (!subtitle.isNullOrBlank()) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = tokens.glassTextSecondary)
            }
        }
    }
}

private fun formatTempValue(tempC: Int, useFahrenheit: Boolean): Int {
    return if (useFahrenheit) ((tempC * 9f / 5f) + 32f).roundToInt() else tempC
}
