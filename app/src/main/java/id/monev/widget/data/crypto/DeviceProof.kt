package id.monev.widget.data.crypto

import java.math.BigInteger
import java.security.interfaces.ECPublicKey
import java.util.Base64

/**
 * A signature that proves the phone still holds the key its license is bound to.
 *
 * The device half of a version 2 license: the server stores only the public point and checks a fresh
 * signature on every request that grants something, so a copied token is useless on another phone.
 */
data class DeviceProof(
    /** Epoch milliseconds, sent as `ts`. The server accepts five minutes around its own clock. */
    val timestampMillis: Long,
    /** `r || s`, 64 bytes, base64url without padding, sent as `sig`. */
    val signature: String,
) {
    companion object {
        const val CONTEXT = "monevwidget-license-v2"
        const val PURPOSE_REFRESH = "refresh"
        const val PURPOSE_RESTORE = "restore"
        const val PURPOSE_BUDDY = "buddy"

        private const val COORDINATE_BYTES = 32
        private val P256_ORDER =
            BigInteger("FFFFFFFF00000000FFFFFFFFFFFFFFFFBCE6FAADA7179E84F3B9CAC2FC632551", 16)

        /** The exact text the server checks the signature against. */
        fun message(purpose: String, reference: String, timestampMillis: Long): String =
            "$CONTEXT:$purpose:$reference:$timestampMillis"

        /** base64url without padding, the spelling the server stores. Null unless [point] is exactly `x || y`. */
        fun encodePoint(point: ByteArray): String? {
            if (point.size != 2 * COORDINATE_BYTES) return null
            return Base64.getUrlEncoder().withoutPadding().encodeToString(point)
        }

        /** The public point as the server spells it, or null when [publicKey] is not a P-256 key. */
        fun pointOf(publicKey: ECPublicKey): String? {
            if (publicKey.params.order != P256_ORDER) return null
            val x = coordinate(publicKey.w.affineX) ?: return null
            val y = coordinate(publicKey.w.affineY) ?: return null
            return encodePoint(x + y)
        }

        /** DER `SEQUENCE(INTEGER r, INTEGER s)` to the fixed 64-byte `r || s`. Null when [der] is anything else. */
        fun derToRaw(der: ByteArray): ByteArray? {
            // A DER object longer than 127 bytes starts with a length-of-length byte this code never meets.
            if (der.size < 8 || der.size > 127 || der[0] != 0x30.toByte()) return null
            if ((der[1].toInt() and 0xFF) != der.size - 2) return null
            var cursor = 2
            val raw = ByteArray(2 * COORDINATE_BYTES)
            for (half in 0..1) {
                if (der[cursor] != 0x02.toByte()) return null
                val length = der[cursor + 1].toInt() and 0xFF
                // One optional padding byte on top of the 32 a coordinate needs at most.
                if (length < 1 || length > COORDINATE_BYTES + 1) return null
                val start = cursor + 2
                if (start + length > der.size) return null
                // DER pads a positive integer whose top bit is set with one zero byte, at any length.
                val padded = length > 1 && der[start] == 0.toByte()
                if (padded && (der[start + 1].toInt() and 0x80) == 0) return null
                val body = if (padded) der.sliceArray(start + 1 until start + length) else der.sliceArray(start until start + length)
                if (body.size > COORDINATE_BYTES) return null
                val negative = (body[0].toInt() and 0x80) != 0
                if (negative && !padded) return null
                if (!negative && padded) return null
                // A leading zero on an unsigned coordinate is never written unless it is that padding byte.
                if (body.size > 1 && body[0] == 0.toByte()) return null
                System.arraycopy(body, 0, raw, half * COORDINATE_BYTES + (COORDINATE_BYTES - body.size), body.size)
                cursor = start + length
            }
            return if (cursor == der.size) raw else null
        }

        /** The proof for [purpose], or null when this phone cannot sign. */
        fun create(
            signer: DeviceProofSigner,
            purpose: String,
            reference: String,
            timestampMillis: Long,
        ): DeviceProof? {
            val message = message(purpose, reference, timestampMillis).toByteArray(Charsets.UTF_8)
            val raw = derToRaw(signer.signDer(message) ?: return null) ?: return null
            return DeviceProof(
                timestampMillis = timestampMillis,
                signature = Base64.getUrlEncoder().withoutPadding().encodeToString(raw),
            )
        }
    }
}

private fun coordinate(value: BigInteger): ByteArray? {
    // BigInteger is signed: it drops leading zeros and adds one when the top bit is set.
    val significant = value.toByteArray().dropWhile { it == 0.toByte() }.toByteArray()
    if (significant.size > 32) return null
    return ByteArray(32 - significant.size) + significant
}

/** Signs with the phone's own license key and publishes its public point. Implementations never throw. */
interface DeviceProofSigner {
    /**
     * The P-256 public point of this phone as base64url `x || y`, or null when the phone has no usable key.
     * A phone without a key is sold a version 1 license and never sends a proof.
     */
    fun publicPoint(): String?

    /** A SHA-256withECDSA signature in DER form, or null when signing failed. */
    fun signDer(message: ByteArray): ByteArray?
}
