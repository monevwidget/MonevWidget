package id.monev.widget.ui.auth

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import id.monev.widget.data.remote.SessionCookieHelper
import id.monev.widget.domain.repository.MonevException
import id.monev.widget.domain.repository.MonevRepository
import id.monev.widget.domain.scheduler.ReminderScheduler
import id.monev.widget.domain.scheduler.WidgetUpdater
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import java.net.URI

private const val MONEV_APP_URL = SessionCookieHelper.MONEV_APP_URL
private const val MONEV_API_ORIGIN = SessionCookieHelper.MONEV_API_ORIGIN
private const val MONEV_REFRESH_URL = SessionCookieHelper.MONEV_REFRESH_URL
private const val MONEV_HOST = "monev.maganghub.kemnaker.go.id"
private const val KEMNAKER_ACCOUNT_HOST = "account.kemnaker.go.id"
private const val JS_READ_ACCESS_TOKEN = "window.sessionStorage.getItem('monev_access_token')"

/** Pure-Kotlin WebView extraction helpers for SIAPkerja session capture. */
internal object WebViewSessionParser {
    fun isDashboardUrl(url: String?): Boolean {
        val raw = url?.trim() ?: return false
        return try {
            val uri = URI(raw)
            val host = uri.host?.lowercase() ?: return false
            val path = uri.path.orEmpty()
            host == MONEV_HOST && (path == "/dashboard" || path.startsWith("/dashboard/"))
        } catch (_: Exception) {
            false
        }
    }

    /** True when Kemnaker's SSO has landed on the interactive credential form (meaning SSO cookies expired). */
    fun isInteractiveLoginUrl(url: String?): Boolean {
        val raw = url?.trim() ?: return false
        return try {
            val uri = URI(raw)
            val host = uri.host?.lowercase()?.trimEnd('.') ?: return false
            val path = uri.path.orEmpty().lowercase()
            host == KEMNAKER_ACCOUNT_HOST && (
                path == "/login" ||
                    path.startsWith("/login/") ||
                    path == "/auth/login" ||
                    path.startsWith("/auth/login/")
                )
        } catch (_: Exception) {
            false
        }
    }

    fun isKemnakerHost(host: String?): Boolean {
        val normalized = host?.trim()?.lowercase()?.trimEnd('.') ?: return false
        return normalized == "kemnaker.go.id" || normalized.endsWith(".kemnaker.go.id")
    }

    /**
     * Kemnaker's SSO backend occasionally emits `http://` redirect targets (which Cloudflare
     * immediately upgrades to `https://`). Upgrading cleartext `kemnaker.go.id` URLs up front
     * prevents Android WebView `ERR_CLEARTEXT_NOT_PERMITTED` without enabling cleartext HTTP.
     */
    fun upgradeKemnakerCleartextUrl(url: String?): String? {
        val raw = url?.trim() ?: return null
        if (!raw.startsWith("http://", ignoreCase = true)) return null
        return try {
            val uri = URI(raw)
            if (!uri.scheme.equals("http", ignoreCase = true)) return null
            if (!uri.userInfo.isNullOrEmpty()) return null
            if (!isKemnakerHost(uri.host)) return null
            val authority = uri.rawAuthority ?: return null
            val withoutDefaultPort = if (uri.port == 80 && authority.endsWith(":80")) {
                authority.removeSuffix(":80")
            } else {
                authority
            }
            val restStart = "http://".length + authority.length
            val rest = if (restStart <= raw.length) raw.substring(restStart) else ""
            "https://$withoutDefaultPort$rest"
        } catch (_: Exception) {
            null
        }
    }

    fun parseJsSessionToken(rawJsResult: String?): String? {
        val trimmed = rawJsResult?.trim() ?: return null
        if (trimmed.isEmpty() || trimmed == "null" || trimmed == "undefined") return null
        return try {
            val element = Json.parseToJsonElement(trimmed)
            val primitive = element as? JsonPrimitive ?: return null
            if (!primitive.isString) return null
            primitive.content.trim().takeIf { it.isNotEmpty() && it != "null" && it != "undefined" }
        } catch (_: Exception) {
            trimmed.removeSurrounding("\"")
                .trim()
                .takeIf { it.isNotEmpty() && it != "null" && it != "undefined" }
        }
    }

