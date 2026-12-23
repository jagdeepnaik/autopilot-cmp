package com.amc.autopilot.di
import com.amc.activity.data.PreferencesRunHistoryStore
import com.amc.autopilot.automation.DesktopAutomation
import com.amc.autopilot.automation.createDesktopAutomation
import com.amc.autopilot.data.MemoryLiveLog
import com.amc.autopilot.localbridge.LocalBridge
import com.amc.autopilot.localbridge.createLocalBridge
import com.amc.autopilot.platform.BROWSER_EXTENSION_ORIGIN
import com.amc.autopilot.platform.BROWSER_LINK_PORT
import com.amc.autopilot.platform.browserExtensionStatus
import com.amc.autopilot.platform.createAppPreferencesStore
import com.amc.autopilot.platform.createAssessmentAlerts
import com.amc.autopilot.platform.createCourseAnswerBankStore
import com.amc.autopilot.platform.createCourseCertificateStore
import com.amc.autopilot.platform.createCourseProgressRepository
import com.amc.autopilot.platform.createDocumentStore
import com.amc.autopilot.platform.withAlertSound
import com.amc.common.time.AppClock
import com.amc.home.data.PreferencesRoutineRepository
import com.amc.home.domain.ClickController
import com.amc.home.domain.PageController
import com.amc.home.domain.RoutineRepository
import com.amc.home.domain.RunState
import com.amc.persistence.preferences.PreferencesStore
import com.amc.shared.history.RunHistoryStore
import com.amc.shared.live.LiveSource
import com.amc.shared.live.log
import com.amc.shared.preferences.AppPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlin.random.Random

/* Either independent preference may hold a single desktop display wake lease. */
/** How often answers sync with AMC while a browser routine runs. */
private const val RUNNING_SYNC_EVERY_MILLIS = 2 * 60_000L

/** How often an open app asks AMC whether a newer version is published. */
internal const val UPDATE_CHECK_EVERY_MILLIS = 30 * 60_000L

internal fun shouldKeepDisplayAwake(
    routineEnabled: Boolean,
    appEnabled: Boolean,
    routineActive: Boolean,
    pageHelperActive: Boolean,
): Boolean = appEnabled || (routineEnabled && (routineActive || pageHelperActive))

/**
 * Process-scoped services: created once, independent of any screen, so the hot keys and a running
 * routine keep working whichever tab is open. Desktop shuts these down when its window closes.
 */
internal class AppServices private constructor() {
    // Default, not Main: each click blocks its thread for a few milliseconds.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val preferences: PreferencesStore<AppPreferences> = createAppPreferencesStore()
    val automation: DesktopAutomation = withAlertSound(createDesktopAutomation())
    val routines: RoutineRepository = PreferencesRoutineRepository(createDocumentStore(ROUTINES_STORE), scope)
    val runHistory: RunHistoryStore = PreferencesRunHistoryStore(createDocumentStore(RUN_HISTORY_STORE))
    val displayWakeProblem = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
    val liveLog = MemoryLiveLog(AppClock::nowMillis)
    private val bridge: LocalBridge = createLocalBridge(BROWSER_LINK_PORT, BROWSER_EXTENSION_ORIGIN)

    // Tells the AMC sync when SMY progress was saved, so the summary goes to AMC (08_SMY_PROGRESS_API.md).
    private val courseProgress = com.amc.home.domain.amc.NotifyingCourseProgressRepository(
        createCourseProgressRepository(),
    )
    private val courseCertificates = createCourseCertificateStore()
    val answerBanks = createCourseAnswerBankStore()

    /** Always-on routine run logs (desktop), uploaded to AMC only while signed in. */
    private val runLogs = com.amc.autopilot.platform.createRunLogServices()
    val runLogFiles: com.amc.shared.diagnostics.RunLogFiles get() = runLogs.files
    /* Opt-in AMC Q&A sync and run-log upload; idle until the user signs in. Never pauses a routine. */

