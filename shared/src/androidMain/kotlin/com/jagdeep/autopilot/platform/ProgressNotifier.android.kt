package com.jagdeep.autopilot.platform

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import com.jagdeep.autopilot.di.AppServices
import com.jagdeep.monitor.smy.domain.ProgressNotice
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

private const val CHANNEL = "smy_progress"
private const val PERMISSION_REQUEST = 0x534d
private const val JOB_ID = 0x534d59
private const val JOB_EVERY_MILLIS = 15 * 60_000L

internal actual fun createProgressNotifier(): ProgressNotifier? = AndroidProgressNotifier(AndroidPlatform.context)

private class AndroidProgressNotifier(private val context: Context) : ProgressNotifier {
    private val manager = context.getSystemService(NotificationManager::class.java)

    override suspend fun allowed(): Boolean = canPost()

    private fun canPost(): Boolean = manager.areNotificationsEnabled() &&
        (Build.VERSION.SDK_INT < 33 || context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)

    override fun requestPermission(onAnswered: () -> Unit) {
        // The prompt pauses the activity, so its answer is also read when the app resumes (watchPermission).
        val activity = AndroidPlatform.activity
        if (Build.VERSION.SDK_INT >= 33 && activity != null && !canPost()) {
            activity.runOnUiThread { activity.requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), PERMISSION_REQUEST) }
        } else {
            onAnswered()
        }
    }

    override fun watchPermission(onChange: () -> Unit) {
        AndroidPlatform.onResumed = onChange
    }

    override fun show(notice: ProgressNotice) {
        if (!canPost()) return
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "SMY progress", NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = "Assessments passed, certificates saved and courses finished."
        })
        val open = context.packageManager.getLaunchIntentForPackage(context.packageName)?.let {
            PendingIntent.getActivity(context, 0, it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        }
        val notification = Notification.Builder(context, CHANNEL)
            .setSmallIcon(AndroidPlatform.notificationIcon)
            .setContentTitle(notice.title)
            .setContentText(notice.text)
            .setStyle(Notification.BigTextStyle().bigText(notice.text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .setCategory(Notification.CATEGORY_STATUS)
            // A person's name stays off a locked screen.
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .build()
        manager.notify(CHANNEL, notice.id, notification)
    }

    override fun clear() {
        manager.activeNotifications.filter { it.tag == CHANNEL }.forEach { manager.cancel(it.tag, it.id) }
    }

    override fun setBackgroundChecks(on: Boolean) {
        val scheduler = context.getSystemService(JobScheduler::class.java)
        if (!on) return scheduler.cancel(JOB_ID)
        // Scheduling again would start the 15 minutes afresh each time the app opens.
        if (scheduler.getPendingJob(JOB_ID) != null) return
        scheduler.schedule(
            JobInfo.Builder(JOB_ID, ComponentName(context, ProgressCheckJob::class.java))
                .setPeriodic(JOB_EVERY_MILLIS)
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPersisted(true)
                .build(),
        )
    }
}

/** The phone's background check: the app's own services, so one AMC session is used, whether or not a screen is open. */
class ProgressCheckJob : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var running: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        running = scope.launch {
            runCatching { AppServices.get().progressAlerts?.checkInBackground() }
            jobFinished(params, false)
        }
        return true
    }

    /** The system stopped it (for example the network went): the next period checks again. */
    override fun onStopJob(params: JobParameters): Boolean {
        running?.cancel()
        return false
    }
}
