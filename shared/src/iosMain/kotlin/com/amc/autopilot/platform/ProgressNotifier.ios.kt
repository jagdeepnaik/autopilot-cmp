package com.amc.autopilot.platform

import com.amc.autopilot.di.AppServices
import com.amc.monitor.smy.domain.ProgressNotice
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import platform.BackgroundTasks.BGAppRefreshTaskRequest
import platform.BackgroundTasks.BGTaskScheduler
import platform.Foundation.NSDate
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.Foundation.dateWithTimeIntervalSinceNow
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
import platform.UserNotifications.UNNotificationPresentationOptionSound
import platform.UserNotifications.UNNotificationPresentationOptions
import platform.UserNotifications.UNNotificationRequest
import platform.UserNotifications.UNNotificationResponse
import platform.UserNotifications.UNNotificationSound
import platform.UserNotifications.UNUserNotificationCenter
import platform.UserNotifications.UNUserNotificationCenterDelegateProtocol
import platform.darwin.NSObject
import kotlin.coroutines.resume

/** Also in Info.plist (BGTaskSchedulerPermittedIdentifiers). */
private const val TASK_ID = "com.jagdeep.autopilot.progress-check"
private const val PROGRESS_NOTICE_PREFIX = "smy-"
private const val CHECK_AFTER_SECONDS = 15.0 * 60

private var backgroundChecks = false

internal actual fun createProgressNotifier(): ProgressNotifier? = IosProgressNotifier

private object IosProgressNotifier : ProgressNotifier {
    private val center = UNUserNotificationCenter.currentNotificationCenter()

    override suspend fun allowed(): Boolean = suspendCancellableCoroutine { continuation ->
        center.getNotificationSettingsWithCompletionHandler { settings ->
            val status = settings?.authorizationStatus
            continuation.resume(status == UNAuthorizationStatusAuthorized || status == UNAuthorizationStatusProvisional)
        }
    }

    override fun requestPermission(onAnswered: () -> Unit) {
        center.requestAuthorizationWithOptions(UNAuthorizationOptionAlert or UNAuthorizationOptionSound) { _, _ ->
            onAnswered()
        }
    }

    override fun watchPermission(onChange: () -> Unit) {
        NSNotificationCenter.defaultCenter.addObserverForName(
            UIApplicationDidBecomeActiveNotification,
            null,
            NSOperationQueue.mainQueue,
        ) {
            onChange()
        }
    }

    override fun show(notice: ProgressNotice) {
        val content = UNMutableNotificationContent().apply {
            setTitle(notice.title)
            setBody(notice.text)
            setSound(UNNotificationSound.defaultSound)
        }
        // The same identifier replaces the person's earlier notice.
        center.addNotificationRequest(
            UNNotificationRequest.requestWithIdentifier(PROGRESS_NOTICE_PREFIX + notice.id, content, null),
            null,
        )
    }

    override fun clear() {
        center.getDeliveredNotificationsWithCompletionHandler { delivered ->
            val ids = delivered.identifiers().filter { it.startsWith(PROGRESS_NOTICE_PREFIX) }
            if (ids.isNotEmpty()) center.removeDeliveredNotificationsWithIdentifiers(ids)
        }
    }

    @OptIn(ExperimentalForeignApi::class)
    override fun setBackgroundChecks(on: Boolean) {
        backgroundChecks = on
        if (!on) BGTaskScheduler.sharedScheduler.cancelTaskRequestWithIdentifier(TASK_ID)
    }
}

internal fun List<*>?.identifiers(): List<String> = orEmpty().filterIsInstance<UNNotification>().map {
    it.request.identifier
}

// Held here: the center keeps only a weak reference.
private val notificationDelegate = ForegroundDelegate()

/** Shows a notice as a banner while the app is open too, ringing for a question; a tap on a question opens it. */
private class ForegroundDelegate :
    NSObject(),
    UNUserNotificationCenterDelegateProtocol {
    override fun userNotificationCenter(
        center: UNUserNotificationCenter,
        willPresentNotification: UNNotification,
        withCompletionHandler: (UNNotificationPresentationOptions) -> Unit,
    ) {
        val banner = UNNotificationPresentationOptionBanner or UNNotificationPresentationOptionList
        val question = willPresentNotification.request.identifier.startsWith(LIVE_NOTICE_PREFIX)
        withCompletionHandler(if (question) banner or UNNotificationPresentationOptionSound else banner)
    }

    override fun userNotificationCenter(
        center: UNUserNotificationCenter,
        didReceiveNotificationResponse: UNNotificationResponse,
        withCompletionHandler: () -> Unit,
    ) {
        if (didReceiveNotificationResponse.notification.request.identifier.startsWith(LIVE_NOTICE_PREFIX)) openLiveNow()
        withCompletionHandler()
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
    // Before launching finishes too: so a tap that opens the app and its first appearance on screen aren't missed.
    UNUserNotificationCenter.currentNotificationCenter().delegate = notificationDelegate
    watchOnScreen()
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
    NSNotificationCenter.defaultCenter.addObserverForName(
        UIApplicationDidEnterBackgroundNotification,
        null,
        NSOperationQueue.mainQueue,
    ) {
        submitProgressCheck()
    }
}
