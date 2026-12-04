package com.jagdeep.autopilot.platform

/**
 * The Chrome or Edge profile name ("Your Chrome", "Work") of the browser whose Page Helper keeps [browserId], or null
 * where it can't be found (owner request, 4 December 2026: "Browser 2" was hard to tell apart). Desktop only.
 */
internal expect fun browserProfileName(browserId: String): String?
