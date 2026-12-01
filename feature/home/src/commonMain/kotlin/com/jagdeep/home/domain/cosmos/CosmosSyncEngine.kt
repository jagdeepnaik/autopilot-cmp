package com.jagdeep.home.domain.cosmos

import com.jagdeep.home.domain.Sha256

import com.jagdeep.persistence.preferences.SecurePreferencesStore
import com.jagdeep.shared.cosmos.CosmosAccount
import com.jagdeep.shared.cosmos.CosmosAccountQuery
import com.jagdeep.shared.cosmos.CosmosAccountStatus
import com.jagdeep.shared.cosmos.CosmosAdmin
import com.jagdeep.shared.cosmos.CosmosAdminAccount
import com.jagdeep.shared.cosmos.CosmosAdminMachine
import com.jagdeep.shared.cosmos.CosmosAdminResult
import com.jagdeep.shared.cosmos.CosmosBrowserLinkResult
import com.jagdeep.shared.cosmos.CosmosCreatedAccount
import com.jagdeep.shared.cosmos.CosmosMachineStatus
import com.jagdeep.shared.cosmos.CosmosMethod
import com.jagdeep.shared.cosmos.CosmosPage
import com.jagdeep.shared.cosmos.CosmosPasswordChangeResult
import com.jagdeep.shared.cosmos.CosmosProblem
import com.jagdeep.shared.cosmos.CosmosRequests
import com.jagdeep.shared.cosmos.CosmosSessionEnd
import com.jagdeep.shared.cosmos.CosmosSignInResult
import com.jagdeep.shared.cosmos.CosmosSync
import com.jagdeep.shared.cosmos.CosmosSyncOutcome
import com.jagdeep.shared.cosmos.CosmosSyncState
import com.jagdeep.shared.cosmos.CosmosTemporaryPassword
import com.jagdeep.shared.cosmos.QaBankFile
import com.jagdeep.shared.cosmos.QaBankStatus
import com.jagdeep.shared.cosmos.QaDatabasesState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** How often a signed-in app checks in with Cosmos when nothing else made it (15 minutes). */
const val COSMOS_CHECK_EVERY_MILLIS: Long = 15 * 60_000

/**
 * Downloads approved Cosmos answers into the routine Q&A files and uploads the answers the user
 * confirmed. The app requires its sign-in before anything else (the sign-in screen); once signed in it is
 * offline-first: every failure just waits for the next attempt, and it never touches a running routine (routines keep reading the same
 * files, which only ever gain exact, approved entries).
 *
 * The access token lives only in memory; the refresh token only in [credentials] (platform secure
 * storage). Neither is ever logged, and nor are this computer's machine ID, one-time browser links or
 * the temporary passwords the admin creates.
 */
