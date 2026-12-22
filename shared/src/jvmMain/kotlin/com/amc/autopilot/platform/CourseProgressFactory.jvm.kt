package com.amc.autopilot.platform
import com.amc.home.domain.CourseProgressRepository
import com.amc.home.data.RoomCourseProgressRepository
import com.amc.persistence.room.learning.openLearningProgressStore
import java.io.File
internal actual fun createCourseProgressRepository(): CourseProgressRepository = RoomCourseProgressRepository(
    openLearningProgressStore(
        path = desktopDataPaths.file("databases","autopilot.db").absolutePath,
        previousProgressPath = desktopDataPaths.file("databases","course-progress.db").absolutePath,
    ))
