package com.amc.home.domain

import com.amc.autopilot.localbridge.LocalBridge
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch

/**
 * Which browser each run has (owner request, 4 December 2026): a browser belongs to at most one [ScopedBridge], so two
 * runs never hear the same page.
 */
class BrowserClaims {
    private val owners = MutableStateFlow(emptyMap<String, ScopedBridge>())
    val claimed: StateFlow<Map<String, ScopedBridge>> = owners.asStateFlow()

    internal fun claim(browser: String, owner: ScopedBridge): Boolean {
        val current = owners.value[browser]
        if (current != null && current !== owner) return false
        owners.value = owners.value + (browser to owner)
        return true
    }

    internal fun release(browser: String, owner: ScopedBridge) {
        if (owners.value[browser] === owner) owners.value = owners.value - browser
    }

    internal fun ownedByOther(browser: String, owner: ScopedBridge) = owners.value[browser].let {
        it != null &&
            it !== owner
    }
}

/**
 * One run's view of the link to the browsers. Unbound it is the link itself, exactly as before: it publishes the shared
 * state and hears every browser except those another run has. Bound to a browser it publishes only to that browser,
 * hears only that browser's events, and is connected only while that browser checks in; the shared state then says
 * "nothing to do", so a browser without a run stays idle.
 */
class ScopedBridge(
    private val link: LocalBridge,
    private val claims: BrowserClaims,
    scope: CoroutineScope,
    /** Whether an unbound run may take [browser]'s page: false while its Page Helper is out of date. */
    private val usable: (browser: String) -> Boolean = { true },
) : LocalBridge {
    private val bound = MutableStateFlow<String?>(null)

    /** The browser this run is bound to, or null for the unnamed, single-browser way. */
    val browser: StateFlow<String?> = bound.asStateFlow()

    override val browsers: StateFlow<Set<String>> get() = link.browsers
    override val problem: StateFlow<String?> get() = link.problem
    private fun connectedNow(id: String?) = if (id == null) link.connected.value else id in link.browsers.value
    private val mutableConnected = MutableStateFlow(link.connected.value)
    override val connected: StateFlow<Boolean> = mutableConnected.asStateFlow()

    init {
        scope.launch {
            combine(bound, link.connected, link.browsers) { id, _, _ -> connectedNow(id) }.collect {
                mutableConnected.value =
                    it
            }
        }
    }

    /** Set by [bindToFirstPage]: the next browser whose page answers becomes this run's browser. */
    private var bindOnFirstPage = false

    /** What this run published last, so a browser bound mid-run gets it at once. */
    private var lastState: String? = null

    override val incoming: Flow<String> = link.incoming.filter { raw ->
        val from = browserOf(raw)
        // An out-of-date browser is left alone while waiting for a page: it matters only if it is used.
        if (bound.value == null && bindOnFirstPage && from != null && !isVersionOnly(raw) &&
            !usable(from)
        ) {
            return@filter false
        }
        if (bound.value == null && bindOnFirstPage && from != null && !isVersionOnly(raw) &&
            !claims.ownedByOther(from, this)
        ) {
            bindOnFirstPage = false
            if (bind(from)) lastState?.let { link.publishTo(from, it) }
        }
        val id = bound.value
        if (id != null) from == id else from == null || !claims.ownedByOther(from, this)
    }

    /**
     * A run started without choosing a browser takes the first browser whose page answers it (owner report,
     * 4 December 2026: with Sagar Mein Yog open in two Chrome profiles, both pages drove one run and neither moved).
     * The other browsers then stay idle until a run is started in them.
     */
    fun bindToFirstPage() {
        if (bound.value == null) bindOnFirstPage = true
    }

    /** Binds this run to [id] (null: unbound). False when another run has that browser. */
    fun bind(id: String?): Boolean {
        if (id == null) bindOnFirstPage = false
        val previous = bound.value
        if (id == previous) return true
        if (id != null && !claims.claim(id, this)) return false
        if (previous != null) {
            claims.release(previous, this)
            link.publishTo(previous, null)
        }
        bound.value = id
        // At once, so a run started right after binding knows whether its browser is there.
        mutableConnected.value = connectedNow(id)
        if (id != null) link.publish(IDLE)
        return true
    }

    override fun publish(stateJson: String) {
        lastState = stateJson
        val id = bound.value
        if (id == null) link.publish(stateJson) else link.publishTo(id, stateJson)
    }

    override fun publishTo(browser: String, stateJson: String?) = link.publishTo(browser, stateJson)

    /** The link belongs to the app; a run only lets go of its browser. */
    override fun close() {
        bind(null)
    }

    internal companion object {
        /** What a browser without a run is told: nothing to do. */
        const val IDLE = """{"enabled":false}"""
        private val BROWSER = Regex(""""browser"\s*:\s*"([A-Za-z0-9-]{8,64})"""")

        private val VERSION_ONLY = Regex("""^\s*\{\s*"type"\s*:\s*"extensionVersion"""")

        /** A Page Helper's hello, sent by every browser whatever page it shows. */
        fun isVersionOnly(raw: String) = VERSION_ONLY.containsMatchIn(raw)

        /** The browser named in an event (extension 1.19.0+ adds it last), or null. */
        fun browserOf(raw: String): String? = BROWSER.findAll(raw).lastOrNull()?.groupValues?.get(1)
    }
}
