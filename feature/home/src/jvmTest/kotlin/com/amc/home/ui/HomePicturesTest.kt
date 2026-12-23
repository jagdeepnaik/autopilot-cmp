package com.amc.home.ui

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
import com.amc.autopilot.navigation.TopLevel
import com.amc.home.domain.ClickController
import com.amc.home.domain.ClickPoint
import com.amc.home.domain.ClickRoutine
import com.amc.home.domain.ClickTarget
import com.amc.home.domain.FakeAutomation
import com.amc.home.domain.FakeRoutineRepository
import com.amc.home.domain.FakeRunHistory
import com.amc.home.domain.HomeViewModel
import com.amc.home.domain.RoutineEditorViewModel
import com.amc.home.domain.RoutineKind
import com.amc.home.domain.RoutineLibrary
import com.amc.home.domain.RunLimit
import com.amc.home.ui.screens.HomeScreen
import com.amc.home.ui.screens.RoutineEditorScreen
import com.amc.shared.preferences.AppPreferences
import com.amc.testing.ui.SavedPictures
import com.amc.testing.ui.TabletFrame
import com.amc.ui.navigation.MainNavigationItem
import com.amc.ui.themes.AppTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.Test

/**
 * Picture tests: Home with routines, Home when macOS has not allowed input, the empty Home and the routine editor, drawn at a phone, a tablet and a desktop size in light and dark colours and compared with the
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
class HomePicturesTest {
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
                                TabletFrame(TopLevel.Home, tabs) { scene.content() }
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

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val atPoints = ClickRoutine(
        id = "points",
        name = "Chrome button",
        target = ClickTarget.AtPoints(listOf(ClickPoint(100, 200), ClickPoint(300, 400))),
        intervalMillis = 60_000,
        startDelaySeconds = 0,
        limit = RunLimit.Clicks(500),
        onlyInApp = "Google Chrome",
    )
    private val atPointer =
        ClickRoutine("pointer", "Click at the pointer", startDelaySeconds = 0, intervalMillis = 60_000)

    private fun controller(repository: FakeRoutineRepository, automation: FakeAutomation = FakeAutomation()) =
        ClickController(
            automation,
            repository,
            MutableStateFlow(AppPreferences()),
            FakeRunHistory(),
            scope,
            {
                1_760_000_000_000L
            },
            { "run" },
        )

    private fun home(library: RoutineLibrary, automation: FakeAutomation = FakeAutomation()): @Composable () -> Unit = {
        val repository = FakeRoutineRepository(library)
        HomeScreen(HomeViewModel(controller(repository, automation), repository), appIcon = {
        }, onNewRoutine = {}, onEditRoutine = {})
    }

    @AfterTest
    fun tearDown() = scope.cancel()

    private fun scenes(): List<Scene> = listOf(
        Scene("home-routines", home(RoutineLibrary(listOf(atPointer, atPoints), "pointer"))),
        Scene(
            "home-needs-access",
            home(
                RoutineLibrary(listOf(atPointer, atPoints), "pointer"),
                FakeAutomation().apply {
                    inputAccess =
                        InputAccess.NeedsPermission
                },
            ),
        ),
        Scene("home-empty", home(RoutineLibrary())),
        Scene("routine-editor") {
            val repository = FakeRoutineRepository(RoutineLibrary())
            val editor =
                RoutineEditorViewModel(null, controller(repository), repository, { "new" }, RoutineKind.DgsELearning)
            RoutineEditorScreen(editor, onBack = {})
        },
    )
}
