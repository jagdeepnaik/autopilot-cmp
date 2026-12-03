package com.jagdeep.home.domain.amc

import com.jagdeep.shared.amc.AmcAdminResult
import com.jagdeep.shared.amc.AmcMethod
import com.jagdeep.shared.amc.AmcProblem
import com.jagdeep.shared.amc.AmcRequests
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
)

/** A phone asked to refresh the run [clientId]'s page. */
data class LiveRefreshRequest(val commandId: String, val clientId: String)

interface LiveRuns {
    val refreshRequests: Flow<LiveRefreshRequest>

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
class AmcLiveRuns(
    private val requests: AmcRequests,
    private val scope: CoroutineScope,
    private val now: () -> Long,
) : LiveRuns {
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }
    private val mutableRequests = MutableSharedFlow<LiveRefreshRequest>(extraBufferCapacity = 16)
    override val refreshRequests = mutableRequests.asSharedFlow()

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
                sent.remove(clientId); sentAt.remove(clientId)
                latest.isEmpty()
            }
            withTimeoutOrNull(END_WAIT_MILLIS) {
                while (retryable(requests.send(AmcMethod.Delete, listOf("live", "runs", clientId)))) delay(RETRY_MILLIS)
            }
            lock.withLock {
                runIds.entries.removeAll { it.value == clientId }
                if (stopStream && latest.isEmpty()) { streamJob?.cancel(); streamJob = null }
            }
        }
    }

    override fun result(commandId: String, done: Boolean, reason: String?) {
        scope.launch {
            val body = buildJsonObject {
                put("outcome", if (done) "done" else "refused")
                put("reason", reason?.take(200)?.let(::JsonPrimitive) ?: JsonNull)
            }.toString()
            withTimeoutOrNull(END_WAIT_MILLIS) {
                while (retryable(requests.send(AmcMethod.Post, listOf("live", "commands", commandId, "result"), body = body))) delay(RETRY_MILLIS)
            }
        }
    }

    /** Sends what changed, and repeats every run's status at least every [HEARTBEAT_MILLIS]. */
    private suspend fun work() {
        while (true) {
            withTimeoutOrNull(HEARTBEAT_MILLIS / 4) { wake.receive() }
            val due = lock.withLock {
                latest.values.filter { status -> sent[status.clientId] != status || now() - (sentAt[status.clientId] ?: 0) >= HEARTBEAT_MILLIS }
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
                        is AmcAdminResult.Failed -> sentAt[status.clientId] = now() - if (retryable(result)) HEARTBEAT_MILLIS - RETRY_MILLIS * 5 else 0
                    }
                }
            }
        }
    }

    private fun body(status: LiveRunStatus) = buildJsonObject {
        status.profileName?.trim()?.take(200)?.takeIf { it.isNotEmpty() }?.let { put("profileName", it) }
        status.browser?.trim()?.take(200)?.takeIf { it.isNotEmpty() }?.let { put("browser", it) }
        put("routine", status.routine)
        status.module?.trim()?.take(200)?.takeIf { it.isNotEmpty() }?.let { put("module", it) }
        put("phase", status.phase)
        status.detail?.trim()?.take(500)?.takeIf { it.isNotEmpty() }?.let { put("detail", it) }
        put("refreshAllowed", status.refreshAllowed)
        status.movedAt?.let { put("movedAt", kotlin.time.Instant.fromEpochMilliseconds(it).toString()) }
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
                                snapshot.runs.forEach { run -> run.clientId?.let { lock.withLock { runIds[run.id] = it } } }
                                snapshot.commands.forEach { offer(it) }
                            }
                            "command" -> decode(CommandReply.serializer(), event.data)?.let { offer(it.command) }
                        }
                    }
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (_: Exception) { }
            delay(wait)
            wait = (wait * 2).coerceAtMost(LONGEST_RETRY_MILLIS)
        }
    }

    private suspend fun offer(command: WireCommand) {
        if (command.status != "pending" || command.kind != "refresh") return
        val clientId = lock.withLock { runIds[command.runId]?.takeIf { it in latest && handled.add(command.id) } } ?: return
        mutableRequests.emit(LiveRefreshRequest(command.id, clientId))
    }

    private fun retryable(result: AmcAdminResult<String>) =
        result is AmcAdminResult.Failed && result.problem in setOf(AmcProblem.Offline, AmcProblem.RateLimited, AmcProblem.ServerTrouble)

    private fun <T> decode(serializer: kotlinx.serialization.KSerializer<T>, text: String): T? =
        runCatching { json.decodeFromString(serializer, text) }.getOrNull()

    @Serializable private class WireRun(val id: String, val clientId: String? = null)
    @Serializable private class RunReply(val run: WireRun)
    @Serializable private class WireCommand(val id: String, val runId: String, val kind: String = "", val status: String = "")
    @Serializable private class CommandReply(val command: WireCommand)
    @Serializable private class Snapshot(val runs: List<WireRun> = emptyList(), val commands: List<WireCommand> = emptyList())

    internal companion object {
        const val HEARTBEAT_MILLIS = 60_000L
        const val RETRY_MILLIS = 2_000L
        const val LONGEST_RETRY_MILLIS = 15_000L
        const val END_WAIT_MILLIS = 10_000L
    }
}
