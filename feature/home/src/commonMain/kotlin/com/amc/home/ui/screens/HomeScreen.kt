package com.amc.home.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AdsClick
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.amc.autopilot.navigation.TopLevel
import com.amc.home.domain.HomeUiState
import com.amc.home.domain.HomeViewModel
import com.amc.home.domain.Routine
import com.amc.home.domain.RoutineKind
import com.amc.home.ui.components.RunPanel
import com.amc.home.ui.util.availableKinds
import com.amc.home.ui.util.descriptionFor
import com.amc.home.ui.util.icon
import com.amc.home.ui.util.routineSummary
import com.amc.ui.components.AppBarTop
import com.amc.ui.components.LocalToastManager
import com.amc.ui.components.LocalTopAppBarManager
import com.amc.ui.components.TopAppBarState

/** The start destination: what's running, the action to change that, and every kind of routine. */
@Composable
fun HomeScreen(
    viewModel: HomeViewModel,
    appIcon: @Composable () -> Unit,
    onNewRoutine: (RoutineKind) -> Unit,
    onEditRoutine: (Routine) -> Unit,
    onOpenRunning: () -> Unit = {},
    /** Extra buttons in Home's top bar, for example the phone's update icon. */
    topBarActions: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {},
) {
    val state by viewModel.state.collectAsState()
    val toast = LocalToastManager.current
    LaunchedEffect(viewModel) { viewModel.messages.collect { toast.show(it) } }
    // Start (even for later), the hot key or a timer opens the running screen (owner request, 5 December 2026).
    LaunchedEffect(viewModel) { viewModel.openRunning.collect { onOpenRunning() } }
    // Only which dialog is open: nothing typed or sensitive, so it can be ordinary UI state.
    var choosingKind by remember { mutableStateOf(false) }
    if (choosingKind) {
        KindChooser(
            floatingControls = state.floatingControls,
            onChoose = { kind ->
                choosingKind = false
                onNewRoutine(kind)
            },
            onDismiss = { choosingKind = false },
        )
    }
    val topBarManager = LocalTopAppBarManager.current
    SideEffect {
        topBarManager.value = TopAppBarState(TopLevel.Home) {
            AppBarTop("Home", TopLevel.Home, {}, {}, {}, actions = topBarActions, titleIcon = appIcon)
        }
    }
    state.browserChoice?.let { choice ->
        com.amc.home.ui.components.BrowserChoiceDialog(choice, viewModel::startIn, viewModel::cancelBrowserChoice)
    }
    state.routinePendingDeletion?.let { routine ->
        AlertDialog(
            onDismissRequest = viewModel::cancelDeletion,
            title = { Text("Delete ${routine.name}?") },
            text = { Text("This removes the routine. Past runs stay in Activity.") },
            confirmButton = {
                TextButton(onClick = viewModel::confirmDeletion) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = viewModel::cancelDeletion) { Text("Cancel") } },
        )
    }
    if (state.isLoading) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }
    // Start-aligned under the title with a readable width, like Activity and Settings.
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.widthIn(max = 720.dp).fillMaxWidth().weight(1f)) {
            state.startProblem?.let { problem ->
                ListItem(
                    headlineContent = { Text("Didn't start", color = MaterialTheme.colorScheme.error) },
                    supportingContent = { Text(problem) },
                    trailingContent = { TextButton(onClick = viewModel::dismissStartProblem) { Text("Dismiss") } },
                )
            }
            // Start times show only on the running screen (owner request, 5 December 2026); Home just links to it.
            if (state.isActive || state.scheduled.isNotEmpty()) {
                ListItem(
                    headlineContent = {
                        Text(
                            when {
                                state.runs.size > 1 -> "${state.runs.size} routines are running"
                                state.isActive -> "A routine is running"
                                else -> "A routine is waiting to start"
                            },
                        )
                    },
                    supportingContent = {
                        Text("Open the running screen for status and actions. Going back here does not stop it.")
                    },
                    trailingContent = { FilledTonalButton(onClick = onOpenRunning) { Text("View running routine") } },
                )
                // Browser routines run side by side, one per browser (owner request, 4 December 2026).
                if (state.canStartAnother) {
                    ListItem(
                        headlineContent = { Text("Start ${state.selected?.name.orEmpty()} in another browser") },
                        supportingContent = { Text("Another Chrome profile is connected and free.") },
                        trailingContent = { FilledTonalButton(onClick = viewModel::start) { Text("Choose browser") } },
                    )
                }
            } else if (state.routines.isNotEmpty()) {
                RunPanel(
                    state, viewModel::start, viewModel::stop, viewModel::requestAccess,
                    onApproveAssessment = viewModel::approveAssessment,
                    onManualAnswer = viewModel::confirmManualAnswer,
                    onProgressProfile = viewModel::confirmProgressProfile,
                    onRetryAssessment = viewModel::retryAssessment,
                    onSaveReviewedAnswers = viewModel::saveReviewedAnswers,
                )
            }
            // With no routines, only the centred "No routines yet" shows (owner request, 5 December 2026).
            if (state.routines.isNotEmpty() || state.isActive ||
                state.scheduled.isNotEmpty()
            ) {
                HorizontalDivider(Modifier.padding(horizontal = 16.dp))
            }
            if (state.routines.isEmpty()) {
                EmptyRoutines(onNewRoutine = { choosingKind = true })
            } else {
                RoutineList(state, viewModel, { choosingKind = true }, onEditRoutine)
            }
        }
    }
}

