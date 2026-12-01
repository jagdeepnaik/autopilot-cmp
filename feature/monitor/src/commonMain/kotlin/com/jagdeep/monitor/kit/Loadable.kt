package com.jagdeep.monitor.kit

import com.jagdeep.monitor.kit.AppResult
import com.jagdeep.monitor.kit.UiText
import com.jagdeep.monitor.kit.toUiText

/** Data a screen loads from the server: still loading, loaded, or failed with a message for people. */
sealed interface Loadable<out T> {
    data object Loading : Loadable<Nothing>

    data class Loaded<out T>(val value: T) : Loadable<T>

    data class Failed(val message: UiText) : Loadable<Nothing>

    /** The loaded value, or null while loading or after a failure. */
    val valueOrNull: T? get() = (this as? Loaded<T>)?.value
}

/** An [AppResult] as screen state. */
fun <T> AppResult<T>.toLoadable(): Loadable<T> = when (this) {
    is AppResult.Success -> Loadable.Loaded(value)
    is AppResult.Failure -> Loadable.Failed(error.toUiText())
}
