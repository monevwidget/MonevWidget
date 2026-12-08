package id.monev.widget

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import id.monev.widget.ui.MonevAppRoot

/** Single-activity Compose host for MonevWidget. */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val deps = (application as MonevApplication).createUiDependencies()
        setContent {
            MonevAppRoot(deps = deps)
        }
    }
}
