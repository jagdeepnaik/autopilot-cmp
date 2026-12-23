package com.amc.settings.domain

import com.amc.autopilot.automation.InputAccess
import com.amc.autopilot.automation.InputAccessGate
import com.amc.persistence.preferences.InMemoryPreferencesStore
import com.amc.settings.ui.util.amcPendingText
import com.amc.settings.ui.util.amcStatusText
import com.amc.settings.ui.util.runLogsText
import com.amc.settings.ui.util.timeAgo
import com.amc.shared.amc.AmcAccount
import com.amc.shared.amc.AmcSignInResult
import com.amc.shared.amc.AmcSync
import com.amc.shared.amc.AmcSyncOutcome
import com.amc.shared.amc.AmcSyncState
import com.amc.shared.preferences.AppPreferences
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class AmcSyncSettingsTest {
    private val gate = object : InputAccessGate {
        override fun access() = InputAccess.Granted
        override fun requestAccess() = true
    }

    private class FakeSync : AmcSync {
        override val state = MutableStateFlow(AmcSyncState(available = true))
        var result = AmcSignInResult.SignedIn
        var gate: CompletableDeferred<Unit>? = null
        val signIns = mutableListOf<Pair<String, String>>()
        var syncs = 0
        var signOuts = 0
        override suspend fun signIn(email: String, password: String): AmcSignInResult {
            signIns += email to password
            gate?.await()
            if (result == AmcSignInResult.SignedIn) state.value = state.value.copy(account = AmcAccount("Tester"))
            return result
        }
        override suspend fun signOut() {
            signOuts++
            state.value = state.value.copy(account = null)
        }
        override fun syncNow() {
            syncs++
        }
        override fun answersChanged() = Unit
    }

    private fun test(block: suspend TestScope.() -> Unit) = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            block()
            advanceUntilIdle()
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test fun given_signed_out_when_signing_in_then_the_account_appears_and_the_password_is_not_kept() = test {
        val sync = FakeSync().apply { gate = CompletableDeferred() }
        val viewModel = SettingsViewModel(InMemoryPreferencesStore(AppPreferences()), gate, amcSync = sync)
        advanceUntilIdle()
        assertNull(viewModel.state.value.amc.account)
        viewModel.signInToAmc("person@example.com", "test-password")
        advanceUntilIdle()
        assertTrue(viewModel.state.value.amcSigningIn)
        // A second tap while waiting doesn't send another request.
        viewModel.signInToAmc("person@example.com", "test-password")
        sync.gate!!.complete(Unit)
        advanceUntilIdle()
        assertEquals(1, sync.signIns.size)
        val state = viewModel.state.value
        assertFalse(state.amcSigningIn)
        assertNull(state.amcSignInProblem)
        assertEquals("Tester", state.amc.account?.name)
        assertFalse("test-password" in state.toString())
        assertEquals("Signed in to AMC. Syncing answers now.", viewModel.messages.first())
    }

    @Test fun given_wrong_credentials_when_signing_in_then_a_plain_explanation_is_shown() = test {
        val sync = FakeSync().apply { result = AmcSignInResult.WrongEmailOrPassword }
        val viewModel = SettingsViewModel(InMemoryPreferencesStore(AppPreferences()), gate, amcSync = sync)
        viewModel.signInToAmc("person@example.com", "wrong")
        advanceUntilIdle()
        assertEquals(
            "That email and password don't match an AMC account. Check them and try again.",
            viewModel.state.value.amcSignInProblem,
        )
        assertNull(viewModel.state.value.amc.account)
    }

    @Test fun given_empty_fields_when_signing_in_then_nothing_is_sent() = test {
        val sync = FakeSync()
        val viewModel = SettingsViewModel(InMemoryPreferencesStore(AppPreferences()), gate, amcSync = sync)
        viewModel.signInToAmc(" ", "")
        advanceUntilIdle()
        assertTrue(sync.signIns.isEmpty())
        assertEquals("Enter your AMC email and password.", viewModel.state.value.amcSignInProblem)
    }

    @Test fun given_signed_in_when_syncing_and_signing_out_then_both_reach_the_sync_service() = test {
        val sync = FakeSync().apply { state.value = state.value.copy(account = AmcAccount("Tester")) }
        val viewModel = SettingsViewModel(InMemoryPreferencesStore(AppPreferences()), gate, amcSync = sync)
        advanceUntilIdle()
        viewModel.syncAmcNow()
        assertEquals(1, sync.syncs)
        viewModel.signOutOfAmc()
        advanceUntilIdle()
        assertEquals(1, sync.signOuts)
        assertNull(viewModel.state.value.amc.account)
    }

    @Test fun given_each_sign_in_result_then_every_failure_has_human_words_without_raw_errors() {
        AmcSignInResult.entries.filter { it != AmcSignInResult.SignedIn }.forEach { result ->
            val text = amcSignInProblem(result)!!
            assertTrue(text.endsWith("."), text)
            assertFalse(text.contains("Exception") || text.contains("401") || text.contains("HTTP"), text)
        }
        assertNull(amcSignInProblem(AmcSignInResult.SignedIn))
    }

    @Test fun given_sync_states_then_the_status_reads_as_plain_words() {
        val now = 10 * 60 * 60_000L
        val synced =
            AmcSyncState(
                available = true,
                account = AmcAccount("T"),
                lastSyncAtMillis = now - 5 * 60_000,
                lastOutcome = AmcSyncOutcome.Synced,
                lastDownloaded = 12,
                lastSent = 1,
            )
        assertEquals(
            "Last synced 5 minutes ago. AMC updated 12 answers; sent 1 answer for review.",
            amcStatusText(synced, now),
        )
        assertEquals(
            "Last synced just now. Everything is up to date.",
            amcStatusText(synced.copy(lastSyncAtMillis = now, lastDownloaded = 0, lastSent = 0), now),
        )
        assertEquals(
            "Couldn't reach AMC. AutoPilot keeps working and tries again later. Last synced 5 minutes ago.",
            amcStatusText(synced.copy(lastOutcome = AmcSyncOutcome.Offline), now),
        )
        assertEquals("Syncing answers with AMC…", amcStatusText(synced.copy(syncing = true), now))
        assertEquals("Not synced yet.", amcStatusText(AmcSyncState(available = true), now))
        AmcSyncOutcome.entries.forEach { outcome ->
            assertTrue(amcStatusText(synced.copy(lastOutcome = outcome), now).isNotBlank())
        }
        assertEquals("1 confirmed answer is waiting to be sent.", amcPendingText(1))
        assertEquals("Every answer you confirmed has been sent.", amcPendingText(0))
        assertEquals("1 hour ago", timeAgo(61 * 60_000L))
        assertEquals("2 days ago", timeAgo(49 * 60 * 60_000L))
    }

    @Test fun given_run_logs_waiting_when_shown_then_the_line_counts_them_and_signed_out_explains_they_stay_here() {
        assertEquals("Run logs: 3 waiting to upload.", runLogsText(3, signedIn = true, syncAvailable = true))
        assertEquals("Run logs: 1 waiting to upload.", runLogsText(1, signedIn = true, syncAvailable = true))
        assertTrue(runLogsText(0, signedIn = true, syncAvailable = true).startsWith("Run logs: all sent."))
        assertTrue(runLogsText(5, signedIn = false, syncAvailable = true).contains("only while you're signed in"))
    }

    @Test
    fun given_run_logs_on_this_computer_when_open_folder_is_chosen_then_the_folder_opens_and_problems_are_explained() =
        test {
            var opened = 0
            val files = object : com.amc.shared.diagnostics.RunLogFiles {
                override val isAvailable = true
                override suspend fun openFolder(): String? {
                    opened++
                    return if (opened >
                        1
                    ) {
                        "Couldn't open the logs folder."
                    } else {
                        null
                    }
                }
            }
            val vm = SettingsViewModel(InMemoryPreferencesStore(AppPreferences()), gate, runLogFiles = files)
            assertTrue(vm.state.value.runLogsAvailable)
            vm.openRunLogsFolder()
            advanceUntilIdle()
            assertEquals(1, opened)
            vm.openRunLogsFolder()
            assertEquals("Couldn't open the logs folder.", vm.messages.first())
            assertFalse(
                SettingsViewModel(InMemoryPreferencesStore(AppPreferences()), gate).state.value.runLogsAvailable,
            )
        }
}
