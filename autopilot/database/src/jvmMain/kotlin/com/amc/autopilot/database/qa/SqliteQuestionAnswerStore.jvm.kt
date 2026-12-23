package com.amc.autopilot.database.qa

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

data class StoredQuestionAnswer(
    val module: String,
    val question: String,
    val options: List<String>,
    val answers: List<String>,
    val source: String,
)

/**
 * An answer to save. [originKind] (`quiz`, `assessment`, `phone` or `browser`) and [originName] (the quiz or
 * assessment) say where it was learned, for AMC's reviewers; null when unknown.
 */
data class LearnedQuestionAnswer(
    val module: String,
    val question: String,
    val options: List<String>,
    val answer: String,
    val previousAnswer: String? = null,
    val originKind: String? = null,
    val originName: String? = null,
)
enum class QuestionAnswerWriteResult { Saved, Conflict, Invalid, Unavailable }

/** One accepted answer as it is keyed in a routine file (`qa_answers.answer_key`). */
data class KeyedAnswer(val text: String, val answerKey: String)

/**
 * One question received from a remote Q&A service, identified there by [entryId] and by this file's
 * own identity: [bankName], [module] and [questionKey] (`qa_questions.question_key`).
 * [authoritative] marks an admin's correction. It is kept for compatibility only: AMC is the source of truth for
 * every approved entry, so every entry's answers replace the local ones, flagged or not.
 */
data class RemoteQuestionAnswer(
    val entryId: String,
    val bankName: String,
    val module: String,
    val question: String,
    val questionKey: String,
    val options: List<String>,
    val answers: List<KeyedAnswer>,
    val revision: Long,
    val retired: Boolean = false,
    val authoritative: Boolean = false,
)

/**
 * An answer this file holds that AMC doesn't hold for its question (AMC has no approved entry, or approved other
 * answers). [kind] is `confirmed` (the user confirmed it), `learned` (seen right on a page) or `automatic` (any other
 * save, including answers left by an old bundled file).
 */
data class QuestionAnswerDifference(
    val bankName: String,
    val module: String,
    val question: String,
    val questionKey: String,
    val options: List<String>,
    val answer: String,
    val answerKey: String,
    val kind: String,
)

data class RemoteApplyResult(val added: Int = 0, val updated: Int = 0, val removed: Int = 0, val skipped: Int = 0)

/** A learned answer the user confirmed, with the stable id that makes uploading it idempotent. */
data class PendingQuestionAnswer(
    val clientId: String,
    val bankName: String,
    val module: String,
    val question: String,
    val questionKey: String,
    val options: List<String>,
    val answer: String,
    val answerKey: String,
    val learnedAt: Long?,
    val reviewedAt: Long?,
    val originKind: String? = null,
    val originName: String? = null,
)

/** The text normaliser used for question keys and answer keys in routine Q&A files. */
object QuestionAnswerText {
    fun normalize(value: String) = value.replace('\u00a0', ' ').replace(Regex("\\s+"), " ").trim().lowercase()

    /** Removes a display-order label such as "2. " without changing meaningful numbers like 2.1. */
    fun optionText(value: String) = value.replace('\u00a0', ' ').trim().replace(Regex("^\\d+[.)]\\s+"), "")
    fun normalizedOption(value: String) = normalize(optionText(value))

    /** A file's `question_key`: SHA-256 (lowercase hex) of the normalised question, U+001F, then the sorted normalised options joined by U+001E. */
    fun questionKey(question: String, options: List<String>): String = MessageDigest.getInstance("SHA-256").digest(
        (
            normalize(question) + "\u001f" +
                options.map(::normalizedOption).sorted().joinToString("\u001e")
            ).toByteArray(),
    )
        .joinToString("") { "%02x".format(it) }

    /** A file's `answer_key` for an answer saved by the app. */
    fun answerKey(answer: String): String = normalize(answer)
}

/**
 * Where a routine Q&A file came from (`metadata.qa_source`), and so whether course routines may use it.
 *
 * - [Missing]: no file. A new installation has none (owner decision, 29 November 2026: the app ships no Q&A file).
 * - [BundledLegacy]: a file an earlier version seeded from its bundled copy (`qa_source = 'bundled-legacy'`, written
 *   the first time this version opens a file that has no `qa_source`). Usable, downloaded or not.
 * - [AmcPartial]: created by the first download (`qa_source = 'cosmos'`) and still being filled; its sync cursor
 *   says where the download continues. Not usable yet.
 * - [AmcComplete]: a `amc` file whose download reached the last page (`cosmos_download_complete = '1'`,
 *   written in the same transaction as that page). Usable.
 */
enum class QuestionAnswerOrigin {
    Missing,
    BundledLegacy,
    AmcPartial,
    AmcComplete,
    ;

