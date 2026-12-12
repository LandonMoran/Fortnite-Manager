package com.fortnitecloudsync.ui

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
import androidx.compose.material3.Button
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
import com.fortnitecloudsync.data.PassesActions
import com.fortnitecloudsync.data.PassesUiState
import com.fortnitecloudsync.data.RewardGroupLine
import com.fortnitecloudsync.data.RewardRowLine

/**
 * The Battle Pass tab: the season, his quests, then the rewards.
 *
 * The rewards keep the catalogue's own categories and their order. An unclaimed
 * row is a button whose spoken name says what the tap does, and it always asks
 * once before anything is sent. A claimed row is plain text.
 *
 * His quests are a section of this same list, under their own heading and
 * grouped by the categories the quests carry. There is no other quest screen.
 */
@Composable
fun PassesTab(state: PassesUiState, actions: PassesActions) {
    val view = LocalView.current

    LaunchedEffect(Unit) { actions.load() }
    LaunchedEffect(state.noticeId) {
        if (state.notice.isNotBlank()) view.announceForAccessibility(state.notice)
    }

    if (state.pendingClaim != null) {
        ConfirmDialog(
            question = state.claimQuestion,
            body = "One reward is claimed now, and it is kept.",
            confirm = "Yes, claim it",
            dismiss = "No, keep it",
            onConfirm = actions.confirmClaim,
            onDismiss = actions.cancelClaim
        )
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
                    enabled = !state.busy && !state.claimBusy,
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

        // Said once, in the header, and only when the profile proves it.
        if (state.poolLine.isNotBlank()) {
            item {
                Text(
                    state.poolLine,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.semantics { contentDescription = state.poolLine }
                )
            }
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

        // The rewards, after the quests, grouped by the catalogue's categories.
        if (state.rewardGroups.isNotEmpty()) {
            item {
                Divider(modifier = Modifier.padding(vertical = 4.dp))
                Text(
                    "Rewards",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.semantics {
                        heading()
                        contentDescription = "Rewards"
                    }
                )
                Text(
                    state.rewardsLine,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.semantics { contentDescription = state.rewardsLine }
                )
            }
            items(state.rewardGroups, key = { "group-" + it.name }) { group ->
                RewardGroup(group, actions)
            }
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
private fun RewardGroup(group: RewardGroupLine, actions: PassesActions) {
    Text(
        group.name,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
            .semantics {
                heading()
                contentDescription = group.name
            }
    )
    group.rows.forEach { reward -> RewardRow(reward, actions) }
}

/**
 * One reward. Before a claim it is a button that says exactly what a tap does;
 * after a claim it is plain text, so it cannot be pressed again.
 */
@Composable
private fun RewardRow(reward: RewardRowLine, actions: PassesActions) {
    val spoken = reward.name + ". " + reward.rowLine + "." +
        if (reward.description.isBlank()) "" else " " + reward.description

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(reward.name, style = MaterialTheme.typography.bodyLarge)
            Text(
                reward.rowLine,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (reward.description.isNotBlank()) {
                Text(reward.description, style = MaterialTheme.typography.bodySmall)
            }
            if (reward.claimed) {
                Text(
                    "Claimed",
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.semantics { contentDescription = spoken }
                )
            } else {
                Button(
                    onClick = { actions.askClaim(reward.offerId) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .semantics { contentDescription = reward.claimLabel + " " + spoken }
                ) {
                    Text(reward.claimLabel)
                }
            }
        }
    }
}
