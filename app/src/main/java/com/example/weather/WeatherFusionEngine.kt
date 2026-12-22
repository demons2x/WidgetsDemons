package com.example.weather

import android.content.Context
import com.example.data.WeatherServiceClient
import com.example.model.DailyForecastPoint
import com.example.model.FullWeatherBundle
import com.example.model.HourlyForecastPoint
import com.example.model.WeatherDataSource
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

data class WeatherSourceSignal(
    val sourceId: String,
    val weight: Float,
    val isObservation: Boolean = false,
    val tempC: Float? = null,
    val apparentTempC: Float? = null,
    val humidityPercent: Int? = null,
    val windSpeedKmh: Float? = null,
    val windDirectionDeg: Int? = null,
    val pressureHpa: Float? = null,
    val precipMm: Float? = null,
    val precipProbPercent: Int? = null,
    val uvIndex: Float? = null,
    val weatherCode: Int,
    val cloudCoverPercent: Float? = null,
    val isDay: Boolean? = null,
    val isCloseRecentMetarWithWx: Boolean = false
)

/**
 * Battery-aware Coordinate Weather Provider Engine:
 * 1. Cache-first per source TTL when `!forceRefresh`:
 *    - WeatherAPI.com: 30 minutes
 *    - MET Norway: 60 minutes
 *    - Open-Meteo: 60 minutes
 * 2. Strict single-source sequential fallback (stops on first valid source, NO averaging):
 *    WeatherAPI.com (PRIMARY) -> MET Norway (SECONDARY) -> Open-Meteo best_match (TERTIARY).
 * 3. Per-source exponential backoff on error so failing providers are not hammered,
 *    automatically returning to WeatherAPI.com once backoff elapses or it recovers.
 * Retains [fuseWeatherData] / [resolveConsensusWmoCode] / [WeatherRegime] untouched.
 */
object WeatherFusionEngine {

    private const val WEATHER_API_TIMEOUT_MS = 3_500L
    private const val MET_NORWAY_TIMEOUT_MS = 3_000L
    private const val OPEN_METEO_TIMEOUT_MS = 3_000L

    internal const val WEATHER_API_CACHE_TTL_MS = 30L * 60_000L
    internal const val MET_NORWAY_CACHE_TTL_MS = 60L * 60_000L
    internal const val OPEN_METEO_CACHE_TTL_MS = 60L * 60_000L
    internal const val WEATHER_CACHE_TTL_MS = WEATHER_API_CACHE_TTL_MS

    private const val BACKOFF_BASE_MS = 60_000L
    private const val BACKOFF_MAX_MS = 30L * 60_000L
    private const val AUTH_BACKOFF_MS = 30L * 60_000L
    private const val RATE_LIMIT_BACKOFF_MS = 15L * 60_000L

    private data class CoordinateCacheEntry(
        val requestedLatitude: Double,
        val requestedLongitude: Double,
        val bundle: FullWeatherBundle
    )

    private data class ProviderBackoffState(
        val consecutiveFailures: Int = 0,
        val nextRetryAtMillis: Long = 0L
    )

    private val cacheLock = Any()
    private val coordinateCache = LinkedHashMap<String, CoordinateCacheEntry>()
    private val providerBackoff = HashMap<WeatherDataSource, ProviderBackoffState>()

    private enum class WeatherRegime {
        DRY,
        FOG,
        DRIZZLE,
        RAIN,
        HEAVY_RAIN,
        SNOW,
        THUNDER
    }

    internal fun clearCacheForTests() {
        synchronized(cacheLock) {
            coordinateCache.clear()
            providerBackoff.clear()
        }
    }

    fun invalidateCoordinateCache() {
        synchronized(cacheLock) {
            coordinateCache.clear()
        }
    }

    internal fun cacheTtlForSource(source: WeatherDataSource): Long = when (source) {
        WeatherDataSource.WEATHER_API_PRIMARY -> WEATHER_API_CACHE_TTL_MS
        WeatherDataSource.MET_NORWAY_PRIMARY,
        WeatherDataSource.FORECAST_FALLBACK -> MET_NORWAY_CACHE_TTL_MS
        WeatherDataSource.OPEN_METEO_FALLBACK,
        WeatherDataSource.LIVE_OPEN_METEO -> OPEN_METEO_CACHE_TTL_MS
        else -> WEATHER_CACHE_TTL_MS
    }

    private fun isProviderInBackoff(source: WeatherDataSource, nowMillis: Long): Boolean {
        synchronized(cacheLock) {
            val state = providerBackoff[source] ?: return false
            return nowMillis < state.nextRetryAtMillis
        }
    }

    private fun recordProviderSuccess(source: WeatherDataSource) {
        synchronized(cacheLock) {
            providerBackoff.remove(source)
        }
    }

