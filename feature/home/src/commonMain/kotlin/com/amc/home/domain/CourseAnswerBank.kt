package com.amc.home.domain

import kotlinx.serialization.Serializable

@Serializable
data class CourseAnswer(val question: String, val options: List<String>, val answer: String? = null)

/** Local supplied answers only. No network lookup, AI inference or fuzzy matching. */
class CourseAnswerBank private constructor(private val modules: Map<String, List<CourseAnswer>>) {
    internal val questionCount: Int get() = modules.values.sumOf { it.size }

    /** Prefer [preferred] on conflicts, while retaining unique entries from [additional]. */
    internal fun mergedWith(additional: CourseAnswerBank): CourseAnswerBank {
        val result = preferredModulesCopy()
        val moduleNames = result.keys.associateBy(::normalize).toMutableMap()
        additional.modules.forEach { (module, entries) ->
            val outputModule = moduleNames.getOrPut(normalize(module)) {
                result[module] = mutableListOf()
                module
            }
            val outputEntries = result.getValue(outputModule)
            entries.forEach { candidate ->
                val key = candidate.questionKey()
                val index = outputEntries.indexOfFirst { it.questionKey() == key }
                if (index < 0) {
                    outputEntries += candidate
                } else if (outputEntries[index].answer == null &&
                    candidate.answer != null
                ) {
                    outputEntries[index] = candidate
                }
            }
        }
        return CourseAnswerBank(result.mapValues { it.value.toList() })
    }

    private fun preferredModulesCopy() = modules.mapValues { (_, entries) -> entries.toMutableList() }.toMutableMap()
    private fun CourseAnswer.questionKey() = normalize(question) to options.map(::optionText).sorted()

    internal fun withAnswer(title: String, answer: CourseAnswer): CourseAnswerBank? {
        val name = modules.keys.singleOrNull { normalize(it) == normalize(title) } ?: title
        val key = normalize(answer.question) to answer.options.map(::optionText).sorted()
        val questions = modules[name].orEmpty().filterNot {
            (normalize(it.question) to it.options.map(::optionText).sorted()) == key
        } + answer
        return of(modules + (name to questions))
    }
    internal fun module(title: String): List<CourseAnswer>? = modules.entries.singleOrNull {
        normalize(it.key) == normalize(title)
    }?.value

    internal fun answer(title: String, question: CourseQuestion): CourseOption? {
        val saved = entry(title, question) ?: return null
        val answer = saved.answer ?: return null
        return question.options.singleOrNull { optionText(it.text) == optionText(answer) && it.enabled && it.visible }
    }

    /** OLP's lesson title is not the APK course name, so use one unambiguous exact match across its bundled banks. */
    internal fun answerAny(question: CourseQuestion): CourseOption? {
        val actual = question.options.map { optionText(it.text) }
        if (actual.toSet().size != actual.size) return null
        val answers = modules.values.flatten().filter {
            normalize(it.question) == normalize(question.text) && it.options.size == actual.size &&
                it.options.map(::optionText).toSet() == actual.toSet()
        }.mapNotNull { it.answer }.map(::optionText).toSet()
        val answer = answers.singleOrNull() ?: return null
        return question.options.singleOrNull { optionText(it.text) == answer && it.enabled && it.visible }
    }

    internal fun entry(title: String, question: CourseQuestion): CourseAnswer? {
        val actual = question.options.map { optionText(it.text) }
        if (actual.toSet().size != actual.size) return null
        return module(title)?.singleOrNull {
            normalize(it.question) == normalize(question.text) &&
                it.options.size == actual.size && it.options.map(::optionText).toSet() == actual.toSet()
        }
    }

    companion object {
        /**
         * A bank built from [modules] (module title → its questions), read from a routine's Q&A database.
         * Null when the bank is unusable: no modules, duplicate module titles, a question without two to twenty
         * options, a saved answer that isn't one of its options, or more than [MAX_TEXT] characters of text in all
         * (an assessment snapshot stays bounded; a large reference collection is read straight from its database).
         */
        fun of(modules: Map<String, List<CourseAnswer>>): CourseAnswerBank? = runCatching {
            require(
                modules.entries.sumOf { (title, questions) ->
                    title.length.toLong() +
                        questions.sumOf { q ->
                            q.question.length.toLong() + q.options.sumOf { it.length.toLong() } +
                                (q.answer?.length ?: 0)
                        }
                } <=
                    MAX_TEXT,
            )
            require(modules.isNotEmpty() && modules.size <= 100)
            require(modules.keys.map(::normalize).toSet().size == modules.size)
            modules.forEach { (title, questions) ->
                require(title.isNotBlank() && questions.isNotEmpty() && questions.size <= 1000)
                questions.forEach { q ->
                    require(q.question.isNotBlank() && q.options.size in 2..20)
                    require(q.options.all { optionText(it).isNotBlank() })
                    q.answer?.let { answer ->
                        require(q.options.any { optionText(it) == optionText(answer) })
                    }
                }
            }
            val unique = modules.mapValues { (_, questions) ->
                questions.groupBy {
                    normalize(it.question) to it.options.map(::optionText).sorted()
                }.values.map { copies ->
                    val answers = copies.mapNotNull { it.answer?.let(::optionText) }.toSet()
                    require(answers.size <= 1)
                    val saved = copies.firstOrNull { it.answer != null } ?: copies.first()
                    // Duplicate choices cannot identify one radio option. Keep the question for
                    // manual review without rejecting every other answer in the bank.
                    saved.takeIf { q ->
                        q.answer == null || q.options.count { optionText(it) == optionText(q.answer) } == 1
                    } ?: saved.copy(answer = null)
                }
            }
            CourseAnswerBank(unique)
        }.getOrNull()

        private const val MAX_TEXT = 2_000_000L

        internal fun normalize(text: String) = text.replace('\u00a0', ' ')
            .replace('’', '\'').replace('‘', '\'').replace('“', '"').replace('”', '"')
            .replace(Regex("\\s+"), " ").trim().lowercase()

        /** Remove display-order labels without changing case or meaningful numbers such as 2.1. */
        internal fun optionLabel(text: String) = text.replace('\u00a0', ' ').trim()
            .replace(Regex("^\\d+[.)]\\s+"), "")

        internal fun optionText(text: String) = normalize(optionLabel(text))
    }
}

