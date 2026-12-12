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
import androidx.compose.material3.Divider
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
import com.fortnitecloudsync.data.PassPageLine
import com.fortnitecloudsync.data.PassRewardLine
import com.fortnitecloudsync.data.PassesActions
import com.fortnitecloudsync.data.PassesUiState

/**
 * The Battle Pass tab: read only.
 *
 * The rewards keep the payload's own order and its own page grouping. There is
 * no tier number, because none is published, and there is no claim button,
 * because a claim spends a Battle Star for good.
 *
 * His quests are one section of this same list, under their own heading and
 * grouped by the categories the quests carry. There is no other quest screen.
 */
@Composable
fun PassesTab(state: PassesUiState, actions: PassesActions) {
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
                        "Your Battle Pass. Reading."
                    } else {
                        "Your Battle Pass. Rewards from your Epic account."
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
                        .semantics { contentDescription = "Refresh your Battle Pass" }
                ) {
                    Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(6.dp))
                    Text("Refresh Battle Pass")
                }
            }
        }

        item { Notice(state.notice) }

        // Said once, so no one waits for a claim button that is not there.
        item {
            Text(
                "This tab only reads. It cannot claim a reward.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.semantics {
                    contentDescription = "This tab only reads. It cannot claim a reward."
                }
            )
        }

        if (state.ownedPasses.isNotEmpty()) {
            item {
                Text(
                    "Other passes you own",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.semantics { heading() }
                )
            }
            items(state.ownedPasses, key = { "owned-" + it }) { line ->
                Text(
                    line,
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics { contentDescription = line }
                )
            }
        }

        if (state.seasonName.isNotBlank()) {
            item {
                Divider(modifier = Modifier.padding(vertical = 4.dp))
                Text(
                    state.seasonName,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.semantics {
                        heading()
                        contentDescription = state.seasonName
                    }
                )
            }
        }
        item { StatLine(state.levelText) }
        item { StatLine(state.starsText) }

        // His quests, inside the Battle Pass, one row each.
        questsSection(state)

        items(state.pages, key = { "page-" + it.number }) { page ->
            PageSection(page, actions)
        }
    }
}

@Composable
private fun StatLine(text: String) {
    if (text.isBlank()) return
    Text(
        text = text,
        style = MaterialTheme.typography.bodyLarge,
        modifier = Modifier.semantics { contentDescription = text }
    )
}

@Composable
private fun PageSection(page: PassPageLine, actions: PassesActions) {
    Text(
        page.label,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
            .semantics {
                heading()
                contentDescription = page.label
            }
    )
    page.rewards.forEach { reward ->
        RewardRow(reward, actions)
    }
}

@Composable
private fun RewardRow(reward: PassRewardLine, actions: PassesActions) {
    val spoken = "Reward. " + reward.name + ". " + reward.priceText + ". " +
        if (reward.claimed) "Claimed." else "Not claimed."
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .clickable { actions.openReward(reward.offerId) }
            .semantics { contentDescription = "$spoken Open this reward for its description." },
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(reward.name, style = MaterialTheme.typography.bodyLarge)
            Text(
                reward.priceText + ", " + if (reward.claimed) "claimed" else "not claimed",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
