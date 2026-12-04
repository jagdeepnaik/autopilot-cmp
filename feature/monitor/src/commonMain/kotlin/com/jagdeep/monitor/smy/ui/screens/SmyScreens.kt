package com.jagdeep.monitor.smy.ui.screens

import androidx.compose.foundation.clickable

import androidx.compose.runtime.setValue

import androidx.compose.runtime.mutableStateOf

import androidx.compose.runtime.saveable.rememberSaveable

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.automirrored.outlined.Assignment
import androidx.compose.material.icons.outlined.Cast
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Computer
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.Quiz
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.WorkspacePremium
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jagdeep.monitor.kit.BadgeTone
import com.jagdeep.monitor.kit.Choice
import com.jagdeep.monitor.kit.ChoiceMenu
import com.jagdeep.monitor.kit.ContentSidePadding
import com.jagdeep.monitor.kit.EmptyState
import com.jagdeep.monitor.kit.ErrorState
import com.jagdeep.monitor.kit.Loadable
import com.jagdeep.monitor.kit.LoadingState
import com.jagdeep.monitor.kit.MonitorTopBar
import com.jagdeep.monitor.kit.PageControls
import com.jagdeep.monitor.kit.ReadableLazyColumn
import com.jagdeep.monitor.kit.ReloadWhenShownAgain
import com.jagdeep.monitor.kit.SearchField
import com.jagdeep.monitor.kit.SectionHeader
import com.jagdeep.monitor.kit.StatusBadge
import com.jagdeep.monitor.kit.SupportingText
import com.jagdeep.monitor.kit.UsageBar
import com.jagdeep.monitor.kit.UsageLevel
import com.jagdeep.monitor.kit.formatDateTime
import com.jagdeep.monitor.live.domain.LiveMonitor
import com.jagdeep.monitor.live.domain.byComputer
import com.jagdeep.monitor.live.domain.phaseText
import com.jagdeep.monitor.live.domain.resultText
import com.jagdeep.monitor.smy.domain.NOT_CHECKED
import com.jagdeep.monitor.smy.domain.SMY_MODULE_COUNT
import com.jagdeep.monitor.smy.domain.SmyListViewModel
import com.jagdeep.monitor.smy.domain.SmyModule
import com.jagdeep.monitor.smy.domain.SmyProfile
import com.jagdeep.monitor.smy.domain.SmyProfileViewModel
import com.jagdeep.monitor.smy.domain.SmySort
import com.jagdeep.monitor.smy.domain.SmySource
import com.jagdeep.monitor.smy.domain.SmyStatus
import com.jagdeep.monitor.smy.domain.label
import com.jagdeep.monitor.smy.domain.scoreLabel
import com.jagdeep.ui.components.LocalTopAppBarManager
import com.jagdeep.ui.components.TopAppBarState

/** Every SMY profile AutoPilot apps sent, lowest progress first; open one for its ten modules. */
@Composable
fun SmyProgressScreen(
    viewModel: SmyListViewModel,
    onBack: (() -> Unit)?,
    onOpenProfile: (SmyProfile) -> Unit,
    onOpenAccount: (() -> Unit)? = null,
    onOpenLive: (() -> Unit)? = null,
    live: LiveMonitor? = null,
) {
    val liveState = live?.state?.collectAsStateWithLifecycle()?.value
    val bars = LocalTopAppBarManager.current
    SideEffect {
        bars.value = TopAppBarState(content = {
            MonitorTopBar("Sagar Mein Yog", onBack) {
                IconButton(onClick = viewModel::refresh) {
                    Icon(Icons.Outlined.Refresh, contentDescription = "Refresh")
                }
                if (onOpenLive != null) {
                    IconButton(onClick = onOpenLive) {
                        BadgedBox(badge = { if (liveState?.sessions?.any { !it.ended } == true) Badge() }) {
                            Icon(Icons.Outlined.Cast, contentDescription = "Live assessments")
                        }
                    }
                }
                if (onOpenAccount != null) {
                    IconButton(onClick = onOpenAccount) {
                        Icon(Icons.Outlined.AccountCircle, contentDescription = "Account")
                    }
                }
            }
        })
    }
    ReloadWhenShownAgain(viewModel::refresh)
    SmyProgressContent(viewModel, onOpenProfile, live)
}

