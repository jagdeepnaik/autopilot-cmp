package com.jagdeep.autopilot
import com.amc.autopilot.platform.AndroidPlatform

import android.app.Application

/**
 * The application class. It stays in the old `com.jagdeep.autopilot` package on purpose: the component name is stored on people's
 * phones (home shortcuts, pending intents), so renaming the code package must not rename it.
 */
class MainApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        AndroidPlatform.init(this, R.drawable.ic_stat_progress)
    }
}
