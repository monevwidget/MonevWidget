@file:OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)

package id.monev.widget.ui.friends

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import id.monev.widget.R
import id.monev.widget.domain.repository.BuddyGroup
import id.monev.widget.domain.repository.BuddyProfile
import id.monev.widget.domain.repository.FriendStatus
import id.monev.widget.domain.repository.GroupMember
import id.monev.widget.domain.repository.ThemeCatalog
import id.monev.widget.domain.usecase.BuddyGroupCode
import id.monev.widget.domain.usecase.BuddyStatusLogic
import id.monev.widget.ui.components.ChunkyButton
import id.monev.widget.ui.components.ChunkyButtonStyle
import id.monev.widget.ui.components.MascotView
import id.monev.widget.ui.components.MonevCard
import id.monev.widget.ui.components.MonevTone
import id.monev.widget.ui.components.SectionHeader
import id.monev.widget.ui.components.StatusChip
import id.monev.widget.ui.theme.MonevSpacing
import id.monev.widget.widget.WidgetMascotState
import java.time.Duration
import java.time.Instant
import java.time.ZonedDateTime
import kotlinx.coroutines.launch

private const val WHATSAPP_PACKAGE = "com.whatsapp"

/** Everything the Tracking Grup screen can do, so the stateless content renders without a view model. */
internal data class FriendsActions(
    val onNavigateBack: () -> Unit = {},
    val onRefresh: () -> Unit = {},
    val onEnable: (String) -> Unit = {},
    val onCreateGroup: (String) -> Unit = {},
    val onJoinGroup: (String) -> Unit = {},
    val onLeaveGroup: (groupId: String) -> Unit = {},
    val onRotateGroupCode: (groupId: String) -> Unit = {},
    val onToggleGroupNotify: (groupId: String, enabled: Boolean) -> Unit = { _, _ -> },
    val onDisable: () -> Unit = {},
    val onShareGroupCode: (BuddyGroup) -> Unit = {},
    val onCopyGroupCode: (BuddyGroup) -> Unit = {},
    val onNudge: (GroupMember) -> Unit = {},
)

/** Opt-in group attendance tracking: create/join groups by code, see each member's cat theme and status, and nudge via WhatsApp. */
@Composable
fun FriendsScreen(
    viewModel: FriendsViewModel,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(Unit) {
        viewModel.refreshIfDue()
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.refreshIfDue()
    }

    LaunchedEffect(uiState.message) {
        val message = uiState.message
        if (!message.isNullOrBlank()) {
            snackbarHostState.showSnackbar(message)
            viewModel.clearMessage()
        }
    }

    FriendsContent(
        uiState = uiState,
        snackbarHostState = snackbarHostState,
        actions = FriendsActions(
            onNavigateBack = onNavigateBack,
            onRefresh = { viewModel.refresh(syncOwnAttendance = true) },
            onEnable = viewModel::enable,
            onCreateGroup = viewModel::createGroup,
            onJoinGroup = viewModel::joinGroup,
            onLeaveGroup = viewModel::leaveGroup,
            onRotateGroupCode = viewModel::rotateGroupCode,
            onToggleGroupNotify = viewModel::setGroupNotifyEnabled,
            onDisable = viewModel::disable,
            onShareGroupCode = { group -> shareGroupInvite(context, group) },
            onCopyGroupCode = { group ->
                copyGroupCode(context, group)
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                    scope.launch { snackbarHostState.showSnackbar(context.getString(R.string.friends_group_copied)) }
                }
            },
            onNudge = { member -> nudgeViaWhatsApp(context, member) },
        ),
        modifier = modifier,
    )
}

