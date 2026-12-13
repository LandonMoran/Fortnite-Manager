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
    val itemType: String
) {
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

    fun byKey(key: String): LockerSlotKind? = all.firstOrNull { it.key == key }
}

// The profile holds no display name for a cosmetic, so the app says the game's
// own file name in plain words. There is no third-party cosmetics site call.
object LockerName {

    /** `AthenaDance:eid_breakboy` -> `breakboy`; `AthenaCharacter:character_lethalpoison` -> `character lethalpoison`. */
    fun tidy(templateId: String): String {
        if (templateId.isBlank()) return "nothing"
        val base = templateId.substringAfter(':', templateId)
        val withoutCode = base.lowercase(Locale.US)
            .removePrefix("eid_")
            .removePrefix("cid_")
            .removePrefix("bid_")
            .removePrefix("pickaxe_id_")
        val words = withoutCode
            .replace('_', ' ')
            .replace('-', ' ')
            .split(' ')
            .filter { it.isNotBlank() }
            .joinToString(" ")
        return words.ifBlank { base.ifBlank { templateId } }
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
