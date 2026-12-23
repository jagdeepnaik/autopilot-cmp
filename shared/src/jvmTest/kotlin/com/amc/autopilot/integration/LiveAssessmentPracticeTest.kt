package com.amc.autopilot.integration

import com.amc.autopilot.automation.UnsupportedDesktopAutomation
import com.amc.autopilot.localbridge.createLocalBridge
import com.amc.autopilot.network.AmcApiException
import com.amc.autopilot.network.KtorAmcApi
import com.amc.autopilot.platform.BROWSER_LINK_PORT
import com.amc.home.domain.AnswerBankSaveResult
import com.amc.home.domain.AssessmentMode
import com.amc.home.domain.CourseAnswer
import com.amc.home.domain.CourseAnswerBank
import com.amc.home.domain.CourseAnswerBankStore
import com.amc.home.domain.CourseAutomationRoutine
import com.amc.home.domain.PageActivity
import com.amc.home.domain.PageController
import com.amc.home.domain.ReviewedAnswer
import com.amc.home.domain.amc.AmcLiveAssessment
import com.amc.monitor.live.domain.LiveMonitor
import com.amc.monitor.live.domain.LiveQuestion
import com.amc.shared.amc.AmcAccount
import com.amc.shared.amc.AmcAdminResult
import com.amc.shared.amc.AmcMethod
import com.amc.shared.amc.AmcProblem
import com.amc.shared.amc.AmcRequests
import com.amc.shared.amc.AmcSync
import com.amc.shared.amc.AmcSyncState
import com.amc.shared.amc.NoAmcSync
import com.amc.shared.history.RunHistoryStore
import com.amc.shared.history.RunOutcome
import com.amc.shared.history.RunRecord
import com.amc.shared.preferences.AppPreferences
import com.sun.net.httpserver.HttpServer
import io.ktor.client.engine.cio.CIO
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.File
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.file.Files
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The rehearsal for live assessments: a practice page that imitates a Sagar Mein Yog assessment, the real extension
 * scripts in headless Chrome, the real runner, the real computer and phone clients and a real AMC, with each client's
 * connection cut or frozen on purpose. Opt-in, and only against an AMC on this computer with throwaway accounts: see
 * 30_HOW_AUTOPILOT_WORKS.md, "Practice assessment".
 */
class LiveAssessmentPracticeTest {
    private val started = System.currentTimeMillis()
    private fun note(text: String) = println("PRACTICE ${(System.currentTimeMillis() - started) / 1000}s $text")
    private fun bundled(name: String) =
        checkNotNull(javaClass.getResourceAsStream("/chrome-extension/$name")).bufferedReader().use { it.readText() }

    private fun waitUntil(description: String, seconds: Int = 90, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + seconds * 1_000L
        while (!condition()) {
            check(System.currentTimeMillis() < deadline) { "Timed out: $description" }
            Thread.sleep(50)
        }
        note(description)
    }

    /** One client's way to AMC. Cut: closed and refused. Frozen: open but nothing passes, like a lost network. */
    private class Link(private val target: Int) {
        private val server = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        private val sockets: MutableSet<Socket> = ConcurrentHashMap.newKeySet()

        @Volatile private var cut = false

        @Volatile private var frozen = false
        val url = "http://127.0.0.1:${server.localPort}"

        init {
            thread(isDaemon = true) {
                while (!server.isClosed) {
                    val client = runCatching { server.accept() }.getOrNull() ?: break
                    if (cut) {
                        client.close()
                        continue
                    }
                    val amc = runCatching { Socket("127.0.0.1", target) }.getOrNull()
                    if (amc == null) {
                        client.close()
                        continue
                    }
                    sockets += client
                    sockets += amc
                    pump(client, amc)
                    pump(amc, client)
                }
            }
        }

        private fun pump(from: Socket, to: Socket) = thread(isDaemon = true) {
            runCatching {
                val buffer = ByteArray(8_192)
                while (true) {
                    val count = from.getInputStream().read(buffer)
                    if (count < 0) break
                    while (frozen) Thread.sleep(50)
                    to.getOutputStream().apply {
                        write(buffer, 0, count)
                        flush()
                    }
                }
            }
            from.close()
            to.close()
            sockets -= from
            sockets -= to
        }

        fun cut() {
            cut = true
            sockets.forEach { runCatching { it.close() } }
        }
        fun freeze() {
            frozen = true
        }
        fun restore() {
            cut = false
            frozen = false
        }
        fun close() {
            cut()
            frozen = false
            server.close()
        }
    }

