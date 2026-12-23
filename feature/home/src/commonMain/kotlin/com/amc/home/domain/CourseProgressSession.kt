package com.amc.home.domain

import com.amc.autopilot.database.room.learning.LearningAccount
import com.amc.autopilot.database.room.learning.LearningRecord
import kotlinx.coroutines.flow.first

/** Serial snapshot consumer. A complete, validated import must be durable before navigation resumes. */
internal class CourseProgressSession(
    private val repository: CourseProgressRepository,
    private val token: String,
    private val wait: Long,
) {
    val blocksActions get() = fatal || profile == null || request != null
    val isChecking get() = profile == null || request != null || fatal
    val needsProfileSelection get() = profile == null && !fatal && request == null
    var request: ProgressProfileRequest? = null
        private set
    var summary: CourseProgressSummary? = null
        private set
    var hasLocalChanges = false
        private set
    var action: CourseAction? = null
        private set
    var detail = "Looking for an open Sagar Mein Yog page in Chrome."
        private set
    private var profile: LearningAccount? = null
    private var phase = "check"
    private var sequence = 1_000_000_000L
    private var pendingAt = 0L
    private var nextAt = 0L
    private var expectedPage = 1
    private var totalPages = 0
    private var totalRows = 0
    private var sizeChecked = false
    private var sizeOpenAttempts = 0
    private var sizeTarget: Int? = null
    private var scanSize: Int? = null
    private val collected = mutableListOf<Map<String, String>>()
    private var profilesPrepared = false
    private var detectedProfileName: String? = null
    private var deferredVerification = false
    private var lessonDigest = ""
    private var fatal = false
    private fun learningRecords(rows: List<LearningRecord>) = rows.filter { it.kind != "profile-use" }
    suspend fun prepareProfiles() {
        if (profilesPrepared || fatal) return
        try {
            val profiles = repository.accounts().first().filter { it.key.startsWith("sagarmeinyog:") }
            val lastUsed = profiles.associate { account ->
                account.key to
                    (
                        repository.records(account.key).firstOrNull { it.key == "profile-last-used" }?.observedAt
                            ?: account.checkedAt
                        )
            }
            request = ProgressProfileRequest(
                token = "$token:profile",
                detectedProfileName = detectedProfileName,
                profiles = profiles.sortedWith(
                    compareByDescending<LearningAccount> {
                        lastUsed[it.key] ?: 0
                    }.thenBy { it.displayName.lowercase() },
                ),
                loading = false,
            )
            profilesPrepared = true
        } catch (
            cancelled: kotlinx.coroutines.CancellationException,
        ) {
            throw cancelled
        } catch (
            _: Exception,
        ) {
            fatal = true
            request = null
            detail = "Couldn't load saved profiles. Restart AutoPilot."
        }
    }

    /**
     * The extension can read the signed-in account from normal course/dashboard pages.
     * Assessment pages omit it, so retain the first valid value for this run and never
     * replace a choice the user has already confirmed.
     */
    fun observeProfileName(rawName: String?) {
        if (profile != null || detectedProfileName != null) return
        val name = rawName?.let(::withoutAvatarInitials)?.takeIf { it.isNotBlank() && it.length <= 120 }
            ?.takeUnless { it.equals("profile", true) || it.equals("account", true) || it.equals("menu", true) }
            ?: return
        detectedProfileName = name
        request = request?.copy(detectedProfileName = name)
        detail = "Signed in as $name. Confirm the profile."
    }
    suspend fun confirm(requestToken: String, localName: String, now: Long = 0): Boolean {
        val current = request?.takeIf { it.token == requestToken && !it.loading } ?: return false
        val name = localName.trim()
        if (name.isEmpty()) return false
        val existing = current.profiles.singleOrNull { it.key == name }
            ?: current.profiles.singleOrNull { it.key == "sagarmeinyog:" + CourseAnswerBank.normalize(name) }
            ?: current.profiles.singleOrNull { sameSmyPerson(it.displayName, name) }
        if (existing == null && name.length > 120) return false
        val selected = existing ?: LearningAccount("sagarmeinyog:" + CourseAnswerBank.normalize(name), name, 0)
        try {
            val rows = repository.records(selected.key)
            repository.save(
                selected,
                listOf(
                    LearningRecord(
                        selected.key,
                        "profile-last-used",
                        "",
                        "profile-use",
                        "Last selected profile",
                        "selected",
                        observedAt = now,
                    ),
                ),
            )
            profile = selected
            summary =
                CourseProgressSummary(selected.key, selected.displayName, selected.checkedAt, learningRecords(rows))
            // Local progress is the source of truth. Never send the browser to the
            // website progress table just because this profile has not been checked.
            phase = "ready"
            request = null
            detail = "Using progress profile ${shownSmyName(selected.displayName)}."
            return true
        } catch (
            cancelled: kotlinx.coroutines.CancellationException,
        ) {
            throw cancelled
        } catch (
            _: Exception,
        ) {
            fatal = true
            detail = "Couldn't save the profile. Check storage and restart."
            return false
        }
    }
    fun requireSync() {
        if (!fatal) {
            phase = "ready"
            detail = profile?.displayName?.let { "Saving progress for ${shownSmyName(it)}." }
                ?: "Progress saves as you go."
        }
    }
    fun acknowledge(id: Long, success: Boolean, now: Long): Boolean {
        if (action?.request != id) return false
        action = null
        if (!success) {
            fatal = true
            detail = "Chrome refused to open progress. Stop and restart."
        }
        nextAt = maxOf(nextAt, now + wait.coerceAtLeast(1000))
        return true
    }
    private fun click(snapshot: CourseSnapshot, id: String?, now: Long, message: String, kind: String = "click") {
        val element =
            snapshot.elements.singleOrNull { it.id == id && it.visible && it.enabled }
                ?: run {
                    detail = message
                    return
                }
        action =
            CourseAction(
                ++sequence,
                snapshot.document,
                element.id,
                kind,
                element.label.takeIf {
                    kind ==
                        "progressPageSize"
                },
            )
        pendingAt = now
        detail = message
    }
    suspend fun capture(snapshot: CourseSnapshot, runner: CourseAutomationSession, now: Long) {
        val account = profile ?: return
        if (fatal || request != null || !snapshot.top) return
        val updates = runner.pendingCompletions.values.toList()
        val records = updates.map { value ->
            LearningRecord(
                account.key,
                value.key,
                value.course,
                value.kind,
                value.title,
                "completed",
                details = buildString {
                    append(value.details)
                    if (value.durationMillis > 0) append("\ndurationMillis=").append(value.durationMillis)
                },
                observedAt = now,
            )
        }.toMutableList()
        val result = snapshot.assessment
        if (result?.result in setOf("passed", "failed") && !result?.module.isNullOrBlank()) {
            val path = snapshot.path.split('/').take(4).joinToString("/")
            val stats = runner.answerStats(result!!.module)
            val details = buildString {
                append(path)
                append("\nscore=").append(result.score ?: "")
                append("\nautomaticAnswers=").append(stats.automatic)
                append("\nmanualAnswers=").append(stats.manual)
                append("\ndurationMillis=").append(runner.assessmentDuration(result.module))
            }
            records.add(
                LearningRecord(
                    account.key, "assessment-result:$path:${snapshot.document}:${result!!.result}",
                    if (result.result ==
                        "failed"
                    ) {
                        failedModuleTitle(result.module)
                    } else {
                        result.module
                    },
                    "assessment", "Course Assessment", result.result!!, score = result.score,
                    details =
                    details,
                    observedAt = now,
                ),
            )
        }
        val previous = summary?.records.orEmpty().associateBy { it.key }
        val changed = records.filter { row ->
            previous[row.key]?.let {
                it.status == row.status &&
                    it.details == row.details &&
                    it.course == row.course
            } !=
                true
        }
        if (changed.isEmpty()) {
            updates.forEach { runner.pendingCompletions.remove(it.key) }
            return
        }
        try {
            repository.save(account, changed)
            hasLocalChanges = true
            summary =
                CourseProgressSummary(
                    account.key,
                    account.displayName,
                    account.checkedAt,
                    learningRecords(repository.records(account.key)),
                )
            updates.forEach { runner.pendingCompletions.remove(it.key) }
        } catch (
            cancelled: kotlinx.coroutines.CancellationException,
        ) {
            throw cancelled
        } catch (_: Exception) {
            fatal = true
            action = null
            detail =
                "Couldn't save progress. Check storage and restart."
        }
    }

    suspend fun process(snapshot: CourseSnapshot, now: Long, learningActionPending: Boolean = false): Boolean {
        // Progress is recorded from the live course snapshots in capture(). The
        // website's /dashboard/progress table is not authoritative and can contain
        // rows the extension cannot safely classify, so it must never block course
        // playback or certificate handling.
        if (fatal) return true
        if (request != null) prepareProfiles()
        if (fatal) return true
        if (request != null) return true
        return false
        /*
        if (!snapshot.top) return phase != "ready"
        if (fatal) return true
        if (snapshot.session != token || !snapshot.ready || snapshot.truncated) { identityMissing = true; detail = "Waiting for the page to load."; return true }
        prepareProfiles()
        if (fatal) return true
        if (profile == null) {
            detail = "Choose the profile for the Chrome account."
            return true
        }
        identityMissing = false
        if (learningActionPending) return false
        if (action != null) {
            if (now - pendingAt > 15_000) { fatal = true; action = null; detail = "Progress page didn't open. Stop and restart." }
            return true
        }
        if (now < nextAt && phase != "ready") return true
        val account = profile!!
        val isProgress = snapshot.path.trimEnd('/') == "/dashboard/progress"
        // A selected local profile is sufficient on test pages, which omit the account header.
        // Defer the initial website import instead of navigating away from an active attempt.
        // Keep any assessment page in place during the initial profile handoff. Besides an
        // active attempt, a completed result page can require its certificate to be downloaded
        // before it is safe to navigate away to website progress.
        if (phase != "ready" && snapshot.assessment != null) {
            phase = "ready"
            deferredVerification = true
        }
        if (deferredVerification && snapshot.assessment == null && snapshot.path in setOf("/dashboard", "/dashboard/courses", "/dashboard/progress")) {
            deferredVerification = false
            requireSync()
        }
        if (phase == "leaving" && !isProgress) phase = "ready"
        if (phase == "leaving") { detail = "Waiting for the course dashboard."; return true }
        if (phase == "ready" && !isProgress) {
            val rows = snapshot.elements.filter { it.label.trim().lowercase() in setOf("watch video", "rewatch video", "resume video") }
            if (rows.isNotEmpty() && snapshot.path.startsWith("/dashboard/courses/")) {
                val course = snapshot.elements.firstOrNull { it.href == snapshot.path }?.label ?: snapshot.path
                val chapter = snapshot.elements.firstOrNull { it.expanded == true && Regex("^\\s*\\d+\\.\\d+|chapter",RegexOption.IGNORE_CASE).containsMatchIn(it.label) }?.label
                    ?.replace(Regex("(?i)not started|in progress|not completed|completed|\\d+\\s*%"), "")?.trim().orEmpty()
                val observations = rows.map { row ->
                    val key = row.href ?: row.context.replace(Regex("(?i)not started|in progress|not completed|completed|rewatch video|resume video|watch video"), "").trim()
                    val done = row.label.equals("Rewatch video", true) || Regex("(?i)completed").containsMatchIn(row.context) && !Regex("(?i)not completed|not started|in progress").containsMatchIn(row.context)
                    LearningRecord(account.key,"lesson:${snapshot.path}:$chapter:$key",course,"lesson",row.context.take(1000),if(done) "completed" else "incomplete",details = row.href.orEmpty(),observedAt = now)
                }
                val digest = observations.joinToString { it.key + it.status }
                if (digest != lessonDigest) {
                    try {
                        val previous = summary?.records.orEmpty().associateBy { it.key }
                        val safe = observations.filterNot { previous[it.key]?.status == "completed" && it.status != "completed" }
                        repository.save(profile!!, safe)
                        summary = CourseProgressSummary(account.key, account.displayName, profile!!.checkedAt, learningRecords(repository.records(account.key)))
                        lessonDigest = digest
                    }
                    catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                    catch (_: Exception) { detail = "Couldn't save lesson progress. Check storage and restart."; fatal = true; return true }
                }
            }
            return false
        }
        if (!isProgress) {
            click(snapshot, snapshot.elements.firstOrNull { it.href == "/dashboard/progress" }?.id, now, "Opening Your Progress.")
            return true
        }
        if (phase == "ready") requireSync()
        val table = snapshot.progress
        if (table == null || !table.ready || table.error != null) {
            val retry = snapshot.elements.firstOrNull { it.tag == "button" && it.label.equals("Try again",true) && it.visible && it.enabled }
            if (retry != null && table?.error != null) {
                requireSync()
                click(snapshot,retry.id,now,"Progress didn't load. Retrying.")
                nextAt = now + wait.coerceAtLeast(10000)
            } else detail = table?.error ?: "Waiting for the progress table."
            return true
        }
        if (!table.unfiltered) { detail = "In Your Progress, choose All Time and clear filters."; return true }
        if (table.page !in 1..table.pages.coerceAtLeast(1) || table.pages > 2000 || table.total !in 0..20000) {
            detail = "Progress page layout not recognised."; return true
        }
        if (phase == "return") {
            click(snapshot, snapshot.elements.firstOrNull { it.href == "/dashboard" }?.id, now, "Progress saved for ${shownSmyName(account.displayName)}. Returning to courses.")
            phase = "leaving"
            return true
        }
        if (!sizeChecked && table.pageSizeControl != null) {
            if (sizeTarget != null) {
                if (table.pageSize != sizeTarget || table.pageSizeOpen) {
                    detail = "Waiting for $sizeTarget rows per page to load."; return true
                }
                sizeChecked = true
            } else if (table.pageSizeOpen) {
                val choices = table.pageSizeOptions.filter { choice ->
                    choice.value in 1..20000 && snapshot.elements.any { it.id == choice.id && it.visible && it.enabled }
                }
                val maximum = choices.maxByOrNull { it.value }
                if (maximum == null || choices.count { it.value == maximum.value } != 1) {
                    detail = "Rows per page unclear. Check it in Chrome."; return true
                }
                sizeTarget = maximum.value
                click(snapshot,maximum.id,now,"Showing ${maximum.value} rows per page.",kind="progressPageSize")
                return true
            } else if (sizeOpenAttempts < 3) {
                sizeOpenAttempts++
                click(snapshot,table.pageSizeControl,now,"Checking Rows per page.",kind="progressPageSize")
                return true
            } else {
                fatal = true
                detail = "Rows per page failed three times. Check Chrome and restart."
                return true
            }
        }
        if (scanSize != null && table.pageSize != scanSize) { requireSync(); detail = "Page size changed. Restarting the progress check."; return true }
        if (totalPages == 0) scanSize = table.pageSize
        if (expectedPage == 1 && table.page != 1) { click(snapshot,table.first,now,"Opening progress page 1."); return true }
        if (table.page != expectedPage) { detail = "Waiting for progress page $expectedPage."; return true }
        if (totalPages == 0) { totalPages = table.pages; totalRows = table.total }
        if (table.pages != totalPages || table.total != totalRows) { requireSync(); detail = "Progress changed. Checking again from page 1."; return true }
        if (assessmentRecords(account.key, table.rows, now) == null) { detail = "Progress has unrecognised rows. Nothing saved."; return true }
        collected.addAll(table.rows)
        if (table.page < table.pages) {
            if (table.next == null) { collected.clear(); fatal = true; detail = "Progress pages incomplete. Stop and restart."; return true }
            expectedPage++
            click(snapshot,table.next,now,"Reading progress page ${table.page} of ${table.pages} for ${shownSmyName(account.displayName)}.")
            return true
        }
        if (collected.size != totalRows) { fatal = true; detail = "Progress rows changed. Stop and restart."; return true }
        val records = assessmentRecords(account.key,collected,now) ?: return true
        try {
            val checked = account.copy(checkedAt = now)
            repository.save(checked, records)
            hasLocalChanges = false
            summary = CourseProgressSummary(account.key,account.displayName,now,learningRecords(repository.records(account.key)))
            profile = checked
            phase = "return"
            detail = "Saved ${records.size} assessment and quiz attempts for ${shownSmyName(account.displayName)}."
        } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
        catch (_: Exception) { fatal = true; detail = "Couldn't save progress. Check storage and restart." }
        return true
         */
    }
}

