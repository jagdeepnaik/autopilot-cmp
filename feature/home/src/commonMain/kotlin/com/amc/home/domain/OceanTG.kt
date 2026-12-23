package com.amc.home.domain

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

const val OCEANTG_ANSWER_BANK = "oceantg-v1"
val OLP_BUNDLED_ANSWER_BANKS = (1..6).map { "olp-apk-${it.toString().padStart(2, '0')}-v1" }

/** Ocean Learning Platform routine. It deliberately stops before the final assessment. */
@Serializable
@SerialName("oceanTG")
data class OceanTGRoutine(
    override val id: String,
    override val name: String,
    val waitAfterClickMillis: Long = 2_000,
    val answerPracticeQuestions: Boolean = true,
    // Stored and exported under its earlier key, so older routine files and older app versions still read it.
    @kotlinx.serialization.SerialName("answerBankFile") val answerBank: String = OCEANTG_ANSWER_BANK,
    val courseCodes: List<String> = emptyList(),
) : Routine {
    override val kind: RoutineKind get() = RoutineKind.OceanTG
}

@Serializable
internal data class OceanChapter(val id: String, val title: String, val status: String)

@Serializable
internal data class OceanPracticeOption(val id: String, val text: String, val selected: Boolean = false)

@Serializable
internal data class OceanPracticeQuestion(
    val text: String,
    val options: List<OceanPracticeOption>,
    val feedback: String? = null,
    val correctAnswer: String? = null,
)

/** A small semantic view of the Ocean page; no page HTML crosses the local bridge. */
@Serializable
internal data class OceanReading(
    val type: String = "oceanReading",
    val session: String,
    val document: String,
    val top: Boolean,
    val courseTitle: String = "",
    val courseCode: String? = null,
    val profileName: String? = null,
    val path: String = "",
    val results: List<OceanChapter> = emptyList(),
    val chapters: List<OceanChapter> = emptyList(),
    val chapterTitle: String? = null,
    val slide: Int? = null,
    val slideCount: Int? = null,
    val media: String = "none",
    val finished: Boolean = false,
    val practice: OceanPracticeQuestion? = null,
    /** Whether a chapter player's "Next page" is on this page; null from an older helper (then any frame counts). */
    val hasNext: Boolean? = null,
)

@Serializable
internal data class OceanAction(val request: Long, val document: String, val kind: String, val target: String? = null)

@Serializable
internal data class OceanActionAck(val type: String, val session: String, val request: Long, val success: Boolean)

@Serializable
internal data class OceanCommand(val session: String, val action: OceanAction? = null)

data class OceanProgress(
    val detail: String = "Waiting for Ocean Learning Platform",
    val chapter: String? = null,
    val slide: Int? = null,
    val slideCount: Int? = null,
    val completed: Boolean = false,
)

