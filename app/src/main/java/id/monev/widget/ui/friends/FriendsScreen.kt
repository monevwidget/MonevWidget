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
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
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
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import id.monev.widget.R
import id.monev.widget.domain.repository.BuddyProfile
import id.monev.widget.domain.repository.Friend
import id.monev.widget.domain.repository.FriendRequest
import id.monev.widget.domain.repository.FriendStatus
import id.monev.widget.domain.repository.ThemeCatalog
import id.monev.widget.domain.usecase.BuddyInvite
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

/** Everything the Tracking Teman screen can do, so the stateless content renders without a view model. */
internal data class FriendsActions(
    val onNavigateBack: () -> Unit = {},
    val onRefresh: () -> Unit = {},
    val onEnable: (String) -> Unit = {},
    val onAddFriend: (String) -> Unit = {},
    val onRespond: (fromHandle: String, accept: Boolean) -> Unit = { _, _ -> },
    val onUnlink: (String) -> Unit = {},
    val onDisable: () -> Unit = {},
    val onShareCode: (BuddyProfile) -> Unit = {},
    val onCopyCode: (BuddyProfile) -> Unit = {},
    val onNudge: (Friend) -> Unit = {},
)

/** Opt-in friend tracking: who has filled today's report, with a one-tap WhatsApp nudge. */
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
            onRefresh = viewModel::refresh,
            onEnable = viewModel::enable,
            onAddFriend = viewModel::addFriend,
            onRespond = viewModel::respond,
            onUnlink = viewModel::unlink,
            onDisable = viewModel::disable,
            onShareCode = { profile -> shareInvite(context, profile) },
            onCopyCode = { profile ->
                copyInviteCode(context, profile)
                // Android 13 and newer confirm a copy on their own; older versions stay silent.
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                    scope.launch { snackbarHostState.showSnackbar(context.getString(R.string.friends_invite_copied)) }
                }
            },
            onNudge = { friend -> nudgeViaWhatsApp(context, friend) },
        ),
        modifier = modifier,
    )
}

