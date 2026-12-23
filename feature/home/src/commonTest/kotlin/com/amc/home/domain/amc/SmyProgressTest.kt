package com.amc.home.domain.amc

import com.amc.autopilot.database.room.learning.LearningAccount
import com.amc.autopilot.database.room.learning.LearningRecord
import com.amc.autopilot.network.AmcApi
import com.amc.autopilot.network.AmcApiException
import com.amc.autopilot.network.AmcCredentials
import com.amc.autopilot.network.AmcEntriesPage
import com.amc.autopilot.network.AmcEntry
import com.amc.autopilot.network.AmcQaStore
import com.amc.autopilot.network.AmcSession
import com.amc.autopilot.network.AmcSmyModule
import com.amc.autopilot.network.AmcSmyProfile
import com.amc.autopilot.network.AmcSubmission
import com.amc.autopilot.network.AmcSubmissionResult
import com.amc.autopilot.network.AmcUser
import com.amc.home.domain.CourseProgressRepository
import com.amc.home.domain.NoCourseCertificateStore
import com.amc.persistence.preferences.SecurePreferencesStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestResult
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** SMY progress for AMC (08_SMY_PROGRESS_API.md): the summary, and when the sync engine sends it. */
@OptIn(ExperimentalCoroutinesApi::class)
class SmyProgressTest {
    private val anu = LearningAccount("sagarmeinyog:anu", "Anu", 1_796_000_000_000)

    private fun record(
        course: String,
        kind: String,
        status: String,
        key: String,
        score: Double? = null,
        account: String = anu.key,
    ) = LearningRecord(
        account, key, course, kind, "title $key", status, score,
        details = "Attempt Number: " +
            "3\ndurationMillis=90000",
        observedAt = 1_795_000_000_000,
    )

    private val records = listOf(
        record("Emotional Wellness", "lesson", "completed", "l1"),
        record("Emotional Wellness", "lesson", "completed", "l2"),
        record("Emotional Wellness", "lesson", "incomplete", "l3"),
        record("Emotional Wellness", "quiz", "passed", "q1", 100.0),
        record("Emotional Wellness", "quiz", "completed", "q2"),
        record("Emotional Wellness", "quiz", "failed", "q3"),
        record("Emotional Wellness", "assessment", "failed", "a1", 40.0),
        record("Emotional Wellness", "assessment", "passed", "a2", 90.0),
        record("Emotional Wellness", "assessment", "unsubmitted", "a3", 0.0),
        // Every video done by the module page, with no lesson rows yet.
        record("Physical Wellness", "module-videos", "completed", "v1"),
        record("Physical Wellness", "assessment", "unsubmitted", "a4"),
        // Not an SMY module, and not a kind the summary reads.
        record("94c24394-6bd5-ea11-b826-00505682a06a", "dgs-study", "stopped", "d1"),
        record("Spiritual Wellness", "profile-use", "selected", "p1"),
    )

    @Test fun given_records_then_each_module_with_records_is_summarised_and_nothing_else() {
        val profile = smyProfileSummary(anu, records) { it.module == "Emotional Wellness" }!!
        assertEquals("sagarmeinyog:anu", profile.profileKey)
        assertEquals("Anu", profile.displayName)
        assertEquals("2026-11-30T00:53:20Z", profile.checkedAt)
        assertEquals(listOf("Emotional Wellness", "Physical Wellness"), profile.modules.map { it.module })
        assertEquals(
            AmcSmyModule(
                "Emotional Wellness", 2, 16, 2, 3, assessmentPassed = true,
                assessmentBestScore =
                90.0,
                certificateSaved = true,
                assessmentAttempts = 3,
            ),
            profile.modules[0],
        )
        assertEquals(
            AmcSmyModule(
                "Physical Wellness", 24, 24, 0, 0, assessmentPassed = false,
                assessmentBestScore =
                null,
                certificateSaved = false,
                assessmentAttempts = 1,
            ),
            profile.modules[1],
        )
    }

