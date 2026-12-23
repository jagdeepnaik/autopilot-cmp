package com.amc.home.domain

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.amc.autopilot.automation.HotKey
import com.amc.autopilot.automation.ScreenPoint
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Set while points are being picked with the capture hot key. */
data class PointCapture(
    val pointer: ScreenPoint? = null,
    val added: Int = 0,
    /** Set while picking a new spot for an existing step, which then ends the picking. */
    val replacing: Int? = null,
)

data class RoutineEditorUiState(
    val isLoading: Boolean = true,
    val isNew: Boolean = true,
    val draft: RoutineDraft = RoutineDraft(),
    val errors: DraftErrors = DraftErrors(),
    val capture: PointCapture? = null,
    val captureHotKey: HotKey = HotKey.F7,
    val runningApps: List<String> = emptyList(),
    /** True on Android: spots are picked with the floating target and its Pick button. */
    val floatingControls: Boolean = false,
    val isSaved: Boolean = false,
    val progressAccounts: List<com.amc.autopilot.database.room.learning.LearningAccount> = emptyList(),
    val savedProgress: CourseProgressSummary? = null,
    val savedProgressProfiles: List<CourseProgressSummary> = emptyList(),
    val progressHistoryError: String? = null,
    val answerBankNames: List<String> = emptyList(),
    val answerBankFolder: String? = null,
    val answerBankMessage: String? = null,
    val answerBankBusy: Boolean = false,
)

