@file:OptIn(ExperimentalLayoutApi::class)

package id.monev.widget.ui.themes

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import id.monev.widget.BuildConfig
import id.monev.widget.R
import id.monev.widget.domain.model.ThemePack
import id.monev.widget.domain.model.ThemeTier
import id.monev.widget.domain.repository.SUPPORTER_FRIEND_LIMIT
import id.monev.widget.domain.repository.ThemeCatalog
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
import java.text.NumberFormat
import java.util.Locale

/** "Rp10.000": the one price format used by the store and the payment sheet. */
internal fun formatRupiah(amount: Int): String =
    "Rp" + NumberFormat.getNumberInstance(Locale.forLanguageTag("id-ID")).format(amount)

/** The cat shown on tiles and rows: the happy pose is the friendliest face of every theme. */
private val StorePose = WidgetMascotState.HAPPY_GREEN

/** All five expressions, in the order a buyer sees them in the preview. */
private val PreviewPoses = listOf(
    WidgetMascotState.HAPPY_GREEN,
    WidgetMascotState.ALERT_RED,
    WidgetMascotState.CHILL_HOLIDAY,
    WidgetMascotState.FIX_REVISION,
    WidgetMascotState.EXPIRED_GRAY,
)

/** Mascot theme store: one bundle that unlocks every theme, previews of each one, and the list to pick from. */
@Composable
fun ThemeStoreScreen(
    viewModel: ThemeStoreViewModel,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var previewTheme by remember { mutableStateOf<ThemePack?>(null) }

    LaunchedEffect(uiState.userMessage) {
        val message = uiState.userMessage
        if (!message.isNullOrBlank()) {
            snackbarHostState.showSnackbar(message)
            viewModel.clearUserMessage()
        }
    }

    ThemeStoreContent(
        uiState = uiState,
        snackbarHostState = snackbarHostState,
        onNavigateBack = onNavigateBack,
        onPreviewTheme = { previewTheme = it },
        onOpenDonation = viewModel::openDonationSheet,
        onSelectTheme = viewModel::selectTheme,
        modifier = modifier,
    )

    previewTheme?.let { pack ->
        ThemePreviewDialog(
            pack = pack,
            onDismiss = { previewTheme = null },
            onOpenDonation = {
                previewTheme = null
                viewModel.openDonationSheet()
            },
        )
    }

    uiState.donationSheet?.let { sheetState ->
        DonationQrSheet(
            sheetState = sheetState,
            isPublicKeyConfigured = uiState.isPublicKeyConfigured,
            onRetryCreateOrder = viewModel::startDonation,
            onCheckStatusNow = viewModel::checkDonationStatusNow,
            onDismiss = viewModel::dismissDonationSheet,
        )
    }
}

/** The store without a view model, so screenshot tests can render any state. [buddyEnabled] is a parameter so tests can show the release build, which ships Tracking Teman. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ThemeStoreContent(
    uiState: ThemeStoreUiState,
    snackbarHostState: SnackbarHostState,
    onNavigateBack: () -> Unit,
    onPreviewTheme: (ThemePack) -> Unit,
    onOpenDonation: () -> Unit,
    onSelectTheme: (String) -> Unit,
    modifier: Modifier = Modifier,
    buddyEnabled: Boolean = BuildConfig.BUDDY_ENABLED,
) {
    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                title = {
                    Text(
                        text = stringResource(R.string.store_title),
                        style = MaterialTheme.typography.titleLarge,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.store_back),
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
            if (!uiState.isPublicKeyConfigured) {
                item(key = "key_warning") { PaymentOffBanner() }
            }

            if (uiState.isSupporter) {
                item(key = "supporter_thanks") {
                    SupporterThanksCard(themeId = uiState.activeThemeId, buddyEnabled = buddyEnabled)
                }
            } else {
                item(key = "bundle") {
                    BundleCard(
                        themes = uiState.bundleThemes,
                        buddyEnabled = buddyEnabled,
                        onPreview = onPreviewTheme,
                        onOpenDonation = onOpenDonation,
                    )
                }
            }

            item(key = "themes_header") {
                SectionHeader(title = stringResource(R.string.store_section_themes))
            }
            items(uiState.visibleThemes, key = { it.id }) { pack ->
                ThemeRowCard(
                    pack = pack,
                    isActive = pack.id == uiState.activeThemeId,
                    isSelecting = uiState.isSelectingTheme,
                    onSelectTheme = { onSelectTheme(pack.id) },
                    onUnlockTheme = onOpenDonation,
                )
            }
        }
    }
}

/** A calm notice for builds without the licence key: nothing is broken for the user, payment is just off. */
@Composable
private fun PaymentOffBanner() {
    val tone = MonevTone.Info.colors()
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.small,
        color = tone.container,
    ) {
        Row(
            modifier = Modifier.padding(MonevSpacing.Md),
            horizontalArrangement = Arrangement.spacedBy(MonevSpacing.Md),
        ) {
            Icon(
                imageVector = Icons.Filled.Info,
                contentDescription = null,
                tint = tone.content,
                modifier = Modifier.size(20.dp),
            )
            Column(verticalArrangement = Arrangement.spacedBy(MonevSpacing.Xs)) {
                Text(
                    text = stringResource(R.string.store_nokey_title),
                    style = MaterialTheme.typography.labelLarge,
                    color = tone.content,
                )
                Text(
                    text = stringResource(R.string.store_nokey_message),
                    style = MaterialTheme.typography.bodySmall,
                    color = tone.content,
                )
            }
        }
    }
}

