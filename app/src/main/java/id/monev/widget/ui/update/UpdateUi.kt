package id.monev.widget.ui.update

import android.text.format.Formatter
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import id.monev.widget.R
import id.monev.widget.domain.update.AppRelease
import id.monev.widget.domain.update.ReleaseNotes
import id.monev.widget.domain.update.UpdateFailure
import id.monev.widget.domain.update.UpdateState
import id.monev.widget.ui.components.ChunkyButton
import id.monev.widget.ui.components.ChunkyButtonStyle
import id.monev.widget.ui.components.MonevCard
import id.monev.widget.ui.components.MonevTone
import id.monev.widget.ui.components.colors
import id.monev.widget.ui.theme.MonevSpacing

/** What the dashboard card shows: the release on offer and whether it is already downloaded and checked. */
data class UpdateBannerUi(val release: AppRelease, val ready: Boolean)

/** The dashboard card, unless there is nothing to offer or the user already hid this version. */
fun updateBannerFor(state: UpdateState, dismissedVersion: String?): UpdateBannerUi? {
    val (release, ready) = when (state) {
        is UpdateState.Available -> state.release to false
        is UpdateState.Ready -> state.release to true
        else -> return null
    }
    return if (release.versionName == dismissedVersion) null else UpdateBannerUi(release, ready)
}

private val RETRYABLE_DOWNLOAD_FAILURES = setOf(
    UpdateFailure.OFFLINE,
    UpdateFailure.DOWNLOAD,
    UpdateFailure.DISK_FULL,
    UpdateFailure.CORRUPT,
)

@StringRes
internal fun UpdateFailure.messageRes(): Int = when (this) {
    UpdateFailure.OFFLINE -> R.string.update_failure_offline
    UpdateFailure.RATE_LIMITED -> R.string.update_failure_rate_limited
    UpdateFailure.SERVER -> R.string.update_failure_server
    UpdateFailure.UNTRUSTED_URL -> R.string.update_failure_untrusted_url
    UpdateFailure.DOWNLOAD -> R.string.update_failure_download
    UpdateFailure.DISK_FULL -> R.string.update_failure_disk_full
    UpdateFailure.CORRUPT -> R.string.update_failure_corrupt
    UpdateFailure.WRONG_APP -> R.string.update_failure_wrong_app
    UpdateFailure.WRONG_SIGNER -> R.string.update_failure_wrong_signer
    UpdateFailure.NOT_NEWER -> R.string.update_failure_not_newer
}

