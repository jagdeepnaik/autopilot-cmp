package com.amc.monitor.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.SwitchAccount
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.amc.monitor.kit.ConfirmDialog
import com.amc.monitor.kit.ContentSidePadding
import com.amc.monitor.kit.MonitorTopBar
import com.amc.monitor.kit.SectionCard
import com.amc.monitor.kit.SupportingText
import com.amc.shared.amc.AmcSync
import com.amc.shared.notifications.NoProgressAlerts
import com.amc.shared.notifications.ProgressAlerts
import com.amc.shared.notifications.explanation
import com.amc.ui.components.LocalTopAppBarManager
import com.amc.ui.components.TopAppBarState
import kotlinx.coroutines.launch

/**
 * Who is signed in and what they see here; on a phone that keeps several accounts (owner decision, 1 December 2026),
 * the others to switch to and adding one; and signing out (asked first). [routinesHere]: routines also run on this
 * phone (Android). [onBack] is set when the screen was opened from another one.
 */
@Composable
fun AccountScreen(
    amc: AmcSync,
    routinesHere: Boolean = false,
    onBack: (() -> Unit)? = null,
    alerts: ProgressAlerts = NoProgressAlerts,
    /** Settings, in the top bar (owner request, 4 December 2026: Settings isn't a tab on Android any more). */
    onOpenSettings: (() -> Unit)? = null,
) {
    val bars = LocalTopAppBarManager.current
    SideEffect {
        bars.value = TopAppBarState(content = {
            MonitorTopBar("Account", onBack) {
                if (onOpenSettings != null) {
                    androidx.compose.material3.IconButton(onClick = onOpenSettings) {
                        androidx.compose.material3.Icon(Icons.Outlined.Settings, contentDescription = "Settings")
                    }
                }
            }
        })
    }
    Column(
        Modifier.fillMaxWidth().verticalScroll(
            rememberScrollState(),
        ).padding(horizontal = ContentSidePadding, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) { AccountContent(amc, routinesHere, alerts) }
}

/**
 * The account's cards, without a top bar or scrolling: shown on the Account screen, and as Settings' Account section
 * on Android (owner request, 5 December 2026), where [alerts] is left out because Settings has its own notifications.
 */
@Composable
fun AccountContent(amc: AmcSync, routinesHere: Boolean, alerts: ProgressAlerts = NoProgressAlerts) {
    val state by amc.state.collectAsState()
    val account = state.account
    val others = state.otherAccounts.filter { it.id != null }
    val scope = rememberCoroutineScope()
    val notifications by alerts.state.collectAsState()
    var confirm by remember { mutableStateOf(false) }

    /** The account being switched to, while that is under way. */
    var switching by remember { mutableStateOf<String?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        SectionCard(
            title = if (state.holdsSeveral) "Accounts on this phone" else "Signed in to AMC",
            icon = if (state.holdsSeveral) Icons.Outlined.SwitchAccount else Icons.Outlined.AccountCircle,
        ) {
            // One row per account (owner request, 4 December 2026): who, their role, and Switch for the others.
            AccountRow(account?.name ?: "Signed out", account?.roleLabel.orEmpty()) {
                if (account !=
                    null
                ) {
                    Text(
                        "Signed in",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            others.forEach { other ->
                HorizontalDivider()
                AccountRow(other.name, other.roleLabel) {
                    FilledTonalButton(
                        onClick = {
                            switching = other.id
                            scope.launch {
                                try {
                                    amc.switchAccount(other.id!!)
                                } finally {
                                    switching = null
                                }
                            }
                        },
                        enabled = switching == null,
                    ) { Text(if (switching == other.id) "Switching…" else "Switch") }
                }
            }
            if (state.holdsSeveral) {
                OutlinedButton(onClick = {
                    scope.launch { amc.addAccount() }
                }, modifier = Modifier.padding(top = 4.dp)) {
                    Icon(Icons.Outlined.PersonAdd, contentDescription = null, modifier = Modifier.padding(end = 8.dp))
                    Text("Add account")
                }
                SupportingText("The admin approves this phone once for each account.")
            }
        }
        SectionCard(title = "On this phone", icon = Icons.Outlined.PhoneAndroid) {
            SupportingText(
                listOf(
                    if (account?.canReviewQa == true) {
                        "Progress shows every profile from every AutoPilot account and computer. Review has the " +
                            "answers waiting, the Q&A database and the copies to compare."
                    } else {
                        "Progress shows the profiles your own computers sent, with each person's progress from " +
                            "every computer."
                    },
                    if (routinesHere) {
                        "Routines also run on this phone, from Home."
                    } else {
                        "Routines run on your Mac " +
                            "or Windows computer, not on this phone."
                    },
                ).joinToString(" "),
            )
        }
        // iPhone has no Settings tab; on Android this is in Settings.
        if (notifications.available) {
            SectionCard(title = "Notifications", icon = Icons.Outlined.Notifications) {
                Row(
                    Modifier.fillMaxWidth().toggleable(
                        value = notifications.enabled,
                        role = Role.Switch,
                        onValueChange = alerts::setEnabled,
                    ),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Progress notifications", Modifier.weight(1f))
                    Switch(checked = notifications.enabled, onCheckedChange = null)
                }
                SupportingText(notifications.explanation())
            }
        }
        OutlinedButton(onClick = { confirm = true }, enabled = account != null) { Text("Sign out") }
    }
    if (confirm) {
        ConfirmDialog(
            title = "Sign out of ${account?.name ?: "AMC"}?",
            text = if (others.isEmpty()) {
                "You'll need your email and password to sign in again."
            } else {
                "Only this account is signed out; ${others.first().name} takes over. You'll need this account's email and password to add it again."
            },
            confirmLabel = "Sign out",
            onConfirm = {
                confirm = false
                scope.launch { amc.signOut() }
            },
            onDismiss = { confirm = false },
        )
    }
}

/**
 * Android Settings' Account group (owner request, 5 December 2026: grouped like the rest of Settings): one row per
 * account on this phone (Signed in, or Switch), Add account, what this phone shows, and Sign out, as plain rows.
 */
@Composable
fun AccountSettingsRows(amc: AmcSync, routinesHere: Boolean) {
    val state by amc.state.collectAsState()
    val account = state.account
    val others = state.otherAccounts.filter { it.id != null }
    val scope = rememberCoroutineScope()
    var confirm by remember { mutableStateOf(false) }
    var switching by remember { mutableStateOf<String?>(null) }
    val rowColors = androidx.compose.material3.ListItemDefaults.colors(
        containerColor = androidx.compose.ui.graphics.Color.Transparent,
    )
    Column {
        androidx.compose.material3.ListItem(
            colors = rowColors,
            leadingContent = { AccountInitial(account?.name ?: "?") },
            headlineContent = { Text(account?.name ?: "Signed out", maxLines = 1, overflow = TextOverflow.Ellipsis) },
            supportingContent = {
                Text(
                    listOf(
                        account?.roleLabel.orEmpty(),
                        if (account !=
                            null
                        ) {
                            "Signed in"
                        } else {
                            ""
                        },
                    ).filter { it.isNotBlank() }.joinToString(" · "),
                )
            },
        )
        others.forEach { other ->
            androidx.compose.material3.ListItem(
                colors = rowColors,
                leadingContent = { AccountInitial(other.name) },
                headlineContent = { Text(other.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                supportingContent = { if (other.roleLabel.isNotBlank()) Text(other.roleLabel) },
                trailingContent = {
                    FilledTonalButton(
                        onClick = {
                            switching = other.id
                            scope.launch {
                                try {
                                    amc.switchAccount(other.id!!)
                                } finally {
                                    switching =
                                        null
                                }
                            }
                        },
                        enabled = switching == null,
                    ) { Text(if (switching == other.id) "Switching…" else "Switch") }
                },
            )
        }
        if (state.holdsSeveral) {
            androidx.compose.material3.ListItem(
                colors = rowColors,
                modifier = Modifier.clickable(role = androidx.compose.ui.semantics.Role.Button) {
                    scope.launch { amc.addAccount() }
                },
                leadingContent = { Icon(Icons.Outlined.PersonAdd, contentDescription = null) },
                headlineContent = { Text("Add account") },
                supportingContent = { Text("The admin approves this phone once for each account.") },
            )
        }
        androidx.compose.material3.ListItem(
            colors = rowColors,
            leadingContent = { Icon(Icons.Outlined.PhoneAndroid, contentDescription = null) },
            headlineContent = { Text("On this phone") },
            supportingContent = {
                Text(
                    listOf(
                        if (account?.canReviewQa ==
                            true
                        ) {
                            "Progress shows every profile from every AutoPilot account and computer; Review has the answers waiting."
                        } else {
                            "Progress shows the profiles your own computers sent."
                        },
                        if (routinesHere) "Routines also run here, from Home." else "Routines run on your computer.",
                    ).joinToString(" "),
                )
            },
        )
        androidx.compose.material3.ListItem(
            colors = rowColors,
            modifier = Modifier.clickable(enabled = account != null, role = androidx.compose.ui.semantics.Role.Button) {
                confirm =
                    true
            },
            leadingContent = {
                Icon(
                    Icons.AutoMirrored.Outlined.Logout,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                )
            },
            headlineContent = { Text("Sign out", color = MaterialTheme.colorScheme.error) },
            supportingContent = {
                Text(
                    if (others.isEmpty()) {
                        "You'll need your email and password to sign in again."
                    } else {
                        "Only ${account?.name ?: "this account"} signs out; ${others.first().name} takes over."
                    },
                )
            },
        )
    }
    if (confirm) {
        ConfirmDialog(
            title = "Sign out of ${account?.name ?: "AMC"}?",
            text = if (others.isEmpty()) {
                "You'll need your email and password to sign in again."
            } else {
                "Only this account is signed out; ${others.first().name} takes over. You'll need this account's email and password to add it again."
            },
            confirmLabel = "Sign out",
            onConfirm = {
                confirm = false
                scope.launch { amc.signOut() }
            },
            onDismiss = { confirm = false },
        )
    }
}

/** A round initial for an account row. */
@Composable
private fun AccountInitial(name: String) {
    androidx.compose.material3.Surface(
        shape = androidx.compose.foundation.shape.CircleShape,
        color = MaterialTheme.colorScheme.primaryContainer,
        modifier = Modifier.size(40.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                name.trim().firstOrNull()?.uppercase() ?: "?",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
        }
    }
}

/**
 * Switching accounts from a top bar (owner request, 5 December 2026: prominent in Settings): the signed-in account's
 * name with a switch icon; tapping lists the other accounts on this phone to switch to, and Add account.
 */
@Composable
fun SwitchAccountAction(amc: AmcSync) {
    val state by amc.state.collectAsState()
    val account = state.account ?: return
    val others = state.otherAccounts.filter { it.id != null }
    val scope = rememberCoroutineScope()
    var open by remember { mutableStateOf(false) }
    var switching by remember { mutableStateOf(false) }
    Box {
        androidx.compose.material3.FilledTonalButton(
            onClick = { open = true },
            enabled = !switching,
            contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 12.dp, end = 8.dp),
            modifier = Modifier.padding(end = 8.dp).semantics {
                contentDescription =
                    "Switch account, signed in as ${account.name}"
            },
        ) {
            Icon(Icons.Outlined.SwitchAccount, contentDescription = null, modifier = Modifier.size(18.dp))
            Text(
                if (switching) "Switching…" else account.name.trim().substringBefore(' '),
                Modifier.padding(start = 6.dp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Icon(Icons.Outlined.ArrowDropDown, contentDescription = null)
        }
        androidx.compose.material3.DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            androidx.compose.material3.DropdownMenuItem(
                text = {
                    Column {
                        Text(account.name)
                        Text(
                            "Signed in",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                },
                leadingIcon = { Icon(Icons.Outlined.AccountCircle, contentDescription = null) },
                onClick = { open = false },
            )
            others.forEach { other ->
                androidx.compose.material3.DropdownMenuItem(
                    text = {
                        Column {
                            Text(other.name)
                            if (other.roleLabel.isNotBlank()) {
                                Text(
                                    other.roleLabel,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                    },
                    leadingIcon = { Icon(Icons.Outlined.SwitchAccount, contentDescription = null) },
                    onClick = {
                        open = false
                        switching = true
                        scope.launch {
                            try {
                                amc.switchAccount(other.id!!)
                            } finally {
                                switching = false
                            }
                        }
                    },
                )
            }
            if (state.holdsSeveral) {
                HorizontalDivider()
                androidx.compose.material3.DropdownMenuItem(
                    text = { Text("Add account") },
                    leadingIcon = { Icon(Icons.Outlined.PersonAdd, contentDescription = null) },
                    onClick = {
                        open = false
                        scope.launch { amc.addAccount() }
                    },
                )
            }
        }
    }
}

/** One account: a round initial, the name and role, and [trailing] (Signed in, or Switch). */
@Composable
private fun AccountRow(name: String, role: String, trailing: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        androidx.compose.material3.Surface(
            shape = androidx.compose.foundation.shape.CircleShape,
            color = MaterialTheme.colorScheme.primaryContainer,
            modifier = Modifier.size(40.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text(
                    name.trim().firstOrNull()?.uppercase() ?: "?",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
        }
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (role.isNotBlank()) {
                Text(
                    role,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        trailing()
    }
}
