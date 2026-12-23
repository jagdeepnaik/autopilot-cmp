package com.amc.monitor.kit

import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow

/**
 * One chip showing the chosen value, which opens a menu of [choices]: the compact form of [ChoiceChips]. It is tinted
 * while something other than the first choice is chosen. [label] names it for screen readers ("Status").
 */
@Composable
fun <T> ChoiceMenu(
    label: String,
    choices: List<Choice<T>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    var open by remember { mutableStateOf(false) }
    val current = choices.firstOrNull { it.value == selected }
    Box(modifier) {
        FilterChip(
            selected = current != null && current != choices.firstOrNull(),
            onClick = { open = true },
            label = { Text(current?.label.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis) },
            trailingIcon = { Icon(Icons.Outlined.ArrowDropDown, contentDescription = null) },
            modifier = Modifier.semantics { contentDescription = "$label: ${current?.label.orEmpty()}" },
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            choices.forEach { choice ->
                DropdownMenuItem(
                    text = { Text(choice.label) },
                    onClick = {
                        open = false
                        onSelect(choice.value)
                    },
                    trailingIcon = if (choice.value ==
                        selected
                    ) {
                        ({ Icon(Icons.Outlined.Check, contentDescription = "Chosen") })
                    } else {
                        null
                    },
                )
            }
        }
    }
}
