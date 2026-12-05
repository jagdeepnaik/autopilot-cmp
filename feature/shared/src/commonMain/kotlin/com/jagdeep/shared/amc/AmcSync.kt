package com.jagdeep.shared.amc

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * AMC: the account the app requires before anything else (owner decision, 1 December 2026; the sign-in screen in
 * App), the routine Q&A banks it keeps in step, and the sanitised routine run logs for diagnosing stuck routines.
 * Course automation owns the engine; the sign-in screen and Settings show its state and sign in and out. Holds no
 * credentials: tokens never leave the engine.
 */
interface AmcSync {
    val state: StateFlow<AmcSyncState>

    /** The password is used for this one request and never kept. */
    suspend fun signIn(email: String, password: String): AmcSignInResult

    /** Ends the session on AMC when reachable, and always forgets it on this computer. */
    suspend fun signOut()

    /** Starts a sync now unless one is running. Does nothing while signed out. */
    fun syncNow()

    /** A confirmed answer was saved; uploads it shortly (several saves share one sync). */
    fun answersChanged()

    /**
     * Syncs the Q&A files with AMC and waits for it, at most about half a minute: called before every routine (owner
     * request, 4 December 2026). False when signed out, offline or AMC failed; the routine then uses the local files.
     */
    suspend fun syncBeforeRun(): Boolean = false

    /**
     * Chooses a new password while the account must change its temporary one. Neither password is kept;
     * the new one must have at least [MIN_PASSWORD_LENGTH] characters.
     */
    suspend fun changePassword(currentPassword: String, newPassword: String): AmcPasswordChangeResult = AmcPasswordChangeResult.Unavailable

    /**
     * A one-time link that signs the default browser on this computer in to AMC (valid about a minute).
     * The link carries a secret: open it, never log or show it.
     */
    suspend fun browserLink(): AmcBrowserLinkResult = AmcBrowserLinkResult.Failed(AmcProblem.Unavailable)

    /** Account and machine administration; works only while the signed-in account is the admin. */
    val admin: AmcAdmin get() = NoAmcAdmin

    /** Signed-in requests to AutoPilot's namespace, for the phone's monitor screens. */
    val requests: AmcRequests get() = NoAmcRequests

    /**
     * Downloads every routine Q&A database not yet on this computer from AMC (the first download; no Q&A file
     * ships with the app). Each page is saved in one transaction with its cursor, so a cancelled or failed download
     * continues where it stopped the next time this is called. Progress is [AmcSyncState.qaDatabases]. Does
     * nothing while signed out or while a download is running.
     */
    fun downloadQaDatabases() = Unit

    /** Stops a running download; what was saved stays and the next download continues from there. */
    fun cancelQaDownload() = Unit

    /** Approved entries per bank key on AMC (`GET /api/qa/banks`), for the download offer; null when unknown. */
    suspend fun qaBankSizes(): Map<String, Int>? = null

    /**
     * Several accounts on one phone (owner decision, 1 December 2026; [AmcSyncState.holdsSeveral]): keeps the
     * signed-in account's session and shows the sign-in screen for another. Does nothing where only one is kept.
     */
    suspend fun addAccount() = Unit

    /** Leaves the sign-in screen that [addAccount] opened and goes back to the account kept last. */
    suspend fun cancelAddAccount() = Unit

    /** Makes the kept account [id] (one of [AmcSyncState.otherAccounts]) the signed-in one, keeping the current. */
    suspend fun switchAccount(id: String) = Unit

    companion object {
        /** The contract's shortest allowed password. */
        const val MIN_PASSWORD_LENGTH = 12
    }
}

/**
 * [role] is AMC's role for the account; `admin` shows the admin pages. [canReviewQa]: the admin or an AutoPilot
 * reviewer, as at the last sign-in or refresh; AMC checks it again on every review request. [id] is AMC's account
 * id (null in older tests); it tells kept accounts apart.
 */
data class AmcAccount(val name: String, val role: String? = null, val canReviewQa: Boolean = false, val id: String? = null) {
    val isAdmin: Boolean get() = role == ADMIN_ROLE

    /** What the account is in AutoPilot, in words. */
    val roleLabel: String get() = when {
        isAdmin -> "Admin"
        canReviewQa -> "AutoPilot Reviewer"
        else -> "AutoPilot User"
    }

    companion object { const val ADMIN_ROLE = "admin" }
}

