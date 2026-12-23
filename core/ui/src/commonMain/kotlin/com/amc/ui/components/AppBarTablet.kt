package com.amc.ui.components

import androidx.compose.foundation.layout.RowScope
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MediumTopAppBar
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.text.style.TextOverflow

// The tablets' top bar and the scroll that collapses it. The tablet frame (core:shell) makes one scroll behaviour, lets
// the page's lists drive it and provides it here; [AppBarTop] uses this bar on tablets only.

/** The tablet frame's scroll behaviour for its top bar; null outside that frame, where the bar stays expanded. */
@OptIn(ExperimentalMaterial3Api::class)
val LocalTabletBarScroll = staticCompositionLocalOf<TopAppBarScrollBehavior?> { null }

/**
 * A tablet's top bar, never removed: the large title at rest, collapsing into the slim row (back, title, actions) as the
 * content under it scrolls ([LocalTabletBarScroll]), and expanded again for a new page.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AppBarTablet(
    title: String,
    navigationIcon: @Composable () -> Unit,
    actions: @Composable RowScope.() -> Unit,
) {
    val behavior = LocalTabletBarScroll.current
    LaunchedEffect(title) { behavior?.state?.heightOffset = 0f }
    MediumTopAppBar(
        title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        navigationIcon = navigationIcon,
        actions = actions,
        scrollBehavior = behavior,
    )
}
