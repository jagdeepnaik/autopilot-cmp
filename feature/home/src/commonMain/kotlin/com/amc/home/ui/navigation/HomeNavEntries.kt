package com.amc.home.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import com.amc.autopilot.navigation.TopLevel
import com.amc.home.domain.ClickController
import com.amc.home.domain.HomeViewModel
import com.amc.home.domain.RoutineEditorViewModel
import com.amc.home.domain.RoutineKind
import com.amc.home.domain.RoutineRepository
import com.amc.home.ui.screens.HomeScreen
import com.amc.home.ui.screens.RoutineEditorScreen
import com.amc.ui.navigation.Navigator
import com.amc.ui.navigation.RouteFlow
import kotlinx.serialization.Serializable

/** Create or edit a routine; holds only its opaque id, or the kind of a new one. Owned by this feature. */
@Serializable
data class RouteRoutineEditor(val routineId: String? = null, val kind: String? = null) : RouteFlow

@Serializable
data object RouteRunningRoutine : RouteFlow

fun EntryProviderScope<NavKey>.homeEntryProvider(
    navigator: Navigator,
    controller: ClickController,
    repository: RoutineRepository,
    newRoutineId: () -> String,
    appIcon: @Composable () -> Unit,
    answerBanks: com.amc.shared.answers.AnswerBankFiles = com.amc.shared.answers.NoAnswerBankFiles,
    homeTopBarActions: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {},
) {
    entry<TopLevel.Home> {
        val viewModel: HomeViewModel = viewModel(
            factory = viewModelFactory {
                initializer { HomeViewModel(controller, repository, newRoutineId) }
            },
        )
        HomeScreen(
            viewModel,
            appIcon = appIcon,
            onNewRoutine = { kind -> navigator.navigate(RouteRoutineEditor(kind = kind.name)) },
            onEditRoutine = { navigator.navigate(RouteRoutineEditor(it.id)) },
            onOpenRunning = { navigator.navigate(RouteRunningRoutine) },
            topBarActions = homeTopBarActions,
        )
    }
    entry<RouteRunningRoutine> {
        val viewModel: HomeViewModel = viewModel(
            factory = viewModelFactory {
                initializer { HomeViewModel(controller, repository, newRoutineId) }
            },
        )
        com.amc.home.ui.screens.RunningRoutineScreen(viewModel, onBack = navigator::goBack)
    }
    entry<RouteRoutineEditor> { route ->
        val viewModel: RoutineEditorViewModel = viewModel(
            factory = viewModelFactory {
                val kind = RoutineKind.entries.firstOrNull { it.name == route.kind } ?: RoutineKind.Click
                initializer {
                    RoutineEditorViewModel(route.routineId, controller, repository, newRoutineId, kind, answerBanks)
                }
            },
        )
        val state by viewModel.state.collectAsState()
        LaunchedEffect(state.isSaved) { if (state.isSaved) navigator.goBack() }
        RoutineEditorScreen(viewModel, onBack = navigator::goBack)
    }
}
