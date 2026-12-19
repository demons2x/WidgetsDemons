package com.example.weather

import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import com.example.model.FullWeatherBundle
import com.example.model.WeatherDataSource
import java.util.Calendar
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Reads local weather telemetry exposed by Honor MagicOS (`com.hihonor.android.totemweather`)
 * or Huawei EMUI (`com.huawei.android.totemweather`) system weather providers when online APIs
 * are unreachable or offline.
 *
 * All queries are strictly best-effort and fail gracefully if the OEM provider restricts third-party access.
 */
object HonorSystemWeatherReader {

    private val WEATHER_PACKAGES = listOf(
        "com.hihonor.android.totemweather",
        "com.huawei.android.totemweather"
    )

    private val KNOWN_URIS = listOf(
        "content://com.hihonor.android.totemweather.provider/weather",
        "content://com.hihonor.android.totemweather.provider/weather_info",
        "content://com.hihonor.android.totemweather.provider/city_info",
        "content://com.hihonor.android.totemweather.WeatherProvider/weather",
        "content://com.hihonor.android.totemweather/weather",
        "content://com.hihonor.android.totemweather/weather_info",
        "content://com.huawei.android.totemweather.provider/weather",
        "content://com.huawei.android.totemweather.provider/weather_info",
        "content://com.huawei.android.totemweather/weather"
    )

    private val DYNAMIC_PATHS = listOf(
        "weather",
        "weather_info",
        "current_weather",
        "city_info"
    )

