package vn.hcmc.bustracker.domain

import org.junit.Assert.assertEquals
import org.junit.Test
import vn.hcmc.bustracker.data.model.BusStop

class DirectionMapperTest {

    /** Stops along a meridian, ~556 m apart so geometric matches are unambiguous. */
    private fun stops(count: Int, startLat: Double = 10.0, namePrefix: String = "Stop"): List<BusStop> =
        (0 until count).map { BusStop("$namePrefix $it", startLat + it * 0.005, 106.0) }

    @Test
    fun equalLengthReversalMapsExactly() {
        val old = stops(3)
        val reversed = old.asReversed().toList()
        assertEquals(1, mapDestinationIndex(old, 1, reversed))       // interior stop keeps position
        assertEquals(2, mapDestinationIndex(old, 0, reversed))       // old stop 0 sits at reversed index 2
        assertEquals(2, mapDestinationIndex(old, 2, reversed))       // default terminus stays terminus
    }

    @Test
    fun defaultTerminusStaysTerminusOnUnequalLists() {
        assertEquals(6, mapDestinationIndex(stops(5), 4, stops(7)))
    }

    @Test
    fun unequalLengthMatchesGeometrically() {
        val old = stops(30)
        val new = stops(36) // same origin and spacing, longer list
        assertEquals(10, mapDestinationIndex(old, 10, new))
    }

    @Test
    fun duplicateNamesNearTargetPreferNameMatch() {
        val target = BusStop("Bến Thành", 10.005, 106.0)
        val old = listOf(BusStop("A", 10.0, 106.0), target, BusStop("C", 10.010, 106.0))
        val new = listOf(
            BusStop("X", 10.0, 106.0),
            BusStop("Ga Ba Son", 10.0054, 106.0),  // ~44 m away, different name
            BusStop("Bến Thành", 10.0058, 106.0),  // ~89 m away, same name
            BusStop("Y", 10.010, 106.0),
        )
        assertEquals(2, mapDestinationIndex(old, 1, new))
    }

    @Test
    fun noCloseMatchFallsBackToInvertedProportion() {
        val old = stops(10)                       // 10.000 .. 10.045
        val shifted = stops(10, startLat = 10.02) // all pairs > 500 m apart
        assertEquals(5, mapDestinationIndex(old, 4, shifted))  // (1 - 4/9) * 9 = 5
        assertEquals(9, mapDestinationIndex(old, 0, shifted))  // (1 - 0) * 9 = 9
    }

    @Test
    fun tinyNewListReturnsZero() {
        assertEquals(0, mapDestinationIndex(stops(5), 3, stops(1)))
        assertEquals(0, mapDestinationIndex(stops(5), 3, emptyList()))
    }
}