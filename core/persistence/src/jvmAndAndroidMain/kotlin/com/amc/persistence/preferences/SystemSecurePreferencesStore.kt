package com.amc.persistence.preferences

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import java.io.IOException

// Shared by the desktop (jvmMain) and Android (androidMain) builds: see this module's build file.

/**
 * One secret string held by the operating system's secure storage. Implementations never write the
 * value to ordinary files in plain text, logs, process arguments or ordinary preferences.
 */
interface SecretBackend {
    /** The stored value, or null when nothing is stored. Throws [IOException] when storage can't be read. */
    fun read(): String?

    /** Throws [IOException] when the value couldn't be stored. */
    fun write(value: String)

    fun delete()
}

/**
 * [SecurePreferencesStore] backed by platform secure storage: the macOS Keychain, Windows DPAPI
 * (encrypted for the signed-in Windows user), the Linux Secret Service or the Android Keystore.
 */
class SystemSecurePreferencesStore<T>(
    private val backend: SecretBackend,
    private val serializer: KSerializer<T>,
    private val json: Json = Json { ignoreUnknownKeys = true },
) : SecurePreferencesStore<T> {
    private val mutex = Mutex()

    // Wrapped so "not loaded yet" (null) differs from "loaded, nothing stored" (Holder(null)).
    private val current = MutableStateFlow<Holder<T>?>(null)

    override val data: Flow<T?> = current.onStart { load() }.filterNotNull().map { it.value }

    override suspend fun save(value: T) = mutex.withLock {
        withContext(Dispatchers.IO) { backend.write(json.encodeToString(serializer, value)) }
        current.value = Holder(value)
    }

    override suspend fun clear() = mutex.withLock {
        withContext(Dispatchers.IO) { runCatching { backend.delete() } }
        current.value = Holder(null)
    }

    private suspend fun load() = mutex.withLock {
        if (current.value != null) return@withLock
        val stored = withContext(Dispatchers.IO) { runCatching { backend.read() }.getOrNull() }
        current.value =
            Holder(stored?.let { text -> runCatching { json.decodeFromString(serializer, text) }.getOrNull() })
    }

    private class Holder<T>(val value: T?)
}
