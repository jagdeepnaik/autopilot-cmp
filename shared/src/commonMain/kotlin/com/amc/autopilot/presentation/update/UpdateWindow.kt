package com.amc.autopilot.presentation.update

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalUriHandler
import com.amc.settings.ui.components.UpdateRow
import com.amc.settings.ui.components.updateLabel
import com.amc.shared.update.UpdateCheck
import com.amc.shared.update.UpdateInstall
import com.amc.ui.navigation.MainNavigationItem

/** The update's icon: a download arrow, or a warning when it failed. */
fun updateIcon(install: UpdateInstall): ImageVector =
    if (install is UpdateInstall.Failed) Icons.Default.ErrorOutline else Icons.Default.Download

/**
 * The desktop sidebar's update entry above Help (owner request, 5 December 2026): only while an update is offered,
 * labelled with where it is ("Downloading 42%", "Install 1.23.4").
 */
@Composable
fun updateSidebarItem(update: UpdateCheck): MainNavigationItem? {
    val offered by update.update.collectAsState()
    val install by update.install.collectAsState()
    val shown = offered ?: return null
    return MainNavigationItem(updateLabel(shown, install), updateIcon(install))
}

/** The phone's update icon in Home's top bar, with a dot while the update waits for you; nothing when none is offered. */
@Composable
fun UpdateTopBarButton(update: UpdateCheck, onClick: () -> Unit) {
    val offered by update.update.collectAsState()
    val install by update.install.collectAsState()
    val shown = offered ?: return
    IconButton(onClick = onClick) {
        BadgedBox(badge = { if (install is UpdateInstall.Downloaded || install is UpdateInstall.Failed) Badge() }) {
            Icon(
                updateIcon(install),
                contentDescription = updateLabel(shown, install),
                tint = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

/** The update window: the same progress, Install and failure as Settings → About. */
@Composable
fun UpdateWindow(update: UpdateCheck, desktop: Boolean, onDismiss: () -> Unit) {
    val offered by update.update.collectAsState()
    val install by update.install.collectAsState()
    val shown = offered ?: return onDismiss()
    val uriHandler = LocalUriHandler.current
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(updateIcon(install), contentDescription = null) },
        title = { Text("Update AutoPilot") },
        text = {
            if (update.installsInApp) {
                UpdateRow(
                    shown,
                    install,
                    desktop,
                    onDownload = update::download,
                    onInstall = update::installNow,
                    onOpenPage = { runCatching { uriHandler.openUri(shown.downloadUrl) } },
                )
            } else {
                Text("Version ${shown.version} (${shown.build}) is available on AMC's Downloads page.")
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
        dismissButton = if (update.installsInApp) {
            null
        } else {
            (
                {
                    TextButton(onClick = {
                        runCatching { uriHandler.openUri(shown.downloadUrl) }
                    }) { Text("Open Downloads") }
                }
                )
        },
    )
}
