package com.jagdeep.monitor.kit

/**
 * The one result type from the network to the view model. A repository returns it for actions and refreshes; a
 * view model turns a [Failure] into a message (`core:ui`'s `toUiText`). No exception text reaches a screen.
 */
sealed interface AppResult<out T> {
    data class Success<out T>(val value: T) : AppResult<T>

    data class Failure(val error: AppError) : AppResult<Nothing>
}

/** Why something did not work, in terms a screen can explain. */
sealed interface AppError {
    /** No connection, or the server could not be reached in time. */
    data object Offline : AppError

    /** The sign-in has ended (or never existed): the user must sign in again. */
    data object Unauthorised : AppError

    /** Signed in, but this account may not do this. */
    data object Forbidden : AppError

    /** The account must choose a new password before anything else works. */
    data object PasswordChangeRequired : AppError

    /** The record is no longer on the server. */
    data object NotFound : AppError

    /**
     * The server refused the request and said why, in words written for people ([message]), with its machine-readable
     * [code] when it sent one (for example `MACHINE_LIMIT_REACHED`).
     */
    data class Validation(val message: String, val code: String? = null) : AppError

    data object TooManyRequests : AppError

    /**
     * The server failed (HTTP [status]), with its machine-readable [code] when it sent one (for example
     * `SERVER_HEALTH_UNAVAILABLE`), so a screen can explain a known outage in its own words.
     */
    data class Server(val status: Int, val code: String? = null) : AppError

    /** Anything else: an unreadable response, or a fault on the device. */
    data object Unexpected : AppError
}

inline fun <T, R> AppResult<T>.map(transform: (T) -> R): AppResult<R> = when (this) {
    is AppResult.Success -> AppResult.Success(transform(value))
    is AppResult.Failure -> this
}

inline fun <T, R> AppResult<T>.flatMap(transform: (T) -> AppResult<R>): AppResult<R> = when (this) {
    is AppResult.Success -> transform(value)
    is AppResult.Failure -> this
}

inline fun <T> AppResult<T>.onSuccess(action: (T) -> Unit): AppResult<T> {
    if (this is AppResult.Success) action(value)
    return this
}

inline fun <T> AppResult<T>.onFailure(action: (AppError) -> Unit): AppResult<T> {
    if (this is AppResult.Failure) action(error)
    return this
}

fun <T> AppResult<T>.getOrNull(): T? = (this as? AppResult.Success)?.value

fun AppResult<*>.errorOrNull(): AppError? = (this as? AppResult.Failure)?.error
