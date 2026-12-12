package id.monev.widget.ui.update

import id.monev.widget.ui.shot

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.background
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import id.monev.widget.domain.update.AppRelease
import id.monev.widget.domain.update.UpdateFailure
import id.monev.widget.domain.update.UpdateState
import id.monev.widget.ui.theme.MonevTheme
import java.io.File
import org.junit.Rule
import org.junit.rules.TestName
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val SHOT_PREFIX = "id.monev.widget.ui.update.UpdateScreenshotTest."

/** Every state of the About update card stacked in one image, plus the dashboard card, in both themes. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h2500dp-xxhdpi")
class UpdateShotDump {
    @get:Rule
    val composeRule = createComposeRule()
    @get:Rule val testName = TestName()

    private val release = AppRelease(
        tag = "v1.1.0",
        versionName = "1.1.0",
        notes = "## What's Changed\n* feat(update): cek pembaruan dan unduh dari dalam aplikasi\n* feat(mascot): ekor dan kepala kucing bergerak sendiri\n**Full Changelog**: https://github.com/a/b/compare/v1.0.3...v1.1.0",
        pageUrl = "https://github.com/monevwidget/MonevWidget/releases/tag/v1.1.0",
        apkName = "MonevWidget-1.1.0.apk",
        apkUrl = "https://github.com/monevwidget/MonevWidget/releases/download/v1.1.0/MonevWidget-1.1.0.apk",
        apkSizeBytes = 4_100_000,
        apkSha256 = null,
    )

    @Test
    fun cardStatesLight() = capture(darkTheme = false)

    @Test
    fun cardStatesDark() = capture(darkTheme = true)

    private fun capture(darkTheme: Boolean) {
        composeRule.setContent { MonevTheme(darkTheme = darkTheme) { Content() } }
        composeRule.onRoot().shot(SHOT_PREFIX + testName.methodName)
    }

    @Composable
    private fun Content() {
        Column(
            modifier = Modifier
                .background(MaterialTheme.colorScheme.background)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            UpdateBanner(UpdateBannerUi(release, ready = false), onOpen = {}, onDismiss = {})
            Card(UpdateState.Idle)
            Card(UpdateState.UpToDate)
            Card(UpdateState.Available(release))
            Card(UpdateState.Downloading(release, 1_640_000, 4_100_000))
            Card(UpdateState.Ready(release, File("MonevWidget-1.1.0.apk")), waitingForPermission = true)
            Card(UpdateState.Failed(UpdateFailure.WRONG_SIGNER, release), autoCheck = false)
        }
    }

    @Composable
    private fun Card(state: UpdateState, autoCheck: Boolean = true, waitingForPermission: Boolean = false) {
        UpdateCard(
            installedVersion = "1.0.3",
            state = state,
            autoCheck = autoCheck,
            waitingForInstallPermission = waitingForPermission,
            installFailed = false,
            onCheck = {},
            onDownload = {},
            onCancel = {},
            onInstall = {},
            onOpenNotes = {},
            onAutoCheckChange = {},
        )
    }
}
