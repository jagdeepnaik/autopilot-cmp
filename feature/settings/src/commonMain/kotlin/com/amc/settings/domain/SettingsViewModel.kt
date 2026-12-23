package com.amc.settings.domain

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.amc.autopilot.automation.HotKey
import com.amc.autopilot.automation.InputAccess
import com.amc.autopilot.automation.InputAccessGate
import com.amc.persistence.preferences.PreferencesStore
import com.amc.shared.preferences.AppPreferences
import com.amc.shared.preferences.ColorPalette
import com.amc.shared.preferences.ThemeMode
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SettingsUiState(
    val preferences: AppPreferences = AppPreferences(),
    val access: InputAccess = InputAccess.Granted,
    /** True while the Chrome extension is checking in. */
    val browserConnected: Boolean = false,
    val extension: com.amc.shared.browser.BrowserExtensionStatus = com.amc.shared.browser.BrowserExtensionStatus(),
    val testingSound: Boolean = false,
    val soundProblem: String? = null,
    val displayWakeProblem: String? = null,
    val amc: com.amc.shared.amc.AmcSyncState = com.amc.shared.amc.AmcSyncState(),
    /** True while an AMC sign-in request is on its way. */
    val amcSigningIn: Boolean = false,
    /** Why the last sign-in didn't work, in plain words; null when there's nothing to explain. */
    val amcSignInProblem: String? = null,
    /** The last sign-in found this computer waiting for the admin's approval; offers Try again. */
    val amcMachinePending: Boolean = false,
    /** True while a new AMC password is on its way. */
    val amcChangingPassword: Boolean = false,
    /** Why the last password change didn't work; null when there's nothing to explain. */
    val amcPasswordProblem: String? = null,
    /** True while the one-time browser link is being fetched. */
    val amcOpeningBrowser: Boolean = false,
    /** True where routine run logs are kept on this computer (desktop). */
    val runLogsAvailable: Boolean = false,
    /** A newer published build of this app, offered in About; null when there's none or the check failed. */
    val update: com.amc.shared.update.AppUpdate? = null,
    /** The in-app update's progress, where this app installs its own updates ([installsInApp]). */
    val install: com.amc.shared.update.UpdateInstall = com.amc.shared.update.UpdateInstall.None,
    val installsInApp: Boolean = false,
)

private enum class HotKeyJob(val description: String, val keyIn: (AppPreferences) -> HotKey) {
    Toggle("starting and stopping", AppPreferences::toggleHotKey),
    Capture("picking points", AppPreferences::captureHotKey),
    PageScroll("stopping scroll and click", AppPreferences::pageScrollHotKey),
}

