@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package id.monev.widget.ui.autosubmit

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import id.monev.widget.R
import id.monev.widget.domain.repository.AutoSubmitReport
import id.monev.widget.domain.repository.FailureKind
import id.monev.widget.domain.repository.ThemeCatalog
import id.monev.widget.domain.usecase.AutoSubmitGuard
import id.monev.widget.domain.usecase.AutoSubmitSchedule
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
import kotlinx.coroutines.launch

/** The official wording Monev asks for. It is passed into strings as an argument so it is never reworded. */
internal const val DECLARATION =
    "Saya menyatakan telah meninjau dan memastikan isian laporan ini sudah benar"

/** Everything the Auto-Input screen can do, so the stateless content renders without a view model. */
internal data class AutoSubmitActions(
    val onNavigateBack: () -> Unit = {},
    val onToggleEnabled: (Boolean) -> Unit = {},
    val onChangeSubmitTime: (hour: Int, minute: Int) -> Unit = { _, _ -> },
    val onSkipTodayChange: (Boolean) -> Unit = {},
    val onFieldChange: (DraftField, String) -> Unit = { _, _ -> },
    val onSaveDraft: () -> Unit = {},
    val onDryRun: () -> Unit = {},
    val onRequestSend: () -> Unit = {},
    val onConfirmSend: () -> Unit = {},
    val onDismissSendConfirm: () -> Unit = {},
    val onConfirmEnable: () -> Unit = {},
    val onDismissDisclaimer: () -> Unit = {},
    val onOpenAlarmSettings: () -> Unit = {},
    val onCopyDetails: (String) -> Unit = {},
)

/** Opt-in settings, configurable trigger time, and same-day draft editor for Auto-Input. */
@Composable
fun AutoSubmitScreen(
    viewModel: AutoSubmitViewModel,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refreshPlatform() }
    LaunchedEffect(state.message) {
        val message = state.message
        if (!message.isNullOrBlank()) {
            snackbarHostState.showSnackbar(message)
            viewModel.clearMessage()
        }
    }

    AutoSubmitContent(
        state = state,
        snackbarHostState = snackbarHostState,
        actions = AutoSubmitActions(
            onNavigateBack = onNavigateBack,
            onToggleEnabled = { on -> if (on) viewModel.requestEnable() else viewModel.disable() },
            onChangeSubmitTime = viewModel::setSubmitTime,
            onSkipTodayChange = viewModel::setSkipToday,
            onFieldChange = viewModel::onFieldChange,
            onSaveDraft = viewModel::saveDraft,
            onDryRun = viewModel::runDryRun,
            onRequestSend = viewModel::requestSend,
            onConfirmSend = viewModel::confirmSend,
            onDismissSendConfirm = viewModel::dismissSendConfirm,
            onConfirmEnable = viewModel::confirmEnable,
            onDismissDisclaimer = viewModel::dismissDisclaimer,
            onOpenAlarmSettings = { openExactAlarmSettings(context) },
            onCopyDetails = { text ->
                copyDetails(context, text)
                // Android 13 and newer confirm a copy on their own; older versions stay silent.
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                    scope.launch { snackbarHostState.showSnackbar(context.getString(R.string.autosubmit_result_copied)) }
                }
            },
        ),
        modifier = modifier,
    )
}

/**
 * The Auto-Input screen without a view model, so previews and screenshot tests can render any state.
 * Every enabled/disabled rule here is the one the screen always had; only the look changed.
 */
