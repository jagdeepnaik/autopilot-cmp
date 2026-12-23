package com.amc.home.data

import com.amc.autopilot.database.qa.QuestionAnswerBankNames
import com.amc.autopilot.database.qa.QuestionAnswerOrigin
import com.amc.autopilot.database.qa.SqliteQuestionAnswerStore
import com.amc.home.domain.AnswerBankSaveResult
import com.amc.home.domain.CourseAnswer
import com.amc.home.domain.CourseAnswerBank
import com.amc.home.domain.CourseAnswerBankStore
import com.amc.home.domain.ReviewedAnswer
import com.amc.shared.answers.QA_DATABASES_NEEDED
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import com.amc.autopilot.database.qa.LearnedQuestionAnswer as PersistedLearnedAnswer
import com.amc.autopilot.database.qa.QuestionAnswerWriteResult as PersistedWriteResult

/**
 * Routes each bank to its routine's database; learned answers stay in that same database file. SQLite is the only
 * Q&A store (owner decision, 29 November 2026): nothing here creates, reads or imports a JSON answer bank.
 *
 * No Q&A file ships with the app (owner decision, 29 November 2026): a routine file exists only once the first
 * download from AMC created it ([createRoutineDatabase]), or because an earlier version seeded it from its bundle.
 * Until then reads find nothing and writes are unavailable; nothing here creates a file on its own.
 */
