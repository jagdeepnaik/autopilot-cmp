package com.jagdeep.monitor.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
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
import com.jagdeep.shared.cosmos.CosmosAccount
import com.jagdeep.shared.cosmos.CosmosSync
import com.jagdeep.ui.components.LocalTopAppBarManager
import com.jagdeep.ui.components.TopAppBarState
import kotlinx.coroutines.launch

/** What this account sees on the phone, in words. */
fun CosmosAccount.monitorRole(): String = when {
    isAdmin -> "Admin"
    canReviewQa -> "AutoPilot Reviewer"
    else -> "AutoPilot User"
}

/** Who is signed in and what they see here, and signing out (asked first). */
@Composable
fun AccountScreen(cosmos: CosmosSync) {
    val bars = LocalTopAppBarManager.current
    SideEffect { bars.value = TopAppBarState(content = { MonitorTopBar("Account", onBack = null) }) }
    val state by cosmos.state.collectAsState()
    val account = state.account
    val scope = rememberCoroutineScope()
    var confirm by remember { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = ContentSidePadding, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        SectionCard(title = "Signed in to Cosmos", icon = Icons.Outlined.AccountCircle) {
            Text(account?.name ?: "Signed out", style = MaterialTheme.typography.titleMedium)
            if (account != null) Text(account.monitorRole(), style = MaterialTheme.typography.bodyMedium)
        }
        SectionCard(title = "On this phone", icon = Icons.Outlined.PhoneAndroid) {
            SupportingText(
                if (account?.canReviewQa == true) {
                    "SMY progress shows every profile from every AutoPilot account and computer. Review has the " +
                        "answers waiting, the Q&A database and the copies to compare."
                } else {
                    "SMY progress shows the profiles your own computers sent, with each person's progress from " +
                        "every computer. Routines run on your Mac or Windows computer, not on this phone."
                },
            )
        }
        OutlinedButton(onClick = { confirm = true }, enabled = account != null) { Text("Sign out") }
    }
    if (confirm) {
        ConfirmDialog(
            title = "Sign out of Cosmos?",
            text = "You'll need your email and password to sign in again.",
            confirmLabel = "Sign out",
            onConfirm = { confirm = false; scope.launch { cosmos.signOut() } },
            onDismiss = { confirm = false },
        )
    }
}
