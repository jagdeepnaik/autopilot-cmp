package com.jagdeep.monitor.kit

import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.Composable
import com.jagdeep.ui.components.AppBarTop
import com.jagdeep.ui.navigation.RouteTopLevel

/** AutoPilot's top bar for the monitor: the back chevron when [onBack] is given, none on a tab's first screen. */
@Composable
fun MonitorTopBar(title: String, onBack: (() -> Unit)?, actions: @Composable RowScope.() -> Unit = {}) {
    // AppBarTop hides back on Home; any other route shows it.
    AppBarTop(title, if (onBack == null) RouteTopLevel.Home else RouteTopLevel.Settings, onBack ?: {}, {}, {}, actions)
}
