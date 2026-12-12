package id.monev.widget.ui.about

import id.monev.widget.ui.shot

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import id.monev.widget.ui.theme.MonevTheme
import org.junit.Rule
import org.junit.rules.TestName
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val SHOT_PREFIX = "id.monev.widget.ui.about.AboutScreenshotTest."

/** The About screen with a fixed version and certificate fingerprint, in both themes and at a large font. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h1500dp-xxhdpi")
class AboutShotDump {
    @get:Rule
    val composeRule = createComposeRule()
    @get:Rule val testName = TestName()

    private val fingerprint = AppSignatureHelper.sha256Fingerprint("monev-widget-test-certificate".toByteArray())

    @Test
    fun aboutLight() = capture(darkTheme = false)

    @Test
    fun aboutDark() = capture(darkTheme = true)

    /** Large system font: the hash keeps its byte-aligned lines and every button label wraps instead of clipping. */
    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h2200dp-xxhdpi", fontScale = 1.5f)
    fun aboutLargeFont() = capture(darkTheme = false)

    @Test
    fun aboutWithoutFingerprintLight() = capture(darkTheme = false, fingerprints = emptyList())

    @Test
    fun aboutLoggingOutLight() = capture(darkTheme = false, loggingOut = true)

    private fun capture(
        darkTheme: Boolean,
        fingerprints: List<String> = listOf(fingerprint),
        loggingOut: Boolean = false,
    ) {
        composeRule.setContent {
            MonevTheme(darkTheme = darkTheme) { Content(fingerprints, loggingOut) }
        }
        composeRule.onRoot().shot(SHOT_PREFIX + testName.methodName)
    }

    @Composable
    private fun Content(fingerprints: List<String>, loggingOut: Boolean) {
        AboutContent(
            versionName = "1.4.0",
            versionCode = 14,
            applicationId = "id.monev.widget",
            fingerprints = fingerprints,
            isLoggingOut = loggingOut,
            snackbarHostState = remember { SnackbarHostState() },
            onNavigateBack = {},
            onCopyFingerprint = {},
            onOpenReleases = {},
            onLogout = {},
            animate = false,
        )
    }
}