class SettingsViewModel(
    private val preferencesStore: PreferencesStore<AppPreferences>,
    private val accessGate: InputAccessGate,
    browserConnected: Flow<Boolean> = flowOf(false),
    /** Puts the Chrome extension in a folder and shows it; returns a problem to explain, or null. */
    private val installExtension: suspend () -> String? = { null },
    displayWakeProblem: Flow<String?> = flowOf(null),
    extensionStatus: Flow<com.amc.shared.browser.BrowserExtensionStatus> =
        flowOf(com.amc.shared.browser.BrowserExtensionStatus()),
    private val testSound: suspend () -> String? = { "Sound testing isn't available on this platform." },
    private val amcSync: com.amc.shared.amc.AmcSync = com.amc.shared.amc.NoAmcSync,
    private val runLogFiles: com.amc.shared.diagnostics.RunLogFiles = com.amc.shared.diagnostics.NoRunLogFiles,
    private val updateCheck: com.amc.shared.update.UpdateCheck = com.amc.shared.update.NoUpdateCheck,
    /** Opens a link in the default browser; false when it couldn't. The link is never logged or kept. */
    private val openBrowser: suspend (String) -> Boolean = { false },
) : ViewModel() {
    private val mutableState = MutableStateFlow(
        SettingsUiState(
            access = accessGate.access(),
            runLogsAvailable = runLogFiles.isAvailable,
        ),
    )
    val state = mutableState.asStateFlow()
    private val mutableMessages = Channel<String>(Channel.BUFFERED)
    val messages: Flow<String> = mutableMessages.receiveAsFlow()

    /** The AMC connection this view model signs in and out of, for the AMC sync section. */
    internal val amc: com.amc.shared.amc.AmcSync get() = amcSync

    fun openRunLogsFolder() {
        viewModelScope.launch {
            try {
                runLogFiles.openFolder()?.let { mutableMessages.send(it) }
            } catch (
                cancelled: kotlinx.coroutines.CancellationException,
            ) {
                throw cancelled
            } catch (
                _: Exception,
            ) {
                mutableMessages.send("Couldn't open the logs folder. Check folder permissions.")
            }
        }
    }

    /** A sign-in waiting for the admin's approval, trying again by itself. */
    private var amcWaiting: kotlinx.coroutines.Job? = null

    /** The password is passed straight to the sign-in request; it is never kept in state. */
    fun signInToAmc(email: String, password: String) {
        if (state.value.amcSigningIn) return
        if (email.isBlank() || password.isEmpty()) {
            mutableState.update { it.copy(amcSignInProblem = "Enter your AMC email and password.") }
            return
        }
        amcWaiting?.cancel()
        mutableState.update { it.copy(amcSigningIn = true, amcSignInProblem = null) }
        amcWaiting = viewModelScope.launch {
            val result = signInWhenApproved(amcSync, email, password) {
                mutableState.update {
                    it.copy(
                        amcSigningIn = false,
                        amcMachinePending = true,
                        amcSignInProblem = amcSignInProblem(com.amc.shared.amc.AmcSignInResult.MachinePending),
                    )
                }
            }
            mutableState.update {
                it.copy(
                    amcSigningIn = false,
                    amcSignInProblem = amcSignInProblem(result),
                    amcMachinePending = result == com.amc.shared.amc.AmcSignInResult.MachinePending,
                    amcPasswordProblem = null,
                )
            }
            if (result == com.amc.shared.amc.AmcSignInResult.SignedIn) {
                mutableMessages.send(
                    if (amcSync.state.value.passwordChangeRequired) {
                        "Signed in to AMC. Choose a new password to start syncing."
                    } else {
                        "Signed in to AMC. Syncing answers now."
                    },
                )
            }
        }
    }

    /** Neither password is kept in state; both go straight to the request. */
    fun changeAmcPassword(currentPassword: String, newPassword: String) {
        if (state.value.amcChangingPassword) return
        val tooShort = newPassword.length < com.amc.shared.amc.AmcSync.MIN_PASSWORD_LENGTH
        if (currentPassword.isEmpty() || tooShort) {
            mutableState.update {
                it.copy(
                    amcPasswordProblem = if (tooShort) {
                        amcPasswordProblem(com.amc.shared.amc.AmcPasswordChangeResult.TooShort)
                    } else {
                        "Enter the temporary password you signed in with."
                    },
                )
            }
            return
        }
        mutableState.update { it.copy(amcChangingPassword = true, amcPasswordProblem = null) }
        viewModelScope.launch {
            val result = try {
                amcSync.changePassword(currentPassword, newPassword)
            } catch (
                cancelled: kotlinx.coroutines.CancellationException,
            ) {
                throw cancelled
            } catch (_: Exception) {
                com.amc.shared.amc.AmcPasswordChangeResult.ServerTrouble
            }
            mutableState.update {
                it.copy(amcChangingPassword = false, amcPasswordProblem = amcPasswordProblem(result))
            }
            if (result == com.amc.shared.amc.AmcPasswordChangeResult.Changed) {
                mutableMessages.send("Password changed. Syncing answers now.")
            }
        }
    }

    /** Signs the default browser in to AMC with a one-time link; the link itself is never shown or kept. */
    fun openAmc() {
        if (state.value.amcOpeningBrowser) return
        mutableState.update { it.copy(amcOpeningBrowser = true) }
        viewModelScope.launch {
            val problem = try {
                when (val link = amcSync.browserLink()) {
                    is com.amc.shared.amc.AmcBrowserLinkResult.Link ->
                        if (openBrowser(
                                link.url,
                            )
                        ) {
                            null
                        } else {
                            "Couldn't open your web browser. Check that a default browser is set, then try again."
                        }

                    is com.amc.shared.amc.AmcBrowserLinkResult.Failed -> amcProblemText(link.problem, "open AMC")
                }
            } catch (
                cancelled: kotlinx.coroutines.CancellationException,
            ) {
                throw cancelled
            } catch (
                _: Exception,
            ) {
                amcProblemText(com.amc.shared.amc.AmcProblem.ServerTrouble, "open AMC")
            } finally {
                mutableState.update { it.copy(amcOpeningBrowser = false) }
            }
            problem?.let { mutableMessages.send(it) }
        }
    }

    fun syncAmcNow() = amcSync.syncNow()

    /**
     * The Download Q&A databases (or Continue download) button. The engine downloads by itself after signing in, and
     * carries on at start; this is for a download that was cancelled or stopped.
     */
    fun downloadQaDatabases() = amcSync.downloadQaDatabases()

    fun cancelQaDownload() = amcSync.cancelQaDownload()

    fun signOutOfAmc() {
        viewModelScope.launch {
            try {
                amcSync.signOut()
                mutableMessages.send("Signed out of AMC. Answers already on this computer stay here.")
            } catch (
                cancelled: kotlinx.coroutines.CancellationException,
            ) {
                throw cancelled
            } catch (
                _: Exception,
            ) {
                mutableMessages.send("Couldn't finish signing out. Try again.")
            }
        }
    }

    init {
        // Settings (with About) opening is one of the two times the app asks about updates.
        updateCheck.check()
        viewModelScope.launch {
            updateCheck.update.collect { update -> mutableState.update { it.copy(update = update) } }
        }
        mutableState.update { it.copy(installsInApp = updateCheck.installsInApp) }
        viewModelScope.launch {
            updateCheck.install.collect { install -> mutableState.update { it.copy(install = install) } }
        }
        viewModelScope.launch { amcSync.state.collect { sync -> mutableState.update { it.copy(amc = sync) } } }
        viewModelScope.launch {
            extensionStatus.collect { status -> mutableState.update { it.copy(extension = status) } }
        }
        viewModelScope.launch {
            displayWakeProblem.collect { problem -> mutableState.update { it.copy(displayWakeProblem = problem) } }
        }
        viewModelScope.launch {
            preferencesStore.data.collect { preferences -> mutableState.update { it.copy(preferences = preferences) } }
        }
        viewModelScope.launch {
            browserConnected.collect { connected -> mutableState.update { it.copy(browserConnected = connected) } }
        }
    }

    fun updateThemeMode(mode: ThemeMode) = save(state.value.preferences.copy(themeMode = mode))

    fun updateColorPalette(palette: ColorPalette) = save(state.value.preferences.copy(colorPalette = palette))

    fun updateStopWhenPointerMoves(enabled: Boolean) =
        save(state.value.preferences.copy(stopWhenPointerMoves = enabled))

    fun updateStopAtScreenCorner(enabled: Boolean) = save(state.value.preferences.copy(stopAtScreenCorner = enabled))

    fun showExtension() {
        viewModelScope.launch { installExtension()?.let { mutableMessages.send(it) } }
    }

    fun updateDeveloperMode(enabled: Boolean) = save(state.value.preferences.copy(developerMode = enabled))

    /** Downloads the offered update (again), for the in-app update. */
    fun downloadUpdate() = updateCheck.download()

    /** Installs the downloaded update as soon as nothing runs. */
    fun installUpdate() = updateCheck.installNow()

    fun updateDownloadUpdatesAutomatically(enabled: Boolean) =
        save(state.value.preferences.copy(downloadUpdatesAutomatically = enabled))

    fun updateInstallUpdatesAutomatically(enabled: Boolean) =
        save(state.value.preferences.copy(installUpdatesAutomatically = enabled))

    fun updateKeepDisplayOn(enabled: Boolean) = save(state.value.preferences.copy(keepDisplayOn = enabled))
    fun updateKeepDisplayOnWhileAppOpen(enabled: Boolean) =
        save(state.value.preferences.copy(keepDisplayOnWhileAppOpen = enabled))
    fun updateAssessmentSounds(enabled: Boolean) = save(state.value.preferences.copy(assessmentSoundsEnabled = enabled))

    fun testAssessmentSound() {
        if (!state.value.preferences.assessmentSoundsEnabled || state.value.testingSound) return
        mutableState.update { it.copy(testingSound = true, soundProblem = null) }
        viewModelScope.launch {
            try {
                val problem = testSound()
                mutableState.update { it.copy(soundProblem = problem) }
                mutableMessages.send(
                    problem
                        ?: "Test sound sent to your audio output. If silent, check the Windows volume mixer and " +
                        "selected output device.",
                )
            } catch (
                cancelled: kotlinx.coroutines.CancellationException,
            ) {
                throw cancelled
            } catch (
                _: Exception,
            ) {
                mutableState.update {
                    it.copy(soundProblem = "Couldn't play the alert. Check the selected audio output and volume mixer.")
                }
            } finally {
                mutableState.update { it.copy(testingSound = false) }
            }
        }
    }

    /** One key can't do two jobs, so a clash keeps the saved choice and says why. */
    fun updateToggleHotKey(key: HotKey) = assignKey(key, HotKeyJob.Toggle) { copy(toggleHotKey = key) }

    fun updateCaptureHotKey(key: HotKey) = assignKey(key, HotKeyJob.Capture) { copy(captureHotKey = key) }

    fun updatePageScrollHotKey(key: HotKey) = assignKey(key, HotKeyJob.PageScroll) { copy(pageScrollHotKey = key) }

    private fun assignKey(key: HotKey, job: HotKeyJob, change: AppPreferences.() -> AppPreferences) {
        val preferences = state.value.preferences
        val clash = HotKeyJob.entries.firstOrNull { it != job && it.keyIn(preferences) == key }
        if (clash != null) return explainClash(key, clash.description)
        save(preferences.change())
    }

    fun requestAccess() {
        if (!accessGate.requestAccess()) {
            viewModelScope.launch {
                mutableMessages.send("Couldn't open System Settings. Open Privacy & Security → Accessibility yourself.")
            }
        }
        refreshAccess()
    }

    /** Access is changed outside the app, so the screen asks again when it opens. */
    fun refreshAccess() = mutableState.update { it.copy(access = accessGate.access()) }

    private fun explainClash(key: HotKey, job: String) {
        viewModelScope.launch { mutableMessages.send("${key.name} is already used for $job.") }
    }

    private fun save(preferences: AppPreferences) {
        mutableState.update { it.copy(preferences = preferences) }
        viewModelScope.launch { preferencesStore.save(preferences) }
    }
}

