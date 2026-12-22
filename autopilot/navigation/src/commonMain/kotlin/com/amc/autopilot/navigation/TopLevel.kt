package com.amc.autopilot.navigation

import androidx.navigation3.runtime.NavKey
import com.amc.ui.navigation.RouteStart
import com.amc.ui.navigation.RouteTopLevel
import kotlinx.serialization.Serializable
import kotlinx.serialization.modules.PolymorphicModuleBuilder

/** AutoPilot's top-level destinations, in the order the navigation shows them. */
object TopLevel {
    /** Routines: what is running, and every kind of routine. The start destination. */
    @Serializable
    data object Home : RouteStart

    /** Past runs, and (in developer mode) the live log. */
    @Serializable
    data object Activity : RouteTopLevel

    /** AMC sync: status and every exchange with AMC. */
    @Serializable
    data object Sync : RouteTopLevel

    /** How to set up and use the browser extension. */
    @Serializable
    data object Help : RouteTopLevel

    @Serializable
    data object Settings : RouteTopLevel
}

/**
 * Registers the top-level destinations so a back stack saved by the system (process death) can be read back. The names
 * in the saved data come from these classes, so renaming one only loses a saved place, never data.
 */
fun PolymorphicModuleBuilder<NavKey>.topLevelSavedStateSerializer() {
    subclass(TopLevel.Home::class, TopLevel.Home.serializer())
    subclass(TopLevel.Activity::class, TopLevel.Activity.serializer())
    subclass(TopLevel.Sync::class, TopLevel.Sync.serializer())
    subclass(TopLevel.Help::class, TopLevel.Help.serializer())
    subclass(TopLevel.Settings::class, TopLevel.Settings.serializer())
}
