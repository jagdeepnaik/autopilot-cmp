package com.amc.monitor

import com.amc.autopilot.network.AmcStreamEvent
import com.amc.monitor.live.domain.LiveMonitor
import com.amc.monitor.live.domain.LiveSend
import com.amc.monitor.live.domain.approvalText
import com.amc.monitor.live.domain.phaseText
import com.amc.monitor.live.domain.sourcesText
import com.amc.monitor.live.domain.summary
import com.amc.shared.amc.AmcAccount
import com.amc.shared.amc.AmcAdminResult
import com.amc.shared.amc.AmcMethod
import com.amc.shared.amc.AmcProblem
import com.amc.shared.amc.AmcRequests
import com.amc.shared.amc.AmcSync
import com.amc.shared.amc.AmcSyncState
import com.amc.shared.amc.NoAmcSync
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class LiveMonitorTest {
    private class FakeAmc(account: AmcAccount? = AmcAccount("Rita", id = "u1")) :
        AmcSync by NoAmcSync,
        AmcRequests {
        override val state = MutableStateFlow(AmcSyncState(available = true, restored = true, account = account))
        override val requests: AmcRequests get() = this
        val sent = mutableListOf<Pair<String, String?>>()
        val results = ArrayDeque<AmcAdminResult<String>>()
        var open = 0
        var connections = 0
        private var events = Channel<AmcStreamEvent?>(Channel.UNLIMITED)
        override suspend fun send(
            method: AmcMethod,
            path: List<String>,
            query: Map<String, String>,
            body: String?,
        ): AmcAdminResult<String> {
            sent += path.joinToString("/") to body
            return results.removeFirstOrNull() ?: AmcAdminResult.Done("{}")
        }
        override fun stream(path: List<String>): Flow<AmcStreamEvent> = flow {
            connections++
            open++
            try {
                while (true) emit(events.receive() ?: return@flow)
            } finally {
                open--
            }
        }
        fun event(name: String, data: String) = events.trySend(AmcStreamEvent(name, data))
        fun drop() = events.trySend(null)
    }

    private class Setup(scope: TestScope, account: AmcAccount? = AmcAccount("Rita", id = "u1")) {
        val amc = FakeAmc(account)
        val monitor = LiveMonitor(amc, scope.backgroundScope).also { it.start() }
        val state get() = monitor.state.value
    }

    private val session = """{"id":"s1","profileName":"Asha","computer":"AutoPilot on Windows",""" +
        """"module":"Emotional Wellness","phase":"assessment","computerConnected":true}"""
    private fun question(status: String = "open", extra: String = "") =
        """{"id":"q1","sessionId":"s1","module":"Emotional Wellness","question":"Which?","options":["One","Two"],"number":3,"total":20,"status":"$status"$extra}"""
    private fun snapshot(vararg questions: String) =
        """{"sessions":[$session],"questions":[${questions.joinToString(",")}]}"""

    @Test fun it_connects_only_while_wanted_and_signed_in_as_an_ordinary_account() = runTest {
        val setup = Setup(this)
        runCurrent()
        assertEquals(0, setup.amc.open)
        setup.monitor.setOnScreen(true)
        runCurrent()
        assertEquals(1, setup.amc.open)
        setup.monitor.setBackground(true)
        setup.monitor.setOnScreen(false)
        runCurrent()
        assertEquals(1, setup.amc.open)
        assertEquals(1, setup.amc.connections, "the same connection carries on")
        setup.monitor.setBackground(false)
        runCurrent()
        assertEquals(0, setup.amc.open)
        val admin = Setup(this, AmcAccount("Admin", role = "admin", id = "u0"))
        admin.monitor.setOnScreen(true)
        runCurrent()
        assertEquals(0, admin.amc.open)
    }

    @Test fun a_runs_approval_and_answer_counts_show_and_a_decision_is_sent_once() = runTest {
        val setup = Setup(this)
        setup.monitor.setOnScreen(true)
        runCurrent()
        val run = """{"id":"r1","profileName":"Asha","phase":"needsYou","module":"Emotional Wellness",""" +
            """"approval":{"token":"t1","kind":"submitAssessment","module":"Emotional Wellness","text":"Submit?",""" +
            """"choices":[{"id":"approve","label":"Submit"}]},""" +
            """"answers":{"assessment":{"module":"Emotional Wellness","total":20,"bank":18,"phone":1,"browser":1},"learned":[{"source":"quiz","from":"Emotional Wellness quiz","count":3}]}}"""
        setup.amc.event("snapshot", """{"sessions":[],"questions":[],"runs":[$run]}""")
        runCurrent()
        val shown = setup.state.runs.single()
        assertEquals("Submit?", shown.approval?.text)
        assertEquals(20, shown.answers?.assessment?.answered)
        assertEquals("18 bank · 1 phone · 1 browser", shown.answers?.assessment?.sourcesText())
        setup.amc.results +=
            AmcAdminResult.Done(
                """{"command":{"id":"c1","runId":"r1","kind":"approve","status":"pending","token":"t1","choice":"approve"}}""",
            )
        setup.monitor.approve("r1", "t1", "approve")
        runCurrent()
        setup.monitor.approve("r1", "t1", "approve")
        runCurrent()
        assertEquals(
            listOf<Pair<String, String?>>("live/runs/r1/approve" to """{"token":"t1","choice":"approve"}"""),
            setup.amc.sent,
        )
        assertEquals("pending", setup.state.approvals["r1"]?.status)
        assertTrue(setup.state.commands.isEmpty(), "An approval isn't a refresh")
        setup.amc.event(
            "command",
            """{"command":{"id":"c1","runId":"r1","kind":"approve","status":"refused","reason":"Already decided on the computer","token":"t1","choice":"approve"}}""",
        )
        runCurrent()
        assertEquals("Already decided on the computer", setup.state.approvals["r1"]?.approvalText())
    }

    @Test fun a_start_set_for_later_shows_as_waiting_with_its_time_and_never_alerts() = runTest {
        val setup = Setup(this)
        setup.monitor.setOnScreen(true)
        runCurrent()
        val waiting =
            """{"id":"r2","clientId":"c2","computer":"Desk","browser":"Browser 2","routine":"smy",""" +
                """"phase":"waiting",""" +
                """"refreshAllowed":false,"startsAt":"2026-12-05T10:30:00.000Z"}"""
        setup.amc.event("snapshot", """{"sessions":[],"questions":[],"runs":[$waiting]}""")
        runCurrent()
        val run = setup.state.runs.single()
        assertTrue(run.waiting)
        assertFalse(run.needsAttention, "A waiting start is never worth a notification")
        assertEquals(kotlin.time.Instant.parse("2026-12-05T10:30:00Z").toEpochMilliseconds(), run.startsAtMillis)
        assertEquals("Waiting to start", run.phaseText())
        assertEquals("Connected. No routine is running.", setup.state.log.first().text)
        // The same run moves on when its time comes.
        setup.amc.event(
            "run",
            """{"run":{"id":"r2","computer":"Desk","browser":"Browser 2","routine":"smy","phase":"learning","profileName":"Asha","startsAt":null}}""",
        )
        runCurrent()
        val moved = setup.state.runs.single()
        assertFalse(moved.waiting)
        assertEquals(null, moved.startsAtMillis)
        assertFalse(setup.state.log.any { it.attention })
    }

    @Test fun a_run_from_an_older_amc_without_a_start_time_still_shows() = runTest {
        val setup = Setup(this)
        setup.monitor.setOnScreen(true)
        runCurrent()
        setup.amc.event(
            "snapshot",
            """{"sessions":[],"questions":[],"runs":[{"id":"r1","profileName":"Asha","phase":"learning","module":"Emotional Wellness"}]}""",
        )
        runCurrent()
        val run = setup.state.runs.single()
        assertEquals(null, run.startsAt)
        assertFalse(run.waiting)
        assertEquals("Learning", run.phaseText())
    }

    @Test fun the_activity_log_shows_what_the_connection_hears_newest_first() = runTest {
        val setup = Setup(this)
        setup.monitor.setOnScreen(true)
        runCurrent()
        setup.amc.event("snapshot", """{"sessions":[],"questions":[],"runs":[]}""")
        runCurrent()
        setup.amc.event(
            "run",
            """{"run":{"id":"r1","profileName":"Asha","browser":"Browser 2","phase":"learning","module":"Emotional Wellness"}}""",
        )
        runCurrent()
        setup.amc.event(
            "run",
            """{"run":{"id":"r1","profileName":"Asha","browser":"Browser 2","phase":"learning","module":"Emotional Wellness","detail":"Watching Part 3."}}""",
        )
        runCurrent()
        setup.amc.event(
            "run",
            """{"run":{"id":"r1","profileName":"Asha","browser":"Browser 2","phase":"needsYou","module":"Emotional Wellness","detail":"Approve?"}}""",
        )
        runCurrent()
        assertEquals(
            listOf(
                "Asha · Browser 2: Needs you · Approve?",
                "Asha · Browser 2: Watching Part 3.",
                "Asha · Browser 2: Learning · Emotional Wellness",
                "Connected. No routine is running.",
            ),
            setup.state.log.map { it.text },
        )
        assertTrue(setup.state.log.first().attention)
    }

    @Test fun a_check_is_answered_at_once() = runTest {
        val setup = Setup(this)
        setup.monitor.setOnScreen(true)
        runCurrent()
        setup.amc.event("check", """{"nonce":"abc"}""")
        runCurrent()
        assertEquals(listOf<Pair<String, String?>>("live/checks/abc" to "{}"), setup.amc.sent)
    }

    @Test fun a_question_waits_until_answered_and_shows_what_became_of_it() = runTest {
        val setup = Setup(this)
        setup.monitor.setOnScreen(true)
        runCurrent()
        setup.amc.event("snapshot", snapshot())
        setup.amc.event("ask", """{"question":${question()}}""")
        runCurrent()
        assertTrue(setup.state.connected)
        assertEquals(listOf("q1"), setup.state.asking.map { it.id })
        assertEquals("Waiting for your answer", setup.state.summary())
        setup.amc.results +=
            AmcAdminResult.Done("""{"question":${question("answered", ""","source":"remote","chosen":1""")}}""")
        setup.monitor.answer("q1", 1)
        runCurrent()
        assertEquals("live/questions/q1/answer" to """{"option":1}""", setup.amc.sent.single())
        assertTrue(setup.state.asking.isEmpty())
        assertEquals("Two", setup.state.questions.single().chosenText)
        assertEquals("Asha · Emotional Wellness · question 3 of 20", setup.state.summary())
        setup.amc.event("question", """{"question":${question("done", ""","source":"remote","chosen":1""")}}""")
        runCurrent()
        assertEquals("done", setup.state.questions.single().status)
    }

    @Test fun a_lost_reply_is_repeated_and_a_second_phone_is_told() = runTest {
        val setup = Setup(this)
        setup.monitor.setOnScreen(true)
        runCurrent()
        setup.amc.event("snapshot", snapshot(question()))
        runCurrent()
        setup.amc.results += listOf(AmcAdminResult.Failed(AmcProblem.Offline), AmcAdminResult.Done("{}"))
        setup.monitor.answer("q1", 0)
        setup.monitor.answer("q1", 1)
        runCurrent()
        assertIs<LiveSend.Sending>(setup.state.sending["q1"])
        advanceTimeBy(3_000)
        runCurrent()
        assertEquals(
            listOf("""{"option":0}""", """{"option":0}"""),
            setup.amc.sent.map {
                it.second
            },
            "one answer, sent twice",
        )
        assertFalse("q1" in setup.state.sending)
        setup.amc.results += AmcAdminResult.Failed(AmcProblem.Conflict)
        setup.monitor.answer("q1", 1)
        runCurrent()
        assertIs<LiveSend.Failed>(setup.state.sending["q1"])
    }

    @Test fun a_dropped_connection_comes_back_with_everything_still_open() = runTest {
        val setup = Setup(this)
        setup.monitor.setOnScreen(true)
        runCurrent()
        setup.amc.event("snapshot", snapshot())
        runCurrent()
        setup.amc.drop()
        runCurrent()
        assertFalse(setup.state.connected)
        assertEquals(1, setup.state.sessions.size, "what was shown stays while it reconnects")
        advanceTimeBy(1_500)
        runCurrent()
        assertEquals(2, setup.amc.connections)
        setup.amc.event("snapshot", snapshot(question()))
        runCurrent()
        assertEquals(1, setup.state.asking.size)
    }

    @Test fun an_ended_assessment_asks_nothing_and_another_account_starts_empty() = runTest {
        val setup = Setup(this)
        setup.monitor.setOnScreen(true)
        runCurrent()
        setup.amc.event("snapshot", snapshot(question()))
        runCurrent()
        setup.amc.event("session", """{"session":${session.dropLast(1)},"endedAt":"2026-12-02T10:00:00.000Z"}}""")
        runCurrent()
        assertTrue(setup.state.asking.isEmpty())
        assertEquals("withdrawn", setup.state.questions.single().status)
        assertEquals("Connected. No assessment is running.", setup.state.summary())
        setup.amc.state.value = setup.amc.state.value.copy(account = AmcAccount("Ben", id = "u2"))
        runCurrent()
        assertTrue(setup.state.sessions.isEmpty() && setup.state.questions.isEmpty())
        assertEquals(1, setup.amc.open)
    }
}