    private class Requests(url: String, private val token: String) : AmcRequests {
        private val api = KtorAmcApi(url, "practice", CIO.create())
        override suspend fun send(
            method: AmcMethod,
            path: List<String>,
            query: Map<String, String>,
            body: String?,
        ): AmcAdminResult<String> = try {
            AmcAdminResult.Done(api.request(token, method.name.uppercase(), path, query, body))
        } catch (
            cancelled: CancellationException,
        ) {
            throw cancelled
        } catch (error: Exception) {
            AmcAdminResult.Failed(
                when (error) {
                    is AmcApiException.Unauthorized -> AmcProblem.SignInNeeded
                    is AmcApiException.Forbidden -> AmcProblem.NotAllowed
                    is AmcApiException.Offline -> AmcProblem.Offline
                    is AmcApiException.RateLimited -> AmcProblem.RateLimited
                    is AmcApiException.NotFound -> AmcProblem.NotFound
                    is AmcApiException.Conflict -> AmcProblem.Conflict
                    is AmcApiException.Rejected -> AmcProblem.Invalid
                    else -> AmcProblem.ServerTrouble
                },
            )
        }
        override fun stream(path: List<String>) = api.stream(token, path)
    }

    private val total = 8

    private val stub get() = """
        const listeners = [];
        window.importScripts = () => {};
        Object.defineProperty(document, 'hasFocus', {value: () => true});
        window.chrome = {
          runtime: {id:'practice', getManifest:()=>(${bundled(
        "manifest.json",
    )}), getPlatformInfo() {}, onMessage:{addListener(l){listeners.push(l)}}, onStartup:{addListener(){}}, onInstalled:{addListener(){}},
            sendMessage(message){return new Promise(resolve => {let waiting=false; const sender={documentId:'practice-document',tab:{id:1,url:'https://sagarmeinyog.com'+location.pathname},frameId:0,url:'https://sagarmeinyog.com/dashboard'}; for(const l of listeners) waiting=l(message,sender,resolve)===true || waiting; if(!waiting) resolve();});}},
          tabs:{query:async()=>[{id:1}],get:async(id)=>({id,active:true,windowId:1,status:'complete'}),update:async()=>({}),sendMessage:async()=>null},
          windows:{get:async(id)=>({id,state:'normal'}),update:async()=>({}),getLastFocused:async()=>({id:1,focused:true}),onFocusChanged:{addListener(){}}},alarms:{create(){},onAlarm:{addListener(){}}}
        };
    """.trimIndent()

    // Question 1 is in the bank; the others are not. A person's click comes through /do.
    private val practice get() = """
        <div id="fixture"></div><script>
        function practiceReport(value) { fetch('/report?value=' + value); }
        function go(path) { history.pushState({}, '', path); show(); }
        const TEST = '/dashboard/courses/abc/test/attempt1', RESULT = '/dashboard/courses/abc/assessment/result/result1';
        let question = 1;
        function testPage() {
          const options = ['First', 'Second', 'Third', 'Fourth'].map((text, index) =>
            '<label><input type="radio" name="q' + question + '" data-index="' + index + '" onclick="practiceReport(\'answer-' + question + '-' + index + '\')"><span>' + text + ' ' + question + '</span></label>').join('');
          return '<main><div>Wellness Assessment</div><form id="form" onsubmit="event.preventDefault(); document.getElementById(\'confirm\').hidden=false">' +
            '<div><div>' + question + ' out of $total</div><div>Question ' + question + '</div><div>Which option is correct for number ' + question + '?</div><div>(Select one answer)</div><div>' + options + '</div></div>' +
            (question < $total ? '<button type="button" onclick="practiceReport(\'next-' + question + '\'); question++; show()">Next</button>' : '<button type="submit">Submit</button>') + '</form>' +
            '<div id="confirm" hidden><div>End Test?</div><p>Your answers will be submitted. Are you sure you want to end the test?</p><button type="button">Cancel</button>' +
            '<button type="button" onclick="practiceReport(\'submitted\'); go(RESULT)">End Test</button></div></main>';
        }
        const pages = {
          '/dashboard': () => '<h2>All Courses</h2><section><h3>Wellness</h3><span>' + (localStorage.getItem('passed') ? 'Completed ' : '') + 'Min. Pass 75% Duration 71min</span><a href="/dashboard/courses/abc" onclick="event.preventDefault(); go(\'/dashboard/courses/abc\')">Open course</a></section>',
          '/dashboard/courses/abc': () => '<h1>Wellness course</h1><a href="/dashboard" onclick="event.preventDefault(); go(\'/dashboard\')">Back to Dashboard</a>' +
            '<table><tr><td>1.1 Part:1</td><td>Completed</td><td><button>Rewatch video</button></td></tr></table><button onclick="document.getElementById(\'ready\').hidden=false">Assessment</button>' +
            '<main id="ready" hidden><a href="/dashboard/courses/abc">Wellness</a><h2>Course Not Fully Viewed</h2><p>You can still start the assessment if you\'re ready.</p><button onclick="practiceReport(\'started\'); go(TEST)">Start Assessment</button></main>',
          [TEST]: testPage,
          [RESULT]: () => { localStorage.setItem('passed', 'yes'); return '<main><a href="/dashboard/courses/abc">Wellness</a><div>You\'ve scored</div><div>100.00%</div><div>CLEARED</div><p>Well done — you\'ve successfully passed with a score above 75%!</p><button onclick="go(\'/dashboard\')">Back home</button></main>'; },
        };
        function show() { document.getElementById('fixture').innerHTML = (pages[location.pathname] || pages['/dashboard'])(); }
        show();
        setInterval(async () => {
          const text = await (await fetch('/do')).text();
          if (text) document.querySelector('input[name="' + text.split(':')[0] + '"][data-index="' + text.split(':')[1] + '"]')?.click();
        }, 300);
        </script>
    """.trimIndent()

