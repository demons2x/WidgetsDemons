package com.example.weather

import android.content.Context
import com.example.data.WeatherServiceClient
import com.example.model.DailyForecastPoint
import com.example.model.FullWeatherBundle
import com.example.model.HourlyForecastPoint
import com.example.model.WeatherDataSource
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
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
 * Snapshot from one weather provider carrying its parsed [FullWeatherBundle]
 * plus metadata needed for cross-source validation and reconciliation
 * (without issuing extra HTTP calls).
 */
data class WeatherProviderSnapshot(
    val source: WeatherDataSource,
    val providerName: String,
    val bundle: FullWeatherBundle,
    val cloudCoverPercent: Float? = null,
    val isObservation: Boolean = false
)

enum class ReconciliationOutcome {
    SINGLE_SOURCE,
    ALL_THREE_AGREE,
    PRIMARY_WITH_SECONDARY_AGREEMENT,
    SECONDARIES_AGREE_PRIMARY_KEPT_FRESH,
    SECONDARIES_AGREE_PRIMARY_REPLACED,
    ALL_DIFFER_BEST_VALID_SELECTED,
    SECONDARY_ONLY_FALLBACK
}

data class WeatherReconciliationReport(
    val bundle: FullWeatherBundle,
    val activeSources: List<WeatherDataSource>,
    val uvSource: WeatherDataSource?,
    val replacedFields: Map<String, WeatherDataSource>,
    val fieldOutcomes: Map<String, ReconciliationOutcome>,
    val discrepancies: List<String>
)

/**
 * Battery-aware Coordinate Weather Provider & Reconciliation Engine:
 * 1. Cache-first per coordinate & source TTL when `!forceRefresh`:
 *    - MET Norway (Primary): 60 minutes
 *    - WeatherAPI.com (Secondary 1): 30 minutes
 *    - Open-Meteo best_match (Secondary 2): 60 minutes
 * 2. Strict priority order:
 *    MET Norway (PRIMARY) -> WeatherAPI.com (SECONDARY 1) -> Open-Meteo (SECONDARY 2).
 * 3. Fetches available non-backed-off providers in parallel inside a single coroutineScope
 *    (reusing existing timeouts & backoff; max latency bounded by single slowest timeout).
 * 4. Centralized field-by-field validation & reconciliation (NO mechanical averaging,
 *    NO blind secondary override of fresh valid Primary data):
 *    - UV strictly follows: MET Norway -> WeatherAPI.com -> Open-Meteo -> null (never 0 when missing).
 *    - Preserves [fuseWeatherData] / [resolveConsensusWmoCode] / [WeatherRegime] untouched.
 */
object WeatherFusionEngine {

    private const val MET_NORWAY_TIMEOUT_MS = 7_500L
    private const val WEATHER_API_TIMEOUT_MS = 8_000L
    private const val OPEN_METEO_TIMEOUT_MS = 7_500L

    internal const val MET_NORWAY_CACHE_TTL_MS = 60L * 60_000L
    internal const val WEATHER_API_CACHE_TTL_MS = 30L * 60_000L
    internal const val OPEN_METEO_CACHE_TTL_MS = 60L * 60_000L
    internal const val WEATHER_CACHE_TTL_MS = MET_NORWAY_CACHE_TTL_MS

    // Consider Primary stale for reconciliation override when validAt is older than 90 minutes.
    internal const val PRIMARY_STALE_FOR_OVERRIDE_MS = 90L * 60_000L

    // Field-by-field agreement tolerances (physical compatibility checks, never averaging).
    private const val TEMP_AGREE_DELTA_C = 2
    private const val APPARENT_TEMP_AGREE_DELTA_C = 3.0f
    private const val HUMIDITY_AGREE_DELTA_PCT = 12
    private const val WIND_SPEED_AGREE_DELTA_KMH = 8.0f
    private const val WIND_DIR_AGREE_DELTA_DEG = 45
    private const val PRESSURE_AGREE_DELTA_HPA = 4.0f
    private const val PRECIP_MM_AGREE_DELTA = 0.5f
    private const val PRECIP_PROB_AGREE_DELTA_PCT = 20
    private const val CLOUD_COVER_AGREE_DELTA_PCT = 20.0f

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

    fun clearProviderBackoff(source: WeatherDataSource) {
        synchronized(cacheLock) {
            providerBackoff.remove(source)
        }
    }

    internal fun isProviderInBackoffForTests(source: WeatherDataSource, nowMillis: Long): Boolean {
        return isProviderInBackoff(source, nowMillis)
    }