sealed interface AnswerBankSaveResult {
    data class Saved(val bank: CourseAnswerBank) : AnswerBankSaveResult
    data object Unavailable : AnswerBankSaveResult
    data object Conflict : AnswerBankSaveResult
    data object Invalid : AnswerBankSaveResult
}

interface CourseAnswerBankStore : com.amc.shared.answers.AnswerBankFiles {
    fun forName(name: String): CourseAnswerBankStore = this

    /**
     * True when the Q&A database that holds bank [name] is on this computer and complete: downloaded from AMC, or
     * kept from an earlier version that shipped it. Course routines refuse to start until it is. Quick enough to call
     * when a routine starts (a file check and, once per file, one small read).
     */
    fun databaseReady(name: String): Boolean = true
    suspend fun load(): CourseAnswerBank?
    suspend fun save(module: String, answer: CourseAnswer): AnswerBankSaveResult = AnswerBankSaveResult.Unavailable

    /** Collect a reference without materializing the entire growing bank as an assessment snapshot. */
    suspend fun saveReference(module: String, answer: CourseAnswer): Boolean =
        save(module, answer) is AnswerBankSaveResult.Saved
    suspend fun saveReviewed(module: String, answers: List<ReviewedAnswer>): AnswerBankSaveResult =
        AnswerBankSaveResult.Unavailable

    /**
     * Answers the user confirmed themselves: "Save and continue", or a review after an attempt.
     * Saved like [saveReviewed]; only these may be shared through AMC sync.
     */
    suspend fun saveConfirmed(module: String, answers: List<ReviewedAnswer>): AnswerBankSaveResult =
        saveReviewed(module, answers)

    /** Combines independent, size-limited bank files without weakening per-file validation. */
    suspend fun loadAll(names: List<String>): CourseAnswerBank? {
        var merged: CourseAnswerBank? = null
        for (name in names.distinct()) {
            val bank = forName(name).load() ?: continue
            merged = merged?.mergedWith(bank) ?: bank
        }
        return merged
    }
}
object NoCourseAnswerBankStore : CourseAnswerBankStore {
    override suspend fun load(): CourseAnswerBank? = null
}

@Serializable
internal data class CourseOption(
    val id: String,
    val text: String,
    val selected: Boolean = false,
    val enabled: Boolean = true,
    val visible: Boolean = true,
)

@Serializable
internal data class CourseQuestion(val id: String, val text: String, val options: List<CourseOption>)

@Serializable
internal data class CourseAssessment(
    val module: String,
    val questions: List<CourseQuestion> = emptyList(),
    val result: String? = null,
    val score: Double? = null,
    val next: String? = null,
    val submit: String? = null,
    val start: String? = null,
    val totalQuestions: Int? = null,
    val certificate: String? = null,
    val certificateClose: String? = null,
    val confirmSubmit: String? = null,
    val retry: String? = null,
    val quiz: Boolean = false,
    val practice: Boolean = false,
    val practiceCorrectAnswer: String? = null,
    val practiceFeedback: Boolean = false,
)

enum class CourseApprovalKind { StartAssessment, SubmitAssessment, StartAssessmentPass, CertificateDownloaded }
data class CourseApprovalRequest(val token: String, val kind: CourseApprovalKind, val module: String)
data class ManualAnswerRequest(
    val token: String,
    val module: String,
    val question: String,
    val options: List<String>,
    val answer: String,
    val previousAnswer: String? = null,
)
data class AssessmentReviewQuestion(
    val id: String,
    val question: String,
    val options: List<String>,
    val selectedAnswer: String?,
    val bankAnswer: String?,
)

/**
 * Where a learned answer came from (owner request, 5 December 2026), sent to AMC so its reviewers can weigh it: [kind]
 * is [QUIZ], [ASSESSMENT], [PHONE] or [BROWSER]; [name] is the quiz or assessment.
 */
data class AnswerOrigin(val kind: String, val name: String) {
    companion object {
        const val QUIZ = "quiz"
        const val ASSESSMENT = "assessment"
        const val PHONE = "phone"
        const val BROWSER = "browser"
    }
}
data class ReviewedAnswer(val answer: CourseAnswer, val previousAnswer: String?, val origin: AnswerOrigin? = null)
data class AssessmentFailureRequest(
    val token: String,
    val module: String,
    val canRetry: Boolean,
    val questions: List<AssessmentReviewQuestion> = emptyList(),
)
enum class AssessmentAlertKind { Question, Failure, Stalled }
fun interface AssessmentAlerts {
    fun play(kind: AssessmentAlertKind)
}
