package com.fortnitecloudsync.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.fortnitecloudsync.data.ProgressActions
import com.fortnitecloudsync.data.ProgressUiState
import com.fortnitecloudsync.data.QuestLine

/**
 * The Quests tab: every tracked quest, one row each, with its name and its
 * progress number.
 *
 * The progress is the game's own count, such as `3 of 10`, or "progress not
 * available" when the quest text does not answer with the number needed. The name
 * comes from the quest text lookup, which is asked for the first time a row is
 * shown. Tapping a row says its description and its expiry. Nothing here changes
 * a quest.
 */
@Composable
fun QuestsTab(state: ProgressUiState, actions: ProgressActions) {
    val view = LocalView.current

    LaunchedEffect(Unit) { actions.load() }
    LaunchedEffect(state.noticeId) {
        if (state.notice.isNotBlank()) view.announceForAccessibility(state.notice)
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (state.busy) {
                        "Your quests. Reading."
                    } else {
                        "Your quests. Epic sends them from your account."
                    },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .weight(1f)
                        .semantics { heading() }
                )
                OutlinedButton(
                    onClick = actions.refresh,
                    enabled = !state.busy,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .semantics { contentDescription = "Refresh your quests" }
                ) {
                    Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(6.dp))
                    Text("Refresh quests")
                }
            }
        }

        item {
            Text(
                questCountLine(state),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.semantics { contentDescription = questCountLine(state) }
            )
        }

        item { Notice(state.notice) }

        if (state.quests.isEmpty()) {
            item {
                Text(
                    if (state.busy) "Reading your quests." else "No quests were found in your profile.",
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.semantics {
                        contentDescription =
                            if (state.busy) "Reading your quests." else "No quests were found in your profile."
                    }
                )
            }
        } else {
            items(state.quests, key = { it.templateId }) { quest ->
                QuestRow(quest, actions)
            }
        }
    }
}

private fun questCountLine(state: ProgressUiState): String {
    if (state.busy && state.quests.isEmpty()) return "Reading your quests."
    val count = state.quests.size
    return when (count) {
        0 -> "No tracked quests."
        1 -> "1 tracked quest."
        else -> "$count tracked quests."
    }
}

@Composable
private fun QuestRow(quest: QuestLine, actions: ProgressActions) {
    // The words are read the first time this row is shown.
    LaunchedEffect(quest.templateId) { actions.questText(quest.templateId) }
    val spoken = "Quest. " + quest.label + ". " + quest.progressText + ". " +
        if (quest.claimed) "Claimed." else "Not claimed."
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .clickable { actions.openQuest(quest.templateId) }
            .semantics { contentDescription = "$spoken Open this quest for its description." },
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(quest.label, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
            Text(
                quest.progressText + ", " + if (quest.claimed) "claimed" else "not claimed",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
