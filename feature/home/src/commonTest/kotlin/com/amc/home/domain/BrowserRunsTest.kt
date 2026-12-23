package com.amc.home.domain

import com.amc.autopilot.automation.DesktopAutomation
import com.amc.autopilot.automation.UnsupportedDesktopAutomation
import com.amc.autopilot.localbridge.LocalBridge
import com.amc.shared.preferences.AppPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Several browsers, each with its own run (owner request, 4 December 2026), through the real controllers. */
@OptIn(ExperimentalCoroutinesApi::class)
class BrowserRunsTest {
    private class Link : LocalBridge {
        override val connected = MutableStateFlow(true)
        override val problem = MutableStateFlow<String?>(null)
        override val incoming = MutableSharedFlow<String>(extraBufferCapacity = 16)
        override val browsers = MutableStateFlow(setOf(A, B, C))
        var shared: String? = null
        val own = mutableMapOf<String, String>()
        override fun publish(stateJson: String) {
            shared = stateJson
        }
        override fun publishTo(browser: String, stateJson: String?) {
            if (stateJson ==
                null
            ) {
                own.remove(browser)
            } else {
                own[browser] = stateJson
            }
        }
        override fun close() = Unit
    }

    private companion object {
        const val A = "aaaaaaaa-0000-0000-0000-000000000001"
        const val B = "bbbbbbbb-0000-0000-0000-000000000002"
        const val C = "cccccccc-0000-0000-0000-000000000003"
        val json = Json { ignoreUnknownKeys = true }
    }

    private val desktop = object : DesktopAutomation by UnsupportedDesktopAutomation {}

    private class Setup(private val test: TestScope, private val desktop: DesktopAutomation) {
        val link = Link()
        val claims = BrowserClaims()
        val turn = AssessmentTurn()
        private val history = FakeRunHistory()
        private val preferences = MutableStateFlow(AppPreferences())
        val changes = AnswerBankChanges()
        var loads = 0
        var saved = 0
        val live = RecordingLiveRuns()
        val store = object : CourseAnswerBankStore {
            override suspend fun load(): CourseAnswerBank? {
                loads++
                return testBank("""{"Wellness":[{"question":"Q?","options":["A","B"],"answer":"A"}]}""")
            }
            override suspend fun save(module: String, answer: CourseAnswer): AnswerBankSaveResult {
                saved++
                return AnswerBankSaveResult.Saved(load()!!)
            }
        }
        private fun controller(bridge: LocalBridge, scope: CoroutineScope, id: String) = PageController(
            desktop, bridge, preferences, scope, history, {
                test.currentTime
            }, { "run-$id" }, turn = turn, turnId = id, liveRuns = live,
            answerBankStore = AnnouncingAnswerBanks(store, changes, id), answerChanges = changes,
        )
        val primaryBridge = ScopedBridge(link, claims, test.backgroundScope)
        val primary = controller(primaryBridge, test.backgroundScope, BrowserRuns.PRIMARY)
        val runs =
            BrowserRuns(
                primary,
                primaryBridge,
                link,
                claims,
                test.backgroundScope,
                { bridge, browser, scope ->
                    controller(bridge, scope, browser)
                },
                turn = turn,
            )
    }

    private fun command(state: String?) = state?.let { json.decodeFromString(HelperCommand.serializer(), it) }
    private val routine = CourseAutomationRoutine("smy", "Sagar Mein Yog", waitAfterClickMillis = 0)

    @Test fun each_browser_runs_its_own_routine_and_browsers_without_one_stay_idle() = runTest {
        val setup = Setup(this, desktop)
        runCurrent()
        assertNull(setup.runs.start(routine, A))
        assertNull(setup.runs.start(routine, B))
        runCurrent()
        val first = command(setup.link.own[A])?.courseAutomation
        val second = command(setup.link.own[B])?.courseAutomation
        assertNotNull(first)
        assertNotNull(second)
        assertTrue(first.session != second.session, "Two separate runs")
        assertEquals(ScopedBridge.IDLE, setup.link.shared, "A third browser has nothing to do")
        assertEquals("That browser already runs a routine.", setup.runs.start(routine, A))
        assertEquals(2, setup.runs.active().size)

        setup.runs.stop(B)
        runCurrent()
        assertEquals(1, setup.runs.active().size)
        assertNull(setup.link.own[B], "A finished run lets go of its browser")
        assertNull(setup.runs.start(routine, B), "and it can run again")
        setup.runs.stopAll()
        runCurrent()
        assertTrue(setup.runs.active().isEmpty())
    }

