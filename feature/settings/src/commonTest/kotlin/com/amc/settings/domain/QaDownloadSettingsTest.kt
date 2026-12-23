package com.amc.settings.domain

import com.amc.autopilot.automation.InputAccess
import com.amc.autopilot.automation.InputAccessGate
import com.amc.autopilot.network.QaBankStatus
import com.amc.persistence.preferences.InMemoryPreferencesStore
import com.amc.settings.ui.util.approximateCount
import com.amc.settings.ui.util.qaDatabasesText
import com.amc.shared.amc.AmcAccount
import com.amc.shared.amc.AmcSignInResult
import com.amc.shared.amc.AmcSync
import com.amc.shared.amc.AmcSyncOutcome
import com.amc.shared.amc.AmcSyncState
import com.amc.shared.amc.QaBankFile
import com.amc.shared.amc.QaDatabasesState
import com.amc.shared.preferences.AppPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The Q&A databases row in Settings: no offer after sign-in (the engine downloads), and the button that continues. */
@OptIn(ExperimentalCoroutinesApi::class)
class QaDownloadSettingsTest {
    private val gate = object : InputAccessGate {
        override fun access() = InputAccess.Granted
        override fun requestAccess() = true
    }

    private class FakeSync(status: QaBankStatus) : AmcSync {
        override val state = MutableStateFlow(
            AmcSyncState(
                available = true,
                qaDatabases = QaDatabasesState(listOf("smy", "olp", "seagull").map { QaBankFile(it, status) }),
            ),
        )
        var downloads = 0
        var sizes: Map<String, Int>? = mapOf("smy" to 689, "olp" to 24_464, "seagull" to 33_963)
        override suspend fun signIn(email: String, password: String): AmcSignInResult {
            state.value = state.value.copy(account = AmcAccount("Tester"))
            return AmcSignInResult.SignedIn
        }
        override suspend fun signOut() {
            state.value = state.value.copy(account = null)
        }
        override fun syncNow() = Unit
        override fun answersChanged() = Unit
        override fun downloadQaDatabases() {
            downloads++
        }
        override suspend fun qaBankSizes() = sizes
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

    @Test fun signing_in_asks_nothing_and_the_settings_button_starts_or_continues_the_download() = test {
        val sync = FakeSync(QaBankStatus.Missing)
        val preferences = InMemoryPreferencesStore(AppPreferences())
        val viewModel = SettingsViewModel(preferences, gate, amcSync = sync)
        advanceUntilIdle()
        viewModel.signInToAmc("person@example.com", "test-password")
        advanceUntilIdle()
        // The engine downloads by itself after signing in; Settings no longer offers or starts it.
        assertEquals(0, sync.downloads)
        viewModel.downloadQaDatabases()
        advanceUntilIdle()
        assertEquals(1, sync.downloads)
    }

    @Test fun the_row_says_what_is_there_how_far_a_download_got_and_why_it_stopped() {
        fun state(vararg statuses: QaBankStatus) =
            QaDatabasesState(listOf("smy", "olp", "seagull").zip(statuses) { bank, status -> QaBankFile(bank, status) })
        val missing = state(QaBankStatus.Missing, QaBankStatus.Missing, QaBankStatus.Missing)
        assertTrue(qaDatabasesText(missing).startsWith("Course routines need the Q&A databases from AMC"))
        val running = state(
            QaBankStatus.Ready,
            QaBankStatus.Partial,
            QaBankStatus.Missing,
        ).copy(downloading = true, currentBank = "olp", entriesDownloaded = 12_345)
        assertEquals(
            "Downloading: 1 of 3 databases done, 12,345 entries so far (Ocean Learning Platform).",
            qaDatabasesText(running),
        )
        val offline = running.copy(downloading = false, currentBank = null, problem = AmcSyncOutcome.Offline)
        assertTrue(
            qaDatabasesText(
                offline,
            ).startsWith("Couldn't reach AMC, so the download stopped. 1 of 3 databases are ready."),
        )
        assertTrue(qaDatabasesText(offline).endsWith("It continues where it stopped."))
        assertTrue(
            qaDatabasesText(
                state(QaBankStatus.Ready, QaBankStatus.Ready, QaBankStatus.Ready),
            ).startsWith("All 3 Q&A databases"),
        )
        assertEquals("about 24,500", approximateCount(24_464))
        assertEquals("689", approximateCount(689))
    }
}
