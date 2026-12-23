package com.amc.home.domain

/**
 * Does what the user did by hand when a Sagar Mein Yog run stopped moving: reload the course tab once,
 * wait for the new page, and carry on from the step it shows.
 *
 * One reload per stall, with no limit for the run (owner decision, 4 December 2026: carrying on matters most; the
 * stall alert's sound only tells the user). If the new page also makes no progress, this try stops, the stall alert
 * rings as usual, and the next reload follows after another [stallMillis] without progress. A wait for the user, a
 * timed wait or an assessment ([CourseAutomationSession.recoveryBlocker]) is never a stall.
 *
 * Progress is any change in what the page reports ([CourseSnapshot.progressMarker]). The first page
 * after a reload only shows the page was found again; the next change shows the run is moving.
 */
internal class CourseStallRecovery(
    private val stallMillis: Long = STALL_MILLIS,
    private val reloadTimeoutMillis: Long = RELOAD_TIMEOUT_MILLIS,
) {
    sealed interface Step {
        data object None : Step

        /** Ask the extension to reload the course tab for [request]. */
        data class Reload(val request: Long, val stalledMillis: Long, val reload: Int) : Step

        /** The reloaded page reported in: the run can see the page again. */
        data class PageFound(val afterMillis: Long) : Step

        /** The page moved again after a reload. */
        data class Recovered(val afterMillis: Long) : Step

        /** This reload didn't help; the next comes after another stall period. [reason] is a short code. */
        data class GaveUp(val reason: String) : Step
    }

    /** The reload request the extension should act on, or 0. */
    var pendingRequest: Long = 0
        private set
    var reloads: Int = 0
        private set

    private var progressAt: Long? = null
    private var reloadAt: Long? = null
    private var pageFound = false
    private var lastRequest = 0L

    /** Something on the page changed. */
    fun progressed(now: Long): Step {
        progressAt = now
        val since = reloadAt ?: return Step.None
        if (pendingRequest != 0L) return Step.None // Still the old page, before the reload.
        if (!pageFound) {
            pageFound = true
            return Step.PageFound(now - since)
        }
        reloadAt = null
        pageFound = false
        return Step.Recovered(now - since)
    }

    /** Called often while the run is active. [blocked] says a stall now would be a legitimate wait. */
    fun check(now: Long, blocked: Boolean): Step {
        val lastProgress = progressAt ?: run {
            progressAt = now
            return Step.None
        }
        val reloadedAt = reloadAt
        if (blocked && reloadedAt != null && pageFound) {
            // The reloaded page now waits for the user or a timer: that's a working run again.
            progressAt = now
            reloadAt = null
            pageFound = false
            return Step.Recovered(now - reloadedAt)
        }
        reloadedAt?.let { since ->
            if (now - since < reloadTimeoutMillis) return Step.None
            // The reload was sent, but the page didn't come back or didn't move: try again after another stall period.
            return giveUp(
                if (pendingRequest !=
                    0L
                ) {
                    "noReloadReply"
                } else if (pageFound) {
                    "stillStalled"
                } else {
                    "pageNotFound"
                },
                now,
            )
        }
        if (blocked) {
            progressAt = now
            return Step.None
        }
        if (now - lastProgress < stallMillis) return Step.None
        reloads++
        lastRequest = maxOf(now, lastRequest + 1)
        pendingRequest = lastRequest
        reloadAt = now
        pageFound = false
        return Step.Reload(lastRequest, now - lastProgress, reloads)
    }

    /**
     * A reload asked from a phone (owner request, 4 December 2026). It isn't counted in [reloads]; the caller
     * has already checked the run isn't in an assessment. The answer comes back through [acknowledged].
     */
    fun requestRefresh(now: Long): Long {
        lastRequest = maxOf(now, lastRequest + 1)
        pendingRequest = lastRequest
        reloadAt = now
        pageFound = false
        return lastRequest
    }

    /** The extension's answer to a reload request. [problem] is its short code when it couldn't reload. */
    fun acknowledged(request: Long, success: Boolean, problem: String?, now: Long): Step {
        if (request == 0L || request != pendingRequest) return Step.None
        pendingRequest = 0
        if (!success) return giveUp("reloadRefused:${problem ?: "unknown"}", now)
        reloadAt = now
        return Step.None
    }

    private fun giveUp(reason: String, now: Long): Step {
        pendingRequest = 0
        reloadAt = null
        pageFound = false
        progressAt = now // The next try waits a whole stall period again.
        return Step.GaveUp(reason)
    }

    companion object {
        /** No page change for this long, outside a legitimate wait, counts as a stall (owner decision, 2 December 2026). */
        const val STALL_MILLIS = 5 * 60_000L

        /** How long a reload may take to bring the page back and moving. */
        const val RELOAD_TIMEOUT_MILLIS = 60_000L
    }
}
