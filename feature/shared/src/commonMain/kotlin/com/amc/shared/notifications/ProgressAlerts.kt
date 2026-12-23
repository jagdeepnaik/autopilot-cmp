package com.amc.shared.notifications

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Phone notifications for the important SMY progress points (owner decision, 2 December 2026; Android and iPhone only):
 * an assessment passed, a certificate saved, a person finished. The setting shows and changes this.
 */
interface ProgressAlerts {
    val state: StateFlow<ProgressAlertsState>

    /** Turning it on also asks the phone for its notification permission when needed. */
    fun setEnabled(enabled: Boolean)

    /** Opens the phone's own prompt (or does nothing where it was already answered). */
    fun requestPermission()

    /** Reads the phone's permission again, for example when the app comes back to the front. */
    fun refreshPermission()
}

data class ProgressAlertsState(
    /** False on desktop, which has no such setting. */
    val available: Boolean = false,
    val enabled: Boolean = true,
    /** The phone lets AutoPilot show notifications. */
    val allowed: Boolean = true,
)

object NoProgressAlerts : ProgressAlerts {
    override val state: StateFlow<ProgressAlertsState> = MutableStateFlow(ProgressAlertsState())
    override fun setEnabled(enabled: Boolean) = Unit
    override fun requestPermission() = Unit
    override fun refreshPermission() = Unit
}

/** The setting's explanation, with what to do when the phone blocks notifications. */
fun ProgressAlertsState.explanation(): String = if (enabled && !allowed) {
    "AutoPilot can't show notifications yet. Tap Allow, or allow them in the phone's settings."
} else {
    "When someone passes an assessment, a certificate is saved, or all 10 modules are finished."
}
