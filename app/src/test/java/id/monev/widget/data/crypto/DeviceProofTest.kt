package id.monev.widget.data.crypto

import java.util.Base64
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The phone signs with the JDK, the server verifies with WebCrypto. These tests hold the server's own
 * vector, so a change on either side that breaks the handshake fails here.
 */
class DeviceProofTest {

    private val vector = ServerProofVector()

    @Test
    fun `public point from the server's scalar is spelled the way the server spells it`() {
        val signer = SoftwareDeviceSigner.fromScalar(vector.scalar)

        assertEquals(vector.deviceKey, signer.publicPoint())
    }

    @Test
    fun `a freshly generated phone key is a 64 byte point every time`() {
        repeat(8) {
            val point = SoftwareDeviceSigner.generate().publicPoint()

            assertEquals(86, point.length)
            assertEquals(64, Base64.getUrlDecoder().decode(point).size)
        }
    }

    @Test
    fun `the signature the server accepted converts back from its DER form`() {
        val fromDer = DeviceProof.derToRaw(hex(vector.derHex))!!

        assertArrayEquals(Base64.getUrlDecoder().decode(vector.signature), fromDer)
    }

    @Test
    fun `the JDK verifies the server's proof over the exact message`() {
        val signer = SoftwareDeviceSigner.fromScalar(vector.scalar)
        val proof = DeviceProof(vector.timestampMillis, vector.signature)

        assertEquals(
            vector.message,
            DeviceProof.message(DeviceProof.PURPOSE_REFRESH, vector.transactionId, vector.timestampMillis),
        )

        assertTrue(signer.accepts(DeviceProof.PURPOSE_REFRESH, vector.transactionId, proof))
        // The same bytes under another purpose or reference are worthless.
        assertFalse(signer.accepts(DeviceProof.PURPOSE_RESTORE, vector.transactionId, proof))
        assertFalse(signer.accepts(DeviceProof.PURPOSE_REFRESH, "interop-0000-0002", proof))
    }

    @Test
    fun `a proof made on the phone verifies against the point the server was given`() {
        val phone = SoftwareDeviceSigner.generate()
        val stranger = SoftwareDeviceSigner.generate()

        val proof = DeviceProof.create(
            phone,
            DeviceProof.PURPOSE_REFRESH,
            vector.transactionId,
            vector.timestampMillis,
        )!!

        assertEquals(vector.timestampMillis, proof.timestampMillis)
        assertEquals(86, proof.signature.length)
        assertFalse(proof.signature.contains('='))

        // The server rebuilds the key from the published point alone, without the phone's private key.
        assertTrue(SoftwareDeviceSigner.acceptsRaw(phone.publicPoint(), DeviceProof.PURPOSE_REFRESH, vector.transactionId, proof))
        // Another phone's point, which is what a copied token would offer, fails.
        assertFalse(SoftwareDeviceSigner.acceptsRaw(stranger.publicPoint(), DeviceProof.PURPOSE_REFRESH, vector.transactionId, proof))
        assertFalse(SoftwareDeviceSigner.acceptsRaw(phone.publicPoint(), DeviceProof.PURPOSE_RESTORE, vector.transactionId, proof))
    }

    @Test
    fun `a signer that cannot sign yields no proof`() {
        val proof = DeviceProof.create(
            object : DeviceProofSigner {
                override fun publicPoint(): String? = null
                override fun signDer(message: ByteArray): ByteArray? = null
            },
            DeviceProof.PURPOSE_REFRESH,
            vector.transactionId,
            vector.timestampMillis,
        )

        assertNull(proof)
    }

    @Test
    fun `DER parser refuses anything that is not two unsigned integers`() {
        val good = hex(vector.derHex)
        val broken = listOf(
            good.copyOf().also { it[0] = 0x31 }, // not a SEQUENCE
            good.copyOf().also { it[1] = 0x7F }, // length does not match
            good.copyOf().also { it[2] = 0x03 }, // not an INTEGER
            good.copyOf().also { it[3] = 0x21 }, // padding byte that is not zero
            good.copyOf().also { it[3] = 0x00 }, // empty integer
            good.copyOf().also { it[3] = 0x22 }, // longer than a coordinate can be
            good.copyOf().dropLast(1).toByteArray(),
            good + byteArrayOf(0x00),
            hex("3023020101021d008000000000000000000000000000000000000000000000000000000000")!!.copyOf(),
            hex("020101")!!,
            hex("30080202000102020001")!!, // leading zeros nobody asked for
            hex("300702028001020101")!!, // top bit set without the padding byte
            ByteArray(0),
        )
        broken.forEach { assertNull(DeviceProof.derToRaw(it)) }
    }

    @Test
    fun `DER parser pads short coordinates and keeps the sign of a high bit`() {
        // r = 0x7F in one byte, s = 0x80 which DER writes with a padding byte because the top bit is set.
        val raw = DeviceProof.derToRaw(hex("300702017f02020080")!!)!!
        val expected = ByteArray(64)
        expected[31] = 0x7F
        expected[63] = 0x80.toByte()
        assertArrayEquals(expected, raw)

        // r = 0x80 needs the padding byte itself: INTEGER 00 80.
        val padded = DeviceProof.derToRaw(hex("30070202008002017f")!!)!!
        val expectedPadded = ByteArray(64)
        expectedPadded[31] = 0x80.toByte()
        expectedPadded[63] = 0x7F
        assertArrayEquals(expectedPadded, padded)
    }

    @Test
    fun `point encoding refuses anything but exactly 64 bytes`() {
        assertNull(DeviceProof.encodePoint(ByteArray(33)))
        assertNull(DeviceProof.encodePoint(ByteArray(65)))
        assertNotEquals(SoftwareDeviceSigner.generate().publicPoint(), SoftwareDeviceSigner.generate().publicPoint())
    }

    private fun hex(text: String): ByteArray =
        ByteArray(text.length / 2) { index -> text.substring(index * 2, index * 2 + 2).toInt(16).toByte() }
}
