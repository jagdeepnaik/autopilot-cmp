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
import androidx.compose.material3.TextButton
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.text.style.TextOverflow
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
import com.jagdeep.monitor.live.domain.LiveCommand
import com.jagdeep.monitor.live.domain.LiveMonitor
import com.jagdeep.monitor.live.domain.LiveRun
import com.jagdeep.monitor.live.domain.LiveRunApproval
import com.jagdeep.monitor.live.domain.LiveRunAssessment
import com.jagdeep.monitor.live.domain.LiveRunLearned
import com.jagdeep.monitor.live.domain.approvalText
import com.jagdeep.monitor.live.domain.sourcesText
import com.jagdeep.monitor.live.domain.text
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

/**
 * This account's routines and assessments, live (redesigned on owner request, 4 December 2026): questions waiting for
 * an answer first, then one card per running routine with what it needs, its progress and where its answers came from.
 */
@Composable
fun LiveScreen(monitor: LiveMonitor, background: BackgroundMonitoring, onBack: () -> Unit) {
    val bars = LocalTopAppBarManager.current
    SideEffect { bars.value = TopAppBarState(content = { MonitorTopBar("Live", onBack) }) }
    val state by monitor.state.collectAsStateWithLifecycle()
    LiveContent(state, background, monitor::answer, monitor::refresh, monitor::approve)
}

/** The screen itself, without the top bar (tested on its own). */
@Composable
fun LiveContent(
    state: LiveMonitorState,
    background: BackgroundMonitoring,
    onAnswer: (questionId: String, option: Int) -> Unit,
    onRefresh: (runId: String) -> Unit = {},
    onApprove: (runId: String, token: String, choice: String) -> Unit = { _, _, _ -> },
) {
    val running = state.runs.filterNot { it.ended }
    ReadableLazyColumn {
        item(key = "connection") { ConnectionCard(state, background) }
        items(state.asking, key = { "ask-${it.id}" }) { question -> AskCard(question, state.sending[question.id], onAnswer) }
        // Runs that need the person first.
        items(running.sortedByDescending { it.approval != null || it.needsAttention }, key = { "run-${it.id}" }) { run ->
            RunCard(run, state, onRefresh, onApprove)
        }
        if (running.isEmpty() && state.sessions.isEmpty() && state.connected) {
            item(key = "empty") {
                EmptyState("Nothing is running", message = "Start a routine on your computer. It shows here.")
            }
        }
        state.sessions.forEach { session ->
            val answered = state.questions.filter { it.sessionId == session.id && !it.open }
            if (answered.isNotEmpty()) item(key = "history-${session.id}") { History(session, answered) }
        }
    }
}

/** One running routine: who and where, what it does, what it needs, and where its answers came from. */
@Composable
private fun RunCard(
    run: LiveRun,
    state: LiveMonitorState,
    onRefresh: (String) -> Unit,
    onApprove: (String, String, String) -> Unit,
) {
    val refresh = state.commands[run.id]
    SectionCard(
        title = run.profileName.ifBlank { "Routine" },
        icon = Icons.Outlined.School,
        modifier = Modifier.padding(horizontal = ContentSidePadding, vertical = 6.dp),
        subtitle = listOf(run.computer, run.browser.orEmpty()).filter { it.isNotBlank() }.joinToString(" · "),
        trailing = {
            when {
                !run.computerConnected -> StatusBadge("Offline", BadgeTone.Attention)
                run.approval != null || run.needsAttention -> StatusBadge(run.phaseText(), BadgeTone.Attention)
                run.phase == "assessment" -> StatusBadge(run.phaseText(), BadgeTone.Info)
                else -> StatusBadge(run.phaseText(), BadgeTone.Positive)
            }
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (run.module.isNotBlank()) Text(run.module, style = MaterialTheme.typography.titleSmall)
            if (run.detail.isNotBlank()) Text(run.detail, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            run.answers?.assessment?.let { open -> AssessmentProgress(open) }
            run.approval?.let { approval -> ApprovalBlock(run, approval, state.approvals[run.id], state.approvalProblems[run.id], onApprove) }
            run.answers?.learned?.takeIf { it.isNotEmpty() }?.let { learned -> Learned(run.id, learned) }
            (state.refreshProblems[run.id] ?: refresh?.resultText())?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (run.refreshAllowed && run.computerConnected) {
                TextButton(onClick = { onRefresh(run.id) }, enabled = refresh?.status != "pending") { Text("Refresh page") }
            }
        }
    }
}

/** The open assessment: how far, and where the answers came from. */
@Composable
private fun AssessmentProgress(open: LiveRunAssessment) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        val total = open.total
        Text(if (total != null) "${open.answered} of $total answered" else "${open.answered} answered", style = MaterialTheme.typography.bodyMedium)
        if (total != null && total > 0) LinearProgressIndicator(progress = { (open.answered.toFloat() / total).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
        if (open.answered > 0) Text(open.sourcesText(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** A decision the run waits for, with its choices; the computer can decide it too, and the first decision wins. */
@Composable
private fun ApprovalBlock(
    run: LiveRun,
    approval: LiveRunApproval,
    sent: LiveCommand?,
    problem: String?,
    onApprove: (String, String, String) -> Unit,
) {
    val waiting = sent?.status == "pending" && sent.token == approval.token
    Column(
        Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(approval.text, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
        approval.choices.forEachIndexed { index, choice ->
            val click = { onApprove(run.id, approval.token, choice.id) }
            if (index == 0) Button(onClick = click, enabled = !waiting && run.computerConnected, modifier = Modifier.fillMaxWidth()) { Text(choice.label) }
            else OutlinedButton(onClick = click, enabled = !waiting && run.computerConnected, modifier = Modifier.fillMaxWidth()) { Text(choice.label) }
        }
        val note = problem ?: sent?.takeIf { it.token == approval.token }?.approvalText()
        note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

/** Answers this run saved to its bank, folded away: the total, then where each came from. */
@Composable
private fun Learned(runId: String, learned: List<LiveRunLearned>) {
    var open by rememberSaveable(runId) { mutableStateOf(false) }
    TextButton(onClick = { open = !open }) {
        Text("Learned ${learned.sumOf { it.count }} answers" + if (open) "" else " ›")
    }
    if (open) learned.forEach { Text(it.text(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
}

/** An assessment's answered questions, folded away. */
@Composable
private fun History(session: LiveSession, answered: List<LiveQuestion>) {
    var open by rememberSaveable(session.id) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(horizontal = ContentSidePadding, vertical = 4.dp)) {
        TextButton(onClick = { open = !open }) {
            Text("${session.module.ifBlank { "Assessment" }}: ${answered.size} answered" + if (open) "" else " ›")
        }
        // The newest first: what is happening now is at the top.
        if (open) answered.asReversed().forEach { QuestionRow(it) }
    }
}

@Composable
private fun ConnectionCard(state: LiveMonitorState, background: BackgroundMonitoring) {
    val kept by background.state.collectAsStateWithLifecycle()
    SectionCard(
        title = if (state.connected) "Connected" else "Connecting…",
        icon = Icons.Outlined.Cast,
        modifier = Modifier.padding(horizontal = ContentSidePadding, vertical = 8.dp).semantics { liveRegion = LiveRegionMode.Polite },
        subtitle = state.summary(),
        trailing = { StatusBadge(if (state.connected) "Live" else "Offline", if (state.connected) BadgeTone.Positive else BadgeTone.Attention) },
    ) {
        if (!kept.offered) {
            SupportingText("Keep this app open during an assessment so questions reach you.")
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
            kept.problem ?: "On: questions and approvals reach you with the app closed. Off: keep the app open.",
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
