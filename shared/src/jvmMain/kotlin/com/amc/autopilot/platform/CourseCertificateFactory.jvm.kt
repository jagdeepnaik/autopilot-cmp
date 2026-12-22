package com.amc.autopilot.platform

import com.amc.home.data.DownloadsCourseCertificateStore
import com.amc.home.domain.CourseCertificateStore

internal actual fun createCourseCertificateStore(): CourseCertificateStore = DownloadsCourseCertificateStore()