    fun readFromSystemWeather(
        context: Context,
        nowMillis: Long = System.currentTimeMillis()
    ): FullWeatherBundle? {
        val appContext = context.applicationContext
        val candidateUris = buildCandidateUris(appContext)
        if (candidateUris.isEmpty()) return null
        val isDayFallback = Calendar.getInstance().get(Calendar.HOUR_OF_DAY) in 6..17

        for (uriStr in candidateUris) {
            val bundle = runCatching {
                val uri = Uri.parse(uriStr)
                appContext.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                    if (!cursor.moveToFirst()) return@use null
                    val colNames = cursor.columnNames ?: return@use null
                    do {
                        val row = LinkedHashMap<String, String?>(colNames.size)
                        for (i in colNames.indices) {
                            val name = colNames[i] ?: continue
                            val valStr = runCatching { cursor.getString(i) }.getOrNull()
                            row[name.lowercase(Locale.US)] = valStr
                        }
                        val parsed = parseTotemWeatherRow(
                            columns = row,
                            isDayFallback = isDayFallback,
                            nowMillis = nowMillis
                        )
                        if (parsed != null) return@use parsed
                    } while (cursor.moveToNext())
                    null
                }
            }.getOrNull()
            if (bundle != null) return bundle
        }
        return null
    }

    internal fun buildCandidateUris(context: Context): List<String> {
        val pm = context.packageManager ?: return emptyList()
        val exposedAuthorities = resolveReadableAuthorities(pm)
        if (exposedAuthorities.isEmpty()) return emptyList()

        val ordered = LinkedHashSet<String>()
        for (uriStr in KNOWN_URIS) {
            val auth = runCatching { Uri.parse(uriStr).authority }.getOrNull()
            if (auth != null && auth in exposedAuthorities) {
                ordered.add(uriStr)
            }
        }
        for (auth in exposedAuthorities) {
            for (path in DYNAMIC_PATHS) {
                ordered.add("content://$auth/$path")
            }
            ordered.add("content://$auth")
        }
        return ordered.toList()
    }

    private fun resolveReadableAuthorities(pm: PackageManager): Set<String> {
        val resolved = LinkedHashSet<String>()
        val checkedAuthorities = HashSet<String>()

        for (uriStr in KNOWN_URIS) {
            val auth = runCatching { Uri.parse(uriStr).authority }.getOrNull() ?: continue
            if (checkedAuthorities.add(auth) && isProviderExposed(pm, auth)) {
                resolved.add(auth)
            }
        }

        for (pkg in WEATHER_PACKAGES) {
            val providers = runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getPackageInfo(
                        pkg,
                        PackageManager.PackageInfoFlags.of(PackageManager.GET_PROVIDERS.toLong())
                    ).providers
                } else {
                    @Suppress("DEPRECATION")
                    pm.getPackageInfo(pkg, PackageManager.GET_PROVIDERS).providers
                }
            }.getOrNull() ?: continue

            for (info in providers) {
                if (!info.exported) continue
                val rawAuth = info.authority ?: continue
                rawAuth.split(';').forEach { auth ->
                    val trimmed = auth.trim()
                    if (trimmed.isNotBlank() && checkedAuthorities.add(trimmed) && isProviderExposed(pm, trimmed)) {
                        resolved.add(trimmed)
                    }
                }
            }
        }
        return resolved
    }

    private fun isProviderExposed(pm: PackageManager, authority: String): Boolean {
        val info = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.resolveContentProvider(
                    authority,
                    PackageManager.ComponentInfoFlags.of(0L)
                )
            } else {
                @Suppress("DEPRECATION")
                pm.resolveContentProvider(authority, 0)
            }
        }.getOrNull() ?: return false
        return info.exported
    }

    internal fun parseTotemWeatherRow(
        columns: Map<String, String?>,
        isDayFallback: Boolean = true,
        nowMillis: Long = System.currentTimeMillis()
    ): FullWeatherBundle? {
        val normalized = columns.entries.associate { (k, v) ->
            k.trim().lowercase(Locale.US) to v?.trim()
        }

        val unitRaw = firstNonBlank(
            normalized,
            "temp_unit", "unit", "temperature_unit"
        )?.uppercase(Locale.US)
        val isFahrenheitSource = unitRaw == "F" || unitRaw == "FAHRENHEIT" || unitRaw == "1"

        val currentRaw = firstFloat(
            normalized,
            "current_temperature", "curr_temp", "current_temp", "temperature",
            "temp", "weather_temp", "now_temp", "cur_temp"
        ) ?: return null

        val currentC = normalizeTempCelsius(currentRaw, isFahrenheitSource)
        if (currentC !in -60.0..65.0) return null

        val highRaw = firstFloat(
            normalized,
            "high_temp", "temp_high", "max_temp", "high_temperature", "day_high_temp"
        )
        val lowRaw = firstFloat(
            normalized,
            "low_temp", "temp_low", "min_temp", "low_temperature", "day_low_temp"
        )
        val currentInt = currentC.roundToInt()
        val highInt = highRaw?.let { normalizeTempCelsius(it, isFahrenheitSource).roundToInt() }
            ?.let { maxOf(currentInt, it) }
        val lowInt = lowRaw?.let { normalizeTempCelsius(it, isFahrenheitSource).roundToInt() }
            ?.let { minOf(currentInt, it) }

        val humidity = firstFloat(
            normalized,
            "humidity", "relative_humidity", "humi"
        )?.roundToInt()?.takeIf { it in 0..100 }

        val windSpeed = firstFloat(
            normalized,
            "wind_speed", "wind_power", "windspeed"
        )?.takeIf { it.isFinite() && it in 0f..250f }

        val pressure = firstFloat(
            normalized,
            "pressure", "air_pressure", "surface_pressure"
        )?.takeIf { it.isFinite() && it in 850f..1085f }

        val uv = firstFloat(normalized, "uv_index", "uv")?.takeIf { it.isFinite() && it in 0f..18f }

        val isDayCol = firstNonBlank(normalized, "is_day", "day_night", "isday")
        val isDay = when (isDayCol?.lowercase(Locale.US)) {
            "0", "false", "night" -> false
            "1", "true", "day" -> true
            else -> isDayFallback
        }

        val codeInt = firstInt(
            normalized,
            "weather_icon", "weather_id", "weather_type", "weather_code", "icon_id", "condition_code"
        )
        val descText = firstNonBlank(
            normalized,
            "weather_desc", "weather_text", "condition", "weather_condition", "description", "weather_name"
        )

        val wmoCode = resolveTotemWmoCodeOrNull(codeInt, descText) ?: return null
        val conditionLabel = OpenMeteoWeatherClient.mapWmoCodeToVietnamese(wmoCode, isDay)

        val rowTimestampRaw = firstNonBlank(
            normalized,
            "update_time", "last_update", "updated_at", "timestamp", "obs_time", "publish_time"
        )?.toLongOrNull()
        val validAtMillis = when {
            rowTimestampRaw == null || rowTimestampRaw <= 0L -> nowMillis
            rowTimestampRaw < 10_000_000_000L -> rowTimestampRaw * 1000L // seconds -> millis
            else -> rowTimestampRaw
        }
        if ((nowMillis - validAtMillis) > WeatherQualityValidator.OFFLINE_SYSTEM_MAX_PAST_AGE_MS ||
            (validAtMillis - nowMillis) > WeatherQualityValidator.OBSERVATION_MAX_FUTURE_LEAD_MS
        ) {
            return null
        }

        val sunrise = firstNonBlank(normalized, "sunrise", "sunrise_time")?.take(5)?.ifBlank { "--:--" } ?: "--:--"
        val sunset = firstNonBlank(normalized, "sunset", "sunset_time")?.take(5)?.ifBlank { "--:--" } ?: "--:--"

        return FullWeatherBundle(
            currentTempC = currentInt,
            apparentTempC = null,
            highTempC = highInt,
            lowTempC = lowInt,
            humidityPercent = humidity,
            windSpeedKmh = windSpeed,
            windDirectionDeg = null,
            surfacePressureHpa = pressure,
            precipitationProbPercent = null,
            precipitationMm = null,
            uvIndex = uv,
            sunriseLabel = sunrise,
            sunsetLabel = sunset,
            weatherCode = wmoCode,
            isDay = isDay,
            conditionLabel = conditionLabel,
            source = WeatherDataSource.HONOR_SYSTEM_WEATHER,
            hourly = emptyList(),
            daily = emptyList(),
            validAtMillis = validAtMillis,
            fetchedAtMillis = nowMillis
        )
    }

    internal fun resolveTotemWmoCodeOrNull(iconCode: Int?, description: String?): Int? {
        val desc = description?.lowercase(Locale.ROOT).orEmpty()
        if (desc.isNotBlank()) {
            when {
                desc.contains("thunder") || desc.contains("dông") || desc.contains("giông") || desc.contains("sấm") -> return 95
                desc.contains("heavy rain") || desc.contains("mưa lớn") || desc.contains("mưa to") || desc.contains("bão") -> return 65
                desc.contains("drizzle") || desc.contains("phùn") || desc.contains("light rain") || desc.contains("mưa nhỏ") || desc.contains("mưa nhẹ") -> return 53
                desc.contains("rain") || desc.contains("shower") || desc.contains("mưa") -> return 61
                desc.contains("snow") || desc.contains("tuyết") -> return 73
                desc.contains("fog") || desc.contains("mist") || desc.contains("haze") || desc.contains("sương") -> return 45
                desc.contains("overcast") || desc.contains("nhiều mây") || desc.contains("u ám") -> return 3
                desc.contains("cloud") || desc.contains("mây") -> return 2
                desc.contains("clear") || desc.contains("sunny") || desc.contains("quang") || desc.contains("nắng") -> return 0
            }
        }
        return when (iconCode) {
            0, 1, 30, 31 -> 0
            2, 3, 4 -> 2
            5, 6, 7, 8 -> 3
            9, 10 -> 65
            11, 12, 13 -> 95
            14, 15, 16 -> 61
            17, 18, 19, 20 -> 73
            21, 22, 23 -> 45
            else -> null
        }
    }

    internal fun resolveTotemWmoCode(iconCode: Int?, description: String?): Int {
        return resolveTotemWmoCodeOrNull(iconCode, description) ?: 2
    }

    private fun normalizeTempCelsius(raw: Float, isFahrenheit: Boolean): Double {
        val adjusted = if (raw > 140f || raw < -100f) raw / 10.0 else raw.toDouble()
        return if (isFahrenheit) (adjusted - 32.0) * 5.0 / 9.0 else adjusted
    }

    private fun firstNonBlank(map: Map<String, String?>, vararg keys: String): String? {
        for (key in keys) {
            val v = map[key]
            if (!v.isNullOrBlank() && !v.equals("null", ignoreCase = true)) return v
        }
        return null
    }

    private fun firstFloat(map: Map<String, String?>, vararg keys: String): Float? {
        for (key in keys) {
            val v = map[key] ?: continue
            val cleaned = v.replace("°C", "", ignoreCase = true)
                .replace("°F", "", ignoreCase = true)
                .replace("°", "")
                .replace("%", "")
                .trim()
            cleaned.toFloatOrNull()?.let { return it }
        }
        return null
    }

    private fun firstInt(map: Map<String, String?>, vararg keys: String): Int? {
        for (key in keys) {
            val v = map[key] ?: continue
            v.trim().toIntOrNull()?.let { return it }
        }
        return null
    }
}