    /** AMC's public update check (no sign-in); asked at start-up and when Settings opens. */
    val updateCheck: com.amc.shared.update.UpdateCheck = com.amc.autopilot.platform.createUpdateCheck(scope).also {
        it.check()
    }
    val amcSync: com.amc.shared.amc.AmcSync =
        com.amc.autopilot.platform.createAmcSync(
            answerBanks,
            scope,
            runLogs,
            com.amc.home.domain.amc.SmyProgressSource(courseProgress, courseCertificates, courseProgress.smySaved),
        ) { line -> liveLog.log(LiveSource.App) { line } }

    /** SMY progress notifications on Android and iPhone; null on desktop. */
    val progressAlerts: com.amc.autopilot.notifications.SmyProgressAlerts? =
        com.amc.autopilot.platform.createProgressNotifier()?.let { notifier ->
            com.amc.autopilot.notifications.SmyProgressAlerts(
                amc = amcSync,
                smy = com.amc.monitor.smy.data.AmcSmyRepository(com.amc.monitor.data.SmyApi(amcSync.requests)),
                store = createDocumentStore(PROGRESS_ALERTS_STORE),
                notifier = notifier,
                scope = scope,
            ).also { it.start() }
        }

    /** Live assessments on the phone (09_LIVE_ASSESSMENT_API.md); both null where it isn't offered. */
    val liveMonitor: com.amc.monitor.live.domain.LiveMonitor?
    val liveAlerts: com.amc.autopilot.notifications.LiveAlerts?

    init {
        val notifier = com.amc.autopilot.platform.createLiveNotifier()
        liveMonitor = notifier?.let { com.amc.monitor.live.domain.LiveMonitor(amcSync, scope) }
        liveAlerts = if (notifier == null || liveMonitor == null) {
            null
        } else {
            com.amc.autopilot.notifications.LiveAlerts(
                amcSync,
                liveMonitor,
                notifier,
                createDocumentStore(LIVE_MONITOR_STORE),
                scope,
            ) { progressAlerts?.requestPermission() }.also { it.start() }
        }
    }

    private val dgsTimeOrigin = kotlin.time.TimeSource.Monotonic.markNow()

