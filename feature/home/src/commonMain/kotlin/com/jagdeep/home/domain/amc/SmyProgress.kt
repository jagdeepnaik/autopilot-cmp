package com.jagdeep.home.domain.amc

import com.jagdeep.home.domain.CourseAnswerBank
import com.jagdeep.home.domain.CourseCertificateStore
import com.jagdeep.home.domain.CourseCertificateTarget
import com.jagdeep.home.domain.CourseProgressRepository
import com.jagdeep.home.domain.NoCourseCertificateStore
import com.jagdeep.home.domain.NoCourseProgressRepository
import com.jagdeep.home.domain.SAGAR_MEIN_YOG_MODULES
import com.jagdeep.home.domain.SMY_MODULE_VIDEOS
import com.jagdeep.home.domain.Sha256
import com.jagdeep.persistence.room.learning.LearningAccount
import com.jagdeep.persistence.room.learning.LearningRecord
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable

/**
 * Sagar Mein Yog progress for AMC (private/docs/shared/08_SMY_PROGRESS_API.md; owner decision, 1 December 2026):
 * a summary per module of each SMY profile, nothing else. Never sent: page text, attempt details, certificate files,
 * time spent, the course site's sign-in, or any other routine's records (DGS included).
 */
@Serializable data class AmcSmyModule(
    val module: String,
    val videosCompleted: Int,
    val videosTotal: Int,
    val quizzesCompleted: Int,
    val quizzesTotal: Int,
    val assessmentPassed: Boolean,
    val assessmentBestScore: Double?,
    val certificateSaved: Boolean,
    /** Quiz answers this module's quizzes taught or corrected (owner decision, 2 December 2026). */
    val quizAnswersLearned: Int = 0,
    /** Assessment attempts whose result page this computer saw. */
    val assessmentAttempts: Int = 0,
)

/** [profileKey] is this app's key for the profile (`sagarmeinyog:<normalised name>`); AMC keeps only its hash. */
@Serializable data class AmcSmyProfile(
    val profileKey: String,
    val displayName: String,
    val checkedAt: String,
    val modules: List<AmcSmyModule>,
) {
    /** What decides whether it must be sent again: everything but nothing secret (there is nothing secret in it). */
    val fingerprint: String get() = Sha256.hex(
        (listOf(profileKey, displayName, checkedAt) + modules.map {
            "${it.module}|${it.videosCompleted}/${it.videosTotal}|${it.quizzesCompleted}/${it.quizzesTotal}|" +
                "${it.assessmentPassed}|${it.assessmentBestScore}|${it.certificateSaved}|${it.quizAnswersLearned}|${it.assessmentAttempts}"
        }).joinToString("\n").encodeToByteArray(),
    )
}

/** The contract's largest request. */
const val SMY_PROFILES_PER_REQUEST = 20

/** The contract's limit for counts; more is never sent. */
private const val COUNT_MAX = 500

internal const val SMY_ACCOUNT_PREFIX = "sagarmeinyog:"

/**
 * Builds one profile's summary from its stored records, or null when it has no SMY module records. Per module (only
 * modules with at least one record; a record belongs to the catalogue module its title names, see [smyModuleOf]):
 * - videos: of the module's videos ([SMY_MODULE_VIDEOS]; more if its page ever shows more), the ones its page shows
 *   finished (`module-counts`), never fewer than the lessons this computer watched; a "module videos completed" record
 *   counts as all done;
 * - quizzes: completed of the module's quizzes (the page's quiz count, never fewer than the quizzes completed), and the
 *   quiz answers learned or corrected from the site's feedback;
 * - the assessment: passed when any attempt passed, the best score of any attempt, and the attempts seen;
 * - the certificate saved when this computer has it.
 */
fun smyProfileSummary(
    account: LearningAccount,
    records: List<LearningRecord>,
    hasCertificate: (CourseCertificateTarget) -> Boolean,
): AmcSmyProfile? {
    if (!account.key.startsWith(SMY_ACCOUNT_PREFIX) || account.displayName.isBlank()) return null
    val modules = smyModules(records) { module -> hasCertificate(CourseCertificateTarget(account.displayName, module)) }
    if (modules.isEmpty()) return null
    // The newest record: an old progress check's time must never hide newer progress (AMC keeps the newest).
    val checkedAt = maxOf(account.checkedAt, records.maxOf { it.observedAt })
    return AmcSmyProfile(
        profileKey = account.key.take(300),
        displayName = com.jagdeep.home.domain.shownSmyName(account.displayName).take(200),
        checkedAt = kotlin.time.Instant.fromEpochMilliseconds(checkedAt).toString(),
        modules = modules,
    )
}

