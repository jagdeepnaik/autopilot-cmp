package com.amc.autopilot.localbridge

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emptyFlow

/**
 * A channel to trusted local clients, such as browser extensions, on this computer only. The app publishes its latest
 * state as JSON and receives short messages; it doesn't interpret them. A client may name itself (a browser's id):
 * it then gets the state published for it, when there is one, instead of the shared state.
 */
interface LocalBridge {
    /** The named clients checking in now, by id (a browser profile's Page Helper; owner request, 4 December 2026). */
    val browsers: StateFlow<Set<String>> get() = NO_BROWSERS

    /** Replaces the state [browser] sees; null gives it the shared state again. */
    fun publishTo(browser: String, stateJson: String?) = Unit

    /** True while the client is checking in. */
    val connected: StateFlow<Boolean>

    /** Why the bridge couldn't start, or null. */
    val problem: StateFlow<String?>

    /** Message bodies sent by the client. */
    val incoming: Flow<String>

    /** Replaces the state the client sees. [stateJson] must be one JSON value. */
    fun publish(stateJson: String)

    fun close()
}

/** Listens on loopback at [port] and answers only [allowedOrigin], or an extension request with no Origin. */
expect fun createLocalBridge(port: Int, allowedOrigin: String): LocalBridge

private val NO_BROWSERS: StateFlow<Set<String>> = MutableStateFlow(emptySet<String>()).asStateFlow()

/** For platforms without a local client. */
class UnsupportedLocalBridge : LocalBridge {
    override val connected: StateFlow<Boolean> = MutableStateFlow(false).asStateFlow()
    override val problem: StateFlow<String?> = MutableStateFlow<String?>(null).asStateFlow()
    override val incoming: Flow<String> = emptyFlow()

    override fun publish(stateJson: String) = Unit

    override fun close() = Unit
}