@Composable
internal fun AutoSubmitContent(
    state: AutoSubmitUiState,
    snackbarHostState: SnackbarHostState,
    actions: AutoSubmitActions,
    modifier: Modifier = Modifier,
    themeId: String = ThemeCatalog.DEFAULT_THEME_ID,
    animate: Boolean = true,
) {
    val minLength = AutoSubmitGuard.MIN_FIELD_LENGTH
    val submitTime = AutoSubmitSchedule.submitTime(state.settings)
    val submitLabel = AutoSubmitSchedule.formatTime(submitTime)
    val lastCallLabel = AutoSubmitSchedule.formatTime(AutoSubmitSchedule.lastCallTime(state.settings))
    var showTimePicker by rememberSaveable { mutableStateOf(false) }
    val sendHint = when {
        state.isSending || state.canSendNow -> null
        !state.settings.enabled -> stringResource(R.string.autosubmit_send_need_enable)
        !state.draftIsValid -> stringResource(R.string.autosubmit_send_need_valid, minLength)
        !state.draftSaved -> stringResource(R.string.autosubmit_send_need_saved)
        else -> null
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                title = { Text(text = stringResource(R.string.autosubmit_title), style = MaterialTheme.typography.titleLarge) },
                navigationIcon = {
                    IconButton(onClick = actions.onNavigateBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.autosubmit_back))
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
            item(key = "intro") {
                SummaryCard(
                    themeId = themeId,
                    animate = animate,
                    submitLabel = submitLabel,
                    lastCallLabel = lastCallLabel,
                )
            }

            item(key = "toggle") {
                SwitchCard(
                    state = state,
                    submitLabel = submitLabel,
                    lastCallLabel = lastCallLabel,
                    actions = actions,
                    onOpenTimePicker = { showTimePicker = true },
                )
            }

            item(key = "delay_note") { AlarmDelayCard(lastCallLabel = lastCallLabel, submitLabel = submitLabel) }

            item(key = "draft_title") { SectionHeader(title = stringResource(R.string.autosubmit_draft_title)) }
            item(key = "draft") {
                DraftCard(
                    state = state,
                    onFieldChange = actions.onFieldChange,
                    onSaveDraft = actions.onSaveDraft,
                )
            }

            item(key = "check_title") { SectionHeader(title = stringResource(R.string.autosubmit_section_check)) }
            item(key = "dry_run_action") {
                DryRunActionCard(isRunning = state.isRunningDryRun, onDryRun = actions.onDryRun)
            }
            // Each result sits right under the action that produced it, so it is on screen when it appears.
            state.dryRun?.let { report ->
                item(key = "dry_run") { DryRunCard(report) }
            }
            item(key = "send_action") {
                RealSendCard(
                    isSending = state.isSending,
                    hint = sendHint,
                    onRequestSend = actions.onRequestSend,
                )
            }
            state.sendResult?.let { report ->
                item(key = "send_result") { SendResultCard(report = report, onCopyDetails = actions.onCopyDetails) }
            }
        }
    }

    if (state.showSendConfirm) {
        AlertDialog(
            onDismissRequest = actions.onDismissSendConfirm,
            containerColor = MaterialTheme.colorScheme.surface,
            shape = MaterialTheme.shapes.large,
            title = { Text(stringResource(R.string.autosubmit_confirm_title)) },
            text = {
                SendConfirmBody(
                    today = state.today,
                    activityLog = state.activityLog,
                    lessonLearned = state.lessonLearned,
                    obstacles = state.obstacles,
                )
            },
            confirmButton = {
                TextButton(onClick = actions.onConfirmSend) { Text(stringResource(R.string.autosubmit_confirm_action)) }
            },
            dismissButton = {
                TextButton(onClick = actions.onDismissSendConfirm) { Text(stringResource(R.string.autosubmit_cancel)) }
            },
        )
    }

    if (state.showDisclaimer) {
        AlertDialog(
            onDismissRequest = actions.onDismissDisclaimer,
            containerColor = MaterialTheme.colorScheme.surface,
            shape = MaterialTheme.shapes.large,
            title = { Text(stringResource(R.string.autosubmit_notice_title)) },
            text = { EnableNoticeBody(submitLabel = submitLabel) },
            confirmButton = {
                TextButton(onClick = actions.onConfirmEnable) { Text(stringResource(R.string.autosubmit_notice_action)) }
            },
            dismissButton = {
                TextButton(onClick = actions.onDismissDisclaimer) { Text(stringResource(R.string.autosubmit_cancel)) }
            },
        )
    }

    if (showTimePicker) {
        val pickerState = rememberTimePickerState(
            initialHour = submitTime.hour,
            initialMinute = submitTime.minute,
            is24Hour = true,
        )
        AlertDialog(
            onDismissRequest = { showTimePicker = false },
            containerColor = MaterialTheme.colorScheme.surface,
            shape = MaterialTheme.shapes.large,
            title = { Text(stringResource(R.string.autosubmit_schedule_picker_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(MonevSpacing.Sm)) {
                    TimePicker(state = pickerState)
                    Text(
                        text = stringResource(R.string.autosubmit_schedule_picker_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        actions.onChangeSubmitTime(pickerState.hour, pickerState.minute)
                        showTimePicker = false
                    },
                ) { Text(stringResource(R.string.autosubmit_schedule_picker_save)) }
            },
            dismissButton = {
                TextButton(onClick = { showTimePicker = false }) { Text(stringResource(R.string.autosubmit_cancel)) }
            },
        )
    }
}

/** A tappable "Pelajari" row that reveals detail below it. Kept private here until a shared expander exists. */
@Composable
private fun AutoInputLearnMore(
    expanded: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val state = stringResource(if (expanded) R.string.autosubmit_state_expanded else R.string.autosubmit_state_collapsed)
    Column(modifier = modifier) {
        Row(
            modifier = Modifier
                .heightIn(min = MonevSpacing.TouchTarget)
                .clip(MaterialTheme.shapes.small)
                .clickable(role = Role.Button, onClick = onToggle)
                .semantics { stateDescription = state },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(MonevSpacing.Xs),
        ) {
            Text(
                text = stringResource(R.string.autosubmit_learn_more),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
            Icon(
                imageVector = if (expanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
        }
        AnimatedVisibility(visible = expanded) {
            Column(
                modifier = Modifier.padding(bottom = MonevSpacing.Sm),
                verticalArrangement = Arrangement.spacedBy(MonevSpacing.Sm),
                content = content,
            )
        }
    }
}

@Composable
private fun autoSubmitFieldColors() = OutlinedTextFieldDefaults.colors(
    unfocusedBorderColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
    focusedBorderColor = MaterialTheme.colorScheme.primary,
)

@Composable
private fun autoSubmitSwitchColors() = SwitchDefaults.colors(
    checkedTrackColor = MaterialTheme.colorScheme.primary,
    checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
    checkedBorderColor = MaterialTheme.colorScheme.primary,
    uncheckedTrackColor = MaterialTheme.colorScheme.surfaceVariant,
    uncheckedThumbColor = MaterialTheme.colorScheme.onSurfaceVariant,
    uncheckedBorderColor = MaterialTheme.colorScheme.onSurfaceVariant,
)

/** One sentence about what this does; the rest of the old intro lives behind "Pelajari". */
@Composable
private fun SummaryCard(
    themeId: String,
    animate: Boolean,
    submitLabel: String,
    lastCallLabel: String,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    MonevCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(MonevSpacing.Md),
        ) {
            MascotView(themeId = themeId, state = WidgetMascotState.HAPPY_GREEN, size = 56.dp, animate = animate)
            Column(modifier = Modifier.weight(1f)) {
                Text(text = stringResource(R.string.autosubmit_summary_title), style = MaterialTheme.typography.titleSmall)
                Text(
                    text = stringResource(R.string.autosubmit_summary_text, submitLabel),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        AutoInputLearnMore(
            expanded = expanded,
            onToggle = { expanded = !expanded },
            modifier = Modifier.padding(top = MonevSpacing.Xs),
        ) {
            Text(
                text = stringResource(R.string.autosubmit_summary_reminder, lastCallLabel),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            listOf(
                R.string.autosubmit_summary_today_only,
                R.string.autosubmit_summary_location,
            ).forEach { res ->
                Text(
                    text = stringResource(res),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** A labelled switch whose whole row is the touch target. [onCheckedChange] is called with the wanted new value. */
@Composable
private fun SwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    subtitle: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = MonevSpacing.TouchTarget)
            .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MonevSpacing.Md),
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(MonevSpacing.Xs)) {
            Text(text = title, style = MaterialTheme.typography.titleSmall)
            subtitle?.invoke()
        }
        Switch(checked = checked, onCheckedChange = null, colors = autoSubmitSwitchColors())
    }
}

private val SCHEDULE_PRESETS = listOf(21 to 0, 22 to 0, 23 to 0, 23 to 50)

@Composable
private fun SwitchCard(
    state: AutoSubmitUiState,
    submitLabel: String,
    lastCallLabel: String,
    actions: AutoSubmitActions,
    onOpenTimePicker: () -> Unit,
) {
    val showExactAlarmWarning = !state.canScheduleExactAlarms && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val currentSubmit = AutoSubmitSchedule.submitTime(state.settings)
    MonevCard(modifier = Modifier.fillMaxWidth()) {
        SwitchRow(
            title = stringResource(R.string.autosubmit_toggle_title),
            checked = state.settings.enabled,
            onCheckedChange = actions.onToggleEnabled,
            subtitle = {
                if (state.settings.enabled) {
                    StatusChip(text = stringResource(R.string.autosubmit_state_on), tone = MonevTone.Success)
                } else {
                    StatusChip(text = stringResource(R.string.autosubmit_state_off), tone = MonevTone.Neutral)
                }
            },
        )
        HorizontalDivider(
            color = MaterialTheme.colorScheme.outlineVariant,
            modifier = Modifier.padding(vertical = MonevSpacing.Xs),
        )
        Text(
            text = stringResource(R.string.autosubmit_schedule_title, submitLabel),
            style = MaterialTheme.typography.titleSmall,
        )
        Text(
            text = stringResource(R.string.autosubmit_schedule_subtitle, lastCallLabel),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = MonevSpacing.Xs),
        )
        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = MonevSpacing.Sm),
            horizontalArrangement = Arrangement.spacedBy(MonevSpacing.Sm),
            verticalArrangement = Arrangement.spacedBy(MonevSpacing.Xs),
        ) {
            SCHEDULE_PRESETS.forEach { (hour, minute) ->
                val selected = currentSubmit.hour == hour && currentSubmit.minute == minute
                FilterChip(
                    selected = selected,
                    onClick = { actions.onChangeSubmitTime(hour, minute) },
                    label = { Text("%02d:%02d".format(hour, minute)) },
                )
            }
            FilterChip(
                selected = false,
                onClick = onOpenTimePicker,
                label = { Text(stringResource(R.string.autosubmit_schedule_pick)) },
            )
        }
        if (showExactAlarmWarning) {
            val colors = MonevTone.Alert.colors()
            Surface(
                shape = MaterialTheme.shapes.small,
                color = colors.container,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = MonevSpacing.Md),
            ) {
                Column(modifier = Modifier.padding(MonevSpacing.Md)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(MonevSpacing.Sm)) {
                        Icon(
                            imageVector = Icons.Filled.Warning,
                            contentDescription = null,
                            tint = colors.content,
                            modifier = Modifier.size(20.dp),
                        )
                        Text(
                            text = stringResource(R.string.autosubmit_exact_alarm_warning),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.content,
                        )
                    }
                    ChunkyButton(
                        text = stringResource(R.string.autosubmit_exact_alarm_action),
                        onClick = actions.onOpenAlarmSettings,
                        style = ChunkyButtonStyle.Outline,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = MonevSpacing.Md),
                    )
                }
            }
        }
        if (state.settings.enabled) {
            HorizontalDivider(
                color = MaterialTheme.colorScheme.outlineVariant,
                modifier = Modifier.padding(vertical = MonevSpacing.Xs),
            )
            SwitchRow(
                title = stringResource(R.string.autosubmit_skip_today, state.today),
                checked = state.settings.skipDate == state.today,
                onCheckedChange = actions.onSkipTodayChange,
            )
        }
        state.settings.lastResultSummary?.let {
            Text(
                text = stringResource(R.string.autosubmit_last_result, it),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = MonevSpacing.Sm),
            )
        }
    }
}

