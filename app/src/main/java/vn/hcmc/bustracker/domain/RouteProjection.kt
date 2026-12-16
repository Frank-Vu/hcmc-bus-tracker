package vn.hcmc.bustracker.domain

import kotlin.math.cos
import kotlin.math.min
import vn.hcmc.bustracker.data.model.BusStop

/** One stop projected into canvas coordinates (px), origin top-left. */
data class ProjectedPoint(val x: Float, val y: Float)

/**
 * Pure equirectangular projection for the route mini-map — zero Compose or
 * Android imports, unit-tested.
 *
 * Longitude is scaled by cos(mean latitude) so HCMC routes keep their true
 * geographic aspect ratio; a single uniform scale is taken from the limiting
 * axis so the route is centered inside the padded box (never stretched per
 * axis), and Y is flipped so north is up. Degenerate inputs (zero span,
 * single point, identical coordinates, zero-size canvas) return finite
 * centered points — never NaN or Infinity.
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
    // Uniform scale from the limiting axis: normalizing each axis
    // independently would cancel the lonScale correction and stretch the
    // route to fill the box. Infinity keeps the scale finite for whichever
    // axis has a non-zero span.
    var scale = Double.POSITIVE_INFINITY
    if (spanX > 0.0) scale = min(scale, boxW / spanX)
    if (spanY > 0.0) scale = min(scale, boxH / spanY)
    return stops.indices.map { i ->
        val x = if (spanX > 0.0) {
            padding + (boxW - spanX * scale) / 2 + (xs[i] - minX) * scale
        } else {
            padding + boxW / 2
        }
        // Y is flipped: larger latitude (north) maps to a smaller y.
        val y = if (spanY > 0.0) {
            padding + (boxH - spanY * scale) / 2 + (spanY - (ys[i] - minY)) * scale
        } else {
            padding + boxH / 2
        }
        ProjectedPoint(x.toFloat(), y.toFloat())
    }
}