package com.amc.ui.navigation

import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.navigation3.runtime.NavKey
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import com.amc.ui.components.LocalTopAppBarManager
import com.amc.ui.components.TopAppBarState
import com.amc.ui.layout.LayoutClass
import com.amc.ui.layout.LocalLayoutClass
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * The top-level routes as horizontal pages (phones; a tablet does not swipe). Swiping drags the neighbouring route in with
 * the finger and settles on it; tapping a navigation item or going back jumps the pager there instead.
 *
 * Swiping is only enabled on phones, and there only while the current route is at the root of its stack, so a swipe never
 * leaves a flow (for example a send or pairing screen) half-way. Back at the root of a route other
 * than [NavigationState.startRoute] returns to the start route, as it does without the pager.
 *
 * [page] renders one route's own back stack. Pages beside the current one are composed while
 * swiping (and prefetched), so only the current route's page can set the top app bar; the others
 * write to a detached one.
 */
@Composable
fun TopLevelPager(
    navigationState: NavigationState,
    navigator: Navigator,
    routes: List<NavKey>,
    modifier: Modifier = Modifier,
    page: @Composable (route: NavKey) -> Unit,
) {
    val currentIndex = routes.indexOf(navigationState.topLevelRoute).coerceAtLeast(0)
    val pagerState = rememberPagerState(initialPage = currentIndex) { routes.size }
    val atRoot = navigationState.backStacks[navigationState.topLevelRoute]?.size == 1
    var scrollingTo by remember { mutableStateOf<Int?>(null) }
    val currentRoute by rememberUpdatedState(navigationState.topLevelRoute)
    val topAppBar = LocalTopAppBarManager.current
    val detachedTopAppBar = remember { MutableStateFlow(TopAppBarState()) }

    // Navigation from elsewhere (navigation items, back) moves the pager. It jumps rather than slides: sliding
    // composed every page on the way, each loading its data, and the frames that took held back the navigation
    // item's highlight until the data had loaded (owner report, 2 December 2026).
    LaunchedEffect(currentIndex) {
        if (pagerState.currentPage == currentIndex && !pagerState.isScrollInProgress) return@LaunchedEffect
        scrollingTo = currentIndex
        try {
            pagerState.scrollToPage(currentIndex)
        } finally {
            scrollingTo = null
        }
    }
    // A swipe that settles on another page navigates there.
    LaunchedEffect(pagerState, routes) {
        snapshotFlow { pagerState.settledPage }.collect { settled ->
            swipeTarget(settled, routes, currentRoute, scrollingTo)?.let(navigator::navigate)
        }
    }

    NavigationBackHandler(
        state = rememberNavigationEventState(NavigationEventInfo.None),
        isBackEnabled = atRoot && navigationState.topLevelRoute != navigationState.startRoute,
        onBackCompleted = navigator::goBack,
    )

    HorizontalPager(
        state = pagerState,
        modifier = modifier,
        // Tablets move between the pages with the rail, not by swiping.
        userScrollEnabled = atRoot && LocalLayoutClass.current != LayoutClass.Tablet,
        // Each page is keyed by its route, not its place: when a tab comes or goes (Review, as accounts switch) a
        // route moves to another index, and keyed by index it was composed twice for a frame, which crashed the app
        // ("Key Account was used multiple times", owner report, 4 December 2026). A string, so Android can save it.
        key = { index ->
            routes.getOrNull(index)?.let { route -> route::class.qualifiedName ?: route.toString() }
                ?: "page-$index"
        },
    ) { index ->
        val route = routes[index]
        CompositionLocalProvider(
            LocalTopAppBarManager provides if (route == navigationState.topLevelRoute) topAppBar else detachedTopAppBar,
        ) {
            page(route)
        }
    }
}

/**
 * The route to navigate to when the pager settles on [settledPage], or null when it is already
 * the current route or the pager is still scrolling to a route chosen elsewhere.
 */
internal fun swipeTarget(settledPage: Int, routes: List<NavKey>, currentRoute: NavKey, scrollingTo: Int?): NavKey? {
    if (scrollingTo != null) return null
    return routes.getOrNull(settledPage)?.takeIf { it != currentRoute }
}
