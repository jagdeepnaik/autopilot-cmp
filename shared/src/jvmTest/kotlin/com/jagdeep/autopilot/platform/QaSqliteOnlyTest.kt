package com.jagdeep.autopilot.platform

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.jagdeep.home.domain.CourseAnswer
import com.jagdeep.home.domain.ReviewedAnswer
import com.jagdeep.persistence.qa.QuestionAnswerBankNames
import com.jagdeep.shared.answers.DEFAULT_ANSWER_BANK
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

/** SQLite is the only Q&A store (owner decision, 29 November 2026): no JSON answer bank is created, read or imported. */
class QaSqliteOnlyTest {
    private val root = createTempDirectory("autopilot-qa-home-").toFile()
    private val home = System.getProperty("user.home")

    @AfterTest fun cleanUp() { System.setProperty("user.home", home); root.deleteRecursively() }

    @Test fun `starting the Q and A store in a new home creates no answer-banks folder`() = runBlocking {
        System.setProperty("user.home", root.absolutePath)
        val store = createCourseAnswerBankStore()
        val smy = store.forName(DEFAULT_ANSWER_BANK)
        assertTrue(store.names(DEFAULT_ANSWER_BANK).contains(DEFAULT_ANSWER_BANK))
        smy.load()
        smy.saveConfirmed("Module 1", listOf(ReviewedAnswer(CourseAnswer("New question?", listOf("A", "B"), "B"), null)))
        store.names("oceantg-v1")
        assertFalse(File(root, ".autopilot/answer-banks").exists(), "No answer-banks folder on a new installation")
        assertTrue(File(root, ".autopilot/databases/qa/smy.db").isFile)
        assertTrue(File(root, ".autopilot").walkTopDown().none { it.isFile && it.extension == "json" }, "No JSON written")
    }

    @Test fun `an existing answer-banks folder is neither read nor changed`() = runBlocking {
        System.setProperty("user.home", root.absolutePath)
        val legacy = File(root, ".autopilot/answer-banks").apply { mkdirs() }
        val file = File(legacy, "sagarmeinyog-ver-1.0.json")
        val text = """{"Legacy module":[{"question":"Only in JSON?","options":["Yes","No"],"answer":"Yes"}]}"""
        file.writeText(text)
        val store = createCourseAnswerBankStore()
        store.forName(DEFAULT_ANSWER_BANK).load()
        store.names(DEFAULT_ANSWER_BANK)
        BundledSQLiteDriver().open(File(root, ".autopilot/databases/qa/smy.db").absolutePath).use { db ->
            db.prepare("SELECT count(*) FROM qa_questions WHERE question_text='Only in JSON?' OR module='Legacy module'").use { row -> row.step(); assertEquals(0L, row.getLong(0)) }
        }
        assertEquals(text, file.readText())
        assertEquals(listOf("sagarmeinyog-ver-1.0.json"), legacy.list()!!.toList())
    }

    @Test fun `bundled routine files carry plain bank names in the current schema`() {
        listOf("smy.db", "olp.db", "seagull.db", "marinesamraj.db").forEach { name ->
            val copy = File(root, name)
            javaClass.getResourceAsStream("/qa-routines/$name")!!.use { input -> copy.outputStream().use(input::copyTo) }
            BundledSQLiteDriver().open(copy.absolutePath).use { db ->
                db.prepare("PRAGMA user_version").use { row -> row.step(); assertEquals(5L, row.getLong(0), name) }
                db.prepare("SELECT DISTINCT bank_name FROM qa_questions").use { row ->
                    while (row.step()) row.getText(0).let { bank -> assertTrue(QuestionAnswerBankNames.isPlain(bank), "$name: $bank") }
                }
            }
        }
    }
}
