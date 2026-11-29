package com.jagdeep.settings.domain

import com.jagdeep.automation.InputAccess
import com.jagdeep.automation.InputAccessGate
import com.jagdeep.persistence.preferences.InMemoryPreferencesStore
import com.jagdeep.settings.ui.util.approximateCount
import com.jagdeep.settings.ui.util.qaDatabasesText
import com.jagdeep.shared.cosmos.CosmosAccount
import com.jagdeep.shared.cosmos.CosmosSignInResult
import com.jagdeep.shared.cosmos.CosmosSync
import com.jagdeep.shared.cosmos.CosmosSyncOutcome
import com.jagdeep.shared.cosmos.CosmosSyncState
import com.jagdeep.shared.cosmos.QaBankFile
import com.jagdeep.shared.cosmos.QaBankStatus
import com.jagdeep.shared.cosmos.QaDatabasesState
import com.jagdeep.shared.preferences.AppPreferences
import com.jagdeep.shared.preferences.QaDownloadChoice
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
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

/** The one offer, right after sign-in, to download the routine Q&A databases, and the remembered choice. */
@OptIn(ExperimentalCoroutinesApi::class)
class QaDownloadSettingsTest {
    private val gate = object : InputAccessGate {
        override fun access() = InputAccess.Granted
        override fun requestAccess() = true
    }

    private class FakeSync(status: QaBankStatus) : CosmosSync {
        override val state = MutableStateFlow(CosmosSyncState(available = true,
            qaDatabases = QaDatabasesState(listOf("smy", "olp", "seagull", "marinesamraj").map { QaBankFile(it, status) })))
        var downloads = 0
        var sizes: Map<String, Int>? = mapOf("smy" to 689, "olp" to 24_464, "seagull" to 33_963, "marinesamraj" to 0)
        override suspend fun signIn(email: String, password: String): CosmosSignInResult {
            state.value = state.value.copy(account = CosmosAccount("Tester"))
            return CosmosSignInResult.SignedIn
        }
        override suspend fun signOut() { state.value = state.value.copy(account = null) }
        override fun syncNow() = Unit
        override fun answersChanged() = Unit
        override fun downloadQaDatabases() { downloads++ }
        override suspend fun qaBankSizes() = sizes
    }