    @Test fun given_the_module_page_counts_and_learned_answers_then_the_real_totals_are_sent() {
        fun counts(total: Int, done: Int, quizzes: Int, at: Long) = LearningRecord(
            anu.key,
            "module-counts:/dashboard/courses/1",
            "Module 1: Emotional Wellness",
            "module-counts",
            "Module counts",
            "completed",
            details = "/dashboard/courses/1\nvideosTotal=$total\nvideosCompleted=$done\nquizzesTotal=$quizzes",
            observedAt = at,
        )
        val rows = listOf(
            counts(12, 4, 3, 1_795_000_000_000),
            counts(12, 7, 3, 1_795_000_100_000),
            record("Emotional Wellness", "lesson", "completed", "l1"),
            record("Emotional Wellness", "quiz", "completed", "q1"),
            record("Emotional Wellness", "quiz-learned", "completed", "quiz-learned:k1"),
            record("Emotional Wellness", "quiz-learned", "completed", "quiz-learned:k2"),
            record("Emotional Wellness", "assessment", "failed", "a1", 40.0),
        )
        val module = smyProfileSummary(anu, rows) { false }!!.modules.single()
        assertEquals(
            AmcSmyModule(
                "Emotional Wellness", 7, 16, 1, 3, assessmentPassed = false, assessmentBestScore = 40.0,
                certificateSaved = false, quizAnswersLearned = 2, assessmentAttempts = 1,
            ),
            module,
        )
    }

    @Test fun the_catalogue_has_172_videos() = assertEquals(172, com.amc.home.domain.SMY_MODULE_VIDEOS.values.sum())

    @Test fun given_a_title_that_contains_the_module_then_it_counts_for_that_module() {
        assertEquals("Emotional Wellness", smyModuleOf("Module 1: Emotional Wellness"))
        assertEquals("Social Wellness", smyModuleOf("  social   wellness "))
        assertNull(smyModuleOf("Course Assessment"))
    }

    @Test fun given_an_old_check_time_then_newer_progress_still_wins() {
        val profile = smyProfileSummary(anu.copy(checkedAt = 1_000), records) { false }!!
        assertEquals("2026-11-18T11:06:40Z", profile.checkedAt)
    }

    @Test fun given_a_dgs_profile_or_one_without_smy_records_then_there_is_no_summary() {
        assertNull(smyProfileSummary(LearningAccount("dgs:94c24394", "D", 1), records) { false })
        assertNull(
            smyProfileSummary(
                anu,
                records.filter {
                    it.kind == "dgs-study" || it.kind == "profile-use"
                },
            ) { false },
        )
    }

    @Test fun given_no_check_time_then_the_newest_record_time_is_used() {
        val profile = smyProfileSummary(anu.copy(checkedAt = 0), records) { false }!!
        assertEquals("2026-11-18T11:06:40Z", profile.checkedAt)
    }

    @Test fun given_a_summary_then_its_fingerprint_changes_only_with_its_content() {
        val one = smyProfileSummary(anu, records) { false }!!
        assertEquals(one.fingerprint, smyProfileSummary(anu, records) { false }!!.fingerprint)
        val more = smyProfileSummary(anu, records + record("Emotional Wellness", "lesson", "completed", "l4")) {
            false
        }!!
        assertTrue(one.fingerprint != more.fingerprint)
    }

    // --- The sync engine ------------------------------------------------------------------------------------------

    private class Credentials : SecurePreferencesStore<AmcCredentials> {
        val value = MutableStateFlow<AmcCredentials?>(null)
        override val data = value
        override suspend fun save(value: AmcCredentials) {
            this.value.value = value
        }
        override suspend fun clear() {
            value.value = null
        }
    }

    private class Api : AmcApi {
        val sent = mutableListOf<List<AmcSmyProfile>>()
        val failures = ArrayDeque<AmcApiException>()
        override suspend fun login(
            email: String,
            password: String,
            deviceName: String,
            machineId: String,
            platform: String,
        ) = AmcSession("access-1", 900, "refresh-1", null, AmcUser("u1", "Rita"))
        override suspend fun refresh(refreshToken: String) =
            AmcSession("access-1", 900, "refresh-1", null, AmcUser("u1", "Rita"))
        override suspend fun logout(refreshToken: String) = Unit
        override suspend fun entries(accessToken: String, bank: String, after: Long, limit: Int) =
            AmcEntriesPage(emptyList(), after, false)
        override suspend fun submit(accessToken: String, bank: String, submissions: List<AmcSubmission>) =
            emptyList<AmcSubmissionResult>()
        override suspend fun uploadRun(accessToken: String, body: String) = "stored"
        override suspend fun sendSmyProgress(accessToken: String, profiles: List<AmcSmyProfile>): Int {
            failures.removeFirstOrNull()?.let { throw it }
            sent += profiles
            return profiles.size
        }
    }

    private object NoBanks : AmcQaStore {
        override val banks = emptyList<String>()
        override suspend fun lastRevision(bank: String): Long? = null
        override suspend fun apply(bank: String, entries: List<AmcEntry>, nextAfter: Long) = false
        override suspend fun pending(bank: String, limit: Int): List<AmcSubmission>? = null
        override suspend fun markSubmitted(bank: String, statuses: Map<String, String>) = false
        override suspend fun pendingCount() = 0
    }

