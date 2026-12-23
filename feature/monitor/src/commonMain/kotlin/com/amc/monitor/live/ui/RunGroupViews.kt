package com.amc.monitor.live.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.amc.monitor.kit.BadgeTone
import com.amc.monitor.kit.ContentSidePadding
import com.amc.monitor.kit.SectionCard
import com.amc.monitor.kit.StatusBadge
import com.amc.monitor.kit.formatClockTime
import com.amc.monitor.live.domain.ComputerRunGroup
import com.amc.monitor.live.domain.LiveRun
import com.amc.ui.util.countdownText

/**
 * One computer's runs (owner request, 5 December 2026): one tab per browser when it runs in more than one, and the
 * chosen browser's runs below. A start set for later shows as [WaitingRunCard]; every other run as
 * [runCard].
 */
@Composable
fun ComputerRuns(group: ComputerRunGroup, runCard: @Composable (run: LiveRun, browser: String?) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        // The computer's name is inside each card now, not a heading above them (owner request, 5 December 2026).
        var chosen by rememberSaveable(group.computer) { mutableStateOf<String?>(null) }
        val index = group.browsers.indexOfFirst { it.browser == chosen }.takeIf { it >= 0 } ?: group.firstTab
        if (group.showTabs) {
            // Fixed Material tabs, evenly spaced across the width (owner request, 5 December 2026).
            PrimaryTabRow(selectedTabIndex = index) {
                group.browsers.forEachIndexed { at, browser ->
                    Tab(selected = at == index, onClick = {
                        chosen = browser.browser
                    }, text = { Text(browser.label, maxLines = 1, overflow = TextOverflow.Ellipsis) })
                }
            }
        }
        group.browsers.getOrNull(index)?.runs?.forEach { run ->
            // The browser's name only when no tab shows it.
            val browser = run.browser.takeUnless { group.showTabs }
            if (run.waiting) WaitingRunCard(run, browser) else runCard(run, browser)
        }
    }
}

/** A start set for later: "Waiting to start", a countdown to its time ticking every second, and when it starts. */
@Composable
fun WaitingRunCard(
    run: LiveRun,
    browser: String? = null,
    modifier: Modifier = Modifier.padding(horizontal = ContentSidePadding, vertical = 6.dp),
) {
    val now by produceState(kotlin.time.Clock.System.now().toEpochMilliseconds(), run.startsAt) {
        while (true) {
            value = kotlin.time.Clock.System.now().toEpochMilliseconds()
            kotlinx.coroutines.delay(1_000)
        }
    }
    SectionCard(
        title = routineTitle(run.routine),
        icon = Icons.Outlined.Schedule,
        modifier = modifier,
        subtitle = listOfNotNull(
            browser?.takeIf {
                it.isNotBlank()
            },
            run.computer.takeIf { it.isNotBlank() },
        ).joinToString(" · ").ifBlank { null },
        trailing = { StatusBadge("Waiting to start", BadgeTone.Neutral) },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            run.startsAtMillis?.let { at ->
                Text(
                    countdownText(at - now),
                    style = MaterialTheme.typography.displaySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            formatClockTime(run.startsAt, now)?.let { time ->
                Text(
                    "Starts at $time",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (!run.computerConnected) {
                Text(
                    "The computer isn't connected.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** The routine's name as the phones show it. */
fun routineTitle(routine: String): String =
    com.amc.monitor.smy.ui.screens.PROGRESS_ROUTINES.firstOrNull { it.first == routine }?.second ?: "Routine"
