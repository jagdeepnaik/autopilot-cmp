package com.jagdeep.home.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.jagdeep.home.domain.BrowserChoice
import com.jagdeep.home.domain.RunSummary

/**
 * Where a browser routine should run (owner request, 4 December 2026): each connected browser, one at a time or all the
 * free ones at once. A browser that already runs a routine is shown but can't be chosen.
 */
@Composable
fun BrowserChoiceDialog(choice: BrowserChoice, onStart: (List<String>) -> Unit, onCancel: () -> Unit) {
    val free = choice.options.filterNot { it.busy }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("Start ${choice.routine.name} in") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                choice.options.forEach { option ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text(option.name, style = MaterialTheme.typography.bodyLarge)
                            Text(listOfNotNull(option.user, if (option.busy) "already running a routine" else null).joinToString(" · ").ifEmpty { "Free" },
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        OutlinedButton(onClick = { onStart(listOf(option.id)) }, enabled = !option.busy) { Text("Start here") }
                    }
                }
            }
        },
        confirmButton = {
            if (free.size > 1) TextButton(onClick = { onStart(free.map { it.id }) }) { Text("Start in all ${free.size} free browsers") }
        },
        dismissButton = { TextButton(onClick = onCancel) { Text("Cancel") } },
    )
}

/**
 * Every routine running now, one per browser: which browser, the course user, what it is doing, and its place for the
 * assessment turn. Show opens its details below; Stop stops only that one.
 */
@Composable
fun RunsList(runs: List<RunSummary>, shown: String?, onShow: (String) -> Unit, onStop: (String) -> Unit) {
    Column(Modifier.padding(horizontal = 16.dp).semantics { liveRegion = LiveRegionMode.Polite }, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        runs.forEach { run ->
            val showing = shown == run.key || (shown == null && run == runs.first())
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(listOfNotNull(run.browser, run.user, run.routine.ifBlank { null }).joinToString(" · "),
                        style = MaterialTheme.typography.bodyLarge,
                        color = if (showing) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                    val turn = when (run.turnPlace) {
                        0 -> "Answering its assessment"
                        1 -> "Next for an assessment"
                        null -> null
                        else -> "Number ${run.turnPlace} in line for an assessment"
                    }
                    Text(listOfNotNull(if (run.needsYou) "Needs you" else null, turn, run.status.ifBlank { null }).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall, maxLines = 2,
                        color = if (run.needsYou) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (!showing) TextButton(onClick = { onShow(run.key) }) { Text("Show") }
                TextButton(onClick = { onStop(run.key) }) { Text("Stop", color = MaterialTheme.colorScheme.error) }
            }
        }
    }
}
