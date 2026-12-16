package vn.hcmc.bustracker.tracking

import vn.hcmc.bustracker.data.model.Direction

/**
 * Immutable snapshot of an active trip, shared between the foreground
 * service and the UI (ViewModels collect it).
 *
 * [direction] and [destIndex] are recorded so the UI can restore them when
 * the user re-enters a line that is being tracked. [currentIndex] is -1
 * until the first on-route GPS fix arrives.
 */
data class TrackingState(
    val lineId: String,
    val lineName: String,
    val direction: Direction,
    val destIndex: Int,
    val destName: String,
    /** Index (in the direction-aware stop list) of the furthest confirmed stop. */
    val currentIndex: Int,
    /** Stops remaining until the destination stop. */
    val remainingStops: Int,
    /** 0..100 progress toward the destination, for the Live Update notification. */
    val percent: Int,
    val arrived: Boolean,
    /** True when the trip physically passed the destination index without arrival. */
    val pastDestination: Boolean = false,
    /** True when relative-progression analysis says the rider goes the wrong way. */
    val wrongDirection: Boolean = false,
)