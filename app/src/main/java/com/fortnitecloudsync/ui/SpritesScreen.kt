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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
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
 * Every Sprite he owns is on the screen the tab opens on, in groups by Chapter
 * and Season: each group is a heading in words (`Chapter 7 Season 3, 2 Sprites`),
 * newest first. There is no filter and no second view, so no Sprite of a past
 * season is hidden behind a control. A Sprite the catalogue did not name keeps
 * its place in the last group (`Sprites the catalogue did not name, 1 Sprite`),
 * and Epic is never said to have dropped it: a missing name is not a lost list.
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
    val season by SpriteCatalogController.state.collectAsStateWithLifecycle()

    // Read his Sprites once, and the season's list once, the first time the tab
    // opens. Neither is on a timer, and opening the tab again reads nothing.
    LaunchedEffect(Unit) {
        actions.load()
        SpriteCatalogController.load()
    }

    var lastNoticeId by remember { mutableStateOf(state.noticeId) }
    LaunchedEffect(state.noticeId) {
        if (state.noticeId > lastNoticeId) {
            lastNoticeId = state.noticeId
            if (state.notice.isNotBlank()) view.announceForAccessibility(state.notice)
        }
    }

    val top = rememberTabTop()
    // True only when his own Sprites are on the screen, so the note above the
    // season's list never talks about Sprites that are not there.
    val ownShown = state.loaded && state.groups.isNotEmpty()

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
                    onClick = {
                        actions.refresh()
                        // A failed season catalogue is read again on Refresh.
                        SpriteCatalogController.load()
                    },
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

        // `2 Sprites in 1 group.`, counted from the one reply.
        if (state.countLine.isNotBlank()) {
            item { CountLine(state.countLine) }
        }

        // One sentence, said once: the failure, or a real empty collection.
        item { Notice(state.notice) }

        // Every Sprite he owns, one group per Chapter and Season, newest first.
        // The rows of a group sit in one column, because a lazy list cannot hold
        // another lazy list. There is no filter and no second view, so nothing he
        // owns is withheld from the screen the tab opens on.
        itemsIndexed(
            state.groups,
            key = { index, group -> "group-$index-${group.heading}" }
        ) { _, group ->
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SpriteSectionHeading(group.heading)
                group.lines.forEach { line -> OwnedSpriteCard(line) }
            }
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
                // The season's name is the one the reply gave. No name here means
                // the line says `this season`.
                val count = SpritesText.countLine(season.cards.size, season.seasonLabel)
                Text(
                    count,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.semantics { contentDescription = count }
                )
            }

            // The key carries the row's place as well as the name, so two cards
            // with one name can never share a key: Compose throws on a repeated
            // key, and that closed the app.
            itemsIndexed(
                season.cards,
                key = { index, sprite -> "season-$index-" + sprite.name }
            ) { _, sprite ->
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
        item { ReferenceLine(SpritesText.levels(state.levelCap)) }

        item { SpriteSectionHeading("Sprite Dust") }
        item { ReferenceLine(SpritesText.DUST) }

        item { SpriteSectionHeading("Gizmos") }
        item { ReferenceLine(SpritesText.GIZMOS) }
    }
}

/** `2 Sprites in 1 group.` One node, one sentence. */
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
    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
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
