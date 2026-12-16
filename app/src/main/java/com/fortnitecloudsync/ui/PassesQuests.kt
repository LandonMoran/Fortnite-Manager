package com.fortnitecloudsync.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.fortnitecloudsync.data.PassesActions
import com.fortnitecloudsync.data.PassesUiState
import com.fortnitecloudsync.data.QuestGroupLine
import com.fortnitecloudsync.data.QuestRowLine
import com.fortnitecloudsync.progress.QuestFilter

/**
 * The quest section inside the Battle Pass.
 *
 * The section starts with one heading that counts every quest the account has,
 * then one control that holds the seven filters and reads the chosen one, then
 * the age of the numbers and what the filter shows. One heading per group, then
 * one row per quest. A row is a single TalkBack node and its name is the one
 * sentence the view model built. Nothing here is a live region, so scrolling a
 * long list does not talk over itself.
 */
internal fun LazyListScope.questsSection(state: PassesUiState, actions: PassesActions) {
    val hasData = state.questGroups.isNotEmpty() ||
        state.questFilterLine.isNotBlank() ||
        state.questNotice.isNotBlank() ||
        state.questsBusy
    if (!hasData) return

    // The heading carries the whole count, not the filtered count, so the list he
    // is told about is the list the account holds.
    val headingLine = questsHeading(state.questLine)
    item(key = "quests-heading") {
        Text(
            headingLine,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 12.dp)
                .semantics {
                    heading()
                    contentDescription = headingLine
                }
        )
    }

    item(key = "quests-filter") {
        QuestFilterControl(current = state.questFilter, onPick = actions.setQuestFilter)
    }

    if (state.questAgeText.isNotBlank()) {
        item(key = "quests-age") { QuestLine(state.questAgeText) }
    }

    if (state.questFilterLine.isNotBlank()) {
        item(key = "quests-result") { QuestLine(state.questFilterLine) }
    }

    if (state.questGroups.isEmpty() && state.questsBusy) {
        item(key = "quests-count") { QuestLine("Reading your quests.") }
    }

    if (state.questNotice.isNotBlank()) {
        item(key = "quests-notice") { Notice(state.questNotice) }
    }

    state.questGroups.forEachIndexed { groupIndex, group ->
        if (group.name.isNotBlank()) {
            item(key = "quest-group-$groupIndex-" + group.name) { GroupHeading(group) }
        }
        itemsIndexed(group.rows, key = { rowIndex, row ->
            "quest-row-$groupIndex-$rowIndex-" + row.templateId
        }) { _, row -> QuestRowCard(row) }
    }
}

/** `Quests`, or `Quests, 298 quests` once the count is read. */
internal fun questsHeading(countLine: String): String {
    val count = countLine.trim().trimEnd('.')
    return if (count.isBlank()) "Quests" else "Quests, $count"
}

/**
 * The one control that holds the seven filters.
 *
 * The button says the filter that is on, and its seven values are one tap away
 * in a menu. Each value is a full-width row with at least 48 dp of height, its
 * own spoken name and its selected state. No icon, no long press, no swipe.
 */
@Composable
private fun QuestFilterControl(current: String, onPick: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }

    Box(modifier = Modifier.fillMaxWidth()) {
        OutlinedButton(
            onClick = { open = true },
            modifier = Modifier
                .heightIn(min = 48.dp)
                .semantics {
                    contentDescription = "Filter. $current. Choose one of seven filters."
                }
        ) {
            Text("Filter: $current", modifier = Modifier.clearAndSetSemantics { })
        }

        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            QuestFilter.values().forEach { option ->
                val chosen = option.spoken == current
                DropdownMenuItem(
                    text = { Text(option.spoken) },
                    onClick = {
                        open = false
                        onPick(option.name)
                    },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .semantics {
                            contentDescription = if (chosen) {
                                option.spoken + ", chosen"
                            } else {
                                option.spoken
                            }
                            selected = chosen
                        }
                )
            }
        }
    }
}

/** One short line of the quest section: the age or the filter result. */
@Composable
private fun QuestLine(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier
            .fillMaxWidth()
            .semantics { contentDescription = text }
    )
}

/** A group name with its count, so moving into a group says where it is. */
@Composable
private fun GroupHeading(group: QuestGroupLine) {
    val line = groupHeading(group.name, group.rows.size)
    Text(
        line,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
            .semantics {
                heading()
                contentDescription = line
            }
    )
}

/** `Daily, 12 quests`. One heading, with the count he needs to judge the list. */
internal fun groupHeading(name: String, count: Int): String =
    name + ", " + if (count == 1) "1 quest" else "$count quests"

/** One quest. The whole card is one node, and its name is the sentence. */
@Composable
private fun QuestRowCard(row: QuestRowLine) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .semantics(mergeDescendants = true) { contentDescription = row.sentence },
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            // The card already owns the sentence, so the text adds nothing.
            Text(
                row.sentence,
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.clearAndSetSemantics { }
            )
        }
    }
}
