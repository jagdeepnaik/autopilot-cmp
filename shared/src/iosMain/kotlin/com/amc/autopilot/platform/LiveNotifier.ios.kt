package com.amc.autopilot.platform

import com.amc.common.time.AppClock
import com.amc.monitor.live.domain.LiveQuestion
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationDidBecomeActiveNotification
import platform.UIKit.UIApplicationDidEnterBackgroundNotification
import platform.UserNotifications.UNMutableNotificationContent
import platform.UserNotifications.UNNotificationRequest
import platform.UserNotifications.UNNotificationSound
import platform.UserNotifications.UNUserNotificationCenter

/** The identifier of every question's notification starts with this. */
internal const val LIVE_NOTICE_PREFIX = "live-"

private val shownOnScreen = MutableStateFlow(false)
private val openLive = MutableStateFlow(0L)

internal fun openLiveNow() {
    openLive.value = AppClock.nowMillis()
}

/** Called before the app finishes launching, so its first appearance on screen isn't missed. */
internal fun watchOnScreen() {
    val center = NSNotificationCenter.defaultCenter
    center.addObserverForName(UIApplicationDidBecomeActiveNotification, null, NSOperationQueue.mainQueue) {
        shownOnScreen.value =
            true
    }
    center.addObserverForName(UIApplicationDidEnterBackgroundNotification, null, NSOperationQueue.mainQueue) {
        shownOnScreen.value =
            false
    }
}

internal actual fun createLiveNotifier(): LiveNotifier? = IosLiveNotifier

internal actual fun openLiveRequests(): StateFlow<Long> = openLive.asStateFlow()

/** iPhone without push: connected, and ringing, only while the app is on screen (owner decision, 2 December 2026). */
private object IosLiveNotifier : LiveNotifier {
    private val center = UNUserNotificationCenter.currentNotificationCenter()
    override val onScreen = shownOnScreen.asStateFlow()
    override val canRunInBackground = false

    override fun ask(question: LiveQuestion, person: String) {
        val content = UNMutableNotificationContent().apply {
            setTitle(question.question)
            setBody("Tap to answer" + (if (person.isBlank()) "" else " for $person"))
            setSound(UNNotificationSound.defaultSound)
        }
        // The same identifier replaces the question's earlier notification and rings again.
        center.addNotificationRequest(
            UNNotificationRequest.requestWithIdentifier(LIVE_NOTICE_PREFIX + question.id, content, null),
            null,
        )
    }

    override fun answered(questionId: String) = remove(listOf(LIVE_NOTICE_PREFIX + questionId))

    override fun runAlert(runId: String, title: String, text: String) {
        val content = UNMutableNotificationContent().apply {
            setTitle(title)
            setBody(text)
            setSound(UNNotificationSound.defaultSound)
        }
        center.addNotificationRequest(
            UNNotificationRequest.requestWithIdentifier("${LIVE_NOTICE_PREFIX}run-$runId", content, null),
            null,
        )
    }

    override fun clearAsks() {
        center.getDeliveredNotificationsWithCompletionHandler { delivered ->
            remove(delivered.identifiers().filter { it.startsWith(LIVE_NOTICE_PREFIX) })
        }
    }

    private fun remove(ids: List<String>) {
        if (ids.isEmpty()) return
        center.removePendingNotificationRequestsWithIdentifiers(ids)
        center.removeDeliveredNotificationsWithIdentifiers(ids)
    }

    override fun setRunning(running: Boolean, text: String): Boolean = !running
    override fun showStatus(text: String, assessmentRunning: Boolean) = Unit

    override fun keepScreenOn(on: Boolean) {
        NSOperationQueue.mainQueue.addOperationWithBlock { UIApplication.sharedApplication.idleTimerDisabled = on }
    }

    override fun batteryRestricted(): Boolean = false
    override fun openBatterySettings() = Unit
}
