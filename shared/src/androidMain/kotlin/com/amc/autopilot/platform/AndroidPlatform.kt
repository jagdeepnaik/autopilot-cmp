package com.amc.autopilot.platform

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Bundle
import com.amc.autopilot.automation.AndroidAutomation
import com.amc.logger.Log
import com.amc.logger.initLoggerAndroid
import com.jagdeep.autopilot.platform.AppAccessibilityService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.lang.ref.WeakReference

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

    private val mutableOnScreen = MutableStateFlow(false)

    /** True while a screen of the app is shown. */
    internal val onScreen = mutableOnScreen.asStateFlow()

    private val mutableOpenLive = MutableStateFlow(0L)

    /** When a live assessment's notification was last tapped; the app opens that screen once for each. */
    internal val openLiveRequests = mutableOpenLive.asStateFlow()

    /** Called by the activity with each intent it was opened with. */
    fun opened(action: String?) {
        if (action == ACTION_OPEN_LIVE) mutableOpenLive.value = System.currentTimeMillis()
    }

    const val ACTION_OPEN_LIVE = "com.jagdeep.autopilot.OPEN_LIVE"

    fun init(applicationContext: Context, notificationIcon: Int) {
        context = applicationContext
        this.notificationIcon = notificationIcon
        (
            applicationContext as? Application
            )?.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityResumed(activity: Activity) {
                resumed = WeakReference(activity)
                onResumed()
            }

            override fun onActivityPaused(activity: Activity) {
                if (resumed.get() === activity) resumed = WeakReference(null)
            }

            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            private var startedCount = 0
            override fun onActivityStarted(activity: Activity) {
                startedCount++
                mutableOnScreen.value = true
            }
            override fun onActivityStopped(activity: Activity) {
                startedCount--
                mutableOnScreen.value =
                    startedCount > 0
            }
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
        initLoggerAndroid(applicationContext)
        AndroidAutomation.init(applicationContext, AppAccessibilityService::class.java)
        Log.print("-------------> Android App Start <-------------", "Android App")
    }
}
