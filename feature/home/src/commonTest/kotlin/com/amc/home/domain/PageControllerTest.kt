package com.amc.home.domain

import com.amc.autopilot.automation.DesktopAutomation
import com.amc.autopilot.automation.ForegroundApps
import com.amc.autopilot.automation.HotKey
import com.amc.autopilot.automation.HotKeyMonitor
import com.amc.autopilot.automation.InputAccess
import com.amc.autopilot.automation.InputAccessGate
import com.amc.autopilot.automation.PointerButton
import com.amc.autopilot.automation.PointerDevice
import com.amc.autopilot.automation.ScreenPoint
import com.amc.autopilot.automation.UnsupportedDesktopAutomation
import com.amc.autopilot.localbridge.LocalBridge
import com.amc.shared.history.RunOutcome
import com.amc.shared.preferences.AppPreferences
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlin.test.Ignore
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private val SPOT = ScreenPoint(640, 880)

@OptIn(ExperimentalCoroutinesApi::class)
class PageControllerTest {
    // Ignored: Website progress verification was intentionally removed; local records are authoritative.
    @Ignore
    @Test fun `final completion waits for its database save and then verifies website history`() = runTest {
        val localBridge = FakeBridge()
        val saveGate = kotlinx.coroutines.CompletableDeferred<Unit>()
        val saved = mutableMapOf<String, com.amc.autopilot.database.room.learning.LearningRecord>()
        val account = com.amc.autopilot.database.room.learning.LearningAccount("sagarmeinyog:u", "Person", 100)
        val repo = object : CourseProgressRepository {
            override val available = true
            override fun accounts() = kotlinx.coroutines.flow.flowOf(listOf(account))
            override suspend fun records(account: String) = saved.values.toList()
            override suspend fun save(
                account: com.amc.autopilot.database.room.learning.LearningAccount,
                records: List<com.amc.autopilot.database.room.learning.LearningRecord>,
            ) {
                if (records.any { it.kind == "module-videos" }) saveGate.await()
                records.forEach { saved[it.key] = it }
            }
        }
        val controller =
            PageController(
                FakeDesktop(),
                localBridge,
                MutableStateFlow(
                    AppPreferences(),
                ),
                backgroundScope,
                FakeRunHistory(),
                {
                    currentTime
                },
                { "r" },
                progressRepository = repo,
            )
        runCurrent()
        controller.start(CourseAutomationRoutine("r", "Course", waitAfterClickMillis = 0))
        runCurrent()
        fun command() = Json.decodeFromString(HelperCommand.serializer(), localBridge.published.last())
        val session = command().courseAutomation!!.session
        var sequence = 0
        suspend fun send(value: CourseSnapshot) {
            val chunks = Json.encodeToString(CourseSnapshot.serializer(), value).chunked(1000)
            val id = "snapshot-${++sequence}"
            chunks.forEachIndexed { index, chunk ->
                localBridge.messages.emit(
                    Json.encodeToString(
                        CourseWireEvent.serializer(),
                        CourseWireEvent("courseChunk", session, id, index, chunks.size, chunk),
                    ),
                )
                runCurrent()
            }
        }
        val complete =
            CourseSnapshot(
                session,
                "doc",
                "/dashboard/courses/a",
                profileName = "Person",
                elements = listOf(CourseElement("done", label = "Rewatch video", context = "Part:1 Completed")),
            )
        send(complete)
        controller.confirmProgressProfile(
            (controller.state.value.activity as PageActivity.Automation).progressProfile!!.token,
            "u",
        )
        runCurrent()
        val progress = complete.copy(
            path = "/dashboard/progress",
            elements = listOf(CourseElement("home", href = "/dashboard")),
            progress = ProgressTable(true, page = 1, pages = 1, total = 0, unfiltered = true),
        )
        send(progress)
        send(progress)
        val back = command().courseAutomation!!.action!!
        localBridge.messages.emit(
            Json.encodeToString(
                CourseWireEvent.serializer(),
                CourseWireEvent("courseAction", session, request = back.request, success = true),
            ),
        )
        runCurrent()
        advanceTimeBy(1000)
        send(complete)
        advanceTimeBy(2000)
        send(complete)
        advanceTimeBy(1000)
        runCurrent()
        assertNotNull(controller.state.value.activity, "Do not end before the durable completion write")
        assertFalse(saved.values.any { it.kind == "module-videos" })
        saveGate.complete(Unit)
        runCurrent()
        assertTrue(saved.values.any { it.kind == "module-videos" })
        send(
            complete.copy(
                path = "/dashboard",
                elements = listOf(CourseElement("progress", tag = "a", href = "/dashboard/progress")),
            ),
        )
        assertEquals(
            "progress",
            command().courseAutomation!!.action?.element,
            "One final website verification is required",
        )
        controller.stop()
        runCurrent()
    }

    private class SharedLiveRuns : com.amc.home.domain.amc.LiveRuns {
        val reported = mutableListOf<com.amc.home.domain.amc.LiveRunStatus>()
        val results = mutableListOf<Pair<String, String?>>()
        val refreshes = kotlinx.coroutines.flow.MutableSharedFlow<com.amc.home.domain.amc.LiveRefreshRequest>(
            extraBufferCapacity = 4,
        )
        val approvals = kotlinx.coroutines.flow.MutableSharedFlow<com.amc.home.domain.amc.LiveApprovalRequest>(
            extraBufferCapacity = 4,
        )
        override val refreshRequests: kotlinx.coroutines.flow.Flow<com.amc.home.domain.amc.LiveRefreshRequest> =
            refreshes
        override val approvalRequests: kotlinx.coroutines.flow.Flow<com.amc.home.domain.amc.LiveApprovalRequest> =
            approvals
        override fun report(status: com.amc.home.domain.amc.LiveRunStatus) {
            reported += status
        }
        override fun end(clientId: String) = Unit
        override fun result(commandId: String, done: Boolean, reason: String?) {
            results += commandId to reason
        }
    }

    /** Phone requests reach every run's controller; only the run they're for answers (owner request, 5 December 2026). */
    @Test fun `only the run a phone request is for answers it`() = runTest {
        val live = SharedLiveRuns()
        fun controller(id: String) = PageController(
            FakeDesktop(),
            FakeBridge(),
            kotlinx.coroutines.flow.MutableStateFlow(com.amc.shared.preferences.AppPreferences()),
            backgroundScope,
            FakeRunHistory(),
            { currentTime },
            { "run-$id" },
            liveRuns = live,
        )
        val first = controller("a")
        val second = controller("b")
        runCurrent()
        assertEquals(null, first.start(CourseAutomationRoutine("r", "Course", waitAfterClickMillis = 0)))
        assertEquals(null, second.start(CourseAutomationRoutine("r", "Course", waitAfterClickMillis = 0)))
        runCurrent()
        val ids = live.reported.map { it.clientId }.distinct()
        assertEquals(2, ids.size, "Each run reports its own id")
        live.refreshes.emit(com.amc.home.domain.amc.LiveRefreshRequest("c1", ids[1]))
        live.approvals.emit(com.amc.home.domain.amc.LiveApprovalRequest("c2", ids[1], "token", "choice"))
        runCurrent()
        assertEquals(1, live.results.count { it.first == "c2" }, "The approval is answered once, by its own run")
        assertTrue(
            live.results.count {
                it.first == "c1"
            } <= 1,
            "The refresh is answered at most once (its own run accepted it and waits for Chrome)",
        )
        assertTrue(live.results.none { it.second == "That run has ended" }, "${live.results}")
        first.stop()
        second.stop()
        runCurrent()
    }

    @Test fun `an old Page Helper is named by its browser profile`() = runTest {
        val bridge = FakeBridge()
        val a = "aaaaaaaa-0000-0000-0000-000000000001"
        val b = "bbbbbbbb-0000-0000-0000-000000000002"
        val names = MutableStateFlow(mapOf(a to "Your Chrome", b to "Test-1"))
        val directory = BrowserDirectory(MutableStateFlow(setOf(a, b)), names, { names.value = it }, backgroundScope)
        val status = MutableStateFlow(com.amc.shared.browser.BrowserExtensionStatus(latestVersion = "1.19.3"))
        var bound: String? = null
        val controller = PageController(
            FakeDesktop(), bridge, MutableStateFlow(AppPreferences()), backgroundScope,
            FakeRunHistory(), {
                currentTime
            }, { "named-version" }, extensionStatus = status, browserDirectory = directory, browserId = { bound },
        )
        runCurrent()
        bridge.messages.emit("""{"type":"extensionVersion","version":"1.19.3","browser":"$a"}""")
        runCurrent()
        bridge.messages.emit("""{"type":"extensionVersion","version":"1.19.2","browser":"$b"}""")
        runCurrent()
        val routine = CourseAutomationRoutine("r", "Course")
        bound = b
        val refusal = controller.start(routine)!!
        assertTrue(refusal.startsWith("Reload AutoPilot Page Helper in Test-1 (1.19.2)"), refusal)
        assertFalse("Your Chrome" in refusal)
        bound = a
        assertNull(controller.start(routine), "A run in the up-to-date profile starts; the old one doesn't matter")
        controller.stop()
        runCurrent()
        bound = null
        assertNull(controller.start(routine), "Unbound: one up-to-date browser is enough")
        controller.stop()
        runCurrent()
        bridge.messages.emit("""{"type":"extensionVersion","version":"1.19.2","browser":"$a"}""")
        runCurrent()
        val both = controller.start(routine)!!
        assertTrue(
            both.startsWith("Reload AutoPilot Page Helper in") && "Your Chrome (1.19.2)" in both &&
                "Test-1 (1.19.2)" in both,
            "Every browser is out of date: refused, naming them: $both",
        )
    }

