package com.jagdeep.autopilot.platform

import com.jagdeep.shared.update.NoUpdateCheck
import com.jagdeep.shared.update.UpdateCheck
import kotlinx.coroutines.CoroutineScope

// iOS builds are installed outside AMC (no installable file is published).
internal actual fun createUpdateCheck(scope: CoroutineScope): UpdateCheck = NoUpdateCheck

internal actual fun withInAppUpdate(
    check: UpdateCheck,
    requests: com.jagdeep.shared.amc.AmcRequests,
    scope: CoroutineScope,
    busy: kotlinx.coroutines.flow.Flow<Boolean>,
    autoDownload: kotlinx.coroutines.flow.Flow<Boolean>,
    autoInstall: kotlinx.coroutines.flow.Flow<Boolean>,
): UpdateCheck = check
