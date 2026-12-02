package com.jagdeep.autopilot.platform

import com.jagdeep.autopilot.di.AppServices
import com.jagdeep.monitor.smy.domain.ProgressNotice
import kotlin.coroutines.resume
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import platform.BackgroundTasks.BGAppRefreshTaskRequest
import platform.BackgroundTasks.BGTaskScheduler
import platform.Foundation.NSDate
import platform.Foundation.dateWithTimeIntervalSinceNow
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.UIKit.UIApplicationDidBecomeActiveNotification
import platform.UIKit.UIApplicationDidEnterBackgroundNotification
import platform.UserNotifications.UNAuthorizationOptionAlert
import platform.UserNotifications.UNAuthorizationOptionSound
import platform.UserNotifications.UNAuthorizationStatusAuthorized
import platform.UserNotifications.UNAuthorizationStatusProvisional
import platform.UserNotifications.UNMutableNotificationContent
import platform.UserNotifications.UNNotification
import platform.UserNotifications.UNNotificationPresentationOptionBanner
import platform.UserNotifications.UNNotificationPresentationOptionList
import platform.UserNotifications.UNNotificationPresentationOptions
import platform.UserNotifications.UNNotificationRequest
import platform.UserNotifications.UNNotificationSound
import platform.UserNotifications.UNUserNotificationCenter
import platform.UserNotifications.UNUserNotificationCenterDelegateProtocol
import platform.darwin.NSObject

/** Also in Info.plist (BGTaskSchedulerPermittedIdentifiers). */
private const val TASK_ID = "com.jagdeep.autopilot.progress-check"
private const val CHECK_AFTER_SECONDS = 15.0 * 60

private var backgroundChecks = false

internal actual fun createProgressNotifier(): ProgressNotifier? = IosProgressNotifier

private object IosProgressNotifier : ProgressNotifier {
    private val center = UNUserNotificationCenter.currentNotificationCenter()

    // Held here: the center keeps only a weak reference.
    private val delegate = ForegroundDelegate()

    init {
        center.delegate = delegate
    }

    override suspend fun allowed(): Boolean = suspendCancellableCoroutine { continuation ->
        center.getNotificationSettingsWithCompletionHandler { settings ->
            val status = settings?.authorizationStatus
            continuation.resume(status == UNAuthorizationStatusAuthorized || status == UNAuthorizationStatusProvisional)
        }
    }

    override fun requestPermission(onAnswered: () -> Unit) {
        center.requestAuthorizationWithOptions(UNAuthorizationOptionAlert or UNAuthorizationOptionSound) { _, _ -> onAnswered() }
    }

    override fun watchPermission(onChange: () -> Unit) {
        NSNotificationCenter.defaultCenter.addObserverForName(UIApplicationDidBecomeActiveNotification, null, NSOperationQueue.mainQueue) { onChange() }
    }

    override fun show(notice: ProgressNotice) {
        val content = UNMutableNotificationContent().apply {
            setTitle(notice.title)
            setBody(notice.text)
            setSound(UNNotificationSound.defaultSound)
        }
        // The same identifier replaces the person's earlier notice.
        center.addNotificationRequest(UNNotificationRequest.requestWithIdentifier("smy-${notice.id}", content, null), null)
    }

    override fun clear() {
        center.removeAllDeliveredNotifications()
    }

    @OptIn(ExperimentalForeignApi::class)
    override fun setBackgroundChecks(on: Boolean) {
        backgroundChecks = on
        if (!on) BGTaskScheduler.sharedScheduler.cancelTaskRequestWithIdentifier(TASK_ID)
    }
}

/** Shows a notice as a banner while the app is open too. */
private class ForegroundDelegate : NSObject(), UNUserNotificationCenterDelegateProtocol {
    override fun userNotificationCenter(
        center: UNUserNotificationCenter,
        willPresentNotification: UNNotification,
        withCompletionHandler: (UNNotificationPresentationOptions) -> Unit,
    ) {
        withCompletionHandler(UNNotificationPresentationOptionBanner or UNNotificationPresentationOptionList)
    }
}

@OptIn(ExperimentalForeignApi::class)
private fun submitProgressCheck() {
    if (!backgroundChecks) return
    val request = BGAppRefreshTaskRequest(TASK_ID)
    request.earliestBeginDate = NSDate.dateWithTimeIntervalSinceNow(CHECK_AFTER_SECONDS)
    // Fails quietly on the simulator or with Background App Refresh off.
    BGTaskScheduler.sharedScheduler.submitTaskRequest(request, null)
}

/**
 * Called by iOSApp before the app finishes launching, as iOS requires: the background check, asked for each time the
 * app leaves the screen and after each check. iOS decides when it really runs.
 */
fun registerProgressChecks() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    BGTaskScheduler.sharedScheduler.registerForTaskWithIdentifier(TASK_ID, null) { task ->
        if (task == null) return@registerForTaskWithIdentifier
        val job = scope.launch {
            val done = runCatching { AppServices.get().progressAlerts?.checkInBackground() }.isSuccess
            submitProgressCheck()
            task.setTaskCompletedWithSuccess(done)
        }
        task.setExpirationHandler { job.cancel() }
    }
    NSNotificationCenter.defaultCenter.addObserverForName(UIApplicationDidEnterBackgroundNotification, null, NSOperationQueue.mainQueue) { submitProgressCheck() }
}
