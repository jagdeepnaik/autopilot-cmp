package com.amc.settings.ui

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.runDesktopComposeUiTest
import com.amc.autopilot.automation.InputAccess
import com.amc.autopilot.automation.InputAccessGate
import com.amc.persistence.preferences.InMemoryPreferencesStore
import com.amc.settings.domain.SettingsViewModel
import com.amc.settings.ui.screens.AmcSyncScreen
import com.amc.settings.ui.screens.SettingsScreen
import com.amc.shared.amc.AmcAccount
import com.amc.shared.amc.AmcSignInResult
import com.amc.shared.amc.AmcSync
import com.amc.shared.amc.AmcSyncState
import com.amc.shared.preferences.AppPreferences
import com.amc.ui.themes.AppTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class AmcSyncSectionUiTest {
    private val gate = object : InputAccessGate {
        override fun access() = InputAccess.Granted
        override fun requestAccess() = true
    }

    private class FakeSync(initial: AmcSyncState) : AmcSync {
        override val state = MutableStateFlow(initial)
        val signIns = mutableListOf<Pair<String, String>>()
        var syncs = 0
        override suspend fun signIn(email: String, password: String): AmcSignInResult {
            signIns += email to password
            state.value = state.value.copy(account = AmcAccount("Tester"))
            return AmcSignInResult.SignedIn
        }
        override suspend fun signOut() {
            state.value = state.value.copy(account = null)
        }
        override fun syncNow() {
            syncs++
        }
        override fun answersChanged() = Unit
    }

    @Test fun given_signed_out_when_the_user_signs_in_then_the_account_and_sync_controls_replace_the_form() =
        runDesktopComposeUiTest(1000, 2400) {
            val sync = FakeSync(AmcSyncState(available = true, pendingUploads = 3))
            val vm = SettingsViewModel(InMemoryPreferencesStore(AppPreferences()), gate, amcSync = sync)
            setContent { AppTheme(darkTheme = false) { AmcSyncScreen(vm, onBack = {}) } }
            onNodeWithText("Sign in").performScrollTo().assertIsNotEnabled()
            onNodeWithText("Email").performTextInput("person@example.com")
            onNodeWithText("Password").performTextInput("test-password")
            // The password is masked on screen.
            onNodeWithText("•".repeat("test-password".length)).assertExists()
            onNodeWithText("Sign in").assertIsEnabled().performClick()
            waitForIdle()
            assertEquals(listOf("person@example.com" to "test-password"), sync.signIns)
            onNodeWithText("Signed in to AMC as Tester").performScrollTo().assertExists()
            onNodeWithText("3 confirmed answers are waiting to be sent.").assertExists()
            onNodeWithText("Sync now").performClick()
            assertEquals(1, sync.syncs)
            onNodeWithText("Sign out").performClick()
            waitForIdle()
            onNodeWithText("Email").performScrollTo().assertExists()
        }

    @Test fun given_no_secure_storage_then_settings_explains_sync_is_unavailable() = runDesktopComposeUiTest(
        1000,
        2400,
    ) {
        val vm =
            SettingsViewModel(
                InMemoryPreferencesStore(AppPreferences()),
                gate,
                amcSync = FakeSync(AmcSyncState(available = false)),
            )
        setContent { AppTheme(darkTheme = false) { AmcSyncScreen(vm, onBack = {}) } }
        onNodeWithText(
            "Not available on this computer. Sync needs the system's secure storage to keep your session safe.",
        ).performScrollTo().assertExists()
        onNodeWithText("Email").assertDoesNotExist()
    }

    @Test fun given_run_logs_waiting_when_signed_in_then_settings_counts_them_and_opens_the_folder() =
        runDesktopComposeUiTest(1000, 2400) {
            var opened = 0
            val files = object : com.amc.shared.diagnostics.RunLogFiles {
                override val isAvailable = true
                override suspend fun openFolder(): String? {
                    opened++
                    return null
                }
            }
            val sync = FakeSync(AmcSyncState(available = true, account = AmcAccount("Tester"), runLogsWaiting = 3))
            val vm =
                SettingsViewModel(InMemoryPreferencesStore(AppPreferences()), gate, amcSync = sync, runLogFiles = files)
            setContent { AppTheme(darkTheme = false) { AmcSyncScreen(vm, onBack = {}) } }
            onNodeWithText("Run logs: 3 waiting to upload.").performScrollTo().assertExists()
            onNodeWithText("Open logs folder").performClick()
            waitForIdle()
            assertEquals(1, opened)
        }

    @Test fun given_a_newer_build_is_published_when_settings_opens_then_about_offers_it_with_install() =
        runDesktopComposeUiTest(1000, 2400) {
            var checks = 0
            val updates = object : com.amc.shared.update.UpdateCheck {
                override val update =
                    MutableStateFlow<com.amc.shared.update.AppUpdate?>(
                        com.amc.shared.update.AppUpdate("1.1.1", 171, "https://amc.test/downloads"),
                    )
                override fun check() {
                    checks++
                }
            }
            val vm = SettingsViewModel(InMemoryPreferencesStore(AppPreferences()), gate, updateCheck = updates)
            setContent { AppTheme(darkTheme = false) { SettingsScreen(vm, {}, "1.1.0 (170)") } }
            onNodeWithText("Update available: 1.1.1 (171)").performScrollTo().assertExists()
            onNodeWithText("Install").assertExists()
            assertEquals(1, checks)
            updates.update.value = null
            waitUntil(timeoutMillis = 5_000) {
                onAllNodesWithText("Update available: 1.1.1 (171)").fetchSemanticsNodes().isEmpty()
            }
        }
}
