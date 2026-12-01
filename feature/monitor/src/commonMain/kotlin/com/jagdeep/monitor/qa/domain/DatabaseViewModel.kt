package com.jagdeep.monitor.qa.domain

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.jagdeep.monitor.kit.AppResult
import com.jagdeep.monitor.kit.map
import com.jagdeep.monitor.kit.Paged
import com.jagdeep.monitor.kit.Loadable
import com.jagdeep.monitor.kit.toLoadable
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Which entries the Q&A database shows: all of them, only approved ones, only retired ones, or only problems. */
enum class EntryFilter(val label: String) { All("All"), Approved("Approved"), Retired("Retired"), Problems("Problems") }

data class DatabaseUiState(
    val query: String = "",
    val bank: String? = null,
    val filter: EntryFilter = EntryFilter.All,
    /** With [EntryFilter.Problems]: one kind, or null for every kind. */
    val problem: ProblemKind? = null,
    val page: Int = 1,
    val entries: Loadable<Paged<EntrySummary>> = Loadable.Loading,
    /** Problem counts per bank, read with the problems list. */
    val problemCounts: List<BankProblems> = emptyList(),
) {
    /** The problem entries for the bank shown (all banks added up when none is chosen). */
    fun countOf(kind: ProblemKind?): Long = problemCounts
        .filter { bank == null || it.bank == bank }
        .sumOf { if (kind == null) it.problemEntries else it.kinds[kind] ?: 0 }
}

/**
 * The Q&A database: search every bank's entries by question text, or list the entries with problems; open one to
 * correct it. Typing waits [SEARCH_DELAY_MILLIS] before searching, so a word is searched once, not per letter.
 */
class DatabaseViewModel(private val repository: QaRepository) : ViewModel() {
    private val _state = MutableStateFlow(DatabaseUiState())
    val state: StateFlow<DatabaseUiState> = _state.asStateFlow()
    private var loading: Job? = null

    init {
        load()
    }

    fun onQueryChange(query: String) {
        _state.update { it.copy(query = query, page = 1) }
        load(delayMillis = SEARCH_DELAY_MILLIS)
    }

    fun setBank(bank: String?) = change { it.copy(bank = bank) }

    fun setFilter(filter: EntryFilter) = change { it.copy(filter = filter, problem = null) }

    fun setProblem(problem: ProblemKind?) = change { it.copy(problem = problem) }

    fun nextPage() = goTo(state.value.page + 1)

    fun previousPage() = goTo(state.value.page - 1)

    fun refresh() = load()

    private fun change(transform: (DatabaseUiState) -> DatabaseUiState) {
        _state.update { transform(it).copy(page = 1) }
        load()
    }

    private fun goTo(page: Int) {
        if (page < 1) return
        _state.update { it.copy(page = page) }
        load()
    }

    private fun load(delayMillis: Long = 0) {
        loading?.cancel()
        loading = viewModelScope.launch {
            if (delayMillis > 0) delay(delayMillis)
            _state.update { it.copy(entries = Loadable.Loading) }
            val s = state.value
            if (s.filter == EntryFilter.Problems) {
                val result = repository.problems(s.bank, s.problem, s.page)
                _state.update { current ->
                    current.copy(
                        entries = result.map { it.entries }.toLoadable(),
                        problemCounts = (result as? AppResult.Success)?.value?.banks
                            ?: current.problemCounts,
                    )
                }
            } else {
                val retired = when (s.filter) {
                    EntryFilter.Approved -> false
                    EntryFilter.Retired -> true
                    else -> null
                }
                val result = repository.search(s.bank, s.query.trim().ifEmpty { null }, null, retired, s.page)
                _state.update { it.copy(entries = result.toLoadable()) }
            }
        }
    }

    companion object {
        const val SEARCH_DELAY_MILLIS = 400L
    }
}
