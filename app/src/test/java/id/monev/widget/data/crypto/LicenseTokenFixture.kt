package id.monev.widget.data.crypto

import com.google.crypto.tink.subtle.Ed25519Sign
import java.util.Base64

/** Signs license tokens the way the donation backend does, for tests that need a real token. */
internal object LicenseTokenFixture {
    private val encoder = Base64.getUrlEncoder().withoutPadding()
    private val keyPair = Ed25519Sign.KeyPair.newKeyPair()

    const val USER_HASH = "a1b2c3d4e5f60718293a4b5c6d7e8f9011223344556677889900aabbccddeeff"
    const val TRANSACTION_ID = "3f6e0c1a-7b2d-4e5f-9a8b-c0d1e2f3a4b5"

    val publicKeyB64: String = Base64.getEncoder().encodeToString(keyPair.publicKey)
    val verifier: Ed25519LicenseVerifier by lazy { Ed25519LicenseVerifier(publicKeyB64 = publicKeyB64) }

    /** [payloadJson] is signed as it is, so a test can hand in any shape the backend might write. */
    fun sign(payloadJson: String): String {
        val payloadB64u = encoder.encodeToString(payloadJson.toByteArray(Charsets.UTF_8))
        val signature = Ed25519Sign(keyPair.privateKey).sign(payloadB64u.toByteArray(Charsets.US_ASCII))
        return "$payloadB64u.${encoder.encodeToString(signature)}"
    }

    /** Version 1: no version, no device, no expiry. This is the license donors already hold. */
    fun v1Json(userHash: String = USER_HASH): String =
        """{"user_hash":"$userHash","tier":"kopi_10k","unlocked_themes":["moci","chlowie"],"issued_at":"2026-12-01T00:00:00.000Z"}"""

    /** Version 2 as the backend writes it: the version 1 fields plus four that bind it to one phone. */
    fun v2Json(
        userHash: String = USER_HASH,
        deviceKey: String,
        transactionId: String? = TRANSACTION_ID,
        issuedAt: String = "2026-12-01T00:00:00.000Z",
        expiresAt: String? = "2026-12-31T00:00:00.000Z",
    ): String {
        val extras = buildString {
            append(""""v":2""")
            if (transactionId != null) append(""","tx":"$transactionId"""")
            append(""","device_key":"$deviceKey"""")
            if (expiresAt != null) append(""","expires_at":"$expiresAt"""")
        }
        return """{"user_hash":"$userHash","tier":"kopi_10k","unlocked_themes":["moci","chlowie"],"issued_at":"$issuedAt",$extras}"""
    }
}
