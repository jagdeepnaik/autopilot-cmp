package com.jagdeep.monitor.qa.domain

import com.jagdeep.monitor.kit.Paged

// Q&A review and the Q&A database (shared contract 01): the admin's view of what AutoPilot apps learned and what
// AMC serves them.

data class QaOption(val position: Int, val text: String)

data class QaAnswer(val text: String, val key: String)

/** A routine's Q&A bank (`smy`, `olp`, `seagull`, `marinesamraj`) and its approved entries. */
data class Bank(val key: String, val entryCount: Long) {
    val label: String get() = bankLabel(key)
}

/** The website's names for the bank keys (shared contract 01, "Banks and entries"). */
fun bankLabel(key: String): String = when (key) {
    "smy" -> "Sagar Mein Yog"
    "olp" -> "Ocean Learning Platform"
    "seagull" -> "Seagull CES"
    "marinesamraj" -> "MarineSamraj"
    else -> key
}

/** Where a submission stands in review; [key] is AMC's name. */
enum class ReviewStatus(val key: String, val label: String) {
    Pending("pending", "Waiting"),
    Conflict("conflict", "Disagree"),
    AutoAccepted("auto_accepted", "Added automatically"),
    Approved("approved", "Approved"),
    Rejected("rejected", "Rejected"),
    AlreadyKnown("already_known", "Already known"),
    ;

    companion object {
        fun of(key: String): ReviewStatus = entries.firstOrNull { it.key == key } ?: Pending
    }
}

/** An answer an AutoPilot app learned and sent for review. */
data class Submission(
    val id: String,
    val status: ReviewStatus,
    val bank: String,
    val bankName: String,
    val module: String,
    val question: String,
    val options: List<QaOption>,
    val answer: QaAnswer,
    val submitter: String?,
    val learnedAt: String?,
    val submittedAt: String?,
    val appVersion: String?,
    val rejectionReason: String?,
    /** AMC already has different approved answers for this question. */
    val conflict: Conflict?,
    /** AMC added it on its own: it disagreed with nothing. */
    val autoAccepted: Boolean = false,
    /** The approved entry for this question, when there is one. */
    val entryId: String? = null,
)

data class Conflict(val entryId: String, val approvedAnswers: List<QaAnswer>)

/** What can be wrong with an entry, as AMC finds it (shared contract 01, "Correcting the database"). */
enum class ProblemKind(val key: String, val label: String, val explanation: String) {
    NoAnswer("no_answer", "No answer", "The entry has no answer."),
    AnswerNotInOptions(
        "answer_not_in_options",
        "Answer not in the options",
        "An answer doesn't match any of the question's options.",
    ),
    DuplicateOptions("duplicate_options", "Repeated options", "Two options read the same."),
    ConflictingAnswers(
        "conflicting_answers",
        "Other banks disagree",
        "The same question has different answers elsewhere.",
    ),
    PendingConflict(
        "pending_conflict",
        "Disagreeing answer waiting",
        "A submission waiting for review disagrees with this entry's answers.",
    ),
    ;

    companion object {
        fun of(key: String): ProblemKind? = entries.firstOrNull { it.key == key }
    }
}

/** A row of the Q&A database list. */
data class EntrySummary(
    val id: String,
    val bank: String,
    val bankName: String,
    val module: String,
    val question: String,
    val retired: Boolean,
    val authoritative: Boolean,
    val answers: List<QaAnswer>,
    val problems: List<ProblemKind>,
    val revision: Long,
    val updatedAt: String?,
)

/** A bank's problem counts (the Q&A database's problem filter). */
data class BankProblems(
    val bank: String,
    val approvedEntries: Long,
    val problemEntries: Long,
    val kinds: Map<ProblemKind, Long>,
)

data class ProblemPage(val entries: Paged<EntrySummary>, val banks: List<BankProblems>)

data class Entry(
    val id: String,
    val bank: String,
    val bankName: String,
    val module: String,
    val question: String,
    val options: List<QaOption>,
    val answers: List<QaAnswer>,
    /** `bundled` (from AutoPilot's audited sources) or `learned` (approved from a submission). */
    val source: String,
    val retired: Boolean,
    val authoritative: Boolean,
    val revision: Long,
    val updatedAt: String?,
)

/** One problem of an entry, in words. */
data class EntryProblem(val kind: ProblemKind, val detail: String)

/** The same question elsewhere (another bank name, module or bank). */
data class RelatedEntry(val id: String, val place: String, val answers: List<QaAnswer>, val sameAnswers: Boolean)

/** One change in an entry's history. */
data class EntryChange(
    val id: String,
    val action: String,
    val actor: String?,
    val before: List<QaAnswer>,
    val after: List<QaAnswer>,
    val note: String?,
    val at: String?,
)

data class EntryDetail(
    val entry: Entry,
    /** The options that carry the current answers. */
    val answerPositions: List<Int>,
    val problems: List<EntryProblem>,
    val related: List<RelatedEntry>,
    val history: List<EntryChange>,
)

/** What a history line says was done. */
fun changeLabel(action: String): String = when (action) {
    "approve" -> "Approved a submission"
    "correct" -> "Corrected the answers"
    "retire" -> "Retired"
    "restore" -> "Restored"
    "reject_conflict" -> "Rejected a disagreeing answer"
    else -> action.replace('_', ' ').replaceFirstChar { it.uppercase() }
}

// Q&A copies (shared contract 06): where the AutoPilot apps' answers differ from AMC, counted across accounts.

/** Which differences the Copies tab shows; [key] is AMC's `kind`. */
enum class CopyKind(val key: String, val label: String) {
    Missing("missing", "No AMC answer yet"),
    Differs("differs", "Differs from AMC"),
}

/** An answer the copies give, as counts only: never which accounts gave it. */
data class CopyAnswer(val text: String, val key: String, val accounts: Int, val confirmed: Int)

/** Who decided a question last: the admin or a reviewer. [answerKey] null when AMC's answer was kept. */
data class CopyDecision(val byAdmin: Boolean, val answerKey: String?, val decidedAt: String?)

/** A question whose copies differ from AMC. */
data class CopyItem(
    val bank: String,
    val bankName: String,
    val module: String,
    val questionKey: String,
    val question: String,
    val options: List<QaOption>,
    /** AMC's approved answers; null when AMC has no approved entry for the question. */
    val amcAnswers: List<QaAnswer>?,
    val answers: List<CopyAnswer>,
    /** Accounts whose copy has this question. */
    val accounts: Int,
    val lastSeenAt: String?,
    val decision: CopyDecision?,
) {
    /** One item per question; the list's key. */
    val id: String get() = listOf(bank, bankName, module, questionKey).joinToString("\u0000")
}

/**
 * The decision as a sentence, as the website writes it: the answer chosen (by its text when known) or AMC's kept.
 */
fun CopyItem.decisionText(): String? {
    val decision = decision ?: return null
    val who = if (decision.byAdmin) "the admin" else "a reviewer"
    val key = decision.answerKey ?: return "Decided by $who: keep AMC's answer."
    val known = amcAnswers.orEmpty().firstOrNull { it.key == key }?.text
        ?: answers.firstOrNull { it.key == key }?.text
    return "Decided by $who: ${known ?: key}."
}
