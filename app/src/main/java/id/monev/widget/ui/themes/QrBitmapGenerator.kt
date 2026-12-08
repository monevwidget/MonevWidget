package id.monev.widget.ui.themes

import android.graphics.Bitmap
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

/** Pure-JVM pixel matrix produced from a QR payload for unit testing and Bitmap rendering. */
data class QrMatrix(
    val width: Int,
    val height: Int,
    val pixels: IntArray,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is QrMatrix) return false
        return width == other.width && height == other.height && pixels.contentEquals(other.pixels)
    }

    override fun hashCode(): Int {
        var result = width
        result = 31 * result + height
        result = 31 * result + pixels.contentHashCode()
        return result
    }
}

/** Generates crisp QRIS [ImageBitmap] instances via ZXing [QRCodeWriter]. */
object QrBitmapGenerator {
    private const val BLACK = 0xFF000000.toInt()
    private const val WHITE = 0xFFFFFFFF.toInt()

    fun encodeMatrix(
        payload: String,
        sizePx: Int = 512,
    ): QrMatrix {
        require(payload.isNotBlank()) { "QR payload must not be blank" }
        require(sizePx > 0) { "QR sizePx must be positive" }

        val hints = mapOf(
            EncodeHintType.CHARACTER_SET to "UTF-8",
            EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
            EncodeHintType.MARGIN to 1,
        )
        val bitMatrix = QRCodeWriter().encode(
            payload,
            BarcodeFormat.QR_CODE,
            sizePx,
            sizePx,
            hints,
        )
        val width = bitMatrix.width
        val height = bitMatrix.height
        val pixels = IntArray(width * height)
        for (y in 0 until height) {
            val rowOffset = y * width
            for (x in 0 until width) {
                pixels[rowOffset + x] = if (bitMatrix.get(x, y)) BLACK else WHITE
            }
        }
        return QrMatrix(width = width, height = height, pixels = pixels)
    }

    fun generateQrBitmap(
        payload: String,
        sizePx: Int = 512,
    ): ImageBitmap {
        val matrix = encodeMatrix(payload = payload, sizePx = sizePx)
        val bitmap = Bitmap.createBitmap(matrix.width, matrix.height, Bitmap.Config.ARGB_8888)
        bitmap.setPixels(matrix.pixels, 0, matrix.width, 0, 0, matrix.width, matrix.height)
        return bitmap.asImageBitmap()
    }
}
