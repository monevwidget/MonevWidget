package id.monev.widget.ui.setup

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import id.monev.widget.R
import id.monev.widget.domain.repository.ThemeCatalog
import id.monev.widget.domain.usecase.ReadinessEvaluator
import id.monev.widget.domain.usecase.ReadinessId
import id.monev.widget.domain.usecase.ReadinessItem
import id.monev.widget.domain.usecase.ReadinessReport
import id.monev.widget.ui.components.ChunkyButton
import id.monev.widget.ui.components.ChunkyButtonStyle
import id.monev.widget.ui.components.MascotView
import id.monev.widget.ui.components.MonevCard
import id.monev.widget.ui.components.MonevTone
import id.monev.widget.ui.components.SectionHeader
import id.monev.widget.ui.components.StatusChip
import id.monev.widget.ui.components.colors
import id.monev.widget.ui.theme.MonevSpacing
import id.monev.widget.widget.WidgetMascotState
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Checklist shown once after the first login and reachable later from the dashboard. It is not a gate: every
 * step has a reason, a verified status where Android allows one, and "Nanti" is always available. The permission
 * launcher and the settings intents live here; the picture of the checklist is [SetupContent].
 */
@Composable
fun SetupScreen(
    viewModel: ReadinessViewModel,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val report by viewModel.report.collectAsStateWithLifecycle()
    val context = LocalContext.current
    // After the system has refused the notification dialog once, only the settings page can still grant it.
    var notificationDeniedOnce by remember { mutableStateOf(false) }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refresh() }

    val notificationLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) notificationDeniedOnce = true
        viewModel.refresh()
    }

    SetupContent(
        report = report,
        onStepAction = { id ->
            when (id) {
                ReadinessId.NOTIFICATIONS ->
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !notificationDeniedOnce) {
                        notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } else {
                        SetupActions.openNotificationSettings(context)
                    }
                ReadinessId.EXACT_ALARMS -> SetupActions.openExactAlarmSettings(context)
                ReadinessId.BATTERY -> SetupActions.requestIgnoreBatteryOptimizations(context)
                ReadinessId.AUTOSTART -> SetupActions.openAutostartSettings(context, report.manufacturer)
            }
        },
        onConfirmAutostart = viewModel::acknowledgeAutostart,
        onFinish = {
            viewModel.markSetupSeen()
            onDone()
        },
        modifier = modifier,
    )
}

/** The checklist without a view model or system calls, so screenshot tests can render any state. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SetupContent(
    report: ReadinessReport,
    onStepAction: (ReadinessId) -> Unit,
    onConfirmAutostart: () -> Unit,
    onFinish: () -> Unit,
    modifier: Modifier = Modifier,
    animate: Boolean = true,
) {
    // The first open step is the one to do next; it gets the strong button so the list has one obvious start.
    val nextId = report.items.firstOrNull { !it.done }?.id

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                title = { Text(text = stringResource(R.string.setup_title), style = MaterialTheme.typography.titleLarge) },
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
            item(key = "header") {
                SetupHeader(report = report, animate = animate)
            }

            report.alarmMissedForMillis?.let { missedAt ->
                item(key = "alarm_missed") { AlarmMissedCard(missedAt = missedAt, onOpen = null) }
            }

            item(key = "steps_header") {
                SectionHeader(title = stringResource(R.string.setup_section_steps))
            }

            items(report.items, key = { it.id.name }) { item ->
                StepCard(
                    item = item,
                    manufacturer = report.manufacturer,
                    isNext = item.id == nextId,
                    onAction = { onStepAction(item.id) },
                    onConfirm = if (item.id == ReadinessId.AUTOSTART) onConfirmAutostart else null,
                )
            }

            item(key = "finish") {
                SetupFooter(isComplete = report.isComplete, onFinish = onFinish)
            }
        }
    }
}

/** The cat, an honest count of what is ready, and one sentence that says the steps help but do not guarantee. */
@Composable
private fun SetupHeader(report: ReadinessReport, animate: Boolean) {
    val complete = report.isComplete
    val progress = if (report.totalCount == 0) 1f else report.doneCount.toFloat() / report.totalCount

    MonevCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(MonevSpacing.Md),
        ) {
            MascotView(
                themeId = ThemeCatalog.DEFAULT_THEME_ID,
                state = if (complete) WidgetMascotState.HAPPY_GREEN else WidgetMascotState.FIX_REVISION,
                size = 88.dp,
                animate = animate,
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(
                        if (complete) R.string.setup_header_title_done else R.string.setup_header_title_open,
                    ),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = stringResource(R.string.setup_progress, report.doneCount, report.totalCount),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = MonevSpacing.Xs),
                )
            }
        }
        LinearProgressIndicator(
            progress = { progress },
            modifier = Modifier
                .padding(top = MonevSpacing.Md)
                .fillMaxWidth()
                .height(12.dp)
                .clip(CircleShape),
            color = MaterialTheme.colorScheme.primary,
            trackColor = MaterialTheme.colorScheme.surfaceVariant,
            strokeCap = StrokeCap.Round,
            gapSize = 0.dp,
            drawStopIndicator = {},
        )
        Text(
            text = stringResource(R.string.setup_header_body),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = MonevSpacing.Md),
        )
        DetailToggle(
            showLabel = stringResource(R.string.setup_learn_show),
            hideLabel = stringResource(R.string.setup_learn_hide),
            detail = stringResource(R.string.setup_learn_body),
        )
    }
}