/** Stateless screen body rendered by previews and Roborazzi screenshot tests. */
@Composable
internal fun FriendsContent(
    uiState: FriendsUiState,
    snackbarHostState: SnackbarHostState,
    actions: FriendsActions,
    modifier: Modifier = Modifier,
    now: ZonedDateTime = ZonedDateTime.now(uiState.zoneId),
    themeId: String = ThemeCatalog.DEFAULT_THEME_ID,
    animate: Boolean = true,
) {
    var confirmDisable by rememberSaveable { mutableStateOf(false) }
    var confirmLeaveGroup by remember { mutableStateOf<BuddyGroup?>(null) }
    var confirmRotateGroup by remember { mutableStateOf<BuddyGroup?>(null) }
    val profile = uiState.buddy.profile

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                title = { Text(text = stringResource(R.string.friends_title), style = MaterialTheme.typography.titleLarge) },
                navigationIcon = {
                    IconButton(onClick = actions.onNavigateBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.friends_back))
                    }
                },
                actions = {
                    if (uiState.buddy.isEnabled) {
                        val busy = uiState.isWorking || uiState.isRefreshing
                        IconButton(onClick = actions.onRefresh, enabled = !busy) {
                            if (busy) {
                                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                            } else {
                                Icon(Icons.Filled.Refresh, contentDescription = stringResource(R.string.friends_refresh))
                            }
                        }
                    }
                },
            )
        },
    ) { innerPadding ->
        FriendsScrollContainer(
            enablePullToRefresh = profile != null,
            isRefreshing = uiState.isRefreshing,
            onRefresh = actions.onRefresh,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = MonevSpacing.Lg, vertical = MonevSpacing.Md),
                verticalArrangement = Arrangement.spacedBy(MonevSpacing.Md),
            ) {
            if (profile == null) {
                item(key = "consent_hero") { ConsentHero(themeId = themeId, animate = animate) }
                item(key = "consent_form") {
                    ConsentCard(isWorking = uiState.isWorking, onEnable = actions.onEnable)
                }
            } else {
                val ownedCount = uiState.buddy.groups.count { it.ownerHandle == profile.handle }
                item(key = "identity") {
                    IdentityHeaderCard(
                        profile = profile,
                        ownedGroupCount = ownedCount,
                        themeId = profile.themeId,
                        animate = animate,
                    )
                }
                item(key = "manage_title") {
                    SectionHeader(title = stringResource(R.string.friends_section_manage))
                }
                item(key = "manage_groups") {
                    GroupActionsCard(
                        isWorking = uiState.isWorking,
                        ownedCount = ownedCount,
                        maxOwnedGroups = profile.maxOwnedGroups,
                        onJoinGroup = actions.onJoinGroup,
                        onCreateGroup = actions.onCreateGroup,
                    )
                }
                item(key = "groups_title") {
                    SectionHeader(title = stringResource(R.string.friends_section_groups))
                }
                if (uiState.buddy.groups.isEmpty()) {
                    item(key = "groups_empty") {
                        FriendsEmptyState(themeId = profile.themeId, animate = animate)
                    }
                } else {
                    items(uiState.buddy.groups, key = { "group_${it.groupId}" }) { group ->
                        GroupCard(
                            group = group,
                            selfHandle = profile.handle,
                            now = now,
                            isWorkDay = uiState.isWorkDay,
                            notifyEnabled = group.groupId in uiState.buddy.notifyGroupIds,
                            isWorking = uiState.isWorking,
                            onToggleNotify = { enabled -> actions.onToggleGroupNotify(group.groupId, enabled) },
                            onShareCode = { actions.onShareGroupCode(group) },
                            onCopyCode = { actions.onCopyGroupCode(group) },
                            onRequestRotateCode = { confirmRotateGroup = group },
                            onRequestLeave = { confirmLeaveGroup = group },
                            onNudge = actions.onNudge,
                        )
                    }
                }
                item(key = "leave") {
                    LeaveSection(enabled = !uiState.isWorking, onLeave = { confirmDisable = true })
                }
            }
        }
        }
    }

    confirmLeaveGroup?.let { group ->
        val isOwner = group.ownerHandle == profile?.handle
        AlertDialog(
            onDismissRequest = { confirmLeaveGroup = null },
            containerColor = MaterialTheme.colorScheme.surface,
            shape = MaterialTheme.shapes.large,
            title = { Text(stringResource(R.string.friends_leave_group_title, group.name)) },
            text = {
                Text(
                    stringResource(
                        if (isOwner) R.string.friends_leave_group_message_owner
                        else R.string.friends_leave_group_message_member,
                    ),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        actions.onLeaveGroup(group.groupId)
                        confirmLeaveGroup = null
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) { Text(stringResource(R.string.friends_leave_group_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmLeaveGroup = null }) { Text(stringResource(R.string.friends_cancel)) }
            },
        )
    }

    confirmRotateGroup?.let { group ->
        AlertDialog(
            onDismissRequest = { confirmRotateGroup = null },
            containerColor = MaterialTheme.colorScheme.surface,
            shape = MaterialTheme.shapes.large,
            title = { Text(stringResource(R.string.friends_rotate_title, group.name)) },
            text = { Text(stringResource(R.string.friends_rotate_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        actions.onRotateGroupCode(group.groupId)
                        confirmRotateGroup = null
                    },
                ) { Text(stringResource(R.string.friends_rotate_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmRotateGroup = null }) { Text(stringResource(R.string.friends_cancel)) }
            },
        )
    }

    if (confirmDisable) {
        AlertDialog(
            onDismissRequest = { confirmDisable = false },
            containerColor = MaterialTheme.colorScheme.surface,
            shape = MaterialTheme.shapes.large,
            title = { Text(stringResource(R.string.friends_disable_title)) },
            text = { Text(stringResource(R.string.friends_disable_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDisable = false
                        actions.onDisable()
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) { Text(stringResource(R.string.friends_disable_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDisable = false }) { Text(stringResource(R.string.friends_cancel)) }
            },
        )
    }
}

@Composable
private fun FriendsLearnMore(
    expanded: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val state = stringResource(if (expanded) R.string.friends_state_expanded else R.string.friends_state_collapsed)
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
                text = stringResource(R.string.friends_learn_more),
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
private fun friendsFieldColors() = OutlinedTextFieldDefaults.colors(
    unfocusedBorderColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
    focusedBorderColor = MaterialTheme.colorScheme.primary,
)

@Composable
private fun ConsentHero(themeId: String, animate: Boolean) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = MonevSpacing.Sm),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        MascotView(themeId = themeId, state = WidgetMascotState.HAPPY_GREEN, size = 112.dp, animate = animate)
        Text(
            text = stringResource(R.string.friends_consent_title),
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = MonevSpacing.Md),
        )
        Text(
            text = stringResource(R.string.friends_consent_summary),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = MonevSpacing.Xs),
        )
        StatusChip(
            text = stringResource(R.string.friends_consent_free),
            tone = MonevTone.Success,
            modifier = Modifier.padding(top = MonevSpacing.Md),
        )
    }
}

