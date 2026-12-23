package com.amc.settings.ui.screens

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.amc.autopilot.navigation.TopLevel
import com.amc.settings.ui.util.amcPendingText
import com.amc.settings.ui.util.amcStatusText
import com.amc.settings.ui.util.runLogsText
import com.amc.settings.ui.util.timeOfDay
import com.amc.shared.amc.AmcSync
import com.amc.shared.amc.AmcSyncEvent
import com.amc.shared.diagnostics.NoRunLogFiles
import com.amc.shared.diagnostics.RunLogFiles
import com.amc.ui.components.AppBarTop
import com.amc.ui.components.LocalToastManager
import com.amc.ui.components.LocalTopAppBarManager
import com.amc.ui.components.TopAppBarState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The desktop's AMC sync section (owner request, 3 December 2026): everything about AMC in one place. [accountRows]
 * are the account rows (sign out, password, Q&A databases, AMC website, admin pages, run logs; they left Settings the
 * same day); without them a short status shows. Below: every exchange with AMC since the app started.
 */
@Composable
fun AmcSyncScreen(
    amcSync: AmcSync,
    onBack: () -> Unit,
    runLogFiles: RunLogFiles = NoRunLogFiles,
    now: () -> Long = { kotlin.time.Clock.System.now().toEpochMilliseconds() },
    accountRows: (@Composable () -> Unit)? = null,
) {
    val state by amcSync.state.collectAsState()
    val topBarManager = LocalTopAppBarManager.current
    val toast = LocalToastManager.current
    val scope = rememberCoroutineScope()
    SideEffect {
        topBarManager.value = TopAppBarState(TopLevel.Sync) { AppBarTop("AMC sync", TopLevel.Sync, onBack, {}, {}) }
    }
    // Re-reads the clock every minute so "5 minutes ago" stays true while the screen is open.
    var clock by remember { mutableLongStateOf(now()) }
    LaunchedEffect(state) {
        while (true) {
            clock = now()
            delay(60_000)
        }
    }
    val transparent = ListItemDefaults.colors(containerColor = Color.Transparent)
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(Modifier.fillMaxSize().widthIn(max = 840.dp)) {
            item {
                SectionTitle("Account and status", first = true)
                accountRows?.invoke()
            }
            if (accountRows == null) {
                item {
                    val account = state.account
                    ListItem(
                        colors = transparent,
                        headlineContent = {
                            Text(
                                if (account !=
                                    null
                                ) {
                                    "Signed in as ${account.name}"
                                } else {
                                    "Not signed in"
                                },
                            )
                        },
                        supportingContent = {
                            Text(
                                if (account != null) amcStatusText(state, clock) else "Sign in to sync.",
                                Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                            )
                        },
                        trailingContent = {
                            TextButton(
                                onClick = amcSync::syncNow,
                                enabled =
                                account != null && !state.syncing && !state.passwordChangeRequired,
                            ) {
                                Text(if (state.syncing) "Syncing…" else "Sync now")
                            }
                        },
                    )
                    ListItem(
                        colors = transparent,
                        headlineContent = { Text("Your answers") },
                        supportingContent = { Text(amcPendingText(state.pendingUploads)) },
                    )
                    if (runLogFiles.isAvailable) {
                        ListItem(
                            colors = transparent,
                            headlineContent = { Text("Run logs") },
                            supportingContent = {
                                Text(runLogsText(state.runLogsWaiting, account != null, state.available))
                            },
                            trailingContent = {
                                TextButton(onClick = {
                                    scope.launch { runLogFiles.openFolder()?.let { toast.show(it) } }
                                }) { Text("Open folder") }
                            },
                        )
                    }
                }
            }
            item {
                SectionTitle("Activity")
                Text(
                    "Every exchange with AMC since AutoPilot started, newest first.",
                    Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (state.history.isEmpty()) {
                    Text(
                        "Nothing yet. Answers sync at start, before each routine, after each saved answer, every 2 minutes while a routine runs and every 15 minutes otherwise.",
                        Modifier.padding(16.dp),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            items(state.history, key = { "${it.atMillis}:${it.what}:${it.result}" }) { event -> SyncEventRow(event) }
        }
    }
}

/** The AMC sync section with its account rows, driven by the same view model as Settings. */
@Composable
fun AmcSyncScreen(
    viewModel: com.amc.settings.domain.SettingsViewModel,
    onBack: () -> Unit,
    runLogFiles: RunLogFiles = NoRunLogFiles,
    onOpenAccounts: () -> Unit = {},
    onOpenMachines: () -> Unit = {},
) {
    val state by viewModel.state.collectAsState()
    val toast = LocalToastManager.current
    LaunchedEffect(viewModel) { viewModel.messages.collect { toast.show(it) } }
    AmcSyncScreen(viewModel.amc, onBack = onBack, runLogFiles = runLogFiles, accountRows = {
        com.amc.settings.ui.components.AmcSyncSection(
            state.amc, state.amcSigningIn, state.amcSignInProblem,
            onSignIn = viewModel::signInToAmc, onSyncNow = viewModel::syncAmcNow, onSignOut = viewModel::signOutOfAmc,
            runLogsAvailable = state.runLogsAvailable, onOpenRunLogs = viewModel::openRunLogsFolder,
            machinePending = state.amcMachinePending,
            changingPassword = state.amcChangingPassword,
            passwordProblem =
            state.amcPasswordProblem,
            onChangePassword = viewModel::changeAmcPassword,
            openingAmc = state.amcOpeningBrowser, onOpenAmc = viewModel::openAmc,
            onOpenAccounts = onOpenAccounts, onOpenMachines = onOpenMachines,
            onDownloadQa = viewModel::downloadQaDatabases, onCancelQaDownload = viewModel::cancelQaDownload,
        )
    })
}

@Composable
private fun SectionTitle(title: String, first: Boolean = false) {
    if (!first) HorizontalDivider(Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp))
    Text(
        title,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp).semantics { heading() },
    )
}

/** One exchange: time, what, result; a failure is marked and coloured. */
@Composable
internal fun SyncEventRow(event: AmcSyncEvent) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            if (event.ok) Icons.Default.CheckCircle else Icons.Default.ErrorOutline,
            contentDescription = if (event.ok) "Done" else "Failed",
            tint = if (event.ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
            modifier = Modifier.size(18.dp),
        )
        Text(
            timeOfDay(event.atMillis),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.widthIn(min = 64.dp),
        )
        Column(Modifier.weight(1f)) {
            Text(event.what, style = MaterialTheme.typography.bodyMedium)
            Text(
                event.result,
                style = MaterialTheme.typography.bodySmall,
                color = if (event.ok) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
            )
        }
    }
}