    @Test fun `browser routines require the bundled extension version and report folder failures`() = runTest {
        val bridge = FakeBridge()
        val status = MutableStateFlow(com.amc.shared.browser.BrowserExtensionStatus(latestVersion = "1.14.1"))
        val controller = PageController(
            FakeDesktop(),
            bridge,
            MutableStateFlow(AppPreferences()),
            backgroundScope,
            FakeRunHistory(),
            { currentTime },
            { "version-test" },
            extensionStatus = status,
        )
        runCurrent()
        val routine = CourseAutomationRoutine("r", "Course")
        assertTrue(controller.start(routine)!!.contains("version"))
        assertFalse(controller.isActive)
        bridge.messages.emit("""{"type":"extensionVersion","version":"1.14.0"}""")
        runCurrent()
        assertTrue(controller.start(routine)!!.contains("out of date"))
        bridge.messages.emit("""{"type":"extensionVersion","version":"1.14.1"}""")
        runCurrent()
        assertNull(controller.state.value.extension.warning)
        status.value = status.value.copy(folderProblem = "Extension folder is read-only.")
        runCurrent()
        assertEquals("Extension folder is read-only.", controller.start(routine))
        status.value = status.value.copy(folderProblem = null)
        runCurrent()
        assertNull(controller.start(routine))
        controller.stop()
        runCurrent()
        bridge.connected.value = false
        runCurrent()
        assertNull(controller.state.value.extension.connectedVersion)
    }

    @Test fun `DGS native clicks require the exact pending command and foreground Chrome and ignore duplicates`() = runTest {
        val bridge = FakeBridge()
        val desktop = FakeDesktop().apply { frontApp = BROWSER_APP_NAME }
        val controller =
            PageController(desktop, bridge, MutableStateFlow(AppPreferences()), backgroundScope, FakeRunHistory(), {
                currentTime
            }, { "dgs" })
        runCurrent()
        assertNull(controller.start(DgsELearningRoutine("r", "DGS")))
        runCurrent()
        fun command() = Json.decodeFromString(HelperCommand.serializer(), bridge.published.last()).dgs!!
        val session = command().session
        val home =
            DgsReading(
                session = session,
                page = "home",
                title = "DGS course list",
                courses = listOf(DgsCourseChoice("a", "Example", available = true)),
            )
        bridge.messages.emit(Json.encodeToString(DgsReading.serializer(), home))
        runCurrent()
        controller.selectDgsCourse("a")
        runCurrent()
        val pending = command()
        assertTrue(pending.nativeClicks)
        val event = DgsClickEvent("dgsClick", session, pending.request!!, "home", "selectCourse", 200, 300)
        bridge.messages.emit(Json.encodeToString(DgsClickEvent.serializer(), event.copy(session = "old")))
        runCurrent()
        bridge.messages.emit(Json.encodeToString(DgsClickEvent.serializer(), event.copy(x = 100001)))
        runCurrent()
        assertTrue(desktop.clicks.isEmpty())
        bridge.messages.emit(Json.encodeToString(DgsClickEvent.serializer(), event))
        runCurrent()
        bridge.messages.emit(Json.encodeToString(DgsClickEvent.serializer(), event))
        runCurrent()
        assertEquals(listOf<ScreenPoint?>(ScreenPoint(200, 300)), desktop.clicks.toList())
        assertEquals(1, (controller.state.value.activity as PageActivity.Dgs).progress.clicks)
        controller.stop()
        runCurrent()
        bridge.messages.emit(Json.encodeToString(DgsClickEvent.serializer(), event))
        runCurrent()
        assertEquals(1, desktop.clicks.size)
    }

    @Test fun `DGS refuses native mouse input while another app is foreground`() = runTest {
        val bridge = FakeBridge()
        val desktop = FakeDesktop().apply { frontApp = "Another app" }
        val controller =
            PageController(desktop, bridge, MutableStateFlow(AppPreferences()), backgroundScope, FakeRunHistory(), {
                currentTime
            }, { "dgs" })
        runCurrent()
        controller.start(DgsELearningRoutine("r", "DGS"))
        runCurrent()
        val session = Json.decodeFromString(HelperCommand.serializer(), bridge.published.last()).dgs!!.session
        bridge.messages.emit(
            Json.encodeToString(
                DgsReading.serializer(),
                DgsReading(
                    session = session,
                    page = "home",
                    courses = listOf(DgsCourseChoice("a", "Example", available = true)),
                ),
            ),
        )
        runCurrent()
        controller.selectDgsCourse("a")
        runCurrent()
        val pending = Json.decodeFromString(HelperCommand.serializer(), bridge.published.last()).dgs!!
        bridge.messages.emit(
            Json.encodeToString(
                DgsClickEvent.serializer(),
                DgsClickEvent("dgsClick", session, pending.request!!, "home", "selectCourse", 200, 300),
            ),
        )
        runCurrent()
        assertTrue(desktop.clicks.isEmpty())
        assertTrue((controller.state.value.activity as PageActivity.Dgs).progress.needsAttention)
        controller.stop()
        runCurrent()
    }

    @Test fun `DGS manual opening needs no input access and isolates stale sessions and removes its commands on stop`() =
        runTest {
            val bridge = FakeBridge()
            val desktop = FakeDesktop().apply { inputAccess = InputAccess.NeedsPermission }
            val controller =
                PageController(desktop, bridge, MutableStateFlow(AppPreferences()), backgroundScope, FakeRunHistory(), {
                    currentTime
                }, { "dgs" })
            runCurrent()
            assertNull(controller.start(DgsELearningRoutine("r", "DGS")))
            runCurrent()
            val command = Json.parseToJsonElement(bridge.published.last()) as kotlinx.serialization.json.JsonObject
            val session = (command["dgs"] as kotlinx.serialization.json.JsonObject)["session"]!!.let {
                (it as kotlinx.serialization.json.JsonPrimitive).content
            }
            bridge.messages.emit(
                """{"type":"dgsReading","session":"old","page":"one","title":"Wrong","ready":true,"focused":true}""",
            )
            runCurrent()
            assertEquals(
                "Waiting for course selection",
                (controller.state.value.activity as PageActivity.Dgs).progress.page,
            )
            bridge.messages.emit(
                """{"type":"dgsReading","session":"$session","page":"one","title":"Selected lesson","ready":true,"focused":true,"previous":false}""",
            )
            runCurrent()
            assertTrue((controller.state.value.activity as PageActivity.Dgs).progress.needsAttention)
            assertEquals(
                "pause",
                Json.decodeFromString(HelperCommand.serializer(), bridge.published.last()).dgs!!.action,
            )
            assertTrue(controller.stop())
            runCurrent()
            assertNull(controller.state.value.activity)
            val stopped = Json.parseToJsonElement(bridge.published.last()) as kotlinx.serialization.json.JsonObject
            assertEquals(kotlinx.serialization.json.JsonNull, stopped["dgs"])
        }

    @Test fun `routine binds the named answer bank before loading assessment answers`() = runTest {
        var selected: String? = null
        var loaded = false
        val files = object : CourseAnswerBankStore {
            override suspend fun load(): CourseAnswerBank? = error("Must bind the routine's named file")
            override fun forName(name: String): CourseAnswerBankStore {
                selected = name
                return object : CourseAnswerBankStore {
                    override suspend fun load(): CourseAnswerBank? {
                        loaded = true
                        return null
                    }
                }
            }
        }
        val controller =
            PageController(desktop, bridge, MutableStateFlow(AppPreferences()), backgroundScope, history, {
                currentTime
            }, { "run" }, answerBankStore = files)
        runCurrent()
        // An older saved routine naming another bank still runs on the SMY bank (owner decision, 2 December 2026).
        assertNull(
            controller.start(CourseAutomationRoutine("r", "Named", answerAssessments = true, answerBank = "fleet-v1")),
        )
        runCurrent()
        assertEquals("sagarmeinyog-v1", selected)
        assertTrue(loaded)
        controller.stop()
        runCurrent()
    }

    @Test fun `course routines refuse to start until their Q and A database is downloaded, then start`() = runTest {
        var downloaded = false
        val asked = mutableListOf<String>()
        val files = object : CourseAnswerBankStore {
            override suspend fun load(): CourseAnswerBank? = null
            override fun databaseReady(name: String): Boolean {
                asked += name
                return downloaded
            }
        }
        val controller =
            PageController(desktop, bridge, MutableStateFlow(AppPreferences()), backgroundScope, history, {
                currentTime
            }, { "run" }, answerBankStore = files)
        runCurrent()
        listOf<Routine>(
            CourseAutomationRoutine("smy", "Sagar Mein Yog"),
            OceanTGRoutine("olp", "Ocean Learning Platform"),
        ).forEach { routine ->
            assertEquals(com.amc.shared.answers.QA_DATABASES_NEEDED, controller.start(routine), routine.name)
            assertNull(controller.state.value.activity)
        }
        assertEquals(listOf("sagarmeinyog-v1", "oceantg-v1"), asked)
        // DGS uses no bank, so it starts whether or not the databases are downloaded.
        assertNull(controller.start(DgsELearningRoutine("dgs", "DGS")))
        runCurrent()
        controller.stop()
        runCurrent()
        downloaded = true
        assertNull(controller.start(CourseAutomationRoutine("smy", "Sagar Mein Yog")))
        runCurrent()
        assertTrue(controller.state.value.activity is PageActivity.Automation)
        controller.stop()
        runCurrent()
    }

    private class FakeBridge : LocalBridge {
        override val connected = MutableStateFlow(true)
        override val problem = MutableStateFlow<String?>(null)
        val messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
        override val incoming: Flow<String> = messages
        val published = mutableListOf<String>()
        override fun publish(stateJson: String) {
            published += stateJson
        }
        override fun close() = Unit
    }