/** Honest about the phone: some devices hold these alarms, so Auto-Input is never the only safety net. */
@Composable
private fun AlarmDelayCard(lastCallLabel: String, submitLabel: String) {
    val colors = MonevTone.Warning.colors()
    MonevCard(
        modifier = Modifier.fillMaxWidth(),
        containerColor = colors.container,
        border = null,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(MonevSpacing.Md)) {
            Icon(imageVector = Icons.Filled.Warning, contentDescription = null, tint = colors.content)
            Column(verticalArrangement = Arrangement.spacedBy(MonevSpacing.Xs)) {
                Text(
                    text = stringResource(R.string.autosubmit_delay_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.content,
                )
                Text(
                    text = stringResource(R.string.autosubmit_delay_text, lastCallLabel, submitLabel),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.content,
                )
                Text(
                    text = stringResource(R.string.autosubmit_delay_advice),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.content,
                )
            }
        }
    }
}

@Composable
private fun DraftCard(
    state: AutoSubmitUiState,
    onFieldChange: (DraftField, String) -> Unit,
    onSaveDraft: () -> Unit,
) {
    MonevCard(modifier = Modifier.fillMaxWidth()) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(MonevSpacing.Sm),
            verticalArrangement = Arrangement.spacedBy(MonevSpacing.Xs),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            if (state.draftSaved) {
                StatusChip(text = stringResource(R.string.autosubmit_draft_saved), tone = MonevTone.Success)
            } else {
                StatusChip(
                    text = stringResource(R.string.autosubmit_draft_unsaved),
                    tone = MonevTone.Warning,
                    icon = Icons.Filled.Warning,
                )
            }
        }
        Column(
            modifier = Modifier.padding(top = MonevSpacing.Md),
            verticalArrangement = Arrangement.spacedBy(MonevSpacing.Sm),
        ) {
            DraftTextField(stringResource(R.string.autosubmit_field_activity), state.activityLog) {
                onFieldChange(DraftField.ACTIVITY, it)
            }
            DraftTextField(stringResource(R.string.autosubmit_field_lesson), state.lessonLearned) {
                onFieldChange(DraftField.LESSON, it)
            }
            DraftTextField(stringResource(R.string.autosubmit_field_obstacles), state.obstacles) {
                onFieldChange(DraftField.OBSTACLES, it)
            }
        }
        ChunkyButton(
            text = stringResource(R.string.autosubmit_save),
            onClick = onSaveDraft,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = MonevSpacing.Md),
        )
    }
}

