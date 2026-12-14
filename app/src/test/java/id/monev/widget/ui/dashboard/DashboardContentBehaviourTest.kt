package id.monev.widget.ui.dashboard

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.remember
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import id.monev.widget.domain.model.DayStatus
import id.monev.widget.ui.theme.MonevTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h1400dp-xxhdpi")
class DashboardContentBehaviourTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun pullToRefreshAndTopBarRefreshInvokeCallback() {
        var refreshCount = 0
        composeRule.setContent {
            MonevTheme(darkTheme = false) {
                DashboardContent(
                    uiState = DashboardUiState(
                        isLoading = false,
                        snapshot = DashboardFixtures.snapshot(DayStatus.NOT_FILLED),
                    ),
                    readiness = DashboardFixtures.readinessDone,
                    snackbarHostState = remember { SnackbarHostState() },
                    onRefresh = { refreshCount++ },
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

        composeRule.onNode(hasScrollAction()).performTouchInput { swipeDown() }
        composeRule.waitForIdle()
        assertEquals(1, refreshCount)

        composeRule.onNodeWithContentDescription("Sinkronkan data").performClick()
        composeRule.waitForIdle()
        assertEquals(2, refreshCount)
    }
}
