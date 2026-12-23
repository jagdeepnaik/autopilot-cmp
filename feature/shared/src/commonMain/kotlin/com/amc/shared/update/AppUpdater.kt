package com.amc.shared.update

import com.amc.autopilot.network.DownloadWriteException
import com.amc.shared.amc.AmcAdminResult
import com.amc.shared.amc.AmcMethod
import com.amc.shared.amc.AmcProblem
import com.amc.shared.amc.AmcRequests
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Where the in-app update is (02_DIAGNOSTICS_AND_DOWNLOADS_API.md, "In-app update"). */
sealed interface UpdateInstall {
    /** Nothing downloaded or downloading. */
    data object None : UpdateInstall

    /** [doneBytes] of [totalBytes] (0 until AMC has said how big the file is). */
    data class Downloading(val update: AppUpdate, val doneBytes: Long, val totalBytes: Long) : UpdateInstall

    /**
     * Downloaded and checked. [waiting]: Install was asked for and waits until nothing runs. [note] says what
     * happened last, for example that Android asked to confirm.
     */
    data class Downloaded(val update: AppUpdate, val waiting: Boolean = false, val note: String? = null) : UpdateInstall

    /** The installer has started; the desktop app is closing. */
    data class Installing(val update: AppUpdate) : UpdateInstall

    /** Why the download or install failed, in a sentence for Settings. */
    data class Failed(val update: AppUpdate, val reason: String) : UpdateInstall
}

/** How a platform's installer start went. */
sealed interface InstallStart {
    /** The helper runs and the app must quit now so it can replace it (desktop). */
    data object Quitting : InstallStart

    /** The system's installer took over and asks the person (Android). */
    data object HandedOver : InstallStart

    data class Problem(val reason: String) : InstallStart
}

/** Writes one downloaded file, hashing it as it goes. */
interface UpdateSink {
    fun write(bytes: ByteArray, count: Int)

    /** Closes the file and answers its SHA-256 as lowercase hex. */
    fun finish(): String

    /** Closes and deletes the file. */
    fun abort()
}

/** A platform's updates folder and installer. */
interface UpdatePlatform {
    /** The contract's name: `windows`, `macos`, `linux` or `android`. */
    val name: String

    /** Null when this copy can't update itself (not installed from a release), with the reason. */
    fun cannotInstall(): String? = null

    /** A new file [fileName] in the updates folder; every other file there is deleted first. */
    fun open(fileName: String): UpdateSink

    /** Whether [fileName] is already downloaded with exactly this size and hash. */
    fun has(fileName: String, bytes: Long, sha256: String): Boolean

    suspend fun install(fileName: String): InstallStart

    /** What the last install reported after the app had quit (desktop), once; null when it went well. */
    fun takeLastProblem(): String? = null
}

/**
 * The update check plus the in-app update: downloads a newer build from AMC (automatically while [autoDownload]),
 * keeps it only when its size and SHA-256 match, and installs it only while [busy] is false, which a run in any
 * browser or a waiting start makes true (installing closes the app). [autoInstall] installs without asking.
 */
