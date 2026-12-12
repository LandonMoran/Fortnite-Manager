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
import androidx.compose.ui.semantics.clearAndSetSemantics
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
    val top = rememberTabTop()

    LaunchedEffect(Unit) { actions.load() }
    LaunchedEffect(state.noticeId) {
        if (state.notice.isNotBlank()) view.announceForAccessibility(state.notice)
    }

    if (state.pendingClaim != null) {
        // Both answers name the reward, so a button is never a bare "yes".
        ConfirmDialog(
            question = state.claimQuestion,
            body = "One reward is claimed now, and it is kept.",
            confirm = "Yes, claim ${state.pendingName}",
            dismiss = "No, keep ${state.pendingName}",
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
                        .tabTop(top)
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
                    Text("Refresh Battle Pass", modifier = Modifier.clearAndSetSemantics {})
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
                val ownedLine = ownedPassesHeading(state.ownedPasses.size)
                Text(
                    ownedLine,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.semantics {
                        heading()
                        contentDescription = ownedLine
                    }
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
                val heading = rewardsHeading(state.rewardGroups, state.rewardsLine)
                Text(
                    heading,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.semantics {
                        heading()
                        contentDescription = heading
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

/** One stat line. The text is the node, so it is not said a second time. */
@Composable
private fun StatLine(text: String) {
    if (text.isBlank()) return
    Text(text = text, style = MaterialTheme.typography.bodyLarge)
}

/** `Rewards, 150 rewards` once the count is read, and `Rewards` before that. */
internal fun rewardsHeading(groups: List<RewardGroupLine>, countLine: String): String {
    if (groups.isEmpty()) return "Rewards"
    val count = countLine.trim().trimEnd('.')
    return if (count.isBlank()) "Rewards" else "Rewards, $count"
}

/** `Other passes you own, 2 passes`: a heading says how many rows it holds. */
internal fun ownedPassesHeading(count: Int): String =
    "Other passes you own, " + if (count == 1) "1 pass" else "$count passes"

/** `Outfits, 12 rewards`: a group says how big it is before its rows. */
internal fun rewardGroupHeading(name: String, count: Int): String =
    name + ", " + if (count == 1) "1 reward" else "$count rewards"

/** One reward, said as one sentence: the name, its kind, its price and its state. */
internal fun rewardSentence(reward: RewardRowLine): String {
    val description = reward.description.trim()
    return reward.name + ". " + reward.rowLine + "." +
        if (description.isBlank()) "" else " $description"
}

@Composable
private fun RewardGroup(group: RewardGroupLine, actions: PassesActions) {
    val line = rewardGroupHeading(group.name, group.rows.size)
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
    group.rows.forEach { reward -> RewardRow(reward, actions) }
}

/**
 * One reward. Before a claim it is a button that says exactly what a tap does;
 * after a claim it is plain text, so it cannot be pressed again.
 */
@Composable
private fun RewardRow(reward: RewardRowLine, actions: PassesActions) {
    val spoken = rewardSentence(reward)

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            // The words are one node: the name, the kind, the price and the state
            // are heard as one sentence, not as four fragments.
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics(mergeDescendants = true) { contentDescription = spoken }
            ) {
                Text(
                    reward.name,
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.clearAndSetSemantics {}
                )
                Text(
                    reward.rowLine,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.clearAndSetSemantics {}
                )
                if (reward.description.isNotBlank()) {
                    Text(
                        reward.description,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.clearAndSetSemantics {}
                    )
                }
                if (reward.claimed) {
                    Text(
                        "Claimed",
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.clearAndSetSemantics {}
                    )
                }
            }
            if (!reward.claimed) {
                // The button says its action and its target, for example
                // "Claim Sprite Falls, free reward."
                Button(
                    onClick = { actions.askClaim(reward.offerId) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .semantics { contentDescription = reward.claimLabel }
                ) {
                    Text(reward.claimLabel, modifier = Modifier.clearAndSetSemantics {})
                }
            }
        }
    }
}