internal fun amcSignInProblem(result: com.amc.shared.amc.AmcSignInResult): String? = when (result) {
    com.amc.shared.amc.AmcSignInResult.SignedIn -> null

    com.amc.shared.amc.AmcSignInResult.WrongEmailOrPassword ->
        "That email and password don't match an AMC account. " +
            "Check them and try again."

    com.amc.shared.amc.AmcSignInResult.Offline -> "Couldn't reach AMC. Check your internet connection and try again."

    com.amc.shared.amc.AmcSignInResult.RateLimited -> "Too many sign-in attempts. Wait a few minutes, then try again."

    com.amc.shared.amc.AmcSignInResult.ServerTrouble -> "AMC isn't responding properly right now. Try again later."

    com.amc.shared.amc.AmcSignInResult.SecureStorageUnavailable ->
        "AutoPilot couldn't save your session securely, " +
            "so you weren't signed in. Check that your system keychain is unlocked."

    com.amc.shared.amc.AmcSignInResult.Unavailable -> "AMC sync isn't available on this device."

    com.amc.shared.amc.AmcSignInResult.MachinePending ->
        "Waiting for the admin's approval. Keep this screen open: " +
            "AutoPilot signs in by itself once approved."

    com.amc.shared.amc.AmcSignInResult.MachineRevoked ->
        "The admin removed this computer from your account. Ask the " +
            "admin to approve it again."

    com.amc.shared.amc.AmcSignInResult.AccountDisabled -> "This AMC account is disabled. Ask the admin to enable it."

    com.amc.shared.amc.AmcSignInResult.ComputerNotIdentified ->
        "AutoPilot couldn't identify this computer, so AMC " +
            "can't approve it. Restart AutoPilot and try again."
}