    private fun recordProviderFailure(
        source: WeatherDataSource,
        nowMillis: Long,
        httpCode: Int? = null
    ) {
        synchronized(cacheLock) {
            val prev = providerBackoff[source]?.consecutiveFailures ?: 0
            val nextFailures = (prev + 1).coerceAtMost(8)
            val delayMs = when (httpCode) {
                401, 403 -> AUTH_BACKOFF_MS
                429 -> RATE_LIMIT_BACKOFF_MS
                else -> {
                    val multiplier = 1L shl (nextFailures - 1).coerceAtMost(5)
                    (BACKOFF_BASE_MS * multiplier).coerceAtMost(BACKOFF_MAX_MS)
                }
            }
            providerBackoff[source] = ProviderBackoffState(
                consecutiveFailures = nextFailures,
                nextRetryAtMillis = nowMillis + delayMs
            )
        }
    }

    private fun cacheKey(latitude: Double, longitude: Double): String {
        val latRounded = (latitude * 100.0).roundToInt()
        val lonRounded = (longitude * 100.0).roundToInt()
        return "${latRounded}_${lonRounded}"
    }

    private fun getCachedBundle(latitude: Double, longitude: Double, nowMillis: Long): FullWeatherBundle? {
        val key = cacheKey(latitude, longitude)
        synchronized(cacheLock) {
            val entry = coordinateCache[key] ?: return null
            if (!WeatherQualityValidator.isSameWeatherArea(
                    latitude,
                    longitude,
                    entry.requestedLatitude,
                    entry.requestedLongitude
                )
            ) {
                coordinateCache.remove(key)
                return null
            }
            val fetchAge = nowMillis - entry.bundle.fetchedAtMillis
            val ttlMs = cacheTtlForSource(entry.bundle.source)
            if (fetchAge !in 0L until ttlMs) {
                return null
            }
            val validation = WeatherQualityValidator.validateBundle(
                bundle = entry.bundle,
                requestedLatitude = latitude,
                requestedLongitude = longitude,
                nowMillis = nowMillis
            )
            return when (validation) {
                is WeatherValidationResult.Valid -> validation.bundle
                is WeatherValidationResult.Invalid -> {
                    coordinateCache.remove(key)
                    null
                }
            }
        }
    }

    private fun putCachedBundle(latitude: Double, longitude: Double, bundle: FullWeatherBundle) {
        val key = cacheKey(latitude, longitude)
        synchronized(cacheLock) {
            if (coordinateCache.size >= 16) {
                val oldestKey = coordinateCache.keys.firstOrNull()
                if (oldestKey != null) coordinateCache.remove(oldestKey)
            }
            coordinateCache[key] = CoordinateCacheEntry(
                requestedLatitude = latitude,
                requestedLongitude = longitude,
                bundle = bundle
            )
        }
    }

    suspend fun fetchAndFuseWeather(
        latitude: Double,
        longitude: Double,
        forceRefresh: Boolean,
        @Suppress("UNUSED_PARAMETER") appContext: Context? = null
    ): FullWeatherBundle {
        return fetchSequentialWithFallback(
            latitude = latitude,
            longitude = longitude,
            forceRefresh = forceRefresh,
            nowMillis = { System.currentTimeMillis() },
            primaryWeatherApi = {
                if (!WeatherApiComClient.isKeyConfigured()) {
                    recordProviderFailure(WeatherDataSource.WEATHER_API_PRIMARY, System.currentTimeMillis(), httpCode = 401)
                    null
                } else {
                    withTimeoutOrNull(WEATHER_API_TIMEOUT_MS) {
                        runCatching {
                            WeatherApiComClient.fetchForecastWithMetadata(
                                latitude = latitude,
                                longitude = longitude,
                                forceRefresh = forceRefresh
                            ).bundle
                        }.onFailure { err ->
                            val httpCode = (err as? WeatherApiFetchException)?.httpCode
                            recordProviderFailure(
                                WeatherDataSource.WEATHER_API_PRIMARY,
                                System.currentTimeMillis(),
                                httpCode = httpCode
                            )
                            WeatherQualityValidator.logRejection(
                                "WeatherAPI.com",
                                err.message ?: err.javaClass.simpleName
                            )
                        }.getOrNull()
                    }
                }
            },
            secondaryMetNorway = {
                withTimeoutOrNull(MET_NORWAY_TIMEOUT_MS) {
                    runCatching {
                        WeatherServiceClient.fetchWeatherBundleWithMetadata(
                            latitude = latitude,
                            longitude = longitude,
                            forceRefresh = forceRefresh
                        ).bundle
                    }.onFailure { err ->
                        recordProviderFailure(WeatherDataSource.MET_NORWAY_PRIMARY, System.currentTimeMillis())
                        WeatherQualityValidator.logRejection(
                            "MET Norway",
                            err.message ?: err.javaClass.simpleName
                        )
                    }.getOrNull()
                }
            },
            tertiaryOpenMeteo = {
                withTimeoutOrNull(OPEN_METEO_TIMEOUT_MS) {
                    runCatching {
                        OpenMeteoWeatherClient.fetchOpenMeteoWithMetadata(
                            latitude = latitude,
                            longitude = longitude,
                            forceRefresh = forceRefresh,
                            model = "best_match"
                        ).bundle
                    }.onFailure { err ->
                        recordProviderFailure(WeatherDataSource.OPEN_METEO_FALLBACK, System.currentTimeMillis())
                        WeatherQualityValidator.logRejection(
                            "Open-Meteo best_match",
                            err.message ?: err.javaClass.simpleName
                        )
                    }.getOrNull()
                }
            },
            weatherApiConfigured = WeatherApiComClient.isKeyConfigured()
        )
    }

