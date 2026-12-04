package com.jagdeep.home.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

@OptIn(ExperimentalCoroutinesApi::class)
class DelayedStartsTest {
    private val routine = CourseAutomationRoutine(id = "r", name = "Sagar Mein Yog")
    private val started = mutableListOf<String>()
    private val told = mutableListOf<String>()
    private var free = true
    private var ids = 0

    private fun TestScope.starts() = DelayedStarts(backgroundScope, { testScheduler.currentTime }, { "s${++ids}" },
        ready = { free }, start = { _, browser -> started += browser; null }, tell = { told += it })

    @Test fun startsOnceWhenItsTimeComes() = runTest {
        val starts = starts()
        starts.schedule(routine, "b1", "Browser 1", 30 * 60_000L)
        assertEquals(1, starts.pending.value.size)
        advanceTimeBy(30 * 60_000L - 1); runCurrent()
        assertTrue(started.isEmpty())
        advanceTimeBy(2); runCurrent()
        assertEquals(listOf("b1"), started)
        assertTrue(starts.pending.value.isEmpty())
        assertEquals(listOf("Started Sagar Mein Yog in Browser 1."), told)
    }

    @Test fun aCancelledStartNeverHappens() = runTest {
        val starts = starts()
        val item = starts.schedule(routine, "b1", "Browser 1", 60 * 60_000L)
        starts.cancel(item.id)
        advanceTimeBy(2 * 60 * 60_000L); runCurrent()
        assertTrue(started.isEmpty() && starts.pending.value.isEmpty())
    }

    @Test fun aBrowserThatIsntReadyIsWaitedForThenSkipped() = runTest {
        val starts = starts()
        free = false
        starts.schedule(routine, "b1", "Browser 1", 0)
        advanceTimeBy(5 * 60_000L); runCurrent()
        assertTrue(started.isEmpty())
        assertTrue(starts.waiting("b1"))
        advanceTimeBy(6 * 60_000L); runCurrent()
        assertTrue(started.isEmpty())
        assertTrue(told.single().contains("didn't start in Browser 1"))
        assertTrue(starts.pending.value.isEmpty())
    }

    @Test fun aBrowserThatBecomesReadyStartsThen() = runTest {
        val starts = starts()
        free = false
        starts.schedule(routine, "b1", "Browser 1", 0)
        advanceTimeBy(60_000L); runCurrent()
        free = true
        advanceTimeBy(DelayedStarts.CHECK_MILLIS); runCurrent()
        assertEquals(listOf("b1"), started)
    }
}

class DelayParsingTest {
    @Test fun readsAnyTypedTime() {
        val cases = mapOf("" to 0, "0" to 0, "45" to 45, "45m" to 45, "45 min" to 45, "90" to 90, "1:30" to 90, "1h30" to 90,
            "2h" to 120, "1.5h" to 90, "24:00" to 1440)
        cases.forEach { (text, minutes) -> assertEquals(minutes, DelayedStarts.parseDelay(text), text) }
        listOf("abc", "1:75", "25:00", "-5", "1441").forEach { assertEquals(null, DelayedStarts.parseDelay(it), it) }
        assertEquals("1 h 30 min", DelayedStarts.delayText(90))
    }
}
