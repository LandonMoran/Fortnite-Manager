package com.fortnitecloudsync.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.fortnitecloudsync.data.model.FortniteSetting

@Composable
internal fun ChoiceSettingDialog(
    setting: FortniteSetting,
    onApply: (String, String) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(setting.label) },
        text = {
            Column {
                if (setting.showDescription && setting.description.isNotBlank()) {
                    Text(
                        text = setting.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(8.dp))
                }
                LazyColumn(modifier = Modifier.heightIn(max = 360.dp)) {
                    itemsIndexed(setting.choices, key = { index, choice ->
                        "choice-$index-" + choice.value
                    }) { _, choice ->
                        val selected = choice.value == setting.value
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clickable {
                                    onApply(setting.id, choice.value)
                                    onDismiss()
                                }
                                .semantics {
                                    contentDescription = choice.label +
                                        if (selected) ". Selected." else ". Choose this value."
                                },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            // The row above is the one control for this choice. The
                            // circle is drawn only: it takes no click and its
                            // semantics are cleared here, so one choice is never
                            // landed on twice.
                            Box(modifier = Modifier.clearAndSetSemantics { }) {
                                RadioButton(selected = selected, onClick = null)
                            }
                            Text(
                                text = choice.label,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier
                                    .padding(start = 8.dp)
                                    .clearAndSetSemantics { }
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.semantics {
                    contentDescription = "Close without choosing. Nothing changes."
                }
            ) { Text("Close without choosing") }
        }
    )
}

@Composable
internal fun TextSettingDialog(
    setting: FortniteSetting,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(setting.label) },
        text = {
            Column {
                val shown = if (setting.kind == "keybind" && setting.display.isNotBlank()) {
                    setting.display
                } else {
                    setting.value.ifBlank { "No value." }
                }
                Text(
                    text = shown,
                    style = MaterialTheme.typography.bodyMedium
                )
                if (setting.showDescription && setting.description.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = setting.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "This setting cannot be edited in this app. Change it in Fortnite.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.semantics {
                    contentDescription = "Close without choosing. Nothing changes."
                }
            ) { Text("Close without choosing") }
        }
    )
}
