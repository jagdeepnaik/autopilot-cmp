package com.amc.home.domain.amc

import com.amc.autopilot.network.AmcStreamEvent
import com.amc.home.domain.CourseStallRecovery
import com.amc.shared.amc.AmcAdminResult
import com.amc.shared.amc.AmcMethod
import com.amc.shared.amc.AmcRequests
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class LiveRunsTest {
    private class FakeAmc : AmcRequests {
        val sent = mutableListOf<Pair<String, String>>()
        val events = Channel<AmcStreamEvent>(Channel.UNLIMITED)
        var snapshot = """{"runs":[],"commands":[]}"""
        var streams = 0

        override suspend fun send(
            method: AmcMethod,
            path: List<String>,
            query: Map<String, String>,
            body: String?,
        ): AmcAdminResult<String> {
            sent += "${method.name} ${path.joinToString("/")}" to body.orEmpty()
            return AmcAdminResult.Done(
                if (path.getOrNull(1) == "runs" &&
                    method == AmcMethod.Put
                ) {
                    """{"run":{"id":"lr1","clientId":"${path[2]}"}}"""
                } else {
                    "{}"
                },
            )
        }

        override fun stream(path: List<String>): Flow<AmcStreamEvent> = flow {
            streams++
            emit(AmcStreamEvent("snapshot", snapshot))
            while (true) emit(events.receive())
        }
    }

    private val status =
        LiveRunStatus(
            "c1",
            "smy",
            "learning",
            refreshAllowed = true,
            profileName = "Ravi Kumar",
            module = "Emotional Wellness",
            detail = "Watching Part 1.",
            movedAt = 0,
        )

    @Test fun a_run_is_sent_on_change_and_every_minute_and_deleted_at_the_end() = runTest {
        val amc = FakeAmc()
        val runs = AmcLiveRuns(amc, backgroundScope, { currentTime })
        runs.report(status)
        runCurrent()
        assertEquals(listOf("Put live/runs/c1"), amc.sent.map { it.first })
        val body = amc.sent.single().second
        assertTrue(
            "\"phase\":\"learning\"" in body && "\"refreshAllowed\":true" in body &&
                "\"profileName\":\"Ravi Kumar\"" in body,
            body,
        )
        runs.report(status)
        runCurrent()
        assertEquals(1, amc.sent.size, "An unchanged status isn't sent again at once")
        advanceTimeBy(AmcLiveRuns.HEARTBEAT_MILLIS + 1)
        runCurrent()
        assertEquals(2, amc.sent.size, "Sent again within a minute so AMC knows the run is alive")
        runs.report(status.copy(phase = "stalled", refreshAllowed = true))
        runCurrent()
        assertTrue("\"phase\":\"stalled\"" in amc.sent.last().second)
        runs.end("c1")
        runCurrent()
        assertEquals("Delete live/runs/c1", amc.sent.last().first)
        assertEquals(1, amc.streams)
    }

    @Test fun text_changes_wait_but_a_decision_goes_at_once_and_a_result_leaves_out_an_empty_reason() = runTest {
        val amc = FakeAmc()
        val runs = AmcLiveRuns(amc, backgroundScope, { currentTime })
        runs.report(status)
        runCurrent()
        runs.report(status.copy(detail = "Waiting 7 seconds.", movedAt = 1))
        runCurrent()
        assertEquals(1, amc.sent.size, "A text-only change waits")
        val approval =
            LiveApproval(
                "t1",
                "submitAssessment",
                "Emotional Wellness",
                "Submit?",
                listOf(LiveChoice("approve", "Submit")),
            )
        runs.report(status.copy(detail = "Waiting 6 seconds.", approval = approval))
        runCurrent()
        assertEquals(2, amc.sent.size, "A decision goes at once")
        assertTrue("submitAssessment" in amc.sent.last().second)
        runs.report(status.copy(detail = "Waiting 5 seconds.", approval = approval))
        runCurrent()
        assertEquals(2, amc.sent.size)
        advanceTimeBy(AmcLiveRuns.MINOR_EVERY_MILLIS + 1)
        runCurrent()
        assertEquals(3, amc.sent.size, "The latest text follows within a few seconds")
        assertTrue("Waiting 5 seconds." in amc.sent.last().second)
        runs.result("cmd1", done = true)
        runCurrent()
        assertEquals("Post live/commands/cmd1/result" to """{"outcome":"done"}""", amc.sent.last())
    }

    @Test fun a_waiting_start_is_sent_with_its_time_and_the_same_run_moves_on_without_it() = runTest {
        val amc = FakeAmc()
        val runs = AmcLiveRuns(amc, backgroundScope, { currentTime })
        val startsAt = 1_765_000_000_000L
        runs.report(
            LiveRunStatus(
                "w1",
                "smy",
                WAITING_PHASE,
                refreshAllowed = false,
                browser = "Browser 2",
                startsAt = startsAt,
            ),
        )
        runCurrent()
        val waiting = amc.sent.single()
        assertEquals("Put live/runs/w1", waiting.first)
        val expected = kotlin.time.Instant.fromEpochMilliseconds(startsAt).toString()
        assertTrue(
            "\"phase\":\"waiting\"" in waiting.second && "\"startsAt\":\"$expected\"" in waiting.second,
            waiting.second,
        )
        assertTrue("\"browser\":\"Browser 2\"" in waiting.second && "profileName" !in waiting.second, waiting.second)
        advanceTimeBy(AmcLiveRuns.HEARTBEAT_MILLIS + 1)
        runCurrent()
        assertEquals(2, amc.sent.size, "A waiting run is repeated every minute too")
        runs.report(LiveRunStatus("w1", "smy", "learning", refreshAllowed = true, startsAt = startsAt))
        runCurrent()
        assertEquals("Put live/runs/w1", amc.sent.last().first)
        assertTrue("startsAt" !in amc.sent.last().second, "Only a waiting run carries its start time")
    }

    @Test fun a_pending_refresh_for_this_computers_run_is_passed_on_once_and_answered() = runTest {
        val amc = FakeAmc()
        val runs = AmcLiveRuns(amc, backgroundScope, { currentTime })
        val heard = mutableListOf<LiveRefreshRequest>()
        backgroundScope.launch { runs.refreshRequests.collect { heard += it } }
        runs.report(status)
        runCurrent()
        val command = """{"command":{"id":"lc1","runId":"lr1","kind":"refresh","status":"pending"}}"""
        amc.events.trySend(AmcStreamEvent("command", command))
        amc.events.trySend(AmcStreamEvent("command", command))
        amc.events.trySend(
            AmcStreamEvent(
                "command",
                """{"command":{"id":"lc2","runId":"other","kind":"refresh","status":"pending"}}""",
            ),
        )
        runCurrent()
        assertEquals(listOf(LiveRefreshRequest("lc1", "c1")), heard)
        runs.result("lc1", done = false, reason = "In an assessment; not refreshed")
        runCurrent()
        assertEquals("Post live/commands/lc1/result", amc.sent.last().first)
        assertTrue("\"outcome\":\"refused\"" in amc.sent.last().second && "In an assessment" in amc.sent.last().second)
    }

    @Test fun an_approval_and_answer_counts_are_sent_and_a_phones_decision_is_passed_on() = runTest {
        val amc = FakeAmc()
        val runs = AmcLiveRuns(amc, backgroundScope, { currentTime })
        val heard = mutableListOf<LiveApprovalRequest>()
        val refreshes = mutableListOf<LiveRefreshRequest>()
        backgroundScope.launch { runs.approvalRequests.collect { heard += it } }
        backgroundScope.launch { runs.refreshRequests.collect { refreshes += it } }
        runs.report(
            status.copy(
                phase = "needsYou",
                approval = LiveApproval(
                    "t1",
                    "submitAssessment",
                    "Emotional Wellness",
                    "Submit?",
                    listOf(LiveChoice("approve", "Submit")),
                ),
                answers = LiveAnswerCounts(
                    LiveAssessmentCount("Emotional Wellness", 20, 18, 1, 1),
                    listOf(LiveLearned("quiz", "Emotional Wellness quiz", 3)),
                ),
            ),
        )
        runCurrent()
        val body = amc.sent.last().second
        assertTrue("\"approval\":{\"token\":\"t1\",\"kind\":\"submitAssessment\"" in body, body)
        assertTrue("\"choices\":[{\"id\":\"approve\",\"label\":\"Submit\"}]" in body, body)
        assertTrue(
            "\"assessment\":{\"module\":\"Emotional Wellness\",\"total\":20,\"bank\":18,\"phone\":1,\"browser\":1}" in
                body,
            body,
        )
        assertTrue("\"learned\":[{\"source\":\"quiz\",\"from\":\"Emotional Wellness quiz\",\"count\":3}]" in body, body)
        amc.events.trySend(
            AmcStreamEvent(
                "command",
                """{"command":{"id":"lc9","runId":"lr1","kind":"approve","status":"pending","token":"t1","choice":"approve"}}""",
            ),
        )
        runCurrent()
        assertEquals(listOf(LiveApprovalRequest("lc9", "c1", "t1", "approve")), heard)
        assertTrue(refreshes.isEmpty())
    }

    @Test fun a_refresh_from_the_phone_reloads_without_using_up_automatic_reloads() {
        val recovery = CourseStallRecovery()
        val request = recovery.requestRefresh(1_000)
        assertEquals(request, recovery.pendingRequest)
        assertEquals(0, recovery.reloads)
        recovery.acknowledged(request, success = true, problem = null, now = 1_500)
        assertEquals(0L, recovery.pendingRequest)
    }
}
