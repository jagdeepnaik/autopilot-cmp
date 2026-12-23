package com.amc.home.domain.amc

import com.amc.shared.amc.AmcAdminResult
import com.amc.shared.amc.AmcMethod
import com.amc.shared.amc.AmcProblem
import com.amc.shared.amc.AmcRequests
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

// Runs and refresh, the computer's side (09_LIVE_ASSESSMENT_API.md, "Runs and refresh"; owner request, 4 December
// 2026): the phones see every routine running here and can ask for a stopped run's page to be refreshed.

/** What a running routine shows the phones. [clientId] is this run's UUID; times are epoch milliseconds. */
data class LiveRunStatus(
    val clientId: String,
    val routine: String,
    val phase: String,
    val refreshAllowed: Boolean,
    val profileName: String? = null,
    val browser: String? = null,
    val module: String? = null,
    val detail: String? = null,
    val movedAt: Long? = null,
    /** What the run waits for the person to decide, which a phone may decide too ("Approvals and answer counts"). */
    val approval: LiveApproval? = null,
    /** Where the run's answers came from. */
    val answers: LiveAnswerCounts? = null,
    /** When a waiting start begins (phase `waiting`, "Starts set for later"); epoch milliseconds. */
    val startsAt: Long? = null,
)

/** One decision a run waits for: [token] names it; [kind] is the contract's word; [choices] in the order shown. */
data class LiveApproval(
    val token: String,
    val kind: String,
    val module: String?,
    val text: String,
    val choices: List<LiveChoice>,
)
data class LiveChoice(val id: String, val label: String)

/**
 * The open assessment's answers so far ([assessment]), and the answers this run saved to its bank by where they came
 * from ([learned]).
 */
data class LiveAnswerCounts(val assessment: LiveAssessmentCount? = null, val learned: List<LiveLearned> = emptyList())
data class LiveAssessmentCount(val module: String?, val total: Int?, val bank: Int, val phone: Int, val browser: Int)

/** [source] is `quiz`, `assessment`, `phone` or `browser`; [from] names the quiz or assessment. */
data class LiveLearned(val source: String, val from: String, val count: Int)

/** The phase of a start set for later (09_LIVE_ASSESSMENT_API.md, "Starts set for later"). */
const val WAITING_PHASE = "waiting"

/** A phone asked to refresh the run [clientId]'s page. */
data class LiveRefreshRequest(val commandId: String, val clientId: String)

/** A phone decided the run [clientId]'s open approval [token] with [choice]. */
data class LiveApprovalRequest(val commandId: String, val clientId: String, val token: String, val choice: String)

interface LiveRuns {
    val refreshRequests: Flow<LiveRefreshRequest>
    val approvalRequests: Flow<LiveApprovalRequest> get() = emptyFlow()

    /** Sends the run's status when it changed, and at least every minute while it runs. */
    fun report(status: LiveRunStatus)
    fun end(clientId: String)

    /** The answer to a refresh request: done, or refused with a short reason. */
    fun result(commandId: String, done: Boolean, reason: String? = null)
}

object NoLiveRuns : LiveRuns {
    override val refreshRequests: Flow<LiveRefreshRequest> = emptyFlow()
    override fun report(status: LiveRunStatus) = Unit
    override fun end(clientId: String) = Unit
    override fun result(commandId: String, done: Boolean, reason: String?) = Unit
}

/**
 * Keeps AMC told about the runs on this computer. Statuses are sent latest-first per run, so a slow connection skips
 * stale ones; the live stream is open only while a run is, to hear refresh requests. Nothing here stops a routine:
 * without AMC (signed out, offline) reports are dropped quietly.
 */