    internal suspend fun fetchSequentialWithFallback(
        latitude: Double,
        longitude: Double,
        forceRefresh: Boolean,
        nowMillis: () -> Long = { System.currentTimeMillis() },
        primaryWeatherApi: suspend () -> FullWeatherBundle? = { null },
        secondaryMetNorway: suspend () -> FullWeatherBundle?,
        tertiaryOpenMeteo: suspend () -> FullWeatherBundle?,
        weatherApiConfigured: Boolean = true
    ): FullWeatherBundle {
        val startNow = nowMillis()
        if (!forceRefresh) {
            getCachedBundle(latitude, longitude, startNow)?.let { return it }
        }

        val rejectionReasons = ArrayList<String>(3)

        fun tryAcceptBundle(
            candidate: FullWeatherBundle?,
            sourceName: String,
            resolvedSource: WeatherDataSource,
            sourceSummary: String
        ): FullWeatherBundle? {
            if (candidate == null) {
                rejectionReasons.add("$sourceName: không phản hồi hoặc thiếu dữ liệu")
                WeatherQualityValidator.logRejection(sourceName, "null/missing response")
                return null
            }
            val fetchNow = nowMillis()
            val normalized = candidate.copy(
                source = resolvedSource,
                sourceSummary = sourceSummary,
                fetchedAtMillis = fetchNow
            )
            return when (val check = WeatherQualityValidator.validateBundle(
                bundle = normalized,
                requestedLatitude = latitude,
                requestedLongitude = longitude,
                nowMillis = fetchNow
            )) {
                is WeatherValidationResult.Valid -> {
                    recordProviderSuccess(resolvedSource)
                    putCachedBundle(latitude, longitude, check.bundle)
                    check.bundle
                }
                is WeatherValidationResult.Invalid -> {
                    val safeReason = WeatherQualityValidator.sanitizeDiagnosticMessage(check.reason)
                    recordProviderFailure(resolvedSource, fetchNow)
                    rejectionReasons.add("$sourceName: $safeReason")
                    WeatherQualityValidator.logRejection(sourceName, safeReason)
                    null
                }
            }
        }

        // 1. PRIMARY: WeatherAPI.com (30m cache; skipped cleanly if key missing or in backoff unless forceRefresh)
        if (!weatherApiConfigured) {
            rejectionReasons.add("WeatherAPI.com: chưa cấu hình WEATHER_API_KEY")
        } else if (!forceRefresh && isProviderInBackoff(WeatherDataSource.WEATHER_API_PRIMARY, startNow)) {
            rejectionReasons.add("WeatherAPI.com: đang tạm nghỉ backoff")
        } else {
            val candidate = primaryWeatherApi()
            val afterPrimaryNow = nowMillis()
            if (candidate == null && !isProviderInBackoff(WeatherDataSource.WEATHER_API_PRIMARY, afterPrimaryNow)) {
                recordProviderFailure(WeatherDataSource.WEATHER_API_PRIMARY, afterPrimaryNow)
            }
            tryAcceptBundle(
                candidate = candidate,
                sourceName = "WeatherAPI.com",
                resolvedSource = WeatherDataSource.WEATHER_API_PRIMARY,
                sourceSummary = "WeatherAPI.com"
            )?.let { return it }
        }

        // 2. SECONDARY: MET Norway Locationforecast (60m cache)
        if (!forceRefresh && isProviderInBackoff(WeatherDataSource.MET_NORWAY_PRIMARY, nowMillis())) {
            rejectionReasons.add("MET Norway: đang tạm nghỉ backoff")
        } else {
            val candidate = secondaryMetNorway()
            val afterMetNow = nowMillis()
            if (candidate == null && !isProviderInBackoff(WeatherDataSource.MET_NORWAY_PRIMARY, afterMetNow)) {
                recordProviderFailure(WeatherDataSource.MET_NORWAY_PRIMARY, afterMetNow)
            }
            tryAcceptBundle(
                candidate = candidate,
                sourceName = "MET Norway",
                resolvedSource = WeatherDataSource.MET_NORWAY_PRIMARY,
                sourceSummary = "MET Norway"
            )?.let { return it }
        }

        // 3. TERTIARY: Open-Meteo best_match (60m cache)
        if (!forceRefresh && isProviderInBackoff(WeatherDataSource.OPEN_METEO_FALLBACK, nowMillis())) {
            rejectionReasons.add("Open-Meteo best_match: đang tạm nghỉ backoff")
        } else {
            val candidate = tertiaryOpenMeteo()
            val afterOmNow = nowMillis()
            if (candidate == null && !isProviderInBackoff(WeatherDataSource.OPEN_METEO_FALLBACK, afterOmNow)) {
                recordProviderFailure(WeatherDataSource.OPEN_METEO_FALLBACK, afterOmNow)
            }
            tryAcceptBundle(
                candidate = candidate,
                sourceName = "Open-Meteo best_match",
                resolvedSource = WeatherDataSource.OPEN_METEO_FALLBACK,
                sourceSummary = "Open-Meteo best_match"
            )?.let { return it }
        }

        val detail = rejectionReasons.joinToString(" | ").ifBlank {
            "Không thể kết nối các nguồn dữ liệu thời tiết"
        }
        throw IllegalStateException("Không thể lấy dữ liệu thời tiết hợp lệ ($detail)")
    }

