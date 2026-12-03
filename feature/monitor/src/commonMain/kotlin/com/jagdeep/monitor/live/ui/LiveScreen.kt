package com.jagdeep.monitor.live.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Cast
import androidx.compose.material.icons.outlined.Quiz
import androidx.compose.material.icons.outlined.School
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jagdeep.monitor.kit.BadgeTone
import com.jagdeep.monitor.kit.ContentSidePadding
import com.jagdeep.monitor.kit.EmptyState
import com.jagdeep.monitor.kit.MonitorTopBar
import com.jagdeep.monitor.kit.ReadableLazyColumn
import com.jagdeep.monitor.kit.SectionCard
import com.jagdeep.monitor.kit.SectionHeader
import com.jagdeep.monitor.kit.StatusBadge
import com.jagdeep.monitor.kit.SupportingText
import com.jagdeep.monitor.live.domain.LiveMonitor
import com.jagdeep.monitor.live.domain.LiveMonitorState
import com.jagdeep.monitor.live.domain.LiveQuestion
import com.jagdeep.monitor.live.domain.LiveSend
import com.jagdeep.monitor.live.domain.LiveSession
import com.jagdeep.monitor.live.domain.phaseText
import com.jagdeep.monitor.live.domain.resultText
import com.jagdeep.monitor.live.domain.summary
import com.jagdeep.shared.notifications.BackgroundMonitoring
import com.jagdeep.ui.components.LocalTopAppBarManager
import com.jagdeep.ui.components.TopAppBarState

/** This account's assessments, live: the questions waiting for an answer first, then everything asked so far. */
@Composable
fun LiveScreen(monitor: LiveMonitor, background: BackgroundMonitoring, onBack: () -> Unit) {
    val bars = LocalTopAppBarManager.current
    SideEffect { bars.value = TopAppBarState(content = { MonitorTopBar("Live assessments", onBack) }) }
    val state by monitor.state.collectAsStateWithLifecycle()
    LiveContent(state, background, monitor::answer, monitor::refresh)
}

/** The screen itself, without the top bar (tested on its own). */
@Composable
fun LiveContent(
    state: LiveMonitorState,
    background: BackgroundMonitoring,
    onAnswer: (questionId: String, option: Int) -> Unit,
    onRefresh: (runId: String) -> Unit = {},
) {
    ReadableLazyColumn {
        item(key = "connection") { ConnectionCard(state, background) }
        items(state.asking, key = { "ask-${it.id}" }) { question -> AskCard(question, state.sending[question.id], onAnswer) }
        // Every routine running on the account's computers (owner request, 4 December 2026).
        val running = state.runs.filterNot { it.ended }
        if (running.isNotEmpty()) item(key = "runs") {
            Column(Modifier.fillMaxWidth().padding(horizontal = ContentSidePadding, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Routines running", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                running.forEach { run ->
                    val command = state.commands[run.id]
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text(listOf(run.profileName, run.computer, run.browser.orEmpty()).filter { it.isNotBlank() }.joinToString(" · "),
                                style = MaterialTheme.typography.bodyMedium)
                            Text("${run.phaseText()}${run.module.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()}",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (run.needsAttention) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                            (state.refreshProblems[run.id] ?: command?.resultText())?.let {
                                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        androidx.compose.material3.OutlinedButton(onClick = { onRefresh(run.id) },
                            enabled = run.refreshAllowed && run.computerConnected && command?.status != "pending") { Text("Refresh page") }
                    }
                }
            }
        }
        if (state.sessions.isEmpty() && state.connected) {
            item(key = "empty") {
                EmptyState(
                    "No assessment is running",
                    message = "Turn on “Answer and monitor remotely” in a Sagar Mein Yog routine on your computer. Its assessments show here.",
                )
            }
        }
        state.sessions.forEach { session ->
            item(key = "session-${session.id}") { SessionHeader(session) }
            // The newest first: what is happening now is at the top.
            items(state.questions.filter { it.sessionId == session.id && !it.open }.asReversed(), key = { it.id }) { QuestionRow(it) }
        }
    }
}

@Composable
private fun ConnectionCard(state: LiveMonitorState, background: BackgroundMonitoring) {
    val kept by background.state.collectAsStateWithLifecycle()
    SectionCard(
        title = if (state.connected) "Connected" else "Connecting…",
        icon = Icons.Outlined.Cast,
        modifier = Modifier.padding(horizontal = ContentSidePadding, vertical = 12.dp).semantics { liveRegion = LiveRegionMode.Polite },
        subtitle = state.summary(),
        trailing = { StatusBadge(if (state.connected) "Live" else "Offline", if (state.connected) BadgeTone.Positive else BadgeTone.Attention) },
    ) {
        if (!kept.offered) {
            SupportingText(
                "Keep AutoPilot open on screen during an assessment: a question can reach this phone only then. " +
                    "The display stays on while an assessment is connected.",
            )
            return@SectionCard
        }
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(value = kept.enabled, role = Role.Switch, onValueChange = background::setEnabled),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Keep monitoring with the app closed", Modifier.weight(1f))
            Switch(checked = kept.enabled, onCheckedChange = null)
        }
        SupportingText(
            kept.problem ?: "A permanent notification shows while it is on, and a question rings until it is answered. " +
                "Off: an assessment can start only while this app is open.",
        )
        if (kept.enabled && kept.batteryRestricted) {
            SupportingText("The phone may pause AutoPilot to save battery. Allow it to run without restriction.")
            OutlinedButton(onClick = background::openBatterySettings) { Text("Battery settings") }
        }
    }
}