    private class FakeDesktop : DesktopAutomation by UnsupportedDesktopAutomation {
        val keys = MutableSharedFlow<HotKey>(extraBufferCapacity = 8)
        var alerts = 0
        var alertFails = false
        var inputAccess = InputAccess.Granted
        var frontApp: String? = null
        var position: ScreenPoint? = ScreenPoint(100, 100)
        var corners = emptySet<ScreenPoint>()
        val clicks = mutableListOf<ScreenPoint?>()
        val broughtForward = mutableListOf<String>()
        override val pointer = object : PointerDevice {
            override fun position() = this@FakeDesktop.position
            override fun click(at: ScreenPoint?, button: PointerButton, count: Int): Boolean {
                if (at != null) this@FakeDesktop.position = at
                clicks += at
                return true
            }
            override fun isScreenCorner(point: ScreenPoint) = point in corners
            override fun isOverOwnFocusedWindow(point: ScreenPoint) = false
        }
        override val apps = object : ForegroundApps {
            override fun frontmost(): String? = frontApp
            override fun running(): List<String> = emptyList()
            override fun bringToFront(name: String) {
                broughtForward += name
            }
        }
        override val hotKeys = object : HotKeyMonitor {
            override val presses: Flow<HotKey> = keys
        }
        override val access = object : InputAccessGate {
            override fun access() = inputAccess
            override fun requestAccess() = true
        }
        override fun playAlert() {
            alerts++
            check(!alertFails) { "Test audio output unavailable" }
        }
    }

    private val bridge = FakeBridge()
    private val desktop = FakeDesktop()
    private val history = FakeRunHistory()
    private val json = Json { ignoreUnknownKeys = true }
    private val helper = CourseAutomationRoutine("h", "Course pages")

    private fun TestScope.controller() =
        PageController(desktop, bridge, MutableStateFlow(AppPreferences()), backgroundScope, history, {
            currentTime
        }, { "run" }).also { runCurrent() }

    private fun lastCommand() = json.decodeFromString(HelperCommand.serializer(), bridge.published.last())

    // Ignored: Website progress verification was intentionally removed; local records are authoritative.
    @Ignore
    @Test
    fun `given a completed module then save it locally before selecting another course without another scan`() =
        runTest {
            var imports = 0
            val profiles = MutableStateFlow(emptyList<com.amc.autopilot.database.room.learning.LearningAccount>())
            val repository = object : CourseProgressRepository {
                override val available = true
                override fun accounts() = profiles
                override suspend fun records(account: String) =
                    emptyList<com.amc.autopilot.database.room.learning.LearningRecord>()
                override suspend fun save(
                    account: com.amc.autopilot.database.room.learning.LearningAccount,
                    records: List<com.amc.autopilot.database.room.learning.LearningRecord>,
                ) {
                    if (records.isEmpty()) imports++
                    profiles.value = listOf(account)
                }
            }
            val controller =
                PageController(desktop, bridge, MutableStateFlow(AppPreferences()), backgroundScope, history, {
                    currentTime
                }, { "run" }, progressRepository = repository)
            runCurrent()
            controller.start(CourseAutomationRoutine("course", "Course", waitAfterClickMillis = 0))
            runCurrent()
            val session = lastCommand().courseAutomation!!.session
            var counter = 0
            suspend fun send(snapshot: CourseSnapshot) {
                val chunks = json.encodeToString(CourseSnapshot.serializer(), snapshot).chunked(1000)
                val id = "snapshot-${++counter}"
                chunks.forEachIndexed { index, chunk ->
                    bridge.messages.emit(
                        json.encodeToString(
                            CourseWireEvent.serializer(),
                            CourseWireEvent("courseChunk", session, id, index, chunks.size, chunk),
                        ),
                    )
                    runCurrent()
                }
            }
            suspend fun ack() {
                val action = lastCommand().courseAutomation!!.action!!
                bridge.messages.emit(
                    json.encodeToString(
                        CourseWireEvent.serializer(),
                        CourseWireEvent("courseAction", session, request = action.request, success = true),
                    ),
                )
                runCurrent()
            }
            val links =
                listOf(
                    CourseElement("home", tag = "a", href = "/dashboard"),
                    CourseElement("progress", tag = "a", href = "/dashboard/progress"),
                )
            val dashboard = CourseSnapshot(session, "doc", "/dashboard", profileName = "Person", elements = links)
            val progress = dashboard.copy(
                path = "/dashboard/progress",
                progress = ProgressTable(true, page = 1, pages = 1, total = 0, unfiltered = true),
            )
            send(dashboard)
            val profile = (controller.state.value.activity as PageActivity.Automation).progressProfile!!
            controller.confirmProgressProfile(profile.token, "Person")
            send(progress)
            assertEquals(1, imports)
            send(progress)
            assertEquals("home", lastCommand().courseAutomation!!.action?.element)
            ack()
            advanceTimeBy(1000)
            val finishedLesson = dashboard.copy(
                path = "/dashboard/courses/abc/lesson",
                elements = links + listOf(
                    CourseElement("video", tag = "video", ended = true),
                    CourseElement("course-back", tag = "a", href = "/dashboard/courses/abc", label = "Back to Course"),
                ),
            )
            send(finishedLesson)
            assertEquals("course-back", lastCommand().courseAutomation!!.action?.element)
            ack()
            advanceTimeBy(1000)
            val course = dashboard.copy(
                path = "/dashboard/courses/abc",
                elements =
                links + CourseElement("done", label = "Rewatch video", context = "Part:1 Completed"),
            )
            send(course)
            advanceTimeBy(2000)
            send(course)
            assertEquals("home", lastCommand().courseAutomation!!.action?.element)
            val beforeNext = imports
            ack()
            send(
                dashboard.copy(
                    elements =
                    links +
                        CourseElement(
                            "next-module",
                            tag = "a",
                            href = "/dashboard/courses/next",
                            courseTitle = "Next module",
                            context = "Next module Min. Pass 75% Duration 20min",
                        ),
                ),
            )
            assertEquals(
                "next-module",
                lastCommand().courseAutomation!!.action?.element,
                "A completed module must not trigger another website progress scan",
            )
            assertEquals(beforeNext, imports)
            controller.stop()
            runCurrent()
        }

    @Test
    fun `given course automation starts from the app then bring Chrome forward for page updates`() = runTest {
        val controller = controller()
        assertNull(controller.start(CourseAutomationRoutine("course", "Course")))
        assertEquals(listOf("Google Chrome"), desktop.broughtForward)
        controller.stop()
    }

    @Test
    fun `given a failed assessment then use a distinct alert honor mute and allow manual takeover without a retry click`() =
        runTest {
            val preferences = MutableStateFlow(AppPreferences(assessmentSoundsEnabled = false))
            val kinds = mutableListOf<AssessmentAlertKind>()
            val controller =
                PageController(
                    desktop,
                    bridge,
                    preferences,
                    backgroundScope,
                    history,
                    { currentTime },
                    { "run" },
                    assessmentAlerts = AssessmentAlerts { kinds += it },
                )
            runCurrent()
            controller.start(CourseAutomationRoutine("auto", "Course"))
            runCurrent()
            val session = lastCommand().courseAutomation!!.session
            val failed =
                CourseSnapshot(
                    session,
                    "result-doc",
                    "/dashboard/courses/abc/assessment/result/result1",
                    elements = listOf(CourseElement("retry", label = "Re-attempt")),
                    assessment = CourseAssessment("Wellness", result = "failed", retry = "retry"),
                )
            suspend fun send(id: String) {
                val text = json.encodeToString(CourseSnapshot.serializer(), failed)
                val chunks = text.chunked(1000)
                chunks.forEachIndexed { index, chunk ->
                    bridge.messages.emit(
                        json.encodeToString(
                            CourseWireEvent.serializer(),
                            CourseWireEvent("courseChunk", session, id, index, chunks.size, chunk),
                        ),
                    )
                    runCurrent()
                }
            }
            send("first")
            assertTrue(kinds.isEmpty())
            assertNotNull((controller.state.value.activity as PageActivity.Automation).failure)
            preferences.value = preferences.value.copy(assessmentSoundsEnabled = true)
            advanceTimeBy(100)
            runCurrent()
            assertEquals(listOf(AssessmentAlertKind.Failure), kinds)
            send("repeat")
            advanceTimeBy(60_000)
            runCurrent()
            assertEquals(1, kinds.size, "Failure gets one distinct sound; question reminders alone repeat")
            val token = (controller.state.value.activity as PageActivity.Automation).failure!!.token
            controller.retryAssessment("old-token", automatic = true)
            assertNull(lastCommand().courseAutomation!!.action)
            controller.retryAssessment(token, automatic = false)
            runCurrent()
            assertNull(controller.state.value.activity)
            assertNull(lastCommand().courseAutomation)
        }

