package com.amc.home.domain

import com.amc.shared.browser.KnownBrowser
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Every browser profile that has checked in, by the id its Page Helper keeps (owner request, 4 December 2026). A new one
 * is named "Browser N" and saved, so the name stays the same next time; the person can rename it. The Sagar Mein Yog
 * user its course page showed last is kept in memory only.
 */
class BrowserDirectory(
    connected: Flow<Set<String>>,
    private val names: Flow<Map<String, String>>,
    private val saveNames: suspend (Map<String, String>) -> Unit,
    private val scope: CoroutineScope,
    private val delays: Flow<Map<String, Int>> = kotlinx.coroutines.flow.flowOf(emptyMap()),
    private val saveDelays: suspend (Map<String, Int>) -> Unit = {},
    /** The browser profile's own name for a Page Helper id ("Your Chrome"), where the computer can tell. */
    private val profileName: suspend (String) -> String? = { null },
    private val picked: Flow<Set<String>> = kotlinx.coroutines.flow.flowOf(emptySet()),
    private val savePicked: suspend (Set<String>) -> Unit = {},
) {
    private val users = MutableStateFlow(emptyMap<String, String>())
    private val versions = MutableStateFlow(emptyMap<String, String>())
    private val lock = Mutex()

    val browsers: StateFlow<List<KnownBrowser>> = combine(
        combine(connected, names, users, ::Triple),
        delays,
        versions,
        picked,
    ) {
            (online, saved, seen),
            delay,
            version,
            ticked,
        ->
        saved.map { (id, name) ->
            KnownBrowser(
                id,
                name,
                id in online,
                seen[id],
                delay[id] ?: 0,
                version[id],
                id in ticked,
            )
        }
            .sortedWith(compareByDescending<KnownBrowser> { it.connected }.thenBy { it.name.lowercase() })
    }.stateIn(scope, SharingStarted.Eagerly, emptyList())

    init {
        scope.launch { connected.collect { online -> online.forEach { name(it) } } }
    }

    /**
     * The name of [id]: its browser profile's own name when the computer can tell (owner request, 4 December 2026),
     * otherwise the next free "Browser N". A name the person chose is never changed; a "Browser N" given earlier
     * becomes the profile's name once it is known.
     */
    suspend fun name(id: String): String = lock.withLock {
        val saved = names.first()
        val current = saved[id]
        if (current != null && !AUTO_NAME.matches(current)) return current
        val others = (saved - id).values
        val profile = profileName(id)?.trim()?.take(MAX_NAME)?.takeIf { it.isNotEmpty() }?.let { base ->
            generateSequence(1) { it + 1 }.map { if (it == 1) base else "$base $it" }.first { it !in others }
        }
        val chosen =
            profile ?: current ?: generateSequence(1) { it + 1 }.map { "Browser $it" }.first { it !in saved.values }
        if (chosen != current) saveNames(saved + (id to chosen))
        chosen
    }

    fun rename(id: String, name: String) {
        val clean = name.trim().take(MAX_NAME).ifEmpty { return }
        scope.launch {
            lock.withLock {
                val saved = names.first()
                if (id in saved) saveNames(saved + (id to clean))
            }
        }
    }

    /** Remembers [minutes] as the start delay for [id], offered again next time. */
    fun rememberDelay(id: String, minutes: Int) {
        scope.launch {
            lock.withLock {
                val saved = delays.first()
                if (saved[id] !=
                    minutes
                ) {
                    saveDelays(saved + (id to minutes))
                }
            }
        }
    }

    /** Remembers which browsers were ticked when a routine was last started in several. */
    fun rememberPicked(ids: Set<String>) {
        scope.launch { if (picked.first() != ids) savePicked(ids) }
    }

    /** The Page Helper in [id] reported [version]. */
    fun observeVersion(id: String?, version: String?) {
        if (id == null || version == null || versions.value[id] == version) return
        versions.value = versions.value + (id to version)
    }

    /** The course page in [id] showed [user] (its avatar's name). */
    fun observeUser(id: String?, user: String?) {
        if (id == null || user.isNullOrBlank()) return
        val user = shownSmyName(user)
        if (users.value[id] != user) users.value = users.value + (id to user)
    }

    internal companion object {
        const val MAX_NAME = 60
        private val AUTO_NAME = Regex("Browser \\d+")
    }
}
