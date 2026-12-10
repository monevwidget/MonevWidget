package id.monev.widget.ui.about

import org.junit.Assert.assertEquals
import org.junit.Test

class FingerprintLinesTest {
    private val sha256 = (0 until 32).joinToString(":") { "%02X".format(it) }

    @Test
    fun `a SHA-256 fingerprint is shown as four lines of eight whole bytes`() {
        val lines = fingerprintLines(sha256)

        assertEquals(4, lines.size)
        assertEquals("00:01:02:03:04:05:06:07", lines.first())
        assertEquals("18:19:1A:1B:1C:1D:1E:1F", lines.last())
    }

    @Test
    fun `wrapping only changes the display, joining the lines with colons gives the original back`() {
        assertEquals(sha256, fingerprintLines(sha256).joinToString(":"))
    }

    @Test
    fun `a value without colons stays on one line`() {
        assertEquals(listOf("tidak tersedia"), fingerprintLines("tidak tersedia"))
    }
}
