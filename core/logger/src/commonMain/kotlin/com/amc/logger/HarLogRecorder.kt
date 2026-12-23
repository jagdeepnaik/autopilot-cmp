package com.amc.logger

import com.amc.common.config.AppConfig
import com.amc.common.time.AppClock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/** Keeps the newest 500 network calls in memory until they are exported as a HAR 1.2 file. */
public object HarLogRecorder {
    private const val MAX_ENTRIES = 500
    private val json = Json {
        prettyPrint = true
        encodeDefaults = true
        explicitNulls = false
    }
    private val entries = mutableListOf<HarEntry>()

    /** True while calls are kept. */
    public var isEnabled: Boolean = false
        private set

    /** Turns keeping on or off; off drops what was kept. */
    public fun setEnabled(isEnabled: Boolean) {
        this.isEnabled = isEnabled
        if (!isEnabled) {
            clear()
        }
    }

    /** Drops the kept calls. */
    public fun clear() {
        entries.clear()
    }

    /** Keeps one call; does nothing while off. The caller removes secrets from it first. */
    public fun record(entry: HarEntry) {
        if (!isEnabled) return

        entries += entry
        if (entries.size > MAX_ENTRIES) {
            entries.removeAt(0)
        }
    }

    /** The kept calls as HAR 1.2 JSON. */
    public fun exportHar(): String {
        val content = json.encodeToString(
            HarFile.serializer(),
            HarFile(
                log = HarLog(
                    pages = listOf(HarPage()),
                    entries = entries.toList(),
                ),
            ),
        )
        val root = json.parseToJsonElement(content)
        require(root is JsonObject && root.jsonObject["log"] is JsonObject) {
            "Generated HAR content must be a JSON object with a log object."
        }
        return content
    }

    /** Saves [exportHar] to a new file and returns its path. */
    public fun exportHarFile(): String {
        val fileName =
            "${AppConfig.APP_NAME_LOWERCASE}-${AppClock.nowMillis()}.har"
        return writeHarFile(fileName = fileName, content = exportHar())
    }
}
