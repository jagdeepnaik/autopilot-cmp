package com.amc.home.data.amc

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.amc.autopilot.database.qa.LearnedQuestionAnswer
import com.amc.autopilot.database.qa.QuestionAnswerText
import com.amc.autopilot.network.AmcAnswer
import com.amc.autopilot.network.AmcApi
import com.amc.autopilot.network.AmcApiException
import com.amc.autopilot.network.AmcBankSummary
import com.amc.autopilot.network.AmcCopyPart
import com.amc.autopilot.network.AmcCopyReceipt
import com.amc.autopilot.network.AmcCredentials
import com.amc.autopilot.network.AmcEntriesPage
import com.amc.autopilot.network.AmcEntry
import com.amc.autopilot.network.AmcOption
import com.amc.autopilot.network.AmcSession
import com.amc.autopilot.network.AmcSubmission
import com.amc.autopilot.network.AmcSubmissionResult
import com.amc.autopilot.network.AmcUser
import com.amc.autopilot.network.QaBankStatus
import com.amc.home.data.SqliteCourseAnswerBanks
import com.amc.home.domain.amc.AmcSyncEngine
import com.amc.home.domain.amc.MachineIdentifierSource
import com.amc.persistence.preferences.SecurePreferencesStore
import com.amc.shared.amc.AmcSignInResult
import com.amc.shared.amc.AmcSyncOutcome
import com.amc.shared.answers.QA_DATABASES_NEEDED
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The first download (no Q&A file ships with the app): AMC's entries feed builds each routine file from revision 0,
 * one transaction a page, and an interrupted download continues from its cursor. Uses the real routine files.
 */
class QaFirstDownloadTest {
    private val root = createTempDirectory("autopilot-qa-download-").toFile()
    private val folder = File(root, "qa")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @AfterTest fun cleanUp() {
        scope.cancel()
        root.deleteRecursively()
    }

    /** AMC's feed: [feed] per bank in ascending revision; [failAfterPages] makes every later page fail offline. */
    private class FeedApi(val feed: Map<String, List<AmcEntry>>) : AmcApi {
        val requests = mutableListOf<Triple<String, Long, Int>>()

        @Volatile var failAfterPages: Int? = null

        @Volatile var pageGate: CompletableDeferred<Unit>? = null

        @Volatile var pagesServed = 0
        private fun session() = AmcSession("access", 900, "refresh", null, AmcUser("u1", "Test User"))
        override suspend fun login(
            email: String,
            password: String,
            deviceName: String,
            machineId: String,
            platform: String,
        ) = session()
        override suspend fun refresh(refreshToken: String) = session()
        override suspend fun logout(refreshToken: String) = Unit
        override suspend fun banks(accessToken: String) = feed.map { (bank, entries) ->
            AmcBankSummary(
                bank,
                entries.maxOfOrNull { it.revision } ?: 0,
                entries.size,
            )
        }
        override suspend fun entries(accessToken: String, bank: String, after: Long, limit: Int): AmcEntriesPage {
            failAfterPages?.let { if (pagesServed >= it) throw AmcApiException.Offline() }
            pageGate?.await()
            synchronized(requests) { requests += Triple(bank, after, limit) }
            val all = feed[bank] ?: throw AmcApiException.NotFound()
            val rest = all.filter { it.revision > after }
            val page = rest.take(limit)
            pagesServed++
            return AmcEntriesPage(page, page.lastOrNull()?.revision ?: after, rest.size > limit)
        }
        override suspend fun submit(accessToken: String, bank: String, submissions: List<AmcSubmission>) =
            submissions.map { AmcSubmissionResult(it.clientId, "pending") }
        override suspend fun uploadRun(accessToken: String, body: String) = "stored"
        val copies = mutableListOf<Pair<String, AmcCopyPart>>()

        @Volatile var copiesSupported = true
        override suspend fun sendCopy(accessToken: String, bank: String, part: AmcCopyPart): AmcCopyReceipt {
            if (!copiesSupported) throw AmcApiException.NotFound()
            synchronized(copies) { copies += bank to part }
            return AmcCopyReceipt(part.part, part.part == part.parts)
        }
    }

    private class Credentials : SecurePreferencesStore<AmcCredentials> {
        override val data = MutableStateFlow<AmcCredentials?>(null)
        override suspend fun save(value: AmcCredentials) {
            data.value = value
        }
        override suspend fun clear() {
            data.value = null
        }
    }

