package com.jagdeep.autopilot.platform

/** The version shown in About and the desktop status bar. */
internal expect val appVersionName: String

/** "1.23.2 (305)" from a build identity such as `1.23.2+build.305.gc04b0c7`; the plain version when it has no build. */
internal fun shownVersion(identity: String, fallback: String): String {
    val match = Regex("^(\\d+\\.\\d+\\.\\d+)\\+build\\.(\\d+)").find(identity) ?: return fallback
    return "${match.groupValues[1]} (${match.groupValues[2]})"
}
