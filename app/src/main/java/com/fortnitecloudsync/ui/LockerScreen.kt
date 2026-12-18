package com.fortnitecloudsync.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.fortnitecloudsync.data.LockerActions
import com.fortnitecloudsync.data.LockerItemLine
import com.fortnitecloudsync.data.LockerSlotLine
import com.fortnitecloudsync.data.LockerUiState

/** One spoken result line, the same shape as the shell's. */
@Composable
private fun LockerNotice(text: String) {
    if (text.isBlank()) return
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.tertiary,
        modifier = Modifier
            .fillMaxWidth()
            .semantics { contentDescription = text }
    )
}

/**
 * The Locker tab: nine slot groups, then one slot at a time.
 *
 * Every row is a plain button with a spoken label. A cosmetic is not
 * destructive, so equipping asks nothing. The names are the game's own file
 * names in plain words, and one line says so.
 */
@Composable
fun LockerTab(state: LockerUiState, actions: LockerActions) {
    val view = LocalView.current

    // Read the group and the presets the first time the tab is shown.
    LaunchedEffect(Unit) { actions.load() }

    var lastNoticeId by remember { mutableStateOf(state.noticeId) }
    LaunchedEffect(state.noticeId) {
        if (state.noticeId > lastNoticeId) {
            lastNoticeId = state.noticeId
            if (state.notice.isNotBlank()) view.announceForAccessibility(state.notice)
        }
    }

    BackHandler(enabled = state.stylesFor != null || state.openKey != null) {
        if (state.stylesFor != null) actions.closeStyles() else actions.closeSlot()
    }

    if (state.stylesFor != null) {
        StyleSection(state, actions)
        return
    }

    val kind = state.openKey
    if (kind == null) {
        LockerRoot(state, actions)
    } else {
        SlotScreen(state, actions)
    }
}

/** The equip button says the item, never just the verb. */
internal fun equipSentence(name: String): String = "Equip $name now"

/** One slot row, said as one sentence: what the slot holds, and what opening it does. */
internal fun slotSentence(slot: LockerSlotLine): String =
    "${slot.label}: ${slot.equipped}. Choose to open every ${slot.label} item you own."

/**
 * A channel or a style tag as words.
 *
 * Epic sends these as codes, for example `style_01` or `MaterialVariants`. The
 * words are tidied the same way as the rest of the locker, so a raw code is never
 * read out.
 */
internal fun styleWord(raw: String): String {
    val joined = raw.trim().split('_').map { it.trim() }.filter { it.isNotEmpty() }
        .joinToString(" ")
    if (joined.isEmpty()) return ""
    // A code in lower case reads as a sentence start; a name the game already
    // capitalised is kept as it came.
    val plain = joined.all { it.isLowerCase() || it.isDigit() || it == ' ' }
    return if (plain) joined.replaceFirstChar { letter -> letter.uppercase() } else joined
}

/** One style choice, said as words: which style, and whether it is on. */
internal fun styleSentence(channel: String, tag: String, selected: Boolean): String {
    val channelWords = styleWord(channel).ifBlank { "Style" }
    val tagWords = styleWord(tag).ifBlank { "no name from the game" }
    return "$channelWords: $tagWords" + if (selected) ", on" else ", off"
}