/** One card for the whole paid set: previews of every theme, one price, one button, and everything the price buys. */
@Composable
private fun BundleCard(
    themes: List<ThemePack>,
    buddyEnabled: Boolean,
    onPreview: (ThemePack) -> Unit,
    onOpenDonation: () -> Unit,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val price = formatRupiah(ThemeCatalog.SUPPORTER_TIER.priceIdr)
    val ink = MaterialTheme.colorScheme.onPrimaryContainer

    MonevCard(
        modifier = Modifier.fillMaxWidth(),
        containerColor = MaterialTheme.colorScheme.primaryContainer,
        border = null,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(MonevSpacing.Sm),
        ) {
            Icon(
                imageVector = Icons.Filled.Favorite,
                contentDescription = null,
                tint = ink,
                modifier = Modifier.size(20.dp),
            )
            Text(
                text = stringResource(R.string.store_bundle_title),
                style = MaterialTheme.typography.titleMedium,
                color = ink,
                modifier = Modifier.semantics { heading() },
            )
        }
        Text(
            text = stringResource(R.string.store_bundle_summary, price, themes.size),
            style = MaterialTheme.typography.bodyMedium,
            color = ink,
            modifier = Modifier.padding(top = MonevSpacing.Xs),
        )
        // Tracking Teman is half of what a supporter pays for, so it is said where the price is, not only on its own screen.
        if (buddyEnabled) {
            Text(
                text = stringResource(R.string.store_bundle_friend_benefit, SUPPORTER_FRIEND_LIMIT),
                style = MaterialTheme.typography.bodyMedium,
                color = ink,
                modifier = Modifier.padding(top = MonevSpacing.Xs),
            )
        }

        Column(
            modifier = Modifier.padding(top = MonevSpacing.Md),
            verticalArrangement = Arrangement.spacedBy(MonevSpacing.Sm),
        ) {
            themes.chunked(2).forEach { pair ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Min),
                    horizontalArrangement = Arrangement.spacedBy(MonevSpacing.Sm),
                ) {
                    pair.forEach { pack ->
                        BundleTile(
                            pack = pack,
                            onClick = { onPreview(pack) },
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                        )
                    }
                    if (pair.size == 1) Spacer(modifier = Modifier.weight(1f))
                }
            }
        }

        ChunkyButton(
            text = stringResource(R.string.store_bundle_cta, price),
            onClick = onOpenDonation,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = MonevSpacing.Md),
        )

        TextButton(
            onClick = { expanded = !expanded },
            colors = ButtonDefaults.textButtonColors(contentColor = ink),
            // No side padding, so "Pelajari" lines up with the text above it; the touch target stays 48dp tall.
            contentPadding = PaddingValues(vertical = MonevSpacing.Sm),
            modifier = Modifier.padding(top = MonevSpacing.Xs),
        ) {
            Text(
                text = stringResource(if (expanded) R.string.store_learn_less else R.string.store_learn_more),
                style = MaterialTheme.typography.labelLarge,
            )
            Icon(
                imageVector = if (expanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                contentDescription = null,
                modifier = Modifier
                    .padding(start = MonevSpacing.Xs)
                    .size(18.dp),
            )
        }
        AnimatedVisibility(visible = expanded) {
            Text(
                text = stringResource(R.string.store_bundle_detail),
                style = MaterialTheme.typography.bodySmall,
                color = ink,
            )
        }
    }
}

