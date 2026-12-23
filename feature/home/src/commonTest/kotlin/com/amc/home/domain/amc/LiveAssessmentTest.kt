package com.amc.home.domain.amc

import com.amc.autopilot.network.AmcStreamEvent
import com.amc.shared.amc.AmcAdminResult
import com.amc.shared.amc.AmcMethod
import com.amc.shared.amc.AmcProblem
import com.amc.shared.amc.AmcRequests
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class LiveAssessmentTest {
    private class FakeAmc : AmcRequests {
        val sent = mutableListOf<Pair<String, String>>()
        var offline = false
        var ready = true
        var problem: AmcProblem? = null
        var connections = 0
        var events = Channel<AmcStreamEvent?>(Channel.UNLIMITED)
        private var questions = 0

        override suspend fun send(
            method: AmcMethod,
            path: List<String>,
            query: Map<String, String>,
            body: String?,
        ): AmcAdminResult<String> {
            if (offline) return AmcAdminResult.Failed(AmcProblem.Offline)
            problem?.let { return AmcAdminResult.Failed(it) }
            sent += "${method.name} ${path.joinToString("/")}" to body.orEmpty()
            return AmcAdminResult.Done(
                when {
                    path.last() == "sessions" -> """{"session":{"id":"ls1"}}"""
                    path.last() == "check" -> """{"ready":$ready}"""
                    path.last() == "questions" -> """{"question":{"id":"q${++questions}","status":"open"}}"""
                    else -> "{}"
                },
            )
        }

        override fun stream(path: List<String>): Flow<AmcStreamEvent> = flow {
            connections++
            if (offline) throw IllegalStateException("offline")
            emit(AmcStreamEvent("snapshot", """{"sessions":[],"questions":[]}"""))
            while (true) emit(events.receive() ?: return@flow)
        }

        fun paths() = sent.map { it.first }.filterNot { it.endsWith("/check") }
        fun answer(id: String, chosen: Int) = events.trySend(
            AmcStreamEvent("answer", """{"question":{"id":"$id","status":"answered","chosen":$chosen}}"""),
        )
        fun drop() = events.trySend(null)
    }

    private class Setup(scope: TestScope) {
        val amc = FakeAmc()
        private var uuid = 0
        val live = AmcLiveAssessment(amc, scope.backgroundScope, { scope.currentTime }, { "uuid-${++uuid}" })
        val answers = mutableListOf<LiveAnswer>()
        init {
            scope.backgroundScope.launch { live.answers.collect { answers += it } }
        }
    }

    private fun question(key: String = "k1") =
        LiveQuestion(key, "Emotional Wellness", "Which one?", listOf("One", "Two"), "a".repeat(64), 3, 20)

    @Test fun an_assessment_is_blocked_until_a_phone_really_answers_and_again_when_it_stops() = runTest {
        val setup = Setup(this)
        runCurrent()
        assertEquals(LIVE_STARTING, setup.live.state.value.blocked)
        setup.amc.ready = false
        setup.live.begin("Asha", "Emotional Wellness")
        runCurrent()
        assertTrue(setup.live.state.value.blocked!!.contains("phone"), "connected, so it is the phone that is missing")
        advanceTimeBy(4_000)
        runCurrent()
        assertTrue(setup.live.state.value.connected)
        assertTrue(setup.live.state.value.blocked!!.contains("phone"))
        setup.amc.ready = true
        advanceTimeBy(4_000)
        runCurrent()
        assertNull(setup.live.state.value.blocked)
        setup.amc.ready = false
        advanceTimeBy(25_000)
        runCurrent()
        assertTrue(
            setup.live.state.value.blocked!!.contains("phone"),
            "a phone that stopped answering blocks the next start",
        )
    }

    @Test fun a_question_is_asked_once_and_its_answer_comes_back_once() = runTest {
        val setup = Setup(this)
        setup.live.begin("Asha", "Emotional Wellness")
        runCurrent()
        setup.live.ask(question())
        setup.live.ask(question())
        runCurrent()
        assertEquals(1, setup.amc.paths().count { it.endsWith("questions") })
        setup.amc.answer("q1", 1)
        setup.amc.answer("q1", 0)
        runCurrent()
        assertEquals(listOf(LiveAnswer("k1", "Two")), setup.answers)
        setup.live.answered(question(), "Two", LiveSource.Remote)
        setup.live.answered(question(), "Two", LiveSource.Remote)
        runCurrent()
        val settles = setup.amc.sent.filter { it.first.endsWith("settle") }
        assertEquals(listOf("""{"outcome":"done","source":"remote","chosen":1}"""), settles.map { it.second })
    }

    @Test fun offline_delays_a_question_but_never_loses_or_repeats_it() = runTest {
        val setup = Setup(this)
        setup.live.begin("Asha", "Emotional Wellness")
        runCurrent()
        setup.amc.offline = true
        setup.live.ask(question())
        advanceTimeBy(30_000)
        runCurrent()
        assertFalse(setup.amc.paths().any { it.endsWith("questions") })
        setup.amc.offline = false
        advanceTimeBy(20_000)
        runCurrent()
        assertEquals(1, setup.amc.paths().count { it.endsWith("questions") })
    }

    @Test fun a_dropped_connection_reconnects_and_an_answer_given_meanwhile_is_used() = runTest {
        val setup = Setup(this)
        setup.live.begin("Asha", "Emotional Wellness")
        runCurrent()
        setup.live.ask(question())
        runCurrent()
        setup.amc.drop()
        runCurrent()
        assertFalse(setup.live.state.value.connected)
        assertNotNull(setup.live.state.value.blocked)
        advanceTimeBy(2_000)
        runCurrent()
        assertEquals(2, setup.amc.connections)
        assertTrue(setup.live.state.value.connected)
        setup.amc.events.trySend(
            AmcStreamEvent("snapshot", """{"sessions":[],"questions":[{"id":"q1","status":"answered","chosen":0}]}"""),
        )
        runCurrent()
        assertEquals(listOf(LiveAnswer("k1", "One")), setup.answers)
    }

    @Test fun known_answers_are_only_shown_and_a_question_that_left_the_page_is_withdrawn() = runTest {
        val setup = Setup(this)
        setup.live.begin("Asha", "Emotional Wellness")
        runCurrent()
        setup.live.answered(question("known"), "One", LiveSource.Bank)
        runCurrent()
        val shown = setup.amc.sent.single { it.first.endsWith("questions") }.second
        assertTrue(""""source":"bank","chosen":0""" in shown, shown)
        setup.live.ask(question("left"))
        runCurrent()
        setup.live.withdraw("left")
        runCurrent()
        assertEquals("""{"outcome":"withdrawn"}""", setup.amc.sent.last { it.first.endsWith("settle") }.second)
        setup.amc.answer("q2", 0)
        runCurrent()
        assertTrue(setup.answers.isEmpty(), "too late")
    }

    @Test fun ending_tells_amc_and_stops_everything() = runTest {
        val setup = Setup(this)
        setup.live.begin("Asha", "Emotional Wellness")
        runCurrent()
        setup.live.update("Emotional Wellness", true)
        setup.live.update("Emotional Wellness", true)
        runCurrent()
        assertEquals(0, setup.amc.paths().count { it.endsWith("state") }, "A phase is sent once it has settled")
        // A page flickering between phases sends nothing until it settles, then only the phase it settled on.
        setup.live.update("Emotional Wellness", false)
        setup.live.update("Emotional Wellness", true)
        runCurrent()
        advanceTimeBy(AmcLiveAssessment.STATE_SETTLE_MILLIS + 1)
        runCurrent()
        assertEquals(1, setup.amc.paths().count { it.endsWith("state") })
        setup.live.end()
        runCurrent()
        assertEquals("Post live/sessions/ls1/end", setup.amc.paths().last())
        val before = setup.amc.sent.size
        advanceTimeBy(60_000)
        runCurrent()
        assertEquals(before, setup.amc.sent.size)
        assertFalse(setup.live.state.value.active)
    }

    @Test fun a_refused_account_says_so_instead_of_waiting_silently() = runTest {
        val setup = Setup(this)
        setup.amc.problem = AmcProblem.SignInNeeded
        setup.live.begin("Asha", "Emotional Wellness")
        runCurrent()
        advanceTimeBy(4_000)
        runCurrent()
        assertEquals("sign in to AMC on this computer", setup.live.state.value.blocked)
    }
}