    // Ignored: Website progress verification was intentionally removed; local records are authoritative.
    @Ignore
    @Test fun `every start verifies website history even when selected profile was previously checked`() = runTest {
        val localBridge = FakeBridge()
        val account = com.amc.autopilot.database.room.learning.LearningAccount("sagarmeinyog:user", "User", 999)
        val saved = mutableMapOf<String, com.amc.autopilot.database.room.learning.LearningRecord>()
        saved["videos"] =
            com.amc.autopilot.database.room.learning.LearningRecord(
                account.key,
                "videos",
                "Wellness",
                "module-videos",
                "Videos",
                "completed",
                details = "/dashboard/courses/module",
                observedAt = 999,
            )
        val repository = object : CourseProgressRepository {
            override val available = true
            override fun accounts() = kotlinx.coroutines.flow.flowOf(listOf(account))
            override suspend fun records(account: String) = saved.values.filter { it.account == account }
            override suspend fun save(
                account: com.amc.autopilot.database.room.learning.LearningAccount,
                rows: List<com.amc.autopilot.database.room.learning.LearningRecord>,
            ) {
                rows.forEach {
                    saved[it.key] =
                        it
                }
            }
        }
        val controller = PageController(
            FakeDesktop(),
            localBridge,
            MutableStateFlow(AppPreferences()),
            backgroundScope,
            FakeRunHistory(),
            { currentTime },
            { "start-check" },
            progressRepository = repository,
        )
        runCurrent()
        controller.start(CourseAutomationRoutine("r", "Course", waitAfterClickMillis = 0))
        runCurrent()
        fun command() = Json.decodeFromString(HelperCommand.serializer(), localBridge.published.last())
        val session = command().courseAutomation!!.session
        val request = (controller.state.value.activity as PageActivity.Automation).progressProfile!!
        controller.confirmProgressProfile(request.token, account.key)
        runCurrent()
        var index = 0
        suspend fun send(snapshot: CourseSnapshot) {
            val chunks = json.encodeToString(CourseSnapshot.serializer(), snapshot).chunked(1000)
            val id = "check-${++index}"
            chunks.forEachIndexed { i, chunk ->
                localBridge.messages.emit(
                    json.encodeToString(
                        CourseWireEvent.serializer(),
                        CourseWireEvent("courseChunk", session, id, i, chunks.size, chunk),
                    ),
                )
                runCurrent()
            }
        }
        val dashboard = CourseSnapshot(
            session,
            "doc",
            "/dashboard",
            elements = listOf(
                CourseElement("progress", tag = "a", href = "/dashboard/progress"),
                CourseElement(
                    "course",
                    tag = "a",
                    href = "/dashboard/courses/module",
                    courseTitle = "Wellness",
                    context = "Wellness In Progress Min. Pass 75% Duration 20min",
                ),
            ),
        )
        send(dashboard)
        assertEquals(
            "progress",
            command().courseAutomation!!.action?.element,
            "Refresh history before opening any course",
        )
        val action = command().courseAutomation!!.action!!
        localBridge.messages.emit(
            json.encodeToString(
                CourseWireEvent.serializer(),
                CourseWireEvent("courseAction", session, request = action.request, success = true),
            ),
        )
        runCurrent()
        advanceTimeBy(1000)
        val row = mapOf(
            "Course Name" to "Wellness",
            "Test Title" to "Course Assessment",
            "Test Type" to "ASSESSMENT",
            "Attempt Number" to "1",
            "Started At" to "today",
            "Completed At" to "today",
            "Passed" to "YES",
            "Percentage" to "90%",
        )
        val table = dashboard.copy(
            path = "/dashboard/progress",
            elements =
            dashboard.elements + CourseElement("home", href = "/dashboard"),
            progress = ProgressTable(true, page = 1, pages = 1, total = 1, rows = listOf(row), unfiltered = true),
        )
        send(table)
        assertTrue(saved.values.any { it.account == account.key && it.course == "Wellness" && it.status == "passed" })
        val summary = (controller.state.value.activity as PageActivity.Automation).progressSummary!!
        assertEquals(90.0, summary.records.single { it.kind == "assessment" }.score)
        assertEquals(1000, summary.checkedAt)
        send(table)
        val home = command().courseAutomation!!.action!!
        assertEquals("home", home.element)
        localBridge.messages.emit(
            json.encodeToString(
                CourseWireEvent.serializer(),
                CourseWireEvent("courseAction", session, request = home.request, success = true),
            ),
        )
        runCurrent()
        advanceTimeBy(1000)
        send(dashboard)
        advanceTimeBy(2000)
        send(dashboard)
        advanceTimeBy(100)
        runCurrent()
        assertNull(
            controller.state.value.activity,
            "Everything is already completed; finish without a second progress scan",
        )
        val progressClicks = localBridge.published.map {
            Json.decodeFromString(HelperCommand.serializer(), it).courseAutomation?.action
        }
            .filterNotNull().filter { it.element == "progress" }.distinctBy { it.request }
        assertEquals(1, progressClicks.size)
    }

    @Test fun `a run started by a timer confirms the signed-in profile only when it is exactly one saved profile`() =
        runTest {
            for ((shown, expected) in listOf("Saved User" to true, "Someone Else" to false)) {
                val localBridge = FakeBridge()
                val account = com.amc.autopilot.database.room.learning.LearningAccount(
                    "sagarmeinyog:saved user",
                    "Saved user",
                    1,
                )
                val repository = object : CourseProgressRepository {
                    override val available = true
                    override fun accounts() = kotlinx.coroutines.flow.flowOf(listOf(account))
                    override suspend fun records(account: String) =
                        emptyList<com.amc.autopilot.database.room.learning.LearningRecord>()
                    override suspend fun save(
                        account: com.amc.autopilot.database.room.learning.LearningAccount,
                        rows: List<com.amc.autopilot.database.room.learning.LearningRecord>,
                    ) = Unit
                }
                val controller =
                    PageController(
                        FakeDesktop(),
                        localBridge,
                        MutableStateFlow(AppPreferences()),
                        backgroundScope,
                        FakeRunHistory(),
                        { currentTime },
                        { "timer-$shown" },
                        progressRepository = repository,
                    )
                controller.confirmSignedInProfile = true
                runCurrent()
                assertNull(controller.start(CourseAutomationRoutine("r", "Course", waitAfterClickMillis = 0)))
                runCurrent()
                val session = Json.decodeFromString(
                    HelperCommand.serializer(),
                    localBridge.published.last(),
                ).courseAutomation!!.session
                val snapshot =
                    CourseSnapshot(
                        session,
                        "doc",
                        "/dashboard",
                        profileName = shown,
                        elements = listOf(CourseElement("home", href = "/dashboard")),
                    )
                val chunks = json.encodeToString(CourseSnapshot.serializer(), snapshot).chunked(1000)
                chunks.forEachIndexed { i, chunk ->
                    localBridge.messages.emit(
                        json.encodeToString(
                            CourseWireEvent.serializer(),
                            CourseWireEvent("courseChunk", session, "c", i, chunks.size, chunk),
                        ),
                    )
                    runCurrent()
                }
                val activity = controller.state.value.activity as PageActivity.Automation
                if (expected) {
                    assertNull(activity.progressProfile, "The saved person is signed in: confirmed without asking")
                } else {
                    assertEquals(
                        "Someone Else",
                        activity.progressProfile?.detectedProfileName,
                        "Someone else: still asked",
                    )
                }
                controller.stop()
                runCurrent()
            }
        }

    @Test
    fun `chosen profile unlocks username-less questions and each mode controls answering and submission`() = runTest {
        for (mode in AssessmentMode.entries) {
            val localBridge = FakeBridge()
            val account = com.amc.autopilot.database.room.learning.LearningAccount("sagarmeinyog:user", "Saved user", 1)
            val records = mutableMapOf<String, com.amc.autopilot.database.room.learning.LearningRecord>()
            val repository = object : CourseProgressRepository {
                override val available = true
                override fun accounts() = kotlinx.coroutines.flow.flowOf(listOf(account))
                override suspend fun records(account: String) = records.values.filter { it.account == account }
                override suspend fun save(
                    account: com.amc.autopilot.database.room.learning.LearningAccount,
                    rows: List<com.amc.autopilot.database.room.learning.LearningRecord>,
                ) {
                    rows.forEach {
                        records[it.key] =
                            it
                    }
                }
            }
            val store = object : CourseAnswerBankStore {
                override suspend fun load() =
                    testBank("""{"Wellness":[{"question":"Known?","options":["A","B"],"answer":"B"}]}""")
            }
            val controller =
                PageController(
                    FakeDesktop(), localBridge, MutableStateFlow(AppPreferences()), backgroundScope,
                    FakeRunHistory(), {
                        currentTime
                    }, { "profile-$mode" }, answerBankStore = store, progressRepository = repository,
                )
            runCurrent()
            assertNull(
                controller.start(
                    CourseAutomationRoutine(
                        "r",
                        "Course",
                        waitAfterClickMillis = 0,
                        answerAssessments = true,
                        assessmentMode = mode,
                        learningOrder = LearningOrder.VideosFirst,
                    ),
                ),
            )
            runCurrent()
            fun command() = Json.decodeFromString(HelperCommand.serializer(), localBridge.published.last())
            val session = command().courseAutomation!!.session
            assertNull(
                (controller.state.value.activity as PageActivity.Automation).progressProfile,
                "The picker waits for the SMY page",
            )
            assertNull(command().courseAutomation!!.action)
            var index = 0
            suspend fun send(snapshot: CourseSnapshot) {
                val chunks = json.encodeToString(CourseSnapshot.serializer(), snapshot).chunked(1000)
                val id = "sample-${++index}"
                chunks.forEachIndexed { i, chunk ->
                    localBridge.messages.emit(
                        json.encodeToString(
                            CourseWireEvent.serializer(),
                            CourseWireEvent("courseChunk", session, id, i, chunks.size, chunk),
                        ),
                    )
                    runCurrent()
                }
            }
            suspend fun acknowledge() {
                val action = command().courseAutomation!!.action!!
                localBridge.messages.emit(
                    json.encodeToString(
                        CourseWireEvent.serializer(),
                        CourseWireEvent("courseAction", session, request = action.request, success = true),
                    ),
                )
                runCurrent()
            }
            send(CourseSnapshot(session, "doc", "/dashboard"))
            val request = (controller.state.value.activity as PageActivity.Automation).progressProfile!!
            assertEquals(account, request.profiles.single(), "Show picker once the SMY page is found")
            assertNull(command().courseAutomation!!.action)
            controller.confirmProgressProfile(request.token, account.key)
            runCurrent()
            val question = CourseQuestion("q0", "Known?", listOf(CourseOption("a", "A"), CourseOption("b", "B")))
            val snapshot = CourseSnapshot(
                session,
                "doc",
                "/dashboard/courses/module/test/active",
                elements = listOf(
                    CourseElement("submit", label = "Submit Assessment"),
                    CourseElement("confirm", label = "End Test"),
                    CourseElement("home", href = "/dashboard"),
                ),
                assessment = CourseAssessment("Wellness", listOf(question), submit = "submit", totalQuestions = 1),
            )
            send(snapshot)
            assertNull((controller.state.value.activity as PageActivity.Automation).progressProfile)
            if (mode !=
                AssessmentMode.Manual
            ) {
                assertEquals("assessmentAnswer", command().courseAutomation!!.action?.kind)
                acknowledge()
            } else {
                assertNull(command().courseAutomation!!.action)
            }
            val selected = snapshot.copy(
                assessment = snapshot.assessment!!.copy(
                    questions = listOf(
                        question.copy(
                            options = question.options.map {
                                it.copy(
                                    selected =
                                    it.id == "b",
                                )
                            },
                        ),
                    ),
                ),
            )
            send(selected)
            when (mode) {
                AssessmentMode.Automatic -> assertEquals("assessmentSubmit", command().courseAutomation!!.action?.kind)

                AssessmentMode.Review -> {
                    assertNull(command().courseAutomation!!.action)
                    val approval = (controller.state.value.activity as PageActivity.Automation).approval!!
                    assertEquals(CourseApprovalKind.SubmitAssessment, approval.kind)
                    controller.approveAssessment(approval.token)
                    runCurrent()
                    send(selected)
                    assertEquals("assessmentSubmit", command().courseAutomation!!.action?.kind)
                }

                AssessmentMode.Manual -> {
                    assertNull(command().courseAutomation!!.action)
                    assertNull((controller.state.value.activity as PageActivity.Automation).approval)
                }
            }
            if (mode != AssessmentMode.Manual) {
                acknowledge()
                send(selected.copy(assessment = selected.assessment!!.copy(confirmSubmit = "confirm")))
                assertEquals("assessmentConfirmSubmit", command().courseAutomation!!.action?.kind)
                acknowledge()
            }
            send(
                selected.copy(
                    path = "/dashboard/courses/module/assessment/result/result",
                    assessment = CourseAssessment("Wellness", result = "passed"),
                ),
            )
            assertTrue(
                records.values.any {
                    it.account == account.key && it.kind == "assessment" && it.status == "passed"
                },
            )
            assertTrue(records.values.none { it.account != account.key })
            controller.stop()
            runCurrent()
        }
    }

