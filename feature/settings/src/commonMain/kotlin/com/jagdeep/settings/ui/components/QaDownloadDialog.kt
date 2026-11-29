package com.jagdeep.settings.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.jagdeep.settings.domain.QaDownloadOffer
import com.jagdeep.settings.ui.util.approximateCount

/**
 * Shown once, right after the first Cosmos sign-in on a computer without the Q&A databases: what will be
 * downloaded, and the choice between now and later. Closing it counts as Later.
 */
@Composable
internal fun QaDownloadDialog(offer: QaDownloadOffer, onDownload: () -> Unit, onLater: () -> Unit) {
    AlertDialog(
        onDismissRequest = onLater,
        title = { Text("Download the Q&A databases?") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Course routines answer questions from these databases. They now come from Cosmos instead of with the app:")
                offer.banks.forEach { bank ->
                    Row(Modifier.fillMaxWidth().padding(start = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(bank.label)
                        Text(if (bank.entries == 0) "learned as you go" else "${approximateCount(bank.entries)} entries", style = MaterialTheme.typography.bodySmall)
                    }
                }
                Text(
                    "About ${approximateCount(offer.totalEntries).removePrefix("about ")} entries in all. The download runs in the background, " +
                        "shows its progress here and can be cancelled; it continues where it stopped. After it, AutoPilot keeps the " +
                        "databases up to date and sends the answers you confirm, as Cosmos sync always does.",
                    style = MaterialTheme.typography.bodySmall,
                )
                Text("Course routines won't start until their database is downloaded.", style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { Button(onClick = onDownload) { Text("Download now") } },
        dismissButton = { TextButton(onClick = onLater) { Text("Later") } },
    )
}
