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
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jagdeep.monitor.kit.formatDateTime
import com.jagdeep.monitor.qa.domain.Bank
import com.jagdeep.monitor.qa.domain.ReviewStatus
import com.jagdeep.monitor.qa.domain.ReviewViewModel
import com.jagdeep.monitor.qa.domain.Submission
import com.jagdeep.monitor.qa.domain.bankLabel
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

/** Q&A review: answers AutoPilot apps learned, to approve or reject; a disagreement shows AMC's answer beside it. */
@Composable
internal fun ReviewContent(viewModel: ReviewViewModel, onOpenEntry: (String) -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val toasts = LocalToastManager.current
    LaunchedEffect(state.message) {
        state.message?.let {
            toasts.show(it.asString())
            viewModel.messageShown()
        }
    }
    var rejecting by remember { mutableStateOf<Submission?>(null) }
    ReadableLazyColumn {
        item {
            ChoiceChips(
                label = "Status",
                choices = ReviewStatus.entries.map { Choice(it, it.label) },
                selected = state.status,
                onSelect = viewModel::setStatus,
                modifier = Modifier.padding(top = 12.dp),
            )
        }
        item { BankChips(state.banks, state.bank, viewModel::setBank) }
        when (val submissions = state.submissions) {
            Loadable.Loading -> item { LoadingState() }

            is Loadable.Failed -> item { ErrorState(submissions.message, viewModel::refresh) }

            is Loadable.Loaded -> {
                if (submissions.value.items.isEmpty()) {
                    item {
                        EmptyState(
                            title = if (state.status == ReviewStatus.Pending) "Nothing to review" else "None here",
                            message = if (state.status == ReviewStatus.Pending) {
                                "New answers from AutoPilot apps appear here."
                            } else {
                                null
                            },
                            actionLabel = "Check again",
                            onAction = viewModel::refresh,
                        )
                    }
                }
                items(submissions.value.items, key = { it.id }) { submission ->
                    SubmissionItem(
                        submission = submission,
                        busy = submission.id in state.busy,
                        onApprove = { viewModel.approve(submission.id) },
                        onReject = { rejecting = submission },
                        onOpenEntry = onOpenEntry,
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
                item {
                    PageControls(submissions.value.info, viewModel::previousPage, viewModel::nextPage)
                }
            }
        }
    }
    rejecting?.let { submission ->
        var reason by remember(submission.id) { mutableStateOf("") }
        ConfirmDialog(
            title = "Reject this answer?",
            text = if (submission.conflict != null) {
                "Apps keep AMC's answer; the computer that sent this one gets AMC's back at its next sync."
            } else {
                "It is not added to AMC. The app that sent it keeps its own copy."
            },
            confirmLabel = "Reject",
            destructive = true,
            onConfirm = {
                rejecting = null
                viewModel.reject(submission.id, reason)
            },
            onDismiss = { rejecting = null },
        ) {
            OutlinedTextField(
                value = reason,
                onValueChange = { reason = it.take(500) },
                label = { Text("Reason (optional)") },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
internal fun BankChips(banks: List<Bank>, selected: String?, onSelect: (String?) -> Unit) {
    if (banks.isEmpty()) return
    ChoiceChips(
        label = "Bank",
        choices = listOf(Choice<String?>(null, "All banks")) + banks.map { Choice<String?>(it.key, it.label) },
        selected = selected,
        onSelect = onSelect,
        modifier = Modifier.padding(vertical = 4.dp),
    )
}

@Composable
private fun SubmissionItem(
    submission: Submission,
    busy: Boolean,
    onApprove: () -> Unit,
    onReject: () -> Unit,
    onOpenEntry: (String) -> Unit,
) {
    val submitted = positionsOf(submission.options, listOf(submission.answer))
    val approved = submission.conflict?.let { positionsOf(submission.options, it.approvedAnswers) }.orEmpty()
    val marks = submission.options.associate { option ->
        option.position to listOfNotNull(
            OptionMark("Submitted", BadgeTone.Attention).takeIf { option.position in submitted },
            OptionMark("AMC has", BadgeTone.Positive).takeIf { option.position in approved },
        )
    }
    Column(
        Modifier.fillMaxWidth().padding(horizontal = ContentSidePadding, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val shown = if (submission.autoAccepted) ReviewStatus.AutoAccepted else submission.status
            StatusBadge(shown.label, shown.tone())
            if (submission.conflict != null) StatusBadge("Disagrees with AMC", BadgeTone.Negative)
        }
        Text(
            listOf(bankLabel(submission.bank), submission.bankName, submission.module).filter(String::isNotBlank)
                .joinToString(" · "),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        QuestionBlock(submission.question, submission.options, marks)
        if (submitted.isEmpty()) {
            Text(
                "Submitted answer: “${submission.answer.text}” (not among the options)",
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        Text(
            listOfNotNull(
                submission.submitter?.let { "From $it" },
                formatDateTime(submission.submittedAt),
                submission.appVersion?.let { "AutoPilot $it" },
            ).joinToString(" · "),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        submission.rejectionReason?.let {
            Text(
                "Reason: $it",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        val conflict = submission.conflict
        val waiting = submission.status == ReviewStatus.Pending || submission.status == ReviewStatus.Conflict
        // An answer AMC added on its own can be opened too, to correct or retire it.
        val entry = conflict?.entryId ?: submission.entryId?.takeIf { submission.autoAccepted }
        if (waiting || entry != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (waiting) {
                    Button(onClick = onApprove, enabled = !busy) { Text("Approve") }
                    OutlinedButton(onClick = onReject, enabled = !busy) { Text("Reject") }
                }
                if (entry != null) TextButton(onClick = { onOpenEntry(entry) }) { Text("Open entry") }
            }
        }
    }
}

internal fun ReviewStatus.tone(): BadgeTone = when (this) {
    ReviewStatus.Pending -> BadgeTone.Attention
    ReviewStatus.Conflict -> BadgeTone.Negative
    ReviewStatus.Approved, ReviewStatus.AutoAccepted -> BadgeTone.Positive
    ReviewStatus.Rejected -> BadgeTone.Neutral
    ReviewStatus.AlreadyKnown -> BadgeTone.Info
}
