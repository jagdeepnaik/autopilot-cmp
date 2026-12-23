package com.amc.settings.domain

import com.amc.autopilot.automation.InputAccess
import com.amc.autopilot.automation.InputAccessGate
import com.amc.persistence.preferences.InMemoryPreferencesStore
import com.amc.shared.amc.AmcAccount
import com.amc.shared.amc.AmcAccountQuery
import com.amc.shared.amc.AmcAccountStatus
import com.amc.shared.amc.AmcAdmin
import com.amc.shared.amc.AmcAdminAccount
import com.amc.shared.amc.AmcAdminMachine
import com.amc.shared.amc.AmcAdminResult
import com.amc.shared.amc.AmcBrowserLinkResult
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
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
class AmcAccountsSettingsTest {
    private val gate = object : InputAccessGate {
        override fun access() = InputAccess.Granted
        override fun requestAccess() = true
    }

    private fun account(
        id: String,
        name: String = "Asha",
        status: AmcAccountStatus = AmcAccountStatus.Active,
        role: String = "seafarer",
        limit: Int = 1,
    ) = AmcAdminAccount(id, name, "$id@example.com", role, status, limit, 0, 0, false, "2026-11-28T10:00:00.000Z", null)

    private fun machine(id: String, status: AmcMachineStatus) = AmcAdminMachine(
        id, "AutoPilot on Windows", "windows", status, null, null, null, "a_1", "Asha", "asha@example.com",
    )

    private class FakeAdmin : AmcAdmin {
        var accounts = mutableListOf<AmcAdminAccount>()
        val queries = mutableListOf<AmcAccountQuery>()
        var createResult: AmcAdminResult<AmcCreatedAccount>? = null
        val creates = mutableListOf<Triple<String, String, Int>>()
        val updates = mutableListOf<Triple<String, Int?, AmcAccountStatus?>>()
        var machines = mutableListOf<AmcAdminMachine>()
        var approveProblem: AmcProblem? = null
        val approvals = mutableListOf<String>()
        override suspend fun accounts(query: AmcAccountQuery): AmcAdminResult<AmcPage<AmcAdminAccount>> {
            queries += query
            return AmcAdminResult.Done(AmcPage(accounts.toList(), query.page, query.pageSize, accounts.size))
        }
        override suspend fun createAccount(
            name: String,
            email: String,
            machineLimit: Int,
        ): AmcAdminResult<AmcCreatedAccount> {
            creates += Triple(name, email, machineLimit)
            return createResult ?: AmcAdminResult.Done(
                AmcCreatedAccount(
                    AmcAdminAccount(
                        "a_new", name, email, "seafarer", AmcAccountStatus.Active, machineLimit, 0, 0, true, null, null,
                    ),
                    AmcTemporaryPassword("temp-secret-123"),
                ),
            )
        }
        override suspend fun updateAccount(
            id: String,
            name: String?,
            machineLimit: Int?,
            status: AmcAccountStatus?,
        ): AmcAdminResult<AmcAdminAccount> {
            updates += Triple(id, machineLimit, status)
            val old = accounts.first { it.id == id }
            return AmcAdminResult.Done(
                old.copy(
                    name = name ?: old.name,
                    machineLimit = machineLimit ?: old.machineLimit,
                    status =
                    status ?: old.status,
                ),
            )
        }
        override suspend fun resetPassword(id: String) = AmcAdminResult.Done(AmcTemporaryPassword("reset-secret-456"))
        override suspend fun machines(status: AmcMachineStatus?, page: Int, pageSize: Int) = AmcAdminResult.Done(
            AmcPage(
                machines.filter {
                    status == null || it.status == status
                },
                page,
                pageSize,
                machines.size,
            ),
        )
        override suspend fun approveMachine(id: String): AmcAdminResult<AmcAdminMachine> {
            approvals += id
            approveProblem?.let { return AmcAdminResult.Failed(it) }
            return AmcAdminResult.Done(
                machines.first {
                    it.id == id
                }.copy(status = AmcMachineStatus.Approved, accountName = null),
            )
        }
        override suspend fun revokeMachine(id: String) =
            AmcAdminResult.Done(machines.first { it.id == id }.copy(status = AmcMachineStatus.Revoked))
    }

