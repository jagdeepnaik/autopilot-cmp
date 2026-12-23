package com.amc.logger

import com.amc.common.config.AppConfig
import com.amc.common.time.AppClock

/** Keeps the newest 2,000 log lines in memory until they are exported to a file. */
public object LogFileRecorder {
    private const val MAX_LINES = 2_000
    private val lines = mutableListOf<String>()

    /** True while lines are kept. */
    public var isEnabled: Boolean = false
        private set

    /** Turns keeping on or off; off drops what was kept. */
    public fun setEnabled(isEnabled: Boolean) {
        this.isEnabled = isEnabled
        if (!isEnabled) {
            clear()
        }
    }

    /** Drops the kept lines. */
    public fun clear() {
        lines.clear()
    }

    /** Keeps one redacted line, with the type and message of [throwable] when given; does nothing while off. */
    public fun record(level: Log.Level, tag: String?, message: String, throwable: Throwable? = null) {
        if (!isEnabled) return

        val throwableText =
            throwable?.let { " | ${it::class.simpleName}: ${it.message.orEmpty()}" }.orEmpty()

        val safeMessage = DiagnosticRedactor.redact(message)
        lines += "${AppClock.nowInstant()} ${level.name.padEnd(5)} ${tag.orEmpty()}: $safeMessage$throwableText"
        if (lines.size > MAX_LINES) {
            lines.removeAt(0)
        }
    }

    /** The kept lines as the text of a log file. */
    public fun exportLogText(): String = buildString {
        appendLine("${AppConfig.APP_NAME_LOWERCASE} log export")
        appendLine("createdAt=${AppClock.nowInstant()}")
        appendLine("entries=${lines.size}")
        appendLine()
        lines.forEach { appendLine(it) }
    }

    /** Saves [exportLogText] to a new file and returns its path. */
    public fun exportLogFile(): String {
        val fileName =
            "${AppConfig.APP_NAME_LOWERCASE}-${AppClock.nowMillis()}.log"
        return writeLogFile(fileName = fileName, content = exportLogText())
    }
}
