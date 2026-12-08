package id.monev.widget.ui.themes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QrBitmapGeneratorTest {

    @Test
    fun `encodeMatrix produces square black and white QR matrix for QRIS payload`() {
        val qrisPayload = "00020101021226580014ID.CO.GOPAY.WWW01189360091400000000010215MONEVWIDGET0001520454995303360540450005802ID5911MonevWidget6007Jakarta6304ABCD"
        val matrix = QrBitmapGenerator.encodeMatrix(payload = qrisPayload, sizePx = 256)

        assertEquals(256, matrix.width)
        assertEquals(256, matrix.height)
        assertEquals(256 * 256, matrix.pixels.size)

        val black = 0xFF000000.toInt()
        val white = 0xFFFFFFFF.toInt()
        assertTrue(matrix.pixels.any { it == black })
        assertTrue(matrix.pixels.any { it == white })
        assertTrue(matrix.pixels.all { it == black || it == white })
    }

    @Test
    fun `encodeMatrix is deterministic for identical input`() {
        val payload = "https://monevwidget.example/pay/tx-123"
        val first = QrBitmapGenerator.encodeMatrix(payload, sizePx = 128)
        val second = QrBitmapGenerator.encodeMatrix(payload, sizePx = 128)

        assertEquals(first, second)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `encodeMatrix rejects blank payload`() {
        QrBitmapGenerator.encodeMatrix("   ", sizePx = 128)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `encodeMatrix rejects non-positive size`() {
        QrBitmapGenerator.encodeMatrix("000201", sizePx = 0)
    }
}
