package com.amc.home.ui.screens

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.amc.home.domain.AssessmentMode
import com.amc.home.domain.BROWSER_TAB
import com.amc.home.domain.CourseModuleAction
import com.amc.home.domain.CourseModuleStatus
import com.amc.home.domain.DelayedStarts
import com.amc.home.domain.HomeViewModel
import com.amc.home.domain.LearningOrder
import com.amc.home.domain.PageActivity
import com.amc.home.domain.QuizLogEntry
import com.amc.home.domain.Routine
import com.amc.home.domain.RunState
import com.amc.home.domain.WAITING
import com.amc.home.domain.shownSmyName
import com.amc.home.ui.components.DgsCourseDialog
import com.amc.home.ui.components.RunPanel
import com.amc.home.ui.navigation.RouteRunningRoutine
import com.amc.ui.components.AppBarTop
import com.amc.ui.components.LocalToastManager
import com.amc.ui.components.LocalTopAppBarManager
import com.amc.ui.components.TopAppBarState
import kotlinx.datetime.toLocalDateTime

/** How a run ends when the person stopped it: then the running screen goes Home instead of showing a summary. */
private val USER_STOPS =
    setOf(
        com.amc.shared.history.RunOutcome.StoppedByUser,
        com.amc.shared.history.RunOutcome.PointerMoved,
        com.amc.shared.history.RunOutcome.ScreenCorner,
    )