    fun fuseWeatherData(
        signals: List<WeatherSourceSignal>,
        ecmwfBundle: FullWeatherBundle? = null,
        metNorwayBundle: FullWeatherBundle? = null,
        openMeteoBestBundle: FullWeatherBundle? = null,
        nowMillis: Long = System.currentTimeMillis()
    ): FullWeatherBundle {
        require(signals.isNotEmpty()) { "At least one weather signal is required" }

        val templateBundle = ecmwfBundle ?: openMeteoBestBundle ?: metNorwayBundle

        val isDay = resolveConsensusIsDay(signals, templateBundle?.isDay ?: true)
        val consensusWmo = resolveConsensusWmoCode(signals)
        val conditionLabel = OpenMeteoWeatherClient.mapWmoCodeToVietnamese(consensusWmo, isDay)

        val currentTempFloat = trimmedWeightedMean(
            values = signals.mapNotNull { sig -> sig.tempC?.let { it to sig.weight } },
            outlierDelta = 4.0f
        ) ?: templateBundle?.currentTempC?.toFloat()
            ?: throw IllegalArgumentException("Không có tín hiệu nhiệt độ hợp lệ")
        val currentTempC = currentTempFloat.roundToInt()

        val apparentTempC = trimmedWeightedMean(
            values = signals.mapNotNull { sig -> sig.apparentTempC?.let { it to sig.weight } },
            outlierDelta = 5.0f
        ) ?: templateBundle?.apparentTempC

        val humidityPercent = (trimmedWeightedMean(
            values = signals.mapNotNull { sig -> sig.humidityPercent?.toFloat()?.let { it to sig.weight } },
            outlierDelta = 25f
        )?.roundToInt() ?: templateBundle?.humidityPercent)?.coerceIn(0, 100)

        val windSpeedKmh = (trimmedWeightedMean(
            values = signals.mapNotNull { sig -> sig.windSpeedKmh?.let { it to sig.weight } },
            outlierDelta = 22f
        ) ?: templateBundle?.windSpeedKmh)?.coerceAtLeast(0f)

        val windDirectionDeg = weightedVectorDirection(
            signals.mapNotNull { sig -> sig.windDirectionDeg?.let { it to sig.weight } }
        ) ?: templateBundle?.windDirectionDeg

        val pressureHpa = trimmedWeightedMean(
            values = signals.mapNotNull { sig -> sig.pressureHpa?.let { it to sig.weight } },
            outlierDelta = 12f
        ) ?: templateBundle?.surfacePressureHpa

        val uvIndex = (weightedMean(
            signals.mapNotNull { sig -> sig.uvIndex?.let { it to sig.weight } }
        ) ?: templateBundle?.uvIndex)?.coerceAtLeast(0f)

        val precipMm = (weightedMean(
            signals.mapNotNull { sig -> sig.precipMm?.let { it to sig.weight } }
        ) ?: templateBundle?.precipitationMm)?.coerceAtLeast(0f)

        val precipProb = (weightedMean(
            signals.mapNotNull { sig -> sig.precipProbPercent?.toFloat()?.let { it to sig.weight } }
        )?.roundToInt() ?: templateBundle?.precipitationProbPercent)
            ?.coerceIn(0, 100)

        val fusedHourly = fuseHourlyForecasts(
            ecmwfHourly = ecmwfBundle?.hourly.orEmpty(),
            metNorwayHourly = metNorwayBundle?.hourly.orEmpty(),
            openMeteoBestHourly = openMeteoBestBundle?.hourly.orEmpty()
        )
        val fusedDaily = fuseDailyForecasts(
            ecmwfDaily = ecmwfBundle?.daily.orEmpty(),
            metNorwayDaily = metNorwayBundle?.daily.orEmpty(),
            openMeteoBestDaily = openMeteoBestBundle?.daily.orEmpty()
        )

        val todayDaily = fusedDaily.firstOrNull()
        val rawHigh = todayDaily?.maxTempC?.roundToInt()
            ?: fusedHourly.take(24).takeIf { it.isNotEmpty() }?.maxOfOrNull { it.tempC.roundToInt() }
            ?: templateBundle?.highTempC
        val rawLow = todayDaily?.minTempC?.roundToInt()
            ?: fusedHourly.take(24).takeIf { it.isNotEmpty() }?.minOfOrNull { it.tempC.roundToInt() }
            ?: templateBundle?.lowTempC
        val highTempC = rawHigh?.let { maxOf(currentTempC, it) }
        val lowTempC = rawLow?.let { minOf(currentTempC, it) }

        val sunriseLabel = listOfNotNull(ecmwfBundle?.sunriseLabel, openMeteoBestBundle?.sunriseLabel)
            .firstOrNull { it != "--:--" && it.isNotBlank() } ?: "--:--"
        val sunsetLabel = listOfNotNull(ecmwfBundle?.sunsetLabel, openMeteoBestBundle?.sunsetLabel)
            .firstOrNull { it != "--:--" && it.isNotBlank() } ?: "--:--"

        val sourceNames = signals.map { it.sourceId }.distinct()
        val sourceSummary = sourceNames.joinToString(" + ")
        val resolvedSource = when {
            sourceNames.size >= 2 -> WeatherDataSource.MULTI_SOURCE_CONSENSUS
            metNorwayBundle != null && ecmwfBundle == null && openMeteoBestBundle == null ->
                WeatherDataSource.FORECAST_FALLBACK
            ecmwfBundle != null || openMeteoBestBundle != null ->
                WeatherDataSource.LIVE_OPEN_METEO
            else -> WeatherDataSource.MULTI_SOURCE_CONSENSUS
        }
        val validAt = templateBundle?.validAtMillis ?: nowMillis

        return FullWeatherBundle(
            currentTempC = currentTempC,
            apparentTempC = apparentTempC,
            highTempC = highTempC,
            lowTempC = lowTempC,
            humidityPercent = humidityPercent,
            windSpeedKmh = windSpeedKmh,
            windDirectionDeg = windDirectionDeg,
            surfacePressureHpa = pressureHpa,
            precipitationProbPercent = precipProb,
            precipitationMm = precipMm,
            uvIndex = uvIndex,
            sunriseLabel = sunriseLabel,
            sunsetLabel = sunsetLabel,
            weatherCode = consensusWmo,
            isDay = isDay,
            conditionLabel = conditionLabel,
            source = resolvedSource,
            sourceSummary = sourceSummary,
            hourly = fusedHourly,
            daily = fusedDaily,
            latitude = templateBundle?.latitude,
            longitude = templateBundle?.longitude,
            validAtMillis = validAt,
            fetchedAtMillis = nowMillis
        )
    }

