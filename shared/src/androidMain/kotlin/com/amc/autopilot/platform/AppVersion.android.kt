package com.amc.autopilot.platform

import com.amc.common.config.AppConfig

// Version and build, never the commit (owner request, 5 December 2026).
internal actual val appVersionName: String = shownVersion(MobileBuildInfo.BUILD_IDENTITY, AppConfig.APP_VERSION_NAME)
