package id.monev.widget.domain.usecase

import id.monev.widget.domain.model.LicenseLapse
import id.monev.widget.domain.repository.ThemeCatalog
import id.monev.widget.domain.repository.ThemePreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The licence decision is made on the phone with no network, so every branch of it is pinned here:
 * a version 1 license always counts, a version 2 one counts on its own phone until it expires.
 */
class LicensePolicyTest {

    private val day = 24L * 60 * 60 * 1000
    private val now = 1_798_675_200_000L // 2026-12-31T00:00:00Z
    private val ownKey = "A".repeat(86)
    private val otherKey = "B".repeat(86)
    private val paidThemes = setOf(ThemeCatalog.DEFAULT_THEME_ID) + ThemeCatalog.paidThemeIds

    private fun legacyPreferences() = ThemePreferences(
        activeThemeId = "moci",
        unlockedThemeIds = paidThemes,
        licenseToken = "legacy-token",
        licensedUserHash = "user-hash",
    )

    private fun boundPreferences(
        expiresAt: Long = now + 30 * day,
        deviceKey: String = ownKey,
        serverState: String? = null,
        lastSeen: Long = 0L,
    ) = ThemePreferences(
        activeThemeId = "moci",
        unlockedThemeIds = paidThemes,
        licenseToken = "bound-token",
        licensedUserHash = "user-hash",
        licenseTransactionId = "3f6e0c1a-7b2d-4e5f-9a8b-c0d1e2f3a4b5",
        licenseDeviceKey = deviceKey,
        licenseExpiresAtEpochMillis = expiresAt,
        licenseServerState = serverState,
        licenseLastSeenEpochMillis = lastSeen,
    )

    @Test
    fun `version 1 license counts however far the clock has moved`() {
        val evaluated = LicensePolicy.evaluate(legacyPreferences(), nowMillis = now + 400 * day, ownDeviceKey = otherKey)

        assertNull(evaluated.licenseLapse)
        assertTrue(evaluated.isSupporter)
        assertEquals("moci", evaluated.activeThemeId)
        assertFalse(LicensePolicy.needsRenewal(legacyPreferences(), now + 400 * day))
    }

    @Test
    fun `version 2 license in date counts on the phone it is bound to`() {
        val evaluated = LicensePolicy.evaluate(boundPreferences(), now, ownKey)

        assertNull(evaluated.licenseLapse)
        assertTrue(evaluated.isSupporter)
        assertEquals("moci", evaluated.activeThemeId)
        assertEquals(paidThemes, evaluated.unlockedThemeIds)
    }

    @Test
    fun `version 2 license past its expiry stops counting and falls back to the default cat`() {
        val stored = boundPreferences(expiresAt = now - 1)

        val evaluated = LicensePolicy.evaluate(stored, now, ownKey)

        assertEquals(LicenseLapse.EXPIRED, evaluated.licenseLapse)
        assertFalse(evaluated.isSupporter)
        assertEquals(setOf(ThemeCatalog.DEFAULT_THEME_ID), evaluated.unlockedThemeIds)
        assertEquals(ThemeCatalog.DEFAULT_THEME_ID, evaluated.activeThemeId)
        // Only the copy handed out changes: what is stored keeps the donor's theme for after a renewal.
        assertEquals("moci", stored.activeThemeId)
        assertEquals(paidThemes, stored.unlockedThemeIds)
        assertNull(stored.licenseLapse)
    }

    @Test
    fun `version 2 license on a phone with another key is another phone's copy`() {
        val evaluated = LicensePolicy.evaluate(boundPreferences(deviceKey = otherKey), now, ownKey)

        assertEquals(LicenseLapse.OTHER_DEVICE, evaluated.licenseLapse)
        assertFalse(evaluated.isSupporter)
    }

    @Test
    fun `a phone that cannot read its own key is not treated as another phone`() {
        val evaluated = LicensePolicy.evaluate(boundPreferences(deviceKey = otherKey), now, ownDeviceKey = null)

        assertNull(evaluated.licenseLapse)
        assertTrue(evaluated.isSupporter)
    }

    @Test
    fun `a license the server moved or withdrew is lapsed even before it expires`() {
        assertEquals(LicenseLapse.MOVED, LicensePolicy.evaluate(boundPreferences(serverState = "moved"), now, ownKey).licenseLapse)
        assertEquals(
            LicenseLapse.REVOKED,
            LicensePolicy.evaluate(boundPreferences(serverState = "revoked"), now, ownKey).licenseLapse,
        )
        assertFalse(LicensePolicy.needsRenewal(boundPreferences(serverState = "moved", expiresAt = now - day), now))
        assertFalse(LicensePolicy.needsRenewal(boundPreferences(serverState = "revoked", expiresAt = now - day), now))
    }

    @Test
    fun `a clock turned back by more than a day is noticed`() {
        val turnedBack = boundPreferences(lastSeen = now + 2 * day)

        assertEquals(LicenseLapse.EXPIRED, LicensePolicy.evaluate(turnedBack, now, ownKey).licenseLapse)
        assertTrue(LicensePolicy.needsRenewal(turnedBack, now))
    }

    @Test
    fun `a clock less than a day behind the newest time seen is left alone`() {
        val slightlyBehind = boundPreferences(lastSeen = now + 20 * 60 * 60 * 1000)

        assertNull(LicensePolicy.evaluate(slightlyBehind, now, ownKey).licenseLapse)
    }

    @Test
    fun `the newest time ever seen decides when a week is left`() {
        // 7 days and 12 hours on the license: not due by the clock alone, due by the newest time seen.
        val almostDue = boundPreferences(
            expiresAt = now + 7 * day + 12 * 60 * 60 * 1000,
            lastSeen = now + 20 * 60 * 60 * 1000,
        )

        assertFalse(LicensePolicy.needsRenewal(almostDue.copy(licenseLastSeenEpochMillis = 0L), now))
        assertTrue(LicensePolicy.needsRenewal(almostDue, now))
    }

    @Test
    fun `renewal is due once a week is left`() {
        assertFalse(LicensePolicy.needsRenewal(boundPreferences(expiresAt = now + 7 * day + 1), now))
        assertTrue(LicensePolicy.needsRenewal(boundPreferences(expiresAt = now + 7 * day), now))
        assertTrue(LicensePolicy.needsRenewal(boundPreferences(expiresAt = now - day), now))
    }

    @Test
    fun `a stored license with a device key but no expiry is not read as version 2`() {
        // The verifier refuses such a token, so this can only be a damaged record: it is trusted like the old kind.
        val damaged = boundPreferences().copy(licenseExpiresAtEpochMillis = null)

        assertFalse(damaged.isDeviceBoundLicense)
        assertNull(LicensePolicy.evaluate(damaged, now + 400 * day, otherKey).licenseLapse)
        assertFalse(LicensePolicy.needsRenewal(damaged, now + 400 * day))
    }
}
