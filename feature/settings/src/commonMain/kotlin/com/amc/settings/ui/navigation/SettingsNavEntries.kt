package com.amc.settings.ui.navigation

import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import com.amc.autopilot.automation.InputAccessGate
import com.amc.autopilot.navigation.TopLevel
import com.amc.persistence.preferences.PreferencesStore
import com.amc.settings.domain.AmcAccountsViewModel
import com.amc.settings.domain.AmcMachinesViewModel
import com.amc.settings.domain.SettingsViewModel
import com.amc.settings.ui.screens.AmcAccountsScreen
import com.amc.settings.ui.screens.AmcMachinesScreen
import com.amc.settings.ui.screens.SettingsScreen
import com.amc.shared.preferences.AppPreferences
import com.amc.ui.navigation.Navigator
import com.amc.ui.navigation.RouteFlow
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable

/** The admin's AMC accounts page, opened from Settings. Owned by this feature. */
@Serializable
data object RouteAmcAccounts : RouteFlow

/** Settings opened from the phone's Account screen, where Settings isn't a tab (owner request, 4 December 2026). */
@Serializable
data object RouteSettingsPage : RouteFlow

/** The admin's AMC machines page (approve or revoke computers), opened from Settings. Owned by this feature. */
@Serializable
data object RouteAmcMachines : RouteFlow

fun EntryProviderScope<NavKey>.settingsEntryProvider(
    navigator: Navigator,
    preferencesStore: PreferencesStore<AppPreferences>,
    accessGate: InputAccessGate,
    appVersion: String,
    browserConnected: Flow<Boolean>,
    onInstallExtension: suspend () -> String?,
    displayWakeProblem: Flow<String?> = kotlinx.coroutines.flow.flowOf(null),
    extensionStatus: Flow<com.amc.shared.browser.BrowserExtensionStatus> = kotlinx.coroutines.flow.flowOf(
        com.amc.shared.browser.BrowserExtensionStatus(),
    ),
    onTestSound: suspend () -> String? = { "Sound testing isn't available." },
    amcSync: com.amc.shared.amc.AmcSync = com.amc.shared.amc.NoAmcSync,
    runLogFiles: com.amc.shared.diagnostics.RunLogFiles = com.amc.shared.diagnostics.NoRunLogFiles,
    updateCheck: com.amc.shared.update.UpdateCheck = com.amc.shared.update.NoUpdateCheck,
    /** Phone notifications for SMY progress; not available on desktop. */
    progressAlerts: com.amc.shared.notifications.ProgressAlerts = com.amc.shared.notifications.NoProgressAlerts,
    /** Phone: keeping live questions and approvals coming with the app closed. */
    backgroundMonitoring: com.amc.shared.notifications.BackgroundMonitoring =
        com.amc.shared.notifications.NoBackgroundMonitoring,
    /** Opens a link in the default browser (the one-time AMC sign-in link); false when it couldn't. */
    openBrowser: suspend (String) -> Boolean = { false },
    /** Every browser profile with Page Helper, and renaming one (Help's Browsers list). */
    browsers: Flow<List<com.amc.shared.browser.KnownBrowser>> = kotlinx.coroutines.flow.flowOf(emptyList()),
    onRenameBrowser: (id: String, name: String) -> Unit = { _, _ -> },
    /** Android: the account's cards, shown as Settings' first section. */
    account: (@androidx.compose.runtime.Composable () -> Unit)? = null,
    /** Android: switching accounts, in Settings' top bar. */
    accountActions: @androidx.compose.runtime.Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {},
) {
    entry<TopLevel.Settings> {
        val viewModel: SettingsViewModel = viewModel(
            factory = viewModelFactory {
                initializer {
                    SettingsViewModel(
                        preferencesStore, accessGate, browserConnected, onInstallExtension, displayWakeProblem,
                        extensionStatus, onTestSound, amcSync, runLogFiles, updateCheck, openBrowser,
                    )
                }
            },
        )
        SettingsScreen(
            viewModel, onBack = navigator::goBack, appVersion = appVersion,
            progressAlerts =
            progressAlerts,
            backgroundMonitoring = backgroundMonitoring,
            onOpenAccounts = {
                navigator.navigate(RouteAmcAccounts)
            }, onOpenMachines = { navigator.navigate(RouteAmcMachines) },
            account = account, topBarActions = accountActions,
        )
    }
    entry<RouteSettingsPage> {
        val viewModel: SettingsViewModel = viewModel(
            factory = viewModelFactory {
                initializer {
                    SettingsViewModel(
                        preferencesStore, accessGate, browserConnected, onInstallExtension, displayWakeProblem,
                        extensionStatus, onTestSound, amcSync, runLogFiles, updateCheck, openBrowser,
                    )
                }
            },
        )
        SettingsScreen(
            viewModel, onBack = navigator::goBack, appVersion = appVersion,
            progressAlerts =
            progressAlerts,
            backgroundMonitoring = backgroundMonitoring,
            onOpenAccounts = {
                navigator.navigate(RouteAmcAccounts)
            }, onOpenMachines = { navigator.navigate(RouteAmcMachines) },
            account = account, topBarActions = accountActions,
        )
    }
    entry<TopLevel.Sync> {
        val viewModel: SettingsViewModel = viewModel(
            factory = viewModelFactory {
                initializer {
                    SettingsViewModel(
                        preferencesStore, accessGate, browserConnected, onInstallExtension, displayWakeProblem,
                        extensionStatus, onTestSound, amcSync, runLogFiles, updateCheck, openBrowser,
                    )
                }
            },
        )
        com.amc.settings.ui.screens.AmcSyncScreen(
            viewModel,
            onBack = navigator::goBack,
            runLogFiles = runLogFiles,
            onOpenAccounts = {
                navigator.navigate(RouteAmcAccounts)
            },
            onOpenMachines = { navigator.navigate(RouteAmcMachines) },
        )
    }
    entry<TopLevel.Help> {
        com.amc.settings.ui.screens.HelpScreen(
            onBack = navigator::goBack,
            onShowExtensionFolder = onInstallExtension,
            extensionStatus = extensionStatus,
            browserConnected = browserConnected,
            browsers = browsers,
            onRenameBrowser = onRenameBrowser,
        )
    }
    entry<RouteAmcAccounts> {
        val viewModel: AmcAccountsViewModel =
            viewModel(factory = viewModelFactory { initializer { AmcAccountsViewModel(amcSync.admin) } })
        AmcAccountsScreen(viewModel, onBack = navigator::goBack)
    }
    entry<RouteAmcMachines> {
        val viewModel: AmcMachinesViewModel =
            viewModel(factory = viewModelFactory { initializer { AmcMachinesViewModel(amcSync.admin) } })
        AmcMachinesScreen(viewModel, onBack = navigator::goBack)
    }
}
