package id.monev.widget.data.crypto

import id.monev.widget.domain.model.LicensePayload
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The verifier must read the version 2 payload without changing how a version 1 token behaves. */
class LicensePayloadV2Test {

    private val verifier = LicenseTokenFixture.verifier
    private val userHash = LicenseTokenFixture.USER_HASH

    /** 64 zero bytes in base64url, the shape of a public point as the server spells it. */
    private val deviceKey = "A".repeat(86)

    @Test
    fun `version 2 token decodes the four binding fields`() {
        val token = LicenseTokenFixture.sign(LicenseTokenFixture.v2Json(deviceKey = deviceKey))

        val payload = verifier.verify(token, userHash).getOrThrow()

        assertTrue(payload.isDeviceBound)
        assertEquals(LicensePayload.DEVICE_BOUND_VERSION, payload.version)
        assertEquals(LicenseTokenFixture.TRANSACTION_ID, payload.transactionId)
        assertEquals(deviceKey, payload.deviceKey)
        assertEquals(1_798_675_200_000L, payload.expiresAtEpochMillis)
    }

    @Test
    fun `version 1 token reads as not bound and without expiry`() {
        val token = LicenseTokenFixture.sign(LicenseTokenFixture.v1Json())

        val payload = verifier.verify(token, userHash).getOrThrow()

        assertFalse(payload.isDeviceBound)
        assertNull(payload.version)
        assertNull(payload.transactionId)
        assertNull(payload.deviceKey)
        assertNull(payload.expiresAt)
        assertNull(payload.expiresAtEpochMillis)
    }

    @Test
    fun `version 2 token with a missing piece is refused`() {
        val tx = LicenseTokenFixture.TRANSACTION_ID
        val cases = linkedMapOf(
            "blank device key" to LicenseTokenFixture.v2Json(deviceKey = ""),
            "missing device key" to
                """{"user_hash":"$userHash","tier":"kopi_10k","unlocked_themes":[],"issued_at":"2026-12-01T00:00:00.000Z",""" +
                """"v":2,"tx":"$tx","expires_at":"2026-12-31T00:00:00.000Z"}""",
            "missing expiry" to LicenseTokenFixture.v2Json(deviceKey = deviceKey, expiresAt = null),
            "unparseable expiry" to
                LicenseTokenFixture.v2Json(deviceKey = deviceKey, expiresAt = "31 Desember 2026"),
            "missing transaction id" to LicenseTokenFixture.v2Json(deviceKey = deviceKey, transactionId = null),
        )

        cases.forEach { (name, json) ->
            val result = verifier.verify(LicenseTokenFixture.sign(json), userHash)
            assertTrue("$name was accepted", result.isFailure)
        }
    }

    @Test
    fun `unknown higher version is read as version 1`() {
        // A phone on an older app must not lock a donor out when the server starts writing a newer payload.
        val newer = LicenseTokenFixture.v2Json(deviceKey = deviceKey).replace(""""v":2""", """"v":3""")

        val payload = verifier.verify(LicenseTokenFixture.sign(newer), userHash).getOrThrow()

        assertFalse(payload.isDeviceBound)
        assertEquals(3, payload.version)
    }
}