    fun resolveConsensusWmoCode(signals: List<WeatherSourceSignal>): Int {
        if (signals.size == 1) return signals.first().weatherCode

        var totalWeight = 0f
        var wetWeight = 0f
        var fogWeight = 0f
        var snowWeight = 0f
        var thunderWeight = 0f
        var drizzleWeight = 0f
        var rainWeight = 0f
        var heavyRainWeight = 0f

        for (sig in signals) {
            val regime = regimeOfWmo(sig.weatherCode)
            // Dampen phantom model drizzle when precip amount & probability are negligible
            val effectiveVoteWeight = if (!sig.isObservation &&
                (regime == WeatherRegime.DRIZZLE || regime == WeatherRegime.RAIN) &&
                (sig.precipMm ?: 0f) < 0.15f &&
                (sig.precipProbPercent ?: 50) < 35
            ) {
                sig.weight * 0.50f
            } else {
                sig.weight
            }

            totalWeight += sig.weight
            when (regime) {
                WeatherRegime.THUNDER -> {
                    wetWeight += effectiveVoteWeight
                    thunderWeight += effectiveVoteWeight
                }
                WeatherRegime.SNOW -> snowWeight += effectiveVoteWeight
                WeatherRegime.FOG -> fogWeight += effectiveVoteWeight
                WeatherRegime.HEAVY_RAIN -> {
                    wetWeight += effectiveVoteWeight
                    heavyRainWeight += effectiveVoteWeight
                }
                WeatherRegime.RAIN -> {
                    wetWeight += effectiveVoteWeight
                    rainWeight += effectiveVoteWeight
                }
                WeatherRegime.DRIZZLE -> {
                    wetWeight += effectiveVoteWeight
                    drizzleWeight += effectiveVoteWeight
                }
                WeatherRegime.DRY -> Unit
            }
        }

        // Priority 1: Nearby, recent airport METAR observation reporting active weather (rain, storm, fog, snow)
        val closeMetarWx = signals.firstOrNull { it.isCloseRecentMetarWithWx }
        if (closeMetarWx != null) {
            val metarRegime = regimeOfWmo(closeMetarWx.weatherCode)
            if (metarRegime == WeatherRegime.THUNDER || thunderWeight >= totalWeight * 0.25f) return 95
            if (metarRegime == WeatherRegime.SNOW) return 73
            if (metarRegime == WeatherRegime.FOG) return 45
            return when {
                heavyRainWeight > rainWeight + drizzleWeight || metarRegime == WeatherRegime.HEAVY_RAIN -> 65
                drizzleWeight > rainWeight + heavyRainWeight && metarRegime == WeatherRegime.DRIZZLE -> 53
                else -> 61
            }
        }

        // Priority 2: Active precipitation / fog / snow consensus threshold (>= 38% of total weight)
        val activeWeight = wetWeight + snowWeight + fogWeight
        if (totalWeight > 0f && (activeWeight / totalWeight) >= 0.38f) {
            if (thunderWeight >= activeWeight * 0.28f || thunderWeight >= maxOf(snowWeight, fogWeight, drizzleWeight + rainWeight + heavyRainWeight)) {
                return 95
            }
            if (snowWeight >= wetWeight && snowWeight >= fogWeight) {
                return 73
            }
            if (fogWeight > wetWeight && fogWeight > snowWeight) {
                return 45
            }
            return when {
                heavyRainWeight >= rainWeight && heavyRainWeight > drizzleWeight -> 65
                drizzleWeight > rainWeight && drizzleWeight > heavyRainWeight -> 53
                else -> 61
            }
        }

        // Priority 3: Dry condition — fuse actual cloud_cover percentages to distinguish Clear / Few / Scattered / Cloudy
        val cloudSamples = signals.map { sig ->
            val cloud = sig.cloudCoverPercent ?: canonicalCloudCoverForWmo(sig.weatherCode)
            cloud to sig.weight
        }
        val blendedCloud = weightedMean(cloudSamples) ?: 45f
        return when {
            blendedCloud < 16f -> 0
            blendedCloud < 38f -> 1
            blendedCloud < 73f -> 2
            else -> 3
        }
    }

