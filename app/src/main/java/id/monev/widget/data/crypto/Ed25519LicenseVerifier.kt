package id.monev.widget.data.crypto

import com.google.crypto.tink.subtle.Ed25519Verify
import id.monev.widget.BuildConfig
import id.monev.widget.domain.model.LicensePayload
import java.security.GeneralSecurityException
import java.util.Base64
import kotlinx.serialization.json.Json

/**
 * Verifies Ed25519-signed donation license tokens emitted by the Cloudflare Worker backend.
 *
 * Token format: `<payload_b64url>.<signature_b64url>` where the 64-byte RFC 8032 Ed25519
 * signature covers the exact US-ASCII/UTF-8 bytes of `<payload_b64url>`.
 * Accepts either raw 32-byte base64 or 44-byte SPKI DER base64 public keys, and fails closed
 * when the configured key or signature is missing or invalid.
 */
class Ed25519LicenseVerifier(
    private val publicKeyB64: String = BuildConfig.ED25519_PUBLIC_KEY_B64,
    private val json: Json = DEFAULT_JSON,
) {

    fun isKeyConfigured(): Boolean = decodeRawPublicKey(publicKeyB64) != null

    fun verify(
        licenseToken: String,
        expectedUserHash: String,
    ): Result<LicensePayload> {
        val normalizedExpectedHash = expectedUserHash.trim()
        if (normalizedExpectedHash.isEmpty()) {
            return Result.failure(IllegalArgumentException("User hash peserta tidak tersedia."))
        }

        val rawPublicKey = decodeRawPublicKey(publicKeyB64)
            ?: return Result.failure(
                IllegalStateException("Kunci publik Ed25519 belum dikonfigurasi atau tidak valid."),
            )

        val parts = licenseToken.trim().split('.')
        if (parts.size != 2 || parts[0].isEmpty() || parts[1].isEmpty()) {
            return Result.failure(IllegalArgumentException("Format token lisensi tidak valid."))
        }

        val payloadB64u = parts[0]
        val signatureB64u = parts[1]
        if (!BASE64URL_REGEX.matches(payloadB64u) || !BASE64URL_REGEX.matches(signatureB64u)) {
            return Result.failure(IllegalArgumentException("Encoding base64url token lisensi tidak valid."))
        }

        val signatureBytes = runCatching { Base64.getUrlDecoder().decode(signatureB64u) }.getOrNull()
            ?: return Result.failure(IllegalArgumentException("Signature token tidak dapat di-decode."))
        if (signatureBytes.size != Ed25519Verify.SIGNATURE_LEN) {
            return Result.failure(IllegalArgumentException("Panjang signature Ed25519 harus 64 byte."))
        }

        val signingInput = payloadB64u.toByteArray(Charsets.US_ASCII)
        try {
            Ed25519Verify(rawPublicKey).verify(signatureBytes, signingInput)
        } catch (e: GeneralSecurityException) {
            return Result.failure(SecurityException("Verifikasi tanda tangan lisensi Ed25519 gagal.", e))
        }

        val payloadBytes = runCatching { Base64.getUrlDecoder().decode(payloadB64u) }.getOrNull()
            ?: return Result.failure(IllegalArgumentException("Payload lisensi tidak dapat di-decode."))

        val payload = runCatching {
            json.decodeFromString(LicensePayload.serializer(), payloadBytes.toString(Charsets.UTF_8))
        }.getOrElse { e ->
            return Result.failure(IllegalArgumentException("JSON payload lisensi tidak valid.", e))
        }

        if (payload.userHash.isBlank() || payload.issuedAt.isBlank()) {
            return Result.failure(IllegalArgumentException("Field wajib pada payload lisensi kosong."))
        }
        if (payload.version == LicensePayload.DEVICE_BOUND_VERSION && !payload.isDeviceBound) {
            // Signed by the server but missing what makes it a version 2 license: not safe to treat as either.
            return Result.failure(IllegalArgumentException("Payload lisensi versi 2 tidak lengkap."))
        }
        if (!payload.userHash.trim().equals(normalizedExpectedHash, ignoreCase = true)) {
            return Result.failure(
                SecurityException("Lisensi terikat ke akun peserta lain dan tidak dapat digunakan."),
            )
        }

        return Result.success(payload)
    }

    companion object {
        private const val RAW_PUBLIC_KEY_LEN = 32
        private const val SPKI_PUBLIC_KEY_LEN = 44

        /** ASN.1 SubjectPublicKeyInfo header for Ed25519 (OID 1.3.101.112): `302a300506032b6570032100`. */
        private val SPKI_ED25519_PREFIX = byteArrayOf(
            0x30, 0x2a, 0x30, 0x05, 0x06, 0x03, 0x2b, 0x65, 0x70, 0x03, 0x21, 0x00,
        )

        private val BASE64URL_REGEX = Regex("^[A-Za-z0-9_-]+$")

        val DEFAULT_JSON = Json {
            ignoreUnknownKeys = true
        }

        internal fun decodeRawPublicKey(encodedKey: String): ByteArray? {
            val cleaned = encodedKey
                .replace(Regex("-----BEGIN [A-Z0-9 ]+-----"), "")
                .replace(Regex("-----END [A-Z0-9 ]+-----"), "")
                .replace(Regex("\\s+"), "")
            if (cleaned.isEmpty()) return null

            val standardB64 = cleaned.replace('-', '+').replace('_', '/')
            val padded = when (standardB64.length % 4) {
                0 -> standardB64
                2 -> "$standardB64=="
                3 -> "$standardB64="
                else -> return null
            }
            val decoded = runCatching { Base64.getDecoder().decode(padded) }.getOrNull() ?: return null
            return when (decoded.size) {
                RAW_PUBLIC_KEY_LEN -> decoded
                SPKI_PUBLIC_KEY_LEN -> {
                    val headerMatches = SPKI_ED25519_PREFIX.indices.all { idx ->
                        decoded[idx] == SPKI_ED25519_PREFIX[idx]
                    }
                    if (!headerMatches) null else decoded.copyOfRange(SPKI_ED25519_PREFIX.size, SPKI_PUBLIC_KEY_LEN)
                }

                else -> null
            }
        }
    }
}