    @Test
    fun `a whole assessment answered from a phone while connections drop freeze and AMC restarts`() {
        val chrome = System.getenv("AUTOPILOT_LIVE_CHROME_TEST") ?: return
        val amcPort = System.getenv("AUTOPILOT_PRACTICE_AMC_PORT")?.toInt() ?: return
        val computerLink = Link(amcPort)
        val phoneLink = Link(amcPort)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val phoneAmc = object : AmcSync by NoAmcSync {
            override val state =
                MutableStateFlow(
                    AmcSyncState(available = true, restored = true, account = AmcAccount("Practice", id = "practice")),
                )
            override val requests: AmcRequests =
                Requests(phoneLink.url, System.getenv("AUTOPILOT_PRACTICE_PHONE_TOKEN"))
        }
        val phone = LiveMonitor(phoneAmc, scope).also { it.start() }
        val reports = ConcurrentLinkedQueue<String>()
        val clicks = ConcurrentLinkedQueue<String>()
        val scripts = listOf(
            "stub.js",
            "background.js",
            "course-automation-background.js",
            "content.js",
            "course-automation.js",
        ).joinToString("") {
            "<script src=\"/$it\"></script>"
        }
        val linkPort = ServerSocket(0).use { it.localPort }
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            val path = exchange.requestURI.path
            val body = when {
                path == "/report" -> {
                    reports += exchange.requestURI.query.substringAfter('=')
                    ""
                }

                path == "/do" -> clicks.poll().orEmpty()

                path == "/stub.js" -> stub

                path.endsWith(
                    ".js",
                ) -> bundled(
                    path.removePrefix("/"),
                ).replace("http://127.0.0.1:$BROWSER_LINK_PORT", "http://127.0.0.1:$linkPort")
                    .let {
                        if (path ==
                            "/course-automation.js"
                        ) {
                            it.replace("'https://sagarmeinyog.com'", "location.origin")
                        } else {
                            it
                        }
                    }

                else -> "<!doctype html><html><body>$practice$scripts</body></html>"
            }.encodeToByteArray()
            exchange.responseHeaders.add(
                "Content-Type",
                if (path.endsWith(".js")) "text/javascript" else "text/html; charset=utf-8",
            )
            exchange.sendResponseHeaders(200, if (body.isEmpty()) -1 else body.size.toLong())
            if (body.isNotEmpty()) exchange.responseBody.use { it.write(body) }
            exchange.close()
        }
        server.start()
        val bridge = createLocalBridge(linkPort, "http://127.0.0.1:${server.address.port}")
        val history = object : RunHistoryStore {
            override val records = MutableStateFlow<List<RunRecord>>(emptyList())
            override suspend fun add(record: RunRecord) {
                records.value += record
            }
            override suspend fun clear() {
                records.value = emptyList()
            }
        }
        fun text(n: Int) = "Which option is correct for number $n?"
        fun options(n: Int) = listOf("First $n", "Second $n", "Third $n", "Fourth $n")
        val saved = ConcurrentLinkedQueue<String>()
        val bankStore = object : CourseAnswerBankStore {
            private var answers = listOf(CourseAnswer(text(1), options(1), "Second 1"))
            override suspend fun load() = CourseAnswerBank.of(mapOf("Wellness" to answers))
            override suspend fun saveConfirmed(module: String, answers: List<ReviewedAnswer>): AnswerBankSaveResult {
                answers.forEach { saved += "${it.answer.question}=${it.answer.answer}" }
                this.answers += answers.map { it.answer }
                return AnswerBankSaveResult.Saved(checkNotNull(load()))
            }
        }
        val liveAssessment =
            AmcLiveAssessment(
                Requests(computerLink.url, System.getenv("AUTOPILOT_PRACTICE_COMPUTER_TOKEN")),
                scope,
                System::currentTimeMillis,
            )
        val controller = PageController(
            UnsupportedDesktopAutomation, bridge,
            MutableStateFlow(
                AppPreferences(),
            ),
            scope, history, System::currentTimeMillis, {
                "practice"
            },
            answerBankStore = bankStore, assessmentAlerts = { }, liveAssessment = liveAssessment,
        )
        val profile = Files.createTempDirectory("practice-assessment").toFile()
        val process = ProcessBuilder(
            chrome,
            "--headless=new",
            "--no-first-run",
            "--user-data-dir=${profile.absolutePath}",
            "http://127.0.0.1:${server.address.port}/dashboard",
        )
            .redirectErrorStream(true).redirectOutput(File(profile, "chrome.log")).start()

