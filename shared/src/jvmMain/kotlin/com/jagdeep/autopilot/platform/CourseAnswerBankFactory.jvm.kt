package com.jagdeep.autopilot.platform

import com.jagdeep.home.data.SqliteCourseAnswerBanks
import com.jagdeep.home.domain.CourseAnswerBankStore
import java.io.File

/**
 * Q&A lives only in the routine SQLite files under `~/.autopilot/databases/qa`. None ships with the app (owner
 * decision, 29 November 2026): they are downloaded from Cosmos after sign-in, or kept from an earlier version.
 */
internal actual fun createCourseAnswerBankStore(): CourseAnswerBankStore = SqliteCourseAnswerBanks(
    databaseFolder = File(System.getProperty("user.home"), ".autopilot/databases/qa"),
    showFolder = { folder -> kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { java.awt.Desktop.getDesktop().open(folder) } },
)
