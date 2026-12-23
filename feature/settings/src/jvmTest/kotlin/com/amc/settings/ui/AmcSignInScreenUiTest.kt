package com.amc.settings.ui

import androidx.compose.material3.Text
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.runDesktopComposeUiTest
import com.amc.settings.domain.AmcGate
import com.amc.settings.domain.amcGate
import com.amc.shared.amc.AmcAccount
import com.amc.shared.amc.AmcPasswordChangeResult
import com.amc.shared.amc.AmcSessionEnd
import com.amc.shared.amc.AmcSignInResult
import com.amc.shared.amc.AmcSync
import com.amc.shared.amc.AmcSyncState
import com.amc.ui.themes.AppTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.test.Test
import kotlin.test.assertEquals

/** The required AMC sign-in that comes before the app (owner decision, 1 December 2026). */
@OptIn(ExperimentalTestApi::class)
class AmcSignInScreenUiTest {
    private class FakeSync(
        state: AmcSyncState = AmcSyncState(available = true, signInRequired = true, restored = true),
    ) : AmcSync {
        override val state = MutableStateFlow(state)
        val results = ArrayDeque<AmcSignInResult>()
        val attempts = mutableListOf<Pair<String, String>>()
        var passwordChanges = 0
        var signOuts = 0
        override suspend fun signIn(email: String, password: String): AmcSignInResult {
            attempts += email to password
            val result = results.removeFirstOrNull() ?: AmcSignInResult.SignedIn
            if (result == AmcSignInResult.SignedIn) state.value = state.value.copy(account = AmcAccount("Asha"))
            return result
        }
        override suspend fun changePassword(currentPassword: String, newPassword: String): AmcPasswordChangeResult {
            passwordChanges++
            state.value = state.value.copy(passwordChangeRequired = false)
            return AmcPasswordChangeResult.Changed
        }
        override suspend fun signOut() {
            signOuts++
            state.value =
                state.value.copy(account = null, passwordChangeRequired = false)
        }
        override fun syncNow() = Unit
        override fun answersChanged() = Unit
        val switches = mutableListOf<String>()
        var cancels = 0
        override suspend fun switchAccount(id: String) {
            switches += id
        }
        override suspend fun cancelAddAccount() {
            cancels++
        }
    }

    @Test fun the_gate_opens_only_when_signed_in_and_never_flashes_while_the_saved_sign_in_loads() {
        val required = AmcSyncState(available = true, signInRequired = true)
        assertEquals(AmcGate.Waiting, amcGate(required))
        assertEquals(AmcGate.SignIn, amcGate(required.copy(restored = true)))
        assertEquals(
            AmcGate.SignIn,
            amcGate(required.copy(restored = true, account = AmcAccount("Asha"), passwordChangeRequired = true)),
        )
        assertEquals(AmcGate.Open, amcGate(required.copy(restored = true, account = AmcAccount("Asha"))))
        // No secure storage on this computer: the screen says so, and the app stays closed.
        assertEquals(AmcGate.SignIn, amcGate(AmcSyncState(available = false, signInRequired = true, restored = true)))
        // A platform without AMC (iOS for now) opens as before.
        assertEquals(AmcGate.Open, amcGate(AmcSyncState()))
    }

    @Test fun a_wrong_password_is_explained_and_a_waiting_computer_offers_try_again_with_the_password_kept() =
        runDesktopComposeUiTest(800, 1000) {
            val sync = FakeSync().apply {
                results += AmcSignInResult.WrongEmailOrPassword
                results +=
                    AmcSignInResult.MachinePending
            }
            setContent { AppTheme(darkTheme = false) { AmcSignInScreen(sync, "AutoPilot", { Text("logo") }) } }
            onNodeWithText("Sign in to AMC").assertExists()
            onNodeWithText("Sign in").assertIsNotEnabled()
            onNodeWithText("Email").performTextInput("asha@example.com")
            onNodeWithText("Password").performTextInput("wrong-password")
            onNodeWithText("Sign in").performClick()
            waitForIdle()
            onNodeWithText(
                "That email and password don't match an AMC account. Check them and try again.",
            ).assertExists()
            onNodeWithText("Password").performTextInput("right-password")
            onNodeWithText("Sign in").performClick()
            waitForIdle()
            onNodeWithText(
                "Waiting for the admin's approval. Keep this screen open: AutoPilot signs in by itself once approved.",
            ).assertExists()
            // The password stays (on screen only) so it can be sent again.
            onNodeWithText("Waiting for approval…").performClick()
            waitForIdle()
            assertEquals(
                listOf("asha@example.com" to "right-password", "asha@example.com" to "right-password"),
                sync.attempts.drop(1),
            )
        }

    @Test fun an_ended_session_says_why_and_a_temporary_password_is_changed_here() = runDesktopComposeUiTest(
        800,
        1000,
    ) {
        val sync =
            FakeSync(
                AmcSyncState(
                    available = true,
                    signInRequired = true,
                    restored = true,
                    signInExpired = true,
                    sessionEnd = AmcSessionEnd.MachineRevoked,
                ),
            )
        setContent { AppTheme(darkTheme = false) { AmcSignInScreen(sync, "AutoPilot", { Text("logo") }) } }
        onNodeWithText(
            "The admin removed this computer from your AMC account, so you were signed out. Ask the admin to approve it again.",
        ).assertExists()
        sync.state.value =
            sync.state.value.copy(
                account = AmcAccount("Asha"),
                passwordChangeRequired = true,
                signInExpired = false,
                sessionEnd = null,
            )
        waitForIdle()
        onNodeWithText("Choose a new AMC password").assertExists()
        onNodeWithText("Current password").performTextInput("temporary-pass")
        onNodeWithText("New password").performTextInput("a-new-long-password")
        onNodeWithText("Change password").performClick()
        waitForIdle()
        assertEquals(1, sync.passwordChanges)
    }

    @Test fun without_secure_storage_the_screen_says_what_to_install() = runDesktopComposeUiTest(800, 1000) {
        val sync = FakeSync(AmcSyncState(available = false, signInRequired = true, restored = true))
        setContent { AppTheme(darkTheme = false) { AmcSignInScreen(sync, "AutoPilot", { Text("logo") }) } }
        onNodeWithText("AutoPilot can't keep a sign-in here").assertExists()
        onNodeWithText("Email").assertDoesNotExist()
    }

    @Test fun a_phone_that_keeps_accounts_offers_them_and_cancel_while_adding_one() = runDesktopComposeUiTest(
        800,
        1000,
    ) {
        val sync =
            FakeSync(
                AmcSyncState(
                    available = true,
                    signInRequired = true,
                    restored = true,
                    holdsSeveral = true,
                    addingAccount = true,
                    otherAccounts = listOf(AmcAccount("Ravi", canReviewQa = true, id = "u1")),
                ),
            )
        setContent { AppTheme(darkTheme = false) { AmcSignInScreen(sync, "AutoPilot", { Text("logo") }) } }
        onNodeWithText("Ravi · AutoPilot Reviewer").performClick()
        waitForIdle()
        assertEquals(listOf("u1"), sync.switches)
        onNodeWithText("Cancel").performClick()
        waitForIdle()
        assertEquals(1, sync.cancels)
    }

    @Test fun a_computer_with_one_account_shows_no_kept_accounts() = runDesktopComposeUiTest(800, 1000) {
        setContent { AppTheme(darkTheme = false) { AmcSignInScreen(FakeSync(), "AutoPilot", { Text("logo") }) } }
        onNodeWithText("Or continue as").assertDoesNotExist()
        onNodeWithText("Cancel").assertDoesNotExist()
    }
}
