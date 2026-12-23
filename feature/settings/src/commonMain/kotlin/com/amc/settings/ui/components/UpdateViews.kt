package com.amc.settings.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.amc.shared.update.AppUpdate
import com.amc.shared.update.UpdateInstall

@Composable
private fun transparentColors() = ListItemDefaults.colors(containerColor = Color.Transparent)

/** A short label for where the update is, for the desktop sidebar and the phone's icon: "Downloading 42%". */
fun updateLabel(offered: AppUpdate, install: UpdateInstall): String = when (install) {
    is UpdateInstall.Downloading -> if (install.totalBytes >
        0
    ) {
        "Downloading ${install.doneBytes * 100 / install.totalBytes}%"
    } else {
        "Downloading…"
    }

    is UpdateInstall.Downloaded -> if (install.waiting) "Installs when idle" else "Install ${install.update.version}"

    is UpdateInstall.Installing -> "Installing…"

    is UpdateInstall.Failed -> "Update failed"

    UpdateInstall.None -> "Update ${offered.version}"
}

/** The in-app update (Settings → About and the update window): download progress, Install, or why it failed with a way to try again. */
@Composable
fun UpdateRow(
    offered: com.amc.shared.update.AppUpdate,
    install: com.amc.shared.update.UpdateInstall,
    desktop: Boolean,
    onDownload: () -> Unit,
    onInstall: () -> Unit,
    onOpenPage: () -> Unit,
) {
    val update = when (install) {
        is com.amc.shared.update.UpdateInstall.Downloading -> install.update
        is com.amc.shared.update.UpdateInstall.Downloaded -> install.update
        is com.amc.shared.update.UpdateInstall.Installing -> install.update
        is com.amc.shared.update.UpdateInstall.Failed -> install.update
        com.amc.shared.update.UpdateInstall.None -> offered
    }
    val title = "Update available: ${update.version} (${update.build})"
    when (install) {
        com.amc.shared.update.UpdateInstall.None -> ListItem(
            colors = transparentColors(),
            headlineContent = {
                Text(title)
            },
            supportingContent = { Text("Downloads it from AMC and checks it before installing.") },
            trailingContent = { androidx.compose.material3.Button(onClick = onDownload) { Text("Download") } },
        )

        is com.amc.shared.update.UpdateInstall.Downloading -> ListItem(
            colors = transparentColors(),
            headlineContent = {
                Text(title)
            },
            supportingContent = {
                Column {
                    val total = install.totalBytes
                    Text(
                        if (total >
                            0
                        ) {
                            "Downloading… ${install.doneBytes * 100 / total}% of ${total / (1024 * 1024)} MB"
                        } else {
                            "Asking AMC for the update…"
                        },
                    )
                    if (total > 0) {
                        androidx.compose.material3.LinearProgressIndicator(
                            progress = { (install.doneBytes.toFloat() / total).coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                        )
                    } else {
                        androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 6.dp))
                    }
                }
            },
        )

        is com.amc.shared.update.UpdateInstall.Downloaded -> ListItem(
            colors = transparentColors(),
            headlineContent = { Text("Update ${update.version} (${update.build}) is ready") },
            supportingContent = {
                Text(
                    when {
                        install.waiting -> "Installs as soon as no routine runs or waits to start."
                        install.note != null -> install.note!!
                        desktop -> "Install closes AutoPilot, installs the update and opens AutoPilot again."
                        else -> "Android asks you to confirm the update."
                    },
                )
            },
            trailingContent = if (install.waiting) {
                null
            } else {
                (
                    {
                        androidx.compose.material3.Button(onClick = onInstall) { Text("Install") }
                    }
                    )
            },
        )

        is com.amc.shared.update.UpdateInstall.Installing -> ListItem(
            colors = transparentColors(),
            headlineContent = { Text("Installing ${update.version} (${update.build})…") },
            supportingContent = {
                Text(
                    if (desktop) {
                        "AutoPilot closes now and opens again when the update is installed."
                    } else {
                        "Follow Android's installer."
                    },
                )
            },
        )

        is com.amc.shared.update.UpdateInstall.Failed -> ListItem(
            colors = transparentColors(),
            headlineContent = {
                Text(title)
            },
            supportingContent = { Text(install.reason) },
            trailingContent = {
                Row {
                    TextButton(onClick = onOpenPage) { Text("AMC page") }
                    androidx.compose.material3.Button(onClick = onDownload) { Text("Try again") }
                }
            },
        )
    }
}