/** A tappable preview of one locked theme: the cat, its name, and a lock with the word "Terkunci". */
@Composable
private fun BundleTile(
    pack: ThemePack,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(
                    onClickLabel = stringResource(R.string.store_tile_click_label),
                    role = Role.Button,
                    onClick = onClick,
                )
                .padding(MonevSpacing.Sm),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(MonevSpacing.Xs),
        ) {
            MascotView(themeId = pack.id, state = StorePose, size = 64.dp, animate = false)
            Text(
                text = pack.name,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
            )
            if (!pack.isUnlocked) {
                LockedLabel(textStyle = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

/** Lock icon plus the word, so "locked" never depends on colour. */
@Composable
private fun LockedLabel(textStyle: androidx.compose.ui.text.TextStyle) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MonevSpacing.Xs),
    ) {
        Icon(
            imageVector = Icons.Filled.Lock,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(14.dp),
        )
        Text(
            text = stringResource(R.string.store_tile_locked),
            style = textStyle,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Try-before-you-buy: the same cat in all five poses. It never opens the payment sheet by itself. */
@Composable
private fun ThemePreviewDialog(
    pack: ThemePack,
    onDismiss: () -> Unit,
    onOpenDonation: () -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        ThemePreviewContent(
            pack = pack,
            onOpenDonation = onOpenDonation,
            onDismiss = onDismiss,
            modifier = Modifier
                .padding(MonevSpacing.Xl)
                .widthIn(max = 480.dp)
                .fillMaxWidth(),
        )
    }
}

/**
 * The preview dialog's content: one large cat for the chosen pose and a strip of five small ones to choose from, so
 * every expression is visible before paying. Only the large cat moves, and only when [animate] is true.
 */
@Composable
internal fun ThemePreviewContent(
    pack: ThemePack,
    onOpenDonation: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    animate: Boolean = true,
    initialPose: WidgetMascotState = StorePose,
) {
    var selected by remember { mutableStateOf(initialPose) }
    val price = formatRupiah(ThemeCatalog.SUPPORTER_TIER.priceIdr)

    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .padding(MonevSpacing.Xl),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = pack.name,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                text = pack.description,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = MonevSpacing.Xs),
            )

            Box(
                modifier = Modifier
                    .padding(top = MonevSpacing.Lg)
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.medium)
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .padding(vertical = MonevSpacing.Lg),
                contentAlignment = Alignment.Center,
            ) {
                MascotView(
                    themeId = pack.id,
                    state = selected,
                    size = 160.dp,
                    animate = animate,
                )
            }
            Text(
                text = selected.poseLabel(),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = MonevSpacing.Md),
            )
            Text(
                text = selected.poseHint(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = MonevSpacing.Xs),
            )

            FlowRow(
                modifier = Modifier
                    .padding(top = MonevSpacing.Lg)
                    .fillMaxWidth()
                    .selectableGroup(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(MonevSpacing.Sm),
            ) {
                PreviewPoses.forEach { pose ->
                    PoseThumb(
                        themeId = pack.id,
                        pose = pose,
                        selected = pose == selected,
                        onClick = { selected = pose },
                    )
                }
            }
            Text(
                text = stringResource(R.string.store_preview_poses_label),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = MonevSpacing.Sm),
            )

            Text(
                text = stringResource(R.string.store_preview_included, price),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = MonevSpacing.Lg),
            )
            ChunkyButton(
                text = stringResource(R.string.store_bundle_cta, price),
                onClick = onOpenDonation,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = MonevSpacing.Md),
            )
            ChunkyButton(
                text = stringResource(R.string.store_preview_close),
                onClick = onDismiss,
                style = ChunkyButtonStyle.Outline,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = MonevSpacing.Sm),
            )
        }
    }
}

/** A 48dp tab for one pose. The selected one gets a heavier border and a filled face, and is announced as selected. */
@Composable
private fun PoseThumb(
    themeId: String,
    pose: WidgetMascotState,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val shape = MaterialTheme.shapes.small
    val border = if (selected) {
        BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
    } else {
        BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    }
    Box(
        modifier = Modifier
            .size(MonevSpacing.TouchTarget)
            .clip(shape)
            .background(if (selected) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.surface)
            .border(border, shape)
            .selectable(selected = selected, onClick = onClick, role = Role.Tab),
        contentAlignment = Alignment.Center,
    ) {
        MascotView(
            themeId = themeId,
            state = pose,
            size = 36.dp,
            animate = false,
            contentDescription = pose.poseLabel(),
        )
    }
}

