package com.amc.shell

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.navigation3.runtime.NavKey
import com.amc.ui.navigation.MainNavigationItem
import com.amc.ui.themes.Palette

/**
 * Everything an app says about itself, written once: its names and identifiers, its look and its
 * navigation. Shells read it; no other module names the product. A new app creates one value of this class and
 * provides it at its root with [LocalAppDefinition].
 *
 * [slug] is the app's short lower-case name; [applicationId] is the Android application ID and iOS bundle ID.
 * An app that talks to a platform server adds its server, header and sign-in values here; an app with none does not
 * carry empty ones.
 */
class AppDefinition(
    val slug: String,
    val name: String,
    val tagline: String,
    val applicationId: String,
    val brand: AppBrand,
    val navigation: AppNavigation,
)

/**
 * The app's look: the [palette] of its pages and the [icon] it draws in the sidebar and the rail. [sidebarFooter] is
 * an optional note at the foot of the sidebar (a line of text with an icon, for example).
 */
class AppBrand(val palette: Palette, val icon: AppIcon, val sidebarFooter: (@Composable () -> Unit)? = null)

/** Draws the app's icon, square, into [modifier] (the frame sizes and clips it). */
typealias AppIcon = @Composable (modifier: Modifier) -> Unit

/**
 * Where the app starts and what its main places are: the [startRoute] (the first section), every [topLevel] route in
 * navigation order (each with its own back stack) and the [tabs] that name them in the bottom bar, the rail and the
 * sidebar. [tabs] keeps its order.
 */
class AppNavigation(val startRoute: NavKey, val topLevel: List<NavKey>, val tabs: Map<NavKey, MainNavigationItem>)

/** The running app's definition, provided once at the root by the app's shell; screens may read the name from it. */
val LocalAppDefinition = staticCompositionLocalOf<AppDefinition> {
    error("The app's shell provides its AppDefinition; none was provided here.")
}
