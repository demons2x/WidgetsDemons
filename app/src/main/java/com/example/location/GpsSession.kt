package com.example.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * Isolated Android GPS / Network / Passive location acquisition session.
 * Emits raw [LocFix] coordinates via [GpsSessionOutcome] with zero coupling to
 * weather providers or reverse geocoding APIs.
 */
class GpsSession(context: Context) {

    private val appContext = context.applicationContext

    fun hasForegroundPermission(): Boolean {
        val hasCoarse = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val hasFine = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        return hasCoarse || hasFine
    }

    fun hasBackgroundPermission(): Boolean {
        if (!hasForegroundPermission()) return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.ACCESS_BACKGROUND_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    @SuppressLint("MissingPermission")
    suspend fun acquireFix(
        force: Boolean = false,
        activeTimeoutOverrideMs: Long? = null,
        isBackground: Boolean = false
    ): GpsSessionOutcome = withContext(Dispatchers.IO) {
        val hasCoarse = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val hasFine = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasCoarse && !hasFine) {
            return@withContext GpsSessionOutcome.PermissionMissing
        }

        if (isBackground && !hasBackgroundPermission()) {
            return@withContext GpsSessionOutcome.BackgroundPermissionMissing
        }

        val lm = appContext.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            ?: return@withContext GpsSessionOutcome.FixUnavailable
        if (!LocationManagerCompat.isLocationEnabled(lm)) {
            return@withContext GpsSessionOutcome.LocationDisabled
        }

        val now = System.currentTimeMillis()
        val minInterval = if (isBackground) BACKGROUND_GPS_MIN_INTERVAL_MS else GPS_MIN_INTERVAL_MS
        val lastResolve = if (isBackground) lastBackgroundGpsResolveAtMillis else lastGpsResolveAtMillis
        if (!force && (now - lastResolve) < minInterval) {
            return@withContext GpsSessionOutcome.FixUnavailable
        }

        val activeTimeoutMs = activeTimeoutOverrideMs ?: when {
            force -> 6_000L
            isBackground -> 3_000L
            else -> 3_500L
        }

        val fix = fetchBestFixWithLocationManager(
            lm = lm,
            hasFine = hasFine,
            forceActive = force,
            activeTimeoutMs = activeTimeoutMs
        ) ?: return@withContext GpsSessionOutcome.FixUnavailable

        val resolvedAt = System.currentTimeMillis()
        lastGpsResolveAtMillis = resolvedAt
        if (isBackground) {
            lastBackgroundGpsResolveAtMillis = resolvedAt
        }
        GpsSessionOutcome.Acquired(fix)
    }

    @SuppressLint("MissingPermission")
    private fun readBestLastKnownFix(
        lm: LocationManager,
        hasFine: Boolean,
        nowMillis: Long = System.currentTimeMillis()
    ): LocFix? {
        val candidates = mutableListOf<LocFix>()
        val providersToCheck = buildList {
            if (hasFine) add(LocationManager.GPS_PROVIDER)
            add(LocationManager.NETWORK_PROVIDER)
            add(LocationManager.PASSIVE_PROVIDER)
        }
        for (provider in providersToCheck) {
            val loc = try {
                lm.getLastKnownLocation(provider)
            } catch (_: SecurityException) {
                null
            } catch (_: IllegalArgumentException) {
                null
            } catch (_: Throwable) {
                null
            }
            val fix = loc?.toLocFix(provider)
            if (fix != null && LocFixSelector.isValidFix(fix, nowMillis)) {
                candidates.add(fix)
            }
        }
        return LocFixSelector.selectBestFix(candidates, nowMillis)
    }

    @SuppressLint("MissingPermission")
    private suspend fun fetchBestFixWithLocationManager(
        lm: LocationManager,
        hasFine: Boolean,
        forceActive: Boolean,
        activeTimeoutMs: Long
    ): LocFix? {
        val nowMillis = System.currentTimeMillis()
        val lastKnown = readBestLastKnownFix(lm, hasFine, nowMillis)
        if (!forceActive && lastKnown != null) {
            val ageMs = nowMillis - lastKnown.timeMillis
            if (ageMs in 0L..FRESH_LAST_KNOWN_MAX_AGE_MS &&
                lastKnown.accuracyMeters <= USABLE_LAST_KNOWN_ACCURACY_METERS
            ) {
                return lastKnown
            }
        }

        val enabledProviders = buildList {
            val available = runCatching { lm.allProviders }.getOrDefault(emptyList())
            if (hasFine &&
                available.contains(LocationManager.GPS_PROVIDER) &&
                runCatching { lm.isProviderEnabled(LocationManager.GPS_PROVIDER) }.getOrDefault(false)
            ) {
                add(LocationManager.GPS_PROVIDER)
            }
            if (available.contains(LocationManager.NETWORK_PROVIDER) &&
                runCatching { lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER) }.getOrDefault(false)
            ) {
                add(LocationManager.NETWORK_PROVIDER)
            }
            if (available.contains(LocationManager.PASSIVE_PROVIDER) &&
                runCatching { lm.isProviderEnabled(LocationManager.PASSIVE_PROVIDER) }.getOrDefault(false)
            ) {
                add(LocationManager.PASSIVE_PROVIDER)
            }
        }

        if (enabledProviders.isEmpty()) {
            return lastKnown
        }

