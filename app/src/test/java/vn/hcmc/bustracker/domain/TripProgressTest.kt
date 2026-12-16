package vn.hcmc.bustracker.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import vn.hcmc.bustracker.data.model.BusStop

class TripProgressTest {

    // One degree of latitude is ~111,195 m for the engine's Earth radius, so
    // metre offsets map to lat offsets closely enough for radius-boundary tests.
    private fun stopAt(metersNorth: Double) = BusStop("Stop", 10.0 + metersNorth / 111_195.0, 106.0)
    private fun posAt(metersNorth: Double) = GpsPoint(10.0 + metersNorth / 111_195.0, 106.0)

    private val spacing500 = listOf(stopAt(0.0), stopAt(500.0), stopAt(1000.0), stopAt(1500.0), stopAt(2000.0))

    @Test
    fun offRouteFixesAreIgnored() {
        val progress = TripProgress(spacing500, destIndex = 4)
        val snap = progress.update(posAt(6000.0))
        assertFalse(snap.onRoute)
        assertEquals(-1, snap.currentIndex)
        assertEquals(0, snap.percent)
        assertFalse(snap.arrived)
    }

    @Test
    fun midpointBetweenLastTwoStopsIsNotArrival() {
        // HCMC inter-stop spacing has a 374 m median: being mid-gap at the
        // destination index must NOT count as arrival.
        val stops = listOf(stopAt(0.0), stopAt(500.0), stopAt(1000.0), stopAt(1500.0))
        val progress = TripProgress(stops, destIndex = 3)
        progress.update(posAt(0.0))            // lock at boarding stop
        val snap = progress.update(posAt(1313.0)) // 187 m short of destination
        assertFalse(snap.arrived) // 187 m > 150 m arrival radius
        assertEquals(3, snap.currentIndex)
        assertEquals(0, snap.remainingStops)
    }

    @Test
    fun progressIsMonotonic() {
        val progress = TripProgress(spacing500, destIndex = 4)
        progress.update(posAt(1000.0))            // lock at index 2
        val snap = progress.update(posAt(550.0))  // GPS glitch backwards
        assertEquals(2, snap.currentIndex)
    }

    @Test
    fun arrivalRequiresBeingWithinRadiusOfDestination() {
        val stops = listOf(stopAt(0.0), stopAt(500.0), stopAt(1000.0))
        val progress = TripProgress(stops, destIndex = 2)
        progress.update(posAt(0.0))
        val snap = progress.update(posAt(880.0)) // 120 m from destination
        assertTrue(snap.arrived)
        assertEquals(100, snap.percent)
        assertEquals(0, snap.remainingStops)
    }

    @Test
    fun destinationAtStopZeroDoesNotArriveBlindly() {
        val stops = listOf(stopAt(0.0), stopAt(500.0), stopAt(1000.0), stopAt(1500.0))
        val progress = TripProgress(stops, destIndex = 0)
        assertFalse(progress.update(posAt(400.0)).arrived)
        assertTrue(progress.update(posAt(100.0)).arrived)
    }

    @Test
    fun loopRouteNeedsPhysicalPresenceAtDestination() {
        // Loop routes: the last stop coincides with the first stop's location.
        val stops = listOf(stopAt(0.0), stopAt(500.0), stopAt(1000.0), stopAt(1500.0), stopAt(2000.0), stopAt(0.0))
        val progress = TripProgress(stops, destIndex = 5)
        assertFalse(progress.update(posAt(0.0)).arrived)  // boarding: coincident stops
        progress.update(posAt(500.0))
        progress.update(posAt(1000.0))
        progress.update(posAt(1500.0))
        progress.update(posAt(2000.0))
        assertTrue(progress.update(posAt(0.0)).arrived)   // back at the loop's end
    }

