package vn.hcmc.bustracker.domain

import vn.hcmc.bustracker.data.model.BusStop
import javax.inject.Inject

data class GpsPoint(val latitude: Double, val longitude: Double)

data class TrackingEvaluation(
    val nearestStopIndex: Int,
    val metersToNearestStop: Double,
)

/**
 * Pure domain logic — no Android dependencies, fully unit-tested.
 * Finds the stop nearest to the user (Haversine distance in meters).
 */
class TrackingEngine @Inject constructor() {

    /**
     * Nearest stop within [fromIndex]..[toIndex] (bounds coerced into the list,
     * ties broken toward the lower index). The range lets TripProgress search a
     * local forward window instead of the whole line on every fix.
     * Returns null for an empty stop list, an inverted range, or bounds lying
     * completely outside the list — those are never silently clamped, so
     * callers can fail explicitly.
     */
    fun evaluate(
        stops: List<BusStop>,
        position: GpsPoint,
        fromIndex: Int = 0,
        toIndex: Int = stops.lastIndex,
    ): TrackingEvaluation? {
        if (stops.isEmpty()) return null
        // Out-of-bounds guard BEFORE coercing: clamping first would turn a
        // garbage range into a valid-looking edge search.
        if (fromIndex > toIndex || fromIndex > stops.lastIndex || toIndex < 0) return null
        val from = fromIndex.coerceIn(0, stops.lastIndex)
        val to = toIndex.coerceIn(0, stops.lastIndex)
        var bestIndex = from
        var bestMeters = Double.MAX_VALUE
        for (i in from..to) {
            val d = distanceMeters(position, GpsPoint(stops[i].latitude, stops[i].longitude))
            if (d < bestMeters) {
                bestMeters = d
                bestIndex = i
            }
        }
        return TrackingEvaluation(bestIndex, bestMeters)
    }

    companion object {
        /** Haversine formula, returns meters. */
        fun distanceMeters(a: GpsPoint, b: GpsPoint): Double {
            val r = 6_371_000.0
            val dLat = Math.toRadians(b.latitude - a.latitude)
            val dLon = Math.toRadians(b.longitude - a.longitude)
            val sinLat = kotlin.math.sin(dLat / 2)
            val sinLon = kotlin.math.sin(dLon / 2)
            val h = sinLat * sinLat +
                kotlin.math.cos(Math.toRadians(a.latitude)) *
                kotlin.math.cos(Math.toRadians(b.latitude)) * sinLon * sinLon
            // Clamp guards floating-point drift so sqrt/asin can never see < 0 or > 1.
            return 2 * r * kotlin.math.asin(kotlin.math.sqrt(h.coerceIn(0.0, 1.0)))
        }
    }
}