    private class FakeSync : AmcSync {
        override val state = MutableStateFlow(AmcSyncState(available = true))
        var signInResult = AmcSignInResult.SignedIn
        var changeResult = AmcPasswordChangeResult.Changed
        val changes = mutableListOf<Pair<String, String>>()
        var link: AmcBrowserLinkResult = AmcBrowserLinkResult.Link("https://amc.test/link#secret-link-token")
        var links = 0
        override suspend fun signIn(email: String, password: String) = signInResult
        override suspend fun signOut() = Unit
        override fun syncNow() = Unit
        override fun answersChanged() = Unit
        override suspend fun changePassword(currentPassword: String, newPassword: String): AmcPasswordChangeResult {
            changes += currentPassword to newPassword
            if (changeResult ==
                AmcPasswordChangeResult.Changed
            ) {
                state.value = state.value.copy(passwordChangeRequired = false)
            }
            return changeResult
        }
        override suspend fun browserLink(): AmcBrowserLinkResult {
            links++
            return link
        }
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

    private fun settings(sync: AmcSync, openBrowser: suspend (String) -> Boolean = { true }) =
        SettingsViewModel(InMemoryPreferencesStore(AppPreferences()), gate, amcSync = sync, openBrowser = openBrowser)

    @Test fun given_a_computer_waiting_for_approval_when_the_admin_approves_then_it_signs_in_by_itself() = test {
        val sync = FakeSync().apply { signInResult = AmcSignInResult.MachinePending }
        val vm = settings(sync)
        vm.signInToAmc("person@example.com", "test-password")
        advanceTimeBy(1)
        assertTrue(vm.state.value.amcMachinePending)
        assertTrue(vm.state.value.amcSignInProblem!!.startsWith("Waiting for the admin's approval."))
        // The admin approves: the next try, 10 seconds later, gets in with no tap.
        sync.signInResult = AmcSignInResult.SignedIn
        advanceTimeBy(APPROVAL_RETRY_MILLIS + 1)
        assertFalse(vm.state.value.amcMachinePending)
        assertNull(vm.state.value.amcSignInProblem)
    }

    @Test fun given_a_revoked_machine_or_disabled_account_when_signing_in_then_each_is_explained() = test {
        val sync = FakeSync()
        val vm = settings(sync)
        sync.signInResult = AmcSignInResult.MachineRevoked
        vm.signInToAmc("person@example.com", "test-password")
        advanceUntilIdle()
        assertEquals(
            "The admin removed this computer from your account. Ask the admin to approve it again.",
            vm.state.value.amcSignInProblem,
        )
        sync.signInResult = AmcSignInResult.AccountDisabled
        vm.signInToAmc("person@example.com", "test-password")
        advanceUntilIdle()
        assertEquals("This AMC account is disabled. Ask the admin to enable it.", vm.state.value.amcSignInProblem)
    }

    @Test fun given_a_temporary_password_when_changing_it_then_short_ones_are_refused_and_neither_is_kept() = test {
        val sync = FakeSync().apply {
            state.value =
                state.value.copy(account = AmcAccount("Tester"), passwordChangeRequired = true)
        }
        val vm = settings(sync)
        advanceUntilIdle()
        vm.changeAmcPassword("temporary-pass", "short")
        advanceUntilIdle()
        assertTrue(sync.changes.isEmpty())
        assertEquals("Choose a new password with at least 12 characters.", vm.state.value.amcPasswordProblem)
        vm.changeAmcPassword("temporary-pass", "a-much-longer-password")
        advanceUntilIdle()
        assertEquals(listOf("temporary-pass" to "a-much-longer-password"), sync.changes)
        assertNull(vm.state.value.amcPasswordProblem)
        assertFalse(vm.state.value.amc.passwordChangeRequired)
        assertFalse(
            "a-much-longer-password" in vm.state.value.toString() || "temporary-pass" in vm.state.value.toString(),
        )
        assertEquals("Password changed. Syncing answers now.", vm.messages.first())
    }

