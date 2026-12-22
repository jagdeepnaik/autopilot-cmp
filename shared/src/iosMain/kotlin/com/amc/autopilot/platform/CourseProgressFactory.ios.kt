package com.amc.autopilot.platform
import com.amc.home.domain.CourseProgressRepository
import com.amc.home.domain.NoCourseProgressRepository
internal actual fun createCourseProgressRepository(): CourseProgressRepository = NoCourseProgressRepository