        fun activity() = controller.state.value.activity as? PageActivity.Automation
        fun answersTo(n: Int) = reports.filter { it.startsWith("answer-$n-") }
        fun asked(n: Int): LiveQuestion? = phone.state.value.asking.firstOrNull { it.question == text(n) }
        fun onPhone(n: Int) = phone.state.value.questions.firstOrNull { it.question == text(n) }
        fun staysUnanswered(n: Int, seconds: Int) {
            val until = System.currentTimeMillis() + seconds * 1_000L
            while (System.currentTimeMillis() <
                until
            ) {
                assertEquals(emptyList(), answersTo(n), "question $n must wait")
                Thread.sleep(100)
            }
            note("question $n still unanswered after $seconds s")
        }
        fun answerFromPhone(n: Int, option: Int) {
            phone.answer(checkNotNull(asked(n)).id, option)
        }
        fun selected(n: Int, option: Int) = waitUntil("question $n: option $option selected on the page") {
            answersTo(n) ==
                listOf("answer-$n-$option")
        }

        try {
            waitUntil("extension connected") { controller.state.value.isConnected }
            assertNull(
                controller.start(
                    CourseAutomationRoutine(
                        "practice",
                        "Practice",
                        waitAfterClickMillis = 0,
                        answerAssessments = true,
                        assessmentMode = AssessmentMode.Automatic,
                        remoteAssist = true,
                    ),
                ),
            )

            // 1. No phone: the assessment doesn't start.
            waitUntil("the gate holds without a phone") {
                activity()?.detail?.startsWith("Waiting to start Wellness") ==
                    true &&
                    activity()?.liveStatus?.contains("phone") == true
            }
            Thread.sleep(6_000)
            assertFalse("started" in reports)
            phone.setOnScreen(true)
            waitUntil("started once the phone is connected") { "started" in reports }

            // 2. The bank answers question 1; a phone answers question 2.
            selected(1, 1)
            waitUntil("question 2 is on the phone") { asked(2) != null }
            assertEquals("bank", onPhone(1)?.source)
            assertEquals(options(2), asked(2)?.options)
            staysUnanswered(2, 5)
            answerFromPhone(2, 2)
            selected(2, 2)

            // 3. The computer goes offline after asking; the answer given meanwhile reaches it when the connection returns.
            waitUntil("question 3 is on the phone") { asked(3) != null }
            computerLink.cut()
            note("computer cut")
            answerFromPhone(3, 0)
            waitUntil("the phone's answer reached AMC") { onPhone(3)?.status == "answered" }
            staysUnanswered(3, 8)
            computerLink.restore()
            selected(3, 0)

            // 4. The phone is offline when question 4 is asked: it waits, says so, and the phone finds it on returning.
            phoneLink.cut()
            note("phone cut")
            waitUntil("the computer itself is connected") { liveAssessment.state.value.connected }
            // Checks run every 8 seconds and one is trusted for 15, so this can take a while.
            waitUntil("the computer says no phone answers", 60) {
                activity()?.liveStatus ==
                    "Not ready: open AutoPilot on your phone, signed in to the same AMC account"
            }
            staysUnanswered(4, 3)
            assertNull(onPhone(4), "question 4 was asked while the phone was away")
            phoneLink.restore()
            waitUntil("question 4 is on the phone after its return") { asked(4) != null }
            answerFromPhone(4, 3)
            selected(4, 3)

            // 5. A person answers question 5 in Chrome: theirs stands, and the phone's late answer is refused.
            waitUntil("question 5 is on the phone") { asked(5) != null }
            val late = checkNotNull(asked(5)).id
            clicks += "q5:1"
            waitUntil("the choice in Chrome is offered for confirming") {
                activity()?.manualAnswer?.answer == "Second 5"
            }
            controller.confirmManualAnswer(checkNotNull(activity()?.manualAnswer).token, true)
            waitUntil("question 5 shows as answered at the computer") { onPhone(5)?.source == "manual" }
            phone.answer(late, 0)
            waitUntil("the phone's late answer is refused") {
                phone.state.value.sending[late] is com.amc.monitor.live.domain.LiveSend.Failed
            }
            assertEquals(listOf("answer-5-1"), answersTo(5))

            // 6. The computer's network goes silent without closing anything.
            waitUntil("question 6 is on the phone") { asked(6) != null }
            computerLink.freeze()
            note("computer frozen")
            answerFromPhone(6, 1)
            staysUnanswered(6, 45)
            assertTrue(activity()?.liveStatus?.startsWith("Not ready") == true, "status: ${activity()?.liveStatus}")
            computerLink.restore()
            selected(6, 1)

            // 7. AMC itself restarts while question 7 waits.
            waitUntil("question 7 is on the phone") { asked(7) != null }
            val restart = System.getenv("AUTOPILOT_PRACTICE_RESTART")
            if (restart != null) {
                assertEquals(
                    0,
                    ProcessBuilder(
                        "bash",
                        restart,
                    ).redirectOutput(
                        ProcessBuilder.Redirect.DISCARD,
                    ).redirectError(ProcessBuilder.Redirect.DISCARD).start().waitFor(),
                )
                note("AMC restarted")
            }
            waitUntil("the phone is connected again") { phone.state.value.connected && asked(7) != null }
            waitUntil("the computer is live again") { activity()?.liveStatus?.startsWith("Live") == true }
            answerFromPhone(7, 2)
            selected(7, 2)

            // 8. Both lose their connection together; the last question is answered after both return.
            computerLink.cut()
            phoneLink.cut()
            note("both cut")
            staysUnanswered(8, 6)
            assertNull(onPhone(8), "question 8 was never asked before the cut")
            computerLink.restore()
            phoneLink.restore()
            waitUntil("question 8 is on the phone after both return") { asked(8) != null }
            answerFromPhone(8, 0)
            selected(8, 0)

            waitUntil("the run completed") { history.records.value.isNotEmpty() }
            assertEquals(RunOutcome.Completed, history.records.value.single().outcome)
            assertEquals(1, reports.count { it == "started" })
            assertEquals(1, reports.count { it == "submitted" })
            (1..total).forEach { assertEquals(1, answersTo(it).size, "question $it answered once") }
            assertEquals(
                listOf(
                    2 to "Third",
                    3 to "First",
                    4 to "Fourth",
                    5 to "Second",
                    6 to "Second",
                    7 to "Third",
                    8 to "First",
                ).map { (n, o) -> "${text(n)}=$o $n" },
                saved.toList(),
            )
            waitUntil("the phone shows the assessment as finished") { phone.state.value.sessions.all { it.ended } }
        } catch (error: Throwable) {
            throw AssertionError(
                "State: ${controller.state.value.activity}; live: ${liveAssessment.state.value}; phone: " +
                    "${phone.state.value}; " +
                    "reports: ${reports.toList()}; saved: ${saved.toList()}; Chrome: ${File(
                        profile,
                        "chrome.log",
                    ).readText().takeLast(1500)}",
                error,
            )
        } finally {
            controller.stop()
            process.destroyForcibly().waitFor()
            scope.cancel()
            bridge.close()
            server.stop(0)
            computerLink.close()
            phoneLink.close()
            profile.deleteRecursively()
        }
    }
}
