package com.jagdeep.home.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.jagdeep.home.domain.*
import com.jagdeep.persistence.room.learning.LearningAccount

/** Sagar Mein Yog names without the avatar's letters; DGS names as they are. */
private fun shownName(name: String, key: String) = if (key.startsWith("dgs:")) name else shownSmyName(name)

@Composable
internal fun CourseProgressPanel(request: ProgressProfileRequest?, summary: CourseProgressSummary?, confirm: (String,String)->Unit) {
    if (request != null) {
        val detected = request.detectedProfileName
        var selected by remember(request.token, request.profiles, detected) {
            mutableStateOf(request.profiles.firstOrNull { profile ->
                detected != null && sameSmyPerson(profile.displayName, detected)
            }?.key ?: if (detected == null) request.profiles.firstOrNull()?.key else null)
        }
        var name by remember(request.token, detected) { mutableStateOf(detected.orEmpty()) }
        var profilesOpen by remember(request.token) { mutableStateOf(false) }
        AlertDialog(onDismissRequest = {}, title = { Text("Choose profile") }, text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (request.loading) Text("Loading profiles…")
                if (detected != null) Text("Found on page: $detected", style = MaterialTheme.typography.bodyMedium)
                if (request.profiles.isNotEmpty()) {
                    Box {
                        OutlinedButton(enabled = !request.loading, onClick = { profilesOpen = true }, modifier = Modifier.fillMaxWidth()) {
                            Text(request.profiles.firstOrNull { it.key == selected }?.let { shownName(it.displayName, it.key) } ?: "Choose saved profile")
                        }
                        DropdownMenu(expanded = profilesOpen, onDismissRequest = { profilesOpen = false }) {
                            request.profiles.forEach { profile ->
                                DropdownMenuItem(text = { Text(shownName(profile.displayName, profile.key)) }, onClick = { selected = profile.key; profilesOpen = false })
                            }
                        }
                    }
                }
                if (detected == null || selected == null && request.profiles.isNotEmpty()) {
                    OutlinedTextField(value = name, onValueChange = { if(it.length <= 120) name = it }, label = { Text("Or enter profile name") }, singleLine = true)
                }
            }
        }, confirmButton = { TextButton(enabled = !request.loading && (selected != null || name.isNotBlank()), onClick = { confirm(request.token, selected ?: name.trim()) }) { Text("Continue") } })
    }
    summary?.let { Text("Progress saved for ${shownName(it.displayName, it.account)}: ${it.records.count { row -> row.kind == "assessment" && row.status == "passed" }} passed assessment attempts.", style = MaterialTheme.typography.bodySmall) }
}

@Composable
internal fun CourseProgressHistory(accounts: List<LearningAccount>, summary: CourseProgressSummary?, allSummaries: List<CourseProgressSummary>, error: String?, load: (String)->Unit, loadAll: () -> Unit = {}) {
    var open by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<String?>(null) }
    TextButton(onClick = { open = true }) { Text("Saved progress by user") }
    if(open) AlertDialog(onDismissRequest = { open = false }, title = { Text("Saved learning progress") }, text = {
        Column(Modifier.heightIn(max = 500.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if(accounts.isEmpty()) Text("No saved profiles yet. Start a course routine to create one.")
            if (accounts.isNotEmpty()) TextButton(onClick = loadAll) { Text("Load all profiles") }
            allSummaries.forEach { history ->
                HorizontalDivider()
                Text(shownName(history.displayName, history.account), style = MaterialTheme.typography.titleMedium)
                ProgressModuleOverview(history)
            }
            accounts.forEach { profile -> TextButton(onClick = { selected = profile.key; load(profile.key) }) { Text(shownName(profile.displayName, profile.key)) } }
            error?.let { Text(it) }
            summary?.takeIf { it.account == selected }?.let { history ->
                HorizontalDivider()
                Text("Module overview", style = MaterialTheme.typography.titleMedium)
                ProgressModuleOverview(history)
                HorizontalDivider()
                Text("Details", style = MaterialTheme.typography.titleMedium)
                Text(shownName(history.displayName, history.account), style = MaterialTheme.typography.titleMedium)
                Text("Last progress check: ${com.jagdeep.home.ui.util.progressCheckedLabel(history.checkedAt)}")
                history.records.groupBy { it.course }.forEach { (course, rows) ->
                    HorizontalDivider()
                    if(rows.any {it.kind=="dgs-study"}) {
                        Text(com.jagdeep.home.ui.util.dgsHistoryText(rows),style=MaterialTheme.typography.bodySmall)
                    } else {
                    Text(course, style = MaterialTheme.typography.titleSmall)
                    rows.forEach { row -> Text(buildString {
                        append("${row.kind}: ${row.status}")
                        row.score?.let { append(" · $it%") }
                        append("\n${row.title}")
                        if(row.kind != "lesson") append("\n${row.details}")
                    }, style = MaterialTheme.typography.bodySmall) }
                    }
                }
            }
        }
    }, confirmButton = { TextButton(onClick = { open = false }) { Text("Close") } })
}