    /** True when course routines may read this file. */
    val usable: Boolean get() = this == BundledLegacy || this == AmcComplete
}

/**
 * One routine's Q&A (AMC entries and the user's learned answers) in one private SQLite file. The store never
 * creates the file on its own: only [createForDownload] does, for the first download from AMC. Until then every
 * read finds nothing and every write is [QuestionAnswerWriteResult.Unavailable].
 */
class SqliteQuestionAnswerStore(private val databaseFile: File) {
    private val mutex = Mutex()
    private val driver = BundledSQLiteDriver()

    @Volatile private var prepared = false

    /** Where this file came from; reads only, and never creates or upgrades it. */
    fun origin(): QuestionAnswerOrigin {
        if (!databaseFile.isFile) return QuestionAnswerOrigin.Missing
        return runCatching {
            open().use { db ->
                val hasMetadata = db.prepare("SELECT 1 FROM sqlite_master WHERE type='table' AND name='metadata'").use {
                    it.step()
                }
                if (!hasMetadata) return QuestionAnswerOrigin.BundledLegacy
                fun value(key: String) = db.prepare("SELECT value FROM metadata WHERE key=?").use { row ->
                    row.bindText(1, key)
                    if (row.step()) row.getText(0) else null
                }
                when (value(SOURCE_KEY)) {
                    SOURCE_AMC -> if (value(COMPLETE_KEY) ==
                        "1"
                    ) {
                        QuestionAnswerOrigin.AmcComplete
                    } else {
                        QuestionAnswerOrigin.AmcPartial
                    }

                    else -> QuestionAnswerOrigin.BundledLegacy
                }
            }
        }.getOrElse { QuestionAnswerOrigin.Missing }
    }

    /**
     * Creates this routine file, empty, in the current schema, for the first download from AMC: it is written next
     * to its final name and moved into place only once complete, so a half-written file is never used. An existing
     * file is left exactly as it is. True when the file exists afterwards.
     */
    suspend fun createForDownload(): Boolean = mutex.withLock {
        withContext(Dispatchers.IO) {
            if (databaseFile.isFile) return@withContext true
            runCatching {
                databaseFile.absoluteFile.parentFile.mkdirs()
                val draft = File(databaseFile.absoluteFile.parentFile, ".${databaseFile.name}.creating.tmp")
                draft.delete()
                driver.open(draft.absolutePath).use { db ->
                    QuestionAnswerSchema.create(db)
                    listOf(SOURCE_KEY to SOURCE_AMC, AMC_RULE_KEY to "1", REQUEUED_KEY to "1").forEach { (key, value) ->
                        db.prepare("INSERT OR REPLACE INTO metadata(key,value) VALUES (?,?)").use { row ->
                            row.bindText(1, key)
                            row.bindText(2, value)
                            row.step()
                        }
                    }
                }
                Files.move(draft.toPath(), databaseFile.toPath(), StandardCopyOption.ATOMIC_MOVE)
                true
            }.getOrElse { error ->
                if (error is kotlinx.coroutines.CancellationException) throw error
                databaseFile.isFile
            }
        }
    }

    suspend fun bankNames(): List<String> = read { db ->
        db.prepare("SELECT DISTINCT bank_name FROM qa_questions ORDER BY bank_name").use { row ->
            buildList { while (row.step()) add(row.getText(0)) }
        }
    }.orEmpty()

    suspend fun entries(bankName: String): List<StoredQuestionAnswer>? = read { db ->
        db.prepare("SELECT id,module,question_text FROM qa_questions WHERE bank_name=? ORDER BY id").use { rows ->
            rows.bindText(1, bankName)
            buildList {
                while (rows.step()) {
                    val id = rows.getLong(0)
                    val sources = db.prepare(
                        "SELECT DISTINCT source FROM qa_answers WHERE question_id=?",
                    ).use { check ->
                        check.bindLong(1, id)
                        buildSet { while (check.step()) add(check.getText(0)) }
                    }
                    val source = when {
                        "learned" in sources -> "learned"
                        "compass" in sources -> "compass"
                        else -> "source"
                    }
                    add(
                        StoredQuestionAnswer(
                            rows.getText(1),
                            rows.getText(2),
                            optionsFor(db, id),
                            answersFor(db, id),
                            source,
                        ),
                    )
                }
            }
        }
    }

