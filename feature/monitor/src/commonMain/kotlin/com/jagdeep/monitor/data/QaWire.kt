package com.jagdeep.monitor.data

import kotlinx.serialization.Serializable

// Q&A review and the Q&A database (shared contract 01, "Reviewing submissions" and "Correcting the database").

@Serializable
data class ApiQaOption(val position: Int, val text: String)

@Serializable
data class ApiQaAnswer(val text: String, val answerKey: String = "")

@Serializable
data class ApiBanks(val banks: List<ApiBank> = emptyList())

@Serializable
data class ApiBank(val bank: String, val revision: Long = 0, val entryCount: Long = 0)

@Serializable
data class ApiSubmissionPage(
    val submissions: List<ApiSubmission> = emptyList(),
    val page: Int = 1,
    val pageSize: Int = 20,
    val total: Long = 0,
)

@Serializable
data class ApiSubmission(
    val id: String,
    val status: String,
    val bank: String,
    val bankName: String = "",
    val module: String = "",
    val question: String = "",
    val options: List<ApiQaOption> = emptyList(),
    val answer: ApiQaAnswer,
    val submitterName: String? = null,
    val learnedAt: String? = null,
    val submittedAt: String? = null,
    val appVersion: String? = null,
    val rejectionReason: String? = null,
    val conflict: ApiConflict? = null,
    val autoAccepted: Boolean = false,
    val entryId: String? = null,
)

@Serializable
data class ApiConflict(val entryId: String, val approvedAnswers: List<ApiQaAnswer> = emptyList())

@Serializable
data class ApiRejectRequest(val reason: String? = null)

@Serializable
data class ApiNoteRequest(val note: String? = null)

@Serializable
data class ApiCorrectionRequest(val answerPositions: List<Int>, val note: String? = null)

@Serializable
data class ApiEntrySummary(
    val id: String,
    val bank: String,
    val bankName: String = "",
    val module: String = "",
    val question: String = "",
    val status: String = "approved",
    val authoritative: Boolean = false,
    val answers: List<ApiQaAnswer> = emptyList(),
    val problems: List<String> = emptyList(),
    val revision: Long = 0,
    val updatedAt: String? = null,
)

@Serializable
data class ApiEntryPage(
    val entries: List<ApiEntrySummary> = emptyList(),
    val page: Int = 1,
    val pageSize: Int = 20,
    val total: Long = 0,
)

@Serializable
data class ApiProblemPage(
    val entries: List<ApiEntrySummary> = emptyList(),
    val page: Int = 1,
    val pageSize: Int = 20,
    val total: Long = 0,
    val banks: List<ApiProblemBank> = emptyList(),
)

@Serializable
data class ApiProblemBank(
    val bank: String,
    val approvedEntries: Long = 0,
    val problemEntries: Long = 0,
    val kinds: Map<String, Long> = emptyMap(),
)

@Serializable
data class ApiEntry(
    val id: String,
    val bank: String,
    val bankName: String = "",
    val module: String = "",
    val question: String = "",
    val questionKey: String = "",
    val options: List<ApiQaOption> = emptyList(),
    val answers: List<ApiQaAnswer> = emptyList(),
    val source: String = "",
    val status: String = "approved",
    val authoritative: Boolean = false,
    val revision: Long = 0,
    val updatedAt: String? = null,
)

@Serializable
data class ApiEntryDetail(
    val entry: ApiEntry,
    val answerPositions: List<Int> = emptyList(),
    val problems: List<ApiEntryProblem> = emptyList(),
    val related: List<ApiRelatedEntry> = emptyList(),
    val history: List<ApiEntryChange> = emptyList(),
)

@Serializable
data class ApiEntryProblem(
    val kind: String,
    val answers: List<ApiQaAnswer> = emptyList(),
    val positions: List<List<Int>> = emptyList(),
    val entryIds: List<String> = emptyList(),
    val submissions: List<ApiPendingSubmission> = emptyList(),
)

@Serializable
data class ApiPendingSubmission(
    val id: String,
    val answer: ApiQaAnswer,
    val submitterName: String? = null,
    val submittedAt: String? = null,
)

@Serializable
data class ApiRelatedEntry(
    val id: String,
    val bank: String,
    val bankDisplayName: String = "",
    val bankName: String = "",
    val module: String = "",
    val authoritative: Boolean = false,
    val answers: List<ApiQaAnswer> = emptyList(),
    val sameAnswers: Boolean = true,
    val matchingPositions: List<Int> = emptyList(),
)

@Serializable
data class ApiEntryChange(
    val id: String,
    val action: String,
    val actorName: String? = null,
    val answersBefore: List<ApiQaAnswer> = emptyList(),
    val answersAfter: List<ApiQaAnswer> = emptyList(),
    val note: String? = null,
    val at: String? = null,
)

// Q&A copies (shared contract 06, "Comparing the copies" and "Deciding").

@Serializable
data class ApiCopyAnswer(
    val text: String,
    val answerKey: String = "",
    /** Accounts whose copy gives this answer; counts only, never which accounts. */
    val accounts: Int = 0,
    val confirmed: Int = 0,
)

@Serializable
data class ApiCopyAmc(val entryId: String, val answers: List<ApiQaAnswer> = emptyList())

/** [by]: `admin` or `reviewer`; [answerKey] null when AMC's answer was kept. */
@Serializable
data class ApiCopyDecision(val by: String = "admin", val answerKey: String? = null, val decidedAt: String? = null)

@Serializable
data class ApiCopyItem(
    val bank: String,
    val bankName: String = "",
    val module: String = "",
    val questionKey: String,
    val question: String = "",
    val options: List<ApiQaOption> = emptyList(),
    /** Null when AMC has no approved entry for the question. */
    val amc: ApiCopyAmc? = null,
    val answers: List<ApiCopyAnswer> = emptyList(),
    val accounts: Int = 0,
    val lastSeenAt: String? = null,
    val decision: ApiCopyDecision? = null,
)

@Serializable
data class ApiCopyPage(
    val items: List<ApiCopyItem> = emptyList(),
    val page: Int = 1,
    val pageSize: Int = 20,
    val total: Long = 0,
)

@Serializable
data class ApiCopyDecided(val entry: ApiEntry? = null, val decision: ApiCopyDecision? = null)
