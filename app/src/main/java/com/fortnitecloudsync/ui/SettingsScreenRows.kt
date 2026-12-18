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
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val valueText = when {
        setting.kind == "keybind" && setting.display.isNotBlank() -> setting.display
        setting.kind == "choice" ->
            setting.choices.firstOrNull { it.value == setting.value }?.label ?: setting.value
        else -> if (setting.value.isBlank()) "Game default" else setting.value
    }
    // Only a choice or a number opens a control that changes the value. Any other
    // kind opens a dialog that only shows the text, so its row must not promise a
    // change it cannot make.
    val editable = setting.kind == "choice" || setting.kind == "number" ||
        isNumericTextSetting(setting)
    val spoken = settingSentence(
        label = setting.label,
        value = valueText,
        changed = setting.changed,
        description = if (setting.showDescription) setting.description else "",
        editable = editable
    )
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(enabled = enabled, onClick = onClick)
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
 * One setting in the words TalkBack hears: its name and its value, and nothing
 * else. `Controller, 5`, `Music Volume, 18`, `Language, English`, and
 * `Sensitivity, 5, changed` once the draft has changed it.
 *
 * The description is not said here. It is said in the dialog the row opens,
 * where he changes the value, so it is passed in only for the caller's sake and
 * is deliberately unused below.
 *
 * The tab is not said either. He is already in the tab, and a search result
 * opens the same dialog, so the row never names its tab.
 *
 * A row that cannot be changed ends with `Read only.`, so he knows why a tap
 * gives a text dialog and not a control.
 */
internal fun settingSentence(
    label: String,
    value: String,
    changed: Boolean,
    @Suppress("UNUSED_PARAMETER") description: String,
    editable: Boolean = true
): String = buildString {
    append(label)
    append(", ")
    append(value)
    if (changed) append(", changed")
    if (!editable) append(". Read only.")
}

/**
 * The name of one tab on this screen, in the words TalkBack hears: the tab's own
 * name. He is already in the tab, so the screen is never said here.
 */
internal fun settingsTabName(name: String): String = name

/** The controller look and turn speeds arrive as text rows but their apply methods take a number. */
internal fun isNumericTextSetting(setting: FortniteSetting): Boolean =
    setting.kind == "text" && (setting.id.startsWith("look/") || setting.id.startsWith("turn/"))