    private object Machine : MachineIdentifierSource {
        override val platform = "macos"
        override fun rawIdentifier() = "TEST-PLATFORM-UUID"
    }

    private class Progress(var stored: Map<LearningAccount, List<LearningRecord>>) : CourseProgressRepository {
        override val available = true
        override fun accounts() = flowOf(stored.keys.toList())
        override suspend fun records(account: String) = stored.entries.first { it.key.key == account }.value
        override suspend fun save(account: LearningAccount, records: List<LearningRecord>) {
            stored =
                stored + (account to records)
        }
    }

    private inner class Setup(test: TestScope) {
        val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(test.testScheduler))
        val api = Api()
        val progress = Progress(
            mapOf(
                anu to records,
                LearningAccount("dgs:94c24394", "D", 1) to
                    listOf(record("94c24394", "dgs-study", "stopped", "d1", account = "dgs:94c24394")),
            ),
        )
        val sentStore = MemorySmyProgressSentStore()
        val logs = mutableListOf<String>()
        val engine =
            AmcSyncEngine(
                api, NoBanks, Credentials(), scope, now = {
                    test.testScheduler.currentTime
                }, deviceName = "AutoPilot on test",
                log = { logs += it }, debounceMillis = 1_000, machine = Machine,
                smyProgress = RepositorySmyProgressOutbox(progress, NoCourseCertificateStore, sentStore),
            )
    }

    private fun syncTest(block: suspend TestScope.(Setup) -> Unit): TestResult = runTest {
        val setup = Setup(this)
        try {
            block(setup)
        } finally {
            setup.scope.cancel()
        }
    }

    @Test fun given_signed_in_when_syncing_then_each_smy_profile_is_sent_once_and_never_dgs() = syncTest { setup ->
        setup.engine.start()
        setup.engine.signIn("rita@example.com", "test-password")
        advanceUntilIdle()
        assertEquals(listOf(listOf("sagarmeinyog:anu")), setup.api.sent.map { batch -> batch.map { it.profileKey } })
        // Unchanged progress is not sent again.
        setup.engine.syncNow()
        advanceUntilIdle()
        assertEquals(1, setup.api.sent.size)
        assertTrue(setup.logs.none { "test-password" in it || "access-1" in it })
    }

    @Test
    fun given_progress_saved_when_signed_in_then_the_changed_profile_is_sent_after_the_debounce() = syncTest { setup ->
        setup.engine.start()
        setup.engine.signIn("rita@example.com", "test-password")
        advanceUntilIdle()
        setup.progress.save(anu, records + record("Physical Wellness", "assessment", "passed", "a5", 80.0))
        setup.engine.smyProgressChanged()
        advanceTimeBy(500)
        assertEquals(1, setup.api.sent.size)
        advanceUntilIdle()
        assertEquals(2, setup.api.sent.size)
        assertEquals(
            true,
            setup.api.sent.last().single().modules.single {
                it.module == "Physical Wellness"
            }.assessmentPassed,
        )
    }

    @Test fun given_amc_unreachable_when_sending_then_it_is_sent_on_a_later_sync() = syncTest { setup ->
        setup.api.failures += AmcApiException.Offline()
        setup.engine.start()
        setup.engine.signIn("rita@example.com", "test-password")
        advanceUntilIdle()
        assertTrue(setup.api.sent.isEmpty())
        assertTrue(setup.sentStore.read().isEmpty())
        setup.engine.syncNow()
        advanceUntilIdle()
        assertEquals(1, setup.api.sent.size)
        assertEquals(setOf("sagarmeinyog:anu"), setup.sentStore.read().keys)
    }

    @Test fun given_more_than_twenty_profiles_then_they_go_in_requests_of_twenty() = syncTest { setup ->
        setup.progress.stored = (1..45).associate { n ->
            val account = LearningAccount("sagarmeinyog:p$n", "P$n", 1_796_000_000_000)
            account to listOf(record("Social Wellness", "lesson", "completed", "l$n", account = account.key))
        }
        setup.engine.start()
        setup.engine.signIn("rita@example.com", "test-password")
        advanceUntilIdle()
        assertEquals(listOf(20, 20, 5), setup.api.sent.map { it.size })
    }

    @Test fun given_signed_out_when_progress_is_saved_then_nothing_is_sent() = syncTest { setup ->
        setup.engine.start()
        setup.engine.smyProgressChanged()
        advanceUntilIdle()
        assertTrue(setup.api.sent.isEmpty())
    }
}
