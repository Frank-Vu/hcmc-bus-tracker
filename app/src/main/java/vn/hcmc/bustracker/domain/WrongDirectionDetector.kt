package vn.hcmc.bustracker.domain

import vn.hcmc.bustracker.data.model.BusStop

/**
 * Pure wrong-direction detection — no Android dependencies, unit-tested.
 *
 * Crucial HCMC constraint: on wide two-way boulevards the outbound and
 * inbound stops sit only 10-30 m apart on opposite sides of the street, so
 * proximity to the opposite direction alone WOULD false-trigger. Detection is
 * based on relative forward progression instead:
 *
 * - The detector tracks the OPPOSITE direction's stop list with a windowed,
 *   monotonic, forward-only tracker (max [MAX_STEP_AHEAD] stops per fix,
 *   fixes beyond [onRouteRadiusM] ignored). When riding the wrong way, that
 *   opposite list is exactly the list the rider physically passes.
 * - Whenever the CHOSEN direction's index strictly advances (proof the bus
 *   genuinely moves forward), suspicion resets and both baselines re-anchor.
 * - A wrong direction is flagged only when the chosen index has NOT advanced
 *   while the opposite index advances by >= [MIN_ADVANCE_STOPS] stops AND
 *   those opposite stops are >= [MIN_ADVANCE_METERS] apart (dense-cluster
 *   and GPS-jitter guard).
 * - Opposite lists with fewer than [MIN_STOPS] stops are too sparse to judge:
 *   never flag.
 */
class WrongDirectionDetector(
    private val oppositeStops: List<BusStop>,
    private val engine: TrackingEngine = TrackingEngine(),
    private val onRouteRadiusM: Double = TripProgress.DEFAULT_ON_ROUTE_RADIUS_M,
) {
    private var oppositeIndex = -1
    private var oppositeBaselineIndex = -1
    private var baselineChosenIndex = -1
    private var wrongDirection = false

    /** Returns true once wrong-direction travel is confirmed (latched until reset). */
    fun update(position: GpsPoint, chosenCurrentIndex: Int): Boolean {
        if (oppositeStops.size < MIN_STOPS) return false
        trackOpposite(position)

        // Chosen-direction forward motion is proof of correct travel: reset.
        if (chosenCurrentIndex > baselineChosenIndex) {
            baselineChosenIndex = chosenCurrentIndex
            wrongDirection = false
            if (oppositeIndex >= 0) oppositeBaselineIndex = oppositeIndex
        }
        // First opposite lock: anchor both baselines to now.
        if (oppositeIndex >= 0 && oppositeBaselineIndex < 0) {
            oppositeBaselineIndex = oppositeIndex
            if (baselineChosenIndex < 0) baselineChosenIndex = chosenCurrentIndex
        }

        if (!wrongDirection &&
            chosenCurrentIndex <= baselineChosenIndex &&
            oppositeIndex >= 0 && oppositeBaselineIndex >= 0 &&
            oppositeIndex - oppositeBaselineIndex >= MIN_ADVANCE_STOPS
        ) {
            val from = oppositeStops[oppositeBaselineIndex]
            val to = oppositeStops[oppositeIndex]
            val meters = TrackingEngine.distanceMeters(
                GpsPoint(from.latitude, from.longitude),
                GpsPoint(to.latitude, to.longitude),
            )
            if (meters >= MIN_ADVANCE_METERS) wrongDirection = true
        }
        return wrongDirection
    }

    /** Windowed, monotonic (never retreats) nearest-opposite-stop tracker. */
    private fun trackOpposite(position: GpsPoint) {
        if (oppositeIndex < 0) {
            val evaluation = engine.evaluate(oppositeStops, position)
            if (evaluation != null && evaluation.metersToNearestStop <= onRouteRadiusM) {
                oppositeIndex = evaluation.nearestStopIndex
            }
            return
        }
        val windowTo = (oppositeIndex + MAX_STEP_AHEAD).coerceAtMost(oppositeStops.lastIndex)
        val evaluation = engine.evaluate(oppositeStops, position, oppositeIndex, windowTo)
        if (evaluation != null && evaluation.metersToNearestStop <= onRouteRadiusM) {
            oppositeIndex = maxOf(oppositeIndex, evaluation.nearestStopIndex)
        }
    }

    companion object {
        /** Fewer opposite stops than this: too sparse to judge direction. */
        private const val MIN_STOPS = 4

        /** Max stops the opposite index may advance per fix. */
        private const val MAX_STEP_AHEAD = 5

        /** Opposite-index advance required to suspect the wrong direction. */
        private const val MIN_ADVANCE_STOPS = 2

        /** Minimum physical spread of the advanced opposite stops (jitter guard). */
        private const val MIN_ADVANCE_METERS = 350.0
    }
}