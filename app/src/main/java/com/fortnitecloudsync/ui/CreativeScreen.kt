package com.fortnitecloudsync.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fortnitecloud.discovery.CreativeIsland
import com.fortnitecloud.discovery.IslandPrivacy
import com.fortnitecloudsync.data.CreativeMode
import com.fortnitecloudsync.data.IslandLaunchPrivacy

/**
 * Creative islands: search fortnite.gg by name or look up one island code,
 * then start the selected island in Fortnite.
 *
 * A Party choice island offers Public and Private. The app writes the chosen
 * launch privacy to the party before it sends the island code. A creator-set
 * Public or Private island is shown as fixed text with no choice control.
 */
@Composable
internal fun CreativeScreen(
    state: AppState,
    actions: ShellActions,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    val top = rememberTabTop()
    val listState = rememberLazyListState()
    val selectedHeading = remember { FocusRequester() }
    val selectedCode = state.creativeSelected?.code
    // A chosen island is added at the top of the list. Move the list and the
    // screen reader to its heading, so Start is the next place down.
    LaunchedEffect(selectedCode) {
        if (selectedCode == null) return@LaunchedEffect
        listState.scrollToItem(0)
        runCatching { selectedHeading.requestFocus() }
    }
    Column(modifier = Modifier.fillMaxSize()) {
        Text(
            CreativeMode.HEADING,
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, top = 12.dp)
                .tabTop(top)
                .semantics {
                    heading()
                    contentDescription = CreativeMode.HEADING
                }
        )
        TextButton(
            onClick = onBack,
            modifier = Modifier
                .padding(horizontal = 8.dp)
                .heightIn(min = 48.dp)
                .semantics { contentDescription = CreativeMode.BACK_SPOKEN }
        ) {
            Text("Back to modes", modifier = Modifier.clearAndSetSemantics {})
        }

        OutlinedTextField(
            value = state.creativeQuery,
            onValueChange = actions.creativeQuery,
            label = { Text(CreativeMode.SEARCH_LABEL) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { actions.searchCreative() }),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp)
                .semantics { contentDescription = CreativeMode.SEARCH_LABEL }
        )
        Button(
            onClick = actions.searchCreative,
            enabled = !state.creativeSearchBusy,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .heightIn(min = 48.dp)
                .semantics {
                    contentDescription = if (state.creativeSearchBusy) {
                        "Searching fortnite.gg for Creative islands."
                    } else {
                        "Search fortnite.gg for Creative islands by name."
                    }
                }
        ) {
            Text(
                if (state.creativeSearchBusy) "Searching fortnite.gg" else CreativeMode.SEARCH_BUTTON,
                modifier = Modifier.clearAndSetSemantics {}
            )
        }

        OutlinedTextField(
            value = state.creativeCodeInput,
            onValueChange = actions.creativeCode,
            label = { Text(CreativeMode.CODE_LABEL) },
            placeholder = { Text(CreativeMode.CODE_PLACEHOLDER) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { actions.lookupCreativeCode() }),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp)
                .semantics {
                    contentDescription = "Island code, 12 digits, like 1234-5678-9012"
                }
        )
        OutlinedButton(
            onClick = actions.lookupCreativeCode,
            enabled = !state.creativeLookupBusy,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .heightIn(min = 48.dp)
                .semantics {
                    contentDescription = if (state.creativeLookupBusy) {
                        "Looking up the island code."
                    } else {
                        "Look up the island code and read the island."
                    }
                }
        ) {
            Text(
                if (state.creativeLookupBusy) "Looking up island code" else CreativeMode.LOOKUP_BUTTON,
                modifier = Modifier.clearAndSetSemantics {}
            )
        }

        if (state.creativeSearchBusy || state.creativeLookupBusy) {
            val busy = if (state.creativeLookupBusy) CreativeMode.LOOKUP_BUSY else CreativeMode.SEARCH_BUSY
            Text(
                busy,
                modifier = Modifier
                    .padding(horizontal = 16.dp, vertical = 4.dp)
                    .semantics {
                        contentDescription = busy
                        liveRegion = LiveRegionMode.Polite
                    }
            )
        }
        Notice(state.creativeNote)

        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            state.creativeSelected?.let { island ->
                item(key = "creative-selected-" + island.code) {
                    SelectedIslandCard(
                        island = island,
                        state = state,
                        actions = actions,
                        headingFocus = selectedHeading
                    )
                }
            }
            if (state.creativeResults.isNotEmpty()) {
                item(key = "creative-results-heading") {
                    Text(
                        CreativeMode.RESULTS_HEADING,
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier
                            .padding(top = 8.dp)
                            .semantics {
                                heading()
                                contentDescription = CreativeMode.RESULTS_HEADING
                            }
                    )
                }
                items(
                    items = state.creativeResults,
                    key = { island -> "creative-result-" + island.code }
                ) { island ->
                    CreativeIslandRow(island = island) {
                        actions.chooseCreativeIsland(island)
                    }
                }
            }
        }
    }
}

