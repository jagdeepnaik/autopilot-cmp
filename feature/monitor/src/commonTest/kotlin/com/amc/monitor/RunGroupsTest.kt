package com.amc.monitor

import com.amc.monitor.kit.formatClockTime
import com.amc.monitor.live.domain.LiveRun
import com.amc.monitor.live.domain.LiveRunApproval
import com.amc.monitor.live.domain.byComputer
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Runs by computer, with a tab per browser only when a computer runs in more than one (owner request, 5 December 2026). */
class RunGroupsTest {
    private fun run(
        id: String,
        computer: String,
        browser: String?,
        phase: String = "learning",
        startsAt: String? = null,
        endedAt: String? = null,
    ) = LiveRun(id, computer = computer, browser = browser, phase = phase, startsAt = startsAt, endedAt = endedAt)

    @Test fun runs_are_grouped_by_computer_with_tabs_only_for_several_browsers() {
        val groups = listOf(
            run("1", "Desk", "Browser 1"),
            run("2", "Laptop", "Browser 1"),
            run("3", "Desk", "Browser 2", phase = "waiting", startsAt = "2026-12-05T10:30:00Z"),
            run("4", "Desk", "Browser 1", phase = "finished"),
        ).byComputer()
        assertEquals(listOf("Desk", "Laptop"), groups.map { it.computer })
        val desk = groups.first()
        assertTrue(desk.showTabs)
        assertEquals(listOf("Browser 1", "Browser 2"), desk.browsers.map { it.label })
        assertEquals(listOf("1"), desk.browsers[0].runs.map { it.id }, "An ended run isn't shown")
        assertTrue(desk.browsers[1].runs.single().waiting)
        assertFalse(groups[1].showTabs, "One browser: no tabs")
    }

    @Test fun the_order_is_fixed_and_a_run_that_needs_the_person_stays_in_place() {
        val approval = LiveRunApproval("t", text = "Submit?")
        val runs = listOf(
            run("1", "Laptop", "Browser 1"),
            run("2", "Desk", "Browser 1"),
            run("3", "Laptop", "Browser 2").copy(approval = approval),
            run("4", "Laptop", "Browser 1", phase = "waiting", startsAt = "2026-12-05T11:00:00Z"),
            run("5", "Laptop", "Browser 1", phase = "waiting", startsAt = "2026-12-05T10:00:00Z"),
        )
        val groups = runs.byComputer()
        assertEquals(listOf("Desk", "Laptop"), groups.map { it.computer }, "Computers by name, not by who needs you")
        val laptop = groups.last()
        assertEquals(listOf("Browser 1", "Browser 2"), laptop.browsers.map { it.browser })
        assertEquals(0, laptop.firstTab, "The screen never jumps to another tab by itself")
        assertTrue(laptop.needsYou)
        assertEquals(
            listOf("1", "5", "4"),
            laptop.browsers[0].runs.map {
                it.id
            },
            "Running first, then waiting, soonest first",
        )
        assertEquals(groups, runs.reversed().byComputer(), "Updates arriving in another order change nothing")
    }

    @Test fun a_run_without_a_browser_name_is_labelled_plainly() {
        val group = listOf(run("1", "Desk", null), run("2", "Desk", "Browser 2")).byComputer().single()
        assertEquals(listOf("Browser", "Browser 2"), group.browsers.map { it.label })
    }

    @Test fun a_start_time_reads_as_a_time_of_day() {
        val now = kotlin.time.Instant.parse("2026-12-05T08:00:00Z").toEpochMilliseconds()
        assertEquals("10:30 am", formatClockTime("2026-12-05T10:30:00Z", now, TimeZone.UTC))
        assertEquals("tomorrow, 1:05 am", formatClockTime("2026-12-06T01:05:00Z", now, TimeZone.UTC))
        assertEquals(null, formatClockTime(null, now, TimeZone.UTC))
    }
}
