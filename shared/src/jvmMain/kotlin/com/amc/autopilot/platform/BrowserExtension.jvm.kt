package com.amc.autopilot.platform

import com.amc.logger.Log
import com.amc.shared.browser.BrowserExtensionStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.awt.Desktop
import java.io.File
import java.io.IOException

internal val BROWSER_EXTENSION_FILES =
    listOf(
        "manifest.json", "background.js", "content.js", "course-automation.js",
        "course-automation-background.js", "dgs-elearning.js", "dgs-elearning-background.js",
        "dgs-browser-clicks.js", "oceantg.js", "oceantg-background.js",
        "icon-16.png", "icon-32.png", "icon-48.png", "icon-128.png",
    )

/** The worker's files: Chrome's service worker loads the rest with importScripts, Firefox lists them all. */
internal val BROWSER_EXTENSION_BACKGROUND =
    listOf(
        "background.js",
        "course-automation-background.js",
        "dgs-elearning-background.js",
        "dgs-browser-clicks.js",
        "oceantg-background.js",
    )

/**
 * The Firefox copy's folder, next to the Chrome one in `extensions/` (owner request, 4 December 2026; until then it sat
 * inside the Chrome folder).
 */
internal const val FIREFOX_EXTENSION_FOLDER = "firefox"

/** The Firefox copy for the Chrome copy in [chrome]: `extensions/firefox` beside `extensions/chrome`. */
internal fun firefoxExtensionFolder(chrome: File): File = File(chrome.absoluteFile.parentFile, FIREFOX_EXTENSION_FOLDER)

/**
 * Firefox's manifest from Chrome's (1.17.0): Firefox has no extension service workers, so it gets
 * `background.scripts`; it needs an add-on id; it doesn't know `key`, the DGS-only `debugger` or the OLP pop-up setting (`contentSettings`). Chrome keeps its own
 * manifest without these, because it warns about `background.scripts` in Manifest V3.
 */
internal fun firefoxManifest(chrome: String): String {
    val json = Json { prettyPrint = true }
    val source = Json.parseToJsonElement(chrome).jsonObject
    val result = buildJsonObject {
        source.forEach { (name, value) ->
            when (name) {
                "key" -> Unit

                "permissions" -> put(
                    name,
                    JsonArray(
                        value.jsonArray.filter {
                            it.jsonPrimitive.content !in
                                setOf("debugger", "contentSettings")
                        },
                    ),
                )

                "background" -> put(
                    name,
                    buildJsonObject {
                        put("scripts", JsonArray(BROWSER_EXTENSION_BACKGROUND.map(::JsonPrimitive)))
                    },
                )

                else -> put(name, value)
            }
        }
        put(
            "browser_specific_settings",
            buildJsonObject {
                put(
                    "gecko",
                    buildJsonObject {
                        put("id", "page-helper@autopilot.local")
                        put("strict_min_version", "128.0")
                    },
                )
            },
        )
    }
    return json.encodeToString(JsonObject.serializer(), result) + "\n"
}

internal fun bundledBrowserExtensionVersion(): String = object {}.javaClass
    .getResourceAsStream("/chrome-extension/manifest.json")!!.use {
    Json.parseToJsonElement(it.bufferedReader().readText()).jsonObject.getValue("version").jsonPrimitive.content
}
private val mutableExtensionStatus =
    MutableStateFlow(BrowserExtensionStatus(latestVersion = bundledBrowserExtensionVersion()))
actual val browserExtensionStatus = mutableExtensionStatus.asStateFlow()

/** Chrome loads an unpacked extension from a folder, so the app's bundled copy is written to one. */
internal fun writeBrowserExtension(folder: File) {
    folder.mkdirs()
    BROWSER_EXTENSION_FILES.forEach { name ->
        val resource = object {}.javaClass.getResourceAsStream("/chrome-extension/$name")
            ?: throw IOException("Missing $name")
        resource.use { input -> File(folder, name).outputStream().use { input.copyTo(it) } }
    }
}

/**
 * Brings the extension folder up to date with this app's bundled copy, rewriting only changed files.
 * Runs at start-up so the folder exists before Chrome is pointed at it, and so an app update also
 * updates the extension; Chrome picks up changes after a reload on its extensions page.
 */
internal fun syncBrowserExtension(folder: File): Int {
    folder.mkdirs()
    var written = 0
    // Publish the manifest last, so an interrupted update does not claim a completed new version.
    BROWSER_EXTENSION_FILES.sortedBy { it == "manifest.json" }.forEach { name ->
        val bundled = object {}.javaClass.getResourceAsStream("/chrome-extension/$name")?.use { it.readBytes() }
            ?: throw IOException("Missing $name")
        val target = File(folder, name)
        if (!target.isFile || !target.readBytes().contentEquals(bundled)) {
            target.writeBytes(bundled)
            written++
        }
    }
    // The same files for Firefox, with its own manifest (written last for the same reason).
    val firefox = firefoxExtensionFolder(folder).apply { mkdirs() }
    // The copy older versions wrote inside the Chrome folder: only AutoPilot's own files, so it is removed.
    File(folder, FIREFOX_EXTENSION_FOLDER).takeIf { old ->
        old.isDirectory &&
            old.listFiles().orEmpty().all { it.isFile && it.name in BROWSER_EXTENSION_FILES }
    }
        ?.deleteRecursively()
    BROWSER_EXTENSION_FILES.sortedBy { it == "manifest.json" }.forEach { name ->
        val bundled = File(folder, name).readBytes()
        val content = if (name ==
            "manifest.json"
        ) {
            firefoxManifest(bundled.decodeToString()).encodeToByteArray()
        } else {
            bundled
        }
        val target = File(firefox, name)
        if (!target.isFile || !target.readBytes().contentEquals(content)) {
            target.writeBytes(content)
            written++
        }
    }
    return written
}

internal fun syncBrowserExtensionInBackground() {
    Thread({
        try {
            val written = syncBrowserExtension(desktopDataPaths.chromeExtension())
            mutableExtensionStatus.update { it.copy(folderProblem = null) }
            if (written > 0) Log.i("Extension folder updated ($written files)", "BrowserExtension")
        } catch (e: Exception) {
            mutableExtensionStatus.update {
                it.copy(
                    folderProblem = "Couldn't update the Chrome extension files. Open Settings → Browser connection " +
                        "and choose Show extension folder to try again.",
                )
            }
            Log.w("Extension folder not updated: ${e.message}", "BrowserExtension")
        }
    }, "extension-sync").apply { isDaemon = true }.start()
}

actual suspend fun installBrowserExtension(): String? = withContext(Dispatchers.IO) {
    val folder = desktopDataPaths.chromeExtension()
    try {
        syncBrowserExtension(folder)
        mutableExtensionStatus.update { it.copy(folderProblem = null) }
    } catch (e: Exception) {
        mutableExtensionStatus.update {
            it.copy(
                folderProblem = "Couldn't update the Chrome extension files. Check folder permissions and free disk " +
                    "space, then try again.",
            )
        }
        Log.w("Extension copy failed: ${e.message}", "BrowserExtension")
        return@withContext "Couldn't create the extension folder. Check there's free disk space, then try again."
    }
    // The extensions folder, with chrome (Chrome and Edge) and firefox side by side.
    val shown = runCatching { Desktop.getDesktop().open(folder.absoluteFile.parentFile) }.isSuccess
    if (shown) null else "The extension is in ${folder.absoluteFile.parentFile.absolutePath}."
}
