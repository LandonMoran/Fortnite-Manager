package com.fortnitecloudsync.ui

import com.fortnitecloudsync.data.LockerItemLine
import com.fortnitecloudsync.data.LockerSlotLine
import com.fortnitecloudsync.data.LockerStyleChoice
import com.fortnitecloudsync.data.LockerPresetLine
import com.fortnitecloudsync.locker.CatalogRead
import com.fortnitecloudsync.locker.CosmeticItem
import com.fortnitecloudsync.locker.CosmeticNames
import com.fortnitecloudsync.locker.LockerGroup
import com.fortnitecloudsync.locker.LockerName
import com.fortnitecloudsync.locker.LockerPreset
import com.fortnitecloudsync.locker.LockerRandom
import com.fortnitecloudsync.locker.PresetGroup
import com.fortnitecloudsync.locker.PresetWords
import com.fortnitecloudsync.locker.byType
import com.fortnitecloudsync.locker.itemFor
import com.fortnitecloudsync.locker.LockerSlotKind
import com.fortnitecloudsync.locker.LockerSlots
import com.fortnitecloudsync.locker.LockerVariant
import com.fortnitecloudsync.locker.ProfileItem

/** One row per slot group, in the game's own order. */
internal fun lockerSlotLines(group: LockerGroup): List<LockerSlotLine> {
    val slots = LockerSlots.all.map { kind ->
        // A single-row slot says the item it holds. A group with several rows
        // (emotes, wraps, jam tracks) says how many of its rows are set: one
        // item for the whole group hid the other rows. Every row is on the
        // slot screen, each with its own item.
        val equipped = if (kind.rows > 1) {
            val filled = kind.slots.indices.count {
                group.equipped(kind, it).isNotBlank() || group.isRandomized(kind, it)
            }
            if (filled == 0) "nothing equipped" else "$filled of ${kind.rows} slots set"
        } else {
            equippedWord(group, kind, 0)
        }
        LockerSlotLine(kind.key, kind.label, equipped)
    }
    // A list the app can only read, if any, comes last and says what it is.
    return slots + LockerSlots.readOnly.map { kind ->
        LockerSlotLine(kind.key, kind.label, "list only")
    }
}

/** The equipped name of one row of one slot. */
internal fun lockerEquippedName(group: LockerGroup, kind: LockerSlotKind, row: Int): String =
    equippedWord(group, kind, row)

/** One row's equipped words: randomized, nothing equipped, or the item's name. */
private fun equippedWord(group: LockerGroup, kind: LockerSlotKind, row: Int): String {
    if (group.isRandomized(kind, row)) {
        val resolved = group.resolvedEquipped(kind, row)
        if (resolved.isNotBlank()) {
            val name = LockerName.tidy(resolved)
            if (name.isNotBlank() && name != CosmeticNames.NO_NAME && name != LockerRandom.WORD) {
                return "${LockerRandom.WORD}, $name"
            }
        }
        return LockerRandom.WORD
    }
    val id = group.equipped(kind, row)
    return if (id.isBlank()) "nothing equipped" else LockerName.tidy(id)
}

/**
 * The open-slot words for one slot. When the live group is not loaded yet, the
 * cached slot row stands in, so opening a slot from the cache never says
 * "nothing equipped" while the cached row says an item is set.
 */
internal fun lockerOpenSlot(
    group: LockerGroup,
    kind: LockerSlotKind,
    cachedSlots: List<LockerSlotLine>
): Pair<String, List<String>> {
    if (!group.isEmpty) {
        return lockerEquippedName(group, kind, 0) to lockerRowLabels(kind, group)
    }
    val cached = cachedSlots.firstOrNull { it.key == kind.key }?.equipped
    if (!cached.isNullOrBlank()) return cached to emptyList()
    return lockerEquippedName(group, kind, 0) to lockerRowLabels(kind, group)
}