/** What the UI shows for one step. The domain titles and reasons are not used, so the alarm wording stays honest. */
private data class StepPresentation(
    val icon: ImageVector,
    @param:StringRes val titleRes: Int,
    @param:StringRes val whyRes: Int,
    @param:StringRes val actionRes: Int,
)

private fun presentationFor(id: ReadinessId): StepPresentation = when (id) {
    ReadinessId.NOTIFICATIONS -> StepPresentation(
        Icons.Filled.Notifications,
        R.string.setup_step_notifications_title,
        R.string.setup_step_notifications_why,
        R.string.setup_step_notifications_action,
    )
    ReadinessId.EXACT_ALARMS -> StepPresentation(
        Icons.Filled.DateRange,
        R.string.setup_step_alarms_title,
        R.string.setup_step_alarms_why,
        R.string.setup_step_alarms_action,
    )
    ReadinessId.BATTERY -> StepPresentation(
        Icons.Filled.Settings,
        R.string.setup_step_battery_title,
        R.string.setup_step_battery_why,
        R.string.setup_step_battery_action,
    )
    ReadinessId.AUTOSTART -> StepPresentation(
        Icons.Filled.PlayArrow,
        R.string.setup_step_background_title,
        R.string.setup_step_background_why,
        R.string.setup_step_background_action,
    )
}

/** One step: icon, title, a status in words, one line on why, and one action while it is still open. */
@Composable
private fun StepCard(
    item: ReadinessItem,
    manufacturer: String,
    isNext: Boolean,
    onAction: () -> Unit,
    onConfirm: (() -> Unit)?,
) {
    val step = presentationFor(item.id)
    MonevCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(MonevSpacing.Md),
        ) {
            Surface(
                shape = CircleShape,
                color = if (item.done) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.size(MonevSpacing.TouchTarget),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = step.icon,
                        contentDescription = null,
                        tint = if (item.done) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(24.dp),
                    )
                }
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(MonevSpacing.Xs)) {
                Text(
                    text = stringResource(step.titleRes),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                StepStatusChip(item)
            }
        }
        Text(
            text = stringResource(step.whyRes),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = MonevSpacing.Md),
        )
        if (!item.done) {
            if (item.id == ReadinessId.AUTOSTART) {
                // The vendor-specific instruction is detail, so it stays behind a toggle.
                DetailToggle(
                    showLabel = stringResource(R.string.setup_howto_show),
                    hideLabel = stringResource(R.string.setup_howto_hide),
                    detail = ReadinessEvaluator.oemHint(manufacturer),
                )
            }
            ChunkyButton(
                text = stringResource(step.actionRes),
                onClick = onAction,
                style = if (isNext) ChunkyButtonStyle.Primary else ChunkyButtonStyle.Tonal,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = if (item.id == ReadinessId.AUTOSTART) MonevSpacing.Xs else MonevSpacing.Md),
            )
            if (onConfirm != null) {
                ChunkyButton(
                    text = stringResource(R.string.setup_confirm_action),
                    onClick = onConfirm,
                    style = ChunkyButtonStyle.Outline,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = MonevSpacing.Sm),
                )
            }
        }
    }
}

