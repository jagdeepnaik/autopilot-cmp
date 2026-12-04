package com.jagdeep.monitor.live.ui

import androidx.compose.material3.Icon
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.outlined.Autorenew
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.fillMaxSize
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
import com.jagdeep.monitor.live.domain.byComputer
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
/**
 * The Live tab (owner request, 5 December 2026: Live replaces Activity in the bottom bar): Material tabs side by side,
 * Live (routines and questions) and Activity (what the live connection hears), with the connection badge in the top
 * bar.
 */
@Composable
fun LiveHubScreen(monitor: LiveMonitor, background: BackgroundMonitoring, onBack: (() -> Unit)? = null) {
    val bars = LocalTopAppBarManager.current
    val state by monitor.state.collectAsStateWithLifecycle()
    val connected = state.connected
    SideEffect { bars.value = TopAppBarState(content = { MonitorTopBar("Live", onBack) {
        StatusBadge(if (connected) "Live" else "Offline", if (connected) BadgeTone.Positive else BadgeTone.Attention,
            Modifier.padding(end = 12.dp))
    } }) }
    var tab by rememberSaveable { mutableStateOf(0) }
    Column(Modifier.fillMaxSize()) {
        androidx.compose.material3.PrimaryTabRow(selectedTabIndex = tab) {
            listOf("Live", "Activity").forEachIndexed { index, title ->
                androidx.compose.material3.Tab(selected = tab == index, onClick = { tab = index }, text = { Text(title) })
            }
        }
        if (tab == 0) LiveContent(state, background, monitor::answer, monitor::refresh, monitor::approve)
        else LiveLogContent(state)
    }
}

