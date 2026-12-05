package com.jagdeep.autopilot
import com.jagdeep.autopilot.di.AppServices
import com.jagdeep.autopilot.platform.appVersionName

import androidx.compose.foundation.Image
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AdsClick
import androidx.compose.material.icons.filled.Home
import androidx.compose.material3.Icon
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.rememberCoroutineScope
import com.jagdeep.autopilot.presentation.shell.DesktopFrame
import com.jagdeep.autopilot.presentation.shell.DesktopShell
import com.jagdeep.autopilot.presentation.shell.DesktopToolbarHeight
import com.jagdeep.autopilot.presentation.shell.ShellModel
import com.jagdeep.autopilot.presentation.shell.ShellUiState
import com.jagdeep.ui.platform.isDesktopPlatform
import kotlinx.coroutines.launch
import androidx.navigation3.runtime.NavKey
import autopilot.shared.generated.resources.Res
import autopilot.shared.generated.resources.autopilot_logo
import com.jagdeep.autopilot.presentation.navigation.AdminOnPhoneScreen
import com.jagdeep.autopilot.presentation.navigation.AppNavHost
import com.jagdeep.autopilot.presentation.navigation.MonitorHost
import com.jagdeep.autopilot.presentation.navigation.OpenLiveWhenAsked
import com.jagdeep.autopilot.presentation.navigation.ResetOnAccountSwitch
import com.jagdeep.autopilot.presentation.navigation.androidNavigationItems
import com.jagdeep.autopilot.presentation.navigation.androidTopLevelRoutes
import com.jagdeep.autopilot.platform.routinesRunHere
import com.jagdeep.monitor.ui.MONITOR_ROUTES
import com.jagdeep.monitor.ui.monitorEntryProvider
import com.jagdeep.autopilot.presentation.navigation.rememberNavigationState
import com.jagdeep.common.config.AppConfig
import com.jagdeep.common.time.AppClock
import com.jagdeep.shared.preferences.ThemeMode
import com.jagdeep.ui.components.AdaptiveNavigationScaffold
import com.jagdeep.ui.components.LocalToastManager
import com.jagdeep.ui.components.LocalTopAppBarManager
import com.jagdeep.ui.components.ToastHost
import com.jagdeep.ui.components.TopAppBarState
import com.jagdeep.ui.components.rememberToastHostState
import com.jagdeep.ui.navigation.MainNavigationItem
import com.jagdeep.ui.navigation.Navigator
import com.jagdeep.ui.navigation.RouteTopLevel
import com.jagdeep.ui.themes.AppTheme
import com.jagdeep.ui.themes.Palette
import com.jagdeep.settings.domain.AmcGate
import com.jagdeep.settings.domain.amcGate
import com.jagdeep.settings.ui.AmcSignInScreen
import com.jagdeep.shared.notifications.NoBackgroundMonitoring
import com.jagdeep.shared.notifications.NoProgressAlerts
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import org.jetbrains.compose.resources.painterResource

/** Top-level destinations, in the order they appear in navigation. */
internal val TOP_LEVEL_ROUTES: List<NavKey> = listOf(RouteTopLevel.Home, RouteTopLevel.Activity, RouteTopLevel.Sync, RouteTopLevel.Help, RouteTopLevel.Settings)

/** Application UI shell: hands the process-scoped [AppServices] to feature entry providers. */
/**
 * Application UI shell. On desktop it uses an Android Studio-like layout: a desktop window passes
 * [toolbarStartInset] to leave room for window buttons that share the toolbar's row, [toolbarDragArea]
 * to let the toolbar move the window, and [onThemeApplied] to colour its title bar to match the theme.
 */
