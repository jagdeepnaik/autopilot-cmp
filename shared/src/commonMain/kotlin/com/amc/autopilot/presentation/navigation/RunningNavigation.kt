package com.amc.autopilot.presentation.navigation

import com.amc.autopilot.navigation.TopLevel
import com.amc.home.ui.navigation.RouteRunningRoutine
import com.amc.ui.navigation.Navigator
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged

/** Observe the app-scoped runner, including starts from toolbar/hot keys on another page. */
internal suspend fun observeRunningNavigation(active: Flow<Boolean>, navigator: Navigator) {
    active.distinctUntilChanged().collect { running ->
        if (running) {
            navigator.navigate(TopLevel.Home)
            val stack = navigator.navigationState.backStacks.getValue(TopLevel.Home)
            // A previous run can leave its result page on the stack. Reuse that destination.
            val index = stack.indexOf(RouteRunningRoutine)
            if (index >= 0) {
                while (stack.lastIndex > index) stack.removeLastOrNull()
            } else {
                navigator.navigate(RouteRunningRoutine)
            }
        }
    }
}
