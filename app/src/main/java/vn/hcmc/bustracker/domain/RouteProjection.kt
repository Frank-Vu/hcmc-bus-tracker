package vn.hcmc.bustracker.domain

import kotlin.math.cos
import vn.hcmc.bustracker.data.model.BusStop

/** One stop projected into canvas coordinates (px), origin top-left. */
data class ProjectedPoint(val x: Float, val y: Float)

/**
 * Pure equirectangular projection for the route mini-map — zero Compose or
 * Android imports, unit-tested.
 *
 * Longitude is scaled by cos(mean latitude) so HCMC routes keep their true
 * geographic aspect ratio; the route is centered inside the padded box and Y
 * is flipped so north is up. Degenerate inputs (zero span, single point,
 * identical coordinates, zero-size canvas) return finite centered points —
 * never NaN or Infinity.
 */
fun projectStops(
    stops: List<BusStop>,
    width: Float,
    height: Float,
    padding: Float,
): List<ProjectedPoint> {
    if (stops.isEmpty()) return emptyList()
    val meanLat = stops.sumOf { it.latitude } / stops.size
    val lonScale = cos(Math.toRadians(meanLat))
    val xs = stops.map { it.longitude * lonScale }
    val ys = stops.map { it.latitude }
    val minX = xs.min()
    val maxX = xs.max()
    val minY = ys.min()
    val maxY = ys.max()
    val spanX = maxX - minX
    val spanY = maxY - minY
    val boxW = width - 2 * padding
    val boxH = height - 2 * padding
    if (boxW <= 0f || boxH <= 0f) {
        return List(stops.size) { ProjectedPoint(width / 2f, height / 2f) }
    }
    return stops.indices.map { i ->
        val x = if (spanX <= 0.0) {
            padding + boxW / 2
        } else {
            padding + (xs[i] - minX) / spanX * boxW
        }
        // Y is flipped: larger latitude (north) maps to a smaller y.
        val y = if (spanY <= 0.0) {
            padding + boxH / 2
        } else {
            padding + boxH - (ys[i] - minY) / spanY * boxH
        }
        ProjectedPoint(x.toFloat(), y.toFloat())
    }
}