package com.jagdeep.monitor.qa.ui.util

import com.jagdeep.monitor.qa.domain.QaAnswer
import com.jagdeep.monitor.qa.domain.QaOption

/**
 * AutoPilot's `normalizedOption` (shared contract 01, "The text rules"): no-break spaces become spaces, one leading
 * display label such as `2. ` or `3) ` goes, whitespace collapses, and the text is lowercased. An answer's key is the
 * same normalised text, so an option carries an answer when the two match.
 */
fun normalizedOption(text: String): String = text
    .replace(' ', ' ')
    .trim()
    .replace(Regex("""^\d+[.)]\s+"""), "")
    .replace(Regex("""\s+"""), " ")
    .trim()
    .lowercase()

/** The options of [options] that carry one of [answers]. */
fun positionsOf(options: List<QaOption>, answers: List<QaAnswer>): Set<Int> {
    val keys = answers.map { it.key.ifEmpty { normalizedOption(it.text) } }.toSet()
    return options.filter { normalizedOption(it.text) in keys }.map { it.position }.toSet()
}
