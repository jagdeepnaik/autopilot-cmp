package com.jagdeep.home.data

import com.jagdeep.home.domain.ClickRoutine
import com.jagdeep.home.domain.decodeRoutine
import com.jagdeep.home.domain.hasLegacyBankName
import com.jagdeep.home.domain.Routine
import com.jagdeep.home.domain.RoutineLibrary
import com.jagdeep.home.domain.RoutineRepository
import com.jagdeep.persistence.preferences.PreferencesStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * Routines as one JSON document in an ordinary (non-sensitive) preference store: names, screen
 * positions, timings and words. Writes are serialised. A first launch starts with one ready-to-use
 * routine. A routine that can't be read is left out rather than losing the others.
 */
class PreferencesRoutineRepository(
    private val store: PreferencesStore<String>,
    scope: CoroutineScope,
) : RoutineRepository {
    private val lock = Mutex()

    override val library: StateFlow<RoutineLibrary?> = store.data
        .map { decode(it).toLibrary() }
        .stateIn(scope, SharingStarted.Eagerly, null)

    init {
        // Routines saved before 1.9.0 may name a Q&A bank by its old file name. They already read as the
        // plain name; this writes that name back once, so the stored routines match the Q&A databases.
        scope.launch { migrateBankNames() }
    }

    override suspend fun save(routine: Routine) = update { data ->
        val replaced = data.routines.map { if (it.id == routine.id) routine else it }
        val routines = if (data.routines.any { it.id == routine.id }) replaced else data.routines + routine
        // A new or edited routine is the one the user wants to run next.
        data.copy(routines = routines, selectedId = routine.id)
    }

    override suspend fun delete(id: String) = update { data ->
        data.copy(routines = data.routines.filterNot { it.id == id }, selectedId = data.selectedId.takeIf { it != id })
    }

    override suspend fun select(id: String) = update { it.copy(selectedId = id) }

    internal suspend fun migrateBankNames() {
        val raw = store.data.first()
        if (raw.isBlank()) return
        val root = runCatching { json.parseToJsonElement(raw) as? JsonObject }.getOrNull() ?: return
        val saved = (root["routines"] as? JsonArray).orEmpty()
        if (saved.none(::hasLegacyBankName)) return
        // Rewriting leaves out a routine that can't be read, so nothing is rewritten unless every one can.
        if (saved.any { decodeRoutine(it, json) == null }) return
        update { it }
    }

    private suspend fun update(change: (RoutineData) -> RoutineData) = lock.withLock {
        val updated = change(decode(store.data.first()))
        store.save(json.encodeToString(RoutineData.serializer(), updated))
        // Reopening the editor immediately after Save must see the new routine, not a stale cache.
        library.filterNotNull().first { it == updated.toLibrary() }
        Unit
    }

    private fun decode(raw: String): RoutineData {
        if (raw.isBlank()) return firstLaunch()
        val root = runCatching { json.parseToJsonElement(raw) as? JsonObject }.getOrNull() ?: return firstLaunch()
        val routines = (root["routines"] as? JsonArray).orEmpty().mapNotNull { decodeRoutine(it, json) }
        return RoutineData(routines, (root["selectedId"] as? JsonPrimitive)?.contentOrNull)
    }

    private fun firstLaunch() = RoutineData(routines = listOf(ClickRoutine(id = FIRST_ROUTINE_ID, name = "Click at the pointer")), selectedId = FIRST_ROUTINE_ID)

    @Serializable
    private data class RoutineData(
        val routines: List<Routine> = emptyList(),
        val selectedId: String? = null,
    ) {
        fun toLibrary() = RoutineLibrary(routines, selectedId)
    }

    private companion object {
        const val FIRST_ROUTINE_ID = "routine-first"
        val json = Json { ignoreUnknownKeys = true }
    }
}