    @Test
    fun `automatic open assessment flows through extension inventory to answer command`() = runTest {
        val store = object : CourseAnswerBankStore {
            override suspend fun load() =
                testBank("""{"Wellness":[{"question":"Known?","options":["A","B"],"answer":"B"}]}""")
        }
        val controller = PageController(
            desktop,
            bridge,
            MutableStateFlow(AppPreferences()),
            backgroundScope,
            history,
            { currentTime },
            { "resume" },
            answerBankStore = store,
        )
        runCurrent()
        assertNull(
            controller.start(
                CourseAutomationRoutine(
                    "auto",
                    "Course",
                    waitAfterClickMillis = 0,
                    answerAssessments = true,
                    assessmentMode = AssessmentMode.Automatic,
                ),
            ),
        )
        runCurrent()
        val session = lastCommand().courseAutomation!!.session
        val snapshot = CourseSnapshot(
            session,
            "test-doc",
            "/dashboard/courses/abc/test/active",
            assessment = CourseAssessment(
                "Wellness",
                listOf(
                    CourseQuestion(
                        "q0",
                        "Known?",
                        listOf(CourseOption("a", "A"), CourseOption("b", "B")),
                    ),
                ),
                totalQuestions = 1,
            ),
        )
        val chunks = json.encodeToString(CourseSnapshot.serializer(), snapshot).chunked(1000)
        chunks.forEachIndexed { index, chunk ->
            bridge.messages.emit(
                json.encodeToString(
                    CourseWireEvent.serializer(),
                    CourseWireEvent("courseChunk", session, "resumed-snapshot", index, chunks.size, chunk),
                ),
            )
            runCurrent()
        }
        val action = lastCommand().courseAutomation!!.action!!
        assertEquals("assessmentAnswer", action.kind)
        assertEquals("b", action.element)
        assertNull((controller.state.value.activity as PageActivity.Automation).approval)
        controller.stop()
        runCurrent()
    }

    @Test
    fun `given unmatched assessment questions then alert once per question show status and never guess`() = runTest {
        val store = object : CourseAnswerBankStore {
            override suspend fun load() =
                testBank("""{"Wellness":[{"question":"Known?","options":["A","B"],"answer":"B"}]}""")
        }
        val preferences = MutableStateFlow(AppPreferences())
        val controller =
            PageController(desktop, bridge, preferences, backgroundScope, history, {
                currentTime
            }, { "run" }, answerBankStore = store)
        runCurrent()
        controller.start(CourseAutomationRoutine("auto", "Course", waitAfterClickMillis = 0, answerAssessments = true))
        runCurrent()
        val session = lastCommand().courseAutomation!!.session
        var snapshotNumber = 0
        suspend fun send(snapshot: CourseSnapshot) {
            val encoded = json.encodeToString(CourseSnapshot.serializer(), snapshot)
            val chunks = encoded.chunked(1000)
            val id = "snapshot-${++snapshotNumber}"
            chunks.forEachIndexed { index, chunk ->
                bridge.messages.emit(
                    json.encodeToString(
                        CourseWireEvent.serializer(),
                        CourseWireEvent("courseChunk", session, id, index, chunks.size, chunk),
                    ),
                )
                runCurrent()
            }
        }
        val course = CourseSnapshot(
            session,
            "doc",
            "/dashboard/courses/abc",
            elements = listOf(
                CourseElement("title", tag = "a", label = "Wellness", href = "/dashboard/courses/abc"),
                CourseElement("done", label = "Rewatch video", context = "Part:1 Completed"),
                CourseElement("assessment", label = "Assessment"),
            ),
        )
        send(course)
        advanceTimeBy(2000)
        send(course)
        val startApproval = (controller.state.value.activity as PageActivity.Automation).approval
        assertEquals(CourseApprovalKind.StartAssessment, startApproval?.kind)
        assertEquals(1, desktop.alerts, "An approval rings once (owner request, 4 December 2026)")
        controller.approveAssessment(requireNotNull(startApproval).token)
        runCurrent()
        send(course)
        val action = lastCommand().courseAutomation!!.action!!
        bridge.messages.emit(
            json.encodeToString(
                CourseWireEvent.serializer(),
                CourseWireEvent("courseAction", session, request = action.request, success = true),
            ),
        )
        runCurrent()
        // A manually selected answer opens the save-to-bank dialog, but must not suppress the
        // audible missing-answer warning.
        val question =
            CourseQuestion(
                "q0",
                "Unknown question?",
                listOf(CourseOption("a", "A"), CourseOption("b", "B", selected = true)),
            )
        val test = course.copy(
            path = "/dashboard/courses/abc/test/test1",
            assessment = CourseAssessment("Wellness", listOf(question), totalQuestions = 1),
        )
        send(test)
        assertEquals(2, desktop.alerts)
        assertNotNull((controller.state.value.activity as PageActivity.Automation).manualAnswer)
        assertEquals(
            "No saved answer. Answer it in Chrome.",
            (controller.state.value.activity as PageActivity.Automation).detail,
        )
        assertEquals("Unknown question?", (controller.state.value.activity as PageActivity.Automation).context.question)
        assertTrue((controller.state.value.activity as PageActivity.Automation).detailIsAlert)
        assertNull(lastCommand().courseAutomation!!.action)
        send(test)
        assertEquals(2, desktop.alerts, "Repeated inventories must not beep continuously")
        advanceTimeBy(6000)
        runCurrent()
        assertEquals(
            "No saved answer. Answer it in Chrome.",
            (controller.state.value.activity as PageActivity.Automation).detail,
            "A missing page update must not hide an unanswered-question warning",
        )
        assertEquals("Unknown question?", (controller.state.value.activity as PageActivity.Automation).context.question)
        send(
            test.copy(
                assessment = test.assessment!!.copy(
                    questions = listOf(question.copy(id = "rerendered", options = question.options.reversed())),
                ),
            ),
        )
        assertEquals(
            2,
            desktop.alerts,
            "Recreated controls and reordered options are still the same unanswered question",
        )
        advanceTimeBy(23_999)
        runCurrent()
        assertEquals(2, desktop.alerts, "No reminder before 30 seconds")
        advanceTimeBy(1)
        runCurrent()
        assertEquals(3, desktop.alerts, "Reminder at 30 seconds without a new inventory")
        preferences.value = preferences.value.copy(assessmentSoundsEnabled = false)
        runCurrent()
        advanceTimeBy(90_000)
        runCurrent()
        assertEquals(3, desktop.alerts, "Muted settings suppress reminders")
        preferences.value = preferences.value.copy(assessmentSoundsEnabled = true)
        advanceTimeBy(100)
        runCurrent()
        assertEquals(4, desktop.alerts)
        send(
            test.copy(
                assessment = test.assessment!!.copy(
                    questions = listOf(question.copy(id = "q1", text = "Another unknown?")),
                ),
            ),
        )
        assertEquals(5, desktop.alerts)
        desktop.alertFails = true
        val audioFailure = test.copy(
            assessment = test.assessment.copy(
                questions = listOf(question.copy(id = "q2", text = "Needs another answer?")),
            ),
        )
        send(audioFailure)
        assertEquals(6, desktop.alerts)
        assertEquals(
            "Sound unavailable. Check the audio output.",
            (controller.state.value.activity as PageActivity.Automation).note,
        )
        assertEquals(
            "No saved answer. Answer it in Chrome.",
            (controller.state.value.activity as PageActivity.Automation).detail,
        )
        send(audioFailure)
        assertEquals(6, desktop.alerts)
        assertEquals(
            "Sound unavailable. Check the audio output.",
            (controller.state.value.activity as PageActivity.Automation).note,
        )
        assertEquals(
            "No saved answer. Answer it in Chrome.",
            (controller.state.value.activity as PageActivity.Automation).detail,
        )
        controller.stop()
        runCurrent()
        send(test)
        assertEquals(6, desktop.alerts, "Stopped sessions cannot trigger alerts")
    }

