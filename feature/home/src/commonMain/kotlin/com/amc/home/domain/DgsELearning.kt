package com.amc.home.domain

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

const val DGS_ANSWER_BANK = com.amc.shared.answers.DEFAULT_DGS_ANSWER_BANK

@Serializable
@SerialName("dgsELearning")
data class DgsELearningRoutine(
    override val id: String,
    override val name: String,
    val requiredHours: Double = 18.0,
    /** User-entered credited time for the selected account/course; never inferred from the session timeout. */
    val creditedHours: Double = 0.0,
    val pixelsPerSecond: Int = DEFAULT_PIXELS_PER_SECOND,
    val playbackSpeed: Double = 1.0,
    val waitAfterClickMillis: Long = 5_000,
    // Stored and exported under its earlier key, so older routine files and older app versions still read it.
    @kotlinx.serialization.SerialName("answerBankFile") val answerBank: String = DGS_ANSWER_BANK,
) : Routine {
    override val kind: RoutineKind get() = RoutineKind.DgsELearning
}

@Serializable
data class DgsCourseChoice(val id: String, val label: String, val code: String = "", val available: Boolean = false)

@Serializable
internal data class DgsReading(
    val type: String = "dgsReading",
    val session: String,
    val page: String = "",
    val title: String = "",
    val course: String = "",
    val courses: List<DgsCourseChoice> = emptyList(),
    val accountName: String = "",
    val courseId: String = "",
    val courseName: String = "",
    val scroll: Double = 0.0,
    val videos: List<DgsVideoProgress> = emptyList(),
    val ready: Boolean = false,
    /** The run's bound tab sent this. Since extension 1.18.0 that tab may be in the background. */
    val focused: Boolean = false,
    val atBottom: Boolean = false,
    val next: Boolean? = null,
    val previous: Boolean? = null,
    val first: Boolean = false,
    val media: String = "none",
    val speed: Double? = null,
    val problem: String? = null,
)

@Serializable
internal data class DgsCommand(
    val session: String,
    val action: String,
    val page: String?,
    val pixelsPerSecond: Int,
    val playbackSpeed: Double,
    val courseId: String? = null,
    val courseLabel: String? = null,
    val selectionRequest: Long = 0,
    val nativeClicks: Boolean = false,
    val request: String? = null,
    val browserClicks: Boolean = true,
)

@Serializable
internal data class DgsBrowserAction(
    val type: String,
    val session: String,
    val request: String,
    val success: Boolean,
    val problem: String? = null,
)

@Serializable
internal data class DgsClickEvent(
    val type: String,
    val session: String,
    val request: String,
    val page: String,
    val action: String,
    val x: Int,
    val y: Int,
)

data class DgsProgress(
    val detail: String = "Sign in to DGS in Chrome and open your course's E-BOOK.",
    val page: String = "Waiting for course selection",
    val username: String = "",
    val accountName: String = "",
    val currentRunMillis: Long = 0,
    val lastSavedAt: Long? = null,
    val observedVideos: Int = 0,
    val completedVideos: Int = 0,
    val baselineHours: Double = 0.0,
    val requiredHours: Double = 18.0,
    val activeMillis: Long = 0,
    val pagesRead: Int = 0,
    val clicks: Long = 0,
    val reviewing: Boolean = false,
    val actualSpeed: Double? = null,
    val needsAttention: Boolean = true,
    val courses: List<DgsCourseChoice> = emptyList(),
    val courseName: String? = null,
)