    internal fun cacheTtlForSource(source: WeatherDataSource): Long = when (source) {
        WeatherDataSource.MET_NORWAY_PRIMARY,
        WeatherDataSource.FORECAST_FALLBACK -> MET_NORWAY_CACHE_TTL_MS
        WeatherDataSource.WEATHER_API_PRIMARY -> WEATHER_API_CACHE_TTL_MS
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
        return fetchAndReconcileWeather(
            latitude = latitude,
            longitude = longitude,
            forceRefresh = forceRefresh,
            nowMillis = { System.currentTimeMillis() },
            primaryMetNorway = {
                withTimeoutOrNull(MET_NORWAY_TIMEOUT_MS) {
                    runCatching {
                        val fetched = WeatherServiceClient.fetchWeatherBundleWithMetadata(
                            latitude = latitude,
                            longitude = longitude,
                            forceRefresh = forceRefresh
                        )
                        WeatherProviderSnapshot(
                            source = WeatherDataSource.MET_NORWAY_PRIMARY,
                            providerName = "MET Norway",
                            bundle = fetched.bundle,
                            cloudCoverPercent = fetched.currentCloudCoverPercent,
                            isObservation = false
                        )
                    }.onFailure { err ->
                        recordProviderFailure(WeatherDataSource.MET_NORWAY_PRIMARY, System.currentTimeMillis())
                        WeatherQualityValidator.logRejection(
                            "MET Norway",
                            err.message ?: err.javaClass.simpleName
                        )
                    }.getOrNull()
                }
            },
            secondaryWeatherApi = {
                if (!WeatherApiComClient.isKeyConfigured()) {
                    recordProviderFailure(WeatherDataSource.WEATHER_API_PRIMARY, System.currentTimeMillis(), httpCode = 401)
                    null
                } else {
                    withTimeoutOrNull(WEATHER_API_TIMEOUT_MS) {
                        runCatching {
                            val fetched = WeatherApiComClient.fetchForecastWithMetadata(
                                latitude = latitude,
                                longitude = longitude,
                                forceRefresh = forceRefresh
                            )
                            val check = WeatherQualityValidator.validateBundle(
                                bundle = fetched.bundle,
                                requestedLatitude = latitude,
                                requestedLongitude = longitude,
                                nowMillis = System.currentTimeMillis()
                            )
                            if (check is WeatherValidationResult.Valid) {
                                WeatherApiKeyStore.updateStatus(WeatherApiKeyStatus.VALID, context = appContext)
                            }
                            WeatherProviderSnapshot(
                                source = WeatherDataSource.WEATHER_API_PRIMARY,
                                providerName = "WeatherAPI.com",
                                bundle = fetched.bundle,
                                cloudCoverPercent = fetched.currentCloudCoverPercent,
                                isObservation = true
                            )
                        }.onFailure { err ->
                            val httpCode = (err as? WeatherApiFetchException)?.httpCode
                            val safeMsg = WeatherApiKeyStore.sanitizeMessage(err.message ?: err.javaClass.simpleName)
                            if (httpCode == 401 || httpCode == 403) {
                                WeatherApiKeyStore.updateStatus(
                                    WeatherApiKeyStatus.INVALID,
                                    "HTTP $httpCode",
                                    context = appContext
                                )
                            }
                            recordProviderFailure(
                                WeatherDataSource.WEATHER_API_PRIMARY,
                                System.currentTimeMillis(),
                                httpCode = httpCode
                            )
                            WeatherQualityValidator.logRejection(
                                "WeatherAPI.com",
                                safeMsg
                            )
                        }.getOrNull()
                    }
                }
            },
            tertiaryOpenMeteo = {
                withTimeoutOrNull(OPEN_METEO_TIMEOUT_MS) {
                    runCatching {
                        val fetched = OpenMeteoWeatherClient.fetchOpenMeteoWithMetadata(
                            latitude = latitude,
                            longitude = longitude,
                            forceRefresh = forceRefresh,
                            model = "best_match"
                        )
                        WeatherProviderSnapshot(
                            source = WeatherDataSource.OPEN_METEO_FALLBACK,
                            providerName = "Open-Meteo",
                            bundle = fetched.bundle,
                            cloudCoverPercent = fetched.currentCloudCoverPercent,
                            isObservation = false
                        )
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

    internal suspend fun fetchAndReconcileWeather(
        latitude: Double,
        longitude: Double,
        forceRefresh: Boolean,
        nowMillis: () -> Long = { System.currentTimeMillis() },
        primaryMetNorway: suspend () -> WeatherProviderSnapshot?,
        secondaryWeatherApi: suspend () -> WeatherProviderSnapshot? = { null },
        tertiaryOpenMeteo: suspend () -> WeatherProviderSnapshot?,
        weatherApiConfigured: Boolean = true
    ): FullWeatherBundle {
        val startNow = nowMillis()
        if (!forceRefresh) {
            getCachedBundle(latitude, longitude, startNow)?.let { return it }
        }

        val rejectionReasons = ArrayList<String>(3)
        val shouldFetchMet = forceRefresh || !isProviderInBackoff(WeatherDataSource.MET_NORWAY_PRIMARY, startNow)
        val shouldFetchWeatherApi = weatherApiConfigured &&
            (forceRefresh || !isProviderInBackoff(WeatherDataSource.WEATHER_API_PRIMARY, startNow))
        val shouldFetchOpenMeteo = forceRefresh || !isProviderInBackoff(WeatherDataSource.OPEN_METEO_FALLBACK, startNow)

        if (!shouldFetchMet) {
            rejectionReasons.add("MET Norway: đang tạm nghỉ backoff")
        }
        if (!weatherApiConfigured) {
            rejectionReasons.add("WeatherAPI.com: chưa cấu hình khóa API")
        } else if (!shouldFetchWeatherApi) {
            rejectionReasons.add("WeatherAPI.com: đang tạm nghỉ backoff")
        }
        if (!shouldFetchOpenMeteo) {
            rejectionReasons.add("Open-Meteo: đang tạm nghỉ backoff")
        }

        val (rawMet, rawWeatherApi, rawOpenMeteo) = coroutineScope {
            val metDeferred = async { if (shouldFetchMet) primaryMetNorway() else null }
            val wapiDeferred = async { if (shouldFetchWeatherApi) secondaryWeatherApi() else null }
            val omDeferred = async { if (shouldFetchOpenMeteo) tertiaryOpenMeteo() else null }
            Triple(metDeferred.await(), wapiDeferred.await(), omDeferred.await())
        }

        val validateNow = nowMillis()

        fun validateSnapshot(
            candidate: WeatherProviderSnapshot?,
            expectedSource: WeatherDataSource,
            providerName: String,
            attempted: Boolean
        ): WeatherProviderSnapshot? {
            if (!attempted) return null
            if (candidate == null) {
                if (!isProviderInBackoff(expectedSource, validateNow)) {
                    recordProviderFailure(expectedSource, validateNow)
                }
                rejectionReasons.add("$providerName: không phản hồi hoặc thiếu dữ liệu")
                WeatherQualityValidator.logRejection(providerName, "null/missing response")
                return null
            }
            val normalizedBundle = candidate.bundle.copy(
                source = expectedSource,
                sourceSummary = providerName,
                fetchedAtMillis = validateNow
            )
            return when (val check = WeatherQualityValidator.validateBundle(
                bundle = normalizedBundle,
                requestedLatitude = latitude,
                requestedLongitude = longitude,
                nowMillis = validateNow
            )) {
                is WeatherValidationResult.Valid -> {
                    recordProviderSuccess(expectedSource)
                    candidate.copy(
                        source = expectedSource,
                        providerName = providerName,
                        bundle = check.bundle,
                        cloudCoverPercent = candidate.cloudCoverPercent?.takeIf { it.isFinite() && it in 0f..100f }
                    )
                }
                is WeatherValidationResult.Invalid -> {
                    val safeReason = WeatherQualityValidator.sanitizeDiagnosticMessage(check.reason)
                    recordProviderFailure(expectedSource, validateNow)
                    rejectionReasons.add("$providerName: $safeReason")
                    WeatherQualityValidator.logRejection(providerName, safeReason)
                    null
                }
            }
        }

        val validMet = validateSnapshot(
            candidate = rawMet,
            expectedSource = WeatherDataSource.MET_NORWAY_PRIMARY,
            providerName = "MET Norway",
            attempted = shouldFetchMet
        )
        val validWeatherApi = validateSnapshot(
            candidate = rawWeatherApi,
            expectedSource = WeatherDataSource.WEATHER_API_PRIMARY,
            providerName = "WeatherAPI.com",
            attempted = shouldFetchWeatherApi
        )
        val validOpenMeteo = validateSnapshot(
            candidate = rawOpenMeteo,
            expectedSource = WeatherDataSource.OPEN_METEO_FALLBACK,
            providerName = "Open-Meteo",
            attempted = shouldFetchOpenMeteo
        )

        if (validMet == null && validWeatherApi == null && validOpenMeteo == null) {
            val detail = rejectionReasons.joinToString(" | ").ifBlank {
                "Không thể kết nối các nguồn dữ liệu thời tiết"
            }
            throw IllegalStateException("Không thể lấy dữ liệu thời tiết hợp lệ ($detail)")
        }

        val report = reconcileSnapshotsWithReport(
            primaryMet = validMet,
            secondaryWeatherApi = validWeatherApi,
            tertiaryOpenMeteo = validOpenMeteo,
            nowMillis = validateNow
        )
        putCachedBundle(latitude, longitude, report.bundle)
        return report.bundle
    }

    /**
     * Reconciles already-validated weather snapshots from:
     * - 1. [primaryMet] (MET Norway — Primary)
     * - 2. [secondaryWeatherApi] (WeatherAPI.com — Secondary 1)
     * - 3. [tertiaryOpenMeteo] (Open-Meteo — Secondary 2)
     *
     * Rules:
     * - Case 1 (all 3 agree): use MET Norway.
     * - Case 2 (MET Norway + 1 secondary agree): prefer MET Norway if valid & fresh.
     * - Case 3 (both secondaries agree, MET Norway differs significantly): replace that field
     *   ONLY when MET Norway is missing, anomalous, or stale (> 90 minutes). Otherwise keep MET Norway.
     * - Case 4 (all 3 differ): pick the single best valid value by freshness & priority (NO averaging).
     * - Case 5 (1 or 2 APIs fail): continue with working sources following priority order.
     * - UV strictly follows MET Norway -> WeatherAPI.com -> Open-Meteo -> null (never 0 when missing).
     */
    internal fun reconcileSnapshotsWithReport(
        primaryMet: WeatherProviderSnapshot?,
        secondaryWeatherApi: WeatherProviderSnapshot?,
        tertiaryOpenMeteo: WeatherProviderSnapshot?,
        nowMillis: Long = System.currentTimeMillis()
    ): WeatherReconciliationReport {
        val ordered = listOfNotNull(primaryMet, secondaryWeatherApi, tertiaryOpenMeteo)
        require(ordered.isNotEmpty()) { "Cần ít nhất một nguồn dữ liệu thời tiết hợp lệ" }

        val anchor = ordered.first()
        val resolvedSource = anchor.source
        val isPrimaryActive = primaryMet != null
        val isPrimaryFresh = primaryMet != null && isSnapshotFresh(primaryMet, nowMillis)

        val replacedFields = LinkedHashMap<String, WeatherDataSource>()
        val fieldOutcomes = LinkedHashMap<String, ReconciliationOutcome>()
        val discrepancies = ArrayList<String>()

        fun <T> reconcileField(
            fieldName: String,
            extractor: (WeatherProviderSnapshot) -> T?,
            isValid: (T) -> Boolean,
            agrees: (T, T) -> Boolean,
            formatValue: (T) -> String = { it.toString() }
        ): T? {
            val metVal = primaryMet?.let(extractor)?.takeIf(isValid)
            val wapiVal = secondaryWeatherApi?.let(extractor)?.takeIf(isValid)
            val omVal = tertiaryOpenMeteo?.let(extractor)?.takeIf(isValid)

            if (isPrimaryActive && metVal != null) {
                val others = listOfNotNull(
                    secondaryWeatherApi?.takeIf { wapiVal != null }?.let { it to wapiVal!! },
                    tertiaryOpenMeteo?.takeIf { omVal != null }?.let { it to omVal!! }
                )
                if (others.isEmpty()) {
                    fieldOutcomes[fieldName] = ReconciliationOutcome.SINGLE_SOURCE
                    return metVal
                }

                val wapiAgrees = wapiVal != null && agrees(metVal, wapiVal)
                val omAgrees = omVal != null && agrees(metVal, omVal)

                // Case 1: All 3 agree
                if (wapiVal != null && omVal != null && wapiAgrees && omAgrees) {
                    fieldOutcomes[fieldName] = ReconciliationOutcome.ALL_THREE_AGREE
                    return metVal
                }

                // Case 2: MET Norway + at least 1 secondary agree
                if (wapiAgrees || omAgrees) {
                    fieldOutcomes[fieldName] = ReconciliationOutcome.PRIMARY_WITH_SECONDARY_AGREEMENT
                    if (wapiVal != null && omVal != null && wapiAgrees != omAgrees) {
                        val outlier = if (!wapiAgrees) "WeatherAPI.com" else "Open-Meteo"
                        discrepancies.add("$fieldName: $outlier khác MET Norway")
                    }
                    return metVal
                }

                // Case 3: Both secondaries agree with each other, MET Norway differs significantly
                if (wapiVal != null && omVal != null && agrees(wapiVal, omVal)) {
                    if (!isPrimaryFresh) {
                        val chosenSnap = selectFreshPreferred(secondaryWeatherApi, tertiaryOpenMeteo, nowMillis)
                        val chosenVal = if (chosenSnap === secondaryWeatherApi) wapiVal else omVal
                        replacedFields[fieldName] = chosenSnap.source
                        fieldOutcomes[fieldName] = ReconciliationOutcome.SECONDARIES_AGREE_PRIMARY_REPLACED
                        discrepancies.add(
                            "$fieldName: MET Norway cũ (${ageMinutes(primaryMet, nowMillis)}p), dùng ${chosenSnap.providerName}=${formatValue(chosenVal)}"
                        )
                        return chosenVal
                    } else {
                        fieldOutcomes[fieldName] = ReconciliationOutcome.SECONDARIES_AGREE_PRIMARY_KEPT_FRESH
                        discrepancies.add(
                            "$fieldName: giữ MET Norway=${formatValue(metVal)} (còn mới) dù nguồn phụ=${formatValue(wapiVal)}/${formatValue(omVal)}"
                        )
                        return metVal
                    }
                }

                // Case 4: All available differ -> choose single best valid & fresh source (no averaging)
                val best = selectBestValidSnapshot(
                    candidates = buildList {
                        add(primaryMet to metVal)
                        if (wapiVal != null) add(secondaryWeatherApi to wapiVal)
                        if (omVal != null) add(tertiaryOpenMeteo to omVal)
                    },
                    nowMillis = nowMillis
                )
                fieldOutcomes[fieldName] = ReconciliationOutcome.ALL_DIFFER_BEST_VALID_SELECTED
                if (best.first.source != primaryMet.source) {
                    replacedFields[fieldName] = best.first.source
                    discrepancies.add("$fieldName: các nguồn khác biệt, chọn ${best.first.providerName}=${formatValue(best.second)}")
                } else {
                    discrepancies.add("$fieldName: các nguồn khác biệt, ưu tiên MET Norway=${formatValue(metVal)}")
                }
                return best.second
            }

            // Primary missing this field or failed -> pick from valid secondaries in priority order
            val fallbackCandidates = listOfNotNull(
                secondaryWeatherApi?.takeIf { wapiVal != null }?.let { it to wapiVal!! },
                tertiaryOpenMeteo?.takeIf { omVal != null }?.let { it to omVal!! }
            )
            if (fallbackCandidates.isEmpty()) {
                return null
            }
            val bestFallback = selectBestValidSnapshot(fallbackCandidates, nowMillis)
            if (isPrimaryActive) {
                replacedFields[fieldName] = bestFallback.first.source
            }
            fieldOutcomes[fieldName] = ReconciliationOutcome.SECONDARY_ONLY_FALLBACK
            return bestFallback.second
        }

        // Reconcile core physical parameters field-by-field (NO mechanical averaging)
        val tempC = reconcileField(
            fieldName = "tempC",
            extractor = { it.bundle.currentTempC },
            isValid = { it in WeatherQualityValidator.MIN_VALID_TEMP_C..WeatherQualityValidator.MAX_VALID_TEMP_C },
            agrees = { a, b -> abs(a - b) <= TEMP_AGREE_DELTA_C },
            formatValue = { "${it}°C" }
        ) ?: anchor.bundle.currentTempC

        val apparentTempC = reconcileField(
            fieldName = "apparentTempC",
            extractor = { it.bundle.apparentTempC },
            isValid = { it.isFinite() && it in -75f..75f },
            agrees = { a, b -> abs(a - b) <= APPARENT_TEMP_AGREE_DELTA_C },
            formatValue = { "${it}°C" }
        )

        val humidityPercent = reconcileField(
            fieldName = "humidityPercent",
            extractor = { it.bundle.humidityPercent },
            isValid = { it in 0..100 },
            agrees = { a, b -> abs(a - b) <= HUMIDITY_AGREE_DELTA_PCT },
            formatValue = { "$it%" }
        )

        val windSpeedKmh = reconcileField(
            fieldName = "windSpeedKmh",
            extractor = { it.bundle.windSpeedKmh },
            isValid = { it.isFinite() && it in 0f..250f },
            agrees = { a, b -> abs(a - b) <= WIND_SPEED_AGREE_DELTA_KMH },
            formatValue = { "${it}km/h" }
        )

        val windDirectionDeg = reconcileField(
            fieldName = "windDirectionDeg",
            extractor = { it.bundle.windDirectionDeg },
            isValid = { it in 0..360 },
            agrees = { a, b -> circularAngleDiffDeg(a, b) <= WIND_DIR_AGREE_DELTA_DEG },
            formatValue = { "${it}°" }
        )?.let { ((it % 360) + 360) % 360 }

        val pressureHpa = reconcileField(
            fieldName = "surfacePressureHpa",
            extractor = { it.bundle.surfacePressureHpa },
            isValid = { it.isFinite() && it in 850f..1085f },
            agrees = { a, b -> abs(a - b) <= PRESSURE_AGREE_DELTA_HPA },
            formatValue = { "${it}hPa" }
        )

        val precipitationMm = reconcileField(
            fieldName = "precipitationMm",
            extractor = { it.bundle.precipitationMm },
            isValid = { it.isFinite() && it in 0f..500f },
            agrees = { a, b -> abs(a - b) <= PRECIP_MM_AGREE_DELTA },
            formatValue = { "${it}mm" }
        )

        val precipitationProbPercent = reconcileField(
            fieldName = "precipitationProbPercent",
            extractor = { it.bundle.precipitationProbPercent },
            isValid = { it in 0..100 },
            agrees = { a, b -> abs(a - b) <= PRECIP_PROB_AGREE_DELTA_PCT },
            formatValue = { "$it%" }
        )

        // Cross-check cloud cover (validated metadata, not stored as separate FullWeatherBundle column)
        reconcileField(
            fieldName = "cloudCoverPercent",
            extractor = { it.cloudCoverPercent },
            isValid = { it.isFinite() && it in 0f..100f },
            agrees = { a, b -> abs(a - b) <= CLOUD_COVER_AGREE_DELTA_PCT },
            formatValue = { "${it}%" }
        )

        // Cross-check weather condition (WMO code + regime compatibility)
        val reconciledCondition = reconcileField(
            fieldName = "weatherCondition",
            extractor = { snap -> Triple(snap.bundle.weatherCode, snap.bundle.isDay, snap.bundle.conditionLabel) },
            isValid = { (code, _, label) -> WeatherQualityValidator.isSupportedWmoCode(code) && label.isNotBlank() },
            agrees = { a, b ->
                val regA = regimeOfWmo(a.first)
                val regB = regimeOfWmo(b.first)
                if (regA != regB) false
                else if (regA == WeatherRegime.DRY) abs(canonicalCloudCoverForWmo(a.first) - canonicalCloudCoverForWmo(b.first)) <= 35f
                else true
            },
            formatValue = { "WMO ${it.first}" }
        ) ?: Triple(anchor.bundle.weatherCode, anchor.bundle.isDay, anchor.bundle.conditionLabel)

        // UV strict priority: MET Norway -> WeatherAPI.com -> Open-Meteo -> null (never fabricate, never turn null into 0)
        val uvMatch = ordered.firstNotNullOfOrNull { snap ->
            snap.bundle.uvIndex
                ?.takeIf { it.isFinite() && it in 0f..18f }
                ?.let { uv -> snap.source to uv }
        }
        val uvSource = uvMatch?.first
        val uvIndex = uvMatch?.second
        if (uvSource != null && uvSource != resolvedSource) {
            replacedFields["uvIndex"] = uvSource
        }

        // Sunrise / Sunset fallback (MET Norway compact omits astro times)
        val sunriseLabel = ordered.firstNotNullOfOrNull { snap ->
            snap.bundle.sunriseLabel.takeIf { it.isNotBlank() && it != "--:--" }
        } ?: "--:--"
        val sunsetLabel = ordered.firstNotNullOfOrNull { snap ->
            snap.bundle.sunsetLabel.takeIf { it.isNotBlank() && it != "--:--" }
        } ?: "--:--"

        // Hourly & Daily anchored by highest priority valid source, filling only missing UV/astro fields
        val enrichedHourly = enrichHourlyFromSecondaries(
            anchor = anchor.bundle.hourly,
            secondary1 = secondaryWeatherApi?.bundle?.hourly.orEmpty().takeIf { anchor.source != WeatherDataSource.WEATHER_API_PRIMARY }.orEmpty(),
            secondary2 = tertiaryOpenMeteo?.bundle?.hourly.orEmpty().takeIf { anchor.source != WeatherDataSource.OPEN_METEO_FALLBACK }.orEmpty()
        )
        val enrichedDaily = enrichDailyFromSecondaries(
            anchor = anchor.bundle.daily,
            secondary1 = secondaryWeatherApi?.bundle?.daily.orEmpty().takeIf { anchor.source != WeatherDataSource.WEATHER_API_PRIMARY }.orEmpty(),
            secondary2 = tertiaryOpenMeteo?.bundle?.daily.orEmpty().takeIf { anchor.source != WeatherDataSource.OPEN_METEO_FALLBACK }.orEmpty()
        )

        val todayDaily = enrichedDaily.firstOrNull()
        val rawHigh = todayDaily?.maxTempC?.roundToInt()
            ?: enrichedHourly.take(24).takeIf { it.isNotEmpty() }?.maxOfOrNull { it.tempC.roundToInt() }
            ?: anchor.bundle.highTempC
        val rawLow = todayDaily?.minTempC?.roundToInt()
            ?: enrichedHourly.take(24).takeIf { it.isNotEmpty() }?.minOfOrNull { it.tempC.roundToInt() }
            ?: anchor.bundle.lowTempC
        val highTempC = rawHigh?.let { maxOf(tempC, it) }
        val lowTempC = rawLow?.let { minOf(tempC, it) }

        val activeSources = ordered.map { it.source }
        val crossCheckNames = ordered.drop(1).map { it.providerName }
        val uvProviderLabel = ordered.firstOrNull { it.source == uvSource }?.providerName
        val summaryParts = ArrayList<String>(3)
        summaryParts.add(anchor.providerName)
        if (crossCheckNames.isNotEmpty()) {
            summaryParts.add("Đối chiếu ${crossCheckNames.joinToString(", ")}")
        }
        if (uvProviderLabel != null && uvSource != resolvedSource) {
            summaryParts.add("UV: $uvProviderLabel")
        }
        val sourceSummary = summaryParts.joinToString(" • ")

        val reconciledBundle = FullWeatherBundle(
            currentTempC = tempC,
            apparentTempC = apparentTempC,
            highTempC = highTempC,
            lowTempC = lowTempC,
            humidityPercent = humidityPercent,
            windSpeedKmh = windSpeedKmh,
            windDirectionDeg = windDirectionDeg,
            surfacePressureHpa = pressureHpa,
            precipitationProbPercent = precipitationProbPercent,
            precipitationMm = precipitationMm,
            uvIndex = uvIndex,
            sunriseLabel = sunriseLabel,
            sunsetLabel = sunsetLabel,
            weatherCode = reconciledCondition.first,
            isDay = reconciledCondition.second,
            conditionLabel = reconciledCondition.third,
            source = resolvedSource,
            sourceSummary = sourceSummary,
            hourly = enrichedHourly,
            daily = enrichedDaily,
            latitude = anchor.bundle.latitude,
            longitude = anchor.bundle.longitude,
            validAtMillis = anchor.bundle.validAtMillis,
            fetchedAtMillis = nowMillis
        )

        return WeatherReconciliationReport(
            bundle = reconciledBundle,
            activeSources = activeSources,
            uvSource = uvSource,
            replacedFields = replacedFields,
            fieldOutcomes = fieldOutcomes,
            discrepancies = discrepancies
        )
    }

    private fun isSnapshotFresh(snapshot: WeatherProviderSnapshot, nowMillis: Long): Boolean {
        val ageMs = nowMillis - snapshot.bundle.validAtMillis
        return ageMs in -WeatherQualityValidator.FORECAST_MAX_FUTURE_LEAD_MS..PRIMARY_STALE_FOR_OVERRIDE_MS
    }

    private fun ageMinutes(snapshot: WeatherProviderSnapshot, nowMillis: Long): Long {
        return ((nowMillis - snapshot.bundle.validAtMillis) / 60_000L).coerceAtLeast(0L)
    }

    private fun selectFreshPreferred(
        first: WeatherProviderSnapshot,
        second: WeatherProviderSnapshot,
        nowMillis: Long
    ): WeatherProviderSnapshot {
        val firstFresh = isSnapshotFresh(first, nowMillis)
        val secondFresh = isSnapshotFresh(second, nowMillis)
        return when {
            firstFresh && !secondFresh -> first
            secondFresh && !firstFresh -> second
            else -> first // Respect priority order (WeatherAPI.com > Open-Meteo)
        }
    }

    private fun <T> selectBestValidSnapshot(
        candidates: List<Pair<WeatherProviderSnapshot, T>>,
        nowMillis: Long
    ): Pair<WeatherProviderSnapshot, T> {
        val fresh = candidates.filter { isSnapshotFresh(it.first, nowMillis) }
        val pool = fresh.ifEmpty { candidates }
        return pool.first() // Order is strictly MET Norway -> WeatherAPI.com -> Open-Meteo
    }

    private fun circularAngleDiffDeg(a: Int, b: Int): Int {
        val diff = abs(a - b) % 360
        return minOf(diff, 360 - diff)
    }

    private fun enrichHourlyFromSecondaries(
        anchor: List<HourlyForecastPoint>,
        secondary1: List<HourlyForecastPoint>,
        secondary2: List<HourlyForecastPoint>
    ): List<HourlyForecastPoint> {
        if (anchor.isEmpty()) {
            return secondary1.ifEmpty { secondary2 }.take(24)
        }
        val sec1ByHour = secondary1.associateBy { it.isoTime.take(13) }
        val sec2ByHour = secondary2.associateBy { it.isoTime.take(13) }
        return anchor.take(24).map { base ->
            val key = base.isoTime.take(13)
            val s1 = sec1ByHour[key]
            val s2 = sec2ByHour[key]
            val uv = if (base.uvIndex > 0f) {
                base.uvIndex
            } else {
                listOfNotNull(s1?.uvIndex, s2?.uvIndex).firstOrNull { it.isFinite() && it in 0.001f..18f } ?: 0f
            }
            val precipProb = base.precipitationProbPercent?.takeIf { it in 0..100 }
                ?: listOfNotNull(s1?.precipitationProbPercent, s2?.precipitationProbPercent)
                    .firstOrNull { it in 0..100 }
            if (uv == base.uvIndex && precipProb == base.precipitationProbPercent) {
                base
            } else {
                base.copy(uvIndex = uv, precipitationProbPercent = precipProb)
            }
        }
    }

    private fun enrichDailyFromSecondaries(
        anchor: List<DailyForecastPoint>,
        secondary1: List<DailyForecastPoint>,
        secondary2: List<DailyForecastPoint>
    ): List<DailyForecastPoint> {
        if (anchor.isEmpty()) {
            return secondary1.ifEmpty { secondary2 }
        }
        val sec1ByDate = secondary1.associateBy { it.isoDate }
        val sec2ByDate = secondary2.associateBy { it.isoDate }
        return anchor.map { base ->
            val s1 = sec1ByDate[base.isoDate]
            val s2 = sec2ByDate[base.isoDate]
            val sunrise = base.sunriseLabel.takeIf { it.isNotBlank() && it != "--:--" }
                ?: listOfNotNull(s1?.sunriseLabel, s2?.sunriseLabel).firstOrNull { it.isNotBlank() && it != "--:--" }
                ?: "--:--"
            val sunset = base.sunsetLabel.takeIf { it.isNotBlank() && it != "--:--" }
                ?: listOfNotNull(s1?.sunsetLabel, s2?.sunsetLabel).firstOrNull { it.isNotBlank() && it != "--:--" }
                ?: "--:--"
            val uvMax = if (base.uvIndexMax > 0f) {
                base.uvIndexMax
            } else {
                listOfNotNull(s1?.uvIndexMax, s2?.uvIndexMax).firstOrNull { it.isFinite() && it in 0.001f..18f } ?: 0f
            }
            val precipProbMax = base.precipitationProbMax?.takeIf { it in 0..100 }
                ?: listOfNotNull(s1?.precipitationProbMax, s2?.precipitationProbMax)
                    .firstOrNull { it in 0..100 }
            if (sunrise == base.sunriseLabel && sunset == base.sunsetLabel && uvMax == base.uvIndexMax && precipProbMax == base.precipitationProbMax) {
                base
            } else {
                base.copy(
                    sunriseLabel = sunrise,
                    sunsetLabel = sunset,
                    uvIndexMax = uvMax,
                    precipitationProbMax = precipProbMax
                )
            }
        }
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
                val blendedProb = weightedMean(
                    pts.mapNotNull { (w, p) ->
                        p.precipitationProbPercent?.takeIf { it in 0..100 }?.toFloat()?.let { it to w }
                    }
                )?.roundToInt()?.coerceIn(0, 100)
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
                val probMax = weightedMean(
                    pts.mapNotNull { (w, p) ->
                        p.precipitationProbMax?.takeIf { it in 0..100 }?.toFloat()?.let { it to w }
                    }
                )?.roundToInt()?.coerceIn(0, 100)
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