/**
 * The row labels of a slot that holds more than one row, each with the item it
 * holds now, so every row is read before it is tapped.
 */
internal fun lockerRowLabels(kind: LockerSlotKind, group: LockerGroup): List<String> =
    if (kind.rows > 1) {
        kind.slots.indices.map { row ->
            val label = LockerName.slotLabel(kind.slotTemplate(row))
            "$label, ${equippedWord(group, kind, row)}"
        }
    } else {
        emptyList()
    }

/**
 * The name the screen says for one item.
 *
 * The game sends no display name for a cosmetic, so the file name is said in
 * plain words. An item whose id has no readable words still gets a name, so no
 * row is ever silent or says a bare colon.
 */
internal fun lockerSpokenName(templateId: String, name: String? = null): String {
    val given = name.orEmpty().trim()
    if (given.isNotBlank() && !given.equals("nothing", ignoreCase = true)) return given
    // The words come from the part after the colon. An id that ends at the colon
    // has no words at all, so it is said as an unnamed item, never as "nothing".
    val tail = templateId.substringAfter(':', templateId).trim()
    val tidy = if (tail.isBlank()) "" else LockerName.tidy(templateId).trim().trim(':')
    return if (tidy.isBlank()) "an unnamed item" else tidy
}

/**
 * The owned items of one slot, filtered by the search words, sorted by name.
 *
 * The same template id is kept once. A repeated id would be a repeated list key,
 * and Compose throws on that, so the list can never hold two rows for one item.
 */
internal fun lockerItemLines(
    kind: LockerSlotKind,
    owned: List<CosmeticItem>,
    profile: Map<String, ProfileItem>?,
    query: String
): List<LockerItemLine> {
    // The union of the two reads. The catalogue can miss an item the profile
    // holds, and the profile alone carries no name. Joined by template id, every
    // item he owns is one row, with its real name.
    val ids = owned.map { it.templateId } +
        profile?.values?.map { it.templateId }.orEmpty()
    return lockerItemLinesFromIds(kind, ids, profile, query)
}

/**
 * Every owned template id: the catalogue, the Athena profile, and the cache,
 * with repeats folded by template id. None of the three reads is complete alone.
 */
internal fun lockerOwnedIds(
    cosmetics: List<CosmeticItem>?,
    profile: Map<String, ProfileItem>?,
    cached: List<String>
): List<String> =
    (cosmetics?.map { it.templateId }.orEmpty() +
        profile?.values?.map { it.templateId }.orEmpty() +
        cached)
        .filter { it.isNotBlank() }
        .distinctBy { it.lowercase(java.util.Locale.US) }

/**
 * The rows for a known set of template ids, for example the ids from the cache.
 *
 * Every row carries a name. [lockerItemName] answers the name map, then says the
 * name is not known; it never answers an empty word, because an empty label made
 * TalkBack say the text was not available.
 */
internal fun lockerItemLinesFromIds(
    kind: LockerSlotKind,
    ids: List<String>,
    profile: Map<String, ProfileItem>?,
    query: String
): List<LockerItemLine> {
    val q = query.trim()
    return ids
        .asSequence()
        .filter { it.isNotBlank() && kind.fits(it) }
        .distinctBy { it.templateIdKey() }
        .map { templateId ->
            val record = profile?.itemFor(templateId)
            LockerItemLine(
                templateId = templateId,
                name = lockerItemName(templateId),
                archived = record?.archived == true,
                hasStyles = record != null && record.variants.any { it.owned.size > 1 }
            )
        }
        .filter { q.isBlank() || it.name.contains(q, ignoreCase = true) }
        .sortedBy { it.name }
        .toList()
}

/** One item's name, and never a blank word. */
internal fun lockerItemName(templateId: String): String =
    lockerSpokenName(templateId).ifBlank { CosmeticNames.NO_NAME }

private fun String.templateIdKey(): String = lowercase(java.util.Locale.US)

