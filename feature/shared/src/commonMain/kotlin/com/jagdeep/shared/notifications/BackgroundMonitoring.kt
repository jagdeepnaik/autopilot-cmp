package com.jagdeep.shared.notifications

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Keeps live assessments connected while the app isn't on screen (09_LIVE_ASSESSMENT_API.md). */
interface BackgroundMonitoring {
    val state: StateFlow<BackgroundMonitoringState>
    fun setEnabled(enabled: Boolean)

    /** The Live tab was shown: monitoring starts then, not when the app opens (owner request, 7 December 2026). */
    fun liveShown() = Unit

    /** Opens the phone's battery settings for this app. */
    fun openBatterySettings()
}

data class BackgroundMonitoringState(
    /** False where the phone can't stay connected with the app closed (iPhone): the choice isn't offered. */
    val offered: Boolean = true,
    val enabled: Boolean = false,
    /** The phone may stop the app to save battery. */
    val batteryRestricted: Boolean = false,
    /** Why it can't run now, in words. */
    val problem: String? = null,
)

object NoBackgroundMonitoring : BackgroundMonitoring {
    override val state: StateFlow<BackgroundMonitoringState> = MutableStateFlow(BackgroundMonitoringState())
    override fun setEnabled(enabled: Boolean) = Unit
    override fun openBatterySettings() = Unit
}