/** Time the run drove the bound DGS tab (in front or in the background). Missing snapshots, verification, page loads and blocked videos earn no local time. */
internal class DgsSession(
    val session: String,
    private val routine: DgsELearningRoutine,
    private val nativeClicks: Boolean = false,
) {
    var progress = DgsProgress(baselineHours = routine.creditedHours, requiredHours = routine.requiredHours)
        private set
    var completed = false
        private set
    var navigations = 0L
        private set
    private var restoredMillis = 0L
    private var studyBaseline = routine.creditedHours
    private var studyRequired = routine.requiredHours
    private val pageRecords = linkedMapOf<String, DgsPageProgress>()
    val selectedCourseId get() = selectedCourse?.id
    fun persistencePause(message: String) {
        stale()
        progress = progress.copy(detail = message, needsAttention = true)
    }
    fun videoCounts(total: Int, completed: Int) {
        progress = progress.copy(observedVideos = total, completedVideos = completed)
    }
    fun savedAt(now: Long) {
        progress = progress.copy(lastSavedAt = now)
    }
    fun restoreStudy(
        username: String,
        display: String,
        name: String,
        total: Long,
        baseline: Double,
        required: Double,
        pages: List<DgsPageProgress>,
    ) {
        restoredMillis = total
        studyBaseline = baseline
        studyRequired = required
        pages.forEach {
            pageRecords[it.id] = it
            if (it.read) readPages.add(it.id)
        }
        progress =
            progress.copy(
                username = username,
                accountName = display,
                courseName = name,
                activeMillis = total,
                baselineHours = baseline,
                requiredHours = required,
                pagesRead = readPages.size,
            )
    }
    fun savedPages(): List<DgsPageProgress> = pageRecords.values.toList()
    private var course: String? = null
    private var selectionPage: String? = null
    private var selectedCourse: DgsCourseChoice? = null
    private var selectionAt: Long? = null
    private var selectionRequest = 0L
    private var clickRequest = 0L
    private val handledClicks = mutableSetOf<String>()
    private val issuedRequests = mutableSetOf<String>()
    private var nativeFailure: String? = null
    private var pendingAction: String? = null
    private var page: String? = null
    private var lastAt: Long? = null
    private var previousActive = false
    private var pageActive = 0L
    private var bottomAt: Long? = null
    private var pendingPage: String? = null
    private var pendingAt = 0L
    private var pendingWaitMillis = 0L
    private var lastUsable = false
    private val readPages = mutableSetOf<String>()
    private var action = "pause"
    val command get() = DgsCommand(
        session, action,
        selectionPage
            ?: page,
        routine.pixelsPerSecond, routine.playbackSpeed, selectedCourse?.id,
        selectedCourse?.label, selectionRequest, nativeClicks = nativeClicks,
        request = if (action in
            setOf("selectCourse", "next", "previous", "first")
        ) {
            "$session:$clickRequest:$action"
        } else {
            null
        },
    )

    fun selectCourse(id: String, now: Long) {
        val selected = progress.courses.singleOrNull { it.id == id && it.available } ?: return
        if (course != null) return
        selectedCourse = selected
        selectionAt = now
        selectionRequest++
        clickRequest++
        issuedRequests.add("$session:$clickRequest:selectCourse")
        nativeFailure =
            null
        action = "selectCourse"
        progress =
            progress.copy(
                courses = emptyList(),
                courseName = selected.label,
                detail = "Opening ${selected.label} in Chrome.",
                needsAttention = false,
            )
    }

    fun acknowledgeBrowserAction(event: DgsBrowserAction) {
        if (event.session != session || event.request !in issuedRequests ||
            !handledClicks.add("browser:${event.request}")
        ) {
            return
        }
        if (event.success) {
            progress = progress.copy(clicks = progress.clicks + 1)
            return
        }
        if (command.request != event.request) return
        val message = when (event.problem) {
            "permission" -> "Click permission missing. Reload the extension and restart."
            "busy" -> "Another browser controller is using this tab. Close it and restart."
            "changed" -> "The page changed before the click. Check DGS and restart."
            else -> "Couldn't click the page button. Check DGS and restart."
        }
        nativeClickFailed(message)
    }

    fun claimNativeClick(event: DgsClickEvent): Boolean {
        val current = command
        return current.nativeClicks && event.session == session && event.request == current.request &&
            event.page == current.page &&
            event.action == current.action &&
            handledClicks.add(event.request)
    }
    fun nativeClickSucceeded() {
        progress = progress.copy(clicks = progress.clicks + 1)
    }
    fun nativeClickFailed(message: String) {
        nativeFailure = message
        action = "pause"
        pendingAction = null
        if (selectionPage != null) {
            selectedCourse = null
            selectionAt = null
        }
        progress = progress.copy(detail = message, needsAttention = true)
    }

    /**
     * The DGS page sent nothing for a while. After [silentMillis] of [SILENT_PAGE_MILLIS] or more, its page script has
     * most likely lost the extension (Chrome or the extension restarted with the tab open), so the person is asked to
     * click a link inside the DGS page, which loads a fresh copy. Reloading the tab upsets DGS, so it isn't suggested
     * (owner, 18 December 2026).
     */
    fun stale(silentMillis: Long = 0) {
        action = "pause"
        lastAt = null
        previousActive = false
        lastUsable = false
        val detail = if (silentMillis >=
            SILENT_PAGE_MILLIS
        ) {
            "The DGS page isn't answering. Click a link inside the DGS page, such as E-BOOK, so it connects again. Don't reload the tab."
        } else {
            "Waiting for the DGS page. Keep its tab open."
        }
        progress = progress.copy(detail = detail, needsAttention = true)
    }

    fun read(value: DgsReading, now: Long) {
        if (value.session != session || completed) return
        if (value.courses.isNotEmpty()) {
            lastAt = null
            previousActive = false
            action = "pause"
            if (course !=
                null
            ) {
                progress =
                    progress.copy(detail = "Stop this run before choosing another course.", needsAttention = true)
                return
            }
            selectionPage = value.page
            val choices = value.courses.take(100).filter {
                it.available && it.id.isNotBlank() && it.id.length <= 128 &&
                    it.label.isNotBlank() &&
                    it.label.length <= 240
            }.distinctBy { it.id }
            val selected = selectedCourse
            if (selected != null && selectionAt?.let { now - it < 15_000 } == true &&
                choices.any { it == selected }
            ) {
                action = "selectCourse"
                return
            }
            selectedCourse = null
            selectionAt = null
            progress =
                progress.copy(
                    courses = choices,
                    detail =
                    nativeFailure
                        ?: if (choices.isEmpty()) {
                            "No available courses on DGS. Check your enrolment in Chrome."
                        } else if (selected !=
                            null
                        ) {
                            "DGS didn't open the course. Select it again."
                        } else {
                            "Choose a course to open its e-book."
                        },
                    needsAttention = true,
                )
            return
        }
        if (value.ready) {
            selectionPage = null
            progress = progress.copy(courses = emptyList())
        }

        if (value.ready && value.course.isNotBlank()) {
            if (course != null &&
                course != value.course
            ) {
                stale()
                progress =
                    progress.copy(detail = "DGS account or course changed. Stop and check credited hours.")
                return
            }
            course = value.course
        }
        val usable = value.ready && value.focused && value.problem == null && value.page.isNotBlank()
        val active = usable && value.media in setOf("none", "playing", "ended") && pendingPage == null
        val delta = lastAt?.let { (now - it).takeIf { d -> d in 0..2_000 } } ?: 0L
        if (active && previousActive && page == value.page) {
            progress =
                progress.copy(
                    activeMillis = progress.activeMillis + delta,
                    currentRunMillis =
                    progress.activeMillis + delta - restoredMillis,
                )
            pageActive += delta
            pageRecords[value.page]?.let { pageRecords[value.page] = it.copy(activeMillis = it.activeMillis + delta) }
        }
        if (pendingPage != null && usable && lastUsable && page == value.page) pendingWaitMillis += delta
        lastUsable = usable
        lastAt = now
        previousActive = active
        action = "pause"
        if (!usable) {
            bottomAt = null
            progress =
                progress.copy(
                    detail =
                    value.problem
                        ?: if (!value.focused) {
                            "Select the DGS course tab to start."
                        } else {
                            "Sign in, choose your " +
                                "course and open E-BOOK."
                        },
                    needsAttention = true,
                )
            return
        }
        if (page != value.page) {
            if (pendingPage != null) navigations++
            val firstObservation =
                page == null
            page = value.page
            pageActive =
                if (firstObservation) pageRecords[value.page]?.activeMillis ?: 0 else 0
            bottomAt = null
            pendingPage =
                null
            pendingAction = null
            nativeFailure = null
        }
        pageRecords[value.page] =
            DgsPageProgress(
                value.page,
                value.title,
                pageRecords[value.page]?.activeMillis ?: pageActive,
                value.page in readPages,
                value.scroll,
            )
        progress =
            progress.copy(
                page = value.title.ifBlank {
                    "E-book page"
                },
                actualSpeed = value.speed,
                needsAttention = false,
            )
        nativeFailure?.let {
            progress = progress.copy(detail = it, needsAttention = true)
            return
        }
        if (pendingPage != null) {
            if (pendingWaitMillis >
                15_000
            ) {
                progress =
                    progress.copy(detail = "Page didn't change. Check Next in Chrome.", needsAttention = true)
            } else {
                action = pendingAction ?: "pause"
                progress =
                    progress.copy(detail = "Waiting for the next e-book page.")
            }
            return
        }
        if (value.media !in setOf("none", "ended")) {
            bottomAt = null
            action = "read"
            progress =
                progress.copy(
                    detail = if (value.media ==
                        "playing"
                    ) {
                        (value.speed?.let { "Watching the video at $it×." } ?: "Watching the video.")
                    } else {
                        "Waiting for the video. Press Play if needed."
                    },
                    needsAttention =
                    value.media != "playing",
                )
            return
        }
        action = "read"
        if (!value.atBottom) {
            bottomAt = null
            progress = progress.copy(detail = "Reading this page.")
            return
        }
        if (bottomAt == null) bottomAt = now
        // Even a short page gets real reading time; no rapid Next loop to manufacture study hours.
        if (pageActive < 30_000 || now - bottomAt!! < routine.waitAfterClickMillis) {
            progress = progress.copy(detail = "End of page. Allowing reading time.")
            return
        }
        readPages += value.page
        pageRecords[value.page] =
            DgsPageProgress(
                value.page,
                value.title,
                pageRecords[value.page]?.activeMillis ?: pageActive,
                true,
                value.scroll,
            )
        progress = progress.copy(pagesRead = readPages.size)
        val target = ((studyRequired - studyBaseline).coerceAtLeast(0.0) * 3_600_000).toLong()
        if (value.next == false) {
            if (progress.activeMillis >= target) {
                completed = true
                action = "pause"
                progress = progress.copy(detail = "Study time reached. Check DGS credited hours.")
                return
            }
            progress = progress.copy(reviewing = true)
            if (!value.first) {
                action = "pause"
                progress = progress.copy(detail = "More study time needed. Open the first page.", needsAttention = true)
                return
            }
            action = "first"
        } else if (value.next == true) {
            action = "next"
        } else {
            action = "pause"
            progress = progress.copy(detail = "Can't confirm Next. Check the page in Chrome.", needsAttention = true)
            return
        }
        pendingPage = value.page
        pendingAt = now
        pendingAction = action
        pendingWaitMillis = 0
        clickRequest++
        issuedRequests.add("$session:$clickRequest:$action")
        progress =
            progress.copy(
                detail = if (progress.reviewing) {
                    "Reviewing pages for the remaining study time."
                } else {
                    "Opening the " +
                        "next reading page."
                },
            )
    }

    internal companion object {
        /** How long the DGS page may stay silent before the run asks for a link click inside it. */
        const val SILENT_PAGE_MILLIS = 20_000L
    }
}
