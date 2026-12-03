package com.jagdeep.settings.ui

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.runDesktopComposeUiTest
import com.jagdeep.automation.InputAccess
import com.jagdeep.automation.InputAccessGate
import com.jagdeep.persistence.preferences.InMemoryPreferencesStore
import com.jagdeep.settings.domain.SettingsViewModel
import com.jagdeep.settings.ui.screens.AmcSyncScreen
import com.jagdeep.settings.ui.screens.SettingsScreen
import com.jagdeep.shared.amc.AmcAccount
import com.jagdeep.shared.amc.AmcSignInResult
import com.jagdeep.shared.amc.AmcSync
import com.jagdeep.shared.amc.AmcSyncState
import com.jagdeep.shared.amc.QaBankFile
import com.jagdeep.shared.amc.QaBankStatus
import com.jagdeep.shared.amc.QaDatabasesState
import com.jagdeep.shared.preferences.AppPreferences
import com.jagdeep.ui.themes.AppTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.flow.MutableStateFlow

@OptIn(ExperimentalTestApi::class)
class QaDownloadUiTest {
    private val gate = object : InputAccessGate {
        override fun access() = InputAccess.Granted
        override fun requestAccess() = true
    }

    private class FakeSync : AmcSync {
        override val state = MutableStateFlow(AmcSyncState(available = true,
            qaDatabases = QaDatabasesState(listOf("smy", "olp", "seagull", "marinesamraj").map { QaBankFile(it, QaBankStatus.Missing) })))
        var downloads = 0
        var cancels = 0
        override suspend fun signIn(email: String, password: String): AmcSignInResult {
            state.value = state.value.copy(account = AmcAccount("Tester"))
            return AmcSignInResult.SignedIn
        }
        override suspend fun signOut() = Unit
        override fun syncNow() = Unit
        override fun answersChanged() = Unit
        override fun downloadQaDatabases() { downloads++ }
        override fun cancelQaDownload() { cancels++ }
        override suspend fun qaBankSizes() = mapOf("smy" to 689, "olp" to 24_464, "seagull" to 33_963, "marinesamraj" to 0)
    }

    @Test fun after_the_first_sign_in_no_dialog_asks_and_the_settings_button_downloads() = runDesktopComposeUiTest(1000, 2400) {
        val sync = FakeSync()
        val vm = SettingsViewModel(InMemoryPreferencesStore(AppPreferences()), gate, amcSync = sync)
        setContent { AppTheme(darkTheme = false) { AmcSyncScreen(vm, onBack = {}) } }
        onNodeWithText("Email").performScrollTo().performTextInput("person@example.com")
        onNodeWithText("Password").performTextInput("test-password")
        onNodeWithText("Sign in").performClick()
        waitForIdle()
        onNodeWithText("Download the Q&A databases?").assertDoesNotExist()
        assertEquals(0, sync.downloads)
        onNodeWithText("Download Q&A databases").performScrollTo().performClick()
        waitForIdle()
        assertEquals(1, sync.downloads)
        // A running download shows its progress and can be cancelled.
        sync.state.value = sync.state.value.copy(qaDatabases = sync.state.value.qaDatabases.copy(downloading = true, currentBank = "smy", entriesDownloaded = 500))
        waitForIdle()
        // The view model picks the change up on its own dispatcher, so wait for the row rather than for idle.
        val progress = "Downloading: 0 of 4 databases done, 500 entries so far (Sagar Mein Yog)."
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithText(progress, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("Cancel").performClick()
        assertEquals(1, sync.cancels)
    }
}
