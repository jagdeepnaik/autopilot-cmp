package com.amc.settings.domain

import com.amc.shared.amc.AmcPasswordChangeResult
import com.amc.shared.amc.AmcSignInResult
import com.amc.shared.amc.AmcSync
import com.amc.shared.amc.AmcSyncState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Where the app stands with its required AMC sign-in (owner decision, 1 December 2026). */
enum class AmcGate {
    /** Signed in (or a platform without AMC): the app opens. */
    Open,

    /** The saved sign-in is still being read at start: show nothing yet, so the sign-in screen never flashes. */
    Waiting,

    /** The sign-in screen: sign in, choose a new password, or (no secure storage) what to install. */
    SignIn,
}

fun amcGate(state: AmcSyncState): AmcGate = when {
    !state.signInRequired -> AmcGate.Open
    !state.restored -> AmcGate.Waiting
    !state.available || state.account == null || state.passwordChangeRequired -> AmcGate.SignIn
    else -> AmcGate.Open
}

/** The sign-in screen's requests in flight and their problems, in the same words as Settings. */
data class AmcSignInUiState(
    val signingIn: Boolean = false,
    val signInProblem: String? = null,
    /** This computer waits for the admin's approval: the button becomes Try again. */
    val machinePending: Boolean = false,
    val changingPassword: Boolean = false,
    val passwordProblem: String? = null,
    /** Counts finished sign-ins, so the screen clears the password after each one, however quickly it failed. */
    val signInsFinished: Int = 0,
    /** Counts finished password changes, so both fields are cleared after each one. */
    val passwordChangesFinished: Int = 0,
)

/**
 * Signs in for the sign-in screen. Passwords pass straight to [sync] and are never kept here. Requests run in [scope],
 * which the screen owns.
 */
class AmcSignInModel(private val sync: AmcSync, private val scope: CoroutineScope) {
    private val mutableState = MutableStateFlow(AmcSignInUiState())
    val state: StateFlow<AmcSignInUiState> = mutableState.asStateFlow()
    private var waiting: Job? = null

    fun signIn(email: String, password: String) {
        if (state.value.signingIn) return
        if (email.isBlank() || password.isEmpty()) {
            mutableState.update { it.copy(signInProblem = "Enter your AMC email and password.") }
            return
        }
        waiting?.cancel()
        mutableState.update { it.copy(signingIn = true, signInProblem = null) }
        waiting = scope.launch {
            val result = signInWhenApproved(sync, email, password) {
                mutableState.update {
                    it.copy(
                        signingIn = false,
                        machinePending = true,
                        signInProblem = amcSignInProblem(AmcSignInResult.MachinePending),
                    )
                }
            }
            mutableState.update {
                it.copy(
                    signingIn = false,
                    signInProblem = amcSignInProblem(result),
                    machinePending = result == AmcSignInResult.MachinePending,
                    passwordProblem = null,
                    signInsFinished = it.signInsFinished + 1,
                )
            }
        }
    }

    fun changePassword(currentPassword: String, newPassword: String) {
        if (state.value.changingPassword) return
        if (newPassword.length < AmcSync.MIN_PASSWORD_LENGTH || currentPassword.isEmpty()) {
            val result =
                if (currentPassword.isEmpty()) {
                    AmcPasswordChangeResult.WrongCurrentPassword
                } else {
                    AmcPasswordChangeResult.TooShort
                }
            mutableState.update { it.copy(passwordProblem = amcPasswordProblem(result)) }
            return
        }
        mutableState.update { it.copy(changingPassword = true, passwordProblem = null) }
        scope.launch {
            val result = try {
                sync.changePassword(currentPassword, newPassword)
            } catch (
                cancelled: CancellationException,
            ) {
                throw cancelled
            } catch (_: Exception) {
                AmcPasswordChangeResult.ServerTrouble
            }
            mutableState.update {
                it.copy(
                    changingPassword = false,
                    passwordProblem = amcPasswordProblem(result),
                    passwordChangesFinished =
                    it.passwordChangesFinished + 1,
                )
            }
        }
    }

    /** Continues as an account kept on this phone, without its password. */
    fun switchTo(id: String) {
        scope.launch {
            try {
                sync.switchAccount(id)
            } catch (
                cancelled: CancellationException,
            ) {
                throw cancelled
            } catch (_: Exception) { }
            mutableState.update { AmcSignInUiState() }
        }
    }

    /** Leaves adding an account: back to the account kept last. */
    fun cancelAdding() {
        scope.launch {
            try {
                sync.cancelAddAccount()
            } catch (
                cancelled: CancellationException,
            ) {
                throw cancelled
            } catch (_: Exception) { }
            mutableState.update { AmcSignInUiState() }
        }
    }

    /** Back to the sign-in form, for example to use another account while a new password is asked for. */
    fun signOut() {
        scope.launch {
            try {
                sync.signOut()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) { }
            mutableState.update { AmcSignInUiState() }
        }
    }
}

/** How often a computer waiting for the admin's approval tries again, and for how long. */
internal const val APPROVAL_RETRY_MILLIS = 10_000L
internal const val APPROVAL_WAIT_MILLIS = 60 * 60_000L

/**
 * Signs in, and while this computer waits for the admin's approval keeps trying every [APPROVAL_RETRY_MILLIS] (owner
 * request, 4 December 2026), so it gets in by itself once approved, for up to an hour. AMC doesn't count these tries
 * against its sign-in limit. [onPending] is told each time it is still waiting. The password stays only in this call.
 */
internal suspend fun signInWhenApproved(
    sync: AmcSync,
    email: String,
    password: String,
    onPending: () -> Unit,
): AmcSignInResult {
    var waited = 0L
    while (true) {
        val result = try {
            sync.signIn(email, password)
        } catch (
            cancelled: CancellationException,
        ) {
            throw cancelled
        } catch (_: Exception) {
            AmcSignInResult.ServerTrouble
        }
        // A dropped connection while waiting doesn't end the wait.
        val keepWaiting =
            result == AmcSignInResult.MachinePending ||
                (waited > 0 && result in setOf(AmcSignInResult.Offline, AmcSignInResult.ServerTrouble))
        if (!keepWaiting || waited >= APPROVAL_WAIT_MILLIS) return result
        onPending()
        delay(APPROVAL_RETRY_MILLIS)
        waited += APPROVAL_RETRY_MILLIS
    }
}
