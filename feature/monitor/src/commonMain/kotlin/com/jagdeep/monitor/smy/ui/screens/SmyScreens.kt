package com.jagdeep.monitor.smy.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.School
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jagdeep.monitor.kit.formatDateTime
import com.jagdeep.monitor.smy.domain.NOT_CHECKED
import com.jagdeep.monitor.smy.domain.SMY_MODULE_COUNT
import com.jagdeep.monitor.smy.domain.SmyListViewModel
import com.jagdeep.monitor.smy.domain.SmyModule
import com.jagdeep.monitor.smy.domain.SmyProfile
import com.jagdeep.monitor.smy.domain.SmyProfileViewModel
import com.jagdeep.monitor.smy.domain.SmySort
import com.jagdeep.monitor.smy.domain.SmyStatus
import com.jagdeep.monitor.smy.domain.label
import com.jagdeep.monitor.smy.domain.scoreLabel
import com.jagdeep.monitor.kit.MonitorTopBar
import com.jagdeep.monitor.kit.BadgeTone
import com.jagdeep.monitor.kit.Choice
import com.jagdeep.monitor.kit.ChoiceChips
import com.jagdeep.monitor.kit.ContentSidePadding
import com.jagdeep.monitor.kit.EmptyState
import com.jagdeep.monitor.kit.ErrorState
import com.jagdeep.monitor.kit.ListDivider
import com.jagdeep.monitor.kit.LoadingState
import com.jagdeep.ui.components.LocalTopAppBarManager
import com.jagdeep.monitor.kit.PageControls
import com.jagdeep.monitor.kit.ReadableLazyColumn
import com.jagdeep.monitor.kit.RecordListItem
import com.jagdeep.monitor.kit.ReloadWhenShownAgain
import com.jagdeep.monitor.kit.SearchField
import com.jagdeep.monitor.kit.SectionCard
import com.jagdeep.monitor.kit.StatusBadge
import com.jagdeep.monitor.kit.SupportingText
import com.jagdeep.ui.components.TopAppBarState
import com.jagdeep.monitor.kit.UsageBar
import com.jagdeep.monitor.kit.Loadable
import com.jagdeep.monitor.kit.UsageLevel

/** Every SMY profile AutoPilot apps sent, lowest progress first; open one for its ten modules. */
@Composable
fun SmyProgressScreen(
    viewModel: SmyListViewModel,
    onBack: (() -> Unit)?,
    onOpenProfile: (SmyProfile) -> Unit,
    onOpenAccount: (() -> Unit)? = null,
) {
    val bars = LocalTopAppBarManager.current
    SideEffect {
        bars.value = TopAppBarState(content = {
            MonitorTopBar("SMY progress", onBack) {
                IconButton(onClick = viewModel::refresh) {
                    Icon(Icons.Outlined.Refresh, contentDescription = "Refresh")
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
    SmyProgressContent(viewModel, onOpenProfile)
}

/** The list itself, without the top bar (tested on its own). */
@Composable
fun SmyProgressContent(viewModel: SmyListViewModel, onOpenProfile: (SmyProfile) -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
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
            ChoiceChips(
                "Status",
                SmyStatus.entries.map { Choice(it, "${it.label} (${state.counts.of(it)})") },
                state.status,
                viewModel::setStatus,
            )
        }
        item {
            ChoiceChips(
                "Sort",
                SmySort.entries.map { Choice(it, it.label) },
                state.sort,
                viewModel::setSort,
                modifier = Modifier.padding(top = 4.dp, bottom = 8.dp),
            )
        }
        // An AutoPilot user sees only their own computers' profiles, and may narrow to one computer.
        if (!state.everyone) {
            item {
                SupportingText(
                    "Profiles your computers sent, with each person's progress from every computer.",
                    modifier = Modifier.padding(horizontal = ContentSidePadding, vertical = 4.dp),
                )
            }
        }
        if (state.computers.size > 1 || state.computer != null) {
            item {
                ChoiceChips(
                    "Computer",
                    listOf(Choice<String?>(null, "All")) + state.computers.map { Choice<String?>(it.id, it.label) },
                    state.computer,
                    viewModel::setComputer,
                    modifier = Modifier.padding(bottom = 8.dp),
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
                    RecordListItem(
                        headline = profile.displayName,
                        overline = listOfNotNull(
                            "${profile.progress} %",
                            "${profile.modulesComplete} of $SMY_MODULE_COUNT modules",
                            formatDateTime(profile.lastCheckedAt)?.let { "checked $it" },
                        ).joinToString(" · "),
                        supporting = listOf(
                            "Videos ${profile.videosCompleted}/${profile.videosTotal}",
                            "${profile.assessmentsPassed} assessments passed",
                            profile.sources.joinToString(", ") { it.label() }.ifBlank { null },
                        ).filterNotNull().joinToString(" · "),
                        below = { ProgressLine(profile.progress, "${profile.displayName}: ${profile.progress} %") },
                        trailing = { StatusBadgeFor(profile.status) },
                        onClick = { onOpenProfile(profile) },
                    )
                    ListDivider()
                }
                item { PageControls(page.info, viewModel::previousPage, viewModel::nextPage) }
            }
        }
    }
}

/** One profile: where it stands, who sent it, and each of the ten modules. */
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
                state.summary?.let { summary -> item { Summary(summary) } }
                item { LoadingState() }
            }

            is Loadable.Failed -> item { ErrorState(profile.message, viewModel::refresh) }

            is Loadable.Loaded -> {
                item { Summary(profile.value) }
                items(profile.value.modules, key = { it.module }) { module -> ModuleCard(module) }
            }
        }
    }
}