/** One sentence for a tapped cosmetic: its name, its archive state and its styles. */
internal fun itemSentence(name: String, archived: Boolean, hasStyles: Boolean): String =
    "$name. " +
        (if (archived) "It is archived." else "It is not archived.") + " " +
        (if (hasStyles) "It has styles." else "It has no styles.")

/** What one tap on a cosmetic row does: the sentence, and whether its styles open. */
internal data class ItemTap(val sentence: String, val openStyles: Boolean)

/** The plan for one tap on a cosmetic row. */
internal fun itemTap(templateId: String, record: ProfileItem?): ItemTap {
    val styles = record != null && record.variants.any { it.owned.size > 1 }
    return ItemTap(
        sentence = itemSentence(lockerItemName(templateId), record?.archived == true, styles),
        openStyles = styles
    )
}

/** One sentence when the style chooser opens, so the action ends with a word. */
internal fun stylesReadySentence(name: String, count: Int): String =
    if (count == 1) "1 style for $name. Choose it." else "$count styles for $name. Choose one."

/**
 * The words the Locker tab says about its reads.
 *
 * Every sentence is one line, with no id and no code in it. A read that stopped
 * early says the list may be short; it never says the list is whole.
 */
internal object LockerWords {

    /** Said when the slots and the presets read starts. */
    const val SLOTS_STARTED = "Reading your loadout and your saved presets."

    /** Said when the item read starts, so the wait is never silent. */
    const val ITEMS_STARTED = "Reading your items now."

    /** Said when the read starts and then finds no locker token to use. */
    const val NO_TOKEN =
        "Your items were not read, because the locker sign-in was not ready. Open this slot again."

    /** Said when the read starts and there is no account to read for. */
    const val NOT_SIGNED_IN =
        "Not signed in to Epic, so your items were not read. Sign in first."

    /** Said when the list on screen came from the cache. */
    const val FROM_CACHE = "Showing your locker from the last read."

    /** Said when a preset row from the cache is tapped before the presets load. */
    const val PRESET_FROM_CACHE =
        "That preset came from the last read. Refresh the locker before equipping it."

    /** Said when a page did not arrive. The rows already read stay on screen. */
    const val PAGE_FAILED = CatalogRead.PAGE_FAILED

    /** Said when nothing at all arrived, with Epic's status when there is one. */
    fun readFailed(status: Int?, what: String): String =
        if (status == null || status == 0) {
            "Epic did not answer when I read $what."
        } else {
            "Epic answered $status when I read $what."
        }

    /** How many items arrived, from the real count. */
    fun itemsLoaded(count: Int): String = when {
        count <= 0 -> "No item is in your locker."
        count == 1 -> "1 item is in your locker."
        else -> "${grouped(count)} items are in your locker."
    }

    /** `3729` becomes `3,729`, the way the count is read out. */
    fun grouped(count: Int): String = String.format(java.util.Locale.US, "%,d", count)
}

/**
 * The whole preset list as one utterance.
 *
 * The count comes first, then one line for each type, then the presets of that
 * type under the same line. Each preset says the name the game gave it; only a
 * preset with no name says a number built from its own index.
 */
internal fun presetSpeech(groups: List<PresetGroup>): String {
    if (groups.isEmpty()) return PresetWords.countLine(emptyList())
    val said = mutableListOf(PresetWords.countLine(groups))
    var position = 0
    for (group in groups) {
        said += PresetWords.groupLine(group)
        for (preset in group.presets) {
            said += preset.shownNameAt(position) + "."
            position += 1
        }
    }
    return said.joinToString(" ")
}

/**
 * The presets as rows. The key carries the row's place in the list, because two
 * loadout types can both hold preset zero. Each row also carries its type's
 * readable name, so the row draws the label the list says.
 */
internal fun lockerPresetLines(presets: List<LockerPreset>): List<LockerPresetLine> =
    presets.mapIndexed { position, preset ->
        LockerPresetLine(
            index = position,
            name = preset.shownNameAt(position),
            key = "preset-$position-${preset.presetIndex ?: position}",
            group = PresetWords.schemaLabel(preset.loadoutType)
        )
    }

