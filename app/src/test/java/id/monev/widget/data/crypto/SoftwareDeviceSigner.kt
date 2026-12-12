package id.monev.widget.data.crypto

import java.math.BigInteger
import java.security.AlgorithmParameters
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.Signature
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECParameterSpec
import java.security.spec.ECPoint
import java.security.spec.ECPrivateKeySpec
import java.security.spec.ECPublicKeySpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64

/**
 * A [DeviceProofSigner] backed by a plain JDK key, for tests that cannot reach Android Keystore.
 * The JDK writes the same DER signature the Keystore does, so what is proven here is the conversion.
 */
internal class SoftwareDeviceSigner private constructor(
    private val privateKey: PrivateKey,
    private val publicKey: ECPublicKey,
) : DeviceProofSigner {

    override fun publicPoint(): String = DeviceProof.pointOf(publicKey)!!

    /** The JDK public key, for tests that need to check what was published. */
    val jdkPublicKey: ECPublicKey get() = publicKey

    override fun signDer(message: ByteArray): ByteArray = Signature.getInstance("SHA256withECDSA").apply {
        initSign(privateKey)
        update(message)
    }.sign()

    /** Checks a proof the way the server does: 64 bytes `r || s` over the exact message. */
    fun accepts(purpose: String, reference: String, proof: DeviceProof): Boolean =
        acceptsRaw(publicPoint(), purpose, reference, proof)

    companion object {
        private val SPKI_P256_PREFIX = byteArrayOf(
            0x30, 0x59, 0x30, 0x13, 0x06, 0x07, 0x2a, 0x86.toByte(), 0x48, 0xce.toByte(), 0x3d, 0x02, 0x01,
            0x06, 0x08, 0x2a, 0x86.toByte(), 0x48, 0xce.toByte(), 0x3d, 0x03, 0x01, 0x07, 0x03, 0x42, 0x00,
        )

        /**
         * Verifies a proof against the public point the server was given, rebuilding the key the way the
         * server does: SPKI header, the `0x04` marker, then the 64 bytes.
         */
        fun acceptsRaw(deviceKey: String, purpose: String, reference: String, proof: DeviceProof): Boolean {
            val raw = Base64.getUrlDecoder().decode(proof.signature)
            val point = Base64.getUrlDecoder().decode(deviceKey)
            if (raw.size != 64 || point.size != 64) return false
            val spki = SPKI_P256_PREFIX + byteArrayOf(0x04) + point
            val publicKey = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(spki))
            val message = DeviceProof.message(purpose, reference, proof.timestampMillis).toByteArray(Charsets.UTF_8)
            return Signature.getInstance("SHA256withECDSA").apply {
                initVerify(publicKey)
                update(message)
            }.verify(rawToDer(raw))
        }

        fun generate(): SoftwareDeviceSigner {
            val pair = KeyPairGenerator.getInstance("EC")
                .apply { initialize(ECGenParameterSpec("secp256r1")) }
                .generateKeyPair()
            return SoftwareDeviceSigner(pair.private, pair.public as ECPublicKey)
        }

        /** The one curve this app uses, as plain numbers, because the JDK offers no point arithmetic. */
        private val CURVE_ORDER =
            BigInteger("FFFFFFFF00000000FFFFFFFFFFFFFFFFBCE6FAADA7179E84F3B9CAC2FC632551", 16)
        private val CURVE_PRIME =
            BigInteger("FFFFFFFF00000001000000000000000000000000FFFFFFFFFFFFFFFFFFFFFFFF", 16)
        private val GENERATOR_X =
            BigInteger("6B17D1F2E12C4247F8BCE6E563A440F277037D812DEB33A0F4A13945D898C296", 16)
        private val GENERATOR_Y =
            BigInteger("4FE342E2FE1A7F9B8EE7EB4A7C0F9E162BCE33576B315ECECBB6406837BF51F5", 16)

        /** The signer for a known private scalar, so a test can reproduce a vector the server produced. */
        fun fromScalar(scalar: BigInteger): SoftwareDeviceSigner {
            val params = AlgorithmParameters.getInstance("EC")
                .apply { init(ECGenParameterSpec("secp256r1")) }
                .getParameterSpec(ECParameterSpec::class.java)
            val factory = KeyFactory.getInstance("EC")
            val private = factory.generatePrivate(ECPrivateKeySpec(scalar, params))
            val public = factory.generatePublic(ECPublicKeySpec(multiplyGenerator(scalar), params)) as ECPublicKey
            return SoftwareDeviceSigner(private, public)
        }

        /** `scalar * G` on P-256, textbook double-and-add, most significant bit first. */
        private fun multiplyGenerator(scalar: BigInteger): ECPoint {
            fun inverse(value: BigInteger): BigInteger = value.modPow(CURVE_PRIME - BigInteger.TWO, CURVE_PRIME)

            fun double(
                x: BigInteger,
                y: BigInteger,
            ): Pair<BigInteger, BigInteger> {
                // The curve is y² = x³ - 3x + b, so the numerator carries that -3.
                val slope = (x * x * BigInteger.valueOf(3) - BigInteger.valueOf(3))
                    .multiply(inverse(y * BigInteger.TWO)).mod(CURVE_PRIME)
                val nextX = (slope * slope - x * BigInteger.TWO).mod(CURVE_PRIME)
                return nextX to ((slope * (x - nextX) - y).mod(CURVE_PRIME))
            }

            /** Null for the point at infinity, which adding a point to its own negation yields. */
            fun add(
                x: BigInteger,
                y: BigInteger,
                otherX: BigInteger,
                otherY: BigInteger,
            ): Pair<BigInteger, BigInteger>? {
                if (x == otherX) return if (y == otherY) double(x, y) else null
                val slope = (otherY - y).multiply(inverse(otherX - x)).mod(CURVE_PRIME)
                val nextX = (slope * slope - x - otherX).mod(CURVE_PRIME)
                return nextX to ((slope * (x - nextX) - y).mod(CURVE_PRIME))
            }

            val factor = scalar.mod(CURVE_ORDER)
            var result: Pair<BigInteger, BigInteger>? = null
            for (bit in CURVE_ORDER.bitLength() downTo 0) {
                result = result?.let { double(it.first, it.second) }
                if (factor.testBit(bit)) {
                    result = result?.let { add(it.first, it.second, GENERATOR_X, GENERATOR_Y) }
                        ?: (GENERATOR_X to GENERATOR_Y)
                }
            }
            val point = result ?: return ECPoint(BigInteger.ZERO, BigInteger.ZERO)
            return ECPoint(point.first, point.second)
        }

        private fun rawToDer(raw: ByteArray): ByteArray {
            fun integer(bytes: ByteArray): ByteArray {
                val body = if ((bytes[0].toInt() and 0x80) != 0) byteArrayOf(0) + bytes else bytes
                return byteArrayOf(0x02, body.size.toByte()) + body
            }
            val body = integer(raw.copyOfRange(0, 32)) + integer(raw.copyOfRange(32, 64))
            return byteArrayOf(0x30, body.size.toByte()) + body
        }
    }
}

