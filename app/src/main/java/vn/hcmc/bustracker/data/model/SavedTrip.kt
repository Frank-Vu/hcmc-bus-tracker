package vn.hcmc.bustracker.data.model

/**
 * A saved favorite or recent trip — enough to navigate straight back into a
 * line's journey screen with the exact direction and destination preselected.
 */
data class SavedTrip(
    val lineId: String,
    val lineName: String,
    val direction: Direction,
    val destIndex: Int,
    val destName: String,
    val savedAtMs: Long,
) {
    /** Logical identity for deduplication & favorite toggling. */
    fun matches(lineId: String, direction: Direction, destIndex: Int): Boolean =
        this.lineId == lineId && this.direction == direction && this.destIndex == destIndex
}