    private fun test(block: suspend TestScope.() -> Unit) = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try { block(); advanceUntilIdle() } finally { Dispatchers.resetMain() }
    }

    @Test fun a_new_installation_is_offered_the_download_once_and_download_now_is_remembered_as_consent() = test {
        val sync = FakeSync(QaBankStatus.Missing)
        val preferences = InMemoryPreferencesStore(AppPreferences())
        val viewModel = SettingsViewModel(preferences, gate, cosmosSync = sync)
        advanceUntilIdle()
        assertNull(viewModel.state.value.qaDownloadOffer)
        viewModel.signInToCosmos("person@example.com", "test-password")
        advanceUntilIdle()
        val offer = assertNotNull(viewModel.state.value.qaDownloadOffer)
        assertEquals(listOf("Sagar Mein Yog", "Ocean Learning Platform", "Seagull CES", "MarineSamraj"), offer.banks.map { it.label })
        assertEquals(listOf(689, 24_464, 33_963, 0), offer.banks.map { it.entries })
        assertEquals(0, sync.downloads)
        viewModel.acceptQaDownload()
        advanceUntilIdle()
        assertNull(viewModel.state.value.qaDownloadOffer)
        assertEquals(1, sync.downloads)
        assertEquals(QaDownloadChoice.Accepted, preferences.data.first().qaDownload)
        // Signing in again doesn't ask again: an unfinished download continues.
        viewModel.signOutOfCosmos(); advanceUntilIdle()
        viewModel.signInToCosmos("person@example.com", "test-password"); advanceUntilIdle()
        assertNull(viewModel.state.value.qaDownloadOffer)
        assertEquals(2, sync.downloads)
    }

    @Test fun later_is_remembered_and_leaves_the_settings_button() = test {
        val sync = FakeSync(QaBankStatus.Missing).apply { sizes = null }
        val preferences = InMemoryPreferencesStore(AppPreferences())
        val viewModel = SettingsViewModel(preferences, gate, cosmosSync = sync)
        viewModel.signInToCosmos("person@example.com", "test-password")
        advanceUntilIdle()
        // Without Cosmos's counts, the built-in approximate ones.
        assertEquals(listOf(700, 24_500, 34_000, 0), viewModel.state.value.qaDownloadOffer!!.banks.map { it.entries })
        viewModel.postponeQaDownload()
        advanceUntilIdle()
        assertNull(viewModel.state.value.qaDownloadOffer)
        assertEquals(QaDownloadChoice.Later, preferences.data.first().qaDownload)
        assertEquals(0, sync.downloads)
        viewModel.signOutOfCosmos(); advanceUntilIdle()
        viewModel.signInToCosmos("person@example.com", "test-password"); advanceUntilIdle()
        assertNull(viewModel.state.value.qaDownloadOffer)
        assertEquals(0, sync.downloads)
        // The Settings button downloads and records consent.
        viewModel.downloadQaDatabases()
        advanceUntilIdle()
        assertEquals(1, sync.downloads)
        assertEquals(QaDownloadChoice.Accepted, preferences.data.first().qaDownload)
    }

    @Test fun an_installation_with_its_files_is_not_asked_and_counts_as_consented() = test {
        val sync = FakeSync(QaBankStatus.Ready)
        val preferences = InMemoryPreferencesStore(AppPreferences())
        val viewModel = SettingsViewModel(preferences, gate, cosmosSync = sync)
        viewModel.signInToCosmos("person@example.com", "test-password")
        advanceUntilIdle()
        assertNull(viewModel.state.value.qaDownloadOffer)
        assertEquals(0, sync.downloads)
        assertEquals(QaDownloadChoice.Accepted, preferences.data.first().qaDownload)
    }

    @Test fun where_there_are_no_Q_and_A_databases_nothing_is_offered() = test {
        val sync = object : CosmosSync by FakeSync(QaBankStatus.Missing) {
            override val state = MutableStateFlow(CosmosSyncState(available = true))
        }
        val preferences = InMemoryPreferencesStore(AppPreferences())
        val viewModel = SettingsViewModel(preferences, gate, cosmosSync = sync)
        viewModel.signInToCosmos("person@example.com", "test-password")
        advanceUntilIdle()
        assertNull(viewModel.state.value.qaDownloadOffer)
        assertEquals(QaDownloadChoice.NotAsked, preferences.data.first().qaDownload)
    }

    @Test fun the_row_says_what_is_there_how_far_a_download_got_and_why_it_stopped() {
        fun state(vararg statuses: QaBankStatus) = QaDatabasesState(listOf("smy", "olp", "seagull", "marinesamraj").zip(statuses) { bank, status -> QaBankFile(bank, status) })
        val missing = state(QaBankStatus.Missing, QaBankStatus.Missing, QaBankStatus.Missing, QaBankStatus.Missing)
        assertTrue(qaDatabasesText(missing).startsWith("Course routines need the Q&A databases from Cosmos"))
        val running = state(QaBankStatus.Ready, QaBankStatus.Partial, QaBankStatus.Missing, QaBankStatus.Missing).copy(downloading = true, currentBank = "olp", entriesDownloaded = 12_345)
        assertEquals("Downloading: 1 of 4 databases done, 12,345 entries so far (Ocean Learning Platform).", qaDatabasesText(running))
        val offline = running.copy(downloading = false, currentBank = null, problem = CosmosSyncOutcome.Offline)
        assertTrue(qaDatabasesText(offline).startsWith("Couldn't reach Cosmos, so the download stopped. 1 of 4 databases are ready."))
        assertTrue(qaDatabasesText(offline).endsWith("It continues where it stopped."))
        assertTrue(qaDatabasesText(state(QaBankStatus.Ready, QaBankStatus.Ready, QaBankStatus.Ready, QaBankStatus.Ready)).startsWith("All 4 Q&A databases"))
        assertEquals("about 24,500", approximateCount(24_464))
        assertEquals("689", approximateCount(689))
    }
}
