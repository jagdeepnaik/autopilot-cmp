package com.amc.autopilot.network

import com.amc.common.hash.Sha256
import kotlinx.serialization.Serializable

/**
 * The AMC API (private/docs/shared/01_QA_SYNC_API.md, 02_DIAGNOSTICS_AND_DOWNLOADS_API.md and
 * 03_ACCOUNTS_AND_MACHINES_API.md). Only Q&A banks, the account's own session, this computer's hashed
 * machine ID, sanitised routine run logs and the admin's account administration travel through it.
 */
interface AmcApi {
    /** [machineId] is the hashed [MachineIdentity.machineId], never the raw identifier. */
    suspend fun login(
        email: String,
        password: String,
        deviceName: String,
        machineId: String,
        platform: String,
    ): AmcSession
    suspend fun refresh(refreshToken: String): AmcSession
    suspend fun logout(refreshToken: String)
    suspend fun entries(accessToken: String, bank: String, after: Long, limit: Int): AmcEntriesPage

    /** `GET /api/qa/banks`: each bank's highest revision and approved entry count. */
    suspend fun banks(accessToken: String): List<AmcBankSummary> = throw AmcApiException.NotFound()
    suspend fun submit(accessToken: String, bank: String, submissions: List<AmcSubmission>): List<AmcSubmissionResult>

    /** One part of this account's copy of [bank] (06_QA_COPIES_AND_REVIEW_API.md); a server without copies answers 404. */
    suspend fun sendCopy(accessToken: String, bank: String, part: AmcCopyPart): AmcCopyReceipt =
        throw AmcApiException.NotFound()

    /**
     * `PUT …/smy/profiles` (08_SMY_PROGRESS_API.md): each SMY profile's summary per module, 1 to
     * [SMY_PROFILES_PER_REQUEST] a request; returns how many AMC saved. A server without it answers 404.
     */
    suspend fun sendSmyProgress(accessToken: String, profiles: List<AmcSmyProfile>): Int =
        throw AmcApiException.NotFound()

    /** `POST /api/diagnostics/runs` with [body] (a [RunLogUploadBody]) gzipped; returns `stored` or `duplicate`. */
    suspend fun uploadRun(accessToken: String, body: String): String

    /** `POST /api/auth/app/change-password`; a session in the reply (if AMC sends one) replaces the current one. */
    suspend fun changePassword(accessToken: String, currentPassword: String, newPassword: String): AmcSession? =
        throw AmcApiException.NotFound()

    /** `POST /api/auth/app/browser-link`: a one-time link for the default browser. */
    suspend fun browserLink(accessToken: String): AmcBrowserLink = throw AmcApiException.NotFound()

    suspend fun adminAccounts(
        accessToken: String,
        status: String?,
        query: String?,
        page: Int,
        pageSize: Int,
    ): AmcAccountsPage = throw AmcApiException.NotFound()
    suspend fun adminCreateAccount(accessToken: String, request: AmcCreateAccountRequest): AmcCreatedAccountResponse =
        throw AmcApiException.NotFound()
    suspend fun adminUpdateAccount(accessToken: String, id: String, request: AmcUpdateAccountRequest): AmcAccountWire =
        throw AmcApiException.NotFound()
    suspend fun adminResetPassword(accessToken: String, id: String): String = throw AmcApiException.NotFound()
    suspend fun adminMachines(accessToken: String, status: String?, page: Int, pageSize: Int): AmcMachinesPage =
        throw AmcApiException.NotFound()
    suspend fun adminApproveMachine(accessToken: String, id: String): AmcMachineWire = throw AmcApiException.NotFound()
    suspend fun adminRevokeMachine(accessToken: String, id: String): AmcMachineWire = throw AmcApiException.NotFound()

    /** Server-sent events of a signed-in route ([path] relative to the namespace), until the connection ends. */
    fun stream(accessToken: String, path: List<String>): kotlinx.coroutines.flow.Flow<AmcStreamEvent> =
        kotlinx.coroutines.flow.flow { throw AmcApiException.NotFound() }

