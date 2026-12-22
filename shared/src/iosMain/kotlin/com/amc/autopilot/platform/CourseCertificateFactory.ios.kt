package com.amc.autopilot.platform

import com.amc.home.domain.CourseCertificateStore
import com.amc.home.domain.NoCourseCertificateStore

internal actual fun createCourseCertificateStore(): CourseCertificateStore = NoCourseCertificateStore