/**
 * A labelled field with one live line under it: how many characters are still missing, or that the field is long
 * enough. A raw "159/100" reads like a score, so the number only appears while something is still missing.
 */
@Composable
private fun DraftTextField(label: String, value: String, onChange: (String) -> Unit) {
    val count = value.trim().length
    val minimum = AutoSubmitGuard.MIN_FIELD_LENGTH
    val enough = count >= minimum
    val counterColor = if (enough) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        supportingText = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(MonevSpacing.Xs, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (enough) {
                    Icon(
                        imageVector = Icons.Filled.Check,
                        contentDescription = null,
                        tint = counterColor,
                        modifier = Modifier.size(16.dp),
                    )
                }
                Text(
                    text = if (enough) {
                        stringResource(R.string.autosubmit_counter_enough)
                    } else {
                        stringResource(R.string.autosubmit_counter_short, minimum - count)
                    },
                    color = counterColor,
                )
            }
        },
        minLines = 3,
        colors = autoSubmitFieldColors(),
        modifier = Modifier.fillMaxWidth(),
    )
}

/** The safe action: runs every check and builds the request, sends nothing. Same enabled rule as before. */
@Composable
private fun DryRunActionCard(isRunning: Boolean, onDryRun: () -> Unit) {
    MonevCard(modifier = Modifier.fillMaxWidth()) {
        Text(text = stringResource(R.string.autosubmit_dry_title), style = MaterialTheme.typography.titleSmall)
        ChunkyButton(
            text = stringResource(if (isRunning) R.string.autosubmit_dry_running else R.string.autosubmit_dry_action),
            onClick = onDryRun,
            style = ChunkyButtonStyle.Tonal,
            enabled = !isRunning,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = MonevSpacing.Md),
        )
        if (isRunning) {
            LinearProgressIndicator(modifier = Modifier
                .fillMaxWidth()
                .padding(top = MonevSpacing.Sm))
        }
    }
}

