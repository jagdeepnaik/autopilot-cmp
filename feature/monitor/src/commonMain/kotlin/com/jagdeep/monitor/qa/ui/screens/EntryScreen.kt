package com.jagdeep.monitor.qa.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jagdeep.monitor.kit.formatDateTime
import com.jagdeep.monitor.qa.domain.EntryDetail
import com.jagdeep.monitor.qa.domain.EntryUiState
import com.jagdeep.monitor.qa.domain.EntryViewModel
import com.jagdeep.monitor.qa.domain.bankLabel
import com.jagdeep.monitor.qa.domain.changeLabel
import com.jagdeep.monitor.kit.MonitorTopBar
import com.jagdeep.monitor.kit.BadgeTone
import com.jagdeep.monitor.kit.ConfirmDialog
import com.jagdeep.monitor.kit.ContentSidePadding
import com.jagdeep.monitor.kit.LoadableContent
import com.jagdeep.ui.components.LocalToastManager
import com.jagdeep.ui.components.LocalTopAppBarManager
import com.jagdeep.monitor.kit.NoticeBlock
import com.jagdeep.monitor.kit.ReadableLazyColumn
import com.jagdeep.monitor.kit.RecordListItem
import com.jagdeep.monitor.kit.SectionHeader
import com.jagdeep.monitor.kit.StatusBadge
import com.jagdeep.monitor.kit.SupportingText
import com.jagdeep.ui.components.TopAppBarState

/** One Q&A database entry: correct its answers, retire or restore it, and read its history. */
@Composable
fun EntryScreen(viewModel: EntryViewModel, onBack: () -> Unit, onOpenEntry: (String) -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val bars = LocalTopAppBarManager.current
    SideEffect { bars.value = TopAppBarState(content = { MonitorTopBar("Q&A entry", onBack) }) }
    val toasts = LocalToastManager.current
    LaunchedEffect(state.message) {
        state.message?.let {
            toasts.show(it.asString())
            viewModel.messageShown()
        }
    }
    var confirm by remember { mutableStateOf(false) }
    ReadableLazyColumn {
        item {
            LoadableContent(state.detail, onRetry = viewModel::load) { detail ->
                EntryBody(detail, state, viewModel, onRetireOrRestore = { confirm = true }, onOpenEntry = onOpenEntry)
            }
        }
    }
    val detail = state.detail.valueOrNull
    if (confirm && detail != null) {
        val retired = detail.entry.retired
        ConfirmDialog(
            title = if (retired) "Restore this entry?" else "Retire this entry?",
            text = if (retired) {
                "Apps get it again at their next sync."
            } else {
                "Apps remove it at their next sync. It can be restored later."
            },
            confirmLabel = if (retired) "Restore" else "Retire",
            destructive = !retired,
            onConfirm = {
                confirm = false
                if (retired) viewModel.restore() else viewModel.retire()
            },
            onDismiss = { confirm = false },
        )
    }
}

@Composable
private fun EntryBody(
    detail: EntryDetail,
    state: EntryUiState,
    viewModel: EntryViewModel,
    onRetireOrRestore: () -> Unit,
    onOpenEntry: (String) -> Unit,
) {
    val entry = detail.entry
    Column(
        Modifier.fillMaxWidth().padding(horizontal = ContentSidePadding, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            listOf(bankLabel(entry.bank), entry.bankName, entry.module).filter(String::isNotBlank).joinToString(" · "),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            StatusBadge(
                if (entry.retired) "Retired" else "Approved",
                if (entry.retired) BadgeTone.Neutral else BadgeTone.Positive,
            )
            if (entry.authoritative) StatusBadge("Checked by the admin", BadgeTone.Info)
            StatusBadge(if (entry.source == "bundled") "From AutoPilot's sources" else "Learned", BadgeTone.Neutral)
        }
        Text(entry.question, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
        Text(
            "Revision ${entry.revision}" + (formatDateTime(entry.updatedAt)?.let { " · changed $it" } ?: ""),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    detail.problems.forEach { problem -> NoticeBlock(problem.detail, title = problem.kind.label) }
    SectionHeader("Correct answers")
    SupportingText(
        if (entry.retired) {
            "Restore the entry to correct it."
        } else {
            "Choose every option that is right, then save. Apps take Cosmos's answers over their own."
        },
    )
    entry.options.forEach { option ->
        val checked = option.position in state.selected
        ListItem(
            headlineContent = { Text("${option.position}. ${option.text}") },
            leadingContent = { Checkbox(checked = checked, onCheckedChange = null) },
            supportingContent = if (option.position in detail.answerPositions) {
                { Text("Current answer") }
            } else {
                null
            },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            modifier = Modifier.toggleable(
                value = checked,
                enabled = !entry.retired && !state.busy,
                role = Role.Checkbox,
                onValueChange = { viewModel.toggle(option.position) },
            ),
        )
    }
    if (entry.answers.isNotEmpty() && detail.answerPositions.isEmpty()) {
        SupportingText("Current answer, not among the options: " + entry.answers.joinToString(" | ") { "“${it.text}”" })
    }
    OutlinedTextField(
        value = state.note,
        onValueChange = viewModel::onNoteChange,
        label = { Text("Note (optional)") },
        supportingText = { Text("Kept in the history with the change.") },
        enabled = !state.busy,
        modifier = Modifier.fillMaxWidth().padding(horizontal = ContentSidePadding, vertical = 8.dp),
    )
    Row(Modifier.padding(horizontal = ContentSidePadding), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!entry.retired) Button(onClick = viewModel::correct, enabled = state.canCorrect) { Text("Save answers") }
        OutlinedButton(onClick = onRetireOrRestore, enabled = !state.busy) {
            Text(if (entry.retired) "Restore" else "Retire")
        }
    }
    if (detail.related.isNotEmpty()) {
        SectionHeader("The same question elsewhere")
        detail.related.forEach { related ->
            RecordListItem(
                headline = related.answers.joinToString(" | ") { it.text }.ifEmpty { "No answer" },
                overline = related.place,
                supporting = if (related.sameAnswers) "Same answers" else "Different answers",
                onClick = { onOpenEntry(related.id) },
            )
        }
    }
    SectionHeader("History")
    if (detail.history.isEmpty()) SupportingText("No changes yet.")
    detail.history.forEach { change ->
        RecordListItem(
            headline = changeLabel(change.action),
            overline = listOfNotNull(change.actor, formatDateTime(change.at)).joinToString(" · "),
            supporting = listOfNotNull(
                "Before: " + change.before.joinToString(" | ") { it.text }.ifEmpty { "none" },
                "After: " + change.after.joinToString(" | ") { it.text }.ifEmpty { "none" },
                change.note?.let { "Note: $it" },
            ).joinToString("\n"),
        )
    }
}
