package com.amc.monitor.live.domain

import com.amc.monitor.data.monitorJson
import com.amc.shared.amc.AmcAdminResult
import com.amc.shared.amc.AmcMethod
import com.amc.shared.amc.AmcProblem
import com.amc.shared.amc.AmcSync
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

// Live assessments, the phone's side (09_LIVE_ASSESSMENT_API.md; owner decision, 2 December 2026): this account's own
// computers show their assessments here, and ask the questions their bank doesn't have.

@Serializable
data class LiveSession(
    val id: String,
    val profileName: String = "",
    val computer: String = "",
    val module: String = "",
    val phase: String = "waiting",
    val computerConnected: Boolean = true,
    val endedAt: String? = null,
) {
    val ended: Boolean get() = endedAt != null
    val inAssessment: Boolean get() = !ended && phase == "assessment"
}

@Serializable
data class LiveQuestion(
    val id: String,
    val sessionId: String,
    val module: String = "",
    val question: String = "",
    val options: List<String> = emptyList(),
    val number: Int? = null,
    val total: Int? = null,
    val status: String = "open",
    val source: String? = null,
    val chosen: Int? = null,
    val askedAt: String? = null,
) {
    val open: Boolean get() = status == "open"
    val chosenText: String? get() = chosen?.let(options::getOrNull)
}

/** A routine running on one of the account's computers (Runs and refresh; owner request, 4 December 2026). */
@Serializable
data class LiveRun(
    val id: String,
    val profileName: String = "",
    val computer: String = "",
    val computerConnected: Boolean = true,
    val browser: String? = null,
    val routine: String = "smy",
    val module: String = "",
    val phase: String = "learning",
    val detail: String = "",
    val refreshAllowed: Boolean = false,
    val movedAt: String? = null,
    val endedAt: String? = null,
    /** What the run waits for the person to decide; decided here or on the computer, whichever is first. */
    val approval: LiveRunApproval? = null,
    /** Where the run's answers came from. */
    val answers: LiveRunAnswers? = null,
    /** When a start set for later begins (phase `waiting`, "Starts set for later"); null from an older AMC. */
    val startsAt: String? = null,
    /** When the run started, for keeping cards in a fixed order. */
    val startedAt: String? = null,
) {
    val ended: Boolean get() = endedAt != null || phase == "finished"

    /** The run needs the person, stopped moving or failed: worth a notification. A waiting start never is. */
    val needsAttention: Boolean get() = !ended && phase in setOf("needsYou", "stalled", "failed")

    /** A start set for later, waiting for its time on the computer. */
    val waiting: Boolean get() = !ended && phase == WAITING

    /** [startsAt] in epoch milliseconds, or null when absent or unreadable. */
    val startsAtMillis: Long? get() = startsAt?.let {
        runCatching { kotlin.time.Instant.parse(it).toEpochMilliseconds() }.getOrNull()
    }

    companion object {
        /** The phase of a start set for later. */
        const val WAITING = "waiting"
    }
}

@Serializable
data class LiveRunApproval(
    val token: String,
    val kind: String = "",
    val module: String? = null,
    val text: String = "",
    val choices: List<LiveRunChoice> = emptyList(),
)

@Serializable
data class LiveRunChoice(val id: String, val label: String = "")

@Serializable
data class LiveRunAnswers(val assessment: LiveRunAssessment? = null, val learned: List<LiveRunLearned> = emptyList())

/** The open assessment's answers so far: from the bank, a phone, or picked in the browser. */
@Serializable
data class LiveRunAssessment(
    val module: String? = null,
    val total: Int? = null,
    val bank: Int = 0,
    val phone: Int = 0,
    val browser: Int = 0,
) {
    val answered: Int get() = bank + phone + browser
}

/** Answers the run saved to its bank: [source] `quiz`, `assessment`, `phone` or `browser`; [from] the quiz or assessment. */
@Serializable
data class LiveRunLearned(val source: String = "", val from: String = "", val count: Int = 0)

/** A refresh or an approval asked from a phone, and what the computer did with it. */
@Serializable
data class LiveCommand(
    val id: String,
    val runId: String,
    val kind: String = "refresh",
    val status: String = "pending",
    val reason: String? = null,
    val token: String? = null,
    val choice: String? = null,
)