internal fun amcPasswordProblem(result: com.amc.shared.amc.AmcPasswordChangeResult): String? = when (result) {
    com.amc.shared.amc.AmcPasswordChangeResult.Changed -> null

    com.amc.shared.amc.AmcPasswordChangeResult.TooShort ->
        "Choose a new password with at least " +
            "${com.amc.shared.amc.AmcSync.MIN_PASSWORD_LENGTH} characters."

    com.amc.shared.amc.AmcPasswordChangeResult.WrongCurrentPassword ->
        "That current password isn't right. Enter the " +
            "temporary password you signed in with."

    com.amc.shared.amc.AmcPasswordChangeResult.Offline ->
        "Couldn't reach AMC. Check your internet connection and " +
            "try again."

    com.amc.shared.amc.AmcPasswordChangeResult.RateLimited -> "Too many attempts. Wait a few minutes, then try again."

    com.amc.shared.amc.AmcPasswordChangeResult.ServerTrouble ->
        "AMC isn't responding properly right now. Try again " +
            "later."

    com.amc.shared.amc.AmcPasswordChangeResult.SignInNeeded -> "Your AMC session ended. Sign in again."

    com.amc.shared.amc.AmcPasswordChangeResult.Unavailable -> "AMC sync isn't available on this device."
}

