package com.amc.home.domain

import kotlinx.serialization.Serializable

@Serializable
@kotlinx.serialization.SerialName("courseAutomation")
data class CourseAutomationRoutine(
    override val id: String,
    override val name: String,
    val waitAfterClickMillis: Long = 5_000,
    val playbackSpeed: Double = 1.0,
    val answerAssessments: Boolean = false,
    val assessmentMode: AssessmentMode = AssessmentMode.Review,
    val learningOrder: LearningOrder = LearningOrder.AssessmentAfterModule,
    // Stored and exported under its earlier key, so older routine files and older app versions still read it.
    @kotlinx.serialization.SerialName(
        "answerBankFile",
    ) val answerBank: String = com.amc.shared.answers.DEFAULT_ANSWER_BANK,
    val answerQuizzes: Boolean = true,
    val autoDownloadCertificates: Boolean = false,
    /** Shows assessments live on the account's phones, which answer the questions the bank doesn't have. */
    val remoteAssist: Boolean = false,
    /**
     * Submits an assessment without asking, but only when every answer in that attempt came from the Q&A bank (owner
     * request, 4 December 2026). Null in a routine saved before the setting: as its [assessmentMode] did (Automatic
     * submitted by itself).
     */
    val autoSubmit: Boolean? = null,
) : Routine {
    override val kind: RoutineKind get() = RoutineKind.CourseAutomation
    val submitsAutomatically: Boolean get() = autoSubmit ?: (assessmentMode == AssessmentMode.Automatic)
}

@Serializable
enum class AssessmentMode { Manual, Review, Automatic }

@Serializable
enum class LearningOrder { AssessmentAfterModule, VideosFirst }

/** Only compact semantic descriptions cross the bridge, never form values or page HTML. */
@Serializable
internal data class CourseElement(
    val id: String,
    val tag: String = "button",
    val label: String = "",
    val context: String = "",
    val href: String? = null,
    val visible: Boolean = true,
    val enabled: Boolean = true,
    val expanded: Boolean? = null,
    val svg: Boolean = false,
    val paused: Boolean = true,
    val ended: Boolean = false,
    val decorative: Boolean = false,
    val courseTitle: String? = null,
    val mediaPosition: Double? = null,
    /** Video state only (extension 1.15.24+), for the run log: HTMLMediaElement readyState, networkState, error code. */
    val readyState: Int? = null,
    val networkState: Int? = null,
    val errorCode: Int? = null,
    val duration: Double? = null,
    val muted: Boolean? = null,
    val buffering: Boolean? = null,
)

@Serializable
internal data class CourseSnapshot(
    val session: String,
    val document: String,
    val path: String,
    val top: Boolean = true,
    val ready: Boolean = true,
    val truncated: Boolean = false,
    val elements: List<CourseElement> = emptyList(),
    val assessment: CourseAssessment? = null,
    val profileName: String? = null,
    val progress: ProgressTable? = null,
)

@Serializable
internal data class CourseAction(
    val request: Long,
    val document: String,
    val element: String,
    val kind: String = "click",
    val expectedLabel: String? = null,
    /** For "play" only: pause first, then play, because the video reports playing while its time stands still. */
    val restart: Boolean = false,
    /** An ungraded chapter quiz step: with routines in several browsers it's answered in the background (1.19.0+). */
    val practice: Boolean = false,
)

/** Steps of a graded assessment and its certificate: only the browser holding the [AssessmentTurn] takes them. */
internal val TURN_KINDS =
    setOf(
        "assessmentOpen", "assessmentStart", "assessmentAnswer", "assessmentNext", "assessmentSubmit",
        "assessmentConfirmSubmit", "assessmentRetry", "certificateDownload", "certificateClose",
    )

@Serializable
internal data class CourseCommand(
    val session: String,
    val action: CourseAction? = null,
    val playbackSpeed: Double = 1.0,
    val findSmyPageRequest: Long = 0,
    /** While non-zero: reload the course tab once for this request (see [CourseStallRecovery]). */
    val reloadPageRequest: Long = 0,
    /** False while another browser holds the assessment turn: this tab must not come to the front (1.19.0+). */
    val frontAllowed: Boolean = true,
    /** Routines run in several browsers: chapter-quiz steps go ahead with the tab in the background (1.19.0+). */
    val practiceInBackground: Boolean = false,
)

/** A chapter quiz's start control: "Quiz", "Start Quiz", "Take Quiz" or "Begin Quiz". */
private val QUIZ_CONTROL = Regex("(?:(?:Start|Take|Begin)\\s+)?Quiz", RegexOption.IGNORE_CASE)

internal data class CourseCompletion(
    val key: String,
    val course: String,
    val kind: String,
    val title: String,
    val details: String,
    val durationMillis: Long = 0,
)
internal data class AssessmentAnswerStats(val automatic: Int, val manual: Int)

