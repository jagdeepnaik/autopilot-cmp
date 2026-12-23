package com.amc.home.domain

import com.amc.autopilot.automation.ControlPress
import com.amc.autopilot.automation.DesktopAutomation
import com.amc.autopilot.automation.InputAccess
import com.amc.autopilot.automation.ScreenPoint
import com.amc.logger.Log
import com.amc.shared.diagnostics.NoRunLog
import com.amc.shared.diagnostics.RunLog
import com.amc.shared.diagnostics.RunLogLevel
import com.amc.shared.diagnostics.RunLogSource
import com.amc.shared.diagnostics.error
import com.amc.shared.history.RunHistoryStore
import com.amc.shared.history.RunOutcome
import com.amc.shared.history.RunRecord
import com.amc.shared.live.LiveLog
import com.amc.shared.live.LiveSource
import com.amc.shared.live.NoLiveLog
import com.amc.shared.live.log
import com.amc.shared.preferences.AppPreferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.random.Random

/** What the clicker is doing right now. */
sealed interface RunState {
    data object Idle : RunState

    data class CountingDown(val routine: ClickRoutine, val secondsLeft: Int) : RunState

    data class Running(
        val routine: ClickRoutine,
        val clicks: Long,
        val pause: PauseReason?,
        /** When the next click is due, while waiting between clicks; null while clicking or paused. */
        val nextClickAtMillis: Long? = null,
    ) : RunState
}

/**
 * Starts and stops routines of every kind for the whole app, one at a time. It runs click routines
 * itself and hands Chrome routines to [page]. It is process-scoped, not tied to a screen, because
 * the stop hot key has to keep working from any tab and from any other app.
 */
