package id.monev.widget.data.remote

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import id.monev.widget.ui.auth.WebViewSessionParser
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/** Android `CookieManager` implementation of [SessionCookieSync]. */
class AndroidWebViewCookieSync : SessionCookieSync {
    override fun readBrowserCookies(vararg urls: String): String {
        return try {
            val cookieManager = CookieManager.getInstance()
            val values = urls.map { url ->
                runCatching { cookieManager.getCookie(url) }.getOrNull()
            }.toTypedArray()
            SessionCookieHelper.mergeCookieStrings(*values)
        } catch (_: Exception) {
            ""
        }
    }

    override fun writeSetCookies(url: String, setCookies: List<String>) {
        if (setCookies.isEmpty()) return
        try {
            val cookieManager = CookieManager.getInstance()
            setCookies.forEach { header ->
                runCatching { cookieManager.setCookie(url, header) }
            }
            cookieManager.flush()
        } catch (_: Exception) {
            // Safe fallback if WebView provider is unavailable.
        }
    }
}

/**
 * Loads `monev.maganghub.kemnaker.go.id` in a short-lived offscreen [WebView] so still-valid
 * SIAPkerja SSO cookies in [CookieManager] silently issue a fresh `monev_access_token` and
 * updated WAF/session cookies without forcing the user to tap "Login" again.
 */