/** Each catalogue module that has records, with its counts (the rules on [smyProfileSummary]). */
fun smyModules(records: List<LearningRecord>, hasCertificate: (String) -> Boolean = { false }): List<AmcSmyModule> {
    val byModule = records.filter { it.kind in MODULE_KINDS }.groupBy { smyModuleOf(it.course) }
    return SAGAR_MEIN_YOG_MODULES.mapNotNull { module ->
        val own = byModule[module].orEmpty()
        if (own.isEmpty()) return@mapNotNull null
        val counts = own.filter { it.kind == "module-counts" }.maxByOrNull { it.observedAt }?.details.orEmpty()
        val lessons = own.filter { it.kind == "lesson" }
        val videosAllDone = own.any { it.kind == "module-videos" && it.status == "completed" }
        val videosTotal = maxOf(detailCount(counts, "videosTotal"), lessons.size, SMY_MODULE_VIDEOS.getValue(module))
        var videosCompleted = maxOf(detailCount(counts, "videosCompleted"), lessons.count { it.status == "completed" })
        if (videosAllDone) {
            // The module page said every video is done: the lesson rows may be older than that.
            videosCompleted = videosTotal
        }
        val quizzes = own.filter { it.kind == "quiz" }
        val quizzesCompleted = quizzes.count { it.status in DONE_QUIZ }
        val assessments = own.filter { it.kind == "assessment" }
        val passed = assessments.any { it.status == "passed" }
        AmcSmyModule(
            module = module,
            videosCompleted = videosCompleted.coerceAtMost(videosTotal).coerceAtMost(COUNT_MAX),
            videosTotal = videosTotal.coerceAtMost(COUNT_MAX),
            quizzesCompleted = quizzesCompleted.coerceAtMost(COUNT_MAX),
            quizzesTotal = maxOf(detailCount(counts, "quizzesTotal"), quizzes.size).coerceAtMost(COUNT_MAX),
            assessmentPassed = passed,
            assessmentBestScore = assessments.mapNotNull { it.score }.filter { it.isFinite() }.maxOrNull()?.coerceIn(0.0, 100.0),
            certificateSaved = passed && hasCertificate(module),
            quizAnswersLearned = own.count { it.kind == "quiz-learned" }.coerceAtMost(COUNT_MAX),
            assessmentAttempts = assessments.size.coerceAtMost(COUNT_MAX),
        )
    }
}

private val MODULE_KINDS = setOf("lesson", "module-videos", "module-counts", "quiz", "quiz-learned", "assessment")

/** A `name=number` line of a record's details; 0 when absent. */
private fun detailCount(details: String, name: String): Int =
    Regex("(?:^|\\n)$name=([0-9]+)").find(details)?.groupValues?.get(1)?.toIntOrNull() ?: 0

/**
 * The catalogue module a record's title names: the same title, or one that contains it, such as "Module 1: Emotional
 * Wellness". Null when it names none (or more than one).
 */
fun smyModuleOf(title: String): String? {
    val normalized = CourseAnswerBank.normalize(title)
    SAGAR_MEIN_YOG_MODULES.firstOrNull { CourseAnswerBank.normalize(it) == normalized }?.let { return it }
    return SAGAR_MEIN_YOG_MODULES.filter { normalized.contains(CourseAnswerBank.normalize(it)) }.singleOrNull()
}
private val DONE_QUIZ = setOf("completed", "passed")

/** What the sync engine sends, and what it remembers was sent (a fingerprint per profile key). */
interface SmyProgressOutbox {
    /** Every SMY profile's current summary. */
    suspend fun profiles(): List<AmcSmyProfile>
    suspend fun sentFingerprints(): Map<String, String>
    suspend fun markSent(fingerprints: Map<String, String>)
}

object NoSmyProgressOutbox : SmyProgressOutbox {
    override suspend fun profiles() = emptyList<AmcSmyProfile>()
    override suspend fun sentFingerprints() = emptyMap<String, String>()
    override suspend fun markSent(fingerprints: Map<String, String>) = Unit
}

/** Where the fingerprints of what was sent are kept between starts (a small file on desktop). */
interface SmyProgressSentStore {
    suspend fun read(): Map<String, String>
    suspend fun write(fingerprints: Map<String, String>)
}

class MemorySmyProgressSentStore : SmyProgressSentStore {
    private var saved = emptyMap<String, String>()
    override suspend fun read() = saved
    override suspend fun write(fingerprints: Map<String, String>) { saved = fingerprints }
}

/** Reads the profiles from the course progress store and the certificates from this computer. */
class RepositorySmyProgressOutbox(
    private val repository: CourseProgressRepository,
    private val certificates: CourseCertificateStore,
    private val sent: SmyProgressSentStore,
) : SmyProgressOutbox {
    override suspend fun profiles(): List<AmcSmyProfile> {
        if (!repository.available) return emptyList()
        return repository.accounts().first()
            .filter { it.key.startsWith(SMY_ACCOUNT_PREFIX) }
            .sortedBy { it.key }
            .mapNotNull { account -> smyProfileSummary(account, repository.records(account.key), certificates::hasCertificate) }
    }

    override suspend fun sentFingerprints() = sent.read()

    override suspend fun markSent(fingerprints: Map<String, String>) = sent.write(sent.read() + fingerprints)
}

/** What the platform needs to send SMY progress: the store, the certificates and a signal after each save. */
class SmyProgressSource(
    val repository: CourseProgressRepository,
    val certificates: CourseCertificateStore,
    /** Emits after progress was saved (a check or refresh finished). */
    val saved: Flow<Unit>,
) {
    companion object {
        val None = SmyProgressSource(NoCourseProgressRepository, NoCourseCertificateStore, emptyFlow())
    }
}

/** The course progress store, telling [smySaved] after each save of an SMY profile (a check or refresh finished). */
class NotifyingCourseProgressRepository(private val inner: CourseProgressRepository) : CourseProgressRepository by inner {
    private val saves = kotlinx.coroutines.flow.MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val smySaved: Flow<Unit> = saves

    override suspend fun save(account: LearningAccount, records: List<LearningRecord>) {
        inner.save(account, records)
        if (account.key.startsWith(SMY_ACCOUNT_PREFIX)) saves.tryEmit(Unit)
    }
}