/** App-owned decisions; the extension only describes elements and executes a specific command. */
internal class CourseAutomationSession(
    val session: String,
    private val waitAfterClickMillis: Long = 0,
    playbackSpeed: Double = 1.0,
    private val answerAssessments: Boolean = false,
    private val assessmentMode: AssessmentMode = AssessmentMode.Review,
    private val learningOrder: LearningOrder = LearningOrder.AssessmentAfterModule,
    private val answerBankName: String = com.amc.shared.answers.DEFAULT_ANSWER_BANK,
    private val answerQuizzes: Boolean = true,
    private val autoDownloadCertificates: Boolean = false,
    private val remoteAssist: Boolean = false,
    /** Submit without asking when every answer of the attempt came from the bank; null: as [assessmentMode] says. */
    autoSubmit: Boolean? = null,
) {
    private val submitsAutomatically = autoSubmit ?: (assessmentMode == AssessmentMode.Automatic)
    var progressCheckpoint = 0
        private set
    var currentModule: String? = null
        private set
    private val moduleTitles = mutableMapOf<String, String>()
    private val newlyWatchedCourses = mutableSetOf<String>()
    private var assessmentPass = false

    /** The last assessment read was an ungraded chapter quiz, so its steps are marked [CourseAction.practice]. */
    private var practicePage = false

    /**
     * Asked before a module's assessment opens: true while another browser holds the assessment turn. The module is
     * then set aside ([deferredAssessments]) and the run carries on with the next module (owner decision, 4 December
     * 2026); a single browser never sees this.
     */
    var assessmentTurnBusy: () -> Boolean = { false }

    /** Modules whose assessment waits for the turn: course path to the dashboard card that opened it. */
    private val deferredAssessments = mutableMapOf<String, String?>()
    val hasDeferredAssessments: Boolean get() = deferredAssessments.isNotEmpty()

    /** In "All videos first", the assessment pass has started: the turn is kept until it ends. */
    val inAssessmentPass: Boolean get() = assessmentPass && !completed

    /** The turn is free or ours: go back to the modules set aside, in the order they were. */
    fun resumeDeferredAssessments() {
        for ((path, card) in deferredAssessments) {
            completedCourses.remove(path)
            card?.let(completedCards::remove)
        }
        deferredAssessments.clear()
        completed = false
    }
    private var waitingForAssessmentPass = false
    private var rewindDashboard = false
    internal val pendingCompletions = linkedMapOf<String, CourseCompletion>()
    private var savedVideoTitles = emptySet<String>()
    private var savedPassedTitles = emptySet<String>()
    private var savedFailedTitles = emptySet<String>()
    private var certificateProfileName: String? = null
    private var certificateStore: CourseCertificateStore = NoCourseCertificateStore
    private var pendingCertificate: CourseCertificateTarget? = null
    private var pendingCertificateAt: Long? = null

    /** When Chrome was last asked to download it, and how often. */
    private var certificateAskedAt: Long? = null
    private var certificateAsks = 0
    private val recordedResultUrls = mutableSetOf<String>()
    internal val certificateDownload: CourseCertificateTarget? get() = pendingCertificate

    /** A historical pass only counts when its locally saved certificate is still available. */
    fun configureCertificates(profileName: String?, store: CourseCertificateStore) {
        certificateProfileName = profileName?.trim()?.takeIf { it.isNotEmpty() }
        certificateStore = store
    }

    fun certificateDownloaded(target: CourseCertificateTarget) {
        if (pendingCertificate == target && certificateStore.hasCertificate(target)) {
            pendingCertificate = null
            pendingCertificateAt = null
            certificateAskedAt = null
            certificateAsks = 0
            // It arrived after the user was asked: nothing is left to confirm.
            if (approval?.kind == CourseApprovalKind.CertificateDownloaded) approval = null
        }
    }

    private val certificateTrackingActive get() = certificateStore !== NoCourseCertificateStore
    private fun hasCertificate(module: String): Boolean = !certificateTrackingActive || certificateProfileName
        ?.let { certificateStore.hasCertificate(CourseCertificateTarget(it, module)) } == true

    fun configureProgress(summary: CourseProgressSummary?) {
        val records = summary?.records.orEmpty()
        val modules = records.filter { it.kind == "module-videos" && it.status == "completed" }
        savedVideoTitles = modules.map { CourseAnswerBank.normalize(it.course) }.toSet()
        modules.map { it.details }.filter { it.startsWith("/dashboard/courses/") }.forEach(videoFinishedCourses::add)
        records.filter {
            it.kind == "lesson" && it.status == "completed" && it.details.startsWith("/dashboard/courses/")
        }
            .forEach { completedLessonPages.add(it.details) }
        savedPassedTitles =
            summary?.records.orEmpty().filter {
                it.kind == "assessment" && it.status == "passed" &&
                    hasCertificate(it.course)
            }
                .map { CourseAnswerBank.normalize(it.course) }.toSet()
        passedSmyModules = records.filter { it.kind == "assessment" && it.status == "passed" }
            .mapNotNull { com.amc.home.domain.amc.smyModuleOf(it.course) }.toSet()
        savedFailedTitles = summary?.records.orEmpty().filter { it.kind == "assessment" && it.status == "failed" }
            .map { CourseAnswerBank.normalize(failedModuleTitle(it.course)) }.toSet() - savedPassedTitles
    }
    private var answerBank: CourseAnswerBank? = null
    private var persistedAnswerBank: CourseAnswerBank? = null
    private val manualAnswers = mutableMapOf<String, Pair<String, CourseAnswer>>()
    private val automaticAnswerKeys = mutableSetOf<String>()
    private val manualAnswerKeys = mutableSetOf<String>()

    /** Modules whose current attempt has an answer that didn't come from the bank (a phone's, or one picked in Chrome). */
    private val outsideBank = mutableSetOf<String>()
    private fun answeredOutsideBank(module: String, question: String) {
        manualAnswerKeys += "${CourseAnswerBank.normalize(module)}:${CourseAnswerBank.normalize(question)}"
        outsideBank += CourseAnswerBank.normalize(module)
    }
    fun configureAnswers(bank: CourseAnswerBank?) {
        persistedAnswerBank = bank
        answerBank = bank
    }

    /**
     * Another browser's run saved an answer: [bank] is the saved bank again. Answers used only in this attempt
     * ("continue without saving", a phone's unsaved answer) stay on top of it.
     */
    fun refreshSavedAnswers(bank: CourseAnswerBank) {
        persistedAnswerBank = bank
        if (!combineAnswers()) answerBank = bank
    }

    /** True while the run's first sync with AMC is under way: no assessment or quiz is answered until it ends. */
    var answersChecking = false

    /**
     * Sync with AMC, the source of truth, right before each graded assessment starts (owner request, 5 December 2026),
     * so answers learned anywhere since the run began are used. Off when this computer has no AMC sync.
     */
    var syncAnswersBeforeAssessment = false

    /** When the controller last finished that sync (whether or not AMC answered); fresh for [FRESH_ANSWERS_MILLIS]. */
    var freshAnswersAt: Long? = null

    /** The module whose assessment waits for a fresh sync; the controller syncs, sets [freshAnswersAt] and clears it. */
    var freshAnswersNeeded: String? = null

    /** Told of every answer lookup (hit or miss), for the run log; never changes a decision. */
    var onAnswerLookup: ((question: CourseQuestion, found: Boolean) -> Unit)? = null

    private fun CourseAnswerBank?.lookup(module: String, question: CourseQuestion): CourseOption? =
        this?.answer(module, question).also { onAnswerLookup?.invoke(question, it != null) }

    /** Whether assessments are shown and answered remotely; Manual mode leaves them to the person at the computer. */
    val remoteActive: Boolean get() = remoteAssist && answerAssessments && assessmentMode != AssessmentMode.Manual

    /** Why no assessment may start yet (set by the controller from the live connection); null when it may. */
    var remoteBlocked: String? = com.amc.home.domain.amc.LIVE_STARTING

    /**
     * Another browser holds the assessment turn (set before each [read]). Its tab has to stay in front for all its
     * assessments, so this run neither begins its assessments nor asks to start one, on this computer or a phone, until
     * the turn is free; it sets [wantsTurn] to queue for it (owner request, 5 December 2026).
     */
    var turnBusy: Boolean = false
    var wantsTurn: Boolean = false
        private set

    /**
     * Claims the turn before beginning or starting an assessment, so it is held from the question on. True (and the
     * run waits) while [turnBusy]: no approval is asked meanwhile.
     */
    private fun waitForTurn(what: String): Boolean {
        wantsTurn = true
        if (!turnBusy) return false
        approval = null
        detail = "Waiting for the assessment turn before $what: another browser is answering its assessments."
        return true
    }

    /** The module whose assessment is on the page or about to start, and whether its questions are open. */
    var remoteModule: Pair<String, Boolean>? = null
        private set

    /** A question the bank has no answer for, waiting for a phone. */
    var remoteQuestion: com.amc.home.domain.amc.LiveQuestion? = null
        private set

    /** The questions on the page now that show a chosen answer, for the monitor. */
    val remoteAnswered = linkedMapOf<String, RemoteAnswered>()

    /** The questions on the page at the last reading; empty while the page shows none. */
    var remoteOnPage = emptySet<String>()
        private set
    private val remoteAnswerKeys = mutableSetOf<String>()

    internal class RemoteAnswered(
        val question: com.amc.home.domain.amc.LiveQuestion,
        val option: String,
        val source: com.amc.home.domain.amc.LiveSource,
    )

    private fun liveQuestion(
        path: String,
        assessment: CourseAssessment,
        question: CourseQuestion,
    ): com.amc.home.domain.amc.LiveQuestion {
        val options = question.options.map { it.text.trim() }
        val questionKey = runLogQuestionKey(question.text, options)
        return com.amc.home.domain.amc.LiveQuestion(
            "$path:${assessmentEpochs[path] ?: 0}:$questionKey",
            assessment.module,
            question.text.trim(),
            options,
            questionKey,
            null,
            assessment.totalQuestions,
        )
    }

    /** Only a question whose options read differently can be answered by option; the contract takes 2 to 20. */
    private fun CourseQuestion.answerableRemotely() = options.size in 2..20 && options.all { it.text.isNotBlank() } &&
        options.map { CourseAnswerBank.optionText(it.text) }.distinct().size == options.size

    private fun observeRemote(path: String, assessment: CourseAssessment) {
        if (!remoteActive || assessment.quiz) return
        remoteModule =
            assessment.module.ifBlank { currentModule.orEmpty() } to
            (assessment.questions.isNotEmpty() && assessment.result == null)
        if (assessment.questions.isEmpty()) return
        val shown = assessment.questions.filter {
            it.answerableRemotely()
        }.associateBy { liveQuestion(path, assessment, it) }
        remoteOnPage = shown.keys.map { it.key }.toSet()
        if (remoteQuestion?.key !in remoteOnPage) remoteQuestion = null
        shown.forEach { (live, question) ->
            val selected = question.options.singleOrNull { it.selected } ?: return@forEach
            val known = answerBank?.answer(assessment.module, question)
            val source = when {
                known == null || known.id != selected.id -> return@forEach

                live.key in remoteAnswerKeys -> com.amc.home.domain.amc.LiveSource.Remote

                "${CourseAnswerBank.normalize(assessment.module)}:${CourseAnswerBank.normalize(question.text)}" in
                    manualAnswerKeys -> com.amc.home.domain.amc.LiveSource.Manual

                else -> com.amc.home.domain.amc.LiveSource.Bank
            }
            remoteAnswered[live.key] = RemoteAnswered(live, selected.text.trim(), source)
        }
    }

    /**
     * Uses a phone's answer: only for the very question still waiting on the page, with that option, and only while
     * nobody chose one in Chrome. The option is then selected like a saved answer. [savedBank]: the bank it was saved to.
     */
    fun acceptRemoteAnswer(key: String, option: String, savedBank: CourseAnswerBank?): Boolean {
        val question = remoteQuestion?.takeIf { it.key == key && option in it.options } ?: return false
        if (manualAnswer != null) return false
        if (savedBank != null) persistedAnswerBank = savedBank
        manualAnswers["remote:$key"] = question.module to CourseAnswer(question.text, question.options, option)
        if (!combineAnswers()) return false
        remoteAnswerKeys += key
        outsideBank += CourseAnswerBank.normalize(question.module)
        phoneAnswerKeys += "${CourseAnswerBank.normalize(question.module)}:${CourseAnswerBank.normalize(question.text)}"
        remoteQuestion = null
        attention = null
        detail = "Answered on your phone. Selecting it."
        return true
    }

    private fun combineAnswers(): Boolean {
        var combined = persistedAnswerBank
        for ((module, value) in manualAnswers.values) {
            combined =
                combined?.withAnswer(module, value) ?: CourseAnswerBank.of(mapOf(module to listOf(value)))
                    ?: return false
        }
        answerBank = combined
        return true
    }

    var approval: CourseApprovalRequest? = null
        private set
    var attention: String? = null
        private set

    /** The question that has no saved answer, kept with the [attention] it belongs to. */
    private var unknownQuestion: Pair<String, String>? = null

    /** The question waiting for the user while [attention] is about it, shown under the status line. */
    val attentionQuestion: String? get() = unknownQuestion?.takeIf { it.first == attention }?.second
    var manualAnswer: ManualAnswerRequest? = null
        private set
    var failure: AssessmentFailureRequest? = null
        private set
    private val assessmentEpochs = mutableMapOf<String, Int>()
    private val approvedRetryCourses = mutableSetOf<String>()
    private val completedQuizzes = mutableSetOf<String>()
    private var pendingQuizKey: String? = null
    private var authorizedRetryToken: String? = null
    private var retryStartedAt: Long? = null
    private val observedQuestions = mutableMapOf<String, MutableMap<String, CourseQuestion>>()

    fun acceptManualAnswer(token: String, savedBank: CourseAnswerBank? = null): Boolean {
        val request = manualAnswer?.takeIf { it.token == token } ?: return false
        answeredOutsideBank(request.module, request.question)
        val row = CourseAnswer(request.question, request.options, request.answer)
        if (savedBank != null) persistedAnswerBank = savedBank
        manualAnswers[token] = request.module to row
        if (!combineAnswers()) return false
        manualAnswer = null
        attention = null
        return true
    }

    /** Questions a phone answered, as "module:question". */
    private val phoneAnswerKeys = mutableSetOf<String>()

    /** The open assessment's answers so far by where they came from, for the phones and this computer. */
    internal fun assessmentCount(module: String, total: Int?): com.amc.home.domain.amc.LiveAssessmentCount {
        val prefix = "${CourseAnswerBank.normalize(module)}:"
        val phone = phoneAnswerKeys.count { it.startsWith(prefix) }
        return com.amc.home.domain.amc.LiveAssessmentCount(
            module,
            total,
            bank = automaticAnswerKeys.count {
                it.startsWith(prefix) && it !in manualAnswerKeys &&
                    it !in phoneAnswerKeys
            },
            phone = phone,
            browser = manualAnswerKeys.count { it.startsWith(prefix) && it !in phoneAnswerKeys },
        )
    }

    internal fun answerStats(module: String): AssessmentAnswerStats {
        val prefix = "${CourseAnswerBank.normalize(module)}:"
        return AssessmentAnswerStats(
            automaticAnswerKeys.count { it.startsWith(prefix) },
            manualAnswerKeys.count { it.startsWith(prefix) },
        )
    }

    internal fun videoDuration(module: String): Long = completedVideoMillis[CourseAnswerBank.normalize(module)] ?: 0
    internal fun assessmentDuration(module: String): Long = assessmentDurations[CourseAnswerBank.normalize(module)] ?: 0

    fun retryAssessment(token: String): Boolean {
        if (failure?.token != token || failure?.canRetry != true) return false
        authorizedRetryToken = token
        failure = null
        return true
    }
    private val approvedStarts = mutableSetOf<String>()
    private val explicitlyStartedAssessments = mutableSetOf<String>()
    private var approvedSubmission: String? = null

    /** Begins the round of assessments after the videos: the dashboard is read again for unfinished ones. */
    private fun beginAssessmentPass() {
        waitingForAssessmentPass = false
        assessmentPass = true
        rewindDashboard = true
        completedCourses.removeAll { it !in passedAssessments }
        completedCards.clear()
        finishedDashboardPages.clear()
        attempted.clear()
        blockedPath = null
        blockedDocument = null
        lastPath = null
        currentModule = null
        detail = "Finding unfinished assessments."
    }

    fun approveAssessment(token: String) {
        val request = approval?.takeIf { it.token == token } ?: return
        if (request.kind == CourseApprovalKind.StartAssessmentPass) {
            if (!waitingForAssessmentPass) return
            beginAssessmentPass()
            detail = "Approved. Finding unfinished assessments."
        } else if (request.kind == CourseApprovalKind.StartAssessment) {
            approvedStarts.add(coursePath ?: return)
        } else if (request.kind == CourseApprovalKind.CertificateDownloaded) {
            val target = pendingCertificate ?: return
            certificateStore.confirmDownloaded(target)
            certificateDownloaded(target)
            detail = "${target.module} certificate recorded. Returning to the dashboard."
        } else {
            approvedSubmission = token
        }
        approval = null
    }

    // Always 1×: the course site plays its videos at normal speed only (owner decision, 3 December 2026). A speed
    // saved in an older routine file is ignored.
    val playbackSpeed = 1.0
    var action: CourseAction? = null
        private set
    var detail: String = "Open the course dashboard in Chrome."
        private set
    var clicks: Long = 0
        private set
    var completed = false
        private set
    private var sequence = 0L
    private var pendingAt = 0L
    private var nextActionAt = 0L
    private val lastVideoPlayAt = mutableMapOf<String, Long>()

    /** Per playing video: the last position that moved and when, to notice a player that is stuck. */
    private val videoMotion = mutableMapOf<String, Pair<Double, Long>>()
    private val videoStartedAt = mutableMapOf<String, Long>()
    private val completedVideoMillis = mutableMapOf<String, Long>()
    private val assessmentStartedAt = mutableMapOf<String, Long>()
    private val assessmentDurations = mutableMapOf<String, Long>()
    private var blockedDocument: String? = null
    private var blockedPath: String? = null
    private var lastPath: String? = null
    private var lastLesson: String? = null
    private val completedLessons = mutableSetOf<String>()
    private val completedLessonPages = mutableSetOf<String>()
    private val chapterLessons = mutableMapOf<String, MutableSet<String>>()
    private val completedChapters = mutableSetOf<String>()
    private val completedCourses = mutableSetOf<String>()
    private val videoFinishedCourses = mutableSetOf<String>()
    private val passedAssessments = mutableSetOf<String>()
    private val submittedAssessments = mutableSetOf<String>()
    private val confirmedAnswers = mutableMapOf<String, MutableMap<String, String>>()
    private var assessmentCourse: String? = null
    private var returnToCourseAfterLesson = false
    private val confirmedSubmissions = mutableSetOf<String>()
    private val finishedDashboardPages = mutableSetOf<String>()

    /** Extra walks through the dashboard's pages since a module was last opened, and when the latest began. */
    private var dashboardRewalks = 0
    private var lastRewalkAt = 0L
    private val completedCards = mutableSetOf<String>()
    private var openedCard: String? = null
    private val attempted = mutableSetOf<String>()
    private val videos = mutableMapOf<String, CourseElement>()
    private var completionCandidate: String? = null
    private var completionSince = 0L
    private var coursePath: String? = null
    private var currentView: CourseView? = null

    // The run is inside an assessment or quiz, from the moment one is opened until a navigation page after its result
    // (or the dashboard or a video lesson). No page reload happens while it is set ([recoveryBlocker]).
    private var inAssessmentFlow = false

    /** The flow in progress is a chapter quiz, not a module assessment: a stalled quiz may be reloaded. */
    private var quizFlow = false
    private var assessmentResultSeen = false
    private var focusedModule: String? = null
    private var focusedAction: CourseModuleAction? = null

    // SMY has a fixed ten-module catalogue. Never turn the dashboard's transient set of
    // visible cards into a claim that all videos are done: its last card can load late.
    private val isSmyRoutine get() = answerBankName == com.amc.shared.answers.DEFAULT_ANSWER_BANK
    private val smyModuleKeys = SAGAR_MEIN_YOG_MODULES.map(CourseAnswerBank::normalize).toSet()
    private val isSmyCatalogueActive get() = isSmyRoutine && (
        savedVideoTitles.any { it in smyModuleKeys } ||
            moduleTitles.values.any { CourseAnswerBank.normalize(it) in smyModuleKeys } ||
            currentModule?.let(CourseAnswerBank::normalize) in smyModuleKeys
        )
    private fun completedSmyVideoKeys(): Set<String> = savedVideoTitles +
        videoFinishedCourses.mapNotNull(moduleTitles::get).map(CourseAnswerBank::normalize)
    private fun missingSmyVideoModules(): List<String> = SAGAR_MEIN_YOG_MODULES.filter {
        CourseAnswerBank.normalize(it) !in completedSmyVideoKeys()
    }

    private fun missingSmyAssessments(): List<String> {
        val passedHere = passedAssessments.mapNotNull(moduleTitles::get).mapNotNull {
            com.amc.home.domain.amc.smyModuleOf(it)
        }.toSet()
        return SAGAR_MEIN_YOG_MODULES.filter { it !in passedSmyModules && it !in passedHere }
    }

    /** The site shows the first dashboard page again after each module, so every page is looked at afresh. */
    private fun forgetDashboardPages() {
        finishedDashboardPages.clear()
        dashboardRewalks = 0
    }

    fun runModule(module: String, moduleAction: CourseModuleAction) {
        forgetDashboardPages()
        focusedModule = CourseAnswerBank.normalize(module)
        focusedAction = moduleAction
        completed = false
        action = null
        approval = null
        attention = null
        manualAnswer = null
        failure = null
        blockedPath = null
        blockedDocument = null
        detail = "Opening $module to run its ${when (moduleAction) {
            CourseModuleAction.Videos -> "videos"
            CourseModuleAction.Quizzes -> "quizzes"
            CourseModuleAction.Assessment -> "assessment"
        }}."
    }

    fun stopFocusedModule() {
        if (focusedModule == null) return
        forgetDashboardPages()
        focusedModule = null
        focusedAction = null
        completed = false
        action = null
        approval = null
        attention = null
        manualAnswer = null
        failure = null
        blockedPath = null
        detail = "Module stopped. Main routine resumed."
    }

    private fun finishFocusedModule(message: String) {
        forgetDashboardPages()
        focusedModule = null
        focusedAction = null
        completed = false
        action = null
        blockedPath = null
        detail = "$message Main routine resumed."
    }

    internal val moduleAction: CourseModuleAction? get() = focusedAction

    private enum class CourseView { Dashboard, Course, Lesson, Assessment }

    /** A SPA can keep Chrome's original sender URL. The visible controls identify the current
     * view independently, while course identity still comes from a real same-site breadcrumb. */
    private fun viewOf(snapshot: CourseSnapshot): CourseView {
        val segments = snapshot.path.split('/').filter(String::isNotEmpty)
        val controls = snapshot.elements
        if (snapshot.top && snapshot.assessment != null) return CourseView.Assessment
        if (snapshot.top &&
            controls.any {
                it.label.equals("Watch video", true) || it.label.equals("Rewatch video", true) ||
                    it.label.equals("Resume video", true)
            }
        ) {
            return CourseView.Course
        }
        if (snapshot.top &&
            controls.any {
                it.visible && it.tag in setOf("h1", "h2", "h3", "h4") &&
                    it.label.trim().equals("All Courses", true)
            }
        ) {
            return CourseView.Dashboard
        }
        if (controls.any { it.label.equals("Back to Course", true) } ||
            (
                snapshot.top &&
                    controls.any {
                        it.visible && it.tag in setOf("h1", "h2", "h3", "h4") &&
                            it.label.trim().equals("Video Completed!", true)
                    }
                ) ||
            (controls.any { it.tag == "video" && !it.decorative } && (snapshot.top || lastLesson != null)) ||
            (
                snapshot.top &&
                    controls.any {
                        it.tag in setOf("h1", "h2", "h3", "h4") &&
                            Regex("^Part\\s*:", RegexOption.IGNORE_CASE).containsMatchIn(it.label)
                    }
                )
        ) {
            return CourseView.Lesson
        }
        if (snapshot.top && controls.any { it.expanded != null && isChapter(it) }) return CourseView.Course
        if (segments.size >= 4) return CourseView.Lesson
        if (segments.size == 3) return CourseView.Course
        if (snapshot.top && controls.any { isSingleCourse(it) }) return CourseView.Dashboard
        return currentView ?: CourseView.Dashboard
    }

    internal fun canVerifyProgress(snapshot: CourseSnapshot): Boolean = snapshot.top && action == null &&
        viewOf(snapshot) in setOf(CourseView.Dashboard, CourseView.Course)

    fun acknowledge(request: Long, success: Boolean, now: Long = pendingAt, problem: String? = null) {
        val pending = action?.takeIf { it.request == request } ?: return
        if (!success && pending.kind == "play" && problem == "notAllowed") {
            detail = "Chrome blocked sound. Click the course page once."
        }
        if (success && pending.kind != "play") clicks++
        if (success && pending.kind == "certificateDownload" &&
            pending.expectedLabel?.trim().equals("Download PDF", true)
        ) {
            certificateAskedAt = now
            certificateAsks++
        }
        if (success) nextActionAt = maxOf(nextActionAt, now + waitAfterClickMillis.coerceIn(0, 86_400_000))
        if (!success && pending.kind == "certificateDownload") {
            requestManualCertificate(now)
        } else if (!success && pending.kind in setOf("assessmentStart", "quizOpen")) {
            attempted.removeAll { it.endsWith(":${pending.element}:${pending.kind}") }
            blockedDocument = null
            detail = "${if (pending.kind == "quizOpen") "Quiz" else "Assessment"} didn't open. Retrying."
        } else if (!success && pending.kind != "play") {
            detail = if (pending.kind == "assessmentAnswer") {
                attention = "${pending.document}:answer:${pending.element}"
                "Couldn't select the saved answer. Select it in Chrome."
            } else {
                "The page changed first. Stop and start again."
            }
            blockedDocument = pending.document
        }
        action = null
    }

    /*
     * Why reloading the course tab now could be unsafe or pointless, or null when it's safe: a wait for
     * the user, a timed wait, a module assessment in progress, or a pending action that could submit. A stalled
     * chapter quiz may be reloaded (owner decision, 2 December 2026); a module assessment never is.
     */

    /**
     * Why a refresh asked from a phone must wait, in words, or null when the page may be reloaded now (owner decision,
     * 4 December 2026: never while the run is in an assessment). Ordinary waits and chapter quizzes may be refreshed.
     */
    internal fun refreshRefusal(now: Long): String? {
        if (pendingCertificate != null) return "Saving a certificate; not refreshed"
        return when (recoveryBlocker(now)) {
            // An unrecognised page (often the very reason the run stopped) may be refreshed; assessment pages were
            // caught above, and a certificate in progress by [pendingCertificate].
            null, "timedWait", "notNavigation" -> null

            "completed" -> "The run has finished; not refreshed"

            else -> "In an assessment; not refreshed"
        }
    }

    /** The run is in a graded assessment (or its result, retry or certificate): the phones show it as such. */
    internal fun inAssessment(now: Long): Boolean = pendingCertificate != null ||
        recoveryBlocker(now) in setOf("assessment", "assessmentPass", "assessmentAction", "failure")

    internal fun recoveryBlocker(now: Long): String? {
        val inQuiz = quizFlow && (inAssessmentFlow || currentView == CourseView.Assessment)
        return when {
            completed -> "completed"

            approval != null -> "approval"

            manualAnswer != null -> "manualAnswer"

            failure != null -> "failure"

            attention != null -> "attention"

            currentView == CourseView.Assessment && !inQuiz -> "assessment"

            inAssessmentFlow && !inQuiz -> "assessment"

            assessmentPass || waitingForAssessmentPass -> "assessmentPass"

            // Otherwise only normal module navigation is reloaded: the dashboard, a module page or a video lesson.
            currentView !in setOf(CourseView.Dashboard, CourseView.Course, CourseView.Lesson) &&
                !(inQuiz && currentView == CourseView.Assessment) -> "notNavigation"

            action?.let {
                it.kind != "click" && it.kind != "play" && it.kind != "courseDashboard"
            } == true -> "assessmentAction"

            now < nextActionAt -> "timedWait"

            else -> null
        }
    }

    /**
     * The extension reloaded the course tab. The old document is gone, so its pending action and blocks
     * can never apply again; the next snapshot, from a new document, is read as a fresh page. Nothing
     * that was answered or submitted is repeated: those views never reload ([recoveryBlocker]), and
     * the extension acts only on an action addressed to the document that is showing.
     */
    fun pageReloaded() {
        action = null
        blockedDocument = null
        blockedPath = null
        lastPath = null
        lastVideoPlayAt.clear()
        videoMotion.clear()
        detail = "Page reloaded. Reading it again."
    }

    private fun requestManualCertificate(now: Long) {
        val target = pendingCertificate ?: return
        val token = "$session:certificate:${CourseAnswerBank.normalize(target.module)}:${pendingCertificateAt ?: now}"
        approval = CourseApprovalRequest(token, CourseApprovalKind.CertificateDownloaded, target.module)
        detail = "${target.module} passed. Download the certificate in Chrome, then confirm here."
    }

    fun read(snapshot: CourseSnapshot, now: Long) {
        if (snapshot.session != session || !snapshot.ready) return
        wantsTurn = false
        if (waitingForAssessmentPass && waitForTurn("the assessments")) return
        // Automatic mode begins the round of assessments by itself (owner request, 4 December 2026).
        if (waitingForAssessmentPass && assessmentMode == AssessmentMode.Automatic) beginAssessmentPass()
        if (waitingForAssessmentPass) {
            approval =
                CourseApprovalRequest(
                    "$session:assessment-pass",
                    CourseApprovalKind.StartAssessmentPass,
                    "Unfinished module assessments",
                )
            detail = "All videos done. Confirm to start the assessments."
            return
        }
        if (snapshot.truncated) {
            detail = "Page too large to read. Continue in Chrome."
            return
        }
        val reportedPath = snapshot.path.trimEnd('/')
        if (!Regex(
                "/dashboard(?:/courses(?:/[A-Za-z0-9_-]+(?:/(?:test/[A-Za-z0-9_-]+|assessment/result/[A-Za-z0-9_-]+|[A-Za-z0-9_-]+))?)?)?",
            ).matches(reportedPath)
        ) {
            return
        }
        val view = viewOf(snapshot)
        if (snapshot.assessment?.result != "failed") authorizedRetryToken = null
        attention = null
        manualAnswer = null
        failure = null
        remoteModule = null
        // A waiting question stays while its page is read, so an answer that arrives between two readings is used.
        if (view != CourseView.Assessment ||
            snapshot.assessment?.result != null
        ) {
            remoteQuestion = null
            remoteOnPage = emptySet()
        }
        if (view != CourseView.Dashboard) {
            val breadcrumb = snapshot.elements.mapNotNull {
                it.href
            }.firstOrNull { Regex("/dashboard/courses/[A-Za-z0-9_-]+").matches(it) }
            coursePath =
                breadcrumb ?: reportedPath.split('/').takeIf { it.size >= 4 }?.take(4)?.joinToString("/") ?: coursePath
        }
        val path = coursePath ?: reportedPath
        if (view != CourseView.Dashboard) {
            val title = snapshot.assessment?.module?.takeIf { it.isNotBlank() }
                ?: moduleTitles[path]
                ?: snapshot.elements.firstOrNull { it.href == path && it.label.isNotBlank() }?.label
            if (title != null) {
                currentModule = title
                moduleTitles[path] = title
            }
        }
        // Part numbers repeat between chapters. A real lesson breadcrumb is stronger identity
        // than Part:1 or Chrome's potentially stale sender URL.
        val lessonPage = snapshot.elements.firstOrNull {
            it.visible && it.tag == "a" &&
                it.href?.let { href -> Regex("/dashboard/courses/[A-Za-z0-9_-]+/[A-Za-z0-9_-]+").matches(href) } == true
        }?.href
        val pageId = when (view) {
            CourseView.Dashboard -> "dashboard:" + snapshot.elements.filter { isSingleCourse(it) }
                .map {
                    it.context.replace(Regex("not started|in progress|completed", RegexOption.IGNORE_CASE), "").trim()
                }.distinct().sorted().joinToString("|").hashCode()

            CourseView.Course -> "course:$path"

            CourseView.Assessment -> "assessment:$path:${assessmentEpochs[path] ?: 0}:" +
                snapshot.assessment?.questions?.joinToString { it.id + it.text }

            CourseView.Lesson -> "lesson:$path:" + (
                lessonPage ?: snapshot.elements.firstOrNull {
                    it.visible && it.tag in setOf("h1", "h2", "h3", "h4") &&
                        Regex("^Part\\s*:", RegexOption.IGNORE_CASE).containsMatchIn(it.label)
                }?.label ?: reportedPath.takeIf { it.split('/').filter(String::isNotEmpty).size >= 4 } ?: lastLesson
                    ?: reportedPath
                )
        }
        if (lastPath != pageId) {
            approval = null
            approvedSubmission = null
            lastPath = pageId
            videos.clear()
            lastVideoPlayAt.clear()
            videoMotion.clear()
            videoStartedAt.clear()
            blockedDocument = null
            blockedPath = null
            action = null
            completionCandidate = null
        }
        currentView = view
        if (view == CourseView.Assessment || snapshot.assessment != null) inAssessmentFlow = true
        snapshot.assessment?.let { quizFlow = it.quiz }
        if (inAssessmentFlow && snapshot.assessment?.result != null) assessmentResultSeen = true
        if (inAssessmentFlow && (
                view == CourseView.Dashboard || view == CourseView.Lesson ||
                    (view == CourseView.Course && assessmentResultSeen)
                )
        ) {
            inAssessmentFlow = false
            assessmentResultSeen = false
            quizFlow = false
        }
        if (view == CourseView.Assessment && snapshot.top) snapshot.assessment?.let { observeRemote(path, it) }
        if (action != null) {
            if (now - pendingAt > 15_000) {
                if (action?.kind == "certificateDownload") {
                    requestManualCertificate(now)
                } else if (action?.kind in setOf("assessmentStart", "quizOpen")) {
                    attempted.removeAll { it.endsWith(":${action?.element}:${action?.kind}") }
                    detail = "${if (action?.kind == "quizOpen") "Quiz" else "Assessment"} didn't open. Retrying."
                    blockedDocument = null
                } else {
                    detail = "Chrome didn't confirm the click. Stop and start again."
                    blockedDocument = action?.document
                }
                action = null
            }
            return
        }
        if (now < nextActionAt) {
            detail = "Waiting ${((nextActionAt - now + 999) / 1000)} seconds before the next action."
            return
        }
        if (blockedDocument == snapshot.document) return
        if (blockedPath == pageId) {
            detail = "Waiting for the page to open."
            return
        }
        val elements = snapshot.elements.filter { it.visible && it.enabled }
        val focusedHere = focusedModule != null && CourseAnswerBank.normalize(currentModule.orEmpty()) == focusedModule
        fun issue(
            element: CourseElement,
            kind: String = "click",
            message: String,
            repeat: Boolean = false,
            restart: Boolean = false,
        ) {
            val key = "$pageId:${snapshot.document}:${element.id}:$kind"
            if (!repeat && !attempted.add(key)) {
                detail = "Waiting for the page to change."
                return
            }
            if (kind.startsWith("assessment") ||
                kind.startsWith("quiz")
            ) {
                inAssessmentFlow = true
                assessmentResultSeen = false
            }
            if (kind == "quizOpen") quizFlow = true
            action = CourseAction(
                ++sequence,
                snapshot.document,
                element.id,
                kind,
                element.label.takeIf {
                    kind.startsWith("assessment") || kind == "quizOpen" ||
                        kind in setOf("certificateDownload", "certificateClose")
                },
                restart = restart,
                practice = kind.startsWith("assessment") && (practicePage || quizFlow),
            )
            pendingAt = now
            detail = message
        }

        // A graded assessment starts only with answers fresh from AMC: asks the controller to sync, then waits.
        fun answersFresh(module: String): Boolean {
            if (!syncAnswersBeforeAssessment) return true
            val at = freshAnswersAt
            if (at != null && now - at < FRESH_ANSWERS_MILLIS) return true
            freshAnswersNeeded = module
            detail = "Getting the latest answers from AMC before the ${module.ifBlank { "next" }} assessment."
            return false
        }
        fun approvalGiven(kind: CourseApprovalKind, module: String, signature: String, allConfirmed: Boolean): Boolean {
            val failedRetry =
                kind == CourseApprovalKind.StartAssessment && CourseAnswerBank.normalize(module) in savedFailedTitles
            val fromBankOnly = CourseAnswerBank.normalize(module) !in outsideBank
            // Automatic mode may start a normal assessment without a prompt. Review mode must
            // pause before every new module attempt; a failed retry is always explicit in every
            // mode because it consumes another attempt. Submitting without asking is its own setting, once every answer
            // of the attempt was seen selected, including ones you or your phone gave: you already answered them (owner
            // request, 5 December 2026; it used to ask whenever an answer didn't come from the bank).
            if (kind == CourseApprovalKind.StartAssessment &&
                waitForTurn(module.ifBlank { "the next assessment" })
            ) {
                return false
            }
            if (kind == CourseApprovalKind.SubmitAssessment) {
                if (submitsAutomatically && allConfirmed) return true
            } else if (assessmentMode == AssessmentMode.Automatic && !failedRetry) {
                return true
            }
            val token = "$pageId:$kind:$signature"
            if (kind == CourseApprovalKind.StartAssessment && path in approvedStarts) return true
            if (kind == CourseApprovalKind.SubmitAssessment && approvedSubmission == token) return true
            approval = CourseApprovalRequest(token, kind, module)
            detail = if (kind == CourseApprovalKind.StartAssessment) {
                if (path in videoFinishedCourses) {
                    "Videos done. Approve the $module assessment."
                } else {
                    "Approve the $module assessment. Videos may be unfinished."
                }
            } else if (!fromBankOnly) {
                "Some answers didn't come from the bank. Review $module and approve submission."
            } else {
                "All answers matched. Review $module and approve submission."
            }
            return false
        }
        fun requireApproval(
            kind: CourseApprovalKind,
            module: String,
            signature: String,
            allConfirmed: Boolean = true,
        ): Boolean = approvalGiven(kind, module, signature, allConfirmed) &&
            (kind != CourseApprovalKind.StartAssessment || answersFresh(module))
        if (view == CourseView.Assessment) {
            if (!snapshot.top) return
            // The run's first sync with AMC comes first, so an assessment or quiz uses the latest answers.
            if (answersChecking) {
                detail = "Checking answers with AMC first."
                return
            }
            val isQuiz = snapshot.assessment?.quiz == true
            val answerThisPage = if (isQuiz) answerQuizzes else answerAssessments
            if (isQuiz && snapshot.assessment?.result != null) {
                val quizKey = pendingQuizKey ?: path
                completedQuizzes += quizKey
                pendingCompletions["quiz:$quizKey"] = CourseCompletion(
                    "quiz:$quizKey",
                    snapshot.assessment?.module?.takeIf {
                        it.isNotBlank()
                    } ?: currentModule.orEmpty(),
                    "quiz",
                    "Quiz completed",
                    snapshot.path,
                )
                pendingQuizKey = null
                if (focusedAction == CourseModuleAction.Quizzes && focusedHere) {
                    finishFocusedModule("Quiz completed.")
                    return
                }
                detail = "Quiz completed. Returning to the course."
                val back = elements.firstOrNull { it.label.equals("Go to Next Material", true) }
                    ?: elements.firstOrNull { it.href == coursePath }
                    ?: elements.firstOrNull { it.label.equals("Back to Course", true) }
                if (back != null) issue(back, "assessmentReturn", "Quiz completed. Returning to the course.")
                return
            }
            // An already active attempt must not be stranded by the video's-first run setting.
            if (!isQuiz && learningOrder == LearningOrder.VideosFirst &&
                snapshot.assessment?.questions?.isNotEmpty() == true
            ) {
                assessmentPass = true
            }
            // A finished result page is a safe post-assessment handoff, not a new assessment.
            // It must remain reachable in a videos-first run so a passed certificate can be
            // collected (and a failed result can be reported) before returning to the course.
            if (!isQuiz && learningOrder == LearningOrder.VideosFirst && !assessmentPass &&
                snapshot.assessment?.result == null
            ) {
                detail = "Videos-only run. Go back to the course in Chrome."
                return
            }
            val rawAssessment = snapshot.assessment ?: return
            practicePage = rawAssessment.practice
            // Active assessment pages do not always include a course link or title. Preserve the
            // course title already learned from the module page so the local answer bank still
            // matches on the live test route.
            val assessment = rawAssessment.copy(
                module = rawAssessment.module.takeIf { it.isNotBlank() }
                    ?: currentModule
                    ?: moduleTitles[path]
                    ?: "",
            )
            if (assessment.practice) {
                if (!answerQuizzes) {
                    detail = "Quizzes are off. Turn on Answer chapter quizzes."
                    return
                }
                val question = assessment.questions.singleOrNull()
                if (question == null || question.options.size < 2) {
                    detail = "Waiting for the quiz question."
                    return
                }
                val selected = question.options.singleOrNull { it.selected }
                val next = elements.firstOrNull {
                    it.id == assessment.next && it.label.trim() in setOf("Next", "Finish")
                }
                if (next != null && assessment.practiceFeedback) {
                    issue(
                        next,
                        "assessmentNext",
                        if (next.label.trim() ==
                            "Finish"
                        ) {
                            "Finishing the practice quiz."
                        } else {
                            "Opening the next practice question."
                        },
                    )
                    return
                }
                val answer = answerBank.lookup(assessment.module, question)
                // A practice quiz is ungraded and reveals the correct answer after Submit.
                // If the bank has no exact match, try one option and learn only from explicit feedback.
                val candidate = answer ?: question.options.firstOrNull { it.enabled && it.visible }
                if (selected == null) {
                    val option = candidate?.takeIf { it.enabled }
                    if (option != null) {
                        automaticAnswerKeys +=
                            "${CourseAnswerBank.normalize(
                                assessment.module,
                            )}:${CourseAnswerBank.normalize(question.text)}"
                        issue(
                            CourseElement(option.id, tag = "button", label = option.text),
                            "assessmentAnswer",
                            "Selecting the quiz answer.",
                        )
                    }
                    return
                }
                val submit = elements.firstOrNull {
                    it.id == assessment.submit && it.label.trim().equals("Submit", true) &&
                        it.enabled
                }
                if (submit != null) {
                    issue(submit, "assessmentSubmit", "Checking the practice quiz answer.")
                } else {
                    detail = "Waiting for quiz feedback."
                }
                return
            }
            // Count the actual question attempt, not time spent waiting on the module's
            // "Start Assessment" page or an approval dialog.
            if (assessment.result == null &&
                assessment.questions.isNotEmpty()
            ) {
                if (path !in assessmentStartedAt) assessmentStartedAt[path] = now
            }
            assessment.questions.forEach {
                observedQuestions.getOrPut(path) { mutableMapOf() }[
                    CourseAnswerBank.normalize(it.text) +
                        it.options.map { option ->
                            CourseAnswerBank.optionText(option.text)
                        }.sorted().joinToString("|"),
                ] =
                    it
            }
            if (assessment.result == "failed") {
                val failedDuration = assessmentStartedAt.remove(path)?.let { (now - it).coerceAtLeast(0) } ?: 0
                assessmentDurations[CourseAnswerBank.normalize(assessment.module)] = failedDuration
                val failureToken = "$reportedPath:${snapshot.document}:${assessmentEpochs[path] ?: 0}:failed"
                if (authorizedRetryToken == failureToken) {
                    if (remoteActive &&
                        remoteBlocked != null
                    ) {
                        detail = "Waiting to retry ${assessment.module}: $remoteBlocked."
                        return
                    }
                    authorizedRetryToken = null
                    val retry = elements.firstOrNull {
                        it.id == assessment.retry &&
                            it.label.trim().equals("Re-attempt", true)
                    }
                    if (retry == null) {
                        detail = "Retry unavailable. Retry on the website."
                        return
                    }
                    submittedAssessments.remove(path)
                    confirmedSubmissions.remove(path)
                    explicitlyStartedAssessments.remove(path)
                    confirmedAnswers.remove(path)
                    observedQuestions.remove(path)
                    manualAnswers.clear()
                    answerBank = persistedAnswerBank
                    approvedSubmission = null
                    approvedStarts.add(path)
                    approvedRetryCourses.add(path)
                    assessmentCourse = path
                    assessmentEpochs[path] = (assessmentEpochs[path] ?: 0) + 1
                    retryStartedAt = now
                    outsideBank -= CourseAnswerBank.normalize(assessment.module)
                    issue(retry, "assessmentRetry", "Starting the approved retry.")
                    return
                }
                if (retryStartedAt?.let { now - it < 15_000 } == true) {
                    detail = "Waiting for the approved retry to open."
                    return
                }
                retryStartedAt = null
                authorizedRetryToken = null
                val review = observedQuestions[path]?.values.orEmpty().distinctBy {
                    CourseAnswerBank.normalize(it.text) to
                        it.options.map { option -> CourseAnswerBank.optionText(option.text) }.sorted()
                }
                    .mapIndexed { index, question ->
                        AssessmentReviewQuestion(
                            index.toString(),
                            question.text,
                            question.options.map { it.text },
                            question.options.singleOrNull {
                                it.selected
                            }?.text,
                            persistedAnswerBank?.entry(assessment.module, question)?.answer,
                        )
                    }
                failure = AssessmentFailureRequest(
                    failureToken,
                    assessment.module,
                    elements.any { it.id == assessment.retry && it.label.trim().equals("Re-attempt", true) },
                    review,
                )
                detail = "Assessment failed. Review it; no automatic retry."
                return
            }
            retryStartedAt = null
            if (answerThisPage && !isQuiz && assessmentMode == AssessmentMode.Manual && assessment.result == null) {
                val unknown = assessment.questions.firstOrNull { answerBank.lookup(assessment.module, it) == null }
                if (unknown != null) {
                    attention =
                        "$path:${CourseAnswerBank.normalize(unknown.text)}:" +
                        unknown.options.map { CourseAnswerBank.optionText(it.text) }.sorted().joinToString("|")
                    unknownQuestion = attention!! to unknown.text
                    val selected = unknown.options.singleOrNull { it.selected && it.visible && it.enabled }
                    if (selected != null &&
                        unknown.options.map { CourseAnswerBank.optionText(it.text) }.distinct().size ==
                        unknown.options.size
                    ) {
                        answeredOutsideBank(assessment.module, unknown.text)
                        manualAnswer =
                            ManualAnswerRequest(
                                "$attention:${CourseAnswerBank.optionText(selected.text)}",
                                assessment.module,
                                unknown.text,
                                unknown.options.map {
                                    it.text
                                },
                                selected.text,
                                persistedAnswerBank?.entry(assessment.module, unknown)?.answer,
                            )
                    }
                }
                detail = if (unknown != null) {
                    "No saved answer. Answer it in Chrome."
                } else {
                    "Manual mode: do the assessment in Chrome."
                }
                return
            }
            val hasQuizStartControl = isQuiz && elements.any {
                it.label.trim().matches(Regex("(?:(?:Start|Take|Begin)\\s+)?Quiz", RegexOption.IGNORE_CASE))
            }
            if (answerThisPage && (assessment.start != null || hasQuizStartControl)) {
                if (path in explicitlyStartedAssessments || path in submittedAssessments) {
                    detail = "Already started in this run. No new attempt."
                    return
                }
                val module = assessment.module.takeIf { it.isNotBlank() } ?: currentModule.orEmpty()
                val videosComplete =
                    isQuiz || path in videoFinishedCourses || CourseAnswerBank.normalize(module) in savedVideoTitles
                if (!videosComplete) {
                    detail = "${module.ifBlank { "This module" }} assessment locked until its videos are done."
                    return
                }
                // The latest answers first, before deciding whether this module has any.
                if (!isQuiz && !answersFresh(assessment.module)) return
                // Chapter practice quizzes can teach the answer bank from the site's feedback,
                // so they must be allowed to start even when this module has no saved entries.
                // Graded assessments still require their validated module bank.
                if (!isQuiz && assessmentMode != AssessmentMode.Manual &&
                    answerBank?.module(assessment.module) == null
                ) {
                    attention = "$path:module:${assessment.module}"
                    detail = "No saved answers for this module. Check $answerBankName."
                    return
                }
                if (!isQuiz && !requireApproval(CourseApprovalKind.StartAssessment, assessment.module, path)) return
                // The live connection first (owner decision, 2 December 2026): starting may start the site's own timer.
                if (!isQuiz && remoteActive && remoteBlocked != null) {
                    detail = "Waiting to start $module: $remoteBlocked."
                    return
                }
                val start = elements.firstOrNull {
                    val label = it.label.trim()
                    val matches = if (isQuiz) {
                        label.matches(Regex("(?:(?:Start|Take|Begin)\\s+)?Quiz", RegexOption.IGNORE_CASE))
                    } else {
                        label.matches(Regex("(?:(?:Start|Take|Begin)\\s+)?Assessment", RegexOption.IGNORE_CASE))
                    }
                    matches && (assessment.start == null || it.id == assessment.start)
                }
                if (start != null) {
                    assessmentCourse = path
                    explicitlyStartedAssessments.add(path)
                    if (!isQuiz) outsideBank -= CourseAnswerBank.normalize(module)
                    issue(
                        start,
                        "assessmentStart",
                        if (isQuiz) "Starting the chapter quiz." else "Starting the module assessment.",
                    )
                } else {
                    detail =
                        if (isQuiz) "Waiting for the Start Quiz button." else "Waiting for the Start Assessment button."
                }
                return
            }
            if (!answerThisPage) {
                detail = if (isQuiz) {
                    "Quizzes are off. Turn on Answer chapter quizzes."
                } else {
                    "Assessments are off. Turn on Handle module assessments."
                }
                return
            }
            // An existing attempt can outlive the app session. Resume its questions without
            // sending another start/retry or claiming the module videos are complete.
            if (assessment.questions.isNotEmpty() && assessment.result == null && assessmentCourse != path) {
                assessmentCourse = path
                explicitlyStartedAssessments.add(path)
            }
            if (assessment.result == "passed") assessmentCourse = path
            if (assessment.result != "passed" &&
                (
                    (
                        path !in videoFinishedCourses && path !in explicitlyStartedAssessments &&
                            path !in approvedRetryCourses
                        ) ||
                        assessmentCourse != path
                    )
            ) {
                detail = "Assessment paused. Start it from the module page."
                return
            }
            if (assessment.result == "passed") {
                val module = assessment.module.takeIf { it.isNotBlank() } ?: currentModule.orEmpty()
                val assessmentDuration = assessmentStartedAt.remove(path)?.let { (now - it).coerceAtLeast(0) } ?: 0
                assessmentDurations[CourseAnswerBank.normalize(module)] = assessmentDuration
                val target = certificateProfileName?.let { CourseCertificateTarget(it, module) }
                if (certificateTrackingActive && target == null) {
                    detail = "Assessment passed. Choose a profile to save the certificate."
                    return
                }
                if (certificateTrackingActive && recordedResultUrls.add(snapshot.path)) {
                    certificateStore.recordResultUrl(requireNotNull(target), "https://sagarmeinyog.com${snapshot.path}")
                }
                if (certificateTrackingActive && !certificateStore.hasCertificate(requireNotNull(target))) {
                    if (pendingCertificate == null) {
                        pendingCertificate = requireNotNull(target)
                        pendingCertificateAt = now
                        certificateAskedAt = null
                        certificateAsks = 0
                    }
                    if (autoDownloadCertificates) {
                        val certificate = elements.firstOrNull { it.id == assessment.certificate }
                        val askedAt = certificateAskedAt
                        if (askedAt != null && certificate?.label?.trim().equals("Download PDF", true)) {
                            val waited = now - askedAt
                            val busy = certificateStore.downloadInProgress(requireNotNull(target))
                            if (waited < CERTIFICATE_WAIT_MILLIS || (busy && waited < CERTIFICATE_BUSY_MILLIS)) {
                                detail =
                                    if (busy) {
                                        "Chrome is still downloading the $module certificate."
                                    } else {
                                        "Waiting for the $module certificate download."
                                    }
                                return
                            }
                            if (certificateAsks >= MAX_CERTIFICATE_ASKS) {
                                if (approval?.kind !=
                                    CourseApprovalKind.CertificateDownloaded
                                ) {
                                    requestManualCertificate(now)
                                }
                                return
                            }
                            // Nothing arrived (a blocked or failed download): asking again is safe, the site makes the PDF afresh.
                            certificate?.let { button ->
                                issue(
                                    button,
                                    "certificateDownload",
                                    "$module certificate missing. Downloading again (${certificateAsks + 1} of $MAX_CERTIFICATE_ASKS).",
                                    repeat = true,
                                )
                            }
                            return
                        }
                        if (certificate != null) {
                            issue(certificate, "certificateDownload", "Assessment passed. Downloading the certificate.")
                            return
                        }
                        // A missing or stalled certificate control falls back to the same safe
                        // manual confirmation used when automatic downloading is disabled.
                    }
                    if (approval?.kind != CourseApprovalKind.CertificateDownloaded) requestManualCertificate(now)
                    return
                }
                val certificateClose = elements.firstOrNull {
                    it.id == assessment.certificateClose &&
                        it.label.trim().equals("Close", true)
                }
                if (certificateClose != null) {
                    issue(certificateClose, "certificateClose", "Closing the certificate preview.")
                    return
                }
                pendingCertificate = null
                if (focusedAction == CourseModuleAction.Assessment && focusedHere) {
                    finishFocusedModule("$module assessment and certificate done.")
                    return
                }
                passedAssessments.add(path)
                if (completedCourses.add(path)) progressCheckpoint++
                openedCard?.let(completedCards::add)
                val back = elements.firstOrNull { it.href == "/dashboard" }
                    ?: elements.firstOrNull { it.href == path }
                    ?: elements.firstOrNull {
                        it.label.trim().lowercase() in
                            setOf("back to dashboard", "back to course", "back home")
                    }
                if (back !=
                    null
                ) {
                    issue(back, "assessmentReturn", "Assessment passed. Returning to the dashboard.")
                    blockedPath =
                        pageId
                } else {
                    detail = "Assessment passed. Waiting for the dashboard link."
                }
                return
            }
            if (path in submittedAssessments) {
                val confirm = elements.firstOrNull {
                    it.id == assessment.confirmSubmit &&
                        it.label.trim().equals("End Test", true)
                }
                if (confirm != null && confirmedSubmissions.add(path)) {
                    issue(confirm, "assessmentConfirmSubmit", "Confirming the submission.")
                } else {
                    detail = "Assessment submitted. Waiting for the result."
                }
                return
            }
            val bank = answerBank
            val saved = bank?.module(assessment.module)
            if (saved == null && assessment.questions.isEmpty()) {
                attention = "$path:module:${assessment.module}"
                detail = "No saved answers for this module. Check $answerBankName."
                return
            }
            if (assessment.questions.isEmpty()) {
                detail = "Waiting for the assessment questions."
                return
            }
            if (assessment.questions.map { it.id }.toSet().size != assessment.questions.size) {
                detail = "Paused: duplicate questions. Check the page in Chrome."
                return
            }
            val answers = assessment.questions.map { q -> q to bank.lookup(assessment.module, q) }
            val unknown = answers.firstOrNull { it.second == null }?.first
            if (unknown != null) {
                attention = "$path:${CourseAnswerBank.normalize(unknown.text)}:" +
                    unknown.options.map { CourseAnswerBank.normalize(it.text) }.sorted().joinToString("|")
                unknownQuestion = attention!! to unknown.text
                val selected = unknown.options.singleOrNull { it.selected && it.visible && it.enabled }
                if (selected != null &&
                    unknown.options.map {
                        CourseAnswerBank.optionText(it.text)
                    }.distinct().size == unknown.options.size
                ) {
                    answeredOutsideBank(assessment.module, unknown.text)
                    // Seen selected: it still counts if the person clicks Next themselves before the prompt is settled.
                    confirmedAnswers.getOrPut(path) { mutableMapOf() }[unknown.id] =
                        CourseAnswerBank.normalize(unknown.text)
                    manualAnswer =
                        ManualAnswerRequest(
                            "$attention:${CourseAnswerBank.optionText(selected.text)}",
                            assessment.module,
                            unknown.text,
                            unknown.options.map {
                                it.text
                            },
                            selected.text,
                            persistedAnswerBank?.entry(assessment.module, unknown)?.answer,
                        )
                }
                if (remoteActive && !isQuiz && unknown.answerableRemotely()) {
                    remoteQuestion =
                        liveQuestion(path, assessment, unknown).let {
                            it.copy(
                                number =
                                confirmedAnswers[path].orEmpty().size + 1,
                            )
                        }
                    detail = "Asked your phone. You can also answer in Chrome."
                    return
                }
                detail = "No saved answer. Answer it in Chrome."
                return
            }
            remoteQuestion = null
            val confirmed = confirmedAnswers.getOrPut(path) { mutableMapOf() }
            answers.forEach { (q, answer) ->
                if (answer!!.selected) {
                    confirmed[q.id] = CourseAnswerBank.normalize(q.text)
                } else {
                    confirmed.remove(q.id)
                }
            }
            val unanswered = answers.firstOrNull { !it.second!!.selected }
            if (unanswered != null) {
                val option = unanswered.second!!
                automaticAnswerKeys +=
                    "${CourseAnswerBank.normalize(
                        assessment.module,
                    )}:${CourseAnswerBank.normalize(unanswered.first.text)}"
                issue(
                    CourseElement(option.id, tag = "radio", label = option.text),
                    "assessmentAnswer",
                    "Selecting the saved answer.",
                )
                return
            }
            val next = elements.firstOrNull {
                it.id == assessment.next &&
                    it.label.trim().lowercase() in setOf("next", "next question")
            }
            val expectedCount = assessment.totalQuestions ?: saved?.size ?: 0
            if (next != null &&
                confirmed.size < expectedCount
            ) {
                issue(next, "assessmentNext", "Opening the next question.")
                return
            }
            val submit = elements.firstOrNull {
                it.id == assessment.submit &&
                    it.label.trim().lowercase() in
                    setOf("submit", "submit assessment", "submit quiz", "submit answers", "end test")
            }
            // A full known bank must be covered, with every displayed answer observed selected.
            // Never submit based on click acknowledgements or a guessed last-page button. Review
            // mode deliberately hands a resumed, already-selected final page back to the user:
            // choices made before the app connected cannot be verified automatically, but the
            // user can inspect them before explicitly approving any submission.
            val allQuestionsConfirmed = confirmed.size == expectedCount &&
                (
                    assessment.totalQuestions != null ||
                        saved.orEmpty().all { CourseAnswerBank.normalize(it.question) in confirmed.values }
                    )
            val readyForReview =
                assessmentMode == AssessmentMode.Review && submit != null && answers.all { it.second!!.selected }
            if (!allQuestionsConfirmed && !readyForReview) {
                detail = "Paused: not all answers are confirmed."
                return
            }
            if (submit != null) {
                if (!isQuiz &&
                    !requireApproval(
                        CourseApprovalKind.SubmitAssessment,
                        assessment.module,
                        confirmed.entries.sortedBy {
                            it.key
                        }.joinToString() + assessment.questions.toString(),
                        allQuestionsConfirmed,
                    )
                ) {
                    return
                }
                submittedAssessments.add(path)
                approvedSubmission = null
                issue(submit, "assessmentSubmit", "Submitting the assessment.")
            } else {
                detail = "All answers selected. Waiting for the Submit button."
            }
            return
        }
        if (view == CourseView.Lesson) {
            val completionScreen = snapshot.top && snapshot.elements.any {
                it.visible && it.tag in setOf("h1", "h2", "h3", "h4") &&
                    it.label.trim().equals("Video Completed!", true)
            }
            val quizKey = "${coursePath ?: path}:${lessonPage ?: reportedPath}"
            val offeredQuiz = if (answerQuizzes && completionScreen &&
                quizKey !in completedQuizzes
            ) {
                snapshot.elements.firstOrNull {
                    it.visible && it.enabled &&
                        it.label.trim().matches(Regex("(?:(?:Start|Take|Begin)\\s+)?Quiz", RegexOption.IGNORE_CASE))
                }
            } else {
                null
            }
            if (lessonPage != null && lessonPage in completedLessonPages && snapshot.top && offeredQuiz == null) {
                val back = elements.firstOrNull { it.href == coursePath && it.tag == "a" }
                    ?: elements.firstOrNull { it.label.equals("Back to Course", true) }
                if (back != null) {
                    issue(back, message = "Video already done. Checking the rest.")
                    blockedPath = pageId
                    return
                }
            }
            // The live site unmounts the media element immediately when playback ends.
            // Only the explicit completion heading is evidence; a missing player is not.
            videos.keys.removeAll { it.startsWith("${snapshot.document}:") }
            snapshot.elements.filter { it.tag == "video" && !it.decorative }.forEach {
                videos["${snapshot.document}:${it.id}"] =
                    it
            }
            val video = elements.firstOrNull { it.tag == "video" && !it.decorative && !it.ended }
            if (video != null) {
                if (!video.paused) {
                    val key = "${snapshot.document}:${video.id}"
                    if (key !in videoStartedAt) videoStartedAt[key] = now
                    // A player can say "playing" while its time stands still (a stalled stream or
                    // decoder). Pause and play it once a minute until it moves; the stall recovery
                    // reloads the page if that doesn't help.
                    val position = video.mediaPosition
                    val motion = videoMotion[key]
                    if (position != null &&
                        (motion == null || position - motion.first > 0.25 || position < motion.first)
                    ) {
                        videoMotion[key] = position to now
                    } else if (position != null && now - motion!!.second >= FROZEN_VIDEO_MILLIS) {
                        val lastPlayAt = lastVideoPlayAt[key]
                        if (lastPlayAt == null || now - lastPlayAt >= FROZEN_VIDEO_RETRY_MILLIS) {
                            lastVideoPlayAt[key] = now
                            issue(video, "play", "Video stuck. Restarting playback.", repeat = true, restart = true)
                            return
                        }
                    }
                    detail = "Watching the video."
                    return
                }
                // Use the player's own start control first: it may initialize its media source.
                // Calling HTMLVideoElement.play() alone can fail before that initialization.
                val playButton = elements.firstOrNull { control ->
                    val label = control.label.trim().lowercase()
                    val resume = label in setOf("resume", "resume video")
                    control.tag in setOf("button", "a", "div", "span") &&
                        (label in setOf("play", "play video") || resume) &&
                        (resume || "$pageId:${snapshot.document}:${control.id}:click" !in attempted)
                }
                if (playButton != null) {
                    // Players may pause more than once. An explicit Resume control is safe to
                    // repeat; a generic Play control gets one initialization attempt then the
                    // media fallback below takes over.
                    val resume = playButton.label.trim().lowercase() in setOf("resume", "resume video")
                    issue(playButton, message = "Resuming the video.", repeat = resume)
                    return
                }
                // Playback is repeatable: an unfinished lesson can pause again after it starts.
                // Throttle retries independently of click delays, including refused play requests.
                val playKey = "${snapshot.document}:${video.id}"
                val lastPlayAt = lastVideoPlayAt[playKey]
                if (lastPlayAt != null && now - lastPlayAt < 5_000) {
                    detail = "Video paused. Retrying soon. Press play if it stays."
                    return
                }
                lastVideoPlayAt[playKey] = now
                issue(video, "play", "Resuming the video.", repeat = true)
                return
            }
            if (videos.isEmpty() && !completionScreen) {
                val play = elements.firstOrNull { it.label.lowercase() in setOf("play", "play video") }
                if (play != null) {
                    issue(play, message = "Opening the video player.")
                } else {
                    detail = "Waiting for the video. Press play if needed."
                }
                return
            }
            if (!completionScreen &&
                videos.values.any { !it.ended }
            ) {
                detail = "Waiting for the video to end. Press play if paused."
                return
            }
            lastLesson?.let(completedLessons::add)
            val completedPage =
                lessonPage
                    ?: reportedPath.takeIf { Regex("/dashboard/courses/[A-Za-z0-9_-]+/[A-Za-z0-9_-]+").matches(it) }
            completedPage?.let {
                completedLessonPages.add(it)
                val module = coursePath?.let(moduleTitles::get) ?: currentModule ?: coursePath.orEmpty()
                val videoKey = videos.keys.firstOrNull { key -> key.startsWith("${snapshot.document}:") }
                val duration =
                    videoKey?.let { key ->
                        videoStartedAt.remove(key)?.let { started -> (now - started).coerceAtLeast(0) }
                    }
                        ?: 0
                completedVideoMillis[CourseAnswerBank.normalize(module)] =
                    (completedVideoMillis[CourseAnswerBank.normalize(module)] ?: 0) + duration
                pendingCompletions["watched:$it"] =
                    CourseCompletion("watched:$it", module, "lesson", "Video completed", it, duration)
            }
            coursePath?.let(newlyWatchedCourses::add)
            val courseReturn = elements.firstOrNull { it.label.equals("Back to Course", true) }
                ?: elements.firstOrNull { it.tag == "a" && it.href == coursePath }
            if (returnToCourseAfterLesson && courseReturn != null && snapshot.top && offeredQuiz == null) {
                returnToCourseAfterLesson = false
                issue(courseReturn, message = "Video done. Checking the module.")
                blockedPath = pageId
                return
            }
            // On the live site, chapter quizzes are offered immediately on the video-completion
            // screen. Handle Start Quiz before Next or Back to Course, otherwise the normal lesson
            // navigation skips the quiz entirely.
            if (offeredQuiz != null) {
                pendingQuizKey = quizKey
                issue(offeredQuiz, "quizOpen", "Video done. Opening the chapter quiz.")
                return
            }
            val next = elements.firstOrNull { it.tag in setOf("button", "a") && it.label.trim().equals("Next", true) }
            if (next != null && snapshot.top) {
                issue(next, message = "Video done. Opening the next one.")
                blockedPath = pageId
                lastLesson = null
                return
            }
            val back = elements.firstOrNull { it.label.equals("Back to Course", true) }
                ?: elements.firstOrNull { it.tag == "a" && it.href == coursePath }
            if (back != null && snapshot.top) {
                issue(back, message = "Video done. Returning to the course.")
                blockedPath = pageId
            } else {
                detail = "Video done. Waiting for Back to Course."
            }
            return
        }
        if (!snapshot.top) return
        if (view == CourseView.Course) {
            if (focusedAction == CourseModuleAction.Quizzes && focusedHere && answerQuizzes) {
                val quiz = elements.firstOrNull {
                    it.label.trim().matches(Regex("(?:(?:Start|Take|Begin)\\s+)?Quiz", RegexOption.IGNORE_CASE))
                }
                if (quiz != null) {
                    pendingQuizKey = "$path:focused"
                    issue(quiz, "quizOpen", "Opening the $currentModule quiz.")
                    return
                }
            }
            if (focusedAction == CourseModuleAction.Assessment && focusedHere) {
                val assessment = elements.firstOrNull { it.label.trim().equals("Assessment", true) }
                if (assessment == null) {
                    detail = "Waiting for the $currentModule Assessment button."
                    return
                }
                val module = currentModule ?: "this module"
                if (!requireApproval(CourseApprovalKind.StartAssessment, module, path)) return
                assessmentCourse = path
                issue(assessment, "assessmentOpen", "Opening the $module assessment.")
                return
            }
            recordModuleCounts(snapshot, path)
            // Completed rows change their button to Rewatch video on the live site. Keep them in
            // the row order so completing Part 3 cannot make Part 4 inherit Part 3's fallback key.
            if (path !in videoFinishedCourses) {
                val allLessons = snapshot.elements.filter {
                    it.label.equals("Watch video", true) ||
                        it.label.equals("Rewatch video", true) ||
                        it.label.equals("Resume video", true)
                }
                val lessons = elements.filter {
                    it.label.equals("Watch video", true) ||
                        it.label.equals("Resume video", true)
                }
                val expandedChapter = elements.firstOrNull { it.expanded == true && isChapter(it) }
                fun chapterKey(element: CourseElement) = "$path:" + element.label.lowercase()
                    .replace(
                        Regex("not started|in progress|not completed|incomplete|completed|\\d+\\s*/\\s*\\d+|·"),
                        "",
                    )
                    .replace(Regex("\\s+"), " ").trim()
                val chapter = expandedChapter?.let(::chapterKey)
                fun key(element: CourseElement) = lessonKey(chapter ?: path, element, allLessons.indexOf(element))
                fun finished(element: CourseElement) = element.label.equals(
                    "Rewatch video",
                    true,
                ) || done(element.context) || key(element) in completedLessons ||
                    element.href in completedLessonPages
                if (chapter != null) {
                    allLessons.filter { it.visible }.forEach { element ->
                        chapterLessons.getOrPut(chapter) { mutableSetOf() }.add(key(element))
                        if (finished(element)) completedLessons.add(key(element))
                    }
                }
                chapterLessons.forEach { (id, knownLessons) ->
                    if (knownLessons.isNotEmpty() &&
                        completedLessons.containsAll(knownLessons)
                    ) {
                        completedChapters.add(id)
                    }
                }
                if (answerQuizzes && chapter != null && chapter in completedChapters &&
                    "$path:$chapter" !in completedQuizzes
                ) {
                    val quiz = elements.firstOrNull {
                        it.label.trim().matches(Regex("(?:(?:Start|Take|Begin)\\s+)?Quiz", RegexOption.IGNORE_CASE))
                    }
                    if (quiz != null) {
                        pendingQuizKey = "$path:$chapter"
                        issue(quiz, "quizOpen", "Chapter videos finished. Opening the quiz.")
                        return
                    }
                }
                val next = lessons.firstOrNull { !finished(it) }
                if (next != null) {
                    videoFinishedCourses.remove(path)
                    approval = null
                    returnToCourseAfterLesson =
                        allLessons.any(::finished) && allLessons.filter { it.id != next.id }.all(::finished) &&
                        elements.filter { it.expanded != null && isChapter(it) && it.id != expandedChapter?.id }.all {
                            done(it.label) ||
                                chapterKey(it) in completedChapters
                        }
                    lastLesson = key(next)
                    issue(next, message = "Opening lesson ${allLessons.indexOf(next) + 1}.")
                    blockedPath = pageId
                    return
                }
                val nextChapter = elements.firstOrNull {
                    it.expanded == false && isChapter(it) &&
                        chapterKey(it) !in completedChapters &&
                        !done(it.label) &&
                        !forbidden(it.label) &&
                        "$pageId:${snapshot.document}:${it.id}:click" !in attempted
                }
                if (nextChapter != null) {
                    issue(nextChapter, message = "Opening the next chapter.")
                    return
                }
                val chapters = elements.filter { it.expanded != null && isChapter(it) }
                if (chapters.any { !done(it.label) && chapterKey(it) !in completedChapters }) {
                    detail = "Waiting for the remaining chapters."
                    return
                }
                if (allLessons.isEmpty() &&
                    chapters.isEmpty()
                ) {
                    detail = "Waiting for lessons. Open a chapter if needed."
                    return
                }
                if (allLessons.any { !finished(it) }) {
                    detail = "Waiting for the next lesson to be available."
                    return
                }
                if (!settled(snapshot, now)) return
                videoFinishedCourses.add(path)
                val title = moduleTitles[path] ?: currentModule ?: path
                pendingCompletions["module-videos:$path"] = CourseCompletion(
                    "module-videos:$path",
                    title,
                    "module-videos",
                    "All module videos",
                    path,
                    videoDuration(title),
                )
            }
            val moduleTitle = moduleTitles[path] ?: currentModule
            if (focusedAction == CourseModuleAction.Videos && focusedHere) {
                finishFocusedModule("$moduleTitle videos done.")
                return
            }
            if (moduleTitle != null &&
                CourseAnswerBank.normalize(moduleTitle) in savedPassedTitles
            ) {
                passedAssessments.add(path)
            }
            if (answerQuizzes) {
                val quiz = elements.firstOrNull {
                    it.label.trim().matches(Regex("(?:(?:Start|Take|Begin)\\s+)?Quiz", RegexOption.IGNORE_CASE)) &&
                        it.label.trim().isNotEmpty() && path !in completedQuizzes
                }
                if (quiz != null) {
                    issue(quiz, "quizOpen", "Videos done. Opening the chapter quiz.")
                    return
                }
            }
            if (answerAssessments && (learningOrder == LearningOrder.AssessmentAfterModule || assessmentPass) &&
                path !in passedAssessments
            ) {
                if (assessmentMode != AssessmentMode.Manual &&
                    answerBank == null
                ) {
                    detail = "Videos done. Check $answerBankName before the assessment."
                    return
                }
                if (learningOrder == LearningOrder.AssessmentAfterModule && focusedModule == null &&
                    assessmentTurnBusy()
                ) {
                    // Another browser is answering: this assessment waits, the next module's videos don't.
                    deferredAssessments[path] = openedCard
                    completedCourses.add(path)
                    openedCard?.let(completedCards::add)
                    detail =
                        "Videos done. Another browser is in its assessment, so this one waits; carrying on with the next module."
                    return
                }
                val assessment = elements.firstOrNull { it.label.trim().equals("Assessment", true) }
                if (assessment != null) {
                    val module = elements.firstOrNull { it.href == path }?.label?.takeIf { it.isNotBlank() } ?: path
                    if (!requireApproval(CourseApprovalKind.StartAssessment, module, path)) return
                    assessmentCourse = path
                    issue(assessment, "assessmentOpen", "Videos done. Opening the assessment.")
                } else {
                    detail = "Videos done. Waiting for the Assessment button."
                }
                return
            }
            if (completedCourses.add(path) && newlyWatchedCourses.remove(path)) progressCheckpoint++
            openedCard?.let(completedCards::add)
            val back =
                elements.firstOrNull { it.href in setOf("/dashboard", "/dashboard/courses") && !forbidden(it.label) }
                    ?: elements.firstOrNull {
                        it.label.lowercase() in
                            setOf("back to dashboard", "dashboard", "back to courses", "all courses")
                    }
            if (back !=
                null
            ) {
                issue(back, message = "Videos done. Returning to the dashboard.")
                blockedPath = pageId
            } else {
                val missingSmyModules = if (isSmyCatalogueActive) missingSmyVideoModules() else emptyList()
                if (missingSmyModules.isNotEmpty()) {
                    // Some SMY course pages omit a dashboard link from the accessible inventory.
                    // Return to the same site's dashboard instead of ending the routine after the
                    // first page of modules; the dashboard can then expose the remaining modules.
                    action = CourseAction(++sequence, snapshot.document, "", "courseDashboard")
                    pendingAt = now
                    detail = "Videos done. Back to the course list for: ${missingSmyModules.joinToString()}."
                    blockedPath = pageId
                } else if (hasDeferredAssessments) {
                    detail = "Only assessments are left. Waiting for the assessment turn."
                } else {
                    completed = true
                    detail = "Videos done. Quizzes and assessments are yours."
                }
            }
            return
        }
        // This only retries loading the dashboard, never a failed assessment attempt.
        if (rewindDashboard) {
            val previous = elements.firstOrNull {
                it.tag in setOf("button", "a") &&
                    it.label.trim().lowercase() in setOf("first", "previous", "previous page")
            }
            if (previous != null) {
                issue(previous, message = "Back to the first page for unfinished assessments.", repeat = true)
                blockedPath = pageId
                return
            }
            rewindDashboard = false
        }
        val loadRetry = elements.firstOrNull { it.tag == "button" && it.label.trim().equals("Try again", true) }
        if (loadRetry != null) {
            issue(loadRetry, repeat = true, message = "Course list unavailable. Retrying.")
            nextActionAt = now + maxOf(10_000L, waitAfterClickMillis.coerceIn(0, 86_400_000))
            return
        }
        val allCards = elements.filter { !forbidden(it.label) && isSingleCourse(it) }
        val finishedTitles = completedCourses.mapNotNull(moduleTitles::get).map(CourseAnswerBank::normalize).toSet()
        fun cachedFinished(card: CourseElement): Boolean {
            val title = card.courseTitle?.let(CourseAnswerBank::normalize)
            val hasCoursePath = card.href?.let { Regex("/dashboard/courses/[A-Za-z0-9_-]+").matches(it) } == true
            val videosDone = if (hasCoursePath) {
                card.href in videoFinishedCourses
            } else {
                title in savedVideoTitles &&
                    allCards.filter {
                        it.courseTitle?.let(CourseAnswerBank::normalize) == title
                    }.map { it.context }.distinct().size ==
                    1
            }
            val assessmentDone = card.href in passedAssessments || title in savedPassedTitles
            return videosDone &&
                (
                    !answerAssessments || (learningOrder == LearningOrder.VideosFirst && !assessmentPass) ||
                        assessmentDone
                    )
        }
        // A course card can contain aggregate/page-wide text such as "Completed" even while its
        // own last lesson is still unfinished. For cards with a real course href, trust the
        // per-course completion records instead of filtering on that noisy context string. This
        // prevents the final module from being skipped in Videos First mode.
        val cards = allCards.filter {
            !cachedFinished(it) &&
                (it.href != null || !done(it.context) || assessmentPass) && it.context !in completedCards &&
                (it.courseTitle == null || CourseAnswerBank.normalize(it.courseTitle) !in finishedTitles) &&
                (
                    !assessmentPass ||
                        it.courseTitle?.let { title -> CourseAnswerBank.normalize(title) !in savedPassedTitles } !=
                        false
                    ) &&
                (focusedModule == null || it.courseTitle?.let(CourseAnswerBank::normalize) == focusedModule)
        }
        val next = cards.groupBy { it.context }.values.firstNotNullOfOrNull { controls ->
            controls.firstOrNull {
                it.href?.let { href ->
                    href !in completedCourses &&
                        Regex("/dashboard/courses/[A-Za-z0-9_-]+").matches(href)
                } ==
                    true
            }
                ?: controls.lastOrNull { it.svg && it.label.isBlank() }
        }
        if (next != null) {
            openedCard = next.context
            forgetDashboardPages()
            currentModule = next.courseTitle?.takeIf { it.isNotBlank() }
            next.href?.let { href -> currentModule?.let { moduleTitles[href] = it } }
            // A course card can take a while to mount its SPA navigation handler, especially on
            // Linux. Repeating this safe, non-destructive dashboard click is preferable to
            // permanently asking the user to reload a page that is already open and readable.
            issue(next, message = "Opening the next unfinished course.", repeat = true)
        } else if (allCards.isNotEmpty() && cards.isEmpty() && settled(snapshot, now)) {
            val nextPage = elements.firstOrNull {
                it.label.trim().equals("Next", true) && it.tag in setOf("button", "a")
            }
            if (nextPage != null && finishedDashboardPages.add(pageId)) {
                issue(nextPage, message = "Page done. Opening the next page of modules.", repeat = true)
                blockedPath = pageId
            } else {
                val missingSmyModules = if (isSmyCatalogueActive) missingSmyVideoModules() else emptyList()
                val assessing =
                    answerAssessments && (assessmentPass || learningOrder == LearningOrder.AssessmentAfterModule)
                val missingAssessments = if (isSmyCatalogueActive && assessing &&
                    focusedModule == null
                ) {
                    missingSmyAssessments()
                } else {
                    emptyList()
                }
                // Something is still open, so it must be on another page or not loaded yet: look through them all again.
                if ((missingSmyModules.isNotEmpty() || missingAssessments.isNotEmpty()) &&
                    dashboardRewalks < MAX_DASHBOARD_REWALKS && now - lastRewalkAt >= DASHBOARD_REWALK_MILLIS
                ) {
                    dashboardRewalks++
                    lastRewalkAt = now
                    finishedDashboardPages.clear()
                    rewindDashboard = true
                    completionCandidate = null
                    detail =
                        "Searching the dashboard again for: ${(missingSmyModules + missingAssessments).distinct().joinToString()}."
                    return
                }
                if (missingSmyModules.isNotEmpty()) {
                    // Do not stop at nine modules just because the site has not yet rendered its
                    // final course card. A later snapshot can still expose it and resume normally.
                    detail =
                        "Waiting for video module${if (missingSmyModules.size == 1) "" else "s"}: ${missingSmyModules.joinToString()}."
                    return
                }
                if (missingAssessments.isNotEmpty()) {
                    // Never claim the assessments are done while one isn't.
                    detail =
                        "Waiting for assessment${if (missingAssessments.size == 1) "" else "s"}: ${missingAssessments.joinToString()}."
                    return
                }
                if (learningOrder == LearningOrder.VideosFirst && answerAssessments && !assessmentPass &&
                    videoFinishedCourses.any { it !in passedAssessments }
                ) {
                    waitingForAssessmentPass = true
                    if (waitForTurn("the assessments")) return
                    // Automatic mode begins the round by itself (owner request, 4 December 2026).
                    if (assessmentMode == AssessmentMode.Automatic) {
                        beginAssessmentPass()
                        return
                    }
                    approval =
                        CourseApprovalRequest(
                            "$session:assessment-pass",
                            CourseApprovalKind.StartAssessmentPass,
                            "Unfinished module assessments",
                        )
                    detail = if (isSmyCatalogueActive) {
                        "All 10 module videos done. Confirm to start the assessments."
                    } else {
                        "All videos done. Confirm to start the assessments."
                    }
                    return
                }
                if (hasDeferredAssessments) {
                    // Never finished while an assessment only waits for its turn.
                    detail = "Only assessments are left. Waiting for the assessment turn."
                    return
                }
                completed = true
                detail =
                    if (learningOrder == LearningOrder.VideosFirst &&
                        !assessmentPass
                    ) {
                        "All videos done. Assessments are off for this run."
                    } else if (answerAssessments) {
                        "All modules and assessments done."
                    } else {
                        "All videos done. Quizzes and assessments are yours."
                    }
                checkAllCertificates()
            }
        } else {
            detail = if (elements.any { it.label.trim().equals("Try again", true) }) {
                "Course list didn't load. Use Try again in Chrome."
            } else {
                "Waiting for the course list."
            }
        }
    }

    /**
     * The module's real counts as its page shows them (owner decision, 2 December 2026): every video row (Watch,
     * Resume or Rewatch video, whether its chapter is open or not), the ones already finished on the site, and the
     * chapter quizzes it offers. Counts only grow, so a page showing one chapter never lowers what another showed. A
     * change is saved as a `module-counts` progress record, which goes to AMC with the module's progress.
     */
    private fun recordModuleCounts(snapshot: CourseSnapshot, path: String) {
        val title = moduleTitles[path] ?: currentModule ?: return
        val rows = snapshot.elements.filter {
            it.label.equals("Watch video", true) || it.label.equals("Rewatch video", true) ||
                it.label.equals("Resume video", true)
        }
        if (rows.isEmpty()) return
        val finished = rows.count {
            it.label.equals("Rewatch video", true) || done(it.context) ||
                it.href in completedLessonPages
        }
        // Only the open chapter is listed, so the videos finished on the site are gathered over the chapters.
        val seen = finishedVideoPages.getOrPut(path) { mutableSetOf() }
        rows.filter { it.label.equals("Rewatch video", true) || done(it.context) || it.href in completedLessonPages }
            .mapNotNull { it.href }.filterTo(seen) { LESSON_PAGE.matches(it) }
        val quizzes = snapshot.elements.count { it.label.trim().matches(QUIZ_CONTROL) }
        val previous = moduleCounts[path] ?: ModuleCounts(0, 0, 0)
        val counts =
            ModuleCounts(
                maxOf(previous.videosTotal, rows.size, seen.size),
                maxOf(previous.videosCompleted, finished, seen.size),
                maxOf(previous.quizzesTotal, quizzes),
            )
        if (counts == previous) return
        moduleCounts[path] = counts
        pendingCompletions["module-counts:$path"] = CourseCompletion(
            "module-counts:$path",
            title,
            "module-counts",
            "Module counts",
            "$path\nvideosTotal=${counts.videosTotal}\nvideosCompleted=${counts.videosCompleted.coerceAtMost(
                counts.videosTotal,
            )}\nquizzesTotal=${counts.quizzesTotal}",
        )
    }

    /**
     * The end of an SMY run with automatic certificates (owner decision, 2 December 2026): once all ten module
     * assessments are passed, confirm that the profile's folder holds all ten certificates, and record the check so
     * the progress (each module's certificate saved) goes to AMC at once. Missing ones are named for the user.
     */
    private fun checkAllCertificates() {
        if (!isSmyCatalogueActive || !autoDownloadCertificates || !certificateTrackingActive) return
        if (!SAGAR_MEIN_YOG_MODULES.all { it in passedSmyModules }) return
        val missing = SAGAR_MEIN_YOG_MODULES.filterNot(::hasCertificate)
        val present = SAGAR_MEIN_YOG_MODULES.size - missing.size
        pendingCompletions["certificates-check"] = CourseCompletion(
            "certificates-check",
            "Sagar Mein Yog",
            "certificates-check",
            if (missing.isEmpty()) "All certificates saved" else "Certificates missing",
            "present=$present\nmissing=${missing.joinToString(",")}",
        )
        detail = if (missing.isEmpty()) {
            "All 10 assessments passed and certificates saved."
        } else {
            "$present of 10 certificates saved. Missing: ${missing.joinToString()}."
        }
    }

    private var passedSmyModules: Set<String> = emptySet()

    private data class ModuleCounts(val videosTotal: Int, val videosCompleted: Int, val quizzesTotal: Int)

    private val moduleCounts = mutableMapOf<String, ModuleCounts>()
    private val finishedVideoPages = mutableMapOf<String, MutableSet<String>>()

    private fun done(text: String) = text.contains("completed", true) &&
        !Regex("not started|in progress|not completed|incomplete", RegexOption.IGNORE_CASE).containsMatchIn(text)
    private fun isChapter(element: CourseElement) =
        Regex("\\bmaterial\\s*s?\\b|\\bchapter\\b", RegexOption.IGNORE_CASE).containsMatchIn(element.label)

    // The live page's header controls inherit text from the whole dashboard. Prefer the card's
    // own duration/pass metadata, but retain a title-backed fallback for layouts where the open
    // button is wrapped separately and its context contains only the button label.
    private fun isSingleCourse(element: CourseElement): Boolean {
        val text = element.context
        val hasCardMetadata = text.contains("duration", true) &&
            Regex("min\\.?\\s*pass", RegexOption.IGNORE_CASE).findAll(text).count() == 1 &&
            Regex("course\\s+id", RegexOption.IGNORE_CASE).findAll(text).count() <= 1
        if (hasCardMetadata) return true
        val title = element.courseTitle?.trim().orEmpty()
        // The final SMY card can be rendered as a bare course link before the surrounding card
        // metadata arrives. Its known title and real course URL are sufficient to open it.
        if (isSmyRoutine && CourseAnswerBank.normalize(title) in smyModuleKeys &&
            element.tag in setOf("a", "button") &&
            element.href?.let { Regex("/dashboard/courses/[A-Za-z0-9_-]+").matches(it) } == true
        ) {
            return true
        }
        return title.isNotEmpty() && element.tag in setOf("a", "button") &&
            (
                text.contains("course id", true) || text.contains("duration", true) ||
                    text.contains(title, true) || element.svg
                )
    }
    private fun settled(snapshot: CourseSnapshot, now: Long): Boolean {
        val candidate =
            snapshot.path + snapshot.elements.joinToString { "${it.id}:${it.context}:${it.enabled}:${it.visible}" }
        if (completionCandidate != candidate) {
            completionCandidate = candidate
            completionSince = now
        }
        if (now - completionSince < 2000) {
            detail = "Checking all videos are done."
            return false
        }
        return true
    }
    private fun lessonKey(path: String, element: CourseElement, index: Int) = "$path:" + (
        element.href ?: element.context.lowercase()
            .replace(
                Regex(
                    "not started|in progress|not completed|incomplete|completed|rewatch video|watch video|resume video",
                ),
                "",
            )
            .replace(Regex("\\s+"), " ").trim() + ":row:$index"
        )
    private fun forbidden(text: String) =
        Regex("quiz|assessment|exam|submit|delete|purchase", RegexOption.IGNORE_CASE).containsMatchIn(text)
}