    private object Machine : MachineIdentifierSource {
        override val platform = "macos"
        override fun rawIdentifier() = "TEST-UUID"
    }

    private class Setup(
        val banks: SqliteCourseAnswerBanks,
        val api: FeedApi,
        val engine: AmcSyncEngine,
        val credentials: Credentials,
    )

    private fun setup(feed: Map<String, List<AmcEntry>>): Setup {
        val banks = SqliteCourseAnswerBanks(folder)
        val api = FeedApi(feed)
        val credentials = Credentials()
        val engine = AmcSyncEngine(
            api,
            SqliteAmcQaStore(banks),
            credentials,
            scope,
            now = System::currentTimeMillis,
            deviceName = "AutoPilot on test",
            sleep = {},
            machine = Machine,
        )
        return Setup(banks, api, engine, credentials)
    }

    private var revision = 0L

    /** [count] entries for [bank] under [bankName], with 2 to 4 options and the contract's keys. */
    private fun entries(bank: String, bankName: String, count: Int): List<AmcEntry> = (1..count).map { n ->
        val question = "Question $n of $bank: what is the right value?"
        val options = (1..(2 + n % 3)).map { "Option $it for $n" }
        val answer = options[n % options.size]
        AmcEntry(
            "e-$bankName-$n", bank, bankName, "Module ${n % 7}", question,
            QuestionAnswerText.questionKey(
                question,
                options,
            ),
            options.mapIndexed { index, text ->
                AmcOption(index + 1, text)
            },
            listOf(AmcAnswer(answer, QuestionAnswerText.answerKey(answer))),
            source = "bundled", status = "approved", revision = ++revision,
        )
    }

    private fun smallFeed() = mapOf(
        "smy" to entries("smy", "sagarmeinyog-v1", 2_500),
        "olp" to entries("olp", "olp-apk-01-v1", 1_200) + entries("olp", "oceantg-v1", 30),
        "seagull" to entries("seagull", "ces-qa-v1", 900),
    )

    private suspend fun signIn(setup: Setup) =
        assertEquals(AmcSignInResult.SignedIn, setup.engine.signIn("person@example.com", "test-password"))

    private suspend fun download(setup: Setup) = withTimeout(120_000) {
        setup.engine.downloadQaDatabases()
        setup.engine.awaitQaDownload()
    }

    @Test
    fun a_new_installation_has_no_files_until_it_signs_in_then_signing_in_downloads_every_database() = runBlocking {
        val setup = setup(smallFeed())
        setup.engine.start()
        withTimeout(10_000) { setup.engine.state.first { it.restored } }
        // Signed out: nothing is created and nothing is asked of AMC.
        assertTrue(setup.api.requests.isEmpty())
        assertFalse(folder.exists() && folder.listFiles()!!.any { it.extension == "db" })
        assertEquals(QA_DATABASES_NEEDED, setup.banks.validate("sagarmeinyog-v1"))
        // AMC is the source of truth: the first sign-in downloads every bank without being asked (1 December 2026).
        signIn(setup)
        withTimeout(120_000) { setup.engine.awaitQaDownload() }
        assertEquals(List(3) { QaBankStatus.Ready }, setup.engine.state.value.qaDatabases.banks.map { it.status })
        assertTrue(setup.api.requests.isNotEmpty())
        assertTrue(setup.banks.databaseReady("sagarmeinyog-v1"))
    }

    @Test fun a_bank_amc_still_lists_but_the_app_has_retired_is_never_asked_for_or_created() = runBlocking {
        // MarineSamraj was retired on 22 December 2026; an AMC that has not been updated may still list its bank.
        val setup = setup(smallFeed() + ("marinesamraj" to entries("marinesamraj", "marinesamraj-public-v1", 5)))
        setup.engine.start()
        withTimeout(10_000) { setup.engine.state.first { it.restored } }
        signIn(setup)
        withTimeout(120_000) { setup.engine.awaitQaDownload() }
        assertEquals(List(3) { QaBankStatus.Ready }, setup.engine.state.value.qaDatabases.banks.map { it.status })
        assertTrue(setup.api.requests.none { it.first == "marinesamraj" })
        assertFalse(File(folder, "marinesamraj.db").exists())
    }

