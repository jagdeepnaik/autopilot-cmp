package com.jagdeep.autopilot.platform

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.provider.Settings
import com.jagdeep.autopilot.di.AppServices
import com.jagdeep.monitor.live.domain.LiveQuestion

private const val ASK_CHANNEL = "live_question"
private const val STATUS_CHANNEL = "live_monitor"
private const val RUN_CHANNEL = "live_run"
private const val STATUS_ID = 0x4c56
private const val EXTRA_TEXT = "text"
private const val ACTION_CLOSE = "com.jagdeep.autopilot.action.CLOSE_LIVE_MONITOR"

internal actual fun createLiveNotifier(): LiveNotifier? = AndroidLiveNotifier(AndroidPlatform.context)

internal actual fun openLiveRequests(): kotlinx.coroutines.flow.StateFlow<Long> = AndroidPlatform.openLiveRequests

private class AndroidLiveNotifier(private val context: Context) : LiveNotifier {
    private val manager = context.getSystemService(NotificationManager::class.java)
    override val onScreen = AndroidPlatform.onScreen
    override val canRunInBackground = true

    private fun canPost() = manager.areNotificationsEnabled() &&
        (Build.VERSION.SDK_INT < 33 || context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)

    override fun ask(question: LiveQuestion, person: String) {
        if (!canPost()) return
        val sound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        manager.createNotificationChannel(NotificationChannel(ASK_CHANNEL, "Assessment questions", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "A question in a running assessment that needs your answer."
            setSound(sound, AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_EVENT).build())
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 400, 200, 400)
        })
        val text = question.options.mapIndexed { index, option -> "${index + 1}. $option" }.joinToString("\n")
        val notification = Notification.Builder(context, ASK_CHANNEL)
            .setSmallIcon(AndroidPlatform.notificationIcon)
            .setContentTitle(question.question)
            .setContentText("Tap to answer" + (if (person.isBlank()) "" else " for $person"))
            .setStyle(Notification.BigTextStyle().bigText(text).setSummaryText(question.module))
            .setContentIntent(openLive(context, question.id.hashCode()))
            .setCategory(Notification.CATEGORY_CALL)
            // Stays until the question is answered or gone.
            .setOngoing(true)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setWhen(System.currentTimeMillis())
            .build()
        manager.notify(ASK_CHANNEL, question.id.hashCode(), notification)
    }

    override fun answered(questionId: String) = manager.cancel(ASK_CHANNEL, questionId.hashCode())

    override fun runAlert(runId: String, title: String, text: String) {
        if (!canPost()) return
        manager.createNotificationChannel(NotificationChannel(RUN_CHANNEL, "Routines that need you", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "A routine on your computer needs you, stopped moving or failed an assessment."
            enableVibration(true)
        })
        val notification = Notification.Builder(context, RUN_CHANNEL)
            .setSmallIcon(AndroidPlatform.notificationIcon)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(openLive(context, runId.hashCode()))
            .setAutoCancel(true)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setWhen(System.currentTimeMillis())
            .build()
        manager.notify(RUN_CHANNEL, runId.hashCode(), notification)
    }

    override fun clearAsks() = manager.activeNotifications.filter { it.tag == ASK_CHANNEL }.forEach { manager.cancel(it.tag, it.id) }

    override fun setRunning(running: Boolean, text: String): Boolean {
        val intent = Intent(context, LiveMonitorService::class.java).putExtra(EXTRA_TEXT, text)
        if (!running) { context.stopService(intent); return true }
        if (LiveMonitorService.running) return true
        // Android refuses to start it while the app is in the background; the next time it is opened starts it.
        return runCatching { context.startForegroundService(intent) }.isSuccess
    }

    override val closes = LiveMonitorService.closes

    override fun showStatus(text: String, assessmentRunning: Boolean) {
        LiveMonitorService.holdAwake(context, assessmentRunning)
        if (LiveMonitorService.running) manager.notify(STATUS_ID, statusNotification(context, text))
    }

    override fun batteryRestricted(): Boolean =
        !context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)

    override fun openBatterySettings() {
        val details = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
        runCatching { context.startActivity(details.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }
}

/** Opens the app on the live assessments, whether or not it is running. */
private fun openLive(context: Context, request: Int): PendingIntent? =
    context.packageManager.getLaunchIntentForPackage(context.packageName)?.let { launch ->
        val intent = Intent(AndroidPlatform.ACTION_OPEN_LIVE).setComponent(launch.component)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        PendingIntent.getActivity(context, request, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

/** Stops monitoring: the notification's Close button, or swiping it away (Android 14+ allows that). */
private fun closeMonitoring(context: Context, request: Int): PendingIntent = PendingIntent.getService(
    context, request, Intent(context, LiveMonitorService::class.java).setAction(ACTION_CLOSE),
    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
)

private fun statusNotification(context: Context, text: String): Notification {
    context.getSystemService(NotificationManager::class.java).createNotificationChannel(
        NotificationChannel(STATUS_CHANNEL, "Live monitoring", NotificationManager.IMPORTANCE_LOW).apply {
            description = "Shows while AutoPilot stays connected for live assessments."
            setShowBadge(false)
        },
    )
    return Notification.Builder(context, STATUS_CHANNEL)
        .setSmallIcon(AndroidPlatform.notificationIcon)
        .setContentTitle("Monitoring assessments")
        .setContentText(text)
        .setContentIntent(openLive(context, STATUS_ID))
        .addAction(Notification.Action.Builder(null, "Close", closeMonitoring(context, STATUS_ID)).build())
        .setDeleteIntent(closeMonitoring(context, STATUS_ID + 1))
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .setCategory(Notification.CATEGORY_SERVICE)
        .setVisibility(Notification.VISIBILITY_PRIVATE)
        .build()
}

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
            if (Build.VERSION.SDK_INT >= 34) startForeground(STATUS_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            else startForeground(STATUS_ID, notification)
        }.isSuccess
        running = started
        if (!started) { stopSelf(); return START_NOT_STICKY }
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
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "AutoPilot:live").apply { setReferenceCounted(false) }.also { wakeLock = it }
            if (hold) lock.acquire(MAX_AWAKE_MILLIS) else if (lock.isHeld) lock.release()
        }

        private const val MAX_AWAKE_MILLIS = 4 * 60 * 60_000L
    }
}