@Composable
fun App(
    onThemeApplied: (dark: Boolean, background: Color, content: Color) -> Unit = { _, _, _ -> },
    toolbarStartInset: Dp = 0.dp,
    toolbarDragArea: @Composable (@Composable () -> Unit) -> Unit = { it() },
    toolbarHeight: Dp = DesktopToolbarHeight,
    windowControls: @Composable () -> Unit = {},
    windowIdentity: @Composable (onHome: () -> Unit) -> Unit = {},
    toolbarBlankAreaModifier: Modifier = Modifier,
) {
    // Services outlive this composition (activity recreation must not stop a run).
    val services = remember { AppServices.get() }
    val preferencesStore = services.preferences
    val topAppBarManager = remember { MutableStateFlow(TopAppBarState()) }
    val toastHost = rememberToastHostState()
    val topAppBar by topAppBarManager.collectAsState()
    val navigationItems = remember {
        linkedMapOf<NavKey, MainNavigationItem>(
            RouteTopLevel.Home to MainNavigationItem("Home", Icons.Default.AdsClick),
            RouteTopLevel.Activity to MainNavigationItem("Activity", Icons.Default.History),
            // AMC sync and Help (owner request, 3 December 2026).
            RouteTopLevel.Sync to MainNavigationItem("AMC sync", Icons.Default.Sync),
            RouteTopLevel.Help to MainNavigationItem("Help", Icons.AutoMirrored.Filled.HelpOutline),
            RouteTopLevel.Settings to MainNavigationItem("Settings", Icons.Default.Settings),
        )
    }
    // Android phones also keep the monitor's tabs (owner decision, 1 December 2026).
    val androidPhone = routinesRunHere && !isDesktopPlatform()
    val navigationState = rememberNavigationState(RouteTopLevel.Home, if (androidPhone) TOP_LEVEL_ROUTES.toSet() + MONITOR_ROUTES else TOP_LEVEL_ROUTES.toSet())
    val navigator = remember { Navigator(navigationState) }
    // Explanations can come from the hot key, whichever tab is open.
    LaunchedEffect(services) { services.controller.messages.collect(toastHost::show) }
    LaunchedEffect(services) { services.displayWakeProblem.collect { problem -> problem?.let { toastHost.show(it) } } }
    // A course routine refused for want of its Q&A database: explain, and offer the place to download it.
    var qaDatabasesNeeded by remember { androidx.compose.runtime.mutableStateOf(false) }
    // The update window, opened from the desktop sidebar's entry or the phone's icon in Home's top bar.
    var updateOpen by remember { androidx.compose.runtime.mutableStateOf(false) }
    LaunchedEffect(services) { services.controller.qaDatabasesNeeded.collect { qaDatabasesNeeded = true } }

    // Null until the saved choice is read, so the app never flashes the wrong theme on launch.
    val appearance by remember(preferencesStore) { preferencesStore.data.map { it.themeMode to it.colorPalette } }
        .collectAsState(null)
    val (themeMode, colorPalette) = appearance ?: return
    val darkTheme = when (themeMode) {
        ThemeMode.System -> isSystemInDarkTheme()
        ThemeMode.Light -> false
        ThemeMode.Dark -> true
    }
    // Same names on both sides; feature:shared can't depend on core:ui's enum.
    val palette = Palette.valueOf(colorPalette.name)
    AppTheme(darkTheme = darkTheme, palette = palette) {
        val scheme = MaterialTheme.colorScheme
        // The desktop shell's frame colour, so a title bar joins the toolbar below it.
        SideEffect { onThemeApplied(darkTheme, scheme.surfaceContainer, scheme.onSurface) }
        Surface(Modifier.fillMaxSize()) {
            // AMC sign-in comes first (owner decision, 1 December 2026): nothing else shows until the app is signed
            // in, and signing out or AMC ending the session brings this screen back. Local data stays either way.
            val amc by services.amcSync.state.collectAsState()
            val gate = amcGate(amc)
            if (gate != AmcGate.Open) {
                val screen: @Composable () -> Unit = {
                    if (gate == AmcGate.SignIn) {
                        AmcSignInScreen(services.amcSync, AppConfig.APP_NAME, { AppLogo(56.dp) }, Modifier.fillMaxSize())
                    }
                }
                if (isDesktopPlatform()) {
                    DesktopFrame(
                        toolbarStartInset = toolbarStartInset,
                        toolbarDragArea = toolbarDragArea,
                        toolbarHeight = toolbarHeight,
                        appIcon = { AppLogo(20.dp) },
                        appName = AppConfig.APP_NAME,
                        windowControls = windowControls,
                        toolbarBlankAreaModifier = toolbarBlankAreaModifier,
                        content = screen,
                    )
                } else {
                    Box(Modifier.fillMaxSize().safeDrawingPadding()) { screen() }
                }
                return@Surface
            }
            CompositionLocalProvider(
                LocalTopAppBarManager provides topAppBarManager,
                LocalToastManager provides toastHost,
            ) {
                val account = amc.account
                val navHost: @Composable (Modifier, List<NavKey>) -> Unit = { hostModifier, tabs ->
                    AppNavHost(
                        navigationState = navigationState,
                        navigator = navigator,
                        topLevelRoutes = tabs,
                        preferencesStore = preferencesStore,
                        controller = services.controller,
                        routineRepository = services.routines,
                        browserConnected = remember(services) { services.page.state.map { it.isConnected } },
                        extensionStatus = remember(services) { services.page.state.map { it.extension } },
                        onTestSound = services::testAssessmentSound,
                        runHistory = services.runHistory,
                        liveLog = services.liveLog,
                        answerBanks = services.answerBanks,
                        amcSync = services.amcSync,
                        runLogFiles = services.runLogFiles,
                        updateCheck = services.appUpdate,
                        progressAlerts = services.progressAlerts ?: NoProgressAlerts,
                        backgroundMonitoring = services.liveAlerts ?: NoBackgroundMonitoring,
                        browserDirectory = services.browserDirectory,
                        displayWakeProblem = services.displayWakeProblem,
                        accessGate = services.automation.access,
                        appVersion = appVersionName,
                        now = AppClock::nowMillis,
                        newId = AppServices::newId,
                        appIcon = { if (isDesktopPlatform()) Icon(Icons.Default.Home, "Home", Modifier.size(20.dp)) else AppLogo() },
                        modifier = hostModifier,
                        extraEntries = {
                            if (androidPhone) monitorEntryProvider(navigator, services.amcSync, account?.id.orEmpty(), routinesHere = true, live = services.liveMonitor, background = services.liveAlerts ?: NoBackgroundMonitoring,
                                onOpenSettings = { navigator.navigate(com.jagdeep.settings.ui.navigation.RouteSettingsPage) })
                        },
                        // Settings is Android's last tab, with the account inside and switching in its top bar (owner
                        // request, 5 December 2026).
                        settingsAccount = if (androidPhone) ({ com.jagdeep.monitor.ui.AccountSettingsRows(services.amcSync, routinesHere = true) }) else null,
                        settingsAccountActions = { if (androidPhone) com.jagdeep.monitor.ui.SwitchAccountAction(services.amcSync) },
                        homeTopBarActions = { if (!isDesktopPlatform()) com.jagdeep.autopilot.presentation.update.UpdateTopBarButton(services.appUpdate) { updateOpen = true } },
                    )
                }
                if (!isDesktopPlatform()) {
                    // Phones monitor SMY progress and review (owner decision, 1 December 2026); Android also runs
                    // routines. The admin uses the AMC website.
                    // No permission is asked at start (owner decision, 5 December 2026): notifications are allowed from
                    // Settings, and a routine asks only for what it needs when it is started.
                    if (account?.isAdmin == true) {
                        AdminOnPhoneScreen(services.amcSync, Modifier.safeDrawingPadding())
                    } else if (androidPhone) {
                        val canReview = account?.canReviewQa == true
                        val tabs = androidTopLevelRoutes(canReview)
                        ResetOnAccountSwitch(navigationState, navigator, account?.id.orEmpty(), canReview)
                        // A saved place in a tab that is gone (the old Activity or Account) goes Home.
                        LaunchedEffect(tabs, navigationState.topLevelRoute) {
                            if (navigationState.topLevelRoute !in tabs) navigator.navigate(RouteTopLevel.Home)
                        }
                        // A tap on a question's notification opens the live assessments, over SMY progress.
                        if (services.liveMonitor != null) OpenLiveWhenAsked(navigationState, navigator)
                        AdaptiveNavigationScaffold(
                            selectedRoute = navigationState.topLevelRoute,
                            navigationItems = androidNavigationItems(canReview),
                            onNavigate = navigator::navigate,
                            topBar = { topAppBar.content() },
                        ) { padding -> navHost(Modifier.fillMaxSize().padding(padding), tabs) }
                    } else {
                        MonitorHost(services.amcSync, canReview = account?.canReviewQa == true, account = account?.id.orEmpty(), topBar = { topAppBar.content() }, alerts = services.progressAlerts ?: NoProgressAlerts, live = services.liveMonitor, background = services.liveAlerts ?: NoBackgroundMonitoring)
                    }
                } else {
                    val shellModel = remember(services) { ShellModel(services.controller, services.routines) }
                    val shellState by shellModel.state.collectAsState(ShellUiState())
                    DesktopShell(
                        state = shellState,
                        selectedRoute = navigationState.topLevelRoute,
                        // Help and Settings sit at the foot of the strip, as in Android Studio.
                        navigationItems = navigationItems.filterKeys { it != RouteTopLevel.Settings && it != RouteTopLevel.Help },
                        footerItems = navigationItems.filterKeys { it == RouteTopLevel.Help || it == RouteTopLevel.Settings },
                        updateItem = com.jagdeep.autopilot.presentation.update.updateSidebarItem(services.appUpdate),
                        onUpdate = { updateOpen = true },
                        onNavigate = navigator::navigate,
                        now = AppClock::nowMillis,
                        appVersion = appVersionName,
                        toolbarStartInset = toolbarStartInset,
                        toolbarDragArea = toolbarDragArea,
                        toolbarHeight = toolbarHeight,
                        topBar = { topAppBar.content() },
                        appIcon = { AppLogo(24.dp) },
                        appName = AppConfig.APP_NAME,
                        windowControls = windowControls,
                        windowIdentity = { windowIdentity { navigator.navigate(RouteTopLevel.Home) } },
                        toolbarBlankAreaModifier = toolbarBlankAreaModifier,
                    ) { navHost(Modifier.fillMaxSize(), TOP_LEVEL_ROUTES) }
                }
                ToastHost(toastHost)
                if (updateOpen) com.jagdeep.autopilot.presentation.update.UpdateWindow(services.appUpdate, isDesktopPlatform()) { updateOpen = false }
                if (qaDatabasesNeeded) QaDatabasesNeededDialog(
                    onOpenSettings = { qaDatabasesNeeded = false; navigator.navigate(RouteTopLevel.Sync) },
                    onDismiss = { qaDatabasesNeeded = false },
                )
            }
        }
    }
}

/** The app mark for the start screen's navigation slot; the title names the app for screen readers. */
@Composable
private fun AppLogo(size: Dp = 28.dp) {
    Image(painterResource(Res.drawable.autopilot_logo), contentDescription = null, modifier = Modifier.size(size))
}

/** Why a course routine didn't start, with the way to the AMC sync section, where the download is. */
@Composable
private fun QaDatabasesNeededDialog(onOpenSettings: () -> Unit, onDismiss: () -> Unit) {
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { androidx.compose.material3.Text("Q&A databases needed") },
        text = { androidx.compose.material3.Text(com.jagdeep.shared.answers.QA_DATABASES_NEEDED) },
        confirmButton = { androidx.compose.material3.Button(onClick = onOpenSettings) { androidx.compose.material3.Text("Open AMC sync") } },
        dismissButton = { androidx.compose.material3.TextButton(onClick = onDismiss) { androidx.compose.material3.Text("Not now") } },
    )
}
