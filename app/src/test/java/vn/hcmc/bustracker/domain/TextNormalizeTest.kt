package vn.hcmc.bustracker.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class TextNormalizeTest {

    @Test
    fun `lowercases and strips Vietnamese diacritics`() {
        assertEquals("ben thanh", normalizeForSearch("Bến Thành"))
        assertEquals("nguyen hue", normalizeForSearch("Nguyễn Huệ"))
    }

    @Test
    fun `maps dd to d because it has no NFD decomposition`() {
        assertEquals("da lat", normalizeForSearch("Đà Lạt"))
        assertEquals("dong", normalizeForSearch("Đông"))
        assertEquals("duong 3/2", normalizeForSearch("Đường 3/2"))
    }

    @Test
    fun `strips horn and hook diacritics`() {
        assertEquals("benh vien ben thanh", normalizeForSearch("Bệnh viện Bến Thành"))
        assertEquals("bon vien", normalizeForSearch("Bổn viện"))
    }

    @Test
    fun `keeps spaces digits and punctuation`() {
        assertEquals("duong 1", normalizeForSearch("Đường 1"))
        assertEquals("line 72-1 tc", normalizeForSearch("Line 72-1 TC"))
    }

    @Test
    fun `empty input stays empty`() {
        assertEquals("", normalizeForSearch(""))
    }

    @Test
    fun `normalization is idempotent`() {
        val once = normalizeForSearch("Trạm Bến Thành · QQ")
        assertEquals(once, normalizeForSearch(once))
    }
}