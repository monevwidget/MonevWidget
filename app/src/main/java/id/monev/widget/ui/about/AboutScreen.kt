package id.monev.widget.ui.about

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.WebStorage
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import id.monev.widget.BuildConfig
import id.monev.widget.R
import id.monev.widget.data.update.ApkInstaller
import id.monev.widget.domain.repository.MonevRepository
import id.monev.widget.domain.repository.ThemeCatalog
import id.monev.widget.domain.scheduler.WidgetUpdater
import id.monev.widget.domain.update.UpdateManager
import id.monev.widget.domain.update.UpdateState
import id.monev.widget.ui.components.ChunkyButton
import id.monev.widget.ui.components.ChunkyButtonStyle
import id.monev.widget.ui.components.MascotView
import id.monev.widget.ui.components.MonevCard
import id.monev.widget.ui.components.MonevTone
import id.monev.widget.ui.components.colors
import id.monev.widget.ui.theme.MonevSpacing
import id.monev.widget.ui.update.UpdateCard
import id.monev.widget.widget.WidgetMascotState
import kotlinx.coroutines.launch

private const val GITHUB_REPO_URL = "https://github.com/monevwidget/MonevWidget"
private const val GITHUB_RELEASES_URL = "$GITHUB_REPO_URL/releases"

/** About screen featuring APK SHA-256 certificate verification, app metadata, GitHub link, and Logout. */
@Composable
fun AboutScreen(
    monevRepository: MonevRepository,
    widgetUpdater: WidgetUpdater,
    updateManager: UpdateManager,
    onNavigateBack: () -> Unit,
    onLoggedOut: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val fingerprints = remember(context) {
        AppSignatureHelper.getSigningCertSha256Fingerprints(context)
    }
    var showLogoutDialog by remember { mutableStateOf(false) }
    var isLoggingOut by remember { mutableStateOf(false) }
    val copiedMessage = stringResource(R.string.about_copied)
    val updateState by updateManager.state.collectAsStateWithLifecycle()
    val updateSettings by updateManager.settings.collectAsStateWithLifecycle()
    var waitingForInstallPermission by remember { mutableStateOf(false) }
    var installFailed by remember { mutableStateOf(false) }
    val install = {
        val ready = updateManager.state.value as? UpdateState.Ready
        if (ready != null) {
            when (ApkInstaller.open(context, ready.apk)) {
                ApkInstaller.Outcome.OPENED -> {
                    waitingForInstallPermission = false
                    installFailed = false
                }
                ApkInstaller.Outcome.NEEDS_PERMISSION -> {
                    waitingForInstallPermission = true
                    installFailed = false
                }
                ApkInstaller.Outcome.FAILED -> installFailed = true
            }
        }
    }
    // Back from Android's "install unknown apps" switch: carry on to the installer if it is on now.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        if (waitingForInstallPermission && ApkInstaller.canInstall(context)) {
            waitingForInstallPermission = false
            install()
        }
    }

    AboutContent(
        versionName = BuildConfig.VERSION_NAME,
        versionCode = BuildConfig.VERSION_CODE,
        applicationId = BuildConfig.APPLICATION_ID,
        fingerprints = fingerprints,
        isLoggingOut = isLoggingOut,
        snackbarHostState = snackbarHostState,
        onNavigateBack = onNavigateBack,
        onCopyFingerprint = {
            copyToClipboard(context, fingerprints.joinToString("\n"))
            coroutineScope.launch { snackbarHostState.showSnackbar(copiedMessage) }
        },
        onOpenReleases = { openUrl(context, GITHUB_RELEASES_URL) },
        onLogout = { showLogoutDialog = true },
        modifier = modifier,
        updateState = updateState,
        autoCheckUpdates = updateSettings.autoCheck,
        waitingForInstallPermission = waitingForInstallPermission,
        installFailed = installFailed,
        onCheckUpdate = { updateManager.checkNow() },
        onDownloadUpdate = { updateManager.download() },
        onCancelUpdate = { updateManager.cancelDownload() },
        onInstallUpdate = install,
        onOpenReleaseNotes = { url -> openUrl(context, url) },
        onAutoCheckChange = { updateManager.setAutoCheck(it) },
    )

    if (showLogoutDialog) {
        AlertDialog(
            onDismissRequest = { if (!isLoggingOut) showLogoutDialog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            titleContentColor = MaterialTheme.colorScheme.onSurface,
            textContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            shape = MaterialTheme.shapes.large,
            title = { Text(stringResource(R.string.about_logout_dialog_title)) },
            text = { Text(stringResource(R.string.about_logout_dialog_body)) },
            confirmButton = {
                TextButton(
                    enabled = !isLoggingOut,
                    onClick = {
                        isLoggingOut = true
                        coroutineScope.launch {
                            runCatching {
                                monevRepository.clearSession()
                                widgetUpdater.updateAllWidgets()
                            }
                            clearWebViewCookies()
                            showLogoutDialog = false
                            isLoggingOut = false
                            onLoggedOut()
                        }
                    },
                ) {
                    Text(stringResource(R.string.about_logout_confirm), color = MonevTone.Alert.colors().content)
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !isLoggingOut,
                    onClick = { showLogoutDialog = false },
                ) {
                    Text(stringResource(R.string.about_logout_cancel))
                }
            },
        )
    }
}

