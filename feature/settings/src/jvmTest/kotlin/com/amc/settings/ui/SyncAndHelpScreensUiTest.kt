package com.amc.settings.ui

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.runDesktopComposeUiTest
import com.amc.settings.ui.screens.AmcSyncScreen
import com.amc.settings.ui.screens.HelpScreen
import com.amc.shared.amc.AmcAccount
import com.amc.shared.amc.AmcSignInResult
import com.amc.shared.amc.AmcSync
import com.amc.shared.amc.AmcSyncEvent
import com.amc.shared.amc.AmcSyncState
import com.amc.shared.browser.BrowserExtensionStatus
import com.amc.ui.themes.AppTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class SyncAndHelpScreensUiTest {
    private class FakeSync(initial: AmcSyncState) : AmcSync {
        override val state = MutableStateFlow(initial)
        var syncs = 0
        override suspend fun signIn(email: String, password: String) = AmcSignInResult.SignedIn
        override suspend fun signOut() = Unit
        override fun syncNow() {
            syncs++
        }
        override fun answersChanged() = Unit
    }

    @Test fun the_sync_section_lists_each_exchange_and_syncs_on_request() = runDesktopComposeUiTest(1000, 1400) {
        val sync =
            FakeSync(
                AmcSyncState(
                    available = true,
                    account = AmcAccount("Tester"),
                    pendingUploads = 2,
                    history = listOf(
                        AmcSyncEvent(2_000, "Answers", "3 received, 1 sent"),
                        AmcSyncEvent(1_000, "SMY progress", "Not sent. Retrying later.", ok = false),
                    ),
                ),
            )
        setContent { AppTheme(darkTheme = false) { AmcSyncScreen(sync, onBack = {}, now = { 3_000 }) } }
        onNodeWithText("Signed in as Tester").assertExists()
        onNodeWithText("2 confirmed answers are waiting to be sent.").assertExists()
        onNodeWithText("3 received, 1 sent").assertExists()
        onNodeWithText("Not sent. Retrying later.").assertExists()
        onNodeWithText("Sync now").performClick()
        assertEquals(1, sync.syncs)
    }

    @Test fun signed_out_the_sync_section_points_to_settings_and_cannot_sync() = runDesktopComposeUiTest(1000, 1000) {
        setContent {
            AppTheme(darkTheme = false) { AmcSyncScreen(FakeSync(AmcSyncState(available = true)), onBack = {}) }
        }
        onNodeWithText("Not signed in").assertExists()
        onNodeWithText("Sync now").assertIsNotEnabled()
        onNodeWithText(
            "Nothing yet. Answers sync at start, before each routine, after each saved answer, every 2 minutes while a routine runs and every 15 minutes otherwise.",
        ).assertExists()
    }

    @Test fun help_explains_each_browser_and_opens_the_extension_folder() = runDesktopComposeUiTest(1000, 1400) {
        var opened = 0
        setContent {
            AppTheme(darkTheme = false) {
                HelpScreen(
                    onBack = {},
                    onShowExtensionFolder = {
                        opened++
                        null
                    },
                    extensionStatus = flowOf(
                        BrowserExtensionStatus(latestVersion = "1.17.0", connectedVersion = "1.17.0"),
                    ),
                    browserConnected = flowOf(true),
                )
            }
        }
        onNodeWithText("Connected and up to date.", substring = true).assertExists()
        onNodeWithText("Show extension folder").performClick()
        waitForIdle()
        assertEquals(1, opened)
        listOf(
            "Start here: set up once", "Add it to Chrome", "Edge", "Firefox", "After updating AutoPilot",
            "How a Sagar Mein Yog run works",
            "Routine settings", "Approvals", "Your phone", "Troubleshooting",
        )
            .forEach { onNodeWithText(it).performScrollTo().assertExists() }
        onNodeWithText(
            "notice says the course comes to the front in 5 seconds",
            substring = true,
        ).performScrollTo().assertExists()
    }
}
