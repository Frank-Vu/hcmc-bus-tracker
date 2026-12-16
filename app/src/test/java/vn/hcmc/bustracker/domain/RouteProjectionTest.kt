package vn.hcmc.bustracker.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import vn.hcmc.bustracker.data.model.BusStop

class RouteProjectionTest {

    private val stops = listOf(
        BusStop("A", 10.70, 106.60),
        BusStop("B", 10.75, 106.65),
        BusStop("C", 10.80, 106.70),
        BusStop("D", 10.85, 106.75),
    )

    @Test
    fun `every stop gets a point`() {
        assertEquals(4, projectStops(stops, 300f, 150f, 10f).size)
    }

    @Test
    fun `typical input never produces NaN or infinity`() {
        projectStops(stops, 300f, 150f, 10f).forEach {
            assertTrue(it.x.isFinite())
            assertTrue(it.y.isFinite())
        }
    }

    @Test
    fun `north is up`() {
        val points = projectStops(stops, 300f, 150f, 10f)
        // Highest latitude (stop D, north) maps to the smallest y (top edge).
        assertTrue(points[3].y < points[0].y)
    }

    @Test
    fun `points stay inside the padded box`() {
        projectStops(stops, 300f, 150f, 10f).forEach {
            assertTrue(it.x >= 10f && it.x <= 290f)
            assertTrue(it.y >= 10f && it.y <= 140f)
        }
    }

    @Test
    fun `identical stops center without NaN`() {
        val same = List(3) { BusStop("A", 10.7, 106.6) }
        val points = projectStops(same, 300f, 150f, 10f)
        assertTrue(points.all { it.x.isFinite() && it.y.isFinite() })
        assertEquals(150f, points[0].x, 0.01f)
        assertEquals(75f, points[0].y, 0.01f)
    }

    @Test
    fun `degenerate canvas returns centered points`() {
        // Padding larger than the canvas: every point collapses to the center.
        val points = projectStops(stops, 10f, 10f, 20f)
        assertTrue(points.all { it.x == 5f && it.y == 5f })
    }

    @Test
    fun `empty input returns empty list`() {
        assertTrue(projectStops(emptyList(), 300f, 150f, 10f).isEmpty())
    }

    @Test
    fun `eastward longitude increases x`() {
        val east = listOf(BusStop("A", 10.7, 106.60), BusStop("B", 10.7, 106.70))
        val points = projectStops(east, 300f, 150f, 10f)
        assertTrue(points[1].x > points[0].x)
    }

    @Test
    fun `uniform scale preserves aspect ratio and centers the route`() {
        // The diagonal sample is height-limited: the drawn span fills boxH
        // exactly, the horizontal span shrinks to the uniform scale instead
        // of being stretched to boxW, and the route is centered in the box.
        val points = projectStops(stops, 300f, 150f, 10f)
        val xs = points.map { it.x }
        val ys = points.map { it.y }
        assertEquals(130f, ys.max() - ys.min(), 0.01f)
        assertTrue(xs.max() - xs.min() < 280f)
        assertEquals(150f, (xs.min() + xs.max()) / 2f, 0.01f)
        assertEquals(75f, (ys.min() + ys.max()) / 2f, 0.01f)
    }
}