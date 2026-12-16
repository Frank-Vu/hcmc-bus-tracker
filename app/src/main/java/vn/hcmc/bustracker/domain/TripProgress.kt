package vn.hcmc.bustracker.domain

import vn.hcmc.bustracker.data.model.BusStop

/**
 * Immutable result of one progress evaluation.
 *
 * [currentIndex] is -1 until the first on-route GPS fix arrives.
 * [pastDestination] is true when the trip has physically moved beyond the
 * destination index without a confirmed arrival — the UI shows an explicit
 * message instead of a silent "0 stops to go" at 0%.
 */
data class TripSnapshot(
    val currentIndex: Int,
    val nearestMeters: Double,
    val remainingStops: Int,
    val percent: Int,
    val arrived: Boolean,
    val onRoute: Boolean,
    val pastDestination: Boolean,
)

/**
 * Pure trip-progress state machine — no Android dependencies, unit-tested.
 *
 * Why not just "nearest stop index == destIndex means arrived":
 * - HCMC inter-stop spacing has a 374 m median (p90 767 m) and 34 suburban
 *   gaps of 5-69 km, so a bare "passed the destination index" test fires
 *   arrival hundreds of metres — or tens of kilometres — early.
 * - 24 of the 25 loop lines have byte-identical coordinates at stop 0 and the
 *   terminal stop (156V is 15.7 m apart), so a distance-only arrival check
 *   fires the instant the user boards at stop 0 of those routes.
 * - 46 non-adjacent stop pairs sit < 30 m apart (overlapping corridors), so a
 *   distance-only match can jump far ahead in a single fix.
 *
 * Rules:
 * - A fix farther than [onRouteRadiusM] from the nearest stop is off-route and
 *   is ignored entirely (no snapping from kilometres away).
 * - Progress is monotonic and windowed: the index only moves forward, and at
 *   most [MAX_STEP_AHEAD] stops per fix, so corridors cannot jump far ahead.
 * - Tunnel / GPS-dropout recovery: 3 consecutive fixes near a stop strictly
 *   ahead re-lock the index forward.
 * - Arrival requires physically being within [arrivalRadiusM] of the
 *   destination stop, having progressed to within 2 stops of it, and (when two
 *   adjacent stops are closer than the arrival radius) being closer to the
 *   destination than to its predecessor.
 */