@Composable
private fun ConsentCard(isWorking: Boolean, onEnable: (String) -> Unit) {
    var nickname by rememberSaveable { mutableStateOf("") }
    var expanded by rememberSaveable { mutableStateOf(false) }
    MonevCard(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = stringResource(R.string.friends_consent_brief),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FriendsLearnMore(expanded = expanded, onToggle = { expanded = !expanded }) {
            Text(
                text = stringResource(R.string.friends_consent_sent),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = stringResource(R.string.friends_consent_mutual),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        OutlinedTextField(
            value = nickname,
            onValueChange = { nickname = it.take(24) },
            label = { Text(stringResource(R.string.friends_nickname_label)) },
            singleLine = true,
            colors = friendsFieldColors(),
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = MonevSpacing.Sm),
        )
        ChunkyButton(
            text = stringResource(if (isWorking) R.string.friends_enable_working else R.string.friends_enable_action),
            onClick = { onEnable(nickname) },
            enabled = !isWorking && nickname.isNotBlank(),
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = MonevSpacing.Md),
        )
    }
}

@Composable
private fun IdentityHeaderCard(
    profile: BuddyProfile,
    ownedGroupCount: Int,
    themeId: String,
    animate: Boolean,
) {
    val onContainer = MaterialTheme.colorScheme.onPrimaryContainer
    MonevCard(
        modifier = Modifier.fillMaxWidth(),
        containerColor = MaterialTheme.colorScheme.primaryContainer,
        border = null,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(MonevSpacing.Md),
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.size(52.dp),
            ) {
                MascotView(
                    themeId = themeId,
                    state = WidgetMascotState.HAPPY_GREEN,
                    size = 48.dp,
                    animate = animate,
                    contentDescription = null,
                    modifier = Modifier.padding(2.dp),
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(MonevSpacing.Xs)) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(MonevSpacing.Sm),
                    verticalArrangement = Arrangement.spacedBy(MonevSpacing.Xs),
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.friends_identity_as, profile.nickname),
                        style = MaterialTheme.typography.titleMedium,
                        color = onContainer,
                    )
                    if (profile.supporter) {
                        StatusChip(text = stringResource(R.string.friends_supporter), tone = MonevTone.Info)
                    }
                }
                Text(
                    text = stringResource(
                        R.string.friends_identity_groups_quota,
                        ownedGroupCount,
                        profile.maxOwnedGroups,
                        profile.friendLimit,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = onContainer,
                )
            }
        }
    }
}