    /**
     * Any signed-in route of AutoPilot's namespace ([path] relative to it, for example `smy/profiles`), answering the
     * response body. Used by the phone's monitor screens (SMY progress and Q&A review), which own their wire models.
     */
    suspend fun request(
        accessToken: String,
        method: String,
        path: List<String>,
        query: Map<String, String>,
        body: String?,
    ): String = throw AmcApiException.NotFound()

    /**
     * A signed-in file of AutoPilot's namespace ([path] relative to it), passed to [write] in pieces as it arrives
     * (the in-app update, 02_DIAGNOSTICS_AND_DOWNLOADS_API.md). [write] gets a buffer and how many of its bytes are new.
     */
    suspend fun download(accessToken: String, path: List<String>, write: suspend (ByteArray, Int) -> Unit): Unit =
        throw AmcApiException.NotFound()
}

/** Failures carry no response body, token or request detail, so they are safe to log or show. */
sealed class AmcApiException(message: String) : Exception(message) {
    class Unauthorized : AmcApiException("AMC refused the session")
    class RateLimited(val retryAfterSeconds: Long?) : AmcApiException("AMC asked to wait")
    class ServerTrouble(val status: Int) : AmcApiException("AMC server error $status")
    class Offline : AmcApiException("AMC could not be reached")
    class Rejected(val status: Int) : AmcApiException("AMC rejected the request ($status)")
    class NotFound : AmcApiException("AMC does not know this bank")

    /** `403`, with the contract's [code] (for example `MACHINE_PENDING`) when AMC sent one. */
    class Forbidden(val code: String?) : AmcApiException("AMC refused the request (${code ?: "403"})")

    /** `409`: for example approving a machine beyond the account's limit. */
    class Conflict(val code: String?) : AmcApiException("AMC reported a conflict (${code ?: "409"})")

    companion object {
        const val MACHINE_PENDING = "MACHINE_PENDING"
        const val MACHINE_REVOKED = "MACHINE_REVOKED"
        const val ACCOUNT_DISABLED = "ACCOUNT_DISABLED"
        const val PASSWORD_CHANGE_REQUIRED = "PASSWORD_CHANGE_REQUIRED"
    }
}

/** [canReviewQa]: the admin or an AutoPilot reviewer at sign-in or refresh (01_QA_SYNC_API.md); a hint for what to show. */
@Serializable
data class AmcUser(val id: String, val name: String, val role: String? = null, val canReviewQa: Boolean = false)

@Serializable data class AmcMachineRef(val id: String, val status: String? = null)

@Serializable data class AmcSession(
    val accessToken: String,
    val accessTokenExpiresIn: Long,
    val refreshToken: String,
    val refreshTokenExpiresAt: String? = null,
    val user: AmcUser,
    val machine: AmcMachineRef? = null,
    /** The account still has its temporary password: only change-password and logout work. */
    val mustChangePassword: Boolean = false,
) {
    /** Never prints tokens. */
    override fun toString() = "AmcSession(user=${user.name})"
}

@Serializable data class AmcOption(val position: Int, val text: String)

/** [answerKey] is the routine file's own `qa_answers.answer_key`, opaque to AMC. */
@Serializable data class AmcAnswer(val text: String, val answerKey: String)

/**
 * Identity: (bank, bankName, module, questionKey), the unique key of the routine file's `qa_questions`.
 * [authoritative] marks an admin's correction, whose answers replace every local answer; servers that
 * predate it leave it out, which reads as false.
 */
@Serializable data class AmcEntry(
    val id: String,
    val bank: String,
    val bankName: String,
    val module: String,
    val question: String,
    val questionKey: String,
    val options: List<AmcOption>,
    val answers: List<AmcAnswer>,
    val source: String? = null,
    val status: String,
    val revision: Long,
    val updatedAt: String? = null,
    val authoritative: Boolean = false,
) {
    val retired get() = status == "retired"
}

@Serializable data class AmcEntriesPage(val entries: List<AmcEntry>, val nextAfter: Long, val hasMore: Boolean)

