package com.jagdeep.home.domain

import com.jagdeep.shared.browser.KnownBrowser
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
) {
    private val users = MutableStateFlow(emptyMap<String, String>())
    private val lock = Mutex()

    val browsers: StateFlow<List<KnownBrowser>> = combine(connected, names, users, delays) { online, saved, seen, delay ->
        saved.map { (id, name) -> KnownBrowser(id, name, id in online, seen[id], delay[id] ?: 0) }
            .sortedWith(compareByDescending<KnownBrowser> { it.connected }.thenBy { it.name.lowercase() })
    }.stateIn(scope, SharingStarted.Eagerly, emptyList())

    init {
        scope.launch { connected.collect { online -> online.forEach { name(it) } } }
    }

    /** The name of [id], giving it the next free "Browser N" the first time. */
    suspend fun name(id: String): String = lock.withLock {
        val saved = names.first()
        saved[id] ?: generateSequence(1) { it + 1 }.map { "Browser $it" }.first { it !in saved.values }.also { saveNames(saved + (id to it)) }
    }

    fun rename(id: String, name: String) {
        val clean = name.trim().take(MAX_NAME).ifEmpty { return }
        scope.launch { lock.withLock { val saved = names.first(); if (id in saved) saveNames(saved + (id to clean)) } }
    }

    /** Remembers [minutes] as the start delay for [id], offered again next time. */
    fun rememberDelay(id: String, minutes: Int) {
        scope.launch { lock.withLock { val saved = delays.first(); if (saved[id] != minutes) saveDelays(saved + (id to minutes)) } }
    }

    /** The course page in [id] showed [user] (its avatar's name). */
    fun observeUser(id: String?, user: String?) {
        if (id == null || user.isNullOrBlank()) return
        val user = shownSmyName(user)
        if (users.value[id] != user) users.value = users.value + (id to user)
    }

    internal companion object {
        const val MAX_NAME = 60
    }
}
