package id.monev.widget.data.repository

import id.monev.widget.data.crypto.DeviceProof
import id.monev.widget.data.crypto.DeviceProofSigner
import id.monev.widget.data.crypto.SoftwareDeviceSigner
import id.monev.widget.data.remote.BuddyApiClient
import id.monev.widget.domain.model.LicenseLapse
import id.monev.widget.domain.repository.ThemeCatalog
import id.monev.widget.domain.repository.ThemePreferences
import id.monev.widget.ui.FakeThemePreferenceRepository
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** What Tracking Teman is told about the license: the old kind goes alone, the bound kind always with a proof. */
class BuddyDeviceProofTest {

    /** A phone whose key cannot be read. */
    private object KeylessSigner : DeviceProofSigner {
        override fun publicPoint(): String? = null
        override fun signDer(message: ByteArray): ByteArray? = null
    }

    private lateinit var server: MockWebServer
    private val phone = SoftwareDeviceSigner.generate()
    private val nowMillis = 1_798_675_200_000L
    private val transactionId = "3f6e0c1a-7b2d-4e5f-9a8b-c0d1e2f3a4b5"
    private val themes = FakeThemePreferenceRepository()

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun repository(signer: DeviceProofSigner = phone) = BuddyRepositoryImpl(
        apiClient = BuddyApiClient(OkHttpClient(), server.url("/").toString()),
        store = FakeBuddyLocalStore(),
        themeRepository = themes,
        clockMillis = { nowMillis },
        deviceSigner = signer,
    )

    private fun enqueueRegister(supporter: Boolean) {
        server.enqueue(
            MockResponse().setResponseCode(201).setBody(
                """{"handle":"ABCD2345","secret":"${"s".repeat(43)}","nickname":"Rizki","supporter":$supporter,"theme_id":"default_cat","friend_limit":${if (supporter) 200 else 5},"max_owned_groups":${if (supporter) 5 else 1}}""",
            ),
        )
    }

    /** The body of the one request the server got. */
    private fun registerBody(): Map<String, kotlinx.serialization.json.JsonElement> {
        val request = server.takeRequest()
        assertEquals("/api/buddy/register", request.path)
        return Json.parseToJsonElement(request.body.readUtf8()).jsonObject
    }

    private fun boundPreferences(lapse: LicenseLapse?) = ThemePreferences(
        unlockedThemeIds = setOf(ThemeCatalog.DEFAULT_THEME_ID) + ThemeCatalog.paidThemeIds,
        licenseToken = "bound-token",
        licensedUserHash = "a".repeat(64),
        licenseTransactionId = transactionId,
        licenseDeviceKey = phone.publicPoint(),
        licenseExpiresAtEpochMillis = nowMillis + 20 * 24 * 60 * 60 * 1000,
        licenseLapse = lapse,
    )

    @Test
    fun `a version 2 license is offered with a proof signed over its transaction id`() = runTest {
        themes.emitPreferences(boundPreferences(lapse = null))
        enqueueRegister(supporter = true)

        val profile = repository().enable("Rizki").getOrThrow()

        assertTrue(profile.supporter)
        val body = registerBody()
        assertEquals("bound-token", body["license_token"]?.jsonPrimitive?.content)
        val proof = DeviceProof(
            timestampMillis = body["device_ts"]!!.jsonPrimitive.long,
            signature = body["device_sig"]!!.jsonPrimitive.content,
        )
        assertEquals(nowMillis, proof.timestampMillis)
        // Only the phone holding the key can have made this, and only for this license.
        assertTrue(phone.accepts(DeviceProof.PURPOSE_BUDDY, transactionId, proof))
        assertFalse(phone.accepts(DeviceProof.PURPOSE_BUDDY, "another-transaction", proof))
        assertFalse(phone.accepts(DeviceProof.PURPOSE_REFRESH, transactionId, proof))
    }

    @Test
    fun `the old kind of license is offered alone`() = runTest {
        themes.emitPreferences(ThemePreferences(licenseToken = "payload.sig", licensedUserHash = "a".repeat(64)))
        enqueueRegister(supporter = true)

        assertTrue(repository().enable("Rizki").getOrThrow().supporter)

        val body = registerBody()
        assertEquals("payload.sig", body["license_token"]?.jsonPrimitive?.content)
        assertNull("a version 1 license needs no proof", body["device_ts"])
        assertNull(body["device_sig"])
    }

    @Test
    fun `a lapsed license is not offered at all`() = runTest {
        themes.emitPreferences(boundPreferences(lapse = LicenseLapse.EXPIRED))
        enqueueRegister(supporter = false)

        val profile = repository().enable("Rizki").getOrThrow()

        assertFalse(profile.supporter)
        val body = registerBody()
        assertNull(body["license_token"])
        assertNull(body["device_sig"])
    }

    @Test
    fun `a phone which cannot sign offers the license without a proof and is not a supporter`() = runTest {
        themes.emitPreferences(boundPreferences(lapse = null))
        enqueueRegister(supporter = false)

        val profile = repository(signer = KeylessSigner).enable("Rizki").getOrThrow()

        // The server decides supporter status; without a proof it says no, and the account still works.
        assertFalse(profile.supporter)
        val body = registerBody()
        assertEquals("bound-token", body["license_token"]?.jsonPrimitive?.content)
        assertNull(body["device_sig"])
    }
}
