package vn.hcmc.bustracker.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import vn.hcmc.bustracker.data.model.BusStop

class TrackingEngineTest {

    private val engine = TrackingEngine()

    private fun stop(name: String, lat: Double, lon: Double) = BusStop(name, lat, lon)

    @Test
    fun emptyStopListReturnsNull() {
        assertNull(engine.evaluate(emptyList(), GpsPoint(10.0, 106.0)))
    }

    @Test
    fun distanceMatchesOneDegreeOfLatitude() {
        // One degree along a meridian is ~111.19 km for r = 6371 km.
        val d = TrackingEngine.distanceMeters(GpsPoint(10.0, 106.0), GpsPoint(11.0, 106.0))
        assertEquals(111_195.0, d, 500.0)
    }

    @Test
    fun antipodalDistanceIsFinite() {
        // Half circumference ~20,015 km; sqrt/asin drift must never produce NaN.
        val d = TrackingEngine.distanceMeters(GpsPoint(0.0, 0.0), GpsPoint(0.0, 180.0))
        assertTrue(d.isFinite())
        assertEquals(20_015_082.0, d, 5_000.0)
    }

    @Test
    fun nearestStopIsSelected() {
        val stops = listOf(
            stop("A", 10.00, 106.0),
            stop("B", 10.01, 106.0),
            stop("C", 10.10, 106.0),
        )
        val evaluation = engine.evaluate(stops, GpsPoint(10.012, 106.0))
        assertEquals(1, evaluation?.nearestStopIndex)
        assertTrue((evaluation?.metersToNearestStop ?: Double.NaN) in 100.0..400.0)
    }

    @Test
    fun rangeRestrictsSearchAndRejectsInvertedBounds() {
        val stops = listOf(
            stop("A", 10.00, 106.0),
            stop("B", 10.01, 106.0),
            stop("C", 10.10, 106.0),
        )
        val evaluation = engine.evaluate(stops, GpsPoint(10.10, 106.0), fromIndex = 0, toIndex = 1)
        assertEquals(1, evaluation?.nearestStopIndex)
        assertTrue((evaluation?.metersToNearestStop ?: 0.0) > 10_000.0)
        assertNull(engine.evaluate(stops, GpsPoint(10.0, 106.0), fromIndex = 2, toIndex = 1))
    }

    @Test
    fun completelyOutOfBoundsRangesReturnNull() {
        val stops = listOf(
            stop("A", 10.00, 106.0),
            stop("B", 10.01, 106.0),
        )
        // Both bounds past the end: must return null, not clamp to lastIndex.
        assertNull(engine.evaluate(stops, GpsPoint(10.0, 106.0), fromIndex = stops.size, toIndex = stops.size))
        // Negative toIndex must not clamp to 0.
        assertNull(engine.evaluate(stops, GpsPoint(10.0, 106.0), toIndex = -1))
    }
}