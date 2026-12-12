package id.monev.widget.ui.themes

import id.monev.widget.ui.shot

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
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

private const val SHOT_PREFIX = "id.monev.widget.ui.themes.DonationQrSheetScreenshotTest."

/**
 * The QRIS sheet's content in each state. The QR comes from the local ZXing generator (no network, no payment code)
 * and the countdown is a fixed number of seconds, so every picture is the same on every run.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h900dp-xxhdpi")
class DonationQrSheetShotDump {
    @get:Rule
    val composeRule = createComposeRule()
    @get:Rule val testName = TestName()

    private val qr: ImageBitmap by lazy { QrBitmapGenerator.generateQrBitmap(ThemeStoreFixtures.QR_PAYLOAD, 512) }

    @Test
    fun waitingLight() = capture(ThemeStoreFixtures.waiting, secondsLeft = 14 * 60L + 20L, darkTheme = false)

    @Test
    fun waitingDark() = capture(ThemeStoreFixtures.waiting, secondsLeft = 14 * 60L + 20L, darkTheme = true)

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h1500dp-xxhdpi", fontScale = 1.5f)
    fun waitingLargeFont() = capture(ThemeStoreFixtures.waiting, secondsLeft = 14 * 60L + 20L, darkTheme = false)

    @Test
    fun successLight() = capture(ThemeStoreFixtures.success, secondsLeft = null, darkTheme = false)

    @Test
    fun errorLight() = capture(ThemeStoreFixtures.createFailed, secondsLeft = null, darkTheme = false)

    /** Paid on this phone: the recovery code sits between the message and the button. */
    @Test
    fun successBoundLight() = capture(ThemeStoreFixtures.successBound, secondsLeft = null, darkTheme = false)

    /** Large system font: a long code must wrap inside its card, not run off the edge. */
    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h1500dp-xxhdpi", fontScale = 1.5f)
    fun successBoundLargeFont() = capture(ThemeStoreFixtures.successBound, secondsLeft = null, darkTheme = false)

    @Test
    fun expiredLight() = capture(ThemeStoreFixtures.expired, secondsLeft = null, darkTheme = false)

    @Test
    fun paidWaitingForLicenceLight() =
        capture(ThemeStoreFixtures.paidWaitingForLicence, secondsLeft = null, darkTheme = false)

    @Test
    fun paidVerifyFailedLight() =
        capture(ThemeStoreFixtures.paidVerifyFailed, secondsLeft = null, darkTheme = false)

    @Test
    fun creatingLight() = capture(ThemeStoreFixtures.creating, secondsLeft = null, darkTheme = false)

    @Test
    fun noKeyLight() =
        capture(ThemeStoreFixtures.creating, secondsLeft = null, darkTheme = false, keyConfigured = false)

    @Test
    fun clockRanOutLight() = capture(ThemeStoreFixtures.waiting, secondsLeft = 0L, darkTheme = false)

    private fun capture(
        state: DonationSheetState,
        secondsLeft: Long?,
        darkTheme: Boolean,
        keyConfigured: Boolean = true,
    ) {
        composeRule.setContent {
            MonevTheme(darkTheme = darkTheme) {
                SheetSurface {
                    DonationQrContent(
                        sheetState = state,
                        isPublicKeyConfigured = keyConfigured,
                        qrBitmap = qr,
                        secondsLeft = secondsLeft,
                        onRetryCreateOrder = {},
                        onCheckStatusNow = {},
                        onOpenCheckout = {},
                        onDismiss = {},
                        animate = false,
                        // The release build ships Tracking Teman, so the caption names that too.
                        buddyEnabled = true,
                    )
                }
            }
        }
        composeRule.onRoot().shot(SHOT_PREFIX + testName.methodName)
    }

    /** The real sheet window is not captured, so its content sits on the same surface colour the sheet uses. */
    @Composable
    private fun SheetSurface(content: @Composable () -> Unit) {
        Surface(color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxWidth()) { content() }
    }
}
