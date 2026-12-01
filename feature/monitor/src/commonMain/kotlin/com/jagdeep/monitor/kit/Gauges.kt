package com.jagdeep.monitor.kit

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.jagdeep.monitor.kit.UsageLevel

/** The colour of a [UsageLevel]: the primary, the tertiary colour when high, the error colour when critical. */
@Composable
fun usageColor(level: UsageLevel): Color = when (level) {
    UsageLevel.Normal -> MaterialTheme.colorScheme.primary
    UsageLevel.High -> MaterialTheme.colorScheme.tertiary
    UsageLevel.Critical -> MaterialTheme.colorScheme.error
}

/**
 * A ring gauge: a three-quarter arc filled to [fraction] (0 to 1) in [level]'s colour, [value] in the middle and
 * [label] below. A null [fraction] (a figure that wasn't read) leaves the ring empty. Screen readers hear
 * [description] as one item, so it should carry the figure in words ("Memory 26 per cent").
 */
@Composable
fun RingGauge(
    label: String,
    value: String,
    fraction: Float?,
    level: UsageLevel,
    description: String,
    modifier: Modifier = Modifier,
    size: Dp = 80.dp,
) {
    val fill = usageColor(level)
    val track = MaterialTheme.colorScheme.surfaceContainerHighest
    Column(
        modifier.semantics(mergeDescendants = true) { contentDescription = description },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(Modifier.size(size), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val stroke = (size / 10).toPx()
                val inset = stroke / 2
                val arc = Size(this.size.width - stroke, this.size.height - stroke)
                val style = Stroke(width = stroke, cap = StrokeCap.Round)
                drawArc(track, GAUGE_START, GAUGE_SWEEP, false, Offset(inset, inset), arc, style = style)
                val share = (fraction ?: 0f).coerceIn(0f, 1f)
                if (share >
                    0f
                ) {
                    drawArc(fill, GAUGE_START, GAUGE_SWEEP * share, false, Offset(inset, inset), arc, style = style)
                }
            }
            Text(
                value,
                style = if (size >=
                    80.dp
                ) {
                    MaterialTheme.typography.titleMedium
                } else {
                    MaterialTheme.typography.labelLarge
                },
                fontWeight = FontWeight.SemiBold,
                color = if (level == UsageLevel.Normal) MaterialTheme.colorScheme.onSurface else fill,
                maxLines = 1,
            )
        }
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = size + 24.dp),
        )
    }
}

/** A thin bar filled to [fraction] (0 to 1) in [level]'s colour. */
@Composable
fun UsageBar(fraction: Float, level: UsageLevel, modifier: Modifier = Modifier) {
    LinearProgressIndicator(
        progress = { fraction.coerceIn(0f, 1f) },
        color = usageColor(level),
        trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
        drawStopIndicator = {},
        gapSize = 0.dp,
        modifier = modifier.fillMaxWidth(),
    )
}

private const val GAUGE_START = 135f
private const val GAUGE_SWEEP = 270f