    @Test
    fun nearCoincidentLoopEndLocksToBoardingStop() {
        // 156V-style: terminal stop 16 m from the boarding stop.
        val stops = listOf(stopAt(0.0), stopAt(500.0), stopAt(1000.0), stopAt(1500.0), stopAt(2000.0), stopAt(16.0))
        val progress = TripProgress(stops, destIndex = 5)
        val snap = progress.update(posAt(10.0)) // 6 m from terminal, 10 m from start
        assertEquals(0, snap.currentIndex)
        assertFalse(snap.arrived)
    }

    @Test
    fun overlappingCorridorDoesNotJumpAhead() {
        // Stop 6 sits 20 m from the boarding stop (overlapping corridor).
        val stops = listOf(stopAt(0.0), stopAt(500.0), stopAt(1000.0), stopAt(1500.0), stopAt(2000.0), stopAt(2500.0), stopAt(20.0))
        val progress = TripProgress(stops, destIndex = 6)
        progress.update(posAt(0.0))
        val snap = progress.update(posAt(20.0))
        assertTrue(snap.currentIndex < 6)
        assertFalse(snap.arrived)
    }

    @Test
    fun tunnelDropoutReLocksAfterThreeConsecutiveFixes() {
        val stops = (0..9).map { stopAt(it * 500.0) } // 0..4500 m
        val progress = TripProgress(stops, destIndex = 9)
        progress.update(posAt(1000.0)) // lock at index 2
        val glitch = posAt(4000.0)
        assertEquals(2, progress.update(glitch).currentIndex) // streak 1
        assertEquals(2, progress.update(glitch).currentIndex) // streak 2
        assertEquals(8, progress.update(glitch).currentIndex) // streak 3 -> re-lock
    }

    @Test
    fun adjacentCloseStopsDoNotArriveEarly() {
        // Destination 100 m from the boarding stop: distance-only arrival
        // would fire while the user is still standing at stop 0.
        val stops = listOf(stopAt(0.0), stopAt(100.0), stopAt(5000.0))
        val progress = TripProgress(stops, destIndex = 1)
        assertFalse(progress.update(posAt(0.0)).arrived)
        assertTrue(progress.update(posAt(60.0)).arrived)
    }

    @Test
    fun pastDestinationIsFlaggedNotArrived() {
        val stops = (0..6).map { stopAt(it * 500.0) } // 0..3000 m
        val progress = TripProgress(stops, destIndex = 2)
        progress.update(posAt(500.0)) // lock at index 1
        val snap = progress.update(posAt(2500.0))    // jumped to index 5
        assertTrue(snap.pastDestination)
        assertFalse(snap.arrived)
    }

    @Test
    fun arrivalPinsCurrentIndexToDestination() {
        // Overlapping corridor: stop 1 sits 20 m from the fix while the fix is
        // 100 m from the destination, so the advance step leaves the index at
        // dest - 2 when arrival fires. The snapshot must pin it to dest.
        val stops = listOf(stopAt(0.0), stopAt(1400.0), stopAt(3000.0), stopAt(1500.0))
        val progress = TripProgress(stops, destIndex = 3)
        progress.update(posAt(0.0))                // lock at the boarding stop
        val snap = progress.update(posAt(1420.0))  // 100 m from dest, 20 m from stop 1
        assertTrue(snap.arrived)
        assertEquals(3, snap.currentIndex)
        assertEquals(0, snap.remainingStops)
        assertEquals(100, snap.percent)
    }

    @Test
    fun offRouteFixOnShortTripKeepsIndexUnlocked() {
        // A short trip (destIndex = 2) with a far off-route fix must stay
        // unlocked: no index, no arrival, no progress.
        val stops = listOf(stopAt(0.0), stopAt(500.0), stopAt(1000.0))
        val progress = TripProgress(stops, destIndex = 2)
        val snap = progress.update(posAt(5000.0))
        assertEquals(-1, snap.currentIndex)
        assertFalse(snap.arrived)
        assertFalse(snap.pastDestination)
    }
}