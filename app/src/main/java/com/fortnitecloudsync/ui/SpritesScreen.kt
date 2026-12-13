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
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Divider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.fortnitecloudsync.data.OwnedSpriteLine
import com.fortnitecloudsync.data.OwnedSpritesActions
import com.fortnitecloudsync.data.OwnedSpritesUiState
import com.fortnitecloudsync.data.SpriteCatalogController
import com.fortnitecloudsync.progress.SpritesText

/**
 * The Sprites tab, in two parts. His own Sprites come first, from the Sprite
 * module of the Magpie inventory, and under them this season's free list, read
 * once from the Sprite service, which needs no key and no token.
 *
 * His own Sprites open on this season only: the heading names the season and the
 * next line says `0 of the season's 10.` One control switches to every season,
 * where each season is a heading in words (`Chapter 7 Season 3, 2 Sprites`) and a
 * Sprite key the catalogue no longer lists keeps its place in the last group
 * (`Sprites Epic no longer lists, 1 Sprite`). Both views read the same inventory
 * answer, so the control sends nothing.
 *
 * The name of his Sprite is the catalogue's own name for the inventory key, so a
 * raw key such as `Water_Variant_Base` is never drawn and never said. The season's
 * free list stays on screen on every answer, including a refused one.
 *
 * Every card is one TalkBack node with one sentence. No template id is drawn or
 * said. There is no live region, so the screen is quiet until he moves focus.
 *
 * This screen writes nothing: no claim, no extract, no equip and no buy.
 */
@Composable
fun SpritesTab(state: OwnedSpritesUiState, actions: OwnedSpritesActions) {
    val view = LocalView.current
    val season by SpriteCatalogController.state.collectAsState()

    // Read his Sprites once, and the season's list once, the first time the tab
    // opens. Neither is on a timer, and the switch between the two views of his
    // Sprites reads nothing.
    LaunchedEffect(Unit) {
        actions.load()
        SpriteCatalogController.load()
    }

    LaunchedEffect(state.noticeId) {
        if (state.notice.isNotBlank()) view.announceForAccessibility(state.notice)
    }

    val top = rememberTabTop()
    // True only when his own Sprites are on the screen, so the note above the
    // season's list never talks about Sprites that are not there.
    val ownShown = state.loaded &&
        (if (state.showAll) state.groups.isNotEmpty() else state.lines.isNotEmpty())

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item {
            // The heading is one node, and it says the season in words.
            // The heading never claims a read that did not happen. A failure is
            // said by the notice below it, in the true words of the service.
            val title = when {
                state.heading.isNotBlank() -> state.heading
                state.busy -> "Your Sprites. Reading them now."
                else -> "Your Sprites."
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier
                        .weight(1f)
                        .tabTop(top)
                        .semantics {
                            heading()
                            contentDescription = title
                        }
                )
                OutlinedButton(
                    onClick = actions.refresh,
                    enabled = !state.busy,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .semantics { contentDescription = "Refresh your Sprites" }
                ) {
                    Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(6.dp))
                    Text("Refresh Sprites", modifier = Modifier.clearAndSetSemantics { })
                }
            }
        }

        // `0 of the season's 10.`, or `2 Sprites in 1 group.` in the all view.
        if (state.countLine.isNotBlank()) {
            item { CountLine(state.countLine) }
        }

        // The one control, named for what it does next. It is one node, and it
        // reads nothing: both views come from the one answer.
        item {
            OutlinedButton(
                onClick = actions.toggleAll,
                enabled = state.loaded,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .semantics { contentDescription = state.toggleLabel }
            ) {
                Text(state.toggleLabel, modifier = Modifier.clearAndSetSemantics { })
            }
        }

        // One sentence, said once: the failure, or a real empty collection.
        item { Notice(state.notice) }

        if (state.showAll) {
            // One group per season, newest first, and Epic's dropped Sprites last.
            // The rows of a group sit in one column, because a lazy list cannot
            // hold another lazy list.
            itemsIndexed(
                state.groups,
                key = { index, group -> "group-$index-${group.heading}" }
            ) { _, group ->
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SpriteSectionHeading(group.heading)
                    group.lines.forEach { line -> OwnedSpriteCard(line) }
                }
            }
        } else {
            // One node per Sprite. Its inner text is cleared, so the sentence is
            // said once and no name, level or state is read on its own.
            items(state.lines, key = { it.key }) { line -> OwnedSpriteCard(line) }

            // `0 of the season's 10.` never stands alone when he owns Sprites of
            // other seasons: this line says how many, and the control shows them.
            if (state.otherLine.isNotBlank()) item { ReferenceLine(state.otherLine) }
        }

        if (state.dustLine.isNotBlank()) item { ReferenceLine(state.dustLine) }
        if (state.starterLine.isNotBlank()) item { ReferenceLine(state.starterLine) }

        item { SpriteSectionHeading(SpritesText.SEASON_HEADING) }

        item { ReferenceLine(SpritesText.referenceLine(ownShown)) }

        if (season.failed) {
            item { ReferenceLine(SpritesText.FAILED) }
        } else if (season.loading || !season.loaded) {
            item { ReferenceLine(SpritesText.READING) }
        } else {
            item {
                val count = SpritesText.countLine(season.cards.size)
                Text(
                    count,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.semantics { contentDescription = count }
                )
            }

            items(season.cards, key = { it.name }) { sprite ->
                val line = SpritesText.card(sprite)
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics(mergeDescendants = true) { contentDescription = line },
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        // The card is one node, so its words are cleared here.
                        // The card's own sentence says all of them once.
                        Text(
                            "${sprite.name}, ${sprite.rarity}",
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.clearAndSetSemantics { }
                        )
                        Text(
                            sprite.description,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.clearAndSetSemantics { }
                        )
                        Text(
                            SpritesText.costLine(sprite.summonCost).trimEnd('.'),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.clearAndSetSemantics { }
                        )
                    }
                }
            }
        }

        item { SpriteSectionHeading("How Sprites level up") }
        item { ReferenceLine(SpritesText.LEVELS) }

        item { SpriteSectionHeading("Sprite Dust") }
        item { ReferenceLine(SpritesText.DUST) }

        item { SpriteSectionHeading("Gizmos") }
        item { ReferenceLine(SpritesText.GIZMOS) }
    }
}

/** `0 of the season's 10.` One node, one sentence. */
@Composable
private fun CountLine(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyLarge,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier
            .fillMaxWidth()
            .semantics { contentDescription = text }
    )
}

/** One Sprite he owns: one card, one node, one sentence. */
@Composable
private fun OwnedSpriteCard(line: OwnedSpriteLine) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) { contentDescription = line.sentence },
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Text(
            line.sentence,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier
                .padding(16.dp)
                .clearAndSetSemantics { }
        )
    }
}

@Composable
private fun SpriteSectionHeading(text: String) {
    Divider(modifier = Modifier.padding(vertical = 4.dp))
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier
            .fillMaxWidth()
            .semantics {
                heading()
                contentDescription = text
            }
    )
}

@Composable
private fun ReferenceLine(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyLarge,
        modifier = Modifier.semantics { contentDescription = text }
    )
}