class SilentWebViewSessionRefresher(
    context: Context,
    private val timeoutMillis: Long = DEFAULT_TIMEOUT_MILLIS,
) : SilentSessionRefresher {

    private val appContext: Context = context.applicationContext

    override suspend fun refreshSession(failedToken: String): SilentRefreshResult {
        return try {
            withTimeoutOrNull(timeoutMillis) {
                runHiddenWebView(failedToken)
            } ?: SilentRefreshResult.Unavailable("silent_webview_timeout")
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            SilentRefreshResult.Unavailable(e.message ?: e::class.java.simpleName)
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun runHiddenWebView(failedToken: String): SilentRefreshResult {
        var webView: WebView? = null
        val handler = Handler(Looper.getMainLooper())
        try {
            return withContext(Dispatchers.Main.immediate) {
                suspendCancellableCoroutine { continuation ->
                    val finished = AtomicBoolean(false)

                    fun complete(result: SilentRefreshResult) {
                        if (finished.compareAndSet(false, true)) {
                            handler.removeCallbacksAndMessages(null)
                            if (continuation.isActive) {
                                continuation.resume(result)
                            }
                        }
                    }

                    val pendingLoginConfirm = Runnable {
                        complete(SilentRefreshResult.InteractiveLoginRequired)
                    }

                    var pollRunnable: Runnable? = null

                    val created = try {
                        WebView(appContext)
                    } catch (e: Throwable) {
                        complete(SilentRefreshResult.Unavailable(e.message ?: "webview_unavailable"))
                        return@suspendCancellableCoroutine
                    }
                    webView = created

                    fun extractTokenIfDashboard(view: WebView?, url: String?) {
                        if (finished.get() || view == null || !WebViewSessionParser.isDashboardUrl(url)) return
                        view.evaluateJavascript(JS_READ_ACCESS_TOKEN) { rawResult ->
                            if (finished.get()) return@evaluateJavascript
                            val token = WebViewSessionParser.parseJsSessionToken(rawResult)
                            if (token != null && token != failedToken) {
                                val mergedCookies = runCatching {
                                    val cookieManager = CookieManager.getInstance()
                                    cookieManager.flush()
                                    SessionCookieHelper.mergeCookieStrings(
                                        cookieManager.getCookie(SessionCookieHelper.MONEV_APP_URL),
                                        cookieManager.getCookie(SessionCookieHelper.MONEV_API_ORIGIN),
                                        cookieManager.getCookie(SessionCookieHelper.MONEV_REFRESH_URL),
                                    )
                                }.getOrDefault("")
                                val userAgent = runCatching { view.settings.userAgentString.orEmpty() }.getOrDefault("")
                                complete(
                                    SilentRefreshResult.Refreshed(
                                        accessToken = token,
                                        cookieHeader = mergedCookies,
                                        userAgent = userAgent,
                                    ),
                                )
                            }
                        }
                    }

                    fun scheduleDashboardPoll(view: WebView) {
                        val existing = pollRunnable
                        if (existing != null) {
                            handler.removeCallbacks(existing)
                        }
                        val runner = object : Runnable {
                            override fun run() {
                                if (finished.get()) return
                                val currentUrl = view.url
                                if (WebViewSessionParser.isDashboardUrl(currentUrl)) {
                                    extractTokenIfDashboard(view, currentUrl)
                                    handler.postDelayed(this, POLL_INTERVAL_MILLIS)
                                }
                            }
                        }
                        pollRunnable = runner
                        handler.postDelayed(runner, POLL_INTERVAL_MILLIS)
                    }

                    created.settings.apply {
                        javaScriptEnabled = true
                        domStorageEnabled = true
                        javaScriptCanOpenWindowsAutomatically = false
                        setSupportMultipleWindows(false)
                        loadWithOverviewMode = true
                        useWideViewPort = true
                    }

                    runCatching {
                        val cookieManager = CookieManager.getInstance()
                        cookieManager.setAcceptCookie(true)
                        cookieManager.setAcceptThirdPartyCookies(created, true)
                    }

                    created.webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(
                            view: WebView?,
                            request: WebResourceRequest?,
                        ): Boolean {
                            val targetUri = request?.url ?: return false
                            if (request.isForMainFrame && request.method.equals("GET", ignoreCase = true)) {
                                val upgraded = WebViewSessionParser.upgradeKemnakerCleartextUrl(targetUri.toString())
                                if (view != null && upgraded != null) {
                                    view.post { view.loadUrl(upgraded) }
                                    return true
                                }
                            }
                            val scheme = targetUri.scheme?.lowercase()
                            return scheme != "http" && scheme != "https"
                        }

                        override fun onReceivedError(
                            view: WebView?,
                            request: WebResourceRequest?,
                            error: WebResourceError?,
                        ) {
                            if (view != null &&
                                request != null &&
                                request.isForMainFrame &&
                                request.method.equals("GET", ignoreCase = true) &&
                                error?.description?.toString()?.contains("ERR_CLEARTEXT_NOT_PERMITTED", ignoreCase = true) == true
                            ) {
                                val upgraded = WebViewSessionParser.upgradeKemnakerCleartextUrl(request.url?.toString())
                                if (upgraded != null) {
                                    view.post { view.loadUrl(upgraded) }
                                }
                            }
                        }

                        override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                            handler.removeCallbacks(pendingLoginConfirm)
                            if (view != null && WebViewSessionParser.isDashboardUrl(url)) {
                                extractTokenIfDashboard(view, url)
                                scheduleDashboardPoll(view)
                            }
                        }

                        override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
                            if (!WebViewSessionParser.isInteractiveLoginUrl(url)) {
                                handler.removeCallbacks(pendingLoginConfirm)
                            }
                            if (view != null && WebViewSessionParser.isDashboardUrl(url)) {
                                extractTokenIfDashboard(view, url)
                                scheduleDashboardPoll(view)
                            }
                        }

                        override fun onPageFinished(view: WebView?, url: String?) {
                            if (WebViewSessionParser.isInteractiveLoginUrl(url)) {
                                handler.removeCallbacks(pendingLoginConfirm)
                                // Give client-side scripts a brief grace window in case SSO auto-redirects.
                                handler.postDelayed(pendingLoginConfirm, LOGIN_CONFIRM_DELAY_MILLIS)
                            } else if (view != null && WebViewSessionParser.isDashboardUrl(url)) {
                                handler.removeCallbacks(pendingLoginConfirm)
                                extractTokenIfDashboard(view, url)
                                scheduleDashboardPoll(view)
                            }
                        }
                    }

                    continuation.invokeOnCancellation {
                        handler.post {
                            handler.removeCallbacksAndMessages(null)
                            runCatching {
                                webView?.stopLoading()
                                webView?.destroy()
                            }
                            webView = null
                        }
                    }

                    created.loadUrl(SessionCookieHelper.MONEV_APP_URL)
                }
            }
        } finally {
            withContext(NonCancellable + Dispatchers.Main.immediate) {
                handler.removeCallbacksAndMessages(null)
                runCatching {
                    webView?.stopLoading()
                    webView?.destroy()
                }
                webView = null
            }
        }
    }

    companion object {
        const val DEFAULT_TIMEOUT_MILLIS = 15_000L
        private const val POLL_INTERVAL_MILLIS = 500L
        private const val LOGIN_CONFIRM_DELAY_MILLIS = 800L
        private const val JS_READ_ACCESS_TOKEN = "window.sessionStorage.getItem('monev_access_token')"
    }
}
