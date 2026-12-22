package com.amc.autopilot

import androidx.compose.foundation.Image
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.filled.AdsClick
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Sync
import com.amc.autopilot.navigation.TopLevel
import com.amc.common.config.AppConfig
import com.amc.shell.AppBrand
import com.amc.shell.AppDefinition
import com.amc.shell.AppNavigation
import com.amc.ui.navigation.MainNavigationItem
import com.amc.ui.themes.Palette
import org.jetbrains.compose.resources.painterResource
import autopilot.shared.generated.resources.Res
import autopilot.shared.generated.resources.autopilot_logo

/**
 * AutoPilot's definition: its names and identifiers, its look (the default palette, which the person's own choice
 * replaces; the logo) and its five top-level destinations in navigation order, Home first. The shipped application ID
 * `com.jagdeep.autopilot` never changes (decision C04). AutoPilot's server values are not part of the definition: its
 * namespace is `/api/apps/autopilot/v1` in `autopilot:network`.
 */
val AUTOPILOT_APP = AppDefinition(
    slug = "autopilot",
    name = AppConfig.APP_NAME,
    tagline = "Routines for your browser and your screen, with progress shared through AMC",
    applicationId = "com.jagdeep.autopilot",
    brand = AppBrand(
        palette = Palette.Default,
        icon = { modifier ->
            Image(painterResource(Res.drawable.autopilot_logo), contentDescription = null, modifier = modifier)
        },
    ),
    navigation = AppNavigation(
        startRoute = TopLevel.Home,
        topLevel = listOf(TopLevel.Home, TopLevel.Activity, TopLevel.Sync, TopLevel.Help, TopLevel.Settings),
        tabs = linkedMapOf(
            TopLevel.Home to MainNavigationItem("Home", Icons.Default.AdsClick),
            TopLevel.Activity to MainNavigationItem("Activity", Icons.Default.History),
            // AMC sync and Help (owner request, 3 December 2026).
            TopLevel.Sync to MainNavigationItem("AMC sync", Icons.Default.Sync),
            TopLevel.Help to MainNavigationItem("Help", Icons.AutoMirrored.Filled.HelpOutline),
            TopLevel.Settings to MainNavigationItem("Settings", Icons.Default.Settings),
        ),
    ),
)
