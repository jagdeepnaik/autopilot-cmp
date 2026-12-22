package com.amc.autopilot.database.qa

/**
 * Plain Q&A bank names (the Q&A sync contract's "Banks and entries"): lowercase letters, digits and hyphens,
 * ending in `-v<number>`, never a file name. Names before 1.9.0 were old JSON file names; [current] gives the
 * name such an old name now has, and leaves a current name unchanged.
 */
object QuestionAnswerBankNames {
    /** The contract's bank-name rule. */
    private val PLAIN = Regex("^[a-z0-9]+(-[a-z0-9]+)*-v[0-9]+$")
    private const val MAX_LENGTH = 200

    /** The contract's old → new table, plus the app's own earlier default names. */
    private val RENAMED = mapOf(
        "sagarmeinyog-ver-1.0.json" to "sagarmeinyog-v1",
        "oceantg-ver-1.0.json" to "oceantg-v1",
        "olp-apk-multi-answer-reference-ver-1.0.json" to "olp-apk-multi-answer-reference-v1",
        "ces_qa.db" to "ces-qa-v1",
        "marinesamraj-public-ver-1.0.json" to "marinesamraj-public-v1",
        "dgs-elearning-ver-1.0.json" to "dgs-elearning-v1",
        // Defaults saved in routines before the names had versions.
        "sagarmeinyog.json" to "sagarmeinyog-v1",
        "dgs-elearning.json" to "dgs-elearning-v1",
    ) + (1..6).associate { "olp-apk-${it.toString().padStart(2, '0')}-ver-1.0.json" to "olp-apk-${it.toString().padStart(2, '0')}-v1" }

    private val VERSIONED = Regex("-ver-([0-9]+)\\.[0-9]+$")
    private val FILE_SUFFIX = Regex("\\.(json|db)$", RegexOption.IGNORE_CASE)

    /** True for a name in the contract's plain form. */
    fun isPlain(name: String): Boolean = name.length <= MAX_LENGTH && PLAIN.matches(name)

    /**
     * The current name for [name]: the table's entry, else the contract's rule for any other old name (drop
     * `.json` or `.db`, turn `-ver-<major>.<minor>` into `-v<major>`, replace `_` with `-`). A plain name is
     * returned unchanged.
     */
    fun current(name: String): String {
        val trimmed = name.trim()
        if (isPlain(trimmed)) return trimmed
        RENAMED[trimmed]?.let { return it }
        return trimmed.replace(FILE_SUFFIX, "").replace(VERSIONED) { "-v${it.groupValues[1]}" }.replace('_', '-')
    }
}
