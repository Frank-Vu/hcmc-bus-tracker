package vn.hcmc.bustracker.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import vn.hcmc.bustracker.data.model.Direction
import vn.hcmc.bustracker.data.model.SavedTrip

class SavedTripCodecTest {

    private fun trip(
        destIndex: Int,
        lineId: String = "01",
        direction: Direction = Direction.FORWARD,
        destName: String = "Bến Thành",
        savedAtMs: Long = 0L,
    ) = SavedTrip(lineId, "Tuyến $lineId", direction, destIndex, destName, savedAtMs)

    @Test
    fun `round trip keeps Vietnamese names`() {
        val trips = listOf(
            trip(5, destName = "Bến Thành · Nguyễn Huệ"),
            trip(9, direction = Direction.REVERSE, destName = "Đường 3/2"),
        )
        val decoded = SavedTripCodec.decode(SavedTripCodec.encode(trips))
        assertEquals(trips, decoded)
    }

    @Test
    fun `delimiters inside names survive the escape`() {
        val t = trip(2, destName = "A|B\nC %")
        val decoded = SavedTripCodec.decode(SavedTripCodec.encode(listOf(t)))
        assertEquals(1, decoded.size)
        assertEquals("A|B\nC %", decoded[0].destName)
    }

    @Test
    fun `malformed lines are skipped silently`() {
        val raw = buildString {
            append("badline\n")
            append("01|Line 01|X|5|Ga|123\n")   // unknown direction
            append("01|Line 01|F|abc|Ga|1\n")   // non-numeric index
            append("01|Line 01|F|5|Ga|\n")      // missing timestamp
            append("02|Line 02|F|3|Ben Thanh|999") // the only valid record
        }
        val decoded = SavedTripCodec.decode(raw)
        assertEquals(1, decoded.size)
        assertEquals("02", decoded[0].lineId)
        assertEquals(3, decoded[0].destIndex)
    }

    @Test
    fun `null and blank input decode to empty`() {
        assertTrue(SavedTripCodec.decode(null).isEmpty())
        assertTrue(SavedTripCodec.decode("  \n ").isEmpty())
    }

    @Test
    fun `toggleFavorite adds then removes`() {
        val a = trip(1)
        val added = SavedTripCodec.toggleFavorite(emptyList(), a)
        assertEquals(listOf(a), added)
        val removed = SavedTripCodec.toggleFavorite(added, a)
        assertTrue(removed.isEmpty())
    }

    @Test
    fun `toggleFavorite keeps newest first and caps at twenty`() {
        var list = emptyList<SavedTrip>()
        for (i in 0 until 25) {
            list = SavedTripCodec.toggleFavorite(list, trip(i, destName = "Stop $i"))
        }
        assertEquals(20, list.size)
        assertEquals(24, list.first().destIndex)
        assertEquals(5, list.last().destIndex)
    }

    @Test
    fun `recordRecent dedupes by logical identity and caps at five`() {
        val a = trip(1, savedAtMs = 100L)
        val b = trip(2, savedAtMs = 200L)
        var list = SavedTripCodec.recordRecent(emptyList(), a)
        list = SavedTripCodec.recordRecent(list, b)
        assertEquals(listOf(b, a), list)

        // Re-recording an identity replaces it in place (newest first).
        list = SavedTripCodec.recordRecent(list, trip(1, savedAtMs = 300L))
        assertEquals(2, list.size)
        assertEquals(1, list[0].destIndex)
        assertEquals(300L, list[0].savedAtMs)

        var capped = emptyList<SavedTrip>()
        for (i in 0 until 8) {
            capped = SavedTripCodec.recordRecent(capped, trip(i, savedAtMs = i.toLong()))
        }
        assertEquals(5, capped.size)
        assertEquals(7, capped.first().destIndex)
    }
}