package com.amc.monitor.smy.data

import com.amc.monitor.data.ApiSmyModule
import com.amc.monitor.data.ApiSmyProfile
import com.amc.monitor.data.SmyApi
import com.amc.monitor.kit.AppResult
import com.amc.monitor.kit.PageInfo
import com.amc.monitor.kit.Paged
import com.amc.monitor.kit.map
import com.amc.monitor.kit.onSuccess
import com.amc.monitor.smy.domain.SmyComputer
import com.amc.monitor.smy.domain.SmyCounts
import com.amc.monitor.smy.domain.SmyModule
import com.amc.monitor.smy.domain.SmyProfile
import com.amc.monitor.smy.domain.SmyProfilePage
import com.amc.monitor.smy.domain.SmyRepository
import com.amc.monitor.smy.domain.SmySort
import com.amc.monitor.smy.domain.SmySource
import com.amc.monitor.smy.domain.SmyStatus

class AmcSmyRepository(private val api: SmyApi) : SmyRepository {
    // The profiles listed this session, so a profile's screen can show its heading without waiting.
    private val listed = mutableMapOf<String, SmyProfile>()

    override suspend fun profiles(
        query: String?,
        status: SmyStatus,
        sort: SmySort,
        computer: String?,
        page: Int,
    ): AppResult<SmyProfilePage> = api.profiles(query, status.code, sort.code, computer, page).map { result ->
        SmyProfilePage(
            Paged(result.profiles.map { it.toProfile() }, PageInfo(result.page, result.pageSize, result.total)),
            SmyCounts(result.counts.all, result.counts.notStarted, result.counts.inProgress, result.counts.finished),
            everyone = result.scope == "all",
            computers = result.machines.map { SmyComputer(it.id, it.label, it.platform) },
        )
    }.onSuccess { page -> page.profiles.items.forEach { listed[it.id] = it } }

    override fun known(id: String): SmyProfile? = listed[id]

    override suspend fun profile(id: String): AppResult<SmyProfile> = api.profile(id).map { it.profile.toProfile() }
}

internal fun ApiSmyProfile.toProfile() = SmyProfile(
    id = id,
    displayName = displayName,
    status = SmyStatus.of(status),
    progress = progress.coerceIn(0, 100),
    modulesComplete = modulesComplete,
    videosCompleted = videosCompleted,
    videosTotal = videosTotal,
    assessmentsPassed = assessmentsPassed,
    certificatesSaved = certificatesSaved,
    lastCheckedAt = lastCheckedAt,
    lastSyncedAt = lastSyncedAt,
    sources = sources.map { SmySource(it.accountName, it.machineLabel, it.platform, it.lastSyncedAt) },
    modules = modules.map { it.toModule() },
)

internal fun ApiSmyModule.toModule() = SmyModule(
    module = module,
    videosCompleted = videosCompleted,
    videosTotal = videosTotal,
    quizzesCompleted = quizzesCompleted,
    quizzesTotal = quizzesTotal,
    assessmentPassed = assessmentPassed,
    assessmentBestScore = assessmentBestScore,
    certificateSaved = certificateSaved,
    complete = complete,
    quizAnswersLearned = quizAnswersLearned,
    assessmentAttempts = assessmentAttempts,
    progress = progress.coerceIn(0, 100),
    checkedAt = checkedAt,
)
