package com.amc.autopilot.presentation.account

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runDesktopComposeUiTest
import com.amc.monitor.ui.AccountSettingsRows
import com.amc.shared.amc.AmcAccount
import com.amc.shared.amc.AmcSignInResult
import com.amc.shared.amc.AmcSync
import com.amc.shared.amc.AmcSyncState
import com.amc.ui.themes.AppTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class AccountSettingsRowsUiTest {
    private class FakeSync : AmcSync {
        override val state =
            MutableStateFlow(
                AmcSyncState(
                    available = true,
                    account = AmcAccount("Asha Sailor", id = "u1"),
                    holdsSeveral = true,
                    otherAccounts = listOf(AmcAccount("Ravi Mate", id = "u2")),
                ),
            )
        val switched = mutableListOf<String>()
        var signedOut = 0
        override suspend fun signIn(email: String, password: String) = AmcSignInResult.SignedIn
        override suspend fun signOut() {
            signedOut++
        }
        override fun syncNow() = Unit
        override fun answersChanged() = Unit
        override suspend fun switchAccount(id: String) {
            switched += id
        }
    }

    @Test
    fun `given two accounts on the phone, when Settings shows Account, then each has a row and Switch, Add and Sign out work`() =
        runDesktopComposeUiTest(600, 900) {
            val sync = FakeSync()
            setContent { AppTheme(darkTheme = false) { AccountSettingsRows(sync, routinesHere = true) } }
            onNodeWithText("Asha Sailor").assertExists()
            onNodeWithText("Ravi Mate").assertExists()
            onNodeWithText("Add account").assertExists()
            onNodeWithText("On this phone").assertExists()
            onNodeWithText("Switch").performClick()
            waitForIdle()
            assertEquals(listOf("u2"), sync.switched)
            onNodeWithText("Sign out").performClick()
            onNodeWithText("Sign out of Asha Sailor?").assertExists()
        }
}