/** The About screen without a repository or system calls, so screenshot tests can render it with any hash. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AboutContent(
    versionName: String,
    versionCode: Int,
    applicationId: String,
    fingerprints: List<String>,
    isLoggingOut: Boolean,
    snackbarHostState: SnackbarHostState,
    onNavigateBack: () -> Unit,
    onCopyFingerprint: () -> Unit,
    onOpenReleases: () -> Unit,
    onLogout: () -> Unit,
    modifier: Modifier = Modifier,
    animate: Boolean = true,
    updateState: UpdateState = UpdateState.Idle,
    autoCheckUpdates: Boolean = true,
    waitingForInstallPermission: Boolean = false,
    installFailed: Boolean = false,
    onCheckUpdate: () -> Unit = {},
    onDownloadUpdate: () -> Unit = {},
    onCancelUpdate: () -> Unit = {},
    onInstallUpdate: () -> Unit = {},
    onOpenReleaseNotes: (String) -> Unit = {},
    onAutoCheckChange: (Boolean) -> Unit = {},
) {
    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                title = { Text(text = stringResource(R.string.about_title), style = MaterialTheme.typography.titleLarge) },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.about_back),
                        )
                    }
                },
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(horizontal = MonevSpacing.Lg, vertical = MonevSpacing.Md),
            verticalArrangement = Arrangement.spacedBy(MonevSpacing.Md),
        ) {
            item(key = "app_info") {
                AboutHeader(
                    versionName = versionName,
                    versionCode = versionCode,
                    applicationId = applicationId,
                    animate = animate,
                )
            }
            item(key = "update") {
                UpdateCard(
                    installedVersion = versionName,
                    state = updateState,
                    autoCheck = autoCheckUpdates,
                    waitingForInstallPermission = waitingForInstallPermission,
                    installFailed = installFailed,
                    onCheck = onCheckUpdate,
                    onDownload = onDownloadUpdate,
                    onCancel = onCancelUpdate,
                    onInstall = onInstallUpdate,
                    onOpenNotes = onOpenReleaseNotes,
                    onAutoCheckChange = onAutoCheckChange,
                )
            }
            item(key = "integrity") {
                IntegrityCard(
                    fingerprints = fingerprints,
                    onCopy = onCopyFingerprint,
                    onOpenReleases = onOpenReleases,
                )
            }
            item(key = "account") {
                // Extra room above, so the one destructive action does not sit next to the harmless ones.
                AccountCard(
                    isLoggingOut = isLoggingOut,
                    onLogout = onLogout,
                    modifier = Modifier.padding(top = MonevSpacing.Md),
                )
            }
        }
    }
}

/** The cat, the app name and version, and the plain disclosure that this is an unofficial companion. */
@Composable
private fun AboutHeader(
    versionName: String,
    versionCode: Int,
    applicationId: String,
    animate: Boolean,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        MascotView(
            themeId = ThemeCatalog.DEFAULT_THEME_ID,
            state = WidgetMascotState.HAPPY_GREEN,
            size = 96.dp,
            animate = animate,
        )
        Text(
            text = stringResource(R.string.app_name),
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.padding(top = MonevSpacing.Sm),
        )
        Text(
            text = stringResource(R.string.about_version, versionName, versionCode),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = stringResource(R.string.about_package, applicationId),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = stringResource(R.string.about_description),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = MonevSpacing.Md),
        )
    }
}