@Composable
private fun GroupActionsCard(
    isWorking: Boolean,
    ownedCount: Int,
    maxOwnedGroups: Int,
    onJoinGroup: (String) -> Unit,
    onCreateGroup: (String) -> Unit,
) {
    var joinCode by rememberSaveable { mutableStateOf("") }
    var groupName by rememberSaveable { mutableStateOf("") }
    val canCreateMore = ownedCount < maxOwnedGroups

    MonevCard(modifier = Modifier.fillMaxWidth()) {
        Text(text = stringResource(R.string.friends_join_title), style = MaterialTheme.typography.titleSmall)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = MonevSpacing.Sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(MonevSpacing.Sm),
        ) {
            OutlinedTextField(
                value = joinCode,
                onValueChange = { joinCode = it.take(16) },
                label = { Text(stringResource(R.string.friends_join_label)) },
                placeholder = { Text(stringResource(R.string.friends_join_placeholder)) },
                singleLine = true,
                colors = friendsFieldColors(),
                modifier = Modifier.weight(1f),
            )
            ChunkyButton(
                text = stringResource(R.string.friends_join_action),
                onClick = {
                    onJoinGroup(joinCode)
                    joinCode = ""
                },
                enabled = !isWorking && joinCode.isNotBlank(),
            )
        }

        HorizontalDivider(
            color = MaterialTheme.colorScheme.outlineVariant,
            modifier = Modifier.padding(vertical = MonevSpacing.Md),
        )

        Text(text = stringResource(R.string.friends_create_title), style = MaterialTheme.typography.titleSmall)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = MonevSpacing.Sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(MonevSpacing.Sm),
        ) {
            OutlinedTextField(
                value = groupName,
                onValueChange = { groupName = it.take(32) },
                label = { Text(stringResource(R.string.friends_create_label)) },
                placeholder = { Text(stringResource(R.string.friends_create_placeholder)) },
                singleLine = true,
                enabled = canCreateMore && !isWorking,
                colors = friendsFieldColors(),
                modifier = Modifier.weight(1f),
            )
            ChunkyButton(
                text = stringResource(R.string.friends_create_action),
                onClick = {
                    onCreateGroup(groupName)
                    groupName = ""
                },
                enabled = canCreateMore && !isWorking && groupName.isNotBlank(),
                style = ChunkyButtonStyle.Tonal,
            )
        }
        if (!canCreateMore) {
            Text(
                text = stringResource(R.string.friends_create_limit_reached, ownedCount, maxOwnedGroups),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = MonevSpacing.Xs),
            )
        }
    }
}

