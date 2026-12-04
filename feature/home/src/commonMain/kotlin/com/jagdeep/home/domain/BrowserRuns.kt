package com.jagdeep.home.domain

import com.jagdeep.localbridge.LocalBridge
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.plus

/**
 * Browser routines in several browsers at once (owner decision, 4 December 2026): Sagar Mein Yog, DGS, OLP and
 * MarineSamraj, one run per browser, at most [maxRuns]. The first run uses the app's own [primary] controller, exactly
 * as with one browser; each further run gets a controller of its own, bound to its browser, that ends with the run.
 */
class BrowserRuns(
    val primary: PageController,
    private val primaryBridge: ScopedBridge,
    private val link: LocalBridge,
    private val claims: BrowserClaims,
    private val scope: CoroutineScope,
    /** Makes the controller for a further run in [browser], living in [runScope]. */
    private val newRun: (bridge: ScopedBridge, browser: String, runScope: CoroutineScope) -> PageController,
    private val maxRuns: Int = MAX_RUNS,
    /** Every browser profile with Page Helper, for choosing where a routine runs. */
    val browsers: StateFlow<List<com.jagdeep.shared.browser.KnownBrowser>> = MutableStateFlow(emptyList()),
    /** The assessment turn, for showing who answers and who waits. */
    val turn: AssessmentTurn? = null,
    /** Remembers the start delay chosen for a browser, in minutes. */
    val rememberDelay: (browser: String, minutes: Int) -> Unit = { _, _ -> },
    /** Remembers which browsers were ticked in the Start dialog. */
    val rememberPicked: (Set<String>) -> Unit = {},
) {
    /** A run's name in the [turn]: the primary run's, or its browser's id. */
    fun turnId(run: Run) = if (run.primary) PRIMARY else run.browser.orEmpty()

    /** One run: the browser it is in (null: the single, unnamed browser) and its controller. */
    data class Run(val browser: String?, val controller: PageController, val primary: Boolean)

    private val extras = MutableStateFlow(emptyList<Run>())

    /** The further runs, besides the primary one. */
    val others: StateFlow<List<Run>> = extras.asStateFlow()

    /** Every run going now, the primary first. */
    fun active(): List<Run> = listOfNotNull(Run(primaryBridge.browser.value, primary, true).takeIf { primary.isActive }) + extras.value

    /** More than one browser runs a routine now. */
    val parallel: Boolean get() = active().size > 1

    /** True for the routines that run inside a browser tab and can run side by side. */
    fun runsInParallel(routine: Routine) =
        routine is CourseAutomationRoutine || routine is DgsELearningRoutine || routine is OceanTGRoutine || routine is MarineSamrajRoutine

    /** The browser [browser] already runs a routine. */
    fun busy(browser: String) = active().any { it.browser == browser }

    /**
     * Starts [routine] in [browser] (null: the single-browser way). Returns why it can't, or null when it started.
     * The primary controller is used whenever it is free; otherwise a further run is made. [runClientId] is the AMC
     * run id of the start set for later this begins, which an SMY run keeps (PageController.handOverRunClientId).
     */
    fun start(routine: Routine, browser: String?, unattended: Boolean = false, runClientId: String? = null): String? {
        primary.takeUnless { it.isActive }?.let { free ->
            free.confirmSignedInProfile = unattended
            free.handOverRunClientId = runClientId
        }
        if (browser == null) {
            if (primary.isActive || extras.value.isNotEmpty()) return CHOOSE_BROWSER
            primaryBridge.bind(null)
            val refusal = primary.start(routine)
            if (refusal == null) primaryBridge.bindToFirstPage()
            return refusal
        }
        if (busy(browser)) return "That browser already runs a routine."
        if (!primary.isActive) {
            if (!primaryBridge.bind(browser)) return "That browser already runs a routine."
            return primary.start(routine)
        }
        if (!runsInParallel(routine)) return "Only one routine of this kind runs at a time."
        if (active().size >= maxRuns) return "At most $maxRuns routines run at once."
        if (primaryBridge.browser.value == null) return UNBOUND_FIRST
        val runScope = scope + SupervisorJob(scope.coroutineContext[kotlinx.coroutines.Job])
        val bridge = ScopedBridge(link, claims, runScope)
        if (!bridge.bind(browser)) { runScope.cancel(); return "That browser already runs a routine." }
        val controller = newRun(bridge, browser, runScope)
        controller.confirmSignedInProfile = unattended
        controller.handOverRunClientId = runClientId
        val refusal = controller.start(routine)
        if (refusal != null) {
            bridge.close()
            runScope.cancel()
            return refusal
        }
        val run = Run(browser, controller, false)
        extras.update { it + run }
        scope.launch {
            controller.state.first { it.activity == null }
            extras.update { list -> list - run }
            bridge.close()
            runScope.cancel()
        }
        return null
    }

    /** Stops the run in [browser]; null stops the primary one. */
    fun stop(browser: String?) {
        if (primary.isActive && primaryBridge.browser.value == browser) primary.stop()
        extras.value.firstOrNull { it.browser == browser }?.controller?.stop()
    }

    fun stopAll() {
        primary.stop()
        extras.value.forEach { it.controller.stop() }
    }

    companion object {
        /** Owner decision, 4 December 2026. */
        const val MAX_RUNS = 5
        const val CHOOSE_BROWSER = "A routine already runs. Choose a browser for this one."
        const val UNBOUND_FIRST = "The running routine was started without choosing a browser. Stop it, then start each routine in its browser."
        const val PRIMARY = "primary"
    }
}
