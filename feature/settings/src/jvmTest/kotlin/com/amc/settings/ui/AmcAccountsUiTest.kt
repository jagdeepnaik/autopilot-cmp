package com.amc.settings.ui

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.runDesktopComposeUiTest
import com.amc.autopilot.automation.InputAccess
import com.amc.autopilot.automation.InputAccessGate
import com.amc.persistence.preferences.InMemoryPreferencesStore
import com.amc.settings.domain.AmcAccountsViewModel
import com.amc.settings.domain.AmcMachinesViewModel
import com.amc.settings.domain.SettingsViewModel
import com.amc.settings.ui.screens.AmcAccountsScreen
import com.amc.settings.ui.screens.AmcMachinesScreen
import com.amc.settings.ui.screens.AmcSyncScreen
import com.amc.settings.ui.screens.SettingsScreen
import com.amc.shared.amc.AmcAccount
import com.amc.shared.amc.AmcAccountQuery
import com.amc.shared.amc.AmcAccountStatus
import com.amc.shared.amc.AmcAdmin
import com.amc.shared.amc.AmcAdminAccount
import com.amc.shared.amc.AmcAdminMachine
import com.amc.shared.amc.AmcAdminResult
import com.amc.shared.amc.AmcCreatedAccount
import com.amc.shared.amc.AmcMachineStatus
import com.amc.shared.amc.AmcPage
import com.amc.shared.amc.AmcPasswordChangeResult
import com.amc.shared.amc.AmcProblem
import com.amc.shared.amc.AmcSignInResult
import com.amc.shared.amc.AmcSync
import com.amc.shared.amc.AmcSyncState
import com.amc.shared.amc.AmcTemporaryPassword
import com.amc.shared.preferences.AppPreferences
import com.amc.ui.themes.AppTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class AmcAccountsUiTest {
    private val gate = object : InputAccessGate {
        override fun access() = InputAccess.Granted
        override fun requestAccess() = true
    }

    private class FakeAdmin : AmcAdmin {
        val accounts = mutableListOf<AmcAdminAccount>()
        val machines =
            mutableListOf(
                AmcAdminMachine(
                    "m_1", "AutoPilot on Windows", "windows", AmcMachineStatus.Pending,
                    null, null, null, "a_1", "Asha", "asha@example.com",
                ),
            )
        override suspend fun accounts(query: AmcAccountQuery) =
            AmcAdminResult.Done(AmcPage(accounts.toList(), 1, 50, accounts.size))
        override suspend fun createAccount(
            name: String,
            email: String,
            machineLimit: Int,
        ): AmcAdminResult<AmcCreatedAccount> = AmcAdminResult.Done(
            AmcCreatedAccount(
                AmcAdminAccount(
                    "a_1", name, email, "seafarer", AmcAccountStatus.Active, machineLimit, 0, 0, true, null, null,
                ),
                AmcTemporaryPassword("temp-secret-123"),
            ),
        )
        override suspend fun updateAccount(id: String, name: String?, machineLimit: Int?, status: AmcAccountStatus?) =
            AmcAdminResult.Failed(AmcProblem.ServerTrouble)
        override suspend fun resetPassword(id: String) = AmcAdminResult.Failed(AmcProblem.ServerTrouble)
        override suspend fun machines(status: AmcMachineStatus?, page: Int, pageSize: Int) =
            AmcAdminResult.Done(AmcPage(machines.toList(), 1, 50, machines.size))
        override suspend fun approveMachine(id: String) = AmcAdminResult.Failed(AmcProblem.Conflict)
        override suspend fun revokeMachine(id: String) = AmcAdminResult.Failed(AmcProblem.ServerTrouble)
    }

    private class FakeSync(initial: AmcSyncState) : AmcSync {
        override val state = MutableStateFlow(initial)
        val changes = mutableListOf<Pair<String, String>>()
        override suspend fun signIn(email: String, password: String) = AmcSignInResult.MachinePending
        override suspend fun signOut() = Unit
        override fun syncNow() = Unit
        override fun answersChanged() = Unit
        override suspend fun changePassword(currentPassword: String, newPassword: String): AmcPasswordChangeResult {
            changes += currentPassword to newPassword
            state.value = state.value.copy(passwordChangeRequired = false)
            return AmcPasswordChangeResult.Changed
        }
    }

    @Test fun given_the_admin_signed_in_then_settings_offers_open_amc_accounts_and_machines() =
        runDesktopComposeUiTest(1000, 2400) {
            var opened = ""
            val sync = FakeSync(AmcSyncState(available = true, account = AmcAccount("Admin", "admin")))
            val vm = SettingsViewModel(InMemoryPreferencesStore(AppPreferences()), gate, amcSync = sync)
            setContent {
                AppTheme(darkTheme = false) {
                    AmcSyncScreen(vm, onBack = {}, onOpenAccounts = { opened = "accounts" }, onOpenMachines = {
                        opened =
                            "machines"
                    })
                }
            }
            onNodeWithText("Open AMC").performScrollTo().assertExists()
            onNodeWithText("Accounts").performScrollTo().performClick()
            assertEquals("accounts", opened)
            onNodeWithText("Machines").performScrollTo().performClick()
            assertEquals("machines", opened)
        }

    @Test fun given_an_ordinary_account_then_the_admin_pages_are_not_offered() = runDesktopComposeUiTest(1000, 2400) {
        val vm =
            SettingsViewModel(
                InMemoryPreferencesStore(AppPreferences()),
                gate,
                amcSync = FakeSync(AmcSyncState(available = true, account = AmcAccount("Tester", "seafarer"))),
            )
        setContent { AppTheme(darkTheme = false) { AmcSyncScreen(vm, onBack = {}) } }
        onNodeWithText("Open AMC").performScrollTo().assertExists()
        onNodeWithText("Accounts").assertDoesNotExist()
        onNodeWithText("Machines").assertDoesNotExist()
    }

    @Test fun given_a_waiting_computer_when_signing_in_then_try_again_is_offered_with_the_password_still_typed() =
        runDesktopComposeUiTest(1000, 2400) {
            val vm =
                SettingsViewModel(
                    InMemoryPreferencesStore(AppPreferences()),
                    gate,
                    amcSync = FakeSync(AmcSyncState(available = true)),
                )
            setContent { AppTheme(darkTheme = false) { AmcSyncScreen(vm, onBack = {}) } }
            onNodeWithText("Email").performScrollTo().performTextInput("person@example.com")
            onNodeWithText("Password").performTextInput("test-password")
            onNodeWithText("Sign in").performClick()
            waitForIdle()
            onNodeWithText(
                "Waiting for the admin's approval. Keep this screen open: AutoPilot signs in by itself once approved.",
            ).assertExists()
            onNodeWithText("Waiting for approval…").assertIsEnabled()
        }

    @Test fun given_a_temporary_password_then_the_change_form_needs_twelve_characters() =
        runDesktopComposeUiTest(1000, 2400) {
            val sync =
                FakeSync(AmcSyncState(available = true, account = AmcAccount("Tester"), passwordChangeRequired = true))
            val vm = SettingsViewModel(InMemoryPreferencesStore(AppPreferences()), gate, amcSync = sync)
            setContent { AppTheme(darkTheme = false) { AmcSyncScreen(vm, onBack = {}) } }
            onNodeWithText("Choose a new AMC password").performScrollTo().assertExists()
            onNodeWithText("Current password").performTextInput("temporary-pass")
            onNodeWithText("New password").performTextInput("too-short")
            onNodeWithText("Change password").assertIsNotEnabled()
            onNodeWithText("New password").performTextReplacement("a-much-longer-password")
            onNodeWithText("Change password").assertIsEnabled().performClick()
            waitForIdle()
            assertEquals(listOf("temporary-pass" to "a-much-longer-password"), sync.changes)
            onNodeWithText("Signed in to AMC as Tester").performScrollTo().assertExists()
        }

    @Test fun given_a_new_account_then_its_temporary_password_is_shown_once_with_copy() =
        runDesktopComposeUiTest(1000, 1200) {
            val vm = AmcAccountsViewModel(FakeAdmin())
            setContent { AppTheme(darkTheme = false) { AmcAccountsScreen(vm, onBack = {}) } }
            onNodeWithText("No accounts yet").assertExists()
            onNodeWithText("New account").performClick()
            onNodeWithText("Name").performTextInput("Asha")
            onNodeWithText("Email").performTextInput("asha@example.com")
            onNodeWithText("Create account").performClick()
            waitForIdle()
            onNodeWithText("temp-secret-123").assertExists()
            onNodeWithText("Copy").assertExists()
            onNodeWithText("Done").performClick()
            waitForIdle()
            onNodeWithText("temp-secret-123").assertDoesNotExist()
            onNodeWithText("Asha").assertExists()
            onNodeWithContentDescription("Actions for Asha").assertExists()
        }

    @Test fun given_a_waiting_machine_over_the_limit_when_approving_then_the_limit_message_shows() =
        runDesktopComposeUiTest(1000, 1200) {
            val vm = AmcMachinesViewModel(FakeAdmin())
            setContent { AppTheme(darkTheme = false) { AmcMachinesScreen(vm, onBack = {}, now = { 0L }) } }
            onNodeWithText("AutoPilot on Windows").assertExists()
            onNodeWithText("Approve").performClick()
            waitForIdle()
            onNodeWithText(
                "Asha's account already has its limit of approved computers. Raise its machine limit on the Accounts page, or revoke another of its computers first.",
            ).assertExists()
        }
}
