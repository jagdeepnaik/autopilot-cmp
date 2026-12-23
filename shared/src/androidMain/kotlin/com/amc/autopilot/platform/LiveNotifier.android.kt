package com.amc.autopilot.platform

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
import com.amc.autopilot.di.AppServices
import com.amc.monitor.live.domain.LiveQuestion
import com.jagdeep.autopilot.platform.LiveMonitorService

private const val ASK_CHANNEL = "live_question"
private const val STATUS_CHANNEL = "live_monitor"
private const val RUN_CHANNEL = "live_run"
internal const val STATUS_ID = 0x4c56
internal const val EXTRA_TEXT = "text"
internal const val ACTION_CLOSE = "com.jagdeep.autopilot.action.CLOSE_LIVE_MONITOR"

internal actual fun createLiveNotifier(): LiveNotifier? = AndroidLiveNotifier(AndroidPlatform.context)

internal actual fun openLiveRequests(): kotlinx.coroutines.flow.StateFlow<Long> = AndroidPlatform.openLiveRequests

private class AndroidLiveNotifier(private val context: Context) : LiveNotifier {
    private val manager = context.getSystemService(NotificationManager::class.java)
    override val onScreen = AndroidPlatform.onScreen
    override val canRunInBackground = true

    private fun canPost() = manager.areNotificationsEnabled() &&
        (
            Build.VERSION.SDK_INT < 33 ||
                context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            )

    override fun ask(question: LiveQuestion, person: String) {
        if (!canPost()) return
        val sound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        manager.createNotificationChannel(
            NotificationChannel(ASK_CHANNEL, "Assessment questions", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "A question in a running assessment that needs your answer."
                setSound(sound, AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_EVENT).build())
                enableVibration(true)
                vibrationPattern = longArrayOf(0, 400, 200, 400)
            },
        )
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
        manager.createNotificationChannel(
            NotificationChannel(RUN_CHANNEL, "Routines that need you", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "A routine on your computer needs you, stopped moving or failed an assessment."
                enableVibration(true)
            },
        )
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

    override fun clearAsks() = manager.activeNotifications.filter {
        it.tag == ASK_CHANNEL
    }.forEach { manager.cancel(it.tag, it.id) }

    override fun setRunning(running: Boolean, text: String): Boolean {
        val intent = Intent(context, LiveMonitorService::class.java).putExtra(EXTRA_TEXT, text)
        if (!running) {
            context.stopService(intent)
            return true
        }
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
        val details =
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
        runCatching { context.startActivity(details.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }
}

/** Opens the app on the live assessments, whether or not it is running. */
private fun openLive(context: Context, request: Int): PendingIntent? =
    context.packageManager.getLaunchIntentForPackage(context.packageName)?.let { launch ->
        val intent = Intent(AndroidPlatform.ACTION_OPEN_LIVE).setComponent(launch.component)
            .addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP,
            )
        PendingIntent.getActivity(
            context,
            request,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

/** Stops monitoring: the notification's Close button, or swiping it away (Android 14+ allows that). */
private fun closeMonitoring(context: Context, request: Int): PendingIntent = PendingIntent.getService(
    context,
    request,
    Intent(context, LiveMonitorService::class.java).setAction(ACTION_CLOSE),
    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
)

internal fun statusNotification(context: Context, text: String): Notification {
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
