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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.fortnitecloudsync.data.PassChoiceLine
import com.fortnitecloudsync.data.PassesActions
import com.fortnitecloudsync.data.PassesUiState
import com.fortnitecloudsync.data.RewardGroupLine
import com.fortnitecloudsync.data.RewardRowLine

/**
 * The Passes tab: the three passes, then the rewards of the open one.
 *
 * The three choices are the first thing in the list, each one TalkBack node that
 * says its pass by name. Under them are that pass's season, its level against
 * its cap, its currency and its ownership line, then its rewards.
 *
 * His quests are a section of this same list, under their own heading, and they
 * show on the Battle Pass only, because they are Battle Royale quests. There is
 * no other quest screen.
 */
@Composable
fun PassesTab(state: PassesUiState, actions: PassesActions) {
    val view = LocalView.current
    val top = rememberTabTop()
    val lifecycleOwner = LocalLifecycleOwner.current
    // The quests are live only while their section is on screen and this app is
    // in front. Choosing another pass, leaving the tab, or going to another app
    // ends the watch, so nothing is read in the background.
    val questsOpen = battlePassOpen(state)

    LaunchedEffect(Unit) { actions.load() }
    LaunchedEffect(state.noticeId) {
        if (state.notice.isNotBlank()) view.announceForAccessibility(state.notice)
    }

    DisposableEffect(lifecycleOwner, questsOpen) {
        if (!questsOpen) return@DisposableEffect onDispose { }
        actions.questSectionOpened()
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> actions.questForeground()
                Lifecycle.Event.ON_PAUSE -> actions.questBackground()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            actions.questSectionClosed()
        }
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
                        "Your Passes. Reading."
                    } else {
                        "Your Passes. Rewards from your Epic account."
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
                        .semantics { contentDescription = "Refresh your passes" }
                ) {
                    Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(6.dp))
                    Text("Refresh", modifier = Modifier.clearAndSetSemantics { })
                }
            }
        }

        item { Notice(state.notice) }

        if (state.passChoices.isNotEmpty()) {
            item { PassChoices(state.passChoices, actions) }
        }

        // Said once, and only when the profile proves it.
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

        if (state.passName.isNotBlank()) {
            item {
                val title = passTitle(state.passName, state.seasonName)
                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                Text(
                    title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.semantics {
                        heading()
                        contentDescription = title
                    }
                )
            }
        }
        item { StatLine(state.levelText) }
        item { StatLine(state.currencyText) }
        item { StatLine(state.passLine) }

        // One sentence when this pass has no proved claim. Nothing to tap.
        if (state.claimLine.isNotBlank()) {
            item {
                Text(
                    state.claimLine,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.semantics { contentDescription = state.claimLine }
                )
            }
        }

        // His Battle Royale quests, inside the Battle Pass only.
        if (battlePassOpen(state)) questsSection(state, actions)

        // The rewards, grouped by the catalogue's own categories.
        if (state.rewardGroups.isNotEmpty()) {
            item {
                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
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
            // The index is in the key, so two categories that share a title can
            // never give the list two equal keys (which would crash the tab).
            itemsIndexed(state.rewardGroups, key = { index, group -> "group-$index-" + group.name }) { _, group ->
                RewardGroup(group, actions)
            }
        } else if (state.rewardsNotice.isNotBlank()) {
            item {
                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                Text(
                    "Rewards",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.semantics {
                        heading()
                        contentDescription = "Rewards"
                    }
                )
                Notice(state.rewardsNotice)
            }
        }
    }
}

/**
 * True when the open pass is the Battle Pass, whose quests these are. Before the
 * choices are read there is no chosen pass, and the quests still show.
 */
private fun battlePassOpen(state: PassesUiState): Boolean =
    state.passChoices.none { it.chosen } || state.passChoices.any { it.chosen && it.modeId == "br" }

/**
 * The three passes, one TalkBack node each. The button says its pass by name and
 * its chosen state, and nothing else: no mode id is ever read aloud.
 */
@Composable
private fun PassChoices(choices: List<PassChoiceLine>, actions: PassesActions) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        for (choice in choices) {
            // The chosen pass is said as chosen, so a tap is never a surprise.
            val spoken = if (choice.chosen) choice.name + ", chosen" else choice.name
            OutlinedButton(
                onClick = { actions.choose(choice.modeId) },
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .semantics {
                        contentDescription = spoken
                        selected = choice.chosen
                    }
            ) {
                Text(choice.name, modifier = Modifier.clearAndSetSemantics { })
            }
        }
    }
}

/** `LEGO Pass, Winter Wishes`, or just the pass name when no season is read. */
internal fun passTitle(passName: String, seasonName: String): String {
    val season = seasonName.trim()
    return if (season.isEmpty()) passName else "$passName, $season"
}

/** One stat line. The text is the node, so it is not said a second time. */
@Composable
private fun StatLine(text: String) {
    if (text.isBlank()) return
    Text(text = text, style = MaterialTheme.typography.bodyLarge)
}

/** `Rewards, 15 rewards` once the count is read, and `Rewards` before that. */
internal fun rewardsHeading(groups: List<RewardGroupLine>, countLine: String): String {
    if (groups.isEmpty()) return "Rewards"
    val count = countLine.trim().trimEnd('.')
    return if (count.isBlank()) "Rewards" else "Rewards, $count"
}

/** `Outfits, 12 rewards`: a group says how big it is before its rows. */
internal fun rewardGroupHeading(name: String, count: Int): String =
    name + ", " + if (count == 1) "1 reward" else "$count rewards"

/** One reward, said as one sentence: the name, its kind, its price and its state. */
internal fun rewardSentence(reward: RewardRowLine): String {
    val description = reward.description.trim()
    // A reply with no name still gets a name he can hear.
    val name = reward.name.ifBlank { "Unnamed reward" }
    return name + ". " + reward.rowLine + "." +
        if (description.isBlank()) "" else " $description"
}

@Composable
private fun RewardGroup(group: RewardGroupLine, actions: PassesActions) {
    val line = rewardGroupHeading(group.name.ifBlank { "Rewards" }, group.rows.size)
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
 * after a claim, or on a pass whose claim is not proved, it is plain text, so it
 * cannot be pressed.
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
                    modifier = Modifier.clearAndSetSemantics { }
                )
                Text(
                    reward.rowLine,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.clearAndSetSemantics { }
                )
                if (reward.description.isNotBlank()) {
                    Text(
                        reward.description,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.clearAndSetSemantics { }
                    )
                }
                if (reward.claimed) {
                    Text(
                        "Claimed",
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.clearAndSetSemantics { }
                    )
                }
            }
            if (!reward.claimed && reward.canClaim) {
                // The button says its action and its target, for example
                // "Claim Sprite Falls, free reward."
                Button(
                    onClick = { actions.askClaim(reward.offerId) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .semantics { contentDescription = reward.claimLabel }
                ) {
                    Text(reward.claimLabel, modifier = Modifier.clearAndSetSemantics { })
                }
            }
        }
    }
}