    @Test fun a_saved_sign_in_continues_an_unfinished_download_at_start() = runBlocking {
        val feed = smallFeed()
        val first = setup(feed)
        first.api.failAfterPages = 1
        signIn(first)
        withTimeout(120_000) { first.engine.awaitQaDownload() }
        assertTrue(first.engine.state.value.qaDatabases.needed.isNotEmpty())
        // The next start, with the saved sign-in, carries on where it stopped.
        val credentials = first.credentials
        val api = FeedApi(feed)
        val engine = AmcSyncEngine(
            api,
            SqliteAmcQaStore(SqliteCourseAnswerBanks(folder)),
            credentials,
            scope,
            now = System::currentTimeMillis,
            deviceName = "AutoPilot on test",
            sleep = {},
            machine = Machine,
        )
        engine.start()
        withTimeout(10_000) { engine.state.first { it.restored } }
        withTimeout(120_000) { engine.state.first { !it.qaDatabases.downloading && it.qaDatabases.needed.isEmpty() } }
        assertEquals(List(3) { QaBankStatus.Ready }, engine.state.value.qaDatabases.banks.map { it.status })
    }

    @Test fun answers_amc_lacks_are_sent_as_the_account_copy_once_and_again_only_when_they_change() = runBlocking {
        var clock = 1_000_000L
        val banks = SqliteCourseAnswerBanks(folder)
        val api = FeedApi(smallFeed())
        val engine = AmcSyncEngine(
            api, SqliteAmcQaStore(banks), Credentials(), scope, now = { clock },
            deviceName = "AutoPilot on test", sleep = {
            }, machine = Machine, newCopyId = { "4b0c2f4e-1111-4222-8333-444455556666" },
        )
        engine.start()
        withTimeout(10_000) { engine.state.first { it.restored } }
        assertEquals(AmcSignInResult.SignedIn, engine.signIn("person@example.com", "test-password"))
        withTimeout(120_000) { engine.awaitQaDownload() }
        // Each sync happens a moment later, so its time tells it apart from the one before.
        suspend fun syncOnce() {
            clock += 1
            val at = clock
            engine.syncNow()
            withTimeout(30_000) { engine.state.first { !it.syncing && it.lastSyncAtMillis == at } }
        }
        syncOnce()
        // Everything came from AMC: no difference, so nothing is sent.
        assertTrue(api.copies.isEmpty())
        // A question AMC has no entry for, learned here.
        val learned =
            LearnedQuestionAnswer("Module 9", "A question only this computer has seen?", listOf("Red", "Blue"), "Blue")
        banks.routineStore("smy.db").save("sagarmeinyog-v1", listOf(learned), reviewed = true, confirmed = true)
        clock += 1
        syncOnce()
        val (bank, part) = api.copies.single()
        assertEquals("smy", bank)
        assertEquals(1 to 1, part.part to part.parts)
        assertEquals(listOf("Blue" to "confirmed"), part.differences.map { it.answer.text to it.kind })
        assertEquals(listOf("Red", "Blue"), part.differences.single().options.sortedBy { it.position }.map { it.text })
        // Unchanged: not sent again.
        clock += 10 * 60_000L
        syncOnce()
        assertEquals(1, api.copies.size)
        // Changed within the hour: waits; after the hour: sent.
        banks.routineStore(
            "smy.db",
        ).save(
            "sagarmeinyog-v1",
            listOf(learned.copy(question = "Another question only here?")),
            reviewed = true,
            confirmed = false,
        )
        clock += 60_000
        syncOnce()
        assertEquals(1, api.copies.size)
        clock += 60 * 60_000L
        syncOnce()
        assertEquals(2, api.copies.size)
        assertEquals(2, api.copies.last().second.differences.size)
        // An AMC without copies (an older server) changes nothing for the sync.
        api.copiesSupported = false
        banks.routineStore(
            "smy.db",
        ).save(
            "sagarmeinyog-v1",
            listOf(learned.copy(question = "A third question?")),
            reviewed = true,
            confirmed = false,
        )
        clock += 2 * 60 * 60_000L
        syncOnce()
        assertEquals(AmcSyncOutcome.Synced, engine.state.value.lastOutcome)
    }