/** One line of the phone's live log: when (epoch ms), what, and whether it needs the person. */
data class LiveLogLine(val at: Long, val text: String, val attention: Boolean = false)

/** How far an answer given here got. */
sealed interface LiveSend {
    data object Sending : LiveSend
    data class Failed(val message: String) : LiveSend
}

data class LiveMonitorState(
    /** Wanted: the app is on screen, or monitoring in the background is on. */
    val active: Boolean = false,
    val connected: Boolean = false,
    val sessions: List<LiveSession> = emptyList(),
    val questions: List<LiveQuestion> = emptyList(),
    val sending: Map<String, LiveSend> = emptyMap(),
    val runs: List<LiveRun> = emptyList(),
    /** The latest refresh command per run id. */
    val commands: Map<String, LiveCommand> = emptyMap(),
    /** A refresh that AMC refused before the computer heard of it, per run id. */
    val refreshProblems: Map<String, String> = emptyMap(),
    /** The latest approval decided here, per run id. */
    val approvals: Map<String, LiveCommand> = emptyMap(),
    /** An approval AMC refused before the computer heard of it, per run id. */
    val approvalProblems: Map<String, String> = emptyMap(),
    /** What this connection heard, newest first, while the app is open (owner request, 4 December 2026). */
    val log: List<LiveLogLine> = emptyList(),
) {
    /** The open run of [profileName], matched like AMC's profiles (case and spacing ignored). */
    fun runOf(profileName: String): LiveRun? = runs.firstOrNull {
        !it.ended &&
            it.profileName.trim().lowercase() == profileName.trim().lowercase()
    }

    /** Questions waiting for an answer, the oldest first. */
    val asking: List<LiveQuestion> get() = questions.filter {
        it.open &&
            sessions.any { session -> session.id == it.sessionId && !session.ended }
    }
}

/**
 * Holds one connection while it is wanted and an AutoPilot account is signed in, and answers AMC's checks at once, so
 * a computer knows a phone is really there. The admin isn't shown the monitor on a phone, so has no connection.
 */
