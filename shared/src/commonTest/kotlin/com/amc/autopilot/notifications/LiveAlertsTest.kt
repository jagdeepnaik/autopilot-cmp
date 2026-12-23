package com.amc.autopilot.notifications

import com.amc.autopilot.network.AmcStreamEvent
import com.amc.autopilot.platform.LiveNotifier
import com.amc.monitor.live.domain.LiveMonitor
import com.amc.monitor.live.domain.LiveQuestion
import com.amc.persistence.preferences.InMemoryPreferencesStore
import com.amc.shared.amc.AmcAccount
import com.amc.shared.amc.AmcAdminResult
import com.amc.shared.amc.AmcMethod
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
import kotlin.test.assertNotNull
import kotlin.test.assertNull

@OptIn(ExperimentalCoroutinesApi::class)
class LiveAlertsTest {
    private class FakeAmc :
        AmcSync by NoAmcSync,
        AmcRequests {
        override val state =
            MutableStateFlow(AmcSyncState(available = true, restored = true, account = AmcAccount("Rita", id = "u1")))
        override val requests: AmcRequests get() = this
        val events = Channel<AmcStreamEvent>(Channel.UNLIMITED)
        override suspend fun send(method: AmcMethod, path: List<String>, query: Map<String, String>, body: String?) =
            AmcAdminResult.Done("{}")
        override fun stream(path: List<String>): Flow<AmcStreamEvent> = flow { while (true) emit(events.receive()) }
    }

    private class FakeNotifier(override val canRunInBackground: Boolean = true) : LiveNotifier {
        var screenKeptOn = false
        override fun keepScreenOn(on: Boolean) {
            screenKeptOn = on
        }
        val rings = mutableListOf<String>()
        val gone = mutableListOf<String>()
        var running = false
        var allowed = true
        var cleared = 0
        override val onScreen = MutableStateFlow(true)
        override fun ask(question: LiveQuestion, person: String) {
            rings += "${question.id}:$person"
        }
        override fun answered(questionId: String) {
            gone += questionId
        }
        val runAlerts = mutableListOf<String>()
        override fun runAlert(runId: String, title: String, text: String) {
            runAlerts += "$runId:$title"
        }
        override fun clearAsks() {
            cleared++
        }
        override fun setRunning(running: Boolean, text: String): Boolean {
            if (running &&
                !allowed
            ) {
                return false
            }
            this.running = running
            return true
        }
        override fun showStatus(text: String, assessmentRunning: Boolean) = Unit
        override val closes = MutableStateFlow(0)

        /** What the notification's Close button does: the service stops, then reports it. */
        fun close() {
            running = false
            closes.value += 1
        }
        override fun batteryRestricted() = true
        override fun openBatterySettings() = Unit
    }

    private class Setup(scope: TestScope, saved: String = "", canRunInBackground: Boolean = true) {
        val amc = FakeAmc()
        val notifier = FakeNotifier(canRunInBackground)
        val store = InMemoryPreferencesStore(saved)
        var permissionAsked = 0
        val alerts = LiveAlerts(amc, LiveMonitor(amc, scope.backgroundScope), notifier, store, scope.backgroundScope) {
            permissionAsked++
        }.also { it.start() }
    }

    private fun ask(status: String) = AmcStreamEvent(
        "question",
        """{"question":{"id":"q1","sessionId":"s1","question":"Which?","options":["One","Two"],"status":"$status"}}""",
    )
    private val snapshot =
        AmcStreamEvent(
            "snapshot",
            """{"sessions":[{"id":"s1","profileName":"Asha","module":"M","phase":"assessment"}],"questions":[]}""",
        )

    @Test fun a_question_rings_every_thirty_seconds_until_it_is_answered() = runTest {
        val setup = Setup(this)
        runCurrent()
        setup.amc.events.trySend(snapshot)
        setup.amc.events.trySend(ask("open"))
        runCurrent()
        assertEquals(listOf("q1:Asha"), setup.notifier.rings)
        advanceTimeBy(61_000)
        runCurrent()
        assertEquals(3, setup.notifier.rings.size)
        setup.amc.events.trySend(ask("answered"))
        runCurrent()
        assertEquals(listOf("q1"), setup.notifier.gone)
        advanceTimeBy(120_000)
        runCurrent()
        assertEquals(3, setup.notifier.rings.size)
    }

    private fun run(phase: String) = AmcStreamEvent(
        "run",
        """{"run":{"id":"r1","profileName":"Asha","computer":"Legion","module":"M","phase":"$phase","detail":"No saved answer."}}""",
    )