    /**
     * Saves learned answers. [confirmed] marks answers the user confirmed themselves ("Save and
     * continue", or a review after an attempt): only those are ever uploaded for sharing.
     */
    suspend fun save(
        bankName: String,
        values: List<LearnedQuestionAnswer>,
        reviewed: Boolean,
        confirmed: Boolean = false,
    ): QuestionAnswerWriteResult {
        if (values.isEmpty() || values.any { !valid(it) }) return QuestionAnswerWriteResult.Invalid
        if (!prepare()) return QuestionAnswerWriteResult.Unavailable
        return mutex.withLock {
            withContext(Dispatchers.IO) {
                runCatching {
                    open().use { db ->
                        db.prepare("BEGIN IMMEDIATE").use { it.step() }
                        try {
                            values.forEach { saveOne(db, bankName, it, reviewed, confirmed) }
                            db.prepare("COMMIT").use { it.step() }
                        } catch (
                            error: WriteConflict,
                        ) {
                            db.prepare("ROLLBACK").use { it.step() }
                            return@withContext QuestionAnswerWriteResult.Conflict
                        } catch (
                            error: Throwable,
                        ) {
                            db.prepare("ROLLBACK").use { it.step() }
                            throw error
                        }
                    }
                    QuestionAnswerWriteResult.Saved
                }.getOrElse { error ->
                    if (error is kotlinx.coroutines.CancellationException) throw error
                    QuestionAnswerWriteResult.Unavailable
                }
            }
        }
    }

    private fun saveOne(
        db: SQLiteConnection,
        bank: String,
        value: LearnedQuestionAnswer,
        reviewed: Boolean,
        confirmed: Boolean,
    ) {
        val key = questionKey(value.question, value.options)
        val id = db.prepare(
            "SELECT id FROM qa_questions WHERE bank_name=? AND module=? AND question_key=?",
        ).use { row ->
            row.bindText(1, bank)
            row.bindText(2, value.module)
            row.bindText(3, key)
            if (row.step()) {
                row.getLong(0)
            } else {
                db.prepare(
                    "INSERT INTO qa_questions(bank_name,module,question_text,question_key) VALUES (?,?,?,?)",
                ).use { insert ->
                    insert.bindText(1, bank)
                    insert.bindText(2, value.module)
                    insert.bindText(3, value.question)
                    insert.bindText(4, key)
                    insert.step()
                }
                val inserted = db.prepare("SELECT last_insert_rowid()").use { rowId ->
                    rowId.step()
                    rowId.getLong(0)
                }
                value.options.forEachIndexed { index, option ->
                    db.prepare(
                        "INSERT INTO qa_options(question_id,position,option_text) VALUES (?,?,?)",
                    ).use { optionRow ->
                        optionRow.bindLong(1, inserted)
                        optionRow.bindLong(2, (index + 1).toLong())
                        optionRow.bindText(3, option)
                        optionRow.step()
                    }
                }
                inserted
            }
        }
        val answerKey = normalize(value.answer)
        val existing = answersFor(db, id).map(::normalize).toSet()
        val previous = value.previousAnswer?.let(::normalize)
        // An AMC entry stands: saving the same answer changes nothing, and an automatic save
        // (a legacy import, quiz feedback, a reference) never replaces it. Only the user's own
        // confirmation can: that answer is used on this computer and queued for upload like any other
        // confirmed answer, so the admin sees the disagreement (AMC answers `conflict`).
        val corrected = isAmcOwned(db, bank, value.module, key) && existing.isNotEmpty()
        if (corrected && (existing == setOf(answerKey) || !confirmed)) return
        if (reviewed &&
            (
                (previous != null && existing != setOf(previous)) ||
                    (previous == null && existing.isNotEmpty() && existing != setOf(answerKey))
                )
        ) {
            throw WriteConflict()
        }
        if (!reviewed && existing.isNotEmpty() && existing != setOf(answerKey)) throw WriteConflict()
        // The same answer saved again keeps its upload identity, so it is never submitted twice.
        val kept = db.prepare(
            "SELECT client_id,submitted_at,submit_status,confirmed_at,origin_kind,origin_name FROM qa_answers WHERE question_id=? AND source='learned' AND answer_key=?",
        ).use { row ->
            row.bindLong(1, id)
            row.bindText(2, answerKey)
            if (row.step()) {
                listOf<Any?>(
                    row.textOrNull(0),
                    row.longOrNull(1),
                    row.textOrNull(2),
                    row.longOrNull(3),
                    row.textOrNull(4),
                    row.textOrNull(5),
                )
            } else {
                null
            }
        }
        // Where it was learned: this save's, else the one the same answer was first learned from.
        val origin = if (value.originKind !=
            null
        ) {
            value.originKind to value.originName
        } else {
            (kept?.get(4) as String?) to (kept?.get(5) as String?)
        }
        db.prepare("DELETE FROM qa_answers WHERE question_id=?").use { row ->
            row.bindLong(1, id)
            row.step()
        }
        db.prepare(
            "INSERT INTO qa_answers(question_id,answer_text,answer_key,source,learned_at,reviewed_at,client_id,submitted_at,submit_status,confirmed_at,origin_kind,origin_name) VALUES (?,?,?,'learned',?,?,?,?,?,?,?,?)",
        ).use { row ->
            val now = System.currentTimeMillis()
            row.bindLong(1, id)
            row.bindText(2, value.answer)
            row.bindText(3, answerKey)
            row.bindLong(4, now)
            if (reviewed) row.bindLong(5, now) else row.bindNull(5)
            row.bindTextOrNull(6, kept?.get(0) as String?)
            row.bindLongOrNull(7, kept?.get(1) as Long?)
            row.bindTextOrNull(8, kept?.get(2) as String?)
            // Confirmation is kept when the same answer is saved again by an automatic path.
            row.bindLongOrNull(9, if (confirmed && reviewed) now else kept?.get(3) as Long?)
            row.bindTextOrNull(10, origin.first)
            row.bindTextOrNull(11, origin.second)
            row.step()
        }
    }