/** A failed account request in plain words; [action] completes "Couldn't …" (for example "open AMC"). */
fun amcProblemText(problem: com.amc.shared.amc.AmcProblem, action: String): String = when (problem) {
    com.amc.shared.amc.AmcProblem.Offline ->
        "Couldn't $action: AMC can't be reached. Check your internet connection " +
            "and try again."

    com.amc.shared.amc.AmcProblem.RateLimited -> "Couldn't $action: too many requests. Wait a minute, then try again."

    com.amc.shared.amc.AmcProblem.SignInNeeded -> "Couldn't $action: your AMC session ended. Sign in again."

    com.amc.shared.amc.AmcProblem.NotAllowed -> "Couldn't $action: this account isn't allowed to do that."

    com.amc.shared.amc.AmcProblem.NotFound -> "Couldn't $action: AMC doesn't have it any more. Refresh the list."

    com.amc.shared.amc.AmcProblem.Conflict ->
        "Couldn't $action: it conflicts with what AMC already has. Refresh the " +
            "list and check."

    com.amc.shared.amc.AmcProblem.Invalid ->
        "Couldn't $action: AMC didn't accept the details. Check them and try " +
            "again."

    com.amc.shared.amc.AmcProblem.ServerTrouble ->
        "Couldn't $action: AMC isn't responding properly right now. Try " +
            "again later."

    com.amc.shared.amc.AmcProblem.Unavailable -> "Couldn't $action: AMC isn't available on this device."
}
