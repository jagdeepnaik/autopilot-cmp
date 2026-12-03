package com.jagdeep.settings.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.jagdeep.settings.ui.util.amcPendingText
import com.jagdeep.settings.ui.util.amcStatusText
import com.jagdeep.settings.ui.util.runLogsText
import com.jagdeep.settings.ui.util.timeOfDay
import com.jagdeep.shared.amc.AmcSync
import com.jagdeep.shared.amc.AmcSyncEvent
import com.jagdeep.shared.diagnostics.NoRunLogFiles
import com.jagdeep.shared.diagnostics.RunLogFiles
import com.jagdeep.ui.components.AppBarTop
import com.jagdeep.ui.components.LocalToastManager
import com.jagdeep.ui.components.LocalTopAppBarManager
import com.jagdeep.ui.components.TopAppBarState
import com.jagdeep.ui.navigation.RouteTopLevel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The desktop's AMC sync section (owner request, 3 December 2026): where sync stands, what is waiting, and every
 * exchange with AMC since the app started. Signing in and out stays in Settings.
 */
@Composable
fun AmcSyncScreen(
    amcSync: AmcSync,
    onBack: () -> Unit,
    runLogFiles: RunLogFiles = NoRunLogFiles,
    now: () -> Long = { kotlin.time.Clock.System.now().toEpochMilliseconds() },
) {
    val state by amcSync.state.collectAsState()
    val topBarManager = LocalTopAppBarManager.current
    val toast = LocalToastManager.current
    val scope = rememberCoroutineScope()
    SideEffect {
        topBarManager.value = TopAppBarState(RouteTopLevel.Sync) { AppBarTop("AMC sync", RouteTopLevel.Sync, onBack, {}, {}) }
    }
    // Re-reads the clock every minute so "5 minutes ago" stays true while the screen is open.
    var clock by remember { mutableLongStateOf(now()) }
    LaunchedEffect(state) { while (true) { clock = now(); delay(60_000) } }
    val transparent = ListItemDefaults.colors(containerColor = Color.Transparent)
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(Modifier.fillMaxSize().widthIn(max = 840.dp)) {
            item {
                SectionTitle("Status", first = true)
                val account = state.account
                ListItem(colors = transparent,
                    headlineContent = { Text(if (account != null) "Signed in as ${account.name}" else "Not signed in") },
                    supportingContent = {
                        Text(if (account != null) amcStatusText(state, clock) else "Sign in from Settings → AMC sync.",
                            Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                    },
                    trailingContent = {
                        TextButton(onClick = amcSync::syncNow, enabled = account != null && !state.syncing && !state.passwordChangeRequired) {
                            Text(if (state.syncing) "Syncing…" else "Sync now")
                        }
                    })
                ListItem(colors = transparent, headlineContent = { Text("Your answers") },
                    supportingContent = { Text(amcPendingText(state.pendingUploads)) })
                if (runLogFiles.isAvailable) ListItem(colors = transparent, headlineContent = { Text("Run logs") },
                    supportingContent = { Text(runLogsText(state.runLogsWaiting, account != null, state.available)) },
                    trailingContent = {
                        TextButton(onClick = { scope.launch { runLogFiles.openFolder()?.let { toast.show(it) } } }) { Text("Open folder") }
                    })
                SectionTitle("Activity")
                Text("Every exchange with AMC since AutoPilot started, newest first.",
                    Modifier.padding(horizontal = 16.dp, vertical = 4.dp), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (state.history.isEmpty()) Text("Nothing yet. Answers sync at start, after each saved answer and every 15 minutes.",
                    Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium)
            }
            items(state.history, key = { "${it.atMillis}:${it.what}:${it.result}" }) { event -> SyncEventRow(event) }
        }
    }
}

@Composable
private fun SectionTitle(title: String, first: Boolean = false) {
    if (!first) HorizontalDivider(Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp))
    Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp).semantics { heading() })
}

/** One exchange: time, what, result; a failure is marked and coloured. */
@Composable
internal fun SyncEventRow(event: AmcSyncEvent) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(if (event.ok) Icons.Default.CheckCircle else Icons.Default.ErrorOutline, contentDescription = if (event.ok) "Done" else "Failed",
            tint = if (event.ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
        Text(timeOfDay(event.atMillis), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.widthIn(min = 64.dp))
        Column(Modifier.weight(1f)) {
            Text(event.what, style = MaterialTheme.typography.bodyMedium)
            Text(event.result, style = MaterialTheme.typography.bodySmall,
                color = if (event.ok) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error)
        }
    }
}
