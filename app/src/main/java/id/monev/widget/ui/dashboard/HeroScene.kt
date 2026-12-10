package id.monev.widget.ui.dashboard

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import id.monev.widget.R
import id.monev.widget.domain.model.DashboardSnapshot
import id.monev.widget.domain.model.ThemePack
import id.monev.widget.ui.components.ChunkyButton
import id.monev.widget.ui.components.MascotView
import id.monev.widget.ui.components.MonevTone
import id.monev.widget.ui.components.colors
import id.monev.widget.ui.theme.MonevSpacing
import id.monev.widget.widget.WidgetMascotState

/** What the hero shows for one attendance state: which pose, which mood, which words, and which action (if any). */
internal data class HeroContent(
    val mascot: WidgetMascotState,
    val tone: MonevTone,
    @StringRes val titleRes: Int,
    @StringRes val messageRes: Int,
    @StringRes val actionRes: Int?,
)

internal fun heroContentFor(kind: DashboardBannerKind): HeroContent = when (kind) {
    DashboardBannerKind.CHECKED_IN -> HeroContent(
        WidgetMascotState.HAPPY_GREEN, MonevTone.Success,
        R.string.dash_hero_checked_in_title, R.string.dash_hero_checked_in_message, null,
    )
    DashboardBannerKind.ABSENT_OR_NOT_FILLED -> HeroContent(
        WidgetMascotState.ALERT_RED, MonevTone.Alert,
        R.string.dash_hero_absent_title, R.string.dash_hero_absent_message, R.string.dash_hero_action_portal,
    )
    DashboardBannerKind.NEEDS_REVISION -> HeroContent(
        WidgetMascotState.FIX_REVISION, MonevTone.Warning,
        R.string.dash_hero_revision_title, R.string.dash_hero_revision_message, R.string.dash_hero_action_portal,
    )
    DashboardBannerKind.HOLIDAY -> HeroContent(
        WidgetMascotState.CHILL_HOLIDAY, MonevTone.Info,
        R.string.dash_hero_holiday_title, R.string.dash_hero_holiday_message, null,
    )
    DashboardBannerKind.SESSION_EXPIRED -> HeroContent(
        WidgetMascotState.EXPIRED_GRAY, MonevTone.Neutral,
        R.string.dash_hero_expired_title, R.string.dash_hero_expired_message, R.string.dash_hero_action_relogin,
    )
}

/**
 * The first thing on the dashboard: the cat in the pose of today's state, the state in a few plain words, and the one
 * action that helps. Replaces the old card with a saturated banner and white text.
 */
@Composable
internal fun HeroScene(
    snapshot: DashboardSnapshot?,
    activeTheme: ThemePack,
    bannerKind: DashboardBannerKind,
    onReloginRequired: () -> Unit,
    onOpenPortal: () -> Unit,
    modifier: Modifier = Modifier,
    animate: Boolean = true,
) {
    val content = heroContentFor(bannerKind)
    val colors = content.tone.colors()
    val holidayName = snapshot?.today?.holidayName
    val title = if (bannerKind == DashboardBannerKind.HOLIDAY && !holidayName.isNullOrBlank()) {
        stringResource(R.string.dash_hero_holiday_named_title, holidayName)
    } else {
        stringResource(content.titleRes)
    }
    val company = snapshot?.profile?.companyName?.takeIf { it.isNotBlank() }
        ?: stringResource(R.string.dash_hero_default_company)
    val role = snapshot?.profile?.positionName?.takeIf { it.isNotBlank() }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = colors.container,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(MonevSpacing.Lg),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = listOfNotNull(company, role).joinToString(" · "),
                style = MaterialTheme.typography.labelLarge,
                color = colors.content,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            MascotView(
                themeId = activeTheme.id,
                state = content.mascot,
                size = 120.dp,
                animate = animate,
                modifier = Modifier.padding(vertical = MonevSpacing.Md),
            )
            Text(
                text = title,
                style = MaterialTheme.typography.headlineSmall,
                color = colors.content,
                textAlign = TextAlign.Center,
            )
            Text(
                text = stringResource(content.messageRes),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.content,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = MonevSpacing.Xs),
            )
            if (content.actionRes != null) {
                ChunkyButton(
                    text = stringResource(content.actionRes),
                    onClick = if (bannerKind == DashboardBannerKind.SESSION_EXPIRED) onReloginRequired else onOpenPortal,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = MonevSpacing.Lg),
                )
            }
        }
    }
}
