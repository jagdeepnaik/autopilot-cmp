package com.amc.monitor.data

import com.amc.monitor.kit.AppError
import com.amc.monitor.kit.AppResult
import com.amc.shared.amc.AmcAdminResult
import com.amc.shared.amc.AmcMethod
import com.amc.shared.amc.AmcProblem
import com.amc.shared.amc.AmcRequests
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

// The phone's monitor talks to AutoPilot's own namespace only (07_AUTOPILOT_API_V1.md), through the signed-in engine,
// which holds the tokens. Paths here are relative to /api/apps/autopilot/v1.

// A null where the phone has a default (AMC sends `"profileName": null` for a start set for later) reads as that
// default; without it the whole snapshot failed to read and the phone stayed Offline (owner report, 5 December 2026).
internal val monitorJson =
    Json {
        ignoreUnknownKeys = true
        explicitNulls = false
        encodeDefaults = true
        coerceInputValues =
            true
    }

/** AMC's problem, in the monitor's words. The server's own text never reaches the phone. */
internal fun AmcProblem.toAppError(): AppError = when (this) {
    AmcProblem.Offline -> AppError.Offline
    AmcProblem.RateLimited -> AppError.TooManyRequests
    AmcProblem.SignInNeeded -> AppError.Unauthorised
    AmcProblem.NotAllowed -> AppError.Forbidden
    AmcProblem.NotFound -> AppError.NotFound
    AmcProblem.Conflict -> AppError.Validation("This changed on AMC in the meantime. Refresh and try again.")
    AmcProblem.Invalid -> AppError.Validation("AMC didn't accept that. Check it and try again.")
    AmcProblem.ServerTrouble -> AppError.Server(500)
    AmcProblem.Unavailable -> AppError.Unexpected
}

/** One call: the body decoded with [serializer], or the problem. */
internal suspend fun <T> AmcRequests.call(
    method: AmcMethod,
    path: List<String>,
    serializer: KSerializer<T>,
    query: Map<String, String?> = emptyMap(),
    body: String? = null,
): AppResult<T> {
    val sent = send(method, path, query.filterValues { it != null }.mapValues { it.value!! }, body)
    return when (sent) {
        is AmcAdminResult.Failed -> AppResult.Failure(sent.problem.toAppError())

        is AmcAdminResult.Done -> try {
            AppResult.Success(monitorJson.decodeFromString(serializer, sent.value.ifBlank { "{}" }))
        } catch (_: Exception) {
            AppResult.Failure(AppError.Unexpected)
        }
    }
}

private suspend fun AmcRequests.change(method: AmcMethod, path: List<String>, body: String): AppResult<Unit> =
    when (val sent = send(method, path, emptyMap(), body)) {
        is AmcAdminResult.Failed -> AppResult.Failure(sent.problem.toAppError())
        is AmcAdminResult.Done -> AppResult.Success(Unit)
    }

/** Q&A review and the Q&A database (contract 01) and the copies (contract 06), for the admin and reviewers. */
class QaApi(private val requests: AmcRequests) {

    suspend fun banks(): AppResult<ApiBanks> =
        requests.call(AmcMethod.Get, listOf("qa", "banks"), ApiBanks.serializer())

    /** [status]: `pending`, `conflict`, `approved`, `rejected` or `already_known`. */
    suspend fun submissions(
        status: String,
        bank: String?,
        page: Int,
        pageSize: Int = PAGE_SIZE,
    ): AppResult<ApiSubmissionPage> = requests.call(
        AmcMethod.Get,
        listOf("qa", "submissions"),
        ApiSubmissionPage.serializer(),
        mapOf("status" to status, "bank" to bank, "page" to "$page", "pageSize" to "$pageSize"),
    )

    suspend fun approve(id: String): AppResult<Unit> =
        requests.change(AmcMethod.Post, listOf("qa", "submissions", id, "approve"), "{}")

    suspend fun reject(id: String, reason: String?): AppResult<Unit> = requests.change(
        AmcMethod.Post,
        listOf("qa", "submissions", id, "reject"),
        monitorJson.encodeToString(ApiRejectRequest.serializer(), ApiRejectRequest(reason.clean())),
    )

    suspend fun entries(search: EntrySearch): AppResult<ApiEntryPage> = requests.call(
        AmcMethod.Get,
        listOf("qa", "entries"),
        ApiEntryPage.serializer(),
        mapOf(
            "bank" to search.bank,
            "q" to search.query.clean(),
            "problem" to search.problem,
            "status" to search.status,
            "page" to "${search.page}",
            "pageSize" to "${search.pageSize}",
        ),
    )

