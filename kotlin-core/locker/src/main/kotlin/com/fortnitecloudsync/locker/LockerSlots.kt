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
     * no slot, so it never sends a write.
     */
    val readOnly: Boolean = false,
    /**
     * Other item types this slot also takes. The lobby music slot takes music
     * packs and jam tracks: in the game a jam track can play as lobby music.
     */
    val alsoFits: List<String> = emptyList()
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

    fun fits(templateId: String): Boolean =
        (listOf(itemType) + alsoFits).any { templateId.startsWith(it, ignoreCase = true) }
}

object LockerSlots {
    const val CHARACTER_SCHEMA = "CosmeticLoadout:LoadoutSchema_Character"
    const val EMOTES_SCHEMA = "CosmeticLoadout:LoadoutSchema_Emotes"
    const val WRAPS_SCHEMA = "CosmeticLoadout:LoadoutSchema_Wraps"
    const val PLATFORM_SCHEMA = "CosmeticLoadout:LoadoutSchema_Platform"
    const val JAM_SCHEMA = "CosmeticLoadout:LoadoutSchema_Jam"

    const val CHARACTER_ITEM = "AthenaCharacter:"
    const val BACKPACK_ITEM = "AthenaBackpack:"
    const val PICKAXE_ITEM = "AthenaPickaxe:"
    const val GLIDER_ITEM = "AthenaGlider:"
    const val CONTRAIL_ITEM = "AthenaSkyDiveContrail:"
    const val SHOES_ITEM = "CosmeticShoes:"
    const val AURA_ITEM = "AthenaSparksAura:"
    const val EMOTE_ITEM = "AthenaDance:"
    const val WRAP_ITEM = "AthenaItemWrap:"
    const val MUSIC_ITEM = "AthenaMusicPack:"
    const val JAM_TRACK_ITEM = "SparksSong:"

    /**
     * Jam tracks: his own 91 items of `SparksSong:`, in the Jam schema.
     *
     * His own loadout group (2026-12-15) holds `LoadoutSchema_Jam` with eight
     * `LoadoutSlot_JamSong0`..`JamSong7` slots. They are a different list from the
     * lobby music packs, and both can be equipped.
     */
    val jamTracks: LockerSlotKind = LockerSlotKind(
        "jam", "Jam Tracks", JAM_SCHEMA,
        (0..7).map { "LoadoutSlot_JamSong$it" }, JAM_TRACK_ITEM
    )

    /**
     * Lobby music: his own 50 items of `AthenaMusicPack:`, in the Platform schema.
     *
     * The Platform schema also holds the banner, its colour and the loading
     * screen. A write replaces the whole schema, so those three go back unchanged.
     */
    val lobbyMusic: LockerSlotKind = LockerSlotKind(
        "music", "Lobby Music", PLATFORM_SCHEMA, listOf("LoadoutSlot_LobbyMusic"), MUSIC_ITEM,
        alsoFits = listOf(JAM_TRACK_ITEM)
    )

    /** The eleven groups, in the order the Locker tab speaks them. */
    val all: List<LockerSlotKind> = listOf(
        LockerSlotKind("skin", "Skin", CHARACTER_SCHEMA, listOf("LoadoutSlot_Character"), CHARACTER_ITEM),
        LockerSlotKind("backbling", "Back Bling", CHARACTER_SCHEMA, listOf("LoadoutSlot_Backpack"), BACKPACK_ITEM),
        LockerSlotKind("pickaxe", "Pickaxe", CHARACTER_SCHEMA, listOf("LoadoutSlot_Pickaxe"), PICKAXE_ITEM),
        LockerSlotKind("glider", "Glider", CHARACTER_SCHEMA, listOf("LoadoutSlot_Glider"), GLIDER_ITEM),
        LockerSlotKind("contrail", "Contrail", CHARACTER_SCHEMA, listOf("LoadoutSlot_Contrails"), CONTRAIL_ITEM),
        LockerSlotKind("shoes", "Shoes", CHARACTER_SCHEMA, listOf("LoadoutSlot_Shoes"), SHOES_ITEM),
        LockerSlotKind("aura", "Aura", CHARACTER_SCHEMA, listOf("LoadoutSlot_Aura"), AURA_ITEM),
        // Eight emote slots: his own group (2026-12-15) holds Emote_0..Emote_7,
        // seven of them filled. Six rows hid the last two.
        LockerSlotKind(
            "emotes", "Emotes", EMOTES_SCHEMA,
            (0..7).map { "LoadoutSlot_Emote_$it" }, EMOTE_ITEM
        ),
        LockerSlotKind(
            "wraps", "Wraps", WRAPS_SCHEMA,
            (0..6).map { "LoadoutSlot_Wrap_$it" }, WRAP_ITEM
        ),
        // Jam tracks and lobby music are two different lists, and both can be worn.
        jamTracks,
        lobbyMusic
    )

    /** Every list the app can read but cannot write. Empty: every list can be worn. */
    val readOnly: List<LockerSlotKind> = emptyList()

    /**
     * The owned jam tracks, one row per track, sorted by the name he hears.
     *
     * A repeated id would be a repeated list key, so the same track is kept once.
     */
    fun jamTracksIn(owned: List<CosmeticItem>): List<CosmeticItem> {
        val seen = HashSet<String>()
        return owned
            .filter { jamTracks.fits(it.templateId) }
            .filter { seen.add(it.templateId.lowercase(Locale.US)) }
            .sortedBy { it.name.lowercase(Locale.US) }
    }

    /**
     * Every slot template the app knows for one schema, in the order the game sends.
     *
     * A write replaces a schema whole, so an absent schema is rebuilt from this
     * list and a present schema must hold every one of these before it is written.
     */
    fun templatesFor(schema: String): List<String> = when (schema) {
        PLATFORM_SCHEMA -> listOf(
            "LoadoutSlot_Banner_Icon",
            "LoadoutSlot_Banner_Color",
            "LoadoutSlot_LobbyMusic",
            "LoadoutSlot_LoadingScreen"
        )
        else -> all.filter { it.schema == schema }.flatMap { it.slots }.distinct()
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
        if (LockerRandom.isRandomItemId(templateId)) return LockerRandom.WORD
        return CosmeticNames.spoken(templateId, catalogueName)
    }

    /** `LoadoutSlot_Emote_0` -> `Emote one`, for the six emote rows. */
    fun slotLabel(template: String): String {
        // Jam slots carry no underscore before the number: LoadoutSlot_JamSong0.
        if (template.contains("JamSong")) {
            val number = template.substringAfterLast("JamSong").toIntOrNull() ?: return template
            return "Jam track " + word(number)
        }
        val tail = template.substringAfterLast('_')
        val number = tail.toIntOrNull() ?: return template
        val word = word(number)
        return when {
            template.contains("Emote") -> "Emote $word"
            template.contains("Wrap") -> "Wrap $word"
            else -> template
        }
    }

    /** zero as "one", so slot 0 is read as the first row and never as zero. */
    private fun word(number: Int): String =
        listOf("one", "two", "three", "four", "five", "six", "seven", "eight")
            .getOrNull(number) ?: (number + 1).toString()
}
