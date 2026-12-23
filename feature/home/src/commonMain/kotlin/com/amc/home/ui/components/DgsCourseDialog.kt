package com.amc.home.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.amc.home.domain.DgsCourseChoice

@Composable
internal fun DgsCourseDialog(courses: List<DgsCourseChoice>, onSelect: (String) -> Unit, onStop: () -> Unit) {
    val available = courses.filter { it.available }
    var selected by remember(available) { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = {},
        title = { Text("Choose your DGS course") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Select a course number. The app opens that course and reads its e-book. Assessments stay manual.")
                Column(Modifier.heightIn(max = 400.dp).verticalScroll(rememberScrollState()).selectableGroup()) {
                    available.forEachIndexed { index, course ->
                        Row(
                            Modifier.fillMaxWidth().selectable(
                                selected == course.id,
                                enabled =
                                course.available,
                                role = Role.RadioButton,
                                onClick = {
                                    selected =
                                        course.id
                                },
                            ).padding(vertical = 10.dp),
                        ) {
                            RadioButton(selected == course.id, onClick = null, enabled = course.available)
                            Column(Modifier.weight(1f).padding(start = 8.dp)) {
                                Text("${index + 1}. ${course.label}", style = MaterialTheme.typography.bodyLarge)
                                Text(
                                    listOfNotNull(
                                        course.code.takeIf {
                                            it.isNotBlank()
                                        },
                                        if (course.available) "Available" else "Unavailable on DGS",
                                    ).joinToString(" · "),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { selected?.let(onSelect) },
                enabled = available.any {
                    it.id == selected &&
                        it.available
                },
            ) { Text("Open course") }
        },
        dismissButton = { TextButton(onClick = onStop) { Text("Stop routine") } },
    )
}