    @Test fun the_signed_in_person_is_read_without_starting_and_the_browser_is_let_go() = runTest {
        val setup = Setup(this, desktop)
        runCurrent()
        val name = async { setup.runs.signedInSmyName(A) }
        runCurrent()
        val probe = command(setup.link.own[A])?.courseAutomation
        assertNotNull(probe, "The browser is asked to find the course page")
        assertNull(probe.action, "and nothing is clicked")
        assertTrue(setup.runs.active().isEmpty(), "No routine runs")
        val snapshot = """{"session":"${probe.session}","document":"d","path":"/dashboard","top":true,""" +
            """"ready":true,"profileName":"Asha Rao","elements":[]}"""
        setup.link.incoming.emit(
            """{"type":"courseChunk","session":"${probe.session}","snapshot":"x","index":0,"total":1,"chunk":${Json.encodeToString(
                kotlinx.serialization.json.JsonPrimitive(snapshot),
            )},"browser":"$A"}""",
        )
        runCurrent()
        assertEquals("Asha Rao", name.await())
        assertNull(setup.link.own[A], "The browser is let go")
        assertNull(setup.runs.start(routine, A), "and can start its routine")
        setup.runs.stopAll()
        runCurrent()
        // Not while another browser answers an assessment: finding the page would bring its tab forward.
        setup.turn.request(B)
        assertNull(setup.runs.signedInSmyName(C))
        assertNull(setup.link.own[C])
    }

    @Test fun a_start_set_for_later_hands_its_run_id_to_the_smy_run_it_begins() = runTest {
        val setup = Setup(this, desktop)
        runCurrent()
        assertNull(setup.runs.start(routine, A, unattended = true, runClientId = "waiting-a"))
        assertNull(setup.runs.start(routine, B, unattended = true, runClientId = "waiting-b"))
        assertNull(setup.runs.start(routine, C))
        advanceTimeBy(5_000)
        runCurrent()
        val reported = setup.live.reported.map { it.clientId }.toSet()
        assertTrue(
            "waiting-a" in reported && "waiting-b" in reported,
            "Both runs carry on their waiting run: $reported",
        )
        assertEquals(3, reported.size, "A start made now gets a fresh id")
        assertTrue(setup.live.reported.none { it.phase == com.amc.home.domain.amc.WAITING_PHASE })
        setup.runs.stop(A)
        runCurrent()
        assertTrue("waiting-a" in setup.live.ended)
        // The handed id is used by that one start only.
        assertNull(setup.runs.start(routine, A))
        advanceTimeBy(5_000)
        runCurrent()
        assertEquals(4, setup.live.reported.map { it.clientId }.toSet().size)
    }

    @Test fun with_one_unnamed_browser_it_runs_exactly_as_before() = runTest {
        val setup = Setup(this, desktop)
        runCurrent()
        assertNull(setup.runs.start(routine, null))
        runCurrent()
        assertNotNull(command(setup.link.shared)?.courseAutomation, "The shared state, as with one browser")
        assertTrue(setup.link.own.isEmpty())
        assertEquals(BrowserRuns.CHOOSE_BROWSER, setup.runs.start(routine, null))
        setup.runs.stopAll()
    }

    @Test fun an_answer_saved_by_one_browser_reaches_the_other_runs_at_once() = runTest {
        val setup = Setup(this, desktop)
        runCurrent()
        val smy = routine.copy(answerQuizzes = true)
        assertNull(setup.runs.start(smy, A))
        assertNull(setup.runs.start(smy, B))
        runCurrent()
        val before = setup.loads
        // The run in A saves an answer, through its own announcing store.
        val runInA = setup.runs.active().first { it.browser == A }
        val bankFile = com.amc.shared.answers.DEFAULT_ANSWER_BANK
        AnnouncingAnswerBanks(
            setup.store,
            setup.changes,
            BrowserRuns.PRIMARY,
        ).forName(bankFile).save("Wellness", CourseAnswer("Q?", listOf("A", "B"), "A"))
        runCurrent()
        assertEquals(1, setup.saved)
        assertEquals(
            before + 2,
            setup.loads,
            "The save's own reload, and the run in B reloading the shared bank; A saved it so it doesn't",
        )
        assertTrue(runInA.primary)
        setup.runs.stopAll()
    }

    @Test fun only_a_real_save_is_announced_and_with_its_bank() = runTest {
        val changes = AnswerBankChanges()
        val heard = mutableListOf<AnswerBankSaved>()
        backgroundScope.launch { changes.saved.collect { heard += it } }
        runCurrent()
        val refusing = object : CourseAnswerBankStore {
            override suspend fun load(): CourseAnswerBank? = null
        }
        AnnouncingAnswerBanks(
            refusing,
            changes,
            "a",
        ).forName("smy.db").save("M", CourseAnswer("Q?", listOf("A", "B"), "A"))
        runCurrent()
        assertTrue(heard.isEmpty(), "Unavailable isn't a save")
    }
}

/** Records what runs report to AMC, for the tests of starts set for later. */
class RecordingLiveRuns : com.amc.home.domain.amc.LiveRuns {
    val reported = mutableListOf<com.amc.home.domain.amc.LiveRunStatus>()
    val ended = mutableListOf<String>()
    override val refreshRequests: kotlinx.coroutines.flow.Flow<com.amc.home.domain.amc.LiveRefreshRequest> =
        kotlinx.coroutines.flow.emptyFlow()
    override fun report(status: com.amc.home.domain.amc.LiveRunStatus) {
        reported += status
    }
    override fun end(clientId: String) {
        ended += clientId
    }
    override fun result(commandId: String, done: Boolean, reason: String?) = Unit
}
