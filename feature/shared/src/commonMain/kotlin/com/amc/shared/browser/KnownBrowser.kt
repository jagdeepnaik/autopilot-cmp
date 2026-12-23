package com.amc.shared.browser

/**
 * A browser profile with AutoPilot Page Helper: its id, its name, whether it's checking in, the course user seen, and the
 * start delay last chosen for it, in minutes.
 */
data class KnownBrowser(
    val id: String,
    val name: String,
    val connected: Boolean,
    val smyUser: String? = null,
    val startDelayMinutes: Int = 0,
    /** The Page Helper version this browser last reported, while the app has been open. */
    val extensionVersion: String? = null,
    /** Ticked the last time a routine was started in several browsers. */
    val pickedLastTime: Boolean = false,
)
