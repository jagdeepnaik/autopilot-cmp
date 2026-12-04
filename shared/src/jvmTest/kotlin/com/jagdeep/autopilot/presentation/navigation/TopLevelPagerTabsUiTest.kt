package com.jagdeep.autopilot.presentation.navigation

import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import com.jagdeep.ui.navigation.NavigationState
import com.jagdeep.ui.navigation.Navigator
import com.jagdeep.ui.navigation.TopLevelPager
import kotlin.test.Test

@OptIn(ExperimentalTestApi::class)
class TopLevelPagerTabsUiTest {
    private data object Home : NavKey
    private data object Progress : NavKey
    private data object Review : NavKey
    private data object Account : NavKey

    /**
     * Switching from a reviewer to an ordinary account removes Review, so Account moves one place left. Keyed by index,
     * Account was composed twice for a frame and its saved state key clashed (the OnePlus crash, 4 December 2026).
     */
    @Test fun a_tab_going_away_moves_the_others_without_composing_one_twice() = runDesktopComposeUiTest(400, 800) {
        val routes = listOf(Home, Progress, Review, Account)
        val state = NavigationState(Home, mutableStateOf<NavKey>(Account), routes.associateWith { NavBackStack(it) })
        var tabs by mutableStateOf<List<NavKey>>(routes)
        setContent {
            val holder = rememberSaveableStateHolder()
            TopLevelPager(state, Navigator(state), tabs) { route ->
                holder.SaveableStateProvider(route.toString()) { Text("Page $route") }
            }
        }
        onNodeWithText("Page Account").assertExists()
        runOnIdle { tabs = listOf(Home, Progress, Account) }
        waitForIdle()
        onNodeWithText("Page Account").assertExists()
        runOnIdle { tabs = routes }
        waitForIdle()
        onNodeWithText("Page Account").assertExists()
    }
}
