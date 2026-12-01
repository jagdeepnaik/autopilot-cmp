package com.jagdeep.autopilot.presentation.navigation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.FactCheck
import androidx.compose.material.icons.outlined.School
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.ui.NavDisplay
import com.jagdeep.monitor.ui.MONITOR_ROUTES
import com.jagdeep.monitor.ui.RouteMonitor
import com.jagdeep.monitor.ui.monitorEntryProvider
import com.jagdeep.monitor.ui.monitorTopLevelRoutes
import com.jagdeep.shared.cosmos.CosmosSync
import com.jagdeep.ui.components.AdaptiveNavigationScaffold
import com.jagdeep.ui.navigation.MainNavigationItem
import com.jagdeep.ui.navigation.Navigator
import com.jagdeep.ui.navigation.TopLevelPager
import kotlinx.coroutines.launch

/**
 * AutoPilot on Android and iOS (owner decision, 1 December 2026): a monitor over AutoPilot's namespace on Cosmos.
 * SMY progress for every AutoPilot account, Review for reviewers, and the account. Routines run only on desktop.
 * [topBar] is the bar the current screen set.
 */
@Composable
fun MonitorHost(cosmos: CosmosSync, canReview: Boolean, topBar: @Composable () -> Unit, modifier: Modifier = Modifier) {
    val navigationState = rememberNavigationState(RouteMonitor.Progress, MONITOR_ROUTES)
    val navigator = remember(navigationState) { Navigator(navigationState) }
    val tabs = monitorTopLevelRoutes(canReview)
    // A reviewer whose permission was removed leaves Review.
    LaunchedEffect(canReview) {
        if (!canReview && navigationState.topLevelRoute == RouteMonitor.Review) navigator.navigate(RouteMonitor.Progress)
    }
    val items = remember(canReview) {
        linkedMapOf<NavKey, MainNavigationItem>().apply {
            put(RouteMonitor.Progress, MainNavigationItem("Progress", Icons.Outlined.School))
            if (canReview) put(RouteMonitor.Review, MainNavigationItem("Review", Icons.Outlined.FactCheck))
            put(RouteMonitor.Account, MainNavigationItem("Account", Icons.Outlined.AccountCircle))
        }
    }
    val stacks = navigationState.rememberDecoratedStacks(entryProvider { monitorEntryProvider(navigator, cosmos) })
    AdaptiveNavigationScaffold(
        selectedRoute = navigationState.topLevelRoute,
        navigationItems = items,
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

/** The admin signed in on a phone: AutoPilot's phone app is for AutoPilot users and reviewers only. */
@Composable
fun AdminOnPhoneScreen(cosmos: CosmosSync, modifier: Modifier = Modifier) {
    val scope = rememberCoroutineScope()
    Column(
        modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Use the Cosmos app", style = MaterialTheme.typography.headlineSmall)
        Text(
            "AutoPilot on a phone is for AutoPilot users and reviewers. The admin manages everything, SMY progress " +
                "and review included, in the Cosmos app or on the Cosmos website.",
            textAlign = TextAlign.Center,
        )
        Button(onClick = { scope.launch { cosmos.signOut() } }) { Text("Sign out") }
    }
}