    fun mergeCookieStrings(vararg cookieHeaders: String?): String =
        SessionCookieHelper.mergeCookieStrings(*cookieHeaders)
}

/**
 * Interactive WebView login screen for SIAPkerja SSO + WAF cookie acquisition.
 * Credentials are entered directly on Kemnaker's portal and are never stored by MonevWidget.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SiapKerjaLoginScreen(
    monevRepository: MonevRepository,
    reminderScheduler: ReminderScheduler,
    widgetUpdater: WidgetUpdater,
    canNavigateBack: Boolean,
    onNavigateBack: () -> Unit,
    onLoginSuccess: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val coroutineScope = rememberCoroutineScope()
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var currentUrl by remember { mutableStateOf(MONEV_APP_URL) }
    var loadProgress by remember { mutableIntStateOf(0) }
    var isPageLoading by remember { mutableStateOf(true) }
    var canGoBackInWebView by remember { mutableStateOf(false) }
    var isCapturingSession by remember { mutableStateOf(false) }
    var captureError by remember { mutableStateOf<String?>(null) }

    fun attemptTokenExtraction(view: WebView?, url: String?) {
        val activeView = view ?: return
        if (isCapturingSession || !WebViewSessionParser.isDashboardUrl(url)) return

        activeView.evaluateJavascript(JS_READ_ACCESS_TOKEN) { rawResult ->
            val token = WebViewSessionParser.parseJsSessionToken(rawResult) ?: return@evaluateJavascript
            if (isCapturingSession) return@evaluateJavascript
            isCapturingSession = true
            captureError = null

            val cookieManager = CookieManager.getInstance()
            cookieManager.flush()
            val mergedCookies = WebViewSessionParser.mergeCookieStrings(
                cookieManager.getCookie(MONEV_APP_URL),
                cookieManager.getCookie(MONEV_API_ORIGIN),
                cookieManager.getCookie(MONEV_REFRESH_URL),
            )
            val userAgent = activeView.settings.userAgentString.orEmpty()

            coroutineScope.launch {
                try {
                    monevRepository.saveAuthSession(
                        accessToken = token,
                        cookieHeader = mergedCookies,
                        userAgent = userAgent,
                    )
                    val syncResult = monevRepository.refreshSnapshot(forceRefresh = true)
                    val failure = syncResult.exceptionOrNull()
                    if (failure is MonevException.SessionExpiredException ||
                        failure is MonevException.UnauthenticatedException
                    ) {
                        isCapturingSession = false
                        captureError = failure.message ?: "Sesi login tidak valid, silakan muat ulang dan login kembali."
                        return@launch
                    }

                    reminderScheduler.scheduleDailyReminder()
                    widgetUpdater.updateAllWidgets()
                    onLoginSuccess()
                } catch (e: Exception) {
                    isCapturingSession = false
                    captureError = e.message ?: "Gagal menyimpan sesi login. Silakan coba lagi."
                }
            }
        }
    }

    // Nuxt 3 SPA navigates to /dashboard via history.pushState, so poll sessionStorage while on dashboard.
    LaunchedEffect(currentUrl, isCapturingSession) {
        if (!WebViewSessionParser.isDashboardUrl(currentUrl) || isCapturingSession) return@LaunchedEffect
        while (isActive && !isCapturingSession) {
            attemptTokenExtraction(webViewRef, webViewRef?.url ?: currentUrl)
            delay(500L)
        }
    }

    BackHandler(enabled = canGoBackInWebView && !isCapturingSession) {
        webViewRef?.goBack()
    }

    DisposableEffect(Unit) {
        onDispose {
            webViewRef?.apply {
                stopLoading()
                destroy()
            }
            webViewRef = null
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "Login SIAPkerja",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "Portal Resmi MagangHub Kemnaker",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                navigationIcon = {
                    if (canNavigateBack) {
                        IconButton(onClick = onNavigateBack, enabled = !isCapturingSession) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Kembali ke Dashboard",
                            )
                        }
                    }
                },
                actions = {
                    IconButton(
                        onClick = {
                            captureError = null
                            webViewRef?.reload()
                        },
                        enabled = !isCapturingSession,
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Refresh,
                            contentDescription = "Muat ulang halaman",
                        )
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Lock,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = "Login langsung via Kemnaker. Password tidak pernah disimpan aplikasi.",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }

            if (isPageLoading && loadProgress in 1..99) {
                LinearProgressIndicator(
                    progress = { loadProgress / 100f },
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            if (captureError != null) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = captureError.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            onClick = {
                                captureError = null
                                attemptTokenExtraction(webViewRef, webViewRef?.url)
                            },
                        ) {
                            Text("Coba Lagi")
                        }
                    }
                }
            }

            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { context ->
                        createConfiguredWebView(
                            context = context,
                            onProgressChanged = { progress ->
                                loadProgress = progress
                                isPageLoading = progress < 100
                            },
                            onUrlChanged = { view, url ->
                                if (url != null) currentUrl = url
                                canGoBackInWebView = view.canGoBack()
                                attemptTokenExtraction(view, url)
                            },
                            onPageFinishedCallback = { view, url ->
                                isPageLoading = false
                                if (url != null) currentUrl = url
                                canGoBackInWebView = view.canGoBack()
                                attemptTokenExtraction(view, url)
                            },
                        ).also { created ->
                            webViewRef = created
                            created.loadUrl(MONEV_APP_URL)
                        }
                    },
                )

                if (isCapturingSession) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.background.copy(alpha = 0.88f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                            modifier = Modifier.padding(24.dp),
                        ) {
                            CircularProgressIndicator()
                            Spacer(modifier = Modifier.height(16.dp))
                            Text(
                                text = "Menyimpan sesi & menyinkronkan data...",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "Mohon tunggu sebentar",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
private fun createConfiguredWebView(
    context: android.content.Context,
    onProgressChanged: (Int) -> Unit,
    onUrlChanged: (WebView, String?) -> Unit,
    onPageFinishedCallback: (WebView, String?) -> Unit,
): WebView {
    return WebView(context).apply {
        settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(false)
            loadWithOverviewMode = true
            useWideViewPort = true
        }

        val cookieManager = CookieManager.getInstance()
        cookieManager.setAcceptCookie(true)
        cookieManager.setAcceptThirdPartyCookies(this, true)

        webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                onProgressChanged(newProgress)
            }
        }

        webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?,
            ): Boolean {
                val targetUri = request?.url ?: return false
                if (request.isForMainFrame && request.method.equals("GET", ignoreCase = true)) {
                    val upgradedUrl = WebViewSessionParser.upgradeKemnakerCleartextUrl(targetUri.toString())
                    if (view != null && upgradedUrl != null) {
                        view.post { view.loadUrl(upgradedUrl) }
                        return true
                    }
                }
                val scheme = targetUri.scheme?.lowercase()
                if (scheme == "http" || scheme == "https") {
                    return false
                }
                return try {
                    context.startActivity(Intent(Intent.ACTION_VIEW, targetUri))
                    true
                } catch (_: Exception) {
                    true
                }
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
                    val upgradedUrl = WebViewSessionParser.upgradeKemnakerCleartextUrl(request.url?.toString())
                    if (upgradedUrl != null) {
                        view.post { view.loadUrl(upgradedUrl) }
                    }
                }
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                if (view != null) {
                    onUrlChanged(view, url)
                }
            }

            override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
                if (view != null) {
                    onUrlChanged(view, url)
                }
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                if (view != null) {
                    onPageFinishedCallback(view, url)
                }
            }
        }
    }
}
