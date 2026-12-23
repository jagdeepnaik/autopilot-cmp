package com.amc.settings.ui.util

import com.amc.shared.amc.AmcSyncOutcome
import com.amc.shared.amc.AmcSyncState
import kotlinx.datetime.toLocalDateTime

/** The AMC sync status in plain words: what happened, and what happens next. */
internal fun amcStatusText(state: AmcSyncState, nowMillis: Long): String {
    if (state.syncing) return "Syncing answers with AMC…"
    val last = state.lastSyncAtMillis?.let { "Last synced ${timeAgo(nowMillis - it)}." }
    return when (state.lastOutcome) {
        null -> last ?: "Not synced yet."

        AmcSyncOutcome.Synced -> listOfNotNull(
            last,
            syncedCounts(state.lastDownloaded, state.lastSent),
        ).joinToString(" ")

        AmcSyncOutcome.Offline -> listOfNotNull(
            "Couldn't reach AMC. AutoPilot keeps working and tries again later.",
            last,
        ).joinToString(" ")

        AmcSyncOutcome.ServerTrouble -> listOfNotNull(
            "AMC had a problem with the last sync. AutoPilot tries again later.",
            last,
        ).joinToString(" ")

        AmcSyncOutcome.RateLimited -> listOfNotNull(
            "AMC asked AutoPilot to wait. It tries again later.",
            last,
        ).joinToString(" ")

        AmcSyncOutcome.StorageProblem ->
            "AutoPilot couldn't update its Q&A files. Check that the .autopilot folder " +
                "in your home folder can be changed, then choose Sync now."

        AmcSyncOutcome.SignInNeeded -> "Sign in again to keep syncing."
    }
}

internal fun amcPendingText(pending: Int): String = when (pending) {
    0 -> "Every answer you confirmed has been sent."
    1 -> "1 confirmed answer is waiting to be sent."
    else -> "$pending confirmed answers are waiting to be sent."
}

/** The routine run-log line: what waits to go to AMC, or that logs stay here while signed out. */
internal fun runLogsText(waiting: Int, signedIn: Boolean, syncAvailable: Boolean): String = when {
    !syncAvailable || !signedIn ->
        "Run logs: every routine run is logged on this computer for 30 days. They're sent " +
            "to AMC only while you're signed in."

    waiting == 0 -> "Run logs: all sent. Logs keep routine steps and timings only, never page text or answers."

    waiting == 1 -> "Run logs: 1 waiting to upload."

    else -> "Run logs: $waiting waiting to upload."
}

private fun syncedCounts(downloaded: Int, sent: Int): String = when {
    downloaded == 0 && sent == 0 -> "Everything is up to date."

    // AMC's own wording for what changed: its answers are the source of truth (06_QA_COPIES_AND_REVIEW_API.md).
    sent == 0 -> "AMC updated ${count(downloaded, "answer")}."

    downloaded == 0 -> "Sent ${count(sent, "answer")} for review."

    else -> "AMC updated ${count(downloaded, "answer")}; sent ${count(sent, "answer")} for review."
}

private fun count(value: Int, noun: String) = if (value == 1) "1 $noun" else "$value ${noun}s"

/** "14:05" in this computer's time zone, for the AMC sync activity list. */
internal fun timeOfDay(
    millis: Long,
    timeZone: kotlinx.datetime.TimeZone = kotlinx.datetime.TimeZone.currentSystemDefault(),
): String {
    val time = kotlin.time.Instant.fromEpochMilliseconds(millis).toLocalDateTime(timeZone).time
    return "${time.hour.toString().padStart(2, '0')}:${time.minute.toString().padStart(2, '0')}"
}

internal fun timeAgo(elapsedMillis: Long): String {
    val minutes = elapsedMillis.coerceAtLeast(0) / 60_000
    return when {
        minutes < 1 -> "just now"
        minutes < 60 -> if (minutes == 1L) "1 minute ago" else "$minutes minutes ago"
        minutes < 24 * 60 -> (minutes / 60).let { if (it == 1L) "1 hour ago" else "$it hours ago" }
        else -> (minutes / (24 * 60)).let { if (it == 1L) "1 day ago" else "$it days ago" }
    }
}

/** The Q&A databases row: what is on this computer, a running download's progress, or why it stopped. */
internal fun qaDatabasesText(qa: com.amc.shared.amc.QaDatabasesState): String {
    val total = qa.banks.size
    if (qa.downloading) {
        val bank = qa.currentBank?.let { " (${com.amc.shared.amc.QaBanks.label(it)})" }.orEmpty()
        return "Downloading: ${qa.banksReady} of $total databases done, ${grouped(
            qa.entriesDownloaded,
        )} entries so far$bank."
    }
    if (qa.needed.isEmpty()) {
        return "All $total Q&A databases are on this computer. Course routines use them, and " +
            "sync keeps them up to date."
    }
    val stopped = when {
        qa.cancelled -> "Download stopped. "

        qa.problem == AmcSyncOutcome.Offline -> "Couldn't reach AMC, so the download stopped. "

        qa.problem == AmcSyncOutcome.StorageProblem ->
            "AutoPilot couldn't write the Q&A databases. Check that the " +
                ".autopilot folder in your home folder can be changed. "

        qa.problem == AmcSyncOutcome.SignInNeeded -> "Sign in again to download. "

        qa.problem != null -> "AMC had a problem, so the download stopped. "

        else -> ""
    }
    val names = qa.needed.joinToString(", ") { it.label }
    return if (qa.partial ||
        qa.banksReady > 0
    ) {
        "$stopped${qa.banksReady} of $total databases are ready. Still to download: $names. It continues where it stopped."
    } else {
        "${stopped}Course routines need the Q&A databases from AMC: $names."
    }
}

/** About 24,500: a whole number with thousands separators, rounded to the nearest hundred from 1,000 up. */
internal fun approximateCount(value: Int): String = if (value >=
    1_000
) {
    "about ${grouped((value + 50) / 100 * 100)}"
} else {
    grouped(value)
}

internal fun grouped(value: Int): String = value.toString().reversed().chunked(3).joinToString(",").reversed()
