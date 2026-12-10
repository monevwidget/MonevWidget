package id.monev.widget.ui.themes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DonationExpiryTest {
    private val expires = "2026-12-10T08:00:00Z"
    private val expiresMillis = 1_796_889_600_000L

    @Test
    fun `seconds left counts down to the expiry instant`() {
        assertEquals(900L, donationSecondsLeft(expires, expiresMillis - 900_000L))
        assertEquals(0L, donationSecondsLeft(expires, expiresMillis))
    }

    @Test
    fun `seconds left goes negative after the expiry`() {
        assertEquals(-60L, donationSecondsLeft(expires, expiresMillis + 60_000L))
    }

    @Test
    fun `unreadable expiry hides the countdown instead of crashing`() {
        assertNull(donationSecondsLeft("besok sore", expiresMillis))
        assertNull(donationSecondsLeft("", expiresMillis))
    }

    @Test
    fun `minutes round up so one minute never shows with almost a minute left`() {
        assertEquals(1, countdownMinutes(60L))
        assertEquals(2, countdownMinutes(61L))
        assertEquals(15, countdownMinutes(14 * 60L + 20L))
        assertEquals(60, countdownMinutes(3_600L))
    }
}