    @Test fun the_first_download_builds_every_database_from_the_feed_with_the_app_keys() = runBlocking {
        val feed = smallFeed()
        val setup = setup(feed)
        signIn(setup)
        download(setup)
        val qa = setup.engine.state.value.qaDatabases
        assertEquals(List(3) { QaBankStatus.Ready }, qa.banks.map { it.status })
        assertEquals(null, qa.problem)
        assertEquals(feed.values.sumOf { it.size }, qa.entriesDownloaded)
        // Pages of the contract's largest size, from revision 0.
        assertTrue(setup.api.requests.all { it.third == 1_000 })
        assertEquals(0L, setup.api.requests.first { it.first == "smy" }.second)
        listOf("sagarmeinyog-v1", "oceantg-v1", "olp-apk-01-v1", "ces-qa-v1").forEach {
            assertTrue(setup.banks.databaseReady(it), it)
        }

        // Questions, options (in position order) and answers as the feed gave them, found by exact lookup.
        val bank = setup.banks.forName("sagarmeinyog-v1").load()!!
        feed.getValue("smy").take(50).forEach { entry ->
            val saved = bank.module(entry.module)!!.single { it.question == entry.question }
            assertEquals(entry.options.sortedBy { it.position }.map { it.text }, saved.options)
            assertEquals(entry.answers.single().text, saved.answer)
        }
        assertEquals(
            30,
            setup.banks.forName("oceantg-v1").load()!!.let { loaded ->
                (0..6).sumOf {
                    loaded.module("Module $it")?.size
                        ?: 0
                }
            },
        )
        // Every stored key is the one QuestionAnswerText computes from the stored text.
        BundledSQLiteDriver().open(File(folder, "olp.db").absolutePath).use { db ->
            var checked = 0
            db.prepare("SELECT id,question_text,question_key FROM qa_questions").use { row ->
                while (row.step()) {
                    val options = db.prepare(
                        "SELECT option_text FROM qa_options WHERE question_id=? ORDER BY position",
                    ).use { o ->
                        o.bindLong(1, row.getLong(0))
                        buildList { while (o.step()) add(o.getText(0)) }
                    }
                    assertEquals(QuestionAnswerText.questionKey(row.getText(1), options), row.getText(2))
                    checked++
                }
            }
            assertEquals(1_230, checked)
            db.prepare("SELECT answer_text,answer_key,source FROM qa_answers").use { row ->
                while (row.step()) {
                    assertEquals(QuestionAnswerText.answerKey(row.getText(0)), row.getText(1))
                    assertEquals("compass", row.getText(2))
                }
            }
            db.prepare("SELECT value FROM metadata WHERE key='qa_source'").use { row ->
                row.step()
                assertEquals("cosmos", row.getText(0))
            }
        }
        // A second download has nothing to do.
        val before = setup.api.requests.size
        download(setup)
        assertEquals(before, setup.api.requests.size)
        assertTrue(
            folder.listFiles()!!.none {
                it.name.endsWith(".tmp") || it.name.endsWith(".bak") ||
                    it.extension == "json"
            },
        )
    }

    @Test fun an_interrupted_download_leaves_a_consistent_partial_file_and_continues_from_its_cursor() = runBlocking {
        val feed = smallFeed()
        val setup = setup(feed)
        signIn(setup)
        // smy has three pages: the third fails.
        setup.api.failAfterPages = 2
        download(setup)
        val stopped = setup.engine.state.value.qaDatabases
        assertEquals(AmcSyncOutcome.Offline, stopped.problem)
        assertEquals(QaBankStatus.Partial, stopped.banks.single { it.bank == "smy" }.status)
        assertEquals(2_000, stopped.entriesDownloaded)
        assertFalse(setup.banks.databaseReady("sagarmeinyog-v1"))
        // Partial files don't sync: nothing is uploaded or pulled from them until the download finishes.
        // A fresh start continues where it stopped.
        setup.api.failAfterPages = null
        val restarted = setup(feed)
        signIn(restarted)
        download(restarted)
        assertEquals(List(3) { QaBankStatus.Ready }, restarted.engine.state.value.qaDatabases.banks.map { it.status })
        assertEquals(feed.getValue("smy")[1_999].revision, restarted.api.requests.first { it.first == "smy" }.second)
        BundledSQLiteDriver().open(File(folder, "smy.db").absolutePath).use { db ->
            db.prepare("SELECT count(*) FROM qa_questions").use { row ->
                row.step()
                assertEquals(2_500L, row.getLong(0))
            }
        }
    }

