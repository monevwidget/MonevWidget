package id.monev.widget.data.repository

import com.google.crypto.tink.subtle.Ed25519Sign
import id.monev.widget.data.crypto.Ed25519LicenseVerifier
import id.monev.widget.data.local.InMemoryPreferencesDataStore
import id.monev.widget.data.local.OfflineSnapshotStore
import id.monev.widget.data.remote.DonationApiClient
import id.monev.widget.domain.model.ThemeTier
import id.monev.widget.domain.repository.DonationPaymentStatus
import id.monev.widget.domain.repository.MonevException
import id.monev.widget.domain.repository.ThemeCatalog
import java.util.Base64
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class DonationRepositoryImplTest {

    private lateinit var server: MockWebServer
    private lateinit var donationRepository: DonationRepositoryImpl
    private lateinit var themeRepository: ThemePreferenceRepositoryImpl
    private lateinit var keyPair: Ed25519Sign.KeyPair

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        val snapshotStore = OfflineSnapshotStore(InMemoryPreferencesDataStore())
        keyPair = Ed25519Sign.KeyPair.newKeyPair()
        val verifier = Ed25519LicenseVerifier(
            publicKeyB64 = Base64.getEncoder().encodeToString(keyPair.publicKey),
        )
        val apiClient = DonationApiClient(
            okHttpClient = OkHttpClient(),
            baseUrl = server.url("/").toString(),
        )
        donationRepository = DonationRepositoryImpl(apiClient)
        themeRepository = ThemePreferenceRepositoryImpl(snapshotStore, verifier)
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `creates donation polls status and unlocks themes using verified Ed25519 license`() = runTest {
        val userHash = "a1b2c3d4e5f60718293a4b5c6d7e8f9011223344556677889900aabbccddeeff"
        server.enqueue(
            MockResponse()
                .setResponseCode(201)
                .setBody(
                    """{
                        "transaction_id":"tx-abc12345",
                        "tier":"esteh_5k",
                        "amount":5000,
                        "currency":"IDR",
                        "status":"PENDING",
                        "qris_payload":"000201010212...",
                        "payment_url":"https://mayar.id/pay/tx-abc12345",
                        "expires_at":"2026-12-08T15:00:00Z"
                    }""",
                ),
        )

        val createResult = donationRepository.createDonation(userHash, ThemeTier.ESTEH_5K)
        assertTrue(createResult.isSuccess)
        val order = createResult.getOrThrow()
        assertEquals("tx-abc12345", order.transactionId)
        assertEquals(5000, order.amount)

        val createReq = server.takeRequest()
        assertEquals("POST", createReq.method)
        assertEquals("/api/donate/create", createReq.path)
        assertTrue(createReq.body.readUtf8().contains(""""tier":"esteh_5k""""))

        // Before license verification, paid theme cannot be selected.
        assertTrue(themeRepository.selectTheme("pixel_cat").isFailure)

        val payloadJson = """{"user_hash":"$userHash","tier":"esteh_5k","unlocked_themes":["pixel_cat"],"issued_at":"2026-12-08T14:05:00Z"}"""
        val payloadB64u = Base64.getUrlEncoder().withoutPadding().encodeToString(payloadJson.toByteArray())
        val sig = Ed25519Sign(keyPair.privateKey).sign(payloadB64u.toByteArray(Charsets.US_ASCII))
        val token = "$payloadB64u.${Base64.getUrlEncoder().withoutPadding().encodeToString(sig)}"

        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """{
                        "transaction_id":"tx-abc12345",
                        "user_hash":"$userHash",
                        "tier":"esteh_5k",
                        "amount":5000,
                        "status":"PAID",
                        "unlocked_themes":["pixel_cat"],
                        "license_token":"$token"
                    }""",
                ),
        )

        val statusResult = donationRepository.checkDonationStatus("tx-abc12345")
        assertTrue(statusResult.isSuccess)
        val status = statusResult.getOrThrow()
        assertEquals(DonationPaymentStatus.PAID, status.status)
        assertEquals(token, status.licenseToken)

        val statusReq = server.takeRequest()
        assertEquals("GET", statusReq.method)
        assertEquals("/api/donate/status?tx=tx-abc12345", statusReq.path)

        // Wrong user hash fails closed without unlocking.
        val wrongUserResult = themeRepository.verifyAndSaveLicense(
            licenseToken = token,
            expectedUserHash = "ffffffffffffffffffffffffffffffffffffffffffffffffffffffffffffffff",
        )
        assertTrue(wrongUserResult.isFailure)
        assertEquals(setOf(ThemeCatalog.DEFAULT_THEME_ID), themeRepository.getPreferences().unlockedThemeIds)

        // Correct user hash verifies the signature. This is a legacy Rp5.000 token whose payload only lists
        // pixel_cat, yet every paid theme unlocks (single supporter bundle).
        val verifyResult = themeRepository.verifyAndSaveLicense(token, userHash)
        assertTrue(verifyResult.isSuccess)
        assertTrue(themeRepository.selectTheme("pixel_cat").isSuccess)
        assertTrue(themeRepository.selectTheme("kawaii_blob").isSuccess)
        assertTrue(themeRepository.selectTheme("pixel_cat").isSuccess)

        val prefs = themeRepository.getPreferences()
        assertEquals("pixel_cat", prefs.activeThemeId)
        assertEquals(setOf(ThemeCatalog.DEFAULT_THEME_ID) + ThemeCatalog.paidThemeIds, prefs.unlockedThemeIds)
        assertTrue(prefs.isSupporter)
        assertEquals(token, prefs.licenseToken)

        // Clear resets back to default_cat.
        themeRepository.clearUnlockedThemes()
        val cleared = themeRepository.getPreferences()
        assertEquals(ThemeCatalog.DEFAULT_THEME_ID, cleared.activeThemeId)
        assertEquals(setOf(ThemeCatalog.DEFAULT_THEME_ID), cleared.unlockedThemeIds)
    }

    @Test
    fun `surfaces backend error as ApiException failure`() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(400)
                .setBody("""{"error":"invalid_tier","message":"Invalid donation tier"}"""),
        )
        val result = donationRepository.createDonation(
            userHash = "a1b2c3d4e5f60718293a4b5c6d7e8f9011223344556677889900aabbccddeeff",
            tier = ThemeTier.KOPI_10K,
        )
        val err = result.exceptionOrNull() as MonevException.ApiException
        assertEquals(400, err.statusCode)
        assertTrue(err.message.orEmpty().contains("invalid_tier"))
    }
}
