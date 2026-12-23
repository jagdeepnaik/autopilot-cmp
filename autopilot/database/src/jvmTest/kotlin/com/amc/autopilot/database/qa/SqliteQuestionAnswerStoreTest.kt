package com.amc.autopilot.database.qa

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import kotlinx.coroutines.runBlocking
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** No Q&A file ships with the app: a routine file exists only once the first download from AMC creates it. */
class SqliteQuestionAnswerStoreTest {
    private val root = createTempDirectory("autopilot-qa-").toFile()

    @AfterTest fun cleanUp() {
        root.deleteRecursively()
    }

    @Test fun without_a_file_nothing_is_read_written_or_created() = runBlocking {
        val file = File(root, "smy.db")
        val store = SqliteQuestionAnswerStore(file)
        assertEquals(QuestionAnswerOrigin.Missing, store.origin())
        assertFalse(store.origin().usable)
        assertNull(store.entries("sagarmeinyog-v1"))
        assertEquals(emptyList(), store.bankNames())
        assertEquals(
            QuestionAnswerWriteResult.Unavailable,
            store.save(
                "sagarmeinyog-v1",
                listOf(LearnedQuestionAnswer("Module", "Q?", listOf("A", "B"), "B")),
                reviewed = true,
                confirmed = true,
            ),
        )
        assertNull(store.applyRemote(emptyList(), "amc_revision", 5))
        assertNull(store.pendingUploadCount())
        assertFalse(file.exists())
        assertTrue(root.listFiles()!!.isEmpty(), "Nothing written: ${root.list()!!.toList()}")
    }

    @Test fun a_created_file_has_the_current_schema_and_is_partial_until_its_last_page() = runBlocking {
        val file = File(root, "olp.db")
        val store = SqliteQuestionAnswerStore(file)
        assertTrue(store.createForDownload())
        assertEquals(QuestionAnswerOrigin.AmcPartial, store.origin())
        BundledSQLiteDriver().open(file.absolutePath).use { db ->
            assertEquals(QuestionAnswerSchema.VERSION, QuestionAnswerSchema.version(db))
            val tables = db.prepare("SELECT name FROM sqlite_master WHERE type='table' ORDER BY name").use { row ->
                buildList { while (row.step()) add(row.getText(0)) }
            }
            assertEquals(
                listOf("metadata", "qa_answers", "qa_authoritative", "qa_options", "qa_questions", "sync_state"),
                tables,
            )
        }
        assertEquals(0L, store.syncValue("amc_revision")?.toLong() ?: 0L)
        val question = "What is the minimum?"
        val options = listOf("Two", "Three")
        val entry =
            RemoteQuestionAnswer(
                "e1",
                "oceantg-v1",
                "Module 1",
                question,
                QuestionAnswerText.questionKey(question, options),
                options,
                listOf(KeyedAnswer("Three", QuestionAnswerText.answerKey("Three"))),
                revision = 4,
            )
        store.applyRemote(listOf(entry), "amc_revision", 4)
        assertEquals(QuestionAnswerOrigin.AmcPartial, store.origin())
        store.applyRemote(emptyList(), "amc_revision", 4, complete = true)
        assertEquals(QuestionAnswerOrigin.AmcComplete, store.origin())
        assertTrue(store.origin().usable)
        // Creating again keeps the file and everything in it.
        assertTrue(store.createForDownload())
        assertEquals(listOf("Three"), store.entries("oceantg-v1")!!.single().answers)
        // The cursor was not cleared by the one-off repairs an existing file gets: a new file needs none of them.
        assertEquals("4", SqliteQuestionAnswerStore(file).syncValue("amc_revision"))
        assertTrue(root.listFiles()!!.none { it.name.endsWith(".bak") || it.name.endsWith(".tmp") })
    }
}