    suspend fun problems(
        bank: String?,
        kind: String?,
        page: Int,
        pageSize: Int = PAGE_SIZE,
    ): AppResult<ApiProblemPage> = requests.call(
        AmcMethod.Get,
        listOf("qa", "problems"),
        ApiProblemPage.serializer(),
        mapOf("bank" to bank, "kind" to kind, "page" to "$page", "pageSize" to "$pageSize"),
    )

    suspend fun entry(id: String): AppResult<ApiEntryDetail> =
        requests.call(AmcMethod.Get, listOf("qa", "entries", id), ApiEntryDetail.serializer())

    /** The correct answers, by option position; answers the updated entry. */
    suspend fun correct(id: String, answerPositions: List<Int>, note: String?): AppResult<ApiEntryDetail> =
        requests.call(
            AmcMethod.Patch,
            listOf("qa", "entries", id),
            ApiEntryDetail.serializer(),
            body = monitorJson.encodeToString(
                ApiCorrectionRequest.serializer(),
                ApiCorrectionRequest(answerPositions, note.clean()),
            ),
        )

    suspend fun retire(id: String, note: String?): AppResult<Unit> = requests.change(
        AmcMethod.Post,
        listOf("qa", "entries", id, "retire"),
        monitorJson.encodeToString(ApiNoteRequest.serializer(), ApiNoteRequest(note.clean())),
    )

    suspend fun restore(id: String, note: String?): AppResult<Unit> = requests.change(
        AmcMethod.Post,
        listOf("qa", "entries", id, "restore"),
        monitorJson.encodeToString(ApiNoteRequest.serializer(), ApiNoteRequest(note.clean())),
    )

    /** Where AutoPilot apps' copies differ from AMC (contract 06). [kind]: `missing`, `differs` or null. */
    suspend fun copies(bank: String?, kind: String?, page: Int, pageSize: Int = PAGE_SIZE): AppResult<ApiCopyPage> =
        requests.call(
            AmcMethod.Get,
            listOf("qa", "copies"),
            ApiCopyPage.serializer(),
            mapOf("bank" to bank, "kind" to kind, "page" to "$page", "pageSize" to "$pageSize"),
        )

    /** Makes [answerKey] AMC's answer, or with null keeps AMC's; `answerKey` is always sent, as AMC requires. */
    suspend fun decide(question: CopyQuestion, answerKey: String?, note: String?): AppResult<ApiCopyDecided> {
        val body: JsonObject = buildJsonObject {
            put("bank", question.bank)
            put("bankName", question.bankName)
            put("module", question.module)
            put("questionKey", question.questionKey)
            if (answerKey == null) put("answerKey", JsonNull) else put("answerKey", answerKey)
            note.clean()?.let { put("note", it) }
        }
        return requests.call(
            AmcMethod.Post,
            listOf("qa", "copies", "decide"),
            ApiCopyDecided.serializer(),
            body = body.toString(),
        )
    }

    companion object {
        const val PAGE_SIZE = 20
    }
}

/** SMY progress (contract 08, "Reading progress in AutoPilot"): every profile for a reviewer, else the account's own. */
class SmyApi(private val requests: AmcRequests) {

    suspend fun profiles(
        query: String?,
        status: String?,
        sort: String,
        machine: String?,
        page: Int,
        pageSize: Int = PAGE_SIZE,
    ): AppResult<ApiSmyProfilePage> = requests.call(
        AmcMethod.Get,
        listOf("smy", "profiles"),
        ApiSmyProfilePage.serializer(),
        mapOf(
            "q" to query.clean(),
            "status" to status,
            "sort" to sort,
            "machine" to machine,
            "page" to "$page",
            "pageSize" to "$pageSize",
        ),
    )

    suspend fun profile(id: String): AppResult<ApiSmyProfileEnvelope> =
        requests.call(AmcMethod.Get, listOf("smy", "profiles", id), ApiSmyProfileEnvelope.serializer())

    companion object {
        const val PAGE_SIZE = 20
    }
}

/** A search of the Q&A database; null values are left out of the query. */
data class EntrySearch(
    val bank: String? = null,
    val query: String? = null,
    val problem: String? = null,
    /** `approved` or `retired`; null for both. */
    val status: String? = null,
    val page: Int = 1,
    val pageSize: Int = QaApi.PAGE_SIZE,
)

/** A question in the Q&A copies, as AMC identifies it (contract 06). */
data class CopyQuestion(val bank: String, val bankName: String, val module: String, val questionKey: String)

private fun String?.clean(): String? = this?.trim()?.takeIf(String::isNotEmpty)
