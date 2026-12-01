package com.jagdeep.monitor.kit

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** Where a paged list stands: page [page] of [pageSize] items, [total] in all. */
data class PageInfo(val page: Int = 1, val pageSize: Int = 20, val total: Long = 0) {
    val pages: Int get() = if (total <= 0) 1 else ((total + pageSize - 1) / pageSize).toInt()
    val hasPrevious: Boolean get() = page > 1
    val hasNext: Boolean get() = page < pages

    /** "21–40 of 75", or "No results". */
    val summary: String
        get() = if (total <= 0) {
            "No results"
        } else {
            val first = (page - 1) * pageSize + 1
            val last = minOf(total, page.toLong() * pageSize)
            "$first–$last of $total"
        }
}

/** One page of a list from the server, with where it stands. */
data class Paged<T>(val items: List<T>, val info: PageInfo)

/** Previous and next for a paged list, with where it stands; nothing when everything fits on one page. */
@Composable
fun PageControls(info: PageInfo, onPrevious: () -> Unit, onNext: () -> Unit, modifier: Modifier = Modifier) {
    if (info.pages <= 1) return
    Row(
        modifier.fillMaxWidth().padding(horizontal = ContentSidePadding, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            info.summary,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        OutlinedButton(onClick = onPrevious, enabled = info.hasPrevious) { Text("Previous") }
        OutlinedButton(onClick = onNext, enabled = info.hasNext) { Text("Next") }
    }
}
