package com.jagdeep.ui.components

import androidx.compose.ui.unit.dp

import androidx.compose.ui.Alignment

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBackIosNew
import com.jagdeep.ui.platform.isDesktopPlatform
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.navigation3.runtime.NavKey
import com.jagdeep.ui.navigation.RouteTopLevel

@OptIn(ExperimentalMaterial3Api::class, ExperimentalComposeUiApi::class)
@Composable
fun AppBarTop(
    title: String,
    selectedRoute: NavKey,
    onBackButtonClicked: () -> Unit,
    onHomeButtonClicked: () -> Unit,
    onItemClick: (navRoute: NavKey) -> Unit,
    actions: @Composable RowScope.() -> Unit = {},
    /**
     * Optional mark shown before the title on Home, e.g. the app icon. It sits where the back
     * button is on other screens, so every title starts at the same place.
     */
    titleIcon: (@Composable () -> Unit)? = null,
    homeNavigationIcon: @Composable () -> Unit = {},
) {
    TopAppBar(
        title = { Text(title) },
        // Back on every screen except Home, the start destination, which shows [titleIcon] there.
        navigationIcon = {
            if (selectedRoute != RouteTopLevel.Home) {
                BackButton(onBackButtonClicked)
            } else if (titleIcon != null) {
                Box(Modifier.size(NAVIGATION_SLOT_SIZE), contentAlignment = Alignment.Center) { titleIcon() }
            }
        },
        actions = { actions() }
    )
}

/**
 * The iPhone-style back button on every platform (owner decision, 1 December 2026): the thin chevron and "Back" in the
 * accent colour, at least a 48dp target on touch screens, and one name ("Back") for screen readers.
 */
@Composable
private fun BackButton(onBack: () -> Unit) {
    val desktop = isDesktopPlatform()
    TextButton(
        onClick = onBack,
        contentPadding = PaddingValues(start = if (desktop) 2.dp else 4.dp, end = if (desktop) 6.dp else 10.dp),
        modifier = Modifier.heightIn(min = if (desktop) 24.dp else NAVIGATION_SLOT_SIZE).clearAndSetSemantics {
            contentDescription = "Back"
            role = Role.Button
            onClick { onBack(); true }
        },
    ) {
        Icon(Icons.Default.ArrowBackIosNew, contentDescription = null, modifier = Modifier.size(if (desktop) 14.dp else 20.dp))
        Text(
            "Back",
            modifier = Modifier.padding(start = 2.dp),
            style = if (desktop) MaterialTheme.typography.labelLarge else MaterialTheme.typography.bodyLarge,
            maxLines = 1,
        )
    }
}

/** The navigation icon slot's size, matching a back [IconButton]'s touch target. */
private val NAVIGATION_SLOT_SIZE = 48.dp