/** The list itself, without the top bar (tested on its own). */
@Composable
fun SmyProgressContent(viewModel: SmyListViewModel, onOpenProfile: (SmyProfile) -> Unit, live: LiveMonitor? = null) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val liveState = live?.state?.collectAsStateWithLifecycle()?.value
    ReadableLazyColumn {
        item {
            SearchField(
                query = state.query,
                onQueryChange = viewModel::onQueryChange,
                label = "Search names",
                modifier = Modifier.padding(horizontal = ContentSidePadding, vertical = 12.dp),
            )
        }
        item {
            FlowRow(
                Modifier.fillMaxWidth().padding(horizontal = ContentSidePadding),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ChoiceMenu("Status", SmyStatus.entries.map { Choice(it, "${it.label} (${state.counts.of(it)})") }, state.status, viewModel::setStatus)
                ChoiceMenu("Sort", SmySort.entries.map { Choice(it, it.label) }, state.sort, viewModel::setSort)
                if (state.computers.size > 1 || state.computer != null) {
                    ChoiceMenu(
                        "Computer",
                        listOf(Choice<String?>(null, "All computers")) + state.computers.map { Choice<String?>(it.id, it.label) },
                        state.computer,
                        viewModel::setComputer,
                    )
                }
            }
        }
        // An AutoPilot user sees only their own computers' profiles.
        if (!state.everyone) {
            item {
                SupportingText(
                    "Profiles your computers sent, with each person's progress from every computer.",
                    modifier = Modifier.padding(horizontal = ContentSidePadding, vertical = 4.dp),
                )
            }
        }
        when (val profiles = state.profiles) {
            Loadable.Loading -> item { LoadingState() }

            is Loadable.Failed -> item { ErrorState(profiles.message, viewModel::refresh) }

            is Loadable.Loaded -> {
                val page = profiles.value.profiles
                if (page.items.isEmpty()) {
                    item {
                        if (state.query.isNotBlank() || state.status != SmyStatus.All) {
                            EmptyState("No profiles match")
                        } else {
                            EmptyState(
                                "No SMY progress yet",
                                message = "It appears once AutoPilot checks a profile while signed in.",
                            )
                        }
                    }
                }
                items(page.items, key = { it.id }) { profile ->
                    val run = liveState?.runOf(profile.displayName)
                    ProfileCard(profile, onClick = { onOpenProfile(profile) }, run = run,
                        refreshNote = run?.let { liveState.refreshProblems[it.id] ?: liveState.commands[it.id]?.resultText() },
                        refreshing = run?.let { liveState.commands[it.id]?.status == "pending" } == true,
                        onRefresh = { run?.let { live.refresh(it.id) } })
                }
                item { PageControls(page.info, viewModel::previousPage, viewModel::nextPage) }
            }
        }
    }
}

/** Every routine Progress shows, in order, as the live API names them, and their titles (more will come). */
val PROGRESS_ROUTINES = listOf("smy" to "Sagar Mein Yog", "dgs" to "DGS e-learning", "olp" to "OLP", "marinesamraj" to "MarineSamraj")

/**
 * Progress (owner request, 4 December 2026): one card per routine; a tap opens that routine's own screen. Sagar Mein Yog
 * shows its profiles; the others show what runs now.
 */
