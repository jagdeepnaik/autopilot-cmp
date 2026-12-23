package com.amc.home.data.amc

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.amc.autopilot.database.qa.QuestionAnswerText
import com.amc.autopilot.network.AmcAnswer
import com.amc.autopilot.network.AmcEntry
import com.amc.autopilot.network.AmcOption
import com.amc.home.data.SqliteCourseAnswerBanks
import com.amc.home.domain.CourseAnswer
import com.amc.home.domain.ReviewedAnswer
import com.amc.shared.answers.DEFAULT_ANSWER_BANK
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class SqliteAmcQaStoreTest {
    private val root = createTempDirectory("autopilot-amc-").toFile()

    @AfterTest fun cleanUp() {
        root.deleteRecursively()
    }

    /** An empty routine file in the schema earlier versions shipped (before sync). */
    private fun emptyBundle(): File = File(root, "bundle.db").also { file ->
        if (file.exists()) return@also
        BundledSQLiteDriver().open(file.absolutePath).use { db ->
            fun sql(value: String) = db.prepare(value).use { it.step() }
            sql("CREATE TABLE metadata (key TEXT PRIMARY KEY, value TEXT NOT NULL)")
            sql(
                "CREATE TABLE qa_questions (id INTEGER PRIMARY KEY, bank_name TEXT NOT NULL, module TEXT NOT NULL, question_text TEXT NOT NULL, question_key TEXT NOT NULL, UNIQUE(bank_name, module, question_key))",
            )
            sql(
                "CREATE TABLE qa_options (question_id INTEGER NOT NULL, position INTEGER NOT NULL, option_text TEXT NOT NULL, PRIMARY KEY(question_id, position))",
            )
            sql(
                "CREATE TABLE qa_answers (question_id INTEGER NOT NULL, answer_text TEXT NOT NULL, answer_key TEXT NOT NULL, source TEXT NOT NULL CHECK(source IN ('source','learned')), learned_at INTEGER, reviewed_at INTEGER, PRIMARY KEY(question_id, answer_key))",
            )
        }
    }

    /** An installation that already has its three routine files (seeded by an earlier version from its bundle). */
    private fun banks(): SqliteCourseAnswerBanks {
        val folder = File(root, "qa").apply { mkdirs() }
        listOf("smy.db", "olp.db", "seagull.db").forEach { name ->
            File(folder, name).let { if (!it.exists()) emptyBundle().copyTo(it) }
        }
        return SqliteCourseAnswerBanks(folder)
    }

    private val options = listOf("Two", "Three")

    private fun entry(
        id: String,
        revision: Long,
        answer: String = "Three",
        status: String = "approved",
        bankName: String = DEFAULT_ANSWER_BANK,
        authoritative: Boolean = false,
    ) = AmcEntry(
        id, "smy", bankName, "Module 3", "What is the minimum?",
        QuestionAnswerText.questionKey(
            "What is the minimum?",
            options,
        ),
        listOf(AmcOption(2, "Three"), AmcOption(1, "Two")),
        listOf(
            AmcAnswer(answer, QuestionAnswerText.answerKey(answer)),
        ),
        "bundled", status, revision, authoritative = authoritative,
    )

    @Test
    @Suppress("ktlint:standard:max-line-length")
    fun given_a_confirmed_learned_answer_when_an_approved_entry_disagrees_then_the_amc_answer_is_used_and_nothing_is_uploaded() =
        runBlocking {
            val banks = banks()
            val store = SqliteAmcQaStore(banks)
            val bank = banks.forName(DEFAULT_ANSWER_BANK)
            bank.saveConfirmed(
                "Module 3",
                listOf(ReviewedAnswer(CourseAnswer("What is the minimum?", options, "Two"), null)),
            )
            assertEquals(1, store.pendingCount())
            // AMC is the source of truth for every approved entry, flagged authoritative or not.
            assertTrue(store.apply("smy", listOf(entry("e1", 7)), 7))
            assertEquals("Three", bank.load()!!.module("Module 3")!!.single().answer)
            assertEquals(0, store.pendingCount())
            // The flag changes nothing.
            assertTrue(store.apply("smy", listOf(entry("e1", 8, authoritative = true)), 8))
            assertEquals("Three", bank.load()!!.module("Module 3")!!.single().answer)
        }

    @Test fun given_downloaded_entries_when_a_routine_loads_its_bank_then_the_approved_answer_is_an_exact_match() =
        runBlocking {
            val banks = banks()
            val store = SqliteAmcQaStore(banks)
            assertEquals(0L, store.lastRevision("smy"))
            assertTrue(store.apply("smy", listOf(entry("e1", 7)), 7))
            assertEquals(7L, store.lastRevision("smy"))
            val bank = assertNotNull(banks.forName(DEFAULT_ANSWER_BANK).load())
            val saved = bank.module("Module 3")!!.single()
            assertEquals("Three", saved.answer)
            assertEquals(listOf("Two", "Three"), saved.options)

            assertTrue(store.apply("smy", listOf(entry("e1", 9, status = "retired")), 9))
            assertEquals(null, banks.forName(DEFAULT_ANSWER_BANK).load())

            // Entries are stored under the bank name they carry, not a guessed one.
            assertTrue(store.apply("smy", listOf(entry("e2", 10, bankName = "sagarmeinyog-extra-v1")), 10))
            assertEquals("Three", banks.forName("sagarmeinyog-extra-v1").load()!!.module("Module 3")!!.single().answer)
        }

    @Test
    fun given_an_entry_with_a_legacy_bank_name_when_applied_then_it_is_stored_under_the_plain_name() = runBlocking {
        val banks = banks()
        val store = SqliteAmcQaStore(banks)
        // A server that still answers old file names (AMC before the rename) is accepted.
        assertTrue(store.apply("smy", listOf(entry("e1", 7, bankName = "sagarmeinyog-ver-1.0.json")), 7))
        assertEquals("Three", banks.forName(DEFAULT_ANSWER_BANK).load()!!.module("Module 3")!!.single().answer)
        assertEquals(listOf(DEFAULT_ANSWER_BANK), banks.names(DEFAULT_ANSWER_BANK))
        assertEquals(
            listOf("ces-qa-v1"),
            run {
                assertTrue(store.apply("seagull", listOf(entry("e2", 8, bankName = "ces_qa.db")), 8))
                banks.names("ces-qa-v1")
            },
        )
        // Uploads always carry the plain name.
        banks.forName(
            DEFAULT_ANSWER_BANK,
        ).saveConfirmed("Module 9", listOf(ReviewedAnswer(CourseAnswer("Mine?", listOf("A", "B"), "B"), null)))
        assertEquals(DEFAULT_ANSWER_BANK, store.pending("smy", 10)!!.single().bankName)
    }

    @Test
    fun given_a_confirmed_answer_when_listed_for_upload_then_it_carries_the_file_keys_and_signals_sync() = runBlocking {
        val banks = banks()
        val store = SqliteAmcQaStore(banks, now = { 5_000 })
        val signal = async { banks.reviewedSaves.first() }
        yield()
        // Answers saved from quiz feedback are reviewed but not confirmed by the user: never uploaded, no signal.
        banks.forName(
            DEFAULT_ANSWER_BANK,
        ).saveReviewed("Module 1", listOf(ReviewedAnswer(CourseAnswer("Quiz?", listOf("A", "B"), "A"), null)))
        banks.forName(DEFAULT_ANSWER_BANK).saveConfirmed(
            "Module 1",
            listOf(
                ReviewedAnswer(
                    CourseAnswer("  What   IS it? ", listOf("1. Alpha", "2. Beta"), "2. Beta"),
                    null,
                    com.amc.home.domain.AnswerOrigin(com.amc.home.domain.AnswerOrigin.PHONE, "Module 1 assessment"),
                ),
            ),
        )
        signal.await()
        // References collected without review are never uploaded.
        banks.forName(
            DEFAULT_ANSWER_BANK,
        ).saveReference("Module 1", CourseAnswer("Ref?", listOf("X", "Reference answer"), "X"))
        val pending = store.pending("smy", 100)!!.single()
        assertEquals(DEFAULT_ANSWER_BANK, pending.bankName)
        assertEquals(
            QuestionAnswerText.questionKey("  What   IS it? ", listOf("1. Alpha", "2. Beta")),
            pending.questionKey,
        )
        assertEquals(listOf(1, 2), pending.options.map { it.position })
        assertEquals("2. beta", pending.answer.answerKey)
        assertTrue(pending.fitsContract())
        // Keys as the contract states them: 64-hex question key, normalised-text answer key.
        assertTrue(pending.keysFitContract())
        assertNotNull(pending.reviewedAt)
        // Where it was learned goes with it (owner request, 5 December 2026).
        assertEquals(com.amc.autopilot.network.AmcOrigin("phone", "Module 1 assessment"), pending.origin)
        assertEquals(1, store.pendingCount())
        assertTrue(store.markSubmitted("smy", mapOf(pending.clientId to "pending")))
        assertEquals(0, store.pendingCount())
    }
}
