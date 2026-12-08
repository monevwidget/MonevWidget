package id.monev.widget.ui.about

import org.junit.Assert.assertEquals
import org.junit.Test

class AppSignatureHelperTest {

    @Test
    fun `sha256Fingerprint formats uppercase colon-separated digest`() {
        // SHA-256("abc") = ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad
        val fingerprint = AppSignatureHelper.sha256Fingerprint("abc".toByteArray(Charsets.UTF_8))
        assertEquals(
            "BA:78:16:BF:8F:01:CF:EA:41:41:40:DE:5D:AE:22:23:B0:03:61:A3:96:17:7A:9C:B4:10:FF:61:F2:00:15:AD",
            fingerprint,
        )
    }
}