@Composable
fun RunningRoutineScreen(viewModel: HomeViewModel, onBack: () -> Unit) {
    val state by viewModel.state.collectAsState()
    val topBar = LocalTopAppBarManager.current
    val toast = LocalToastManager.current
    LaunchedEffect(viewModel) { viewModel.messages.collect { toast.show(it) } }
    SideEffect {
        topBar.value = TopAppBarState(null) { AppBarTop("Running routine", RouteRunningRoutine, onBack, {}, {}) }
    }
    // Everything stopped by you (or the last waiting start cancelled): back to Home. A run that ended by itself, finished
    // or with a problem, keeps its summary here (owner request, 5 December 2026).
    val busy = state.isActive || state.scheduled.isNotEmpty()
    var wasBusy by remember { mutableStateOf(busy) }
    var lastRunWhenBusy by remember { mutableStateOf(state.lastRun) }
    var settling by remember { mutableStateOf(false) }
    LaunchedEffect(busy) {
        if (busy && !wasBusy) lastRunWhenBusy = state.lastRun
        if (!busy && wasBusy) settling = true
        wasBusy = busy
    }
    LaunchedEffect(settling) {
        if (!settling) return@LaunchedEffect
        kotlinx.coroutines.delay(400) // The run's record arrives just after it stops.
        settling = false
        val ended = state.lastRun
        val stoppedByYou = ended == null || ended == lastRunWhenBusy || ended.outcome in USER_STOPS
        if (stoppedByYou && !state.isActive && state.scheduled.isEmpty()) onBack()
    }
    val page = state.page.activity
    state.browserChoice?.let { choice ->
        com.amc.home.ui.components.BrowserChoiceDialog(choice, viewModel::startIn, viewModel::cancelBrowserChoice)
    }
    if (page is PageActivity.Dgs && page.progress.courses.isNotEmpty()) {
        DgsCourseDialog(page.progress.courses, viewModel::selectDgsCourse, viewModel::stop)
    }
    val routine = page?.routine ?: when (val run = state.run) {
        is RunState.Running -> run.routine
        is RunState.CountingDown -> run.routine
        else -> null
    }
    Column(Modifier.widthIn(max = 900.dp).fillMaxWidth().fillMaxHeight()) {
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // One tab per browser, running or waiting to start, named after it; none with a single browser (owner
            // request, 5 December 2026). The Runs overview above the tabs lists them all.
            // One tab per browser ticked at Start, plus any browser running or waiting; each stays whatever its state,
            // with its own Start or Stop and Update time (owner request, 5 December 2026). Others get no tab.
            val tabBrowsers = state.knownBrowsers.filter { browser ->
                browser.pickedLastTime ||
                    state.runs.any { it.browserId == browser.id } || state.scheduled.any { it.browser == browser.id }
            }
            val tabs =
                state.runs.filter { it.browserId == null }.map { it.key to it.browser } + tabBrowsers.map { browser ->
                    (state.runs.firstOrNull { it.browserId == browser.id }?.key ?: (BROWSER_TAB + browser.id)) to
                        browser.name
                }
            val selectedKey =
                state.selectedRun?.takeIf { key -> tabs.any { it.first == key } } ?: tabs.firstOrNull()?.first
            val runShown =
                state.runs.firstOrNull { it.key == selectedKey } ?: state.runs.takeIf { tabs.size <= 1 }?.firstOrNull()
            val browserShown = tabBrowsers.firstOrNull { b ->
                selectedKey == BROWSER_TAB + b.id ||
                    runShown?.browserId == b.id
            }
            val waitingShown = browserShown?.let { b -> state.scheduled.firstOrNull { it.browser == b.id } }
                ?: state.scheduled.firstOrNull { WAITING + it.id == selectedKey }
            // Update time: saves the browser's start time, and moves a start waiting there.
            var timing by remember { mutableStateOf<com.amc.shared.browser.KnownBrowser?>(null) }
            timing?.let { browser ->
                com.amc.home.ui.components.StartTimeDialog(
                    title = "Start time for ${browser.name}",
                    initialMinutes = browser.startDelayMinutes,
                    confirm = "Save",
                    onStart = { chosen ->
                        timing = null
                        viewModel.setStartTime(browser.id, chosen)
                    },
                    onCancel = {
                        timing =
                            null
                    },
                )
            }
            // While anything runs or waits, a browser used here stays listed with its buttons after it stops or is
            // cancelled. Once nothing does, a stop goes Home and a run that ended by itself shows its summary.
            if (state.isActive || state.scheduled.isNotEmpty()) {
                if (tabBrowsers.isNotEmpty()) {
                    // Every ticked browser stays listed, whatever it is doing, with its own buttons (owner request,
                    // 5 December 2026: a cancelled start used to vanish from this list).
                    RunSection("Runs")
                    com.amc.home.ui.components.BrowserRows(
                        tabBrowsers.map { browser ->
                            val run = state.runs.firstOrNull { it.browserId == browser.id }
                            val waiting = state.scheduled.firstOrNull { it.browser == browser.id }
                            com.amc.home.ui.components.BrowserRow(
                                key = run?.key ?: (BROWSER_TAB + browser.id), name = browser.name,
                                user =
                                run?.user ?: browser.smyUser,
                                run = run, waiting = waiting,
                                startLabel = if (browser.startDelayMinutes <=
                                    0
                                ) {
                                    "Start"
                                } else {
                                    "Start in ${DelayedStarts.delayText(browser.startDelayMinutes)}"
                                },
                                onStart = { viewModel.startOne(browser.id, browser.startDelayMinutes) },
                                onStop = {
                                    if (run !=
                                        null
                                    ) {
                                        viewModel.stopRun(run.key)
                                    } else {
                                        waiting?.let { viewModel.cancelScheduled(it.id) }
                                    }
                                },
                                onStartNow = waiting?.let { w -> { viewModel.reschedule(w.id, 0) } },
                                onUpdateTime = { timing = browser },
                            )
                        },
                        selectedKey,
                        viewModel::selectRun,
                    )
                    if (tabs.size > 1) com.amc.home.ui.components.BrowserTabs(tabs, selectedKey, viewModel::selectRun)
                }
                if (browserShown != null && tabs.size > 1) {
                    com.amc.home.ui.components.BrowserControls(
                        name = browserShown.name,
                        status = when {
                            runShown != null -> "Running"
                            waitingShown != null -> "Waiting to start"
                            else -> "Not running"
                        },
                        startLabel = if (browserShown.startDelayMinutes <=
                            0
                        ) {
                            "Start"
                        } else {
                            "Start in ${DelayedStarts.delayText(browserShown.startDelayMinutes)}"
                        },
                        running = runShown != null || waitingShown != null,
                        onStart = { viewModel.startOne(browserShown.id, browserShown.startDelayMinutes) },
                        onStartNow = waitingShown?.let { w -> { viewModel.reschedule(w.id, 0) } },
                        onStop = {
                            if (runShown !=
                                null
                            ) {
                                viewModel.stopRun(runShown.key)
                            } else {
                                waitingShown?.let { viewModel.cancelScheduled(it.id) }
                            }
                        },
                        onUpdateTime = { timing = browserShown },
                    )
                }
                if (waitingShown != null && runShown == null) {
                    com.amc.home.ui.components.WaitingStartPanel(waitingShown)
                } else if (state.isActive && (runShown != null || tabs.size <= 1)) {
                    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(routine?.name.orEmpty(), style = MaterialTheme.typography.titleLarge)
                        if (page is PageActivity.Automation) {
                            Text(
                                "Current module: ${page.context.module ?: "Choosing a module"}",
                                style = MaterialTheme.typography.headlineSmall,
                                modifier = Modifier.semantics { heading() },
                            )
                        }
                    }
                    state.page.inactivityWarning?.let { warning ->
                        Text(
                            warning,
                            modifier = Modifier.padding(horizontal = 16.dp),
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    if (page != null) {
                        state.page.extension.warning?.let { warning ->
                            Text(
                                warning,
                                modifier = Modifier.padding(horizontal = 16.dp),
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                    RunPanel(
                        state, viewModel::start, viewModel::stop, viewModel::requestAccess,
                        onApproveAssessment = viewModel::approveAssessment,
                        onManualAnswer =
                        viewModel::confirmManualAnswer,
                        onProgressProfile = viewModel::confirmProgressProfile,
                        onRetryAssessment =
                        viewModel::retryAssessment,
                        onSaveReviewedAnswers = viewModel::saveReviewedAnswers,
                        showStopControl =
                        false,
                        showProgressSummary = false,
                        statusHeading = if (page is PageActivity.Automation) {
                            if (page.approval != null || page.failure != null || page.manualAnswer != null ||
                                page.progressProfile != null
                            ) {
                                "Needs your attention"
                            } else {
                                "Live status"
                            }
                        } else if (page is PageActivity.Dgs &&
                            page.progress.needsAttention
                        ) {
                            "Needs your attention"
                        } else {
                            null
                        },
                    )
                    if (page is PageActivity.Automation &&
                        (page.context.lesson != null || page.context.question != null || page.manualAnswer != null)
                    ) {
                        RunSection("Current activity")
                        page.context.lesson?.let { Detail("Lesson", it) }
                        (page.manualAnswer?.question ?: page.context.question)?.let { Detail("Question", it) }
                    }
                    if (page is PageActivity.Automation) page.answers?.let { AnswerSources(it) }
                    if (page is PageActivity.Automation) QuizLog(page.quizLog)
                    if (page is PageActivity.Dgs) {
                        RunSection("DGS study progress")
                        page.progress.courseName?.let { Detail("Selected course", it) }
                        Detail("DGS profile", page.progress.accountName.ifBlank { "Checking DGS" })
                        Detail("Current page", page.progress.page)
                        Detail("Pages read", page.progress.pagesRead.toString())
                        Detail(
                            "Total study time",
                            "${page.progress.activeMillis / 3_600_000} h ${(page.progress.activeMillis / 60_000) % 60} min ${page.progress.activeMillis / 1000 % 60} sec",
                        )
                        Detail(
                            "This run",
                            "${page.progress.currentRunMillis / 60_000} min ${page.progress.currentRunMillis / 1000 % 60} sec",
                        )
                        Detail(
                            "Saving",
                            if (page.progress.lastSavedAt !=
                                null
                            ) {
                                "Checkpoint saved · every 5 seconds"
                            } else {
                                "Waiting for first checkpoint"
                            },
                        )
                        Detail(
                            "Required / previously credited",
                            "${page.progress.requiredHours} h / ${page.progress.baselineHours} h",
                        )
                        Detail(
                            "Videos completed",
                            "${page.progress.completedVideos} / ${page.progress.observedVideos} observed",
                        )
                        Detail(
                            "Remaining study estimate",
                            "${(
                                ((page.progress.requiredHours - page.progress.baselineHours) * 3_600_000).toLong() -
                                    page.progress.activeMillis
                                ).coerceAtLeast(
                                0,
                            ) / 60_000} min",
                        )
                        Detail("Actual video speed", page.progress.actualSpeed?.let { "$it×" } ?: "No active video")
                        Detail(
                            "Reading pass",
                            if (page.progress.reviewing) "Reviewing while time remains" else "Reading course content",
                        )
                        Detail("Assessments", "Manual · not automated")
                        Detail("Reserved answer bank", page.routine.answerBank)
                    }
                    if (page is PageActivity.Ocean) {
                        RunSection("OLP learning progress")
                        Detail("Status", page.progress.detail)
                        Detail("Current chapter", page.progress.chapter ?: "Waiting for course details")
                        Detail(
                            "Slide",
                            page.progress.slide?.let { current -> "$current / ${page.progress.slideCount ?: "?"}" }
                                ?: "No slide open",
                        )
                        Detail("Final assessment", "Manual · not automated")
                        Text(
                            "Keep the OLP course tab active and Chrome in front while the routine searches, opens chapters and watches media.",
                            Modifier.padding(horizontal = 16.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (page !is PageActivity.Automation) {
                        RunSection("Run progress")
                        val clicks = when (page) {
                            is PageActivity.Dgs -> page.progress.clicks
                            is PageActivity.ScrollClick -> page.progress.clicks
                            else -> (state.run as? RunState.Running)?.clicks ?: 0
                        }
                        Detail("Clicks", clicks.toString())
                        if (page != null) Detail("Chrome", if (state.page.isConnected) "Connected" else "Not connected")
                    }
                    if (page is PageActivity.ScrollClick) {
                        Detail(
                            "Round",
                            "${page.progress.round} of ${page.progress.rounds}",
                        )
                    }
                    if (page is PageActivity.Automation) {
                        page.progressSummary?.let { summary ->
                            val assessments = page.modules.filter { it.assessmentPassed }
                            Detail("Profile", com.amc.home.domain.shownSmyName(summary.displayName))
                            Detail(
                                "Modules complete",
                                "${page.modules.count {
                                    it.videosComplete && it.assessmentPassed
                                }} / ${page.modules.size}",
                            )
                            Detail("Assessments passed", "${assessments.size}")
                            Detail(
                                "Answers",
                                "${assessments.sumOf {
                                    it.automaticAnswers
                                }} automatic · ${assessments.sumOf { it.manualAnswers }} manual",
                            )
                            Detail(
                                "Recorded course time",
                                formatDuration(
                                    page.modules.sumOf {
                                        it.videoDurationMillis +
                                            it.assessmentDurationMillis
                                    },
                                ),
                            )
                        }
                    }
                    if (page is PageActivity.Automation && page.modules.isNotEmpty()) {
                        CourseModuleProgress(
                            page.modules,
                            page.moduleAction,
                            viewModel::runCourseModule,
                            viewModel::stopCourseModule,
                        )
                    }
                    if (page is PageActivity.Automation) {
                        RunSection("Settings")
                        page.liveStatus?.let { Detail("Phone", it) }
                        Detail(
                            "Order",
                            if (page.routine.learningOrder ==
                                LearningOrder.VideosFirst
                            ) {
                                "All videos first, then assessments"
                            } else {
                                "Assessment after each module"
                            },
                        )
                        Detail(
                            "Assessments",
                            if (!page.routine.answerAssessments) {
                                "Off: you do them"
                            } else {
                                when (page.routine.assessmentMode) {
                                    AssessmentMode.Manual -> "Manual: you do them in Chrome"
                                    AssessmentMode.Review -> "Asks before each start"
                                    AssessmentMode.Automatic -> "Starts by itself"
                                }
                            },
                        )
                        if (page.routine.answerAssessments && page.routine.assessmentMode != AssessmentMode.Manual) {
                            Detail(
                                "Submit",
                                if (page.routine.submitsAutomatically) {
                                    "By itself when every answer is from the bank"
                                } else {
                                    "Asks you"
                                },
                            )
                        }
                    } else {
                        routine?.let { Detail("Routine type", it.kind.label) }
                    }
                }
            } else {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Run finished", style = MaterialTheme.typography.headlineMedium)
                    state.lastRun?.let { record ->
                        Text(record.routineName, style = MaterialTheme.typography.titleLarge)
                        Text(record.outcome.label)
                        Text("${record.clicks} clicks")
                    } ?: Text("No routine is running.")
                    TextButton(onClick = onBack) { Text("Back to Home") }
                }
            }
        }
        if (state.isActive) {
            HorizontalDivider()
            Row(
                Modifier.fillMaxWidth().padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Button(
                    onClick = viewModel::stop,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                ) {
                    Icon(Icons.Default.Stop, null, Modifier.size(18.dp))
                    Text(
                        if (state.runs.size >
                            1
                        ) {
                            "Stop all"
                        } else {
                            "Stop"
                        },
                        Modifier.padding(start = 8.dp),
                    )
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        if (state.floatingControls) {
                            "The floating Stop button also stops the routine"
                        } else {
                            "${state.toggleHotKey.name} also stops the routine"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        "Back keeps it running.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/** Where this run's answers came from (owner request, 4 December 2026): the open assessment's, and what it learned. */
@Composable
private fun AnswerSources(answers: com.amc.home.domain.amc.LiveAnswerCounts) {
    val open = answers.assessment
    if (open == null && answers.learned.isEmpty()) return
    RunSection("Answers")
    open?.let {
        val answered = it.bank + it.phone + it.browser
        Detail(
            "This assessment",
            (it.total?.let { total -> "$answered of $total" } ?: "$answered") +
                " · ${it.bank} bank" + (if (it.phone > 0) " · ${it.phone} phone" else "") +
                (if (it.browser > 0) " · ${it.browser} browser" else ""),
        )
    }
    if (answers.learned.isNotEmpty()) {
        Detail("Learned this run", answers.learned.sumOf { it.count }.toString())
        answers.learned.forEach { one ->
            Detail(
                when (one.source) {
                    "quiz" -> "Quiz"
                    "assessment" -> "Assessment review"
                    "phone" -> "Phone"
                    else -> "Browser"
                },
                "${one.count} · ${one.from}",
            )
        }
    }
}

@Composable
private fun CourseModuleProgress(
    modules: List<CourseModuleStatus>,
    activeAction: CourseModuleAction?,
    run: (String, CourseModuleAction) -> Unit,
    stop: () -> Unit,
) {
    RunSection("Module progress")
    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            "All ${modules.size} modules are shown. Status is saved locally as videos, assessments and certificates finish.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (activeAction != null) {
            Text(
                "The main routine is paused while the selected module action runs. It resumes when you stop or finish it.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        modules.forEach { module ->
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
                tonalElevation = 1.dp,
            ) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(module.module, style = MaterialTheme.typography.titleSmall)
                    Text(
                        "Videos: ${if (module.videosTotal > 0) {
                            "${module.videosCompleted}/${module.videosTotal}"
                        } else if (module.videosComplete) {
                            "complete"
                        } else {
                            "not started"
                        }} · " +
                            "Quizzes: ${if (module.quizzesTotal > 0) {
                                "${module.quizzesCompleted}/${module.quizzesTotal}"
                            } else if (module.quizzesComplete) {
                                "complete"
                            } else {
                                "not started"
                            }}" +
                            (
                                if (module.quizAnswersLearned >
                                    0
                                ) {
                                    " (${module.quizAnswersLearned} answers learned)"
                                } else {
                                    ""
                                }
                                ) +
                            " · " +
                            "Assessment: ${if (module.assessmentPassed) "passed" else "not passed"}" +
                            (
                                if (module.assessmentAttempts >
                                    0
                                ) {
                                    " (${module.assessmentAttempts} attempt${if (module.assessmentAttempts == 1) "" else "s"})"
                                } else {
                                    ""
                                }
                                ) +
                            " · " +
                            "Score: ${module.assessmentScore?.let { "${it.toInt()}%" } ?: "—"}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        "Answers: ${module.automaticAnswers} automatic, ${module.manualAnswers} manual · " +
                            "Certificate: ${if (module.certificateSaved) "saved" else "not saved"}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        "Time: videos ${formatDuration(
                            module.videoDurationMillis,
                        )} · assessment ${formatDuration(module.assessmentDurationMillis)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = { run(module.module, CourseModuleAction.Videos) }) { Text("Run videos") }
                        TextButton(enabled = module.videosComplete, onClick = {
                            run(module.module, CourseModuleAction.Quizzes)
                        }) { Text("Run quizzes") }
                        TextButton(enabled = module.videosComplete, onClick = {
                            run(module.module, CourseModuleAction.Assessment)
                        }) { Text("Run assessment") }
                        if (activeAction != null) TextButton(onClick = stop) { Text("Stop selected") }
                    }
                }
            }
        }
    }
}

