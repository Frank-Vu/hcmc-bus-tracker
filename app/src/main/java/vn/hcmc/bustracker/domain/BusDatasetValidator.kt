package vn.hcmc.bustracker.domain

import vn.hcmc.bustracker.data.model.BusLine

/**
 * Pure dataset sanity check — no Android/org.json, unit-tested. Applied to
 * custom imports BEFORE writing to disk and to bundled data on load, so a
 * corrupted file can never crash the app.
 */
object BusDatasetValidator {

    fun validate(lines: List<BusLine>): Boolean {
        if (lines.isEmpty()) return false
        val ids = lines.map { it.id }
        if (ids.any { it.isBlank() } || ids.distinct().size != ids.size) return false
        for (line in lines) {
            if (line.name.isBlank()) return false
            if (line.stops.size < 2) return false
            if (line.reverseStops.isNotEmpty() && line.reverseStops.size < 2) return false
            for (stop in line.stops + line.reverseStops) {
                val lat = stop.latitude
                val lon = stop.longitude
                if (!lat.isFinite() || lat < -90.0 || lat > 90.0) return false
                if (!lon.isFinite() || lon < -180.0 || lon > 180.0) return false
            }
        }
        return true
    }
}