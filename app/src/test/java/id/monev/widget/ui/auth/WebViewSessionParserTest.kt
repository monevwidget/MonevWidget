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

    @Test
    fun `upgradeKemnakerCleartextUrl upgrades http kemnaker redirects while preserving query encoding`() {
        val raw = "http://account.kemnaker.go.id/auth?client_id=79230891-cc02-43c8-964c-b525bce27857&redirect_uri=https%3A%2F%2Fmonev.maganghub.kemnaker.go.id%2Fsso%2Fcallback&state=abc"
        val upgraded = WebViewSessionParser.upgradeKemnakerCleartextUrl(raw)

        assertEquals(
            "https://account.kemnaker.go.id/auth?client_id=79230891-cc02-43c8-964c-b525bce27857&redirect_uri=https%3A%2F%2Fmonev.maganghub.kemnaker.go.id%2Fsso%2Fcallback&state=abc",
            upgraded,
        )
        assertEquals(
            "https://kemnaker.go.id/login",
            WebViewSessionParser.upgradeKemnakerCleartextUrl("HTTP://kemnaker.go.id:80/login"),
        )
        assertNull(WebViewSessionParser.upgradeKemnakerCleartextUrl("https://account.kemnaker.go.id/auth"))
        assertNull(WebViewSessionParser.upgradeKemnakerCleartextUrl("http://evil-kemnaker.go.id/auth"))
        assertNull(WebViewSessionParser.upgradeKemnakerCleartextUrl("http://account.kemnaker.go.id@evil.example/auth"))
        assertNull(WebViewSessionParser.upgradeKemnakerCleartextUrl(null))
    }

    @Test
    fun `isInteractiveLoginUrl matches kemnaker login form pages only`() {
        assertTrue(WebViewSessionParser.isInteractiveLoginUrl("https://account.kemnaker.go.id/auth/login"))
        assertTrue(WebViewSessionParser.isInteractiveLoginUrl("https://account.kemnaker.go.id/auth/login?next=abc"))
        assertTrue(WebViewSessionParser.isInteractiveLoginUrl("https://account.kemnaker.go.id/login"))

        assertFalse(WebViewSessionParser.isInteractiveLoginUrl("https://account.kemnaker.go.id/auth?client_id=123"))
        assertFalse(WebViewSessionParser.isInteractiveLoginUrl("https://monev.maganghub.kemnaker.go.id/dashboard"))
        assertFalse(WebViewSessionParser.isInteractiveLoginUrl("https://evil.example/auth/login"))
        assertFalse(WebViewSessionParser.isInteractiveLoginUrl(null))
    }
}
