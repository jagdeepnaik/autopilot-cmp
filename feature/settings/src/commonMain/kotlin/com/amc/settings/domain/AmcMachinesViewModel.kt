package com.amc.settings.domain

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.amc.shared.amc.AmcAdmin
import com.amc.shared.amc.AmcAdminMachine
import com.amc.shared.amc.AmcAdminResult
import com.amc.shared.amc.AmcMachineStatus
import com.amc.shared.amc.AmcProblem
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class AmcMachinesUiState(
    /** Null shows every machine, waiting ones first. */
    val status: AmcMachineStatus? = null,
    val machines: List<AmcAdminMachine> = emptyList(),
    val total: Int = 0,
    val loading: Boolean = false,
    val problem: String? = null,
    /** Why the last approve or revoke didn't work (for example the account's machine limit). */
    val actionProblem: String? = null,
    val busy: Set<String> = emptySet(),
) {
    val canLoadMore: Boolean get() = machines.size < total && !loading
}

/** The admin's Machines page: computers waiting for approval first, then approve or revoke. */
class AmcMachinesViewModel(private val admin: AmcAdmin, private val pageSize: Int = 50) : ViewModel() {
    private val mutableState = MutableStateFlow(AmcMachinesUiState())
    val state = mutableState.asStateFlow()
    private val mutableMessages = Channel<String>(Channel.BUFFERED)
    val messages: Flow<String> = mutableMessages.receiveAsFlow()
    private var loadJob: Job? = null

    init {
        reload()
    }

    fun updateStatus(status: AmcMachineStatus?) {
        if (status == state.value.status) return
        mutableState.update { it.copy(status = status) }
        reload()
    }

    fun reload() = load(page = 1)

    fun loadMore() {
        if (state.value.canLoadMore) load(page = state.value.machines.size / pageSize + 1)
    }

    private fun load(page: Int) {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            mutableState.update { it.copy(loading = true, problem = null) }
            val result = safely { admin.machines(state.value.status, page, pageSize) }
            mutableState.update { state ->
                when (result) {
                    is AmcAdminResult.Done -> state.copy(
                        loading = false,
                        total = result.value.total,
                        machines = pendingFirst(
                            if (page ==
                                1
                            ) {
                                result.value.items
                            } else {
                                (state.machines + result.value.items).distinctBy { it.id }
                            },
                        ),
                    )

                    is AmcAdminResult.Failed -> state.copy(
                        loading = false,
                        problem = amcProblemText(result.problem, "load the machines"),
                    )
                }
            }
        }
    }

    fun approve(machine: AmcAdminMachine) = act(machine) {
        when (val result = safely { admin.approveMachine(machine.id) }) {
            is AmcAdminResult.Done -> {
                replace(result.value)
                mutableMessages.send("Approved ${machine.label.ifBlank { "the computer" }}.")
            }

            is AmcAdminResult.Failed -> mutableState.update {
                it.copy(
                    actionProblem =
                    if (result.problem ==
                        AmcProblem.Conflict
                    ) {
                        limitReached(machine)
                    } else {
                        amcProblemText(result.problem, "approve the computer")
                    },
                )
            }
        }
    }

    /** Ends that computer's app sessions and browser links for the account at once (the screen confirms first). */
    fun revoke(machine: AmcAdminMachine) = act(machine) {
        when (val result = safely { admin.revokeMachine(machine.id) }) {
            is AmcAdminResult.Done -> {
                replace(result.value)
                mutableMessages.send("Revoked ${machine.label.ifBlank { "the computer" }}. It's signed out now.")
            }

            is AmcAdminResult.Failed -> mutableState.update {
                it.copy(actionProblem = amcProblemText(result.problem, "revoke the computer"))
            }
        }
    }

    fun dismissActionProblem() = mutableState.update { it.copy(actionProblem = null) }

    private fun act(machine: AmcAdminMachine, action: suspend () -> Unit) {
        if (machine.id in state.value.busy) return
        mutableState.update { it.copy(busy = it.busy + machine.id, actionProblem = null) }
        viewModelScope.launch {
            try {
                action()
            } finally {
                mutableState.update { it.copy(busy = it.busy - machine.id) }
            }
        }
    }

    private fun replace(machine: AmcAdminMachine) = mutableState.update { state ->
        // The reply may leave out the account; keep the one already shown.
        state.copy(
            machines = pendingFirst(
                state.machines.map { old ->
                    if (old.id != machine.id) {
                        old
                    } else {
                        machine.copy(
                            accountId = machine.accountId ?: old.accountId,
                            accountName =
                            machine.accountName ?: old.accountName,
                            accountEmail = machine.accountEmail ?: old.accountEmail,
                        )
                    }
                },
            ),
        )
    }

    private fun limitReached(machine: AmcAdminMachine): String {
        val owner = machine.accountName?.let { "$it's account" } ?: "This account"
        return "$owner already has its limit of approved computers. Raise its machine limit on the Accounts page, or " +
            "revoke another of its computers first."
    }

    private companion object {
        val ORDER = listOf(AmcMachineStatus.Pending, AmcMachineStatus.Approved, AmcMachineStatus.Revoked)

        /** Waiting computers first; the server's order is kept within each status. */
        fun pendingFirst(machines: List<AmcAdminMachine>) = machines.sortedBy {
            ORDER.indexOf(it.status).let { index ->
                if (index <
                    0
                ) {
                    ORDER.size
                } else {
                    index
                }
            }
        }
    }
}
