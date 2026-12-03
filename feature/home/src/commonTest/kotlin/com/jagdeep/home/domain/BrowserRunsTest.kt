package com.jagdeep.home.domain

import com.jagdeep.automation.DesktopAutomation
import com.jagdeep.automation.UnsupportedDesktopAutomation
import com.jagdeep.localbridge.LocalBridge
import com.jagdeep.shared.preferences.AppPreferences
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json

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
        override fun publish(stateJson: String) { shared = stateJson }
        override fun publishTo(browser: String, stateJson: String?) { if (stateJson == null) own.remove(browser) else own[browser] = stateJson }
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
        private fun controller(bridge: LocalBridge, scope: CoroutineScope, id: String) =
            PageController(desktop, bridge, preferences, scope, history, { test.currentTime }, { "run-$id" }, turn = turn, turnId = id)
        val primaryBridge = ScopedBridge(link, claims, test.backgroundScope)
        val primary = controller(primaryBridge, test.backgroundScope, BrowserRuns.PRIMARY)
        val runs = BrowserRuns(primary, primaryBridge, link, claims, test.backgroundScope, { bridge, browser, scope -> controller(bridge, scope, browser) },
            turn = turn)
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
        assertNotNull(first); assertNotNull(second)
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
}
