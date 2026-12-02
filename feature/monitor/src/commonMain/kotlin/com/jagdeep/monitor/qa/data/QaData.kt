package com.jagdeep.monitor.qa.data

import com.jagdeep.monitor.kit.AppResult
import com.jagdeep.monitor.kit.map
import com.jagdeep.monitor.data.CopyQuestion
import com.jagdeep.monitor.data.EntrySearch
import com.jagdeep.monitor.data.QaApi
import com.jagdeep.monitor.data.ApiCopyItem
import com.jagdeep.monitor.data.ApiEntryDetail
import com.jagdeep.monitor.data.ApiEntrySummary
import com.jagdeep.monitor.data.ApiQaAnswer
import com.jagdeep.monitor.data.ApiSubmission
import com.jagdeep.monitor.qa.domain.Bank
import com.jagdeep.monitor.qa.domain.BankProblems
import com.jagdeep.monitor.qa.domain.Conflict
import com.jagdeep.monitor.qa.domain.CopiesViewModel
import com.jagdeep.monitor.qa.domain.CopyAnswer
import com.jagdeep.monitor.qa.domain.CopyDecision
import com.jagdeep.monitor.qa.domain.CopyItem
import com.jagdeep.monitor.qa.domain.CopyKind
import com.jagdeep.monitor.qa.domain.DatabaseViewModel
import com.jagdeep.monitor.qa.domain.Entry
import com.jagdeep.monitor.qa.domain.EntryChange
import com.jagdeep.monitor.qa.domain.EntryDetail
import com.jagdeep.monitor.qa.domain.EntryProblem
import com.jagdeep.monitor.qa.domain.EntrySummary
import com.jagdeep.monitor.qa.domain.EntryViewModel
import com.jagdeep.monitor.qa.domain.ProblemKind
import com.jagdeep.monitor.qa.domain.ProblemPage
import com.jagdeep.monitor.qa.domain.QaAnswer
import com.jagdeep.monitor.qa.domain.QaOption
import com.jagdeep.monitor.qa.domain.QaRepository
import com.jagdeep.monitor.qa.domain.RelatedEntry
import com.jagdeep.monitor.qa.domain.ReviewStatus
import com.jagdeep.monitor.qa.domain.ReviewViewModel
import com.jagdeep.monitor.qa.domain.Submission
import com.jagdeep.monitor.qa.domain.bankLabel
import com.jagdeep.monitor.kit.PageInfo
import com.jagdeep.monitor.kit.Paged

class AmcQaRepository(private val api: QaApi) : QaRepository {
    override suspend fun banks(): AppResult<List<Bank>> = api.banks().map { list ->
        list.banks.map { Bank(it.bank, it.entryCount) }
    }

    override suspend fun submissions(status: ReviewStatus, bank: String?, page: Int): AppResult<Paged<Submission>> =
        api.submissions(status.key, bank, page).map { result ->
            Paged(result.submissions.map { it.toSubmission() }, PageInfo(result.page, result.pageSize, result.total))
        }

    override suspend fun approve(id: String) = api.approve(id)

    override suspend fun reject(id: String, reason: String?) = api.reject(id, reason)

    override suspend fun search(
        bank: String?,
        query: String?,
        problem: ProblemKind?,
        retired: Boolean?,
        page: Int,
    ): AppResult<Paged<EntrySummary>> {
        val status = when (retired) {
            true -> "retired"
            false -> "approved"
            null -> null
        }
        return api.entries(EntrySearch(bank, query, problem?.key, status, page)).map { result ->
            Paged(result.entries.map { it.toSummary() }, PageInfo(result.page, result.pageSize, result.total))
        }
    }

    override suspend fun problems(bank: String?, kind: ProblemKind?, page: Int): AppResult<ProblemPage> =
        api.problems(bank, kind?.key, page).map { result ->
            ProblemPage(
                entries = Paged(
                    result.entries.map {
                        it.toSummary()
                    },
                    PageInfo(result.page, result.pageSize, result.total),
                ),
                banks = result.banks.map { counts ->
                    BankProblems(
                        bank = counts.bank,
                        approvedEntries = counts.approvedEntries,
                        problemEntries = counts.problemEntries,
                        kinds = counts.kinds.mapNotNull { (key, count) ->
                            ProblemKind.of(key)?.let { it to count }
                        }.toMap(),
                    )
                },
            )
        }

    override suspend fun entry(id: String): AppResult<EntryDetail> = api.entry(id).map { it.toDetail() }

    override suspend fun correct(id: String, answerPositions: List<Int>, note: String?): AppResult<EntryDetail> =
        api.correct(id, answerPositions, note).map { it.toDetail() }

    override suspend fun retire(id: String, note: String?) = api.retire(id, note)

