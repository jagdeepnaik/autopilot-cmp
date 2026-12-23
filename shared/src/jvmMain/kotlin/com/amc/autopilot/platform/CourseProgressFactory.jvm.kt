package com.amc.autopilot.platform
import com.amc.autopilot.database.room.learning.openLearningProgressStore
import com.amc.home.data.RoomCourseProgressRepository
import com.amc.home.domain.CourseProgressRepository
import java.io.File
internal actual fun createCourseProgressRepository(): CourseProgressRepository = RoomCourseProgressRepository(
    openLearningProgressStore(
        path = desktopDataPaths.file("databases", "autopilot.db").absolutePath,
        previousProgressPath = desktopDataPaths.file("databases", "course-progress.db").absolutePath,
    ),
)
