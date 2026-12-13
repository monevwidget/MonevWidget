package id.monev.widget

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import id.monev.widget.ui.MonevAppRoot
import id.monev.widget.worker.MonevNotificationHelper

/** Single-activity Compose host for MonevWidget. */
class MainActivity : ComponentActivity() {
    private var navigateTarget by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        navigateTarget = intent?.getStringExtra(MonevNotificationHelper.EXTRA_NAVIGATE_TARGET)
        val deps = (application as MonevApplication).createUiDependencies()
        setContent {
            MonevAppRoot(deps = deps, initialTarget = navigateTarget)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val target = intent.getStringExtra(MonevNotificationHelper.EXTRA_NAVIGATE_TARGET)
        if (!target.isNullOrBlank()) {
            navigateTarget = target
        }
    }
}
