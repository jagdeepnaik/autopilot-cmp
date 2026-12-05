package com.jagdeep.autopilot.platform

import com.jagdeep.shared.update.UpdateCheck
import kotlinx.coroutines.CoroutineScope

/**
 * AMC's public update check for this app's own platform (no sign-in): compares the published
 * build number with this build's. Desktop and Android; it never shows an error.
 */
internal expect fun createUpdateCheck(scope: CoroutineScope): UpdateCheck

/**
 * [check] plus the in-app update (02_DIAGNOSTICS_AND_DOWNLOADS_API.md, "In-app update") where this platform installs
 * its own updates (desktop and Android); [check] itself elsewhere. [busy] is true while a routine runs or a start
 * waits, when nothing is installed.
 */
internal expect fun withInAppUpdate(
    check: UpdateCheck,
    requests: com.jagdeep.shared.amc.AmcRequests,
    scope: CoroutineScope,
    busy: kotlinx.coroutines.flow.Flow<Boolean>,
    autoDownload: kotlinx.coroutines.flow.Flow<Boolean>,
    autoInstall: kotlinx.coroutines.flow.Flow<Boolean>,
): UpdateCheck