@Serializable data class AmcBankSummary(val bank: String, val revision: Long = 0, val entryCount: Int = 0)

@Serializable data class AmcBanksResponse(val banks: List<AmcBankSummary>)

/**
 * A question this app answers differently from AMC (or AMC has no approved entry for), with this app's answer.
 * [kind] is `confirmed` (the user confirmed it), `learned` (seen right on a page) or `automatic` (any other save).
 */
@Serializable data class AmcCopyDifference(
    val bankName: String,
    val module: String,
    val question: String,
    val questionKey: String,
    val options: List<AmcOption>,
    val answer: AmcAnswer,
    val kind: String,
) {
    /** The contract's limits (as for submissions, with at most 12 options); a difference outside them isn't sent. */
    fun fitsContract(): Boolean =
        bankName.isNotBlank() && bankName.length <= 200 && module.isNotBlank() && module.length <= 200 &&
            question.isNotBlank() && question.length <= 4_000 && questionKey.matches(HEX_KEY) && options.size <= 12 &&
            options.all { it.text.isNotBlank() && it.text.length <= 1_000 } &&
            answer.text.isNotBlank() && answer.text.length <= 1_000 && answer.answerKey.isNotBlank() &&
            answer.answerKey.length <= 1_000

    private companion object {
        val HEX_KEY = Regex("^[0-9a-f]{64}$")
    }
}

/** One part of a copy: [copyId] is the same for all [parts]; at most [COPY_PART_SIZE] differences a part. */
@Serializable
data class AmcCopyPart(val copyId: String, val part: Int, val parts: Int, val differences: List<AmcCopyDifference>)

@Serializable data class AmcCopyReceipt(val received: Int, val complete: Boolean)

/** The contract's largest part, and its most parts (so at most 10,000 differences a copy). */
const val COPY_PART_SIZE = 500
const val COPY_MAX_PARTS = 20

/** Where an answer was learned: [kind] `quiz`, `assessment`, `phone` or `browser`; [name] the quiz or assessment. */
@Serializable data class AmcOrigin(val kind: String, val name: String) {
    companion object {
        private val KINDS = setOf("quiz", "assessment", "phone", "browser")

        /** The contract's origin, or null when what was stored doesn't fit it (sent without one, never refused). */
        fun of(kind: String?, name: String?): AmcOrigin? =
            if (kind in KINDS && name != null && name.isNotBlank()) AmcOrigin(kind!!, name.trim().take(200)) else null
    }
}

@Serializable data class AmcSubmission(
    val clientId: String,
    val bankName: String,
    val module: String,
    val question: String,
    val questionKey: String,
    val options: List<AmcOption>,
    val answer: AmcAnswer,
    val learnedAt: String? = null,
    val reviewedAt: String? = null,
    /** Where the answer was learned (01_QA_SYNC_API.md, `origin`); null when this computer didn't record it. */
    val origin: AmcOrigin? = null,
) {
    /** The contract's size limits; an answer outside them can never be sent. */
    fun fitsContract(): Boolean = bankName.isNotBlank() && bankName.length <= 200 &&
        module.isNotBlank() && module.length <= 200 &&
        question.isNotBlank() && question.length <= 4_000 &&
        options.size in 2..12 && options.all { it.text.isNotBlank() && it.text.length <= 1_000 } &&
        answer.text.isNotBlank() && answer.text.length <= 1_000

    /**
     * The contract's key format: `questionKey` is 64 lowercase hex, `answerKey` is the file's normalised
     * answer text (1–1,000 characters). Kept apart from [fitsContract]: an answer whose keys don't match
     * waits on this computer instead of being given up.
     */
    fun keysFitContract(): Boolean = HEX_KEY.matches(questionKey) && answer.answerKey.length in 1..1_000

    private companion object {
        val HEX_KEY = Regex("[0-9a-f]{64}")
    }
}

@Serializable data class AmcSubmissionResult(val clientId: String, val status: String) {
    companion object {
        /** Every status AMC returns means the submission is stored: mark it sent. */
        val SENT = setOf("pending", "accepted", "duplicate", "already_known", "conflict")
    }
}

