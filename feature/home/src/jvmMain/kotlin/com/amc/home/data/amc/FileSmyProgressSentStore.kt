package com.amc.home.data.amc

import com.amc.home.domain.amc.SmyProgressSentStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * The fingerprint of the SMY progress last sent to AMC, per profile key (08_SMY_PROGRESS_API.md), so unchanged
 * progress isn't sent again. Only hashes and profile keys; written whole through a temporary file. An unreadable file
 * reads as empty, which only means the progress is sent once more.
 */
class FileSmyProgressSentStore(private val file: File) : SmyProgressSentStore {
    private val mutex = Mutex()
    private val serializer = MapSerializer(String.serializer(), String.serializer())

    override suspend fun read(): Map<String, String> = mutex.withLock {
        withContext(Dispatchers.IO) {
            runCatching {
                if (file.isFile) Json.decodeFromString(serializer, file.readText()) else emptyMap()
            }.getOrDefault(emptyMap())
        }
    }

    override suspend fun write(fingerprints: Map<String, String>) = mutex.withLock {
        withContext(Dispatchers.IO) {
            file.parentFile?.mkdirs()
            val temporary = File(file.parentFile, file.name + ".tmp")
            temporary.writeText(Json.encodeToString(serializer, fingerprints))
            Files.move(
                temporary.toPath(),
                file.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE,
            )
            Unit
        }
    }
}
