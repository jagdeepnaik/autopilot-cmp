package com.jagdeep.settings.domain

import com.jagdeep.shared.cosmos.CosmosPasswordChangeResult
import com.jagdeep.shared.cosmos.CosmosSignInResult
import com.jagdeep.shared.cosmos.CosmosSync
import com.jagdeep.shared.cosmos.CosmosSyncState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Where the app stands with its required Cosmos sign-in (owner decision, 1 December 2026). */
enum class CosmosGate {
    /** Signed in (or a platform without Cosmos): the app opens. */
    Open,
    /** The saved sign-in is still being read at start: show nothing yet, so the sign-in screen never flashes. */
    Waiting,
    /** The sign-in screen: sign in, choose a new password, or (no secure storage) what to install. */
    SignIn,
}

fun cosmosGate(state: CosmosSyncState): CosmosGate = when {
    !state.signInRequired -> CosmosGate.Open
    !state.restored -> CosmosGate.Waiting
    !state.available || state.account == null || state.passwordChangeRequired -> CosmosGate.SignIn
    else -> CosmosGate.Open
}

/** The sign-in screen's requests in flight and their problems, in the same words as Settings. */
data class CosmosSignInUiState(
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
class CosmosSignInModel(private val sync: CosmosSync, private val scope: CoroutineScope) {
    private val mutableState = MutableStateFlow(CosmosSignInUiState())
    val state: StateFlow<CosmosSignInUiState> = mutableState.asStateFlow()

    fun signIn(email: String, password: String) {
        if (state.value.signingIn) return
        if (email.isBlank() || password.isEmpty()) {
            mutableState.update { it.copy(signInProblem = "Enter your Cosmos email and password.") }
            return
        }
        mutableState.update { it.copy(signingIn = true, signInProblem = null) }
        scope.launch {
            val result = try { sync.signIn(email, password) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { CosmosSignInResult.ServerTrouble }
            mutableState.update {
                it.copy(signingIn = false, signInProblem = cosmosSignInProblem(result),
                    machinePending = result == CosmosSignInResult.MachinePending, passwordProblem = null,
                    signInsFinished = it.signInsFinished + 1)
            }
        }
    }

    fun changePassword(currentPassword: String, newPassword: String) {
        if (state.value.changingPassword) return
        if (newPassword.length < CosmosSync.MIN_PASSWORD_LENGTH || currentPassword.isEmpty()) {
            val result = if (currentPassword.isEmpty()) CosmosPasswordChangeResult.WrongCurrentPassword else CosmosPasswordChangeResult.TooShort
            mutableState.update { it.copy(passwordProblem = cosmosPasswordProblem(result)) }
            return
        }
        mutableState.update { it.copy(changingPassword = true, passwordProblem = null) }
        scope.launch {
            val result = try { sync.changePassword(currentPassword, newPassword) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { CosmosPasswordChangeResult.ServerTrouble }
            mutableState.update {
                it.copy(changingPassword = false, passwordProblem = cosmosPasswordProblem(result), passwordChangesFinished = it.passwordChangesFinished + 1)
            }
        }
    }

    /** Continues as an account kept on this phone, without its password. */
    fun switchTo(id: String) {
        scope.launch {
            try { sync.switchAccount(id) } catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { }
            mutableState.update { CosmosSignInUiState() }
        }
    }

    /** Leaves adding an account: back to the account kept last. */
    fun cancelAdding() {
        scope.launch {
            try { sync.cancelAddAccount() } catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { }
            mutableState.update { CosmosSignInUiState() }
        }
    }

    /** Back to the sign-in form, for example to use another account while a new password is asked for. */
    fun signOut() {
        scope.launch {
            try { sync.signOut() } catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { }
            mutableState.update { CosmosSignInUiState() }
        }
    }
}
