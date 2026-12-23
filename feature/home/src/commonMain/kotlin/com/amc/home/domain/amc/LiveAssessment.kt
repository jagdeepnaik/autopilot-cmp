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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

// Live assessments, the computer's side (09_LIVE_ASSESSMENT_API.md; owner decision, 2 December 2026): the questions of
// a running assessment go to the phones of the same AMC account, which answer the ones the bank doesn't have.

/** One question on the page. [key] identifies it in this attempt; [questionKey] is the Q&A bank's. */
data class LiveQuestion(
    val key: String,
    val module: String,
    val text: String,
    val options: List<String>,
    val questionKey: String,
    val number: Int? = null,
    val total: Int? = null,
)

enum class LiveSource(val wire: String) { Bank("bank"), Remote("remote"), Manual("manual") }

/** A phone's answer to the question [key]. */
data class LiveAnswer(val key: String, val option: String)

/** [blocked] says why an assessment can't start yet, in words; null while AMC and a phone both answer. */
data class LiveAssessmentState(
    val active: Boolean = false,
    val connected: Boolean = false,
    val blocked: String? = LIVE_STARTING,
)

const val LIVE_STARTING = "connecting to AMC"

interface LiveAssessment {
    val state: StateFlow<LiveAssessmentState>
    val answers: Flow<LiveAnswer>

    /** Connects and shows the run on the phones; the same run again only updates its module. */
    fun begin(profileName: String, module: String)
    fun update(module: String, inAssessment: Boolean)

    /** Asks the phones; once per [LiveQuestion.key]. */
    fun ask(question: LiveQuestion)

    /** A question answered on the page: shown on the phones, and settles one that was asked. */
    fun answered(question: LiveQuestion, option: String, source: LiveSource)

    /** An asked question that left the page without an answer. */
    fun withdraw(key: String)
    fun end()
}

object NoLiveAssessment : LiveAssessment {
    override val state: StateFlow<LiveAssessmentState> =
        MutableStateFlow(LiveAssessmentState(blocked = "AMC is not available on this computer")).asStateFlow()
    override val answers: Flow<LiveAnswer> = emptyFlow()
    override fun begin(profileName: String, module: String) = Unit
    override fun update(module: String, inAssessment: Boolean) = Unit
    override fun ask(question: LiveQuestion) = Unit
    override fun answered(question: LiveQuestion, option: String, source: LiveSource) = Unit
    override fun withdraw(key: String) = Unit
    override fun end() = Unit
}

/**
 * Holds the connection while a run lasts. Everything sent goes through one queue, in order, and is repeated until AMC
 * has it (its client ids make a repeat harmless), so a lost connection delays but never loses a question.
 */
