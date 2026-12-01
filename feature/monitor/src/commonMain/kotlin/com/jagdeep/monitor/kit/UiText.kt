package com.jagdeep.monitor.kit

import com.jagdeep.monitor.kit.AppError

/**
 * Text a view model hands to a screen. Kept as its own type so string resources (translations) can be added as a
 * second case later without changing any view model's state.
 */
sealed interface UiText {
    data class Plain(val value: String) : UiText

    /** The text to show. */
    fun asString(): String = when (this) {
        is Plain -> value
    }
}

fun uiText(value: String): UiText = UiText.Plain(value)

/**
 * The name of the service the app talks to, as messages say it ("Cosmos could not be reached"). Core modules stay
 * product-neutral, so the app sets it once at start-up.
 */
object ServiceName {
    var value: String = "The server"
}

/** The message a screen shows for [AppError]. The server's own message is shown only when it was written for people. */
fun AppError.toUiText(): UiText = uiText(text())

private fun AppError.text(): String = when (this) {
    AppError.Offline -> "${ServiceName.value} could not be reached. Check your connection and try again."
    AppError.Unauthorised -> "Your sign-in has ended. Sign in again to continue."
    AppError.Forbidden -> "Your account cannot do this."
    AppError.PasswordChangeRequired -> "Choose a new password before you continue."
    AppError.NotFound -> "This is no longer there. Refresh and try again."
    is AppError.Validation -> message
    AppError.TooManyRequests -> "Too many requests. Wait a few minutes and try again."
    is AppError.Server -> "${ServiceName.value} is having a problem ($status). Try again shortly."
    AppError.Unexpected -> "Something went wrong. Try again."
}
