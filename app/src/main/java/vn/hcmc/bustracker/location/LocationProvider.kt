package vn.hcmc.bustracker.location

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Signals that location services are off — the master switch, checked on every
 * API level (API 31+ only checking FUSED_PROVIDER presence misses a turned-off
 * switch, because the provider object still exists). TrackingService surfaces
 * this as a localized error with a Location-settings action.
 */
class LocationDisabledException : IllegalStateException("Location services are off")

/**
 * Battery-friendly location stream.
 *
 * - Requests updates only every [MIN_TIME_MS] and only after moving [MIN_DISTANCE_M]
 *   (avoids constant GPS wake-ups while stationary).
 * - Uses FUSED_PROVIDER on API 31+ (AOSP fused — no Play Services needed),
 *   falling back to GPS + NETWORK on older releases; seeds the flow with a
 *   fresh, accurate known fix so tracking starts fast on a warm GPS.
 * - Registers with an explicit Looper (never relies on the collector's thread).
 * - Watches the master location switch via MODE_CHANGED broadcasts: turning
 *   location off mid-trip closes the flow with [LocationDisabledException]
 *   instead of hanging silently.
 * - Permission revocation / missing services surface as flow errors instead of
 *   silent hangs or crashes; wild fixes are filtered by accuracy limits in
 *   TrackingService and by TripProgress's on-route radius.
 */
@Singleton
class LocationProvider @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    /** Either fine or approximate permission is enough (approximate is tracked with wider tolerance). */
    fun hasLocationPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    /** Fine vs approximate grant decides how coarse a GPS fix may be (TrackingService). */
    fun hasFineLocationPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    fun updates(): Flow<Location> = callbackFlow {
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager

        // Master switch check on ALL API levels — getProvider(FUSED) alone is
        // non-null even when location is turned off.
        if (!LocationManagerCompat.isLocationEnabled(lm)) {
            close(LocationDisabledException())
            return@callbackFlow
        }

        val listener = LocationListener { location -> trySend(location) }

        val providers = activeProviders(lm)
        if (providers.isEmpty()) {
            close(LocationDisabledException())
            return@callbackFlow
        }

        val registration = runCatching {
            for (provider in providers) {
                lm.requestLocationUpdates(provider, MIN_TIME_MS, MIN_DISTANCE_M, listener, Looper.getMainLooper())
            }
        }
        if (registration.isFailure) {
            // SecurityException here means the permission was revoked mid-trip.
            close(registration.exceptionOrNull() ?: SecurityException("Location access failed."))
            return@callbackFlow
        }

        // Mid-trip location-off detection: the master switch broadcast ends the
        // flow so the service can explain it instead of stalling.
        val modeReceiver = object : BroadcastReceiver() {
            override fun onReceive(receiverContext: Context?, intent: Intent?) {
                if (!LocationManagerCompat.isLocationEnabled(lm)) {
                    close(LocationDisabledException())
                }
            }
        }
        ContextCompat.registerReceiver(
            context,
            modeReceiver,
            IntentFilter(LocationManager.MODE_CHANGED_ACTION),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )

        // Seed with fresh known fixes so the first snapshot is fast; stale or
        // wildly inaccurate seeds would mislock the trip start.
        for (provider in providers) {
            runCatching { lm.getLastKnownLocation(provider) }
                .getOrNull()
                ?.takeIf { isFreshSeed(it) }
                ?.let { location -> trySend(location) }
        }

        awaitClose {
            runCatching { lm.removeUpdates(listener) }
            runCatching { context.unregisterReceiver(modeReceiver) }
        }
    }

    /** A seed is usable only if it is at most 2 minutes old and accurate enough. */
    private fun isFreshSeed(location: Location): Boolean {
        val ageMs = if (location.elapsedRealtimeNanos > 0L) {
            (SystemClock.elapsedRealtimeNanos() - location.elapsedRealtimeNanos) / 1_000_000.0
        } else {
            (System.currentTimeMillis() - location.time).toDouble()
        }
        if (ageMs < 0.0 || ageMs > MAX_SEED_AGE_MS) return false
        return !location.hasAccuracy() || location.accuracy <= SEED_ACCURACY_LIMIT_M
    }

    @Suppress("DEPRECATION") // getProvider is the availability check on the legacy (API < 31) path.
    private fun activeProviders(lm: LocationManager): List<String> {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            lm.getProvider(LocationManager.FUSED_PROVIDER) != null
        ) {
            return listOf(LocationManager.FUSED_PROVIDER)
        }
        return buildList {
            if (lm.getProvider(LocationManager.GPS_PROVIDER) != null &&
                lm.isProviderEnabled(LocationManager.GPS_PROVIDER)
            ) {
                add(LocationManager.GPS_PROVIDER)
            }
            if (lm.getProvider(LocationManager.NETWORK_PROVIDER) != null &&
                lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
            ) {
                add(LocationManager.NETWORK_PROVIDER)
            }
        }
    }

    private companion object {
        const val MIN_TIME_MS = 3_000L   // at most one update every 3 s
        const val MIN_DISTANCE_M = 10f   // and only after moving 10 m
        const val MAX_SEED_AGE_MS = 120_000.0
        const val SEED_ACCURACY_LIMIT_M = 500f
    }
}