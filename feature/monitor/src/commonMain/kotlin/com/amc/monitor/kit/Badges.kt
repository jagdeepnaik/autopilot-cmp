package com.amc.monitor.kit

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** How a status reads at a glance; each tone keeps 4.5:1 text contrast in every palette (Material container pairs). */
enum class BadgeTone { Neutral, Positive, Attention, Negative, Info }

/** A small rounded label for a status ("Pending", "Approved", "Revoked"), coloured by its [tone]. */
@Composable
fun StatusBadge(text: String, tone: BadgeTone, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val (container, content) = when (tone) {
        BadgeTone.Neutral -> scheme.surfaceContainerHighest to scheme.onSurfaceVariant

        BadgeTone.Positive -> scheme.secondaryContainer to scheme.onSecondaryContainer

        BadgeTone.Attention ->
            MaterialTheme.colorScheme.tertiaryContainer to
                MaterialTheme.colorScheme.onTertiaryContainer

        BadgeTone.Negative -> scheme.errorContainer to scheme.onErrorContainer

        BadgeTone.Info -> scheme.primaryContainer to scheme.onPrimaryContainer
    }
    Badge(text, container, content, modifier)
}

@Composable
private fun Badge(text: String, container: Color, content: Color, modifier: Modifier) {
    Surface(color = container, contentColor = content, shape = MaterialTheme.shapes.small, modifier = modifier) {
        Text(
            text,
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
        )
    }
}
