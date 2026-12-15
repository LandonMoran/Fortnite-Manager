package com.fortnitecloudsync.locker

import java.util.Locale

// One slot group in plain words: the loadout schema it lives in, the slot
// templates inside it, and the item type that fits it.
//
// The slots and their order are the live shape (2026-12-12, his own account):
// the Character schema holds the seven body slots, emotes are six slots in their
// own schema, and wraps are seven slots in a third.
data class LockerSlotKind(
    val key: String,
    val label: String,
    val schema: String,
    val slots: List<String>,
    val itemType: String,
    /**
     * True for a list the app can only read. A read-only kind holds no schema and
     * no slot, so it never sends a write: jam tracks are one of these.
     */
    val readOnly: Boolean = false
) {

    /** True only for a kind the app can really equip: a schema, a slot and no read-only flag. */
    val canEquip: Boolean get() = !readOnly && schema.isNotBlank() && slots.isNotEmpty()

    /** How many rows this kind has: one for a body slot, six emotes, seven wraps. */
    val rows: Int get() = slots.size

    /**
     * The slot template of one row. An empty slot list answers blank instead of
     * throwing: `coerceIn(0, -1)` is an empty range, and that error closed the app.
     */
    fun slotTemplate(row: Int): String =
        if (slots.isEmpty()) "" else slots[row.coerceIn(0, slots.lastIndex)]

    fun fits(templateId: String): Boolean = templateId.startsWith(itemType, ignoreCase = true)
}

object LockerSlots {
    const val CHARACTER_SCHEMA = "CosmeticLoadout:LoadoutSchema_Character"
    const val EMOTES_SCHEMA = "CosmeticLoadout:LoadoutSchema_Emotes"
    const val WRAPS_SCHEMA = "CosmeticLoadout:LoadoutSchema_Wraps"

    const val CHARACTER_ITEM = "AthenaCharacter:"
    const val BACKPACK_ITEM = "AthenaBackpack:"
    const val PICKAXE_ITEM = "AthenaPickaxe:"
    const val GLIDER_ITEM = "AthenaGlider:"
    const val CONTRAIL_ITEM = "AthenaSkyDiveContrail:"
    const val SHOES_ITEM = "CosmeticShoes:"
    const val AURA_ITEM = "AthenaSparksAura:"
    const val EMOTE_ITEM = "AthenaDance:"
    const val WRAP_ITEM = "AthenaItemWrap:"
    const val JAM_TRACK_ITEM = "AthenaMusicPack:"

    /** The nine groups, in the order the Locker tab speaks them. */
    val all: List<LockerSlotKind> = listOf(
        LockerSlotKind("skin", "Skin", CHARACTER_SCHEMA, listOf("LoadoutSlot_Character"), CHARACTER_ITEM),
        LockerSlotKind("backbling", "Back Bling", CHARACTER_SCHEMA, listOf("LoadoutSlot_Backpack"), BACKPACK_ITEM),
        LockerSlotKind("pickaxe", "Pickaxe", CHARACTER_SCHEMA, listOf("LoadoutSlot_Pickaxe"), PICKAXE_ITEM),
        LockerSlotKind("glider", "Glider", CHARACTER_SCHEMA, listOf("LoadoutSlot_Glider"), GLIDER_ITEM),
        LockerSlotKind("contrail", "Contrail", CHARACTER_SCHEMA, listOf("LoadoutSlot_Contrails"), CONTRAIL_ITEM),
        LockerSlotKind("shoes", "Shoes", CHARACTER_SCHEMA, listOf("LoadoutSlot_Shoes"), SHOES_ITEM),
        LockerSlotKind("aura", "Aura", CHARACTER_SCHEMA, listOf("LoadoutSlot_Aura"), AURA_ITEM),
        LockerSlotKind(
            "emotes", "Emotes", EMOTES_SCHEMA,
            (0..5).map { "LoadoutSlot_Emote_$it" }, EMOTE_ITEM
        ),
        LockerSlotKind(
            "wraps", "Wraps", WRAPS_SCHEMA,
            (0..6).map { "LoadoutSlot_Wrap_$it" }, WRAP_ITEM
        )
    )

    /**
     * The jam track list.
     *
     * Jam tracks have no slot in the loadout group the app writes, so this kind is
     * read-only: it holds no schema and no slot, canEquip is false, and it is kept out
     * of `all`, so no existing slot row, write or test changes.
     */
    val jamTracks: LockerSlotKind = LockerSlotKind(
        "jam", "Jam Tracks", "", emptyList(), JAM_TRACK_ITEM, readOnly = true
    )

    /** Every list the app can read but cannot write. */
    val readOnly: List<LockerSlotKind> = listOf(jamTracks)

    /**
     * The owned jam tracks, one row per track, sorted by the name he hears.
     *
     * A repeated id would be a repeated list key, so the same track is kept once.
     */
    fun jamTracksIn(owned: List<CosmeticItem>): List<CosmeticItem> {
        val seen = HashSet<String>()
        return owned
            .filter { it.templateId.startsWith(JAM_TRACK_ITEM, ignoreCase = true) }
            .filter { seen.add(it.templateId.lowercase(Locale.US)) }
            .sortedBy { it.name.lowercase(Locale.US) }
    }

    fun byKey(key: String): LockerSlotKind? =
        all.firstOrNull { it.key == key } ?: readOnly.firstOrNull { it.key == key }

    /**
     * One kind of a schema, so a whole schema can be read and written.
     *
     * The Character schema holds seven kinds and they share one slot list, so any
     * one of them answers the whole list through `LockerGroup.slotsFor`.
     */
    fun bySchema(schema: String): LockerSlotKind? = all.firstOrNull { it.schema == schema }
}

// A cosmetic's name comes from the name map committed to the repo, or from a
// name the caller already read. A raw file name such as
// `character lethalpoison` is never said: see [CosmeticNames].
object LockerName {

    /** `AthenaCharacter:Character_LethalPoison` -> `Charlotte-Sensei`. */
    fun tidy(templateId: String, catalogueName: String? = null): String {
        if (templateId.isBlank()) return "nothing"
        return CosmeticNames.spoken(templateId, catalogueName)
    }

    /** `LoadoutSlot_Emote_0` -> `Emote one`, for the six emote rows. */
    fun slotLabel(template: String): String {
        val tail = template.substringAfterLast('_')
        val number = tail.toIntOrNull() ?: return template
        val word = listOf("one", "two", "three", "four", "five", "six", "seven")
            .getOrNull(number) ?: number.toString()
        return if (template.contains("Emote")) {
            "Emote $word"
        } else {
            "Wrap $word"
        }
    }
}
