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
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.focusable
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.fortnitecloudsync.data.BattleRoyale
import com.fortnitecloudsync.data.BattleRoyaleMode
import com.fortnitecloudsync.data.CreativeMode
import com.fortnitecloudsync.data.BattleRoyaleModes
import com.fortnitecloudsync.data.BattleRoyalePair
import com.fortnitecloudsync.data.ModeFeed
import com.fortnitecloudsync.data.ModeList
import com.fortnitecloudsync.data.ModeNav
import com.fortnitecloudsync.data.ModeRow
import com.fortnitecloudsync.data.ModeStep
import com.fortnitecloudsync.data.RankedChoice
import kotlinx.coroutines.delay

/**
 * The Mode screen's list: the live Battle Royale family from the links API.
 *
 * The list nests like Fortnite's own screen: the Battle Royale entry, then the
 * game, then Build and Zero Build, then the team sizes. Reload's live map is
 * named in the heading. One Ranked switch sits above the team sizes for the whole mode, only
 * where the live links answer a ranked code for that game and play type. Every
 * step draws one Back row, and the phone's back gesture goes up one step too, so
 * a screen reader never gets stuck.
 */
@Composable
internal fun ModeListScreen(
    state: AppState,
    actions: ShellActions,
    onOpenCreative: () -> Unit = {}
) {
    // The step he is on, kept across a rotation. The top of the tab is step one.
    var saved by rememberSaveable { mutableStateOf(ModeNav().encode()) }
    val nav = ModeNav.decode(saved)
    // The Ranked switch lives outside the list, so one redraw tick reads it again.
    var rankedTick by remember { mutableStateOf(0) }
    val mode = nav.mode
    val showRanked = nav.step == ModeStep.TEAMS && mode != null &&
        BattleRoyale.rankedAvailable(nav.game, mode)
    val rankedOn = remember(rankedTick, nav.game, mode) {
        mode != null && RankedChoice.isOn(nav.game, mode)
    }
    // Reload's live map and its time left move with the clock. One tick while a
    // Reload step is open redraws the heading and the team rows, so neither
    // stays on the last slot. A tap also resolves the live map again.
    var reloadTick by remember { mutableStateOf(0) }
    val watchingReload = nav.game == BattleRoyale.GAME_RELOAD &&
        (nav.step == ModeStep.TYPES || nav.step == ModeStep.TEAMS)
    LaunchedEffect(watchingReload) {
        if (!watchingReload) return@LaunchedEffect
        while (true) {
            val live = BattleRoyaleModes.liveReload()
            val waitMs = if (live == null || !live.hasTiming) {
                30_000L
            } else {
                minOf(live.remainingSeconds.coerceAtLeast(1).times(1000L), 30_000L)
            }
            delay(waitMs)
            reloadTick++
        }
    }
    val heading = remember(nav, reloadTick) { BattleRoyale.heading(nav) }
    // Each step is a new screen: move focus to its heading so TalkBack starts
    // there instead of staying on the row that is now gone.
    val stepTop = remember { FocusRequester() }
    LaunchedEffect(saved) { runCatching { stepTop.requestFocus() } }
    BackHandler(enabled = nav.canGoBack) { saved = nav.back().encode() }

    Column(modifier = Modifier.fillMaxSize()) {
        Button(
            onClick = actions.refreshModes,
            enabled = !state.modeListLoading,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp)
                .heightIn(min = 48.dp)
                .semantics {
                    contentDescription = when {
                        state.modeListLoading ->
                            "Refreshing the mode list. Wait for the read to finish."
                        !state.modeListLoaded && state.modeListNote.isNotBlank() ->
                            "Try again. Read Fortnite's mode list again."
                        else -> "Refresh the live mode list from Fortnite"
                    }
                }
        ) {
            val label = when {
                state.modeListLoading -> "Refreshing the mode list"
                !state.modeListLoaded && state.modeListNote.isNotBlank() -> ModeFeed.TRY_AGAIN
                else -> "Refresh the mode list"
            }
            Text(label)
        }
        if (state.modeListLoading) {
            Text(
                "Reading Fortnite's mode list.",
                modifier = Modifier
                    .padding(horizontal = 16.dp, vertical = 4.dp)
                    .semantics {
                        contentDescription = "Reading Fortnite's mode list."
                        liveRegion = LiveRegionMode.Polite
                    }
            )
        }
        if (state.modeListNote.isNotBlank()) {
            val note = state.modeListNote
            Text(
                note,
                modifier = Modifier
                    .padding(horizontal = 16.dp, vertical = 4.dp)
                    .semantics {
                        contentDescription = note
                        liveRegion = LiveRegionMode.Polite
                    }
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
                item(key = "step-heading") {
                    Text(
                        heading,
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier
                            .padding(top = 8.dp)
                            .focusRequester(stepTop)
                            .focusable()
                            .semantics {
                                heading()
                                contentDescription = heading
                            }
                    )
                }
            }

            if (showRanked && mode != null) {
                item(key = "ranked-switch") {
                    RankedSwitchRow(
                        rankedOn = rankedOn,
                        onToggle = {
                            actions.toggleRanked(nav.game, mode)
                            rankedTick++
                        }
                    )
                }
            }

            val rows = ModeList.rows(nav)
            items(
                items = rows,
                key = { row -> rowKey(row) }
            ) { row ->
                when (row) {
                    ModeRow.BattleRoyaleEntry -> ModeCard(
                        label = BattleRoyale.NAME,
                        detail = "Battle Royale, Reload and Blitz Royale",
                        spoken = BattleRoyale.ENTRY_SPOKEN
                    ) {
                        saved = nav.openBattleRoyale().encode()
                    }

                    ModeRow.CreativeEntry -> ModeCard(
                        label = CreativeMode.NAME,
                        detail = CreativeMode.DETAIL,
                        spoken = CreativeMode.ENTRY_SPOKEN
                    ) {
                        onOpenCreative()
                    }

                    is ModeRow.GameRow -> ModeCard(
                        label = row.name,
                        detail = "",
                        spoken = BattleRoyale.gameSpoken(row.name)
                    ) {
                        saved = nav.openGame(row.game).encode()
                    }

                    is ModeRow.PlayTypeRow -> ModeCard(
                        label = row.mode.label,
                        detail = "",
                        spoken = BattleRoyale.playTypeSpoken(row.mode)
                    ) {
                        saved = nav.openMode(row.mode).encode()
                    }

                    is ModeRow.TeamRow -> TeamCard(
                        pair = row.pair,
                        onStart = { actions.startPair(row.pair) }
                    )

                    ModeRow.Back -> ModeCard(
                        label = "Back",
                        detail = "",
                        spoken = BattleRoyale.backSpoken(nav)
                    ) {
                        saved = nav.back().encode()
                    }
                }
            }
        }
    }
}

