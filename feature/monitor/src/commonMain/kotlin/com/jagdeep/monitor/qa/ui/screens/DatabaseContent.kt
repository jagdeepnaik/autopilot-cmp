package com.jagdeep.monitor.qa.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jagdeep.monitor.qa.domain.Bank
import com.jagdeep.monitor.qa.domain.DatabaseViewModel
import com.jagdeep.monitor.qa.domain.EntryFilter
import com.jagdeep.monitor.qa.domain.EntrySummary
import com.jagdeep.monitor.qa.domain.ProblemKind
import com.jagdeep.monitor.qa.domain.bankLabel
import com.jagdeep.monitor.kit.BadgeTone
import com.jagdeep.monitor.kit.Choice
import com.jagdeep.monitor.kit.ChoiceChips
import com.jagdeep.monitor.kit.ContentSidePadding
import com.jagdeep.monitor.kit.EmptyState
import com.jagdeep.monitor.kit.ErrorState
import com.jagdeep.monitor.kit.ListDivider
import com.jagdeep.monitor.kit.LoadingState
import com.jagdeep.monitor.kit.PageControls
import com.jagdeep.monitor.kit.ReadableLazyColumn
import com.jagdeep.monitor.kit.RecordListItem
import com.jagdeep.monitor.kit.SearchField
import com.jagdeep.monitor.kit.StatusBadge
import com.jagdeep.monitor.kit.Loadable

/** The Q&A database: search by question text, filter by bank, status or problem, and open an entry to correct it. */
@Composable
internal fun DatabaseContent(viewModel: DatabaseViewModel, banks: List<Bank>, onOpenEntry: (String) -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    ReadableLazyColumn {
        item {
            SearchField(
                query = state.query,
                onQueryChange = viewModel::onQueryChange,
                label = "Search questions",
                modifier = Modifier.padding(horizontal = ContentSidePadding, vertical = 12.dp),
            )
        }
        item {
            ChoiceChips(
                label = "Show",
                choices = EntryFilter.entries.map { Choice(it, it.label) },
                selected = state.filter,
                onSelect = viewModel::setFilter,
            )
        }
        if (state.filter == EntryFilter.Problems) {
            item {
                ChoiceChips(
                    label = "Problem",
                    choices = listOf(Choice<ProblemKind?>(null, "Every problem (${state.countOf(null)})")) +
                        ProblemKind.entries.map { Choice<ProblemKind?>(it, "${it.label} (${state.countOf(it)})") },
                    selected = state.problem,
                    onSelect = viewModel::setProblem,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
        item { BankChips(banks, state.bank, viewModel::setBank) }
        when (val entries = state.entries) {
            Loadable.Loading -> item { LoadingState() }

            is Loadable.Failed -> item { ErrorState(entries.message, viewModel::refresh) }

            is Loadable.Loaded -> {
                if (entries.value.items.isEmpty()) {
                    item {
                        EmptyState(
                            title = if (state.filter ==
                                EntryFilter.Problems
                            ) {
                                "No problems found"
                            } else {
                                "No entries found"
                            },
                            message = if (state.query.isNotBlank()) "Try other words, or another bank." else null,
                        )
                    }
                }
                items(entries.value.items, key = { it.id }) { entry ->
                    EntryRow(entry) { onOpenEntry(entry.id) }
                    ListDivider()
                }
                item { PageControls(entries.value.info, viewModel::previousPage, viewModel::nextPage) }
            }
        }
    }
}

@Composable
private fun EntryRow(entry: EntrySummary, onClick: () -> Unit) {
    RecordListItem(
        headline = entry.question.take(QUESTION_PREVIEW).let {
            if (entry.question.length >
                QUESTION_PREVIEW
            ) {
                "$it…"
            } else {
                it
            }
        },
        overline = listOf(bankLabel(entry.bank), entry.module).filter(String::isNotBlank).joinToString(" · "),
        supporting = if (entry.answers.isEmpty()) {
            "No answer"
        } else {
            "Answer: " +
                entry.answers.joinToString(" | ") { it.text }
        },
        below = if (entry.retired || entry.authoritative || entry.problems.isNotEmpty()) {
            {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (entry.retired) StatusBadge("Retired", BadgeTone.Neutral)
                    if (entry.authoritative) StatusBadge("Checked", BadgeTone.Positive)
                    entry.problems.forEach { StatusBadge(it.label, BadgeTone.Negative) }
                }
            }
        } else {
            null
        },
        onClick = onClick,
    )
}

// Long questions are cut by length, so rows stay a steady height on every platform.
private const val QUESTION_PREVIEW = 160
