package com.amc.home.domain

/**
 * A system notification when a routine needs the person (owner request, 4 December 2026): the desktop shows it in the
 * notification centre so it's seen while working in another app. Sounds stay with [AssessmentAlerts].
 */
fun interface AttentionNotifier {
    fun notify(title: String, message: String)
}

/** No system notifications (phones, tests). */
val NoAttentionNotifier = AttentionNotifier { _, _ -> }

/** One "needs you" moment of a Sagar Mein Yog run: [key] changes only when it's a new moment, so it's shown once. */
internal data class AttentionMoment(val key: String, val title: String, val message: String)

/**
 * What a run needs from the person right now, most urgent first, or null. [who] names the run ("Ravi Kumar", later
 * also the browser); [noPhone] is why remote answering isn't ready, when the run asked a phone.
 */
internal fun attentionMoment(
    runner: CourseAutomationSession,
    who: String?,
    profileChoice: Boolean,
    remoteAssist: Boolean,
    noPhone: String?,
): AttentionMoment? {
    val suffix = who?.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()
    val module = runner.currentModule?.takeIf { it.isNotBlank() }
    runner.failure?.let { failure ->
        return AttentionMoment(
            "failure:${failure.token}",
            "Assessment not cleared$suffix",
            "${failure.module}: review the answers in AutoPilot" + if (failure.canRetry) ", then retry." else ".",
        )
    }
    runner.manualAnswer?.let { request ->
        return AttentionMoment(
            "manual:${request.token}",
            "Confirm an answer$suffix",
            "${request.question.take(160)} → ${request.answer.take(120)}",
        )
    }
    runner.attention?.let { key ->
        val question = runner.attentionQuestion?.take(200) ?: runner.detail
        return when {
            runner.remoteQuestion != null && noPhone != null -> AttentionMoment(
                "nophone:$key",
                "No phone is answering$suffix",
                "$question\nAnswer in Chrome, or $noPhone.",
            )

            runner.remoteQuestion != null -> AttentionMoment(
                "asked:$key",
                "Question sent to your phone$suffix",
                "$question\nAnswer on your phone or in Chrome.",
            )

            remoteAssist -> AttentionMoment("unknown:$key", "Answer needed$suffix", "$question\nAnswer it in Chrome.")

            else -> AttentionMoment(
                "unknown:$key",
                "Answer needed$suffix",
                "$question\nAnswer it in Chrome. Turn on \"Answer and monitor remotely\" to answer from your phone.",
            )
        }
    }
    runner.approval?.let { approval ->
        val (title, message) = when (approval.kind) {
            CourseApprovalKind.StartAssessment -> "Start the assessment?" to "${approval.module}: approve in AutoPilot."

            CourseApprovalKind.StartAssessmentPass ->
                "Start the assessments?" to
                    "All videos are done. Approve in AutoPilot."

            CourseApprovalKind.SubmitAssessment ->
                "Submit the assessment?" to
                    "${approval.module}: check and approve in AutoPilot."

            CourseApprovalKind.CertificateDownloaded ->
                "Save the certificate" to
                    "${approval.module}: download it in Chrome, then confirm in AutoPilot."
        }
        return AttentionMoment("approval:${approval.token}", title + suffix, message)
    }
    if (profileChoice) {
        return AttentionMoment(
            "profile:${module.orEmpty()}",
            "Choose the course profile$suffix",
            "Pick the Sagar Mein Yog profile in AutoPilot so progress is saved.",
        )
    }
    return null
}