/** The About screen card: check, read what is new, download, and hand over to the installer. */
@Composable
internal fun UpdateCard(
    installedVersion: String,
    state: UpdateState,
    autoCheck: Boolean,
    waitingForInstallPermission: Boolean,
    installFailed: Boolean,
    onCheck: () -> Unit,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onInstall: () -> Unit,
    onOpenNotes: (String) -> Unit,
    onAutoCheckChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    MonevCard(modifier = modifier.fillMaxWidth()) {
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
                        imageVector = Icons.Filled.Refresh,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(24.dp),
                    )
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.update_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.semantics { heading() },
                )
                Text(
                    text = stringResource(R.string.update_installed, installedVersion),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = MonevSpacing.Md),
            verticalArrangement = Arrangement.spacedBy(MonevSpacing.Md),
        ) {
            when (state) {
                UpdateState.Idle -> CheckButton(R.string.update_check, onCheck)
                UpdateState.Checking -> Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    Spacer(modifier = Modifier.width(MonevSpacing.Md))
                    Text(
                        text = stringResource(R.string.update_checking),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                UpdateState.UpToDate -> {
                    Text(
                        text = stringResource(R.string.update_up_to_date),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    CheckButton(R.string.update_check_again, onCheck)
                }
                is UpdateState.Available -> {
                    ReleaseSummary(state.release, onOpenNotes)
                    ChunkyButton(
                        text = stringResource(R.string.update_download),
                        onClick = onDownload,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                is UpdateState.Downloading -> {
                    ReleaseSummary(state.release, onOpenNotes)
                    DownloadProgress(state.downloadedBytes, state.totalBytes)
                    ChunkyButton(
                        text = stringResource(R.string.update_cancel),
                        onClick = onCancel,
                        style = ChunkyButtonStyle.Outline,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                is UpdateState.Ready -> {
                    ReleaseSummary(state.release, onOpenNotes)
                    Text(
                        text = stringResource(R.string.update_ready),
                        style = MaterialTheme.typography.bodySmall,
                        color = MonevTone.Success.colors().content,
                    )
                    if (waitingForInstallPermission) {
                        Text(
                            text = stringResource(R.string.update_install_permission_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (installFailed) {
                        Text(
                            text = stringResource(R.string.update_install_failed),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    ChunkyButton(
                        text = stringResource(R.string.update_install),
                        onClick = onInstall,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                is UpdateState.Failed -> {
                    // Downloading the same file again cannot fix a wrong signer or app, so those start over with a check.
                    val retryDownload = state.release != null && state.failure in RETRYABLE_DOWNLOAD_FAILURES
                    Text(
                        text = stringResource(state.failure.messageRes()),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                    ChunkyButton(
                        text = stringResource(R.string.update_retry),
                        onClick = if (retryDownload) onDownload else onCheck,
                        style = ChunkyButtonStyle.Tonal,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = MonevSpacing.Lg),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(MonevSpacing.Md),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.update_auto_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = stringResource(R.string.update_auto_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(checked = autoCheck, onCheckedChange = onAutoCheckChange)
        }
    }
}

@Composable
private fun CheckButton(@StringRes label: Int, onClick: () -> Unit) {
    ChunkyButton(
        text = stringResource(label),
        onClick = onClick,
        style = ChunkyButtonStyle.Tonal,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun ReleaseSummary(release: AppRelease, onOpenNotes: (String) -> Unit) {
    val context = LocalContext.current
    val notes = ReleaseNotes.preview(release.notes)
    Column(verticalArrangement = Arrangement.spacedBy(MonevSpacing.Xs)) {
        Text(
            text = stringResource(
                R.string.update_available,
                release.versionName,
                Formatter.formatShortFileSize(context, release.apkSizeBytes),
            ),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
        )
        if (notes.isNotEmpty()) {
            Text(
                text = stringResource(R.string.update_notes_label),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = MonevSpacing.Xs),
            )
            Text(
                text = notes,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
        if (release.pageUrl.isNotBlank()) {
            TextButton(onClick = { onOpenNotes(release.pageUrl) }) {
                Text(stringResource(R.string.update_notes_open))
            }
        }
    }
}

@Composable
private fun DownloadProgress(downloaded: Long, total: Long) {
    val context = LocalContext.current
    val done = Formatter.formatShortFileSize(context, downloaded)
    Column(verticalArrangement = Arrangement.spacedBy(MonevSpacing.Xs)) {
        if (total > 0) {
            LinearProgressIndicator(
                progress = { (downloaded.toFloat() / total).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                text = stringResource(R.string.update_downloading, done, Formatter.formatShortFileSize(context, total)),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            Text(
                text = stringResource(R.string.update_downloading_unknown, done),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** A calm one-line card on the dashboard that opens the About screen, where the update is handled. */
@Composable
fun UpdateBanner(
    banner: UpdateBannerUi,
    onOpen: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tone = MonevTone.Info.colors()
    Surface(
        shape = MaterialTheme.shapes.small,
        color = tone.container,
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = MonevSpacing.Md, top = MonevSpacing.Xs, bottom = MonevSpacing.Xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Filled.Info,
                contentDescription = null,
                tint = tone.content,
                modifier = Modifier.size(20.dp),
            )
            Spacer(modifier = Modifier.width(MonevSpacing.Sm))
            Text(
                text = stringResource(
                    if (banner.ready) R.string.update_banner_ready else R.string.update_banner_available,
                    banner.release.versionName,
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = tone.content,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onOpen) {
                Text(stringResource(R.string.update_banner_open))
            }
            IconButton(onClick = onDismiss) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = stringResource(R.string.update_banner_dismiss),
                    tint = tone.content,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}
