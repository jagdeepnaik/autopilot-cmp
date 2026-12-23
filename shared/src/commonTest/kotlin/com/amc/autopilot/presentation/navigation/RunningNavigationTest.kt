package com.amc.autopilot.presentation.navigation

import androidx.compose.runtime.mutableStateOf
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import com.amc.autopilot.navigation.TopLevel
import com.amc.home.ui.navigation.RouteRoutineEditor
import com.amc.home.ui.navigation.RouteRunningRoutine
import com.amc.ui.navigation.NavigationState
import com.amc.ui.navigation.Navigator
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class RunningNavigationTest {
    @Test fun `given start on another page then open running destination once preserve drafts and keep summary on stop`() =
        runTest {
            val home = NavBackStack<NavKey>(TopLevel.Home, RouteRoutineEditor("draft"))
            val navigation =
                NavigationState(
                    TopLevel.Home,
                    mutableStateOf<NavKey>(TopLevel.Settings),
                    mapOf(TopLevel.Home to home, TopLevel.Settings to NavBackStack<NavKey>(TopLevel.Settings)),
                )
            val navigator = Navigator(navigation)
            val active = MutableStateFlow(false)
            backgroundScope.launch { observeRunningNavigation(active, navigator) }
            runCurrent()
            assertEquals(TopLevel.Settings, navigation.topLevelRoute)
            active.value = true
            runCurrent()
            assertEquals(TopLevel.Home, navigation.topLevelRoute)
            assertEquals(listOf(TopLevel.Home, RouteRoutineEditor("draft"), RouteRunningRoutine), home.toList())
            // Back does not change the app-scoped runner or immediately force navigation again.
            navigator.goBack()
            runCurrent()
            assertEquals(RouteRoutineEditor("draft"), home.last())
            active.value = false
            runCurrent()
            active.value = true
            runCurrent()
            assertEquals(RouteRunningRoutine, home.last())
            active.value = false
            runCurrent()
            assertEquals(RouteRunningRoutine, home.last())
            navigator.navigate(TopLevel.Settings)
            active.value = true
            runCurrent()
            assertEquals(1, home.count { it == RouteRunningRoutine })
        }
}
