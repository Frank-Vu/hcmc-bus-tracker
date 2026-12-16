package vn.hcmc.bustracker.domain

import java.text.Normalizer
import kotlin.math.roundToInt
import vn.hcmc.bustracker.data.model.BusStop

/**
 * Maps a selected destination index from one direction's stop list onto the
 * other direction's list. Pure and unit-tested.
 *
 * Why not `oldStops.lastIndex - destIndex`: 106 of the 138 lines with real
 * inbound data have a different length than the outbound list (line 01: 30 vs
 * 36 stops, line 08: 79 vs 67), so a symmetric inversion silently selects the
 * wrong stop.
 *
 * Rules:
 * - Fewer than 2 stops in the new list → 0 (nothing meaningful to pick).
 * - Default terminus selection (oldDestIndex at the old lastIndex) stays the
 *   terminus of the new list.
 * - Otherwise match the old destination stop geometrically against indices
 *   1..newStops.lastIndex (index 0 is the boarding stop, never a destination):
 *   nearest within [MATCH_RADIUS_M]; when several candidates lie within
 *   [NAME_TIE_RADIUS_M], the one with the same normalized name wins.
 * - No close match → inverted proportional position, clamped to 1..lastIndex.
 */
fun mapDestinationIndex(oldStops: List<BusStop>, oldDestIndex: Int, newStops: List<BusStop>): Int {
    if (newStops.size < 2) return 0
    if (oldStops.isEmpty()) return newStops.lastIndex
    val from = oldDestIndex.coerceIn(0, oldStops.lastIndex)
    if (from >= oldStops.lastIndex) return newStops.lastIndex

    val target = oldStops[from]
    val targetPoint = GpsPoint(target.latitude, target.longitude)
    var bestIndex = -1
    var bestMeters = Double.MAX_VALUE
    val nearCandidates = mutableListOf<Int>()
    for (i in 1..newStops.lastIndex) {
        val candidate = newStops[i]
        val d = TrackingEngine.distanceMeters(targetPoint, GpsPoint(candidate.latitude, candidate.longitude))
        if (d < bestMeters) {
            bestMeters = d
            bestIndex = i
        }
        if (d <= NAME_TIE_RADIUS_M) nearCandidates += i
    }
    if (bestMeters <= MATCH_RADIUS_M) {
        // Duplicate/near-duplicate names around the target: prefer the exact
        // normalized name match so "Bến Thành" doesn't map onto a bus depot.
        if (nearCandidates.size > 1) {
            val nameMatch = nearCandidates.firstOrNull {
                normalizeStopName(newStops[it].name) == normalizeStopName(target.name)
            }
            if (nameMatch != null) return nameMatch
        }
        return bestIndex
    }
    val inverted = ((1.0 - from.toDouble() / oldStops.lastIndex) * newStops.lastIndex).roundToInt()
    return inverted.coerceIn(1, newStops.lastIndex)
}

private const val MATCH_RADIUS_M = 500.0
private const val NAME_TIE_RADIUS_M = 100.0

/** Case- and diacritic-insensitive fold used only for name tie-breaking. */
private fun normalizeStopName(name: String): String =
    Normalizer.normalize(name.lowercase(), Normalizer.Form.NFD)
        .replace(Regex("\\p{Mn}+"), "")
        .replace('đ', 'd')