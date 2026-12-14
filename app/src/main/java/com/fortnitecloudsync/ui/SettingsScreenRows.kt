package com.fortnitecloudsync.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fortnitecloudsync.data.model.FortniteSetting

@Composable
internal fun SectionHeading(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier
            .padding(top = 8.dp)
            .semantics {
                heading()
                contentDescription = text
            }
    )
}

@Composable
internal fun SettingRow(
    setting: FortniteSetting,
    tabName: String?,
    onClick: () -> Unit
) {
    val valueText = when (setting.kind) {
        "choice" -> setting.choices.firstOrNull { it.value == setting.value }?.label ?: setting.value
        else -> if (setting.value.isBlank()) "Game default" else setting.value
    }
    // Only a choice or a number opens a control that changes the value. Any other
    // kind opens a dialog that only shows the text, so its row must not promise a
    // change it cannot make.
    val editable = setting.kind == "choice" || setting.kind == "number"
    val spoken = settingSentence(
        label = setting.label,
        value = valueText,
        changed = setting.changed,
        description = if (setting.showDescription) setting.description else "",
        tabName = tabName,
        editable = editable
    )
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = spoken },
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = setting.label,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (setting.changed) FontWeight.SemiBold else FontWeight.Normal,
                    modifier = Modifier
                        .weight(1f)
                        .clearAndSetSemantics {}
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (setting.changed) "$valueText, changed" else valueText,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (setting.changed) MaterialTheme.colorScheme.tertiary
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.clearAndSetSemantics {}
                )
            }
            if (setting.showDescription && setting.description.isNotBlank()) {
                Text(
                    text = setting.description,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.clearAndSetSemantics {}
                )
            }
        }
    }
}

/**
 * One setting as one sentence: its name, its value, whether the draft changed it,
 * which tab holds it, and what choosing it does.
 *
 * A row that cannot be changed says `Read only.` instead of promising a change.
 */
internal fun settingSentence(
    label: String,
    value: String,
    changed: Boolean,
    description: String,
    tabName: String?,
    editable: Boolean = true
): String = buildString {
    append(label)
    append(". ")
    append(value)
    append(".")
    if (changed) append(" Changed.")
    if (description.isNotBlank()) {
        append(" ")
        append(description)
    }
    if (tabName != null) {
        append(" In the ")
        append(tabName)
        append(" tab.")
    }
    append(if (editable) " Choose this setting to change it." else " Read only.")
}