/** Makes decisions only from the semantic reading sent by the page helper. */
internal class OceanTGSession(
    val session: String,
    private val answerPracticeQuestions: Boolean,
    private val courseCodes: List<String>,
    private val now: () -> Long = { 0L },
) {
    private var request = 0L
    private var pending: OceanAction? = null
    private var answers: CourseAnswerBank? = null
    private var profile: com.amc.autopilot.database.room.learning.LearningAccount? = null
    private var currentCode: String? = null
    private var currentCourse: String = ""

    /** When a chapter player last reported; the course page underneath it is then left alone. */
    private var playerSeenAt: Long? = null

    /** The chapter last opened and when, so a slow player isn't opened again and again. */
    private var opened: Pair<String, Long>? = null
    private val savedRecordKeys = mutableSetOf<String>()
    internal val pendingRecords = linkedMapOf<String, OceanCompletion>()
    var progress = OceanProgress()
        private set
    val action: OceanAction? get() = pending

    fun configureAnswers(bank: CourseAnswerBank?) {
        answers = bank
    }

    /** Told of every practice-answer lookup (hit or miss), for the run log; never changes a decision. */
    var onAnswerLookup: ((question: CourseQuestion, found: Boolean) -> Unit)? = null
    fun configureProfile(name: String?, saved: Collection<String>) {
        val value = name?.trim()?.takeIf { it.isNotEmpty() } ?: return
        profile =
            com.amc.autopilot.database.room.learning.LearningAccount(
                "olp:" + CourseAnswerBank.normalize(value),
                value,
                0,
            )
        savedRecordKeys += saved
    }
    internal val account get() = profile
    fun acknowledge(request: Long, success: Boolean) {
        if (pending?.request == request && success) pending = null
    }

    fun read(reading: OceanReading) {
        if (reading.session != session) return
        val practice = reading.practice
        if (practice != null) {
            playerSeenAt = now()
            val question =
                CourseQuestion(practice.text, practice.text, practice.options.map { CourseOption(it.id, it.text) })
            val answer = (answers?.answer(reading.chapterTitle.orEmpty(), question) ?: answers?.answerAny(question))
                .also { onAnswerLookup?.invoke(question, it != null) }
            progress =
                OceanProgress(
                    if (answer ==
                        null
                    ) {
                        "Practice question needs an answer in the answer bank."
                    } else {
                        "Answering practice question"
                    },
                    reading.chapterTitle,
                    reading.slide,
                    reading.slideCount,
                )
            if (answer != null && answer.id != practice.options.firstOrNull { it.selected }?.id &&
                answerPracticeQuestions
            ) {
                issue(reading, "answerPractice", answer.id)
            }
            return
        }
        // A frame that is neither a course page nor a chapter player (an embedded widget, a player still loading) says
        // nothing about the run: acting on it sent "Next" to the wrong frame (owner report, 4 December 2026).
        if (!reading.top && reading.hasNext == false && reading.media != "playing" && !reading.finished) return
        if (reading.top) {
            configureProfile(reading.profileName, emptySet())
            val currentCode = courseCodes.firstOrNull { it == reading.courseCode }
            if (reading.path.startsWith("/OLP/search")) {
                val expected = courseCodes.firstOrNull { it !in completedCodes }
                val found = reading.results.firstOrNull { it.id == expected }
                progress =
                    if (found ==
                        null
                    ) {
                        OceanProgress("No OLP activity was found for code $expected.")
                    } else {
                        OceanProgress("Opening OLP course $expected")
                    }
                if (found != null) issue(reading, "openCourse", found.title)
                return
            }
            if (reading.path.startsWith("/OLP/elearning/details/")) {
                // The course number and chapters appear a moment after the page opens. Searching again before then
                // left the course and looped between search and course (owner report, 4 December 2026).
                if (reading.courseCode == null || reading.chapters.isEmpty()) {
                    progress = OceanProgress("Waiting for the course page to load")
                    return
                }
                // A chapter player is open over this page: it leads until it stops reporting.
                if (playerSeenAt?.let { now() - it < PLAYER_QUIET_MILLIS } == true) return
            }
            if (currentCode == null && courseCodes.isNotEmpty()) {
                val expected = courseCodes.firstOrNull { it !in completedCodes } ?: return
                progress = OceanProgress("Searching OLP for course code $expected")
                issue(reading, "searchCourse", expected)
                return
            }
            this.currentCode = currentCode
            currentCourse = reading.courseTitle
            reading.chapters.filter {
                it.title.trim().lowercase() != "assessment" &&
                    it.status.contains("completed", true)
            }.forEach { saveChapter(it.title) }
            val next = reading.chapters.firstOrNull { chapter ->
                chapter.title.isNotBlank() && chapter.title.trim().lowercase() != "assessment" &&
                    !chapter.status.contains("completed", true) &&
                    "olp:$currentCode:chapter:${CourseAnswerBank.normalize(chapter.title)}" !in savedRecordKeys
            }
            if (next == null) {
                currentCode?.let(completedCodes::add)
                val nextCode = courseCodes.firstOrNull { it !in completedCodes }
                progress =
                    if (nextCode ==
                        null
                    ) {
                        OceanProgress("Chapters done. Start the assessments yourself.", completed = true)
                    } else {
                        OceanProgress("Searching OLP for course code $nextCode")
                    }
                if (nextCode != null) issue(reading, "searchCourse", nextCode)
                return
            }
            progress = OceanProgress("Opening ${next.title}", next.title)
            val last = opened
            if (last != null && last.first == next.title && now() - last.second < OPEN_WAIT_MILLIS) return
            if (issue(reading, "openChapter", next.id)) opened = next.title to now()
            return
        }
        playerSeenAt = now()
        progress = OceanProgress(
            when {
                reading.finished -> "Finishing ${reading.chapterTitle ?: "chapter"}"
                reading.media == "playing" -> "Watching ${reading.chapterTitle ?: "chapter"}"
                else -> "Continuing ${reading.chapterTitle ?: "chapter"}"
            },
            reading.chapterTitle,
            reading.slide,
            reading.slideCount,
        )
        when {
            reading.finished -> {
                reading.chapterTitle?.let(::saveChapter)
                issue(reading, "returnToMenu")
            }

            reading.media == "playing" -> Unit

            else -> issue(reading, "next")
        }
    }

    private val completedCodes = mutableSetOf<String>()

    private fun saveChapter(chapter: String) {
        val account = profile ?: return
        val code = currentCode ?: return
        val key = "olp:$code:chapter:${CourseAnswerBank.normalize(chapter)}"
        if (!savedRecordKeys.add(key)) return
        pendingRecords[key] = OceanCompletion(key, "$code · $currentCourse", chapter)
    }

    /** Publishes an action for this page; false when the same one is already waiting. */
    private fun issue(reading: OceanReading, kind: String, target: String? = null): Boolean {
        val old = pending
        if (old != null && old.document == reading.document && old.kind == kind && old.target == target) return false
        pending = OceanAction(++request, reading.document, kind, target)
        return true
    }

    private companion object {
        /** A player silent this long has closed; the course page leads again. */
        const val PLAYER_QUIET_MILLIS = 15_000L

        /** How long an opened chapter gets to show its player before it is opened again. */
        const val OPEN_WAIT_MILLIS = 20_000L
    }
}

internal data class OceanCompletion(val key: String, val course: String, val chapter: String)