class CosmosSyncEngine(
    private val api: CosmosApi,
    private val local: CosmosQaStore,
    private val credentials: SecurePreferencesStore<CosmosCredentials>,
    private val scope: CoroutineScope,
    private val now: () -> Long,
    private val deviceName: String,
    private val log: (String) -> Unit = {},
    private val sleep: suspend (Long) -> Unit = { delay(it) },
    private val debounceMillis: Long = 10_000,
    private val retryLaterMillis: List<Long> = listOf(60_000, 5 * 60_000, 15 * 60_000, 60 * 60_000),
    /**
     * While signed in, a sync this often even when nothing changed here: it brings Cosmos's changes, and it is how the
     * app learns that Cosmos ended the session (password changed or reset, computer revoked, account disabled), so the
     * sign-in screen comes back within this time. The apps pass [COSMOS_CHECK_EVERY_MILLIS]; null (tests) turns it off.
     */
    private val checkEveryMillis: Long? = null,
    /** At most one copy of a bank this often (06_QA_COPIES_AND_REVIEW_API.md: at most once an hour). */
    private val copyEveryMillis: Long = 60 * 60_000,
    /** A new copy's id (a UUID); replaceable in tests. */
    private val newCopyId: () -> String = ::randomUuid,
    /** Finished routine run logs to upload (diagnostics contract); none on platforms without them. */
    private val runLogs: RunLogOutbox = NoRunLogOutbox,
    /** This computer's identifier; only its hash ([MachineIdentity]) is sent, with every sign-in. */
    private val machine: MachineIdentifierSource = NoMachineIdentifier,
    /** Each SMY profile's progress summary (08_SMY_PROGRESS_API.md); none on platforms without course progress. */
    private val smyProgress: SmyProgressOutbox = NoSmyProgressOutbox,
    /**
     * The other accounts kept on this device (phones only, owner decision, 1 December 2026), in platform secure
     * storage like [credentials]; null keeps one account, as on desktop.
     */
    private val kept: SecurePreferencesStore<CosmosKeptAccounts>? = null,
) : CosmosSync {
    private val mutableState = MutableStateFlow(CosmosSyncState(available = true, signInRequired = true, holdsSeveral = kept != null))
    override val state: StateFlow<CosmosSyncState> = mutableState.asStateFlow()

    private val syncRequests = Channel<Unit>(Channel.CONFLATED)
    private val tokenMutex = Mutex()
    private var accessToken: String? = null
    private var accessExpiresAt = 0L
    private var currentSync: Job? = null
    private var debounce: Job? = null
    private var retryLater: Job? = null
    private var failures = 0
    private var started = false
    private val runLogRequests = Channel<Unit>(Channel.CONFLATED)
    private var runLogUpload: Job? = null
    private var runLogRetry: Job? = null
    private var runLogFailures = 0
    private var machineIdentity: MachineIdentity? = null
    private var qaDownload: Job? = null

    /** Restores a saved session and syncs once; call once at app start. */
    fun start() {
        if (started) return
        started = true
        scope.launch {
            for (request in syncRequests) {
                val job = scope.launch { syncOnce() }
                currentSync = job
                job.join()
            }
        }
        checkEveryMillis?.let { every ->
            scope.launch {
                while (true) {
                    delay(every)
                    if (state.value.account != null) syncNow()
                }
            }
        }
        scope.launch {
            for (request in runLogRequests) {
                val job = scope.launch { uploadRunLogsOnce() }
                runLogUpload = job
                job.join()
            }
        }
        scope.launch {
            val saved = runCatching { credentials.data.first() }.getOrNull()
            val others = keptAccounts()
            mutableState.update { it.copy(otherAccounts = others.map { kept -> kept.account() }) }
            refreshQaDatabases()
            refreshPendingCount()
            refreshRunLogCount()
            // A sign-in that finished first has already asked for its own sync.
            if (saved != null && state.value.account == null) {
                mutableState.update { it.copy(account = saved.account(), passwordChangeRequired = saved.mustChangePassword) }
                syncNow()
                // A download that was cancelled, failed or interrupted by quitting carries on.
                if (!saved.mustChangePassword) downloadQaDatabasesIfNeeded()
            }
            // The sign-in screen waits for this, so a saved sign-in never shows it for a moment.
            mutableState.update { it.copy(restored = true) }
            // Runs that ended while the app was closed, or while signed out.
            if (saved != null) uploadRunLogs()
        }
    }

    override suspend fun signIn(email: String, password: String): CosmosSignInResult {
        val identity = identity() ?: return CosmosSignInResult.ComputerNotIdentified
        val session = try { api.login(email.trim(), password, deviceName, identity.machineId, identity.platform) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (error: CosmosApiException) { return when (error) {
            is CosmosApiException.Unauthorized, is CosmosApiException.Rejected -> CosmosSignInResult.WrongEmailOrPassword
            is CosmosApiException.Offline -> CosmosSignInResult.Offline
            is CosmosApiException.RateLimited -> CosmosSignInResult.RateLimited
            is CosmosApiException.Forbidden -> when (error.code) {
                CosmosApiException.MACHINE_PENDING -> CosmosSignInResult.MachinePending
                CosmosApiException.MACHINE_REVOKED -> CosmosSignInResult.MachineRevoked
                CosmosApiException.ACCOUNT_DISABLED -> CosmosSignInResult.AccountDisabled
                else -> CosmosSignInResult.ServerTrouble
            }
            is CosmosApiException.ServerTrouble, is CosmosApiException.NotFound, is CosmosApiException.Conflict -> CosmosSignInResult.ServerTrouble
        } }
        catch (_: Exception) { return CosmosSignInResult.ServerTrouble }
        val saved = tokenMutex.withLock {
            try {
                credentials.save(CosmosCredentials(session.refreshToken, session.user.name, session.user.id, session.refreshTokenExpiresAt, session.user.role, session.mustChangePassword,
                    session.user.canReviewQa))
                remember(session)
                // Signing in again to a kept account replaces its kept session, which is then ended on Cosmos.
                val others = keptAccounts()
                val replaced = others.filter { it.userId == session.user.id }
                if (replaced.isNotEmpty()) {
                    runCatching { keep(others - replaced.toSet()) }
                    replaced.forEach { old -> scope.launch { runCatching { api.logout(old.refreshToken) } } }
                }
                true
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { false }
        }
        if (!saved) {
            // Without secure storage the session can't be kept, so end it rather than leave it open.
            runCatching { api.logout(session.refreshToken) }
            return CosmosSignInResult.SecureStorageUnavailable
        }
        failures = 0
        mutableState.update { it.copy(account = CosmosAccount(session.user.name, session.user.role, session.user.canReviewQa, session.user.id), signInExpired = false, sessionEnd = null,
            lastOutcome = null, passwordChangeRequired = session.mustChangePassword, addingAccount = false, otherAccounts = keptAccounts().map { kept -> kept.account() }) }
        if (session.mustChangePassword) {
            log("Signed in to Cosmos; a new password is needed before syncing")
            return CosmosSignInResult.SignedIn
        }
        log("Signed in to Cosmos")
        // Cosmos is the source of truth: the routine Q&A databases download at once (owner decision, 1 December 2026).
        refreshQaDatabases()
        downloadQaDatabasesIfNeeded()
        syncNow()
        uploadRunLogs()
        return CosmosSignInResult.SignedIn
    }

    /** Hashes this computer's identifier once (it may start a short system command, so off the caller's thread). */
    private suspend fun identity(): MachineIdentity? = machineIdentity ?: withContext(Dispatchers.Default) { MachineIdentity.of(machine) }?.also { machineIdentity = it }

    override suspend fun changePassword(currentPassword: String, newPassword: String): CosmosPasswordChangeResult {
        if (newPassword.length < CosmosSync.MIN_PASSWORD_LENGTH) return CosmosPasswordChangeResult.TooShort
        if (currentPassword.isEmpty()) return CosmosPasswordChangeResult.WrongCurrentPassword
        if (state.value.account == null) return CosmosPasswordChangeResult.SignInNeeded
        suspend fun once(token: String) = retrying(networkAttempts = 1) { api.changePassword(token, currentPassword, newPassword) }
        val reply = try {
            val token = validAccessToken()
            try { once(token) }
            catch (_: CosmosApiException.Unauthorized) {
                // The access token may have just been revoked: refresh once. A second 401 is the current password.
                val fresh = refreshAccessToken(rejected = token)
                try { once(fresh) } catch (_: CosmosApiException.Unauthorized) { return CosmosPasswordChangeResult.WrongCurrentPassword }
            }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: SignInNeeded) { return CosmosPasswordChangeResult.SignInNeeded }
        catch (error: CosmosApiException.Forbidden) {
            if (endsSession(error.code) != null) { endSession(error.code); return CosmosPasswordChangeResult.SignInNeeded }
            return CosmosPasswordChangeResult.WrongCurrentPassword
        }
        catch (_: CosmosApiException.Rejected) { return CosmosPasswordChangeResult.WrongCurrentPassword }
        catch (_: CosmosApiException.Offline) { return CosmosPasswordChangeResult.Offline }
        catch (_: CosmosApiException.RateLimited) { return CosmosPasswordChangeResult.RateLimited }
        catch (_: Exception) { return CosmosPasswordChangeResult.ServerTrouble }
        val stored = tokenMutex.withLock {
            try {
                val saved = credentials.data.first() ?: return@withLock false
                if (reply != null) {
                    credentials.save(saved.copy(refreshToken = reply.refreshToken, userName = reply.user.name, userId = reply.user.id,
                        refreshTokenExpiresAt = reply.refreshTokenExpiresAt, role = reply.user.role ?: saved.role, mustChangePassword = false))
                    remember(reply)
                } else {
                    credentials.save(saved.copy(mustChangePassword = false))
                    // The old access token may still carry the temporary-password limit: get a fresh one next time.
                    accessToken = null
                    accessExpiresAt = 0
                }
                true
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { false }
        }
        mutableState.update { it.copy(passwordChangeRequired = false) }
        refreshQaDatabases()
        downloadQaDatabasesIfNeeded()
        log("Changed the Cosmos password")
        if (!stored) log("Couldn't update the saved Cosmos session; sign in again if syncing stops")
        syncNow()
        uploadRunLogs()
        return CosmosPasswordChangeResult.Changed
    }

    override suspend fun browserLink(): CosmosBrowserLinkResult {
        if (state.value.account == null) return CosmosBrowserLinkResult.Failed(CosmosProblem.SignInNeeded)
        if (state.value.passwordChangeRequired) return CosmosBrowserLinkResult.Failed(CosmosProblem.NotAllowed)
        // One attempt only: each link is single-use, and a retried request would only mint another.
        return try { CosmosBrowserLinkResult.Link(authed(networkAttempts = 1) { token -> api.browserLink(token) }.url) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (error: Exception) { CosmosBrowserLinkResult.Failed(problemOf(error)) }
    }

    override val admin: CosmosAdmin = object : CosmosAdmin {
        override suspend fun accounts(query: CosmosAccountQuery) = adminCall {
            val page = authed { token -> api.adminAccounts(token, query.status?.wire, query.search.trim().takeIf { it.isNotEmpty() }, query.page, query.pageSize) }
            CosmosPage(page.accounts.map(::account), page.page, page.pageSize, page.total)
        }

        override suspend fun createAccount(name: String, email: String, machineLimit: Int) = adminCall {
            val created = authed(networkAttempts = 1) { token -> api.adminCreateAccount(token, CosmosCreateAccountRequest(name.trim(), email.trim(), machineLimit)) }
            CosmosCreatedAccount(account(created.account), CosmosTemporaryPassword(created.temporaryPassword))
        }

        override suspend fun updateAccount(id: String, name: String?, machineLimit: Int?, status: CosmosAccountStatus?) = adminCall {
            account(authed(networkAttempts = 1) { token -> api.adminUpdateAccount(token, id, CosmosUpdateAccountRequest(name?.trim(), machineLimit, status?.wire)) })
        }

        override suspend fun resetPassword(id: String) = adminCall {
            CosmosTemporaryPassword(authed(networkAttempts = 1) { token -> api.adminResetPassword(token, id) })
        }

        override suspend fun machines(status: CosmosMachineStatus?, page: Int, pageSize: Int) = adminCall {
            val result = authed { token -> api.adminMachines(token, status?.wire, page, pageSize) }
            CosmosPage(result.machines.map(::machine), result.page, result.pageSize, result.total)
        }

        override suspend fun approveMachine(id: String) = adminCall { machine(authed(networkAttempts = 1) { token -> api.adminApproveMachine(token, id) }) }

        override suspend fun revokeMachine(id: String) = adminCall { machine(authed(networkAttempts = 1) { token -> api.adminRevokeMachine(token, id) }) }
    }

    override val requests: CosmosRequests = object : CosmosRequests {
        override suspend fun send(method: CosmosMethod, path: List<String>, query: Map<String, String>, body: String?) = adminCall {
            // Reads may retry; a change is sent once, so a lost reply never applies it twice.
            authed(networkAttempts = if (method == CosmosMethod.Get) ATTEMPTS else 1) { token -> api.request(token, method.name.uppercase(), path, query, body) }
        }
    }

    private suspend fun <T> adminCall(block: suspend () -> T): CosmosAdminResult<T> {
        if (state.value.account == null) return CosmosAdminResult.Failed(CosmosProblem.SignInNeeded)
        if (state.value.passwordChangeRequired) return CosmosAdminResult.Failed(CosmosProblem.NotAllowed)
        return try { CosmosAdminResult.Done(block()) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (error: Exception) { CosmosAdminResult.Failed(problemOf(error)) }
    }

    private fun problemOf(error: Exception): CosmosProblem = when (error) {
        is SignInNeeded, is CosmosApiException.Unauthorized -> CosmosProblem.SignInNeeded
        is PasswordChangeNeeded, is CosmosApiException.Forbidden -> CosmosProblem.NotAllowed
        is CosmosApiException.Offline -> CosmosProblem.Offline
        is CosmosApiException.RateLimited -> CosmosProblem.RateLimited
        is CosmosApiException.NotFound -> CosmosProblem.NotFound
        is CosmosApiException.Conflict -> CosmosProblem.Conflict
        is CosmosApiException.Rejected -> CosmosProblem.Invalid
        else -> CosmosProblem.ServerTrouble
    }

    private fun account(wire: CosmosAccountWire) = CosmosAdminAccount(wire.id, wire.name, wire.email, wire.role, CosmosAccountStatus.of(wire.status),
        wire.machineLimit, wire.approvedMachines, wire.pendingMachines, wire.mustChangePassword, wire.createdAt, wire.lastSignInAt)

    private fun machine(wire: CosmosMachineWire) = CosmosAdminMachine(wire.id, wire.label, wire.platform, CosmosMachineStatus.of(wire.status),
        wire.firstSeenAt, wire.lastSeenAt, wire.approvedAt, wire.account?.id, wire.account?.name, wire.account?.email)

    /** Stops everything the signed-in account was doing, before it signs out or another account takes over. */
    private fun stopWork() {
        qaDownload?.cancel()
        retryLater?.cancel()
        debounce?.cancel()
        currentSync?.cancel()
        runLogRetry?.cancel()
        runLogUpload?.cancel()
    }

    override suspend fun signOut() {
        stopWork()
        val saved = tokenMutex.withLock {
            val value = runCatching { credentials.data.first() }.getOrNull()
            accessToken = null
            accessExpiresAt = 0
            runCatching { credentials.clear() }
            value
        }
        mutableState.update { it.copy(account = null, syncing = false, signInExpired = false, sessionEnd = null, passwordChangeRequired = false, lastOutcome = null, lastSyncAtMillis = null, lastDownloaded = 0, lastSent = 0) }
        log("Signed out of Cosmos")
        // Best effort: the token is already gone from this computer whether or not Cosmos is reachable.
        if (saved != null) scope.launch { runCatching { api.logout(saved.refreshToken) } }
        // Like other apps that keep several accounts: the next kept one takes over.
        keptAccounts().firstOrNull()?.let { next -> switchAccount(next.userId) }
    }

    override suspend fun addAccount() {
        val store = kept ?: return
        stopWork()
        val parked = tokenMutex.withLock {
            val current = runCatching { credentials.data.first() }.getOrNull()
            val others = keptAccounts()
            if (current != null) {
                // Kept first, then forgotten as the signed-in one: a failure never loses the session.
                try { store.save(CosmosKeptAccounts(listOf(current) + others.filter { it.userId != current.userId })) }
                catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { return }
                runCatching { credentials.clear() }
            }
            accessToken = null
            accessExpiresAt = 0
            keptAccounts()
        }
        mutableState.update { it.copy(account = null, addingAccount = true, otherAccounts = parked.map { kept -> kept.account() }, syncing = false,
            signInExpired = false, sessionEnd = null, passwordChangeRequired = false, lastOutcome = null, lastSyncAtMillis = null, lastDownloaded = 0, lastSent = 0) }
        log("Adding another Cosmos account")
    }

    override suspend fun cancelAddAccount() {
        val back = keptAccounts().firstOrNull()
        if (back == null) mutableState.update { it.copy(addingAccount = false) } else switchAccount(back.userId)
    }

    override suspend fun switchAccount(id: String) {
        kept ?: return
        stopWork()
        val target = tokenMutex.withLock {
            val others = keptAccounts()
            val target = others.firstOrNull { it.userId == id } ?: return
            val current = runCatching { credentials.data.first() }.getOrNull()
            try { credentials.save(target) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { return }
            val rest = listOfNotNull(current?.takeIf { it.userId != id }) + others.filter { it.userId != id && it.userId != current?.userId }
            runCatching { keep(rest) }
            accessToken = null
            accessExpiresAt = 0
            target
        }
        mutableState.update { it.copy(account = target.account(), passwordChangeRequired = target.mustChangePassword, addingAccount = false,
            otherAccounts = keptAccounts().map { kept -> kept.account() }, syncing = false, signInExpired = false, sessionEnd = null, lastOutcome = null,
            lastSyncAtMillis = null, lastDownloaded = 0, lastSent = 0) }
        log("Switched Cosmos account")
        // Checks the session at once: one Cosmos ended while it was kept brings the sign-in screen back.
        syncNow()
    }

    private suspend fun keptAccounts(): List<CosmosCredentials> = kept?.let { store -> runCatching { store.data.first() }.getOrNull()?.accounts }.orEmpty()

    private suspend fun keep(accounts: List<CosmosCredentials>) {
        val store = kept ?: return
        if (accounts.isEmpty()) store.clear() else store.save(CosmosKeptAccounts(accounts))
    }

    private fun CosmosCredentials.account() = CosmosAccount(userName, role, canReviewQa, userId)

    override fun syncNow() { syncRequests.trySend(Unit) }

    /**
     * Uploads finished run logs (after each run ends, and at start-up). Does nothing on the network
     * while signed out; the waiting count still updates. Never touches a running routine.
     */
    fun uploadRunLogs() { runLogRequests.trySend(Unit) }

    private suspend fun uploadRunLogsOnce() {
        if (runCatching { credentials.data.first() }.getOrNull() == null || state.value.passwordChangeRequired) { refreshRunLogCount(); return }
        runLogRetry?.cancel()
        var retry = false
        try {
            var rounds = 0
            uploads@ while (rounds++ < MAX_PAGES) {
                val ids = runLogs.unsent(RUN_LOG_BATCH)
                if (ids.isEmpty()) break
                for (id in ids) {
                    val lines = runLogs.lines(id)
                    val body = lines?.let { RunLogUploadBody.build(id, it) }
                    if (body == null) { runLogs.mark(id, RunLogMark.Unreadable); continue }
                    val status = try { authed { token -> api.uploadRun(token, body) } }
                    // Cosmos refused this run (malformed or too large): keep it here, but don't resend it forever.
                    catch (_: CosmosApiException.Rejected) { runLogs.mark(id, RunLogMark.Rejected); continue }
                    if (status !in RunLogUploadBody.SENT) { retry = true; break@uploads }
                    runLogs.mark(id, RunLogMark.Sent)
                    refreshRunLogCount()
                }
                if (ids.size < RUN_LOG_BATCH) break
            }
            if (!retry) runLogFailures = 0
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: SignInNeeded) { }
        catch (_: PasswordChangeNeeded) { }
        catch (_: CosmosApiException.NotFound) { }
        catch (_: CosmosApiException) { retry = true }
        catch (_: StorageProblem) { retry = true }
        catch (_: Exception) { retry = true }
        refreshRunLogCount()
        if (retry && state.value.account != null) {
            val wait = retryLaterMillis[runLogFailures.coerceAtMost(retryLaterMillis.lastIndex)]
            runLogFailures++
            runLogRetry = scope.launch { delay(wait); uploadRunLogs() }
        }
    }

    private suspend fun refreshRunLogCount() {
        val count = runCatching { runLogs.waitingCount() }.getOrNull() ?: return
        mutableState.update { it.copy(runLogsWaiting = count) }
    }

    override fun answersChanged() {
        debounce?.cancel()
        debounce = scope.launch {
            refreshPendingCount()
            delay(debounceMillis)
            syncNow()
        }
    }

    private suspend fun syncOnce() {
        if (runCatching { credentials.data.first() }.getOrNull() == null || state.value.passwordChangeRequired) return
        retryLater?.cancel()
        mutableState.update { it.copy(syncing = true) }
        var downloaded = 0
        var sent = 0
        val outcome = try {
            for (bank in local.banks) {
                // Only complete files sync; the first download ([downloadQaDatabases]) fills the others.
                if (local.status(bank) != QaBankStatus.Ready) continue
                // Upload first: a confirmed answer reaches the admin's review before Cosmos's answer replaces it here.
                sent += push(bank)
                downloaded += pull(bank)
            }
            CosmosSyncOutcome.Synced
        } catch (cancelled: CancellationException) {
            mutableState.update { it.copy(syncing = false) }
            throw cancelled
        } catch (_: SignInNeeded) { CosmosSyncOutcome.SignInNeeded }
        catch (_: PasswordChangeNeeded) { CosmosSyncOutcome.SignInNeeded }
        catch (_: StorageProblem) { CosmosSyncOutcome.StorageProblem }
        catch (error: CosmosApiException) { when (error) {
            is CosmosApiException.Offline -> CosmosSyncOutcome.Offline
            is CosmosApiException.RateLimited -> CosmosSyncOutcome.RateLimited
            else -> CosmosSyncOutcome.ServerTrouble
        } }
        catch (_: Exception) { CosmosSyncOutcome.ServerTrouble }
        // The account's copy of each bank (only what differs from Cosmos) follows a successful sync, before it counts as done.
        if (outcome == CosmosSyncOutcome.Synced) sendCopies()
        // SMY progress that changed since it was last sent, after a successful sync (so it is retried while offline).
        if (outcome == CosmosSyncOutcome.Synced) sendSmyProgress()
        val pending = runCatching { local.pendingCount() }.getOrDefault(state.value.pendingUploads)
        mutableState.update { current ->
            if (current.account == null && outcome == CosmosSyncOutcome.SignInNeeded && !current.signInExpired) current.copy(syncing = false, pendingUploads = pending)
            else current.copy(
                syncing = false,
                lastOutcome = outcome,
                lastSyncAtMillis = if (outcome == CosmosSyncOutcome.Synced) now() else current.lastSyncAtMillis,
                lastDownloaded = if (outcome == CosmosSyncOutcome.Synced) downloaded else current.lastDownloaded,
                lastSent = if (outcome == CosmosSyncOutcome.Synced) sent else current.lastSent,
                pendingUploads = pending,
            )
        }
        log(when (outcome) {
            CosmosSyncOutcome.Synced -> "Cosmos sync: downloaded $downloaded, sent $sent"
            else -> "Cosmos sync stopped: $outcome"
        })
        if (outcome in RETRYABLE && state.value.account != null) {
            val wait = retryLaterMillis[failures.coerceAtMost(retryLaterMillis.lastIndex)]
            failures++
            retryLater = scope.launch { delay(wait); syncNow() }
        } else if (outcome == CosmosSyncOutcome.Synced) failures = 0
    }

    /**
     * Sends each complete bank's differences from Cosmos as this account's copy (06_QA_COPIES_AND_REVIEW_API.md) when
     * they changed since the last copy (a fingerprint kept in the file), at most once an hour a bank. A server without
     * copies (404), or any failure, just waits for a later sync; a copy never stops a sync or a routine.
     */
    private suspend fun sendCopies() {
        for (bank in local.banks) {
            try {
                if (local.status(bank) != QaBankStatus.Ready) continue
                val differences = (local.differences(bank) ?: continue).filter(CosmosCopyDifference::fitsContract)
                val fingerprint = Sha256.hex(differences.joinToString("\n") {
                    "${it.bankName}\t${it.module}\t${it.questionKey}\t${it.answer.answerKey}\t${it.kind}"
                }.encodeToByteArray())
                val sent = local.copyState(bank, COPY_SENT_KEY)
                if (sent == fingerprint) continue
                // Nothing to send and nothing sent before: just remember it.
                if (sent == null && differences.isEmpty()) { local.setCopyState(bank, COPY_SENT_KEY, fingerprint); continue }
                val lastAt = local.copyState(bank, COPY_SENT_AT_KEY)?.toLongOrNull()
                if (lastAt != null && now() - lastAt < copyEveryMillis) continue
                val copyId = newCopyId()
                val parts = differences.chunked(COPY_PART_SIZE).ifEmpty { listOf(emptyList()) }.take(COPY_MAX_PARTS)
                parts.forEachIndexed { index, chunk ->
                    authed(networkAttempts = 1) { token -> api.sendCopy(token, bank, CosmosCopyPart(copyId, index + 1, parts.size, chunk)) }
                }
                local.setCopyState(bank, COPY_SENT_KEY, fingerprint)
                local.setCopyState(bank, COPY_SENT_AT_KEY, now().toString())
                log("Cosmos copy of $bank: ${differences.size} differences sent")
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: CosmosApiException.NotFound) { return }
            catch (_: Exception) { log("Cosmos copy of $bank not sent; it is tried again after a later sync"); return }
        }
    }

    /**
     * SMY progress was saved (a video, quiz or assessment finished): sync shortly, which sends the profiles that changed. Does
     * nothing on the network while signed out.
     */
    fun smyProgressChanged() {
        // Sent at once after each video, quiz and assessment (owner decision, 2 December 2026): a second gathers the
        // records one page saves together. Offline, the next sync sends it.
        smyDebounce?.cancel()
        smyDebounce = scope.launch {
            delay(SMY_SEND_AFTER_MILLIS)
            syncNow()
        }
    }

    private var smyDebounce: Job? = null

    /**
     * Sends each SMY profile whose summary changed since it was last sent (a fingerprint per profile key), at most
     * [SMY_PROFILES_PER_REQUEST] a request. A server without it (404), or any failure, waits for a later sync; it never
     * stops a sync or a routine.
     */
    internal suspend fun sendSmyProgress() {
        try {
            val sent = smyProgress.sentFingerprints()
            val changed = smyProgress.profiles().filter { sent[it.profileKey] != it.fingerprint }
            if (changed.isEmpty()) return
            for (batch in changed.chunked(SMY_PROFILES_PER_REQUEST)) {
                authed(networkAttempts = 1) { token -> api.sendSmyProgress(token, batch) }
                smyProgress.markSent(batch.associate { it.profileKey to it.fingerprint })
            }
            log("Cosmos SMY progress: ${changed.size} ${if (changed.size == 1) "profile" else "profiles"} sent")
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: CosmosApiException.NotFound) { }
        catch (_: Exception) { log("Cosmos SMY progress not sent; it is tried again after a later sync") }
    }

    override fun downloadQaDatabases() {
        if (qaDownload?.isActive == true) return
        qaDownload = scope.launch { downloadQaDatabasesOnce() }
    }

    override fun cancelQaDownload() { qaDownload?.cancel() }

    /** Starts the download when a routine file is missing or unfinished (none on a device without routines). */
    private fun downloadQaDatabasesIfNeeded() {
        if (state.value.qaDatabases.needed.isNotEmpty()) downloadQaDatabases()
    }

    /** Waits for a running download to end (tests). */
    internal suspend fun awaitQaDownload() { qaDownload?.join() }

    override suspend fun qaBankSizes(): Map<String, Int>? {
        if (state.value.account == null || state.value.passwordChangeRequired) return null
        return try { authed(networkAttempts = 1) { token -> api.banks(token) }.associate { it.bank to it.entryCount } }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { null }
    }

    /**
     * The first download: creates each missing routine file (empty, current schema) and fills it from the entries
     * feed from revision 0, [DOWNLOAD_PAGE_SIZE] entries a page (the contract's largest). Each page is one
     * transaction with its cursor, and the last page also marks the file complete, so a cancelled or failed download
     * leaves a consistent file that the next download continues. Complete files are skipped.
     */
    private suspend fun downloadQaDatabasesOnce() {
        if (runCatching { credentials.data.first() }.getOrNull() == null || state.value.passwordChangeRequired) {
            updateQa { it.copy(problem = CosmosSyncOutcome.SignInNeeded, cancelled = false) }
            return
        }
        updateQa { it.copy(downloading = true, currentBank = null, entriesDownloaded = 0, problem = null, cancelled = false) }
        log("Q&A databases: download started")
        val outcome = try {
            for (bank in local.banks) {
                if (local.status(bank) == QaBankStatus.Ready) continue
                if (!local.create(bank)) throw StorageProblem()
                updateQa { it.copy(currentBank = bank) }
                refreshQaDatabases()
                downloadBank(bank)
                refreshQaDatabases()
            }
            CosmosSyncOutcome.Synced
        } catch (cancelled: CancellationException) {
            updateQa { it.copy(downloading = false, currentBank = null, cancelled = true) }
            log("Q&A databases: download stopped; it continues where it stopped next time")
            kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) { refreshQaDatabases() }
            throw cancelled
        } catch (_: SignInNeeded) { CosmosSyncOutcome.SignInNeeded }
        catch (_: PasswordChangeNeeded) { CosmosSyncOutcome.SignInNeeded }
        catch (_: StorageProblem) { CosmosSyncOutcome.StorageProblem }
        catch (error: CosmosApiException) { when (error) {
            is CosmosApiException.Offline -> CosmosSyncOutcome.Offline
            is CosmosApiException.RateLimited -> CosmosSyncOutcome.RateLimited
            else -> CosmosSyncOutcome.ServerTrouble
        } }
        catch (_: Exception) { CosmosSyncOutcome.ServerTrouble }
        refreshQaDatabases()
        updateQa { it.copy(downloading = false, currentBank = null, problem = outcome.takeIf { it != CosmosSyncOutcome.Synced }) }
        val entries = state.value.qaDatabases.entriesDownloaded
        log(if (outcome == CosmosSyncOutcome.Synced) "Q&A databases: download finished, $entries entries" else "Q&A databases: download stopped after $entries entries: $outcome")
        refreshPendingCount()
    }

    private suspend fun downloadBank(bank: String) {
        var after = local.lastRevision(bank) ?: throw StorageProblem()
        repeat(MAX_DOWNLOAD_PAGES) {
            val page = try { authed { token -> api.entries(token, bank, after, DOWNLOAD_PAGE_SIZE) } }
            catch (_: CosmosApiException.NotFound) {
                // Cosmos has no such bank (yet): the file stays empty, and later syncs fill it like any other.
                if (!local.apply(bank, emptyList(), after, complete = true)) throw StorageProblem()
                return
            }
            val next = maxOf(after, page.nextAfter)
            val last = !page.hasMore || next == after
            if (!local.apply(bank, page.entries.filter { it.bank == bank }, next, complete = last)) throw StorageProblem()
            updateQa { it.copy(entriesDownloaded = it.entriesDownloaded + page.entries.size) }
            if (last) return
            after = next
        }
        throw StorageProblem()
    }

    /** Reads which routine Q&A files exist and are complete. */
    private suspend fun refreshQaDatabases() {
        val banks = try { local.banks.map { bank -> QaBankFile(bank, local.status(bank)) } }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { return }
        updateQa { it.copy(banks = banks) }
    }

    private fun updateQa(change: (QaDatabasesState) -> QaDatabasesState) = mutableState.update { it.copy(qaDatabases = change(it.qaDatabases)) }

    private suspend fun pull(bank: String): Int {
        var after = local.lastRevision(bank) ?: throw StorageProblem()
        var count = 0
        repeat(MAX_PAGES) {
            val page = try { authed { token -> api.entries(token, bank, after, PAGE_SIZE) } }
            catch (_: CosmosApiException.NotFound) { return count }
            val next = maxOf(after, page.nextAfter)
            if (!local.apply(bank, page.entries.filter { it.bank == bank }, next)) throw StorageProblem()
            count += page.entries.size
            if (!page.hasMore || next == after) return count
            after = next
        }
        return count
    }

    private suspend fun push(bank: String): Int {
        var sent = 0
        repeat(MAX_PAGES) {
            val pending = local.pending(bank, BATCH_SIZE) ?: throw StorageProblem()
            if (pending.isEmpty()) return sent
            val (fitting, unsendable) = pending.partition(CosmosSubmission::fitsContract)
            if (unsendable.isNotEmpty() && !local.markSubmitted(bank, unsendable.associate { it.clientId to NOT_SENDABLE })) throw StorageProblem()
            // Answers whose keys Cosmos wouldn't accept stay pending here; they're never marked as given up.
            val sendable = fitting.filter(CosmosSubmission::keysFitContract)
            if (sendable.isEmpty()) { if (unsendable.isEmpty()) return sent else return@repeat }
            val statuses = try { submitted(bank, sendable) }
            catch (_: CosmosApiException.Rejected) { sendable.associate { one -> one.clientId to submitAlone(bank, one) } }
            if (!local.markSubmitted(bank, statuses)) throw StorageProblem()
            sent += statuses.values.count { it in CosmosSubmissionResult.SENT }
            // An unexpected answer from Cosmos leaves the rest for a later sync instead of looping.
            if (statuses.size < sendable.size) return sent
        }
        return sent
    }

    private suspend fun submitted(bank: String, batch: List<CosmosSubmission>): Map<String, String> {
        val ids = batch.map { it.clientId }.toSet()
        return authed { token -> api.submit(token, bank, batch) }
            .filter { it.clientId in ids && it.status in CosmosSubmissionResult.SENT }
            .associate { it.clientId to it.status }
    }

    /** Finds which submission Cosmos refused, so one bad answer can't block every other upload. */
    private suspend fun submitAlone(bank: String, one: CosmosSubmission): String =
        try { submitted(bank, listOf(one))[one.clientId] ?: REJECTED } catch (_: CosmosApiException.Rejected) { REJECTED }

    /**
     * Calls Cosmos with a valid access token; on 401 refreshes once and retries, then asks for sign-in.
     * A revoked machine or disabled account ends the session; a temporary password stops syncing until it's changed.
     */
    private suspend fun <T> authed(networkAttempts: Int = ATTEMPTS, block: suspend (String) -> T): T {
        val token = validAccessToken()
        return try {
            try { retrying(networkAttempts) { block(token) } }
            catch (_: CosmosApiException.Unauthorized) {
                val fresh = refreshAccessToken(rejected = token)
                try { retrying(networkAttempts) { block(fresh) } }
                catch (_: CosmosApiException.Unauthorized) { expireSession(); throw SignInNeeded() }
            }
        } catch (error: CosmosApiException.Forbidden) {
            when {
                error.code == CosmosApiException.PASSWORD_CHANGE_REQUIRED -> { needPasswordChange(); throw PasswordChangeNeeded() }
                endsSession(error.code) != null -> { endSession(error.code); throw SignInNeeded() }
                else -> throw error
            }
        }
    }

    private fun endsSession(code: String?): CosmosSessionEnd? = when (code) {
        CosmosApiException.MACHINE_REVOKED, CosmosApiException.MACHINE_PENDING -> CosmosSessionEnd.MachineRevoked
        CosmosApiException.ACCOUNT_DISABLED -> CosmosSessionEnd.AccountDisabled
        else -> null
    }

    private suspend fun endSession(code: String?) = tokenMutex.withLock { expireSessionLocked(endsSession(code) ?: CosmosSessionEnd.Expired) }

    private suspend fun needPasswordChange() {
        tokenMutex.withLock { runCatching { credentials.data.first()?.let { credentials.save(it.copy(mustChangePassword = true)) } } }
        mutableState.update { it.copy(passwordChangeRequired = true) }
    }

    private suspend fun validAccessToken(): String =
        tokenMutex.withLock { accessToken?.takeIf { now() < accessExpiresAt } } ?: refreshAccessToken(rejected = null)

    private suspend fun refreshAccessToken(rejected: String?): String = tokenMutex.withLock {
        // Another call may already have refreshed while this one waited.
        accessToken?.takeIf { it != rejected && now() < accessExpiresAt }?.let { return@withLock it }
        val saved = runCatching { credentials.data.first() }.getOrNull() ?: throw SignInNeeded()
        // At most one retry with the same token: Cosmos accepts the token its latest refresh retired for
        // 60 seconds, so a lost reply can be retried once; a second retry would look like token reuse.
        val session = try { retrying(networkAttempts = REFRESH_ATTEMPTS) { api.refresh(saved.refreshToken) } }
        catch (_: CosmosApiException.Unauthorized) { expireSessionLocked(); throw SignInNeeded() }
        catch (error: CosmosApiException.Forbidden) {
            val end = endsSession(error.code) ?: throw error
            expireSessionLocked(end); throw SignInNeeded()
        }
        // Refresh tokens rotate: keep the new one before using the session, or the next start fails.
        try { credentials.save(saved.copy(refreshToken = session.refreshToken, userName = session.user.name, userId = session.user.id,
            refreshTokenExpiresAt = session.refreshTokenExpiresAt, role = session.user.role ?: saved.role, mustChangePassword = session.mustChangePassword,
            canReviewQa = session.user.canReviewQa)) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { throw StorageProblem() }
        remember(session)
        mutableState.update { it.copy(account = CosmosAccount(session.user.name, session.user.role ?: saved.role, session.user.canReviewQa, session.user.id), passwordChangeRequired = session.mustChangePassword) }
        session.accessToken
    }

    private fun remember(session: CosmosSession) {
        accessToken = session.accessToken
        accessExpiresAt = now() + session.accessTokenExpiresIn.coerceAtLeast(0) * 1_000 - EXPIRY_MARGIN_MILLIS
    }

    private suspend fun expireSession() = tokenMutex.withLock { expireSessionLocked() }

    private suspend fun expireSessionLocked(reason: CosmosSessionEnd = CosmosSessionEnd.Expired) {
        accessToken = null
        accessExpiresAt = 0
        runCatching { credentials.clear() }
        mutableState.update { it.copy(account = null, signInExpired = true, passwordChangeRequired = false, sessionEnd = reason.takeIf { it != CosmosSessionEnd.Expired }) }
        log(when (reason) {
            CosmosSessionEnd.Expired -> "Cosmos session ended; sign in again in Settings"
            CosmosSessionEnd.MachineRevoked -> "Cosmos session ended: this computer is no longer approved"
            CosmosSessionEnd.AccountDisabled -> "Cosmos session ended: the account is disabled"
        })
    }

    /** Retries network and server failures with back-off, and waits as long as Cosmos asks after 429. */
    private suspend fun <T> retrying(networkAttempts: Int = ATTEMPTS, block: suspend () -> T): T {
        var failed = 0
        var limited = 0
        while (true) {
            try { return block() }
            catch (error: CosmosApiException.Offline) { if (++failed >= networkAttempts) throw error; sleep(BACKOFF_MILLIS shl (failed - 1)) }
            catch (error: CosmosApiException.ServerTrouble) { if (++failed >= networkAttempts) throw error; sleep(BACKOFF_MILLIS shl (failed - 1)) }
            catch (error: CosmosApiException.RateLimited) {
                if (++limited > RATE_LIMIT_WAITS) throw error
                sleep((error.retryAfterSeconds ?: DEFAULT_RETRY_AFTER_SECONDS).coerceIn(1, MAX_RETRY_AFTER_SECONDS) * 1_000)
            }
        }
    }

    private suspend fun refreshPendingCount() {
        val count = runCatching { local.pendingCount() }.getOrNull() ?: return
        mutableState.update { it.copy(pendingUploads = count) }
    }

    private class SignInNeeded : Exception()
    private class PasswordChangeNeeded : Exception()
    private class StorageProblem : Exception()

    private companion object {
        /** How long a burst of SMY progress saves is gathered before it is sent. */
        const val SMY_SEND_AFTER_MILLIS = 1_000L
        const val COPY_SENT_KEY = "cosmos_copy_fingerprint"
        const val COPY_SENT_AT_KEY = "cosmos_copy_sent_at"
        const val PAGE_SIZE = 500
        /** The contract's largest page, for the first download (about 59 pages for 58,000 entries). */
        const val DOWNLOAD_PAGE_SIZE = 1_000
        const val MAX_DOWNLOAD_PAGES = 10_000
        const val BATCH_SIZE = 100
        const val RUN_LOG_BATCH = 20
        const val MAX_PAGES = 1_000
        const val ATTEMPTS = 3
        const val REFRESH_ATTEMPTS = 2
        const val BACKOFF_MILLIS = 2_000L
        const val RATE_LIMIT_WAITS = 2
        const val DEFAULT_RETRY_AFTER_SECONDS = 30L
        const val MAX_RETRY_AFTER_SECONDS = 300L
        const val EXPIRY_MARGIN_MILLIS = 30_000L
        const val NOT_SENDABLE = "not_sendable"
        const val REJECTED = "rejected"
        val RETRYABLE = setOf(CosmosSyncOutcome.Offline, CosmosSyncOutcome.ServerTrouble, CosmosSyncOutcome.RateLimited)
    }
}

/** A random version-4 UUID, as the contract's copy id. */
internal fun randomUuid(): String {
    val bytes = kotlin.random.Random.nextBytes(16)
    bytes[6] = ((bytes[6].toInt() and 0x0f) or 0x40).toByte()
    bytes[8] = ((bytes[8].toInt() and 0x3f) or 0x80).toByte()
    val hex = bytes.joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }
    return "${hex.substring(0, 8)}-${hex.substring(8, 12)}-${hex.substring(12, 16)}-${hex.substring(16, 20)}-${hex.substring(20)}"
}