    @Test fun given_a_wrong_current_password_when_changing_then_it_is_explained() = test {
        val sync = FakeSync().apply {
            state.value =
                state.value.copy(account = AmcAccount("Tester"), passwordChangeRequired = true)
            changeResult =
                AmcPasswordChangeResult.WrongCurrentPassword
        }
        val vm = settings(sync)
        vm.changeAmcPassword("not-it", "a-much-longer-password")
        advanceUntilIdle()
        assertEquals(
            "That current password isn't right. Enter the temporary password you signed in with.",
            vm.state.value.amcPasswordProblem,
        )
        AmcPasswordChangeResult.entries.filter {
            it != AmcPasswordChangeResult.Changed
        }.forEach { assertTrue(amcPasswordProblem(it)!!.endsWith("."), it.name) }
    }

    @Test fun given_signed_in_when_open_amc_is_chosen_then_the_link_opens_in_the_browser_and_isnt_kept() = test {
        val sync = FakeSync().apply { state.value = state.value.copy(account = AmcAccount("Tester")) }
        val opened = mutableListOf<String>()
        val vm = settings(sync) {
            opened += it
            true
        }
        vm.openAmc()
        advanceUntilIdle()
        assertEquals(listOf("https://amc.test/link#secret-link-token"), opened)
        assertFalse(vm.state.value.amcOpeningBrowser)
        assertFalse("secret-link-token" in vm.state.value.toString())
    }

    @Test fun given_open_amc_fails_then_the_reason_is_shown_in_plain_words() = test {
        val sync = FakeSync().apply { link = AmcBrowserLinkResult.Failed(AmcProblem.Offline) }
        val vm = settings(sync)
        vm.openAmc()
        assertEquals(
            "Couldn't open AMC: AMC can't be reached. Check your internet connection and try again.",
            vm.messages.first(),
        )
        sync.link = AmcBrowserLinkResult.Link("https://amc.test/link#t")
        val noBrowser = settings(sync) { false }
        noBrowser.openAmc()
        assertEquals(
            "Couldn't open your web browser. Check that a default browser is set, then try again.",
            noBrowser.messages.first(),
        )
    }

    @Test fun given_the_admin_creates_an_account_then_the_temporary_password_is_shown_once_and_then_forgotten() = test {
        val admin = FakeAdmin()
        val vm = AmcAccountsViewModel(admin)
        advanceUntilIdle()
        vm.startCreate()
        vm.updateForm(vm.state.value.form!!.copy(name = " Asha ", email = "asha@example.com", machineLimit = "2"))
        vm.saveForm()
        advanceUntilIdle()
        assertEquals(Triple("Asha", "asha@example.com", 2), admin.creates.single())
        val shown = vm.state.value.shownPassword!!
        assertEquals("temp-secret-123", shown.password)
        assertTrue(shown.isNewAccount)
        assertFalse(shown.toString().contains("temp-secret-123"))
        assertNull(vm.state.value.form)
        assertEquals("Asha", vm.state.value.accounts.first().name)
        vm.dismissPassword()
        assertNull(vm.state.value.shownPassword)
        assertFalse(vm.state.value.toString().contains("temp-secret-123"))
    }

    @Test fun given_invalid_details_or_a_taken_email_when_creating_then_the_form_explains_and_stays_open() = test {
        val admin = FakeAdmin()
        val vm = AmcAccountsViewModel(admin)
        vm.startCreate()
        vm.updateForm(AccountForm(name = "Asha", email = "not-an-email", machineLimit = "1"))
        vm.saveForm()
        assertEquals("Enter an email address, for example name@example.com.", vm.state.value.formProblem)
        vm.updateForm(AccountForm(name = "Asha", email = "asha@example.com", machineLimit = "21"))
        vm.saveForm()
        assertEquals("Choose a machine limit from 1 to 20.", vm.state.value.formProblem)
        assertTrue(admin.creates.isEmpty())
        admin.createResult = AmcAdminResult.Failed(AmcProblem.Conflict)
        vm.updateForm(AccountForm(name = "Asha", email = "asha@example.com", machineLimit = "1"))
        vm.saveForm()
        advanceUntilIdle()
        assertEquals("An account with this email already exists.", vm.state.value.formProblem)
        assertTrue(vm.state.value.form != null)
        assertNull(vm.state.value.shownPassword)
    }

