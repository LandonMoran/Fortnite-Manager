package com.fortnitecloudsync.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.fortnitecloudsync.data.PassesUiState
import com.fortnitecloudsync.data.QuestGroupLine
import com.fortnitecloudsync.data.QuestRowLine

/**
 * The quest section inside the Battle Pass.
 *
 * One heading per group, then one row per quest. A row is a single TalkBack node
 * and its name is the one sentence the view model built: the description, the
 * progress and the state. Nothing here is a live region, so scrolling a long
 * list does not talk over itself.
 */
internal fun LazyListScope.questsSection(state: PassesUiState) {
    if (state.questGroups.isEmpty() && !state.questsBusy) return

    // The heading carries the count, so moving into the section says how big it is:
    // "Quests, 12 quests in 5 groups". While the list is still empty it says only
    // "Quests", and one short line below it says the list is being read.
    val headingLine = questsHeading(state.questGroups.size, state.questLine)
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

    if (state.questGroups.isEmpty()) {
        item(key = "quests-count") {
            Text(
                "Reading your quests.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.semantics {
                    contentDescription = "Reading your quests."
                }
            )
        }
    }

    if (state.questNotice.isNotBlank()) {
        item(key = "quests-notice") { Notice(state.questNotice) }
    }

    for (group in state.questGroups) {
        item(key = "quest-group-" + group.name) { GroupHeading(group) }
        items(group.rows, key = { "quest-row-" + it.templateId }) { row -> QuestRowCard(row) }
    }
}

/** `Quests`, or `Quests, 12 quests in 5 groups` once the count is read. */
internal fun questsHeading(groupCount: Int, countLine: String): String {
    if (groupCount == 0) return "Quests"
    val count = countLine.trim().trimEnd('.')
    return if (count.isBlank()) "Quests" else "Quests, $count"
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
                modifier = Modifier.clearAndSetSemantics {}
            )
        }
    }
}
