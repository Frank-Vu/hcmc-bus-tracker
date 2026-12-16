package vn.hcmc.bustracker.domain

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import vn.hcmc.bustracker.data.model.BusStop

/**
 * Synthetic HCMC geometry: base point near Ben Thanh, ~219 m per 0.002° of
 * longitude (111 195 m per degree of latitude, longitude scaled by cos(lat)).
 * Two-way boulevards put the opposite stops 20 m north on the other side.
 */
class WrongDirectionDetectorTest {

    private val baseLat = 10.7760
    private val baseLon = 106.6900
    private val metersPerDegLon = 109_233.0
    private val metersPerDegLat = 111_195.0

    private fun stopAt(xMeters: Double, northOfBaseMeters: Double = 0.0): BusStop =
        BusStop("Stop", baseLat + northOfBaseMeters / metersPerDegLat, baseLon + xMeters / metersPerDegLon)

    /** Forward list: stops at 0, 200, 400, … metres east. */
    private fun forwardStops(count: Int, spacingMeters: Double = 200.0) =
        (0 until count).map { stopAt(it * spacingMeters) }

    /** Opposite list stored east→west (what the rider passes going the wrong way). */
    private fun oppositeStops(count: Int, northOfBaseMeters: Double = 20.0, spacingMeters: Double = 200.0) =
        (0 until count).map { stopAt((count - 1 - it) * spacingMeters, northOfBaseMeters) }

    private fun pointAt(xMeters: Double) =
        GpsPoint(baseLat, baseLon + xMeters / metersPerDegLon)

    @Test
    fun `riding the correct direction on a shared boulevard never flags`() {
        // The opposite stops are only 20 m away (two-way boulevard) — proximity
        // alone must NOT trigger; forward progression of the chosen index does.
        val detector = WrongDirectionDetector(oppositeStops(11))
        for (i in 0..10) {
            assertFalse("fix $i must not flag", detector.update(pointAt(i * 200.0), i))
        }
    }

    @Test
    fun `riding the wrong direction flags after two opposite stops 350 m apart`() {
        val detector = WrongDirectionDetector(oppositeStops(11))
        // Board near forward stop 5 (x = 1000 m), then ride west — the wrong way.
        assertFalse(detector.update(pointAt(1000.0), 5))
        // Opposite index advanced by exactly 1 stop — still not enough.
        assertFalse(detector.update(pointAt(800.0), 5))
        // Advanced 2 stops (400 m apart, >= 350 m) while the chosen index stalled.
        assertTrue(detector.update(pointAt(600.0), 5))
    }

    @Test
    fun `one-way street with a distant opposite list never flags`() {
        // Opposite stops 1000 m north: never within the on-route radius, so the
        // tracker never locks and nothing can advance.
        val detector = WrongDirectionDetector(oppositeStops(11, northOfBaseMeters = 1000.0))
        for (i in 0..10) {
            assertFalse(detector.update(pointAt(i * 200.0), i))
        }
    }

    @Test
    fun `stationary jitter never flags`() {
        val detector = WrongDirectionDetector(oppositeStops(11))
        val jitter = listOf(0.0, 12.0, -12.0)
        repeat(15) { i ->
            assertFalse(detector.update(pointAt(1000.0 + jitter[i % 3]), 5))
        }
    }

    @Test
    fun `recovery resets the latched flag when the chosen index advances`() {
        val detector = WrongDirectionDetector(oppositeStops(11))
        detector.update(pointAt(1000.0), 5)
        detector.update(pointAt(800.0), 5)
        assertTrue(detector.update(pointAt(600.0), 5))

        // Rider corrects: chosen index advances → suspicion resets, both
        // baselines re-anchor, and the flag clears.
        assertFalse(detector.update(pointAt(1200.0), 6))
        assertFalse(detector.update(pointAt(1400.0), 7))
    }

    @Test
    fun `sparse opposite lists are never judged`() {
        val detector = WrongDirectionDetector(oppositeStops(3))
        for (i in 0..3) {
            assertFalse(detector.update(pointAt(i * 200.0), i))
        }
    }
}