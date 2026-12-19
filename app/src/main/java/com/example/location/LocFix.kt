package com.example.location

/**
 * Pure coordinate fix produced by Android device location providers
 * (GPS, Network, Passive). Strictly independent of any weather API or geocoding service.
 */
data class LocFix(
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Float,
    val provider: String,
    val timeMillis: Long
)

sealed interface GpsSessionOutcome {
    data class Acquired(val fix: LocFix) : GpsSessionOutcome
    data object PermissionMissing : GpsSessionOutcome
    data object BackgroundPermissionMissing : GpsSessionOutcome
    data object LocationDisabled : GpsSessionOutcome
    data object FixUnavailable : GpsSessionOutcome
}

object LocFixSelector {
    const val RECENCY_TIE_WINDOW_MS = 2L * 60_000L
    const val MAX_STALE_FIX_AGE_MS = 2L * 60L * 60_000L
    const val MAX_FUTURE_DRIFT_MS = 60_000L

    fun isValidCoordinateValues(latitude: Double, longitude: Double): Boolean {
        return latitude.isFinite() &&
            longitude.isFinite() &&
            (latitude != 0.0 || longitude != 0.0) &&
            latitude in -90.0..90.0 &&
            longitude in -180.0..180.0
    }

    fun isValidFix(fix: LocFix, nowMillis: Long = System.currentTimeMillis()): Boolean {
        if (!isValidCoordinateValues(fix.latitude, fix.longitude)) return false
        if (fix.timeMillis <= 0L) return false
        if (fix.timeMillis > nowMillis + MAX_FUTURE_DRIFT_MS) return false
        if ((nowMillis - fix.timeMillis) > MAX_STALE_FIX_AGE_MS) return false
        if (!fix.accuracyMeters.isFinite() || fix.accuracyMeters < 0f) return false
        return true
    }

    fun selectBestFix(
        candidates: List<LocFix>,
        nowMillis: Long = System.currentTimeMillis()
    ): LocFix? {
        val valid = candidates.filter { isValidFix(it, nowMillis) }
        if (valid.isEmpty()) return null

        val newestTime = valid.maxOf { it.timeMillis }
        val nearNewest = valid.filter { candidate ->
            (newestTime - candidate.timeMillis) <= RECENCY_TIE_WINDOW_MS
        }
        return nearNewest.minWithOrNull(
            compareBy<LocFix> { it.accuracyMeters }
                .thenByDescending { it.timeMillis }
        ) ?: valid.maxByOrNull { it.timeMillis }
    }
}