    private fun optionsFor(db: SQLiteConnection, id: Long): List<String> =
        db.prepare("SELECT option_text FROM qa_options WHERE question_id=? ORDER BY position").use { row ->
            row.bindLong(1, id)
            buildList { while (row.step()) add(row.getText(0)) }
        }
    private fun answersFor(db: SQLiteConnection, id: Long): List<String> =
        db.prepare("SELECT answer_text FROM qa_answers WHERE question_id=? ORDER BY answer_key").use { row ->
            row.bindLong(1, id)
            buildList { while (row.step()) add(row.getText(0)) }
        }
    private suspend fun <T> read(block: (SQLiteConnection) -> T): T? =
        withContext(Dispatchers.IO) { if (!prepare()) null else runCatching { open().use(block) }.getOrNull() }

    /**
     * Brings an existing file up to date once per store: the in-place schema upgrade (with a backup copy), the
     * one-off repairs below, and `qa_source = 'bundled-legacy'` on a file an earlier version seeded from its bundle.
     * False when there is no file: nothing is created here.
     */
    private suspend fun prepare(): Boolean = mutex.withLock {
        if (!databaseFile.isFile) {
            prepared = false
            return@withLock false
        }
        if (prepared) return@withLock true
        runCatching {
            withContext(Dispatchers.IO) {
                open().use { installed ->
                    QuestionAnswerSchema.upgrade(installed, databaseFile, backup = true)
                    installed.prepare(
                        "CREATE TABLE IF NOT EXISTS metadata (key TEXT PRIMARY KEY, value TEXT NOT NULL)",
                    ).use {
                        it.step()
                    }
                    markLegacyOrigin(installed)
                    requeueSuperseded(installed)
                    restartSyncForAmcRule(installed)
                }
            }
            prepared = true
            true
        }.getOrElse { error ->
            if (error is kotlinx.coroutines.CancellationException) throw error
            false
        }
    }

    /** A file without `qa_source` predates this version, so it was seeded from the bundle an earlier version shipped. */
    private fun markLegacyOrigin(db: SQLiteConnection) {
        db.prepare("INSERT OR IGNORE INTO metadata(key,value) VALUES ('$SOURCE_KEY','$SOURCE_LEGACY')").use {
            it.step()
        }
    }

    /**
     * Earlier versions kept a confirmed answer that disagreed with an admin's correction on this computer
     * only (`submit_status = 'superseded'`). Such answers are now submitted, so those rows go back into the
     * upload queue, once per file: a metadata flag records that it was done.
     */
    private fun requeueSuperseded(db: SQLiteConnection) {
        val done = db.prepare("SELECT 1 FROM metadata WHERE key='$REQUEUED_KEY'").use { it.step() }
        if (done) return
        db.prepare("BEGIN IMMEDIATE").use { it.step() }
        try {
            db.prepare(
                "UPDATE qa_answers SET submit_status=NULL,submitted_at=NULL WHERE source='learned' AND submit_status=?",
            ).use { row ->
                row.bindText(1, SUPERSEDED)
                row.step()
            }
            db.prepare("INSERT OR REPLACE INTO metadata(key,value) VALUES ('$REQUEUED_KEY','1')").use { it.step() }
            db.prepare("COMMIT").use { it.step() }
        } catch (error: Throwable) {
            runCatching { db.prepare("ROLLBACK").use { it.step() } }
            throw error
        }
    }