@Composable
private fun Summary(profile: SmyProfile) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = ContentSidePadding, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                "${profile.progress} %",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.SemiBold,
            )
            StatusBadgeFor(profile.status)
        }
        ProgressLine(profile.progress, "Overall progress: ${profile.progress} %")
        SupportingText(
            listOf(
                "${profile.modulesComplete} of $SMY_MODULE_COUNT modules complete",
                "Videos ${profile.videosCompleted}/${profile.videosTotal}",
                "${profile.assessmentsPassed} assessments passed",
                "${profile.certificatesSaved} certificates saved",
            ).joinToString(" · "),
        )
        formatDateTime(profile.lastCheckedAt)?.let { SupportingText("Last checked $it") }
        profile.sources.forEach { source ->
            SupportingText(
                listOfNotNull("From ${source.label()}", formatDateTime(source.lastSyncedAt)?.let { "synced $it" })
                    .joinToString(", "),
            )
        }
    }
}

@Composable
private fun ModuleCard(module: SmyModule) {
    SectionCard(
        title = module.module,
        icon = Icons.Outlined.School,
        subtitle = formatDateTime(module.checkedAt)?.let { "Checked $it" } ?: NOT_CHECKED,
        modifier = Modifier.padding(horizontal = ContentSidePadding, vertical = 6.dp),
        trailing = {
            StatusBadge(
                if (module.complete) "Complete" else "${module.progress} %",
                if (module.complete) BadgeTone.Positive else BadgeTone.Neutral,
            )
        },
    ) {
        ProgressLine(module.progress, "${module.module}: ${module.progress} %")
        SupportingText(
            listOf(
                "Videos ${module.videosCompleted}/${module.videosTotal}",
                "Quizzes ${module.quizzesCompleted}/${module.quizzesTotal}" +
                    if (module.quizAnswersLearned > 0) " (${module.quizAnswersLearned} answers learned)" else "",
                (if (module.assessmentPassed) {
                    "Assessment passed (${scoreLabel(module.assessmentBestScore)})"
                } else {
                    "Assessment not passed (${scoreLabel(module.assessmentBestScore)})"
                }) + if (module.assessmentAttempts > 0) {
                    ", ${module.assessmentAttempts} attempt${if (module.assessmentAttempts == 1) "" else "s"}"
                } else {
                    ""
                },
                if (module.certificateSaved) "Certificate saved" else "No certificate",
            ).joinToString(" · "),
        )
    }
}

@Composable
private fun ProgressLine(percent: Int, description: String) {
    UsageBar(
        percent / 100f,
        UsageLevel.Normal,
        Modifier.padding(top = 4.dp).semantics { contentDescription = description },
    )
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