    @Test fun a_run_that_needs_you_stops_or_fails_is_notified_once_per_phase() = runTest {
        val setup = Setup(this)
        runCurrent()
        setup.amc.events.trySend(snapshot)
        setup.amc.events.trySend(run("learning"))
        runCurrent()
        assertEquals(emptyList(), setup.notifier.runAlerts)
        setup.amc.events.trySend(run("needsYou"))
        runCurrent()
        setup.amc.events.trySend(run("needsYou"))
        runCurrent()
        assertEquals(listOf("r1:A routine needs you"), setup.notifier.runAlerts)
        setup.amc.events.trySend(run("stalled"))
        runCurrent()
        assertEquals("r1:A routine stopped moving", setup.notifier.runAlerts.last())
        assertEquals(2, setup.notifier.runAlerts.size)
    }

    @Test fun monitoring_in_the_background_is_kept_and_follows_the_sign_in() = runTest {
        val setup = Setup(this)
        runCurrent()
        setup.alerts.liveShown()
        assertEquals(false, setup.notifier.running)
        setup.alerts.setEnabled(true)
        runCurrent()
        assertEquals(true, setup.notifier.running)
        assertEquals(1, setup.permissionAsked)
        assertEquals(LiveAlerts.ON, setup.store.data.value)
        setup.amc.state.value = setup.amc.state.value.copy(account = null)
        runCurrent()
        assertEquals(false, setup.notifier.running, "signed out")
        setup.amc.state.value = setup.amc.state.value.copy(account = AmcAccount("Rita", id = "u1"))
        runCurrent()
        assertEquals(true, setup.notifier.running, "the choice stays")
        setup.alerts.setEnabled(false)
        runCurrent()
        assertEquals(false, setup.notifier.running)
    }

    @Test fun when_the_phone_refuses_it_says_so_and_tries_again_when_the_app_is_opened() = runTest {
        val setup = Setup(this, saved = LiveAlerts.ON)
        setup.alerts.liveShown()
        setup.notifier.onScreen.value = false
        setup.notifier.allowed = false
        runCurrent()
        assertNotNull(setup.alerts.state.value.problem)
        setup.notifier.allowed = true
        setup.notifier.onScreen.value = true
        runCurrent()
        assertEquals(true, setup.notifier.running)
        assertNull(setup.alerts.state.value.problem)
    }

    @Test fun monitoring_starts_only_once_live_is_shown_and_stays_closed_after_close() = runTest {
        val setup = Setup(this, saved = LiveAlerts.ON)
        runCurrent()
        assertEquals(false, setup.notifier.running, "not when the app opens")
        setup.alerts.liveShown()
        runCurrent()
        assertEquals(true, setup.notifier.running, "opening Live starts it")
        setup.notifier.close()
        runCurrent()
        assertEquals(false, setup.notifier.running)
        setup.notifier.onScreen.value = false
        runCurrent()
        setup.notifier.onScreen.value = true
        runCurrent()
        setup.alerts.liveShown()
        runCurrent()
        assertEquals(false, setup.notifier.running, "closed stays closed")
        assertNull(setup.alerts.state.value.problem)
        setup.alerts.setEnabled(false)
        runCurrent()
        setup.alerts.setEnabled(true)
        runCurrent()
        assertEquals(true, setup.notifier.running, "turning the switch on again starts it")
    }

    @Test fun a_phone_that_cannot_stay_connected_never_tries_and_is_not_asked() = runTest {
        val setup = Setup(this, saved = LiveAlerts.ON, canRunInBackground = false)
        runCurrent()
        setup.alerts.setEnabled(true)
        runCurrent()
        assertEquals(false, setup.alerts.state.value.offered)
        assertEquals(false, setup.alerts.state.value.enabled)
        assertEquals(false, setup.notifier.running)
        assertNull(setup.alerts.state.value.problem)
    }

    @Test fun the_screen_stays_on_only_while_shown_and_a_connected_computer_has_an_assessment() = runTest {
        val setup = Setup(this, canRunInBackground = false)
        runCurrent()
        assertEquals(false, setup.notifier.screenKeptOn)
        setup.amc.events.trySend(snapshot)
        runCurrent()
        assertEquals(true, setup.notifier.screenKeptOn)
        setup.amc.events.trySend(
            AmcStreamEvent("session", """{"session":{"id":"s1","phase":"assessment","computerConnected":false}}"""),
        )
        runCurrent()
        assertEquals(false, setup.notifier.screenKeptOn, "the computer is gone")
        setup.amc.events.trySend(snapshot)
        runCurrent()
        assertEquals(true, setup.notifier.screenKeptOn)
        setup.notifier.onScreen.value = false
        runCurrent()
        assertEquals(false, setup.notifier.screenKeptOn, "not on screen")
    }
}