    /**
     * Until 1.6.1 only `authoritative` entries replaced local answers, so a file synced by those versions holds
     * entries whose bundled or learned answer won. AMC is now the source of truth for every approved entry: the
     * sync cursors are cleared once per file (a metadata flag records it), so the next sync downloads every entry
     * again and applies it under the current rule. No answer is removed here.
     */
    private fun restartSyncForAmcRule(db: SQLiteConnection) {
        db.prepare("CREATE TABLE IF NOT EXISTS metadata (key TEXT PRIMARY KEY, value TEXT NOT NULL)").use { it.step() }
        val done = db.prepare("SELECT 1 FROM metadata WHERE key='$AMC_RULE_KEY'").use { it.step() }
        if (done) return
        db.prepare("BEGIN IMMEDIATE").use { it.step() }
        try {
            db.prepare("DELETE FROM sync_state").use { it.step() }
            db.prepare("INSERT OR REPLACE INTO metadata(key,value) VALUES ('$AMC_RULE_KEY','1')").use { it.step() }
            db.prepare("COMMIT").use { it.step() }
        } catch (error: Throwable) {
            runCatching { db.prepare("ROLLBACK").use { it.step() } }
            throw error
        }
    }

    /** A value from this file's `sync_state` table, or null when unset or unavailable. */
    suspend fun syncValue(key: String): String? = read { db ->
        db.prepare("SELECT value FROM sync_state WHERE key=?").use { row ->
            row.bindText(1, key)
            if (row.step()) row.getText(0) else null
        }
    }

    suspend fun setSyncValue(key: String, value: String): Boolean = write { db -> putSyncValue(db, key, value) } != null

    /**
     * Applies remote entries (each under its own bank name) and stores [revisionKey] = [revision] in the same transaction,
     * so the saved cursor never runs ahead of the saved data.
     *
     * AMC is the source of truth for every approved entry (owner decision, 28 November 2026), whether or not it is
     * flagged `authoritative`:
     *
     * - A new question is added with `source = 'compass'` answers.
     * - An entry's answers replace every local answer of its question (bundled, learned and earlier remote rows), and
     *   the question is recorded in `qa_authoritative`, so no automatic save brings the local answer
     *   back. Questions AMC has no entry for keep their local answers.
     *   One exception: once the user has confirmed a different answer after the entry was applied, the same
     *   revision arriving again (or an older one) leaves the user's answer in use (it is queued for upload); only a
     *   newer revision (the admin acted again) replaces it.
     * - A retired entry removes only the answers (and questions) that came from the remote service; the question
     *   then stays empty rather than getting its old bundled answer back.
     */
    suspend fun applyRemote(
        entries: List<RemoteQuestionAnswer>,
        revisionKey: String,
        revision: Long,
        complete: Boolean = false,
    ): RemoteApplyResult? = write { db ->
        var result = RemoteApplyResult()
        entries.forEach { entry -> result = applyOne(db, entry, result) }
        putSyncValue(db, revisionKey, revision.toString())
        // The first download's last page: from now on course routines may use this file ([QuestionAnswerOrigin]).
        if (complete) {
            db.prepare("INSERT OR REPLACE INTO metadata(key,value) VALUES ('$COMPLETE_KEY','1')").use {
                it.step()
            }
        }
        result
    }

    /**
     * Confirmed learned answers not yet uploaded, oldest first. Each gets its permanent client id
     * the first time it's listed.
     */
    suspend fun pendingUploads(limit: Int): List<PendingQuestionAnswer>? = write { db ->
        val rows = db.prepare(
            "SELECT a.question_id,a.answer_key,a.client_id,q.module,q.question_text,a.answer_text,a.learned_at," +
                "a.reviewed_at,q.bank_name,q.question_key,a.origin_kind,a.origin_name FROM qa_answers a " +
                "JOIN qa_questions q ON q.id=a.question_id WHERE $PENDING ORDER BY a.reviewed_at,a.question_id LIMIT ?",
        ).use { row ->
            row.bindLong(1, limit.toLong())
            buildList {
                while (row.step()) {
                    add(
                        listOf(
                            row.getLong(
                                0,
                            ),
                            row.getText(
                                1,
                            ),
                            row.textOrNull(
                                2,
                            ),
                            row.getText(
                                3,
                            ),
                            row.getText(
                                4,
                            ),
                            row.getText(
                                5,
                            ),
                            row.longOrNull(
                                6,
                            ),
                            row.longOrNull(7), row.getText(8), row.getText(9), row.textOrNull(10), row.textOrNull(11),
                        ),
                    )
                }
            }
        }
        rows.map { values ->
            val questionId = values[0] as Long
            val clientId = values[2] as String? ?: java.util.UUID.randomUUID().toString().also { id ->
                db.prepare("UPDATE qa_answers SET client_id=? WHERE question_id=? AND answer_key=?").use { update ->
                    update.bindText(1, id)
                    update.bindLong(2, questionId)
                    update.bindText(3, values[1] as String)
                    update.step()
                }
            }
            PendingQuestionAnswer(
                clientId, values[8] as String, values[3] as String, values[4] as String, values[9] as String,
                optionsFor(
                    db,
                    questionId,
                ),
                values[5] as String, values[1] as String, values[6] as Long?,
                values[7] as Long?, values[10] as String?, values[11] as String?,
            )
        }
    }

