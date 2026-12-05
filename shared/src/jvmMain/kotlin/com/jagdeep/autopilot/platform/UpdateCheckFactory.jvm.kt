package com.jagdeep.autopilot.platform

import com.jagdeep.home.data.amc.KtorAmcApi
import com.jagdeep.shared.update.NoUpdateCheck
import com.jagdeep.shared.update.UpdateCheck
import com.jagdeep.shared.update.UpdateChecker
import com.jagdeep.shared.update.buildNumberOf
import io.ktor.client.engine.cio.CIO
import kotlinx.coroutines.CoroutineScope

internal actual fun createUpdateCheck(scope: CoroutineScope): UpdateCheck {
    val url = amcBaseUrl()?.takeIf(KtorAmcApi::isAllowedBaseUrl) ?: return NoUpdateCheck
    val platform = desktopUpdatePlatform() ?: return NoUpdateCheck
    val api = KtorAmcApi(url, appBuildIdentity, CIO.create())
    return UpdateChecker(scope, buildNumberOf(appBuildIdentity), System::currentTimeMillis) { api.latestBuild(platform) }
}

/** The contract's platform name for this desktop, or null where AMC publishes nothing for it. */
internal fun desktopUpdatePlatform(osName: String = System.getProperty("os.name").orEmpty()): String? = when {
    osName.startsWith("Mac", ignoreCase = true) -> "macos"
    osName.startsWith("Windows", ignoreCase = true) -> "windows"
    osName.contains("Linux", ignoreCase = true) -> "linux"
    else -> null
}

internal actual fun withInAppUpdate(
    check: UpdateCheck,
    requests: com.jagdeep.shared.amc.AmcRequests,
    scope: CoroutineScope,
    busy: kotlinx.coroutines.flow.Flow<Boolean>,
    autoDownload: kotlinx.coroutines.flow.Flow<Boolean>,
    autoInstall: kotlinx.coroutines.flow.Flow<Boolean>,
): UpdateCheck {
    if (check === NoUpdateCheck) return check
    val platform = desktopUpdatePlatform() ?: return check
    return com.jagdeep.shared.update.AppUpdater(check, requests, DesktopUpdatePlatform(platform), buildNumberOf(appBuildIdentity), scope, busy, autoDownload, autoInstall)
}
