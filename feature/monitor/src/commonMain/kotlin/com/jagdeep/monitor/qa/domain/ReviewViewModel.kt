package com.jagdeep.monitor.qa.domain

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.jagdeep.monitor.kit.AppResult
import com.jagdeep.monitor.kit.getOrNull
import com.jagdeep.monitor.kit.Paged
import com.jagdeep.monitor.kit.Loadable
import com.jagdeep.monitor.kit.toLoadable
import com.jagdeep.monitor.kit.UiText
import com.jagdeep.monitor.kit.toUiText
import com.jagdeep.monitor.kit.uiText
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ReviewUiState(
    val status: ReviewStatus = ReviewStatus.Pending,
    /** Null for every bank. */
    val bank: String? = null,
    val banks: List<Bank> = emptyList(),
    val page: Int = 1,
    val submissions: Loadable<Paged<Submission>> = Loadable.Loading,
    /** Submissions being approved or rejected right now. */
    val busy: Set<String> = emptySet(),
    /** What the last action did (shown once, as a toast), or why it failed. */
    val message: UiText? = null,
)

/**
 * Q&A review, as on the website: the submissions of one status (waiting first), one bank or all, a page at a time.
 * Approving or rejecting is sent once; the list then reloads, so it shows what Cosmos has now.
 */
class ReviewViewModel(private val repository: QaRepository) : ViewModel() {
    private val _state = MutableStateFlow(ReviewUiState())
    val state: StateFlow<ReviewUiState> = _state.asStateFlow()
    private var loading: Job? = null

    init {
        viewModelScope.launch {
            repository.banks().getOrNull()?.let { banks -> _state.update { it.copy(banks = banks) } }
        }
        load()
    }

    fun setStatus(status: ReviewStatus) {
        _state.update { it.copy(status = status, page = 1) }
        load()
    }

    fun setBank(bank: String?) {
        _state.update { it.copy(bank = bank, page = 1) }
        load()
    }

    fun nextPage() = goTo(state.value.page + 1)

    fun previousPage() = goTo(state.value.page - 1)

    fun refresh() = load()

    fun approve(id: String) = act(id, "Approved. Apps get it at their next sync.") { repository.approve(id) }

    fun reject(id: String, reason: String?) = act(id, "Rejected.") { repository.reject(id, reason) }

    fun messageShown() = _state.update { it.copy(message = null) }

    private fun goTo(page: Int) {
        if (page < 1) return
        _state.update { it.copy(page = page) }
        load()
    }

    private fun load() {
        loading?.cancel()
        val current = state.value
        _state.update { it.copy(submissions = Loadable.Loading) }
        loading = viewModelScope.launch {
            val result = repository.submissions(current.status, current.bank, current.page).toLoadable()
            _state.update { it.copy(submissions = result) }
        }
    }

    private fun act(id: String, done: String, action: suspend () -> AppResult<Unit>) {
        if (id in state.value.busy) return
        _state.update { it.copy(busy = it.busy + id, message = null) }
        viewModelScope.launch {
            val result = action()
            _state.update {
                it.copy(
                    busy = it.busy - id,
                    message = when (result) {
                        is AppResult.Success -> uiText(done)
                        is AppResult.Failure -> result.error.toUiText()
                    },
                )
            }
            // Either way the list shows what Cosmos has now (another admin session may have decided first).
            load()
        }
    }
}
