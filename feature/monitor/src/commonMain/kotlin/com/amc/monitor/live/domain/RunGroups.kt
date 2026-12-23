package com.amc.monitor.live.domain

// Runs grouped the way the phones show them (09_LIVE_ASSESSMENT_API.md, "Starts set for later"; owner request,
// 5 December 2026): by computer, then one tab per browser when a computer has runs in more than one.

/** One browser's runs on a computer: what runs now first, then the starts waiting for their time, soonest first. */
data class BrowserRunGroup(val browser: String, val runs: List<LiveRun>) {
    /** The tab's label: the browser's name. */
    val label: String get() = browser.ifBlank { "Browser" }
    val needsYou: Boolean get() = runs.any { it.needsAttention || it.approval != null }
}

/** A computer's open runs, by browser. */
data class ComputerRunGroup(val computer: String, val browsers: List<BrowserRunGroup>) {
    /** Tabs only when the computer runs in more than one browser. */
    val showTabs: Boolean get() = browsers.size > 1
    val needsYou: Boolean get() = browsers.any { it.needsYou }
    val connected: Boolean get() = browsers.any { group -> group.runs.any { it.computerConnected } }

    /** The tab shown until the person picks one: always the first, so the screen never jumps by itself. */
    val firstTab: Int get() = 0
}

/**
 * The open runs grouped by computer, then by browser, in a fixed order (owner report, 5 December 2026: cards swapped
 * places as runs updated): computers and browsers by name; within a browser, running runs in the order they started,
 * then the starts waiting for their time, soonest first. A run that needs the person is marked, never moved.
 */
fun List<LiveRun>.byComputer(): List<ComputerRunGroup> = filterNot { it.ended }
    .groupBy { it.computer }
    .map { (computer, runs) ->
        val browsers = runs.groupBy { it.browser.orEmpty() }.map { (browser, own) ->
            BrowserRunGroup(
                browser,
                own.sortedWith(
                    compareBy<LiveRun>(
                        { it.waiting },
                        {
                            it.startsAtMillis
                                ?: Long.MAX_VALUE
                        },
                        { it.startedAt.orEmpty() },
                        { it.id },
                    ),
                ),
            )
        }
        ComputerRunGroup(computer, browsers.sortedBy { it.browser.lowercase() })
    }
    .sortedBy { it.computer.lowercase() }