@Composable
fun ProgressScreen(
    viewModel: SmyListViewModel,
    onBack: (() -> Unit)?,
    onOpenRoutine: (routine: String, title: String) -> Unit,
    onOpenLive: (() -> Unit)? = null,
    live: LiveMonitor? = null,
) {
    val liveState = live?.state?.collectAsStateWithLifecycle()?.value
    val state by viewModel.state.collectAsStateWithLifecycle()
    val bars = LocalTopAppBarManager.current
    SideEffect {
        bars.value = TopAppBarState(content = {
            MonitorTopBar("Progress", onBack) {
                IconButton(onClick = viewModel::refresh) { Icon(Icons.Outlined.Refresh, contentDescription = "Refresh") }
                if (onOpenLive != null) {
                    IconButton(onClick = onOpenLive) {
                        BadgedBox(badge = { if (liveState?.runs?.any { !it.ended } == true) Badge() }) {
                            Icon(Icons.Outlined.Cast, contentDescription = "Live")
                        }
                    }
                }
            }
        })
    }
    ReloadWhenShownAgain(viewModel::refresh)
    val running = liveState?.runs.orEmpty().filterNot { it.ended }
    ReadableLazyColumn {
        items(PROGRESS_ROUTINES, key = { it.first }) { (routine, title) ->
            val runs = running.filter { it.routine == routine && !it.waiting }
            val waiting = running.count { it.routine == routine && it.waiting }
            val lines = listOfNotNull(
                if (routine == "smy") state.counts.takeIf { it.all > 0 }?.let { counts ->
                    "${counts.all} ${if (counts.all == 1L) "profile" else "profiles"} · ${counts.finished} finished · ${counts.inProgress} in progress"
                } else null,
                when {
                    runs.isEmpty() && waiting == 0 -> "Nothing running"
                    runs.isEmpty() -> "$waiting waiting to start"
                    else -> "${runs.size} running" + runs.count { it.needsAttention || it.approval != null }.takeIf { it > 0 }?.let { " · $it need you" }.orEmpty() +
                        (if (waiting > 0) " · $waiting waiting to start" else "")
                },
            )
            RoutineCard(title, lines, attention = runs.any { it.needsAttention || it.approval != null }) { onOpenRoutine(routine, title) }
        }
    }
}

