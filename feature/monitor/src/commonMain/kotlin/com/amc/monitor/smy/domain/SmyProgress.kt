package com.amc.monitor.smy.domain

import com.amc.monitor.kit.AppResult
import com.amc.monitor.kit.Paged

// Sagar Mein Yog progress, combined on AMC from every AutoPilot account and computer (shared contract 08, owner
// decision 1 December 2026). On the phone a reviewer reads every profile; any other AutoPilot account only the
// profiles its own computers sent, with their combined progress.

/** Where a profile stands (contract 08, "Profiles and modules"), with the website's words. */
enum class SmyStatus(val code: String?, val label: String) {
    All(null, "All"),
    NotStarted("not_started", "Not started"),
    InProgress("in_progress", "In progress"),
    Finished("finished", "Finished"),
    ;

    companion object {
        fun of(code: String): SmyStatus = entries.firstOrNull { it.code == code } ?: InProgress
    }
}

/** How the list is ordered. */
enum class SmySort(val code: String, val label: String) {
    Progress("progress", "Lowest progress"),
    Name("name", "Name"),
    Checked("checked", "Last checked"),
}

/** An account and computer that sent a profile. */
data class SmySource(
    val accountName: String,
    val machineLabel: String,
    val platform: String,
    val lastSyncedAt: String?,
)

data class SmyModule(
    val module: String,
    val videosCompleted: Int,
    val videosTotal: Int,
    val quizzesCompleted: Int,
    val quizzesTotal: Int,
    val assessmentPassed: Boolean,
    val assessmentBestScore: Double?,
    val certificateSaved: Boolean,
    val complete: Boolean,
    /** 0 to 100. */
    val progress: Int,
    /** Null when AutoPilot never sent this module. */
    val checkedAt: String?,
    /** Quiz answers learned or corrected from the site's feedback, and assessment attempts (2 December 2026). */
    val quizAnswersLearned: Int = 0,
    val assessmentAttempts: Int = 0,
)

data class SmyProfile(
    val id: String,
    val displayName: String,
    val status: SmyStatus,
    /** 0 to 100. */
    val progress: Int,
    val modulesComplete: Int,
    val videosCompleted: Int,
    val videosTotal: Int,
    val assessmentsPassed: Int,
    val certificatesSaved: Int,
    val lastCheckedAt: String?,
    val lastSyncedAt: String?,
    val sources: List<SmySource>,
    /** Empty in a list; all ten in a profile read on its own. */
    val modules: List<SmyModule> = emptyList(),
)

/** How many profiles are in each status, for the filter's labels (they follow the search, not the filter). */
data class SmyCounts(val all: Long = 0, val notStarted: Long = 0, val inProgress: Long = 0, val finished: Long = 0) {
    fun of(status: SmyStatus): Long = when (status) {
        SmyStatus.All -> all
        SmyStatus.NotStarted -> notStarted
        SmyStatus.InProgress -> inProgress
        SmyStatus.Finished -> finished
    }
}

/** A computer that sent profiles the reader can see, to filter by. */
data class SmyComputer(val id: String, val label: String, val platform: String)

/** [everyone]: true for a reviewer (every profile); false for an account that sees only its own computers' profiles. */
data class SmyProfilePage(
    val profiles: Paged<SmyProfile>,
    val counts: SmyCounts,
    val everyone: Boolean = true,
    val computers: List<SmyComputer> = emptyList(),
)

/** The ten modules in Sagar Mein Yog's order (contract 08). */
const val SMY_MODULE_COUNT = 10

/** "Rita · AutoPilot on MacBook", one per source. */
fun SmySource.label(): String = listOf(accountName, machineLabel).filter(String::isNotBlank).joinToString(" · ")

/** "Not checked yet" when the module was never sent. */
const val NOT_CHECKED = "Not checked yet"

/** "90 %" or "No score". */
fun scoreLabel(score: Double?): String =
    score?.let { "${if (it % 1.0 == 0.0) it.toLong().toString() else it.toString()} %" } ?: "No score"

interface SmyRepository {
    /** [computer]: a [SmyComputer.id] to show only what it sent, or null for all. */
    suspend fun profiles(
        query: String?,
        status: SmyStatus,
        sort: SmySort,
        computer: String?,
        page: Int,
    ): AppResult<SmyProfilePage>

    /** A profile already listed this session, so its screen shows the heading at once. */
    fun known(id: String): SmyProfile?

    suspend fun profile(id: String): AppResult<SmyProfile>
}
