package com.amc.monitor.live.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.outlined.Autorenew
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.Quiz
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.amc.monitor.kit.ContentSidePadding
import com.amc.monitor.live.domain.LiveCommand
import com.amc.monitor.live.domain.LiveMonitorState
import com.amc.monitor.live.domain.LiveQuestion
import com.amc.monitor.live.domain.LiveRun
import com.amc.monitor.live.domain.LiveRunApproval
import com.amc.monitor.live.domain.LiveRunLearned
import com.amc.monitor.live.domain.LiveSend
import com.amc.monitor.live.domain.approvalText
import com.amc.monitor.live.domain.phaseText
import com.amc.monitor.live.domain.resultText
import com.amc.monitor.live.domain.sourcesText

/** The open question this run's assessment waits for: its session is the same person on the same computer. */
fun LiveMonitorState.questionFor(run: LiveRun): LiveQuestion? = asking.firstOrNull { question ->
    sessions.any { it.id == question.sessionId && it.profileName == run.profileName && it.computer == run.computer }
}

/**
 * One running routine (redesigned on owner requests, 5 December 2026). Who, with Refresh page beside the name; what it
 * is doing now in a fixed two lines; then anything that needs the person, as a highlighted strip that opens a pop-up
 * (a question the bank couldn't answer, or a decision the desktop app asks for); then the details. Pop-ups open by
 * themselves once, like on the desktop app, and again from their strip.
 */
@Composable
internal fun RunCard(
    run: LiveRun,
    state: LiveMonitorState,
    onRefresh: (String) -> Unit,
    onApprove: (String, String, String) -> Unit,
    /** The browser's name, when no tab above shows it. The computer's name is always in the card. */
    browser: String? = null,
    onAnswer: (questionId: String, option: Int) -> Unit = { _, _ -> },
) {
    val refresh = state.commands[run.id]
    val refreshing = refresh?.status == "pending"
    val question = state.questionFor(run)
    val needsYou = run.approval != null || run.needsAttention || question != null
    val scheme = MaterialTheme.colorScheme
    ElevatedCard(
        Modifier.fillMaxWidth().padding(horizontal = ContentSidePadding, vertical = 8.dp),
        colors = if (needsYou) {
            CardDefaults.elevatedCardColors(containerColor = scheme.errorContainer.copy(alpha = 0.25f))
        } else {
            CardDefaults.elevatedCardColors()
        },
    ) {
        Column(
            Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Header(run, browser, refreshing, refresh, state.refreshProblems[run.id], onRefresh)
            NowDoing(run, needsYou)
            question?.let { QuestionStrip(it, state.sending[it.id], onAnswer) }
            run.approval?.let {
                ApprovalStrip(run, it, state.approvals[run.id], state.approvalProblems[run.id], onApprove)
            }
            HorizontalDivider(color = scheme.outlineVariant)
            Details(run)
        }
    }
}

