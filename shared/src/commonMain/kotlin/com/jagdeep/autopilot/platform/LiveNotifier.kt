package com.jagdeep.autopilot.platform

import com.jagdeep.monitor.live.domain.LiveQuestion
import kotlinx.coroutines.flow.StateFlow

/** The phone's part of live assessments: the ringing question, and what keeps the app connected in the background. */
internal interface LiveNotifier {
    /** Shows [question] and rings; called again to ring again. */
    fun ask(question: LiveQuestion, person: String)
    fun answered(questionId: String)

    /** A run on a computer needs the person, stopped moving or failed (owner request, 4 December 2026); shown once. */
    fun runAlert(runId: String, title: String, text: String)
    fun clearAsks()

    /** Whether this phone can stay connected with the app closed at all (not iPhone, which has no push service here). */
    val canRunInBackground: Boolean

    /** Starts or stops staying connected; false when the phone refused to start it now. */
    fun setRunning(running: Boolean, text: String): Boolean
    fun showStatus(text: String, assessmentRunning: Boolean)

    /** Counts each time the person closed the monitoring notification (its Close button, or swiping it away). */
    val closes: StateFlow<Int> get() = NEVER_CLOSED

    /** Keeps the display on while the app is on screen, where locking the phone would end the connection. */
    fun keepScreenOn(on: Boolean) = Unit

    fun batteryRestricted(): Boolean
    fun openBatterySettings()

    /** True while the app is on screen. */
    val onScreen: StateFlow<Boolean>
}

private val NEVER_CLOSED: StateFlow<Int> = kotlinx.coroutines.flow.MutableStateFlow(0)

/** When a live assessment's notification was last tapped (0: never). */
internal expect fun openLiveRequests(): StateFlow<Long>

/** Null where live assessments aren't offered (desktop). */
internal expect fun createLiveNotifier(): LiveNotifier?
