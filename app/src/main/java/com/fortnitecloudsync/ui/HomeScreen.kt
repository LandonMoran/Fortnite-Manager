package com.fortnitecloudsync.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fortnitecloudsync.data.ConnectionLine
import com.fortnitecloudsync.data.DiscoverList
import com.fortnitecloudsync.data.HomeLines
import com.fortnitecloudsync.data.ProgressActions
import com.fortnitecloudsync.data.ProgressUiState
import com.fortnitecloudsync.data.ShellTab
import kotlinx.coroutines.delay

/**
 * The Home tab. It says the state of his account in one fixed order: the level,
 * the XP, the mode, the connection, then the party at a glance.
 *
 * Each line is one node with its own sentence, so TalkBack reads them from the top
 * in that order. The mode line is built from the live party record, never from a
 * saved value: a stored choice is called saved wherever it is mentioned.
 *
 * The mode change button sits here. It sends nothing by itself: it opens
 * Fortnite's own mode list, which says the mode, the team size and Fill or No Fill
 * before the one send, then the party is read again and the true value is said.
 * The app holds no mode list of its own, so the picker has nothing to show until
 * Fortnite answers.
 *
 * The Shop is not one of the seven tabs, so its one row is at the end here.
 */
@Composable
internal fun HomeTab(
    state: AppState,
    actions: ShellActions,
    progress: ProgressUiState,
    progressActions: ProgressActions
) {
    // The level and the XP come from the athena profile read, which is the same
    // read the Quests tab uses. One call, and only when nothing was read yet.
    LaunchedEffect(Unit) { progressActions.load() }
    // The age of that read is kept true while Home is open, in the same words the
    // Quests tab uses, so a read from ten minutes ago never reads as fresh.
    LaunchedEffect(progress.loaded) {
        if (!progress.loaded) return@LaunchedEffect
        while (true) {
            delay(30_000)
            progressActions.refreshAge()
        }
    }

    val connection by ConnectionLine.line.collectAsStateWithLifecycle()
    val top = rememberTabTop()
    // The picker shows Fortnite's own list. It sends nothing: the team size, the
    // Fill switch and the confirm question follow the row he picks.
    var picking by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { actions.loadDiscover() }
    val partyRead = state.partyLoaded
    val inParty = state.partyMembers.isNotEmpty()
    val lines = HomeLines.all(
        levelText = progress.levelText,
        xpText = progress.xpText,
        statusLine = state.statusLine,
        connectionLine = connection,
        partyRead = partyRead,
        inParty = inParty,
        partyCount = if (partyRead) state.partyMembers.size else null,
        leader = if (partyRead) state.isLeader else null,
        ageText = progress.ageText
    )

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item {
            Text(
                "Home. Your level, your mode and your party, from your Epic account.",
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier
                    .tabTop(top)
                    .semantics { heading() }
            )
        }

        // The five lines, in the one order he asked for. Each is a node of its own,
        // so a screen reader reads one fact at a time and never runs them together.
        items(lines.size) { index ->
            val line = lines[index]
            Text(
                line,
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics { contentDescription = line }
            )
        }

        item { Notice(state.notice) }

        item {
            Button(
                onClick = { picking = true },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .semantics {
                        contentDescription = "Change the mode. It opens Fortnite's mode " +
                            "list, then asks for the team size and Fill before one change."
                    }
            ) { Text("Change the mode") }
        }

        item {
            OutlinedButton(
                onClick = { actions.selectTab(ShellTab.SHOP) },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .semantics {
                        contentDescription = "Shop. The item shop, not one of the tabs."
                    }
            ) { Text("Shop") }
        }

        item {
            OutlinedButton(
                onClick = actions.refreshParty,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .semantics {
                        contentDescription = "Read the party again, then say the mode and fill."
                    }
            ) { Text("Refresh the mode and the party") }
        }
    }

    if (picking) {
        val rows = state.discoverPanels.flatMap { it.rows }
        AlertDialog(
            onDismissRequest = { picking = false },
            title = { Text("Change the mode") },
            text = {
                Column {
                    if (rows.isEmpty()) {
                        // The app has no list of its own, so a read that brought no
                        // row says so and offers the read again.
                        val note = if (state.discoverLoading) {
                            "Reading Fortnite's mode list."
                        } else {
                            state.discoverNote.ifBlank { DiscoverList.FAILED_SENTENCE }
                        }
                        Text(
                            note,
                            modifier = Modifier.semantics { contentDescription = note }
                        )
                    } else {
                        LazyColumn(modifier = Modifier.heightIn(max = 360.dp)) {
                            items(rows, key = { row -> row.code }) { row ->
                                val line = row.title
                                TextButton(
                                    onClick = {
                                        picking = false
                                        actions.switchDiscover(row)
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .semantics {
                                            contentDescription = DiscoverList.rowSpoken(
                                                row,
                                                state.usualMode.teamKey
                                            )
                                        }
                                ) { Text(line) }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = actions.refreshDiscover) { Text(DiscoverList.TRY_AGAIN) }
            },
            dismissButton = {
                TextButton(onClick = { picking = false }) { Text("Do not change the mode") }
            }
        )
    }
}