    /**
     * Every answer that differs from AMC, for this account's copy (06_QA_COPIES_AND_REVIEW_API.md), confirmed ones
     * first, at most [limit]. AMC's own rows (`source = 'compass'`) are never differences.
     */
    suspend fun differences(limit: Int): List<QuestionAnswerDifference>? = read { db ->
        val rows = db.prepare(
            "SELECT q.id,q.bank_name,q.module,q.question_text,q.question_key,a.answer_text,a.answer_key," +
                "CASE WHEN a.confirmed_at IS NOT NULL THEN 'confirmed' WHEN a.source='learned' THEN 'learned' ELSE " +
                "'automatic' END " +
                "FROM qa_answers a JOIN qa_questions q ON q.id=a.question_id " +
                "WHERE a.source<>'compass' AND NOT EXISTS (SELECT 1 FROM qa_answers c WHERE " +
                "c.question_id=a.question_id " +
                "AND c.source='compass' AND c.answer_key=a.answer_key) " +
                "ORDER BY CASE WHEN a.confirmed_at IS NOT NULL THEN 0 WHEN a.source='learned' THEN 1 ELSE 2 END,q.id,a.answer_key LIMIT ?",
        ).use { row ->
            row.bindLong(1, limit.toLong())
            buildList {
                while (row.step()) {
                    add(
                        listOf(
                            row.getLong(0),
                            row.getText(1),
                            row.getText(2),
                            row.getText(3),
                            row.getText(4),
                            row.getText(5),
                            row.getText(6),
                            row.getText(7),
                        ),
                    )
                }
            }
        }
        rows.map { values ->
            QuestionAnswerDifference(
                values[1] as String,
                values[2] as String,
                values[3] as String,
                values[4] as String,
                optionsFor(db, values[0] as Long),
                values[5] as String,
                values[6] as String,
                values[7] as String,
            )
        }
    }

    suspend fun pendingUploadCount(): Int? = read { db ->
        db.prepare("SELECT count(*) FROM qa_answers a WHERE $PENDING").use { row ->
            row.step()
            row.getLong(0).toInt()
        }
    }

    /** Records each uploaded answer's outcome ([statuses] maps client id to status). */
    suspend fun markUploads(statuses: Map<String, String>, at: Long): Boolean = write { db ->
        statuses.forEach { (clientId, status) ->
            db.prepare("UPDATE qa_answers SET submitted_at=?,submit_status=? WHERE client_id=?").use { row ->
                row.bindLong(1, at)
                row.bindText(2, status)
                row.bindText(3, clientId)
                row.step()
            }
        }
    } != null

    private fun applyOne(
        db: SQLiteConnection,
        entry: RemoteQuestionAnswer,
        result: RemoteApplyResult,
    ): RemoteApplyResult {
        val linked = db.prepare(
            "SELECT id,bank_name,module,question_key FROM qa_questions WHERE compass_entry_id=?",
        ).use { row ->
            row.bindText(1, entry.entryId)
            buildList {
                while (row.step()) {
                    add(row.getLong(0) to listOf(row.getText(1), row.getText(2), row.getText(3)))
                }
            }
        }
        val validOptions = entry.options.size in 2..20 && entry.options.all { optionText(it).isNotBlank() }
        // The keys are this file's own; one that doesn't match the question and options it arrived with
        // would never be found by an exact lookup, so such an entry is not stored.
        val usable =
            validOptions && entry.module.isNotBlank() && entry.question.isNotBlank() && entry.bankName.isNotBlank() &&
                entry.questionKey == questionKey(entry.question, entry.options) &&
                entry.answers.isNotEmpty() &&
                entry.answers.all { answer ->
                    answer.answerKey.isNotBlank() &&
                        entry.options.any { normalize(optionText(it)) == normalize(optionText(answer.text)) }
                }
        val identity = listOf(entry.bankName, entry.module, entry.questionKey)
        var removed = 0
        // Retired, unusable, or moved to another identity: withdraw what this entry added before.
        linked.filter { (_, linkedIdentity) ->
            entry.retired || !usable || linkedIdentity != identity
        }.forEach { (id, _) -> if (unlinkRemote(db, id)) removed++ }
        if (entry.retired) return result.copy(removed = result.removed + removed)
        if (!usable) return result.copy(removed = result.removed + removed, skipped = result.skipped + 1)
        val existing = db.prepare(
            "SELECT id FROM qa_questions WHERE bank_name=? AND module=? AND question_key=?",
        ).use { row ->
            row.bindText(1, entry.bankName)
            row.bindText(2, entry.module)
            row.bindText(3, entry.questionKey)
            if (row.step()) row.getLong(0) else null
        }
        if (existing == null) {
            db.prepare(
                "INSERT INTO qa_questions(bank_name,module,question_text,question_key,compass_entry_id,compass_revision,compass_created) VALUES (?,?,?,?,?,?,1)",
            ).use { row ->
                row.bindText(1, entry.bankName)
                row.bindText(2, entry.module)
                row.bindText(3, entry.question)
                row.bindText(4, entry.questionKey)
                row.bindText(5, entry.entryId)
                row.bindLong(6, entry.revision)
                row.step()
            }
            val id = db.prepare("SELECT last_insert_rowid()").use { row ->
                row.step()
                row.getLong(0)
            }
            entry.options.forEachIndexed { index, option ->
                db.prepare("INSERT INTO qa_options(question_id,position,option_text) VALUES (?,?,?)").use { row ->
                    row.bindLong(1, id)
                    row.bindLong(2, (index + 1).toLong())
                    row.bindText(3, option)
                    row.step()
                }
            }
            insertRemoteAnswers(db, id, entry)
            recordAmcOwned(db, entry)
            return result.copy(added = result.added + 1, removed = result.removed + removed)
        }
        db.prepare("UPDATE qa_questions SET compass_entry_id=?,compass_revision=? WHERE id=?").use { row ->
            row.bindText(1, entry.entryId)
            row.bindLong(2, entry.revision)
            row.bindLong(3, existing)
            row.step()
        }
        // AMC is the source of truth (owner request, 4 December 2026): its answer replaces the local one. Only an answer
        // the user confirmed after this entry and not yet uploaded stays, until it has reached AMC's review.
        val applied = amcRevision(db, entry.bankName, entry.module, entry.questionKey)
        if (applied != null && entry.revision <= applied && hasUnsentConfirmed(db, existing)) {
            return result.copy(skipped = result.skipped + 1, removed = result.removed + removed)
        }
        // Bundled, learned and earlier remote answers all give way; a learned answer removed here is never uploaded.
        db.prepare("DELETE FROM qa_answers WHERE question_id=?").use { row ->
            row.bindLong(1, existing)
            row.step()
        }
        insertRemoteAnswers(db, existing, entry)
        recordAmcOwned(db, entry)
        return result.copy(updated = result.updated + 1, removed = result.removed + removed)
    }

