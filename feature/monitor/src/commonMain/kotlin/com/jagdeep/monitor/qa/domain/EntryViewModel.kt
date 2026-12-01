package com.jagdeep.monitor.qa.domain

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.jagdeep.monitor.kit.AppResult
import com.jagdeep.monitor.kit.Loadable
import com.jagdeep.monitor.kit.toLoadable
import com.jagdeep.monitor.kit.UiText
import com.jagdeep.monitor.kit.toUiText
import com.jagdeep.monitor.kit.uiText
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class EntryUiState(
    val detail: Loadable<EntryDetail> = Loadable.Loading,
    /** The options chosen as the correct answers, by position (starts as the current answers). */
    val selected: Set<Int> = emptySet(),
    val note: String = "",
    val busy: Boolean = false,
    val message: UiText? = null,
) {
    /** A correction is offered when at least one option is chosen and the choice differs from the current answers. */
    val canCorrect: Boolean
        get() {
            val detail = detail.valueOrNull ?: return false
            return !busy && !detail.entry.retired && selected.isNotEmpty() && selected != detail.answerPositions.toSet()
        }
}

/**
 * One entry of the Q&A database: its question and options with the current answers, its problems, the same question
 * elsewhere and its history. The admin corrects the answers by choosing options (Cosmos stores the option's text),
 * retires it or restores it, each with an optional note; every change gives it a new revision for the apps.
 */
class EntryViewModel(private val id: String, private val repository: QaRepository) : ViewModel() {
    private val _state = MutableStateFlow(EntryUiState())
    val state: StateFlow<EntryUiState> = _state.asStateFlow()

    init {
        load()
    }

    fun load() {
        _state.update { it.copy(detail = Loadable.Loading) }
        viewModelScope.launch { show(repository.entry(id)) }
    }

    fun toggle(position: Int) = _state.update {
        it.copy(
            selected = if (position in
                it.selected
            ) {
                it.selected - position
            } else {
                it.selected + position
            },
            message = null,
        )
    }

    fun onNoteChange(note: String) = _state.update { it.copy(note = note.take(NOTE_MAX)) }

    fun correct() {
        if (!state.value.canCorrect) return
        val form = state.value
        _state.update { it.copy(busy = true, message = null) }
        viewModelScope.launch {
            val result = repository.correct(id, form.selected.sorted(), form.note)
            if (result is AppResult.Success) {
                show(
                    result,
                    uiText("Corrected. Apps get it at their next sync."),
                )
            } else {
                fail(result)
            }
        }
    }

    fun retire() = change("Retired. Apps remove it at their next sync.") { repository.retire(id, state.value.note) }

    fun restore() = change("Restored. Apps get it again at their next sync.") {
        repository.restore(id, state.value.note)
    }

    fun messageShown() = _state.update { it.copy(message = null) }

    private fun change(done: String, action: suspend () -> AppResult<Unit>) {
        if (state.value.busy) return
        _state.update { it.copy(busy = true, message = null) }
        viewModelScope.launch {
            when (val result = action()) {
                is AppResult.Success -> show(repository.entry(id), uiText(done))
                is AppResult.Failure -> fail(result)
            }
        }
    }

    private fun show(result: AppResult<EntryDetail>, message: UiText? = null) {
        _state.update {
            EntryUiState(
                detail = result.toLoadable(),
                selected = (result as? AppResult.Success)?.value?.answerPositions?.toSet().orEmpty(),
                message = message,
            )
        }
    }

    private fun fail(result: AppResult<*>) {
        val error = (result as? AppResult.Failure)?.error ?: return
        _state.update { it.copy(busy = false, message = error.toUiText()) }
    }

    private companion object {
        const val NOTE_MAX = 500
    }
}
