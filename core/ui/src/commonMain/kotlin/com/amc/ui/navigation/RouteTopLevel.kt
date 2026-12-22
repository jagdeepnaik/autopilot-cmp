package com.amc.ui.navigation

import androidx.navigation3.runtime.NavKey

/** A top-level destination: one of the app's main places, each with its own back stack. The app declares them. */
interface RouteTopLevel : NavKey

/**
 * The app's start destination, a [RouteTopLevel]. The top bar shows the app's mark there instead of a Back button, as
 * there is nowhere to go back to.
 */
interface RouteStart : RouteTopLevel
