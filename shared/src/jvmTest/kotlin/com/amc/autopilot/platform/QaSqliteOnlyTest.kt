package com.amc.autopilot.platform

import com.amc.home.domain.AnswerBankSaveResult
import com.amc.home.domain.CourseAnswer
import com.amc.home.domain.ReviewedAnswer
import com.amc.shared.answers.DEFAULT_ANSWER_BANK
import com.amc.shared.answers.QA_DATABASES_NEEDED
import kotlinx.coroutines.runBlocking
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * SQLite is the only Q&A store, and no Q&A file ships with the app (owner decisions, 29 November 2026): a new
 * installation has no Q&A file until the first download from AMC, and never a JSON answer bank.
 */
class QaSqliteOnlyTest {
    private val root = createTempDirectory("autopilot-qa-home-").toFile()
    private val home = System.getProperty("user.home")

    @AfterTest fun cleanUp() {
        System.setProperty("user.home", home)
        root.deleteRecursively()
    }

    @Test fun `a new installation has no Q and A file and creates none on its own`() = runBlocking {
        System.setProperty("user.home", root.absolutePath)
        val store = createCourseAnswerBankStore()
        val smy = store.forName(DEFAULT_ANSWER_BANK)
        assertEquals(emptyList(), store.names(DEFAULT_ANSWER_BANK))
        assertNull(smy.load())
        assertEquals(
            AnswerBankSaveResult.Unavailable,
            smy.saveConfirmed(
                "Module 1",
                listOf(ReviewedAnswer(CourseAnswer("New question?", listOf("A", "B"), "B"), null)),
            ),
        )
        assertFalse(store.databaseReady(DEFAULT_ANSWER_BANK))
        assertFalse(store.databaseReady("ces-qa-v1"))
        assertEquals(QA_DATABASES_NEEDED, store.validate(DEFAULT_ANSWER_BANK))
        assertFalse(File(root, ".autopilot/answer-banks").exists(), "No answer-banks folder on a new installation")
        assertTrue(
            File(root, ".autopilot").walkTopDown().none {
                it.isFile
            },
            "Nothing written: ${File(root, ".autopilot").walkTopDown().filter { it.isFile }.toList()}",
        )
    }

    @Test fun `an existing answer-banks folder is neither read nor changed`() = runBlocking {
        System.setProperty("user.home", root.absolutePath)
        val legacy = File(root, ".autopilot/answer-banks").apply { mkdirs() }
        val file = File(legacy, "sagarmeinyog-ver-1.0.json")
        val text = """{"Legacy module":[{"question":"Only in JSON?","options":["Yes","No"],"answer":"Yes"}]}"""
        file.writeText(text)
        val store = createCourseAnswerBankStore()
        assertNull(store.forName(DEFAULT_ANSWER_BANK).load())
        assertEquals(emptyList(), store.names(DEFAULT_ANSWER_BANK))
        assertFalse(store.databaseReady(DEFAULT_ANSWER_BANK))
        assertEquals(text, file.readText())
        assertEquals(listOf("sagarmeinyog-ver-1.0.json"), legacy.list()!!.toList())
        assertFalse(File(root, ".autopilot/databases/qa/smy.db").exists())
    }

    @Test fun `no Q and A database is packaged or read from the app`() {
        // Nothing on the app's class path ...
        assertNull(javaClass.getResource("/qa-routines"))
        listOf("smy.db", "olp.db", "seagull.db").forEach { assertNull(javaClass.getResource("/qa-routines/$it"), it) }
        // ... and no database file in the app's resources at all.
        val resources = generateSequence(File(System.getProperty("user.dir")).absoluteFile) { it.parentFile }
            .map { File(it, "shared/src/jvmMain/resources") }.first { it.isDirectory }
        assertEquals(
            emptyList(),
            resources.walkTopDown().filter {
                it.isFile &&
                    it.extension in setOf("db", "sqlite", "json") &&
                    "chrome-extension" !in it.path
            }.map { it.name }.toList(),
        )
    }
}