@Composable
private fun GroupCard(
    group: BuddyGroup,
    selfHandle: String,
    now: ZonedDateTime,
    isWorkDay: Boolean,
    notifyEnabled: Boolean,
    isWorking: Boolean,
    onToggleNotify: (Boolean) -> Unit,
    onShareCode: () -> Unit,
    onCopyCode: () -> Unit,
    onRequestRotateCode: () -> Unit,
    onRequestLeave: () -> Unit,
    onNudge: (GroupMember) -> Unit,
) {
    val isOwner = group.ownerHandle == selfHandle
    MonevCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(MonevSpacing.Xs)) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(MonevSpacing.Sm),
                    verticalArrangement = Arrangement.spacedBy(MonevSpacing.Xs),
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(text = group.name, style = MaterialTheme.typography.titleMedium)
                    if (isOwner) {
                        StatusChip(text = stringResource(R.string.friends_group_owner), tone = MonevTone.Info)
                    }
                    StatusChip(
                        text = stringResource(R.string.friends_group_seats, group.members.size, group.seatLimit),
                        tone = MonevTone.Neutral,
                    )
                }
            }
        }

        Surface(
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = MonevSpacing.Md),
        ) {
            Column(modifier = Modifier.padding(MonevSpacing.Md), verticalArrangement = Arrangement.spacedBy(MonevSpacing.Sm)) {
                Text(
                    text = stringResource(R.string.friends_group_code_label),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = BuddyGroupCode.format(group.groupId),
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.ExtraBold, letterSpacing = 1.sp),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(MonevSpacing.Sm),
                    verticalArrangement = Arrangement.spacedBy(MonevSpacing.Xs),
                ) {
                    ChunkyButton(
                        text = stringResource(R.string.friends_group_share),
                        onClick = onShareCode,
                        enabled = !isWorking,
                    )
                    ChunkyButton(
                        text = stringResource(R.string.friends_group_copy),
                        onClick = onCopyCode,
                        style = ChunkyButtonStyle.Outline,
                        enabled = !isWorking,
                    )
                    if (isOwner) {
                        ChunkyButton(
                            text = stringResource(R.string.friends_group_rotate),
                            onClick = onRequestRotateCode,
                            style = ChunkyButtonStyle.Tonal,
                            enabled = !isWorking,
                        )
                    }
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = MonevSpacing.Md)
                .heightIn(min = MonevSpacing.TouchTarget)
                .toggleable(value = notifyEnabled, role = Role.Switch, onValueChange = onToggleNotify),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(MonevSpacing.Md),
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(MonevSpacing.Xs)) {
                Text(text = stringResource(R.string.friends_group_notify_title), style = MaterialTheme.typography.titleSmall)
                Text(
                    text = stringResource(R.string.friends_group_notify_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = notifyEnabled,
                onCheckedChange = null,
                colors = SwitchDefaults.colors(
                    checkedTrackColor = MaterialTheme.colorScheme.primary,
                    checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                    checkedBorderColor = MaterialTheme.colorScheme.primary,
                ),
            )
        }

        group.members.forEach { member ->
            HorizontalDivider(
                color = MaterialTheme.colorScheme.outlineVariant,
                modifier = Modifier.padding(vertical = MonevSpacing.Sm),
            )
            GroupMemberRow(
                member = member,
                isSelf = member.handle == selfHandle,
                now = now,
                canNudge = BuddyStatusLogic.shouldNudge(
                    member = member,
                    now = now,
                    isWorkDay = isWorkDay,
                    selfHandle = selfHandle,
                ),
                onNudge = { onNudge(member) },
            )
        }

        HorizontalDivider(
            color = MaterialTheme.colorScheme.outlineVariant,
            modifier = Modifier.padding(top = MonevSpacing.Sm),
        )
        TextButton(
            onClick = onRequestLeave,
            enabled = !isWorking,
            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
            modifier = Modifier.heightIn(min = MonevSpacing.TouchTarget),
        ) {
            Text(
                stringResource(
                    if (isOwner) R.string.friends_group_delete_owner else R.string.friends_group_leave,
                ),
            )
        }
    }
}

@Composable
private fun GroupMemberRow(
    member: GroupMember,
    isSelf: Boolean,
    now: ZonedDateTime,
    canNudge: Boolean,
    onNudge: () -> Unit,
) {
    val status = BuddyStatusLogic.effectiveStatus(member, now.toLocalDate())
    val look = statusLook(status)
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MonevSpacing.Md),
    ) {
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier.size(44.dp),
        ) {
            MascotView(
                themeId = member.themeId,
                state = memberMascotState(status),
                size = 40.dp,
                animate = false,
                contentDescription = null,
                modifier = Modifier.padding(2.dp),
            )
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(MonevSpacing.Xs)) {
            Text(
                text = if (isSelf) stringResource(R.string.friends_member_self_tag, member.nickname) else member.nickname,
                style = MaterialTheme.typography.titleSmall,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(MonevSpacing.Sm),
                verticalArrangement = Arrangement.spacedBy(MonevSpacing.Xs),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                StatusChip(text = stringResource(look.label), tone = look.tone)
                if (member.streak > 0 && status == FriendStatus.FILLED) {
                    Text(
                        text = stringResource(R.string.friends_streak, member.streak),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            member.updatedAtIso?.let { iso ->
                Text(
                    text = stringResource(R.string.friends_updated, relativeTimeText(iso, now)),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (canNudge) {
            ChunkyButton(
                text = stringResource(R.string.friends_nudge),
                onClick = onNudge,
                style = ChunkyButtonStyle.Tonal,
            )
        }
    }
}

private fun memberMascotState(status: FriendStatus): WidgetMascotState = when (status) {
    FriendStatus.FILLED -> WidgetMascotState.HAPPY_GREEN
    FriendStatus.NOT_FILLED -> WidgetMascotState.ALERT_RED
    FriendStatus.REVISION -> WidgetMascotState.FIX_REVISION
    FriendStatus.HOLIDAY,
    FriendStatus.UNKNOWN,
    -> WidgetMascotState.CHILL_HOLIDAY
}

@Composable
private fun FriendsEmptyState(themeId: String, animate: Boolean) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = MonevSpacing.Md),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        MascotView(themeId = themeId, state = WidgetMascotState.CHILL_HOLIDAY, size = 96.dp, animate = animate)
        Text(
            text = stringResource(R.string.friends_empty_title),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = MonevSpacing.Md),
        )
        Text(
            text = stringResource(R.string.friends_empty_message),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = MonevSpacing.Xs),
        )
    }
}