    @Test
    fun `given course automation when a snapshot arrives then it commands a target and stop immediately revokes the session`() =
        runTest {
            val controller = controller()
            assertNull(controller.start(CourseAutomationRoutine("auto", "Automatic course", playbackSpeed = 2.0)))
            runCurrent()
            val session = lastCommand().courseAutomation!!.session
            advanceTimeBy(5100)
            runCurrent()
            assertEquals(
                "Looking for the Sagar Mein Yog page. Open it in Chrome.",
                (controller.state.value.activity as PageActivity.Automation).detail,
            )
            assertEquals(1.0, lastCommand().courseAutomation!!.playbackSpeed)
            assertFalse(lastCommand().course)
            assertFalse(lastCommand().autoRun)
            val snapshot =
                CourseSnapshot(
                    session,
                    "doc",
                    "/dashboard/courses/abc",
                    elements = listOf(CourseElement("watch", label = "Watch video", context = "Part 1 Not started")),
                )
            val encoded = json.encodeToString(CourseSnapshot.serializer(), snapshot)
            encoded.chunked(1000).forEachIndexed { index, chunk ->
                bridge.messages.emit(
                    json.encodeToString(
                        CourseWireEvent.serializer(),
                        CourseWireEvent("courseChunk", session, "snapshot", index, encoded.chunked(1000).size, chunk),
                    ),
                )
                runCurrent()
            }
            assertEquals("watch", lastCommand().courseAutomation?.action?.element)
            assertFalse(
                (controller.state.value.activity as PageActivity.Automation).detail.contains(
                    "Waiting for the course page",
                ),
            )
            bridge.messages.emit(
                json.encodeToString(
                    CourseWireEvent.serializer(),
                    CourseWireEvent(
                        "courseAction",
                        session,
                        request = lastCommand().courseAutomation!!.action!!.request,
                        success = true,
                    ),
                ),
            )
            runCurrent()
            assertTrue(controller.stop())
            assertNull(lastCommand().courseAutomation)
            runCurrent()
            assertFalse(lastCommand().enabled)
            assertEquals(1, history.records.value.single().clicks)
        }

    @Test
    fun `given a course run that stops moving then reload the tab once and continue on the new page`() = runTest {
        val controller = controller()
        assertNull(controller.start(CourseAutomationRoutine("auto", "Course", waitAfterClickMillis = 0)))
        runCurrent()
        val session = lastCommand().courseAutomation!!.session
        var sent = 0
        suspend fun send(snapshot: CourseSnapshot) {
            val chunks = json.encodeToString(CourseSnapshot.serializer(), snapshot).chunked(1000)
            val id = "snapshot-${++sent}"
            chunks.forEachIndexed { index, chunk ->
                bridge.messages.emit(
                    json.encodeToString(
                        CourseWireEvent.serializer(),
                        CourseWireEvent("courseChunk", session, id, index, chunks.size, chunk),
                    ),
                )
                runCurrent()
            }
        }
        val watch =
            CourseElement(
                "watch",
                label = "Watch video",
                href = "/dashboard/courses/abc/def",
                context = "Part:1 Not Started",
            )
        val page = CourseSnapshot(session, "spa", "/dashboard/courses/abc", elements = listOf(watch))
        send(page)
        assertEquals("watch", lastCommand().courseAutomation!!.action?.element)
        // The reply to that click never arrives (it was lost), so the document is blocked: this used to
        // stay put until someone refreshed the page by hand.
        advanceTimeBy(16_000)
        send(page)
        assertNull(lastCommand().courseAutomation!!.action)
        assertEquals(0, lastCommand().courseAutomation!!.reloadPageRequest)
        advanceTimeBy(4 * 60_000L)
        runCurrent()
        assertEquals(
            0,
            lastCommand().courseAutomation!!.reloadPageRequest,
            "No reload before 5 minutes without progress",
        )
        advanceTimeBy(45_000)
        runCurrent()
        val request = lastCommand().courseAutomation!!.reloadPageRequest
        assertTrue(request > 0, "No progress for 5 minutes on a module page asks the extension to reload the tab")

        bridge.messages.emit(
            json.encodeToString(
                CourseWireEvent.serializer(),
                CourseWireEvent("smyPageReloaded", session, request = request, success = true),
            ),
        )
        runCurrent()
        assertEquals(0, lastCommand().courseAutomation!!.reloadPageRequest)
        send(page.copy(document = "after-reload"))
        assertEquals("watch", lastCommand().courseAutomation!!.action?.element)
        assertEquals(
            "after-reload",
            lastCommand().courseAutomation!!.action?.document,
            "Actions go only to the page now showing",
        )
        controller.stop()
        runCurrent()
    }

    @Test
    fun `given a course run that waits for an approval then it is never reloaded`() = runTest {
        val controller = controller()
        assertNull(controller.start(CourseAutomationRoutine("auto", "Course", answerAssessments = true)))
        runCurrent()
        val session = lastCommand().courseAutomation!!.session
        val failed =
            CourseSnapshot(
                session,
                "result-doc",
                "/dashboard/courses/abc/assessment/result/result1",
                elements = listOf(CourseElement("retry", label = "Re-attempt")),
                assessment = CourseAssessment("Wellness", result = "failed", retry = "retry"),
            )
        val chunks = json.encodeToString(CourseSnapshot.serializer(), failed).chunked(1000)
        chunks.forEachIndexed { index, chunk ->
            bridge.messages.emit(
                json.encodeToString(
                    CourseWireEvent.serializer(),
                    CourseWireEvent("courseChunk", session, "s", index, chunks.size, chunk),
                ),
            )
            runCurrent()
        }
        assertNotNull((controller.state.value.activity as PageActivity.Automation).failure)
        advanceTimeBy(600_000)
        runCurrent()
        assertEquals(0, lastCommand().courseAutomation!!.reloadPageRequest)
        controller.stop()
        runCurrent()
    }

    private fun TestScope.found(label: String?) {
        val body = if (label == null) """{"type":"found","label":null}""" else """{"type":"found","label":"$label"}"""
        bridge.messages.tryEmit(body)
        runCurrent()
    }

    private fun TestScope.press(key: HotKey) {
        desktop.keys.tryEmit(key)
        runCurrent()
    }

    private fun TestScope.page(
        atBottom: Boolean,
        signature: String? = "a",
        focused: Boolean = true,
        video: String = "none",
    ) {
        val quoted = if (signature == null) "null" else "\"$signature\""
        bridge.messages.tryEmit(
            """{"type":"page","focused":$focused,"atBottom":$atBottom,"signature":$quoted,"video":"$video"}""",
        )
        runCurrent()
    }

    private fun scrollRoutine(rounds: Int = 3, watchVideos: Boolean = true) =
        ScrollClickRoutine("s", "Next pages", ClickPoint(SPOT.x, SPOT.y), rounds = rounds, watchVideos = watchVideos)

    private fun TestScope.startedRun(rounds: Int = 3): PageController {
        val controller = controller()
        assertNull(controller.start(scrollRoutine(rounds)))
        runCurrent()
        return controller
    }

    private fun TestScope.finish(controller: PageController) {
        controller.stop()
        runCurrent()
    }

    private class RecordingLog : com.amc.shared.live.LiveLog {
        override val entries = MutableStateFlow<List<com.amc.shared.live.LiveEntry>>(emptyList())
        override val isRecording = true
        override fun add(source: com.amc.shared.live.LiveSource, text: String) {
            entries.value = entries.value + com.amc.shared.live.LiveEntry(entries.value.size.toLong(), 0, source, text)
        }
        override fun clear() = Unit
    }

    @Test
    fun `given developer mode when automation runs then the log shows commands and messages`() = runTest {
        val live = RecordingLog()
        val controller =
            PageController(desktop, bridge, MutableStateFlow(AppPreferences()), backgroundScope, history, {
                currentTime
            }, { "run" }, live)
        runCurrent()
        controller.start(helper)
        found("Next")
        press(HotKey.F8)
        finish(controller)
        val texts = live.entries.value.map { it.text }
        assertTrue(texts.any { it.startsWith("→ ") && "\"enabled\":true" in it }, "The command sent to Chrome")
        assertTrue(texts.any { it == "← {\"type\":\"found\",\"label\":\"Next\"}" }, "The message heard from Chrome")
        assertTrue("Started Course pages (Sagar Mein Yog automation)" in texts)
        assertEquals(0, lastCommand().advance, "Removed helper key must never click")
        assertTrue(texts.any { it.startsWith("Ended Course pages") })
    }

    // Nothing running

    @Test
    fun `given no routine running when launched then the extension is told to do nothing`() = runTest {
        controller()
        assertFalse(lastCommand().enabled)
    }

    @Test
    fun `given no routine running when the page keys are pressed then nothing happens`() = runTest {
        val controller = controller()
        found("Next")
        press(HotKey.F8)
        press(HotKey.F9)
        assertEquals(0, lastCommand().advance)
        assertFalse(controller.state.value.isScrolling)
    }

    @Test
    fun `given Chrome isn't connected when a routine is started then it explains and doesn't start`() = runTest {
        bridge.connected.value = false
        val controller = controller()
        assertNotNull(controller.start(helper))
        assertNotNull(controller.start(scrollRoutine()))
        assertNull(controller.state.value.activity)
    }

    @Test
    fun `given the link couldn't start when a routine is started then that's the reason given`() = runTest {
        bridge.problem.value = "Port 47613 is in use by another app."
        val controller = controller()
        assertEquals("Port 47613 is in use by another app.", controller.start(helper))
        assertNull(controller.state.value.activity)
    }