/**
 * The Tracking Teman screen without a view model, so previews and screenshot tests can render any state.
 * [now] is read once per composition, exactly like before; tests pass a fixed time.
 */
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
    var confirmUnlink by remember { mutableStateOf<Friend?>(null) }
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
                        IconButton(onClick = actions.onRefresh, enabled = !uiState.isWorking) {
                            if (uiState.isWorking) {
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
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(horizontal = MonevSpacing.Lg, vertical = MonevSpacing.Md),
            verticalArrangement = Arrangement.spacedBy(MonevSpacing.Md),
        ) {
            if (profile == null) {
                item(key = "consent_hero") { ConsentHero(themeId = themeId, animate = animate) }
                item(key = "consent_form") {
                    ConsentCard(isWorking = uiState.isWorking, onEnable = actions.onEnable)
                }
            } else {
                item(key = "my_code") {
                    InviteCodeCard(
                        profile = profile,
                        friendCount = uiState.buddy.friends.size,
                        onShare = { actions.onShareCode(profile) },
                        onCopy = { actions.onCopyCode(profile) },
                    )
                }
                if (uiState.buddy.pending.isNotEmpty()) {
                    item(key = "pending_title") {
                        SectionHeader(title = stringResource(R.string.friends_section_pending))
                    }
                    items(uiState.buddy.pending, key = { "pending_${it.fromHandle}" }) { request ->
                        PendingRequestCard(
                            request = request,
                            enabled = !uiState.isWorking,
                            onAccept = { actions.onRespond(request.fromHandle, true) },
                            onDecline = { actions.onRespond(request.fromHandle, false) },
                        )
                    }
                }
                item(key = "friends_title") {
                    SectionHeader(title = stringResource(R.string.friends_section_friends))
                }
                if (uiState.buddy.friends.isEmpty()) {
                    item(key = "friends_empty") { FriendsEmptyState(themeId = themeId, animate = animate) }
                }
                items(uiState.buddy.friends, key = { "friend_${it.handle}" }) { friend ->
                    FriendCard(
                        friend = friend,
                        now = now,
                        canNudge = BuddyStatusLogic.shouldNudge(friend, now, uiState.isWorkDay),
                        onNudge = { actions.onNudge(friend) },
                        onRemove = { confirmUnlink = friend },
                    )
                }
                item(key = "add_title") {
                    SectionHeader(title = stringResource(R.string.friends_section_add))
                }
                item(key = "add") {
                    AddFriendCard(isWorking = uiState.isWorking, onAdd = actions.onAddFriend)
                }
                item(key = "leave") {
                    LeaveSection(enabled = !uiState.isWorking, onLeave = { confirmDisable = true })
                }
            }
        }
    }

    confirmUnlink?.let { friend ->
        AlertDialog(
            onDismissRequest = { confirmUnlink = null },
            containerColor = MaterialTheme.colorScheme.surface,
            shape = MaterialTheme.shapes.large,
            title = { Text(stringResource(R.string.friends_unlink_title, friend.nickname)) },
            text = { Text(stringResource(R.string.friends_unlink_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        actions.onUnlink(friend.handle)
                        confirmUnlink = null
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) { Text(stringResource(R.string.friends_unlink_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmUnlink = null }) { Text(stringResource(R.string.friends_cancel)) }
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
                        actions.onDisable()
                        confirmDisable = false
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

/** A tappable "Pelajari" row that reveals detail below it. Kept private here until a shared expander exists. */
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

/** The cat and one sentence about what Tracking Teman is. The data details sit behind "Pelajari" in the card below. */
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
        // What is shared is the heart of the consent, so it is always visible; only the housekeeping detail folds away.
        Text(
            text = stringResource(R.string.friends_consent_sent),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = stringResource(R.string.friends_consent_never),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = MonevSpacing.Xs),
        )
        FriendsLearnMore(expanded = expanded, onToggle = { expanded = !expanded }) {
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
            supportingText = { Text(stringResource(R.string.friends_nickname_hint)) },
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

/** The one thing a friend needs from you: a big readable code, with copy and share right under it. */
@Composable
private fun InviteCodeCard(profile: BuddyProfile, friendCount: Int, onShare: () -> Unit, onCopy: () -> Unit) {
    val onContainer = MaterialTheme.colorScheme.onPrimaryContainer
    MonevCard(
        modifier = Modifier.fillMaxWidth(),
        containerColor = MaterialTheme.colorScheme.primaryContainer,
        border = null,
    ) {
        Text(
            text = stringResource(R.string.friends_invite_label),
            style = MaterialTheme.typography.labelLarge,
            color = onContainer,
        )
        Text(
            text = BuddyInvite.format(profile.handle),
            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.ExtraBold, letterSpacing = 1.sp),
            color = onContainer,
            modifier = Modifier.padding(top = MonevSpacing.Xs),
        )
        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = MonevSpacing.Sm),
            horizontalArrangement = Arrangement.spacedBy(MonevSpacing.Sm),
            verticalArrangement = Arrangement.spacedBy(MonevSpacing.Xs),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.friends_count, friendCount, profile.friendLimit),
                style = MaterialTheme.typography.titleSmall,
                color = onContainer,
            )
            if (profile.supporter) {
                StatusChip(text = stringResource(R.string.friends_supporter), tone = MonevTone.Info)
            }
        }
        Text(
            text = stringResource(R.string.friends_invite_as, profile.nickname),
            style = MaterialTheme.typography.bodySmall,
            color = onContainer,
            modifier = Modifier.padding(top = MonevSpacing.Sm),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
                .padding(top = MonevSpacing.Lg),
            horizontalArrangement = Arrangement.spacedBy(MonevSpacing.Md),
        ) {
            ChunkyButton(
                text = stringResource(R.string.friends_invite_share),
                onClick = onShare,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
            )
            ChunkyButton(
                text = stringResource(R.string.friends_invite_copy),
                onClick = onCopy,
                style = ChunkyButtonStyle.Outline,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
            )
        }
    }
}

@Composable
private fun AddFriendCard(isWorking: Boolean, onAdd: (String) -> Unit) {
    var code by rememberSaveable { mutableStateOf("") }
    MonevCard(modifier = Modifier.fillMaxWidth()) {
        OutlinedTextField(
            value = code,
            onValueChange = { code = it.take(16) },
            label = { Text(stringResource(R.string.friends_add_label)) },
            placeholder = { Text(stringResource(R.string.friends_add_placeholder)) },
            singleLine = true,
            colors = friendsFieldColors(),
            modifier = Modifier.fillMaxWidth(),
        )
        ChunkyButton(
            text = stringResource(R.string.friends_add_action),
            onClick = {
                onAdd(code)
                code = ""
            },
            enabled = !isWorking && code.isNotBlank(),
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = MonevSpacing.Md),
        )
    }
}