class AppUpdater(
    private val check: UpdateCheck,
    private val requests: AmcRequests,
    private val platform: UpdatePlatform,
    private val ownBuild: Int?,
    private val scope: CoroutineScope,
    private val busy: Flow<Boolean>,
    private val autoDownload: Flow<Boolean>,
    private val autoInstall: Flow<Boolean>,
) : UpdateCheck {
    override val update: StateFlow<AppUpdate?> get() = check.update
    private val mutable = MutableStateFlow<UpdateInstall>(UpdateInstall.None)
    override val install: StateFlow<UpdateInstall> = mutable.asStateFlow()
    override val installsInApp: Boolean get() = true
    private var downloading: Job? = null
    private var installing: Job? = null

    @kotlin.concurrent.Volatile private var automatic = false

    /** What the last install reported after the app quit, shown once the check knows the update again. */
    @kotlin.concurrent.Volatile private var pendingProblem: String? = platform.takeLastProblem()

    /** The file of the last good answer from AMC, so Install finds it. */
    @kotlin.concurrent.Volatile private var lastFileName: String? = null

    init {
        scope.launch {
            combine(check.update, autoDownload) { update, auto -> update to auto }.collect { (update, auto) ->
                automatic = auto
                pendingProblem?.let { problem ->
                    if (update !=
                        null
                    ) {
                        mutable.value = UpdateInstall.Failed(update, problem)
                        pendingProblem = null
                        return@collect
                    }
                }
                if (update != null && auto && wantsDownload(update)) download()
            }
        }
        scope.launch {
            combine(mutable, autoInstall) { state, auto -> state to auto }.collect { (state, auto) ->
                if (auto && state is UpdateInstall.Downloaded && !state.waiting && state.note == null) installNow()
            }
        }
    }

    /** Nothing yet, or what is there is for an older build (a failure is retried by [check] or Download). */
    private fun wantsDownload(update: AppUpdate): Boolean = when (val state = mutable.value) {
        UpdateInstall.None -> true
        is UpdateInstall.Downloading -> false
        is UpdateInstall.Installing -> false
        is UpdateInstall.Downloaded -> state.update.build < update.build
        is UpdateInstall.Failed -> state.update.build < update.build
    }

    override fun check() {
        check.check()
        // Android's installer reports a failure after the app handed the update over.
        platform.takeLastProblem()?.let { problem ->
            (mutable.value as? UpdateInstall.Downloaded)?.let {
                mutable.value = UpdateInstall.Failed(it.update, problem)
                return
            }
        }
        // Opening Settings or starting again retries a failed automatic download.
        val update = check.update.value ?: return
        if (automatic && mutable.value is UpdateInstall.Failed) {
            download()
        } else if (automatic && wantsDownload(update)) {
            download()
        }
    }

    override fun download() {
        val update = check.update.value ?: return
        if (downloading?.isActive == true || installing?.isActive == true) return
        downloading = scope.launch {
            mutable.value = UpdateInstall.Downloading(update, 0, 0)
            mutable.value = try {
                fetch(update)
            } catch (
                cancelled: CancellationException,
            ) {
                throw cancelled
            } catch (
                _: Exception,
            ) {
                UpdateInstall.Failed(
                    update,
                    "The update couldn't be saved on this device. Check the free space, then try again.",
                )
            }
        }
    }

    private suspend fun fetch(offered: AppUpdate): UpdateInstall {
        val file = when (val answer = requests.send(AmcMethod.Get, listOf("update", platform.name, "file"))) {
            is AmcAdminResult.Done -> parseFile(answer.value)
                ?: return UpdateInstall.Failed(
                    offered,
                    "AMC's answer about the update wasn't readable. Try again later.",
                )

            is AmcAdminResult.Failed -> return UpdateInstall.Failed(offered, problemText(answer.problem))
        }
        val own =
            ownBuild
                ?: return UpdateInstall.Failed(
                    offered,
                    "This build has no build number, so it can't tell whether the update is newer.",
                )
        if (file.build <= own) return UpdateInstall.None
        val update = AppUpdate(file.version, file.build, offered.downloadUrl)
        if (platform.has(file.fileName, file.bytes, file.sha256)) return UpdateInstall.Downloaded(update)
        val sink = platform.open(file.fileName)
        var done = 0L
        var shown = 0L
        mutable.value = UpdateInstall.Downloading(update, 0, file.bytes)
        val result = requests.download(listOf("update", "files", file.version, file.fileName)) { bytes, count ->
            done += count
            if (done > file.bytes) throw DownloadWriteException("larger than published")
            try {
                sink.write(bytes, count)
            } catch (_: Exception) {
                throw DownloadWriteException("not saved")
            }
            if (done - shown >= PROGRESS_STEP_BYTES || done == file.bytes) {
                shown = done
                mutable.value = UpdateInstall.Downloading(update, done, file.bytes)
            }
        }
        if (result is AmcAdminResult.Failed) {
            sink.abort()
            return UpdateInstall.Failed(
                update,
                if (result.problem ==
                    AmcProblem.Invalid
                ) {
                    MISMATCH
                } else {
                    problemText(result.problem)
                },
            )
        }
        val sha = try {
            sink.finish()
        } catch (
            _: Exception,
        ) {
            sink.abort()
            return UpdateInstall.Failed(update, MISMATCH)
        }
        if (done != file.bytes || sha != file.sha256) {
            sink.abort()
            return UpdateInstall.Failed(update, MISMATCH)
        }
        return UpdateInstall.Downloaded(update)
    }

    override fun installNow() {
        val state = mutable.value as? UpdateInstall.Downloaded ?: return
        if (installing?.isActive == true) return
        platform.cannotInstall()?.let {
            mutable.value = UpdateInstall.Failed(state.update, it)
            return
        }
        installing = scope.launch {
            mutable.value = state.copy(waiting = true, note = null)
            // Installing closes the app: never while a routine runs or a start waits.
            busy.first { !it }
            mutable.value = UpdateInstall.Installing(state.update)
            val fileName =
                lastFileName ?: run {
                    mutable.value = UpdateInstall.Failed(state.update, MISMATCH)
                    return@launch
                }
            mutable.value =
                when (
                    val start = try {
                        platform.install(fileName)
                    } catch (
                        cancelled: CancellationException,
                    ) {
                        throw cancelled
                    } catch (_: Exception) {
                        InstallStart.Problem(INSTALL_FAILED)
                    }
                ) {
                    InstallStart.Quitting -> UpdateInstall.Installing(state.update)

                    InstallStart.HandedOver -> UpdateInstall.Downloaded(
                        state.update,
                        note = "Android asks you to confirm the update. If you closed its window, tap Install again.",
                    )

                    is InstallStart.Problem -> UpdateInstall.Failed(state.update, start.reason)
                }
        }
    }

    private fun parseFile(body: String): UpdateFile? {
        val file = try {
            json.decodeFromString(UpdateFile.serializer(), body)
        } catch (_: Exception) {
            return null
        }
        val valid =
            file.platform == platform.name && VERSION.matches(file.version) && file.build > 0 && file.bytes > 0 &&
                SHA256.matches(file.sha256) && FILE_NAME.matches(file.fileName) &&
                file.fileName.endsWith(".${file.kind}")
        return file.takeIf { valid }?.also { lastFileName = it.fileName }
    }

    @Serializable
    private data class UpdateFile(
        val platform: String,
        val version: String,
        val build: Int,
        val kind: String,
        val fileName: String,
        val bytes: Long,
        val sha256: String,
    )

    companion object {
        private val json = Json { ignoreUnknownKeys = true }
        private val VERSION = Regex("\\d{1,4}\\.\\d{1,4}\\.\\d{1,6}")
        private val SHA256 = Regex("[0-9a-f]{64}")
        private val FILE_NAME = Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,150}")
        private const val PROGRESS_STEP_BYTES = 1L shl 20
        internal const val MISMATCH = "The download didn't match the published file, so it was deleted. Try again."
        internal const val INSTALL_FAILED = "The installer couldn't be started. Download the update from AMC instead."

        fun problemText(problem: AmcProblem): String = when (problem) {
            AmcProblem.SignInNeeded -> "Sign in to AMC to download updates."

            AmcProblem.NotAllowed -> "Ask the admin to let this account download AutoPilot."

            AmcProblem.Offline -> "AMC can't be reached. It tries again when Settings opens or the app starts."

            AmcProblem.RateLimited -> "AMC is busy. It tries again when Settings opens or the app starts."

            AmcProblem.NotFound -> "AMC has no update file for this device yet."

            AmcProblem.Invalid -> MISMATCH

            AmcProblem.ServerTrouble, AmcProblem.Conflict, AmcProblem.Unavailable ->
                "AMC couldn't send the update. " +
                    "Try again later."
        }
    }
}
