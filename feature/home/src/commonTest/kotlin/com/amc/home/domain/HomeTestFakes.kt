package com.amc.home.domain

import com.amc.autopilot.automation.ControlPress
import com.amc.autopilot.automation.DesktopAutomation
import com.amc.autopilot.automation.ForegroundApps
import com.amc.autopilot.automation.HotKey
import com.amc.autopilot.automation.HotKeyMonitor
import com.amc.autopilot.automation.InputAccess
import com.amc.autopilot.automation.InputAccessGate
import com.amc.autopilot.automation.PointerButton
import com.amc.autopilot.automation.PointerDevice
import com.amc.autopilot.automation.ScreenPoint
import com.amc.shared.history.RunHistoryStore
import com.amc.shared.history.RunRecord
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

internal data class SentClick(val at: ScreenPoint?, val button: PointerButton, val count: Int)

internal class FakeAutomation(
    initialPosition: ScreenPoint = ScreenPoint(500, 500),
    var inputAccess: InputAccess = InputAccess.Granted,
) : DesktopAutomation {
    val clicks = mutableListOf<SentClick>()
    var position: ScreenPoint? = initialPosition
    var clickWorks = true
    var clickThrows = false
    var corners = emptySet<ScreenPoint>()
    var ownWindowCovers = emptySet<ScreenPoint>()
    var front: String? = "Google Chrome"
    var appList = listOf("Google Chrome", "Finder")
    var accessRequests = 0
    val keyPresses = MutableSharedFlow<HotKey>(extraBufferCapacity = 8)
    val controlPresses = MutableSharedFlow<ControlPress>(extraBufferCapacity = 8)
    var floatingControls = false
    override val usesFloatingControls: Boolean get() = floatingControls

    override val pointer = object : PointerDevice {
        override fun position() = this@FakeAutomation.position

        override fun click(at: ScreenPoint?, button: PointerButton, count: Int): Boolean {
            if (clickThrows) error("input device failed")
            if (!clickWorks) return false
            if (at != null) this@FakeAutomation.position = at
            clicks += SentClick(at, button, count)
            return true
        }

        override fun isScreenCorner(point: ScreenPoint) = point in corners
        override fun isOverOwnFocusedWindow(point: ScreenPoint) = point in ownWindowCovers
    }
    override val access = object : InputAccessGate {
        override fun access() = inputAccess
        override fun requestAccess(): Boolean {
            accessRequests++
            return true
        }
    }
    override val hotKeys = object : HotKeyMonitor {
        override val presses: Flow<HotKey> = keyPresses
        override val controls: Flow<ControlPress> = controlPresses
    }
    override val apps = object : ForegroundApps {
        override fun frontmost() = front
        override fun running() = appList
    }

    override fun close() = Unit
}

internal class FakeRoutineRepository(initial: RoutineLibrary? = RoutineLibrary()) : RoutineRepository {
    private val mutable = MutableStateFlow(initial)
    override val library: StateFlow<RoutineLibrary?> = mutable

    override suspend fun save(routine: Routine) {
        val current = mutable.value ?: RoutineLibrary()
        mutable.value =
            current.copy(
                routines = current.routines.filterNot {
                    it.id == routine.id
                } + routine,
                selectedId = routine.id,
            )
    }

    override suspend fun delete(id: String) {
        val current = mutable.value ?: return
        mutable.value = current.copy(routines = current.routines.filterNot { it.id == id })
    }

    override suspend fun select(id: String) {
        mutable.value = (mutable.value ?: RoutineLibrary()).copy(selectedId = id)
    }
}

internal class FakeRunHistory : RunHistoryStore {
    val added = mutableListOf<RunRecord>()
    override val records = MutableStateFlow<List<RunRecord>>(emptyList())

    override suspend fun add(record: RunRecord) {
        added += record
        records.value = listOf(record) + records.value
    }

    override suspend fun clear() {
        added.clear()
        records.value = emptyList()
    }
}

/** Stands in for Chrome: starts whatever it's given unless told to refuse. */
internal class FakePageRunner : PageRunner {
    override val state = MutableStateFlow(PageState(isConnected = true))
    override val lastRun = MutableStateFlow<com.amc.shared.history.RunRecord?>(null)
    val started = mutableListOf<Routine>()
    var refusal: String? = null
    var stops = 0

    override fun start(routine: Routine): String? {
        refusal?.let { return it }
        started += routine
        val activity = when (routine) {
            is DgsELearningRoutine -> PageActivity.Dgs(routine, DgsProgress())

            is CourseAutomationRoutine -> PageActivity.Automation(routine, "Waiting for Chrome")

            is OceanTGRoutine -> PageActivity.Ocean(routine, OceanProgress())

            is ScrollClickRoutine -> PageActivity.ScrollClick(
                routine,
                ScrollClickProgress(1, routine.rounds, 0, ScrollClickPhase.ReadingPage),
            )

            is ClickRoutine -> return "not a page routine"
        }
        state.value = state.value.copy(activity = activity)
        return null
    }

    override fun stop(): Boolean {
        if (!isActive) return false
        stops++
        state.value = state.value.copy(activity = null, isScrolling = false)
        return true
    }

    override fun toggleScrolling() {
        state.value = state.value.copy(isScrolling = !state.value.isScrolling)
    }
}
