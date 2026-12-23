package com.amc.autopilot.database.qa

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import kotlinx.coroutines.runBlocking
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Schema version 5: bank names that were old JSON or database file names become plain names, in place. */
class QuestionAnswerBankRenameTest {
    private val root = createTempDirectory("autopilot-qa-rename-").toFile()
    private val driver = BundledSQLiteDriver()

    @AfterTest fun cleanUp() {
        root.deleteRecursively()
    }

    @Test fun the_contract_table_and_rule_give_plain_names() {
        mapOf(
            "sagarmeinyog-ver-1.0.json" to "sagarmeinyog-v1",
            "oceantg-ver-1.0.json" to "oceantg-v1",
            "olp-apk-01-ver-1.0.json" to "olp-apk-01-v1",
            "olp-apk-06-ver-1.0.json" to "olp-apk-06-v1",
            "olp-apk-multi-answer-reference-ver-1.0.json" to "olp-apk-multi-answer-reference-v1",
            "ces_qa.db" to "ces-qa-v1",
            "dgs-elearning-ver-1.0.json" to "dgs-elearning-v1",
            "sagarmeinyog.json" to "sagarmeinyog-v1",
            // The rule, for any other old name.
            "fleet_answers-ver-2.3.json" to "fleet-answers-v2",
            // A plain name stays as it is.
            "sagarmeinyog-v1" to "sagarmeinyog-v1",
            "olp-apk-02-v1" to "olp-apk-02-v1",
        ).forEach { (old, new) ->
            assertEquals(new, QuestionAnswerBankNames.current(old), old)
            assertTrue(QuestionAnswerBankNames.isPlain(new), new)
            assertEquals(new, QuestionAnswerBankNames.current(new), "idempotent for $new")
        }
        listOf("sagarmeinyog-ver-1.0.json", "bank.json", "Fleet 2026", "a/b-v1", "").forEach {
            assertTrue(!QuestionAnswerBankNames.isPlain(it), it)
        }
    }

    @Test fun a_version_4_file_renames_every_table_keeps_answers_and_learned_state_and_keeps_a_backup() = runBlocking {
        val installed = version4File("smy.db")
        val store = SqliteQuestionAnswerStore(installed)

        // Everything reads under the new names.
        val entries = store.entries("sagarmeinyog-v1")!!.associateBy { it.question }
        assertEquals(listOf("B"), entries.getValue("Bundled?").answers)
        assertEquals(listOf("Up"), entries.getValue("Mine?").answers)
        assertEquals(listOf("Red"), entries.getValue("Remote?").answers)
        // The twin already under the new name merged into one question; the user's confirmed answer won.
        assertEquals(listOf("Two"), entries.getValue("Twin?").answers)
        assertEquals(listOf("Yes"), store.entries("ces-qa-v1")!!.single().answers)
        assertEquals(emptyList(), store.entries("sagarmeinyog-ver-1.0.json"))

        driver.open(installed.absolutePath).use { db ->
            assertEquals(QuestionAnswerSchema.VERSION, QuestionAnswerSchema.version(db))
            assertEquals(6, QuestionAnswerSchema.VERSION)
            assertEquals(setOf("sagarmeinyog-v1", "ces-qa-v1"), db.texts("SELECT DISTINCT bank_name FROM qa_questions"))
            assertEquals(setOf("sagarmeinyog-v1"), db.texts("SELECT DISTINCT bank_name FROM qa_authoritative"))
            assertEquals(1L, db.long("SELECT count(*) FROM qa_questions WHERE question_text='Twin?'"))
            // Learned, confirmed and upload state stay with the answer.
            assertEquals(
                1L,
                db.long(
                    "SELECT count(*) FROM qa_answers WHERE answer_text='Up' AND source='learned' AND client_id='c-1' AND learned_at=100 AND reviewed_at=200 AND confirmed_at=200 AND submit_status='accepted'",
                ),
            )
            assertEquals(
                1L,
                db.long(
                    "SELECT count(*) FROM qa_answers WHERE answer_text='Two' AND client_id='c-2' AND confirmed_at=300",
                ),
            )
            // The AMC link and its record, and the sync cursor, are unchanged.
            assertEquals(
                1L,
                db.long(
                    "SELECT count(*) FROM qa_questions WHERE question_text='Remote?' AND compass_entry_id='e1' AND compass_revision=7",
                ),
            )
            assertEquals(7L, db.long("SELECT revision FROM qa_authoritative WHERE entry_id='e1'"))
            assertEquals(
                0L,
                db.long("SELECT count(*) FROM qa_answers WHERE question_id NOT IN (SELECT id FROM qa_questions)"),
            )
            assertEquals(
                0L,
                db.long("SELECT count(*) FROM qa_options WHERE question_id NOT IN (SELECT id FROM qa_questions)"),
            )
        }
        assertEquals("7", store.syncValue("amc_revision"))
        // Uploads carry the new name.
        assertEquals(listOf("sagarmeinyog-v1"), store.pendingUploads(10)!!.map { it.bankName }.distinct())

        val backup = File(root, "smy.db.before-v${QuestionAnswerSchema.VERSION}.bak")
        assertTrue(backup.isFile)
        driver.open(backup.absolutePath).use { db ->
            assertEquals(4, QuestionAnswerSchema.version(db))
            assertEquals(5L, db.long("SELECT count(*) FROM qa_questions WHERE bank_name='sagarmeinyog-ver-1.0.json'"))
        }
    }

