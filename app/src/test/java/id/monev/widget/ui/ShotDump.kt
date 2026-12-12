package id.monev.widget.ui

import androidx.compose.ui.test.SemanticsNodeInteraction
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.RoborazziTaskType
import com.github.takahirom.roborazzi.captureRoboImage
import java.io.File

/**
 * Records the root through Roborazzi's own record path (the task type is passed explicitly, because a plain unit test
 * run has it set to None and would capture nothing) into the folder the CI workflow uploads with the APK.
 */
internal fun SemanticsNodeInteraction.shot(goldenName: String) {
    val workspace = System.getenv("GITHUB_WORKSPACE") ?: error("GITHUB_WORKSPACE is not set")
    val dir = File(workspace, "release-artifacts/shotdump").apply { mkdirs() }
    val file = File(dir, "$goldenName.png")
    captureRoboImage(file, RoborazziOptions(taskType = RoborazziTaskType.Record))
    check(file.length() > 0L) { "golden dump wrote nothing: $file" }
}
