package com.jagdeep.monitor.smy.domain

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.jagdeep.monitor.kit.AppResult
import com.jagdeep.monitor.kit.Loadable
import com.jagdeep.monitor.kit.toLoadable
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SmyListUiState(
    val query: String = "",
    val status: SmyStatus = SmyStatus.All,
    val sort: SmySort = SmySort.Progress,
    /** A [SmyComputer.id], or null for every computer. */
    val computer: String? = null,
    val page: Int = 1,
    val profiles: Loadable<SmyProfilePage> = Loadable.Loading,
    /** The last counts read, kept while a new page loads so the filter's labels don't flicker. */
    val counts: SmyCounts = SmyCounts(),
    /** As last read: whether every profile is shown (a reviewer), and the computers to filter by. */
    val everyone: Boolean = true,
    val computers: List<SmyComputer> = emptyList(),
)

/**
 * Every SMY profile, lowest progress first: search by name, filter by status, sort and page. Typing waits
 * [SEARCH_DELAY_MILLIS] before searching, so a word is searched once, not per letter.
 */
class SmyListViewModel(private val repository: SmyRepository) : ViewModel() {
    private val _state = MutableStateFlow(SmyListUiState())
    val state: StateFlow<SmyListUiState> = _state.asStateFlow()
    private var loading: Job? = null

    init {
        load()
    }

    fun onQueryChange(query: String) {
        _state.update { it.copy(query = query, page = 1) }
        load(delayMillis = SEARCH_DELAY_MILLIS)
    }

    fun setStatus(status: SmyStatus) = change { it.copy(status = status) }

    fun setSort(sort: SmySort) = change { it.copy(sort = sort) }

    fun setComputer(computer: String?) = change { it.copy(computer = computer) }

    fun nextPage() = goTo(state.value.page + 1)

    fun previousPage() = goTo(state.value.page - 1)

    fun refresh() = load()

    private fun change(transform: (SmyListUiState) -> SmyListUiState) {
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
            _state.update { it.copy(profiles = Loadable.Loading) }
            val s = state.value
            val result = repository.profiles(s.query.trim().ifEmpty { null }, s.status, s.sort, s.computer, s.page)
            val loaded = (result as? AppResult.Success)?.value
            _state.update { current ->
                current.copy(
                    profiles = result.toLoadable(),
                    counts = loaded?.counts ?: current.counts,
                    everyone = loaded?.everyone ?: current.everyone,
                    // The filter keeps its computers while one of them is chosen (the list then names only that one).
                    computers = loaded?.computers?.takeIf { current.computer == null } ?: current.computers,
                )
            }
        }
    }

    companion object {
        const val SEARCH_DELAY_MILLIS = 400L
    }
}

data class SmyProfileUiState(
    /** The list's summary while the profile loads, when it was listed. */
    val summary: SmyProfile? = null,
    val profile: Loadable<SmyProfile> = Loadable.Loading,
)

/** One profile: its summary and all ten modules. */
class SmyProfileViewModel(private val id: String, private val repository: SmyRepository) : ViewModel() {
    private val _state = MutableStateFlow(SmyProfileUiState(summary = repository.known(id)))
    val state: StateFlow<SmyProfileUiState> = _state.asStateFlow()
    private var loading: Job? = null

    init {
        load()
    }

    fun refresh() = load()

    private fun load() {
        loading?.cancel()
        _state.update { it.copy(profile = Loadable.Loading) }
        loading = viewModelScope.launch {
            val result = repository.profile(id)
            _state.update {
                it.copy(
                    profile = result.toLoadable(),
                    summary = (result as? AppResult.Success)?.value ?: it.summary,
                )
            }
        }
    }
}