    @Test fun given_accounts_when_searching_editing_disabling_and_resetting_then_each_reaches_amc() = test {
        val admin = FakeAdmin().apply { accounts = mutableListOf(account("a_1", limit = 1)) }
        val vm = AmcAccountsViewModel(admin, searchDelayMillis = 300)
        advanceUntilIdle()
        assertEquals(1, vm.state.value.accounts.size)
        vm.updateSearch("as")
        vm.updateSearch("asha")
        advanceUntilIdle()
        // Typing waits for a pause: one search for the final text.
        assertEquals(listOf("", "asha"), admin.queries.map { it.search })
        vm.updateStatus(AmcAccountStatus.Disabled)
        advanceUntilIdle()
        assertEquals(AmcAccountStatus.Disabled, admin.queries.last().status)

        vm.startEdit(vm.state.value.accounts.single())
        vm.updateForm(vm.state.value.form!!.copy(machineLimit = "3"))
        vm.saveForm()
        advanceUntilIdle()
        assertEquals(Triple("a_1", 3, null), admin.updates.last())
        assertEquals(3, vm.state.value.accounts.single().machineLimit)

        vm.setEnabled(vm.state.value.accounts.single(), enabled = false)
        advanceUntilIdle()
        assertEquals(AmcAccountStatus.Disabled, admin.updates.last().third)
        assertEquals(AmcAccountStatus.Disabled, vm.state.value.accounts.single().status)

        vm.resetPassword(vm.state.value.accounts.single())
        advanceUntilIdle()
        assertEquals("reset-secret-456", vm.state.value.shownPassword?.password)
        assertFalse(vm.state.value.shownPassword!!.isNewAccount)
        assertTrue(vm.state.value.accounts.single().mustChangePassword)
    }

    @Test fun given_machines_then_waiting_ones_come_first_and_an_approval_over_the_limit_is_explained() = test {
        val admin = FakeAdmin().apply {
            machines =
                mutableListOf(
                    machine("m_a", AmcMachineStatus.Approved),
                    machine("m_p", AmcMachineStatus.Pending),
                    machine("m_r", AmcMachineStatus.Revoked),
                )
        }
        val vm = AmcMachinesViewModel(admin)
        advanceUntilIdle()
        assertEquals(listOf("m_p", "m_a", "m_r"), vm.state.value.machines.map { it.id })
        admin.approveProblem = AmcProblem.Conflict
        vm.approve(vm.state.value.machines.first())
        advanceUntilIdle()
        assertEquals(
            "Asha's account already has its limit of approved computers. Raise its machine limit on the Accounts page, or revoke another of its computers first.",
            vm.state.value.actionProblem,
        )
        assertEquals(AmcMachineStatus.Pending, vm.state.value.machines.first().status)
        admin.approveProblem = null
        vm.approve(vm.state.value.machines.first())
        advanceUntilIdle()
        assertNull(vm.state.value.actionProblem)
        val approved = vm.state.value.machines.first { it.id == "m_p" }
        assertEquals(AmcMachineStatus.Approved, approved.status)
        // The account shown before is kept when the reply leaves it out.
        assertEquals("Asha", approved.accountName)
        vm.revoke(approved)
        advanceUntilIdle()
        assertEquals(AmcMachineStatus.Revoked, vm.state.value.machines.first { it.id == "m_p" }.status)
    }

    @Test fun given_the_admin_pages_without_access_then_the_problem_is_explained() = test {
        val failing = object : AmcAdmin by FakeAdmin() {
            override suspend fun accounts(query: AmcAccountQuery) = AmcAdminResult.Failed(AmcProblem.NotAllowed)
            override suspend fun machines(status: AmcMachineStatus?, page: Int, pageSize: Int) =
                AmcAdminResult.Failed(AmcProblem.SignInNeeded)
        }
        val accounts = AmcAccountsViewModel(failing)
        val machines = AmcMachinesViewModel(failing)
        advanceUntilIdle()
        assertEquals("Couldn't load the accounts: this account isn't allowed to do that.", accounts.state.value.problem)
        assertEquals("Couldn't load the machines: your AMC session ended. Sign in again.", machines.state.value.problem)
    }
}
