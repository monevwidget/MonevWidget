package id.monev.widget.ui.auth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WebViewSessionParserTest {

    @Test
    fun `isDashboardUrl matches monev dashboard routes only`() {
        assertTrue(WebViewSessionParser.isDashboardUrl("https://monev.maganghub.kemnaker.go.id/dashboard"))
        assertTrue(WebViewSessionParser.isDashboardUrl("https://monev.maganghub.kemnaker.go.id/dashboard/"))
        assertTrue(WebViewSessionParser.isDashboardUrl("https://monev.maganghub.kemnaker.go.id/dashboard?tab=home"))

        assertFalse(WebViewSessionParser.isDashboardUrl("https://account.kemnaker.go.id/auth/login"))
        assertFalse(WebViewSessionParser.isDashboardUrl("https://monev.maganghub.kemnaker.go.id/authenticate/login/callback?code=abc"))
        assertFalse(WebViewSessionParser.isDashboardUrl("https://evil.example/dashboard"))
        assertFalse(WebViewSessionParser.isDashboardUrl(null))
    }

    @Test
    fun `parseJsSessionToken handles null empty and quoted JWT responses`() {
        assertNull(WebViewSessionParser.parseJsSessionToken(null))
        assertNull(WebViewSessionParser.parseJsSessionToken("null"))
        assertNull(WebViewSessionParser.parseJsSessionToken("undefined"))
        assertNull(WebViewSessionParser.parseJsSessionToken("\"\""))
        assertNull(WebViewSessionParser.parseJsSessionToken("\"null\""))

        assertEquals(
            "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxMjMifQ.sig",
            WebViewSessionParser.parseJsSessionToken("\"eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxMjMifQ.sig\""),
        )
    }

    @Test
    fun `mergeCookieStrings deduplicates cookies across app and api origins`() {
        val merged = WebViewSessionParser.mergeCookieStrings(
            "cf_clearance=cf123; acw_tc=acw456",
            "cf_clearance=cf123; refresh_token=rt789",
        )

        assertEquals("cf_clearance=cf123; acw_tc=acw456; refresh_token=rt789", merged)
    }
}
