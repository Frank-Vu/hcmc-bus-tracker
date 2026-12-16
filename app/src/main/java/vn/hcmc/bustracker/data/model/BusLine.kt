package vn.hcmc.bustracker.data.model

/**
 * A single stop on a bus line. Coordinates are WGS84 (GPS) decimal degrees.
 */
data class BusStop(
    val name: String,
    val latitude: Double,
    val longitude: Double,
)

enum class Direction { FORWARD, REVERSE }

/** The opposing direction of travel on the same line. */
fun Direction.opposite(): Direction = when (this) {
    Direction.FORWARD -> Direction.REVERSE
    Direction.REVERSE -> Direction.FORWARD
}

/**
 * A bus line: ordered stop lists per direction.
 *
 * [reverseStops] holds the real inbound stop list when EBMS provides one
 * (HCMC has many one-way streets, so reversing the outbound list would put
 * stops on the wrong streets). When it is empty, the opposite direction
 * falls back to reversing [stops].
 */
data class BusLine(
    val id: String,
    val name: String,
    val stops: List<BusStop>,
    val reverseStops: List<BusStop> = emptyList(),
) {
    fun stopsIn(direction: Direction): List<BusStop> = when (direction) {
        Direction.FORWARD -> stops
        Direction.REVERSE -> reverseStops.ifEmpty { stops.asReversed() }
    }
}