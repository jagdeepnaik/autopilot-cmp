package com.amc.autopilot.platform

import com.amc.home.domain.CourseAnswerBankStore
import com.amc.home.domain.NoCourseAnswerBankStore

internal actual fun createCourseAnswerBankStore(): CourseAnswerBankStore = NoCourseAnswerBankStore