    /** Every browser profile with Page Helper, named "Browser N" until renamed (owner request, 4 December 2026). */
    val browserDirectory = com.amc.home.domain.BrowserDirectory(
        bridge.browsers, preferences.data.map { it.browserNames },
        { names -> preferences.save(preferences.data.first().copy(browserNames = names)) }, scope,
        preferences.data.map { it.browserStartDelays },
        { delays -> preferences.save(preferences.data.first().copy(browserStartDelays = delays)) },
        { id ->
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                com.amc.autopilot.platform.browserProfileName(id)
            }
        },
        preferences.data.map { it.browserStartPicked },
        { ids -> preferences.save(preferences.data.first().copy(browserStartPicked = ids)) },
    )

    /** "Browser 2" for a browser id, or null. */
    internal fun browserName(id: String?): String? =
        id?.let { browserDirectory.browsers.value.firstOrNull { it.id == id }?.name }

    /** Desktop system notifications when a routine needs the person; nothing on phones. */
    private val attentionNotifier = com.amc.autopilot.platform.createAttentionNotifier()

    /** Which browser each run has; a browser belongs to one run at most. */
    val browserClaims = com.amc.home.domain.BrowserClaims()

    /** The first run's view of the link: unbound it is the link itself, exactly as with one browser. */
    private val primaryBridge = com.amc.home.domain.ScopedBridge(bridge, browserClaims, scope, ::pageHelperCurrent)

    /** Whether [browser]'s Page Helper is this app's version, or hasn't reported one yet. */
    private fun pageHelperCurrent(browser: String): Boolean {
        val reported = browserDirectory.browsers.value.firstOrNull { it.id == browser }?.extensionVersion ?: return true
        return reported == browserExtensionStatus.value.latestVersion
    }

    /** Answers saved by one browser's run, passed to the others at once (owner request, 4 December 2026). */
    private val answerChanges = com.amc.home.domain.AnswerBankChanges()

    /** The assessment turn shared by every browser's run (owner decision, 4 December 2026). */
    val assessmentTurn = com.amc.home.domain.AssessmentTurn()
    private val liveRuns = com.amc.home.domain.amc.AmcLiveRuns(amcSync.requests, scope, AppClock::nowMillis)

    /** One browser's run: the first uses [primaryBridge]; each further one its own bridge, scope and run log. */
    private fun pageController(
        link: com.amc.home.domain.ScopedBridge,
        runScope: kotlinx.coroutines.CoroutineScope,
        log: com.amc.shared.diagnostics.RunLog,
        turnId: String,
    ) = PageController(
        automation = automation,
        bridge = link,
        preferences = preferences.data,
        scope = runScope,
        history = runHistory,
        now = AppClock::nowMillis,
        newId = ::newId,
        live = liveLog,
        answerBankStore = com.amc.home.domain.AnnouncingAnswerBanks(answerBanks, answerChanges, turnId),
        answerChanges = answerChanges,
        syncAnswers = { amcSync.syncBeforeRun() },
        assessmentAlerts = createAssessmentAlerts(automation),
        progressRepository = courseProgress,
        certificateStore = courseCertificates,
        dgsStudyRepository = com.amc.home.data.StoredDgsStudyRepository(courseProgress),
        dgsElapsedMillis = { dgsTimeOrigin.elapsedNow().inWholeMilliseconds },
        extensionStatus = browserExtensionStatus,
        runLog = log,
        liveAssessment = com.amc.home.domain.amc.AmcLiveAssessment(
            amcSync.requests,
            runScope,
            AppClock::nowMillis,
            runKey = { link.browser.value },
        ),
        attentionNotifier = attentionNotifier,
        liveRuns = liveRuns,
        browserDirectory = browserDirectory,
        browserLabel = { browserName(link.browser.value) },
        browserId = { link.browser.value },
        turn = assessmentTurn,
        turnId = turnId,
        // A controller publishes while it is being made, before [browserRuns] exists.
        parallel = { runsMade?.parallel == true },
    )

    val page = pageController(primaryBridge, scope, runLogs.log, com.amc.home.domain.BrowserRuns.PRIMARY)

    private var runsMade: com.amc.home.domain.BrowserRuns? = null

    /** Browser routines side by side, one per browser, at most five; the first uses [page]. */
    val browserRuns: com.amc.home.domain.BrowserRuns = com.amc.home.domain.BrowserRuns(
        page, primaryBridge, bridge, browserClaims, scope,
        { link, browser, runScope -> pageController(link, runScope, runLogs.newLog(), browser) },
        browsers = browserDirectory.browsers, turn = assessmentTurn,
        rememberDelay =
        browserDirectory::rememberDelay,
        rememberPicked = browserDirectory::rememberPicked,
    ).also {
        runsMade =
            it
    }

    // Runs every kind of routine, one at a time, handing Chrome routines to [page].
    val controller: ClickController = ClickController(
        automation = automation,
        repository = routines,
        preferences = preferences.data,
        history = runHistory,
        scope = scope,
        now = AppClock::nowMillis,
        newId = ::newId,
        page = page,
        live = liveLog,
        runLog = runLogs.log,
        browserRuns = browserRuns,
        liveRuns = liveRuns,
    )

    /**
     * The update check plus, on desktop and Android, the in-app update (owner decision, 5 December 2026). It never
     * installs while a routine runs in any browser or a start waits: installing closes the app.
     */
    val appUpdate: com.amc.shared.update.UpdateCheck = com.amc.autopilot.platform.withInAppUpdate(
        updateCheck,
        amcSync.requests,
        scope,
        busy = combine(
            controller.state,
            page.state,
            browserRuns.others,
            controller.delayedStarts?.pending ?: kotlinx.coroutines.flow.flowOf(emptyList()),
        ) { run, chrome, others, waiting ->
            run != RunState.Idle || chrome.activity != null || others.isNotEmpty() ||
                waiting.isNotEmpty()
        },
        autoDownload = preferences.data.map { it.downloadUpdatesAutomatically }.distinctUntilChanged(),
        autoInstall = preferences.data.map { it.installUpdatesAutomatically }.distinctUntilChanged(),
    ).also { update ->
        // Asked at start, when Settings opens, and every 30 minutes, so an app left open learns of a new release
        // and shows its icon (owner report, 5 December 2026).
        scope.launch {
            while (true) {
                kotlinx.coroutines.delay(UPDATE_CHECK_EVERY_MILLIS)
                update.check()
            }
        }
    }

    init {
        scope.launch {
            val monitor = com.amc.home.domain.RoutineInactivityMonitor()
            var inactivityAudioFailed = false
            var stallNotified = false
            while (true) {
                val run = controller.state.value
                val browser = page.state.value
                val active = run != RunState.Idle || browser.activity != null
                val expectedWait = run is RunState.CountingDown ||
                    (
                        run is RunState.Running && run.pause == null &&
                            run.nextClickAtMillis?.let { it > AppClock.nowMillis() } == true
                        )
                val marker = when (run) {
                    is RunState.Running -> "${run.routine.id}:${run.clicks}:${browser.progressRevision}"
                    else -> "${browser.activity?.routine?.id}:${browser.progressRevision}"
                }
                val sound = monitor.observe(
                    active && !expectedWait,
                    marker,
                    dgsTimeOrigin.elapsedNow().inWholeMilliseconds,
                    controller.preferences.value.assessmentSoundsEnabled,
                )
                if (!monitor.isStalled) {
                    inactivityAudioFailed = false
                    stallNotified = false
                } else if (!stallNotified) {
                    // Once per stall, whatever the sound setting (owner request, 4 December 2026).
                    stallNotified = true
                    val where = browserName(primaryBridge.browser.value)?.let { " · $it" }.orEmpty()
                    runCatching {
                        attentionNotifier.notify(
                            "${(browser.activity?.routine ?: (run as? RunState.Running)?.routine)?.name ?: "The routine"} stopped moving$where",
                            "No progress for five minutes. Check the browser or the current step in AutoPilot.",
                        )
                    }
                }
                if (sound) {
                    try {
                        createAssessmentAlerts(automation).play(com.amc.home.domain.AssessmentAlertKind.Stalled)
                        inactivityAudioFailed = false
                    } catch (_: Exception) {
                        inactivityAudioFailed = true
                    }
                }
                page.reportInactivity(
                    when {
                        !monitor.isStalled -> null

                        inactivityAudioFailed ->
                            "No routine progress for over five minutes. Alert sound " +
                                "unavailable; check your audio output."

                        else ->
                            "No routine progress for over five minutes. Check Chrome or the current step. An " +
                                "alert repeats every five minutes while sounds are enabled."
                    },
                )
                kotlinx.coroutines.delay(1_000)
            }
        }
        // The same five-minute watch for each further browser's run (owner request, 4 December 2026): its own warning,
        // sound and notification, and "stopped moving" on the phones.
        scope.launch {
            val monitors = mutableMapOf<String, com.amc.home.domain.RoutineInactivityMonitor>()
            val notified = mutableSetOf<String>()
            val silent = mutableSetOf<String>()
            while (true) {
                val others = browserRuns.others.value
                val keys = others.mapNotNull { it.browser }.toSet()
                monitors.keys.retainAll(keys)
                notified.retainAll(keys)
                silent.retainAll(keys)
                for (other in others) {
                    val key = other.browser ?: continue
                    val monitor = monitors.getOrPut(key) { com.amc.home.domain.RoutineInactivityMonitor() }
                    val state = other.controller.state.value
                    val sound = monitor.observe(
                        state.activity != null,
                        "${state.activity?.routine?.id}:${state.progressRevision}",
                        dgsTimeOrigin.elapsedNow().inWholeMilliseconds,
                        controller.preferences.value.assessmentSoundsEnabled,
                    )
                    if (sound) {
                        try {
                            createAssessmentAlerts(automation).play(com.amc.home.domain.AssessmentAlertKind.Stalled)
                            silent.remove(key)
                        } catch (
                            _: Exception,
                        ) {
                            silent.add(key)
                        }
                    }
                    if (!monitor.isStalled) {
                        notified.remove(key)
                        silent.remove(key)
                    } else if (notified.add(key)) {
                        runCatching {
                            attentionNotifier.notify(
                                "${state.activity?.routine?.name ?: "A routine"} stopped moving · ${browserName(
                                    key,
                                ) ?: "another browser"}",
                                "No progress for five minutes. Check the browser or the current step in AutoPilot.",
                            )
                        }
                    }
                    other.controller.reportInactivity(
                        when {
                            !monitor.isStalled -> null

                            key in silent ->
                                "No routine progress for over five minutes. Alert sound unavailable; " +
                                    "check your audio output."

                            else ->
                                "No routine progress for over five minutes. Check this browser or the current " +
                                    "step. An alert repeats every five minutes while sounds are enabled."
                        },
                    )
                }
                kotlinx.coroutines.delay(1_000)
            }
        }
        // Floating controls (Android) offer Stop while any routine runs; desktop ignores this.
        scope.launch {
            combine(controller.state, page.state) { run, chrome -> run != RunState.Idle || chrome.activity != null }
                .distinctUntilChanged()
                .collect(automation::showRoutineActive)
        }
        scope.launch {
            preferences.data.map { it.developerMode }.distinctUntilChanged().collect { on ->
                liveLog.recording = on
                liveLog.log(LiveSource.App) { "Developer mode on: recording what the app does" }
            }
        }
        // AMC is the source of truth for answers (owner request, 4 December 2026): while a browser routine runs, the
        // answers sync every two minutes, and every download is passed at once to the routines already running.
        scope.launch {
            combine(page.state, browserRuns.others) { chrome, others -> chrome.activity != null || others.isNotEmpty() }
                .distinctUntilChanged().collectLatest { running ->
                    while (running) {
                        kotlinx.coroutines.delay(RUNNING_SYNC_EVERY_MILLIS)
                        amcSync.syncNow()
                    }
                }
        }
        scope.launch {
            amcSync.state.map {
                it.lastSyncAtMillis to it.lastDownloaded
            }.distinctUntilChanged().collect { (at, downloaded) ->
                if (at != null && downloaded > 0) answerChanges.downloadedFromAmc()
            }
        }
        // Launched last: every service it reads exists by now.
        scope.launch {
            // Every browser's run counts, not only the first (owner report, 4 December 2026): the first run can
            // finish while another browser's still goes.
            combine(preferences.data, controller.state, page.state, browserRuns.others) { prefs, run, chrome, others ->
                shouldKeepDisplayAwake(
                    routineEnabled = prefs.keepDisplayOn,
                    appEnabled = prefs.keepDisplayOnWhileAppOpen,
                    routineActive = run != RunState.Idle,
                    pageHelperActive = chrome.activity != null || others.isNotEmpty(),
                )
            }.distinctUntilChanged().collect { awake ->
                liveLog.log(LiveSource.App) { if (awake) "Keeping the display on" else "Display may sleep again" }
                try {
                    automation.setDisplayAwake(awake)
                    displayWakeProblem.value = null
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    displayWakeProblem.value =
                        "This desktop couldn't keep the display awake. Check your system's power settings."
                    liveLog.log(LiveSource.App) { displayWakeProblem.value.orEmpty() }
                } catch (_: Error) {
                    displayWakeProblem.value =
                        "Display sleep prevention isn't available on this desktop. Check your system's power settings."
                    liveLog.log(LiveSource.App) { displayWakeProblem.value.orEmpty() }
                }
            }
        }
    }

    suspend fun testAssessmentSound(): String? = kotlinx.coroutines.withContext(Dispatchers.IO) {
        try {
            createAssessmentAlerts(automation).play(com.amc.home.domain.AssessmentAlertKind.Question)
            null
        } catch (_: Exception) {
            "Couldn't play the alert. Check the selected audio output and volume mixer."
        }
    }

    private suspend fun close() {
        // A run interrupted here is recorded on a best-effort basis: the process is exiting.
        controller.stop()
        page.stop()
        page.awaitStopped()
        runLogs.close()
        scope.cancel()
        bridge.close()
        courseProgress.close()
        automation.close()
    }

    companion object {
        private const val ROUTINES_STORE = "routines"
        private const val RUN_HISTORY_STORE = "run_history"
        private const val LIVE_MONITOR_STORE = "live_monitor"
        private const val PROGRESS_ALERTS_STORE = "progress_alerts"
        private var instance: AppServices? = null

        /** The process-wide services, created on first use (after platform start-up, e.g. Android's Application). */
        fun get(): AppServices = instance ?: AppServices().also { instance = it }

        /** Stops any run and the hot keys; called when the desktop window closes. */
        suspend fun shutdown() {
            instance?.close()
            instance = null
        }

        fun newId(): String = Random.nextLong().toULong().toString(16)
    }
}