/** What secure storage keeps between app starts. The access token is never stored. */
@Serializable data class AmcCredentials(
    val refreshToken: String,
    val userName: String,
    val userId: String,
    val refreshTokenExpiresAt: String? = null,
    val role: String? = null,
    val mustChangePassword: Boolean = false,
    val canReviewQa: Boolean = false,
) {
    override fun toString() = "AmcCredentials(user=$userName)"
}

/**
 * The accounts kept on a phone besides the signed-in one (owner decision, 1 December 2026), most recently used first.
 * Kept in platform secure storage, like [AmcCredentials]; never logged.
 */
@Serializable data class AmcKeptAccounts(val accounts: List<AmcCredentials> = emptyList()) {
    override fun toString() = "AmcKeptAccounts(${accounts.size})"
}

/** The local routine Q&A files, one per AMC bank. */
interface AmcQaStore {
    val banks: List<String>

    /** The highest revision applied for [bank], or null when its file is unavailable. */
    suspend fun lastRevision(bank: String): Long?

    /** Applies one page and advances the bank's cursor to [nextAfter] in the same transaction. */
    suspend fun apply(bank: String, entries: List<AmcEntry>, nextAfter: Long): Boolean

    /**
     * Like [apply]; [complete] marks the first download's last page in the same transaction, after which course
     * routines may use the file.
     */
    suspend fun apply(bank: String, entries: List<AmcEntry>, nextAfter: Long, complete: Boolean): Boolean =
        apply(bank, entries, nextAfter)

    /** Whether [bank]'s file is on this computer and complete; sync touches only [QaBankStatus.Ready] files. */
    suspend fun status(bank: String): QaBankStatus = QaBankStatus.Ready

    /** Creates [bank]'s empty file for the first download (an existing file is kept); false when it couldn't. */
    suspend fun create(bank: String): Boolean = true

    /** Confirmed answers not yet sent, oldest first; null when the file is unavailable. */
    suspend fun pending(bank: String, limit: Int): List<AmcSubmission>?

    /** Maps client id to its outcome (an AMC status, or a local reason it can't be sent). */
    suspend fun markSubmitted(bank: String, statuses: Map<String, String>): Boolean
    suspend fun pendingCount(): Int

    /** This file's differences from AMC, for the account's copy; null when the file is unavailable. */
    suspend fun differences(bank: String): List<AmcCopyDifference>? = emptyList()

    /** A small value kept in [bank]'s file (the copy's fingerprint and time); null when absent or unavailable. */
    suspend fun copyState(bank: String, key: String): String? = null
    suspend fun setCopyState(bank: String, key: String, value: String): Boolean = false
}

/** A device without routine Q&A files (Android for now): the sign-in and run logs work, and there is nothing to sync. */
object NoAmcQaStore : AmcQaStore {
    override val banks: List<String> = emptyList()
    override suspend fun lastRevision(bank: String): Long? = null
    override suspend fun apply(bank: String, entries: List<AmcEntry>, nextAfter: Long) = false
    override suspend fun status(bank: String) = QaBankStatus.Missing
    override suspend fun create(bank: String) = false
    override suspend fun pending(bank: String, limit: Int): List<AmcSubmission>? = null
    override suspend fun markSubmitted(bank: String, statuses: Map<String, String>) = false
    override suspend fun pendingCount() = 0
}

/** The browser-link reply; [url] carries a one-time secret in its fragment and is never logged. */
@Serializable data class AmcBrowserLink(val url: String, val expiresIn: Long? = null) {
    override fun toString() = "AmcBrowserLink(expiresIn=$expiresIn)"
}

@Serializable data class AmcAccountWire(
    val id: String,
    val name: String,
    val email: String,
    val role: String? = null,
    val status: String? = null,
    val machineLimit: Int = 1,
    val approvedMachines: Int = 0,
    val pendingMachines: Int = 0,
    val mustChangePassword: Boolean = false,
    val createdAt: String? = null,
    val lastSignInAt: String? = null,
)