    @Test
    fun `given no input permission when started then scroll and click refuses but the page helper doesn't need it`() =
        runTest {
            desktop.inputAccess = InputAccess.NeedsPermission
            val controller = controller()
            assertNotNull(controller.start(scrollRoutine()))
            assertNull(controller.start(helper))
            finish(controller)
        }

    @Test
    fun `given a routine running when another is started then it's ignored`() = runTest {
        val controller = controller()
        controller.start(helper)
        controller.start(scrollRoutine())
        runCurrent()
        assertTrue(controller.state.value.activity is PageActivity.Automation)
        finish(controller)
    }

    // Page helper routine

    @Test
    fun `given a lost connection when shown then nothing counts as highlighted`() = runTest {
        val controller = controller()
        found("Next")
        assertEquals("Next", controller.state.value.foundLabel)
        bridge.connected.value = false
        runCurrent()
        assertNull(controller.state.value.foundLabel)
    }

    @Test
    fun `given malformed or unknown messages when received then they're ignored`() = runTest {
        val controller = controller()
        listOf("not json", "{}", """{"type":"other"}""").forEach { bridge.messages.tryEmit(it) }
        runCurrent()
        assertNull(controller.state.value.foundLabel)
        assertEquals(0, desktop.alerts)
    }

    // Course helper routine

    @Test
    fun `given a run starts when no page has reported then Chrome is brought forward and it's reading the page`() =
        runTest {
            val controller = startedRun()
            advanceTimeBy(1_000)
            assertEquals(listOf(BROWSER_APP_NAME), desktop.broughtForward)
            assertEquals(
                ScrollClickPhase.ReadingPage,
                (controller.state.value.activity as PageActivity.ScrollClick).progress.phase,
            )
            assertTrue(desktop.clicks.isEmpty())
            finish(controller)
        }

    @Test
    fun `given a run when started then it scrolls and tells the extension and doesn't click before the bottom`() =
        runTest {
            val controller = startedRun()
            assertTrue(lastCommand().scrolling)
            assertTrue(lastCommand().autoRun)
            assertTrue(lastCommand().watchVideos)
            page(atBottom = false)
            advanceTimeBy(60_000)
            assertTrue(desktop.clicks.isEmpty())
            finish(controller)
        }

    @Test
    fun `given the bottom when it holds then one click lands on the spot and scrolling pauses`() = runTest {
        val controller = startedRun()
        page(atBottom = true)
        advanceTimeBy(1_000)
        assertTrue(desktop.clicks.isEmpty())
        advanceTimeBy(1_200)
        assertEquals(listOf<ScreenPoint?>(SPOT), desktop.clicks)
        assertFalse(lastCommand().scrolling)
        finish(controller)
    }

    @Test
    fun `given the page changes after each click when rounds run out then it finishes and records the run by name`() =
        runTest {
            val controller = startedRun(rounds = 2)
            page(atBottom = true, signature = "one")
            advanceTimeBy(2_200)
            page(atBottom = false, signature = null)
            advanceTimeBy(200)
            assertTrue(lastCommand().scrolling, "It scrolls again on the new page")
            page(atBottom = true, signature = "two")
            advanceTimeBy(2_200)
            runCurrent()

            assertEquals(2, desktop.clicks.size)
            assertNull(controller.state.value.activity)
            assertFalse(lastCommand().autoRun)
            val record = history.added.single()
            assertEquals(RunOutcome.Completed, record.outcome)
            assertEquals("Next pages", record.routineName)
        }

    @Test
    fun `given several steps when the bottom is reached then they're clicked in order each after its wait and with its button`() =
        runTest {
            val routine = ScrollClickRoutine(
                "s",
                "Next pages",
                rounds = 1,
                points = listOf(
                    ClickPoint(1, 1, 0, PointerButton.Left, "Play"),
                    ClickPoint(2, 2, 1_000, PointerButton.Right, "Next"),
                ),
            )
            val buttons = mutableListOf<PointerButton>()
            val controller = PageController(
                object : DesktopAutomation by desktop {
                    override val pointer = object : PointerDevice by desktop.pointer {
                        override fun click(at: ScreenPoint?, button: PointerButton, count: Int): Boolean {
                            buttons += button
                            return desktop.pointer.click(at, button, count)
                        }
                    }
                },
                bridge,
                MutableStateFlow(AppPreferences()),
                backgroundScope,
                history,
                { currentTime },
                { "run" },
            )
            runCurrent()
            controller.start(routine)
            runCurrent()
            page(atBottom = true)
            advanceTimeBy(2_200)
            assertEquals(
                listOf<ScreenPoint?>(ScreenPoint(1, 1)),
                desktop.clicks,
                "The first step clicks once the page settles",
            )
            advanceTimeBy(500)
            assertEquals(1, desktop.clicks.size, "The second waits its second")
            advanceTimeBy(600)
            runCurrent()
            assertEquals(listOf<ScreenPoint?>(ScreenPoint(1, 1), ScreenPoint(2, 2)), desktop.clicks)
            assertEquals(listOf(PointerButton.Left, PointerButton.Right), buttons)
            assertEquals(RunOutcome.Completed, history.added.single().outcome)
        }

    @Test
    fun `given a button step when its button is clicked in Chrome then the run goes on without moving the pointer`() =
        runTest {
            val routine = ScrollClickRoutine(
                "s",
                "Lessons",
                rounds = 1,
                points = listOf(ClickPoint(0, 0, 0, null, "Back", text = "Back to Course")),
            )
            val controller = controller()
            controller.start(routine)
            runCurrent()
            page(atBottom = true)
            advanceTimeBy(2_200)
            assertEquals("Back to Course", lastCommand().clickText)
            val request = lastCommand().clickRequest
            assertTrue(request > 0)
            assertTrue(desktop.clicks.isEmpty(), "A button step doesn't click through the pointer")

            bridge.messages.tryEmit("""{"type":"textClicked","request":$request,"label":"Back to Course"}""")
            runCurrent()
            advanceTimeBy(100)
            runCurrent()
            assertEquals(null, lastCommand().clickText, "Asked once, then cleared")
            assertEquals(RunOutcome.Completed, history.added.single().outcome)
            assertEquals(1, history.added.single().clicks)
        }

    @Test
    fun `given a button that never appears when waited for then the run stops and says so`() = runTest {
        val routine =
            ScrollClickRoutine(
                "s",
                "Lessons",
                rounds = 1,
                points = listOf(ClickPoint(0, 0, 0, null, "Back", text = "Back to Course")),
            )
        val controller = controller()
        controller.start(routine)
        runCurrent()
        page(atBottom = true)
        advanceTimeBy(2_200 + 30_100)
        runCurrent()
        assertNull(controller.state.value.activity)
        assertEquals(RunOutcome.ButtonNotFound, history.added.single().outcome)
        assertEquals(null, lastCommand().clickText)
    }

    @Test
    fun `given a click report for an older request when heard then it isn't taken for the current one`() = runTest {
        val routine =
            ScrollClickRoutine(
                "s",
                "Lessons",
                rounds = 1,
                points = listOf(ClickPoint(0, 0, 0, null, "Back", text = "Back to Course")),
            )
        val controller = controller()
        controller.start(routine)
        runCurrent()
        page(atBottom = true)
        advanceTimeBy(2_200)
        bridge.messages.tryEmit("""{"type":"textClicked","request":0,"label":"Back to Course"}""")
        advanceTimeBy(1_000)
        assertTrue(controller.state.value.activity != null, "Still waiting for its own request")
        finish(controller)
    }

    @Test
    fun `given a click that changes nothing when time passes then it stops instead of clicking again`() = runTest {
        val controller = startedRun()
        page(atBottom = true, signature = "same")
        advanceTimeBy(18_200)
        runCurrent()
        assertEquals(1, desktop.clicks.size)
        assertNull(controller.state.value.activity)
        assertEquals(RunOutcome.PageUnchanged, history.added.single().outcome)
    }

    @Test
    fun `given another app in front when at the bottom then it never clicks and goes on when Chrome returns`() =
        runTest {
            val controller = startedRun()
            page(atBottom = true, focused = false)
            advanceTimeBy(60_000)
            assertTrue(desktop.clicks.isEmpty())
            // Scrolling went on in the background; only the screen-spot click asks for the page in front, once.
            assertTrue(lastCommand().frontRequest > 0, "Asks the extension to bring the page forward")
            val asked = lastCommand().frontRequest
            advanceTimeBy(10_000)
            assertEquals(asked, lastCommand().frontRequest)
            page(atBottom = true, focused = true)
            advanceTimeBy(2_200)
            assertEquals(1, desktop.clicks.size)
            finish(controller)
        }

    @Test
    fun `given a video playing at the bottom then it never clicks until the video ends`() = runTest {
        val controller = startedRun()
        page(atBottom = true, video = "playing")
        advanceTimeBy(600_000)
        assertTrue(desktop.clicks.isEmpty())
        page(atBottom = true)
        advanceTimeBy(2_200)
        assertEquals(1, desktop.clicks.size)
        finish(controller)
    }

    @Test
    fun `given the pointer moved by hand after a click when checked then the run stops`() = runTest {
        val controller = startedRun()
        page(atBottom = true)
        advanceTimeBy(2_200)
        desktop.position = ScreenPoint(SPOT.x + 50, SPOT.y)
        advanceTimeBy(100)
        runCurrent()
        assertNull(controller.state.value.activity)
        assertEquals(RunOutcome.PointerMoved, history.added.single().outcome)
    }

    @Test
    fun `given the pointer in a screen corner when checked then the run stops before any click`() = runTest {
        val controller = startedRun()
        desktop.corners = setOf(ScreenPoint(0, 0))
        desktop.position = ScreenPoint(0, 0)
        page(atBottom = true)
        advanceTimeBy(5_000)
        runCurrent()
        assertTrue(desktop.clicks.isEmpty())
        assertEquals(RunOutcome.ScreenCorner, history.added.single().outcome)
    }