class TripProgress(
    private val stops: List<BusStop>,
    private val destIndex: Int,
    private val engine: TrackingEngine = TrackingEngine(),
    private val onRouteRadiusM: Double = DEFAULT_ON_ROUTE_RADIUS_M,
    private val arrivalRadiusM: Double = DEFAULT_ARRIVAL_RADIUS_M,
) {
    private var startIndex = -1
    private var currentIndex = -1
    private var arrived = false
    private var forwardFixStreak = 0

    fun update(position: GpsPoint): TripSnapshot {
        if (stops.isEmpty()) {
            return TripSnapshot(-1, Double.MAX_VALUE, 0, 0, false, false, false)
        }
        val dest = destIndex.coerceIn(0, stops.lastIndex)

        if (!arrived) {
            if (currentIndex < 0) lockInitial(position, dest) else advance(position)
        }

        var nearestMeters = if (currentIndex >= 0) {
            TrackingEngine.distanceMeters(position, pointAt(currentIndex))
        } else {
            Double.MAX_VALUE
        }
        val onRoute = currentIndex >= 0 && nearestMeters <= onRouteRadiusM

        if (!arrived && isArrival(position, dest)) {
            arrived = true
            // Pin the index to the destination so an arrived snapshot never
            // carries a stale currentIndex behind the destination stop.
            currentIndex = dest
            nearestMeters = TrackingEngine.distanceMeters(position, pointAt(dest))
        }

        val remaining = if (arrived) 0 else (dest - currentIndex.coerceAtLeast(0)).coerceAtLeast(0)
        val span = (dest - startIndex.coerceAtLeast(0)).coerceAtLeast(1)
        val percent = when {
            arrived -> 100
            currentIndex < 0 -> 0
            else -> ((currentIndex - startIndex.coerceAtLeast(0)) * 100 / span).coerceIn(0, 100)
        }
        val pastDestination = !arrived && currentIndex > dest
        return TripSnapshot(currentIndex, nearestMeters, remaining, percent, arrived, onRoute, pastDestination)
    }

    /**
     * First on-route fix locks the trip. On loop routes stop 0 and the terminal
     * stop are (nearly) coincident, so boarding there can match the terminal
     * index — lock to stop 0 instead, otherwise arrival fires while the user is
     * still standing at the boarding stop.
     */
    private fun lockInitial(position: GpsPoint, dest: Int) {
        val evaluation = engine.evaluate(stops, position) ?: return
        if (evaluation.metersToNearestStop > onRouteRadiusM) return
        val matched = evaluation.nearestStopIndex
        val locked = if (dest > 0 && matched == dest &&
            TrackingEngine.distanceMeters(position, pointAt(0)) <= onRouteRadiusM
        ) {
            0
        } else {
            matched
        }
        startIndex = locked
        currentIndex = locked
    }

    /**
     * Forward-only progression inside the local window
     * currentIndex..currentIndex+[MAX_STEP_AHEAD]. A miss checks the global
     * range ahead; only [CONSECUTIVE_FORWARD_FIXES] consecutive fixes near a
     * stop strictly ahead re-lock forward (tunnel / GPS-dropout recovery).
     */
    private fun advance(position: GpsPoint) {
        val windowTo = (currentIndex + MAX_STEP_AHEAD).coerceAtMost(stops.lastIndex)
        val local = engine.evaluate(stops, position, currentIndex, windowTo)
        if (local != null && local.metersToNearestStop <= onRouteRadiusM) {
            currentIndex = local.nearestStopIndex
            forwardFixStreak = 0
            return
        }
        val ahead = engine.evaluate(stops, position, currentIndex + 1, stops.lastIndex)
        if (ahead != null && ahead.metersToNearestStop <= onRouteRadiusM) {
            forwardFixStreak++
            if (forwardFixStreak >= CONSECUTIVE_FORWARD_FIXES) {
                currentIndex = ahead.nearestStopIndex
                forwardFixStreak = 0
            }
        } else {
            forwardFixStreak = 0
        }
    }

    /**
     * Arrival requires all of:
     * - within [arrivalRadiusM] of the destination stop itself;
     * - the trip has physically progressed to within 2 stops of the
     *   destination (blocks boarding at stop 0 of a coincident loop route);
     * - when destIndex > 0, closer to the destination than to the stop before
     *   it (blocks firing while stopped at destIndex - 1 when two adjacent
     *   stops are closer than the arrival radius).
     */
    private fun isArrival(position: GpsPoint, dest: Int): Boolean {
        val metersToDest = TrackingEngine.distanceMeters(position, pointAt(dest))
        if (metersToDest > arrivalRadiusM) return false
        if (currentIndex < (dest - 2).coerceAtLeast(0)) return false
        if (dest > 0 && metersToDest > TrackingEngine.distanceMeters(position, pointAt(dest - 1))) return false
        return true
    }

    private fun pointAt(index: Int) = GpsPoint(stops[index].latitude, stops[index].longitude)

    companion object {
        /** Fixes farther than this from the nearest stop are treated as off-route. */
        const val DEFAULT_ON_ROUTE_RADIUS_M = 400.0

        /** Arrival requires being this close to the destination stop itself. */
        const val DEFAULT_ARRIVAL_RADIUS_M = 150.0

        /** Max stops the index may advance per fix (overlapping-corridor guard). */
        private const val MAX_STEP_AHEAD = 5

        /** Consecutive downstream fixes required to re-lock after a GPS dropout. */
        private const val CONSECUTIVE_FORWARD_FIXES = 3
    }
}