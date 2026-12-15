package com.fortnitecloudsync.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.fortnitecloudsync.data.BattleRoyale
import com.fortnitecloudsync.data.BattleRoyalePair
import com.fortnitecloudsync.data.DiscoverList
import com.fortnitecloudsync.data.DiscoverRow
import com.fortnitecloudsync.data.ModeList
import com.fortnitecloudsync.data.ModeNav
import com.fortnitecloudsync.data.ModeRow
import com.fortnitecloudsync.data.ModeStep
import com.fortnitecloudsync.data.RankedChoice

/**
 * The Mode screen's list: Fortnite's own Discover page, panel by panel, with the
 * Battle Royale entry first.
 *
 * The Battle Royale entry is one row, the way Epic shows it, and it nests like
 * Fortnite's own screen: the game, then Reload's live map only, then Build and
 * Zero Build, then the team sizes, and a tap on a size starts that row's own
 * playlist code. Ranked is a switch beside each team size, never a row. Every
 * step draws one Back row, and the phone's back gesture goes up one step too, so
 * a screen reader never gets stuck.
 *
 * Under the entry, the Creative list is exactly as it was: Fortnite's panels in
 * Epic's order, the same rows, and the same one-tap start. A read that brings no
 * row draws no Creative row: it says the read failed in one sentence and offers
 * Try again.
 */