@Composable
private fun RoutineList(
    state: HomeUiState,
    viewModel: HomeViewModel,
    onNewRoutine: () -> Unit,
    onEditRoutine: (Routine) -> Unit,
    onOpenRunning: () -> Unit = {},
) {
    // A running routine stays what it is until stopped, so changes wait until then.
    val editable = !state.isActive
    LazyColumn(Modifier.fillMaxWidth()) {
        item {
            Text(
                "Routines",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp).semantics {
                    heading()
                },
            )
        }
        items(state.routines, key = { it.id }) { routine ->
            val selected = routine.id == state.selected?.id
            ListItem(
                modifier = Modifier.selectable(selected = selected, enabled = editable, role = Role.RadioButton) {
                    viewModel.select(routine)
                },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                leadingContent = { RadioButton(selected = selected, onClick = null, enabled = editable) },
                headlineContent = { Text(routine.name) },
                supportingContent = { Text(routineSummary(routine)) },
                trailingContent = {
                    Row {
                        IconButton(onClick = { onEditRoutine(routine) }, enabled = editable) {
                            Icon(Icons.Default.Edit, contentDescription = "Edit ${routine.name}")
                        }
                        IconButton(onClick = { viewModel.requestDeletion(routine) }, enabled = editable) {
                            Icon(Icons.Default.DeleteOutline, contentDescription = "Delete ${routine.name}")
                        }
                    }
                },
            )
        }
        item {
            Row(
                Modifier.padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilledTonalButton(onClick = onNewRoutine) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text("New routine", Modifier.padding(start = 8.dp))
                }
            }
        }
    }
}

@Composable
private fun EmptyRoutines(onNewRoutine: () -> Unit) {
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Column(
            Modifier.widthIn(max = 420.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                Icons.Default.AdsClick,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(48.dp),
            )
            Text(
                "No routines yet",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.semantics {
                    heading()
                },
            )
            Text(
                "A routine clicks for you in any app, or works through Chrome pages. Only one runs at a time.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                FilledTonalButton(onClick = onNewRoutine) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text("New routine", Modifier.padding(start = 8.dp))
                }
            }
        }
    }
}

@Composable
private fun KindChooser(floatingControls: Boolean, onChoose: (RoutineKind) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New routine") },
        text = {
            Column {
                availableKinds(floatingControls).forEach { kind ->
                    ListItem(
                        modifier = Modifier.selectable(selected = false, role = Role.Button) { onChoose(kind) },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        leadingContent = {
                            Icon(kind.icon(), contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        },
                        headlineContent = { Text(kind.label) },
                        supportingContent = { Text(kind.descriptionFor(floatingControls)) },
                    )
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