class RoutineEditorViewModel(
    private val routineId: String?,
    private val controller: ClickController,
    private val repository: RoutineRepository,
    private val newId: () -> String,
    /** The kind of a new routine; an existing one keeps its own. */
    private val newKind: RoutineKind = RoutineKind.Click,
    private val answerBanks: com.amc.shared.answers.AnswerBankFiles = com.amc.shared.answers.NoAnswerBankFiles,
) : ViewModel() {
    private val mutableState =
        MutableStateFlow(
            RoutineEditorUiState(isNew = routineId == null, floatingControls = controller.usesFloatingControls),
        )
    val state = mutableState.asStateFlow()
    private var captureJob: Job? = null

    init {
        viewModelScope.launch {
            val library = repository.library.filterNotNull().first()
            val existing = routineId?.let { id -> library.routines.firstOrNull { it.id == id } }
            mutableState.update {
                it.copy(
                    isLoading = false,
                    draft =
                    existing?.toDraft() ?: newDraft(newKind, defaultRoutineName(newKind, library.routines)),
                )
            }
            // The picker lists the banks of the routine's own Q&A database, so it needs the loaded draft.
            refreshAnswerBanks()
        }
        viewModelScope.launch {
            controller.preferences.collect { prefs ->
                mutableState.update { it.copy(captureHotKey = prefs.captureHotKey) }
            }
        }
        viewModelScope.launch {
            controller.page.state.collect { page ->
                mutableState.update {
                    it.copy(
                        progressAccounts = page.progressAccounts,
                        savedProgress = page.savedProgress,
                        savedProgressProfiles = page.savedProgressProfiles,
                        progressHistoryError = page.progressHistoryError,
                    )
                }
            }
        }
        refreshApps()
    }

    fun loadProgressHistory(account: String) = controller.page.loadProgressHistory(account)
    fun loadAllProgressHistory() = controller.page.loadAllProgressHistory()
    fun refreshAnswerBanks() = bankAction { null }
    fun validateAnswerBank() = bankAction { answerBanks.validate(state.value.draft.answerBank) }
    fun openAnswerBankFolder() = bankAction { answerBanks.openFolder() }

    /** Chooses one of [RoutineEditorUiState.answerBankNames], the banks in the routine's Q&A database. */
    fun chooseAnswerBank(name: String) {
        if (name in state.value.answerBankNames) updateDraft { it.copy(answerBank = name) }
    }
    private fun bankAction(action: suspend () -> String?) {
        if (!answerBanks.available || state.value.answerBankBusy) return
        mutableState.update { it.copy(answerBankBusy = true, answerBankFolder = answerBanks.folderPath) }
        viewModelScope.launch {
            try {
                val message = action()
                val names = answerBanks.names(state.value.draft.answerBank)
                mutableState.update { it.copy(answerBankNames = names, answerBankMessage = message) }
            } catch (
                cancelled: kotlinx.coroutines.CancellationException,
            ) {
                throw cancelled
            } catch (
                _: Exception,
            ) {
                mutableState.update { it.copy(answerBankMessage = "Couldn't open the Q&A databases. Try again.") }
            } finally {
                mutableState.update { it.copy(answerBankBusy = false) }
            }
        }
    }

    /** Applies an edit from a field, and clears errors so they only reappear on the next save. */
    fun updateDraft(change: (RoutineDraft) -> RoutineDraft) =
        mutableState.update { it.copy(draft = change(it.draft), errors = DraftErrors()) }

    fun refreshApps() = mutableState.update { it.copy(runningApps = controller.runningApps().sorted()) }

    fun removePoint(index: Int) = updateDraft { draft ->
        draft.copy(
            points = draft.points.filterIndexed { i, _ ->
                i !=
                    index
            },
        )
    }

    fun addEmptyPoint() = updateDraft { draft -> draft.copy(points = draft.points + newPoint(draft, "", "")) }

    /** Moves a point up ([by] -1) or down (+1); the points run top to bottom. */
    fun movePoint(index: Int, by: Int) = updateDraft { draft ->
        val target = index + by
        if (index !in draft.points.indices || target !in draft.points.indices) return@updateDraft draft
        val points = draft.points.toMutableList()
        points[index] = points[target].also { points[target] = points[index] }
        draft.copy(points = points)
    }

    /** A new step starts with the routine's own timing and button, and a name to change, such as "Point 3". */
    private fun newPoint(draft: RoutineDraft, x: String, y: String): PointDraft {
        val interval =
            draft.interval.trim().toLongOrNull()?.let { it * draft.intervalUnit.millis } ?: DEFAULT_POINT_DELAY_MILLIS
        // In a scroll and click, the first step clicks once the page has settled at the bottom.
        val wait = if (draft.kind == RoutineKind.ScrollClick && draft.points.isEmpty()) 0L else interval
        val (delay, unit) = delayDraft(wait)
        return PointDraft(x, y, delay, unit, draft.button, defaultStepName(draft.points.size))
    }

    fun updatePoint(index: Int, point: PointDraft) = updateDraft { draft ->
        draft.copy(
            points = draft.points.mapIndexed { i, old ->
                if (i ==
                    index
                ) {
                    point
                } else {
                    old
                }
            },
        )
    }

    /**
     * Each press of the capture key adds a point, so several can be picked without coming back. A
     * scroll and click routine has one spot, so a press replaces it and picking ends.
     */
    fun startCapture(replacing: Int? = null) {
        if (captureJob != null) return
        mutableState.update {
            it.copy(capture = PointCapture(pointer = controller.pointerPosition(), replacing = replacing))
        }
        captureJob = viewModelScope.launch {
            launch {
                controller.captures.collect { point ->
                    if (replacing != null) {
                        // A step keeps its wait and button; only where it clicks changes.
                        updateDraft { draft ->
                            draft.copy(
                                points = draft.points.mapIndexed { i, old ->
                                    if (i ==
                                        replacing
                                    ) {
                                        old.copy(x = point.x.toString(), y = point.y.toString())
                                    } else {
                                        old
                                    }
                                },
                            )
                        }
                        finishCapture()
                        return@collect
                    }
                    val picked = newPoint(state.value.draft, point.x.toString(), point.y.toString())
                    updateDraft { it.copy(points = it.points + picked) }
                    mutableState.update { it.copy(capture = it.capture?.copy(added = it.capture.added + 1)) }
                }
            }
            while (true) {
                delay(POINTER_REFRESH_MILLIS)
                val pointer = controller.pointerPosition()
                mutableState.update { it.copy(capture = it.capture?.copy(pointer = pointer)) }
            }
        }
    }

    fun finishCapture() {
        captureJob?.cancel()
        captureJob = null
        mutableState.update { it.copy(capture = null) }
    }

    fun save() {
        finishCapture()
        val draft = state.value.draft
        val errors = draft.validate()
        if (errors.hasAny) {
            mutableState.update { it.copy(errors = errors) }
            return
        }
        viewModelScope.launch {
            repository.save(draft.toRoutine(routineId ?: newId()))
            mutableState.update { it.copy(isSaved = true) }
        }
    }

    /** A new multi-point click runs its list once until told otherwise. */
    private fun newDraft(kind: RoutineKind, name: String): RoutineDraft = when (kind) {
        RoutineKind.DgsELearning -> RoutineDraft(
            kind = kind,
            name = name,
            answerBank = DGS_ANSWER_BANK,
            requiredHours = "",
        )

        RoutineKind.OceanTG -> RoutineDraft(kind = kind, name = name, answerBank = OCEANTG_ANSWER_BANK)

        RoutineKind.Sequence -> RoutineDraft(
            kind = kind,
            name = name,
            targetMode = TargetMode.AtPoints,
            limitMode = LimitMode.Passes,
            limitPasses = "1",
        )

        else -> RoutineDraft(kind = kind, name = name)
    }

    private companion object {
        const val POINTER_REFRESH_MILLIS = 100L
    }
}

/**
 * A new routine is named after its kind, numbered past any already using that name, so a second
 * multi-point click is "Multi-point click 2" whatever else is in the list.
 */
internal fun defaultRoutineName(kind: RoutineKind, existing: List<Routine>): String {
    val names = existing.map { it.name.trim().lowercase() }.toSet()
    return generateSequence(1) { it + 1 }.map { "${kind.label} $it" }.first { it.lowercase() !in names }
}