/** A question waiting for an answer: choose one option, then send it, so a stray tap never answers. */
@Composable
private fun AskCard(question: LiveQuestion, sending: LiveSend?, onAnswer: (String, Int) -> Unit) {
    var chosen by rememberSaveable(question.id) { mutableStateOf<Int?>(null) }
    val busy = sending is LiveSend.Sending
    SectionCard(
        title = "Answer this question",
        icon = Icons.Outlined.Quiz,
        modifier = Modifier.padding(horizontal = ContentSidePadding, vertical = 6.dp),
        subtitle = questionPlace(question),
        trailing = { StatusBadge("Waiting", BadgeTone.Attention) },
    ) {
        Text(question.question, style = MaterialTheme.typography.titleMedium)
        Column(Modifier.selectableGroup()) {
            question.options.forEachIndexed { index, option ->
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        .selectable(selected = chosen == index, enabled = !busy, role = Role.RadioButton, onClick = { chosen = index }),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = chosen == index, onClick = null, enabled = !busy)
                    Text(option, Modifier.weight(1f).padding(vertical = 8.dp))
                }
            }
        }
        (sending as? LiveSend.Failed)?.let {
            Text(it.message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
        Button(onClick = { chosen?.let { onAnswer(question.id, it) } }, enabled = chosen != null && !busy, modifier = Modifier.fillMaxWidth()) {
            Text(if (busy) "Sending…" else "Send answer")
        }
    }
}

@Composable
private fun SessionHeader(session: LiveSession) {
    SectionHeader(session.profileName)
    SectionCard(
        title = session.module,
        icon = Icons.Outlined.School,
        modifier = Modifier.padding(horizontal = ContentSidePadding, vertical = 6.dp),
        subtitle = session.computer,
        trailing = {
            when {
                session.ended -> StatusBadge("Finished", BadgeTone.Neutral)
                !session.computerConnected -> StatusBadge("Computer offline", BadgeTone.Attention)
                session.inAssessment -> StatusBadge("In assessment", BadgeTone.Info)
                else -> StatusBadge("Ready", BadgeTone.Positive)
            }
        },
    ) {}
}

@Composable
private fun QuestionRow(question: LiveQuestion) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = ContentSidePadding, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            questionPlace(question),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(question.question, style = MaterialTheme.typography.bodyLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            question.chosenText?.let {
                Text(it, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            }
            val (label, tone) = outcome(question)
            StatusBadge(label, tone)
        }
    }
}

private fun questionPlace(question: LiveQuestion): String = listOfNotNull(
    question.module.ifBlank { null },
    question.number?.let { number -> "Question $number" + (question.total?.let { " of $it" } ?: "") },
).joinToString(" · ")

private fun outcome(question: LiveQuestion): Pair<String, BadgeTone> = when {
    question.status == "withdrawn" -> "Not answered" to BadgeTone.Neutral
    question.status == "answered" -> "Sent to the computer" to BadgeTone.Info
    question.source == "remote" -> "From a phone" to BadgeTone.Positive
    question.source == "manual" -> "At the computer" to BadgeTone.Info
    else -> "From the bank" to BadgeTone.Neutral
}