class SqliteCourseAnswerBanks(private val databaseFolder: File, private val showFolder: suspend (File) -> Unit = {}) :
    CourseAnswerBankStore {
    private val migration = Mutex()
    private var migrated = false
    private val stores = mutableMapOf<String, SqliteQuestionAnswerStore>()
    private val mutableReviewedSaves = kotlinx.coroutines.flow.MutableSharedFlow<Unit>(
        extraBufferCapacity = 1,
        onBufferOverflow = kotlinx.coroutines.channels.BufferOverflow.DROP_OLDEST,
    )

    /** Emits after the user confirms answers ("Save and continue" or a post-attempt review): the ones AMC sync uploads. */
    val reviewedSaves: kotlinx.coroutines.flow.SharedFlow<Unit> = mutableReviewedSaves

    /** The routine file named [databaseName] (for example `smy.db`), after any pending migration. */
    suspend fun routineStore(databaseName: String): SqliteQuestionAnswerStore {
        require(databaseName in ROUTINE_DATABASES)
        prepare()
        return store(databaseName)
    }

    /** Where the routine file [databaseName] came from ([QuestionAnswerOrigin]), after any pending migration. */
    suspend fun routineOrigin(databaseName: String): QuestionAnswerOrigin = routineStore(databaseName).let { store ->
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { store.origin() }
    }
        .also { origin -> if (origin.usable) ready += databaseName }

    /** Creates the routine file [databaseName] for the first download from AMC; an existing file is kept as it is. */
    suspend fun createRoutineDatabase(databaseName: String): Boolean = routineStore(databaseName).createForDownload()

    override fun databaseReady(name: String): Boolean {
        val database = routineDatabase(QuestionAnswerBankNames.current(name))
        // A file under an older name (kept from an earlier version) is moved into place by the first read.
        if (!File(databaseFolder, database).isFile) {
            ready -= database
            return hasLegacyName(database)
        }
        if (database in ready) return true
        return store(database).origin().usable.also { usable -> if (usable) ready += database }
    }

    /** Routine files known to be usable; a file only ever becomes usable, unless it is removed. */
    private val ready: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
    override val available = true
    override val folderPath get() = databaseFolder.absolutePath

    /** The bank [name]; an old file name (before 1.9.0) means its plain name. */
    override fun forName(name: String): CourseAnswerBankStore = bankStore(QuestionAnswerBankNames.current(name))

    private fun bankStore(name: String): CourseAnswerBankStore = object : CourseAnswerBankStore {
        override suspend fun load() = loadName(name)
        override suspend fun save(module: String, answer: CourseAnswer) =
            saveName(name, module, listOf(ReviewedAnswer(answer, null)), false)
        override suspend fun saveReference(module: String, answer: CourseAnswer): Boolean {
            val text = answer.answer ?: return false
            prepare()
            return store(
                routineDatabase(name),
            ).save(
                name,
                listOf(PersistedLearnedAnswer(module, answer.question, answer.options, text)),
                reviewed = false,
            ) ==
                PersistedWriteResult.Saved
        }
        override suspend fun saveReviewed(module: String, answers: List<ReviewedAnswer>) =
            saveName(name, module, answers, true)
        override suspend fun saveConfirmed(module: String, answers: List<ReviewedAnswer>) =
            saveName(name, module, answers, true, confirmed = true)
    }
    override suspend fun load() = loadName(com.amc.shared.answers.DEFAULT_ANSWER_BANK)
    override suspend fun save(module: String, answer: CourseAnswer) =
        forName(com.amc.shared.answers.DEFAULT_ANSWER_BANK).save(module, answer)
    override suspend fun saveReviewed(module: String, answers: List<ReviewedAnswer>) =
        forName(com.amc.shared.answers.DEFAULT_ANSWER_BANK).saveReviewed(module, answers)
    override suspend fun saveConfirmed(module: String, answers: List<ReviewedAnswer>) =
        forName(com.amc.shared.answers.DEFAULT_ANSWER_BANK).saveConfirmed(module, answers)
    override suspend fun names(routineBank: String): List<String> {
        prepare()
        val database = routineDatabase(QuestionAnswerBankNames.current(routineBank))
        return store(database).bankNames().filter { routineDatabase(it) == database }.sorted()
    }
    override suspend fun validate(name: String): String {
        val bank = QuestionAnswerBankNames.current(name)
        if (!databaseReady(bank)) return QA_DATABASES_NEEDED
        return if (loadName(bank) ==
            null
        ) {
            "$bank has no questions in the ${routineDatabase(bank)} database yet."
        } else {
            "$bank is ready."
        }
    }
    override suspend fun openFolder(): String? {
        prepare()
        databaseFolder.mkdirs()
        showFolder(databaseFolder)
        return null
    }

    @Synchronized private fun store(name: String) = stores.getOrPut(name) {
        SqliteQuestionAnswerStore(File(databaseFolder, name))
    }

    /** The routine file that holds [bank] (a plain name, the contract's table). */
    internal fun routineDatabase(bank: String) = when {
        bank.startsWith("olp-apk-") || bank == "oceantg-v1" -> "olp.db"
        bank == "ces-qa-v1" -> "seagull.db"
        else -> SMY_DATABASE
    }
    private suspend fun loadName(name: String): CourseAnswerBank? {
        prepare()
        val entries = store(routineDatabase(name)).entries(name) ?: return null
        if (entries.isEmpty()) return null
        return CourseAnswerBank.of(
            entries.groupBy { it.module }.mapValues { (_, questions) ->
                questions.map { entry -> CourseAnswer(entry.question, entry.options, entry.answers.singleOrNull()) }
            },
        )
    }
    private suspend fun saveName(
        name: String,
        module: String,
        answers: List<ReviewedAnswer>,
        reviewed: Boolean,
        confirmed: Boolean = false,
    ): AnswerBankSaveResult {
        prepare()
        val values = answers.mapNotNull { review ->
            review.answer.answer?.let {
                PersistedLearnedAnswer(
                    module,
                    review.answer.question,
                    review.answer.options,
                    it,
                    review.previousAnswer,
                    review.origin?.kind,
                    review.origin?.name?.take(200),
                )
            }
        }
        return when (store(routineDatabase(name)).save(name, values, reviewed, confirmed)) {
            PersistedWriteResult.Saved -> {
                if (confirmed) mutableReviewedSaves.tryEmit(Unit)
                loadName(name)?.let(AnswerBankSaveResult::Saved) ?: AnswerBankSaveResult.Unavailable
            }

            PersistedWriteResult.Conflict -> AnswerBankSaveResult.Conflict

            PersistedWriteResult.Invalid -> AnswerBankSaveResult.Invalid

            PersistedWriteResult.Unavailable -> AnswerBankSaveResult.Unavailable
        }
    }
    private suspend fun prepare() = migration.withLock {
        if (migrated) return@withLock
        migrateRenamedRoutineDatabases()
        migrated = true
    }
    private fun hasLegacyName(database: String) =
        LEGACY_NAMES[database].orEmpty().any { File(databaseFolder, it).isFile }

    /** Move local learned answers forward when the compact routine files are renamed. */
    private fun migrateRenamedRoutineDatabases() {
        LEGACY_NAMES.forEach { (newName, oldNames) ->
            val destination = File(databaseFolder, newName)
            val source =
                oldNames.asSequence().map { File(databaseFolder, it) }.firstOrNull(File::isFile) ?: return@forEach
            if (destination.exists()) return@forEach
            listOf("", "-wal", "-shm").forEach { suffix ->
                val oldPart = File(databaseFolder, source.name + suffix)
                if (oldPart.exists()) oldPart.renameTo(File(databaseFolder, newName + suffix))
            }
        }
    }

    internal companion object {
        const val SMY_DATABASE = "smy.db"
        val ROUTINE_DATABASES = listOf(SMY_DATABASE, "olp.db", "seagull.db")
        private val LEGACY_NAMES = mapOf(
            SMY_DATABASE to listOf("smy_qa.db", "sagarmeinyog_qa.db"),
            "olp.db" to listOf("olp_qa.db"),
            "seagull.db" to listOf("seagull_qa.db"),
        )
    }
}