    private fun fuseHourlyForecasts(
        ecmwfHourly: List<HourlyForecastPoint>,
        metNorwayHourly: List<HourlyForecastPoint>,
        openMeteoBestHourly: List<HourlyForecastPoint>
    ): List<HourlyForecastPoint> {
        val sources = listOfNotNull(
            ecmwfHourly.takeIf { it.isNotEmpty() }?.let { "ECMWF" to (1.6f to it) },
            metNorwayHourly.takeIf { it.isNotEmpty() }?.let { "MET" to (1.5f to it) },
            openMeteoBestHourly.takeIf { it.isNotEmpty() }?.let { "OM" to (1.1f to it) }
        )
        if (sources.isEmpty()) return emptyList()
        if (sources.size == 1) return sources.first().second.second.take(24)

        val anchor = (ecmwfHourly.takeIf { it.isNotEmpty() }
            ?: openMeteoBestHourly.takeIf { it.isNotEmpty() }
            ?: metNorwayHourly).take(24)

        val metByHour = metNorwayHourly.associateBy { it.isoTime.take(13) }
        val ecmwfByHour = ecmwfHourly.associateBy { it.isoTime.take(13) }
        val omByHour = openMeteoBestHourly.associateBy { it.isoTime.take(13) }

        return anchor.mapIndexed { index, base ->
            val key = base.isoTime.take(13)
            val pts = listOfNotNull(
                (ecmwfByHour[key] ?: ecmwfHourly.getOrNull(index))?.let { 1.6f to it },
                (metByHour[key] ?: metNorwayHourly.getOrNull(index))?.let { 1.5f to it },
                (omByHour[key] ?: openMeteoBestHourly.getOrNull(index))?.let { 1.1f to it }
            )
            if (pts.size <= 1) {
                base
            } else {
                val signals = pts.mapIndexed { i, (w, p) ->
                    WeatherSourceSignal(
                        sourceId = "H$i",
                        weight = w,
                        tempC = p.tempC,
                        precipMm = p.precipitationMm,
                        precipProbPercent = p.precipitationProbPercent,
                        weatherCode = p.weatherCode,
                        cloudCoverPercent = canonicalCloudCoverForWmo(p.weatherCode),
                        isDay = p.isDay
                    )
                }
                val blendedTemp = trimmedWeightedMean(pts.map { (w, p) -> p.tempC to w }, 4.5f) ?: base.tempC
                val blendedApparent = trimmedWeightedMean(pts.map { (w, p) -> p.apparentTempC to w }, 5f) ?: base.apparentTempC
                val blendedHumidity = (weightedMean(pts.map { (w, p) -> p.humidityPercent.toFloat() to w })?.roundToInt()
                    ?: base.humidityPercent).coerceIn(5, 100)
                val blendedProb = (weightedMean(pts.map { (w, p) -> p.precipitationProbPercent.toFloat() to w })?.roundToInt()
                    ?: base.precipitationProbPercent).coerceIn(0, 100)
                val blendedMm = (weightedMean(pts.map { (w, p) -> p.precipitationMm to w }) ?: base.precipitationMm).coerceAtLeast(0f)
                val blendedWind = (weightedMean(pts.map { (w, p) -> p.windSpeedKmh to w }) ?: base.windSpeedKmh).coerceAtLeast(0f)
                val blendedUv = (weightedMean(pts.filter { it.second.uvIndex > 0f }.map { (w, p) -> p.uvIndex to w })
                    ?: base.uvIndex).coerceAtLeast(0f)
                base.copy(
                    tempC = blendedTemp,
                    apparentTempC = blendedApparent,
                    humidityPercent = blendedHumidity,
                    precipitationProbPercent = blendedProb,
                    precipitationMm = blendedMm,
                    weatherCode = resolveConsensusWmoCode(signals),
                    windSpeedKmh = blendedWind,
                    uvIndex = blendedUv
                )
            }
        }
    }

