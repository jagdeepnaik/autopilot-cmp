package com.jagdeep.autopilot.platform

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Bundle
import java.lang.ref.WeakReference
import com.jagdeep.automation.AndroidAutomation
import com.jagdeep.logger.Log
import com.jagdeep.logger.initLoggerAndroid

/**
 * The Android application context for the shared code. androidApp's Application calls [init] once
 * in onCreate, before any screen or store is created.
 */
object AndroidPlatform {
    lateinit var context: Context
        private set

    /** The monochrome icon of a notification. */
    var notificationIcon: Int = 0
        private set

    private var resumed = WeakReference<Activity>(null)

    /** The activity on screen, or null; only it can show a permission prompt. */
    internal val activity: Activity? get() = resumed.get()

    /** Runs each time the app comes to the front, for example to read a permission again. */
    internal var onResumed: () -> Unit = {}

    fun init(applicationContext: Context, notificationIcon: Int) {
        context = applicationContext
        this.notificationIcon = notificationIcon
        (applicationContext as? Application)?.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityResumed(activity: Activity) {
                resumed = WeakReference(activity)
                onResumed()
            }

            override fun onActivityPaused(activity: Activity) {
                if (resumed.get() === activity) resumed = WeakReference(null)
            }

            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityStarted(activity: Activity) = Unit
            override fun onActivityStopped(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
        initLoggerAndroid(applicationContext)
        AndroidAutomation.init(applicationContext, AppAccessibilityService::class.java)
        Log.print("-------------> Android App Start <-------------", "Android App")
    }
}
