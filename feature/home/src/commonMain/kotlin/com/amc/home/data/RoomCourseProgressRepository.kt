package com.amc.home.data

import com.amc.autopilot.database.room.learning.LearningAccount
import com.amc.autopilot.database.room.learning.LearningProgressStore
import com.amc.autopilot.database.room.learning.LearningRecord
import com.amc.home.domain.CourseProgressRepository

class RoomCourseProgressRepository(private val store: LearningProgressStore) : CourseProgressRepository {
    override val available get() = store.available
    override fun accounts() = store.accounts()
    override suspend fun records(account: String) = store.records(account)
    override suspend fun save(account: LearningAccount, records: List<LearningRecord>) = store.save(account, records)
    override fun close() = store.close()
}
