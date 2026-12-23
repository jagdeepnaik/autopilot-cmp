package com.amc.autopilot.platform

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.amc.autopilot.database.qa.QuestionAnswerBankNames
import com.amc.autopilot.database.qa.QuestionAnswerText
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The routine Q&A files `private/scripts/build_qa_database.py` writes to `private/qa/` (a developer tool; the app ships
 * no Q&A file) are what AMC seeds its database from (`npm run qa:import`). Every key in them must be the key the app
 * computes at run time ([QuestionAnswerText]), or the entries AMC serves from them would never match exactly.
 */
class QaImportSourceKeysTest {
    private val root = createTempDirectory("autopilot-qa-import-").toFile()

    @AfterTest fun cleanUp() {
        root.deleteRecursively()
    }

    /** `private/qa` of this checkout (tests run in the module folder). */
    private val sources: File = generateSequence(File(System.getProperty("user.dir")).absoluteFile) { it.parentFile }
        .map { File(it, "private/qa") }.first { File(it, "smy.db").isFile }

    /** A temporary copy: the tracked file is never opened for writing. */
    private fun copyOf(name: String): File = File(root, name).also { copy -> File(sources, name).copyTo(copy) }

    @Test fun `every question key and answer key in the import files matches the app's text rules`() {
        var questions = 0
        listOf("smy.db", "olp.db", "seagull.db").forEach { name ->
            BundledSQLiteDriver().open(copyOf(name).absolutePath).use { db ->
                val questionMismatches = mutableListOf<String>()
                val answerMismatches = mutableListOf<String>()
                db.prepare(
                    "SELECT id,bank_name,module,question_text,question_key FROM qa_questions ORDER BY id",
                ).use { row ->
                    while (row.step()) {
                        questions++
                        val id = row.getLong(0)
                        val options = db.prepare(
                            "SELECT option_text FROM qa_options WHERE question_id=? ORDER BY position",
                        ).use { option ->
                            option.bindLong(1, id)
                            buildList { while (option.step()) add(option.getText(0)) }
                        }
                        if (row.getText(4) != QuestionAnswerText.questionKey(row.getText(3), options)) {
                            questionMismatches +=
                                "$name ${row.getText(1)} / ${row.getText(2)}: ${row.getText(3).take(60)}"
                        }
                        db.prepare("SELECT answer_text,answer_key FROM qa_answers WHERE question_id=?").use { answer ->
                            answer.bindLong(1, id)
                            while (answer.step()) {
                                if (answer.getText(1) !=
                                    QuestionAnswerText.answerKey(answer.getText(0))
                                ) {
                                    answerMismatches += "$name: ${answer.getText(0).take(60)}"
                                }
                            }
                        }
                    }
                }
                assertEquals(
                    emptyList(),
                    questionMismatches,
                    "question_key differs from QuestionAnswerText.questionKey",
                )
                assertEquals(emptyList(), answerMismatches, "answer_key differs from QuestionAnswerText.answerKey")
            }
        }
        assertTrue(questions > 0, "No questions were checked")
    }

    @Test fun `the import files carry plain bank names in the current schema`() {
        listOf("smy.db", "olp.db", "seagull.db").forEach { name ->
            BundledSQLiteDriver().open(copyOf(name).absolutePath).use { db ->
                db.prepare("PRAGMA user_version").use { row ->
                    row.step()
                    assertEquals(5L, row.getLong(0), name)
                }
                db.prepare("SELECT DISTINCT bank_name FROM qa_questions").use { row ->
                    while (row.step()) {
                        row.getText(0).let { bank ->
                            assertTrue(QuestionAnswerBankNames.isPlain(bank), "$name: $bank")
                        }
                    }
                }
            }
        }
    }

    @Test fun `the micro sign stays a micro sign in keys`() {
        assertEquals("c = 4 µf", QuestionAnswerText.normalize("C = 4 µF"))
    }
}
