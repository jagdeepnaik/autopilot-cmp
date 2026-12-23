package com.amc.shell

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailDefaults
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.navigation3.runtime.NavKey
import com.amc.ui.components.AppBarBottom
import com.amc.ui.components.LocalTabletBarScroll
import com.amc.ui.layout.LayoutClass
import com.amc.ui.layout.layoutClass
import com.amc.ui.navigation.MainNavigationItem

/**
 * The frame of a signed-in phone or tablet, chosen by [layoutClass]: phones have the bottom bar; tablets and foldables
 * have the navigation rail at the start, with names, and no bottom bar, and the page's lists collapse the top bar. Both
 * take [items] in order and mark [selectedRoute]; a route with no item marks nothing. It is one scaffold, so [content]
 * keeps its state when a foldable opens or closes. A desktop app draws its own window frame and does not use this.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
public fun SignedInFrame(
    selectedRoute: NavKey,
    items: Map<NavKey, MainNavigationItem>,
    onNavigate: (NavKey) -> Unit,
    topBar: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable (PaddingValues) -> Unit,
) {
    val tablet = layoutClass() == LayoutClass.Tablet
    val barScroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    CompositionLocalProvider(LocalTabletBarScroll provides barScroll.takeIf { tablet }) {
        Row(modifier.fillMaxSize()) {
            if (tablet) {
                TabletRail(selectedRoute, items, onNavigate)
                VerticalDivider()
            }
            Scaffold(
                // The rail already keeps clear of the system bars at the start.
                modifier = Modifier.weight(1f).then(
                    if (tablet) {
                        Modifier
                            .consumeWindowInsets(NavigationRailDefaults.windowInsets.only(WindowInsetsSides.Start))
                            .nestedScroll(barScroll.nestedScrollConnection)
                    } else {
                        Modifier
                    },
                ),
                topBar = topBar,
                bottomBar = { if (!tablet) AppBarBottom(selectedRoute, items, onNavigate) },
                content = content,
            )
        }
    }
}

/** The tablets' navigation rail. */
@Composable
private fun TabletRail(selectedRoute: NavKey, items: Map<NavKey, MainNavigationItem>, onNavigate: (NavKey) -> Unit) {
    NavigationRail {
        items.forEach { (route, item) ->
            NavigationRailItem(
                selected = route == selectedRoute,
                onClick = { onNavigate(route) },
                icon = { Icon(item.icon, contentDescription = null) },
                label = { Text(item.title) },
            )
        }
    }
}
