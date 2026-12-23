package com.amc.settings.ui

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.runDesktopComposeUiTest
import com.amc.autopilot.automation.InputAccess
import com.amc.autopilot.automation.InputAccessGate
import com.amc.autopilot.network.QaBankStatus
import com.amc.persistence.preferences.InMemoryPreferencesStore
import com.amc.settings.domain.SettingsViewModel
import com.amc.settings.ui.screens.AmcSyncScreen
import com.amc.settings.ui.screens.SettingsScreen
import com.amc.shared.amc.AmcAccount
import com.amc.shared.amc.AmcSignInResult
import com.amc.shared.amc.AmcSync
import com.amc.shared.amc.AmcSyncState
import com.amc.shared.amc.QaBankFile
import com.amc.shared.amc.QaDatabasesState
import com.amc.shared.preferences.AppPreferences
import com.amc.ui.themes.AppTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class QaDownloadUiTest {
    private val gate = object : InputAccessGate {
        override fun access() = InputAccess.Granted
        override fun requestAccess() = true
    }

    private class FakeSync : AmcSync {
        override val state = MutableStateFlow(
            AmcSyncState(
                available = true,
                qaDatabases = QaDatabasesState(
                    listOf("smy", "olp", "seagull").map {
                        QaBankFile(it, QaBankStatus.Missing)
                    },
                ),
            ),
        )
        var downloads = 0
        var cancels = 0
        override suspend fun signIn(email: String, password: String): AmcSignInResult {
            state.value = state.value.copy(account = AmcAccount("Tester"))
            return AmcSignInResult.SignedIn
        }
        override suspend fun signOut() = Unit
        override fun syncNow() = Unit
        override fun answersChanged() = Unit
        override fun downloadQaDatabases() {
            downloads++
        }
        override fun cancelQaDownload() {
            cancels++
        }
        override suspend fun qaBankSizes() = mapOf("smy" to 689, "olp" to 24_464, "seagull" to 33_963)
    }

    @Test fun after_the_first_sign_in_no_dialog_asks_and_the_settings_button_downloads() =
        runDesktopComposeUiTest(1000, 2400) {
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
            sync.state.value =
                sync.state.value.copy(
                    qaDatabases = sync.state.value.qaDatabases.copy(
                        downloading = true,
                        currentBank = "smy",
                        entriesDownloaded = 500,
                    ),
                )
            waitForIdle()
            // The view model picks the change up on its own dispatcher, so wait for the row rather than for idle.
            val progress = "Downloading: 0 of 3 databases done, 500 entries so far (Sagar Mein Yog)."
            waitUntil(timeoutMillis = 5_000) {
                onAllNodesWithText(progress, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
            }
            onNodeWithText("Cancel").performClick()
            assertEquals(1, sync.cancels)
        }
}
