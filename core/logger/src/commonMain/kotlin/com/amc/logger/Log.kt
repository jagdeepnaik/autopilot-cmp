package com.amc.logger

import com.amc.common.config.AppConfig

/**
 * The app's one logger: console and file output with secrets and paths removed, and the switches for both and for HAR.
 */
public object Log {

    private var isDeviceDisplayOnEnabled: Boolean = false
    private var isHarCapturePluginEnabled: Boolean = true

    /** True while messages go to the console. */
    public fun isConsoleLoggingEnabled(): Boolean = ConsoleLogging.isEnabled

    /** True while messages are kept for a log file. */
    public fun isFileLoggingEnabled(): Boolean = LogFileRecorder.isEnabled

    /** True while network calls are kept for a HAR file. */
    public fun isHarLoggingEnabled(): Boolean = HarLogRecorder.isEnabled

    /** True when the network client should install the HAR capture plugin. */
    public fun isHarCapturePluginEnabled(): Boolean = isHarCapturePluginEnabled

    /** True when both file and HAR logging are on. */
    public fun isDiagnosticLoggingEnabled(): Boolean {
        return LogFileRecorder.isEnabled && HarLogRecorder.isEnabled
    }

    /** True when this build asks for the screen to stay on. */
    public fun isKeepDeviceDisplayOnEnabled(): Boolean = isDeviceDisplayOnEnabled

    /** Turns console logging on or off. */
    public fun setConsoleLoggingEnabled(isEnabled: Boolean) {
        ConsoleLogging.setEnabled(isEnabled)
    }

    /** Turns file logging on or off; turning it on records the platform and device lines, off drops what was kept. */
    public fun setFileLoggingEnabled(isEnabled: Boolean) {
        val wasEnabled = LogFileRecorder.isEnabled
        LogFileRecorder.setEnabled(isEnabled)
        if (isEnabled && !wasEnabled) {
            logStartupDiagnostics()
        }
    }

    /** Turns HAR logging on or off; off drops what was kept. */
    public fun setHarLoggingEnabled(isEnabled: Boolean) {
        HarLogRecorder.setEnabled(isEnabled)
    }

    /** Says whether the network client should install the HAR capture plugin. */
    public fun setHarCapturePluginEnabled(isEnabled: Boolean) {
        isHarCapturePluginEnabled = isEnabled
    }

    /** Says whether the app should keep the screen on. */
    public fun setKeepDeviceDisplayOnEnabled(isEnabled: Boolean) {
        this.isDeviceDisplayOnEnabled = isEnabled
    }

    /** Turns HAR and file logging on or off together. */
    public fun setDiagnosticLoggingEnabled(isEnabled: Boolean) {
        setHarLoggingEnabled(isEnabled)
        setFileLoggingEnabled(isEnabled)
    }

    /** Drops the kept log lines and HAR entries; saved files stay. */
    public fun clearDiagnosticLogs() {
        LogFileRecorder.clear()
        HarLogRecorder.clear()
    }

    /** Clears Zynk's current file-log buffer without affecting optional HAR logging. */
    public fun clearFileLogs() {
        LogFileRecorder.clear()
    }

    /** Logs [msg] as debug. */
    public fun d(msg: String, tag: String? = AppConfig.APP_NAME) {
        print(message = msg, tag = tag, level = Level.DEBUG)
    }

    /** Logs [msg] as information. */
    public fun i(msg: String, tag: String? = AppConfig.APP_NAME) {
        print(message = msg, tag = tag, level = Level.INFO)
    }

    /** Logs [msg] as a warning. */
    public fun w(msg: String, tag: String? = AppConfig.APP_NAME) {
        print(message = msg, tag = tag, level = Level.WARN)
    }

    /** Logs [msg] as an error. */
    public fun e(msg: String, tag: String? = AppConfig.APP_NAME) {
        print(message = msg, tag = tag, level = Level.ERROR)
    }

    private fun logStartupDiagnostics() {
        LogFileRecorder.record(Level.INFO, "Diagnostics", "File logging started")
        startupDiagnosticInfoLines { lines ->
            lines.forEach { line ->
                LogFileRecorder.record(Level.INFO, "Diagnostics", line)
            }
        }
    }

    /** Redacts [message] and sends it to the console and the log file, each only while turned on. */
    public fun print(message: String, tag: String? = AppConfig.APP_NAME, level: Level = Level.INFO) {
        val safeMessage = DiagnosticRedactor.redact(message)
        ConsoleLogging.print(message = safeMessage, tag = tag, level = level)
        LogFileRecorder.record(level = level, tag = tag, message = safeMessage)
    }

    /** How serious a message is. */
    public enum class Level {
        DEBUG,
        INFO,
        WARN,
        ERROR
    }
}
