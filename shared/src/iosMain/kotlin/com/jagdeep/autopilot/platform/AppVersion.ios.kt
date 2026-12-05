package com.jagdeep.autopilot.platform

import com.jagdeep.common.config.AppConfig

// Version and build, never the commit (owner request, 5 December 2026).
internal actual val appVersionName: String = shownVersion(MobileBuildInfo.BUILD_IDENTITY, AppConfig.APP_VERSION_NAME)