@OptIn(ExperimentalUuidApi::class)
class AmcLiveAssessment(
    private val requests: AmcRequests,
    private val scope: CoroutineScope,
    private val now: () -> Long,
    private val newUuid: () -> String = { Uuid.random().toString() },
    /** The browser this run is in, so AMC keeps one live assessment per browser (null: one per computer, as before). */
    private val runKey: () -> String? = { null },
) : LiveAssessment {
    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
    }
    private val mutableState = MutableStateFlow(LiveAssessmentState())
    override val state = mutableState.asStateFlow()
    private val mutableAnswers = MutableSharedFlow<LiveAnswer>(extraBufferCapacity = 64)
    override val answers = mutableAnswers.asSharedFlow()

    private class Run(val clientId: String, val profileName: String, val module: String) {
        val queue = Channel<suspend () -> Unit>(Channel.UNLIMITED)
        var job: Job? = null
        var sessionId: String? = null
        var readyAt: Long? = null
        var problem: AmcProblem? = null
        var phase: Pair<String, Boolean>? = null
        var sentPhase: Pair<String, Boolean>? = null
        var settle: Job? = null
        val asked = mutableMapOf<String, LiveQuestion>()
        val ids = mutableMapOf<String, String>()
        val settled = mutableSetOf<String>()
        val delivered = mutableSetOf<String>()

        // Answers that arrived before the reply that says which question they belong to.
        val early = mutableMapOf<String, WireQuestion>()
    }

    private var run: Run? = null

    override fun begin(profileName: String, module: String) {
        run?.let { return update(module, inAssessment = false) }
        val started = Run(newUuid(), profileName.trim().take(200).ifEmpty { "Sagar Mein Yog" }, name(module))
        run = started
        mutableState.value = LiveAssessmentState(active = true)
        started.job = scope.launch {
            launch { stream(started) }
            launch { checks(started) }
            launch {
                val body = buildJsonObject {
                    put("clientId", started.clientId)
                    put("profileName", started.profileName)
                    put("module", started.module)
                    runKey()?.let { put("runKey", it) }
                }
                started.sessionId = deliver(started, AmcMethod.Post, listOf("live", "sessions"), body.toString())
                    ?.let { decode(SessionReply.serializer(), it) }?.session?.id
                publish(started)
                if (started.sessionId == null) return@launch
                for (send in started.queue) send()
            }
        }
    }

    override fun update(module: String, inAssessment: Boolean) {
        val current = run ?: return
        val next = name(module) to inAssessment
        if (current.phase == next) return
        current.phase = next
        // Sent once it has held for STATE_SETTLE_MILLIS: a page between two questions, or read in parts, flickers
        // between phases every reading, and sending each flip used up AMC's live limit for the whole account
        // (5 December 2026), so phones stopped hearing the run.
        current.settle?.cancel()
        current.settle = scope.launch {
            delay(STATE_SETTLE_MILLIS)
            val settled = current.phase ?: return@launch
            if (settled == current.sentPhase) return@launch
            current.sentPhase = settled
            current.queue.trySend {
                val body =
                    buildJsonObject {
                        put("module", settled.first)
                        put("phase", if (settled.second) "assessment" else "waiting")
                    }
                deliver(
                    current,
                    AmcMethod.Put,
                    listOf("live", "sessions", current.sessionId!!, "state"),
                    body.toString(),
                )
            }
        }
    }

    override fun ask(question: LiveQuestion) {
        val current = run ?: return
        if (question.key in current.asked) return
        current.asked[question.key] = question
        sendQuestion(current, question, null, null)
    }

    override fun answered(question: LiveQuestion, option: String, source: LiveSource) {
        val current = run ?: return
        if (!current.settled.add(question.key)) return
        val index = question.options.indexOf(option)
        if (index < 0) return
        if (question.key !in
            current.asked
        ) {
            return sendQuestion(
                current,
                question,
                index,
                source.takeIf { it != LiveSource.Remote } ?: LiveSource.Manual,
            )
        }
        current.queue.trySend {
            val id = current.ids[question.key] ?: return@trySend
            val body = buildJsonObject {
                put("outcome", "done")
                put("source", source.wire)
                put("chosen", index)
            }
            deliver(current, AmcMethod.Post, listOf("live", "questions", id, "settle"), body.toString())
        }
    }

    override fun withdraw(key: String) {
        val current = run ?: return
        if (key !in current.asked || !current.settled.add(key)) return
        current.queue.trySend {
            val id = current.ids[key] ?: return@trySend
            deliver(current, AmcMethod.Post, listOf("live", "questions", id, "settle"), """{"outcome":"withdrawn"}""")
        }
    }

    override fun end() {
        val ended = run ?: return
        run = null
        mutableState.value = LiveAssessmentState()
        // What is still queued is dropped: ending withdraws every open question on AMC anyway.
        ended.job?.cancel()
        ended.settle?.cancel()
        val id = ended.sessionId ?: return
        scope.launch {
            withTimeoutOrNull(END_WAIT_MILLIS) {
                while (retryable(
                        requests.send(AmcMethod.Post, listOf("live", "sessions", id, "end"), body = "{}"),
                    )
                ) {
                    delay(FIRST_RETRY_MILLIS)
                }
            }
        }
    }

    private fun sendQuestion(current: Run, question: LiveQuestion, chosen: Int?, source: LiveSource?) {
        val clientId = newUuid()
        current.queue.trySend {
            val body = buildJsonObject {
                put("clientId", clientId)
                put("module", name(question.module))
                put("question", question.text.trim().take(4_000))
                put("questionKey", question.questionKey)
                put(
                    "options",
                    buildJsonArray {
                        question.options.forEach { add(JsonPrimitive(it.trim().take(1_000))) }
                    },
                )
                put("number", question.number?.takeIf { it in 1..500 }?.let(::JsonPrimitive) ?: JsonNull)
                put("total", question.total?.takeIf { it in 1..500 }?.let(::JsonPrimitive) ?: JsonNull)
                put("source", source?.wire?.let(::JsonPrimitive) ?: JsonNull)
                put("chosen", chosen?.let(::JsonPrimitive) ?: JsonNull)
            }
            val id =
                deliver(
                    current,
                    AmcMethod.Post,
                    listOf("live", "sessions", current.sessionId!!, "questions"),
                    body.toString(),
                )
                    ?.let { decode(QuestionReply.serializer(), it) }?.question?.id ?: return@trySend
            current.ids[question.key] = id
            current.early.remove(id)?.let { offer(current, it) }
        }
    }

    /** Repeats until AMC answers; null when AMC refused it for good (or the sign-in ended). */
    private suspend fun deliver(current: Run, method: AmcMethod, path: List<String>, body: String): String? {
        var wait = FIRST_RETRY_MILLIS
        while (true) {
            when (val result = requests.send(method, path, body = body)) {
                is AmcAdminResult.Done -> {
                    current.problem = null
                    return result.value
                }

                is AmcAdminResult.Failed -> {
                    current.problem = result.problem
                    if (!retryable(result)) return null
                }
            }
            delay(wait)
            wait = (wait * 2).coerceAtMost(LONGEST_RETRY_MILLIS)
        }
    }

    private fun retryable(result: AmcAdminResult<String>) = result is AmcAdminResult.Failed &&
        result.problem in setOf(AmcProblem.Offline, AmcProblem.RateLimited, AmcProblem.ServerTrouble)

    private suspend fun stream(current: Run) {
        var wait = FIRST_RETRY_MILLIS
        while (true) {
            runCatchingStream {
                requests.stream(listOf("live", "stream")).collect { event ->
                    wait = FIRST_RETRY_MILLIS
                    connected(current, true)
                    when (event.event) {
                        "snapshot" -> decode(Snapshot.serializer(), event.data)?.questions.orEmpty().filter {
                            it.status ==
                                "answered"
                        }.forEach { offer(current, it) }

                        "answer" -> decode(QuestionReply.serializer(), event.data)?.let { offer(current, it.question) }
                    }
                }
            }
            connected(current, false)
            delay(wait)
            wait = (wait * 2).coerceAtMost(LONGEST_RETRY_MILLIS)
        }
    }

    private suspend fun runCatchingStream(block: suspend () -> Unit) {
        try {
            coroutineScope { block() }
        } catch (
            cancelled: kotlinx.coroutines.CancellationException,
        ) {
            throw cancelled
        } catch (_: Exception) { }
    }

    private fun offer(current: Run, question: WireQuestion) {
        val key = current.ids.entries.firstOrNull { it.value == question.id }?.key
        if (key == null) {
            current.early[question.id] = question
            return
        }
        val option = question.chosen?.let { current.asked[key]?.options?.getOrNull(it) } ?: return
        if (key in current.settled || !current.delivered.add(key)) return
        mutableAnswers.tryEmit(LiveAnswer(key, option))
    }

    /** Both must really answer: this computer's connection, and a phone within [READY_FOR_MILLIS]. */
    private suspend fun checks(current: Run) {
        while (true) {
            val id = current.sessionId
            if (id != null && state.value.connected) {
                when (
                    val result = requests.send(
                        AmcMethod.Post,
                        listOf("live", "sessions", id, "check"),
                        body = "{}",
                    )
                ) {
                    is AmcAdminResult.Done -> {
                        current.problem = null
                        if (decode(ReadyReply.serializer(), result.value)?.ready == true) current.readyAt = now()
                    }

                    is AmcAdminResult.Failed -> current.problem = result.problem
                }
            }
            publish(current)
            delay(if (blockedReason(current) == null) CHECK_EVERY_MILLIS else CHECK_WHEN_BLOCKED_MILLIS)
        }
    }

    private fun connected(current: Run, value: Boolean) {
        if (run !== current) return
        mutableState.update { it.copy(connected = value) }
        publish(current)
    }

    private fun publish(current: Run) {
        if (run === current) mutableState.update { it.copy(blocked = blockedReason(current)) }
    }

    private fun blockedReason(current: Run): String? = when {
        current.problem == AmcProblem.SignInNeeded -> "sign in to AMC on this computer"

        current.problem == AmcProblem.NotAllowed || current.problem == AmcProblem.Unavailable ->
            "AMC refused the " +
                "live connection for this account"

        !state.value.connected || current.sessionId == null -> LIVE_STARTING

        current.readyAt.let {
            it == null || now() - it > READY_FOR_MILLIS
        } -> "open AutoPilot on your phone, signed in to the same AMC account"

        else -> null
    }

    private fun name(module: String) = module.trim().take(200).ifEmpty { "Assessment" }
    private fun <T> decode(serializer: kotlinx.serialization.KSerializer<T>, text: String): T? =
        runCatching { json.decodeFromString(serializer, text) }.getOrNull()

    @Serializable private class WireId(val id: String)

    @Serializable private class SessionReply(val session: WireId)

    @Serializable private class ReadyReply(val ready: Boolean = false)

    @Serializable private class WireQuestion(val id: String, val status: String = "", val chosen: Int? = null)

    @Serializable private class QuestionReply(val question: WireQuestion)

    @Serializable private class Snapshot(val questions: List<WireQuestion> = emptyList())

    internal companion object {
        const val FIRST_RETRY_MILLIS = 1_000L
        const val LONGEST_RETRY_MILLIS = 15_000L
        const val CHECK_EVERY_MILLIS = 8_000L
        const val CHECK_WHEN_BLOCKED_MILLIS = 3_000L
        const val READY_FOR_MILLIS = 15_000L
        const val END_WAIT_MILLIS = 10_000L
        const val STATE_SETTLE_MILLIS = 2_000L
    }
}
