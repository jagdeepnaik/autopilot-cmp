package com.jagdeep.home.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.jagdeep.home.domain.BrowserChoice
import com.jagdeep.home.domain.DelayedStart
import com.jagdeep.home.domain.DelayedStarts
import com.jagdeep.ui.util.countdownText
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import com.jagdeep.home.domain.RunSummary

/**
 * Where and when a browser routine should run (owner requests, 4 December 2026): tick each browser and choose when it
 * starts in it: now, in 30 minutes or in an hour, once. A browser that already runs a routine, or already has a start
 * waiting, is shown but can't be chosen.
 */
@Composable
fun BrowserChoiceDialog(choice: BrowserChoice, onStart: (Map<String, Int>) -> Unit, onCancel: () -> Unit) {
    val free = choice.options.filter { !it.busy && it.startsAt == null }
    // Ticked browsers and the delay typed for each, starting from the one chosen last time for that browser.
    val picked = remember(choice) { mutableStateMapOf<String, String>().apply {
        free.singleOrNull()?.let { put(it.id, typed(it.delayMinutes)) }
    } }
    val delays = picked.mapValues { (_, text) -> DelayedStarts.parseDelay(text) }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("Start ${choice.routine.name}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Tick each browser. Type when it starts: empty or 0 for now, minutes (45) or hours and minutes (1:30).",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                choice.options.forEach { option ->
                    val canPick = !option.busy && option.startsAt == null
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = option.id in picked, enabled = canPick,
                                onCheckedChange = { on -> if (on) picked[option.id] = typed(option.delayMinutes) else picked.remove(option.id) })
                            Column(Modifier.weight(1f)) {
                                Text(option.name, style = MaterialTheme.typography.bodyLarge)
                                val note = when {
                                    option.busy -> "already running a routine"
                                    option.startsAt != null -> "starts at ${clockTime(option.startsAt)}"
                                    else -> null
                                }
                                Text(listOfNotNull(option.user, note).joinToString(" · ").ifEmpty { "Free" },
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        picked[option.id]?.let { text ->
                            val minutes = delays[option.id]
                            OutlinedTextField(
                                value = text, onValueChange = { picked[option.id] = it.take(8) },
                                label = { Text("Start after") }, singleLine = true, isError = minutes == null,
                                supportingText = { Text(if (minutes == null) "Type minutes (45) or hours:minutes (1:30), up to a day."
                                    else "Starts ${DelayedStarts.delayText(minutes)}") },
                                modifier = Modifier.padding(start = 48.dp).fillMaxWidth(),
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            val ready = picked.isNotEmpty() && delays.values.none { it == null }
            TextButton(onClick = { onStart(delays.mapValues { it.value ?: 0 }) }, enabled = ready) {
                Text(if (picked.size > 1) "Start in ${picked.size} browsers" else "Start")
            }
        },
        dismissButton = { TextButton(onClick = onCancel) { Text("Cancel") } },
    )
}

/** A remembered delay as it is typed: empty for now. */
private fun typed(minutes: Int) = when {
    minutes <= 0 -> ""
    minutes % 60 == 0 || minutes < 60 -> if (minutes < 60) "$minutes" else "${minutes / 60}:00"
    else -> "${minutes / 60}:${(minutes % 60).toString().padStart(2, '0')}"
}

/** "14:05" in this computer's time zone. */
fun clockTime(at: Long): String {
    val time = kotlin.time.Instant.fromEpochMilliseconds(at).toLocalDateTime(TimeZone.currentSystemDefault()).time
    return "${time.hour.toString().padStart(2, '0')}:${time.minute.toString().padStart(2, '0')}"
}

/** Routines waiting to start later, each with its browser, a countdown and Cancel. */
@Composable
fun ScheduledStarts(starts: List<DelayedStart>, onCancel: (String) -> Unit, heading: Boolean = true) {
    if (starts.isEmpty()) return
    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (heading) Text("Starting later", style = MaterialTheme.typography.titleSmall)
        starts.forEach { start ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("${start.browserName} · ${start.routine.name}", style = MaterialTheme.typography.bodyLarge)
                    Text("Waiting to start · starts in ${countdown(start.at)} (at ${clockTime(start.at)})",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                TextButton(onClick = { onCancel(start.id) }) { Text("Cancel") }
            }
        }
    }
}

/** One tab per browser, each named after it (owner request, 5 December 2026). */
@Composable
fun BrowserTabs(tabs: List<Pair<String, String>>, selected: String?, onSelect: (String) -> Unit) {
    val index = tabs.indexOfFirst { it.first == selected }.coerceAtLeast(0)
    androidx.compose.material3.PrimaryScrollableTabRow(selectedTabIndex = index, edgePadding = 16.dp) {
        tabs.forEachIndexed { i, (key, name) ->
            androidx.compose.material3.Tab(selected = i == index, onClick = { onSelect(key) }, text = { Text(name) })
        }
    }
}

/** A browser's start that waits for its time: a reverse countdown, when, and Cancel. */
@Composable
fun WaitingStartPanel(start: DelayedStart, onCancel: (String) -> Unit) {
    Column(Modifier.padding(16.dp).semantics { liveRegion = LiveRegionMode.Polite }, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(start.routine.name, style = MaterialTheme.typography.titleLarge)
        Text("Waiting to start in ${start.browserName}", style = MaterialTheme.typography.bodyLarge)
        Text(countdown(start.at), style = MaterialTheme.typography.displayMedium, color = MaterialTheme.colorScheme.primary)
        Text("Starts at ${clockTime(start.at)}. Keep AutoPilot and that browser open, and the computer awake.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        OutlinedButton(onClick = { onCancel(start.id) }) { Text("Cancel this start") }
    }
}

/** Time left until [at] as "1:05:09" or "29:58", ticking every second. */
@Composable
fun countdown(at: Long): String {
    val now by androidx.compose.runtime.produceState(kotlin.time.Clock.System.now().toEpochMilliseconds(), at) {
        while (true) { value = kotlin.time.Clock.System.now().toEpochMilliseconds(); kotlinx.coroutines.delay(1_000) }
    }
    return countdownText(at - now)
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