/**
 * The real send, set apart in a warning panel and drawn as an outlined button with a send icon, so it never looks like
 * the next harmless step. It stays enabled whenever nothing is sending: tapping it while the draft is not ready makes the
 * view model explain why, and [hint] says the same without a tap.
 */
@Composable
private fun RealSendCard(isSending: Boolean, hint: String?, onRequestSend: () -> Unit) {
    val colors = MonevTone.Warning.colors()
    MonevCard(
        modifier = Modifier.fillMaxWidth(),
        containerColor = colors.container,
        border = null,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(MonevSpacing.Sm),
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.Send,
                contentDescription = null,
                tint = colors.content,
                modifier = Modifier.size(20.dp),
            )
            Text(
                text = stringResource(R.string.autosubmit_send_title),
                style = MaterialTheme.typography.titleSmall,
                color = colors.content,
            )
        }
        if (hint != null) {
            Text(
                text = hint,
                style = MaterialTheme.typography.bodySmall,
                color = colors.content,
                modifier = Modifier.padding(top = MonevSpacing.Xs),
            )
        }
        ChunkyButton(
            text = stringResource(if (isSending) R.string.autosubmit_send_running else R.string.autosubmit_send_action),
            onClick = onRequestSend,
            style = ChunkyButtonStyle.Outline,
            enabled = !isSending,
            icon = Icons.AutoMirrored.Filled.Send,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = MonevSpacing.Md),
        )
        if (isSending) {
            LinearProgressIndicator(modifier = Modifier
                .fillMaxWidth()
                .padding(top = MonevSpacing.Sm))
        }
    }
}

