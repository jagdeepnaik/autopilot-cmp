package com.jagdeep.home.ui.util

import com.jagdeep.automation.PointerButton
import com.jagdeep.home.domain.ClickRoutine
import com.jagdeep.home.domain.ClickTarget
import com.jagdeep.home.domain.CourseAutomationRoutine
import com.jagdeep.home.domain.PauseReason
import com.jagdeep.home.domain.Routine
import com.jagdeep.home.domain.RoutineKind
import com.jagdeep.home.domain.ScrollClickPhase
import com.jagdeep.home.domain.ScrollClickProgress
import com.jagdeep.home.domain.ScrollClickRoutine
import com.jagdeep.home.domain.RunLimit
import com.jagdeep.shared.history.RunRecord

/** One line describing a routine, starting with its kind: "Click routine · Left click every 1 s · at the pointer". */
internal fun routineSummary(routine: Routine): String = "${routine.kind.label} · " + when (routine) {
    is ClickRoutine -> clickSummary(routine)
    is ScrollClickRoutine -> buildList {
        val steps = routine.steps
        add(if (steps.size == 1) "at ${steps.first().x}, ${steps.first().y}" else "${steps.size} steps")
        add(if (routine.rounds == 1) "1 round" else "${routine.rounds} rounds")
        if (routine.watchVideos) add("stops for videos")
    }.joinToString(" · ")
    is com.jagdeep.home.domain.DgsELearningRoutine -> "DGS e-book · ${routine.requiredHours} hours required · videos before Next"
    is CourseAutomationRoutine -> "sagarmeinyog.com · automatically watches unfinished video lessons"
    is com.jagdeep.home.domain.OceanTGRoutine -> "app1.oceantg.com · completes learning chapters and stops before the assessment"
    is com.jagdeep.home.domain.MarineSamrajRoutine -> "marinesamraj.com · saves permitted public question-and-answer pages locally"
}

/** "Left click every 1 s · at the pointer · in Google Chrome", or "3 points, top to bottom · once". */
private fun clickSummary(routine: ClickRoutine): String = buildList {
    val kind = if (routine.clicksPerAction == 2) "double click" else "click"
    when (val target = routine.target) {
        ClickTarget.AtPointer -> {
            add("${routine.button.label()} $kind every ${intervalLabel(routine.intervalMillis)}")
            add("at the pointer")
        }
        is ClickTarget.AtPoints -> {
            add(if (target.points.size == 1) "1 step" else "${target.points.size} steps")
            if (routine.clicksPerAction == 2) add("double clicks")
        }
    }
    when (val limit = routine.limit) {
        RunLimit.UntilStopped -> Unit
        is RunLimit.Clicks -> add(if (limit.count == 1L) "1 click" else "${limit.count} clicks")
        is RunLimit.Duration -> add("for ${intervalLabel(limit.millis)}")
        is RunLimit.Passes -> add(if (limit.count == 1L) "once" else "${limit.count} times")
    }
    routine.onlyInApp?.let { add("only in $it") }
}.joinToString(" · ")

/** A step's wait, short and readable: "250 ms", "1.5 s", "2 min". */
internal fun waitLabel(millis: Long): String = when {
    millis < 1_000 -> "$millis ms"
    millis % 60_000 == 0L -> "${millis / 60_000} min"
    millis < 60_000 -> {
        val tenths = millis / 100
        if (tenths % 10 == 0L) "${tenths / 10} s" else "${tenths / 10}.${tenths % 10} s"
    }
    else -> "${millis / 60_000} min ${(millis % 60_000) / 1_000} s"
}

internal fun intervalLabel(millis: Long): String = when {
    millis % 60_000 == 0L -> "${millis / 60_000} min"
    millis % 1_000 == 0L -> "${millis / 1_000} s"
    else -> "$millis ms"
}

internal fun pauseLabel(reason: PauseReason): String = when (reason) {
    is PauseReason.WaitingForApp -> "Paused until ${reason.app} is in front"
    PauseReason.OverOwnWindow -> "Paused: the click would land on this window"
}

internal fun scrollClickDetail(progress: ScrollClickProgress): String = when (progress.phase) {
    ScrollClickPhase.ReadingPage -> "Reading the page. If this stays, refresh the page in Chrome."
    ScrollClickPhase.WaitingForChrome -> "Bringing the page to the front to click. ${clicksLabel(progress.clicks)} so far."
    ScrollClickPhase.Scrolling -> "Scrolling to the bottom. ${clicksLabel(progress.clicks)} so far."
    ScrollClickPhase.WatchingVideo -> "Playing a video. It carries on when the video ends."
    ScrollClickPhase.VideoNeedsPlay -> "Press play on the video in Chrome. It carries on when the video ends."
    ScrollClickPhase.AtBottom -> "Reached the bottom. Clicking soon."
    ScrollClickPhase.ClickingSteps -> "At the bottom: step ${progress.step} of ${progress.steps}. ${clicksLabel(progress.clicks)} so far."
    ScrollClickPhase.WaitingForPage -> "Clicked. Waiting for the page to change. ${clicksLabel(progress.clicks)} so far."
}

internal fun clicksLabel(clicks: Long): String = if (clicks == 1L) "1 click" else "$clicks clicks"

internal fun lastRunLabel(record: RunRecord): String = "Last run: ${clicksLabel(record.clicks)}. ${record.outcome.label}."

private fun PointerButton.label() = when (this) {
    PointerButton.Left -> "Left"
    PointerButton.Right -> "Right"
    PointerButton.Middle -> "Middle"
}

/**
 * The kinds of routine this device can run. With floating controls (Android) only the tapping
 * routines are offered: the Chrome routines need the desktop browser extension.
 */
internal fun availableKinds(floatingControls: Boolean): List<RoutineKind> =
    if (floatingControls) listOf(RoutineKind.Click, RoutineKind.Sequence) else RoutineKind.entries

/** The kind's description, worded for taps on a touch screen where floating controls are used. */
internal fun RoutineKind.descriptionFor(floatingControls: Boolean): String = when {
    !floatingControls -> description
    this == RoutineKind.Click -> "Taps wherever the floating target is, in any app, at a set interval."
    this == RoutineKind.Sequence -> "Taps a list of spots in order. Each has its own wait and press, and the list can run once or repeat."
    else -> description
}