    @Test fun renaming_is_idempotent_and_writes_one_backup() = runBlocking {
        val installed = version4File("olp.db")
        SqliteQuestionAnswerStore(installed).entries("sagarmeinyog-v1")
        val first = snapshot(installed)
        // A restart, and an explicit second upgrade, change nothing.
        SqliteQuestionAnswerStore(installed).entries("sagarmeinyog-v1")
        driver.open(installed.absolutePath).use { db -> QuestionAnswerSchema.upgrade(db, installed, backup = true) }
        assertEquals(first, snapshot(installed))
        assertEquals(
            listOf("olp.db.before-v${QuestionAnswerSchema.VERSION}.bak"),
            root.listFiles()!!.map {
                it.name
            }.filter { it.endsWith(".bak") },
        )
    }

    /** A file as version 4 left it, holding old file-name banks; one question also exists under its new name. */
    private fun version4File(name: String): File = File(root, name).also { file ->
        driver.open(file.absolutePath).use { db ->
            createCurrentSchema(db, file)
            db.sql("PRAGMA user_version = 4")
            val old = "sagarmeinyog-ver-1.0.json"
            question(db, 1, old, "Bundled?", listOf("A", "B"))
            db.sql("INSERT INTO qa_answers(question_id,answer_text,answer_key,source) VALUES(1,'B','b','source')")
            question(db, 2, old, "Mine?", listOf("Up", "Down"))
            db.sql(
                "INSERT INTO qa_answers(question_id,answer_text,answer_key,source,learned_at,reviewed_at,client_id,submitted_at,submit_status,confirmed_at) VALUES(2,'Up','up','learned',100,200,'c-1',250,'accepted',200)",
            )
            question(db, 3, old, "Remote?", listOf("Red", "Blue"))
            db.sql("UPDATE qa_questions SET compass_entry_id='e1',compass_revision=7 WHERE id=3")
            db.sql(
                "INSERT INTO qa_answers(question_id,answer_text,answer_key,source,compass_revision) VALUES(3,'Red','red','compass',7)",
            )
            db.sql(
                "INSERT INTO qa_authoritative VALUES('$old','Module','${QuestionAnswerText.questionKey(
                    "Remote?",
                    listOf("Red", "Blue"),
                )}','e1',7)",
            )
            // The twin: the user's confirmed answer on the old name, a bundled one on the new name.
            question(db, 4, old, "Twin?", listOf("One", "Two"))
            db.sql(
                "INSERT INTO qa_answers(question_id,answer_text,answer_key,source,learned_at,reviewed_at,client_id,confirmed_at) VALUES(4,'Two','two','learned',300,300,'c-2',300)",
            )
            question(db, 5, "sagarmeinyog-v1", "Twin?", listOf("One", "Two"))
            db.sql("INSERT INTO qa_answers(question_id,answer_text,answer_key,source) VALUES(5,'One','one','source')")
            question(db, 6, old, "Pending?", listOf("Left", "Right"))
            db.sql(
                "INSERT INTO qa_answers(question_id,answer_text,answer_key,source,learned_at,reviewed_at,confirmed_at) VALUES(6,'Left','left','learned',400,400,400)",
            )
            question(db, 7, "ces_qa.db", "Seagull?", listOf("Yes", "No"))
            db.sql("INSERT INTO qa_answers(question_id,answer_text,answer_key,source) VALUES(7,'Yes','yes','source')")
            db.sql("INSERT OR REPLACE INTO sync_state VALUES('amc_revision','7')")
            db.sql("INSERT OR REPLACE INTO metadata VALUES('superseded_requeued','1')")
            db.sql("INSERT OR REPLACE INTO metadata VALUES('cosmos_owns_entries','1')")
        }
    }

    /** The routine file schema as the app creates it, with no rows. */
    private fun createCurrentSchema(db: SQLiteConnection, file: File) {
        db.sql("CREATE TABLE metadata (key TEXT PRIMARY KEY, value TEXT NOT NULL)")
        db.sql(
            "CREATE TABLE qa_questions (id INTEGER PRIMARY KEY, bank_name TEXT NOT NULL, module TEXT NOT NULL, question_text TEXT NOT NULL, question_key TEXT NOT NULL, UNIQUE(bank_name, module, question_key))",
        )
        db.sql(
            "CREATE TABLE qa_options (question_id INTEGER NOT NULL REFERENCES qa_questions(id) ON DELETE CASCADE, position INTEGER NOT NULL, option_text TEXT NOT NULL, PRIMARY KEY(question_id, position))",
        )
        db.sql(
            "CREATE TABLE qa_answers (question_id INTEGER NOT NULL REFERENCES qa_questions(id) ON DELETE CASCADE, answer_text TEXT NOT NULL, answer_key TEXT NOT NULL, source TEXT NOT NULL CHECK(source IN ('source','learned')), learned_at INTEGER, reviewed_at INTEGER, PRIMARY KEY(question_id, answer_key))",
        )
        QuestionAnswerSchema.upgrade(db, file, backup = false)
    }

    private fun question(db: SQLiteConnection, id: Int, bank: String, text: String, options: List<String>) {
        db.sql(
            "INSERT INTO qa_questions(id,bank_name,module,question_text,question_key) " +
                "VALUES($id,'$bank','Module','$text','${QuestionAnswerText.questionKey(
                    text,
                    options,
                )}')",
        )
        options.forEachIndexed { index, option -> db.sql("INSERT INTO qa_options VALUES($id,${index + 1},'$option')") }
    }

    private fun snapshot(file: File): List<String> = driver.open(file.absolutePath).use { db ->
        listOf(
            "SELECT id||'|'||bank_name||'|'||module||'|'||question_key||'|'||coalesce(compass_entry_id,'') FROM qa_questions ORDER BY id",
            "SELECT question_id||'|'||answer_key||'|'||source||'|'||coalesce(client_id,'')||'|'||coalesce(confirmed_at,'') FROM qa_answers ORDER BY question_id,answer_key",
            "SELECT bank_name||'|'||question_key||'|'||revision FROM qa_authoritative ORDER BY 1",
            "SELECT key||'='||value FROM sync_state ORDER BY key",
            "PRAGMA user_version",
        ).flatMap { query -> db.prepare(query).use { row -> buildList { while (row.step()) add(row.getText(0)) } } }
    }

    private fun SQLiteConnection.sql(value: String) = prepare(value).use { it.step() }
    private fun SQLiteConnection.long(value: String) = prepare(value).use {
        it.step()
        it.getLong(0)
    }
    private fun SQLiteConnection.texts(value: String) =
        prepare(value).use { row -> buildSet { while (row.step()) add(row.getText(0)) } }
}
