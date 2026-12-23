package com.amc.monitor.live.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.outlined.Autorenew
import androidx.compose.material.icons.outlined.Cast
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.Quiz
import androidx.compose.material.icons.outlined.School
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.amc.monitor.kit.BadgeTone
import com.amc.monitor.kit.ContentSidePadding
import com.amc.monitor.kit.EmptyState
import com.amc.monitor.kit.MonitorTopBar
import com.amc.monitor.kit.ReadableLazyColumn
import com.amc.monitor.kit.SectionCard
import com.amc.monitor.kit.SectionHeader
import com.amc.monitor.kit.StatusBadge
import com.amc.monitor.kit.SupportingText
import com.amc.monitor.live.domain.LiveCommand
import com.amc.monitor.live.domain.LiveMonitor
import com.amc.monitor.live.domain.LiveMonitorState
import com.amc.monitor.live.domain.LiveQuestion
import com.amc.monitor.live.domain.LiveRun
import com.amc.monitor.live.domain.LiveRunApproval
import com.amc.monitor.live.domain.LiveSend
import com.amc.monitor.live.domain.LiveSession
import com.amc.monitor.live.domain.approvalText
import com.amc.monitor.live.domain.byComputer
import com.amc.monitor.live.domain.phaseText
import com.amc.monitor.live.domain.resultText
import com.amc.monitor.live.domain.sourcesText
import com.amc.monitor.live.domain.summary
import com.amc.monitor.live.domain.text
import com.amc.shared.notifications.BackgroundMonitoring
import com.amc.ui.components.LocalTopAppBarManager
import com.amc.ui.components.TopAppBarState

/*
 * This account's routines and assessments, live (redesigned on owner request, 4 December 2026): questions waiting for
 * an answer first, then one card per running routine with what it needs, its progress and where its answers came from.
 */
/**
 * The Live tab (owner request, 5 December 2026: Live replaces Activity in the bottom bar): routines and questions only.
 * The top bar has the connection badge and, before it, an icon that opens Activity (what the live connection hears).
 */
@Composable
fun LiveHubScreen(
    monitor: LiveMonitor,
    background: BackgroundMonitoring,
    onBack: (() -> Unit)? = null,
    onOpenActivity: () -> Unit = {},
) {
    val bars = LocalTopAppBarManager.current
    val state by monitor.state.collectAsStateWithLifecycle()
    val connected = state.connected
    SideEffect {
        bars.value = TopAppBarState(content = {
            MonitorTopBar("Live", onBack) {
                androidx.compose.material3.IconButton(onClick = onOpenActivity) {
                    Icon(Icons.Outlined.History, contentDescription = "Activity")
                }
                StatusBadge(
                    if (connected) "Live" else "Offline",
                    if (connected) BadgeTone.Positive else BadgeTone.Attention,
                    Modifier.padding(end = 12.dp),
                )
            }
        })
    }
    LiveContent(state, background, monitor::answer, monitor::refresh, monitor::approve)
}

@Composable
fun LiveScreen(monitor: LiveMonitor, background: BackgroundMonitoring, onBack: () -> Unit) {
    val bars = LocalTopAppBarManager.current
    val state by monitor.state.collectAsStateWithLifecycle()
    // The connection is a badge in the top bar, not a card (owner request, 5 December 2026).
    val connected = state.connected
    SideEffect {
        bars.value = TopAppBarState(content = {
            MonitorTopBar("Live", onBack) {
                StatusBadge(
                    if (connected) "Live" else "Offline",
                    if (connected) BadgeTone.Positive else BadgeTone.Attention,
                    Modifier.padding(end = 12.dp),
                )
            }
        })
    }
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
    // Monitoring with the app closed starts once Live has been shown (owner request, 7 December 2026).
    androidx.compose.runtime.LaunchedEffect(background) { background.liveShown() }
    ReadableLazyColumn {
        ConnectionNotice(state, kept)?.let { notice -> item(key = "connection") { notice() } }
        // A question shows in its run's card; only one with no running card to sit in shows on its own.
        val inCards = running.mapNotNull { state.questionFor(it)?.id }.toSet()
        items(
            state.asking.filterNot {
                it.id in inCards
            },
            key = { "ask-${it.id}" },
        ) { question -> AskCard(question, state.sending[question.id], onAnswer) }
        // By computer, then one tab per browser; computers and browsers that need the person first (owner request,
        // 5 December 2026).
        items(running.byComputer(), key = { "computer-${it.computer}" }) { group ->
            ComputerRuns(group) { run, browser -> RunCard(run, state, onRefresh, onApprove, browser, onAnswer) }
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
@Suppress("ktlint:standard:function-naming")
private fun ConnectionNotice(
    state: LiveMonitorState,
    kept: com.amc.shared.notifications.BackgroundMonitoringState,
): (@Composable () -> Unit)? {
    val waiting = state.asking.isNotEmpty() || state.runs.any { !it.ended && it.approval != null }
    val keptOff = kept.offered && !kept.enabled
    val text = when {
        !state.connected -> "Offline. Questions and approvals reach this phone once it reconnects."

        waiting && keptOff ->
            "Keep this app open until you answer. To get them with the app closed, turn it on in " +
                "Settings → Notifications."

        else -> return null
    }
    return {
        Text(
            text,
            Modifier.fillMaxWidth().padding(horizontal = ContentSidePadding, vertical = 8.dp).semantics {
                liveRegion =
                    LiveRegionMode.Polite
            },
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodyMedium,
        )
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
                        .selectable(selected = chosen == index, enabled = !busy, role = Role.RadioButton, onClick = {
                            chosen =
                                index
                        }),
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
        Button(onClick = {
            chosen?.let { onAnswer(question.id, it) }
        }, enabled = chosen != null && !busy, modifier = Modifier.fillMaxWidth()) {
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
                Text(
                    it,
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                )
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
