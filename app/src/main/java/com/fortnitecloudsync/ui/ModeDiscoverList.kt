package com.fortnitecloudsync.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.fortnitecloudsync.data.DiscoverList
import com.fortnitecloudsync.data.DiscoverRow
import com.fortnitecloudsync.data.ModeCatalog

/**
 * The Mode screen's list: Fortnite's own Discover page, panel by panel, with a
 * Refresh button that TalkBack can reach.
 *
 * Every row is one sentence: the mode name, then the player count in plain words.
 * When the live list cannot be read, the app's own modes are shown instead and one
 * short sentence says so.
 */
@Composable
internal fun DiscoverPanels(state: AppState, actions: ShellActions) {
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
            Text(
                if (state.discoverLoading) "Refreshing the mode list" else "Refresh the mode list"
            )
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
            val panels = state.discoverPanels
            if (panels.isEmpty()) {
                item(key = "own-list-intro") {
                    Text(
                        "Choose a game mode from Epic, then choose a team size.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                items(ModeCatalog.modes, key = { "own:${it.key}" }) { mode ->
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 64.dp)
                            .clickable { actions.chooseMode(mode.key) }
                            .semantics(mergeDescendants = true) {
                                contentDescription = mode.spoken + " Choose this mode."
                            },
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surface
                        ),
                        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text(
                                mode.name,
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.clearAndSetSemantics {}
                            )
                            Text(
                                "Team sizes: " + mode.teams.joinToString(", ") { it.key },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.clearAndSetSemantics {}
                            )
                        }
                    }
                }
            } else {
                for (panel in panels) {
                    item(key = "panel:${panel.heading}") {
                        val count = panel.rows.size
                        val line = panel.heading + ", " +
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
                    items(
                        panel.rows,
                        key = { row -> "row:${panel.heading}:${row.code}" }
                    ) { row ->
                        // The size he plays now is passed in, so a row that names
                        // none can say whose size it will use.
                        DiscoverRowCard(row, savedTeam = state.usualMode.teamKey) {
                            actions.switchDiscover(row)
                        }
                    }
                }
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

/** One Discover row. TalkBack reads the whole row as one sentence. */
@Composable
private fun DiscoverRowCard(row: DiscoverRow, savedTeam: String?, onClick: () -> Unit) {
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