@Serializable data class AmcAccountsPage(
    val accounts: List<AmcAccountWire>,
    val page: Int = 1,
    val pageSize: Int = 0,
    val total: Int = 0,
)

@Serializable data class AmcCreateAccountRequest(val name: String, val email: String, val machineLimit: Int)

/** [temporaryPassword] is shown once to the admin; [toString] never prints it. */
@Serializable data class AmcCreatedAccountResponse(val account: AmcAccountWire, val temporaryPassword: String) {
    override fun toString() = "AmcCreatedAccountResponse(account=${account.id})"
}

/** Only the fields that change are sent. */
@Serializable
data class AmcUpdateAccountRequest(val name: String? = null, val machineLimit: Int? = null, val status: String? = null)

@Serializable data class AmcMachineAccount(val id: String, val name: String? = null, val email: String? = null)

/** The machine record. `machineId` (the hash) is read past on purpose: the app never shows or keeps another machine's ID. */
@Serializable data class AmcMachineWire(
    val id: String,
    val label: String = "",
    val platform: String? = null,
    val status: String? = null,
    val firstSeenAt: String? = null,
    val lastSeenAt: String? = null,
    val approvedAt: String? = null,
    val account: AmcMachineAccount? = null,
    /** The app version its newest session reported (admin list only; 03_ACCOUNTS_AND_MACHINES_API.md). */
    val appVersion: String? = null,
)

@Serializable data class AmcMachinesPage(
    val machines: List<AmcMachineWire>,
    val page: Int = 1,
    val pageSize: Int = 0,
    val total: Int = 0,
)

/** A routine Q&A database file: not there yet, partly downloaded, or ready for course routines. */
enum class QaBankStatus { Missing, Partial, Ready }

/** Thrown by a download's writer to stop it: the file is larger than published, or it can't be saved. */
class DownloadWriteException(message: String) : Exception(message)

/** One server-sent event: its name and its JSON. */
data class AmcStreamEvent(val event: String, val data: String)

/**
 * Sagar Mein Yog progress for AMC (private/docs/shared/08_SMY_PROGRESS_API.md; owner decision, 1 December 2026):
 * a summary per module of each SMY profile, nothing else. Never sent: page text, attempt details, certificate files,
 * time spent, the course site's sign-in, or any other routine's records (DGS included).
 */
@Serializable data class AmcSmyModule(
    val module: String,
    val videosCompleted: Int,
    val videosTotal: Int,
    val quizzesCompleted: Int,
    val quizzesTotal: Int,
    val assessmentPassed: Boolean,
    val assessmentBestScore: Double?,
    val certificateSaved: Boolean,
    /** Quiz answers this module's quizzes taught or corrected (owner decision, 2 December 2026). */
    val quizAnswersLearned: Int = 0,
    /** Assessment attempts whose result page this computer saw. */
    val assessmentAttempts: Int = 0,
)

/** [profileKey] is this app's key for the profile (`sagarmeinyog:<normalised name>`); AMC keeps only its hash. */
@Serializable data class AmcSmyProfile(
    val profileKey: String,
    val displayName: String,
    val checkedAt: String,
    val modules: List<AmcSmyModule>,
) {
    /** What decides whether it must be sent again: everything but nothing secret (there is nothing secret in it). */
    val fingerprint: String get() = Sha256.hex(
        (
            listOf(profileKey, displayName, checkedAt) + modules.map {
                "${it.module}|${it.videosCompleted}/${it.videosTotal}|${it.quizzesCompleted}/${it.quizzesTotal}|" +
                    "${it.assessmentPassed}|${it.assessmentBestScore}|${it.certificateSaved}|${it.quizAnswersLearned}|${it.assessmentAttempts}"
            }
            ).joinToString("\n").encodeToByteArray(),
    )
}

/** The contract's largest request. */
const val SMY_PROFILES_PER_REQUEST = 20

/** What AMC's public `GET /api/app/:platform` says is the newest build for this platform. */
data class LatestBuild(val version: String, val build: Int?, val downloadUrl: String?)
