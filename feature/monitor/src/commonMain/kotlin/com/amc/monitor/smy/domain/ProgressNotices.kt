package com.amc.monitor.smy.domain

import kotlinx.serialization.Serializable

// The important progress points a phone notifies (owner decision, 2 December 2026), found by comparing what AMC says
// now with what this phone saw last. Videos, quizzes and repeated checks are never notified.

/** What was last seen of one profile. */
@Serializable
data class SeenProgress(val assessments: Int, val certificates: Int, val finished: Boolean)

/** One notification: [id] is the same for the same person, so a newer one replaces the older. */
data class ProgressNotice(val id: Int, val title: String, val text: String)

fun SmyProfile.seen() = SeenProgress(assessmentsPassed, certificatesSaved, status == SmyStatus.Finished)

/**
 * The notices for [profiles] since [before] (by profile id). Null [before] is the first look: nothing is notified, and
 * neither is a profile seen for the first time, so old progress never arrives as news. Figures that went down (a
 * corrected record) are not news either.
 */
fun progressNotices(before: Map<String, SeenProgress>?, profiles: List<SmyProfile>): List<ProgressNotice> {
    if (before == null) return emptyList()
    return profiles.mapNotNull { profile ->
        val last = before[profile.id] ?: return@mapNotNull null
        val now = profile.seen()
        val parts = listOfNotNull(
            "All $SMY_MODULE_COUNT modules finished".takeIf { now.finished && !last.finished },
            passed(now.assessments, now.assessments - last.assessments),
            saved(now.certificates, now.certificates - last.certificates),
        )
        if (parts.isEmpty()) {
            null
        } else {
            ProgressNotice(
                profile.id.hashCode(),
                profile.displayName,
                parts.joinToString(" · "),
            )
        }
    }
}

private fun passed(total: Int, more: Int) = when {
    more <= 0 -> null
    more == 1 -> "Assessment passed ($total of $SMY_MODULE_COUNT)"
    else -> "$more assessments passed ($total of $SMY_MODULE_COUNT)"
}

private fun saved(total: Int, more: Int) = when {
    more <= 0 -> null
    more == 1 -> "Certificate saved ($total of $SMY_MODULE_COUNT)"
    else -> "$more certificates saved ($total of $SMY_MODULE_COUNT)"
}
