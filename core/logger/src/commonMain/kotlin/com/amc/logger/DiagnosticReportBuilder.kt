@file:Suppress("ktlint:standard:property-naming")

package com.amc.logger

import com.amc.common.config.AppConfig
import com.amc.common.getPlatform
import com.amc.common.time.AppClock

/**
 * Creates a privacy-reviewed diagnostic payload for a future in-app support flow.
 *
 * This deliberately uses file logging only. HAR remains available as a separate generic logger
 * capability, but is not part of Zynk support diagnostics. This builder never changes logger
 * enablement; file logs are included only when they are already enabled.
 */
public object DiagnosticReportBuilder {
    private const val MaxLogCharacters = 250_000

    /** The report as it stands: app and platform details, and the redacted log when file logging is on. */
    public fun build(): DiagnosticReportBundle {
        val platform = getPlatform()
        val attachments = buildList {
            if (Log.isFileLoggingEnabled()) {
                add(
                    DiagnosticReportAttachment(
                        name = "${AppConfig.APP_NAME_LOWERCASE}-diagnostic.log",
                        contentType = "text/plain",
                        content = redactAndLimit(LogFileRecorder.exportLogText(), MaxLogCharacters),
                    ),
                )
            }
        }

        return DiagnosticReportBundle(
            createdAtMillis = AppClock.nowMillis(),
            appName = AppConfig.APP_NAME,
            appVersionName = AppConfig.APP_VERSION_NAME,
            appVersionCode = AppConfig.APP_VERSION_CODE,
            platformName = platform.name,
            platformVersion = platform.version,
            platformType = platform.type.name,
            attachments = attachments,
        )
    }

    /**
     * Writes the redacted diagnostic report through the existing platform file logger.
     * Returns null when file logging is not currently enabled, leaving that choice to the UI.
     */
    public fun exportFile(): String? {
        val bundle = build()
        val logAttachment = bundle.attachments.singleOrNull() ?: return null
        return writeLogFile(
            fileName = "${AppConfig.APP_NAME_LOWERCASE}-diagnostic-${bundle.createdAtMillis}.log",
            content = bundle.asText(logAttachment.content),
        )
    }

    internal fun redactAndLimit(value: String, maximumCharacters: Int): String {
        val redacted = DiagnosticRedactor.redact(value)

        return if (redacted.length <= maximumCharacters) {
            redacted
        } else {
            "[Older diagnostic content omitted]\\n" + redacted.takeLast(maximumCharacters)
        }
    }
}

private fun DiagnosticReportBundle.asText(logContent: String): String = buildString {
    appendLine("$appName diagnostic report")
    appendLine("createdAtMillis=$createdAtMillis")
    appendLine("version=$appVersionName ($appVersionCode)")
    appendLine("platform=$platformName $platformVersion ($platformType)")
    appendLine()
    append(logContent)
}

/** A diagnostic report: the time it was made, app and platform details and its attachments. */
public data class DiagnosticReportBundle(
    val createdAtMillis: Long,
    val appName: String,
    val appVersionName: String,
    val appVersionCode: String,
    val platformName: String,
    val platformVersion: String,
    val platformType: String,
    val attachments: List<DiagnosticReportAttachment>,
)

/** One file of a diagnostic report, as text. */
public data class DiagnosticReportAttachment(val name: String, val contentType: String, val content: String)
