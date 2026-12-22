package com.amc.monitor.kit

import com.amc.autopilot.navigation.TopLevel
import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.Composable
import com.amc.ui.components.AppBarTop

/** AutoPilot's top bar for the monitor: the back chevron when [onBack] is given, none on a tab's first screen. */
@Composable
fun MonitorTopBar(title: String, onBack: (() -> Unit)?, actions: @Composable RowScope.() -> Unit = {}) {
    // AppBarTop hides back on Home; any other route shows it.
    AppBarTop(title, if (onBack == null) TopLevel.Home else TopLevel.Settings, onBack ?: {}, {}, {}, actions)
}
