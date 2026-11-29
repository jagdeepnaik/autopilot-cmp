package com.jagdeep.autopilot.platform

import com.jagdeep.home.data.SqliteCourseAnswerBanks
import com.jagdeep.home.domain.CourseAnswerBankStore
import java.io.File

/** Q&A lives only in the routine SQLite files under `~/.autopilot/databases/qa`, seeded from the bundled ones. */
internal actual fun createCourseAnswerBankStore(): CourseAnswerBankStore = SqliteCourseAnswerBanks(
    databaseFolder = File(System.getProperty("user.home"), ".autopilot/databases/qa"),
    bundledDatabase = { name -> object {}.javaClass.getResourceAsStream("/qa-routines/$name") },
    showFolder = { folder -> kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { java.awt.Desktop.getDesktop().open(folder) } },
)
