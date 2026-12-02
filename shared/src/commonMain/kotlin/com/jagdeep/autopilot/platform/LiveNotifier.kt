package com.jagdeep.autopilot.platform

import com.jagdeep.monitor.live.domain.LiveQuestion
import kotlinx.coroutines.flow.StateFlow

/** The phone's part of live assessments: the ringing question, and what keeps the app connected in the background. */
internal interface LiveNotifier {
    /** Shows [question] and rings; called again to ring again. */
    fun ask(question: LiveQuestion, person: String)
    fun answered(questionId: String)
    fun clearAsks()

    /** Starts or stops staying connected; false when the phone refused to start it now. */
    fun setRunning(running: Boolean, text: String): Boolean
    fun showStatus(text: String, assessmentRunning: Boolean)

    fun batteryRestricted(): Boolean
    fun openBatterySettings()

    /** True while the app is on screen. */
    val onScreen: StateFlow<Boolean>
}

/** When a live assessment's notification was last tapped (0: never). */
internal expect fun openLiveRequests(): StateFlow<Long>

/** Null where live assessments aren't offered (desktop; iPhone until its own phase). */
internal expect fun createLiveNotifier(): LiveNotifier?
