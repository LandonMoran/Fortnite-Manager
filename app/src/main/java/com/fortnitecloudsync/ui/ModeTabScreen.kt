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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fortnitecloudsync.data.Fill
import com.fortnitecloudsync.data.SearchSpeech
import com.fortnitecloudsync.data.TeamSize

@Composable
internal fun ModeTab(state: AppState, actions: ShellActions) {
    // One read when the screen opens. The Refresh button does the next one.
    LaunchedEffect(Unit) { actions.loadDiscover() }
    Column(modifier = Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = state.searchQuery,
            onValueChange = actions.search,
            label = { Text("Search game modes by name") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { actions.searchLive() }),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .semantics { contentDescription = "Search game modes by name" }
        )
        if (state.searchQuery.isNotBlank()) {
            // A button, not only the keyboard, so TalkBack can find it.
            Button(
                onClick = actions.searchLive,
                enabled = !state.searchBusy,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .heightIn(min = 48.dp)
                    .semantics {
                        contentDescription = "Search all modes for ${state.searchQuery}"
                    }
            ) {
                Text(
                    if (state.searchBusy) "Searching for more modes" else "Search for more modes"
                )
            }
        }
        Notice(state.notice)

        if (state.searchQuery.isNotBlank()) {
            if (state.searchBusy) {
                Text(
                    "Reading more mode matches.",
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                )
            }
            val shown = SearchSpeech.page(state.searchResults, state.appSettings.pageSize)
            val note = SearchSpeech.pageNote(shown.size, state.searchResults.size)
            if (note.isNotBlank()) {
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
                if (shown.isEmpty() && !state.searchBusy) {
                    item {
                        Text(
                            "No game mode matches \"${state.searchQuery}\". " +
                                "Try a shorter name.",
                            modifier = Modifier.padding(vertical = 24.dp)
                        )
                    }
                }
                items(shown, key = { it.code }) { result ->
                    val line = SearchSpeech.text(result, state.appSettings.resultDetail)
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 56.dp)
                            .clickable { actions.switchResult(result) }
                            .semantics(mergeDescendants = true) {
                                contentDescription = "$line. Choose this mode to switch to it."
                            },
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
                    ) {
                        Text(
                            text = line,
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier
                                .padding(16.dp)
                                .clearAndSetSemantics {}
                        )
                    }
                }
            }
            return
        }

        // Fortnite's own Discover page, loaded once when this screen opens.
        DiscoverPanels(state, actions)
    }
}

/**
 * The voice question: which team size? Only the sizes the target's own data has
 * are offered, and each one is a full size button.
 */
@Composable
internal fun TeamSizeDialog(
    name: String,
    teams: List<TeamSize>,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val question = "Which team size for $name?"
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                name,
                modifier = Modifier.semantics {
                    contentDescription = question
                    liveRegion = LiveRegionMode.Assertive
                }
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(question, style = MaterialTheme.typography.bodyLarge)
                teams.forEach { team ->
                    Button(
                        onClick = { onPick(team.key) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 56.dp)
                            .semantics {
                                contentDescription = team.spoken + ". Choose this team size."
                            }
                    ) {
                        Text(team.spoken.replaceFirstChar { it.uppercase() }, fontSize = 18.sp)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.semantics {
                    contentDescription = "Keep my current mode. Nothing changes."
                }
            ) { Text("Keep my current mode") }
        }
    )
}

/** The fill question: fill on, or no fill. One tap each, and no option names. */
@Composable
internal fun FillDialog(
    mode: String,
    onPick: (Fill) -> Unit,
    onDismiss: () -> Unit
) {
    val question = "Fill your squad with other players?"
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                mode,
                modifier = Modifier.semantics {
                    contentDescription = "$mode. $question"
                    liveRegion = LiveRegionMode.Assertive
                }
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(question, style = MaterialTheme.typography.bodyLarge)
                Button(
                    onClick = { onPick(Fill.ON) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .semantics {
                            contentDescription = "Fill on. Other players can join your squad."
                        }
                ) { Text("Fill on", fontSize = 18.sp) }
                OutlinedButton(
                    onClick = { onPick(Fill.OFF) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .semantics {
                            contentDescription = "No fill. Only your party plays."
                        }
                ) { Text("No fill", fontSize = 18.sp) }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.semantics {
                    contentDescription = "Keep my current fill. Nothing changes."
                }
            ) { Text("Keep my current fill") }
        }
    )
}

/**
 * The island's own question: private, or public. An island has no fill, and these
 * two states are the only ones it has.
 */
@Composable
internal fun IslandPrivacyDialog(
    name: String,
    onPick: (Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val question = "Private or public?"
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                name,
                modifier = Modifier.semantics {
                    contentDescription = "$name. $question"
                    liveRegion = LiveRegionMode.Assertive
                }
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(question, style = MaterialTheme.typography.bodyLarge)
                OutlinedButton(
                    onClick = { onPick(false) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .semantics { contentDescription = "Private. Only your party can join." }
                ) { Text("Private", fontSize = 18.sp) }
                Button(
                    onClick = { onPick(true) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .semantics { contentDescription = "Public. Anyone can join your party." }
                ) { Text("Public", fontSize = 18.sp) }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.semantics {
                    contentDescription = "Stop this change. Nothing is sent."
                }
            ) { Text("Stop") }
        }
    )
}

/** The privacy question: open, or invite only, or leave it as it is. */
@Composable
internal fun PrivacyDialog(
    mode: String,
    onPick: (Boolean) -> Unit,
    onKeep: () -> Unit,
    onDismiss: () -> Unit
) {
    val question = "Who can join your party?"
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                mode,
                modifier = Modifier.semantics {
                    contentDescription = "$mode. $question"
                    liveRegion = LiveRegionMode.Assertive
                }
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(question, style = MaterialTheme.typography.bodyLarge)
                Button(
                    onClick = { onPick(true) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .semantics {
                            contentDescription = "Open. Anyone can join your party."
                        }
                ) { Text("Open to anyone", fontSize = 18.sp) }
                OutlinedButton(
                    onClick = { onPick(false) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .semantics {
                            contentDescription = "Invite only. Only people you invite can join."
                        }
                ) { Text("Invite only", fontSize = 18.sp) }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onKeep,
                modifier = Modifier.semantics {
                    contentDescription = "Leave the party privacy as it is. Nothing changes there."
                }
            ) { Text("Leave it as it is") }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.semantics {
                    contentDescription = "Stop this change. Nothing is sent."
                }
            ) { Text("Stop") }
        }
    )
}

@Composable
internal fun ChoiceButton(
    text: String,
    selected: Boolean,
    spoken: String,
    onClick: () -> Unit
) {
    val modifier = Modifier
        .heightIn(min = 56.dp)
        .semantics { contentDescription = spoken }
    // The control speaks one sentence; its own label adds nothing a second time.
    if (selected) {
        Button(onClick = onClick, modifier = modifier) {
            Text(text, modifier = Modifier.clearAndSetSemantics {})
        }
    } else {
        OutlinedButton(onClick = onClick, modifier = modifier) {
            Text(text, modifier = Modifier.clearAndSetSemantics {})
        }
    }
}