/** A routine's card on Progress: its name and a line or two; a tap opens its screen. */
@Composable
private fun RoutineCard(title: String, lines: List<String>, attention: Boolean, onClick: () -> Unit) {
    OutlinedCard(onClick = onClick, modifier = Modifier.fillMaxWidth().padding(horizontal = ContentSidePadding, vertical = 6.dp)) {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                lines.forEachIndexed { index, line ->
                    Text(line, style = MaterialTheme.typography.bodySmall,
                        color = if (attention && index == lines.lastIndex) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Text("›", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** A routine without saved progress on AMC: what runs now on the account's computers, each with Refresh page. */
@Composable
fun RoutineRunsScreen(title: String, routine: String, live: LiveMonitor?, onBack: () -> Unit) {
    val bars = LocalTopAppBarManager.current
    SideEffect { bars.value = TopAppBarState(content = { MonitorTopBar(title, onBack) }) }
    val liveState = live?.state?.collectAsStateWithLifecycle()?.value
    val runs = liveState?.runs.orEmpty().filter { !it.ended && it.routine == routine }
    ReadableLazyColumn {
        if (runs.isEmpty()) item { EmptyState("Nothing running", message = "Runs of this routine show here while they go.") }
        // By computer, then one tab per browser when there are several (owner request, 5 December 2026).
        items(runs.byComputer(), key = { "computer-${it.computer}" }) { group ->
            com.jagdeep.monitor.live.ui.ComputerRuns(group) { run, _ ->
                OutlinedCard(Modifier.fillMaxWidth().padding(horizontal = ContentSidePadding, vertical = 6.dp)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(run.profileName.ifBlank { run.computer }, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        RunRow(run, liveState?.refreshProblems?.get(run.id) ?: liveState?.commands?.get(run.id)?.resultText(),
                            liveState?.commands?.get(run.id)?.status == "pending", onRefresh = { live?.refresh(run.id) })
                    }
                }
            }
        }
    }
}

/** One person in the list: who, how far, the ten modules at a glance, and the figures that matter. */
@Composable
private fun ProfileCard(
    profile: SmyProfile,
    onClick: () -> Unit,
    run: com.jagdeep.monitor.live.domain.LiveRun? = null,
    refreshNote: String? = null,
    refreshing: Boolean = false,
    onRefresh: () -> Unit = {},
) {
    OutlinedCard(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().padding(horizontal = ContentSidePadding, vertical = 6.dp),
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Initials(profile.displayName, size = 44.dp)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        profile.displayName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    StatusBadgeFor(profile.status)
                }
                ProgressRing(profile.progress, size = 56.dp, description = "${profile.displayName}: ${profile.progress} %")
            }
            ModuleStrip(profile.modulesComplete)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatTile("Videos", "${profile.videosCompleted}/${profile.videosTotal}", Icons.Outlined.PlayCircle)
                StatTile("Assessments", "${profile.assessmentsPassed}/$SMY_MODULE_COUNT", Icons.AutoMirrored.Outlined.Assignment)
                StatTile("Certificates", "${profile.certificatesSaved}/$SMY_MODULE_COUNT", Icons.Outlined.WorkspacePremium)
            }
            if (run != null) RunRow(run, refreshNote, refreshing, onRefresh)
            val footer = listOfNotNull(
                profile.sources.joinToString(", ") { it.label() }.ifBlank { null },
                formatDateTime(profile.lastCheckedAt)?.let { "checked $it" },
            ).joinToString(" · ")
            if (footer.isNotBlank()) {
                Text(
                    footer,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/**
 * The person's routine running now on a computer, and Refresh page (owner request, 4 December 2026): it asks that
 * computer to reload the course tab, which it refuses during an assessment.
 */
@Composable
private fun RunRow(run: com.jagdeep.monitor.live.domain.LiveRun, note: String?, refreshing: Boolean, onRefresh: () -> Unit) {
    val alert = run.needsAttention
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f)) {
                // What the run is doing, in its own words; the phase word only where it says more (owner request,
                // 5 December 2026: "Learning" showed even while a video played). Computer and browser are above.
                val status = run.detail.ifBlank { run.phaseText() }
                Text(if (run.phase == "learning") status else "${run.phaseText()} · $status".removeSuffix(" · ${run.phaseText()}"),
                    style = MaterialTheme.typography.labelLarge, maxLines = 3, overflow = TextOverflow.Ellipsis,
                    color = if (alert) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
                if (run.module.isNotBlank()) Text(run.module, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            androidx.compose.material3.OutlinedButton(onClick = onRefresh, enabled = run.refreshAllowed && !refreshing && run.computerConnected) {
                Text(if (refreshing) "Refreshing…" else "Refresh page")
            }
        }
        val why = when {
            note != null -> note
            !run.computerConnected -> "The computer isn't connected."
            !run.refreshAllowed -> "Can't refresh during an assessment."
            else -> null
        }
        if (why != null) Text(why, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** One profile: who they are, every figure, the computers that sent it, and each of the ten modules step by step. */
@Composable
fun SmyProfileScreen(viewModel: SmyProfileViewModel, title: String, onBack: () -> Unit) {
    val bars = LocalTopAppBarManager.current
    SideEffect {
        bars.value = TopAppBarState(content = {
            MonitorTopBar(title, onBack) {
                IconButton(onClick = viewModel::refresh) {
                    Icon(Icons.Outlined.Refresh, contentDescription = "Refresh")
                }
            }
        })
    }
    SmyProfileContent(viewModel)
}

/** The profile itself, without the top bar (tested on its own). */
@Composable
fun SmyProfileContent(viewModel: SmyProfileViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    ReadableLazyColumn {
        when (val profile = state.profile) {
            Loadable.Loading -> {
                state.summary?.let { summary -> item { ProfileHeader(summary) } }
                item { LoadingState() }
            }

            is Loadable.Failed -> item { ErrorState(profile.message, viewModel::refresh) }

            is Loadable.Loaded -> {
                val value = profile.value
                item { ProfileHeader(value) }
                item { ProfileFigures(value) }
                if (value.sources.isNotEmpty()) {
                    item { SectionHeader("Sent from") }
                    items(value.sources, key = { "${it.accountName}-${it.machineLabel}" }) { SourceRow(it) }
                }
                item { SectionHeader("Modules") }
                itemsIndexed(value.modules, key = { _, module -> module.module }) { index, module ->
                    ModuleCard(index + 1, module)
                }
            }
        }
    }
}

/** The person: initials, name, status, overall ring and the ten modules as a strip. */
@Composable
private fun ProfileHeader(profile: SmyProfile) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = ContentSidePadding, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Initials(profile.displayName, size = 64.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    profile.displayName,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.semantics { heading() },
                )
                StatusBadgeFor(profile.status)
                Text(
                    formatDateTime(profile.lastCheckedAt)?.let { "Last checked $it" } ?: NOT_CHECKED,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            ProgressRing(profile.progress, size = 76.dp, description = "Overall progress: ${profile.progress} %")
        }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            ModuleStrip(profile.modulesComplete)
            Text(
                "${profile.modulesComplete} of $SMY_MODULE_COUNT modules complete",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Every figure for the person, summed from the modules where the summary doesn't carry it. */
@Composable
private fun ProfileFigures(profile: SmyProfile) {
    val modules = profile.modules
    val quizzesDone = modules.sumOf { it.quizzesCompleted }
    val quizzesTotal = modules.sumOf { it.quizzesTotal }
    val learned = modules.sumOf { it.quizAnswersLearned }
    val attempts = modules.sumOf { it.assessmentAttempts }
    Column(
        Modifier.fillMaxWidth().padding(horizontal = ContentSidePadding),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatTile("Videos", "${profile.videosCompleted}/${profile.videosTotal}", Icons.Outlined.PlayCircle)
            StatTile("Quizzes", "$quizzesDone/$quizzesTotal", Icons.Outlined.Quiz)
            StatTile("Answers learned", "$learned", Icons.Outlined.Lightbulb)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatTile("Assessments passed", "${profile.assessmentsPassed}/$SMY_MODULE_COUNT", Icons.AutoMirrored.Outlined.Assignment)
            StatTile("Attempts", "$attempts", Icons.AutoMirrored.Outlined.Assignment)
            StatTile("Certificates", "${profile.certificatesSaved}/$SMY_MODULE_COUNT", Icons.Outlined.WorkspacePremium)
        }
    }
}

/** An account and computer that sent this profile, and when it last synced. */
@Composable
private fun SourceRow(source: SmySource) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = ContentSidePadding, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(
            Modifier.size(40.dp).clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Outlined.Computer,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.size(20.dp),
            )
        }
        Column(Modifier.weight(1f)) {
            Text(source.machineLabel.ifBlank { "A computer" }, style = MaterialTheme.typography.bodyLarge)
            Text(
                listOfNotNull(
                    source.accountName.ifBlank { null },
                    platformName(source.platform),
                    formatDateTime(source.lastSyncedAt)?.let { "synced $it" },
                ).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** One module: its number, name and progress, then its four steps (videos, quizzes, assessment, certificate). */
@Composable
private fun ModuleCard(number: Int, module: SmyModule) {
    OutlinedCard(Modifier.fillMaxWidth().padding(horizontal = ContentSidePadding, vertical = 6.dp)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ModuleNumber(number, module.complete)
                Column(Modifier.weight(1f).semantics(mergeDescendants = true) { heading() }) {
                    Text(module.module, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(
                        formatDateTime(module.checkedAt)?.let { "Checked $it" } ?: NOT_CHECKED,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                StatusBadge(
                    if (module.complete) "Complete" else "${module.progress} %",
                    if (module.complete) BadgeTone.Positive else BadgeTone.Neutral,
                )
            }
            UsageBar(
                module.progress / 100f,
                UsageLevel.Normal,
                Modifier.semantics { contentDescription = "${module.module}: ${module.progress} %" },
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StepTile(
                    "Videos",
                    "${module.videosCompleted}/${module.videosTotal}",
                    Icons.Outlined.PlayCircle,
                    done = module.videosTotal > 0 && module.videosCompleted >= module.videosTotal,
                )
                StepTile(
                    "Quizzes",
                    "${module.quizzesCompleted}/${module.quizzesTotal}",
                    Icons.Outlined.Quiz,
                    done = module.quizzesTotal > 0 && module.quizzesCompleted >= module.quizzesTotal,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StepTile(
                    "Assessment",
                    when {
                        module.assessmentPassed -> "Passed, ${scoreLabel(module.assessmentBestScore)}"
                        module.assessmentBestScore != null -> "Best ${scoreLabel(module.assessmentBestScore)}"
                        else -> "Not taken"
                    },
                    Icons.AutoMirrored.Outlined.Assignment,
                    done = module.assessmentPassed,
                )
                StepTile(
                    "Certificate",
                    if (module.certificateSaved) "Saved" else "Not yet",
                    Icons.Outlined.WorkspacePremium,
                    done = module.certificateSaved,
                )
            }
            val extras = listOfNotNull(
                module.quizAnswersLearned.takeIf { it > 0 }?.let { "$it quiz answer${plural(it)} learned" },
                module.assessmentAttempts.takeIf { it > 0 }?.let { "$it assessment attempt${plural(it)}" },
            )
            if (extras.isNotEmpty()) {
                Text(
                    extras.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** A step of a module: tinted and ticked when done. */
@Composable
private fun RowScope.StepTile(label: String, value: String, icon: ImageVector, done: Boolean) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        color = if (done) scheme.secondaryContainer else scheme.surfaceContainerHigh,
        contentColor = if (done) scheme.onSecondaryContainer else scheme.onSurface,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.weight(1f).semantics(mergeDescendants = true) {
            contentDescription = "$label: $value${if (done) ", done" else ""}"
        },
    ) {
        Row(
            Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(if (done) Icons.Outlined.CheckCircle else icon, contentDescription = null, modifier = Modifier.size(20.dp))
            Column {
                Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                Text(
                    value,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** A figure with its label, on a tinted tile. */
@Composable
private fun RowScope.StatTile(label: String, value: String, icon: ImageVector) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.weight(1f).semantics(mergeDescendants = true) { contentDescription = "$label: $value" },
    ) {
        Column(Modifier.padding(horizontal = 10.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
            Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1)
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
            )
        }
    }
}

/** The ten modules as ten segments, the completed ones filled. */
@Composable
private fun ModuleStrip(complete: Int) {
    val filled = MaterialTheme.colorScheme.primary
    val empty = MaterialTheme.colorScheme.surfaceContainerHighest
    Row(
        Modifier.fillMaxWidth().clearAndSetSemantics {
            contentDescription = "$complete of $SMY_MODULE_COUNT modules complete"
        },
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        repeat(SMY_MODULE_COUNT) { index ->
            Box(
                Modifier.weight(1f).height(6.dp).clip(RoundedCornerShape(3.dp))
                    .background(if (index < complete) filled else empty),
            )
        }
    }
}

/** A module's number on a circle, or a tick once it's complete. */
@Composable
private fun ModuleNumber(number: Int, complete: Boolean) {
    val scheme = MaterialTheme.colorScheme
    Box(
        Modifier.size(36.dp).clip(CircleShape)
            .background(if (complete) scheme.secondaryContainer else scheme.primaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        if (complete) {
            Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = scheme.onSecondaryContainer)
        } else {
            Text(
                "$number",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = scheme.onPrimaryContainer,
            )
        }
    }
}

/** The person's initials on a tinted circle. */
@Composable
private fun Initials(name: String, size: Dp) {
    val letters = name.split(' ').filter(String::isNotBlank).take(2).joinToString("") { it.take(1) }.uppercase()
    Box(
        Modifier.size(size).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            letters.ifBlank { "?" },
            style = if (size >= 60.dp) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
        )
    }
}

/** A full ring filled to [percent], the figure in the middle. */
@Composable
private fun ProgressRing(percent: Int, size: Dp, description: String) {
    val fill = MaterialTheme.colorScheme.primary
    val track = MaterialTheme.colorScheme.surfaceContainerHighest
    Box(
        Modifier.size(size).clearAndSetSemantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = (size / 9).toPx()
            val inset = stroke / 2
            val arc = Size(this.size.width - stroke, this.size.height - stroke)
            val style = Stroke(width = stroke, cap = StrokeCap.Round)
            drawArc(track, 0f, 360f, false, Offset(inset, inset), arc, style = style)
            val share = (percent / 100f).coerceIn(0f, 1f)
            if (share > 0f) drawArc(fill, -90f, 360f * share, false, Offset(inset, inset), arc, style = style)
        }
        Text(
            "$percent %",
            style = if (size >= 70.dp) MaterialTheme.typography.titleMedium else MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun StatusBadgeFor(status: SmyStatus) {
    StatusBadge(
        status.label,
        when (status) {
            SmyStatus.Finished -> BadgeTone.Positive
            SmyStatus.NotStarted -> BadgeTone.Attention
            else -> BadgeTone.Info
        },
    )
}

private fun platformName(platform: String): String? = when (platform.lowercase()) {
    "" -> null
    "macos" -> "Mac"
    "windows" -> "Windows"
    "linux" -> "Linux"
    "android" -> "Android"
    "ios" -> "iPhone"
    else -> platform
}

private fun plural(count: Int) = if (count == 1) "" else "s"
