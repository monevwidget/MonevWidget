package id.monev.widget.ui.dashboard

import id.monev.widget.ui.shot

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import id.monev.widget.domain.model.DayStatus
import id.monev.widget.domain.usecase.ReadinessReport
import id.monev.widget.ui.theme.MonevTheme
import org.junit.Rule
import org.junit.rules.TestName
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val SHOT_PREFIX = "id.monev.widget.ui.dashboard.DashboardScreenshotTest."

/** The redesigned dashboard in each attendance state and in both themes. Animations are off for determinism. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h1400dp-xxhdpi")
class DashboardShotDump {
    @get:Rule
    val composeRule = createComposeRule()
    @get:Rule val testName = TestName()

    @Test
    fun checkedInLight() = capture(DashboardBannerKind.CHECKED_IN, darkTheme = false)

    @Test
    fun absentLight() = capture(DashboardBannerKind.ABSENT_OR_NOT_FILLED, darkTheme = false)

    @Test
    fun revisionLight() = capture(DashboardBannerKind.NEEDS_REVISION, darkTheme = false)

    @Test
    fun holidayLight() = capture(DashboardBannerKind.HOLIDAY, darkTheme = false)

    @Test
    fun sessionExpiredLight() = capture(DashboardBannerKind.SESSION_EXPIRED, darkTheme = false)

    @Test
    fun checkedInDark() = capture(DashboardBannerKind.CHECKED_IN, darkTheme = true)

    @Test
    fun absentDark() = capture(DashboardBannerKind.ABSENT_OR_NOT_FILLED, darkTheme = true)

    /** Large system font: text must wrap and stay readable, never clip or overlap. */
    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h2200dp-xxhdpi", fontScale = 1.5f)
    fun absentLargeFont() = capture(DashboardBannerKind.ABSENT_OR_NOT_FILLED, darkTheme = false)

    @Test
    fun loadingLight() {
        composeRule.setContent {
            MonevTheme(darkTheme = false) {
                Content(DashboardUiState(isLoading = true), ReadinessReport())
            }
        }
        composeRule.onRoot().shot(SHOT_PREFIX + testName.methodName)
    }

    private fun capture(kind: DashboardBannerKind, darkTheme: Boolean) {
        val snapshot = when (kind) {
            DashboardBannerKind.CHECKED_IN -> DashboardFixtures.snapshot(DayStatus.APPROVED)
            DashboardBannerKind.ABSENT_OR_NOT_FILLED -> DashboardFixtures.snapshot(DayStatus.NOT_FILLED, fromCache = true)
            DashboardBannerKind.NEEDS_REVISION -> DashboardFixtures.snapshot(DayStatus.NEEDS_REVISION, checkedIn = true)
            DashboardBannerKind.HOLIDAY -> DashboardFixtures.snapshot(DayStatus.HOLIDAY, holiday = true)
            DashboardBannerKind.SESSION_EXPIRED -> DashboardFixtures.snapshot(DayStatus.NOT_FILLED, expired = true)
        }
        val state = DashboardUiState(isLoading = false, snapshot = snapshot, sessionExpired = kind == DashboardBannerKind.SESSION_EXPIRED)
        val readiness = if (kind == DashboardBannerKind.ABSENT_OR_NOT_FILLED) DashboardFixtures.readinessOpen else DashboardFixtures.readinessDone
        composeRule.setContent { MonevTheme(darkTheme = darkTheme) { Content(state, readiness) } }
        composeRule.onRoot().shot(SHOT_PREFIX + testName.methodName)
    }

    @Composable
    private fun Content(state: DashboardUiState, readiness: ReadinessReport) {
        DashboardContent(
            uiState = state,
            readiness = readiness,
            snackbarHostState = remember { SnackbarHostState() },
            onRefresh = {},
            onDismissError = {},
            onOpenPortal = {},
            onReloginRequired = {},
            onPinWidget = {},
            onNavigateToThemes = {},
            onNavigateToFriends = {},
            onNavigateToAutoSubmit = {},
            onNavigateToAbout = {},
            onNavigateToSetup = {},
            animate = false,
        )
    }
}
