package com.amc.home.domain

import com.amc.autopilot.automation.DesktopAutomation
import com.amc.autopilot.automation.InputAccess
import com.amc.autopilot.automation.ScreenPoint
import com.amc.autopilot.localbridge.LocalBridge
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
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

data class CourseRunContext(val module: String? = null, val lesson: String? = null, val question: String? = null)

/** One line of the running routine's quiz and assessment log: what happened, when, and whether it went wrong. */
data class QuizLogEntry(val atMillis: Long, val text: String, val problem: Boolean = false)

/** The Chrome routine that's running. */
sealed interface PageActivity {
    val routine: Routine

    data class Dgs(override val routine: DgsELearningRoutine, val progress: DgsProgress) : PageActivity

    data class ScrollClick(override val routine: ScrollClickRoutine, val progress: ScrollClickProgress) : PageActivity

    data class Automation(
        override val routine: CourseAutomationRoutine,
        val detail: String,
        /** A short secondary line under [detail]: quiz learning, a quiz answer not saved, or sound unavailable. */
        val note: String? = null,
        /** [detail] asks the user to act (an unknown answer, a missing module bank); shown in the error colour. */
        val detailIsAlert: Boolean = false,
        val clicks: Long = 0,
        val approval: CourseApprovalRequest? = null,
        val manualAnswer: ManualAnswerRequest? = null,
        val failure: AssessmentFailureRequest? = null,
        val context: CourseRunContext = CourseRunContext(),
        val progressProfile: ProgressProfileRequest? = null,
        val progressSummary: CourseProgressSummary? = null,
        val modules: List<CourseModuleStatus> = emptyList(),
        val moduleAction: CourseModuleAction? = null,
        val savingAnswer: Boolean = false,
        /** Where the run's answers came from: the open assessment's, and what it saved to the bank. */
        val answers: com.amc.home.domain.amc.LiveAnswerCounts? = null,
        val answerSaveError: String? = null,
        /** The live connection in words while assessments are monitored remotely. */
        val liveStatus: String? = null,
        /** Quiz and assessment steps of this run, newest first (owner request, 4 December 2026). */
        val quizLog: List<QuizLogEntry> = emptyList(),
    ) : PageActivity

    data class Ocean(override val routine: OceanTGRoutine, val progress: OceanProgress) : PageActivity
}

data class PageState(
    val progressRevision: Long = 0,
    val inactivityWarning: String? = null,
    val extension: com.amc.shared.browser.BrowserExtensionStatus = com.amc.shared.browser.BrowserExtensionStatus(),
    val isSupported: Boolean = true,
    val isConnected: Boolean = false,
    val problem: String? = null,
    val isScrolling: Boolean = false,
    /** The label of the button highlighted in Chrome right now. */
    val foundLabel: String? = null,
    val activity: PageActivity? = null,
    val progressAccounts: List<com.amc.autopilot.database.room.learning.LearningAccount> = emptyList(),
    val savedProgress: CourseProgressSummary? = null,
    val savedProgressProfiles: List<CourseProgressSummary> = emptyList(),
    val progressHistoryError: String? = null,
)

/** Runs the routines that work inside Chrome. [ClickController] uses it so only one routine runs at a time. */
interface PageRunner {
    val state: StateFlow<PageState>

    /** The most recent Chrome routine finished since the app opened. */
    val lastRun: StateFlow<RunRecord?>

    val isActive: Boolean get() = state.value.activity != null

    /** Starts a Chrome routine. Returns why it can't start, or null when it started. */
    fun start(routine: Routine): String?

    /** Returns true when there was a routine to stop. */
    fun stop(): Boolean

    /** Stops a running scroll-and-click routine using its secondary shortcut. */
    fun toggleScrolling()
    fun approveAssessment(token: String) = Unit
    fun confirmManualAnswer(token: String, save: Boolean) = Unit
    fun loadProgressHistory(account: String) = Unit
    fun loadAllProgressHistory() = Unit
    fun refreshCourseProgress() = Unit
    fun confirmProgressProfile(token: String, localName: String) = Unit
    fun saveReviewedAnswers(token: String, answers: Map<String, String>) = Unit
    fun retryAssessment(token: String, automatic: Boolean) = Unit
    fun runCourseModule(module: String, action: CourseModuleAction) = Unit
    fun stopCourseModule() = Unit
    fun selectDgsCourse(id: String) = Unit
}

/** Where there's no Chrome link, as in tests of other routines. */
object NoPageRunner : PageRunner {
    override val state: StateFlow<PageState> = MutableStateFlow(PageState(isSupported = false)).asStateFlow()
    override val lastRun: StateFlow<RunRecord?> = MutableStateFlow<RunRecord?>(null).asStateFlow()
    override fun start(routine: Routine): String = "This kind of routine works with Chrome on a computer."
    override fun stop() = false
    override fun toggleScrolling() = Unit
    override fun runCourseModule(module: String, action: CourseModuleAction) = Unit
    override fun stopCourseModule() = Unit
}

/** Shared extension command. Retired helper fields stay inert for older installed extensions. */
@Serializable
internal data class HelperCommand(
    val enabled: Boolean,
    val scrolling: Boolean,
    val pixelsPerSecond: Int,
    val words: List<String>,
    val advance: Long,
    /** The app clicks by itself in this mode, so the extension reports where the page is. */
    val autoRun: Boolean = false,
    val watchVideos: Boolean = false,
    /** During a scroll and click run: the button text to click, once, for request [clickRequest]. */
    val clickText: String? = null,
    val clickRequest: Long = 0,
    /** Monotonic request for the extension to focus Chrome when a routine starts. */
    val focusBrowserRequest: Long = 0,
    /** During a scroll and click run: bring the run's tab to the front (after a 5-second notice) for a screen-spot click. */
    val frontRequest: Long = 0,
    /** Always false; retained until older installed extensions have been reloaded. */
    val course: Boolean = false,
    val courseAutomation: CourseCommand? = null,
    val dgs: DgsCommand? = null,
    val oceanTG: OceanCommand? = null,
)

@Serializable
internal data class HelperEvent(
    val version: String? = null,
    /** The browser that sent it (Page Helper 1.19.0+). */
    val browser: String? = null,
    val progress: String? = null,
    val type: String,
    val label: String? = null,
    val focused: Boolean = false,
    val atBottom: Boolean = false,
    val signature: String? = null,
    val video: String? = null,
    val request: Long? = null,
    val success: Boolean = false,
    /** The watched video's state (extension 1.15.24+), for the run log only. */
    val videoDetail: HelperVideoDetail? = null,
)

@Serializable
internal data class HelperVideoDetail(
    val paused: Boolean? = null,
    val ended: Boolean? = null,
    val currentTime: Double? = null,
    val duration: Double? = null,
    val readyState: Int? = null,
    val networkState: Int? = null,
    val errorCode: Int? = null,
    val muted: Boolean? = null,
    val buffering: Boolean? = null,
)

internal const val BROWSER_APP_NAME = "Google Chrome"

/**
 * Process-scoped, because its keys have to work while Chrome is in front. The extension is told to
 * act only while a Chrome routine runs. Its own clicks each follow a press of the user's key; a scroll
 * and click routine clicks through the operating system at the spot the user picked.
 */