@Composable
internal fun DiscoverPanels(state: AppState, actions: ShellActions) {
    // The step he is on, kept across a rotation. The top of the tab is step one.
    var saved by rememberSaveable { mutableStateOf(ModeNav().encode()) }
    val nav = ModeNav.decode(saved)
    // The Ranked switch lives outside the list, so one redraw tick reads it again.
    var rankedTick by remember { mutableStateOf(0) }
    BackHandler(enabled = nav.canGoBack) { saved = nav.back().encode() }

    Column(modifier = Modifier.fillMaxSize()) {
        Button(
            onClick = actions.refreshDiscover,
            enabled = !state.discoverLoading,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp)
                .heightIn(min = 48.dp)
                .semantics {
                    contentDescription = "Refresh the live mode list from Fortnite"
                }
        ) {
            val label = when {
                state.discoverLoading -> "Refreshing the mode list"
                state.discoverPanels.isEmpty() && state.discoverNote.isNotBlank() ->
                    DiscoverList.TRY_AGAIN
                else -> "Refresh the mode list"
            }
            Text(label)
        }
        if (state.discoverLoading) {
            Text(
                "Reading Fortnite's mode list.",
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            )
        }
        if (state.discoverNote.isNotBlank()) {
            val note = state.discoverNote
            Text(
                note,
                modifier = Modifier
                    .padding(horizontal = 16.dp, vertical = 4.dp)
                    .semantics { contentDescription = note }
            )
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (nav.step != ModeStep.ROOT) {
                // One heading for the step he is on, so he hears where he is before
                // the rows. The top of the tab needs none: the entry says it.
                val heading = BattleRoyale.heading(nav)
                item(key = "step-heading") {
                    Text(
                        heading,
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier
                            .padding(top = 8.dp)
                            .semantics {
                                heading()
                                contentDescription = heading
                            }
                    )
                }
            }

            val rows = ModeList.rows(nav, state.discoverPanels)
            val emptyTop = nav.step == ModeStep.ROOT && state.discoverPanels.isEmpty()
            if (emptyTop) {
                // No Creative row came back, and the app has no list of its own to
                // put here. One sentence says what happened and offers Try again.
                item(key = "no-rows") {
                    Text(
                        if (state.discoverLoading) {
                            "Reading Fortnite's mode list."
                        } else {
                            state.discoverNote.ifBlank { DiscoverList.FAILED_SENTENCE }
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            items(
                count = rows.size,
                key = { index -> rowKey(rows[index]) }
            ) { index ->
                when (val row = rows[index]) {
                    ModeRow.BattleRoyaleEntry -> ModeCard(
                        label = BattleRoyale.NAME,
                        detail = "Battle Royale, Reload and Blitz Royale",
                        spoken = BattleRoyale.ENTRY_SPOKEN
                    ) {
                        saved = nav.openBattleRoyale().encode()
                    }

                    is ModeRow.GameRow -> ModeCard(
                        label = row.name,
                        detail = "",
                        spoken = BattleRoyale.gameSpoken(row.name)
                    ) {
                        saved = nav.openGame(row.game).encode()
                    }

                    is ModeRow.MapRow -> ModeCard(
                        label = row.map,
                        detail = "",
                        spoken = BattleRoyale.mapSpoken(row.map)
                    ) {
                        saved = nav.openMap().encode()
                    }

                    is ModeRow.PlayTypeRow -> ModeCard(
                        label = row.mode.label,
                        detail = "",
                        spoken = BattleRoyale.playTypeSpoken(row.mode)
                    ) {
                        saved = nav.openMode(row.mode).encode()
                    }

                    is ModeRow.TeamRow -> {
                        val pair = row.pair
                        val twin = BattleRoyale.rankedTwin(pair)
                        // Reading rankedTick here redraws every switch after a tap.
                        val rankedOn = remember(rankedTick, pair.code) {
                            twin != null && RankedChoice.isOn(pair)
                        }
                        TeamCard(
                            pair = pair,
                            rankedAvailable = twin != null,
                            rankedOn = rankedOn,
                            detail = if (rankedOn) twin?.title.orEmpty() else "",
                            onStart = {
                                actions.startPair(BattleRoyale.forSwitch(pair, rankedOn))
                            },
                            onRanked = {
                                actions.toggleRanked(pair)
                                rankedTick++
                            }
                        )
                    }

                    ModeRow.Back -> ModeCard(
                        label = "Back",
                        detail = "",
                        spoken = BattleRoyale.backSpoken(nav)
                    ) {
                        saved = nav.back().encode()
                    }

                    is ModeRow.PanelHeading -> {
                        val count = row.count
                        val line = row.heading + ", " +
                            if (count == 1) "1 mode" else "$count modes"
                        Text(
                            line,
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier
                                .padding(top = 8.dp)
                                .semantics {
                                    heading()
                                    contentDescription = line
                                }
                        )
                    }

                    is ModeRow.Creative -> {
                        // The size he plays now is passed in, so a row that names
                        // none can say whose size it will use.
                        CreativeRowCard(row.row, savedTeam = state.usualMode.teamKey) {
                            actions.switchDiscover(row.row)
                        }
                    }
                }
            }
        }
    }
}

/** One key per row, so a redraw keeps every node in its place. */
private fun rowKey(row: ModeRow): String = when (row) {
    ModeRow.BattleRoyaleEntry -> "br:entry"
    is ModeRow.GameRow -> "br:game:${row.game}"
    is ModeRow.MapRow -> "br:map:${row.map}"
    is ModeRow.PlayTypeRow -> "br:type:${row.mode.name}"
    is ModeRow.TeamRow -> "br:team:${row.pair.game}:${row.pair.mode.name}:${row.pair.team.key}"
    ModeRow.Back -> "br:back"
    is ModeRow.PanelHeading -> "panel:${row.heading}"
    is ModeRow.Creative -> "row:${row.row.code}"
}

/**
 * One team row, with its Ranked switch when the links answer a ranked code for
 * it. The team row reads only what it is; the switch reads its own name and its
 * state, nothing else.
 */
@Composable
private fun TeamCard(
    pair: BattleRoyalePair,
    rankedAvailable: Boolean,
    rankedOn: Boolean,
    detail: String,
    onStart: () -> Unit,
    onRanked: () -> Unit
) {
    val spoken = pair.spoken
    val label = pair.label
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clickable(onClick = onStart)
                    .semantics(mergeDescendants = true) {
                        contentDescription = spoken
                    }
                    .padding(16.dp)
            ) {
                Text(label, style = MaterialTheme.typography.titleMedium)
                if (detail.isNotBlank()) {
                    Text(
                        detail,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            if (rankedAvailable) {
                // TalkBack says the switch's name and its state, and nothing else:
                // `Ranked, on` or `Ranked, off`.
                Switch(
                    checked = rankedOn,
                    onCheckedChange = { onRanked() },
                    modifier = Modifier
                        .padding(end = 16.dp)
                        .clearAndSetSemantics {
                            contentDescription = "Ranked"
                            stateDescription = if (rankedOn) "on" else "off"
                            role = Role.Switch
                        }
                )
            }
        }
    }
}

/**
 * The team size a Discover row is started with when its record carries none.
 *
 * A playlist code serves every team size, so the size he already plays is used.
 * A row that does name a team size keeps its own, which the screen offers as a
 * choice.
 */
internal fun startTeam(row: DiscoverRow, usualTeamKey: String): String =
    row.teamKey ?: usualTeamKey

/**
 * One Battle Royale row. TalkBack reads the whole card as one line, and the drawn
 * words are cleared so nothing is said twice.
 */
@Composable
private fun ModeCard(
    label: String,
    detail: String,
    spoken: String,
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .clickable(onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = spoken },
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                label,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.clearAndSetSemantics {}
            )
            if (detail.isNotBlank()) {
                Text(
                    detail,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.clearAndSetSemantics {}
                )
            }
        }
    }
}

/** One Creative row, exactly as the list already drew it. */
@Composable
private fun CreativeRowCard(row: DiscoverRow, savedTeam: String?, onClick: () -> Unit) {
    val spoken = DiscoverList.rowSpoken(row, savedTeam)
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .clickable(onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = spoken },
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                row.title ?: DiscoverList.UNNAMED_ROW,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.clearAndSetSemantics {}
            )
            Text(
                DiscoverRow.playersSpoken(row.playersNow) ?: DiscoverList.COUNT_NOT_KNOWN,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.clearAndSetSemantics {}
            )
        }
    }
}
