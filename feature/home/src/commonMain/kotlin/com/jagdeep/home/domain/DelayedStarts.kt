package com.jagdeep.home.domain

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** A routine waiting to start in one browser at [at] (epoch milliseconds). */
data class DelayedStart(val id: String, val routine: Routine, val browser: String, val browserName: String, val at: Long)

/**
 * Starts a browser routine after a delay, once (owner request, 4 December 2026: with several browsers, each can start
 * now, in 30 minutes or in an hour). A browser that isn't connected or is busy when its time comes is waited for up to
 * [WAIT_MILLIS], checked every [CHECK_MILLIS]; then the start is skipped and the person is told.
 */
class DelayedStarts(
    private val scope: CoroutineScope,
    private val now: () -> Long,
    private val newId: () -> String,
    /** Whether [browser] is connected and runs nothing now. */
    private val ready: (browser: String) -> Boolean,
    /** Starts the routine in the browser, unattended; returns why it couldn't, or null. */
    private val start: (routine: Routine, browser: String) -> String?,
    private val tell: (String) -> Unit,
) {
    private val mutablePending = MutableStateFlow(emptyList<DelayedStart>())
    private val jobs = mutableMapOf<String, Job>()

    /** Every start still waiting, soonest first. */
    val pending: StateFlow<List<DelayedStart>> = mutablePending.asStateFlow()

    /** [browser] has a start waiting. */
    fun waiting(browser: String) = mutablePending.value.any { it.browser == browser }

    fun schedule(routine: Routine, browser: String, browserName: String, delayMillis: Long): DelayedStart {
        val item = DelayedStart(newId(), routine, browser, browserName, now() + delayMillis)
        mutablePending.update { list -> (list + item).sortedBy { it.at } }
        jobs[item.id] = scope.launch {
            delay(delayMillis)
            var waited = 0L
            while (!ready(browser)) {
                if (waited >= WAIT_MILLIS) {
                    finish(item)
                    tell("${routine.name} didn't start in ${browserName}: that browser wasn't connected and free for ${WAIT_MILLIS / 60_000} minutes.")
                    return@launch
                }
                delay(CHECK_MILLIS)
                waited += CHECK_MILLIS
            }
            finish(item)
            val refusal = start(routine, browser)
            tell(if (refusal == null) "Started ${routine.name} in $browserName." else "${routine.name} didn't start in $browserName: $refusal")
        }
        return item
    }

    fun cancel(id: String) {
        jobs.remove(id)?.cancel()
        mutablePending.update { list -> list.filterNot { it.id == id } }
    }

    private fun finish(item: DelayedStart) {
        jobs.remove(item.id)
        mutablePending.update { list -> list - item }
    }

    companion object {
        /** At most a day ahead. */
        const val MAX_MINUTES = 24 * 60

        /**
         * A delay typed by the person, in minutes (owner request, 4 December 2026: any time, not fixed choices). Empty or
         * 0 is now; "45" or "45m" is minutes; "1:30", "1h30" or "1.5h" is hours and minutes; "2h" is hours. Null when it
         * can't be read or is more than a day.
         */
        fun parseDelay(text: String): Int? {
            val clean = text.trim().lowercase().replace(" ", "").removeSuffix("min").removeSuffix("m")
            if (clean.isEmpty()) return 0
            val minutes = Regex("""(\d{1,4})""").matchEntire(clean)?.let { it.groupValues[1].toInt() }
                ?: Regex("""(\d{1,2})[:h](\d{1,2})""").matchEntire(clean)?.let { m ->
                    m.groupValues[2].toInt().takeIf { it < 60 }?.let { m.groupValues[1].toInt() * 60 + it } }
                ?: Regex("""(\d{1,2})(?:\.(\d))?h""").matchEntire(clean)?.let { m ->
                    m.groupValues[1].toInt() * 60 + (m.groupValues[2].ifEmpty { "0" }.toInt() * 6) }
            return minutes?.takeIf { it in 0..MAX_MINUTES }
        }

        /** "now", "45 min", "1 h 30 min". */
        fun delayText(minutes: Int): String = when {
            minutes <= 0 -> "now"
            minutes < 60 -> "$minutes min"
            minutes % 60 == 0 -> "${minutes / 60} h"
            else -> "${minutes / 60} h ${minutes % 60} min"
        }
        const val WAIT_MILLIS = 10 * 60_000L
        const val CHECK_MILLIS = 10_000L
    }
}
