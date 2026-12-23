package com.amc.settings.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AdsClick
import androidx.compose.material.icons.outlined.MonitorHeart
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.navigation3.runtime.NavKey
import com.amc.autopilot.automation.InputAccess
import com.amc.autopilot.automation.InputAccessGate
import com.amc.autopilot.navigation.TopLevel
import com.amc.persistence.preferences.InMemoryPreferencesStore
import com.amc.settings.domain.SettingsViewModel
import com.amc.settings.ui.screens.AmcSyncScreen
import com.amc.settings.ui.screens.HelpScreen
import com.amc.settings.ui.screens.SettingsScreen
import com.amc.shared.amc.AmcAccount
import com.amc.shared.amc.AmcSignInResult
import com.amc.shared.amc.AmcSync
import com.amc.shared.amc.AmcSyncEvent
import com.amc.shared.amc.AmcSyncState
import com.amc.shared.browser.BrowserExtensionStatus
import com.amc.shared.preferences.AppPreferences
import com.amc.testing.ui.SavedPictures
import com.amc.testing.ui.TabletFrame
import com.amc.ui.navigation.MainNavigationItem
import com.amc.ui.themes.AppTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import java.io.File
import kotlin.test.Test

/**
 * Picture tests: Settings, Help and the AMC sync page (signed out and signed in), drawn at a phone, a tablet and a desktop size in light and dark colours and compared with the
 * pictures kept in `src/jvmTest/resources/pictures`. A change meant for one screen that alters another's picture fails
 * here and leaves the new picture and the difference in `build/picture-diffs`.
 *
 * After a wanted UI change, record the pictures again with `./dev shots --record` (environment variable
 * `AUTOPILOT_SHOTS_RECORD=1`) and look at them before committing; a missing picture is recorded the first time.
 * Everything is fixed so the pictures repeat from day to day: fake data, in-memory stores, no dates on screen and window
 * sizes in pixels at density 1. They are recorded on macOS; the tolerance of [SavedPictures] absorbs font smoothing,
 * not another system's fonts.
 */
@OptIn(ExperimentalTestApi::class)
class SettingsPicturesTest {
    private class Size(val name: String, val width: Int, val height: Int)

    private class Scene(val name: String, val content: @Composable () -> Unit)

    private val phone = Size("phone-412x915", 412, 915)
    private val tablet = Size("tablet-800x1280", 800, 1280)
    private val desktop = Size("desktop-1440x900", 1440, 900)

    private val pictures = SavedPictures(
        saved = File("src/jvmTest/resources/pictures"),
        diffs = File("build/picture-diffs"),
        record = System.getenv("AUTOPILOT_SHOTS_RECORD") == "1",
    )

    @Test
    fun `given the phone in light colours then every scene matches its saved picture`() = check(phone, dark = false)

    @Test
    fun `given the phone in dark colours then every scene matches its saved picture`() = check(phone, dark = true)

    @Test
    fun `given the tablet in light colours then every scene matches its saved picture`() = check(tablet, dark = false)

    @Test
    fun `given the tablet in dark colours then every scene matches its saved picture`() = check(tablet, dark = true)

    @Test
    fun `given the desktop in light colours then every scene matches its saved picture`() = check(desktop, dark = false)

    @Test
    fun `given the desktop in dark colours then every scene matches its saved picture`() = check(desktop, dark = true)

    /** The rail's items, as Android's tabs. */
    private val tabs: Map<NavKey, MainNavigationItem> = linkedMapOf(
        TopLevel.Home to MainNavigationItem("Home", Icons.Default.AdsClick),
        TopLevel.Activity to MainNavigationItem("Activity", Icons.Outlined.MonitorHeart),
        TopLevel.Settings to MainNavigationItem("Settings", Icons.Outlined.Settings),
    )

    private fun check(size: Size, dark: Boolean) {
        val theme = if (dark) "dark" else "light"
        for (scene in scenes()) {
            runDesktopComposeUiTest(size.width, size.height) {
                setContent {
                    AppTheme(darkTheme = dark) {
                        Surface(Modifier.fillMaxSize()) {
                            // A tablet shows the screen inside its frame; the other sizes show the screen alone.
                            if (size ===
                                tablet
                            ) {
                                TabletFrame(TopLevel.Settings, tabs) { scene.content() }
                            } else {
                                scene.content()
                            }
                        }
                    }
                }
                waitForIdle()
                pictures.check(this, "${scene.name}-${size.name}-$theme")
            }
        }
        pictures.assertUnchanged()
    }

    init {
        // The sync history shows times of day: fix the zone so the pictures are the same on every computer.
        java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("UTC"))
    }

    private val gate = object : InputAccessGate {
        override fun access() = InputAccess.Granted
        override fun requestAccess() = true
    }

    private class FakeSync(initial: AmcSyncState) : AmcSync {
        override val state = MutableStateFlow(initial)
        override suspend fun signIn(email: String, password: String) = AmcSignInResult.SignedIn
        override suspend fun signOut() = Unit
        override fun syncNow() = Unit
        override fun answersChanged() = Unit
    }

    private fun scenes(): List<Scene> = listOf(
        Scene("settings") {
            val viewModel = SettingsViewModel(InMemoryPreferencesStore(AppPreferences()), gate)
            SettingsScreen(viewModel, onBack = {}, appVersion = "1.0.0")
        },
        Scene("help") {
            HelpScreen(
                onBack = {},
                onShowExtensionFolder = { null },
                extensionStatus = flowOf(BrowserExtensionStatus(latestVersion = "1.17.0", connectedVersion = "1.17.0")),
                browserConnected = flowOf(true),
            )
        },
        Scene("sync-signed-out") { AmcSyncScreen(FakeSync(AmcSyncState(available = true)), onBack = {}) },
        Scene("sync-signed-in") {
            val history = listOf(
                AmcSyncEvent(2_000, "Answers", "3 received, 1 sent"),
                AmcSyncEvent(1_000, "SMY progress", "Not sent. Retrying later.", ok = false),
            )
            val state =
                AmcSyncState(available = true, account = AmcAccount("Tester"), pendingUploads = 2, history = history)
            AmcSyncScreen(FakeSync(state), onBack = {}, now = { 3_000 })
        },
    )
}
