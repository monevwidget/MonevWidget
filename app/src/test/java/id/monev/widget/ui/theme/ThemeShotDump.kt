package id.monev.widget.ui.theme

import id.monev.widget.ui.shot

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.rules.TestName
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val SHOT_PREFIX = "id.monev.widget.ui.theme.ThemeScreenshotTest."

/**
 * Proves the screenshot pipeline works with the real app theme. Later milestones add one test per shared component
 * and per redesigned screen. Baselines are recorded with `:app:recordRoborazziDebug` and checked by
 * `:app:verifyRoborazziDebug`.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h640dp-xxhdpi")
class ThemeShotDump {
    @get:Rule
    val composeRule = createComposeRule()
    @get:Rule val testName = TestName()

    @Test
    fun lightTheme() = capture(darkTheme = false)

    @Test
    fun darkTheme() = capture(darkTheme = true)

    private fun capture(darkTheme: Boolean) {
        composeRule.setContent {
            MonevTheme(darkTheme = darkTheme) {
                Surface(color = MaterialTheme.colorScheme.background) {
                    Column(Modifier.padding(16.dp)) {
                        Card {
                            Column(Modifier.padding(16.dp)) {
                                Text("Sudah Absen Hari Ini", style = MaterialTheme.typography.titleMedium)
                                Text("Laporan kehadiran hari ini telah tercatat.", style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                        Button(onClick = {}, modifier = Modifier.padding(top = 12.dp)) { Text("Lihat tema") }
                    }
                }
            }
        }
        composeRule.onRoot().shot(SHOT_PREFIX + testName.methodName)
    }
}
