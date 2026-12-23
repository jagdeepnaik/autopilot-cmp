package com.amc.autopilot.presentation.navigation

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.ui.NavDisplay
import com.amc.activity.ui.navigation.activityEntryProvider
import com.amc.autopilot.automation.InputAccessGate
import com.amc.autopilot.platform.installBrowserExtension
import com.amc.home.domain.ClickController
import com.amc.home.domain.RoutineRepository
import com.amc.home.ui.navigation.homeEntryProvider
import com.amc.persistence.preferences.PreferencesStore
import com.amc.settings.ui.navigation.settingsEntryProvider
import com.amc.shared.history.RunHistoryStore
import com.amc.shared.live.LiveLog
import com.amc.shared.preferences.AppPreferences
import com.amc.ui.navigation.NavigationState
import com.amc.ui.navigation.Navigator
import com.amc.ui.navigation.TopLevelPager
import com.amc.ui.platform.isDesktopPlatform
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

@Composable
fun AppNavHost(
    navigationState: NavigationState,
    navigator: Navigator,
    topLevelRoutes: List<NavKey>,
    preferencesStore: PreferencesStore<AppPreferences>,
    controller: ClickController,
    routineRepository: RoutineRepository,
    browserConnected: Flow<Boolean>,
    runHistory: RunHistoryStore,
    liveLog: LiveLog,
    accessGate: InputAccessGate,
    appVersion: String,
    now: () -> Long,
    newId: () -> String,
    appIcon: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    displayWakeProblem: Flow<String?> = kotlinx.coroutines.flow.flowOf(null),
    answerBanks: com.amc.shared.answers.AnswerBankFiles = com.amc.shared.answers.NoAnswerBankFiles,
    extensionStatus: Flow<com.amc.shared.browser.BrowserExtensionStatus> = kotlinx.coroutines.flow.flowOf(
        com.amc.shared.browser.BrowserExtensionStatus(),
    ),
    onTestSound: suspend () -> String? = { "Sound testing isn't available." },
    amcSync: com.amc.shared.amc.AmcSync = com.amc.shared.amc.NoAmcSync,
    runLogFiles: com.amc.shared.diagnostics.RunLogFiles = com.amc.shared.diagnostics.NoRunLogFiles,
    updateCheck: com.amc.shared.update.UpdateCheck = com.amc.shared.update.NoUpdateCheck,
    progressAlerts: com.amc.shared.notifications.ProgressAlerts = com.amc.shared.notifications.NoProgressAlerts,
    backgroundMonitoring: com.amc.shared.notifications.BackgroundMonitoring =
        com.amc.shared.notifications.NoBackgroundMonitoring,
    /** Every browser profile with Page Helper, for Help's Browsers list. */
    browserDirectory: com.amc.home.domain.BrowserDirectory? = null,
    /** More destinations beside the routines' own (Android adds the phone monitor's). */
    extraEntries: androidx.navigation3.runtime.EntryProviderScope<NavKey>.() -> Unit = {},
    /** Android: the account's cards in Settings, and switching accounts in its top bar. */
    settingsAccount: (@Composable () -> Unit)? = null,
    settingsAccountActions: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {},
    /** Extra buttons in Home's top bar (the phone's update icon). */
    homeTopBarActions: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {},
) {
    androidx.compose.runtime.LaunchedEffect(controller, navigator) {
        observeRunningNavigation(
            kotlinx.coroutines.flow.combine(controller.state, controller.page.state) { run, page ->
                run != com.amc.home.domain.RunState.Idle || page.activity != null
            },
            navigator,
        )
    }
    val stacks = navigationState.rememberDecoratedStacks(
        entryProvider {
            homeEntryProvider(
                navigator,
                controller,
                routineRepository,
                newId,
                appIcon,
                answerBanks = answerBanks,
                homeTopBarActions = homeTopBarActions,
            )
            activityEntryProvider(
                navigator,
                runHistory,
                now,
                liveLog,
                developerMode = preferencesStore.data.map {
                    it.developerMode
                },
            )
            settingsEntryProvider(
                navigator, preferencesStore, accessGate, appVersion, browserConnected,
                onInstallExtension =
                ::installBrowserExtension,
                displayWakeProblem = displayWakeProblem, extensionStatus = extensionStatus,
                onTestSound =
                onTestSound,
                amcSync = amcSync, runLogFiles = runLogFiles, updateCheck = updateCheck,
                progressAlerts =
                progressAlerts,
                backgroundMonitoring = backgroundMonitoring, openBrowser = { url ->
                    com.amc.autopilot.platform.openInBrowser(url)
                },
                browsers = browserDirectory?.browsers ?: kotlinx.coroutines.flow.flowOf(emptyList()),
                onRenameBrowser = { id, name -> browserDirectory?.rename(id, name) },
                account = settingsAccount, accountActions = settingsAccountActions,
            )
            extraEntries()
        },
    )
    if (isDesktopPlatform()) {
        // Desktop navigates with the sidebar.
        NavDisplay(
            modifier = modifier,
            transitionSpec = { topLevelFadeTransition(topLevelRoutes) },
            popTransitionSpec = { topLevelFadeTransition(topLevelRoutes) },
            onBack = navigator::goBack,
            entries = navigationState.entriesInUse(stacks),
        )
    } else {
        // Phones: each top-level route is a page that swipes in with the finger.
        TopLevelPager(navigationState, navigator, topLevelRoutes, modifier) { route ->
            NavDisplay(
                transitionSpec = { slideForwardTransition() },
                popTransitionSpec = { slideBackTransition() },
                onBack = navigator::goBack,
                entries = stacks.getValue(route),
            )
        }
    }
}