@Composable
fun LiveScreen(monitor: LiveMonitor, background: BackgroundMonitoring, onBack: () -> Unit) {
    val bars = LocalTopAppBarManager.current
    val state by monitor.state.collectAsStateWithLifecycle()
    // The connection is a badge in the top bar, not a card (owner request, 5 December 2026).
    val connected = state.connected
    SideEffect { bars.value = TopAppBarState(content = { MonitorTopBar("Live", onBack) {
        StatusBadge(if (connected) "Live" else "Offline", if (connected) BadgeTone.Positive else BadgeTone.Attention,
            Modifier.padding(end = 12.dp))
    } }) }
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
    val kept by background.state.collectAsStateWithLifecycle()
    ReadableLazyColumn {
        ConnectionNotice(state, kept)?.let { notice -> item(key = "connection") { notice() } }
        items(state.asking, key = { "ask-${it.id}" }) { question -> AskCard(question, state.sending[question.id], onAnswer) }
        // By computer, then one tab per browser; computers and browsers that need the person first (owner request,
        // 5 December 2026).
        items(running.byComputer(), key = { "computer-${it.computer}" }) { group ->
            ComputerRuns(group) { run, browser -> RunCard(run, state, onRefresh, onApprove, browser) }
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

/**
 * One running routine (redesigned on owner request, 5 December 2026): who and which routine, what it is doing right now
 * in its own words, the module, the open assessment, what it needs from you, where its answers came from, and Refresh
 * page. Every live message about a run is here; the Sagar Mein Yog person cards no longer repeat it.
 */
@Composable
internal fun RunCard(
    run: LiveRun,
    state: LiveMonitorState,
    onRefresh: (String) -> Unit,
    onApprove: (String, String, String) -> Unit,
    /** The browser's name, when no tab above shows it; the computer is always in the group's heading. */
    browser: String? = null,
) {
    val refresh = state.commands[run.id]
    val needsYou = run.approval != null || run.needsAttention
    val scheme = MaterialTheme.colorScheme
    androidx.compose.material3.ElevatedCard(
        Modifier.fillMaxWidth().padding(horizontal = ContentSidePadding, vertical = 6.dp),
        colors = if (needsYou) androidx.compose.material3.CardDefaults.elevatedCardColors(containerColor = scheme.errorContainer.copy(alpha = 0.35f))
        else androidx.compose.material3.CardDefaults.elevatedCardColors(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            // Who and which routine.
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                val name = run.profileName.ifBlank { routineTitle(run.routine) }
                androidx.compose.foundation.layout.Box(
                    Modifier.size(40.dp).background(scheme.primaryContainer, androidx.compose.foundation.shape.CircleShape),
                    contentAlignment = Alignment.Center,
                ) { Text(name.trim().take(1).uppercase(), style = MaterialTheme.typography.titleMedium, color = scheme.onPrimaryContainer) }
                Column(Modifier.weight(1f)) {
                    Text(name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(listOfNotNull(routineTitle(run.routine), browser?.takeIf { it.isNotBlank() }).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                // A badge only when the state matters; an ordinary running routine's status line says the rest.
                when {
                    !run.computerConnected -> StatusBadge("Offline", BadgeTone.Attention)
                    run.approval != null -> StatusBadge("Needs you", BadgeTone.Attention)
                    run.needsAttention -> StatusBadge(run.phaseText(), BadgeTone.Attention)
                    run.phase == "assessment" || run.phase == "waitingForTurn" -> StatusBadge(run.phaseText(), BadgeTone.Info)
                    else -> Unit
                }
            }
            // What it is doing right now.
            val status = run.detail.ifBlank { run.phaseText() }
            Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(
                    when {
                        needsYou -> Icons.Outlined.ErrorOutline
                        status.contains("video", ignoreCase = true) -> Icons.Outlined.PlayCircle
                        run.phase == "assessment" -> Icons.Outlined.Quiz
                        else -> Icons.Outlined.Autorenew
                    },
                    contentDescription = null, modifier = Modifier.size(20.dp), tint = if (needsYou) scheme.error else scheme.primary,
                )
                Text(status, style = MaterialTheme.typography.bodyLarge, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
            if (run.module.isNotBlank()) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Outlined.School, contentDescription = null, modifier = Modifier.size(20.dp), tint = scheme.onSurfaceVariant)
                Text(run.module, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            run.answers?.assessment?.let { open -> AssessmentProgress(open) }
            run.approval?.let { approval -> ApprovalBlock(run, approval, state.approvals[run.id], state.approvalProblems[run.id], onApprove) }
            run.answers?.learned?.takeIf { it.isNotEmpty() }?.let { learned -> Learned(run.id, learned) }
            // Refresh page, moved here from the Sagar Mein Yog person cards.
            val note = state.refreshProblems[run.id] ?: refresh?.resultText()
            if (run.computerConnected) Row(verticalAlignment = Alignment.CenterVertically) {
                Text(note ?: if (!run.refreshAllowed) "No refresh during an assessment" else "", Modifier.weight(1f),
                    style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                TextButton(onClick = { onRefresh(run.id) }, enabled = run.refreshAllowed && refresh?.status != "pending") {
                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text(if (refresh?.status == "pending") "Refreshing…" else "Refresh page", Modifier.padding(start = 6.dp))
                }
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

/**
 * One line, only when something is wrong (owner request, 5 December 2026): offline, or questions and approvals waiting
 * while monitoring with the app closed is off. The switch itself is in Settings → Notifications.
 */
private fun ConnectionNotice(state: LiveMonitorState, kept: com.jagdeep.shared.notifications.BackgroundMonitoringState): (@Composable () -> Unit)? {
    val waiting = state.asking.isNotEmpty() || state.runs.any { !it.ended && it.approval != null }
    val keptOff = kept.offered && !kept.enabled
    val text = when {
        !state.connected -> "Offline. Questions and approvals reach this phone once it reconnects."
        waiting && keptOff -> "Keep this app open until you answer. To get them with the app closed, turn it on in Settings → Notifications."
        else -> return null
    }
    return {
        Text(text, Modifier.fillMaxWidth().padding(horizontal = ContentSidePadding, vertical = 8.dp).semantics { liveRegion = LiveRegionMode.Polite },
            color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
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