/** The person's initial and name, the routine and browser, and Refresh page on the right. */
@Composable
private fun Header(
    run: LiveRun,
    browser: String?,
    refreshing: Boolean,
    refresh: LiveCommand?,
    problem: String?,
    onRefresh: (String) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        val name = run.profileName.ifBlank { routineTitle(run.routine) }
        Box(
            Modifier.size(40.dp).background(scheme.primaryContainer, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                name.trim().take(1).uppercase(),
                style = MaterialTheme.typography.titleMedium,
                color = scheme.onPrimaryContainer,
            )
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            // What became of a refresh replaces the routine line for a moment; nothing below grows.
            val note = problem ?: refresh?.takeIf { it.status != "pending" && it.status != "done" }?.resultText()
            Text(
                note
                    ?: listOfNotNull(
                        routineTitle(run.routine),
                        browser?.takeIf {
                            it.isNotBlank()
                        },
                    ).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = if (note !=
                    null
                ) {
                    scheme.error
                } else {
                    scheme.onSurfaceVariant
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            // The computer on its own line, so its whole name shows (owner request, 5 December 2026).
            if (run.computer.isNotBlank()) {
                Text(
                    run.computer,
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                )
            }
        }
        TextButton(
            onClick = { onRefresh(run.id) },
            enabled = run.computerConnected && run.refreshAllowed && !refreshing,
            contentPadding = PaddingValues(horizontal = 8.dp),
        ) {
            if (refreshing) {
                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
            } else {
                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
            }
            Text("Refresh page", Modifier.padding(start = 6.dp), style = MaterialTheme.typography.labelLarge)
        }
    }
}

/** A coloured state with an icon, then the run's own words in a fixed two lines. */
@Composable
private fun NowDoing(run: LiveRun, needsYou: Boolean) {
    val scheme = MaterialTheme.colorScheme
    val (label, colour) = when {
        !run.computerConnected -> "Computer offline" to scheme.error
        needsYou -> (if (run.needsAttention) run.phaseText() else "Needs you") to scheme.error
        run.phase == "assessment" || run.phase == "waitingForTurn" -> run.phaseText() to scheme.tertiary
        run.phase == "learning" -> "Running" to scheme.primary
        else -> run.phaseText() to scheme.primary
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(
                when {
                    needsYou || !run.computerConnected -> Icons.Outlined.ErrorOutline
                    run.detail.contains("video", ignoreCase = true) -> Icons.Outlined.PlayCircle
                    run.phase == "assessment" -> Icons.Outlined.Quiz
                    else -> Icons.Outlined.Autorenew
                },
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = colour,
            )
            Text(label, style = MaterialTheme.typography.labelLarge, color = colour, fontWeight = FontWeight.SemiBold)
        }
        // Always two lines, so the card keeps its height; a line with nothing in it yet shows a dash (owner request,
        // 5 December 2026).
        var lines by androidx.compose.runtime.remember(run.id) { mutableStateOf(2) }
        Text(
            run.detail.ifBlank {
                "—"
            },
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            onTextLayout = { lines = it.lineCount },
        )
        if (lines <
            2
        ) {
            Text(
                "—",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Module, the open assessment with where its answers came from, and what the run learned (tap for the list). */
@Composable
private fun Details(run: LiveRun) {
    var showLearned by rememberSaveable(run.id) { mutableStateOf(false) }
    val learned = run.answers?.learned.orEmpty()
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        DetailRow(Icons.Outlined.School, "Module", run.module.ifBlank { "—" })
        val open = run.answers?.assessment
        val total = open?.total
        DetailRow(
            Icons.Outlined.Quiz,
            "Assessment",
            when {
                open == null -> "None open"
                total != null -> "${open.answered} of $total answered"
                else -> "${open.answered} answered"
            },
            sub = open?.takeIf { it.answered > 0 }?.let { "From ${it.sourcesText()}" },
        ) {
            // Only while an assessment is open, with no end dot: just how far it is.
            if (open != null && total != null && total > 0) {
                LinearProgressIndicator(
                    progress = { (open.answered.toFloat() / total).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                    drawStopIndicator = {},
                )
            }
        }
        DetailRow(
            Icons.Outlined.Lightbulb,
            "Learned",
            if (learned.isEmpty()) "None yet" else "${learned.sumOf { it.count }} answers",
            onClick = if (learned.isEmpty()) null else ({ showLearned = true }),
        )
    }
    if (showLearned) LearnedDialog(learned) { showLearned = false }
}

/** One detail of a run: a small icon, a fixed-width label, its value with an optional second line, and a tap. */
@Composable
private fun DetailRow(
    icon: ImageVector,
    label: String,
    value: String,
    sub: String? = null,
    onClick: (() -> Unit)? = null,
    below: @Composable () -> Unit = {},
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        (if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier).fillMaxWidth(),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp), tint = scheme.onSurfaceVariant)
        Text(label, Modifier.width(96.dp), style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                value,
                style = MaterialTheme.typography.bodyMedium,
                color = if (onClick !=
                    null
                ) {
                    scheme.primary
                } else {
                    scheme.onSurface
                },
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            sub?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            below()
        }
        if (onClick !=
            null
        ) {
            Icon(
                Icons.Outlined.ChevronRight,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = scheme.primary,
            )
        }
    }
}

/** A highlighted strip in the card for something that needs the person; the button opens its pop-up. */
@Composable
private fun AttentionStrip(
    icon: ImageVector,
    title: String,
    text: String,
    action: String,
    enabled: Boolean,
    onClick: () -> Unit,
    note: String? = null,
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        color = scheme.errorContainer,
        contentColor = scheme.onErrorContainer,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
                Text(
                    title,
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Text(text, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
            note?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            FilledTonalButton(onClick = onClick, enabled = enabled, modifier = Modifier.align(Alignment.End)) {
                Text(action)
            }
        }
    }
}

/** A question the bank couldn't answer: highlighted, and a pop-up with its options to answer it from here. */
@Composable
private fun QuestionStrip(question: LiveQuestion, sending: LiveSend?, onAnswer: (String, Int) -> Unit) {
    var open by rememberSaveable(question.id) { mutableStateOf(false) }
    var shown by rememberSaveable(question.id) { mutableStateOf(false) }
    // Opens by itself once, like the desktop app's alert.
    LaunchedEffect(question.id) {
        if (!shown) {
            shown = true
            open = true
        }
    }
    val busy = sending is LiveSend.Sending
    AttentionStrip(
        Icons.AutoMirrored.Outlined.HelpOutline,
        "Answer needed" +
            (question.number?.let { n -> " · Question $n" + (question.total?.let { " of $it" } ?: "") } ?: ""),
        question.question,
        if (busy) "Sending…" else "Answer",
        enabled = !busy,
        onClick = { open = true },
        note = (sending as? LiveSend.Failed)?.message,
    )
    if (open) {
        QuestionDialog(question, sending, onAnswer = {
            onAnswer(question.id, it)
            open = false
        }, onLater = {
            open =
                false
        })
    }
}

@Composable
private fun QuestionDialog(question: LiveQuestion, sending: LiveSend?, onAnswer: (Int) -> Unit, onLater: () -> Unit) {
    var chosen by rememberSaveable(question.id) { mutableStateOf<Int?>(null) }
    val busy = sending is LiveSend.Sending
    AlertDialog(
        onDismissRequest = onLater,
        icon = { Icon(Icons.AutoMirrored.Outlined.HelpOutline, contentDescription = null) },
        title = {
            Text(
                listOfNotNull(
                    question.module.ifBlank { null },
                    question.number?.let {
                        "Question $it" +
                            (question.total?.let { t -> " of $t" } ?: "")
                    },
                )
                    .joinToString(" · ").ifBlank { "Answer the question" },
                style = MaterialTheme.typography.titleMedium,
            )
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(question.question, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                Column(Modifier.selectableGroup()) {
                    question.options.forEachIndexed { index, option ->
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                .selectable(
                                    selected = chosen == index,
                                    enabled = !busy,
                                    role =
                                    Role.RadioButton,
                                    onClick = {
                                        chosen =
                                            index
                                    },
                                ),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = chosen == index, onClick = null, enabled = !busy)
                            Text(
                                option,
                                Modifier.weight(1f).padding(vertical = 8.dp),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                }
                Text(
                    "The computer picks this answer in the browser and saves it to the bank.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { chosen?.let(onAnswer) }, enabled = chosen != null && !busy) { Text("Submit") }
        },
        dismissButton = { TextButton(onClick = onLater) { Text("Later") } },
    )
}

/** What the desktop app asks during a run, as on the desktop: highlighted here, and the same question as a pop-up. */
@Composable
private fun ApprovalStrip(
    run: LiveRun,
    approval: LiveRunApproval,
    sent: LiveCommand?,
    problem: String?,
    onApprove: (String, String, String) -> Unit,
) {
    var open by rememberSaveable(approval.token) { mutableStateOf(false) }
    var shown by rememberSaveable(approval.token) { mutableStateOf(false) }
    LaunchedEffect(approval.token) {
        if (!shown) {
            shown = true
            open = true
        }
    }
    val waiting = sent?.status == "pending" && sent.token == approval.token
    val note = problem ?: sent?.takeIf { it.token == approval.token }?.approvalText()
    AttentionStrip(
        Icons.Outlined.TouchApp,
        approvalTitle(approval),
        approval.text,
        if (waiting) "Sending…" else "Decide",
        enabled = !waiting && run.computerConnected,
        onClick = {
            open = true
        },
        note = note,
    )
    if (open && !waiting) {
        ApprovalDialog(
            approval,
            run.computerConnected,
            onChoose = { choice ->
                onApprove(run.id, approval.token, choice)
                open = false
            },
            onLater = { open = false },
        )
    }
}

/** The desktop app's title for each decision. */
private fun approvalTitle(approval: LiveRunApproval): String = when (approval.kind) {
    "startAssessments" -> "Begin assessments?"
    "startAssessment" -> "Start the assessment?"
    "submitAssessment" -> "Submit the assessment?"
    "retryAssessment" -> "Assessment not cleared"
    "certificateDownloaded" -> "Download the certificate"
    "saveAnswer" -> "Save the answer picked in the browser?"
    "chooseProfile" -> "Which profile is signed in?"
    else -> "Decision needed"
} + (approval.module?.takeIf { it.isNotBlank() && approval.kind != "chooseProfile" }?.let { " · $it" } ?: "")

@Composable
private fun ApprovalDialog(
    approval: LiveRunApproval,
    connected: Boolean,
    onChoose: (String) -> Unit,
    onLater: () -> Unit,
) {
    // Many choices (which profile) are a list to pick from; one or two are the dialog's buttons, as on the desktop.
    val list = approval.choices.size > 2
    var chosen by rememberSaveable(approval.token) { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onLater,
        icon = { Icon(Icons.Outlined.TouchApp, contentDescription = null) },
        title = { Text(approvalTitle(approval), style = MaterialTheme.typography.titleMedium) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(approval.text, style = MaterialTheme.typography.bodyLarge)
                if (list) {
                    Column(Modifier.selectableGroup()) {
                        approval.choices.forEach { choice ->
                            Row(
                                Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                    .selectable(selected = chosen == choice.id, role = Role.RadioButton, onClick = {
                                        chosen =
                                            choice.id
                                    }),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                RadioButton(selected = chosen == choice.id, onClick = null)
                                Text(choice.label, Modifier.weight(1f))
                            }
                        }
                    }
                }
                if (!connected) {
                    Text(
                        "The computer isn't connected.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            if (list) {
                TextButton(onClick = {
                    chosen?.let(onChoose)
                }, enabled = connected && chosen != null) { Text("Confirm") }
            } else {
                Row {
                    approval.choices.drop(1).forEach {
                        TextButton(onClick = { onChoose(it.id) }, enabled = connected) { Text(it.label) }
                    }
                    approval.choices.firstOrNull()?.let {
                        TextButton(onClick = { onChoose(it.id) }, enabled = connected) { Text(it.label) }
                    }
                }
            }
        },
        dismissButton = { TextButton(onClick = onLater) { Text("Later") } },
    )
}

/** Everything the run saved to its bank, grouped by where it came from. */
@Composable
private fun LearnedDialog(learned: List<LiveRunLearned>, onClose: () -> Unit) {
    val groups = listOf(
        "quiz" to "From chapter quizzes",
        "assessment" to "From assessment reviews",
        "phone" to "Answered from a phone",
        "browser" to "Picked in the browser",
    )
    val known = groups.map { it.first }.toSet()
    AlertDialog(
        onDismissRequest = onClose,
        icon = { Icon(Icons.Outlined.Lightbulb, contentDescription = null) },
        title = { Text("Learned ${learned.sumOf { it.count }} answers") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                (groups + ("" to "Other")).forEach { (source, title) ->
                    val rows = learned.filter { if (source.isEmpty()) it.source !in known else it.source == source }
                    if (rows.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row {
                                Text(
                                    title,
                                    Modifier.weight(1f),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                Text(
                                    "${rows.sumOf {
                                        it.count
                                    }}",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                            rows.forEach { row ->
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Text(row.from, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                                    Text(
                                        "${row.count}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Close") } },
    )
}
