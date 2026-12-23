package com.amc.autopilot.presentation.navigation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AdsClick
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.FactCheck
import androidx.compose.material.icons.outlined.MonitorHeart
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.ui.NavDisplay
import com.amc.autopilot.navigation.TopLevel
import com.amc.autopilot.platform.openLiveRequests
import com.amc.monitor.live.domain.LiveMonitor
import com.amc.monitor.ui.MONITOR_ROUTES
import com.amc.monitor.ui.RouteMonitor
import com.amc.monitor.ui.monitorEntryProvider
import com.amc.monitor.ui.monitorTopLevelRoutes
import com.amc.shared.amc.AmcSync
import com.amc.shared.notifications.BackgroundMonitoring
import com.amc.shared.notifications.NoBackgroundMonitoring
import com.amc.shared.notifications.NoProgressAlerts
import com.amc.shared.notifications.ProgressAlerts
import com.amc.shell.SignedInFrame
import com.amc.ui.navigation.MainNavigationItem
import com.amc.ui.navigation.NavigationState
import com.amc.ui.navigation.Navigator
import com.amc.ui.navigation.TopLevelPager
import kotlinx.coroutines.launch

/**
 * AutoPilot on iPhone (owner decision, 1 December 2026): a monitor over AutoPilot's namespace on AMC. SMY progress
 * for every AutoPilot account, Review for reviewers, and the account. Routines run on desktop and Android (whose tabs
 * are in App). [account] is the signed-in account's id; [topBar] is the bar the current screen set.
 */
@Composable
fun MonitorHost(
    amc: AmcSync,
    canReview: Boolean,
    account: String,
    topBar: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    alerts: ProgressAlerts = NoProgressAlerts,
    live: LiveMonitor? = null,
    background: BackgroundMonitoring = NoBackgroundMonitoring,
) {
    val navigationState = rememberNavigationState(RouteMonitor.Progress, MONITOR_ROUTES)
    val navigator = remember(navigationState) { Navigator(navigationState) }
    val tabs = monitorTopLevelRoutes(canReview)
    ResetOnAccountSwitch(navigationState, navigator, account, canReview)
    val items = remember(canReview) {
        linkedMapOf<NavKey, MainNavigationItem>().apply {
            put(RouteMonitor.Progress, MainNavigationItem("Progress", Icons.Outlined.School))
            if (canReview) put(RouteMonitor.Review, MainNavigationItem("Review", Icons.Outlined.FactCheck))
            put(RouteMonitor.Activity, MainNavigationItem("Live", Icons.Outlined.MonitorHeart))
            put(RouteMonitor.Account, MainNavigationItem("Account", Icons.Outlined.AccountCircle))
        }
    }
    val stacks = navigationState.rememberDecoratedStacks(
        entryProvider {
            monitorEntryProvider(navigator, amc, account, alerts = alerts, live = live, background = background)
        },
    )
    if (live != null) OpenLiveWhenAsked(navigationState, navigator)
    SignedInFrame(
        selectedRoute = navigationState.topLevelRoute,
        items = items,
        onNavigate = navigator::navigate,
        topBar = topBar,
    ) { padding ->
        TopLevelPager(navigationState, navigator, tabs, modifier.fillMaxSize().padding(padding)) { route ->
            NavDisplay(
                transitionSpec = { slideForwardTransition() },
                popTransitionSpec = { slideBackTransition() },
                onBack = navigator::goBack,
                entries = stacks.getValue(route),
            )
        }
    }
}

/**
 * Android's tabs (owner requests, 4 and 5 December 2026): Home (the routines), Progress, Review for reviewers, Live, and
 * Settings last, with the account inside it and switching accounts in its top bar.
 */
fun androidTopLevelRoutes(canReview: Boolean): List<NavKey> =
    listOf(TopLevel.Home) + monitorTopLevelRoutes(canReview).filter { it != RouteMonitor.Account } + TopLevel.Settings

fun androidNavigationItems(canReview: Boolean): Map<NavKey, MainNavigationItem> =
    linkedMapOf<NavKey, MainNavigationItem>().apply {
        put(TopLevel.Home, MainNavigationItem("Home", Icons.Default.AdsClick))
        put(RouteMonitor.Progress, MainNavigationItem("Progress", Icons.Outlined.School))
        if (canReview) put(RouteMonitor.Review, MainNavigationItem("Review", Icons.Outlined.FactCheck))
        put(RouteMonitor.Activity, MainNavigationItem("Live", Icons.Outlined.MonitorHeart))
        put(TopLevel.Settings, MainNavigationItem("Settings", Icons.Outlined.Settings))
    }

/**
 * Switching accounts (or losing the reviewer permission) starts the monitor's tabs afresh, so nothing the previous
 * account opened stays on screen, and leaves Review when it isn't allowed.
 */
@Composable
fun ResetOnAccountSwitch(navigationState: NavigationState, navigator: Navigator, account: String, canReview: Boolean) {
    var shown by rememberSaveable { mutableStateOf(account) }
    LaunchedEffect(account) {
        if (account != shown) {
            MONITOR_ROUTES.forEach { route ->
                navigationState.backStacks[route]?.let { stack ->
                    while (stack.size >
                        1
                    ) {
                        stack.removeAt(stack.lastIndex)
                    }
                }
            }
            shown = account
        }
    }
    LaunchedEffect(canReview) {
        if (!canReview &&
            navigationState.topLevelRoute == RouteMonitor.Review
        ) {
            navigator.navigate(RouteMonitor.Progress)
        }
    }
}

/** A tap on a question's notification opens the live assessments, over SMY progress; once for each tap. */
@Composable
internal fun OpenLiveWhenAsked(navigationState: NavigationState, navigator: Navigator) {
    val asked by remember { openLiveRequests() }.collectAsState()
    var opened by rememberSaveable { mutableStateOf(0L) }
    LaunchedEffect(asked) {
        if (asked != opened) {
            opened = asked
            navigator.navigate(RouteMonitor.Progress)
            if (navigationState.backStacks[RouteMonitor.Progress]?.lastOrNull() !=
                RouteMonitor.Live
            ) {
                navigator.navigate(RouteMonitor.Live)
            }
        }
    }
}

/** The admin signed in on a phone: AutoPilot's phone app is for AutoPilot users and reviewers only. */
@Composable
fun AdminOnPhoneScreen(amc: AmcSync, modifier: Modifier = Modifier) {
    val scope = rememberCoroutineScope()
    Column(
        modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Use the AMC website", style = MaterialTheme.typography.headlineSmall)
        Text(
            "AutoPilot on a phone is for AutoPilot users and reviewers. The admin manages everything, SMY progress " +
                "and review included, on the AMC website.",
            textAlign = TextAlign.Center,
        )
        Button(onClick = { scope.launch { amc.signOut() } }) { Text("Sign out") }
    }
}