    override suspend fun restore(id: String, note: String?) = api.restore(id, note)

    override suspend fun copies(bank: String?, kind: CopyKind?, page: Int): AppResult<Paged<CopyItem>> =
        api.copies(bank, kind?.key, page).map { result ->
            Paged(result.items.map { it.toCopyItem() }, PageInfo(result.page, result.pageSize, result.total))
        }

    override suspend fun decide(item: CopyItem, answerKey: String?, note: String?): AppResult<Unit> =
        api.decide(CopyQuestion(item.bank, item.bankName, item.module, item.questionKey), answerKey, note).map { }
}

internal fun ApiQaAnswer.toAnswer() = QaAnswer(text, answerKey)

internal fun ApiSubmission.toSubmission() = Submission(
    id = id,
    status = ReviewStatus.of(status),
    bank = bank,
    bankName = bankName,
    module = module,
    question = question,
    options = options.sortedBy { it.position }.map { QaOption(it.position, it.text) },
    answer = answer.toAnswer(),
    submitter = submitterName,
    learnedAt = learnedAt,
    submittedAt = submittedAt,
    appVersion = appVersion,
    rejectionReason = rejectionReason,
    conflict = conflict?.let { Conflict(it.entryId, it.approvedAnswers.map { answer -> answer.toAnswer() }) },
    autoAccepted = autoAccepted,
    entryId = entryId,
)

internal fun ApiCopyItem.toCopyItem() = CopyItem(
    bank = bank,
    bankName = bankName,
    module = module,
    questionKey = questionKey,
    question = question,
    options = options.sortedBy { it.position }.map { QaOption(it.position, it.text) },
    amcAnswers = amc?.answers?.map { it.toAnswer() },
    answers = answers.map { CopyAnswer(it.text, it.answerKey, it.accounts, it.confirmed) },
    accounts = accounts,
    lastSeenAt = lastSeenAt,
    decision = decision?.let {
        CopyDecision(byAdmin = it.by == "admin", answerKey = it.answerKey, decidedAt = it.decidedAt)
    },
)

internal fun ApiEntrySummary.toSummary() = EntrySummary(
    id = id,
    bank = bank,
    bankName = bankName,
    module = module,
    question = question,
    retired = status == "retired",
    authoritative = authoritative,
    answers = answers.map { it.toAnswer() },
    problems = problems.mapNotNull { ProblemKind.of(it) },
    revision = revision,
    updatedAt = updatedAt,
)

internal fun ApiEntryDetail.toDetail(): EntryDetail {
    val optionText = entry.options.associate { it.position to it.text }
    fun positions(list: List<Int>) = list.joinToString(", ") { "option $it (${optionText[it].orEmpty()})" }
    return EntryDetail(
        entry = Entry(
            id = entry.id,
            bank = entry.bank,
            bankName = entry.bankName,
            module = entry.module,
            question = entry.question,
            options = entry.options.sortedBy { it.position }.map { QaOption(it.position, it.text) },
            answers = entry.answers.map { it.toAnswer() },
            source = entry.source,
            retired = entry.status == "retired",
            authoritative = entry.authoritative,
            revision = entry.revision,
            updatedAt = entry.updatedAt,
        ),
        answerPositions = answerPositions,
        problems = problems.mapNotNull { problem ->
            val kind = ProblemKind.of(problem.kind) ?: return@mapNotNull null
            val detail = when (kind) {
                ProblemKind.AnswerNotInOptions ->
                    "Not among the options: " +
                        problem.answers.joinToString { "“${it.text}”" }

                ProblemKind.DuplicateOptions ->
                    "The same text: " +
                        problem.positions.joinToString("; ") { positions(it) }

                ProblemKind.ConflictingAnswers -> "${problem.entryIds.size} other entries have different answers."

                ProblemKind.PendingConflict -> problem.submissions.joinToString("; ") {
                    "“${it.answer.text}” from ${it.submitterName ?: "an app"}"
                }

                ProblemKind.NoAnswer -> kind.explanation
            }
            EntryProblem(kind, detail)
        },
        related = related.map {
            RelatedEntry(
                id = it.id,
                place = listOf(
                    it.bankDisplayName.ifEmpty {
                        bankLabel(it.bank)
                    },
                    it.bankName,
                    it.module,
                )
                    .filter(String::isNotBlank)
                    .joinToString(" · "),
                answers = it.answers.map { answer -> answer.toAnswer() },
                sameAnswers = it.sameAnswers,
            )
        },
        history = history.map {
            EntryChange(
                id = it.id,
                action = it.action,
                actor = it.actorName,
                before = it.answersBefore.map { answer -> answer.toAnswer() },
                after = it.answersAfter.map { answer -> answer.toAnswer() },
                note = it.note,
                at = it.at,
            )
        },
    )
}