/** Siap, perlu diatur (the app can check it), perlu kamu atur (only the user can say). Word plus icon, never colour alone. */
@Composable
private fun StepStatusChip(item: ReadinessItem) {
    when {
        item.done -> StatusChip(
            text = stringResource(R.string.setup_chip_ready),
            tone = MonevTone.Success,
            icon = Icons.Filled.Check,
        )
        item.verifiable -> StatusChip(
            text = stringResource(R.string.setup_chip_todo),
            tone = MonevTone.Warning,
            icon = Icons.Filled.Warning,
        )
        else -> StatusChip(
            text = stringResource(R.string.setup_chip_manual),
            tone = MonevTone.Info,
            icon = Icons.Filled.Info,
        )
    }
}

/** A small "Pelajari"-style toggle with its text in a quiet box; closed by default. */
@Composable
private fun DetailToggle(
    showLabel: String,
    hideLabel: String,
    detail: String,
    modifier: Modifier = Modifier,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    Column(modifier = modifier.fillMaxWidth()) {
        TextButton(
            onClick = { expanded = !expanded },
            contentPadding = PaddingValues(horizontal = 0.dp, vertical = MonevSpacing.Sm),
        ) {
            Text(
                text = if (expanded) hideLabel else showLabel,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.width(MonevSpacing.Xs))
            Icon(
                imageVector = if (expanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
        }
        AnimatedVisibility(visible = expanded) {
            Surface(
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(MonevSpacing.Md),
                )
            }
        }
    }
}

@Composable
private fun SetupFooter(isComplete: Boolean, onFinish: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = MonevSpacing.Sm),
        verticalArrangement = Arrangement.spacedBy(MonevSpacing.Sm),
    ) {
        if (isComplete) {
            ChunkyButton(
                text = stringResource(R.string.setup_finish),
                onClick = onFinish,
                modifier = Modifier.fillMaxWidth(),
            )
        } else {
            ChunkyButton(
                text = stringResource(R.string.setup_later),
                onClick = onFinish,
                style = ChunkyButtonStyle.Outline,
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                text = stringResource(R.string.setup_later_note),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * The real test: permissions can all be granted and the system can still drop the alarm. [onOpen] adds the one
 * action (the dashboard uses it to open this checklist); null leaves the card as plain information.
 */
@Composable
internal fun AlarmMissedCard(missedAt: Long, onOpen: (() -> Unit)?) {
    val whenText = remember(missedAt) {
        DateTimeFormatter.ofPattern("d MMM HH:mm", Locale.forLanguageTag("id-ID"))
            .format(Instant.ofEpochMilli(missedAt).atZone(ZoneId.systemDefault()))
    }
    AlarmMissedContent(whenText = whenText, onOpen = onOpen)
}

/** A calm statement of what happened, why it can happen, and the one thing to do about it. */
@Composable
internal fun AlarmMissedContent(
    whenText: String,
    onOpen: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val colors = MonevTone.Warning.colors()
    MonevCard(
        modifier = modifier.fillMaxWidth(),
        containerColor = colors.container,
        border = null,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(MonevSpacing.Md),
        ) {
            Surface(
                shape = CircleShape,
                color = colors.content.copy(alpha = 0.12f),
                modifier = Modifier.size(40.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Filled.Notifications,
                        contentDescription = null,
                        tint = colors.content,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(MonevSpacing.Xs)) {
                Text(
                    text = stringResource(R.string.setup_missed_title, whenText),
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.content,
                )
                Text(
                    text = stringResource(R.string.setup_missed_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.content,
                )
            }
        }
        if (onOpen != null) {
            ChunkyButton(
                text = stringResource(R.string.setup_missed_action),
                onClick = onOpen,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = MonevSpacing.Md),
            )
        }
    }
}