class AmcLiveRuns(private val requests: AmcRequests, private val scope: CoroutineScope, private val now: () -> Long) :
    LiveRuns {
    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
    }
    private val mutableRequests = MutableSharedFlow<LiveRefreshRequest>(extraBufferCapacity = 16)
    override val refreshRequests = mutableRequests.asSharedFlow()
    private val mutableApprovals = MutableSharedFlow<LiveApprovalRequest>(extraBufferCapacity = 16)
    override val approvalRequests = mutableApprovals.asSharedFlow()

    private val lock = Mutex()

    /** The latest status per open run, the last one AMC has, when it was sent, and AMC's id for the run. */
    private val latest = mutableMapOf<String, LiveRunStatus>()
    private val sent = mutableMapOf<String, LiveRunStatus>()
    private val sentAt = mutableMapOf<String, Long>()
    private val runIds = mutableMapOf<String, String>()
    private val handled = mutableSetOf<String>()
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private var worker: Job? = null
    private var streamJob: Job? = null

    override fun report(status: LiveRunStatus) {
        scope.launch {
            lock.withLock {
                latest[status.clientId] = status
                if (worker == null) worker = scope.launch { work() }
                if (streamJob == null) streamJob = scope.launch { stream() }
            }
            wake.trySend(Unit)
        }
    }

    override fun end(clientId: String) {
        scope.launch {
            val stopStream = lock.withLock {
                latest.remove(clientId)
                sent.remove(clientId)
                sentAt.remove(clientId)
                latest.isEmpty()
            }
            withTimeoutOrNull(END_WAIT_MILLIS) {
                while (retryable(requests.send(AmcMethod.Delete, listOf("live", "runs", clientId)))) delay(RETRY_MILLIS)
            }
            lock.withLock {
                runIds.entries.removeAll { it.value == clientId }
                if (stopStream && latest.isEmpty()) {
                    streamJob?.cancel()
                    streamJob = null
                }
            }
        }
    }

    override fun result(commandId: String, done: Boolean, reason: String?) {
        scope.launch {
            val body = buildJsonObject {
                put("outcome", if (done) "done" else "refused")
                // Left out when there is none: AMC takes a text or nothing, and refused null (5 December 2026).
                reason?.trim()?.take(200)?.takeIf { it.isNotEmpty() }?.let { put("reason", it) }
            }.toString()
            withTimeoutOrNull(END_WAIT_MILLIS) {
                while (retryable(
                        requests.send(AmcMethod.Post, listOf("live", "commands", commandId, "result"), body = body),
                    )
                ) {
                    delay(RETRY_MILLIS)
                }
            }
        }
    }

    /** Sends what changed, and repeats every run's status at least every [HEARTBEAT_MILLIS]. */
    private suspend fun work() {
        while (true) {
            withTimeoutOrNull(MINOR_EVERY_MILLIS) { wake.receive() }
            val due = lock.withLock {
                latest.values.filter { status ->
                    val last = sent[status.clientId]
                    val since = now() - (sentAt[status.clientId] ?: 0)
                    // A decision, phase or module goes at once; the status text and counts change every second, so
                    // they go at most every MINOR_EVERY_MILLIS (sending each used up AMC's live limit, 5 December 2026).
                    last == null || last.withoutMinor() != status.withoutMinor() ||
                        (last != status && since >= MINOR_EVERY_MILLIS) || since >= HEARTBEAT_MILLIS
                }
            }
            for (status in due) {
                val result = requests.send(AmcMethod.Put, listOf("live", "runs", status.clientId), body = body(status))
                lock.withLock {
                    if (status.clientId !in latest) return@withLock
                    when (result) {
                        is AmcAdminResult.Done -> {
                            sent[status.clientId] = status
                            sentAt[status.clientId] = now()
                            decode(RunReply.serializer(), result.value)?.run?.id?.let { runIds[it] = status.clientId }
                        }

                        // Not signed in, or refused: try again at the next heartbeat rather than in a loop.
                        is AmcAdminResult.Failed -> sentAt[status.clientId] =
                            now() - if (retryable(result)) HEARTBEAT_MILLIS - RETRY_MILLIS * 5 else 0
                    }
                }
            }
        }
    }

    private fun LiveRunStatus.withoutMinor() = copy(detail = null, movedAt = null, answers = null)

    private fun body(status: LiveRunStatus) = buildJsonObject {
        status.profileName?.trim()?.take(200)?.takeIf { it.isNotEmpty() }?.let { put("profileName", it) }
        status.browser?.trim()?.take(200)?.takeIf { it.isNotEmpty() }?.let { put("browser", it) }
        put("routine", status.routine)
        status.module?.trim()?.take(200)?.takeIf { it.isNotEmpty() }?.let { put("module", it) }
        put("phase", status.phase)
        status.detail?.trim()?.take(500)?.takeIf { it.isNotEmpty() }?.let { put("detail", it) }
        put("refreshAllowed", status.refreshAllowed)
        status.movedAt?.let { put("movedAt", kotlin.time.Instant.fromEpochMilliseconds(it).toString()) }
        if (status.phase ==
            WAITING_PHASE
        ) {
            status.startsAt?.let { put("startsAt", kotlin.time.Instant.fromEpochMilliseconds(it).toString()) }
        }
        status.approval?.let { approval ->
            put(
                "approval",
                buildJsonObject {
                    put("token", approval.token.take(200))
                    put("kind", approval.kind)
                    put("module", approval.module?.trim()?.take(200)?.let(::JsonPrimitive) ?: JsonNull)
                    put("text", approval.text.trim().take(500).ifEmpty { "Needs your decision" })
                    put(
                        "choices",
                        kotlinx.serialization.json.buildJsonArray {
                            approval.choices.distinctBy { it.id }.take(10).forEach { choice ->
                                add(
                                    buildJsonObject {
                                        put("id", choice.id.take(100))
                                        put("label", choice.label.trim().take(100).ifEmpty { choice.id.take(100) })
                                    },
                                )
                            }
                        },
                    )
                },
            )
        }
        status.answers?.let { answers ->
            put(
                "answers",
                buildJsonObject {
                    put(
                        "assessment",
                        answers.assessment?.let { open ->
                            buildJsonObject {
                                put("module", open.module?.trim()?.take(200)?.let(::JsonPrimitive) ?: JsonNull)
                                put("total", open.total?.coerceIn(0, 500)?.let(::JsonPrimitive) ?: JsonNull)
                                put("bank", open.bank.coerceIn(0, 500))
                                put("phone", open.phone.coerceIn(0, 500))
                                put("browser", open.browser.coerceIn(0, 500))
                            }
                        } ?: JsonNull,
                    )
                    put(
                        "learned",
                        kotlinx.serialization.json.buildJsonArray {
                            answers.learned.filter { it.count > 0 && it.from.isNotBlank() }.take(50).forEach { one ->
                                add(
                                    buildJsonObject {
                                        put("source", one.source)
                                        put("from", one.from.trim().take(200))
                                        put("count", one.count.coerceAtMost(5_000))
                                    },
                                )
                            }
                        },
                    )
                },
            )
        }
    }.toString()

    private suspend fun stream() {
        var wait = RETRY_MILLIS
        while (true) {
            try {
                coroutineScope {
                    requests.stream(listOf("live", "stream")).collect { event ->
                        wait = RETRY_MILLIS
                        when (event.event) {
                            "snapshot" -> decode(Snapshot.serializer(), event.data)?.let { snapshot ->
                                snapshot.runs.forEach { run ->
                                    run.clientId?.let { lock.withLock { runIds[run.id] = it } }
                                }
                                snapshot.commands.forEach { offer(it) }
                            }

                            "command" -> decode(CommandReply.serializer(), event.data)?.let { offer(it.command) }
                        }
                    }
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) { }
            delay(wait)
            wait = (wait * 2).coerceAtMost(LONGEST_RETRY_MILLIS)
        }
    }

    private suspend fun offer(command: WireCommand) {
        if (command.status != "pending" || command.kind !in setOf("refresh", "approve")) return
        val clientId =
            lock.withLock { runIds[command.runId]?.takeIf { it in latest && handled.add(command.id) } } ?: return
        if (command.kind == "refresh") {
            mutableRequests.emit(LiveRefreshRequest(command.id, clientId))
        } else {
            mutableApprovals.emit(
                LiveApprovalRequest(command.id, clientId, command.token.orEmpty(), command.choice.orEmpty()),
            )
        }
    }

    private fun retryable(result: AmcAdminResult<String>) = result is AmcAdminResult.Failed &&
        result.problem in setOf(AmcProblem.Offline, AmcProblem.RateLimited, AmcProblem.ServerTrouble)

    private fun <T> decode(serializer: kotlinx.serialization.KSerializer<T>, text: String): T? =
        runCatching { json.decodeFromString(serializer, text) }.getOrNull()

    @Serializable private class WireRun(val id: String, val clientId: String? = null)

    @Serializable private class RunReply(val run: WireRun)

    @Serializable private class WireCommand(
        val id: String,
        val runId: String,
        val kind: String = "",
        val status: String = "",
        val token: String? = null,
        val choice: String? = null,
    )

    @Serializable private class CommandReply(val command: WireCommand)

    @Serializable
    private class Snapshot(val runs: List<WireRun> = emptyList(), val commands: List<WireCommand> = emptyList())

    companion object {
        internal const val HEARTBEAT_MILLIS = 60_000L
        internal const val MINOR_EVERY_MILLIS = 5_000L
        internal const val RETRY_MILLIS = 2_000L
        internal const val LONGEST_RETRY_MILLIS = 15_000L
        internal const val END_WAIT_MILLIS = 10_000L
    }
}