@Composable
private fun WidgetMascotState.poseLabel(): String = stringResource(
    when (this) {
        WidgetMascotState.HAPPY_GREEN -> R.string.store_pose_happy
        WidgetMascotState.ALERT_RED -> R.string.store_pose_alert
        WidgetMascotState.CHILL_HOLIDAY -> R.string.store_pose_holiday
        WidgetMascotState.FIX_REVISION -> R.string.store_pose_revision
        WidgetMascotState.EXPIRED_GRAY -> R.string.store_pose_expired
    },
)

@Composable
private fun WidgetMascotState.poseHint(): String = stringResource(
    when (this) {
        WidgetMascotState.HAPPY_GREEN -> R.string.store_pose_happy_hint
        WidgetMascotState.ALERT_RED -> R.string.store_pose_alert_hint
        WidgetMascotState.CHILL_HOLIDAY -> R.string.store_pose_holiday_hint
        WidgetMascotState.FIX_REVISION -> R.string.store_pose_revision_hint
        WidgetMascotState.EXPIRED_GRAY -> R.string.store_pose_expired_hint
    },
)

/** Shown instead of the bundle once a licence is verified: a thank-you, not another sales card. */
@Composable
private fun SupporterThanksCard(themeId: String, buddyEnabled: Boolean) {
    val ink = MaterialTheme.colorScheme.onPrimaryContainer
    val message = if (buddyEnabled) {
        stringResource(R.string.store_thanks_message_friends, SUPPORTER_FRIEND_LIMIT)
    } else {
        stringResource(R.string.store_thanks_message)
    }
    MonevCard(
        modifier = Modifier.fillMaxWidth(),
        containerColor = MaterialTheme.colorScheme.primaryContainer,
        border = null,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(MonevSpacing.Md),
        ) {
            MascotView(themeId = themeId, state = StorePose, size = 64.dp, animate = false)
            Column(verticalArrangement = Arrangement.spacedBy(MonevSpacing.Xs)) {
                Text(
                    text = stringResource(R.string.store_thanks_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = ink,
                    modifier = Modifier.semantics { heading() },
                )
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = ink,
                )
            }
        }
    }
}

/** One theme in the list: its cat, what it is, and either "Dipakai", "Pakai" or the way to unlock it. */
@Composable
private fun ThemeRowCard(
    pack: ThemePack,
    isActive: Boolean,
    isSelecting: Boolean,
    onSelectTheme: () -> Unit,
    onUnlockTheme: () -> Unit,
) {
    val border = if (isActive) {
        BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
    } else {
        BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    }
    MonevCard(modifier = Modifier.fillMaxWidth(), border = border) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(MonevSpacing.Lg),
        ) {
            Box(
                modifier = Modifier
                    .size(80.dp)
                    .clip(MaterialTheme.shapes.small)
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center,
            ) {
                MascotView(themeId = pack.id, state = StorePose, size = 64.dp, animate = false)
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = pack.name,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = stringResource(
                        if (pack.tier == ThemeTier.FREE) R.string.store_row_tier_free else R.string.store_row_tier_supporter,
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = pack.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = MonevSpacing.Xs),
                )
                Box(modifier = Modifier.padding(top = MonevSpacing.Md)) {
                    when {
                        isActive -> StatusChip(
                            text = stringResource(R.string.store_row_active),
                            tone = MonevTone.Success,
                            icon = Icons.Filled.Check,
                        )

                        pack.isUnlocked -> ChunkyButton(
                            text = stringResource(R.string.store_row_use),
                            onClick = onSelectTheme,
                            style = ChunkyButtonStyle.Tonal,
                            enabled = !isSelecting,
                            contentDescription = stringResource(R.string.store_row_use_desc, pack.name),
                        )

                        else -> Column(verticalArrangement = Arrangement.spacedBy(MonevSpacing.Sm)) {
                            LockedLabel(textStyle = MaterialTheme.typography.labelMedium)
                            ChunkyButton(
                                text = stringResource(R.string.store_row_unlock),
                                onClick = onUnlockTheme,
                                icon = Icons.Filled.Lock,
                            )
                        }
                    }
                }
            }
        }
    }
}