private data class FriendStatusLook(val tone: MonevTone, @param:StringRes val label: Int)

private fun statusLook(status: FriendStatus): FriendStatusLook = when (status) {
    FriendStatus.FILLED -> FriendStatusLook(MonevTone.Success, R.string.friends_status_filled)
    FriendStatus.NOT_FILLED -> FriendStatusLook(MonevTone.Alert, R.string.friends_status_not_filled)
    FriendStatus.HOLIDAY -> FriendStatusLook(MonevTone.Info, R.string.friends_status_holiday)
    FriendStatus.REVISION -> FriendStatusLook(MonevTone.Warning, R.string.friends_status_revision)
    FriendStatus.UNKNOWN -> FriendStatusLook(MonevTone.Neutral, R.string.friends_status_unknown)
}

@Composable
private fun LeaveSection(enabled: Boolean, onLeave: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = MonevSpacing.Sm),
        verticalArrangement = Arrangement.spacedBy(MonevSpacing.Xs),
    ) {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        TextButton(
            onClick = onLeave,
            enabled = enabled,
            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
            contentPadding = PaddingValues(vertical = MonevSpacing.Sm),
            modifier = Modifier.heightIn(min = MonevSpacing.TouchTarget),
        ) {
            Text(stringResource(R.string.friends_leave_action))
        }
    }
}

@Composable
private fun FriendsScrollContainer(
    enablePullToRefresh: Boolean,
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    if (enablePullToRefresh) {
        PullToRefreshBox(
            isRefreshing = isRefreshing,
            onRefresh = onRefresh,
            modifier = modifier,
        ) {
            content()
        }
    } else {
        Box(modifier = modifier) {
            content()
        }
    }
}

@Composable
private fun relativeTimeText(iso: String, now: ZonedDateTime): String {
    val then = runCatching { Instant.parse(iso) }.getOrNull() ?: return stringResource(R.string.friends_time_unknown)
    val minutes = Duration.between(then, now.toInstant()).toMinutes()
    return when {
        minutes < 1 -> stringResource(R.string.friends_time_now)
        minutes < 60 -> stringResource(R.string.friends_time_minutes, minutes)
        minutes < 24 * 60 -> stringResource(R.string.friends_time_hours, minutes / 60)
        else -> stringResource(R.string.friends_time_days, minutes / (24 * 60))
    }
}

private fun shareGroupInvite(context: Context, group: BuddyGroup) {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, BuddyStatusLogic.groupInviteText(group))
    }
    val chooser = Intent.createChooser(send, context.getString(R.string.friends_group_chooser))
    context.startActivity(chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

private fun copyGroupCode(context: Context, group: BuddyGroup) {
    val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return
    val label = context.getString(R.string.friends_group_clip_label)
    clipboard.setPrimaryClip(ClipData.newPlainText(label, BuddyGroupCode.format(group.groupId)))
}

private fun nudgeViaWhatsApp(context: Context, member: GroupMember) {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, BuddyStatusLogic.nudgeText(member))
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    try {
        context.startActivity(Intent(send).setPackage(WHATSAPP_PACKAGE))
    } catch (_: ActivityNotFoundException) {
        val chooser = Intent.createChooser(send, context.getString(R.string.friends_nudge_chooser))
        context.startActivity(chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
