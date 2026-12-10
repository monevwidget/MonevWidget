package id.monev.widget.data.repository

import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.google.crypto.tink.subtle.Ed25519Sign
import id.monev.widget.data.crypto.Ed25519LicenseVerifier
import id.monev.widget.data.local.InMemoryPreferencesDataStore
import id.monev.widget.data.local.OfflineSnapshotStore
import id.monev.widget.domain.repository.ThemeCatalog
import id.monev.widget.domain.repository.ThemePreferences
import id.monev.widget.widget.WidgetThemeAssets
import java.util.Base64
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Early donors (Rp5.000 / Rp25.000) must get the full supporter bundle on devices that still hold their token. */
class SupporterGrandfatherTest {

    private val userHash = "a1b2c3d4e5f60718293a4b5c6d7e8f9011223344556677889900aabbccddeeff"
    private lateinit var dataStore: InMemoryPreferencesDataStore
    private lateinit var snapshotStore: OfflineSnapshotStore
    private lateinit var keyPair: Ed25519Sign.KeyPair
    private lateinit var themeRepository: ThemePreferenceRepositoryImpl

    @Before
    fun setUp() {
        dataStore = InMemoryPreferencesDataStore()
        snapshotStore = OfflineSnapshotStore(dataStore)
        keyPair = Ed25519Sign.KeyPair.newKeyPair()
        themeRepository = ThemePreferenceRepositoryImpl(
            snapshotStore,
            Ed25519LicenseVerifier(publicKeyB64 = Base64.getEncoder().encodeToString(keyPair.publicKey)),
        )
    }

    private fun signedToken(tier: String, themes: List<String>): String {
        val themesJson = themes.joinToString(",") { "\"$it\"" }
        val payloadJson =
            """{"user_hash":"$userHash","tier":"$tier","unlocked_themes":[$themesJson],"issued_at":"2026-12-08T14:05:00Z"}"""
        val payloadB64u = Base64.getUrlEncoder().withoutPadding().encodeToString(payloadJson.toByteArray())
        val sig = Ed25519Sign(keyPair.privateKey).sign(payloadB64u.toByteArray(Charsets.US_ASCII))
        return "$payloadB64u.${Base64.getUrlEncoder().withoutPadding().encodeToString(sig)}"
    }

    @Test
    fun `no license keeps every paid theme locked`() = runTest {
        val prefs = themeRepository.getPreferences()

        assertFalse(prefs.isSupporter)
        assertEquals(setOf(ThemeCatalog.DEFAULT_THEME_ID), prefs.unlockedThemeIds)
        ThemeCatalog.resolveWithUnlocked(prefs)
            .filter { it.id != ThemeCatalog.DEFAULT_THEME_ID }
            .forEach { assertFalse("${it.id} should be locked", it.isUnlocked) }
        assertTrue(themeRepository.selectTheme("cimol").isFailure)
    }

    @Test
    fun `legacy esteh_5k token that lists only pixel_cat unlocks every theme`() = runTest {
        val token = signedToken(tier = "esteh_5k", themes = listOf("pixel_cat"))

        assertTrue(themeRepository.verifyAndSaveLicense(token, userHash).isSuccess)

        val prefs = themeRepository.getPreferences()
        assertTrue(prefs.isSupporter)
        assertEquals(setOf(ThemeCatalog.DEFAULT_THEME_ID) + ThemeCatalog.paidThemeIds, prefs.unlockedThemeIds)
        assertTrue(themeRepository.selectTheme("mbul").isSuccess)
    }

    @Test
    fun `preferences persisted by 1_0_3 with only the original tier themes are upgraded when read`() = runTest {
        // Exactly what 1.0.3 wrote for a Rp5.000 donor: token present, only pixel_cat unlocked.
        val legacyJson =
            """{"activeThemeId":"pixel_cat","unlockedThemeIds":["default_cat","pixel_cat"],""" +
                """"licenseToken":"payload.sig","licensedUserHash":"$userHash"}"""
        dataStore.edit { it[stringPreferencesKey("theme_preferences_json")] = legacyJson }

        val prefs = snapshotStore.themePreferencesFlow.first()
        assertTrue(prefs.isSupporter)
        assertEquals(setOf(ThemeCatalog.DEFAULT_THEME_ID) + ThemeCatalog.paidThemeIds, prefs.unlockedThemeIds)
        // Pixel Cat was removed from the app, so a donor who had it active gets the default cat back, not a blank hero.
        assertEquals(ThemeCatalog.DEFAULT_THEME_ID, prefs.activeThemeId)

        assertTrue(themeRepository.selectTheme("cimol").isSuccess)
        assertEquals("cimol", themeRepository.getPreferences().activeThemeId)
    }

    @Test
    fun `widget resolves the active theme for a supporter even when the unlocked set is stale`() {
        val stale = ThemePreferences(
            activeThemeId = "cimol",
            unlockedThemeIds = setOf("default_cat", "pixel_cat"),
            licenseToken = "payload.sig",
            licensedUserHash = userHash,
        )
        assertEquals("cimol", WidgetThemeAssets.resolveUnlockedThemeId(stale))

        val withoutLicense = stale.copy(licenseToken = null, licensedUserHash = null)
        assertEquals(ThemeCatalog.DEFAULT_THEME_ID, WidgetThemeAssets.resolveUnlockedThemeId(withoutLicense))
    }

    @Test
    fun `a license bound to another participant does not unlock anything`() = runTest {
        val token = signedToken(tier = "kopi_10k", themes = ThemeCatalog.paidThemeIds.toList())
        val otherHash = "f".repeat(64)

        assertTrue(themeRepository.verifyAndSaveLicense(token, otherHash).isFailure)

        assertFalse(themeRepository.getPreferences().isSupporter)
        assertTrue(themeRepository.selectTheme("moci").isFailure)
    }
}
