package com.jagdeep.monitor.data

import kotlinx.serialization.Serializable

// Sagar Mein Yog progress (shared contract 08, "Reading progress in AutoPilot").

@Serializable
data class ApiSmySource(
    val accountId: String = "",
    val accountName: String = "",
    val machineId: String = "",
    val machineLabel: String = "",
    val platform: String = "",
    val lastSyncedAt: String? = null,
)

@Serializable
data class ApiSmyModule(
    val module: String,
    val videosCompleted: Int = 0,
    val videosTotal: Int = 0,
    val quizzesCompleted: Int = 0,
    val quizzesTotal: Int = 0,
    val assessmentPassed: Boolean = false,
    val assessmentBestScore: Double? = null,
    val certificateSaved: Boolean = false,
    val complete: Boolean = false,
    val progress: Int = 0,
    val checkedAt: String? = null,
    val quizAnswersLearned: Int = 0,
    val assessmentAttempts: Int = 0,
)

/** A `ProfileSummary`; a `ProfileDetail` also carries [modules]. */
@Serializable
data class ApiSmyProfile(
    val id: String,
    val displayName: String = "",
    val status: String = "not_started",
    val progress: Int = 0,
    val modulesComplete: Int = 0,
    val videosCompleted: Int = 0,
    val videosTotal: Int = 0,
    val assessmentsPassed: Int = 0,
    val certificatesSaved: Int = 0,
    val lastCheckedAt: String? = null,
    val lastSyncedAt: String? = null,
    val sources: List<ApiSmySource> = emptyList(),
    val modules: List<ApiSmyModule> = emptyList(),
)

@Serializable
data class ApiSmyCounts(val all: Long = 0, val notStarted: Long = 0, val inProgress: Long = 0, val finished: Long = 0)

@Serializable
data class ApiSmyProfilePage(
    val profiles: List<ApiSmyProfile> = emptyList(),
    val page: Int = 1,
    val pageSize: Int = 20,
    val total: Long = 0,
    val counts: ApiSmyCounts = ApiSmyCounts(),
    /** `all` for a reviewer, `own` for any other AutoPilot account. */
    val scope: String = "own",
    val machines: List<ApiSmyMachine> = emptyList(),
)

@Serializable
data class ApiSmyMachine(val id: String, val label: String = "", val platform: String = "")

@Serializable
data class ApiSmyProfileEnvelope(val profile: ApiSmyProfile)