    private fun insertRemoteAnswers(db: SQLiteConnection, questionId: Long, entry: RemoteQuestionAnswer) {
        entry.answers.distinctBy { it.answerKey }.forEach { answer ->
            db.prepare(
                "INSERT OR IGNORE INTO qa_answers(question_id,answer_text,answer_key,source,compass_revision) VALUES (?,?,?,'compass',?)",
            ).use { row ->
                row.bindLong(1, questionId)
                row.bindText(2, answer.text)
                row.bindText(3, answer.answerKey)
                row.bindLong(4, entry.revision)
                row.step()
            }
        }
    }

    /** Removes remote answers from one question, and the question itself when the remote service added it and nothing else remains. */
    private fun unlinkRemote(db: SQLiteConnection, id: Long): Boolean {
        db.prepare("DELETE FROM qa_answers WHERE question_id=? AND source='compass'").use { row ->
            row.bindLong(1, id)
            row.step()
        }
        val created = db.prepare("SELECT compass_created FROM qa_questions WHERE id=?").use { row ->
            row.bindLong(1, id)
            row.step() &&
                row.getLong(0) == 1L
        }
        val remaining = db.prepare("SELECT 1 FROM qa_answers WHERE question_id=? LIMIT 1").use { row ->
            row.bindLong(1, id)
            row.step()
        }
        if (created && !remaining) {
            db.prepare("DELETE FROM qa_options WHERE question_id=?").use { row ->
                row.bindLong(1, id)
                row.step()
            }
            db.prepare("DELETE FROM qa_questions WHERE id=?").use { row ->
                row.bindLong(1, id)
                row.step()
            }
        } else {
            db.prepare("UPDATE qa_questions SET compass_entry_id=NULL,compass_revision=NULL WHERE id=?").use { row ->
                row.bindLong(1, id)
                row.step()
            }
        }
        return true
    }

    /** Questions an applied AMC entry owns (`qa_authoritative`, the table's shipped name). */
    private fun isAmcOwned(db: SQLiteConnection, bankName: String, module: String, questionKey: String): Boolean =
        db.prepare("SELECT 1 FROM qa_authoritative WHERE bank_name=? AND module=? AND question_key=?").use { row ->
            row.bindText(1, bankName)
            row.bindText(2, module)
            row.bindText(3, questionKey)
            row.step()
        }

    private fun amcRevision(db: SQLiteConnection, bankName: String, module: String, questionKey: String): Long? =
        db.prepare(
            "SELECT revision FROM qa_authoritative WHERE bank_name=? AND module=? AND question_key=?",
        ).use { row ->
            row.bindText(1, bankName)
            row.bindText(2, module)
            row.bindText(3, questionKey)
            if (row.step()) row.longOrNull(0) else null
        }

