package com.amc.home.domain

import com.amc.home.domain.amc.LiveRunStatus
import com.amc.home.domain.amc.LiveRuns
import com.amc.home.domain.amc.NoLiveRuns
import com.amc.home.domain.amc.WAITING_PHASE
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@OptIn(kotlin.uuid.ExperimentalUuidApi::class)
private fun randomRunClientId(): String = kotlin.uuid.Uuid.random().toString()

/**
 * A routine waiting to start in one browser at [at] (epoch milliseconds). [clientId] is its run's UUID on AMC while it
 * waits ("Starts set for later"); an SMY run that starts from it keeps the same id.
 */
data class DelayedStart(
    val id: String,
    val routine: Routine,
    val browser: String,
    val browserName: String,
    val at: Long,
    val clientId: String = id,
    /** Who is signed in to the course there, read when Start was pressed; null until known. */
    val profileName: String? = null,
)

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
    /**
     * Starts the routine in the browser, unattended, handing it the waiting run's [runClientId]; returns why it
     * couldn't, or null.
     */
    private val start: (routine: Routine, browser: String, runClientId: String) -> String?,
    private val tell: (String) -> Unit,
    /** Shows each waiting start on the account's phones (09_LIVE_ASSESSMENT_API.md, "Starts set for later"). */
    private val liveRuns: LiveRuns = NoLiveRuns,
    private val newClientId: () -> String = ::randomRunClientId,
    /** Reads who is signed in to the course in a browser, without starting anything; null when it can't tell. */
    private val identify: suspend (browser: String) -> String? = { null },
) {
    private val mutablePending = MutableStateFlow(emptyList<DelayedStart>())
    private val jobs = mutableMapOf<String, Job>()

    /** Every start still waiting, soonest first. */
    val pending: StateFlow<List<DelayedStart>> = mutablePending.asStateFlow()

    /** [browser] has a start waiting. */
    fun waiting(browser: String) = mutablePending.value.any { it.browser == browser }

    fun schedule(routine: Routine, browser: String, browserName: String, delayMillis: Long): DelayedStart {
        val item = DelayedStart(newId(), routine, browser, browserName, now() + delayMillis, newClientId())
        mutablePending.update { list -> (list + item).sortedBy { it.at } }
        report(item)
        jobs[item.id] = launchStart(item, delayMillis)
        if (routine is CourseAutomationRoutine && delayMillis > 0) learnProfile(item.id, browser)
        return item
    }

    /** Reads the signed-in person now (owner request, 5 December 2026), for this list and the phones. */
    private fun learnProfile(id: String, browser: String) = scope.launch {
        val name = identify(browser) ?: return@launch
        val updated = mutablePending.value.firstOrNull { it.id == id }?.copy(profileName = name) ?: return@launch
        mutablePending.update { list -> list.map { if (it.id == id) updated else it } }
        report(updated)
    }

    /**
     * Moves a waiting start to [delayMillis] from now (0: start now), keeping its id and its run on the phones (owner
     * request, 5 December 2026: change the time from the running screen). Null when it is no longer waiting.
     */
    fun reschedule(id: String, delayMillis: Long): DelayedStart? {
        val old = mutablePending.value.firstOrNull { it.id == id } ?: return null
        jobs.remove(id)?.cancel()
        val item = old.copy(at = now() + delayMillis)
        mutablePending.update { list -> (list.filterNot { it.id == id } + item).sortedBy { it.at } }
        report(item)
        jobs[item.id] = launchStart(item, delayMillis)
        return item
    }

    /** Reported once; AmcLiveRuns repeats it every minute and after a lost connection, until it starts or ends. */
    private fun report(item: DelayedStart) {
        liveRoutine(item.routine)?.let { kind ->
            liveRuns.report(
                LiveRunStatus(
                    item.clientId,
                    kind,
                    WAITING_PHASE,
                    refreshAllowed = false,
                    browser = item.browserName,
                    profileName = item.profileName,
                    startsAt = item.at,
                ),
            )
        }
    }

    private fun launchStart(item: DelayedStart, delayMillis: Long) = scope.launch {
        val routine = item.routine
        val browser = item.browser
        val browserName = item.browserName
        delay(delayMillis)
        var waited = 0L
        while (!ready(browser)) {
            if (waited >= WAIT_MILLIS) {
                finish(item)
                endLive(item)
                tell(
                    "${routine.name} didn't start in $browserName: that browser wasn't connected and free for ${WAIT_MILLIS / 60_000} minutes.",
                )
                return@launch
            }
            delay(CHECK_MILLIS)
            waited += CHECK_MILLIS
        }
        finish(item)
        val refusal = start(routine, browser, item.clientId)
        // An SMY run moves the same run on (PageController takes the handed id); other routines don't report
        // runs to AMC, and a start that didn't happen ends, so the phones don't keep a stale waiting card.
        if (refusal != null || !continuesLiveRun(routine)) endLive(item)
        tell(
            if (refusal ==
                null
            ) {
                "Started ${routine.name} in $browserName."
            } else {
                "${routine.name} didn't start in $browserName: $refusal"
            },
        )
    }

    fun cancel(id: String) {
        jobs.remove(id)?.cancel()
        val item = mutablePending.value.firstOrNull { it.id == id }
        mutablePending.update { list -> list.filterNot { it.id == id } }
        item?.let(::endLive)
    }

    private fun endLive(item: DelayedStart) {
        if (liveRoutine(item.routine) != null) liveRuns.end(item.clientId)
    }

    private fun finish(item: DelayedStart) {
        jobs.remove(item.id)
        mutablePending.update { list -> list.filterNot { it.id == item.id } }
    }

    companion object {
        /** The contract's `routine` for a run of [routine]; null for routines that never run in a browser tab. */
        fun liveRoutine(routine: Routine): String? = when (routine) {
            is CourseAutomationRoutine -> "smy"
            is DgsELearningRoutine -> "dgs"
            is OceanTGRoutine -> "olp"
            is ScrollClickRoutine, is ClickRoutine -> null
        }

        /** Only SMY runs report to AMC while they run, so only they carry a waiting run on. */
        fun continuesLiveRun(routine: Routine) = routine is CourseAutomationRoutine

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
                    m.groupValues[2].toInt().takeIf { it < 60 }?.let { m.groupValues[1].toInt() * 60 + it }
                }
                ?: Regex("""(\d{1,2})(?:\.(\d))?h""").matchEntire(clean)?.let { m ->
                    m.groupValues[1].toInt() * 60 + (m.groupValues[2].ifEmpty { "0" }.toInt() * 6)
                }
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
