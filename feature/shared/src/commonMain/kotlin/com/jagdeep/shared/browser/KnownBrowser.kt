package com.jagdeep.shared.browser

/** A browser profile with AutoPilot Page Helper: its id, its name, whether it's checking in, and the course user seen. */
data class KnownBrowser(val id: String, val name: String, val connected: Boolean, val smyUser: String? = null)
