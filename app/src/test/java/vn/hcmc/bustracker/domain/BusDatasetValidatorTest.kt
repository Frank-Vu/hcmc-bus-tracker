package vn.hcmc.bustracker.domain

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import vn.hcmc.bustracker.data.model.BusLine
import vn.hcmc.bustracker.data.model.BusStop

class BusDatasetValidatorTest {

    private fun stop(name: String = "Stop", lat: Double = 10.7, lon: Double = 106.6) = BusStop(name, lat, lon)

    private fun line(id: String = "01", stopCount: Int = 2) =
        BusLine(id, "Line $id", (0 until stopCount).map { stop() })

    @Test
    fun `valid dataset passes`() {
        assertTrue(BusDatasetValidator.validate(listOf(line(), line(id = "02"))))
    }

    @Test
    fun `empty list is rejected`() {
        assertFalse(BusDatasetValidator.validate(emptyList()))
    }

    @Test
    fun `blank ids are rejected`() {
        assertFalse(BusDatasetValidator.validate(listOf(line(id = " "))))
    }

    @Test
    fun `duplicate ids are rejected`() {
        assertFalse(BusDatasetValidator.validate(listOf(line(id = "01"), line(id = "01"))))
    }

    @Test
    fun `blank name is rejected`() {
        assertFalse(BusDatasetValidator.validate(listOf(BusLine("01", " ", listOf(stop(), stop())))))
    }

    @Test
    fun `single-stop lines are rejected`() {
        assertFalse(BusDatasetValidator.validate(listOf(line(stopCount = 1))))
    }

    @Test
    fun `single-stop reverse list is rejected`() {
        assertFalse(
            BusDatasetValidator.validate(
                listOf(BusLine("01", "Line 01", listOf(stop(), stop()), listOf(stop())))
            )
        )
    }

    @Test
    fun `out-of-range coordinates are rejected`() {
        assertFalse(
            BusDatasetValidator.validate(
                listOf(BusLine("01", "L", listOf(BusStop("a", 91.0, 106.6), stop())))
            )
        )
        assertFalse(
            BusDatasetValidator.validate(
                listOf(BusLine("01", "L", listOf(BusStop("a", 10.7, 181.0), stop())))
            )
        )
    }

    @Test
    fun `non-finite coordinates are rejected`() {
        assertFalse(
            BusDatasetValidator.validate(
                listOf(BusLine("01", "L", listOf(BusStop("a", Double.NaN, 106.6), stop())))
            )
        )
        assertFalse(
            BusDatasetValidator.validate(
                listOf(BusLine("01", "L", listOf(BusStop("a", 10.7, Double.NEGATIVE_INFINITY), stop())))
            )
        )
    }
}