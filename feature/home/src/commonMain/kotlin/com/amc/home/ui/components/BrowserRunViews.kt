package com.amc.home.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.amc.home.domain.BrowserChoice
import com.amc.home.domain.DelayedStart
import com.amc.home.domain.DelayedStarts
import com.amc.home.domain.RunSummary
import com.amc.ui.util.countdownText
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime

/**
 * Where and when a browser routine should run (owner requests, 4 December 2026): tick each browser and choose when it
 * starts in it: now, in 30 minutes or in an hour, once. A browser that already runs a routine, or already has a start
 * waiting, is shown but can't be chosen.
 */
@Composable
fun BrowserChoiceDialog(choice: BrowserChoice, onStart: (Map<String, Int>) -> Unit, onCancel: () -> Unit) {
    val free = choice.options.filter { !it.busy && it.startsAt == null }
    // Ticked browsers and the delay typed for each, starting from the one chosen last time for that browser.
    // Ticked as last time, each with its last time (owner request, 5 December 2026); a single free browser is ticked.
    val picked = remember(choice) {
        mutableStateMapOf<String, String>().apply {
            val again = free.filter { it.pickedLastTime }.ifEmpty { listOfNotNull(free.singleOrNull()) }
            again.forEach { put(it.id, typed(it.delayMinutes)) }
        }
    }
    val delays = picked.mapValues { (_, text) -> DelayedStarts.parseDelay(text) }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("Start ${choice.routine.name}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    "Tick each browser. Type when it starts: empty or 0 for now, minutes (45) or hours and minutes (1:30).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                choice.options.forEach { option ->
                    val canPick = !option.busy && option.startsAt == null
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(
                                checked = option.id in picked,
                                enabled = canPick,
                                onCheckedChange = { on ->
                                    if (on) picked[option.id] = typed(option.delayMinutes) else picked.remove(option.id)
                                },
                            )
                            Column(Modifier.weight(1f)) {
                                Text(option.name, style = MaterialTheme.typography.bodyLarge)
                                val note = when {
                                    option.busy -> "already running a routine"
                                    option.startsAt != null -> "starts at ${clockTime(option.startsAt)}"
                                    else -> null
                                }
                                Text(
                                    listOfNotNull(option.user, note).joinToString(" · ").ifEmpty { "Free" },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        picked[option.id]?.let { text ->
                            val minutes = delays[option.id]
                            OutlinedTextField(
                                value = text,
                                onValueChange = { picked[option.id] = it.take(8) },
                                label = { Text("Start after") },
                                singleLine = true,
                                isError = minutes == null,
                                supportingText = {
                                    Text(
                                        if (minutes ==
                                            null
                                        ) {
                                            "Type minutes (45) or hours:minutes (1:30), up to a day."
                                        } else {
                                            "Starts ${DelayedStarts.delayText(minutes)}"
                                        },
                                    )
                                },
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
                    Text(
                        listOfNotNull(start.browserName, start.profileName, start.routine.name).joinToString(" · "),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Text(
                        "Waiting to start · starts in ${countdown(start.at)} (at ${clockTime(start.at)})",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(onClick = { onCancel(start.id) }) { Text("Cancel") }
            }
        }
    }
}

/** One browser's row in Runs: running, waiting or not running, and its own buttons. */
data class BrowserRow(
    val key: String,
    val name: String,
    /** The course user signed in there (the Sagar Mein Yog profile), when known. */
    val user: String? = null,
    val run: com.amc.home.domain.RunSummary?,
    val waiting: DelayedStart?,
    val startLabel: String,
    val onStart: () -> Unit,
    val onStop: () -> Unit,
    val onStartNow: (() -> Unit)?,
    val onUpdateTime: () -> Unit,
)

/**
 * Every browser ticked at Start, always listed (owner request, 5 December 2026): what it is doing, Show for its tab,
 * Start or Stop, Start now while it waits, and Update time.
 */
@Composable
fun BrowserRows(rows: List<BrowserRow>, shown: String?, onShow: (String) -> Unit) {
    Column(
        Modifier.padding(horizontal = 16.dp).semantics {
            liveRegion = LiveRegionMode.Polite
        },
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        rows.forEach { row ->
            val showing = shown == row.key
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        // The browser and the person signed in there, as before (owner report, 5 December 2026).
                        Text(
                            listOfNotNull(
                                row.name,
                                row.user?.takeIf {
                                    it.isNotBlank()
                                },
                            ).joinToString(" · "),
                            style = MaterialTheme.typography.bodyLarge,
                            color =
                            if (showing) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        )
                        val status = when {
                            row.run != null -> listOfNotNull(
                                if (row.run.needsYou) "Needs you" else null,
                                row.run.status.ifBlank {
                                    "Running"
                                },
                            ).joinToString(" · ")

                            row.waiting != null -> "Waiting to start · starts in ${countdown(
                                row.waiting.at,
                            )} (at ${clockTime(row.waiting.at)})"

                            else -> "Not running"
                        }
                        Text(
                            status,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 2,
                            color = if (row.run?.needsYou ==
                                true
                            ) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                    // Text buttons on the right of the same line (the tabs switch between browsers), to keep the list short (owner request, 5 December 2026).
                    if (row.run != null || row.waiting != null) {
                        row.onStartNow?.let { start -> TextButton(onClick = start) { Text("Start now") } }
                        TextButton(onClick = row.onStop) { Text("Stop", color = MaterialTheme.colorScheme.error) }
                    } else {
                        TextButton(onClick = row.onStart) { Text(row.startLabel) }
                    }
                    TextButton(onClick = row.onUpdateTime) { Text("Update time") }
                }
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

/** A browser's start that waits for its time: a reverse countdown and when. */
@Composable
fun WaitingStartPanel(start: DelayedStart) {
    Column(
        Modifier.padding(16.dp).semantics {
            liveRegion = LiveRegionMode.Polite
        },
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(start.routine.name, style = MaterialTheme.typography.titleLarge)
        Text(
            "Waiting to start in ${start.browserName}" + (
                start.profileName?.let {
                    " · signed in: $it"
                } ?: ""
                ),
            style = MaterialTheme.typography.bodyLarge,
        )
        Text(
            countdown(start.at),
            style = MaterialTheme.typography.displayMedium,
            color = MaterialTheme.colorScheme.primary,
        )
        Text(
            "Starts at ${clockTime(start.at)}. Keep AutoPilot and that browser open, and the computer awake.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * One browser's own buttons on the running screen (owner request, 5 December 2026): Start (with its saved time) or
 * Stop, Start now while it waits, and a separate Update time. The tab stays whatever its state.
 */
@Composable
fun BrowserControls(
    name: String,
    status: String,
    startLabel: String,
    running: Boolean,
    onStart: () -> Unit,
    onStartNow: (() -> Unit)?,
    onStop: () -> Unit,
    onUpdateTime: () -> Unit,
) {
    // One line: the browser and its state on the left, its small text actions on the right.
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("$name · $status", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
        // Small text actions; the running screen keeps one big button, the common Stop (owner request, 5 December 2026).
        if (running) {
            onStartNow?.let { TextButton(onClick = it) { Text("Start now") } }
            TextButton(onClick = onStop) { Text("Stop", color = MaterialTheme.colorScheme.error) }
        } else {
            TextButton(onClick = onStart) { Text(startLabel) }
        }
        TextButton(onClick = onUpdateTime) { Text("Update time") }
    }
}

/** When one browser starts: empty or 0 for now, minutes (45) or hours:minutes (1:30); the last time is filled in. */
@Composable
fun StartTimeDialog(
    title: String,
    initialMinutes: Int,
    onStart: (Int) -> Unit,
    onCancel: () -> Unit,
    confirm: String = "Start",
) {
    var text by remember { androidx.compose.runtime.mutableStateOf(typed(initialMinutes)) }
    val minutes = DelayedStarts.parseDelay(text)
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = {
                    text = it.take(8)
                },
                label = { Text("Start after") },
                singleLine = true,
                isError = minutes == null,
                supportingText = {
                    Text(
                        if (minutes == null) {
                            "Type minutes (45) or hours:minutes (1:30), up to a day."
                        } else {
                            "Starts ${DelayedStarts.delayText(minutes)}"
                        },
                    )
                },
            )
        },
        confirmButton = {
            TextButton(onClick = { minutes?.let(onStart) }, enabled = minutes != null) { Text(confirm) }
        },
        dismissButton = { TextButton(onClick = onCancel) { Text("Cancel") } },
    )
}

/** Time left until [at] as "1:05:09" or "29:58", ticking every second. */
@Composable
fun countdown(at: Long): String {
    val now by androidx.compose.runtime.produceState(kotlin.time.Clock.System.now().toEpochMilliseconds(), at) {
        while (true) {
            value = kotlin.time.Clock.System.now().toEpochMilliseconds()
            kotlinx.coroutines.delay(1_000)
        }
    }
    return countdownText(at - now)
}

/**
 * Every routine running now, one per browser: which browser, the course user, what it is doing, and its place for the
 * assessment turn. Show opens its details below; Stop stops only that one.
 */
@Composable
fun RunsList(runs: List<RunSummary>, shown: String?, onShow: (String) -> Unit, onStop: (String) -> Unit) {
    Column(
        Modifier.padding(horizontal = 16.dp).semantics {
            liveRegion = LiveRegionMode.Polite
        },
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        runs.forEach { run ->
            val showing = shown == run.key || (shown == null && run == runs.first())
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(
                        listOfNotNull(run.browser, run.user, run.routine.ifBlank { null }).joinToString(" · "),
                        style = MaterialTheme.typography.bodyLarge,
                        color = if (showing) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    )
                    val turn = when (run.turnPlace) {
                        0 -> "Answering its assessment"
                        1 -> "Next for an assessment"
                        null -> null
                        else -> "Number ${run.turnPlace} in line for an assessment"
                    }
                    Text(
                        listOfNotNull(
                            if (run.needsYou) "Needs you" else null,
                            turn,
                            run.status.ifBlank {
                                null
                            },
                        ).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 2,
                        color =
                        if (run.needsYou) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
                if (!showing) TextButton(onClick = { onShow(run.key) }) { Text("Show") }
                TextButton(onClick = { onStop(run.key) }) { Text("Stop", color = MaterialTheme.colorScheme.error) }
            }
        }
    }
}