        val activeFix = requestLocationUpdatesWithFallback(
            lm = lm,
            providers = enabledProviders,
            timeoutMs = activeTimeoutMs
        )
        return LocFixSelector.selectBestFix(
            candidates = listOfNotNull(activeFix, lastKnown),
            nowMillis = System.currentTimeMillis()
        )
    }

    @SuppressLint("MissingPermission")
    private suspend fun requestLocationUpdatesWithFallback(
        lm: LocationManager,
        providers: List<String>,
        timeoutMs: Long
    ): LocFix? {
        return withTimeoutOrNull(timeoutMs + 300L) {
            suspendCancellableCoroutine { cont ->
                val lock = Any()
                val collected = mutableListOf<LocFix>()
                val activeProviders = providers.toMutableSet()
                var finished = false
                val mainHandler = Handler(Looper.getMainLooper())
                var graceRunnable: Runnable? = null
                var timeoutRunnable: Runnable? = null
                var listenerRef: LocationListener? = null

                fun finishLocked() {
                    if (finished) return
                    finished = true
                    graceRunnable?.let { mainHandler.removeCallbacks(it) }
                    timeoutRunnable?.let { mainHandler.removeCallbacks(it) }
                    listenerRef?.let { l -> runCatching { lm.removeUpdates(l) } }
                    val best = LocFixSelector.selectBestFix(collected, System.currentTimeMillis())
                    if (cont.isActive) cont.resume(best)
                }

                val listener = object : LocationListener {
                    override fun onLocationChanged(location: Location) {
                        val now = System.currentTimeMillis()
                        val fix = location.toLocFix(location.provider ?: LocationManager.GPS_PROVIDER)
                        if (!LocFixSelector.isValidFix(fix, now)) return
                        synchronized(lock) {
                            if (finished) return
                            collected.add(fix)
                            val isHighAccuracy = fix.accuracyMeters <= HIGH_ACCURACY_THRESHOLD_METERS
                            val hasGpsWaiting = activeProviders.contains(LocationManager.GPS_PROVIDER)
                            if (isHighAccuracy || !hasGpsWaiting) {
                                finishLocked()
                            } else if (graceRunnable == null) {
                                val r = Runnable {
                                    synchronized(lock) {
                                        finishLocked()
                                    }
                                }
                                graceRunnable = r
                                mainHandler.postDelayed(r, 1_500L)
                            }
                        }
                    }

                    override fun onLocationChanged(locations: MutableList<Location>) {
                        locations.forEach { onLocationChanged(it) }
                    }

                    override fun onProviderEnabled(provider: String) {
                        synchronized(lock) {
                            if (!finished && providers.contains(provider)) {
                                activeProviders.add(provider)
                            }
                        }
                    }

                    override fun onProviderDisabled(provider: String) {
                        synchronized(lock) {
                            if (finished) return
                            activeProviders.remove(provider)
                            if (collected.isNotEmpty() || activeProviders.isEmpty()) {
                                finishLocked()
                            }
                        }
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {
                        // Required on API 24-28 to avoid AbstractMethodError
                    }
                }
                listenerRef = listener

                val tRunnable = Runnable {
                    synchronized(lock) {
                        finishLocked()
                    }
                }
                timeoutRunnable = tRunnable
                mainHandler.postDelayed(tRunnable, timeoutMs)

                cont.invokeOnCancellation {
                    synchronized(lock) {
                        finished = true
                        graceRunnable?.let { mainHandler.removeCallbacks(it) }
                        mainHandler.removeCallbacks(tRunnable)
                        runCatching { lm.removeUpdates(listener) }
                    }
                }

                var registeredCount = 0
                for (provider in providers) {
                    val registered = try {
                        lm.requestLocationUpdates(
                            provider,
                            0L,
                            0f,
                            listener,
                            Looper.getMainLooper()
                        )
                        true
                    } catch (_: SecurityException) {
                        activeProviders.remove(provider)
                        false
                    } catch (_: IllegalArgumentException) {
                        activeProviders.remove(provider)
                        false
                    } catch (_: Throwable) {
                        activeProviders.remove(provider)
                        false
                    }
                    if (registered) registeredCount++
                }
                if (registeredCount == 0) {
                    synchronized(lock) {
                        finishLocked()
                    }
                }
            }
        }
    }

    private fun Location.toLocFix(fallbackProvider: String): LocFix {
        return LocFix(
            latitude = latitude,
            longitude = longitude,
            accuracyMeters = if (hasAccuracy()) accuracy else Float.MAX_VALUE,
            provider = provider ?: fallbackProvider,
            timeMillis = time
        )
    }

    companion object {
        private const val GPS_MIN_INTERVAL_MS = 5L * 60_000L
        private const val BACKGROUND_GPS_MIN_INTERVAL_MS = 15L * 60_000L
        private const val FRESH_LAST_KNOWN_MAX_AGE_MS = 5L * 60_000L
        private const val HIGH_ACCURACY_THRESHOLD_METERS = 65f
        private const val USABLE_LAST_KNOWN_ACCURACY_METERS = 1_500f

        @Volatile
        private var lastGpsResolveAtMillis: Long = 0L

        @Volatile
        private var lastBackgroundGpsResolveAtMillis: Long = 0L
    }
}
