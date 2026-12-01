package com.jagdeep.monitor.qa.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jagdeep.monitor.kit.formatDateTime
import com.jagdeep.monitor.qa.domain.Bank
import com.jagdeep.monitor.qa.domain.CopiesViewModel
import com.jagdeep.monitor.qa.domain.CopyAnswer
import com.jagdeep.monitor.qa.domain.CopyItem
import com.jagdeep.monitor.qa.domain.CopyKind
import com.jagdeep.monitor.qa.domain.bankLabel
import com.jagdeep.monitor.qa.domain.decisionText
import com.jagdeep.monitor.qa.ui.components.OptionMark
import com.jagdeep.monitor.qa.ui.components.QuestionBlock
import com.jagdeep.monitor.qa.ui.util.positionsOf
import com.jagdeep.monitor.kit.BadgeTone
import com.jagdeep.monitor.kit.Choice
import com.jagdeep.monitor.kit.ChoiceChips
import com.jagdeep.monitor.kit.ConfirmDialog
import com.jagdeep.monitor.kit.ContentSidePadding
import com.jagdeep.monitor.kit.EmptyState
import com.jagdeep.monitor.kit.ErrorState
import com.jagdeep.monitor.kit.LoadingState
import com.jagdeep.ui.components.LocalToastManager
import com.jagdeep.monitor.kit.PageControls
import com.jagdeep.monitor.kit.ReadableLazyColumn
import com.jagdeep.monitor.kit.StatusBadge
import com.jagdeep.monitor.kit.Loadable

/** A decision waiting for the admin's confirmation: [answer] null keeps Cosmos's answer. */
private data class PendingDecision(val item: CopyItem, val answer: CopyAnswer?)

/**
 * The Q&A copies (shared contract 06): the questions where the AutoPilot apps' answers differ from Cosmos, with how
 * many accounts give each answer, never which. Using an answer makes it Cosmos's approved answer, which every app
 * receives at its next sync; keeping Cosmos's answer records the decision.
 */
@Composable
internal fun CopiesContent(viewModel: CopiesViewModel, banks: List<Bank>) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val toasts = LocalToastManager.current
    LaunchedEffect(state.message) {
        state.message?.let {
            toasts.show(it.asString())
            viewModel.messageShown()
        }
    }
    var pending by remember { mutableStateOf<PendingDecision?>(null) }
    ReadableLazyColumn {
        item {
            ChoiceChips(
                label = "Show",
                choices = listOf(Choice<CopyKind?>(null, "Every difference")) +
                    CopyKind.entries.map { Choice<CopyKind?>(it, it.label) },
                selected = state.kind,
                onSelect = viewModel::setKind,
                modifier = Modifier.padding(top = 12.dp),
            )
        }
        item { BankChips(banks, state.bank, viewModel::setBank) }
        when (val items = state.items) {
            Loadable.Loading -> item { LoadingState() }

            is Loadable.Failed -> item { ErrorState(items.message, viewModel::refresh) }

            is Loadable.Loaded -> {
                if (items.value.items.isEmpty()) {
                    val filtered = state.bank != null || state.kind != null
                    item {
                        EmptyState(
                            title = "No differences to review",
                            message = if (filtered) {
                                "No differences match these filters."
                            } else {
                                "Every app's answers agree with Cosmos."
                            },
                            actionLabel = "Check again",
                            onAction = viewModel::refresh,
                        )
                    }
                }
                items(items.value.items, key = { it.id }) { copy ->
                    CopyItemView(
                        item = copy,
                        busy = copy.id in state.busy,
                        onUseAnswer = { pending = PendingDecision(copy, it) },
                        onKeepCosmos = { pending = PendingDecision(copy, null) },
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
                item { PageControls(items.value.info, viewModel::previousPage, viewModel::nextPage) }
            }
        }
    }
    pending?.let { decision ->
        var note by remember(decision) { mutableStateOf("") }
        val answer = decision.answer
        ConfirmDialog(
            title = if (answer != null) "Use this answer?" else "Keep Cosmos's answer?",
            text = if (answer != null) {
                "Cosmos's approved answer to this question becomes “${answer.text}”, and every app receives it " +
                    "on its next sync."
            } else {
                "Cosmos's approved answer stays as it is. The decision is recorded with the question."
            },
            confirmLabel = if (answer != null) "Use this answer" else "Keep Cosmos's answer",
            onConfirm = {
                pending = null
                if (answer != null) {
                    viewModel.useAnswer(decision.item, answer, note)
                } else {
                    viewModel.keepCosmos(decision.item, note)
                }
            },
            onDismiss = { pending = null },
        ) {
            OutlinedTextField(
                value = note,
                onValueChange = { note = it.take(500) },
                label = { Text("Note (optional)") },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun CopyItemView(item: CopyItem, busy: Boolean, onUseAnswer: (CopyAnswer) -> Unit, onKeepCosmos: () -> Unit) {
    val cosmos = item.cosmosAnswers
    val cosmosPositions = cosmos?.let { positionsOf(item.options, it) }.orEmpty()
    val marks = item.options.associate { option ->
        option.position to listOfNotNull(
            OptionMark("Cosmos has", BadgeTone.Positive).takeIf { option.position in cosmosPositions },
        )
    }
    Column(
        Modifier.fillMaxWidth().padding(horizontal = ContentSidePadding, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        val decision = item.decision
        if (cosmos == null || decision != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (cosmos == null) StatusBadge("No Cosmos answer yet", BadgeTone.Attention)
                if (decision != null) {
                    StatusBadge(
                        if (decision.byAdmin) "Decided by the admin" else "Decided by a reviewer",
                        BadgeTone.Info,
                    )
                }
            }
        }
        Text(
            listOf(bankLabel(item.bank), item.bankName, item.module).filter(String::isNotBlank).joinToString(" · "),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        QuestionBlock(item.question, item.options, marks)
        Text(
            "Cosmos's answer: " + when {
                cosmos == null -> "No Cosmos answer yet"
                cosmos.isEmpty() -> "None"
                else -> cosmos.joinToString(", ") { it.text }
            },
            style = MaterialTheme.typography.bodyMedium,
        )
        item.decisionText()?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(
            "Answers in the copies",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        item.answers.forEach { answer ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(answer.text, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                    Text(
                        "${plural(answer.accounts, "account", "accounts")} · ${answer.confirmed} confirmed",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Button(onClick = { onUseAnswer(answer) }, enabled = !busy) { Text("Use this answer") }
            }
        }
        Text(
            listOfNotNull(
                plural(item.accounts, "account", "accounts"),
                formatDateTime(item.lastSeenAt)?.let { "last sent $it" },
            ).joinToString(" · "),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (cosmos != null) {
            OutlinedButton(onClick = onKeepCosmos, enabled = !busy) { Text("Keep Cosmos's answer") }
        }
    }
}

private fun plural(count: Int, one: String, many: String) = "$count ${if (count == 1) one else many}"
