package com.jagdeep.autopilot.platform

// Shipped component name: this class stays in the old `com.jagdeep.autopilot.platform` package on purpose. Its fully
// qualified name is stored on people's phones (enabled accessibility service, scheduled jobs, pending intents) and in
// the manifest, so renaming the code package must not rename it. `./dev check` pins the names (check_android_components.py).

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import com.amc.autopilot.di.AppServices
import com.amc.autopilot.platform.ACTION_CLOSE
import com.amc.autopilot.platform.EXTRA_TEXT
import com.amc.autopilot.platform.STATUS_ID
import com.amc.autopilot.platform.statusNotification

/** Keeps the app's process, and with it the one live connection, running while monitoring is on. */
class LiveMonitorService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_CLOSE) {
            // Closed by the person: gone, and not started again (owner request, 7 December 2026).
            running = false
            holdAwake(this, false)
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            closes.value += 1
            return START_NOT_STICKY
        }
        val notification = statusNotification(this, intent?.getStringExtra(EXTRA_TEXT) ?: "Connecting to AMC…")
        val started = runCatching {
            if (Build.VERSION.SDK_INT >=
                34
            ) {
                startForeground(STATUS_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            } else {
                startForeground(STATUS_ID, notification)
            }
        }.isSuccess
        running = started
        if (!started) {
            stopSelf()
            return START_NOT_STICKY
        }
        // The system restarted the process: the app's services connect again as the saved setting says.
        AppServices.get()
        return START_STICKY
    }

    override fun onDestroy() {
        running = false
        holdAwake(this, false)
        super.onDestroy()
    }

    companion object {
        @Volatile internal var running = false
            private set

        /** Counts each time the person closed the notification. */
        internal val closes = kotlinx.coroutines.flow.MutableStateFlow(0)
        private var wakeLock: PowerManager.WakeLock? = null

        /** The processor stays awake only while an assessment is running, so a question is never late. */
        @Synchronized
        internal fun holdAwake(context: Context, hold: Boolean) {
            val lock = wakeLock ?: context.applicationContext.getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "AutoPilot:live").apply {
                    setReferenceCounted(false)
                }.also {
                    wakeLock =
                        it
                }
            if (hold) {
                lock.acquire(MAX_AWAKE_MILLIS)
            } else if (lock.isHeld) {
                lock.release()
            }
        }

        private const val MAX_AWAKE_MILLIS = 4 * 60 * 60_000L
    }
}
