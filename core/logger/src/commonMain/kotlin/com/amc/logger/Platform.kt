package com.amc.logger

/** A saved log or HAR file: its [name], full [path], size in bytes and last change in epoch milliseconds. */
public data class DiagnosticLogFile(
    val name: String,
    val path: String,
    val sizeBytes: Long,
    val modifiedAtMillis: Long,
)

/**
 * Applies [logConfig] and sets up console logging. [context] is the Android context and is ignored elsewhere. Call
 * once at start-up.
 */
public expect fun initLogger(logConfig: LogConfig, context: Any? = null)

/** Writes a HAR file named [fileName] to the platform's log folder and returns its path. */
public expect fun writeHarFile(fileName: String, content: String): String

/** Writes a log file named [fileName] to the platform's log folder and returns its path. */
public expect fun writeLogFile(fileName: String, content: String): String

/** The log and HAR files saved so far. */
public expect fun listDiagnosticLogFiles(): List<DiagnosticLogFile>

/** Deletes the saved files at [paths] and returns how many were deleted. */
public expect fun deleteDiagnosticLogFiles(paths: List<String>): Int

/** Reveals an exported diagnostic log in the platform file manager when supported. */
public expect fun revealDiagnosticLogFile(path: String): Boolean

/** Gives [onLines] the platform and device lines that open a log file; it may be called later, on another thread. */
public expect fun startupDiagnosticInfoLines(onLines: (List<String>) -> Unit)