class ClickController(
    private val automation: DesktopAutomation,
    private val repository: RoutineRepository,
    preferences: Flow<AppPreferences>,
    private val history: RunHistoryStore,
    private val scope: CoroutineScope,
    private val now: () -> Long,
    private val newId: () -> String,
    random: Random = Random.Default,
    /** Runs the Chrome routines, so that only one routine of any kind runs at a time. */
    val page: PageRunner = NoPageRunner,
    private val live: LiveLog = NoLiveLog,
    /** The always-on run log (desktop); every click routine run gets one, sampled so fast clicking stays small. */
    private val runLog: RunLog = NoRunLog,
    /** Browser routines in several browsers at once (desktop); null keeps one routine at a time. */
    val browserRuns: BrowserRuns? = null,
    /** Shows starts set for later on the account's phones (09_LIVE_ASSESSMENT_API.md, "Starts set for later"). */
    liveRuns: com.amc.home.domain.amc.LiveRuns = com.amc.home.domain.amc.NoLiveRuns,
) {
    private val run = ClickRun(automation.pointer, automation.apps, automation.access, now, random, runLog)
    private val currentPreferences: StateFlow<AppPreferences> = preferences.stateIn(
        scope,
        SharingStarted.Eagerly,
        AppPreferences(),
    )
    private val mutableState = MutableStateFlow<RunState>(RunState.Idle)
    private val mutableLastRun = MutableStateFlow<RunRecord?>(null)
    private val mutableMessages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    private val mutableStartRefusals = MutableSharedFlow<String>(extraBufferCapacity = 8)

    /** Why a start didn't happen, for Home to keep on screen. */
    val startRefusals: Flow<String> = mutableStartRefusals.asSharedFlow()

    private fun refused(why: String) {
        mutableMessages.tryEmit(why)
        mutableStartRefusals.tryEmit(why)
    }
    private val mutableCaptures = MutableSharedFlow<ScreenPoint>(extraBufferCapacity = 8)
    private var job: Job? = null

    val state: StateFlow<RunState> = mutableState.asStateFlow()

    /** The most recent run finished since the app opened. */
    val lastRun: StateFlow<RunRecord?> = mutableLastRun.asStateFlow()

    /** Short explanations for actions that couldn't happen, including from the hot key. */
    val messages: Flow<String> = mutableMessages.asSharedFlow()
    private val mutableQaDatabasesNeeded = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /**
     * A course routine didn't start because its Q&A database isn't downloaded yet
     * ([com.amc.shared.answers.QA_DATABASES_NEEDED]); the app explains it and offers to open the AMC sync section.
     */
    val qaDatabasesNeeded: Flow<Unit> = mutableQaDatabasesNeeded.asSharedFlow()

    /** Browser routines waiting to start later in a chosen browser (owner request, 4 December 2026). */
    val delayedStarts: DelayedStarts? = browserRuns?.let { runs ->
        DelayedStarts(
            scope,
            now,
            newId,
            ready = { browser -> runs.browsers.value.any { it.id == browser && it.connected } && !runs.busy(browser) },
            start = { routine, browser, runClientId -> startUnattended(runs, routine, browser, runClientId) },
            tell = { message ->
                if (message.startsWith("Started ")) mutableMessages.tryEmit(message) else refused(message)
            },
            liveRuns = liveRuns,
            identify = { browser -> runs.signedInSmyName(browser)?.let(::shownSmyName) },
        )
    }

    private fun startUnattended(runs: BrowserRuns, routine: Routine, browser: String, runClientId: String): String? {
        if (state.value != RunState.Idle) return "a mouse routine is running."
        val refusal = runs.start(routine, browser, unattended = true, runClientId = runClientId) ?: return null
        if (refusal == com.amc.shared.answers.QA_DATABASES_NEEDED) mutableQaDatabasesNeeded.tryEmit(Unit)
        return refusal
    }

    /** Pointer positions recorded with the capture hot key. */
    val captures: Flow<ScreenPoint> = mutableCaptures.asSharedFlow()

    val preferences: StateFlow<AppPreferences> = currentPreferences

    init {
        scope.launch {
            automation.hotKeys.presses.collect { key ->
                live.log(LiveSource.Keys) { "${key.name} pressed" }
                val prefs = currentPreferences.value
                val job = when (key) {
                    prefs.toggleHotKey -> "toggle"
                    prefs.captureHotKey -> "capture"
                    prefs.pageScrollHotKey -> "pageScroll"
                    else -> "other"
                }
                runLog.event(RunLogSource.Keys, "key.pressed", mapOf("key" to key.name, "action" to job))
                when (key) {
                    prefs.toggleHotKey -> toggle()

                    prefs.captureHotKey -> if (state.value ==
                        RunState.Idle
                    ) {
                        automation.pointer.position()?.let(mutableCaptures::tryEmit)
                    }

                    else -> Unit
                }
            }
        }
        // Where there are no hot keys (Android), floating buttons do the same two jobs.
        scope.launch {
            automation.hotKeys.controls.collect { press ->
                live.log(LiveSource.Keys) { "${press.name} control pressed" }
                runLog.event(RunLogSource.Keys, "control.pressed", mapOf("control" to press.name))
                when (press) {
                    ControlPress.Toggle -> toggle()

                    ControlPress.Capture -> if (state.value ==
                        RunState.Idle
                    ) {
                        automation.pointer.position()?.let(mutableCaptures::tryEmit)
                    }
                }
            }
        }
    }

    /** True where floating on-screen controls replace the hot keys and the mouse pointer. */
    val usesFloatingControls: Boolean get() = automation.usesFloatingControls

    fun access(): InputAccess = automation.access.access()

    fun requestAccess(): Boolean = automation.access.requestAccess()

    fun pointerPosition(): ScreenPoint? = automation.pointer.position()

    fun runningApps(): List<String> = automation.apps.running()

    /* Stops whatever is happening, or starts the selected routine. */

    /** True while any routine runs, of any kind. */
    val isActive: Boolean get() = state.value != RunState.Idle || page.isActive ||
        browserRuns?.others?.value?.isNotEmpty() == true

    fun toggle() {
        // This key stops everything: it never stops one routine and starts another in the same press.
        if (isActive) {
            stop()
            return
        }
        val routine = repository.library.value?.selected
        if (routine == null) mutableMessages.tryEmit("Create a routine first.") else start(routine)
    }

    /**
     * Starts [routine]. Browser routines may run side by side, one per browser ([browser]; owner decision, 4 December
     * 2026); a routine that uses the mouse or keyboard, scroll and click included, runs only when nothing else does.
     */
    fun start(routine: Routine, browser: String? = null) {
        val runs = browserRuns
        if (runs != null && runs.runsInParallel(routine) && state.value == RunState.Idle) {
            runs.start(routine, browser)?.let { refusal ->
                if (refusal ==
                    com.amc.shared.answers.QA_DATABASES_NEEDED
                ) {
                    mutableQaDatabasesNeeded.tryEmit(Unit)
                } else {
                    refused(refusal)
                }
            }
            return
        }
        if (isActive) return
        if (routine !is ClickRoutine) {
            page.start(routine)?.let { refusal ->
                if (refusal ==
                    com.amc.shared.answers.QA_DATABASES_NEEDED
                ) {
                    mutableQaDatabasesNeeded.tryEmit(Unit)
                } else {
                    refused(refusal)
                }
            }
            return
        }
        live.log(LiveSource.Routine) {
            "Starting ${routine.name} (${routine.kind.label}) after ${routine.startDelaySeconds} s"
        }
        val access = automation.access.access()
        runLog.start(routine.kind.name, routine.name, runLogSettings(routine) + safetySettings())
        runLog.event(RunLogSource.Routine, "routine.access", mapOf("access" to access.name))
        when (access) {
            InputAccess.Granted -> Unit

            InputAccess.NeedsPermission -> {
                // Asked only now, when a routine that clicks in other apps is started.
                runCatching { automation.access.requestAccess() }
                mutableMessages.tryEmit("Allow Accessibility access so clicks can reach other apps.")
                runLog.event(
                    RunLogSource.Routine,
                    "routine.refused",
                    mapOf("reason" to "accessibilityPermissionNeeded"),
                    RunLogLevel.Warn,
                )
                runLog.end(NOT_STARTED)
                return
            }

            InputAccess.Unsupported -> {
                mutableMessages.tryEmit("Clicking in other apps works on Mac and Windows for now.")
                runLog.event(
                    RunLogSource.Routine,
                    "routine.refused",
                    mapOf("reason" to "clickingUnsupported"),
                    RunLogLevel.Warn,
                )
                runLog.end(NOT_STARTED)
                return
            }
        }
        // Set before launching, so a second press of the hot key can never start a second run.
        mutableState.value = RunState.CountingDown(routine, routine.startDelaySeconds)
        job = scope.launch { perform(routine) }.also { started ->
            // Cancelled before its first dispatch, the body never runs to reset this.
            started.invokeOnCompletion {
                if (mutableState.value is RunState.CountingDown) {
                    mutableState.value = RunState.Idle
                    runLog.end(CANCELLED_DURING_COUNTDOWN)
                }
            }
        }
    }

    private fun safetySettings(): Map<String, Any?> = currentPreferences.value.let {
        mapOf("stopWhenPointerMoves" to it.stopWhenPointerMoves, "stopAtScreenCorner" to it.stopAtScreenCorner)
    }

    /** Stops whatever routine is running. */
    fun stop() {
        job?.cancel()
        page.stop()
        browserRuns?.stopAll()
    }

    private suspend fun perform(routine: ClickRoutine) {
        try {
            runLog.event(RunLogSource.Routine, "routine.countdown", mapOf("seconds" to routine.startDelaySeconds))
            for (secondsLeft in routine.startDelaySeconds downTo 1) {
                mutableState.value = RunState.CountingDown(routine, secondsLeft)
                delay(COUNTDOWN_STEP_MILLIS)
            }
        } catch (e: CancellationException) {
            // Cancelled before the first click: nothing ran, so there is nothing to record in history.
            mutableState.value = RunState.Idle
            runLog.end(CANCELLED_DURING_COUNTDOWN)
            throw e
        }

        val startedAt = now()
        var clicks = 0L
        mutableState.value = RunState.Running(routine, 0, null)
        val prefs = currentPreferences.value
        val safety = RunSafety(prefs.stopWhenPointerMoves, prefs.stopAtScreenCorner)
        var outcome = RunOutcome.StoppedByUser
        runLog.event(
            RunLogSource.Routine,
            "routine.started",
            mapOf("frontAppKnown" to (automation.apps.frontmost() != null)),
        )
        val sampler = ClickLogSampler(now)
        try {
            var lastPause: PauseReason? = null
            var pausedAt = 0L
            val onWait: (Long) -> Unit = { at ->
                mutableState.update { state -> (state as? RunState.Running)?.copy(nextClickAtMillis = at) ?: state }
                sampler.waiting(at - now(), clicks, runLog)
            }
            outcome = run.execute(routine, safety, onWait) { count, pause ->
                if (count > clicks) {
                    live.log(LiveSource.Click) { "Click $count" }
                    sampler.clicked(count, runLog)
                }
                if (pause != lastPause) {
                    live.log(LiveSource.Routine) { if (pause == null) "Clicking again" else "Paused: $pause" }
                    if (pause ==
                        null
                    ) {
                        runLog.event(
                            RunLogSource.Routine,
                            "routine.resumed",
                            mapOf(
                                "pausedMs" to now() - pausedAt,
                                "clicks" to count,
                            ),
                        )
                    } else {
                        pausedAt = now()
                        runLog.event(
                            RunLogSource.Routine,
                            "routine.paused",
                            mapOf(
                                "reason" to when (pause) {
                                    is PauseReason.WaitingForApp -> "waitingForApp"
                                    PauseReason.OverOwnWindow -> "overOwnWindow"
                                },
                                "clicks" to count,
                            ),
                        )
                    }
                    lastPause = pause
                }
                clicks = count
                mutableState.value = RunState.Running(routine, count, pause)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("Run failed: ${e.message}", TAG)
            runLog.error(RunLogSource.Routine, "routine.failed", e)
            outcome = RunOutcome.Failed
        } finally {
            withContext(NonCancellable) {
                val record = RunRecord(newId(), routine.name, startedAt, now(), clicks, outcome)
                live.log(LiveSource.Routine) { "Ended ${routine.name}: ${outcome.label}, $clicks clicks" }
                runLog.event(
                    RunLogSource.Routine,
                    "routine.ended",
                    mapOf(
                        "outcome" to outcome.name,
                        "clicks" to clicks,
                        "durationMs" to now() - startedAt,
                    ),
                )
                runLog.end(outcome.name)
                mutableLastRun.value = record
                mutableState.value = RunState.Idle
                history.add(record)
            }
        }
    }

    private companion object {
        const val TAG = "ClickController"
        const val COUNTDOWN_STEP_MILLIS = 1_000L
        const val NOT_STARTED = "NotStarted"
        const val CANCELLED_DURING_COUNTDOWN = "CancelledDuringCountdown"
    }
}