    @Test
    fun `given the scroll key during a run when pressed then the run stops`() = runTest {
        val controller = startedRun()
        press(HotKey.F9)
        runCurrent()
        assertNull(controller.state.value.activity)
        assertFalse(lastCommand().scrolling)
        assertEquals(RunOutcome.StoppedByUser, history.added.single().outcome)
    }

    @Test
    fun `given a run when asked to stop then it reports there was one and afterwards that there isn't`() = runTest {
        val controller = startedRun()
        assertTrue(controller.stop())
        runCurrent()
        assertFalse(controller.stop())
    }

    @Test
    fun `given Chrome disconnects during a run when checked then the run stops and is recorded`() = runTest {
        val controller = startedRun()
        bridge.connected.value = false
        runCurrent()
        advanceTimeBy(100)
        runCurrent()
        assertNull(controller.state.value.activity)
        assertEquals(RunOutcome.BrowserDisconnected, history.added.single().outcome)
    }

    @Test
    fun `given a scroll and click run when the click key is pressed then it doesn't click a highlighted button`() =
        runTest {
            val controller = startedRun()
            found("Next")
            press(HotKey.F8)
            assertEquals(0, lastCommand().advance)
            finish(controller)
        }

    /**
     * One SMY assessment run up to a question the loaded bank has no answer for, which the person answered in Chrome
     * ([AssessmentPrompt.pick]). [stored] is what the bank file already holds for that question, unknown to the run.
     */
    private inner class AssessmentPrompt(
        private val scope: TestScope,
        private val stored: String? = null,
        private val refuses: Boolean = false,
        mode: AssessmentMode = AssessmentMode.Automatic,
    ) {
        val saved = mutableListOf<ReviewedAnswer>()
        private var loads = 0
        private val store = object : CourseAnswerBankStore {
            override suspend fun load(): CourseAnswerBank? {
                val known = """{"question":"Known?","options":["A","B"],"answer":"B"}"""
                // The entry the run never saw: it appears only after the run loaded its bank.
                val other = stored?.takeIf { loads++ > 0 }
                    ?.let { """,{"question":"New?","options":["C","D"],"answer":"$it"}""" }.orEmpty()
                return testBank("""{"Wellness":[$known$other]}""")
            }

            override suspend fun saveConfirmed(module: String, answers: List<ReviewedAnswer>): AnswerBankSaveResult {
                val review = answers.single()
                return if (refuses || (stored != null && review.previousAnswer != stored)) {
                    AnswerBankSaveResult.Conflict
                } else {
                    saved += review
                    AnswerBankSaveResult.Saved(load()!!)
                }
            }
        }
        val controller = PageController(
            desktop,
            bridge,
            MutableStateFlow(AppPreferences()),
            scope.backgroundScope,
            history,
            { scope.currentTime },
            { "prompt" },
            answerBankStore = store,
        )
        private var session = ""
        private var sequence = 0

        val activity get() = controller.state.value.activity as PageActivity.Automation
        val action get() = lastCommand().courseAutomation!!.action

        val first = CourseQuestion("q0", "Known?", listOf(CourseOption("a", "A"), CourseOption("b", "B", true)))
        val second = CourseQuestion("q1", "New?", listOf(CourseOption("c", "C"), CourseOption("d", "D")))

        fun picked(question: CourseQuestion, id: String) =
            question.copy(options = question.options.map { it.copy(selected = it.id == id) })

        fun page(question: CourseQuestion, last: Boolean = false, confirm: Boolean = false) = CourseSnapshot(
            session,
            "doc",
            "/dashboard/courses/abc/test/active",
            elements = listOf(
                CourseElement("next", label = "Next"),
                CourseElement("submit", label = "Submit Assessment"),
                CourseElement("confirm", label = "End Test"),
            ),
            assessment = CourseAssessment(
                "Wellness",
                listOf(question),
                next = if (last) null else "next",
                submit = if (last) "submit" else null,
                confirmSubmit = if (confirm) "confirm" else null,
                totalQuestions = 2,
            ),
        )

        init {
            scope.runCurrent()
            assertNull(
                controller.start(
                    CourseAutomationRoutine(
                        "r",
                        "Course",
                        waitAfterClickMillis = 0,
                        answerAssessments = true,
                        assessmentMode = mode,
                    ),
                ),
            )
            scope.runCurrent()
            session = lastCommand().courseAutomation!!.session
        }

        suspend fun send(snapshot: CourseSnapshot) {
            val chunks = json.encodeToString(CourseSnapshot.serializer(), snapshot).chunked(1000)
            val id = "snapshot-${++sequence}"
            chunks.forEachIndexed { index, chunk ->
                bridge.messages.emit(
                    json.encodeToString(
                        CourseWireEvent.serializer(),
                        CourseWireEvent("courseChunk", session, id, index, chunks.size, chunk),
                    ),
                )
                scope.runCurrent()
            }
        }

        suspend fun acknowledge() {
            bridge.messages.emit(
                json.encodeToString(
                    CourseWireEvent.serializer(),
                    CourseWireEvent("courseAction", session, request = action!!.request, success = true),
                ),
            )
            scope.runCurrent()
        }

        /** Answers the first question from the bank, moves on, and picks [id] on the unknown second one. */
        suspend fun pick(id: String = "c") {
            send(page(first))
            assertEquals("assessmentNext", action?.kind)
            acknowledge()
            send(page(second, last = true))
            assertNull(action)
            send(page(picked(second, id), last = true))
        }
    }

    @Test
    fun `given the bank holds another answer when Save and continue then it is replaced and the run submits`() =
        runTest {
            val run = AssessmentPrompt(this, stored = "D")
            run.pick()
            assertNotNull(run.activity.manualAnswer, "The automatic save meets the other answer and asks")
            assertTrue(run.activity.answerSaveError!!.contains("“D”"), "The bank answer is shown")
            assertTrue(run.saved.isEmpty())

            run.controller.confirmManualAnswer(run.activity.manualAnswer!!.token, save = true)
            runCurrent()

            assertNull(run.activity.manualAnswer)
            assertEquals("D", run.saved.single().previousAnswer)
            assertEquals("C", run.saved.single().answer.answer)
            run.send(run.page(run.picked(run.second, "c"), last = true))
            assertEquals("assessmentSubmit", run.action?.kind)
            run.controller.stop()
        }

    @Test
    fun `given the answer cannot be saved when Save and continue then the run goes on with it`() = runTest {
        val run = AssessmentPrompt(this, refuses = true)
        run.pick()
        val request = run.activity.manualAnswer!!

        run.controller.confirmManualAnswer(request.token, save = true)
        runCurrent()

        assertNull(run.activity.manualAnswer, "A refused save never keeps the prompt open")
        assertFalse(run.activity.savingAnswer)
        run.send(run.page(run.picked(run.second, "c"), last = true))
        assertEquals("assessmentSubmit", run.action?.kind)
        assertTrue(
            run.activity.quizLog.any {
                it.problem &&
                    it.text ==
                    "The bank has a different answer to this question, so yours is used for this assessment only."
            },
            "The log says why the answer was not saved: ${run.activity.quizLog}",
        )
        run.controller.stop()
    }

    @Test
    fun `given a failed save then the log line names the reason`() {
        assertEquals(
            "The bank has a different answer (“D”), so yours is used for this assessment only.",
            unsavedAnswerLine(AnswerBankSaveResult.Conflict, "D"),
        )
        assertEquals(
            "The answer bank needs review first, so your answer is used for this assessment only.",
            unsavedAnswerLine(AnswerBankSaveResult.Invalid, null),
        )
        assertEquals(
            "Couldn't write the answer-bank file, so your answer is used for this assessment only.",
            unsavedAnswerLine(AnswerBankSaveResult.Unavailable, "D"),
        )
    }

    @Test
    fun `given the save prompt when Continue without saving then the run goes on and nothing is saved`() = runTest {
        val run = AssessmentPrompt(this, refuses = true)
        run.pick()

        run.controller.confirmManualAnswer(run.activity.manualAnswer!!.token, save = false)
        runCurrent()

        assertNull(run.activity.manualAnswer)
        assertTrue(run.saved.isEmpty())
        run.send(run.page(run.picked(run.second, "c"), last = true))
        assertEquals("assessmentSubmit", run.action?.kind)
        run.controller.stop()
    }

    @Test
    fun `given the person clicks Next while the prompt is open then it closes and the answer still counts`() = runTest {
        val run = AssessmentPrompt(this, refuses = true)
        run.send(run.page(run.second))
        run.send(run.page(run.picked(run.second, "c")))
        assertNotNull(run.activity.manualAnswer)

        // Chrome now shows the other question: the person moved on themselves.
        run.send(run.page(run.first.copy(id = "q1b"), last = true))

        assertNull(run.activity.manualAnswer)
        assertEquals("assessmentSubmit", run.action?.kind, "Both answers were seen selected")
        run.controller.stop()
    }

    @Test
    fun `given an answer from Chrome in Review mode when submission is approved then the app submits and confirms`() =
        runTest {
            val run = AssessmentPrompt(this, mode = AssessmentMode.Review)
            val answered = run.picked(run.second, "c")
            run.send(run.page(run.second))
            run.send(run.page(answered))
            assertNull(run.activity.manualAnswer, "Saved at once")
            run.send(run.page(answered))
            assertEquals("assessmentNext", run.action?.kind)
            run.acknowledge()
            run.send(run.page(run.first, last = true))
            val approval = run.activity.approval!!
            assertEquals(CourseApprovalKind.SubmitAssessment, approval.kind)

            run.controller.approveAssessment(approval.token)
            runCurrent()
            run.send(run.page(run.first, last = true))

            assertNull(run.activity.approval)
            assertEquals("assessmentSubmit", run.action?.kind)
            run.acknowledge()
            run.send(run.page(run.first, last = true, confirm = true))
            assertEquals("assessmentConfirmSubmit", run.action?.kind)
            run.controller.stop()
        }
}