/** What the check proves, the value to compare, and the two ways to act on it: copy it, or open the official list. */
@Composable
private fun IntegrityCard(
    fingerprints: List<String>,
    onCopy: () -> Unit,
    onOpenReleases: () -> Unit,
) {
    MonevCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(MonevSpacing.Md),
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.size(MonevSpacing.TouchTarget),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Filled.Lock,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(24.dp),
                    )
                }
            }
            Text(
                text = stringResource(R.string.about_integrity_title),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier
                    .weight(1f)
                    .semantics { heading() },
            )
        }
        Text(
            text = stringResource(R.string.about_integrity_what),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = MonevSpacing.Md),
        )
        Text(
            text = stringResource(R.string.about_hash_label),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = MonevSpacing.Lg, bottom = MonevSpacing.Xs),
        )
        FingerprintBox(fingerprints = fingerprints)
        ChunkyButton(
            text = stringResource(R.string.about_copy),
            onClick = onCopy,
            style = ChunkyButtonStyle.Tonal,
            enabled = fingerprints.isNotEmpty(),
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = MonevSpacing.Md),
        )
        ChunkyButton(
            text = stringResource(R.string.about_releases),
            onClick = onOpenReleases,
            style = ChunkyButtonStyle.Outline,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = MonevSpacing.Sm),
        )
    }
}

/**
 * The certificate fingerprint, wrapped at whole bytes (8 per line) so it never breaks in the middle of a pair. This is
 * only how it is shown; the copy button copies the unwrapped value.
 */
@Composable
private fun FingerprintBox(fingerprints: List<String>) {
    Surface(
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier.fillMaxWidth(),
    ) {
        SelectionContainer {
            Column(
                modifier = Modifier.padding(MonevSpacing.Md),
                verticalArrangement = Arrangement.spacedBy(MonevSpacing.Sm),
            ) {
                if (fingerprints.isEmpty()) {
                    Text(
                        text = stringResource(R.string.about_hash_unavailable),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    fingerprints.forEach { fingerprint ->
                        Text(
                            text = fingerprintLines(fingerprint).joinToString("\n"),
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Normal,
                            ),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
        }
    }
}

/** "AA:BB:...:FF" cut into lines of [bytesPerLine] bytes. A value without colons stays on one line. */
internal fun fingerprintLines(fingerprint: String, bytesPerLine: Int = 8): List<String> =
    fingerprint.split(':').chunked(bytesPerLine).map { it.joinToString(":") }

/** Logging out, set apart as its own card and shown in the alert tone, since it is the one action that ends the session. */
@Composable
private fun AccountCard(
    isLoggingOut: Boolean,
    onLogout: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val alert = MonevTone.Alert.colors()
    MonevCard(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(MonevSpacing.Md),
        ) {
            Surface(
                shape = CircleShape,
                color = alert.container,
                modifier = Modifier.size(MonevSpacing.TouchTarget),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Filled.Person,
                        contentDescription = null,
                        tint = alert.content,
                        modifier = Modifier.size(24.dp),
                    )
                }
            }
            Text(
                text = stringResource(R.string.about_account_title),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier
                    .weight(1f)
                    .semantics { heading() },
            )
        }
        Text(
            text = stringResource(R.string.about_account_body),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = MonevSpacing.Md),
        )
        OutlinedButton(
            onClick = onLogout,
            enabled = !isLoggingOut,
            shape = MaterialTheme.shapes.medium,
            border = BorderStroke(1.5.dp, if (isLoggingOut) MaterialTheme.colorScheme.outline else alert.content),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = alert.content, containerColor = Color.Transparent),
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = MonevSpacing.Lg)
                .heightIn(min = MonevSpacing.TouchTarget),
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ExitToApp,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
            )
            Spacer(modifier = Modifier.width(MonevSpacing.Sm))
            Text(
                text = stringResource(if (isLoggingOut) R.string.about_logging_out else R.string.about_logout),
                style = MaterialTheme.typography.labelLarge,
            )
        }
    }
}

private fun clearWebViewCookies() {
    try {
        val cookieManager = CookieManager.getInstance()
        cookieManager.removeAllCookies(null)
        cookieManager.flush()
    } catch (_: Exception) {
        // Safe fallback if WebView provider is unavailable in tests.
    }
    try {
        WebStorage.getInstance().deleteAllData()
    } catch (_: Exception) {
        // Ignore.
    }
}

private fun copyToClipboard(context: Context, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    clipboard.setPrimaryClip(ClipData.newPlainText("MonevWidget SHA-256", text))
}

private fun openUrl(context: Context, url: String) {
    try {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    } catch (_: Exception) {
        // No browser installed.
    }
}
