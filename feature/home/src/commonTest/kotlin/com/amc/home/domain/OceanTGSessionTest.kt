package com.amc.home.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The OLP routine's decisions (owner report, 4 December 2026: it went back and forth and re-opened chapters). */
class OceanTGSessionTest {
    private var clock = 0L
    private val session =
        OceanTGSession("s", answerPracticeQuestions = true, courseCodes = listOf("1234"), now = { clock })

    private fun course(
        code: String? = "1234",
        chapters: List<OceanChapter> = listOf(OceanChapter("7", "Chapter 1", "Not attempted")),
    ) = OceanReading(
        session = "s",
        document = "course",
        top = true,
        path = "/OLP/elearning/details/42",
        courseTitle = "Course",
        courseCode = code,
        chapters = chapters,
    )

    private fun player(hasNext: Boolean = true, media: String = "none") = OceanReading(
        session = "s",
        document = "player",
        top = false,
        chapterTitle = "Chapter 1",
        media = media,
        hasNext = hasNext,
    )

    @Test
    fun aCoursePageStillLoadingIsWaitedForNotSearchedAwayFrom() {
        session.read(course(code = null, chapters = emptyList()))
        assertNull(session.action)
        assertEquals("Waiting for the course page to load", session.progress.detail)
        session.read(course(chapters = emptyList()))
        assertNull(session.action)
    }

    @Test
    fun aLoadedCoursePageOpensItsFirstUnfinishedChapterOnce() {
        session.read(course())
        val open = session.action!!
        assertEquals("openChapter", open.kind)
        assertEquals("7", open.target)
        session.acknowledge(open.request, true)
        clock += 5_000
        session.read(course())
        assertNull(session.action, "the chapter is still loading: no second click")
        clock += 20_000
        session.read(course())
        assertEquals("openChapter", session.action?.kind, "no player after 20 s: try again")
    }

    @Test
    fun theCoursePageUnderAnOpenPlayerIsLeftAlone() {
        session.read(player())
        val next = session.action!!
        assertEquals("next", next.kind)
        session.acknowledge(next.request, true)
        clock += 2_000
        session.read(course())
        assertNull(session.action)
        clock += 20_000
        session.read(course())
        assertEquals("openChapter", session.action?.kind, "the player went quiet: the course page leads again")
    }

    @Test
    fun aFrameThatIsNotThePlayerIsIgnored() {
        session.read(player(hasNext = false))
        assertNull(session.action)
        session.read(player(hasNext = false, media = "playing"))
        assertEquals("Watching Chapter 1", session.progress.detail)
    }

    @Test
    fun theWrongCourseStillSearchesForTheRightOne() {
        session.read(course(code = "9999"))
        assertEquals("searchCourse", session.action?.kind)
        assertEquals("1234", session.action?.target)
    }
}