/**
 * The server's own test vector, produced with its verifier in `backend/test/deviceProofInterop.test.ts`.
 * Both sides hold the same numbers; regenerate them together, never one alone.
 */
internal data class ServerProofVector(
    val scalarHex: String = "78eece953dce7f7896836f07cb3d9664b8efa7c877e5f5d2d4ad6a724d912739",
    val deviceKey: String =
        "4ENhF1Tj8hKap8YZ7FO46QMS6GCjLXi8jcF4wxx9hREUaBqD4yaC203udvzXz8wK2x0a2VGZIRW11fQZ2m2CYA",
    val transactionId: String = "interop-0000-0001",
    val timestampMillis: Long = 1_798_675_200_000L,
    val message: String = "monevwidget-license-v2:refresh:interop-0000-0001:1798675200000",
    /** `r || s` in base64url. */
    val signature: String =
        "b7cVG5ddPGZE8KnuH_N1nvTAgWxt9DB4d7nvV4CBDCrvzGQ4YIX4DxnORGcHguxqcbg96dBflmHkNTu4cACytw",
    /** The same signature as the JDK or Keystore would hand it over: DER, s padded because its top bit is set. */
    val derHex: String =
        "304502206fb7151b975d3c6644f0a9ee1ff3759ef4c0816c6df4307877b9ef5780810c2a" +
            "022100efcc64386085f80f19ce44670782ec6a71b83de9d05f9661e4353bb87000b2b7",
) {
    val scalar: BigInteger get() = BigInteger(scalarHex, 16)
}