@Composable
private fun ProgressModuleOverview(history: CourseProgressSummary) {
    // The same counts that go to AMC (smyModules): videos, quizzes and the assessment per module.
    val counted = com.jagdeep.home.domain.amc.smyModules(history.records).associateBy { it.module }
    val modules = SAGAR_MEIN_YOG_MODULES.map { module ->
        val own = history.records.filter { com.jagdeep.home.domain.amc.smyModuleOf(it.course) == module }
        val video = own.filter { it.kind == "module-videos" }.maxByOrNull { it.observedAt }
        val assessment = own.filter { it.kind == "assessment" }.maxByOrNull { it.observedAt }
        val counts = counted[module]
        ModuleOverview(
            name = module,
            videos = video?.status == "completed" || (counts != null && counts.videosTotal > 0 && counts.videosCompleted >= counts.videosTotal),
            assessment = counts?.assessmentPassed == true,
            durationMillis = detailMetric(video?.details.orEmpty(), "durationMillis") + detailMetric(assessment?.details.orEmpty(), "durationMillis"),
            counts = counts,
        )
    }
    val videosTotal = modules.sumOf { it.counts?.videosTotal ?: com.jagdeep.home.domain.SMY_MODULE_VIDEOS.getValue(it.name) }
    Text(
        "${modules.count { it.videos && it.assessment }} / ${modules.size} modules complete · videos ${modules.sumOf { it.counts?.videosCompleted ?: 0 }}/$videosTotal · ${formatDuration(modules.sumOf { it.durationMillis })}",
        style = MaterialTheme.typography.bodySmall,
    )
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        modules.forEach { module ->
            val counts = module.counts
            Text(
                if (counts == null) {
                    "${module.name} · videos 0/${com.jagdeep.home.domain.SMY_MODULE_VIDEOS.getValue(module.name)} · not started"
                } else {
                    "${module.name} · videos ${counts.videosCompleted}/${counts.videosTotal} · quizzes ${counts.quizzesCompleted}/${counts.quizzesTotal}" +
                        (if (counts.quizAnswersLearned > 0) " (${counts.quizAnswersLearned} answers learned)" else "") +
                        " · assessment ${if (module.assessment) "passed" else "not passed"}" +
                        (if (counts.assessmentAttempts > 0) ", ${counts.assessmentAttempts} attempt${if (counts.assessmentAttempts == 1) "" else "s"}" else "") +
                        (counts.assessmentBestScore?.let { ", best ${it.toInt()}%" } ?: "")
                },
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

private data class ModuleOverview(
    val name: String,
    val videos: Boolean,
    val assessment: Boolean,
    val durationMillis: Long,
    val counts: com.jagdeep.home.domain.amc.AmcSmyModule? = null,
)

private fun formatDuration(millis: Long): String {
    val totalSeconds = millis / 1000
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return if (hours > 0) "${hours}h ${minutes}m" else "${minutes}m ${seconds}s"
}
