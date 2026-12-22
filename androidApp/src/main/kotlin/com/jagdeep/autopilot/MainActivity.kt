package com.jagdeep.autopilot

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.amc.autopilot.App
import com.amc.autopilot.platform.AndroidPlatform

/**
 * The launcher activity. It stays in the old `com.jagdeep.autopilot` package on purpose: the component name is stored on people's
 * phones (home shortcuts, pending intents), so renaming the code package must not rename it.
 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // Recreated (for example turned): the notification that opened it was followed already.
        if (savedInstanceState == null) AndroidPlatform.opened(intent?.action)
        setContent { App() }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        AndroidPlatform.opened(intent.action)
    }
}
