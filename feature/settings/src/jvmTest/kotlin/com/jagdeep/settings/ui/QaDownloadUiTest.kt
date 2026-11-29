package com.jagdeep.settings.ui

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.runDesktopComposeUiTest
import com.jagdeep.automation.InputAccess
import com.jagdeep.automation.InputAccessGate
import com.jagdeep.persistence.preferences.InMemoryPreferencesStore
import com.jagdeep.settings.domain.SettingsViewModel
import com.jagdeep.settings.ui.screens.SettingsScreen
import com.jagdeep.shared.cosmos.CosmosAccount
import com.jagdeep.shared.cosmos.CosmosSignInResult
import com.jagdeep.shared.cosmos.CosmosSync
import com.jagdeep.shared.cosmos.CosmosSyncState
import com.jagdeep.shared.cosmos.QaBankFile
import com.jagdeep.shared.cosmos.QaBankStatus
import com.jagdeep.shared.cosmos.QaDatabasesState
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

    private class FakeSync : CosmosSync {
        override val state = MutableStateFlow(CosmosSyncState(available = true,
            qaDatabases = QaDatabasesState(listOf("smy", "olp", "seagull", "marinesamraj").map { QaBankFile(it, QaBankStatus.Missing) })))
        var downloads = 0
        var cancels = 0
        override suspend fun signIn(email: String, password: String): CosmosSignInResult {
            state.value = state.value.copy(account = CosmosAccount("Tester"))
            return CosmosSignInResult.SignedIn
        }
        override suspend fun signOut() = Unit
        override fun syncNow() = Unit
        override fun answersChanged() = Unit
        override fun downloadQaDatabases() { downloads++ }
        override fun cancelQaDownload() { cancels++ }
        override suspend fun qaBankSizes() = mapOf("smy" to 689, "olp" to 24_464, "seagull" to 33_963, "marinesamraj" to 0)
    }

    @Test fun after_the_first_sign_in_the_dialog_lists_the_banks_and_later_leaves_the_settings_button() = runDesktopComposeUiTest(1000, 2400) {
        val sync = FakeSync()
        val vm = SettingsViewModel(InMemoryPreferencesStore(AppPreferences()), gate, cosmosSync = sync)
        setContent { AppTheme(darkTheme = false) { SettingsScreen(vm, {}, "1.0.0") } }
        onNodeWithText("Email").performScrollTo().performTextInput("person@example.com")
        onNodeWithText("Password").performTextInput("test-password")
        onNodeWithText("Sign in").performClick()
        waitForIdle()
        onNodeWithText("Download the Q&A databases?").assertExists()
        listOf("Sagar Mein Yog", "Ocean Learning Platform", "Seagull CES", "MarineSamraj").forEach { onNodeWithText(it).assertExists() }
        onNodeWithText("about 24,500 entries").assertExists()
        onNodeWithText("689 entries").assertExists()
        onNodeWithText("Later").performClick()
        waitForIdle()
        onNodeWithText("Download the Q&A databases?").assertDoesNotExist()
        assertEquals(0, sync.downloads)
        onNodeWithText("Download Q&A databases").performScrollTo().performClick()
        waitForIdle()
        assertEquals(1, sync.downloads)
        // A running download shows its progress and can be cancelled.
        sync.state.value = sync.state.value.copy(qaDatabases = sync.state.value.qaDatabases.copy(downloading = true, currentBank = "smy", entriesDownloaded = 500))
        waitForIdle()
        onNodeWithText("Downloading: 0 of 4 databases done, 500 entries so far (Sagar Mein Yog).").performScrollTo().assertExists()
        onNodeWithText("Cancel").performClick()
        assertEquals(1, sync.cancels)
    }

    @Test fun download_now_starts_the_download() = runDesktopComposeUiTest(1000, 2400) {
        val sync = FakeSync()
        val vm = SettingsViewModel(InMemoryPreferencesStore(AppPreferences()), gate, cosmosSync = sync)
        setContent { AppTheme(darkTheme = false) { SettingsScreen(vm, {}, "1.0.0") } }
        onNodeWithText("Email").performScrollTo().performTextInput("person@example.com")
        onNodeWithText("Password").performTextInput("test-password")
        onNodeWithText("Sign in").performClick()
        waitForIdle()
        onNodeWithText("Download now").performClick()
        waitForIdle()
        assertEquals(1, sync.downloads)
        onNodeWithText("Download the Q&A databases?").assertDoesNotExist()
    }
}