/** A result in a tinted card with an icon and a title, so the outcome never depends on colour alone. */
@Composable
private fun ResultCard(
    tone: MonevTone,
    icon: ImageVector,
    title: String,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.(Color) -> Unit = {},
) {
    val colors = tone.colors()
    MonevCard(
        modifier = modifier.fillMaxWidth(),
        containerColor = colors.container,
        border = null,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(MonevSpacing.Md)) {
            Icon(imageVector = icon, contentDescription = null, tint = colors.content)
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(MonevSpacing.Xs)) {
                Text(text = title, style = MaterialTheme.typography.titleSmall, color = colors.content)
                content(colors.content)
            }
        }
    }
}

@Composable
private fun failureKindLabel(kind: FailureKind): String = stringResource(
    when (kind) {
        FailureKind.SESSION_EXPIRED -> R.string.autosubmit_kind_session_expired
        FailureKind.PREFLIGHT_UNAVAILABLE -> R.string.autosubmit_kind_preflight
        FailureKind.TOO_LATE -> R.string.autosubmit_kind_too_late
        FailureKind.REJECTED -> R.string.autosubmit_kind_rejected
        FailureKind.UNKNOWN_OUTCOME -> R.string.autosubmit_kind_unknown
    },
)

/** Outcome of a real send. A failure shows everything needed to report it: HTTP status, server message, request id. */
@Composable
internal fun SendResultCard(report: AutoSubmitReport, onCopyDetails: (String) -> Unit) {
    when (report) {
        is AutoSubmitReport.Submitted -> ResultCard(
            tone = MonevTone.Success,
            icon = Icons.Filled.Check,
            title = stringResource(R.string.autosubmit_result_ok_title),
        ) { content ->
            Text(
                text = stringResource(
                    if (report.verified) R.string.autosubmit_result_ok_verified else R.string.autosubmit_result_ok_text,
                    report.date,
                ),
                style = MaterialTheme.typography.bodySmall,
                color = content,
            )
        }
        is AutoSubmitReport.Failed -> {
            val kindLine = stringResource(R.string.autosubmit_result_failed_kind, failureKindLabel(report.kind), report.kind.name)
            ResultCard(
                tone = MonevTone.Alert,
                icon = Icons.Filled.Warning,
                title = stringResource(R.string.autosubmit_result_failed_title),
            ) { content ->
                SelectionContainer {
                    Column(verticalArrangement = Arrangement.spacedBy(MonevSpacing.Xs)) {
                        Text(text = report.message, style = MaterialTheme.typography.bodySmall, color = content)
                        Text(text = kindLine, style = MaterialTheme.typography.labelMedium, color = content)
                    }
                }
                Text(
                    text = stringResource(R.string.autosubmit_result_failed_left, report.secondsLeft / 60),
                    style = MaterialTheme.typography.labelMedium,
                    color = content,
                )
                if (report.secondsLeft > 0) {
                    Text(
                        text = stringResource(R.string.autosubmit_result_failed_portal),
                        style = MaterialTheme.typography.bodySmall,
                        color = content,
                    )
                }
                TextButton(
                    onClick = { onCopyDetails("${report.message}\n$kindLine") },
                    contentPadding = PaddingValues(vertical = MonevSpacing.Sm),
                    modifier = Modifier.heightIn(min = MonevSpacing.TouchTarget),
                ) {
                    Text(text = stringResource(R.string.autosubmit_result_failed_copy), color = content)
                }
            }
        }
        is AutoSubmitReport.Skipped -> ResultCard(
            tone = MonevTone.Neutral,
            icon = Icons.Filled.Info,
            title = stringResource(R.string.autosubmit_result_skipped_title),
        ) { content ->
            Text(text = report.reason.message, style = MaterialTheme.typography.bodySmall, color = content)
        }
        is AutoSubmitReport.DryRun -> ResultCard(
            tone = MonevTone.Neutral,
            icon = Icons.Filled.Info,
            title = stringResource(R.string.autosubmit_result_dry_done),
        )
    }
}

