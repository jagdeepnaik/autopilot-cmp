package com.amc.autopilot.platform

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.security.MessageDigest
import java.util.Base64

/** A Chromium browser's data folder and the word added to its profile names (null for Chrome). */
internal data class ChromiumRoot(val folder: File, val label: String?)

/** Where Chrome and Edge keep their profiles on this computer. */
internal fun chromiumRoots(
    home: File = File(System.getProperty("user.home")),
    os: String = System.getProperty("os.name").orEmpty(),
    localAppData: String? = System.getenv("LOCALAPPDATA"),
): List<ChromiumRoot> = when {
    os.startsWith("Mac", true) -> listOf(
        ChromiumRoot(File(home, "Library/Application Support/Google/Chrome"), null),
        ChromiumRoot(File(home, "Library/Application Support/Microsoft Edge"), "Edge"),
    )

    os.startsWith("Windows", true) -> localAppData?.let {
        listOf(
            ChromiumRoot(File(it, "Google/Chrome/User Data"), null),
            ChromiumRoot(File(it, "Microsoft/Edge/User Data"), "Edge"),
        )
    }.orEmpty()

    else -> listOf(
        ChromiumRoot(File(home, ".config/google-chrome"), null),
        ChromiumRoot(File(home, ".config/chromium"), null),
        ChromiumRoot(File(home, ".config/microsoft-edge"), "Edge"),
    )
}

/** Page Helper's extension id, from the fixed `key` in its manifest: the same in every profile. */
internal val pageHelperExtensionId: String by lazy {
    val manifest = object {}.javaClass.getResourceAsStream("/chrome-extension/manifest.json")!!.use {
        it.bufferedReader().readText()
    }
    extensionIdFromKey(Json.parseToJsonElement(manifest).jsonObject.getValue("key").jsonPrimitive.content)
}

/** Chrome's rule: the first 16 bytes of the key's SHA-256, each half-byte written as a letter from a to p. */
internal fun extensionIdFromKey(key: String): String =
    MessageDigest.getInstance("SHA-256").digest(Base64.getDecoder().decode(key)).take(16)
        .joinToString("") { byte ->
            val v = byte.toInt() and 0xff
            "${'a' + (v shr 4)}${'a' + (v and 0xf)}"
        }

/**
 * Finds the profile whose Page Helper storage holds [browserId]: Page Helper keeps its id in `chrome.storage.local`,
 * which Chrome writes to `<profile>/Local Extension Settings/<extension id>/`. Only those files and the browser's
 * `Local State` (for the profile names) are read; nothing is written.
 */
internal fun findBrowserProfileName(browserId: String, roots: List<ChromiumRoot>, extensionId: String): String? {
    if (!Regex("[A-Za-z0-9-]{8,64}").matches(browserId)) return null
    val needle = browserId.toByteArray()
    for (root in roots) {
        val state = File(root.folder, "Local State").takeIf { it.isFile } ?: continue
        val profiles = runCatching {
            (
                Json.parseToJsonElement(
                    state.readText(),
                ).jsonObject["profile"]?.jsonObject?.get("info_cache") as? JsonObject
                ).orEmpty()
        }.getOrDefault(emptyMap())
        for ((folder, info) in profiles) {
            val storage = File(root.folder, "$folder/Local Extension Settings/$extensionId")
            val files = storage.listFiles { file ->
                file.isFile &&
                    (file.name.endsWith(".log") || file.name.endsWith(".ldb"))
            }.orEmpty()
            if (files.none { file -> file.length() < 5_000_000 && contains(file.readBytes(), needle) }) continue
            val name =
                (info as? JsonObject)?.get("name")?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
                    ?: folder
            return listOfNotNull(name.take(50), root.label?.let { "($it)" }).joinToString(" ")
        }
    }
    return null
}

private fun contains(haystack: ByteArray, needle: ByteArray): Boolean {
    if (needle.isEmpty() || haystack.size < needle.size) return false
    outer@ for (i in 0..haystack.size - needle.size) {
        for (j in needle.indices) if (haystack[i + j] != needle[j]) continue@outer
        return true
    }
    return false
}

internal actual fun browserProfileName(browserId: String): String? =
    runCatching { findBrowserProfileName(browserId, chromiumRoots(), pageHelperExtensionId) }.getOrNull()
