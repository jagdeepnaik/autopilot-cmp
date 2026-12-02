package com.jagdeep.autopilot.platform

import com.jagdeep.monitor.smy.domain.ProgressNotice

/** Shows progress notices on the phone and has the system check for them while the app is closed. */
internal interface ProgressNotifier {
    /** Whether the phone lets the app show notifications. */
    suspend fun allowed(): Boolean

    /** Opens the system's permission prompt; [onAnswered] runs once it was answered. */
    fun requestPermission(onAnswered: () -> Unit)

    /** Calls [onChange] each time the app comes to the front, when the permission may have changed. */
    fun watchPermission(onChange: () -> Unit)

    fun show(notice: ProgressNotice)

    /** Removes what is shown, for example when the setting is turned off or the account changes. */
    fun clear()

    /** Starts or stops the system's background checks (about every 15 minutes at most, as the phone decides). */
    fun setBackgroundChecks(on: Boolean)
}

/** Null on desktop, which has no progress notifications. */
internal expect fun createProgressNotifier(): ProgressNotifier?
