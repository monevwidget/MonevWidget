package id.monev.widget.data.remote

import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/**
 * Pure-Kotlin cookie parsing and `Set-Cookie` rotation helpers shared by OkHttp and WebView.
 */
object SessionCookieHelper {
    const val MONEV_APP_URL = "https://monev.maganghub.kemnaker.go.id"
    const val MONEV_API_ORIGIN = "https://monev-api.maganghub.kemnaker.go.id"
    const val MONEV_REFRESH_URL = "https://monev-api.maganghub.kemnaker.go.id/api/v1/auth/refresh"

    /** Merges cookie header strings left-to-right so later headers overwrite duplicate cookie names. */
    fun mergeCookieStrings(vararg cookieHeaders: String?): String {
        val merged = LinkedHashMap<String, String>()
        cookieHeaders.forEach { header ->
            if (header.isNullOrBlank()) return@forEach
            header.split(';').forEach { segment ->
                val trimmed = segment.trim()
                val eqIndex = trimmed.indexOf('=')
                if (eqIndex > 0) {
                    val name = trimmed.substring(0, eqIndex).trim()
                    val value = trimmed.substring(eqIndex + 1).trim()
                    if (name.isNotEmpty()) {
                        merged[name] = value
                    }
                }
            }
        }
        return formatCookies(merged)
    }

    /**
     * Applies HTTP `Set-Cookie` response headers on top of [currentCookieHeader].
     * Cookies with empty values, `Max-Age <= 0`, or an `Expires` timestamp in the past are removed.
     */
    fun applySetCookies(
        currentCookieHeader: String,
        setCookieHeaders: List<String>,
        nowEpochSeconds: Long = System.currentTimeMillis() / 1000L,
    ): String {
        if (setCookieHeaders.isEmpty()) return currentCookieHeader
        val merged = LinkedHashMap<String, String>()
        if (currentCookieHeader.isNotBlank()) {
            currentCookieHeader.split(';').forEach { segment ->
                val trimmed = segment.trim()
                val eqIndex = trimmed.indexOf('=')
                if (eqIndex > 0) {
                    val name = trimmed.substring(0, eqIndex).trim()
                    val value = trimmed.substring(eqIndex + 1).trim()
                    if (name.isNotEmpty()) {
                        merged[name] = value
                    }
                }
            }
        }

        for (rawHeader in setCookieHeaders) {
            val parts = rawHeader.split(';')
            val nameValue = parts.firstOrNull()?.trim().orEmpty()
            val eqIndex = nameValue.indexOf('=')
            if (eqIndex <= 0) continue

            val name = nameValue.substring(0, eqIndex).trim()
            val value = nameValue.substring(eqIndex + 1).trim()
            if (name.isEmpty()) continue

            if (value.isEmpty() || isExpiredSetCookie(parts.drop(1), nowEpochSeconds)) {
                merged.remove(name)
            } else {
                merged[name] = value
            }
        }

        return formatCookies(merged)
    }

    private fun isExpiredSetCookie(attributes: List<String>, nowEpochSeconds: Long): Boolean {
        var expiredByExpires = false
        for (rawAttr in attributes) {
            val attr = rawAttr.trim()
            val eqIndex = attr.indexOf('=')
            if (eqIndex <= 0) continue
            val key = attr.substring(0, eqIndex).trim().lowercase()
            val value = attr.substring(eqIndex + 1).trim()
            if (key == "max-age") {
                val maxAge = value.toLongOrNull()
                if (maxAge != null) {
                    return maxAge <= 0L
                }
            } else if (key == "expires") {
                val expiresEpoch = runCatching {
                    ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME).toEpochSecond()
                }.getOrNull()
                if (expiresEpoch != null && expiresEpoch <= nowEpochSeconds) {
                    expiredByExpires = true
                }
            }
        }
        return expiredByExpires
    }

    private fun formatCookies(cookies: Map<String, String>): String =
        cookies.entries.joinToString("; ") { (k, v) -> "$k=$v" }
}

/** Syncs cookies between OkHttp's encrypted store and Android WebView's `CookieManager`. */
interface SessionCookieSync {
    fun readBrowserCookies(vararg urls: String): String

    fun writeSetCookies(url: String, setCookies: List<String>)
}

object NoOpSessionCookieSync : SessionCookieSync {
    override fun readBrowserCookies(vararg urls: String): String = ""

    override fun writeSetCookies(url: String, setCookies: List<String>) = Unit
}

/** Result of attempting to silently re-establish a Monev session through the WebView SSO cookies. */
sealed interface SilentRefreshResult {
    data class Refreshed(
        val accessToken: String,
        val cookieHeader: String,
        val userAgent: String,
    ) : SilentRefreshResult

    /** The WebView was redirected to Kemnaker's interactive login form, so the SSO cookie is gone. */
    data object InteractiveLoginRequired : SilentRefreshResult

    /** Silent refresh could not run or timed out (offline, WAF challenge, WebView unavailable). */
    data class Unavailable(val reason: String) : SilentRefreshResult

    /** No silent refresher is configured (e.g., pure JVM tests). */
    data object NotConfigured : SilentRefreshResult
}

/** Abstraction for renewing an expired Monev JWT via existing SIAPkerja SSO cookies in WebView. */
interface SilentSessionRefresher {
    suspend fun refreshSession(failedToken: String): SilentRefreshResult
}

object NoOpSilentSessionRefresher : SilentSessionRefresher {
    override suspend fun refreshSession(failedToken: String): SilentRefreshResult =
        SilentRefreshResult.NotConfigured
}