/** One search result. TalkBack reads one line and then what a tap does. */
@Composable
private fun CreativeIslandRow(island: CreativeIsland, onClick: () -> Unit) {
    val spoken = "${island.speakable}. Choose this island."
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = spoken },
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Text(
            island.speakable,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier
                .padding(16.dp)
                .clearAndSetSemantics {}
        )
    }
}

/** The selected island, its privacy choice, and the start button. */
@Composable
private fun SelectedIslandCard(
    island: CreativeIsland,
    state: AppState,
    actions: ShellActions,
    headingFocus: FocusRequester
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                island.spokenTitle,
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier
                    .focusRequester(headingFocus)
                    .focusable()
                    .semantics {
                        heading()
                        contentDescription = "${island.spokenTitle}. Selected island."
                    }
            )
            Text(
                "Island code ${island.code}",
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.semantics {
                    contentDescription = "Island code " + spokenCode(island.code)
                }
            )
            if (island.creator.isNotBlank()) {
                Text(
                    "By ${island.creator.trim()}",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.semantics {
                        contentDescription = "By ${island.creator.trim()}."
                    }
                )
            }
            island.playersPhrase?.let { players ->
                Text(
                    players,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.semantics { contentDescription = "$players." }
                )
            }

            Text(
                CreativeMode.PRIVACY_HEADING,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics {
                    heading()
                    contentDescription = CreativeMode.PRIVACY_HEADING
                }
            )
            if (state.creativePrivacyBusy) {
                Text(
                    CreativeMode.PRIVACY_BUSY,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.semantics {
                        contentDescription = CreativeMode.PRIVACY_BUSY
                        liveRegion = LiveRegionMode.Polite
                    }
                )
            } else {
                val privacyLine = CreativeMode.privacySpoken(
                    island.privacy,
                    state.creativePrivacyChoice
                )
                Column(
                    modifier = Modifier.semantics(mergeDescendants = true) {
                        contentDescription = privacyLine
                    },
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        island.privacy.label,
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.clearAndSetSemantics {}
                    )
                    Text(
                        CreativeMode.privacyDetail(island.privacy),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.clearAndSetSemantics {}
                    )
                }
                if (island.privacy == IslandPrivacy.PARTY_CHOICE) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (choice in listOf(
                            IslandLaunchPrivacy.PUBLIC,
                            IslandLaunchPrivacy.PRIVATE
                        )) {
                            val selected = state.creativePrivacyChoice == choice
                            ChoiceButton(
                                text = choice.label,
                                selected = selected,
                                spoken = CreativeMode.privacyButtonSpoken(choice, selected),
                                onClick = { actions.chooseCreativePrivacy(choice) },
                                enabled = !state.isLoading,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            }
            Button(
                onClick = actions.startCreativeIsland,
                enabled = !state.isLoading && !state.creativePrivacyBusy,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .semantics {
                        contentDescription = CreativeMode.startSpoken(
                            island.spokenTitle,
                            island.privacy,
                            state.creativePrivacyChoice
                        )
                    }
            ) {
                Text(
                    CreativeMode.START_BUTTON,
                    fontSize = 18.sp,
                    modifier = Modifier.clearAndSetSemantics {}
                )
            }
        }
    }
}

private fun spokenCode(code: String): String =
    code.filter { it in '0'..'9' }.map { it.toString() }.joinToString(" ")