class LiveMonitor(
    private val amc: AmcSync,
    private val scope: CoroutineScope,
    private val now: () -> Long = { kotlin.time.Clock.System.now().toEpochMilliseconds() },
) {
    private val mutableState = MutableStateFlow(LiveMonitorState())
    val state = mutableState.asStateFlow()
    private val onScreen = MutableStateFlow(false)
    private val background = MutableStateFlow(false)
    private var started: Job? = null

    fun setOnScreen(value: Boolean) {
        onScreen.value = value
    }
    fun setBackground(value: Boolean) {
        background.value = value
    }

    fun start() {
        if (started != null) return
        val account = amc.state.map { state ->
            state.account?.takeIf { !it.isAdmin && !state.passwordChangeRequired }?.id
        }
        started = scope.launch {
            combine(account, onScreen, background) { id, shown, kept -> id.takeIf { shown || kept } }
                .distinctUntilChanged()
                .collectLatest { id ->
                    // Another account's assessments never stay on screen; the log carries on.
                    mutableState.update { LiveMonitorState(active = id != null, log = it.log) }
                    if (id != null) connect()
                }
        }
    }

    private suspend fun connect() = kotlinx.coroutines.coroutineScope {
        var wait = FIRST_RETRY_MILLIS
        while (true) {
            try {
                amc.requests.stream(listOf("live", "stream")).collect { event ->
                    wait = FIRST_RETRY_MILLIS
                    when (event.event) {
                        "check" -> decode(Check.serializer(), event.data)?.let { check ->
                            launch {
                                amc.requests.send(AmcMethod.Post, listOf("live", "checks", check.nonce), body = "{}")
                            }
                        }

                        "snapshot" -> decode(Snapshot.serializer(), event.data)?.let { snapshot ->
                            val open = snapshot.runs.count { !it.ended && !it.waiting }
                            mutableState.update {
                                it.copy(
                                    connected = true,
                                    sessions = snapshot.sessions,
                                    questions = snapshot.questions,
                                    runs = snapshot.runs,
                                )
                            }
                            note(
                                "Connected. ${if (open == 0) "No routine is running." else "$open ${if (open == 1) "routine" else "routines"} running."}",
                            )
                        }

                        "session" -> decode(SessionEvent.serializer(), event.data)?.let { showSession(it.session) }

                        "ask", "question" -> decode(QuestionEvent.serializer(), event.data)?.let {
                            if (event.event ==
                                "ask"
                            ) {
                                note("Question: ${it.question.question.take(120)}", attention = true)
                            }
                            showQuestion(it.question)
                        }

                        "run" -> decode(RunEvent.serializer(), event.data)?.let { showRun(it.run) }

                        "command" -> decode(CommandEvent.serializer(), event.data)?.let { reply ->
                            val command = reply.command
                            val who =
                                state.value.runs.firstOrNull { it.id == command.runId }?.let(::runName) ?: "A routine"
                            if (command.status !=
                                "pending"
                            ) {
                                note(
                                    "$who: " +
                                        if (command.kind ==
                                            "approve"
                                        ) {
                                            (command.approvalText() ?: "Decision used")
                                        } else {
                                            command.resultText()
                                        },
                                    attention = command.status != "done",
                                )
                            }
                            showCommand(command)
                        }
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) { }
            if (state.value.connected) note("Connection lost. Reconnecting…", attention = true)
            mutableState.update { it.copy(connected = false) }
            delay(wait)
            wait = (wait * 2).coerceAtMost(LONGEST_RETRY_MILLIS)
        }
    }

    private fun showSession(session: LiveSession) = mutableState.update { state ->
        val rest = state.sessions.filterNot { it.id == session.id }
        // A finished assessment stays visible until the next one starts.
        val kept = if (session.ended) rest else rest.filterNot { it.ended }
        val sessions = listOf(session) + kept
        state.copy(
            sessions = sessions,
            questions = state.questions.filter { question -> sessions.any { it.id == question.sessionId } }
                .map {
                    if (session.ended && it.sessionId == session.id &&
                        it.status in setOf("open", "answered")
                    ) {
                        it.copy(status = "withdrawn")
                    } else {
                        it
                    }
                },
        )
    }

    /** Adds a line to the live log, keeping the newest [LOG_LINES]. */
    private fun note(text: String, attention: Boolean = false) = mutableState.update {
        it.copy(log = (listOf(LiveLogLine(now(), text, attention)) + it.log).take(LOG_LINES))
    }

    private fun runName(run: LiveRun) = listOf(run.profileName, run.browser.orEmpty()).filter {
        it.isNotBlank()
    }.joinToString(" · ").ifBlank { run.computer }

    /** A line for what changed in a run: its phase, module, step or decision. */
    private fun logRun(before: LiveRun?, run: LiveRun) {
        val who = runName(run)
        when {
            run.ended && before?.ended != true -> note("$who: finished")

            before == null -> note(
                "$who: ${run.phaseText()}${run.module.takeIf {
                    it.isNotBlank()
                }?.let { " · $it" }.orEmpty()}",
            )

            run.approval != null && run.approval.token != before.approval?.token -> note(
                "$who: ${run.approval.text}",
                attention = true,
            )

            run.phase != before.phase -> note(
                "$who: ${run.phaseText()}${run.detail.takeIf {
                    it.isNotBlank()
                }?.let { " · $it" }.orEmpty()}",
                run.needsAttention,
            )

            run.module != before.module && run.module.isNotBlank() -> note("$who: ${run.module}")

            run.detail != before.detail && run.detail.isNotBlank() -> note("$who: ${run.detail}")
        }
    }

    private fun showQuestion(question: LiveQuestion) = mutableState.update { state ->
        val index = state.questions.indexOfFirst { it.id == question.id }
        val questions = if (index <
            0
        ) {
            state.questions + question
        } else {
            state.questions.toMutableList().also { it[index] = question }
        }
        state.copy(questions = questions, sending = if (question.open) state.sending else state.sending - question.id)
    }

    private fun showRun(run: LiveRun) {
        logRun(state.value.runs.firstOrNull { it.id == run.id }, run)
        // An updated run keeps its place; a new one is added at the end. Moving the updated one to the top made the cards
        // swap places all the time (owner report, 5 December 2026).
        mutableState.update { state ->
            val index = state.runs.indexOfFirst { it.id == run.id }
            state.copy(runs = if (index < 0) state.runs + run else state.runs.toMutableList().also { it[index] = run })
        }
    }

    private fun showCommand(command: LiveCommand) = mutableState.update { state ->
        if (command.kind ==
            "approve"
        ) {
            state.copy(
                approvals = state.approvals + (command.runId to command),
                approvalProblems =
                state.approvalProblems - command.runId,
            )
        } else {
            state.copy(
                commands = state.commands + (command.runId to command),
                refreshProblems =
                state.refreshProblems - command.runId,
            )
        }
    }

    /**
     * Decides [runId]'s open approval with [choice] (owner request, 4 December 2026). The computer acts on it only while
     * that decision is still open; its answer arrives as a `command` event.
     */
    fun approve(runId: String, token: String, choice: String) {
        if (state.value.approvals[runId]?.let { it.status == "pending" && it.token == token } == true) return
        mutableState.update { it.copy(approvalProblems = it.approvalProblems - runId) }
        scope.launch {
            val body = kotlinx.serialization.json.buildJsonObject {
                put("token", kotlinx.serialization.json.JsonPrimitive(token))
                put("choice", kotlinx.serialization.json.JsonPrimitive(choice))
            }.toString()
            when (
                val result = amc.requests.send(
                    AmcMethod.Post,
                    listOf("live", "runs", runId, "approve"),
                    body = body,
                )
            ) {
                is AmcAdminResult.Done -> decode(CommandEvent.serializer(), result.value)?.let {
                    showCommand(it.command)
                }

                is AmcAdminResult.Failed -> mutableState.update {
                    it.copy(
                        approvalProblems = it.approvalProblems + (
                            runId to when (result.problem) {
                                AmcProblem.Conflict -> "Already decided, or the run has ended."
                                AmcProblem.Offline -> "Couldn't reach AMC. Try again."
                                else -> "AMC didn't accept it."
                            }
                            ),
                    )
                }
            }
        }
    }

    /**
     * Asks the computer to refresh [runId]'s course page (owner request, 4 December 2026). The computer refuses during an
     * assessment; the answer arrives as a `command` event.
     */
    fun refresh(runId: String) {
        if (state.value.commands[runId]?.status == "pending") return
        mutableState.update { it.copy(refreshProblems = it.refreshProblems - runId) }
        scope.launch {
            when (
                val result = amc.requests.send(
                    AmcMethod.Post,
                    listOf("live", "runs", runId, "refresh"),
                    body = "{}",
                )
            ) {
                is AmcAdminResult.Done -> decode(CommandEvent.serializer(), result.value)?.let {
                    showCommand(it.command)
                }

                is AmcAdminResult.Failed -> mutableState.update {
                    it.copy(
                        refreshProblems = it.refreshProblems + (
                            runId to when (result.problem) {
                                AmcProblem.Conflict -> "Not now: the run is in an assessment or has ended."
                                AmcProblem.RateLimited -> "Refreshed less than a minute ago."
                                AmcProblem.Offline -> "Couldn't reach AMC. Try again."
                                else -> "AMC didn't accept the refresh."
                            }
                            ),
                    )
                }
            }
        }
    }

    /** Sends [option] for [questionId]; AMC takes the first answer from any of the account's phones. */
    fun answer(questionId: String, option: Int) {
        if (state.value.sending[questionId] is LiveSend.Sending) return
        mutableState.update { it.copy(sending = it.sending + (questionId to LiveSend.Sending)) }
        scope.launch {
            repeat(SEND_ATTEMPTS) { attempt ->
                val result = amc.requests.send(
                    AmcMethod.Post,
                    listOf("live", "questions", questionId, "answer"),
                    body = """{"option":$option}""",
                )
                when (result) {
                    is AmcAdminResult.Done -> {
                        decode(QuestionEvent.serializer(), result.value)?.let { showQuestion(it.question) }
                        return@launch finish(questionId, null)
                    }

                    is AmcAdminResult.Failed -> when (result.problem) {
                        // The same phone sending the same answer again is accepted, so a lost reply is simply repeated.
                        AmcProblem.Offline, AmcProblem.ServerTrouble, AmcProblem.RateLimited ->
                            if (attempt <
                                SEND_ATTEMPTS - 1
                            ) {
                                delay(RETRY_SEND_MILLIS)
                            }

                        AmcProblem.Conflict -> return@launch finish(
                            questionId,
                            "Already answered, or the assessment has ended.",
                        )

                        AmcProblem.NotFound -> return@launch finish(questionId, "This question is no longer there.")

                        else -> return@launch finish(questionId, "AMC didn't accept the answer.")
                    }
                }
            }
            finish(questionId, "Couldn't reach AMC. Try again.")
        }
    }

    private fun finish(questionId: String, problem: String?) = mutableState.update {
        it.copy(
            sending = if (problem ==
                null
            ) {
                it.sending - questionId
            } else {
                it.sending + (questionId to LiveSend.Failed(problem))
            },
        )
    }

    private fun <T> decode(serializer: kotlinx.serialization.KSerializer<T>, text: String): T? =
        runCatching { monitorJson.decodeFromString(serializer, text) }.getOrNull()

    @Serializable private class Check(val nonce: String)

    @Serializable private class Snapshot(
        val sessions: List<LiveSession> = emptyList(),
        val questions: List<LiveQuestion> = emptyList(),
        val runs: List<LiveRun> = emptyList(),
    )

    @Serializable private class RunEvent(val run: LiveRun)

    @Serializable private class CommandEvent(val command: LiveCommand)

    @Serializable private class SessionEvent(val session: LiveSession)

    @Serializable private class QuestionEvent(val question: LiveQuestion)

    internal companion object {
        const val FIRST_RETRY_MILLIS = 1_000L
        const val LONGEST_RETRY_MILLIS = 15_000L
        const val RETRY_SEND_MILLIS = 2_000L
        const val SEND_ATTEMPTS = 8
        const val LOG_LINES = 300
    }
}