    private fun fuseDailyForecasts(
        ecmwfDaily: List<DailyForecastPoint>,
        metNorwayDaily: List<DailyForecastPoint>,
        openMeteoBestDaily: List<DailyForecastPoint>
    ): List<DailyForecastPoint> {
        val anchor = ecmwfDaily.takeIf { it.isNotEmpty() }
            ?: openMeteoBestDaily.takeIf { it.isNotEmpty() }
            ?: metNorwayDaily
        if (anchor.isEmpty()) return emptyList()

        val ecmwfByDate = ecmwfDaily.associateBy { it.isoDate }
        val metByDate = metNorwayDaily.associateBy { it.isoDate }
        val omByDate = openMeteoBestDaily.associateBy { it.isoDate }

        return anchor.map { base ->
            val pts = listOfNotNull(
                ecmwfByDate[base.isoDate]?.let { 1.6f to it },
                metByDate[base.isoDate]?.let { 1.5f to it },
                omByDate[base.isoDate]?.let { 1.1f to it }
            )
            if (pts.size <= 1) {
                base
            } else {
                val signals = pts.mapIndexed { i, (w, p) ->
                    WeatherSourceSignal(
                        sourceId = "D$i",
                        weight = w,
                        precipMm = p.precipitationSumMm,
                        precipProbPercent = p.precipitationProbMax,
                        weatherCode = p.weatherCode,
                        cloudCoverPercent = canonicalCloudCoverForWmo(p.weatherCode)
                    )
                }
                val maxT = trimmedWeightedMean(pts.map { (w, p) -> p.maxTempC to w }, 5f) ?: base.maxTempC
                val minT = trimmedWeightedMean(pts.map { (w, p) -> p.minTempC to w }, 5f) ?: base.minTempC
                val probMax = (weightedMean(pts.map { (w, p) -> p.precipitationProbMax.toFloat() to w })?.roundToInt()
                    ?: base.precipitationProbMax).coerceIn(0, 100)
                val precipSum = (weightedMean(pts.map { (w, p) -> p.precipitationSumMm to w }) ?: base.precipitationSumMm).coerceAtLeast(0f)
                val windMax = (weightedMean(pts.map { (w, p) -> p.windSpeedMaxKmh to w }) ?: base.windSpeedMaxKmh).coerceAtLeast(0f)
                val uvMax = (weightedMean(pts.filter { it.second.uvIndexMax > 0f }.map { (w, p) -> p.uvIndexMax to w })
                    ?: base.uvIndexMax).coerceAtLeast(0f)
                val sunrise = listOfNotNull(ecmwfByDate[base.isoDate]?.sunriseLabel, omByDate[base.isoDate]?.sunriseLabel)
                    .firstOrNull { it != "--:--" && it.isNotBlank() } ?: base.sunriseLabel
                val sunset = listOfNotNull(ecmwfByDate[base.isoDate]?.sunsetLabel, omByDate[base.isoDate]?.sunsetLabel)
                    .firstOrNull { it != "--:--" && it.isNotBlank() } ?: base.sunsetLabel

                base.copy(
                    weatherCode = resolveConsensusWmoCode(signals),
                    maxTempC = maxOf(maxT, minT),
                    minTempC = minOf(maxT, minT),
                    sunriseLabel = sunrise,
                    sunsetLabel = sunset,
                    uvIndexMax = uvMax,
                    precipitationProbMax = probMax,
                    precipitationSumMm = precipSum,
                    windSpeedMaxKmh = windMax
                )
            }
        }
    }

