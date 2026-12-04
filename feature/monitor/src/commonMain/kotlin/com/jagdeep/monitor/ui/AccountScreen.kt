package com.jagdeep.monitor.ui

import androidx.compose.ui.text.style.TextOverflow

import androidx.compose.material3.HorizontalDivider

import androidx.compose.material3.FilledTonalButton

import androidx.compose.foundation.layout.heightIn

import androidx.compose.foundation.layout.size

import androidx.compose.foundation.layout.Box

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.SwitchAccount
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.jagdeep.monitor.kit.ConfirmDialog
import com.jagdeep.monitor.kit.ContentSidePadding
import com.jagdeep.monitor.kit.MonitorTopBar
import com.jagdeep.monitor.kit.SectionCard
import com.jagdeep.monitor.kit.SupportingText
import com.jagdeep.shared.amc.AmcSync
import com.jagdeep.ui.components.LocalTopAppBarManager
import com.jagdeep.ui.components.TopAppBarState
import kotlinx.coroutines.launch
import com.jagdeep.shared.notifications.explanation
import com.jagdeep.shared.notifications.ProgressAlerts
import com.jagdeep.shared.notifications.NoProgressAlerts
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.Alignment
import androidx.compose.material3.Switch
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.Row

/**
 * Who is signed in and what they see here; on a phone that keeps several accounts (owner decision, 1 December 2026),
 * the others to switch to and adding one; and signing out (asked first). [routinesHere]: routines also run on this
 * phone (Android). [onBack] is set when the screen was opened from another one.
 */
@Composable
fun AccountScreen(amc: AmcSync, routinesHere: Boolean = false, onBack: (() -> Unit)? = null, alerts: ProgressAlerts = NoProgressAlerts,
    /** Settings, in the top bar (owner request, 4 December 2026: Settings isn't a tab on Android any more). */
    onOpenSettings: (() -> Unit)? = null) {
    val bars = LocalTopAppBarManager.current
    SideEffect {
        bars.value = TopAppBarState(content = {
            MonitorTopBar("Account", onBack) {
                if (onOpenSettings != null) androidx.compose.material3.IconButton(onClick = onOpenSettings) {
                    androidx.compose.material3.Icon(Icons.Outlined.Settings, contentDescription = "Settings")
                }
            }
        })
    }
    val state by amc.state.collectAsState()
    val account = state.account
    val others = state.otherAccounts.filter { it.id != null }
    val scope = rememberCoroutineScope()
    val notifications by alerts.state.collectAsState()
    var confirm by remember { mutableStateOf(false) }
    /** The account being switched to, while that is under way. */
    var switching by remember { mutableStateOf<String?>(null) }
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = ContentSidePadding, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        SectionCard(title = if (state.holdsSeveral) "Accounts on this phone" else "Signed in to AMC",
            icon = if (state.holdsSeveral) Icons.Outlined.SwitchAccount else Icons.Outlined.AccountCircle) {
            // One row per account (owner request, 4 December 2026): who, their role, and Switch for the others.
            AccountRow(account?.name ?: "Signed out", account?.roleLabel.orEmpty()) {
                if (account != null) Text("Signed in", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            }
            others.forEach { other ->
                HorizontalDivider()
                AccountRow(other.name, other.roleLabel) {
                    FilledTonalButton(
                        onClick = {
                            switching = other.id
                            scope.launch { try { amc.switchAccount(other.id!!) } finally { switching = null } }
                        },
                        enabled = switching == null,
                    ) { Text(if (switching == other.id) "Switching…" else "Switch") }
                }
            }
            if (state.holdsSeveral) {
                OutlinedButton(onClick = { scope.launch { amc.addAccount() } }, modifier = Modifier.padding(top = 4.dp)) {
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
                    if (routinesHere) "Routines also run on this phone, from Home." else "Routines run on your Mac or Windows computer, not on this phone.",
                ).joinToString(" "),
            )
        }
        // iPhone has no Settings tab; on Android this is in Settings.
        if (notifications.available) {
            SectionCard(title = "Notifications", icon = Icons.Outlined.Notifications) {
                Row(
                    Modifier.fillMaxWidth().toggleable(value = notifications.enabled, role = Role.Switch, onValueChange = alerts::setEnabled),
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
            onConfirm = { confirm = false; scope.launch { amc.signOut() } },
            onDismiss = { confirm = false },
        )
    }
}

/** One account: a round initial, the name and role, and [trailing] (Signed in, or Switch). */
@Composable
private fun AccountRow(name: String, role: String, trailing: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        androidx.compose.material3.Surface(shape = androidx.compose.foundation.shape.CircleShape, color = MaterialTheme.colorScheme.primaryContainer,
            modifier = Modifier.size(40.dp)) {
            Box(contentAlignment = Alignment.Center) {
                Text(name.trim().firstOrNull()?.uppercase() ?: "?", style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer)
            }
        }
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (role.isNotBlank()) Text(role, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        trailing()
    }
}
