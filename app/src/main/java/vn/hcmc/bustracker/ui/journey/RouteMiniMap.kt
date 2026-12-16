package vn.hcmc.bustracker.ui.journey

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import vn.hcmc.bustracker.data.model.BusStop
import vn.hcmc.bustracker.domain.projectStops

/**
 * Offline route mini-map: the stop polyline projected with pure math
 * ([projectStops]), color-coded by trip phase. No tiles, no network — just
 * the bundled coordinates.
 *
 * - passed segments: outlineVariant
 * - active/remaining segments (currentIndex..destIndex): primary
 * - segments beyond the destination: muted outline
 * - start: ring; destination: filled primary dot; current position: tertiary
 *   dot with a halo (when a fix has locked the index).
 */
@Composable
fun RouteMiniMap(
    stops: List<BusStop>,
    currentIndex: Int,
    destIndex: Int,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    ElevatedCard(modifier) {
        BoxWithConstraints(Modifier.fillMaxWidth().height(150.dp).padding(8.dp)) {
            val widthPx = constraints.maxWidth
            val heightPx = constraints.maxHeight
            val points = remember(stops, widthPx, heightPx) {
                projectStops(stops, widthPx.toFloat(), heightPx.toFloat(), 10f)
            }
            val dest = destIndex.coerceIn(0, points.lastIndex.coerceAtLeast(0))
            val current = currentIndex.coerceAtLeast(-1).coerceAtMost(points.lastIndex)

            Canvas(Modifier.fillMaxWidth().fillMaxHeight()) {
                if (points.isEmpty()) return@Canvas

                // Route segments, color-coded by trip phase.
                for (i in 1..points.lastIndex) {
                    val color = when {
                        current >= 0 && i <= current -> colors.outlineVariant
                        i <= dest -> colors.primary
                        else -> colors.outline
                    }
                    drawLine(
                        color = color,
                        start = Offset(points[i - 1].x, points[i - 1].y),
                        end = Offset(points[i].x, points[i].y),
                        strokeWidth = 3.dp.toPx(),
                        cap = StrokeCap.Round,
                    )
                }

                // Subtle dots for every stop.
                points.forEach { p ->
                    drawCircle(colors.outline, radius = 2.dp.toPx(), center = Offset(p.x, p.y))
                }
                // Start marker: larger ring.
                points.first().let {
                    drawCircle(
                        color = colors.primary,
                        radius = 5.dp.toPx(),
                        center = Offset(it.x, it.y),
                        style = Stroke(width = 2.dp.toPx()),
                    )
                }
                // Destination marker: filled primary dot.
                points[dest].let {
                    drawCircle(colors.primary, radius = 5.dp.toPx(), center = Offset(it.x, it.y))
                }
                // Current position: tertiary dot with a soft halo.
                if (current >= 0) {
                    points[current].let {
                        drawCircle(colors.tertiary.copy(alpha = 0.25f), radius = 9.dp.toPx(), center = Offset(it.x, it.y))
                        drawCircle(colors.tertiary, radius = 4.dp.toPx(), center = Offset(it.x, it.y))
                    }
                }
            }
        }
    }
}