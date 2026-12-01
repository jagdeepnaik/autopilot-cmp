package com.jagdeep.monitor.qa.domain

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.jagdeep.monitor.kit.AppResult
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

data class CopiesUiState(
    /** Null for every bank. */
    val bank: String? = null,
    /** Null for every difference. */
    val kind: CopyKind? = null,
    val page: Int = 1,
    val items: Loadable<Paged<CopyItem>> = Loadable.Loading,
    /** Questions ([CopyItem.id]) being decided right now. */
    val busy: Set<String> = emptySet(),
    /** What the last decision did (shown once, as a toast), or why it failed. */
    val message: UiText? = null,
)

/**
 * The Q&A copies, as on the website (shared contract 06): the questions where the AutoPilot apps' answers differ from
 * Cosmos, with how many accounts give each answer (never which). The admin uses one of the answers or keeps Cosmos's;
 * the decision is sent once and the list then reloads, so a decided question leaves it. The app signs in only as the
 * admin, so every decision is the admin's and may replace a reviewer's.
 */
class CopiesViewModel(private val repository: QaRepository) : ViewModel() {
    private val _state = MutableStateFlow(CopiesUiState())
    val state: StateFlow<CopiesUiState> = _state.asStateFlow()
    private var loading: Job? = null

    init {
        load()
    }

    fun setBank(bank: String?) {
        _state.update { it.copy(bank = bank, page = 1) }
        load()
    }

    fun setKind(kind: CopyKind?) {
        _state.update { it.copy(kind = kind, page = 1) }
        load()
    }

    fun nextPage() = goTo(state.value.page + 1)

    fun previousPage() = goTo(state.value.page - 1)

    fun refresh() = load()

    /** Makes [answer] Cosmos's approved answer; every app receives it at its next sync. */
    fun useAnswer(item: CopyItem, answer: CopyAnswer, note: String?) = decide(
        item,
        answer.key,
        note,
        "Saved. Cosmos's approved answer is now this one, and every app receives it on its next sync.",
    )

    /** Keeps Cosmos's answer as it is; the decision is recorded with the question. */
    fun keepCosmos(item: CopyItem, note: String?) {
        if (item.cosmosAnswers == null) return
        decide(item, null, note, "Saved. Cosmos keeps its answer.")
    }

    fun messageShown() = _state.update { it.copy(message = null) }

    private fun goTo(page: Int) {
        if (page < 1) return
        _state.update { it.copy(page = page) }
        load()
    }

    private fun load() {
        loading?.cancel()
        val current = state.value
        _state.update { it.copy(items = Loadable.Loading) }
        loading = viewModelScope.launch {
            val result = repository.copies(current.bank, current.kind, current.page).toLoadable()
            _state.update { it.copy(items = result) }
        }
    }

    private fun decide(item: CopyItem, answerKey: String?, note: String?, done: String) {
        if (item.id in state.value.busy) return
        _state.update { it.copy(busy = it.busy + item.id, message = null) }
        viewModelScope.launch {
            val result = repository.decide(item, answerKey, note)
            _state.update {
                it.copy(
                    busy = it.busy - item.id,
                    message = when (result) {
                        is AppResult.Success -> uiText(done)
                        is AppResult.Failure -> result.error.toUiText()
                    },
                )
            }
            // Either way the list shows what Cosmos has now (a decided question leaves it).
            load()
        }
    }
}
