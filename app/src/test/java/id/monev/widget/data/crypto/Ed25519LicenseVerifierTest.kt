package id.monev.widget.data.crypto

import com.google.crypto.tink.subtle.Ed25519Sign
import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Ed25519LicenseVerifierTest {

    private val encoder = Base64.getUrlEncoder().withoutPadding()
    private val stdEncoder = Base64.getEncoder()

    @Test
    fun `verifies valid Ed25519 token with raw 32-byte and 44-byte SPKI public keys`() {
        val keyPair = Ed25519Sign.KeyPair.newKeyPair()
        val rawPublicB64 = stdEncoder.encodeToString(keyPair.publicKey)
        val spkiBytes = SPKI_PREFIX + keyPair.publicKey
        val spkiPublicB64 = stdEncoder.encodeToString(spkiBytes)
        val pemPublic = "-----BEGIN PUBLIC KEY-----\n$spkiPublicB64\n-----END PUBLIC KEY-----"

        val userHash = "a1b2c3d4e5f60718293a4b5c6d7e8f9011223344556677889900aabbccddeeff"
        val payloadJson = """{"user_hash":"$userHash","tier":"kopi_10k","unlocked_themes":["pixel_cat","retro_bot"],"issued_at":"2026-12-08T14:00:00Z"}"""
        val token = signToken(payloadJson, keyPair.privateKey)

        val rawVerifier = Ed25519LicenseVerifier(publicKeyB64 = rawPublicB64)
        val spkiVerifier = Ed25519LicenseVerifier(publicKeyB64 = spkiPublicB64)
        val pemVerifier = Ed25519LicenseVerifier(publicKeyB64 = pemPublic)

        assertTrue(rawVerifier.isKeyConfigured())
        assertTrue(spkiVerifier.isKeyConfigured())
        assertTrue(pemVerifier.isKeyConfigured())

        val resultRaw = rawVerifier.verify(token, userHash.uppercase())
        assertTrue(resultRaw.isSuccess)
        val payload = resultRaw.getOrThrow()
        assertEquals(userHash, payload.userHash)
        assertEquals("kopi_10k", payload.tier)
        assertEquals(listOf("pixel_cat", "retro_bot"), payload.unlockedThemes)

        assertTrue(spkiVerifier.verify(token, userHash).isSuccess)
        assertTrue(pemVerifier.verify(token, userHash).isSuccess)
    }

    @Test
    fun `rejects tampered payload tampered signature wrong key and mismatched user hash`() {
        val keyPair = Ed25519Sign.KeyPair.newKeyPair()
        val otherKeyPair = Ed25519Sign.KeyPair.newKeyPair()
        val verifier = Ed25519LicenseVerifier(publicKeyB64 = stdEncoder.encodeToString(keyPair.publicKey))

        val userHash = "a1b2c3d4e5f60718293a4b5c6d7e8f9011223344556677889900aabbccddeeff"
        val payloadJson = """{"user_hash":"$userHash","tier":"esteh_5k","unlocked_themes":["pixel_cat"],"issued_at":"2026-12-08T14:00:00Z"}"""
        val token = signToken(payloadJson, keyPair.privateKey)
        val parts = token.split('.')

        // Tampered payload
        val tamperedPayload = encoder.encodeToString(
            payloadJson.replace("esteh_5k", "paket_25k").toByteArray(Charsets.UTF_8),
        )
        assertTrue(verifier.verify("$tamperedPayload.${parts[1]}", userHash).isFailure)

        // Tampered signature
        val sigBytes = Base64.getUrlDecoder().decode(parts[1])
        sigBytes[0] = (sigBytes[0].toInt() xor 0xFF).toByte()
        val tamperedSig = encoder.encodeToString(sigBytes)
        assertTrue(verifier.verify("${parts[0]}.$tamperedSig", userHash).isFailure)

        // Wrong signing key
        val wrongKeyToken = signToken(payloadJson, otherKeyPair.privateKey)
        assertTrue(verifier.verify(wrongKeyToken, userHash).isFailure)

        // Mismatched user_hash
        assertTrue(verifier.verify(token, "0000000000000000000000000000000000000000000000000000000000000000").isFailure)

        // Malformed tokens
        assertTrue(verifier.verify("not-a-valid-token", userHash).isFailure)
        assertTrue(verifier.verify("${parts[0]}.${parts[1]}.extra", userHash).isFailure)
    }

    @Test
    fun `fails closed when public key is blank or corrupted`() {
        val keyPair = Ed25519Sign.KeyPair.newKeyPair()
        val userHash = "a1b2c3d4e5f60718293a4b5c6d7e8f9011223344556677889900aabbccddeeff"
        val token = signToken(
            """{"user_hash":"$userHash","tier":"esteh_5k","unlocked_themes":["pixel_cat"],"issued_at":"2026-12-08T14:00:00Z"}""",
            keyPair.privateKey,
        )

        val emptyVerifier = Ed25519LicenseVerifier(publicKeyB64 = "")
        assertFalse(emptyVerifier.isKeyConfigured())
        assertTrue(emptyVerifier.verify(token, userHash).isFailure)

        val badHeaderSpki = ByteArray(44) { 0x01 }
        val badHeaderVerifier = Ed25519LicenseVerifier(publicKeyB64 = stdEncoder.encodeToString(badHeaderSpki))
        assertFalse(badHeaderVerifier.isKeyConfigured())
        assertTrue(badHeaderVerifier.verify(token, userHash).isFailure)
    }

    private fun signToken(payloadJson: String, privateKey: ByteArray): String {
        val payloadB64u = encoder.encodeToString(payloadJson.toByteArray(Charsets.UTF_8))
        val signature = Ed25519Sign(privateKey).sign(payloadB64u.toByteArray(Charsets.US_ASCII))
        val signatureB64u = encoder.encodeToString(signature)
        return "$payloadB64u.$signatureB64u"
    }

    companion object {
        private val SPKI_PREFIX = byteArrayOf(
            0x30, 0x2a, 0x30, 0x05, 0x06, 0x03, 0x2b, 0x65, 0x70, 0x03, 0x21, 0x00,
        )
    }
}