/**
 * The profile record for one template id.
 *
 * The profile map is keyed by the item's guid, so asking it by template id always
 * missed and an unarchive did nothing at all. The record is found by searching the
 * values, and its own itemId is the guid the batch call needs.
 */
internal fun lockerProfileItem(profile: Map<String, ProfileItem>?, templateId: String): ProfileItem? =
    profile?.itemFor(templateId)

/** How many items the profile marks archived. */
internal fun lockerArchivedCount(profile: Map<String, ProfileItem>?): Int =
    profile?.values?.count { it.archived } ?: 0

/** Every owned style tag of one item, with the tag now on marked. */
internal fun lockerStyleChoices(
    record: ProfileItem?,
    current: (String) -> String?
): List<LockerStyleChoice> =
    record?.variants.orEmpty().flatMap { variant ->
        variant.owned.map { tag ->
            LockerStyleChoice(
                channel = variant.channel,
                tag = tag,
                selected = current(variant.channel) == tag
            )
        }
    }

/** The customizations on the other channels, which a style change keeps. */
internal fun lockerKeptVariants(
    group: LockerGroup,
    kind: LockerSlotKind,
    templateId: String,
    row: Int,
    channel: String
): List<LockerVariant> {
    val slot = group.slotsFor(kind)
        .firstOrNull { LockerGroup.sameSlot(it.slotTemplate, kind.slotTemplate(row)) }
    // Only the item already worn keeps its other style channels. A different
    // item is not wearing the worn item's styles, so it starts with none.
    if (slot == null || !slot.equippedItemId.equals(templateId, ignoreCase = true)) return emptyList()
    return slot.customizations.filter { it.channelTag != channel }
}

/** The style tag now on one channel of the equipped item, or null. */
internal fun lockerCurrentStyle(
    group: LockerGroup,
    kind: LockerSlotKind,
    templateId: String,
    row: Int,
    channel: String
): String? {
    val slot = group.slotsFor(kind)
        .firstOrNull { LockerGroup.sameSlot(it.slotTemplate, kind.slotTemplate(row)) }
    if (slot == null || !slot.equippedItemId.equals(templateId, ignoreCase = true)) return null
    return slot.customizations.firstOrNull { it.channelTag == channel }?.variantTag
}

/** What the tab says after a batch unarchive. */
internal fun lockerUnarchivedSentence(count: Int): String =
    if (count == 1) "One item is unarchived." else "$count items are unarchived."

/**
 * The presets left after the one at [index] was refused.
 *
 * A preset the code or the service refuses is taken off the list, so the row he
 * tapped cannot fail again the same way. An index outside the list keeps every row.
 */
internal fun presetsWithout(presets: List<LockerPreset>, index: Int): List<LockerPreset> =
    if (index !in presets.indices) presets else presets.filterIndexed { at, _ -> at != index }

/**
 * The preset rows and the groups the list says, kept as one value.
 *
 * They are built together so a preset that leaves the rows can never stay in the
 * spoken groups: a refused preset was said again after it was gone.
 */
internal data class PresetList(
    val presets: List<LockerPreset>,
    val groups: List<PresetGroup>
)

/** The list a read gives: the rows in group order, and the groups themselves. */
internal fun presetList(groups: List<PresetGroup>): PresetList =
    PresetList(presets = groups.flatMap { it.presets }, groups = groups)

/**
 * The list after the preset at [index] was refused: the rows and the groups are
 * rebuilt together, so the row and the spoken line both lose it. An index outside
 * the list answers the same list.
 */
internal fun presetListWithout(list: PresetList, index: Int): PresetList {
    val kept = presetsWithout(list.presets, index)
    if (kept.size == list.presets.size) return list
    return PresetList(presets = kept, groups = kept.byType())
}
