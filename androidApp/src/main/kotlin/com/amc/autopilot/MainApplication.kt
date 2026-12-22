package com.amc.autopilot
import com.amc.autopilot.platform.AndroidPlatform

import android.app.Application

class MainApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        AndroidPlatform.init(this, R.drawable.ic_stat_progress)
    }
}
