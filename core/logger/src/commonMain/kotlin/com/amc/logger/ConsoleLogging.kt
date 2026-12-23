package com.amc.logger

import io.github.aakira.napier.Napier

/** The console output behind [Log]; it prints only while enabled. Use [Log], which redacts first. */
public object ConsoleLogging {
    /** True while printing. */
    public var isEnabled: Boolean = false
        private set

    /** Turns printing on or off. */
    public fun setEnabled(isEnabled: Boolean) {
        this.isEnabled = isEnabled
    }

    /** Prints [message] under [tag] at [level], unredacted. */
    public fun print(message: String, tag: String?, level: Log.Level = Log.Level.INFO) {
        if (!isEnabled) return

        when (level) {
            Log.Level.DEBUG -> Napier.d(tag = tag, message = message)
            Log.Level.INFO -> Napier.i(tag = tag, message = message)
            Log.Level.WARN -> Napier.w(tag = tag, message = message)
            Log.Level.ERROR -> Napier.e(tag = tag, message = message)
        }
    }
}