    private fun hasUnsentConfirmed(db: SQLiteConnection, questionId: Long): Boolean = db.prepare(
        "SELECT 1 FROM qa_answers WHERE question_id=? AND source='learned' AND confirmed_at IS NOT NULL AND submit_status IS NULL LIMIT 1",
    ).use { row ->
        row.bindLong(1, questionId)
        row.step()
    }

    private fun recordAmcOwned(db: SQLiteConnection, entry: RemoteQuestionAnswer) {
        db.prepare(
            "INSERT OR REPLACE INTO qa_authoritative(bank_name,module,question_key,entry_id,revision) VALUES (?,?,?,?,?)",
        ).use { row ->
            row.bindText(1, entry.bankName)
            row.bindText(2, entry.module)
            row.bindText(3, entry.questionKey)
            row.bindText(4, entry.entryId)
            row.bindLong(5, entry.revision)
            row.step()
        }
    }

    private fun putSyncValue(db: SQLiteConnection, key: String, value: String) {
        db.prepare("INSERT OR REPLACE INTO sync_state(key,value) VALUES (?,?)").use { row ->
            row.bindText(1, key)
            row.bindText(2, value)
            row.step()
        }
    }

    /** One write transaction, serialised with every other write to this file; null when unavailable. */
    private suspend fun <T> write(block: (SQLiteConnection) -> T): T? {
        if (!prepare()) return null
        return mutex.withLock {
            withContext(Dispatchers.IO) {
                runCatching {
                    open().use { db ->
                        db.prepare("BEGIN IMMEDIATE").use { it.step() }
                        try {
                            block(db).also { db.prepare("COMMIT").use { it.step() } }
                        } catch (
                            error: Throwable,
                        ) {
                            runCatching { db.prepare("ROLLBACK").use { it.step() } }
                            throw error
                        }
                    }
                }.getOrElse { error ->
                    if (error is kotlinx.coroutines.CancellationException) throw error
                    null
                }
            }
        }
    }

    /** Waits briefly for another writer (a routine or a sync) instead of failing at once. */
    private fun open(): SQLiteConnection = driver.open(databaseFile.absolutePath).also { db ->
        db.prepare("PRAGMA busy_timeout = 5000").use { it.step() }
    }

    private fun androidx.sqlite.SQLiteStatement.textOrNull(index: Int) = if (isNull(index)) null else getText(index)
    private fun androidx.sqlite.SQLiteStatement.longOrNull(index: Int) = if (isNull(index)) null else getLong(index)
    private fun androidx.sqlite.SQLiteStatement.bindTextOrNull(index: Int, value: String?) = if (value ==
        null
    ) {
        bindNull(index)
    } else {
        bindText(index, value)
    }
    private fun androidx.sqlite.SQLiteStatement.bindLongOrNull(index: Int, value: Long?) = if (value ==
        null
    ) {
        bindNull(index)
    } else {
        bindLong(index, value)
    }

    private fun valid(value: LearnedQuestionAnswer) =
        value.module.isNotBlank() && value.question.isNotBlank() && value.options.size in 2..20 &&
            value.options.all { it.isNotBlank() } &&
            value.options.map(::normalize).toSet().size == value.options.size &&
            normalize(value.answer) in value.options.map(::normalize)
    private fun questionKey(question: String, options: List<String>) = QuestionAnswerText.questionKey(question, options)
    private fun optionText(value: String) = QuestionAnswerText.optionText(value)
    private fun normalize(value: String) = QuestionAnswerText.normalize(value)
    private class WriteConflict : RuntimeException()

    private companion object {
        /**
         * `submit_status` earlier versions gave a confirmed answer that disagreed with an admin's correction, so it
         * was never uploaded. No longer written; [requeueSuperseded] puts such rows back in the upload queue.
         */
        const val SUPERSEDED = "superseded"
        const val REQUEUED_KEY = "superseded_requeued"

        /** Set once the sync cursors were cleared for the rule that every AMC entry replaces local answers. */
        const val AMC_RULE_KEY = "cosmos_owns_entries"

        /** `metadata` keys and values that say where a file came from ([QuestionAnswerOrigin]). */
        const val SOURCE_KEY = "qa_source"
        const val SOURCE_AMC = "cosmos"
        const val SOURCE_LEGACY = "bundled-legacy"
        const val COMPLETE_KEY = "cosmos_download_complete"

        /** Learned answers the user confirmed ("Save and continue" or a post-attempt review), not yet uploaded. */
        const val PENDING = "a.source='learned' AND a.reviewed_at IS NOT NULL AND a.confirmed_at IS NOT NULL AND " +
            "a.submit_status IS NULL"
    }
}
