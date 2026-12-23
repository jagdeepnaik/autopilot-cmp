package com.amc.home.domain

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.amc.autopilot.automation.HotKey
import com.amc.autopilot.automation.InputAccess
import com.amc.shared.history.RunRecord
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class HomeUiState(
    val isLoading: Boolean = true,
    val routines: List<Routine> = emptyList(),
    val selected: Routine? = null,
    val run: RunState = RunState.Idle,
    val page: PageState = PageState(),
    val lastRun: RunRecord? = null,
    val access: InputAccess = InputAccess.Granted,
    val toggleHotKey: HotKey = HotKey.F6,
    val routinePendingDeletion: Routine? = null,
    /** True on Android: floating Start/Stop and Pick buttons replace the hot keys and the pointer. */
    val floatingControls: Boolean = false,
    /** Every browser routine running now, one per browser (owner request, 4 December 2026). */
    val runs: List<RunSummary> = emptyList(),
    /** The run [page] shows; null is the first run. */
    val selectedRun: String? = null,
    /** Asking which browser a routine should run in. */
    val browserChoice: BrowserChoice? = null,
    /** The selected routine can start in another, free browser while this one runs. */
    val canStartAnother: Boolean = false,
    /** Routines waiting to start later in a chosen browser. */
    val scheduled: List<DelayedStart> = emptyList(),
    /** Why the last start didn't happen, kept on Home until the next start (a pop-up alone was easy to miss). */
    val startProblem: String? = null,
    /** Every connected browser, for starting one from the running screen. */
    val connectedBrowsers: List<com.amc.shared.browser.KnownBrowser> = emptyList(),
    /** Every known browser: the running screen's tabs are the ones ticked at Start, each with its saved time. */
    val knownBrowsers: List<com.amc.shared.browser.KnownBrowser> = emptyList(),
) {
    /** True while any routine runs, of any kind. */
    val isActive: Boolean get() = run != RunState.Idle || page.activity != null
}

/** One browser's run, for the Runs list: [key] selects it; [turnPlace] 0 answers now, 1 is next, null isn't waiting. */
data class RunSummary(
    val key: String,
    val browser: String,
    /** The browser's id, or null for the single, unnamed browser. */
    val browserId: String? = null,
    val routine: String,
    val user: String?,
    val status: String,
    val needsYou: Boolean,
    val turnPlace: Int?,
)

/** Where [routine] can run: each connected browser, and whether it already runs something. */
data class BrowserChoice(val routine: Routine, val options: List<Option>) {
    data class Option(
        val id: String,
        val name: String,
        val user: String?,
        val busy: Boolean,
        val startsAt: Long? = null,
        /** The delay last chosen for this browser, in minutes. */
        val delayMinutes: Int = 0,
        /** Ticked the last time; ticked again by default. */
        val pickedLastTime: Boolean = false,
    )
}

/** Website automation uses the extension; pointer-based routines need native input permission. */
fun Routine.needsInputAccess(): Boolean =
    this !is CourseAutomationRoutine && this !is DgsELearningRoutine && this !is OceanTGRoutine

/** [HomeUiState.selectedRun] for a start waiting for its time: this prefix and the start's id. */
const val WAITING = "waiting:"

/** [HomeUiState.selectedRun] for a browser's tab while it runs nothing: this prefix and the browser's id. */
const val BROWSER_TAB = "browser:"