enum class AmcSyncOutcome { Synced, Offline, ServerTrouble, RateLimited, SignInNeeded, StorageProblem }

/**
 * One exchange with AMC, for the desktop's AMC sync section (owner request, 3 December 2026): [what] was synced
 * ("Answers", "SMY progress", "Run logs"…), [result] in a few words, [ok] false when it failed and is tried again
 * later. Kept for this app session only, newest first.
 */
data class AmcSyncEvent(val atMillis: Long, val what: String, val result: String, val ok: Boolean = true)

/** A failed sync's outcome in a few words. */
fun AmcSyncOutcome.shortText(): String = when (this) {
    AmcSyncOutcome.Synced -> "Done"
    AmcSyncOutcome.Offline -> "Offline. Retrying later."
    AmcSyncOutcome.ServerTrouble -> "AMC unavailable. Retrying later."
    AmcSyncOutcome.RateLimited -> "Too many requests. Retrying later."
    AmcSyncOutcome.SignInNeeded -> "Sign in needed."
    AmcSyncOutcome.StorageProblem -> "Couldn't read the Q&A files."
}

/** Why AMC ended a session, so Settings can say what happened. */
enum class AmcSessionEnd { Expired, MachineRevoked, AccountDisabled }

data class AmcSyncState(
    /** False where sync isn't offered (iOS, or no secure storage on this computer). */
    val available: Boolean = false,
    /**
     * True where the app may be used only once signed in to AMC (desktop and Android). With [available] false as
     * well, this computer can't keep a sign-in (no secure storage) and the app can't be used until it can.
     */
    val signInRequired: Boolean = false,
    /** True once the saved sign-in (if any) has been read at start, so the sign-in screen never flashes for it. */
    val restored: Boolean = false,
    val account: AmcAccount? = null,
    val syncing: Boolean = false,
    val lastSyncAtMillis: Long? = null,
    val lastOutcome: AmcSyncOutcome? = null,
    /** Approved answers downloaded and answers sent in the last successful sync. */
    val lastDownloaded: Int = 0,
    val lastSent: Int = 0,
    val pendingUploads: Int = 0,
    /** Finished routine run logs on this computer that AMC hasn't received yet. */
    val runLogsWaiting: Int = 0,
    /** AMC ended the session (expired or signed out elsewhere); the user needs to sign in again. */
    val signInExpired: Boolean = false,
    /** Why the session ended, when AMC said; null for an ordinary expiry or while signed in. */
    val sessionEnd: AmcSessionEnd? = null,
    /** Signed in with a temporary password: nothing syncs until a new password is chosen. */
    val passwordChangeRequired: Boolean = false,
    /** True where several accounts can be kept and switched between (phones only, owner decision, 1 December 2026). */
    val holdsSeveral: Boolean = false,
    /** The other kept accounts, most recently used first; the signed-in one is [account]. */
    val otherAccounts: List<AmcAccount> = emptyList(),
    /** The sign-in screen is open to add an account while the others stay kept; it offers Cancel. */
    val addingAccount: Boolean = false,
    /** The routine Q&A databases on this computer and the first download; empty where there are none (mobile). */
    val qaDatabases: QaDatabasesState = QaDatabasesState(),
    /** Every exchange with AMC since the app started, newest first (at most [AmcSyncEvent] 200). */
    val history: List<AmcSyncEvent> = emptyList(),
)

/** A routine Q&A database file: not there yet, partly downloaded, or ready for course routines. */
enum class QaBankStatus { Missing, Partial, Ready }

/** One AMC bank (the contract's key, for example `smy`) and its file on this computer. */
data class QaBankFile(val bank: String, val status: QaBankStatus) {
    val label: String get() = QaBanks.label(bank)
}

/**
 * The first download of the routine Q&A databases. [banks] lists every bank this computer syncs; [downloading] is
 * true while a download runs, with [currentBank] and [entriesDownloaded] (this download's entries so far).
 * [problem] says why the last download stopped early ([cancelled] when the user stopped it).
 */
data class QaDatabasesState(
    val banks: List<QaBankFile> = emptyList(),
    val downloading: Boolean = false,
    val currentBank: String? = null,
    val entriesDownloaded: Int = 0,
    val problem: AmcSyncOutcome? = null,
    val cancelled: Boolean = false,
) {
    /** Banks still to download (missing or partly downloaded). */
    val needed: List<QaBankFile> get() = banks.filter { it.status != QaBankStatus.Ready }
    val banksReady: Int get() = banks.count { it.status == QaBankStatus.Ready }
    /** True once some bank was partly downloaded: the next download continues it. */
    val partial: Boolean get() = banks.any { it.status == QaBankStatus.Partial }
}

