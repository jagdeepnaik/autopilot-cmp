package com.amc.home.domain

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class DelayedStartsTest {
    private val routine = CourseAutomationRoutine(id = "r", name = "Sagar Mein Yog")
    private val started = mutableListOf<String>()
    private val handed = mutableListOf<String>()
    private val live = RecordingLiveRuns()
    private var refusal: String? = null
    private val told = mutableListOf<String>()
    private var free = true
    private var ids = 0

    private fun TestScope.starts() = DelayedStarts(
        backgroundScope,
        { testScheduler.currentTime },
        { "s${++ids}" },
        ready = { free },
        start = { _, browser, runClientId ->
            started += browser
            handed += runClientId
            refusal
        },
        tell = {
            told +=
                it
        },
        liveRuns = live,
        newClientId = { "c$ids" },
    )

    @Test fun startsOnceWhenItsTimeComes() = runTest {
        val starts = starts()
        starts.schedule(routine, "b1", "Browser 1", 30 * 60_000L)
        assertEquals(1, starts.pending.value.size)
        advanceTimeBy(30 * 60_000L - 1)
        runCurrent()
        assertTrue(started.isEmpty())
        advanceTimeBy(2)
        runCurrent()
        assertEquals(listOf("b1"), started)
        assertTrue(starts.pending.value.isEmpty())
        assertEquals(listOf("Started Sagar Mein Yog in Browser 1."), told)
    }

    @Test fun theSignedInPersonIsReadWhenStartIsPressedAndShownWhileWaiting() = runTest {
        val starts = DelayedStarts(
            backgroundScope, { testScheduler.currentTime }, { "s${++ids}" },
            ready = { free }, start = { _, browser, runClientId ->
                started += browser
                handed += runClientId
                refusal
            }, tell = {
                told +=
                    it
            },
            liveRuns = live, newClientId = { "c$ids" }, identify = { browser ->
                if (browser ==
                    "b1"
                ) {
                    "Asha Rao"
                } else {
                    null
                }
            },
        )
        starts.schedule(routine, "b1", "Browser 1", 30 * 60_000L)
        runCurrent()
        assertEquals("Asha Rao", starts.pending.value.single().profileName)
        assertEquals("Asha Rao", live.reported.last().profileName)
        assertTrue(started.isEmpty(), "Reading the person starts nothing")
        advanceTimeBy(30 * 60_000L + 1)
        runCurrent()
        assertEquals(listOf("b1"), started)
        assertTrue(starts.pending.value.isEmpty())
    }

    @Test fun aCancelledStartNeverHappens() = runTest {
        val starts = starts()
        val item = starts.schedule(routine, "b1", "Browser 1", 60 * 60_000L)
        starts.cancel(item.id)
        advanceTimeBy(2 * 60 * 60_000L)
        runCurrent()
        assertTrue(started.isEmpty() && starts.pending.value.isEmpty())
    }

    @Test fun aBrowserThatIsntReadyIsWaitedForThenSkipped() = runTest {
        val starts = starts()
        free = false
        starts.schedule(routine, "b1", "Browser 1", 0)
        advanceTimeBy(5 * 60_000L)
        runCurrent()
        assertTrue(started.isEmpty())
        assertTrue(starts.waiting("b1"))
        advanceTimeBy(6 * 60_000L)
        runCurrent()
        assertTrue(started.isEmpty())
        assertTrue(told.single().contains("didn't start in Browser 1"))
        assertTrue(starts.pending.value.isEmpty())
    }

    @Test fun aBrowserThatBecomesReadyStartsThen() = runTest {
        val starts = starts()
        free = false
        starts.schedule(routine, "b1", "Browser 1", 0)
        advanceTimeBy(60_000L)
        runCurrent()
        free = true
        advanceTimeBy(DelayedStarts.CHECK_MILLIS)
        runCurrent()
        assertEquals(listOf("b1"), started)
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class DelayedStartsLiveRunsTest {
    private val smy = CourseAutomationRoutine(id = "r", name = "Sagar Mein Yog")
    private val live = RecordingLiveRuns()
    private val handed = mutableListOf<String>()
    private var free = true
    private var refusal: String? = null
    private var ids = 0

    private fun TestScope.starts() = DelayedStarts(
        backgroundScope,
        { testScheduler.currentTime },
        { "s${++ids}" },
        ready = { free },
        start = { _, _, runClientId ->
            handed += runClientId
            refusal
        },
        tell = { },
        liveRuns = live,
        newClientId = { "client-$ids" },
    )

    @Test fun aScheduledStartIsShownAsAWaitingRunWithItsTime() = runTest {
        val starts = starts()
        advanceTimeBy(1_000)
        val item = starts.schedule(smy, "b1", "Browser 1", 30 * 60_000L)
        runCurrent()
        val status = live.reported.single()
        assertEquals("client-1", status.clientId)
        assertEquals(item.clientId, status.clientId)
        assertEquals("smy", status.routine)
        assertEquals("waiting", status.phase)
        assertEquals("Browser 1", status.browser)
        assertEquals(1_000 + 30 * 60_000L, status.startsAt)
        assertEquals(false, status.refreshAllowed)
        assertEquals(null, status.profileName)
    }

    @Test fun aCancelledStartEndsItsWaitingRun() = runTest {
        val starts = starts()
        val item = starts.schedule(smy, "b1", "Browser 1", 60_000L)
        starts.cancel(item.id)
        assertEquals(listOf("client-1"), live.ended)
        advanceTimeBy(2 * 60_000L)
        runCurrent()
        assertTrue(handed.isEmpty())
    }

    @Test fun aSkippedStartEndsItsWaitingRun() = runTest {
        val starts = starts()
        free = false
        starts.schedule(smy, "b1", "Browser 1", 0)
        advanceTimeBy(DelayedStarts.WAIT_MILLIS + DelayedStarts.CHECK_MILLIS * 2)
        runCurrent()
        assertEquals(listOf("client-1"), live.ended)
        assertTrue(handed.isEmpty())
    }

    @Test fun anSmyStartCarriesTheSameRunOn() = runTest {
        val starts = starts()
        starts.schedule(smy, "b1", "Browser 1", 60_000L)
        advanceTimeBy(60_001)
        runCurrent()
        assertEquals(listOf("client-1"), handed)
        assertTrue(live.ended.isEmpty(), "The SMY run reports under the same id")
    }

    @Test fun aStartThatFailsOrDoesntReportEndsItsWaitingRun() = runTest {
        val starts = starts()
        refusal = "Chrome isn't connected"
        starts.schedule(smy, "b1", "Browser 1", 0)
        advanceTimeBy(1)
        runCurrent()
        assertEquals(listOf("client-1"), live.ended)
        refusal = null
        starts.schedule(DgsELearningRoutine(id = "d", name = "DGS"), "b2", "Browser 2", 0)
        advanceTimeBy(1)
        runCurrent()
        assertEquals("dgs", live.reported.last().routine)
        assertEquals(
            listOf("client-1", "client-2"),
            live.ended,
            "DGS runs don't report to AMC, so the waiting run ends",
        )
    }

    @Test fun routinesOutsideABrowserTabAreNotReported() = runTest {
        val starts = starts()
        starts.schedule(ScrollClickRoutine(id = "s", name = "Scroll"), "b1", "Browser 1", 60_000L).let {
            starts.cancel(it.id)
        }
        runCurrent()
        assertTrue(live.reported.isEmpty() && live.ended.isEmpty())
    }
}

class DelayParsingTest {
    @Test fun readsAnyTypedTime() {
        val cases = mapOf(
            "" to 0, "0" to 0, "45" to 45, "45m" to 45, "45 min" to 45, "90" to 90, "1:30" to 90,
            "1h30" to 90,
            "2h" to 120, "1.5h" to 90, "24:00" to 1440,
        )
        cases.forEach { (text, minutes) -> assertEquals(minutes, DelayedStarts.parseDelay(text), text) }
        listOf("abc", "1:75", "25:00", "-5", "1441").forEach { assertEquals(null, DelayedStarts.parseDelay(it), it) }
        assertEquals("1 h 30 min", DelayedStarts.delayText(90))
    }
}

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class RescheduleTest {
    @Test fun aWaitingStartCanMoveOrStartNowKeepingItsId() = kotlinx.coroutines.test.runTest {
        val started = mutableListOf<String>()
        val starts = DelayedStarts(
            backgroundScope,
            { testScheduler.currentTime },
            { "s1" },
            ready = { true },
            start = { _, browser, _ ->
                started += browser
                null
            },
            tell = {},
        )
        val item = starts.schedule(CourseAutomationRoutine("r", "Course"), "b1", "Test-1", 60 * 60_000L)
        val moved = starts.reschedule(item.id, 10 * 60_000L)!!
        assertEquals(item.id, moved.id)
        assertEquals(item.clientId, moved.clientId)
        assertEquals(10 * 60_000L, moved.at)
        advanceTimeBy(10 * 60_000L + 1)
        runCurrent()
        assertEquals(listOf("b1"), started, "Started at the new time, once")
        advanceTimeBy(2 * 60 * 60_000L)
        runCurrent()
        assertEquals(listOf("b1"), started, "The old time doesn't start it again")
        val later = starts.schedule(CourseAutomationRoutine("r", "Course"), "b2", "Test-2", 60 * 60_000L)
        starts.reschedule(later.id, 0)
        runCurrent()
        assertEquals(listOf("b1", "b2"), started, "Start now")
    }
}