/** The site's "Emotional Wellness NOT CLEARED" is read as the module "Emotional Wellness NOT". */
internal fun failedModuleTitle(title: String): String = title.trim().removeSuffix(" NOT").trim()

/** How long a certificate may take to arrive, longer while Chrome is still writing it, before it is asked for again. */
internal const val CERTIFICATE_WAIT_MILLIS = 45_000L
internal const val CERTIFICATE_BUSY_MILLIS = 5 * 60_000L
internal const val MAX_CERTIFICATE_ASKS = 3

private val LESSON_PAGE = Regex("/dashboard/courses/[A-Za-z0-9_-]+/[A-Za-z0-9_-]+")

/** Walks through the dashboard's pages for a module that isn't done but isn't shown, per module opened. */
internal const val MAX_DASHBOARD_REWALKS = 3
internal const val DASHBOARD_REWALK_MILLIS = 10_000L

/** How long a "playing" video's time may stand still before it is paused and played again. */
internal const val FROZEN_VIDEO_MILLIS = 20_000L

/** At most one pause-and-play per stuck video in this time. */
internal const val FROZEN_VIDEO_RETRY_MILLIS = 60_000L

/** How long a sync with AMC counts as fresh for starting an assessment. */
internal const val FRESH_ANSWERS_MILLIS = 60_000L
