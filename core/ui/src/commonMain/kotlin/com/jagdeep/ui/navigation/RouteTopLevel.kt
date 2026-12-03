package com.jagdeep.ui.navigation

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

interface RouteTopLevel : NavKey {
    @Serializable
    data object Home : RouteTopLevel

    /** Transfers in progress and history. */
    @Serializable
    data object Activity : RouteTopLevel

    /** AMC sync: status and every exchange with AMC (desktop). */
    @Serializable
    data object Sync : RouteTopLevel

    /** How to set up and use the browser extension (desktop). */
    @Serializable
    data object Help : RouteTopLevel

    @Serializable
    data object Settings : RouteTopLevel
}
