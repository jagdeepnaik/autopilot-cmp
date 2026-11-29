package com.jagdeep.shared.answers

/** Plain Q&A bank names (the Q&A sync contract): never a file name. */
const val DEFAULT_ANSWER_BANK = "sagarmeinyog-v1"
const val DEFAULT_DGS_ANSWER_BANK = "dgs-elearning-v1"

/**
 * Compact cross-feature contract for the routine Q&A databases (SQLite only; `~/.autopilot/databases/qa` on
 * desktop). Routine options choose a bank from [names]: the bank names present in the database that holds the
 * routine's current bank.
 */
interface AnswerBankFiles {
    val available: Boolean get() = false
    /** The Q&A database folder, shown to the user; null where there is none. */
    val folderPath: String? get() = null
    /** The bank names in the Q&A database that holds [routineBank], sorted. */
    suspend fun names(routineBank: String): List<String> = emptyList()
    suspend fun validate(name: String): String = "Q&A databases are available on desktop."
    suspend fun openFolder(): String? = "Q&A databases are available on desktop."
}
object NoAnswerBankFiles : AnswerBankFiles

/**
 * Why a course routine won't start: its bank's Q&A database isn't on this computer yet (no Q&A file ships with the
 * app; it is downloaded from Cosmos after sign-in). The app offers a button that opens Settings → Cosmos sync.
 */
const val QA_DATABASES_NEEDED = "Sign in to Cosmos and download the Q&A databases first (Settings → Cosmos sync)."
