package com.amc.home.domain

import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CourseAutomationTest {
    private val course = "/dashboard/courses/cmejm5yu00015kt0o5g0p8rzv"
    private val lesson = "$course/cmemys49w00f7ma0owzzxt2qa"
    private fun snapshot(path: String, vararg elements: CourseElement, document: String = path) =
        CourseSnapshot("session", document, path, elements = elements.toList())
    private fun CourseAutomationSession.ack(success: Boolean = true) = acknowledge(action!!.request, success)

    @Test fun `SMY opens a late tenth module instead of declaring the first nine complete`() {
        val runner = CourseAutomationSession("session", learningOrder = LearningOrder.VideosFirst)
        val firstNine = SAGAR_MEIN_YOG_MODULES.take(9).mapIndexed { index, module ->
            val path = "/dashboard/courses/module-$index"
            com.amc.autopilot.database.room.learning.LearningRecord(
                "user",
                "videos:$index",
                module,
                "module-videos",
                "Videos",
                "completed",
                details = path,
                observedAt = 0,
            )
        }
        runner.configureProgress(CourseProgressSummary("user", "User", 0, firstNine))
        val tenth =
            CourseElement(
                "tenth",
                tag = "a",
                href = "/dashboard/courses/module-10",
                courseTitle = "Spiritual Wellness",
                context = "Open course",
            )

        runner.read(snapshot("/dashboard", tenth), 0)

        assertEquals("tenth", runner.action?.element)
        assertFalse(runner.completed)
    }

    // The live dashboard, 2 December 2026: modules 1 to 8, then 9 and 10, and page one again after every module.
    private fun modulePath(index: Int) = "/dashboard/courses/module-$index"
    private fun smyRecord(index: Int, kind: String, status: String) =
        com.amc.autopilot.database.room.learning.LearningRecord(
            "user",
            "$kind:$index",
            SAGAR_MEIN_YOG_MODULES[index],
            kind,
            kind,
            status,
            details = modulePath(index),
            observedAt = 0,
        )
    private fun dashboard(first: Boolean): CourseSnapshot {
        val cards = (if (first) 0..7 else 8..9).map {
            CourseElement(
                "card-$it",
                tag = "a",
                href = modulePath(it),
                courseTitle = SAGAR_MEIN_YOG_MODULES[it],
                context = "${SAGAR_MEIN_YOG_MODULES[it]} Min. Pass 75% Duration 20min",
            )
        }
        return snapshot(
            "/dashboard",
            *cards.toTypedArray(),
            CourseElement("previous", label = "Previous", enabled = !first),
            CourseElement("next", label = "Next", enabled = first),
            document = "spa",
        )
    }
    private fun CourseAutomationSession.readSettled(page: CourseSnapshot, at: Long): String? {
        read(page, at)
        if (action ==
            null
        ) {
            read(page, at + 2_500)
        }
        return action?.element
    }

    @Test fun `SMY videos continue to the tenth module after the ninth returns to page one`() {
        val runner = CourseAutomationSession("session", learningOrder = LearningOrder.VideosFirst)
        runner.configureProgress(
            CourseProgressSummary(
                "user",
                "User",
                0,
                (0..7).map {
                    smyRecord(it, "module-videos", "completed")
                },
            ),
        )
        assertEquals("next", runner.readSettled(dashboard(first = true), 0))
        runner.ack()
        assertEquals("card-8", runner.readSettled(dashboard(first = false), 10_000))
        runner.ack()
        val module =
            snapshot(
                modulePath(8),
                CourseElement(
                    "row",
                    label = "Rewatch video",
                    href = "${modulePath(8)}/l1",
                    context = "Part:1 Completed",
                ),
                CourseElement("back", tag = "a", href = "/dashboard", label = "HOME"),
                document = "spa",
            )
        assertEquals("back", runner.readSettled(module, 20_000))
        runner.ack()
        assertEquals("next", runner.readSettled(dashboard(first = true), 30_000), runner.detail)
        runner.ack()
        assertEquals("card-9", runner.readSettled(dashboard(first = false), 40_000))
        assertFalse(runner.completed)
    }

    @Test fun `SMY assessments continue to the tenth module after the ninth returns to page one and only then complete`() {
        val runner =
            CourseAutomationSession(
                "session",
                learningOrder = LearningOrder.AssessmentAfterModule,
                answerAssessments = true,
                assessmentMode = AssessmentMode.Automatic,
            )
        val records =
            (0..9).map { smyRecord(it, "module-videos", "completed") } +
                (0..7).map { smyRecord(it, "assessment", "passed") }
        runner.configureProgress(CourseProgressSummary("user", "User", 0, records))
        fun passed(index: Int) = CourseSnapshot(
            "session",
            "spa",
            "${modulePath(index)}/assessment/result/r",
            elements = listOf(
                CourseElement("crumb", tag = "a", href = modulePath(index), label = SAGAR_MEIN_YOG_MODULES[index]),
                CourseElement("home", tag = "a", href = "/dashboard", label = "HOME"),
            ),
            assessment = CourseAssessment(SAGAR_MEIN_YOG_MODULES[index], emptyList(), result = "passed"),
        )
        assertEquals("next", runner.readSettled(dashboard(first = true), 0))
        runner.ack()
        assertEquals("card-8", runner.readSettled(dashboard(first = false), 10_000))
        runner.ack()
        assertEquals("home", runner.readSettled(passed(8), 20_000))
        runner.ack()
        assertEquals("next", runner.readSettled(dashboard(first = true), 30_000), runner.detail)
        runner.ack()
        assertEquals("card-9", runner.readSettled(dashboard(first = false), 40_000), runner.detail)
        runner.ack()
        assertFalse(runner.completed)
        assertEquals("home", runner.readSettled(passed(9), 50_000))
        runner.ack()
        assertEquals("next", runner.readSettled(dashboard(first = true), 60_000))
        runner.ack()
        assertNull(runner.readSettled(dashboard(first = false), 70_000))
        assertTrue(runner.completed, runner.detail)
    }

    @Test fun `SMY looks through the pages again when a module is missing and never claims its assessment is done`() {
        val runner =
            CourseAutomationSession(
                "session",
                learningOrder = LearningOrder.AssessmentAfterModule,
                answerAssessments = true,
                assessmentMode = AssessmentMode.Automatic,
            )
        val records =
            (0..9).map { smyRecord(it, "module-videos", "completed") } +
                (0..8).map { smyRecord(it, "assessment", "passed") }
        runner.configureProgress(CourseProgressSummary("user", "User", 0, records))
        val late =
            snapshot(
                "/dashboard",
                dashboard(first = false).elements.first {
                    it.id == "card-8"
                },
                CourseElement("previous", label = "Previous"),
                document = "spa",
            )
        assertNull(runner.readSettled(late, 20_000))
        assertTrue(runner.detail.contains("again for: Spiritual Wellness"), runner.detail)
        assertEquals("previous", runner.readSettled(late, 25_000))
        runner.ack()
        assertEquals("next", runner.readSettled(dashboard(first = true), 30_000))
        runner.ack()
        // Still not there: a few walks at most, then it waits and says which.
        var at = 40_000L
        repeat(12) {
            runner.readSettled(late, at)
            if (runner.action !=
                null
            ) {
                runner.ack()
                runner.readSettled(dashboard(first = true), at + 5_000)
                runner.action?.let { runner.ack() }
            }
            at +=
                15_000
        }
        assertFalse(runner.completed)
        assertEquals("Waiting for assessment: Spiritual Wellness.", runner.detail)
    }

    @Test fun `SMY does not begin assessments or complete when a tenth module is still missing`() {
        val runner =
            CourseAutomationSession("session", learningOrder = LearningOrder.VideosFirst, answerAssessments = true)
        val firstNine = SAGAR_MEIN_YOG_MODULES.take(9).mapIndexed { index, module ->
            val path = "/dashboard/courses/module-$index"
            com.amc.autopilot.database.room.learning.LearningRecord(
                "user",
                "videos:$index",
                module,
                "module-videos",
                "Videos",
                "completed",
                details = path,
                observedAt = 0,
            )
        }
        runner.configureProgress(CourseProgressSummary("user", "User", 0, firstNine))
        val cards = firstNine.mapIndexed { index, record ->
            CourseElement(
                "module-$index",
                tag = "a",
                href = record.details,
                courseTitle = record.course,
                context = "${record.course} Completed Min. Pass 75% Duration 20min",
            )
        }

        runner.read(snapshot("/dashboard", *cards.toTypedArray()), 0)
        runner.read(snapshot("/dashboard", *cards.toTypedArray()), 2_000)

        assertFalse(runner.completed)
        assertNull(runner.approval)
        assertTrue(runner.detail.contains("Spiritual Wellness"))
    }

    @Test fun `verification is deferred while a video or assessment is open`() {
        val runner = CourseAutomationSession("session")
        assertTrue(runner.canVerifyProgress(snapshot(course)))
        assertTrue(runner.canVerifyProgress(snapshot("/dashboard")))
        assertFalse(runner.canVerifyProgress(snapshot(lesson)))
        assertFalse(
            runner.canVerifyProgress(snapshot(course).copy(assessment = CourseAssessment("Wellness", start = "start"))),
        )
        assertFalse(runner.canVerifyProgress(snapshot(course).copy(top = false)))
    }

    @Test fun `saved individual video completion prevents replay while establishing module completion`() {
        val runner = CourseAutomationSession("session")
        runner.configureProgress(
            CourseProgressSummary(
                "u",
                "User",
                100,
                listOf(
                    com.amc.autopilot.database.room.learning.LearningRecord(
                        "u",
                        "watched:$lesson",
                        "Wellness",
                        "lesson",
                        "Video",
                        "completed",
                        details = lesson,
                        observedAt = 100,
                    ),
                ),
            ),
        )
        val page =
            snapshot(
                course,
                CourseElement("watch", label = "Watch video", href = lesson, context = "Part:1 Not Started"),
                CourseElement("back", tag = "a", href = "/dashboard"),
            )
        runner.read(page, 0)
        assertNull(runner.action)
        runner.read(page, 2000)
        assertEquals("back", runner.action?.element)
        assertTrue(runner.pendingCompletions.values.any { it.kind == "module-videos" })
    }

    @Test fun `a different course ID with the same title is not skipped by the video cache`() {
        val runner = CourseAutomationSession("session")
        runner.configureProgress(
            CourseProgressSummary(
                "u",
                "User",
                100,
                listOf(
                    com.amc.autopilot.database.room.learning.LearningRecord(
                        "u",
                        "videos",
                        "Wellness",
                        "module-videos",
                        "Videos",
                        "completed",
                        details = course,
                        observedAt = 100,
                    ),
                ),
            ),
        )
        runner.read(
            snapshot(
                "/dashboard",
                CourseElement(
                    "new",
                    tag = "a",
                    href = "/dashboard/courses/new",
                    courseTitle = "Wellness",
                    context = "Wellness In Progress Min. Pass 75% Duration 20min",
                ),
            ),
            0,
        )
        assertEquals("new", runner.action?.element)
    }

    @Test fun `cached videos and passed assessment skip the module without opening it`() {
        val runner = CourseAutomationSession("session", answerAssessments = true)
        runner.configureProgress(
            CourseProgressSummary(
                "u",
                "User",
                100,
                listOf(
                    com.amc.autopilot.database.room.learning.LearningRecord(
                        "u",
                        "videos",
                        "Wellness",
                        "module-videos",
                        "Videos",
                        "completed",
                        details = course,
                        observedAt = 100,
                    ),
                    com.amc.autopilot.database.room.learning.LearningRecord(
                        "u",
                        "test",
                        "Wellness",
                        "assessment",
                        "Course Assessment",
                        "passed",
                        observedAt = 100,
                    ),
                ),
            ),
        )
        val complete =
            CourseElement(
                "complete",
                tag = "a",
                href = course,
                courseTitle = "Wellness",
                context = "Wellness In Progress Min. Pass 75% Duration 20min",
            )
        val next =
            CourseElement(
                "next",
                tag = "a",
                href = "/dashboard/courses/next",
                courseTitle = "Next",
                context = "Next Min. Pass 75% Duration 20min",
            )
        runner.read(snapshot("/dashboard", complete, next), 0)
        assertEquals("next", runner.action?.element)
    }

    @Test fun `cached videos with pending assessment open assessment without rescanning lessons`() {
        val runner =
            CourseAutomationSession("session", answerAssessments = true, assessmentMode = AssessmentMode.Automatic)
        runner.configureAnswers(testBank("""{"Wellness":[{"question":"Q?","options":["A","B"],"answer":"A"}]}"""))
        runner.configureProgress(
            CourseProgressSummary(
                "u",
                "User",
                100,
                listOf(
                    com.amc.autopilot.database.room.learning.LearningRecord(
                        "u",
                        "videos",
                        "Wellness",
                        "module-videos",
                        "Videos",
                        "completed",
                        details = course,
                        observedAt = 100,
                    ),
                ),
            ),
        )
        runner.read(
            snapshot(
                course,
                CourseElement("module", tag = "a", href = course, label = "Wellness"),
                CourseElement("chapter", label = "1. Chapter In Progress 1 Material", expanded = false),
                CourseElement("assessment", label = "Assessment"),
            ),
            0,
        )
        assertEquals("assessmentOpen", runner.action?.kind)
        assertEquals("assessment", runner.action?.element)
    }

    @Test fun `while another browser holds the assessment turn the assessment waits and comes back when the turn is free`() {
        val runner =
            CourseAutomationSession("session", answerAssessments = true, assessmentMode = AssessmentMode.Automatic)
        runner.configureAnswers(testBank("""{"Wellness":[{"question":"Q?","options":["A","B"],"answer":"A"}]}"""))
        runner.configureProgress(
            CourseProgressSummary(
                "u",
                "User",
                100,
                listOf(
                    com.amc.autopilot.database.room.learning.LearningRecord(
                        "u",
                        "videos",
                        "Wellness",
                        "module-videos",
                        "Videos",
                        "completed",
                        details = course,
                        observedAt = 100,
                    ),
                ),
            ),
        )
        var busy = true
        runner.assessmentTurnBusy = { busy }
        val page = snapshot(
            course,
            CourseElement("module", tag = "a", href = course, label = "Wellness"),
            CourseElement("chapter", label = "1. Chapter In Progress 1 Material", expanded = false),
            CourseElement("assessment", label = "Assessment"),
        )
        runner.read(page, 0)
        assertNull(runner.action, "No assessment step while another browser answers")
        assertTrue(runner.hasDeferredAssessments)
        assertFalse(runner.completed)
        busy = false
        runner.resumeDeferredAssessments()
        runner.read(page.copy(document = "again"), 1000)
        assertEquals("assessmentOpen", runner.action?.kind)
        assertFalse(runner.hasDeferredAssessments)
    }

    @Test
    fun `given saved assessment pass then still inspect module videos before considering completion`() {
        val runner = CourseAutomationSession("session")
        runner.configureProgress(
            CourseProgressSummary(
                "user",
                "User",
                1,
                listOf(
                    com.amc.autopilot.database.room.learning.LearningRecord(
                        "user",
                        "old",
                        "Passed course",
                        "assessment",
                        "Course Assessment",
                        "passed",
                        90.0,
                        observedAt = 1,
                    ),
                    com.amc.autopilot.database.room.learning.LearningRecord(
                        "user",
                        "new",
                        "Passed course",
                        "assessment",
                        "Course Assessment",
                        "unsubmitted",
                        observedAt = 2,
                    ),
                ),
            ),
        )
        val passed =
            CourseElement(
                "passed",
                svg = true,
                context = "Passed course Min. Pass 75% Duration 20min",
                courseTitle = "Passed course",
            )
        val next =
            CourseElement(
                "next",
                svg = true,
                context = "Next course Min. Pass 75% Duration 20min",
                courseTitle = "Next course",
            )
        runner.read(snapshot("/dashboard", passed, next), 0)
        assertEquals("passed", runner.action?.element)
    }

    @Test
    fun `given dashboard load error then retry at intervals until courses return`() {
        val runner = CourseAutomationSession("session", 5000)
        val error =
            snapshot(
                "/dashboard",
                CourseElement("all", tag = "h2", label = "All Courses"),
                CourseElement("retry", label = "Try again"),
            )
        runner.read(error, 0)
        assertEquals("retry", runner.action?.element)
        runner.ack()
        runner.read(error, 9999)
        assertNull(runner.action)
        runner.read(error, 10000)
        assertEquals("retry", runner.action?.element, "The same button can retry after the interval")
        runner.ack()
        runner.read(
            error.copy(
                elements = error.elements.map {
                    if (it.id ==
                        "retry"
                    ) {
                        it.copy(enabled = false)
                    } else {
                        it
                    }
                },
            ),
            20000,
        )
        assertNull(runner.action)
        val recovered = snapshot(
            "/dashboard",
            CourseElement("all", tag = "h2", label = "All Courses"),
            CourseElement("course", svg = true, context = "Min. Pass 75% Duration 20min"),
        )
        runner.read(recovered, 21000)
        assertEquals("course", runner.action?.element)
        assertFalse(runner.completed)
    }

    @Test
    fun `given a wrapped course button with only its title then open the course`() {
        val runner = CourseAutomationSession("session")
        val open =
            CourseElement(
                "open",
                tag = "button",
                svg = true,
                courseTitle = "Emotional Wellness",
                context = "Open course",
            )
        runner.read(snapshot("/dashboard", open), 0)
        assertEquals("open", runner.action?.element)
    }

    @Test
    fun `given finished dashboard page with more modules then next page is opened instead of stopping`() {
        val runner = CourseAutomationSession("session")
        val done = CourseElement("done-card", svg = true, context = "Completed Min. Pass 75% Duration 20min")
        val next = CourseElement("next-page", label = "Next")
        runner.read(snapshot("/dashboard", done, next, document = "spa"), 0)
        runner.read(snapshot("/dashboard", done, next, document = "spa"), 2000)
        assertEquals("next-page", runner.action?.element)
        assertFalse(runner.completed)
        runner.ack()
        runner.read(
            snapshot(
                "/dashboard",
                CourseElement("another-module", svg = true, context = "Min. Pass 75% Duration 35min"),
                next.copy(enabled = false),
                document = "spa",
            ),
            3000,
        )
        assertEquals("another-module", runner.action?.element)
    }

    @Test
    fun `given split Material s chapter labels then finish every chapter before returning to dashboard and start the next module`() {
        val runner = CourseAutomationSession("session")
        val other = "/dashboard/courses/other"
        val dashboard = arrayOf(
            CourseElement("all", tag = "h2", label = "All Courses"),
            CourseElement("module1", svg = true, context = "75 % Min. Pass % 96 min Duration"),
            CourseElement("module2", svg = true, context = "75 % Min. Pass % 71 min Duration"),
        )
        fun page(vararg controls: CourseElement) = snapshot(course, *controls, document = "spa")
        runner.read(page(*dashboard), 0)
        assertEquals("module1", runner.action?.element)
        runner.ack()
        val firstChapter = CourseElement("chapter1", label = "1. Safety In Progress 1/1 1 Material s", expanded = true)
        val secondChapter = CourseElement("chapter2", label = "2. Stress Not Started 1 Material s", expanded = false)
        val row1 = CourseElement("row1", label = "Watch video", context = "Part:1 Not Started", href = lesson)
        runner.read(page(firstChapter, secondChapter, row1), 1000)
        runner.ack()
        runner.read(
            page(
                CourseElement("part", tag = "h2", label = "Part:1"),
                CourseElement("v", tag = "video", ended = true),
                CourseElement("back", label = "Back to Course"),
            ),
            2000,
        )
        runner.ack()
        runner.read(
            page(
                firstChapter.copy(expanded = false),
                secondChapter,
                row1.copy(label = "Rewatch video", visible = false),
            ),
            3000,
        )
        assertEquals("chapter2", runner.action?.element, "Material s must not be mistaken for a finished module")
        runner.ack()
        val row2 = row1.copy(id = "row2", href = "$course/second")
        runner.read(page(firstChapter.copy(expanded = false), secondChapter.copy(expanded = true), row2), 4000)
        assertEquals("row2", runner.action?.element)
        runner.ack()
        runner.read(
            page(
                CourseElement("part", tag = "h2", label = "Part:1"),
                CourseElement("v2", tag = "video", ended = true),
                CourseElement("back2", label = "Back to Course"),
            ),
            5000,
        )
        runner.ack()
        val home = CourseElement("home", tag = "a", label = "HOME", href = "/dashboard")
        val finished = arrayOf(firstChapter.copy(expanded = false), secondChapter.copy(expanded = false), home)
        runner.read(page(*finished), 6000)
        assertNull(runner.action)
        runner.read(page(*finished), 8001)
        assertEquals("home", runner.action?.element)
        runner.ack()
        runner.read(page(*dashboard), 9000)
        assertEquals("module2", runner.action?.element)
        runner.ack()
        val otherFinished = arrayOf(
            CourseElement("breadcrumb", tag = "a", href = other),
            firstChapter.copy(label = "1. Finance Completed 1 Material s", expanded = false),
            home,
        )
        runner.read(page(*otherFinished), 10000)
        runner.read(page(*otherFinished), 12001)
        assertEquals("home", runner.action?.element, "The same HOME node must work for each module")
    }

    @Test
    fun `given repeated Part numbers across chapters then actual breadcrumb identity allows next and a final loop returns to the module`() {
        val runner = CourseAutomationSession("session")
        val breadcrumb = CourseElement("course-link", tag = "a", href = course)
        val part = CourseElement("part", tag = "h2", label = "Part:1")
        val done = CourseElement("done", tag = "h3", label = "Video Completed!")
        val next = CourseElement("next", label = "Next")
        val one = CourseElement("lesson-link", tag = "a", href = lesson)
        val two = one.copy(href = "$course/second-chapter")
        fun page(vararg controls: CourseElement) = snapshot(course, breadcrumb, part, *controls, document = "spa")
        runner.read(page(one, done, next), 0)
        assertEquals("next", runner.action?.element)
        runner.ack()
        runner.read(page(two, CourseElement("v2", tag = "video", paused = false), next), 1000)
        assertNull(runner.action)
        runner.read(page(two, done, next), 2000)
        assertEquals("next", runner.action?.element)
        runner.ack()
        runner.read(page(one, CourseElement("v1", tag = "video", paused = true), next), 3000)
        assertEquals("course-link", runner.action?.element, "Do not replay finished lessons if the final Next wraps")
    }

    @Test
    fun `given a paused video with its own play control then initialize the player before requesting native media playback`() {
        val runner = CourseAutomationSession("session")
        val video = CourseElement("video", tag = "video", paused = true)
        val play = CourseElement("player-play", label = "Play Video")
        runner.read(snapshot(lesson, video, play), 0)
        assertEquals("player-play", runner.action?.element)
        runner.ack()
        runner.read(snapshot(lesson, video.copy(paused = false), play), 1000)
        assertNull(runner.action)
        runner.read(snapshot(lesson, video, play), 2000)
        assertEquals("video", runner.action?.element)
        assertEquals("play", runner.action?.kind)
        runner.ack(false)
        runner.read(snapshot(lesson, video, play), 3000)
        assertNull(runner.action, "Wait before retrying a paused or refused player")
    }

    @Test fun `given a playing video whose time stands still then pause and play it once a minute`() {
        val runner = CourseAutomationSession("session")
        val video = CourseElement("video", tag = "video", paused = false, mediaPosition = 12.0)
        runner.read(snapshot(lesson, video), 0)
        runner.read(snapshot(lesson, video.copy(mediaPosition = 30.0)), 10_000)
        runner.read(snapshot(lesson, video.copy(mediaPosition = 30.0)), 29_000)
        assertNull(runner.action, "A video that moved recently is still playing")
        runner.read(snapshot(lesson, video.copy(mediaPosition = 30.0)), 30_000)
        assertEquals("play", runner.action?.kind)
        assertTrue(runner.action!!.restart, "A stuck player is paused first, so play() restarts it")
        runner.ack()
        runner.read(snapshot(lesson, video.copy(mediaPosition = 30.0)), 60_000)
        assertNull(runner.action, "At most one restart a minute")
        runner.read(snapshot(lesson, video.copy(mediaPosition = 30.0)), 90_000)
        assertTrue(runner.action!!.restart)
    }

    @Test fun `given Chrome blocks playback with sound then say what to do and keep retrying`() {
        val runner = CourseAutomationSession("session")
        val video = CourseElement("video", tag = "video", paused = true)
        runner.read(snapshot(lesson, video), 0)
        runner.acknowledge(runner.action!!.request, false, 0, problem = "notAllowed")
        assertEquals("Chrome blocked sound. Click the course page once.", runner.detail)
        runner.read(snapshot(lesson, video), 6_000)
        assertEquals("play", runner.action?.kind)
    }

    @Test fun `given a reloaded page then a document blocked by a lost reply is read afresh`() {
        val runner = CourseAutomationSession("session")
        val watch = CourseElement("watch", label = "Watch video", href = lesson, context = "Part:1 Not Started")
        runner.read(snapshot(course, watch, document = "spa"), 0)
        assertEquals("watch", runner.action?.element)
        runner.read(snapshot(course, watch, document = "spa"), 16_000) // No reply for 15 seconds.
        assertNull(runner.action)
        runner.read(snapshot(course, watch, document = "spa"), 17_000)
        assertNull(runner.action, "The same document stays blocked: this used to need a manual refresh")
        assertNull(runner.recoveryBlocker(17_000))

        runner.pageReloaded()
        runner.read(snapshot(course, watch, document = "after-reload"), 20_000)
        assertEquals("watch", runner.action?.element)
        assertEquals("after-reload", runner.action?.document)
    }

    @Test fun `a stalled chapter quiz may be reloaded, a module assessment never`() {
        val crumb = CourseElement("crumb", tag = "a", href = course, label = "Wellness")
        val question =
            CourseQuestion(
                "q",
                "Which option is correct?",
                listOf(CourseOption("a", "First"), CourseOption("b", "Second")),
            )
        val quiz = CourseAutomationSession("session", answerQuizzes = false)
        quiz.read(
            CourseSnapshot(
                "session",
                "quiz",
                "$course/test/quiz1",
                elements = listOf(crumb),
                assessment = CourseAssessment("Wellness", listOf(question), quiz = true),
            ),
            0,
        )
        assertNull(quiz.recoveryBlocker(60_000), "A stuck chapter quiz is reloaded after the stall time")

        val assessment = CourseAutomationSession("session", answerAssessments = true)
        assessment.read(
            CourseSnapshot(
                "session",
                "test",
                "$course/test/attempt",
                elements = listOf(crumb),
                assessment = CourseAssessment("Wellness", listOf(question)),
            ),
            0,
        )
        assertNotNull(assessment.recoveryBlocker(60_000), "A module assessment is never reloaded")
    }

    @Test fun `the module page's real video and quiz counts are recorded, and they only grow`() {
        val runner = CourseAutomationSession("session")
        val card =
            CourseElement("card", tag = "a", href = course, courseTitle = "Emotional Wellness", context = "Open course")
        runner.read(snapshot("/dashboard", card), 0)
        val rows = arrayOf(
            CourseElement("r1", label = "Rewatch video", href = "$course/l1", context = "Part:1 Completed"),
            CourseElement("r2", label = "Watch video", href = "$course/l2", context = "Part:2 Not Started"),
            CourseElement(
                "r3",
                label = "Watch video",
                href = "$course/l3",
                context = "Part:3 Not Started",
                visible = false,
            ),
            CourseElement("q1", tag = "button", label = "Start Quiz", visible = false),
            CourseElement("q2", tag = "button", label = "Start Quiz", visible = false),
        )
        runner.read(snapshot(course, *rows, document = "module"), 10_000)
        val counts = runner.pendingCompletions["module-counts:$course"]
        assertNotNull(counts)
        assertEquals("Emotional Wellness", counts.course)
        assertTrue(
            "videosTotal=3" in counts.details && "videosCompleted=1" in counts.details &&
                "quizzesTotal=2" in counts.details,
            counts.details,
        )

        // A page showing fewer rows (one chapter open) never lowers the counts.
        runner.pendingCompletions.clear()
        runner.read(snapshot(course, rows[0], document = "module-2"), 20_000)
        assertNull(runner.pendingCompletions["module-counts:$course"])
    }

    @Test fun `videos finished on the site are gathered over the module's chapters`() {
        val runner = CourseAutomationSession("session")
        runner.read(
            snapshot(
                "/dashboard",
                CourseElement(
                    "card",
                    tag = "a",
                    href = course,
                    courseTitle = "Emotional Wellness",
                    context = "Open course",
                ),
            ),
            0,
        )
        fun chapter(number: Int) = snapshot(
            course,
            *(1..4).map {
                CourseElement(
                    "r$number$it",
                    label = "Rewatch video",
                    href = "$course/l$number$it",
                    context = "Part:$it Completed",
                )
            }.toTypedArray(),
            document = "c$number",
        )
        runner.read(chapter(1), 10_000)
        runner.read(chapter(2), 20_000)
        runner.read(chapter(1), 30_000)
        assertTrue("videosCompleted=8" in runner.pendingCompletions.getValue("module-counts:$course").details)
    }

    @Test fun `a failed result is recorded under its module`() {
        assertEquals("Economic Wellness", failedModuleTitle("Economic Wellness NOT"))
        assertEquals("Economic Wellness", failedModuleTitle("Economic Wellness"))
    }

    @Test fun `recovery never reloads an assessment, a wait for the user or a timed wait`() {
        val runner = CourseAutomationSession("session", waitAfterClickMillis = 10_000, answerAssessments = true)
        val watch = CourseElement("watch", label = "Watch video", href = lesson, context = "Part:1 Not Started")
        runner.read(snapshot(course, watch), 0)
        runner.ack()
        assertEquals("timedWait", runner.recoveryBlocker(5_000))
        assertNull(runner.recoveryBlocker(10_000))
        val question =
            CourseQuestion(
                "q",
                "Which option is correct?",
                listOf(CourseOption("a", "First"), CourseOption("b", "Second")),
            )
        runner.read(
            CourseSnapshot(
                "session",
                "test",
                "$course/test/attempt",
                elements = listOf(CourseElement("crumb", tag = "a", href = course, label = "Wellness")),
                assessment = CourseAssessment("Wellness", listOf(question)),
            ),
            20_000,
        )
        assertTrue(runner.recoveryBlocker(20_000) in setOf("assessment", "approval", "attention", "manualAnswer"))
    }

    @Test fun `recovery reloads only during module navigation, never anywhere in an assessment`() {
        val crumb = CourseElement("crumb", tag = "a", href = course, label = "Wellness")
        val question =
            CourseQuestion(
                "q",
                "Which option is correct?",
                listOf(CourseOption("a", "First"), CourseOption("b", "Second")),
            )
        val watch = CourseElement("watch", label = "Watch video", href = lesson, context = "Part:1 Not Started")

        val stuckInside = CourseAutomationSession("session", answerAssessments = true)
        stuckInside.read(
            CourseSnapshot(
                "session",
                "test",
                "$course/test/attempt",
                elements = listOf(crumb),
                assessment = CourseAssessment("Wellness", listOf(question)),
            ),
            0,
        )
        assertNotNull(stuckInside.recoveryBlocker(1_000), "An assessment page is never reloaded")
        // Back on the module page with no result seen: the assessment is still under way, so no reload.
        stuckInside.read(snapshot(course, watch, document = "module"), 2_000)
        assertNotNull(
            stuckInside.recoveryBlocker(3_000),
            "A module page in the middle of an assessment is never reloaded",
        )

        val afterResult = CourseAutomationSession("session", answerAssessments = true)
        afterResult.read(
            CourseSnapshot(
                "session",
                "result",
                "$course/test/attempt",
                elements = listOf(crumb),
                assessment = CourseAssessment("Wellness", result = "passed"),
            ),
            0,
        )
        assertNotNull(afterResult.recoveryBlocker(1_000), "A result page is never reloaded")
        afterResult.read(
            snapshot(lesson, CourseElement("video", tag = "video", paused = false), document = "lesson"),
            2_000,
        )
        assertEquals(
            null,
            afterResult.recoveryBlocker(60_000).takeIf { it == "assessment" || it == "notNavigation" },
            "Normal module navigation after the assessment can be reloaded again",
        )
    }

    @Test fun `given a paused video with a resume control then retry that control safely`() {
        val runner = CourseAutomationSession("session")
        val video = CourseElement("video", tag = "video", paused = true)
        val resume = CourseElement("resume", tag = "div", label = "Resume")
        runner.read(snapshot(lesson, video, resume), 0)
        assertEquals("resume", runner.action?.element)
        runner.ack()
        runner.read(snapshot(lesson, video, resume), 5000)
        assertEquals("resume", runner.action?.element)
    }

    @Test
    fun `given a video pauses again when retry interval passes then resume without advancing`() {
        val runner = CourseAutomationSession("session")
        val video = CourseElement("video", tag = "video", paused = true)
        val next = CourseElement("next", label = "Next")
        runner.read(snapshot(lesson, video, next), 0)
        assertEquals("play", runner.action?.kind)
        runner.ack()
        runner.read(snapshot(lesson, video.copy(paused = false), next), 1000)
        assertNull(runner.action)
        runner.read(snapshot(lesson, video, next), 4999)
        assertNull(runner.action)
        runner.read(snapshot(lesson, video, next), 5000)
        assertEquals("video", runner.action?.element)
        assertEquals("play", runner.action?.kind)
        runner.ack()
        runner.read(snapshot(lesson, video.copy(ended = true), next), 6000)
        assertEquals("next", runner.action?.element, "Advance only after completion")
    }

    @Test
    fun `given refused playback then retry at intervals and respect configured wait`() {
        val runner = CourseAutomationSession("session", waitAfterClickMillis = 8000)
        val page = snapshot(lesson, CourseElement("video", tag = "video", paused = true))
        runner.read(page, 0)
        runner.ack(false)
        runner.read(page, 4999)
        assertNull(runner.action)
        runner.read(page, 5000)
        assertEquals("play", runner.action?.kind)
        runner.ack()
        runner.read(page, 12999)
        assertNull(runner.action)
        runner.read(page, 13000)
        assertEquals("play", runner.action?.kind)
    }

    @Test
    fun `given decorative or hidden paused videos then never resume them`() {
        val runner = CourseAutomationSession("session")
        val page = snapshot(
            lesson,
            CourseElement("decorative", tag = "video", paused = true, decorative = true),
            CourseElement("hidden", tag = "video", paused = true, visible = false),
        )
        runner.read(page, 0)
        assertNull(runner.action)
        runner.read(page, 5000)
        assertNull(runner.action)
    }

    @Test
    fun `given dashboard with stale course path and header menus then only an actual course control is clicked`() {
        val runner = CourseAutomationSession("session")
        runner.read(
            snapshot(
                course,
                CourseElement("heading", tag = "h2", label = "All Courses"),
                CourseElement("bell", expanded = false),
                CourseElement("profile", label = "JS User", expanded = false),
                CourseElement("card", svg = true, context = "75 % Min. Pass % 96 min Duration"),
            ),
            0,
        )
        assertEquals("card", runner.action?.element)
    }

    @Test
    fun `given course page with only header dropdowns then no header is treated as a chapter`() {
        val runner = CourseAutomationSession("session")
        runner.read(
            snapshot(
                course,
                CourseElement("bell", expanded = false),
                CourseElement("profile", label = "JS User", expanded = false),
            ),
            0,
        )
        assertNull(runner.action)
    }

    @Test
    fun `a saved playback speed is kept in the routine file but Sagar Mein Yog always plays at one times`() {
        for (speed in listOf(1.0, 1.5, 2.0)) {
            val routine = CourseAutomationRoutine("speed", "Course", playbackSpeed = speed)
            assertEquals(routine, routine.toDraft().toRoutine("speed"))
            assertEquals<Routine>(
                routine,
                Json.decodeFromString(Routine.serializer(), Json.encodeToString(Routine.serializer(), routine)),
            )
            assertFalse(routine.toDraft().validate().hasAny)
            // The site plays its videos at 1× only (owner decision, 3 December 2026).
            assertEquals(1.0, CourseAutomationSession("session", playbackSpeed = speed).playbackSpeed)
        }
        val defaultDraft = RoutineDraft(kind = RoutineKind.CourseAutomation, name = "Course")
        assertEquals(1.0, defaultDraft.playbackSpeed)
        assertEquals(1.0, (defaultDraft.toRoutine("default") as CourseAutomationRoutine).playbackSpeed)
        for (speed in listOf(0.0, -1.0, 3.0, Double.NaN, Double.POSITIVE_INFINITY)) {
            assertTrue(
                RoutineDraft(
                    kind = RoutineKind.CourseAutomation,
                    name = "Course",
                    playbackSpeed = speed,
                ).validate().hasAny,
            )
            assertEquals(1.0, CourseAutomationSession("session", playbackSpeed = speed).playbackSpeed)
        }
        val legacy = Json.decodeFromString(
            Routine.serializer(),
            """{"type":"courseAutomation","id":"old","name":"Course"}""",
        ) as CourseAutomationRoutine
        assertEquals(1.0, legacy.playbackSpeed)
    }

    @Test
    fun `given player is removed on completion then Next advances and the following lesson plays before advancing again`() {
        val runner = CourseAutomationSession("session", 5000, answerQuizzes = false)
        val title = CourseElement("title", tag = "h1", label = "Part:3")
        val next = CourseElement("next", label = "Next")
        val video = CourseElement("video", tag = "video", paused = false)
        val done = CourseElement("done", tag = "h2", label = "Video Completed!")
        fun page(vararg controls: CourseElement) = snapshot(lesson, *controls, document = "spa")
        runner.read(page(title, video, next), 0)
        assertNull(runner.action)
        runner.read(page(title, done, next, CourseElement("quiz", label = "Start Quiz")), 1000)
        assertEquals("next", runner.action?.element)
        runner.acknowledge(runner.action!!.request, true, 1000)
        runner.read(page(title, done, next), 6000)
        assertNull(runner.action, "Do not click Next again before navigation")
        val nextTitle = title.copy(label = "Part:4")
        runner.read(page(nextTitle, video.copy(id = "video4", paused = true), next), 6001)
        assertEquals("play", runner.action?.kind)
        runner.acknowledge(runner.action!!.request, true, 6001)
        runner.read(page(nextTitle, video.copy(id = "video4"), next), 12000)
        assertNull(runner.action, "Never advance a playing video")
        runner.read(page(nextTitle, done.copy(id = "done4"), next), 13000)
        assertEquals("next", runner.action?.element, "React may reuse the same Next DOM node")
        runner.acknowledge(runner.action!!.request, true, 13000)
        runner.read(
            page(title.copy(label = "Part:5"), done, CourseElement("course-link", tag = "a", href = course)),
            19000,
        )
        assertEquals("course-link", runner.action?.element)
    }

    @Test
    fun `given quiz answering is enabled then completed video opens its quiz before Next`() {
        val runner = CourseAutomationSession("session", 5000, answerQuizzes = true)
        val title = CourseElement("title", tag = "h1", label = "Part:3")
        val done = CourseElement("done", tag = "h2", label = "Video Completed!")
        val next = CourseElement("next", label = "Next")
        val quiz = CourseElement("quiz", label = "Start Quiz")

        runner.read(snapshot(lesson, title, done, next, quiz, document = "spa"), 1000)

        assertEquals("quizOpen", runner.action?.kind)
        assertEquals("quiz", runner.action?.element)
        assertEquals("Start Quiz", runner.action?.expectedLabel)
    }

    @Test
    fun `given player disappears without completion evidence then Next remains untouched`() {
        val runner = CourseAutomationSession("session")
        runner.read(snapshot(lesson, CourseElement("next", label = "Next")), 0)
        assertNull(runner.action)
    }

    @Test
    fun `given a chapter video has finished but its quiz keeps the chapter in progress then the next chapter opens`() {
        val runner = CourseAutomationSession("session")
        val chapter = CourseElement("chapter1", label = "1. Mental Health In Progress 0/1 1 Materials", expanded = true)
        runner.read(
            snapshot(course, chapter, CourseElement("watch", label = "Watch video", context = "Part:1 Not Started")),
            0,
        )
        runner.ack()
        runner.read(
            snapshot(
                lesson,
                CourseElement("v", tag = "video", ended = true),
                CourseElement("back", label = "Back to Course"),
            ),
            1000,
        )
        runner.ack()
        runner.read(
            snapshot(
                course,
                chapter.copy(
                    id = "new-header1",
                    label = "1. Mental Health In Progress 1/1 1 Materials",
                    expanded = false,
                ),
                CourseElement("chapter2", label = "2. Stress Not Started 1 Materials", expanded = false),
                document = "return",
            ),
            2000,
        )
        assertEquals("chapter2", runner.action?.element)
    }

    @Test
    fun `given stale dashboard URL reports when real course controls change then every unfinished video is opened after the previous one ends`() {
        val runner = CourseAutomationSession("session")
        val breadcrumb = CourseElement("course", tag = "a", label = "Emotional Wellness", href = course)
        val first = CourseElement("part3", label = "Watch video", context = "1.3 Part:3 VIDEO Not Started Watch video")
        val second = CourseElement("part4", label = "Watch video", context = "1.4 Part:4 VIDEO Not Started Watch video")
        runner.read(snapshot("/dashboard", breadcrumb, first, second), 0)
        assertEquals("part3", runner.action?.element)
        runner.ack()
        val video = CourseElement("video", tag = "video", paused = false)
        val back = CourseElement("back", label = "Back to Course")
        runner.read(snapshot("/dashboard", video, back), 1000)
        assertNull(runner.action, "Never leave while the video is playing")
        runner.read(snapshot("/dashboard", video.copy(paused = true, ended = true), back), 2000)
        assertEquals("back", runner.action?.element)
        runner.ack()
        runner.read(
            snapshot(
                "/dashboard",
                breadcrumb,
                first.copy(label = "Rewatch video", context = "1.3 Part:3 Completed Rewatch video"),
                second,
            ),
            3000,
        )
        assertEquals("part4", runner.action?.element)
    }

    @Test
    fun `given the live dashboard with header icons and footer-only course controls then the first actual course is selected`() {
        val first = "COURSE ID - 0p8rzv Emotional Wellness StrongMindsAtSea 75 % Min. Pass % 96 min Duration"
        val second = "COURSE ID - yjh45t Economic Wellness WealthAtSea 75 % Min. Pass % 71 min Duration"
        val runner = CourseAutomationSession("session")
        runner.read(
            snapshot(
                "/dashboard",
                CourseElement("bell", svg = true, context = "HOME Jagdeep All Courses $first $second"),
                CourseElement(
                    "profile",
                    svg = true,
                    context = "HOME Jagdeep All Courses $first COURSE ID - yjh45t Economic Wellness",
                ),
                CourseElement("heading", tag = "h3", label = "Emotional Wellness", context = first),
                CourseElement("play-first", svg = true, context = "75 % Min. Pass % 96 min Duration"),
                CourseElement("play-second", svg = true, context = "75 % Min. Pass % 71 min Duration"),
            ),
            0,
        )
        assertEquals("play-first", runner.action?.element)
    }

    @Test
    fun `given status-only lesson contexts when the first finishes then the second identical label is still opened`() {
        val runner = CourseAutomationSession("session")
        val rows = arrayOf(
            CourseElement("watch1", label = "Watch video", context = "Not Started Watch video"),
            CourseElement("watch2", label = "Watch video", context = "Not Started Watch video"),
        )
        runner.read(snapshot(course, *rows), 0)
        assertEquals("watch1", runner.action?.element)
        runner.ack()
        runner.read(
            snapshot(
                lesson,
                CourseElement("video", tag = "video", ended = true),
                CourseElement("back", label = "Back to Course"),
            ),
            1000,
        )
        runner.ack()
        runner.read(snapshot(course, *rows, document = "return"), 2000)
        assertEquals("watch2", runner.action?.element)
    }

    @Test
    fun `given a finished row becomes Rewatch video when returning then the next unfinished row keeps its identity`() {
        val runner = CourseAutomationSession("session")
        val first = CourseElement("watch1", label = "Watch video", context = "Not Started Watch video")
        val second = CourseElement("watch2", label = "Watch video", context = "Not Started Watch video")
        runner.read(snapshot(course, first, second), 0)
        runner.ack()
        runner.read(
            snapshot(
                lesson,
                CourseElement("video", tag = "video", ended = true),
                CourseElement("back", label = "Back to Course"),
            ),
            1000,
        )
        runner.ack()
        runner.read(
            snapshot(
                course,
                first.copy(label = "Rewatch video", context = "Completed Rewatch video"),
                second,
                document = "return",
            ),
            2000,
        )
        assertEquals("watch2", runner.action?.element)
    }

    @Test
    fun `given a five second wait when a click opens another page then no action is sent before the wait expires`() {
        val runner = CourseAutomationSession("session", waitAfterClickMillis = 5000)
        runner.read(
            snapshot(
                "/dashboard",
                CourseElement("course", href = course, context = "Wellness Min. Pass 75% Duration 71min"),
            ),
            0,
        )
        runner.acknowledge(runner.action!!.request, true, now = 1000)
        val page = snapshot(course, CourseElement("watch", label = "Watch video", context = "Part 1 Not started"))
        runner.read(page, 1001)
        assertNull(runner.action)
        assertTrue(runner.detail.startsWith("Waiting 5 seconds"))
        runner.read(page, 5999)
        assertNull(runner.action)
        runner.read(page, 6000)
        assertEquals("watch", runner.action?.element)
    }

    @Test
    fun `given a custom wait when a chapter opens in the same document then the next click waits too`() {
        val runner = CourseAutomationSession("session", waitAfterClickMillis = 12000)
        runner.read(snapshot(course, CourseElement("chapter", label = "Chapter 1", expanded = false)), 0)
        runner.acknowledge(runner.action!!.request, true, now = 100)
        val page = snapshot(course, CourseElement("watch", label = "Watch video", context = "Part 1 Not started"))
        runner.read(page, 12099)
        assertNull(runner.action)
        runner.read(page, 12100)
        assertEquals("watch", runner.action?.element)
    }

    @Test
    fun `given saved routine timing when edited or imported then it is preserved and invalid waits are rejected`() {
        val routine = CourseAutomationRoutine("custom", "My course", waitAfterClickMillis = 12000)
        assertEquals("5", RoutineDraft(kind = RoutineKind.CourseAutomation).waitAfterClickSeconds)
        assertEquals("12", routine.toDraft().waitAfterClickSeconds)
        assertEquals(routine, routine.toDraft().toRoutine("custom"))
        assertEquals<Routine>(
            routine,
            Json.decodeFromString(Routine.serializer(), Json.encodeToString(Routine.serializer(), routine)),
        )
        listOf("", "-1", "1.5", "86401", "invalid").forEach {
            assertTrue(routine.toDraft().copy(waitAfterClickSeconds = it).validate().hasAny)
        }
        val legacy = Json.decodeFromString(
            Routine.serializer(),
            """{"type":"courseAutomation","id":"old","name":"Course"}""",
        ) as CourseAutomationRoutine
        assertEquals(5000, legacy.waitAfterClickMillis)
    }

    @Test
    fun `given dashboard course and lesson when video ends then the app opens the next part and returns once`() {
        val runner = CourseAutomationSession("session")
        runner.read(
            snapshot(
                "/dashboard",
                CourseElement("course", href = course, context = "Wellness Min. Pass 75% Duration 71min"),
            ),
            0,
        )
        assertEquals("course", runner.action?.element)
        runner.ack()
        val row = CourseElement("watch", label = "Watch video", context = "Part 1 Video Not started Watch video")
        runner.read(snapshot(course, row, CourseElement("quiz", label = "Assessment")), 1000)
        assertEquals("watch", runner.action?.element)
        runner.ack()
        val video = CourseElement("v", tag = "video")
        val back = CourseElement("back", label = "Back to Course")
        runner.read(snapshot(lesson, video, back), 2000)
        assertEquals("play", runner.action?.kind)
        runner.ack()
        runner.read(snapshot(lesson, video.copy(paused = false), back), 3000)
        assertNull(runner.action)
        runner.read(snapshot(lesson, video.copy(ended = true), back), 4000)
        assertEquals("back", runner.action?.element)
        runner.ack()
        runner.read(snapshot(lesson, video.copy(ended = true), back), 5000)
        assertNull(runner.action)
        runner.read(snapshot(course, row, document = "returned"), 6000)
        runner.read(snapshot(course, row, document = "returned"), 8000)
        assertTrue(runner.completed, "Already-watched lesson is not opened again when the site status lags")
        assertEquals(3, runner.clicks)
    }

    @Test
    fun `given hidden disabled completed and quiz controls when choosing then only an unfinished video is clicked`() {
        val runner = CourseAutomationSession("session")
        runner.read(
            snapshot(
                course,
                CourseElement("disabled", label = "Watch video", context = "Not started", enabled = false),
                CourseElement("hidden", label = "Watch video", context = "Not started", visible = false),
                CourseElement("done", label = "Watch video", context = "VIDEOCompletedWatch video"),
                CourseElement("quiz", label = "Start quiz", context = "Not started"),
                CourseElement("next", label = "Watch video", context = "Part 2 In progress"),
            ),
            0,
        )
        assertEquals("next", runner.action?.element)
    }

    @Test
    fun `given denied playback when the user plays it then automation waits for the real end`() {
        val runner = CourseAutomationSession("session")
        val video = CourseElement("v", tag = "video")
        val back = CourseElement("back", label = "Back to Course")
        runner.read(snapshot(lesson, video, back), 0)
        runner.ack(false)
        runner.read(snapshot(lesson, video, back), 1000)
        assertNull(runner.action)
        assertTrue(runner.detail.contains("Press play"))
        runner.read(snapshot(lesson, video.copy(paused = false), back), 2000)
        assertNull(runner.action)
        runner.read(snapshot(lesson, video.copy(ended = true), back), 3000)
        assertEquals("back", runner.action?.element)
    }

    @Test
    fun `given an old session or unrelated path or truncated snapshot then no action is issued`() {
        val target = CourseElement("watch", label = "Watch video", context = "Not started")
        listOf(
            snapshot(course, target).copy(session = "old"),
            snapshot("/account", target),
            snapshot(course, target).copy(truncated = true),
        ).forEach {
            val runner = CourseAutomationSession("session")
            runner.read(it, 0)
            assertNull(runner.action)
        }
    }

    @Test
    fun `given missing acknowledgement when timed out then it never retries the same click`() {
        val runner = CourseAutomationSession("session")
        val page = snapshot(course, CourseElement("watch", label = "Watch video", context = "Not started"))
        runner.read(page, 0)
        runner.read(page, 16_000)
        runner.read(page, 20_000)
        assertNull(runner.action)
        assertEquals(0, runner.clicks)
        assertTrue(runner.detail.contains("confirm"))
    }

    @Test
    fun `given a disabled unfinished lesson when other lessons are done then the course does not finish early`() {
        val runner = CourseAutomationSession("session")
        runner.read(
            snapshot(
                course,
                CourseElement("done", label = "Watch video", context = "Part 1 Completed"),
                CourseElement("locked", label = "Watch video", context = "Part 2 Not started", enabled = false),
            ),
            0,
        )
        assertFalse(runner.completed)
        assertNull(runner.action)
        assertTrue(runner.detail.contains("available"))
    }

    @Test
    fun `given a second iframe video still playing when the first ends then Back to Course is not clicked`() {
        val runner = CourseAutomationSession("session")
        runner.read(
            snapshot(lesson, CourseElement("v", tag = "video", paused = false), document = "frame").copy(top = false),
            0,
        )
        runner.read(
            snapshot(
                lesson,
                CourseElement("v", tag = "video", ended = true),
                CourseElement("back", label = "Back to Course"),
            ),
            1000,
        )
        assertNull(runner.action)
    }

    @Test
    fun `given chunked inventory when complete then it is assembled and partial or reordered chunks never act`() {
        val assembler = CourseSnapshotAssembler()
        val page = snapshot(course, CourseElement("w", label = "Watch video"))
        val encoded = Json.encodeToString(CourseSnapshot.serializer(), page)
        val split = encoded.length / 2
        val first = CourseWireEvent("courseChunk", "session", "a", 0, 2, encoded.take(split))
        val second = first.copy(index = 1, chunk = encoded.drop(split))
        assertNull(assembler.accept(second))
        assertNull(assembler.accept(first))
        assertEquals(page, assembler.accept(second))
        assertNull(assembler.accept(first.copy(total = 2001)))
        assertNull(assembler.accept(first.copy(chunk = "x".repeat(1001))))
    }

    @Test
    fun `given a new automation routine when saved and exported then its independent type survives`() {
        val routine = CourseAutomationRoutine("new", "My course")
        assertFalse(routine.needsInputAccess())
        assertEquals(routine, routine.toDraft().toRoutine("new"))
        assertEquals<Routine>(
            routine,
            Json.decodeFromString(Routine.serializer(), Json.encodeToString(Routine.serializer(), routine)),
        )
    }
}