    @Test fun a_cancelled_download_resumes_and_finishes() = runBlocking {
        val feed = smallFeed()
        val setup = setup(feed)
        signIn(setup)
        val gate = CompletableDeferred<Unit>()
        setup.api.pageGate = gate
        setup.engine.downloadQaDatabases()
        withTimeout(10_000) { setup.engine.state.first { it.qaDatabases.downloading } }
        setup.engine.cancelQaDownload()
        setup.engine.awaitQaDownload()
        assertTrue(setup.engine.state.value.qaDatabases.cancelled)
        assertFalse(setup.engine.state.value.qaDatabases.downloading)
        assertFalse(setup.banks.databaseReady("sagarmeinyog-v1"))
        setup.api.pageGate = null
        download(setup)
        assertEquals(List(3) { QaBankStatus.Ready }, setup.engine.state.value.qaDatabases.banks.map { it.status })
        assertFalse(setup.engine.state.value.qaDatabases.cancelled)
    }

    @Test fun an_installation_with_its_files_keeps_working_without_a_download() = runBlocking {
        // Files an earlier version seeded from its bundle, in the schema it shipped.
        folder.mkdirs()
        listOf("smy.db", "olp.db", "seagull.db").forEach { name ->
            BundledSQLiteDriver().open(File(folder, name).absolutePath).use { db ->
                listOf(
                    "CREATE TABLE metadata (key TEXT PRIMARY KEY, value TEXT NOT NULL)",
                    "CREATE TABLE qa_questions (id INTEGER PRIMARY KEY, bank_name TEXT NOT NULL, module TEXT NOT NULL, question_text TEXT NOT NULL, question_key TEXT NOT NULL, UNIQUE(bank_name, module, question_key))",
                    "CREATE TABLE qa_options (question_id INTEGER NOT NULL, position INTEGER NOT NULL, option_text TEXT NOT NULL, PRIMARY KEY(question_id, position))",
                    "CREATE TABLE qa_answers (question_id INTEGER NOT NULL, answer_text TEXT NOT NULL, answer_key TEXT NOT NULL, source TEXT NOT NULL CHECK(source IN ('source','learned')), learned_at INTEGER, reviewed_at INTEGER, PRIMARY KEY(question_id, answer_key))",
                ).forEach { sql -> db.prepare(sql).use { it.step() } }
            }
        }
        val setup = setup(smallFeed())
        // Never signed in: routines still use what the files have.
        assertTrue(setup.banks.databaseReady("sagarmeinyog-v1"))
        assertTrue(setup.banks.databaseReady("ces-qa-v1"))
        setup.engine.start()
        signIn(setup)
        assertEquals(List(3) { QaBankStatus.Ready }, setup.engine.state.value.qaDatabases.banks.map { it.status })
        assertTrue(setup.engine.state.value.qaDatabases.needed.isEmpty())
        // Normal sync keeps them up to date, from their own cursor, in normal pages.
        withTimeout(30_000) { setup.engine.state.first { it.lastOutcome != null && !it.syncing } }
        assertEquals(AmcSyncOutcome.Synced, setup.engine.state.value.lastOutcome)
        assertTrue(setup.api.requests.isNotEmpty() && setup.api.requests.all { it.third == 500 })
        BundledSQLiteDriver().open(File(folder, "smy.db").absolutePath).use { db ->
            db.prepare("SELECT value FROM metadata WHERE key='qa_source'").use { row ->
                row.step()
                assertEquals("bundled-legacy", row.getText(0))
            }
        }
        // The download offer has nothing to do.
        val before = setup.api.requests.size
        download(setup)
        assertEquals(before, setup.api.requests.size)
    }

    @Test fun downloading_about_58_thousand_entries_takes_seconds() = runBlocking {
        val feed = mapOf(
            "smy" to entries("smy", "sagarmeinyog-v1", 700),
            "olp" to entries("olp", "olp-apk-01-v1", 24_000) + entries("olp", "oceantg-v1", 500),
            "seagull" to entries("seagull", "ces-qa-v1", 33_000),
        )
        val setup = setup(feed)
        signIn(setup)
        val started = System.nanoTime()
        download(setup)
        val seconds = (System.nanoTime() - started) / 1e9
        val total = feed.values.sumOf { it.size }
        assertEquals(total, setup.engine.state.value.qaDatabases.entriesDownloaded)
        assertEquals(List(3) { QaBankStatus.Ready }, setup.engine.state.value.qaDatabases.banks.map { it.status })
        val size = folder.listFiles()!!.filter { it.extension == "db" }.sumOf { it.length() }
        println(
            "QA_DOWNLOAD_TIMING entries=$total pages=${setup.api.requests.size} seconds=${"%.1f".format(
                seconds,
            )} bytes=$size",
        )
        assertTrue(seconds < 300, "Took $seconds s")
    }
}