/** One key per row, so a redraw keeps every node in its place. */
private fun rowKey(row: ModeRow): String = when (row) {
    ModeRow.BattleRoyaleEntry -> "br:entry"
    ModeRow.CreativeEntry -> "creative:entry"
    is ModeRow.GameRow -> "br:game:${row.game}"
    is ModeRow.PlayTypeRow -> "br:type:${row.mode.name}"
    is ModeRow.TeamRow -> "br:team:${row.pair.game}:${row.pair.mode.name}:${row.pair.team.key}"
    ModeRow.Back -> "br:back"
}

/**
 * The one Ranked switch for the whole mode, above the team sizes.
 *
 * TalkBack says only the switch's name and state: `Ranked, off` or `Ranked, on`.
 * The drawn label is cleared so nothing is said twice.
 */
@Composable
internal fun RankedSwitchRow(
    rankedOn: Boolean,
    onToggle: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            "Ranked",
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier
                .weight(1f)
                .clearAndSetSemantics {}
        )
        Switch(
            checked = rankedOn,
            onCheckedChange = { onToggle() },
            modifier = Modifier
                .padding(end = 4.dp)
                .semantics {
                    contentDescription = "Ranked"
                    stateDescription = if (rankedOn) "on" else "off"
                    role = Role.Switch
                }
        )
    }
}

/** One team row. TalkBack reads only what the row is; Ranked is the switch above. */
@Composable
private fun TeamCard(
    pair: BattleRoyalePair,
    onStart: () -> Unit
) {
    val spoken = pair.spoken
    val label = pair.label
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onStart)
                .semantics(mergeDescendants = true) {
                    contentDescription = spoken
                }
                .padding(16.dp)
        ) {
            Text(label, style = MaterialTheme.typography.titleMedium)
        }
    }
}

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