/** The contract's four banks, in order, with their names and approximate sizes (used when AMC can't be asked). */
object QaBanks {
    val keys: List<String> = listOf("smy", "olp", "seagull", "marinesamraj")

    fun label(bank: String): String = when (bank) {
        "smy" -> "Sagar Mein Yog"
        "olp" -> "Ocean Learning Platform"
        "seagull" -> "Seagull CES"
        "marinesamraj" -> "MarineSamraj"
        else -> bank
    }

    /** Approximate entry counts (November 2026): about 59,000 in all. MarineSamraj starts empty and is learned. */
    val approximateEntries: Map<String, Int> = mapOf("smy" to 700, "olp" to 24_500, "seagull" to 34_000, "marinesamraj" to 0)
}

enum class AmcSignInResult {
    SignedIn, WrongEmailOrPassword, Offline, RateLimited, ServerTrouble, SecureStorageUnavailable, Unavailable,
    /** AMC recorded this computer; the admin has to approve it before it can sign in. */
    MachinePending,
    /** The admin revoked this computer for the account. */
    MachineRevoked,
    AccountDisabled,
    /** This computer's identifier couldn't be read, so AMC can't approve it. */
    ComputerNotIdentified,
}

enum class AmcPasswordChangeResult { Changed, TooShort, WrongCurrentPassword, Offline, RateLimited, ServerTrouble, SignInNeeded, Unavailable }

/** A failure of an account request, in terms Settings can explain. Carries no server text or token. */
enum class AmcProblem { Offline, RateLimited, ServerTrouble, SignInNeeded, NotAllowed, NotFound, Conflict, Invalid, Unavailable }

sealed interface AmcBrowserLinkResult {
    /** [url] holds a one-time secret: open it and drop it. [toString] never prints it. */
    class Link(val url: String) : AmcBrowserLinkResult { override fun toString() = "Link(…)" }
    data class Failed(val problem: AmcProblem) : AmcBrowserLinkResult
}

object NoAmcSync : AmcSync {
    private val unavailable = MutableStateFlow(AmcSyncState()).asStateFlow()
    override val state: StateFlow<AmcSyncState> = unavailable
    override suspend fun signIn(email: String, password: String) = AmcSignInResult.Unavailable
    override suspend fun signOut() = Unit
    override fun syncNow() = Unit
    override fun answersChanged() = Unit
}

enum class AmcMethod { Get, Post, Patch, Put, Delete }

/**
 * Any signed-in route of AutoPilot's namespace on AMC (07_AUTOPILOT_API_V1.md), [path] relative to it, for example
 * `listOf("smy", "profiles")`. The engine adds the token, refreshes it and ends the session as for every other call;
 * the caller gets the response body (JSON) or a [AmcProblem], never a token or the server's error text.
 */
interface AmcRequests {
    suspend fun send(method: AmcMethod, path: List<String>, query: Map<String, String> = emptyMap(), body: String? = null): AmcAdminResult<String>

    /**
     * Server-sent events of [path], for as long as they are collected. Ends (or fails) when the connection is lost or
     * AMC ends it; the caller connects again.
     */
    fun stream(path: List<String>): kotlinx.coroutines.flow.Flow<AmcStreamEvent> = kotlinx.coroutines.flow.emptyFlow()

    /**
     * A signed-in file of [path], passed to [write] in pieces as it arrives (the in-app update). Not retried: a lost
     * connection fails it ([AmcProblem.Offline]) and the caller starts again. [write] may throw
     * [DownloadWriteException] to stop it ([AmcProblem.Invalid]).
     */
    suspend fun download(path: List<String>, write: suspend (ByteArray, Int) -> Unit): AmcAdminResult<Unit> =
        AmcAdminResult.Failed(AmcProblem.Unavailable)
}

/** Thrown by a download's writer to stop it: the file is larger than published, or it can't be saved. */
class DownloadWriteException(message: String) : Exception(message)

/** One server-sent event: its name and its JSON. */
data class AmcStreamEvent(val event: String, val data: String)

object NoAmcRequests : AmcRequests {
    override suspend fun send(method: AmcMethod, path: List<String>, query: Map<String, String>, body: String?) =
        AmcAdminResult.Failed(AmcProblem.Unavailable)
}
