package com.amc.activity.ui.navigation

import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import com.amc.activity.domain.ActivityViewModel
import com.amc.activity.ui.screens.ActivityScreen
import com.amc.autopilot.navigation.TopLevel
import com.amc.shared.history.RunHistoryStore
import com.amc.shared.live.LiveLog
import com.amc.ui.navigation.Navigator
import kotlinx.coroutines.flow.Flow

fun EntryProviderScope<NavKey>.activityEntryProvider(
    navigator: Navigator,
    history: RunHistoryStore,
    now: () -> Long,
    live: LiveLog,
    developerMode: Flow<Boolean>,
) {
    entry<TopLevel.Activity> {
        val viewModel: ActivityViewModel = viewModel(
            factory = viewModelFactory {
                initializer { ActivityViewModel(history, now, live, developerMode) }
            },
        )
        ActivityScreen(viewModel, onBack = navigator::goBack)
    }
}
