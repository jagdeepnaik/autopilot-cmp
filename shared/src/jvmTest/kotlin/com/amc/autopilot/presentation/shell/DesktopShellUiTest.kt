package com.amc.autopilot.presentation.shell

import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavKey
import com.amc.autopilot.navigation.TopLevel
import com.amc.home.domain.ClickRoutine
import com.amc.ui.navigation.MainNavigationItem
import com.amc.ui.themes.AppTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class DesktopShellUiTest {
    private val items = linkedMapOf<NavKey, MainNavigationItem>(
        TopLevel.Home to MainNavigationItem("Routines", Icons.Default.History),
        TopLevel.Activity to MainNavigationItem("Activity", Icons.Default.History),
    )
    private val footerItems = linkedMapOf<NavKey, MainNavigationItem>(
        TopLevel.Settings to MainNavigationItem("Settings", Icons.Default.Settings),
    )

    private fun ui(
        state: ShellUiState,
        onNavigate: (NavKey) -> Unit = {},
        header: @androidx.compose.runtime.Composable () -> Unit = {
            com.amc.ui.components.AppBarTop("Home", TopLevel.Home, {
            }, {}, {}, titleIcon = { Icon(Icons.Default.History, "Page icon", Modifier.size(18.dp)) })
        },
    ) =
        @androidx.compose.runtime.Composable {
            AppTheme(darkTheme = true) {
                DesktopShell(
                    state = state,
                    selectedRoute = TopLevel.Home, navigationItems = items, footerItems = footerItems,
                    onNavigate =
                    onNavigate,
                    now = {
                        1_000L
                    },
                    appVersion = "1.0.0",
                    toolbarStartInset = 0.dp, toolbarDragArea = { it() }, topBar = header,
                    appIcon = { Icon(Icons.Default.History, "AutoPilot app logo", Modifier.size(24.dp)) },
                    appName = "AutoPilot",
                ) { Text("Page content") }
            }
        }

    @Test
    fun `given a stalled routine then its warning is visible in the status bar`() = runDesktopComposeUiTest(1000, 600) {
        val warning = "No routine progress for over five minutes. Check Chrome."
        setContent(ui(ShellUiState(isActive = true, routineWarning = warning)))
        onNodeWithText(warning).assertExists()
    }

    @Test
    fun `given expanded sidebar then app name is shown and opens Home`() = runDesktopComposeUiTest(1000, 600) {
        var destination: NavKey? = null
        setContent(ui(ShellUiState(), onNavigate = { destination = it }))
        onNodeWithText("AutoPilot").assertDoesNotExist()
        onNodeWithContentDescription("Expand sidebar from toolbar").performClick()
        onNodeWithText("AutoPilot").performClick()
        assertEquals<NavKey?>(TopLevel.Home, destination)
        onNodeWithContentDescription("Collapse sidebar from toolbar").performClick()
        onNodeWithText("AutoPilot").assertDoesNotExist()
    }

    @Test
    fun `given app logo when clicked then navigates home`() = runDesktopComposeUiTest(1000, 600) {
        var destination: NavKey? = null
        setContent(ui(ShellUiState(), onNavigate = { destination = it }))
        onNodeWithContentDescription("Open Home").performClick()
        assertEquals<NavKey?>(TopLevel.Home, destination)
    }

    @Test
    fun `given Windows captions then page toolbar and window buttons occupy the same row`() =
        runDesktopComposeUiTest(800, 600) {
            setContent {
                AppTheme(darkTheme = false) {
                    DesktopShell(
                        state = ShellUiState(),
                        selectedRoute = TopLevel.Home, navigationItems = items, footerItems = footerItems,
                        onNavigate = {}, now = { 0L }, appVersion = "1.0.0",
                        toolbarStartInset = 0.dp, toolbarHeight = 38.dp, toolbarDragArea = { it() },
                        topBar = { com.amc.ui.components.AppBarTop("Home", TopLevel.Home, {}, {}, {}) },
                        windowControls = { com.amc.autopilot.desktop.WindowsWindowControls(false, {}, {}, {}) },
                        windowIdentity = { com.amc.autopilot.desktop.WindowsWindowIdentity() },
                    ) { Text("Page content") }
                }
            }
            val identity = onNodeWithText("AutoPilot").getUnclippedBoundsInRoot()
            val toggle = onNodeWithContentDescription("Expand sidebar from toolbar").getUnclippedBoundsInRoot()
            assertTrue(identity.right < toggle.left, "Windows app name precedes toolbar actions")
            onNodeWithContentDescription("AutoPilot window icon").assertExists()
            val page = onNodeWithText("Home").getUnclippedBoundsInRoot()
            val close = onNodeWithContentDescription("Close window").getUnclippedBoundsInRoot()
            val body = onNodeWithText("Page content").getUnclippedBoundsInRoot()
            assertTrue(page.top >= close.top && page.bottom <= close.bottom)
            assertEquals(800.dp, close.right, "Close button must meet the right window edge")
            assertTrue(body.top >= close.bottom)
        }

    @Test
    fun `given desktop sidebar then app logo precedes navigation entries`() = runDesktopComposeUiTest(1000, 600) {
        setContent(ui(ShellUiState()))
        val logo = onNodeWithContentDescription("Open Home").getUnclippedBoundsInRoot()
        val destination = onNodeWithContentDescription("Routines").getUnclippedBoundsInRoot()
        assertTrue(logo.bottom < destination.top)
    }

    @Test
    fun `toolbar retains original icon and toggles sidebar`() = runDesktopComposeUiTest(1000, 600) {
        setContent(ui(ShellUiState()))
        onNodeWithContentDescription("Expand sidebar from toolbar").performClick()
        onNodeWithText("Activity").assertExists()
        onNodeWithContentDescription("Collapse sidebar from toolbar").performClick()
        onNodeWithText("Activity").assertDoesNotExist()
    }

    @Test
    fun `given keyboard focus then Enter expands sidebar without drawing icon`() = runDesktopComposeUiTest(1000, 600) {
        setContent(ui(ShellUiState()))
        onNodeWithContentDescription("Expand sidebar").performSemanticsAction(SemanticsActions.RequestFocus) { it() }
        onNodeWithTag("Sidebar toggle icon", useUnmergedTree = true).assertDoesNotExist()
        onNodeWithContentDescription("Expand sidebar").performKeyInput {
            keyDown(Key.Enter)
            keyUp(Key.Enter)
        }
        onNodeWithText("Activity").assertExists()
    }

    @Test
    fun `given a page header then toolbar hosts its title back and actions above content`() =
        runDesktopComposeUiTest(1000, 600) {
            var back = false
            var cleared = false
            setContent(
                ui(ShellUiState(), header = {
                    com.amc.ui.components.AppBarTop(
                        "Edit routine",
                        com.amc.home.ui.navigation.RouteRoutineEditor(),
                        {
                            back =
                                true
                        },
                        {},
                        {},
                        actions = { TextButton(onClick = { cleared = true }) { Text("Clear") } },
                    )
                }),
            )
            val titleBounds = onNodeWithText("Edit routine").getUnclippedBoundsInRoot()
            val contentBounds = onNodeWithText("Page content").getUnclippedBoundsInRoot()
            assertTrue(titleBounds.top < DesktopToolbarHeight)
            assertTrue(contentBounds.top >= DesktopToolbarHeight)
            onNodeWithContentDescription("Back").performClick()
            onNodeWithText("Clear").performClick()
            assertTrue(back)
            assertTrue(cleared)
        }

    @Test
    fun `given empty sidebar area then hover draws no icon and only click changes width`() =
        runDesktopComposeUiTest(1000, 600) {
            setContent(ui(ShellUiState()))
            onNodeWithTag("Sidebar toggle icon", useUnmergedTree = true).assertDoesNotExist()
            onNodeWithTag("Sidebar toggle area").performMouseInput { enter(center) }
            onNodeWithTag("Sidebar toggle icon", useUnmergedTree = true).assertDoesNotExist()
            onNodeWithText("Activity").assertDoesNotExist()
            onNodeWithContentDescription("Expand sidebar").performClick()
            onNodeWithText("Activity").assertExists()
            onNodeWithContentDescription("Collapse sidebar").performClick()
            onNodeWithText("Activity").assertDoesNotExist()
        }

    @Test
    fun `given the toolbar then it has no routine controls, and the strip navigates`() =
        runDesktopComposeUiTest(1000, 600) {
            var navigatedTo: NavKey? = null
            setContent(ui(ShellUiState(chromeConnected = true), onNavigate = { navigatedTo = it }))
            onNodeWithText("Chrome connected").assertExists()
            onNodeWithText("Page content").assertExists()
            onNodeWithText("No routine").assertDoesNotExist()
            onNodeWithContentDescription("Stop").assertDoesNotExist()
            onNodeWithContentDescription("Start").assertDoesNotExist()
            onNodeWithContentDescription("Settings").performClick()
            assertEquals<NavKey?>(TopLevel.Settings, navigatedTo, "Settings opens from the foot of the strip")
            onNodeWithContentDescription("Activity").performClick()
            assertEquals<NavKey?>(TopLevel.Activity, navigatedTo)
        }

    @Test
    fun `given the page strip when widened then it shows the pages' names, and narrows again`() =
        runDesktopComposeUiTest(1000, 600) {
            setContent(ui(ShellUiState()))
            onNodeWithText("Activity").assertDoesNotExist()
            onNodeWithContentDescription("Expand sidebar").performClick()
            onNodeWithText("Activity").assertExists()
            onNodeWithContentDescription("Collapse sidebar").performClick()
            waitForIdle()
            onNodeWithText("Activity").assertDoesNotExist()
        }

    @Test
    fun `given a routine running when shown then the status bar says what's running`() =
        runDesktopComposeUiTest(1000, 600) {
            setContent(ui(ShellUiState(isActive = true, operation = "Refresh · 3 clicks", nextClickAtMillis = 2_500)))
            onNodeWithText("Refresh · 3 clicks · next click in 1.5 s").assertExists()
        }

    @Test
    fun `given an update is offered then its entry sits above the footer and opens the update window`() =
        runDesktopComposeUiTest(1000, 600) {
            var opened = 0
            setContent {
                AppTheme(darkTheme = true) {
                    DesktopShell(
                        state = ShellUiState(), selectedRoute = TopLevel.Home, navigationItems = items,
                        footerItems =
                        footerItems,
                        updateItem = MainNavigationItem("Downloading 42%", Icons.Default.History), onUpdate = {
                            opened++
                        },
                        onNavigate = {
                        }, now = {
                            1_000L
                        }, appVersion = "1.0.0", toolbarStartInset = 0.dp, toolbarDragArea = { it() }, topBar = {},
                        appIcon = {
                            Icon(Icons.Default.History, "AutoPilot app logo", Modifier.size(24.dp))
                        }, appName = "AutoPilot",
                    ) { Text("Page content") }
                }
            }
            // Narrow, the strip names it for screen readers; it sits above Settings.
            val update = onNodeWithContentDescription("Downloading 42%")
            assertTrue(
                update.getUnclippedBoundsInRoot().top <
                    onNodeWithContentDescription("Settings").getUnclippedBoundsInRoot().top,
            )
            update.performClick()
            assertEquals(1, opened)
        }
}
