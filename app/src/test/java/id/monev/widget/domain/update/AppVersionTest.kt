package id.monev.widget.domain.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppVersionTest {

    @Test
    fun `reads tags, plain names and test builds`() {
        assertEquals(listOf(1, 1, 0), AppVersion.parse("v1.1.0"))
        assertEquals(listOf(1, 0, 3), AppVersion.parse("1.0.3"))
        assertEquals(listOf(1, 0, 3), AppVersion.parse("1.0.3-dbg"))
        assertEquals(listOf(2), AppVersion.parse("V2"))
    }

    @Test
    fun `refuses names that do not start with a version`() {
        assertNull(AppVersion.parse(""))
        assertNull(AppVersion.parse("latest"))
        assertNull(AppVersion.parse("1..2"))
        assertNull(AppVersion.parse(".5"))
        assertNull(AppVersion.parse("1.99999999.0"))
    }

    @Test
    fun `compares each part as a number, not as text`() {
        assertTrue(AppVersion.isNewer("1.0.10", "1.0.9"))
        assertTrue(AppVersion.isNewer("v1.1.0", "1.0.3"))
        assertTrue(AppVersion.isNewer("2.0", "1.9.9"))
        assertFalse(AppVersion.isNewer("1.0.3", "1.0.3"))
        assertFalse(AppVersion.isNewer("1.0.2", "1.0.3"))
    }

    @Test
    fun `missing parts count as zero and a test build counts as its base version`() {
        assertFalse(AppVersion.isNewer("1.0", "1.0.0"))
        assertTrue(AppVersion.isNewer("1.0.1", "1.0"))
        assertFalse(AppVersion.isNewer("1.0.3", "1.0.3-dbg"))
        assertTrue(AppVersion.isNewer("1.0.4", "1.0.3-dbg"))
    }

    @Test
    fun `an unreadable name is never an update`() {
        assertFalse(AppVersion.isNewer("nightly", "1.0.3"))
        assertFalse(AppVersion.isNewer("9.9.9", "dev"))
    }
}
