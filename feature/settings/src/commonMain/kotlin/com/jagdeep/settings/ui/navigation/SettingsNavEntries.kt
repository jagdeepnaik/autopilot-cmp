package com.jagdeep.settings.ui.navigation

import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import com.jagdeep.automation.InputAccessGate
import com.jagdeep.persistence.preferences.PreferencesStore
import com.jagdeep.settings.domain.AmcAccountsViewModel
import com.jagdeep.settings.domain.AmcMachinesViewModel
import com.jagdeep.settings.domain.SettingsViewModel
import com.jagdeep.settings.ui.screens.AmcAccountsScreen
import com.jagdeep.settings.ui.screens.AmcMachinesScreen
import com.jagdeep.settings.ui.screens.SettingsScreen
import com.jagdeep.shared.preferences.AppPreferences
import com.jagdeep.ui.navigation.Navigator
import com.jagdeep.ui.navigation.RouteFlow
import com.jagdeep.ui.navigation.RouteTopLevel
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
    extensionStatus: Flow<com.jagdeep.shared.browser.BrowserExtensionStatus> = kotlinx.coroutines.flow.flowOf(com.jagdeep.shared.browser.BrowserExtensionStatus()),
    onTestSound: suspend () -> String? = { "Sound testing isn't available." },
    amcSync: com.jagdeep.shared.amc.AmcSync = com.jagdeep.shared.amc.NoAmcSync,
    runLogFiles: com.jagdeep.shared.diagnostics.RunLogFiles = com.jagdeep.shared.diagnostics.NoRunLogFiles,
    updateCheck: com.jagdeep.shared.update.UpdateCheck = com.jagdeep.shared.update.NoUpdateCheck,
    /** Phone notifications for SMY progress; not available on desktop. */
    progressAlerts: com.jagdeep.shared.notifications.ProgressAlerts = com.jagdeep.shared.notifications.NoProgressAlerts,
    /** Phone: keeping live questions and approvals coming with the app closed. */
    backgroundMonitoring: com.jagdeep.shared.notifications.BackgroundMonitoring = com.jagdeep.shared.notifications.NoBackgroundMonitoring,
    /** Opens a link in the default browser (the one-time AMC sign-in link); false when it couldn't. */
    openBrowser: suspend (String) -> Boolean = { false },
    /** Every browser profile with Page Helper, and renaming one (Help's Browsers list). */
    browsers: Flow<List<com.jagdeep.shared.browser.KnownBrowser>> = kotlinx.coroutines.flow.flowOf(emptyList()),
    onRenameBrowser: (id: String, name: String) -> Unit = { _, _ -> },
    /** Android: the account's cards, shown as Settings' first section. */
    account: (@androidx.compose.runtime.Composable () -> Unit)? = null,
    /** Android: switching accounts, in Settings' top bar. */
    accountActions: @androidx.compose.runtime.Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {},
) {
    entry<RouteTopLevel.Settings> {
        val viewModel: SettingsViewModel = viewModel(factory = viewModelFactory {
            initializer { SettingsViewModel(preferencesStore, accessGate, browserConnected, onInstallExtension, displayWakeProblem, extensionStatus, onTestSound, amcSync, runLogFiles, updateCheck, openBrowser) }
        })
        SettingsScreen(viewModel, onBack = navigator::goBack, appVersion = appVersion, progressAlerts = progressAlerts, backgroundMonitoring = backgroundMonitoring,
            onOpenAccounts = { navigator.navigate(RouteAmcAccounts) }, onOpenMachines = { navigator.navigate(RouteAmcMachines) },
            account = account, topBarActions = accountActions)
    }
    entry<RouteSettingsPage> {
        val viewModel: SettingsViewModel = viewModel(factory = viewModelFactory {
            initializer { SettingsViewModel(preferencesStore, accessGate, browserConnected, onInstallExtension, displayWakeProblem, extensionStatus, onTestSound, amcSync, runLogFiles, updateCheck, openBrowser) }
        })
        SettingsScreen(viewModel, onBack = navigator::goBack, appVersion = appVersion, progressAlerts = progressAlerts, backgroundMonitoring = backgroundMonitoring,
            onOpenAccounts = { navigator.navigate(RouteAmcAccounts) }, onOpenMachines = { navigator.navigate(RouteAmcMachines) },
            account = account, topBarActions = accountActions)
    }
    entry<RouteTopLevel.Sync> {
        val viewModel: SettingsViewModel = viewModel(factory = viewModelFactory {
            initializer { SettingsViewModel(preferencesStore, accessGate, browserConnected, onInstallExtension, displayWakeProblem, extensionStatus, onTestSound, amcSync, runLogFiles, updateCheck, openBrowser) }
        })
        com.jagdeep.settings.ui.screens.AmcSyncScreen(viewModel, onBack = navigator::goBack, runLogFiles = runLogFiles,
            onOpenAccounts = { navigator.navigate(RouteAmcAccounts) }, onOpenMachines = { navigator.navigate(RouteAmcMachines) })
    }
    entry<RouteTopLevel.Help> {
        com.jagdeep.settings.ui.screens.HelpScreen(onBack = navigator::goBack, onShowExtensionFolder = onInstallExtension,
            extensionStatus = extensionStatus, browserConnected = browserConnected, browsers = browsers, onRenameBrowser = onRenameBrowser)
    }
    entry<RouteAmcAccounts> {
        val viewModel: AmcAccountsViewModel = viewModel(factory = viewModelFactory { initializer { AmcAccountsViewModel(amcSync.admin) } })
        AmcAccountsScreen(viewModel, onBack = navigator::goBack)
    }
    entry<RouteAmcMachines> {
        val viewModel: AmcMachinesViewModel = viewModel(factory = viewModelFactory { initializer { AmcMachinesViewModel(amcSync.admin) } })
        AmcMachinesScreen(viewModel, onBack = navigator::goBack)
    }
}