/** The connection and what it shows, in a few words (the permanent notification and the screen). */
fun LiveMonitorState.summary(): String {
    val session = sessions.firstOrNull { !it.ended }
    val latest = session?.let { current -> questions.lastOrNull { it.sessionId == current.id } }
    return when {
        !connected -> "Connecting to AMC…"

        asking.isNotEmpty() -> "Waiting for your answer"

        session == null -> "Connected. No assessment is running."

        session.inAssessment -> listOfNotNull(
            session.profileName,
            session.module,
            latest?.number?.let { number -> "question $number" + (latest.total?.let { " of $it" } ?: "") },
        ).joinToString(" · ")

        else -> "${session.profileName} · ready for ${session.module}"
    }
}

/** A run's state in words for the phone: what it does, and what became of the last refresh asked here. */
fun LiveRun.phaseText(): String = when (phase) {
    LiveRun.WAITING -> "Waiting to start"
    "learning" -> "Learning"
    "waitingForTurn" -> "Waiting for its assessment turn"
    "assessment" -> "In an assessment"
    "needsYou" -> "Needs you"
    "stalled" -> "Stopped moving"
    "failed" -> "Assessment not cleared"
    else -> "Finished"
}

/** What became of an approval decided here, or null once it is done (the run's next state shows the rest). */
fun LiveCommand.approvalText(): String? = when (status) {
    "pending" -> "Sending to the computer…"
    "done" -> null
    "refused" -> reason ?: "The computer didn't take it."
    else -> "The computer didn't answer. Is it on?"
}

/** Where answers came from, in a few words: "18 bank · 1 phone · 1 browser". */
fun LiveRunAssessment.sourcesText(): String = listOfNotNull(
    "$bank bank",
    phone.takeIf { it > 0 }?.let { "$it phone" },
    browser.takeIf { it > 0 }?.let { "$it browser" },
).joinToString(" · ")

/** One learned row in words: "3 · Emotional Wellness quiz". */
fun LiveRunLearned.text(): String = "$count · $from" + when (source) {
    "phone" -> " (phone)"
    "browser" -> " (browser)"
    else -> ""
}

fun LiveCommand.resultText(): String = when (status) {
    "pending" -> "Refreshing…"
    "done" -> "Page refreshed."
    "refused" -> reason?.let { "Not refreshed: $it." } ?: "The computer didn't refresh it."
    else -> "The computer didn't answer. Is it on?"
}