@Composable
private fun LockerRoot(state: LockerUiState, actions: LockerActions) {
    val top = rememberTabTop()
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (state.busy) {
                        "Your locker. Reading the slots now."
                    } else {
                        "Your locker. Items come from your Epic account."
                    },
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier
                        .weight(1f)
                        .tabTop(top)
                        .semantics { heading() }
                )
                OutlinedButton(
                    onClick = actions.refresh,
                    enabled = !state.busy && !state.writeBusy,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .semantics { contentDescription = "Refresh your locker and its slots" }
                ) {
                    Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(6.dp))
                    Text("Refresh locker", modifier = Modifier.clearAndSetSemantics {})
                }
            }
        }
        item { LockerNotice(state.notice) }
        item {
            Text(
                "Item names come from the game and are read as words.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // The row keys carry the row place, so a repeated key can never close the app.
        itemsIndexed(state.slots, key = { position, slot -> "slot-$position-" + slot.key }) { _, slot ->
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 64.dp)
                    .clickable { actions.openSlot(slot.key) }
                    .semantics(mergeDescendants = true) {
                        contentDescription = slotSentence(slot)
                    },
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        slot.label,
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.clearAndSetSemantics {}
                    )
                    Text(
                        slot.equipped,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.clearAndSetSemantics {}
                    )
                }
            }
        }

        if (state.presets.isNotEmpty()) {
            item {
                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                val count = state.presets.size
                val line = "Saved presets, " + if (count == 1) "1 preset" else "$count presets"
                Text(
                    line,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.semantics {
                        heading()
                        contentDescription = line
                    }
                )
            }
            itemsIndexed(state.presets, key = { position, preset -> "preset-$position-" + preset.key }) { _, preset ->
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            preset.name,
                            style = MaterialTheme.typography.bodyLarge
                        )
                        // The type the list already says, drawn on the row. TalkBack
                        // gets it from the list's own line, so it is not said twice.
                        if (preset.group.isNotBlank()) {
                            Text(
                                preset.group,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.clearAndSetSemantics {}
                            )
                        }
                    }
                    OutlinedButton(
                        onClick = { actions.usePreset(preset.index) },
                        enabled = !state.writeBusy,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .semantics { contentDescription = "Equip the saved preset ${preset.name}" }
                    ) { Text("Equip this preset") }
                }
            }
        }
    }
}