    private fun resolveConsensusIsDay(signals: List<WeatherSourceSignal>, fallback: Boolean): Boolean {
        var dayWeight = 0f
        var nightWeight = 0f
        for (s in signals) {
            when (s.isDay) {
                true -> dayWeight += s.weight
                false -> nightWeight += s.weight
                null -> Unit
            }
        }
        return when {
            dayWeight == 0f && nightWeight == 0f -> fallback
            dayWeight >= nightWeight -> true
            else -> false
        }
    }

    private fun regimeOfWmo(code: Int): WeatherRegime = when (code) {
        0, 1, 2, 3 -> WeatherRegime.DRY
        45, 48 -> WeatherRegime.FOG
        51, 53, 55, 56, 57 -> WeatherRegime.DRIZZLE
        61, 63, 80, 81 -> WeatherRegime.RAIN
        65, 66, 67, 82 -> WeatherRegime.HEAVY_RAIN
        71, 73, 75, 77, 85, 86 -> WeatherRegime.SNOW
        95, 96, 99 -> WeatherRegime.THUNDER
        else -> WeatherRegime.DRY
    }

    fun canonicalCloudCoverForWmo(code: Int): Float = when (code) {
        0 -> 5f
        1 -> 22f
        2 -> 52f
        3 -> 88f
        45, 48 -> 82f
        51, 53, 55, 56, 57 -> 85f
        61, 63, 65, 66, 67, 80, 81, 82, 71, 73, 75, 77, 85, 86, 95, 96, 99 -> 94f
        else -> 48f
    }

    private fun inferPrecipProbFromWmo(code: Int): Int = when (regimeOfWmo(code)) {
        WeatherRegime.THUNDER -> 85
        WeatherRegime.HEAVY_RAIN -> 85
        WeatherRegime.RAIN -> 70
        WeatherRegime.SNOW -> 75
        WeatherRegime.DRIZZLE -> 55
        WeatherRegime.FOG -> 20
        WeatherRegime.DRY -> 10
    }

    private fun weightedMean(values: List<Pair<Float, Float>>): Float? {
        if (values.isEmpty()) return null
        var sum = 0f
        var wSum = 0f
        for ((v, w) in values) {
            if (w <= 0f) continue
            sum += v * w
            wSum += w
        }
        return if (wSum > 0f) sum / wSum else null
    }

    private fun trimmedWeightedMean(values: List<Pair<Float, Float>>, outlierDelta: Float): Float? {
        if (values.isEmpty()) return null
        if (values.size < 3) return weightedMean(values)
        val med = medianOrNull(values.map { it.first }) ?: return weightedMean(values)
        val filtered = values.filter { abs(it.first - med) <= outlierDelta }
        return weightedMean(filtered.ifEmpty { values })
    }

    private fun medianOrNull(values: List<Float>): Float? {
        if (values.isEmpty()) return null
        val sorted = values.sorted()
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 1) sorted[mid] else (sorted[mid - 1] + sorted[mid]) * 0.5f
    }

    private fun weightedVectorDirection(values: List<Pair<Int, Float>>): Int? {
        if (values.isEmpty()) return null
        var sumSin = 0.0
        var sumCos = 0.0
        for ((deg, w) in values) {
            if (w <= 0f) continue
            val rad = Math.toRadians(deg.toDouble())
            sumSin += sin(rad) * w
            sumCos += cos(rad) * w
        }
        if (sumSin == 0.0 && sumCos == 0.0) return null
        val angle = Math.toDegrees(atan2(sumSin, sumCos)).roundToInt()
        return ((angle % 360) + 360) % 360
    }
}