@Composable
internal fun DryRunCard(report: AutoSubmitReport) {
    when (report) {
        is AutoSubmitReport.DryRun -> ResultCard(
            tone = MonevTone.Success,
            icon = Icons.Filled.Check,
            title = stringResource(R.string.autosubmit_dry_pass),
        ) { content ->
            report.checks.forEach { check ->
                Row(horizontalArrangement = Arrangement.spacedBy(MonevSpacing.Sm)) {
                    Icon(
                        imageVector = Icons.Filled.Check,
                        contentDescription = null,
                        tint = content,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(text = check, style = MaterialTheme.typography.bodySmall, color = content)
                }
            }
            Text(
                text = stringResource(R.string.autosubmit_dry_will_send),
                style = MaterialTheme.typography.labelMedium,
                color = content,
                modifier = Modifier.padding(top = MonevSpacing.Sm),
            )
            Surface(shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.surface) {
                SelectionContainer {
                    Text(
                        text = report.requestBody,
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(MonevSpacing.Md),
                    )
                }
            }
        }
        is AutoSubmitReport.Skipped -> ResultCard(
            tone = MonevTone.Neutral,
            icon = Icons.Filled.Info,
            title = stringResource(R.string.autosubmit_dry_skip_title),
        ) { content ->
            Text(text = report.reason.message, style = MaterialTheme.typography.bodySmall, color = content)
        }
        is AutoSubmitReport.Failed -> ResultCard(
            tone = MonevTone.Alert,
            icon = Icons.Filled.Warning,
            title = stringResource(R.string.autosubmit_dry_failed_title),
        ) { content ->
            Text(text = report.message, style = MaterialTheme.typography.bodySmall, color = content)
        }
        is AutoSubmitReport.Submitted -> ResultCard(
            tone = MonevTone.Neutral,
            icon = Icons.Filled.Info,
            title = stringResource(R.string.autosubmit_dry_submitted),
        )
    }
}

/** The text of the "Kirim ke Monev sekarang?" dialog: exactly what will be sent, so the user can check it. */
@Composable
internal fun SendConfirmBody(
    today: String,
    activityLog: String,
    lessonLearned: String,
    obstacles: String,
    modifier: Modifier = Modifier,
) {
    val warning = MonevTone.Warning.colors()
    Column(
        modifier = modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(MonevSpacing.Md),
    ) {
        Surface(shape = MaterialTheme.shapes.small, color = warning.container) {
            Text(
                text = stringResource(R.string.autosubmit_confirm_intro, today),
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                color = warning.content,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(MonevSpacing.Md),
            )
        }
        ConfirmField(stringResource(R.string.autosubmit_field_activity), activityLog)
        ConfirmField(stringResource(R.string.autosubmit_field_lesson), lessonLearned)
        ConfirmField(stringResource(R.string.autosubmit_field_obstacles), obstacles)
        Text(
            text = stringResource(R.string.autosubmit_confirm_location),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = stringResource(R.string.autosubmit_confirm_declaration, DECLARATION),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ConfirmField(label: String, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(MonevSpacing.Xs)) {
        Text(text = label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
        Surface(shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.surfaceVariant) {
            Text(
                text = value.trim(),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(MonevSpacing.Md),
            )
        }
    }
}

/** The text of the notice shown before turning Auto-Input on. Everything stays visible; it scrolls on small screens. */
@Composable
internal fun EnableNoticeBody(
    modifier: Modifier = Modifier,
    submitLabel: String = "23:50",
) {
    val warning = MonevTone.Warning.colors()
    Column(
        modifier = modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(MonevSpacing.Md),
    ) {
        Text(
            text = stringResource(R.string.autosubmit_notice_lead, submitLabel),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Column(verticalArrangement = Arrangement.spacedBy(MonevSpacing.Xs)) {
            Text(
                text = stringResource(R.string.autosubmit_notice_conditions_title),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            NoticeBullet(stringResource(R.string.autosubmit_notice_cond_no_attendance))
            NoticeBullet(stringResource(R.string.autosubmit_notice_cond_workday))
            NoticeBullet(stringResource(R.string.autosubmit_notice_cond_draft, AutoSubmitGuard.MIN_FIELD_LENGTH))
            NoticeBullet(stringResource(R.string.autosubmit_notice_cond_new_text))
            NoticeBullet(stringResource(R.string.autosubmit_notice_cond_not_skipped))
        }
        Surface(shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.surfaceVariant) {
            Text(
                text = stringResource(R.string.autosubmit_notice_declaration, DECLARATION),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(MonevSpacing.Md),
            )
        }
        Text(
            text = stringResource(R.string.autosubmit_notice_responsibility),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Surface(shape = MaterialTheme.shapes.small, color = warning.container) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(MonevSpacing.Md),
                horizontalArrangement = Arrangement.spacedBy(MonevSpacing.Sm),
            ) {
                Icon(
                    imageVector = Icons.Filled.Warning,
                    contentDescription = null,
                    tint = warning.content,
                    modifier = Modifier.size(20.dp),
                )
                Text(
                    text = stringResource(R.string.autosubmit_notice_delay, submitLabel),
                    style = MaterialTheme.typography.bodySmall,
                    color = warning.content,
                )
            }
        }
    }
}

@Composable
private fun NoticeBullet(text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(MonevSpacing.Sm)) {
        Text(text = "•", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
        Text(text = text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
    }
}

private fun openExactAlarmSettings(context: Context) {
    // The warning that leads here is only shown on Android 12 and newer, where this screen exists.
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        context.startActivity(
            Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${context.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}

private fun copyDetails(context: Context, text: String) {
    val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return
    val label = context.getString(R.string.autosubmit_result_clip_label)
    clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
}