@Composable
private fun SlotScreen(state: LockerUiState, actions: LockerActions) {
    val top = rememberTabTop()
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item {
            TextButton(
                onClick = actions.closeSlot,
                modifier = Modifier
                    .semantics { contentDescription = "Back to all locker slots" }
            ) { Text("Back to all locker slots") }
        }
        item {
            Text(
                "${state.openLabel} slot",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .tabTop(top)
                    .semantics { heading() }
            )
        }
        item {
            val equippedLine = if (state.openEquipped.equals("nothing equipped", ignoreCase = true)) {
                "Nothing is equipped in this slot."
            } else {
                "Equipped: ${state.openEquipped}"
            }
            Text(
                equippedLine,
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.semantics { contentDescription = equippedLine }
            )
        }

        if (state.rows.isNotEmpty()) {
            item {
                Text(
                    "Choose a row, then choose the item for that row.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            itemsIndexed(
                state.rows,
                key = { position, label -> "row-$position-$label" }
            ) { index, label ->
                val selected = state.row == index
                val modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .semantics {
                        contentDescription = label + if (selected) ", selected" else ""
                    }
                if (selected) {
                    Button(onClick = { actions.pickRow(index) }, modifier = modifier) {
                        Text(label, modifier = Modifier.clearAndSetSemantics {})
                    }
                } else {
                    OutlinedButton(onClick = { actions.pickRow(index) }, modifier = modifier) {
                        Text(label, modifier = Modifier.clearAndSetSemantics {})
                    }
                }
            }
        }

        item {
            OutlinedTextField(
                value = state.query,
                onValueChange = actions.query,
                label = { Text("Search your items") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics { contentDescription = "Search your items" }
            )
        }
        item { LockerNotice(state.notice) }

        if (state.itemsFailed) {
            // A page did not arrive. The rows already read stay, and he can ask again.
            item {
                Button(
                    onClick = actions.tryAgain,
                    enabled = !state.itemsBusy,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .semantics { contentDescription = "Try again. Read your items once more." }
                ) { Text("Try again") }
            }
        }

        if (state.itemsBusy) {
            item {
                Text(
                    "Reading your items. The list below is from the last read.",
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }
        if (state.archivedCount > 0) {
            item {
                val label = unarchiveAllLabel(state.archivedCount)
                OutlinedButton(
                    onClick = actions.unarchiveAll,
                    enabled = !state.writeBusy,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .semantics {
                            contentDescription = "$label in one step"
                        }
                ) { Text(label) }
            }
        }
        if (!state.itemsBusy && state.items.isEmpty() && state.query.isNotBlank()) {
            item {
                Text(
                    "No item you own matches \"${state.query}\". Try another word.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // The key carries the row's place as well as the id, so two rows can never
        // share a key: Compose throws on a repeated key and the app closes.
        itemsIndexed(
            state.items,
            key = { position, item -> "item-$position-" + item.templateId.lowercase(java.util.Locale.US) }
        ) { _, item ->
            ItemRow(item, actions, state.writeBusy)
        }
    }
}

internal fun unarchiveAllLabel(count: Int): String =
    if (count == 1) "Unarchive all 1 archived item" else "Unarchive all $count archived items"

@Composable
private fun ItemRow(item: LockerItemLine, actions: LockerActions, writeBusy: Boolean = false) {
    val spoken = item.name + if (item.archived) ", archived" else ""
    Card(
        modifier = Modifier
            .fillMaxWidth()
            // A tap on the item says its name and opens its styles. It used to do
            // nothing at all, so a tap on the name was a dead end. The card is not
            // merged, so the Equip and Change style buttons stay their own controls.
            .clickable { actions.openItem(item.templateId) }
            .semantics {
                contentDescription = spoken + if (item.hasStyles) {
                    ". Choose to hear this item and open its styles."
                } else {
                    ". Choose to hear this item."
                }
            },
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            // The name is one node. The buttons below stay reachable, each with
            // its own full sentence, so this row is not merged into silence.
            // The card's own node says the name, so the label is not read twice.
            Text(
                spoken,
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.clearAndSetSemantics { }
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { actions.equip(item.templateId) },
                    enabled = !writeBusy,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .semantics { contentDescription = equipSentence(item.name) }
                ) { Text("Equip item", modifier = Modifier.clearAndSetSemantics {}) }
                if (item.hasStyles) {
                    OutlinedButton(
                        onClick = { actions.openStyles(item.templateId) },
                        enabled = !writeBusy,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .semantics { contentDescription = "Change the style of ${item.name}" }
                    ) { Text("Change style", modifier = Modifier.clearAndSetSemantics {}) }
                }
                if (item.archived) {
                    OutlinedButton(
                        onClick = { actions.unarchive(item.templateId) },
                        enabled = !writeBusy,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .semantics { contentDescription = "Unarchive ${item.name} now" }
                    ) { Text("Unarchive item", modifier = Modifier.clearAndSetSemantics {}) }
                }
            }
        }
    }
}

/** The style choices for one item. One plain button per owned style tag. */
@Composable
private fun StyleSection(state: LockerUiState, actions: LockerActions) {
    val top = rememberTabTop()
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item {
            TextButton(
                onClick = actions.closeStyles,
                modifier = Modifier
                    .semantics { contentDescription = "Back to the item list for ${state.openLabel}" }
            ) { Text("Back to the item list") }
        }
        item {
            val count = state.styles.size
            val line = "Styles for ${state.stylesForName}, " +
                if (count == 1) "1 style" else "$count styles"
            Text(
                "$line. Choose one style.",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .tabTop(top)
                    .semantics {
                        heading()
                        contentDescription = "$line. Choose one style."
                    }
            )
        }
        itemsIndexed(state.styles, key = { position, style -> "style-$position-" + style.channel + "|" + style.tag }) { _, style ->
            val label = styleSentence(style.channel, style.tag, style.selected)
            val modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .semantics { contentDescription = label }
            if (style.selected) {
                Button(
                    onClick = { actions.chooseStyle(style.channel, style.tag) },
                    enabled = !state.writeBusy,
                    modifier = modifier
                ) {
                    Text(label, modifier = Modifier.clearAndSetSemantics { })
                }
            } else {
                OutlinedButton(
                    onClick = { actions.chooseStyle(style.channel, style.tag) },
                    enabled = !state.writeBusy,
                    modifier = modifier
                ) {
                    Text(label, modifier = Modifier.clearAndSetSemantics { })
                }
            }
        }
    }
}