class PageController(
    private val automation: DesktopAutomation,
    private val bridge: LocalBridge,
    preferences: Flow<AppPreferences>,
    private val scope: CoroutineScope,
    private val history: RunHistoryStore,
    private val now: () -> Long,
    private val newId: () -> String,
    private val live: LiveLog = NoLiveLog,
    private val answerBankStore: CourseAnswerBankStore = NoCourseAnswerBankStore,
    private val assessmentAlerts: AssessmentAlerts = AssessmentAlerts { automation.playAlert() },
    private val progressRepository: CourseProgressRepository = NoCourseProgressRepository,
    private val certificateStore: CourseCertificateStore = NoCourseCertificateStore,
    private val dgsStudyRepository: DgsStudyRepository = NoDgsStudyRepository,
    private val dgsElapsedMillis: () -> Long = now,
    extensionStatus: StateFlow<com.amc.shared.browser.BrowserExtensionStatus> =
        MutableStateFlow(com.amc.shared.browser.BrowserExtensionStatus()),
    /** The always-on run log (desktop): every Chrome routine run, its messages, videos, waits and decisions. */
    private val runLog: RunLog = NoRunLog,
    /** Shows assessments live on the account's phones and brings their answers back. */
    private val liveAssessment: com.amc.home.domain.amc.LiveAssessment = com.amc.home.domain.amc.NoLiveAssessment,
    /** System notifications for "needs you" moments (desktop notification centre); none on phones and in tests. */
    private val attentionNotifier: AttentionNotifier = NoAttentionNotifier,
    /** Each run's status for the phones, and their refresh requests (09_LIVE_ASSESSMENT_API.md, Runs and refresh). */
    private val liveRuns: com.amc.home.domain.amc.LiveRuns = com.amc.home.domain.amc.NoLiveRuns,
    /** Names each browser profile and notes the course user it shows (extension 1.19.0+). */
    private val browserDirectory: BrowserDirectory? = null,
    /** The name of the browser this run is bound to ("Browser 2"), or null with one unnamed browser. */
    private val browserLabel: () -> String? = { null },
    /** The browser this run is bound to, or null for the single-browser way. */
    private val browserId: () -> String? = { null },
    /** The assessment turn shared by every browser's run, and this run's name in it; null with one browser. */
    private val turn: AssessmentTurn? = null,
    private val turnId: String = "primary",
    /** Routines run in more than one browser now. */
    private val parallel: () -> Boolean = { false },
    /** Answers saved by the runs in other browsers, so this run uses them at once (owner request, 4 December 2026). */
    private val answerChanges: AnswerBankChanges? = null,
    /** Syncs the Q&A files with AMC and waits (at most about half a minute); null where there is no AMC sync. */
    private val syncAnswers: (suspend () -> Boolean)? = null,
) : PageRunner {
    private var historySelection = ""
    private var lastCourseSnapshot: CourseSnapshot? = null
    private val progressMarkers = mutableMapOf<String, String>()
    private fun observeProgress(channel: String, marker: String) {
        if (progressMarkers[channel] == marker) return
        if (state.value.inactivityWarning !=
            null
        ) {
            runLog.event(
                RunLogSource.Routine,
                "routine.stallCleared",
                mapOf("channel" to channel.substringBefore(':')),
            )
        }
        if (channel !in progressMarkers &&
            progressMarkers.size >= 32
        ) {
            progressMarkers.remove(progressMarkers.keys.first())
        }
        progressMarkers[channel] = marker
        runMovedAt = now()
        mutableState.update { it.copy(progressRevision = it.progressRevision + 1, inactivityWarning = null) }
        stallRecovery?.let { recovery -> onRecoveryStep(recovery.progressed(now())) }
    }
    fun reportInactivity(message: String?) {
        val previous = state.value.inactivityWarning
        if (previous == message) return
        if (previous == null && message != null) {
            runLog.event(
                RunLogSource.Routine,
                "routine.stalled",
                mapOf(
                    "noProgressMs" to STALL_MILLIS,
                    "soundUnavailable" to message.contains("unavailable"),
                    "connected" to state.value.isConnected,
                    "messagesReceived" to bridgeStats.received,
                ),
                RunLogLevel.Warn,
            )
        } else if (previous != null &&
            message == null
        ) {
            runLog.event(RunLogSource.Routine, "routine.stallCleared", mapOf("channel" to "monitor"))
        }
        mutableState.update { it.copy(inactivityWarning = message) }
    }
    override fun refreshCourseProgress() {
        if (courseProgress == null) return
        mutableState.update { state ->
            val activity = state.activity as? PageActivity.Automation ?: return@update state
            state.copy(activity = activity.copy(detail = "Progress saves as you go."))
        }
    }
    override fun loadProgressHistory(account: String) {
        val profile = state.value.progressAccounts.singleOrNull { it.key == account } ?: return
        historySelection = account
        scope.launch {
            try {
                val rows = progressRepository.records(account).filter { it.kind != "profile-use" }
                if (historySelection ==
                    account
                ) {
                    mutableState.update {
                        it.copy(
                            savedProgress = CourseProgressSummary(
                                account,
                                profile.displayName,
                                profile.checkedAt,
                                rows,
                            ),
                            savedProgressProfiles = emptyList(),
                            progressHistoryError = null,
                        )
                    }
                }
            } catch (
                cancelled: CancellationException,
            ) {
                throw cancelled
            } catch (
                _: Exception,
            ) {
                mutableState.update { it.copy(progressHistoryError = "Could not load saved progress.") }
            }
        }
    }
    override fun loadAllProgressHistory() {
        scope.launch {
            try {
                val accounts = progressRepository.accounts().first()
                    .filter { it.key.startsWith("sagarmeinyog:") }
                val summaries = accounts.map { profile ->
                    CourseProgressSummary(
                        profile.key,
                        profile.displayName,
                        profile.checkedAt,
                        progressRepository.records(profile.key).filter { it.kind != "profile-use" },
                    )
                }
                mutableState.update { it.copy(savedProgressProfiles = summaries, progressHistoryError = null) }
            } catch (
                cancelled: CancellationException,
            ) {
                throw cancelled
            } catch (
                _: Exception,
            ) {
                mutableState.update { it.copy(progressHistoryError = "Could not load saved profiles.") }
            }
        }
    }

    /**
     * Set for a run started later by a timer (owner request, 4 December 2026): nobody may be at the computer, so when
     * the signed-in Sagar Mein Yog person is exactly one saved profile, that profile is confirmed without asking.
     * Anyone else signed in is still asked about, as always.
     */
    var confirmSignedInProfile = false
    private var autoConfirmedToken: String? = null

    private fun confirmSignedInProfileIfKnown() {
        if (!confirmSignedInProfile) return
        val request = courseProgress?.request ?: return
        if (request.loading || request.token == autoConfirmedToken) return
        val shown = request.detectedProfileName ?: return
        val match = request.profiles.singleOrNull { sameSmyPerson(it.displayName, shown) } ?: return
        autoConfirmedToken = request.token
        runLog.event(
            RunLogSource.Routine,
            "approval.profileAutoConfirmed",
            mapOf("savedProfiles" to request.profiles.size),
        )
        confirmProgressProfile(request.token, match.key)
    }

    override fun confirmProgressProfile(token: String, localName: String) {
        val tracking = courseProgress ?: return
        scope.launch {
            courseProgressMutex.withLock {
                if (courseProgress !== tracking) return@withLock
                val accepted = tracking.confirm(token, localName, now())
                runLog.event(RunLogSource.Routine, "approval.profileConfirmed", mapOf("accepted" to accepted))
                mutableState.update { state ->
                    val activity = state.activity as? PageActivity.Automation ?: return@update state
                    state.copy(
                        activity = activity.copy(
                            progressProfile = tracking.request,
                            progressSummary = tracking.summary,
                            detail = tracking.detail,
                        ),
                    )
                }
                publish()
                if (accepted) automation.apps.bringToFront(BROWSER_APP_NAME)
            }
        }
    }

    /** The person's choice in the save prompt, on this computer or a phone: the run goes on either way. */
    override fun confirmManualAnswer(token: String, save: Boolean) = useManualAnswer(token, save, automatic = false)

    /** The bank's other answer to the prompt's question, by its token: shown there, and replaced by "Save and continue". */
    private var otherBankAnswer: Pair<String, String>? = null

    /**
     * Saves (when [save]) and uses the answer picked in Chrome. The [automatic] save keeps the prompt open when it fails,
     * so the person decides. Their own choice never does (a failed save used to be repeated for ever, which stopped the
     * run): the answer is then used for this assessment only.
     */
    private fun useManualAnswer(token: String, save: Boolean, automatic: Boolean) {
        val runner = courseAutomation
        // A second press while the first is still saving is ignored.
        val activity = (state.value.activity as? PageActivity.Automation)?.takeUnless { it.savingAnswer }
        val request = runner?.manualAnswer?.takeIf { it.token == token }
        if (runner == null || request == null || activity == null) return
        mutableState.update { it.copy(activity = activity.copy(savingAnswer = save, answerSaveError = null)) }
        val bankStore = activeAnswerBankStore
        scope.launch {
            val result = if (save) saveBrowserAnswer(bankStore, request) else null
            // The page may have moved on while saving: then there is no prompt left to show the result in.
            if (courseAutomation !== runner || runner.manualAnswer?.token != token) {
                updateManualPrompt { it.copy(savingAnswer = false) }
                return@launch
            }
            logManualAnswer(request, save, automatic, result)
            val problem = manualAnswerProblem(bankStore, request, result)
            val keepPrompt = automatic && problem != null
            if (!keepPrompt) applyManualAnswer(runner, request, result, failed = problem != null)
            if (result is AnswerBankSaveResult.Saved) learnedAnswer("browser", "${request.module} assessment")
            updateManualPrompt {
                it.copy(
                    manualAnswer = runner.manualAnswer,
                    savingAnswer = false,
                    answerSaveError = problem.takeIf { keepPrompt },
                )
            }
            if (!keepPrompt) automation.apps.bringToFront(BROWSER_APP_NAME)
        }
    }

    private fun updateManualPrompt(change: (PageActivity.Automation) -> PageActivity.Automation) =
        mutableState.update { state ->
            val current = state.activity as? PageActivity.Automation ?: return@update state
            state.copy(activity = change(current))
        }

    private suspend fun saveBrowserAnswer(
        store: CourseAnswerBankStore,
        request: ManualAnswerRequest,
    ): AnswerBankSaveResult = try {
        store.saveConfirmed(
            request.module,
            listOf(
                ReviewedAnswer(
                    CourseAnswer(request.question, request.options, request.answer),
                    otherBankAnswer?.takeIf { it.first == request.token }?.second ?: request.previousAnswer,
                    AnswerOrigin(AnswerOrigin.BROWSER, "${request.module} assessment"),
                ),
            ),
        )
    } catch (cancelled: kotlinx.coroutines.CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        AnswerBankSaveResult.Unavailable
    }

    private fun logManualAnswer(
        request: ManualAnswerRequest,
        save: Boolean,
        automatic: Boolean,
        result: AnswerBankSaveResult?,
    ) = runLog.event(
        RunLogSource.Answers,
        "answers.manualConfirmed",
        mapOf(
            "questionKey" to runLogQuestionKey(request.question, request.options),
            "moduleIndex" to moduleIndex(request.module),
            "save" to save,
            "automatic" to automatic,
            "result" to result?.let { it::class.simpleName },
        ),
    )

    /** What to tell the person when [result] is a failed save; remembers the bank's other answer to the question. */
    private suspend fun manualAnswerProblem(
        store: CourseAnswerBankStore,
        request: ManualAnswerRequest,
        result: AnswerBankSaveResult?,
    ): String? = when (result) {
        AnswerBankSaveResult.Conflict -> {
            val other = savedAnswer(store, request)
            if (other != null) otherBankAnswer = request.token to other
            other?.let { "The bank has a different answer: “$it”. Save and continue replaces it with yours." }
                ?: "The bank has a different answer. You can continue with yours."
        }

        AnswerBankSaveResult.Invalid -> "The answer bank needs review first. You can continue with your answer."

        AnswerBankSaveResult.Unavailable -> "Couldn't save. Check the answer-bank file, or continue."

        else -> null
    }

    private fun applyManualAnswer(
        runner: CourseAutomationSession,
        request: ManualAnswerRequest,
        result: AnswerBankSaveResult?,
        failed: Boolean,
    ) {
        runner.acceptManualAnswer(request.token, (result as? AnswerBankSaveResult.Saved)?.bank)
        if (failed) {
            val other = otherBankAnswer?.takeIf { it.first == request.token }?.second
            quizEvent(unsavedAnswerLine(result, other), problem = true)
        }
    }

    /** The single answer the bank file holds for the prompt's question now; null when none, several or unreadable. */
    private suspend fun savedAnswer(store: CourseAnswerBankStore, request: ManualAnswerRequest): String? = try {
        store.load()?.entry(
            request.module,
            CourseQuestion("", request.question, request.options.map { CourseOption("", it) }),
        )?.answer
    } catch (cancelled: kotlinx.coroutines.CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }

    override fun saveReviewedAnswers(token: String, answers: Map<String, String>) {
        val runner = courseAutomation ?: return
        val bankStore = activeAnswerBankStore
        val failure = runner.failure?.takeIf { it.token == token } ?: return
        val activity = state.value.activity as? PageActivity.Automation ?: return
        if (activity.savingAnswer || answers.isEmpty()) return
        val reviewed = answers.map { (id, answer) ->
            val question = failure.questions.singleOrNull { it.id == id } ?: return
            if (question.options.count { it == answer } != 1) return
            ReviewedAnswer(
                CourseAnswer(question.question, question.options, answer),
                question.bankAnswer,
                AnswerOrigin(AnswerOrigin.ASSESSMENT, "${failure.module} assessment"),
            )
        }
        mutableState.update { it.copy(activity = activity.copy(savingAnswer = true, answerSaveError = null)) }
        scope.launch {
            val result = try {
                bankStore.saveConfirmed(failure.module, reviewed)
            } catch (
                cancelled: kotlinx.coroutines.CancellationException,
            ) {
                throw cancelled
            } catch (_: Exception) {
                AnswerBankSaveResult.Unavailable
            }
            if (courseAutomation !== runner || runner.failure?.token != token) return@launch
            runLog.event(
                RunLogSource.Answers,
                "answers.reviewSaved",
                mapOf(
                    "count" to reviewed.size,
                    "moduleIndex" to moduleIndex(failure.module),
                    "result" to result::class.simpleName,
                    "questionKeys" to
                        reviewed.joinToString(",") {
                            runLogQuestionKey(it.answer.question, it.answer.options).take(16)
                        },
                ),
            )
            if (result is AnswerBankSaveResult.Saved) {
                runner.configureAnswers(result.bank)
                learnedAnswer("assessment", "${failure.module} assessment", reviewed.size)
            }
            mutableState.update { state ->
                val current = state.activity as? PageActivity.Automation ?: return@update state
                state.copy(
                    activity = current.copy(
                        savingAnswer = false,
                        answerSaveError = if (result is AnswerBankSaveResult.Saved) {
                            "Reviewed corrections saved."
                        } else {
                            "Corrections not saved. Review and try again."
                        },
                    ),
                )
            }
        }
    }

    override fun retryAssessment(token: String, automatic: Boolean) {
        val runner = courseAutomation ?: return
        if (runner.failure?.token != token) return
        runLog.event(
            RunLogSource.Routine,
            "approval.retry",
            mapOf(
                "automatic" to automatic,
                "canRetry" to runner.failure?.canRetry,
            ),
        )
        if (automatic) {
            if (!runner.retryAssessment(token)) return
            mutableState.update { state ->
                val activity = state.activity as? PageActivity.Automation ?: return@update state
                state.copy(activity = activity.copy(failure = null, detail = "Starting the approved retry."))
            }
        } else {
            stop()
        }
        automation.apps.bringToFront(BROWSER_APP_NAME)
    }
    override fun approveAssessment(token: String) {
        val runner = courseAutomation ?: return
        if (runner.approval?.token != token) return
        runLog.event(
            RunLogSource.Routine,
            "approval.granted",
            mapOf(
                "kind" to runner.approval?.kind?.name,
                "moduleIndex" to moduleIndex(runner.approval?.module),
            ),
        )
        runner.approveAssessment(token)
        mutableState.update { state ->
            val activity = state.activity as? PageActivity.Automation ?: return@update state
            state.copy(activity = activity.copy(approval = runner.approval))
        }
        automation.apps.bringToFront(BROWSER_APP_NAME)
    }

    override fun runCourseModule(module: String, action: CourseModuleAction) {
        val runner = courseAutomation ?: return
        runLog.event(
            RunLogSource.Routine,
            "routine.moduleRun",
            mapOf(
                "action" to action.name,
                "moduleIndex" to moduleIndex(module),
            ),
        )
        runner.runModule(module, action)
        mutableState.update { state ->
            val activity = state.activity as? PageActivity.Automation ?: return@update state
            state.copy(activity = activity.copy(detail = runner.detail, moduleAction = action))
        }
        publish()
        automation.apps.bringToFront(BROWSER_APP_NAME)
    }

    override fun stopCourseModule() {
        val runner = courseAutomation ?: return
        runLog.event(RunLogSource.Routine, "routine.moduleStopped")
        runner.stopFocusedModule()
        mutableState.update { state ->
            val activity = state.activity as? PageActivity.Automation ?: return@update state
            state.copy(activity = activity.copy(detail = runner.detail, moduleAction = null))
        }
        publish()
    }
    private var questionAlertKey: String? = null

    /** The last "needs you" moment shown as a system notification, so each is shown once. */
    private var notifiedAttention: String? = null

    /** This SMY run's id on AMC's run list (a UUID), its last status sent, and when the page last moved. */
    private var runClientId: String? = null
    private var lastRunStatus: com.amc.home.domain.amc.LiveRunStatus? = null
    private var lastRunStatusAt = 0L
    private var runMovedAt: Long? = null

    /** A phone's refresh being carried out: its command, the reload request and when it was sent. */
    private var pendingRefresh: Triple<String, Long, Long>? = null
    private var lastRefreshAt: Long? = null

    /** The answer bank file this run reads, to know which saves by other runs concern it. */
    private var activeBankName: String? = null

    /**
     * Another browser's run saved an answer in [saved]'s bank: this run reloads that bank so it uses the answer now
     * (owner request, 4 December 2026). Its own saves already reached it.
     */
    private suspend fun useSharedAnswers(saved: AnswerBankSaved) {
        if (saved.by == turnId) return
        if (saved.by != AnswerBankChanges.FROM_AMC && saved.bank != activeBankName) return
        if (reloadAnswers()) {
            live.log(LiveSource.Routine) {
                if (saved.by ==
                    AnswerBankChanges.FROM_AMC
                ) {
                    "Using the answers just downloaded from AMC"
                } else {
                    "Using an answer another browser's routine saved"
                }
            }
        }
    }

    /** Reads the run's Q&A bank again and gives it to the routine; false when there is nothing to reload. */
    private suspend fun reloadAnswers(): Boolean {
        val activity = state.value.activity ?: return false
        val banks = try {
            when (activity) {
                is PageActivity.Automation -> activeAnswerBankStore.load()

                is PageActivity.Ocean -> activeAnswerBankStore.loadAll(
                    OLP_BUNDLED_ANSWER_BANKS + activity.routine.answerBank,
                )

                else -> return false
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
            ?: return false
        courseProgressMutex.withLock {
            courseAutomation?.refreshSavedAnswers(banks)
            oceanTG?.configureAnswers(banks)
        }
        runLog.event(RunLogSource.Answers, "answers.shared", mapOf("questions" to banks.questionCount))
        return true
    }

    /**
     * Every routine first syncs its answers with AMC, the source of truth (owner request, 4 December 2026). The run
     * starts at once; SMY answers no assessment or quiz until the sync ends. Offline or failed: the local files are used.
     */
    private fun syncAnswersFirst() {
        val sync = syncAnswers ?: return
        val runner = courseAutomation
        runner?.answersChecking = true
        scope.launch {
            val synced = try {
                sync()
            } catch (
                cancelled: kotlinx.coroutines.CancellationException,
            ) {
                throw cancelled
            } catch (_: Exception) {
                false
            }
            if (synced) reloadAnswers()
            runner?.answersChecking = false
            runLog.event(RunLogSource.Answers, "answers.syncedBeforeRun", mapOf("synced" to synced))
            live.log(LiveSource.Routine) {
                if (synced) "Answers checked with AMC" else "Couldn't reach AMC; using the answers on this computer"
            }
        }
    }

    /** True while [syncBeforeAssessment]'s sync is under way, so a page read meanwhile doesn't start another. */
    private var assessmentSyncRunning = false

    /**
     * Syncs with AMC right before a graded assessment starts (owner request, 5 December 2026), then lets it start with
     * the latest answers. Offline or failed: it starts with the answers on this computer, as at the run's start.
     */
    private fun syncBeforeAssessment(runner: CourseAutomationSession, module: String) {
        val sync = syncAnswers ?: return
        if (assessmentSyncRunning) return
        assessmentSyncRunning = true
        live.log(LiveSource.Routine) { "Getting the latest answers from AMC before the $module assessment" }
        scope.launch {
            val synced = try {
                sync()
            } catch (
                cancelled: kotlinx.coroutines.CancellationException,
            ) {
                throw cancelled
            } catch (_: Exception) {
                false
            }
            if (synced) reloadAnswers()
            runner.freshAnswersAt = now()
            runner.freshAnswersNeeded = null
            assessmentSyncRunning = false
            runLog.event(
                RunLogSource.Answers,
                "answers.syncedBeforeAssessment",
                mapOf(
                    "synced" to synced,
                    "moduleIndex" to moduleIndex(module),
                ),
            )
            live.log(LiveSource.Routine) {
                if (synced) {
                    "Answers checked with AMC for $module"
                } else {
                    "Couldn't reach AMC; $module uses the " +
                        "answers on this computer"
                }
            }
        }
    }

    /** Since when this run has held the assessment turn without needing it. */
    private var turnIdleSince: Long? = null
    private var questionAlertAt: Long? = null
    private val alertedAssessmentFailures = mutableSetOf<String>()
    private val assessmentAlertMutex = Mutex()
    private val courseProgressMutex = Mutex()
    private val savedQuizFeedback = mutableSetOf<String>()
    private var quizLearningProblem: String? = null

    /** Newest first; capped at [QUIZ_LOG_SIZE]. */
    private val quizLog = ArrayDeque<QuizLogEntry>()
    private var quizLogDetail: String? = null
    private var quizLogFeedback: String? = null
    private var quizLogResult: String? = null

    /** Adds a line to the quiz and assessment log unless it repeats the newest one. */
    private fun quizEvent(text: String, problem: Boolean = false) {
        if (quizLog.firstOrNull()?.text == text) return
        quizLog.addFirst(QuizLogEntry(now(), text, problem))
        while (quizLog.size > QUIZ_LOG_SIZE) quizLog.removeLast()
    }
    private var quizLearningStatus: String? = null
    private var quizLearningStatusUntil = 0L
    private var quizNewQuestions = 0
    private var quizUpdatedQuestions = 0
    private var quizSavedAnswers = 0
    private var failedAudioAttention: String? = null
    private var lastCourseInventoryAt = 0L
    private val pageReading = MutableStateFlow<PageReading?>(null)
    private val currentPreferences: StateFlow<AppPreferences> = preferences.stateIn(
        scope,
        SharingStarted.Eagerly,
        AppPreferences(),
    )
    private val mutableState = MutableStateFlow(
        PageState(
            isSupported =
            automation.access.access() != InputAccess.Unsupported,
            extension = extensionStatus.value,
            // A run made for a browser that is already there can start at once (several browsers, 4 December 2026).
            isConnected = bridge.connected.value,
        ),
    )
    private val mutableLastRun = MutableStateFlow<RunRecord?>(null)
    private val scrollClickRun = ScrollClickRun(automation.pointer, automation.access) {
        if (!state.value.isConnected) RunOutcome.BrowserDisconnected else null
    }
    private var job: Job? = null
    private var lastPublished: String? = null
    private var textRequest = 0L
    private var focusBrowserRequest = 0L
    private var frontRequest = 0L
    private var pendingText: String? = null
    private var courseAutomation: CourseAutomationSession? = null
    private var oceanTG: OceanTGSession? = null
    private val oceanProgressMutex = Mutex()
    private var activeAnswerBankStore: CourseAnswerBankStore = answerBankStore
    private var courseProgress: CourseProgressSession? = null

    /** Reloads the Sagar Mein Yog tab once when a run stops moving; null outside such a run. */
    private var stallRecovery: CourseStallRecovery? = null

    /** Shown instead of the usual status while the course tab is coming to the front, or waits for the user. */
    private var courseFrontNotice: String? = null
    private val courseChunks = CourseSnapshotAssembler()

    /**
     * Messages from Chrome wait here, so a slow step (a database write, an answer-bank save) never
     * holds up the bridge: its own buffer is small and drops what doesn't fit, which used to lose
     * snapshot chunks and action replies and leave a run waiting for a reply that had been dropped.
     */
    private val inbox = Channel<String>(INBOX_CAPACITY)
    private var inboxDropped = 0L
    private var courseRunSequence = 0L
    private var lastCourseSnapshotSummary: String? = null

    // Run-log state: reset when each Chrome routine starts.
    private val videoSampler = VideoLogSampler()
    private val bridgeStats = BridgeLogStats()
    private var clickSampler = ClickLogSampler(now)
    private var ticker: Job? = null
    private var lastReason: String? = null
    private var lastActionKey: String? = null
    private var lastDecisionKey: String? = null
    private var lastPageState: String? = null
    private var lastPhase: ScrollClickPhase? = null
    private var phaseSince = 0L
    private var runStartedAt = 0L
    private var dgsStaleLogged = false
    private val loggedLookups = mutableSetOf<String>()

    private fun bridgeData(): Map<String, Any?> = state.value.let {
        mapOf(
            "connected" to it.isConnected,
            "bridgeProblem" to (it.problem != null),
            "extensionVersion" to it.extension.connectedVersion,
            "bundledVersion" to it.extension.latestVersion,
            "extensionWarning" to (it.extension.warning != null),
        )
    }

    private fun moduleIndex(module: String?): Int? = module?.let { name ->
        SAGAR_MEIN_YOG_MODULES.indexOfFirst {
            CourseAnswerBank.normalize(it) == CourseAnswerBank.normalize(name)
        }.takeIf {
            it >=
                0
        }
    }

    /** Logs a routine's status line as a reason template when it changes (see [reasonTemplate]). */
    private fun logReason(detail: String, sensitive: List<String?>, extra: Map<String, Any?> = emptyMap()) {
        val reason = reasonTemplate(detail, sensitive)
        if (reason == lastReason) return
        lastReason = reason
        runLog.event(RunLogSource.Routine, "routine.step", mapOf("reason" to reason) + extra)
    }

    private fun logLookup(question: CourseQuestion, found: Boolean, module: String?) {
        val key = runLogQuestionKey(question.text, question.options.map { it.text })
        if (!loggedLookups.add("$key:$found") || loggedLookups.size > 5_000) return
        runLog.event(
            RunLogSource.Answers,
            "answers.lookup",
            mapOf(
                "questionKey" to key,
                "found" to found,
                "options" to question.options.size,
                "moduleIndex" to moduleIndex(module),
            ),
            if (found) RunLogLevel.Info else RunLogLevel.Warn,
        )
    }

    private fun refusalCode(refusal: String): String = when {
        refusal == state.value.problem -> "bridgeProblem"
        refusal == NOT_CONNECTED -> "extensionNotConnected"
        refusal == com.amc.shared.answers.QA_DATABASES_NEEDED -> "qaDatabaseMissing"
        refusal == state.value.extension.warning || refusal.startsWith(RELOAD_PAGE_HELPER) -> "extensionNeedsReload"
        refusal.startsWith("Allow Accessibility") -> "accessibilityPermissionNeeded"
        else -> "notAChromeRoutine"
    }

    /** Once a second while a Chrome routine runs: silences, message summaries and video heartbeats. */
    private fun tick() {
        val at = now()
        bridgeStats.tick(at, runLog)
        videoSampler.heartbeat(at, runLog)
    }
    private val textClicks = object : TextClicker {
        val done = MutableStateFlow(0L)
        override val clicked: StateFlow<Long> = done
        override fun request(text: String): Long {
            textRequest++
            pendingText = text
            live.log(LiveSource.Routine) { "Looking for the button \"$text\"" }
            publish()
            return textRequest
        }
        override fun clear() {
            if (pendingText == null) return
            pendingText = null
            publish()
        }
    }

    override val state: StateFlow<PageState> = mutableState.asStateFlow()
    override val lastRun: StateFlow<RunRecord?> = mutableLastRun.asStateFlow()

    init {
        publish()
        scope.launch {
            extensionStatus.collect { status ->
                mutableState.update {
                    it.copy(extension = status.copy(connectedVersion = it.extension.connectedVersion))
                }
            }
        }
        scope.launch { liveAssessment.answers.collect(::useRemoteAnswer) }
        scope.launch { liveRuns.refreshRequests.collect(::refreshFromPhone) }
        scope.launch { liveRuns.approvalRequests.collect(::approveFromPhone) }
        answerChanges?.let { changes -> scope.launch { changes.saved.collect { useSharedAnswers(it) } } }
        scope.launch {
            bridge.connected.collect { connected ->
                live.log(LiveSource.Chrome) { if (connected) "Extension connected" else "Extension not connected" }
                runLog.event(
                    RunLogSource.Bridge,
                    if (connected) "bridge.connected" else "bridge.disconnected",
                    emptyMap(),
                    if (connected) RunLogLevel.Info else RunLogLevel.Warn,
                )
                // Nothing is highlighted, as far as anyone knows, without a connection.
                mutableState.update {
                    it.copy(
                        isConnected = connected,
                        foundLabel = it.foundLabel.takeIf {
                            connected
                        },
                        extension = if (connected) it.extension else it.extension.copy(connectedVersion = null),
                    )
                }
            }
        }
        scope.launch {
            bridge.problem.collect { problem ->
                if (problem != null) live.log(LiveSource.Chrome) { "Link problem: $problem" }
                if (problem !=
                    null
                ) {
                    runLog.event(
                        RunLogSource.Bridge,
                        "bridge.problem",
                        mapOf("problem" to problem),
                        RunLogLevel.Error,
                    )
                }
                mutableState.update { it.copy(problem = problem) }
            }
        }
        scope.launch {
            progressRepository.accounts().collect { accounts ->
                mutableState.update { it.copy(progressAccounts = accounts) }
            }
        }
        scope.launch {
            bridge.incoming.collect { raw ->
                if (inbox.trySend(raw).isFailure && inboxDropped++ == 0L) {
                    runLog.event(
                        RunLogSource.Bridge,
                        "bridge.inboxFull",
                        mapOf("capacity" to INBOX_CAPACITY),
                        RunLogLevel.Warn,
                    )
                }
            }
        }
        scope.launch {
            for (raw in inbox) {
                // One bad message must not stop every later one, which would freeze the run.
                try {
                    onMessage(raw)
                } catch (
                    cancelled: CancellationException,
                ) {
                    throw cancelled
                } catch (e: Exception) {
                    Log.w("Chrome message failed: ${e.message}", TAG)
                    runLog.error(RunLogSource.Bridge, "bridge.messageFailed", e)
                }
            }
        }
        scope.launch {
            automation.hotKeys.presses.collect { key ->
                val prefs = currentPreferences.value
                when (key) {
                    prefs.pageScrollHotKey -> toggleScrolling()
                    else -> Unit
                }
            }
        }
    }

    override fun selectDgsCourse(id: String) {
        val runner = dgsSession ?: return
        runner.selectCourse(id, dgsElapsedMillis())
        runLog.event(
            RunLogSource.Routine,
            "routine.courseSelected",
            mapOf(
                "courseIndex" to runner.progress.courses.indexOfFirst {
                    it.id == id
                }.takeIf { it >= 0 },
            ),
        )
        val activity = state.value.activity as? PageActivity.Dgs ?: return
        mutableState.update { it.copy(activity = activity.copy(progress = runner.progress)) }
        publish()
        automation.apps.bringToFront(BROWSER_APP_NAME)
    }

    private var dgsStudy: DgsStudyCoordinator? = null
    private var dgsSession: DgsSession? = null
    private var dgsLastReading = 0L

    /**
     * The AMC run id of a start set for later that this start begins ("Starts set for later"), set just before
     * [start] and used by that start only. An SMY run reports under it, so the phones see the waiting run move on
     * instead of a new one; other routines don't report runs, and DelayedStarts ends the waiting run for them.
     */
    var handOverRunClientId: String? = null

    override fun start(routine: Routine): String? {
        val handedClientId = handOverRunClientId
        handOverRunClientId = null
        if (isActive) return null
        progressMarkers.clear()
        observeProgress("run", newId())
        val refusal = startOrRefuse(routine, handedClientId)
        live.log(LiveSource.Routine) {
            if (refusal ==
                null
            ) {
                "Started ${routine.name} (${routine.kind.label})"
            } else {
                "Didn't start ${routine.name}: $refusal"
            }
        }
        if (refusal != null) {
            // A start that was refused is logged too: "Chrome isn't connected" is often why a routine seems stuck.
            runLog.start(routine.kind.name, routine.name, runLogSettings(routine))
            runLog.event(
                RunLogSource.Routine,
                "routine.refused",
                mapOf("reason" to refusalCode(refusal)) + bridgeData(),
                RunLogLevel.Warn,
            )
            runLog.end(NOT_STARTED)
        }
        return refusal
    }

    /**
     * Why Page Helper must be reloaded first, naming the browser profile that runs an older version (owner requests,
     * 5 December 2026). Only a browser the run uses matters: a run bound to a browser checks that one; an unbound run
     * starts while any connected browser is up to date, and takes its page only from such a browser
     * ([ScopedBridge.bindToFirstPage]); it is refused only when every connected browser is out of date.
     */
    private fun extensionRefusal(): String? {
        val extension = state.value.extension
        extension.folderProblem?.let { return it }
        val latest = extension.latestVersion ?: return null
        val reported = browserDirectory?.browsers?.value.orEmpty().filter {
            it.connected && it.extensionVersion != null
        }
        val bound = browserId()
        val relevant = if (bound != null) reported.filter { it.id == bound } else reported
        if (relevant.isEmpty()) return extension.warning
        val old = relevant.filter { it.extensionVersion != latest }
        if (old.size < relevant.size) return null
        val where = old.joinToString(", ") { "${it.name} (${it.extensionVersion})" }
        return "$RELOAD_PAGE_HELPER $where: open chrome://extensions in that profile, press reload, then refresh the " +
            "course tab. This app needs $latest."
    }

    private fun startOrRefuse(routine: Routine, handedClientId: String? = null): String? {
        // No Q&A file ships with the app: a course routine waits until its bank's database is downloaded from AMC.
        courseAnswerBank(routine)?.let { bank ->
            if (!answerBankStore.databaseReady(bank)) return com.amc.shared.answers.QA_DATABASES_NEEDED
        }
        state.value.problem?.let { return it }
        if (!state.value.isConnected) return NOT_CONNECTED
        extensionRefusal()?.let { return it }
        return when (routine) {
            is DgsELearningRoutine -> {
                val runner = DgsSession(
                    "${newId()}:${now()}",
                    routine,
                    nativeClicks =
                    automation.access.access() == InputAccess.Granted,
                )
                dgsSession = runner
                dgsStudy = DgsStudyCoordinator(dgsStudyRepository, runner, routine, now())
                dgsLastReading =
                    dgsElapsedMillis()
                launchActivity(PageActivity.Dgs(routine, runner.progress), scrolling = false) {
                    performDgs(routine, runner)
                }
                syncAnswersFirst()
                automation.apps.bringToFront(BROWSER_APP_NAME)
                null
            }

            is CourseAutomationRoutine -> {
                // Always the SMY bank, whatever an older saved routine named (owner decision, 2 December 2026).
                val bankFile = com.amc.shared.answers.DEFAULT_ANSWER_BANK
                activeAnswerBankStore = answerBankStore.forName(bankFile)
                activeBankName = bankFile
                lastCourseInventoryAt = now()
                quizLearningProblem = null
                quizLearningStatus = null
                quizLearningStatusUntil = 0L
                quizLog.clear()
                @OptIn(kotlin.uuid.ExperimentalUuidApi::class)
                runClientId = handedClientId ?: kotlin.uuid.Uuid.random().toString()
                lastRunStatus = null
                runMovedAt = now()
                pendingRefresh = null
                lastRefreshAt = null
                quizLogDetail = null
                quizLogFeedback = null
                quizLogResult = null
                quizNewQuestions = 0
                quizUpdatedQuestions = 0
                quizSavedAnswers = 0
                learnedCounts.clear()
                lastCourseSnapshot = null
                courseAutomation =
                    CourseAutomationSession(
                        "${newId()}:${now()}:${++courseRunSequence}", routine.waitAfterClickMillis,
                        routine.playbackSpeed, routine.answerAssessments, routine.assessmentMode,
                        routine.learningOrder, bankFile, routine.answerQuizzes,
                        routine.autoDownloadCertificates, routine.remoteAssist, routine.submitsAutomatically,
                    )
                        .also { session ->
                            session.onAnswerLookup =
                                { question, found -> logLookup(question, found, session.currentModule) }
                            session.assessmentTurnBusy = { turn?.busyFor(turnId) == true }
                        }
                courseProgress =
                    if (progressRepository.available) {
                        CourseProgressSession(
                            progressRepository,
                            courseAutomation!!.session,
                            routine.waitAfterClickMillis,
                        )
                    } else {
                        null
                    }
                courseChunks.clear()
                stallRecovery = CourseStallRecovery()
                courseFrontNotice = null
                launchActivity(
                    PageActivity.Automation(
                        routine.copy(answerBank = bankFile),
                        courseProgress?.detail ?: "Looking for an open Sagar Mein Yog page in Chrome.",
                        progressProfile = courseProgress?.request,
                        // Show the complete course catalogue immediately. The live
                        // snapshot then replaces these rows with saved statuses.
                        modules = moduleStatuses(null),
                    ),
                    scrolling = false,
                ) { performCourseAutomation(routine) }
                syncAnswersFirst()
                automation.apps.bringToFront(BROWSER_APP_NAME)
                null
            }

            is OceanTGRoutine -> {
                val bankFile = com.amc.autopilot.database.qa.QuestionAnswerBankNames.current(routine.answerBank)
                activeAnswerBankStore = answerBankStore.forName(bankFile)
                activeBankName = bankFile
                val runner =
                    OceanTGSession("${newId()}:${now()}", routine.answerPracticeQuestions, routine.courseCodes, now)
                runner.onAnswerLookup = { question, found -> logLookup(question, found, null) }
                oceanTG = runner
                launchActivity(
                    PageActivity.Ocean(routine.copy(answerBank = bankFile), runner.progress),
                    scrolling = false,
                ) {
                    performOceanTG(routine, runner)
                }
                syncAnswersFirst()
                automation.apps.bringToFront(BROWSER_APP_NAME)
                null
            }

            is ScrollClickRoutine -> {
                if (automation.access.access() !=
                    InputAccess.Granted
                ) {
                    return "Allow Accessibility access so clicks can reach Chrome."
                }
                pageReading.value = null
                val progress = ScrollClickProgress(1, routine.rounds, 0, ScrollClickPhase.ReadingPage)
                launchActivity(PageActivity.ScrollClick(routine, progress), scrolling = true) {
                    performScrollClick(routine)
                }
                null
            }

            is ClickRoutine -> "A click routine doesn't run in Chrome."
        }
    }

    /** The Q&A bank a course routine answers from; null for routines that use none (DGS, scroll and click). */
    private fun courseAnswerBank(routine: Routine): String? = when (routine) {
        is CourseAutomationRoutine -> com.amc.shared.answers.DEFAULT_ANSWER_BANK
        is OceanTGRoutine -> routine.answerBank
        is DgsELearningRoutine, is ScrollClickRoutine, is ClickRoutine -> null
    }

    suspend fun awaitStopped() {
        job?.join()
        // Finish an already accepted progress write before the app closes its database.
        courseProgressMutex.withLock { }
    }

    override fun stop(): Boolean {
        val active = isActive
        if (dgsSession != null) {
            dgsSession = null
            publish()
        }
        if (state.value.activity is PageActivity.Automation) {
            courseAutomation = null
            courseProgress = null
            stallRecovery = null
            courseChunks.clear()
            publish()
        }
        if (state.value.activity is PageActivity.Ocean) {
            oceanTG = null
            publish()
        }
        if (active) job?.cancel()
        return active
    }

    /** During a scroll and click routine, this is its stop control. */
    override fun toggleScrolling() {
        when (state.value.activity) {
            is PageActivity.ScrollClick -> {
                live.log(LiveSource.Keys) { "Scroll key: stopping scroll and click" }
                stop()
            }

            is PageActivity.Automation, is PageActivity.Ocean, is PageActivity.Dgs, null -> Unit
        }
    }

    private fun launchActivity(activity: PageActivity, scrolling: Boolean, body: suspend () -> Unit) {
        // Set before launching, so a second press can never start a second routine.
        // Include wall-clock time so an extension worker retained across app restarts still
        // sees this as a fresh request; keep it monotonic if two runs start in one millisecond.
        focusBrowserRequest = maxOf(now(), focusBrowserRequest + 1)
        runStartedAt = now()
        runLog.start(
            activity.routine.kind.name,
            activity.routine.name,
            runLogSettings(activity.routine) +
                mapOf(
                    "stopAtScreenCorner" to currentPreferences.value.stopAtScreenCorner,
                    "stopWhenPointerMoves" to currentPreferences.value.stopWhenPointerMoves,
                ),
        )
        // Which browser profile ran it, by its AutoPilot name, for the records (owner request, 4 December 2026).
        runLog.event(
            RunLogSource.Routine,
            "routine.started",
            bridgeData() + mapOf(
                "accessibility" to automation.access.access().name,
                "browser" to browserLabel(),
            ),
        )
        videoSampler.reset()
        bridgeStats.reset(runStartedAt)
        clickSampler = ClickLogSampler(now)
        lastReason = null
        lastActionKey = null
        lastDecisionKey = null
        lastPageState = null
        lastPhase = null
        phaseSince =
            runStartedAt
        dgsStaleLogged = false
        loggedLookups.clear()
        ticker?.cancel()
        ticker = scope.launch {
            while (true) {
                kotlinx.coroutines.delay(TICK_MILLIS)
                tick()
            }
        }
        mutableState.update { it.copy(activity = activity, isScrolling = scrolling) }
        publish()
        job = scope.launch {
            try {
                body()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                // Logged before the run's end line, which the routine's own finally block writes.
                Log.w("Chrome routine failed: ${e.message}", TAG)
                throw e
            }
        }.also { started ->
            // Cancelled before its first dispatch, the body never runs to reset this.
            started.invokeOnCompletion { if (state.value.activity != null) endActivity() }
        }
    }

    /** Logs an unexpected failure inside a routine body, then lets the run end as Failed. */
    private fun failed(e: Exception): RunOutcome {
        runLog.error(RunLogSource.Routine, "routine.failed", e)
        return RunOutcome.Failed
    }

    private suspend fun performScrollClick(routine: ScrollClickRoutine) {
        val startedAt = now()
        var clicks = 0L
        var outcome = RunOutcome.StoppedByUser
        val prefs = currentPreferences.value
        try {
            // Start is pressed in this app, and nothing is clicked until Chrome is in front.
            live.log(LiveSource.App) { "Bringing $BROWSER_APP_NAME to the front" }
            automation.apps.bringToFront(BROWSER_APP_NAME)
            outcome = scrollClickRun.execute(
                steps = routine.steps,
                rounds = routine.rounds,
                safety = ScrollClickSafety(prefs.stopWhenPointerMoves, prefs.stopAtScreenCorner),
                pages = pageReading,
                setScrolling = ::setRunScrolling,
                texts = textClicks,
                bringToFront = {
                    frontRequest = maxOf(now(), frontRequest + 1)
                    live.log(LiveSource.Chrome) { "Bringing the page to the front in 5 seconds to click" }
                    publish()
                },
                onProgress = { progress ->
                    val previous = (state.value.activity as? PageActivity.ScrollClick)?.progress
                    if (progress.clicks > clicks) {
                        live.log(LiveSource.Click) {
                            "Clicked step ${progress.step} of ${progress.steps} (round ${progress.round} of ${progress.rounds})"
                        }
                        clickSampler.clicked(progress.clicks, runLog)
                    }
                    if (progress.phase != lastPhase || previous?.round != progress.round ||
                        (progress.phase == ScrollClickPhase.ClickingSteps && previous?.step != progress.step)
                    ) {
                        val at = now()
                        runLog.event(
                            RunLogSource.Routine,
                            "routine.phase",
                            mapOf(
                                "phase" to progress.phase.name,
                                "round" to progress.round,
                                "rounds" to progress.rounds,
                                "step" to progress.step,
                                "steps" to progress.steps,
                                "previousPhase" to lastPhase?.name,
                                "previousPhaseMs" to at - phaseSince,
                            ),
                        )
                        if (progress.phase != lastPhase) {
                            lastPhase = progress.phase
                            phaseSince = at
                        }
                    }
                    if (previous == null || previous.phase != progress.phase || previous.round != progress.round) {
                        live.log(LiveSource.Routine) {
                            "Round ${progress.round} of ${progress.rounds}: ${progress.phase.name}"
                        }
                    }
                    clicks = progress.clicks
                    mutableState.update { it.copy(activity = PageActivity.ScrollClick(routine, progress)) }
                },
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("Scroll and click failed: ${e.message}", TAG)
            outcome = failed(e)
        } finally {
            withContext(NonCancellable) {
                endActivity()
                record(routine.name, startedAt, clicks, outcome)
            }
        }
    }

    private suspend fun performDgs(routine: DgsELearningRoutine, runner: DgsSession) {
        val started = now()
        val study = dgsStudy
        var outcome = RunOutcome.StoppedByUser
        try {
            while (true) {
                if (!state.value.isConnected) {
                    outcome = RunOutcome.BrowserDisconnected
                    break
                }
                if (runner.completed) {
                    outcome = RunOutcome.Completed
                    break
                }
                if (dgsElapsedMillis() - dgsLastReading > 4_000) {
                    if (!dgsStaleLogged) {
                        dgsStaleLogged = true
                        runLog.event(
                            RunLogSource.Page,
                            "page.stale",
                            mapOf("sinceReadingMs" to dgsElapsedMillis() - dgsLastReading),
                            RunLogLevel.Warn,
                        )
                    }
                    runner.stale(dgsElapsedMillis() - dgsLastReading)
                    mutableState.update { it.copy(activity = PageActivity.Dgs(routine, runner.progress)) }
                    publish()
                }
                study?.checkpoint(now(), elapsed = dgsElapsedMillis())
                val position = automation.pointer.position()
                if (currentPreferences.value.stopAtScreenCorner && position != null &&
                    automation.pointer.isScreenCorner(position)
                ) {
                    outcome = RunOutcome.ScreenCorner
                    break
                }
                kotlinx.coroutines.delay(250)
            }
        } catch (
            e: CancellationException,
        ) {
            throw e
        } catch (
            e: Exception,
        ) {
            outcome = failed(e)
            throw e
        } finally {
            withContext(NonCancellable) {
                study?.checkpoint(now(), if (runner.completed) "completed" else "stopped", dgsElapsedMillis())
                endActivity()
                record(routine.name, started, runner.progress.clicks, outcome)
            }
        }
    }

    private suspend fun performCourseAutomation(routine: CourseAutomationRoutine) {
        val startedAt = now()
        val runner = courseAutomation
        var outcome = RunOutcome.StoppedByUser
        try {
            // Wait for the extension to find and activate an existing SMY tab before showing
            // the profile prompt or allowing course actions.
            automation.apps.bringToFront(BROWSER_APP_NAME)
            if (routine.answerAssessments || routine.answerQuizzes) {
                val bank = try {
                    activeAnswerBankStore.load()
                } catch (
                    cancelled: kotlinx.coroutines.CancellationException,
                ) {
                    throw cancelled
                } catch (
                    e: Exception,
                ) {
                    runLog.error(RunLogSource.Answers, "answers.loadFailed", e)
                    null
                }
                runLog.event(
                    RunLogSource.Answers,
                    "answers.loaded",
                    mapOf(
                        "loaded" to (bank != null),
                        "questions" to bank?.questionCount,
                    ),
                    if (bank == null) RunLogLevel.Warn else RunLogLevel.Info,
                )
                runner?.configureAnswers(bank)
            }
            while (true) {
                if (!state.value.isConnected) {
                    outcome = RunOutcome.BrowserDisconnected
                    break
                }
                runner?.certificateDownload?.let { target ->
                    if (certificateStore.collectDownloaded(target)) {
                        runner.certificateDownloaded(target)
                        runLog.event(
                            RunLogSource.Routine,
                            "routine.certificateSaved",
                            mapOf("moduleIndex" to moduleIndex(target.module)),
                        )
                        live.log(LiveSource.Routine) { "Saved ${target.module} certificate for ${target.profileName}" }
                    }
                }
                if (runner != null) updateAssessmentAlerts(runner)
                if (runner !=
                    null
                ) {
                    courseProgressMutex.withLock {
                        followTurn(runner)
                        reportRun(runner)
                        expireRefresh()
                    }
                }
                if (runner != null && now() - lastCourseInventoryAt > 5_000 && runner.approval == null &&
                    runner.attention == null &&
                    runner.failure == null &&
                    runner.manualAnswer == null &&
                    courseProgress?.request == null
                ) {
                    mutableState.update { state ->
                        val activity = state.activity as? PageActivity.Automation ?: return@update state
                        val detail = if (lastCourseSnapshot == null || courseProgress?.needsProfileSelection == true) {
                            "Looking for the Sagar Mein Yog page. Open it in Chrome."
                        } else {
                            "Waiting for the course page."
                        }
                        state.copy(activity = activity.copy(detail = detail))
                    }
                }
                val prefs = currentPreferences.value
                val position = automation.pointer.position()
                if (prefs.stopAtScreenCorner && position != null && automation.pointer.isScreenCorner(position)) {
                    outcome = RunOutcome.ScreenCorner
                    break
                }
                val finished = courseProgressMutex.withLock {
                    runner?.completed == true &&
                        courseProgress?.isChecking != true
                }
                if (finished) {
                    outcome = RunOutcome.Completed
                    break
                }
                if (runner != null) checkStallRecovery(runner)
                kotlinx.coroutines.delay(100)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            outcome = failed(e)
            throw e
        } finally {
            withContext(NonCancellable) {
                val clicks = runner?.clicks ?: 0
                if (quizSavedAnswers > 0) {
                    live.log(LiveSource.Routine) {
                        "Quiz learning session: $quizNewQuestions new, $quizUpdatedQuestions updated, $quizSavedAnswers saved"
                    }
                }
                endActivity()
                record(routine.name, startedAt, clicks, outcome)
            }
        }
    }

    private suspend fun performOceanTG(routine: OceanTGRoutine, runner: OceanTGSession) {
        val startedAt = now()
        var outcome = RunOutcome.StoppedByUser
        try {
            val banks = try {
                activeAnswerBankStore.loadAll(OLP_BUNDLED_ANSWER_BANKS + routine.answerBank)
            } catch (
                e: Exception,
            ) {
                runLog.error(RunLogSource.Answers, "answers.loadFailed", e)
                null
            }
            runLog.event(
                RunLogSource.Answers,
                "answers.loaded",
                mapOf(
                    "loaded" to (banks != null),
                    "questions" to banks?.questionCount,
                ),
            )
            runner.configureAnswers(banks)
            while (true) {
                if (!state.value.isConnected) {
                    outcome = RunOutcome.BrowserDisconnected
                    break
                }
                if (runner.progress.completed) {
                    outcome = RunOutcome.Completed
                    break
                }
                kotlinx.coroutines.delay(200)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            outcome = failed(e)
            throw e
        } finally {
            withContext(NonCancellable) {
                endActivity()
                record(routine.name, startedAt, 0, outcome)
            }
        }
    }

    private suspend fun record(name: String, startedAt: Long, clicks: Long, outcome: RunOutcome) {
        val record = RunRecord(newId(), name, startedAt, now(), clicks, outcome)
        live.log(LiveSource.Routine) { "Ended $name: ${outcome.label}, $clicks clicks" }
        runLog.event(
            RunLogSource.Routine,
            "routine.ended",
            mapOf(
                "outcome" to outcome.name,
                "clicks" to clicks,
                "durationMs" to now() - startedAt,
                "messagesReceived" to bridgeStats.received,
            ) + bridgeData(),
        )
        runLog.end(outcome.name)
        mutableLastRun.value = record
        history.add(record)
    }

    private fun setRunScrolling(scrolling: Boolean) {
        if (state.value.isScrolling == scrolling) return
        mutableState.update { it.copy(isScrolling = scrolling) }
        publish()
    }

    private fun endActivity() {
        ticker?.cancel()
        ticker = null
        turn?.release(turnId)
        turnIdleSince = null
        pendingRefresh?.let { liveRuns.result(it.first, done = false, reason = "The run stopped") }
        pendingRefresh = null
        runClientId?.let(liveRuns::end)
        runClientId = null
        lastRunStatus = null
        dgsSession = null
        dgsStudy = null
        courseAutomation = null
        liveAssessment.end()
        liveAsked = null
        oceanTG = null
        courseProgress = null
        stallRecovery = null
        courseFrontNotice = null
        courseChunks.clear()
        questionAlertKey = null
        questionAlertAt = null
        alertedAssessmentFailures.clear()
        failedAudioAttention = null
        mutableState.update { it.copy(activity = null, isScrolling = false) }
        publish()
    }

    private suspend fun onMessage(raw: String) {
        if (runLog.isOpen) bridgeStats.incoming(now(), messageType(raw), raw.length, runLog)
        if (raw.length <= 4_000) {
            val event = runCatching { json.decodeFromString(DgsBrowserAction.serializer(), raw) }.getOrNull()
            if (event?.type == "dgsBrowserAction") {
                val runner = dgsSession ?: return
                runLog.event(
                    RunLogSource.Extension,
                    "extension.ack",
                    mapOf(
                        "routine" to "dgs",
                        "success" to event.success,
                        "problem" to event.problem,
                    ),
                    if (event.success) RunLogLevel.Debug else RunLogLevel.Warn,
                )
                runner.acknowledgeBrowserAction(event)
                val activity = state.value.activity as? PageActivity.Dgs ?: return
                mutableState.update { it.copy(activity = activity.copy(progress = runner.progress)) }
                publish()
                return
            }
        }

        if (raw.length <= 4_000) {
            val event = runCatching { json.decodeFromString(DgsClickEvent.serializer(), raw) }.getOrNull()
            if (event?.type == "dgsClick") {
                val runner = dgsSession ?: return
                if (event.x !in -100_000..100_000 || event.y !in -100_000..100_000 ||
                    !runner.claimNativeClick(event)
                ) {
                    return
                }
                val point = ScreenPoint(event.x, event.y)
                val safe =
                    state.value.isConnected && automation.access.access() == InputAccess.Granted &&
                        automation.apps.frontmost() == BROWSER_APP_NAME &&
                        !automation.pointer.isOverOwnFocusedWindow(point)
                val clicked = safe && automation.pointer.click(
                    point,
                    com.amc.autopilot.automation.PointerButton.Left,
                    1,
                )
                runLog.event(
                    RunLogSource.Click,
                    "click.native",
                    mapOf(
                        "action" to event.action,
                        "safe" to safe,
                        "clicked" to clicked,
                    ),
                    if (clicked) RunLogLevel.Info else RunLogLevel.Warn,
                )
                if (!clicked) {
                    runner.nativeClickFailed(
                        "Couldn't click DGS. Bring Chrome to the front and check Accessibility access.",
                    )
                } else {
                    runner.nativeClickSucceeded()
                    live.log(LiveSource.Click) { "DGS native click: ${event.action}" }
                }
                val activity = state.value.activity as? PageActivity.Dgs ?: return
                mutableState.update { it.copy(activity = activity.copy(progress = runner.progress)) }
                publish()
                return
            }
        }

        if (raw.length <= 16_000) {
            val reading = runCatching { json.decodeFromString(DgsReading.serializer(), raw) }.getOrNull()
            if (reading?.type == "dgsReading") {
                val runner = dgsSession ?: return
                if (reading.session != runner.session) return
                observeProgress(
                    "dgs",
                    listOf(
                        reading.page,
                        reading.courseId,
                        reading.scroll.toInt(),
                        reading.atBottom,
                        reading.videos.map { listOf(it.id, it.position.toLong(), it.ended) },
                    ).toString(),
                )
                if (dgsStaleLogged) {
                    dgsStaleLogged = false
                    runLog.event(RunLogSource.Page, "page.fresh")
                }
                dgsLastReading = dgsElapsedMillis()
                dgsStudy?.read(reading, now(), dgsElapsedMillis())
                videoSampler.observe(
                    now(),
                    reading.videos.map { video ->
                        VideoSample(
                            video.id,
                            state = reading.media.takeIf {
                                reading.videos.size == 1
                            },
                            ended = video.ended,
                            currentTime = video.position,
                            duration = video.duration,
                        )
                    },
                    runLog,
                    "dgs",
                )
                logPageState(
                    "dgs",
                    mapOf(
                        "ready" to reading.ready,
                        "focused" to reading.focused,
                        "atBottom" to reading.atBottom,
                        "media" to reading.media,
                        "next" to reading.next,
                        "previous" to reading.previous,
                        "problem" to (reading.problem != null),
                    ),
                )
                val activity = state.value.activity as? PageActivity.Dgs ?: return
                if (activity.progress.detail !=
                    runner.progress.detail
                ) {
                    live.log(LiveSource.Chrome) { "DGS · ${runner.progress.page}: ${runner.progress.detail}" }
                }
                logReason(
                    runner.progress.detail,
                    listOf(
                        runner.progress.page,
                        runner.progress.courseName,
                        runner.progress.accountName,
                        runner.progress.username,
                        reading.title,
                        reading.course,
                        reading.courseName,
                        reading.accountName,
                    ),
                    mapOf("needsAttention" to runner.progress.needsAttention),
                )
                mutableState.update { it.copy(activity = activity.copy(progress = runner.progress)) }
                publish()
                return
            }
        }
        if (handleOceanMessage(raw)) return
        if (handleCourseMessage(raw)) return
        live.log(LiveSource.Chrome) { "← ${raw.take(MAX_LOGGED_MESSAGE)}" }
        val event = try {
            json.decodeFromString(HelperEvent.serializer(), raw)
        } catch (_: SerializationException) {
            live.log(LiveSource.Chrome) { "Ignored a message that isn't valid" }
            runLog.event(
                RunLogSource.Extension,
                "extension.invalidMessage",
                mapOf(
                    "bytes" to raw.length,
                    "type" to messageType(raw),
                ),
                RunLogLevel.Warn,
            )
            return
        } catch (_: IllegalArgumentException) {
            live.log(LiveSource.Chrome) { "Ignored a message that isn't valid" }
            runLog.event(
                RunLogSource.Extension,
                "extension.invalidMessage",
                mapOf(
                    "bytes" to raw.length,
                    "type" to messageType(raw),
                ),
                RunLogLevel.Warn,
            )
            return
        }
        when (event.type) {
            "extensionVersion" -> {
                val version = event.version?.takeIf { Regex("[0-9]{1,5}(?:\\.[0-9]{1,5}){0,3}").matches(it) }
                if (version !=
                    state.value.extension.connectedVersion
                ) {
                    runLog.event(
                        RunLogSource.Extension,
                        "extension.version",
                        mapOf("extensionVersion" to version, "bundledVersion" to state.value.extension.latestVersion),
                    )
                }
                browserDirectory?.observeVersion(event.browser, version)
                mutableState.update { it.copy(extension = it.extension.copy(connectedVersion = version)) }
            }

            "found" -> {
                if (event.label !=
                    state.value.foundLabel
                ) {
                    runLog.event(
                        RunLogSource.Page,
                        "page.targetFound",
                        mapOf("found" to (event.label != null), "label" to event.label),
                    )
                }
                mutableState.update { it.copy(foundLabel = event.label?.take(MAX_LABEL_LENGTH)) }
            }

            "textClicked" -> {
                runLog.event(
                    RunLogSource.Click,
                    "click.text",
                    mapOf(
                        "request" to event.request,
                        "current" to (event.request == textRequest),
                    ),
                )
                if (event.request == textRequest) textClicks.done.value = textRequest
            }

            "pageFront" -> {
                runLog.event(
                    RunLogSource.Extension,
                    "extension.pageFront",
                    mapOf(
                        "request" to event.request,
                        "success" to event.success,
                    ),
                    if (event.success) RunLogLevel.Info else RunLogLevel.Warn,
                )
                live.log(LiveSource.Chrome) {
                    if (event.success) "The page is in front" else "Couldn't bring the page forward; select its tab"
                }
            }

            "browserFocus" -> {
                runLog.event(
                    RunLogSource.Extension,
                    "extension.browserFocus",
                    mapOf("success" to event.success),
                    if (event.success) RunLogLevel.Info else RunLogLevel.Warn,
                )
                live.log(LiveSource.Chrome) {
                    if (event.success) {
                        "Chrome window brought to the front"
                    } else {
                        "Chrome could not be brought to the " +
                            "front; select its window to continue"
                    }
                }
            }

            "page" -> {
                observeProgress(
                    "scroll",
                    "${event.signature}:${event.progress?.take(4000)}:${event.atBottom}:${event.video}",
                )
                pageReading.value =
                    PageReading(
                        event.focused,
                        event.atBottom,
                        event.signature?.take(MAX_SIGNATURE_LENGTH),
                        pageVideo(event.video),
                    )
                logPageState(
                    "scroll",
                    mapOf(
                        "focused" to event.focused,
                        "atBottom" to event.atBottom,
                        "video" to event.video,
                    ),
                )
                val detail = event.videoDetail
                videoSampler.observe(
                    now(),
                    if (detail == null &&
                        event.video.isNullOrEmpty()
                    ) {
                        emptyList()
                    } else {
                        listOf(
                            VideoSample(
                                "page",
                                state = event.video?.takeIf {
                                    detail ==
                                        null
                                },
                                paused = detail?.paused, ended = detail?.ended,
                                currentTime =
                                detail?.currentTime,
                                duration = detail?.duration, readyState = detail?.readyState,
                                networkState = detail?.networkState, errorCode = detail?.errorCode,
                                muted =
                                detail?.muted,
                                buffering = detail?.buffering,
                            ),
                        ).filter {
                            detail !=
                                null ||
                                it.state != "none"
                        }
                    },
                    runLog,
                    "scroll",
                )
            }
        }
    }

    /** Logs what the page says about itself (focus, bottom, readiness) when that changes, not every reading. */
    private fun logPageState(page: String, values: Map<String, Any?>) {
        val key = "$page:$values"
        if (key == lastPageState) return
        lastPageState = key
        runLog.event(RunLogSource.Page, "page.state", values + ("page" to page))
    }

    private fun pageVideo(reported: String?): PageVideo = when (reported) {
        "playing" -> PageVideo.Playing
        "needsPlay" -> PageVideo.NeedsPlay
        else -> PageVideo.None
    }

    private suspend fun handleOceanMessage(raw: String): Boolean {
        val action = runCatching { json.decodeFromString(OceanActionAck.serializer(), raw) }.getOrNull()
        if (action?.type == "oceanAction") {
            runLog.event(
                RunLogSource.Extension,
                "extension.ack",
                mapOf(
                    "routine" to "oceanTG",
                    "request" to action.request,
                    "success" to action.success,
                ),
                if (action.success) RunLogLevel.Debug else RunLogLevel.Warn,
            )
            oceanTG?.takeIf { it.session == action.session }?.acknowledge(action.request, action.success)
            publish()
            return true
        }
        val reading = runCatching { json.decodeFromString(OceanReading.serializer(), raw) }.getOrNull() ?: return false
        if (reading.type != "oceanReading") return false
        val runner = oceanTG ?: return true
        if (reading.session != runner.session) return true
        if (reading.practice?.correctAnswer != null && reading.chapterTitle != null) {
            val question = reading.practice
            val correct = question.options.singleOrNull {
                CourseAnswerBank.optionText(it.text) ==
                    CourseAnswerBank.optionText(question.correctAnswer)
            }
            if (correct != null) {
                val current = try {
                    activeAnswerBankStore.load()
                } catch (_: Exception) {
                    null
                }
                val saved = activeAnswerBankStore.save(
                    reading.chapterTitle,
                    CourseAnswer(
                        question.text,
                        question.options.map {
                            it.text
                        },
                        correct.text,
                    ),
                )
                runLog.event(
                    RunLogSource.Answers,
                    "answers.learned",
                    mapOf(
                        "questionKey" to runLogQuestionKey(question.text, question.options.map { it.text }),
                        "result" to saved::class.simpleName,
                        "routine" to "oceanTG",
                    ),
                )
                if (saved is AnswerBankSaveResult.Saved) runner.configureAnswers(saved.bank)
            }
        }
        reading.profileName?.let { name ->
            val key = "olp:" + CourseAnswerBank.normalize(name)
            val saved = try {
                progressRepository.records(key).filter {
                    it.kind == "olp-chapter" &&
                        it.status == "completed"
                }.map { it.key }
            } catch (_: Exception) {
                emptyList()
            }
            runner.configureProfile(name, saved)
        }
        runner.read(reading)
        oceanProgressMutex.withLock {
            val account = runner.account
            if (account != null && runner.pendingRecords.isNotEmpty()) {
                try {
                    val rows = runner.pendingRecords.values.map { value ->
                        com.amc.autopilot.database.room.learning.LearningRecord(
                            account.key,
                            value.key,
                            value.course,
                            "olp-chapter",
                            value.chapter,
                            "completed",
                            details = "courseCode=${value.course.substringBefore(" · ")}",
                            observedAt = now(),
                        )
                    }
                    progressRepository.save(account.copy(checkedAt = now()), rows)
                    runner.pendingRecords.clear()
                } catch (
                    e: Exception,
                ) {
                    runLog.error(
                        RunLogSource.Routine,
                        "routine.progressSaveFailed",
                        e,
                    ) /* Retry after the next OLP page update. */
                }
            }
        }
        logReason(
            runner.progress.detail,
            listOf(runner.progress.chapter, reading.chapterTitle, reading.profileName),
            mapOf(
                "slide" to runner.progress.slide,
                "slides" to runner.progress.slideCount,
                "actionKind" to runner.action?.kind,
                "actionRequest" to runner.action?.request,
            ),
        )
        val activity = state.value.activity as? PageActivity.Ocean ?: return true
        mutableState.update { it.copy(activity = activity.copy(progress = runner.progress)) }
        publish()
        return true
    }

    private fun publish() {
        val current = state.value
        val activity = current.activity
        val command = HelperCommand(
            enabled = activity != null,
            scrolling = current.isScrolling,
            pixelsPerSecond = when (activity) {
                is PageActivity.ScrollClick -> activity.routine.pixelsPerSecond
                null -> DEFAULT_PIXELS_PER_SECOND
                is PageActivity.Automation, is PageActivity.Ocean, is PageActivity.Dgs -> DEFAULT_PIXELS_PER_SECOND
            },
            words = emptyList(),
            advance = 0,
            autoRun = activity is PageActivity.ScrollClick,
            watchVideos = (activity as? PageActivity.ScrollClick)?.routine?.watchVideos ?: false,
            clickText = pendingText.takeIf { activity is PageActivity.ScrollClick },
            clickRequest = textRequest,
            focusBrowserRequest = focusBrowserRequest,
            frontRequest = frontRequest.takeIf { activity is PageActivity.ScrollClick } ?: 0,
            course = false,
            dgs = dgsSession?.command,
            courseAutomation = courseAutomation?.let {
                val wanted = if (courseProgress?.blocksActions == true) null else courseProgress?.action ?: it.action
                CourseCommand(
                    it.session,
                    wanted?.takeIf { action -> turnAllows(action) },
                    it.playbackSpeed,
                    focusBrowserRequest,
                    stallRecovery?.pendingRequest ?: 0,
                    frontAllowed = turn?.busyFor(turnId) != true,
                    practiceInBackground = parallel(),
                )
            },
            oceanTG = oceanTG?.let { OceanCommand(it.session, it.action) },
        )
        val encoded = json.encodeToString(HelperCommand.serializer(), command)
        if (encoded != lastPublished) {
            live.log(LiveSource.Chrome) { "→ $encoded" }
            runLog.event(
                RunLogSource.Bridge,
                "bridge.publish",
                mapOf(
                    "bytes" to encoded.length,
                    "enabled" to command.enabled, "scrolling" to command.scrolling,
                    "autoRun" to command.autoRun, "clickRequest" to command.clickRequest,
                    "clickPending" to (command.clickText != null),
                    "courseActionKind" to command.courseAutomation?.action?.kind,
                    "courseActionRequest" to command.courseAutomation?.action?.request,
                    "dgsAction" to command.dgs?.action, "oceanActionKind" to command.oceanTG?.action?.kind,
                ),
                RunLogLevel.Debug,
            )
        }
        lastPublished = encoded
        bridge.publish(encoded)
    }

    private suspend fun handleCourseMessage(raw: String): Boolean {
        val event = runCatching { json.decodeFromString(CourseWireEvent.serializer(), raw) }.getOrNull() ?: return false
        if (event.type !in
            setOf(
                "courseChunk",
                "courseAction",
                "smyPageFound",
                "smyPageReloaded",
                "smyScriptInjected",
                "smyFrontSoon",
                "smyFront",
                "smyFrontWaiting",
            )
        ) {
            return false
        }
        val runner = courseAutomation ?: return true
        if (event.session != runner.session) return true
        if (event.type in setOf("smyFrontSoon", "smyFront", "smyFrontWaiting")) {
            val forVideo = event.reason == "video"
            val (notice, level) = when {
                event.type == "smyFrontSoon" -> (
                    if (forVideo) {
                        "Bringing the course to the front in 5 s to start the " +
                            "video."
                    } else {
                        "Bringing the course to the front in 5 s to answer."
                    }
                    ) to
                    RunLogLevel.Info

                event.type == "smyFrontWaiting" ->
                    "Bring the course tab to the front to continue answering." to
                        RunLogLevel.Warn

                event.success -> null to RunLogLevel.Info

                else -> "Couldn't bring the course to the front. Click its Chrome window." to RunLogLevel.Warn
            }
            courseFrontNotice = notice
            runLog.event(
                RunLogSource.Extension,
                "extension.${event.type}",
                mapOf(
                    "reason" to event.reason,
                    "success" to event.success,
                    "problem" to event.problem,
                ),
                level,
            )
            live.log(LiveSource.Chrome) { notice ?: "The course tab is in front" }
            updateDetail(
                notice ?: runner.detail,
                isAlert =
                notice == null && runner.attention != null && (runner.remoteQuestion == null || phoneSilent(runner)),
            )
            publish()
            return true
        }
        if (event.type == "smyScriptInjected") {
            runLog.event(
                RunLogSource.Extension,
                "extension.scriptInjected",
                mapOf(
                    "success" to event.success,
                    "problem" to event.problem,
                ),
                if (event.success) RunLogLevel.Info else RunLogLevel.Warn,
            )
            live.log(LiveSource.Chrome) {
                if (event.success) {
                    "The extension reattached to the course tab"
                } else {
                    "The extension couldn't " +
                        "reattach to the course tab"
                }
            }
            return true
        }
        if (event.type == "smyPageReloaded") {
            courseProgressMutex.withLock {
                val recovery = stallRecovery ?: return true
                if (recovery.pendingRequest != event.request) return true
                pendingRefresh?.takeIf { it.second == event.request }?.let { refresh ->
                    pendingRefresh = null
                    liveRuns.result(
                        refresh.first,
                        event.success,
                        if (event.success) null else "Chrome couldn't reload the page",
                    )
                    quizEvent(
                        if (event.success) {
                            "Refreshed the page from your phone."
                        } else {
                            "Couldn't refresh the page " +
                                "from your phone."
                        },
                        !event.success,
                    )
                }
                runLog.event(
                    RunLogSource.Routine,
                    if (event.success) "recovery.reloaded" else "recovery.reloadRefused",
                    mapOf("request" to event.request, "problem" to event.problem),
                    if (event.success) RunLogLevel.Info else RunLogLevel.Warn,
                )
                live.log(LiveSource.Chrome) {
                    if (event.success) {
                        "Reloaded the course tab"
                    } else {
                        "Couldn't reload the course tab " +
                            "(${event.problem})"
                    }
                }
                if (event.success) {
                    runner.pageReloaded()
                    courseChunks.clear()
                    lastCourseInventoryAt = now()
                    updateDetail(runner.detail)
                }
                onRecoveryStep(recovery.acknowledged(event.request, event.success, event.problem, now()))
                publish()
            }
            return true
        }
        if (event.type == "smyPageFound") {
            runLog.event(
                RunLogSource.Page,
                "page.smyFound",
                mapOf("success" to event.success),
                if (event.success) RunLogLevel.Info else RunLogLevel.Warn,
            )
            if (event.success) {
                val activity = state.value.activity as? PageActivity.Automation
                if (activity != null) {
                    mutableState.update {
                        it.copy(activity = activity.copy(detail = "Found the page. Reading the profile…"))
                    }
                    publish()
                }
            }
            return true
        }
        courseProgressMutex.withLock {
            if (event.type == "courseAction") {
                live.log(LiveSource.Chrome) {
                    "Course action ${event.request}: ${if (event.success) "accepted" else "refused"}"
                }
                runLog.event(
                    RunLogSource.Extension,
                    "extension.ack",
                    mapOf(
                        "routine" to "courseAutomation",
                        "request" to event.request,
                        "success" to event.success,
                        "progressAction" to (courseProgress?.action?.request == event.request),
                        "problem" to event.problem,
                    ),
                    if (event.success) RunLogLevel.Info else RunLogLevel.Warn,
                )
                if (courseProgress?.acknowledge(event.request, event.success, now()) !=
                    true
                ) {
                    runner.acknowledge(event.request, event.success, now(), event.problem)
                }
            } else {
                courseChunks.accept(event)?.let { snapshot ->
                    lastCourseSnapshot = snapshot
                    browserDirectory?.observeUser(event.browser, snapshot.profileName)
                    lastCourseInventoryAt = now()
                    if (snapshot.top) {
                        videoSampler.observe(
                            now(),
                            snapshot.elements.filter {
                                it.tag == "video" && !it.decorative
                            }.map { video ->
                                VideoSample(
                                    video.id, paused = video.paused, ended = video.ended,
                                    currentTime =
                                    video.mediaPosition,
                                    duration = video.duration,
                                    readyState = video.readyState, networkState = video.networkState,
                                    errorCode =
                                    video.errorCode,
                                    muted = video.muted, buffering = video.buffering,
                                )
                            },
                            runLog,
                            "course",
                        )
                    }
                    // Normal SMY pages show the signed-in account, while assessment pages do not.
                    // Capture it before the profile dialog is prepared so the user can confirm the
                    // actual Chrome account instead of creating it by hand.
                    courseProgress?.observeProfileName(snapshot.profileName)
                    courseProgress?.takeIf { snapshot.top && it.needsProfileSelection }?.let { tracking ->
                        tracking.prepareProfiles()
                        mutableState.update { state ->
                            val activity = state.activity as? PageActivity.Automation ?: return@update state
                            state.copy(
                                activity = activity.copy(progressProfile = tracking.request, detail = tracking.detail),
                            )
                        }
                        publish()
                    }
                    confirmSignedInProfileIfKnown()
                    observeProgress("course:${snapshot.document}", snapshot.progressMarker())
                    val summary = "Course page ${snapshot.path} top=${snapshot.top} · " + snapshot.elements
                        .filter { it.visible && (it.tag in setOf("h1", "h2", "h3", "h4") || it.expanded != null) }
                        .joinToString(" | ") { "${it.tag}:${it.label.take(100)} expanded=${it.expanded}" }.take(1200) +
                        (
                            snapshot.assessment?.let { assessment ->
                                " · Assessment ${assessment.module}: " +
                                    assessment.questions.joinToString { "${it.id} ${it.text.take(140)}" } +
                                    " total=${assessment.totalQuestions} start=${assessment.start != null} result=${assessment.result}"
                            }
                                ?: ""
                            )
                    if (summary != lastCourseSnapshotSummary) {
                        lastCourseSnapshotSummary = summary
                        live.log(LiveSource.Chrome) { summary }
                        runLog.event(
                            RunLogSource.Page,
                            "page.snapshot",
                            mapOf(
                                "top" to snapshot.top, "ready" to snapshot.ready,
                                "truncated" to snapshot.truncated,
                                "elements" to snapshot.elements.size,
                                "visibleElements" to snapshot.elements.count { it.visible },
                                "videos" to snapshot.elements.count { it.tag == "video" && !it.decorative },
                                "pathHash" to summary.substringBefore(" top=").hashCode().toString(16),
                                "assessment" to (snapshot.assessment != null),
                                "practice" to snapshot.assessment?.practice,
                                "questions" to snapshot.assessment?.questions?.size,
                                "totalQuestions" to snapshot.assessment?.totalQuestions,
                                "resultKind" to
                                    snapshot.assessment?.result?.let {
                                        if (it.contains("pass", true)) {
                                            "passed"
                                        } else if (it.contains("fail", true)) {
                                            "failed"
                                        } else {
                                            "other"
                                        }
                                    },
                                "profileFound" to (snapshot.profileName != null),
                                "progressTable" to (snapshot.progress != null),
                            ),
                            RunLogLevel.Debug,
                        )
                    }
                    if (snapshot.top) {
                        mutableState.update { state ->
                            val current = state.activity as? PageActivity.Automation ?: return@update state
                            val modulePath = snapshot.path.split('/').take(4).joinToString("/")
                            val module = snapshot.assessment?.module?.takeIf { it.isNotBlank() }
                                ?: snapshot.elements.firstOrNull {
                                    Regex("/dashboard/courses/[A-Za-z0-9_-]+").matches(modulePath) &&
                                        it.href == modulePath &&
                                        it.label.isNotBlank()
                                }?.label
                                ?: current.context.module.takeIf { snapshot.path.startsWith("/dashboard/courses/") }
                            val lesson = snapshot.elements.firstOrNull {
                                it.tag in setOf("h1", "h2", "h3", "h4") &&
                                    Regex("^Part\\s*:", RegexOption.IGNORE_CASE).containsMatchIn(it.label)
                            }?.label
                            val question = snapshot.assessment?.questions?.firstOrNull { q ->
                                q.options.none { it.selected }
                            }?.text
                            state.copy(activity = current.copy(context = CourseRunContext(module, lesson, question)))
                        }
                    }
                    val previousAction = runner.action
                    val tracking = courseProgress
                    val progressHandled =
                        tracking?.process(snapshot, now(), learningActionPending = runner.action != null) == true
                    if (courseAutomation !== runner) return true
                    if (!progressHandled) {
                        snapshot.assessment?.takeIf { it.practice && it.practiceFeedback }?.let { practice ->
                            val question = practice.questions.singleOrNull()
                            val chosen = question?.options?.singleOrNull { it.selected }?.text
                            val right = practice.practiceCorrectAnswer
                            val key = "${question?.text}|$chosen|$right"
                            if (key != quizLogFeedback) {
                                quizLogFeedback = key
                                when {
                                    right == null -> quizEvent(
                                        "The site didn't show the right answer, so nothing was learned.",
                                        problem = true,
                                    )

                                    chosen != null && CourseAnswerBank.optionText(
                                        chosen,
                                    ) == CourseAnswerBank.optionText(right) -> quizEvent("Correct: $right")

                                    else -> quizEvent(
                                        "Wrong${chosen?.let {
                                            " ($it)"
                                        }.orEmpty()}. The right answer is: $right",
                                        problem = true,
                                    )
                                }
                            }
                        }
                        if (snapshot.assessment?.practice == true && snapshot.assessment.practiceFeedback &&
                            snapshot.assessment.practiceCorrectAnswer == null
                        ) {
                            quizLearningProblem = "Quiz answer not shown, so not saved. Review it in Chrome."
                        }
                        snapshot.assessment?.takeIf {
                            it.practice && it.practiceCorrectAnswer != null
                        }?.let { practice ->
                            val question = practice.questions.singleOrNull()
                            val correct = question?.options?.singleOrNull {
                                CourseAnswerBank.optionText(it.text) ==
                                    CourseAnswerBank.optionText(practice.practiceCorrectAnswer.orEmpty())
                            }
                            val module = practice.module.ifBlank { runner.currentModule.orEmpty() }
                            if (question != null && correct != null && module.isNotBlank()) {
                                quizLearningProblem = null
                                val key = "${runner.session}:${CourseAnswerBank.normalize(
                                    module,
                                )}:${CourseAnswerBank.normalize(
                                    question.text,
                                )}:${CourseAnswerBank.optionText(correct.text)}"
                                if (savedQuizFeedback.add(key)) {
                                    val currentBank = try {
                                        activeAnswerBankStore.load()
                                    } catch (
                                        cancelled: kotlinx.coroutines.CancellationException,
                                    ) {
                                        throw cancelled
                                    } catch (_: Exception) {
                                        null
                                    }
                                    val existing = currentBank?.entry(module, question)
                                    val previous = existing?.answer
                                    if (previous == null ||
                                        CourseAnswerBank.optionText(previous) !=
                                        CourseAnswerBank.optionText(correct.text)
                                    ) {
                                        val result = try {
                                            // The site's own feedback is the correct answer (owner decision, 2 December 2026): it
                                            // replaces the saved one, an AMC answer included, and goes to AMC for review.
                                            activeAnswerBankStore.saveConfirmed(
                                                module,
                                                listOf(
                                                    ReviewedAnswer(
                                                        CourseAnswer(
                                                            question.text,
                                                            question.options.map {
                                                                it.text
                                                            },
                                                            correct.text,
                                                        ),
                                                        previous,
                                                        AnswerOrigin(AnswerOrigin.QUIZ, "$module quiz"),
                                                    ),
                                                ),
                                            )
                                        } catch (
                                            cancelled: kotlinx.coroutines.CancellationException,
                                        ) {
                                            throw cancelled
                                        } catch (_: Exception) {
                                            AnswerBankSaveResult.Unavailable
                                        }
                                        runLog.event(
                                            RunLogSource.Answers,
                                            "answers.learned",
                                            mapOf(
                                                "questionKey" to
                                                    runLogQuestionKey(question.text, question.options.map { it.text }),
                                                "kind" to if (existing ==
                                                    null
                                                ) {
                                                    "new"
                                                } else {
                                                    "corrected"
                                                },
                                                "result" to result::class.simpleName,
                                                "moduleIndex" to moduleIndex(module),
                                            ),
                                        )
                                        if (result is AnswerBankSaveResult.Saved) {
                                            runner.configureAnswers(result.bank)
                                            learnedAnswer("quiz", "$module quiz")
                                            quizLearningProblem = null
                                            quizLearningStatus =
                                                if (existing ==
                                                    null
                                                ) {
                                                    "Quiz answer learned for $module."
                                                } else {
                                                    "Quiz answer corrected for $module."
                                                }
                                            quizLearningStatusUntil = now() + 5_000
                                            if (existing == null) quizNewQuestions++ else quizUpdatedQuestions++
                                            quizSavedAnswers++
                                            // Counted per module for the progress sent to AMC (quizAnswersLearned).
                                            val learnedKey =
                                                "quiz-learned:" +
                                                    runLogQuestionKey(question.text, question.options.map { it.text })
                                            runner.pendingCompletions[learnedKey] =
                                                CourseCompletion(
                                                    learnedKey,
                                                    module,
                                                    "quiz-learned",
                                                    if (existing ==
                                                        null
                                                    ) {
                                                        "New quiz answer"
                                                    } else {
                                                        "Corrected quiz answer"
                                                    },
                                                    "",
                                                )
                                            live.log(LiveSource.Routine) {
                                                "Saved practice quiz answer for $module: ${question.text.take(120)}"
                                            }
                                            quizEvent(
                                                if (existing ==
                                                    null
                                                ) {
                                                    "Learned the answer and saved it to the answer bank."
                                                } else {
                                                    "Corrected the saved answer (was: $previous)."
                                                },
                                            )
                                        } else {
                                            quizEvent(
                                                "Couldn't save the right answer to the answer bank.",
                                                problem = true,
                                            )
                                            quizLearningProblem =
                                                "Couldn't save the quiz answer. Check the answer bank."
                                            live.log(LiveSource.Routine) {
                                                "Could not save practice quiz answer for $module: $result"
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        runner.configureCertificates(courseProgress?.summary?.displayName, certificateStore)
                        runner.configureProgress(tracking?.summary)
                        runner.remoteBlocked = liveAssessment.state.value.blocked
                        runner.syncAnswersBeforeAssessment = syncAnswers != null
                        runner.turnBusy = turn?.busyFor(turnId) == true
                        runner.read(snapshot, now())
                        // Waiting to begin or start an assessment while another browser answers: queue for the turn.
                        if (runner.wantsTurn) turn?.request(turnId)
                        runner.freshAnswersNeeded?.let { module -> syncBeforeAssessment(runner, module) }
                        syncLive(runner)
                        tracking?.capture(snapshot, runner, now())
                        runner.configureProgress(tracking?.summary)
                    }
                    updateAssessmentAlerts(runner)
                    if (runner.action != null && runner.action != previousAction) {
                        if (runner.action?.kind == "certificateDownload") {
                            runner.certificateDownload?.let(certificateStore::prepareDownload)
                        }
                        val target = snapshot.elements.firstOrNull { it.id == runner.action?.element }
                        runner.action?.let { action ->
                            val actionKey = "${action.request}:${action.kind}"
                            if (actionKey != lastActionKey) {
                                lastActionKey = actionKey
                                runLog.event(
                                    RunLogSource.Routine,
                                    "routine.action",
                                    mapOf(
                                        "kind" to action.kind,
                                        "request" to action.request, "elementId" to action.element,
                                        "targetFound" to (target != null), "tag" to target?.tag,
                                        "label" to (action.expectedLabel ?: target?.label),
                                        "targetEnabled" to target?.enabled,
                                        "targetVisible" to target?.visible,
                                        "moduleIndex" to moduleIndex(runner.currentModule),
                                    ),
                                )
                            }
                        }
                        live.log(LiveSource.Chrome) {
                            "Course target ${target?.id}: ${target?.tag} '${target?.label}' · ${target?.context?.take(
                                180,
                            )}"
                        }
                        runner.action?.takeIf {
                            it.kind.startsWith("assessment") || it.kind.startsWith("quiz")
                        }?.let { action ->
                            val label = action.expectedLabel ?: target?.label
                            val question = snapshot.assessment?.questions?.firstOrNull { q ->
                                q.options.any {
                                    it.id ==
                                        action.element
                                }
                            }?.text
                            quizEvent(
                                when (action.kind) {
                                    "assessmentAnswer" -> "${question?.let {
                                        "$it → "
                                    }.orEmpty()}Chose: ${label.orEmpty()}"

                                    else -> runner.detail.trimEnd('.') +
                                        (label?.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty())
                                },
                            )
                        }
                    }
                }
            }
            val decision = listOf(
                runner.approval?.kind?.name,
                runner.attention?.hashCode(),
                runner.manualAnswer?.token?.hashCode(),
                runner.failure?.token?.hashCode(),
                courseProgress?.request != null,
                courseProgress?.isChecking,
            ).joinToString("|")
            if (decision != lastDecisionKey) {
                lastDecisionKey = decision
                runLog.event(
                    RunLogSource.Routine,
                    "routine.decision",
                    mapOf(
                        "approvalKind" to runner.approval?.kind?.name, "attention" to (runner.attention != null),
                        "manualAnswerQuestionKey" to
                            runner.manualAnswer?.let { runLogQuestionKey(it.question, it.options) },
                        "failure" to (runner.failure != null), "canRetry" to runner.failure?.canRetry,
                        "failedQuestions" to runner.failure?.questions?.size,
                        "profileChoiceNeeded" to (courseProgress?.request != null),
                        "checkingProgress" to courseProgress?.isChecking,
                        "moduleIndex" to moduleIndex(runner.currentModule),
                    ),
                    if (runner.attention != null || runner.failure != null) RunLogLevel.Warn else RunLogLevel.Info,
                )
            }
            logReason(
                courseProgress?.takeIf {
                    it.action != null || it.request != null || it.isChecking
                }?.detail ?: runner.detail,
                listOf(
                    runner.currentModule,
                    courseProgress?.summary?.displayName,
                    lastCourseSnapshot?.profileName,
                    (state.value.activity as? PageActivity.Automation)?.routine?.answerBank,
                ),
                mapOf("moduleIndex" to moduleIndex(runner.currentModule), "clicks" to runner.clicks),
            )
            lastCourseSnapshot?.assessment?.let { assessment ->
                if (runner.detail != quizLogDetail && runner.action == null) {
                    quizLogDetail = runner.detail
                    if (runner.attention != null || runner.detail.contains("quiz", true) ||
                        runner.detail.contains("assessment", true) ||
                        runner.detail.contains("answer", true)
                    ) {
                        quizEvent(runner.detail, problem = runner.attention != null)
                    }
                }
                assessment.result?.takeIf { it != "completed" || assessment.practice }?.let { result ->
                    val key = "${assessment.module}|$result|${assessment.score}"
                    if (key != quizLogResult) {
                        quizLogResult = key
                        val score = assessment.score?.let { " with ${it.toString().removeSuffix(".0")}%" }.orEmpty()
                        val name = assessment.module.ifBlank { runner.currentModule.orEmpty() }
                        when (result) {
                            "passed" -> quizEvent(
                                "Assessment passed$score${name.takeIf {
                                    it.isNotBlank()
                                }?.let { ": $it" }.orEmpty()}.",
                            )

                            "failed" -> quizEvent(
                                "Assessment not cleared$score${name.takeIf {
                                    it.isNotBlank()
                                }?.let { ": $it" }.orEmpty()}.",
                                problem = true,
                            )

                            "completed" -> quizEvent("Practice quiz finished.")
                        }
                    }
                }
            }
            val activity = state.value.activity as? PageActivity.Automation ?: return true
            val progressDetail = courseProgress?.takeIf {
                it.action != null || it.request != null || it.isChecking
            }?.detail
            val detail = courseFrontNotice ?: progressDetail ?: turnWait() ?: runner.detail
            mutableState.update {
                it.copy(
                    activity = activity.copy(
                        detail = detail, note = courseNote(runner),
                        detailIsAlert =
                        courseFrontNotice == null && progressDetail == null && runner.attention != null &&
                            (runner.remoteQuestion == null || phoneSilent(runner)),
                        clicks = runner.clicks, approval = runner.approval,
                        context = activity.context.copy(
                            module = runner.currentModule ?: activity.context.module,
                            question = runner.attentionQuestion ?: activity.context.question,
                        ),
                        manualAnswer = runner.manualAnswer, failure = runner.failure,
                        progressProfile = courseProgress?.request, progressSummary = courseProgress?.summary,
                        modules = moduleStatuses(courseProgress?.summary), moduleAction = runner.moduleAction,
                        liveStatus = liveStatus(
                            runner,
                        ),
                        quizLog = quizLog.toList(), answers = answerCounts(runner, now()),
                        savingAnswer =
                        activity.savingAnswer && activity.manualAnswer?.token == runner.manualAnswer?.token,
                        answerSaveError = activity.answerSaveError.takeIf {
                            activity.manualAnswer?.token ==
                                runner.manualAnswer?.token
                        },
                    ),
                )
            }
            // An answer picked in Chrome is saved at once and queued for AMC (owner request, 4 December 2026); the prompt
            // stays only when saving fails, for example when the bank has a different answer.
            runner.manualAnswer?.token?.takeIf { it != autoSavedManualAnswer }?.let { token ->
                autoSavedManualAnswer = token
                useManualAnswer(token, save = true, automatic = true)
            }
            publish()
            return true
        }
    }

    private var liveAsked: String? = null

    /** Answers this run saved to its bank, by where they came from (source, quiz or assessment): for the phones and here. */
    private val learnedCounts = linkedMapOf<Pair<String, String>, Int>()
    private fun learnedAnswer(source: String, from: String, count: Int = 1) {
        val key = source to from.trim()
        learnedCounts[key] = (learnedCounts[key] ?: 0) + count
    }

    /** What [learnedCounts] holds, most first. */
    internal fun learnedSoFar(): List<com.amc.home.domain.amc.LiveLearned> = learnedCounts.entries.sortedByDescending {
        it.value
    }.map { (key, count) -> com.amc.home.domain.amc.LiveLearned(key.first, key.second, count) }

    /** The Chrome answer last saved without asking, so a failed save is tried once and then left to the person. */
    private var autoSavedManualAnswer: String? = null

    /** Tells the phones what the assessment page shows now. */
    private fun syncLive(runner: CourseAutomationSession) {
        val (module, open) = runner.remoteModule ?: return
        liveAssessment.begin(
            (courseProgress?.summary?.displayName ?: lastCourseSnapshot?.profileName)?.let(::shownSmyName)
                ?: "Sagar Mein Yog",
            module,
        )
        liveAssessment.update(module, open)
        runner.remoteAnswered.values.forEach { liveAssessment.answered(it.question, it.option, it.source) }
        val waiting = runner.remoteQuestion
        // The page moved on without an answer; a page still loading shows no questions and decides nothing.
        liveAsked?.let { asked ->
            if (asked != waiting?.key && runner.remoteOnPage.isNotEmpty() &&
                asked !in runner.remoteOnPage
            ) {
                liveAssessment.withdraw(asked)
                liveAsked = null
            }
        }
        if (waiting != null && waiting.key != liveAsked) {
            liveAsked = waiting.key
            liveAssessment.ask(waiting)
            runLog.event(
                RunLogSource.Answers,
                "answers.remoteAsked",
                mapOf(
                    "questionKey" to waiting.questionKey,
                    "options" to waiting.options.size,
                    "moduleIndex" to moduleIndex(waiting.module),
                ),
            )
        }
    }

    private fun liveStatus(runner: CourseAutomationSession): String? = when {
        !runner.remoteActive -> null
        !liveAssessment.state.value.active -> "On; connects when an assessment is next"
        else -> liveAssessment.state.value.blocked?.let { "Not ready: $it" } ?: "Live: your phone is connected"
    }

    /** A phone answered: saved like an answer confirmed here (and sent to AMC for review), then selected on the page. */
    private suspend fun useRemoteAnswer(answer: com.amc.home.domain.amc.LiveAnswer) = courseProgressMutex.withLock {
        val runner = courseAutomation ?: return@withLock
        val question =
            runner.remoteQuestion?.takeIf { it.key == answer.key && answer.option in it.options } ?: return@withLock
        val saved = try {
            activeAnswerBankStore.saveConfirmed(
                question.module,
                listOf(
                    ReviewedAnswer(
                        CourseAnswer(question.text, question.options, answer.option),
                        null,
                        AnswerOrigin(AnswerOrigin.PHONE, "${question.module} assessment"),
                    ),
                ),
            )
        } catch (
            cancelled: kotlinx.coroutines.CancellationException,
        ) {
            throw cancelled
        } catch (_: Exception) {
            AnswerBankSaveResult.Unavailable
        }
        // Not saved (for example a conflict): still used for this assessment, as "continue without saving" does.
        val used = runner.acceptRemoteAnswer(answer.key, answer.option, (saved as? AnswerBankSaveResult.Saved)?.bank)
        if (saved is AnswerBankSaveResult.Saved) learnedAnswer("phone", "${question.module} assessment")
        runLog.event(
            RunLogSource.Answers,
            "answers.remoteAnswered",
            mapOf(
                "questionKey" to question.questionKey,
                "used" to used,
                "result" to saved::class.simpleName,
                "moduleIndex" to moduleIndex(question.module),
            ),
        )
        live.log(LiveSource.Routine) {
            if (used) {
                "A phone answered the question"
            } else {
                "A phone's answer wasn't used: the question changed or " +
                    "was answered in Chrome"
            }
        }
        updateDetail(runner.detail)
    }

    /** Reloads the course tab once when the run has stopped moving (see [CourseStallRecovery]). */
    private suspend fun checkStallRecovery(runner: CourseAutomationSession) = courseProgressMutex.withLock {
        val recovery = stallRecovery ?: return@withLock
        if (courseAutomation !== runner) return@withLock
        val at = now()
        val tracking = courseProgress
        val blocker = runner.recoveryBlocker(at) ?: when {
            tracking?.request != null -> "profileChoice"
            tracking?.isChecking == true || tracking?.blocksActions == true -> "progressCheck"
            !state.value.isConnected -> "disconnected"
            else -> null
        }
        val step = recovery.check(at, blocker != null)
        if (step is CourseStallRecovery.Step.Reload) {
            runLog.event(
                RunLogSource.Routine,
                "recovery.reloadRequested",
                mapOf(
                    "request" to step.request,
                    "reload" to step.reload,
                    "stalledMs" to step.stalledMillis,
                    "sinceSnapshotMs" to at - lastCourseInventoryAt,
                    "actionKind" to runner.action?.kind,
                    "actionRequest" to runner.action?.request,
                    "snapshotSeen" to (lastCourseSnapshot != null),
                ) +
                    bridgeData(),
                RunLogLevel.Warn,
            )
            live.log(LiveSource.Routine) {
                "No progress for ${step.stalledMillis / 1000} seconds: reloading the course tab (reload ${step.reload})"
            }
            updateDetail("No progress for ${step.stalledMillis / 60_000} min. Reloading the page.")
            publish()
        } else {
            onRecoveryStep(step)
        }
    }

    private fun onRecoveryStep(step: CourseStallRecovery.Step) {
        when (step) {
            CourseStallRecovery.Step.None, is CourseStallRecovery.Step.Reload -> Unit

            is CourseStallRecovery.Step.PageFound -> runLog.event(
                RunLogSource.Routine,
                "recovery.pageFound",
                mapOf("afterMs" to step.afterMillis),
            )

            is CourseStallRecovery.Step.Recovered -> {
                runLog.event(RunLogSource.Routine, "recovery.recovered", mapOf("afterMs" to step.afterMillis))
                live.log(LiveSource.Routine) { "The run is moving again after the reload" }
            }

            is CourseStallRecovery.Step.GaveUp -> {
                runLog.event(RunLogSource.Routine, "recovery.gaveUp", mapOf("reason" to step.reason), RunLogLevel.Warn)
                live.log(LiveSource.Routine) {
                    "The reload didn't help (${step.reason}); reloading again after another stall period"
                }
                publish()
            }
        }
    }

    private fun updateDetail(detail: String, isAlert: Boolean = false) = mutableState.update { state ->
        val activity = state.activity as? PageActivity.Automation ?: return@update state
        state.copy(activity = activity.copy(detail = detail, detailIsAlert = isAlert))
    }

    /** A question went to the phones but none is answering now (it dropped mid-assessment, or never connected). */
    private fun phoneSilent(runner: CourseAutomationSession) =
        runner.remoteQuestion != null && liveAssessment.state.value.blocked != null

    /** The secondary line under the status: quiz learning news (for 5 s), a quiz answer not saved, sound unavailable. */
    private fun courseNote(runner: CourseAutomationSession): String? {
        val key = runner.attention ?: runner.failure?.token
        return listOfNotNull(
            liveAssessment.state.value.blocked?.takeIf {
                phoneSilent(runner)
            }?.let { "No phone is answering: $it. Answer in Chrome." },
            quizLearningStatus?.takeIf { now() < quizLearningStatusUntil },
            quizLearningProblem,
            SOUND_UNAVAILABLE.takeIf { key != null && key == failedAudioAttention },
        ).joinToString(" ").ifEmpty { null }
    }

    private fun moduleStatuses(summary: CourseProgressSummary?): List<CourseModuleStatus> {
        val profile =
            summary?.displayName
                ?: return SAGAR_MEIN_YOG_MODULES.map {
                    CourseModuleStatus(it, false, false, false, videosTotal = SMY_MODULE_VIDEOS.getValue(it))
                }
        val records = summary.records
        return SAGAR_MEIN_YOG_MODULES.map { module ->
            val own = records.filter { com.amc.home.domain.amc.smyModuleOf(it.course) == module }
            val counts = own.filter { it.kind == "module-counts" }.maxByOrNull { it.observedAt }?.details.orEmpty()
            fun count(name: String) =
                Regex("(?:^|\\n)$name=([0-9]+)").find(counts)?.groupValues?.get(1)?.toIntOrNull() ?: 0
            val lessons = own.count { it.kind == "lesson" && it.status == "completed" }
            val videosTotal = maxOf(count("videosTotal"), lessons, SMY_MODULE_VIDEOS.getValue(module))
            val videos = own.any { it.kind == "module-videos" && it.status == "completed" } ||
                maxOf(count("videosCompleted"), lessons) >= videosTotal
            val passed = own.any { it.kind == "assessment" && it.status == "passed" }
            val certificate = passed && certificateStore.hasCertificate(CourseCertificateTarget(profile, module))
            val attempts = own.filter { it.kind == "assessment" }
            val assessment = attempts.maxByOrNull { it.observedAt }
            val details = assessment?.details.orEmpty()
            fun metric(name: String) =
                Regex("(?:^|\\n)$name=([0-9]+)").find(details)?.groupValues?.get(1)?.toIntOrNull() ?: 0
            val video = own.filter { it.kind == "module-videos" }.maxByOrNull { it.observedAt }
            val quizzes = own.filter { it.kind == "quiz" }
            val completedQuizzes = quizzes.count { it.status in setOf("completed", "passed") }
            val quizzesTotal = maxOf(count("quizzesTotal"), quizzes.size)
            CourseModuleStatus(
                module, videos, passed, certificate, assessment?.score,
                metric(
                    "automaticAnswers",
                ),
                metric("manualAnswers"),
                detailMetric(video?.details.orEmpty(), "durationMillis"), detailMetric(details, "durationMillis"),
                quizzesTotal > 0 && completedQuizzes >= quizzesTotal, completedQuizzes, quizzesTotal,
                videosCompleted = if (videos) {
                    videosTotal
                } else {
                    maxOf(
                        count("videosCompleted"),
                        lessons,
                    ).coerceAtMost(videosTotal)
                },
                videosTotal = videosTotal,
                quizAnswersLearned = own.count { it.kind == "quiz-learned" },
                assessmentAttempts = attempts.size,
            )
        }
    }

    private fun updateAssessmentAlerts(runner: CourseAutomationSession) {
        scope.launch {
            assessmentAlertMutex.withLock {
                if (courseAutomation === runner) emitAssessmentAlert(runner)
            }
        }
    }

    /**
     * A graded assessment step goes out only while this run holds the assessment turn (owner decision, 4 December 2026);
     * otherwise the run queues for it and the step waits. Chapter quizzes and everything else never wait.
     */
    private fun turnAllows(action: CourseAction): Boolean {
        val turn = turn ?: return true
        if (action.kind !in TURN_KINDS || action.practice) return true
        return turn.request(turnId)
    }

    /** When this run's turn has come or is free: back to modules set aside; when its assessments are done: let go. */
    private fun followTurn(runner: CourseAutomationSession) {
        val turn = turn ?: return
        val time = now()
        if (runner.hasDeferredAssessments && !turn.busyFor(turnId)) {
            runner.resumeDeferredAssessments()
            runLog.event(
                RunLogSource.Routine,
                "turn.resumed",
                mapOf("moduleIndex" to moduleIndex(runner.currentModule)),
            )
        }
        if (runner.hasDeferredAssessments && runner.action == null &&
            runner.detail.startsWith("Only assessments are left")
        ) {
            turn.request(turnId)
        }
        if (!turn.holds(turnId)) {
            turnIdleSince = null
            return
        }
        val busy = runner.inAssessment(time) || runner.inAssessmentPass || runner.certificateDownload != null ||
            runner.approval != null || runner.manualAnswer != null || runner.failure != null ||
            runner.attention != null ||
            runner.action?.let { it.kind in TURN_KINDS && !it.practice } == true
        if (busy) {
            turnIdleSince = null
            return
        }
        val since = turnIdleSince ?: time.also { turnIdleSince = it }
        if (time - since >= TURN_RELEASE_MILLIS) {
            turnIdleSince = null
            turn.release(turnId)
            runLog.event(RunLogSource.Routine, "turn.released", emptyMap())
            quizEvent("Assessment turn handed on.")
            publish()
        }
    }

    /** What this run waits for while another browser answers, for the status line; null when it isn't waiting. */
    private fun turnWait(): String? {
        val turn = turn ?: return null
        val place = turn.place(turnId)?.takeIf { it > 0 } ?: return null
        return if (place == 1) {
            "Waiting for the assessment turn: another browser is answering; this one is next."
        } else {
            "Waiting for the assessment turn: ${place - 1} ahead of this one."
        }
    }

    /** Sends this run's status to the phones when it changed, or every 30 seconds (Runs and refresh). */
    private fun reportRun(runner: CourseAutomationSession) {
        val clientId = runClientId ?: return
        val activity = state.value.activity as? PageActivity.Automation ?: return
        val time = now()
        val phase = when {
            runner.failure != null -> "failed"

            runner.attention != null || runner.approval != null || runner.manualAnswer != null ||
                courseProgress?.request != null -> "needsYou"

            state.value.inactivityWarning != null -> "stalled"

            turnWait() != null -> "waitingForTurn"

            runner.inAssessment(time) -> "assessment"

            runner.completed -> "finished"

            else -> "learning"
        }
        val status = com.amc.home.domain.amc.LiveRunStatus(
            clientId, "smy", phase,
            refreshAllowed = runner.refreshRefusal(time) == null && pendingRefresh == null,
            profileName = (courseProgress?.summary?.displayName ?: lastCourseSnapshot?.profileName)?.let(
                ::shownSmyName,
            ),
            browser = browserLabel(), module = runner.currentModule, detail = activity.detail, movedAt = runMovedAt,
            approval = liveApproval(runner), answers = answerCounts(runner, time),
        )
        if (status == lastRunStatus && time - lastRunStatusAt < RUN_STATUS_EVERY_MILLIS) return
        lastRunStatus = status
        lastRunStatusAt = time
        liveRuns.report(status)
    }

    /** Where the run's answers came from: the open assessment's so far, and what the run saved to its bank. */
    internal fun answerCounts(runner: CourseAutomationSession, time: Long): com.amc.home.domain.amc.LiveAnswerCounts {
        val page = lastCourseSnapshot?.assessment?.takeIf { !it.quiz && it.result == null }
        val module = page?.module?.takeIf { it.isNotBlank() } ?: runner.currentModule
        val open = if (runner.inAssessment(time) &&
            module != null
        ) {
            runner.assessmentCount(module, page?.totalQuestions)
        } else {
            null
        }
        return com.amc.home.domain.amc.LiveAnswerCounts(open, learnedSoFar())
    }

    /**
     * The decision the run waits for, in the contract's words, so a phone can make it too (owner request, 4 December
     * 2026). Null when nothing waits for the person.
     */
    private fun liveApproval(runner: CourseAutomationSession): com.amc.home.domain.amc.LiveApproval? {
        fun one(id: String, label: String) = listOf(com.amc.home.domain.amc.LiveChoice(id, label))
        courseProgress?.request?.takeIf { !it.loading }?.let { request ->
            val choices =
                request.profiles.take(9).map {
                    com.amc.home.domain.amc.LiveChoice("profile:${it.key}", shownSmyName(it.displayName))
                } +
                    listOfNotNull(
                        request.detectedProfileName?.takeIf { name ->
                            request.profiles.none { sameSmyPerson(it.displayName, name) }
                        }
                            ?.let {
                                com.amc.home.domain.amc.LiveChoice(
                                    "new:${shownSmyName(it)}".take(100),
                                    "New: ${shownSmyName(it)}",
                                )
                            },
                    )
            if (choices.isEmpty()) return null
            return com.amc.home.domain.amc.LiveApproval(
                request.token,
                "chooseProfile",
                null,
                "Which saved profile is signed in?",
                choices,
            )
        }
        runner.failure?.let { failure ->
            val choices = if (failure.canRetry) {
                one(
                    "retry",
                    "Retry",
                ) + one("stop", "Stop the run")
            } else {
                one("stop", "Stop the run")
            }
            return com.amc.home.domain.amc.LiveApproval(
                failure.token,
                "retryAssessment",
                failure.module,
                "${failure.module} assessment not cleared. ${if (failure.canRetry) "Retry? It uses another attempt." else "No retry is offered."}",
                choices,
            )
        }
        runner.manualAnswer?.let { answer ->
            // "Save" replaces the bank's other answer, so the phone is told what it is.
            val replaces = otherBankAnswer?.takeIf { it.first == answer.token }
                ?.let { " The bank has \"${it.second.take(150)}\": Save replaces it." }.orEmpty()
            return com.amc.home.domain.amc.LiveApproval(
                answer.token,
                "saveAnswer",
                answer.module,
                "Save the answer picked in the browser? \"${answer.answer.take(200)}\"$replaces",
                one("save", "Save") + one("skip", "Use without saving"),
            )
        }
        val approval = runner.approval ?: return null
        val (kind, text, label) = when (approval.kind) {
            CourseApprovalKind.StartAssessmentPass -> Triple(
                "startAssessments",
                "All videos done. Begin the assessments?",
                "Begin",
            )

            CourseApprovalKind.StartAssessment -> Triple(
                "startAssessment",
                "Start the ${approval.module} assessment? It may be timed and uses an attempt.",
                "Start",
            )

            CourseApprovalKind.SubmitAssessment -> Triple(
                "submitAssessment",
                runner.detail.takeIf {
                    it.contains("submission")
                } ?: "Submit the ${approval.module} assessment?",
                "Submit",
            )

            CourseApprovalKind.CertificateDownloaded -> Triple(
                "certificateDownloaded",
                "Download the ${approval.module} certificate in the browser, then confirm.",
                "Downloaded",
            )
        }
        return com.amc.home.domain.amc.LiveApproval(
            approval.token,
            kind,
            approval.module.takeIf {
                approval.kind !=
                    CourseApprovalKind.StartAssessmentPass
            },
            text,
            one("approve", label),
        )
    }

    /**
     * A phone decided the run's open approval: used only while that very decision is still open here, exactly as if it
     * was made on this computer. Whichever side decides first wins.
     */
    private suspend fun approveFromPhone(request: com.amc.home.domain.amc.LiveApprovalRequest) {
        // Every browser's run hears every request: only the run it is for answers (owner request, 5 December 2026;
        // the others used to answer "That run has ended" first).
        if (request.clientId != runClientId) return
        val runner = courseAutomation
        val open = runner?.let { courseProgressMutex.withLock { liveApproval(it) } }
        val refusal = when {
            runner == null || request.clientId != runClientId -> "That run has ended"
            open == null || open.token != request.token -> "Already decided on the computer"
            open.choices.none { it.id == request.choice } -> "That choice isn't offered any more"
            else -> null
        }
        runLog.event(
            RunLogSource.Routine,
            "approval.fromPhone",
            mapOf(
                "kind" to open?.kind,
                "choice" to request.choice.substringBefore(':'),
                "accepted" to (refusal == null),
            ),
        )
        if (refusal != null) {
            liveRuns.result(request.commandId, done = false, reason = refusal)
            return
        }
        when (open!!.kind) {
            "chooseProfile" -> confirmProgressProfile(request.token, request.choice.substringAfter(':'))
            "retryAssessment" -> retryAssessment(request.token, automatic = request.choice == "retry")
            "saveAnswer" -> confirmManualAnswer(request.token, save = request.choice == "save")
            else -> approveAssessment(request.token)
        }
        liveRuns.result(request.commandId, done = true)
        live.log(LiveSource.Routine) { "Your phone decided: ${open.choices.first { it.id == request.choice }.label}" }
        runner?.let(::reportRun)
    }

    /**
     * A phone asked to refresh the course page (owner request, 4 December 2026): only this run's tab, the way automatic
     * recovery does it, and never while the run is in an assessment.
     */
    private suspend fun refreshFromPhone(request: com.amc.home.domain.amc.LiveRefreshRequest) {
        if (request.clientId != runClientId) return // Another browser's run: it answers.
        refreshOwnRun(request)
    }

    private suspend fun refreshOwnRun(request: com.amc.home.domain.amc.LiveRefreshRequest) =
        courseProgressMutex.withLock {
            val runner = courseAutomation
            val recovery = stallRecovery
            val time = now()
            val refusal = when {
                runner == null || recovery == null || request.clientId != runClientId -> "That run has ended"
                pendingRefresh != null -> "Already refreshing"
                lastRefreshAt?.let { time - it < REFRESH_SPACING_MILLIS } == true -> "Refreshed less than a minute ago"
                !state.value.isConnected -> "The browser isn't connected"
                else -> runner.refreshRefusal(time)
            }
            runLog.event(
                RunLogSource.Routine,
                "routine.phoneRefresh",
                mapOf(
                    "accepted" to (refusal == null),
                    "reason" to refusal,
                ),
            )
            if (refusal != null) {
                liveRuns.result(request.commandId, done = false, reason = refusal)
                if (runner != null) quizEvent("Refresh from your phone refused: $refusal.")
                return@withLock
            }
            val reload = recovery!!.requestRefresh(time)
            pendingRefresh = Triple(request.commandId, reload, time)
            lastRefreshAt = time
            live.log(LiveSource.Routine) { "Refreshing the course page for your phone" }
            publish()
        }

    /** A refresh Chrome never answered is reported as refused, so the phone isn't left waiting. */
    private fun expireRefresh() {
        val refresh = pendingRefresh ?: return
        if (now() - refresh.third < REFRESH_WAIT_MILLIS) return
        pendingRefresh = null
        liveRuns.result(refresh.first, done = false, reason = "Chrome didn't reload the page")
    }

    /** Shows each new "needs you" moment once as a system notification (owner request, 4 December 2026). */
    private fun notifyAttention(runner: CourseAutomationSession) {
        val routine = (state.value.activity as? PageActivity.Automation)?.routine
        val who = listOfNotNull(
            courseProgress?.summary?.displayName ?: lastCourseSnapshot?.profileName,
            browserLabel(),
        ).joinToString(" · ")
        val moment = attentionMoment(
            runner,
            who.ifBlank { null },
            profileChoice = courseProgress?.request != null,
            remoteAssist = routine?.remoteAssist == true,
            noPhone = liveAssessment.state.value.blocked.takeIf { runner.remoteQuestion != null },
        )
        if (moment?.key == notifiedAttention) return
        notifiedAttention = moment?.key
        if (moment == null) return
        val shown = runCatching { attentionNotifier.notify(moment.title, moment.message) }
        runLog.event(
            RunLogSource.App,
            "app.notification",
            mapOf(
                "kind" to moment.key.substringBefore(':'),
                "shown" to shown.isSuccess,
            ),
            if (shown.isSuccess) RunLogLevel.Info else RunLogLevel.Warn,
        )
        live.log(LiveSource.App) { "Notification: ${moment.title}" }
    }

    private fun emitAssessmentAlert(runner: CourseAutomationSession) {
        notifyAttention(runner)
        if (!currentPreferences.value.assessmentSoundsEnabled) {
            questionAlertKey = null
            questionAlertAt = null
            return
        }
        val failed = runner.failure
        val key: String
        val kind: AssessmentAlertKind
        if (failed != null) {
            if (!alertedAssessmentFailures.add(failed.token)) return
            key = failed.token
            kind = AssessmentAlertKind.Failure
        } else {
            // Approvals and answers to confirm ring too (owner request, 4 December 2026).
            val question = runner.attention ?: runner.manualAnswer?.token ?: runner.approval?.token
            if (question == null) {
                questionAlertKey = null
                questionAlertAt = null
                return
            }
            if (question == questionAlertKey && questionAlertAt?.let { now() - it < 30_000 } == true) return
            key = question
            kind = AssessmentAlertKind.Question
            questionAlertKey = question
            questionAlertAt = now()
        }
        val played = runCatching { assessmentAlerts.play(kind) }
        runLog.event(
            RunLogSource.App,
            "app.alert",
            mapOf("kind" to kind.name, "played" to played.isSuccess),
            if (played.isSuccess) RunLogLevel.Info else RunLogLevel.Warn,
        )
        played.onFailure {
            failedAudioAttention = key
            mutableState.update { state ->
                val activity = state.activity as? PageActivity.Automation ?: return@update state
                state.copy(activity = activity.copy(note = courseNote(runner)))
            }
        }
        live.log(LiveSource.App) { "Assessment alert ($kind): ${runner.detail}" }
    }

    private companion object {
        const val TAG = "PageController"
        const val MAX_LABEL_LENGTH = 60
        const val MAX_SIGNATURE_LENGTH = 128
        const val MAX_LOGGED_MESSAGE = 300
        const val QUIZ_LOG_SIZE = 40
        const val RUN_STATUS_EVERY_MILLIS = 30_000L

        /** The holder lets go of the assessment turn after this long without an assessment or certificate. */
        const val TURN_RELEASE_MILLIS = 15_000L
        const val REFRESH_SPACING_MILLIS = 60_000L
        const val REFRESH_WAIT_MILLIS = 25_000L
        const val RELOAD_PAGE_HELPER = "Reload AutoPilot Page Helper in"
        const val NOT_CONNECTED = "Open Chrome with the extension added first. The steps are in Help."
        const val NOT_STARTED = "NotStarted"
        const val SOUND_UNAVAILABLE = "Sound unavailable. Check the audio output."
        const val TICK_MILLIS = 1_000L
        const val STALL_MILLIS = 5 * 60_000L
        const val INBOX_CAPACITY = 20_000
        val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }
    }
}

/**
 * The quiz log's line when the person's own answer could not be saved and is used for this assessment only: it says
 * why, so a different bank answer ([otherAnswer], when the bank holds exactly one) is not mistaken for a broken file
 * (owner report, 29 December 2026).
 */
internal fun unsavedAnswerLine(result: AnswerBankSaveResult?, otherAnswer: String?): String = when (result) {
    AnswerBankSaveResult.Conflict ->
        otherAnswer
            ?.let { "The bank has a different answer (“$it”), so yours is used for this assessment only." }
            ?: "The bank has a different answer to this question, so yours is used for this assessment only."

    AnswerBankSaveResult.Invalid ->
        "The answer bank needs review first, so your answer is used for this assessment only."

    else -> "Couldn't write the answer-bank file, so your answer is used for this assessment only."
}