/** An incoming request: who it is, and two equal buttons that cannot be mixed up. */
@Composable
private fun PendingRequestCard(request: FriendRequest, enabled: Boolean, onAccept: () -> Unit, onDecline: () -> Unit) {
    MonevCard(modifier = Modifier.fillMaxWidth()) {
        Text(text = request.nickname, style = MaterialTheme.typography.titleSmall)
        Text(
            text = stringResource(R.string.friends_pending_message),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
                .padding(top = MonevSpacing.Md),
            horizontalArrangement = Arrangement.spacedBy(MonevSpacing.Md),
        ) {
            ChunkyButton(
                text = stringResource(R.string.friends_accept),
                onClick = onAccept,
                enabled = enabled,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
            )
            ChunkyButton(
                text = stringResource(R.string.friends_decline),
                onClick = onDecline,
                style = ChunkyButtonStyle.Outline,
                enabled = enabled,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
            )
        }
    }
}

/** Nothing to compare yet: the cat says so and points at the two ways to add someone. */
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

/** One friend: name, today's status as a chip, when it was last updated, and the nudge when it makes sense. */
@Composable
private fun FriendCard(
    friend: Friend,
    now: ZonedDateTime,
    canNudge: Boolean,
    onNudge: () -> Unit,
    onRemove: () -> Unit,
) {
    val status = BuddyStatusLogic.effectiveStatus(friend, now.toLocalDate())
    val look = statusLook(status)
    MonevCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(MonevSpacing.Md),
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier
                    .size(40.dp)
                    .clearAndSetSemantics {},
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = friend.nickname.take(1).uppercase(),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(MonevSpacing.Xs)) {
                Text(text = friend.nickname, style = MaterialTheme.typography.titleSmall)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(MonevSpacing.Sm),
                    verticalArrangement = Arrangement.spacedBy(MonevSpacing.Xs),
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    StatusChip(text = stringResource(look.label), tone = look.tone)
                    if (friend.streak > 0 && status == FriendStatus.FILLED) {
                        Text(
                            text = stringResource(R.string.friends_streak, friend.streak),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                friend.updatedAtIso?.let { iso ->
                    Text(
                        text = stringResource(R.string.friends_updated, relativeTimeText(iso, now)),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            IconButton(onClick = onRemove) {
                Icon(
                    imageVector = Icons.Filled.Delete,
                    contentDescription = stringResource(R.string.friends_remove_description, friend.nickname),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (canNudge) {
            ChunkyButton(
                text = stringResource(R.string.friends_nudge),
                onClick = onNudge,
                style = ChunkyButtonStyle.Tonal,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = MonevSpacing.Md),
            )
        }
    }
}

/** The destructive exit, kept apart from the rest and in the error colour. It still asks before it does anything. */
@Composable
private fun LeaveSection(enabled: Boolean, onLeave: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = MonevSpacing.Sm),
        verticalArrangement = Arrangement.spacedBy(MonevSpacing.Xs),
    ) {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Text(
            text = stringResource(R.string.friends_leave_message),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = MonevSpacing.Sm),
        )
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

private fun shareInvite(context: Context, profile: BuddyProfile) {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, BuddyStatusLogic.inviteText(profile))
    }
    val chooser = Intent.createChooser(send, context.getString(R.string.friends_invite_chooser))
    context.startActivity(chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

private fun copyInviteCode(context: Context, profile: BuddyProfile) {
    val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return
    val label = context.getString(R.string.friends_invite_clip_label)
    clipboard.setPrimaryClip(ClipData.newPlainText(label, BuddyInvite.format(profile.handle)))
}

/** One tap: opens WhatsApp with the message ready (the user picks the chat), or any share target if WhatsApp is absent. */
private fun nudgeViaWhatsApp(context: Context, friend: Friend) {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, BuddyStatusLogic.nudgeText(friend))
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    try {
        context.startActivity(Intent(send).setPackage(WHATSAPP_PACKAGE))
    } catch (_: ActivityNotFoundException) {
        val chooser = Intent.createChooser(send, context.getString(R.string.friends_nudge_chooser))
        context.startActivity(chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