private fun formatDuration(millis: Long): String {
    val totalSeconds = millis / 1000
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return if (hours > 0) "${hours}h ${minutes}m" else "${minutes}m ${seconds}s"
}

/** Quiz and assessment steps as they happen, newest first (owner request, 4 December 2026). */
@Composable
private fun QuizLog(entries: List<QuizLogEntry>) {
    RunSection("Quizzes and assessments")
    if (entries.isEmpty()) {
        Text(
            "Nothing yet. Each question, the answer chosen, the site's verdict and what was learned show here.",
            Modifier.padding(horizontal = 16.dp),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    // A fixed-height box that scrolls on its own, so a long run never pushes the rest of the screen down
    // (owner request, 4 December 2026). The newest line is at the top.
    if (entries.isNotEmpty()) {
        Column(
            Modifier.padding(horizontal = 16.dp).fillMaxWidth().height(QUIZ_LOG_HEIGHT)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.small)
                .verticalScroll(rememberScrollState()).padding(8.dp)
                .semantics { liveRegion = LiveRegionMode.Polite },
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            entries.forEach { entry ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        clockTime(entry.atMillis),
                        Modifier.widthIn(min = 64.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        entry.text,
                        Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyMedium,
                        color =
                        if (entry.problem) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
    }
}

private val QUIZ_LOG_HEIGHT = 200.dp

private fun clockTime(millis: Long): String {
    val time = kotlin.time.Instant.fromEpochMilliseconds(
        millis,
    ).toLocalDateTime(kotlinx.datetime.TimeZone.currentSystemDefault()).time
    return "${time.hour.toString().padStart(
        2,
        '0',
    )}:${time.minute.toString().padStart(2, '0')}:${time.second.toString().padStart(2, '0')}"
}

@Composable
private fun RunSection(title: String) {
    HorizontalDivider(Modifier.padding(horizontal = 16.dp))
    Text(
        title,
        Modifier.padding(horizontal = 16.dp).semantics {
            heading()
        },
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.primary,
    )
}

@Composable
private fun Detail(label: String, value: String) {
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
        if (maxWidth < 420.dp) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    label,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(value, style = MaterialTheme.typography.bodyMedium)
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.Top) {
                Text(
                    label,
                    Modifier.weight(0.4f),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(value, Modifier.weight(0.6f), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}
