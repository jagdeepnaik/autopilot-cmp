package com.amc.autopilot.presentation.shell

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ComponentOverrideApi
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.LocalSingleRowTopAppBarOverride
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.SingleRowTopAppBarOverride
import androidx.compose.material3.SingleRowTopAppBarOverrideScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** Reuse the page's complete Material header in the desktop window toolbar, without a second bar. */
@OptIn(ExperimentalMaterial3ComponentOverrideApi::class)
@Composable
internal fun DesktopPageHeader(content: @Composable () -> Unit) {
    CompositionLocalProvider(
        LocalSingleRowTopAppBarOverride provides CompactPageHeader,
        LocalMinimumInteractiveComponentSize provides 24.dp,
    ) { content() }
}

@OptIn(ExperimentalMaterial3ComponentOverrideApi::class, ExperimentalMaterial3Api::class)
private object CompactPageHeader : SingleRowTopAppBarOverride {
    @Composable
    override fun SingleRowTopAppBarOverrideScope.SingleRowTopAppBar() {
        Row(
            modifier.fillMaxHeight(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Sized by its content: the back button (chevron and "Back") is wider than an icon.
            Box(Modifier.heightIn(min = 24.dp), contentAlignment = Alignment.Center) { navigationIcon() }
            Box(Modifier.semantics { heading() }) {
                ProvideTextStyle(MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)) { title() }
            }
            subtitle?.let { ProvideTextStyle(MaterialTheme.typography.labelSmall) { it() } }
            Row(verticalAlignment = Alignment.CenterVertically, content = actions)
        }
    }
}
