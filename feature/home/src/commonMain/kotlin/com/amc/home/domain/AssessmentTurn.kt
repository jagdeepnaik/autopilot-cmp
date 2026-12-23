package com.amc.home.domain

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * The assessment turn (owner decision, 4 December 2026): with routines in several browsers, one browser at a time
 * answers a graded assessment and saves its certificates, with its tab in front; the others queue, first come first
 * served. A run asks with [request] and lets go with [release]; a single run always gets it at once.
 */
class AssessmentTurn {
    data class State(val holder: String? = null, val queue: List<String> = emptyList())

    private val mutableState = MutableStateFlow(State())
    val state: StateFlow<State> = mutableState.asStateFlow()

    /** Asks for the turn; true when [run] holds it now, otherwise it waits in the queue. */
    fun request(run: String): Boolean {
        mutableState.update { current ->
            when {
                current.holder == null -> current.copy(holder = run, queue = current.queue - run)
                current.holder == run || run in current.queue -> current
                else -> current.copy(queue = current.queue + run)
            }
        }
        return state.value.holder == run
    }

    /** [run] is done with the turn, or leaves the queue; the next in line gets it. */
    fun release(run: String) = mutableState.update { current ->
        if (current.holder ==
            run
        ) {
            State(current.queue.firstOrNull(), current.queue.drop(1))
        } else {
            current.copy(queue = current.queue - run)
        }
    }

    fun holds(run: String) = state.value.holder == run

    /** Another run holds the turn now. */
    fun busyFor(run: String) = state.value.holder.let { it != null && it != run }

    /** 0 while [run] holds the turn, 1 for next in line, and so on; null when it isn't waiting. */
    fun place(run: String): Int? = state.value.let {
        if (it.holder ==
            run
        ) {
            0
        } else {
            it.queue.indexOf(run).takeIf { i -> i >= 0 }?.plus(1)
        }
    }
}
