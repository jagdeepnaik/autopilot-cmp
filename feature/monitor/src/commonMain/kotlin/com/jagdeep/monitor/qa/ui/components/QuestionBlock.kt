package com.jagdeep.monitor.qa.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.jagdeep.monitor.qa.domain.QaOption
import com.jagdeep.monitor.kit.BadgeTone
import com.jagdeep.monitor.kit.StatusBadge

/** A label shown beside an option, such as "Submitted" or "Cosmos has". */
data class OptionMark(val label: String, val tone: BadgeTone)

/** A question and its numbered options, each with its [marks]. */
@Composable
internal fun QuestionBlock(
    question: String,
    options: List<QaOption>,
    marks: Map<Int, List<OptionMark>>,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(question, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
        options.forEach { option ->
            Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "${option.position}.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.widthIn(min = 24.dp),
                )
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(option.text, style = MaterialTheme.typography.bodyMedium)
                    val optionMarks = marks[option.position].orEmpty()
                    if (optionMarks.isNotEmpty()) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.padding(bottom = 2.dp),
                        ) {
                            optionMarks.forEach { StatusBadge(it.label, it.tone) }
                        }
                    }
                }
            }
        }
    }
}