class HomeViewModel(
    private val controller: ClickController,
    private val repository: RoutineRepository,
    private val newId: () -> String = { "" },
) : ViewModel() {
    private val mutableState =
        MutableStateFlow(HomeUiState(access = controller.access(), floatingControls = controller.usesFloatingControls))
    val state = mutableState.asStateFlow()
    private val mutableMessages = Channel<String>(Channel.BUFFERED)

    /** Short results of an export or import, for a toast. */
    val messages: Flow<String> = mutableMessages.receiveAsFlow()

    // Dropped when nobody listens, so going back to Home later never re-opens the running screen.
    private val mutableOpenRunning = kotlinx.coroutines.flow.MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /**
     * Asks Home to open the running screen (owner request, 5 December 2026): after Start in the browser dialog, even
     * for a start set for later, and whenever a routine starts by the hot key or a timer.
     */
    val openRunning: Flow<Unit> = mutableOpenRunning
    private var openedForThisStart = false

    init {
        viewModelScope.launch {
            var wasActive = state.value.isActive
            state.collect { ui ->
                if (ui.isActive && !wasActive) {
                    if (openedForThisStart) openedForThisStart = false else mutableOpenRunning.tryEmit(Unit)
                }
                wasActive = ui.isActive
            }
        }
        // A start refused anywhere (Start, the hot key, a timer) stays on Home until the next start.
        viewModelScope.launch {
            controller.startRefusals.collect { why -> mutableState.update { it.copy(startProblem = why) } }
        }
        controller.delayedStarts?.let { starts ->
            viewModelScope.launch {
                starts.pending.collect { list -> mutableState.update { it.copy(scheduled = list) } }
            }
        }
        viewModelScope.launch {
            repository.library.collect { library ->
                mutableState.update {
                    it.copy(
                        isLoading = library == null,
                        routines = library?.routines.orEmpty(),
                        selected = library?.selected,
                    )
                }
            }
        }
        viewModelScope.launch { controller.state.collect { run -> mutableState.update { it.copy(run = run) } } }
        viewModelScope.launch { followRuns() }
        viewModelScope.launch {
            // Whichever kind of routine finished most recently.
            combine(controller.lastRun, controller.page.lastRun) { click, page ->
                listOfNotNull(click, page).maxByOrNull { it.endedAtMillis }
            }.collect { last -> mutableState.update { it.copy(lastRun = last) } }
        }
        viewModelScope.launch {
            controller.preferences.collect { prefs ->
                mutableState.update {
                    it.copy(toggleHotKey = prefs.toggleHotKey)
                }
            }
        }
        watchAccess()
    }

    fun dismissStartProblem() = mutableState.update { it.copy(startProblem = null) }

    fun start() {
        mutableState.update { it.copy(startProblem = null) }
        val routine = state.value.selected ?: return
        val runs = controller.browserRuns
        if (runs != null && runs.runsInParallel(routine)) {
            val connected = runs.browsers.value.filter { it.connected }
            // One browser (or an older Page Helper without an id): exactly as before.
            if (connected.size > 1 || (connected.isNotEmpty() && controller.isActive)) {
                val waiting = controller.delayedStarts?.pending?.value.orEmpty()
                val options = connected.map { browser ->
                    BrowserChoice.Option(
                        browser.id,
                        browser.name,
                        browser.smyUser,
                        runs.busy(browser.id),
                        waiting.firstOrNull {
                            it.browser == browser.id
                        }?.at,
                        browser.startDelayMinutes,
                        browser.pickedLastTime,
                    )
                }
                if (options.all { it.busy }) {
                    mutableMessages.trySend("Every connected browser already runs a routine.")
                    return
                }
                mutableState.update { it.copy(browserChoice = BrowserChoice(routine, options)) }
                return
            }
            // Started without the list: the browsers used are just this one (or none known), so an earlier selection
            // never comes back as an extra tab (owner report, 5 December 2026).
            runs.rememberPicked(connected.singleOrNull()?.let { setOf(it.id) } ?: emptySet())
        }
        controller.start(routine)
        // Access can be turned off in System Settings at any time.
        mutableState.update { it.copy(access = controller.access()) }
        watchAccess()
    }

    fun stop() = controller.stop()

    /**
     * Starts the routine being chosen in each browser of [starts], each after its own delay in minutes (0: now; owner
     * request, 4 December 2026). A later start happens once, by itself.
     */
    fun startIn(starts: Map<String, Int>) {
        val choice = state.value.browserChoice ?: return
        mutableState.update { it.copy(browserChoice = null, startProblem = null) }
        controller.browserRuns?.rememberPicked?.invoke(starts.keys)
        openedForThisStart = starts.values.any { it <= 0 } && !state.value.isActive
        mutableOpenRunning.tryEmit(Unit)
        starts.forEach { (browser, minutes) ->
            controller.browserRuns?.rememberDelay?.invoke(browser, minutes)
            val later = controller.delayedStarts
            if (minutes <= 0 || later == null) {
                controller.start(choice.routine, browser)
            } else {
                val name = choice.options.firstOrNull { it.id == browser }?.name ?: "this browser"
                val item = later.schedule(choice.routine, browser, name, minutes * 60_000L)
                mutableMessages.trySend(
                    "${choice.routine.name} starts in $name in ${DelayedStarts.delayText(minutes)}.",
                )
                item
            }
        }
    }

    /** Cancels a start waiting for its time. */
    fun cancelScheduled(id: String) {
        controller.delayedStarts?.cancel(id)
    }

    /**
     * The routine the running screen starts in another browser: the one running or waiting, else the one selected on
     * Home.
     */
    private fun routineHere(): Routine? =
        state.value.page.activity?.routine ?: state.value.scheduled.firstOrNull()?.routine ?: state.value.selected

    /**
     * Starts the routine in one browser from the running screen, now or after [minutes], without touching the others
     * and without leaving the screen (owner request, 5 December 2026). The time is remembered for that browser.
     */
    fun startOne(browser: String, minutes: Int) {
        val routine = routineHere() ?: return
        controller.browserRuns?.rememberDelay?.invoke(browser, minutes)
        val later = controller.delayedStarts
        openedForThisStart = state.value.isActive || minutes <= 0
        if (minutes <= 0 || later == null) {
            controller.start(routine, browser)
        } else {
            later.schedule(
                routine,
                browser,
                state.value.connectedBrowsers.firstOrNull { it.id == browser }?.name ?: "this browser",
                minutes * 60_000L,
            )
        }
        selectRun(null)
    }

    /** Moves a waiting start to [minutes] from now (0: now), remembering the time for its browser. */
    fun reschedule(id: String, minutes: Int) {
        val starts = controller.delayedStarts ?: return
        starts.pending.value.firstOrNull {
            it.id == id
        }?.let { controller.browserRuns?.rememberDelay?.invoke(it.browser, minutes) }
        starts.reschedule(id, minutes * 60_000L)
    }

    /** Saves [minutes] as [browser]'s start time; a start waiting there moves to it (owner request, 5 December 2026). */
    fun setStartTime(browser: String, minutes: Int) {
        controller.browserRuns?.rememberDelay?.invoke(browser, minutes)
        state.value.scheduled.firstOrNull { it.browser == browser }?.let {
            controller.delayedStarts?.reschedule(
                it.id,
                minutes * 60_000L,
            )
        }
    }

    /** Stops the run in one browser only; the others carry on. */
    fun stopBrowser(browser: String?) {
        controller.browserRuns?.stop(browser) ?: controller.stop()
    }

    fun cancelBrowserChoice() = mutableState.update { it.copy(browserChoice = null) }

    /** The tab for a start waiting for its time, in [HomeUiState.selectedRun]. */
    fun waitingKey(id: String) = "$WAITING$id"

    /** Shows [key]'s run in the detail panel. */
    fun selectRun(key: String?) = mutableState.update { it.copy(selectedRun = key) }

    /** Stops only [key]'s run. */
    fun stopRun(key: String) {
        val runs = controller.browserRuns ?: return controller.stop()
        val run = runs.active().firstOrNull { runKey(it) == key } ?: return
        runs.stop(run.browser)
    }

    private fun runKey(run: BrowserRuns.Run) = if (run.primary) BrowserRuns.PRIMARY else run.browser.orEmpty()

    /** The controller of the run shown, or the first. */
    private val shown: PageRunner get() {
        val key = state.value.selectedRun ?: return controller.page
        return controller.browserRuns?.active()?.firstOrNull { runKey(it) == key }?.controller ?: controller.page
    }

    /** Keeps [HomeUiState.runs] and the shown run's page up to date as runs start, change and end. */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private suspend fun followRuns() {
        val runs = controller.browserRuns
        if (runs == null) {
            controller.page.state.collect { page -> mutableState.update { it.copy(page = page) } }
            return
        }
        val turn = runs.turn?.state ?: kotlinx.coroutines.flow.flowOf(AssessmentTurn.State())
        val selection = kotlinx.coroutines.flow.combine(runs.others, state) { others, ui -> others to ui.selectedRun }
            .distinctUntilChanged()
        selection.flatMapLatest { (others, _) ->
            val controllers = listOf(controller.page.state) + others.map { it.controller.state }
            kotlinx.coroutines.flow.combine(controllers + listOf(runs.browsers, turn)) { _ -> Unit }
        }.collect { publishRuns(runs) }
    }

    private fun publishRuns(runs: BrowserRuns) {
        val all = runs.active()
        val names = runs.browsers.value.associateBy { it.id }
        val summaries = all.map { run ->
            val activity = run.controller.state.value.activity
            val automation = activity as? PageActivity.Automation
            RunSummary(
                key = runKey(run),
                browser = run.browser?.let { names[it]?.name } ?: "This browser",
                browserId = run.browser,
                routine = activity?.routine?.name.orEmpty(),
                user =
                automation?.progressSummary?.displayName?.let(::shownSmyName)
                    ?: run.browser?.let { names[it]?.smyUser },
                status = when (activity) {
                    is PageActivity.Automation -> activity.detail
                    is PageActivity.Dgs -> activity.progress.detail
                    is PageActivity.Ocean -> activity.progress.detail
                    else -> ""
                },
                needsYou =
                automation?.let {
                    it.approval != null || it.manualAnswer != null || it.failure != null ||
                        it.progressProfile != null ||
                        it.detailIsAlert
                } ==
                    true,
                turnPlace = runs.turn?.place(runs.turnId(run)),
            )
        }.sortedByDescending { it.needsYou }
        mutableState.update { ui ->
            // A tab stays chosen: a run's, a waiting start's, or a browser's that runs nothing now (owner report,
            // 5 December 2026: only run tabs were kept, so the others snapped back to the first).
            val selected = ui.selectedRun?.takeIf { key ->
                summaries.any { it.key == key } ||
                    key.startsWith(BROWSER_TAB) ||
                    (key.startsWith(WAITING) && ui.scheduled.any { WAITING + it.id == key })
            }
            val another =
                ui.selected?.let(runs::runsInParallel) == true && ui.run == RunState.Idle && all.isNotEmpty() &&
                    all.size < BrowserRuns.MAX_RUNS && runs.browsers.value.any { it.connected && !runs.busy(it.id) }
            val shownRun = all.firstOrNull { runKey(it) == selected } ?: all.firstOrNull()
            ui.copy(
                runs = summaries,
                selectedRun = selected,
                page = (shownRun?.controller ?: controller.page).state.value,
                canStartAnother = another,
                connectedBrowsers = runs.browsers.value.filter {
                    it.connected
                },
                knownBrowsers = runs.browsers.value,
            )
        }
    }

    fun selectDgsCourse(id: String) = shown.selectDgsCourse(id)

    fun refreshCourseProgress() = shown.refreshCourseProgress()
    fun loadAllProgressHistory() = shown.loadAllProgressHistory()
    fun approveAssessment(token: String) = shown.approveAssessment(token)
    fun confirmProgressProfile(token: String, localName: String) = shown.confirmProgressProfile(token, localName)
    fun confirmManualAnswer(token: String, save: Boolean) = shown.confirmManualAnswer(token, save)
    fun saveReviewedAnswers(token: String, answers: Map<String, String>) = shown.saveReviewedAnswers(token, answers)
    fun retryAssessment(token: String, automatic: Boolean) = shown.retryAssessment(token, automatic)
    fun runCourseModule(module: String, action: CourseModuleAction) = shown.runCourseModule(module, action)
    fun stopCourseModule() = shown.stopCourseModule()

    fun select(routine: Routine) {
        viewModelScope.launch { repository.select(routine.id) }
    }

    fun requestAccess() {
        controller.requestAccess()
    }

    fun requestDeletion(routine: Routine) = mutableState.update { it.copy(routinePendingDeletion = routine) }

    fun cancelDeletion() = mutableState.update { it.copy(routinePendingDeletion = null) }

    fun confirmDeletion() {
        val routine = state.value.routinePendingDeletion ?: return
        mutableState.update { it.copy(routinePendingDeletion = null) }
        viewModelScope.launch { repository.delete(routine.id) }
    }

    /** Notices the user allowing access in System Settings; only polls while it is missing. */
    private var watchingAccess = false

    private fun watchAccess() {
        if (watchingAccess || state.value.access != InputAccess.NeedsPermission) return
        watchingAccess = true
        viewModelScope.launch {
            while (state.value.access == InputAccess.NeedsPermission) {
                delay(ACCESS_CHECK_MILLIS)
                val access = controller.access()
                mutableState.update { it.copy(access = access) }
            }
            watchingAccess = false
        }
    }

    private companion object {
        const val ACCESS_CHECK_MILLIS = 2_000L
    }
}

/** The same routine under a new id. */
internal fun Routine.withId(id: String): Routine = when (this) {
    is ClickRoutine -> copy(id = id)
    is ScrollClickRoutine -> copy(id = id)
    is CourseAutomationRoutine -> copy(id = id)
    is DgsELearningRoutine -> copy(id = id)
    is OceanTGRoutine -> copy(id = id)
}
