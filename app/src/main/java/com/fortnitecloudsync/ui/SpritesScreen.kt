package com.fortnitecloudsync.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Divider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.fortnitecloudsync.progress.SpriteReference
import com.fortnitecloudsync.progress.SpritesText

/**
 * The Sprites tab: the season's ten Sprites, and one plain line that says why
 * this is the season's list and not his.
 *
 * Epic keeps Sprite ownership, Sprite Dust and Gizmos in the Magpie inventory,
 * outside the profiles this app reads. So this screen reads nothing from his
 * account, makes no call, and never shows a count that is not the season's.
 *
 * Every row is one TalkBack node with one sentence: name, rarity, ability,
 * summon cost. No template id is drawn or said. There is no live region, so the
 * screen is quiet until he moves focus.
 */
@Composable
fun SpritesTab() {
    val sprites = SpriteReference.seasonOne()

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item {
            Text(
                "Sprites. Infinite Season 1.",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.semantics { heading() }
            )
        }

        item {
            Text(
                SpritesText.UNREADABLE,
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics { contentDescription = SpritesText.UNREADABLE }
            )
        }

        item {
            Text(
                SpritesText.countLine(sprites.size),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.semantics { contentDescription = SpritesText.countLine(sprites.size) }
            )
        }

        items(sprites, key = { it.name }) { sprite ->
            val line = SpritesText.row(sprite)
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
                    // The card is one node, so its words are cleared here. The
                    // card's own sentence says all four lines once.
                    Text(
                        "${sprite.name}, ${sprite.rarity}",
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.clearAndSetSemantics {}
                    )
                    Text(
                        sprite.ability,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.clearAndSetSemantics {}
                    )
                    if (sprite.note.isNotBlank()) {
                        Text(
                            sprite.note,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.clearAndSetSemantics {}
                        )
                    }
                    Text(
                        "Summon cost ${SpritesText.cost(sprite.summonCost)}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.clearAndSetSemantics {}
                    )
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
