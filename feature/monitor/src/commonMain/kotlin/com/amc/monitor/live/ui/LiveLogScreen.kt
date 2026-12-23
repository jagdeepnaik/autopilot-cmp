package com.amc.monitor.live.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Cast
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.amc.monitor.kit.BadgeTone
import com.amc.monitor.kit.ContentSidePadding
import com.amc.monitor.kit.EmptyState
import com.amc.monitor.kit.MonitorTopBar
import com.amc.monitor.kit.ReadableLazyColumn
import com.amc.monitor.kit.StatusBadge
import com.amc.monitor.live.domain.LiveLogLine
import com.amc.monitor.live.domain.LiveMonitor
import com.amc.monitor.live.domain.LiveMonitorState
import com.amc.monitor.live.domain.summary
import com.amc.ui.components.LocalTopAppBarManager
import com.amc.ui.components.TopAppBarState
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime

/**
 * Activity on the phone (owner request, 4 December 2026): what the live connection hears, newest first, while the app
 * is open and connected: routines starting and finishing, their steps, questions, decisions and refreshes.
 */
@Composable
fun LiveLogScreen(monitor: LiveMonitor, onBack: () -> Unit) {
    val bars = LocalTopAppBarManager.current
    // Opened from the icon in Live's top bar (owner request, 5 December 2026).
    SideEffect { bars.value = TopAppBarState(content = { MonitorTopBar("Activity", onBack) }) }
    val state by monitor.state.collectAsStateWithLifecycle()
    LiveLogContent(state)
}

/** The log itself, without the top bar (tested on its own). */
@Composable
fun LiveLogContent(state: LiveMonitorState) {
    ReadableLazyColumn {
        item(key = "status") {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = ContentSidePadding, vertical = 12.dp).semantics {
                    liveRegion =
                        LiveRegionMode.Polite
                },
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                StatusBadge(
                    if (state.connected) "Live" else "Offline",
                    if (state.connected) BadgeTone.Positive else BadgeTone.Attention,
                )
                Text(state.summary(), style = MaterialTheme.typography.bodyMedium)
            }
        }
        if (state.log.isEmpty()) {
            item(key = "empty") {
                EmptyState("Nothing yet", message = "What your routines do shows here while this app is open.")
            }
        }
        items(state.log) { line -> LogRow(line) }
    }
}

@Composable
private fun LogRow(line: LiveLogLine) {
    Column(Modifier.fillMaxWidth().padding(horizontal = ContentSidePadding, vertical = 6.dp)) {
        Text(
            clock(line.at),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            line.text,
            style = MaterialTheme.typography.bodyMedium,
            color = if (line.attention) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
        )
    }
}

/** "14:05:09" in the phone's time zone. */
private fun clock(at: Long): String {
    val time = kotlin.time.Instant.fromEpochMilliseconds(at).toLocalDateTime(TimeZone.currentSystemDefault()).time
    return "${time.hour.toString().padStart(
        2,
        '0',
    )}:${time.minute.toString().padStart(2, '0')}:${time.second.toString().padStart(2, '0')}"
}