/**
 * The SMY account button shows an avatar with the name's initials next to the name ("JN Jagdeep Naik"); the profile
 * takes the name only (owner request, 3 December 2026). An older extension still sends the initials, so the app
 * drops them too.
 */
internal fun withoutAvatarInitials(raw: String): String {
    val words = raw.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.toMutableList()

    // The avatar's letters (owner report, 4 December 2026: "SH Syed Hussain Askar"): 1 to 3 capitals that are the
    // first letters of the name's words in order, starting with the first word's ("S", "SH", "SA", "SHA"), or the
    // first word's first two letters ("SY").
    fun initials(word: String, rest: List<String>): Boolean {
        if (rest.isEmpty() || !Regex("[A-Z]{1,3}").matches(word)) return false
        val first = rest.map { it.first().uppercaseChar() }
        if (word.length == 2 && rest.first().length > 1 && rest.first().take(2).uppercase() == word) return true
        if (word.first() != first.first()) return false
        var at = 1
        for (letter in word.drop(1)) {
            while (at < first.size && first[at] != letter) at++
            if (at == first.size) return false
            at++
        }
        return true
    }
    if (words.size > 1 && initials(words.first(), words.drop(1))) words.removeAt(0)
    if (words.size > 1 && initials(words.last(), words.dropLast(1))) words.removeAt(words.lastIndex)
    return words.joinToString(" ")
}

/**
 * A Sagar Mein Yog profile's name as shown: without the avatar's letters that profiles saved before 4 December 2026 can
 * still carry ("SH Syed Hussain Askar"). The stored name stays as it is: it names the profile's certificate folder.
 */
fun shownSmyName(stored: String): String = withoutAvatarInitials(stored).ifBlank { stored.trim() }

/** A stored profile is the person the page shows, whether or not either name has the avatar's letters. */
internal fun sameSmyPerson(stored: String, shown: String) =
    CourseAnswerBank.normalize(shownSmyName(stored)) == CourseAnswerBank.normalize(shownSmyName(shown))
