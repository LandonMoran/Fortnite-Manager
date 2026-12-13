package com.fortnitecloudsync.locker

import com.fortnitecloudsync.eosparties.Json

// One saved preset from GET /items. `loadoutType` names the schema it belongs
// to, so "Use this preset" knows where its slot list goes.
/**
 * One saved preset. [presetIndex] is the number the game gave the preset, or
 * null when the reply carried none; the game counts them from zero, so its `0`
 * is the preset he knows as one.
 */
data class LockerPreset(
    val loadoutType: String,
    val presetIndex: Int?,
    val displayName: String,
    val slots: List<LockerSlot>
) {
    /**
     * The preset's name as it is said at a row's place in the list.
     *
     * The game's own number wins, because that is the number his game shows. Only
     * when the reply carried no number does the place in the list stand in for it.
     */
    fun shownNameAt(position: Int): String {
        if (displayName.isNotBlank()) return displayName
        val number = presetIndex
        return if (number != null) "Preset ${number + 1}" else "Preset ${position + 1}"
    }

    val shownName: String get() = shownNameAt(presetIndex ?: 0)
}

/**
 * The Locker service calls the Locker tab makes.
 *
 * Every write follows one rule from the live tests: the service replaces a whole
 * schema, so the group is read first and every other slot goes back unchanged.
 * Only the slot he picked changes.
 */
class LockerService(private val api: LockerApi) {

    /** The active loadout group, one slot list per schema. */
    fun group(): LockerGroup {
        val response = api.request("GET", LockerApi.ACTIVE_LOADOUT_GROUP, null, "reading your locker")
        return LockerGroup.parse(response.body)
    }

    /**
     * His saved presets, folded into their types.
     *
     * A read that fails says so in one sentence and gives no half list, because a
     * half list would name numbers he does not have.
     */
    fun presetGroups(): List<PresetGroup> = try {
        presets().byType()
    } catch (e: Exception) {
        throw LockerException.fromMessage(null, PresetWords.READ_FAILED)
    }

    /** His saved presets, from GET /items. */
    fun presets(): List<LockerPreset> {
        val response = api.request("GET", LockerApi.ITEMS, null, "reading your presets")
        val root = runCatching { Json.mapOrNull(Json.parse(response.body)) }.getOrNull() ?: return emptyList()
        return Json.listOrNull(root["loadoutPresets"]).orEmpty().mapNotNull { entry ->
            val preset = Json.mapOrNull(entry) ?: return@mapNotNull null
            val type = Json.text(preset["loadoutType"]).orEmpty()
            if (type.isBlank()) return@mapNotNull null
            val slots = Json.listOrNull(preset["loadoutSlots"]).orEmpty().mapNotNull { item ->
                val slot = Json.mapOrNull(item) ?: return@mapNotNull null
                val template = Json.text(slot["slotTemplate"]).orEmpty()
                if (template.isBlank()) return@mapNotNull null
                LockerSlot(
                    slotTemplate = template,
                    equippedItemId = Json.text(slot["equippedItemId"]).orEmpty(),
                    customizations = Json.listOrNull(slot["itemCustomizations"]).orEmpty().mapNotNull { variant ->
                        val customization = Json.mapOrNull(variant) ?: return@mapNotNull null
                        val channel = Json.text(customization["channelTag"]).orEmpty()
                        if (channel.isBlank()) return@mapNotNull null
                        LockerVariant(channel, Json.text(customization["variantTag"]).orEmpty())
                    }
                )
            }
            LockerPreset(
                loadoutType = type,
                // Null means the reply had no number, so the name falls back to
                // the preset's place in the list instead of a made-up zero.
                presetIndex = intOrNull(preset["presetIndex"]),
                displayName = Json.text(preset["displayName"]).orEmpty(),
                slots = slots
            )
        }
    }

    /**
     * Equip one item into one row. The group is read first, so every other slot
     * in that schema goes back as it was.
     */
    fun equip(
        kind: LockerSlotKind,
        row: Int,
        templateId: String,
        accountHasItems: Boolean = false
    ): LockerGroup {
        val current = loadedGroup(accountHasItems)
        // A second tap on the item he already wears keeps the styles he chose on
        // it. Equipping is not a way to undo a style.
        val held = current.slotsFor(kind).firstOrNull { it.slotTemplate == kind.slotTemplate(row) }
        val variants = if (held?.equippedItemId == templateId) held.customizations else emptyList()
        return writeOne(current, kind, row, templateId, variants)
    }

    /** Equip one item and set its styles in the same write. */
    fun equipWithStyles(
        kind: LockerSlotKind,
        row: Int,
        templateId: String,
        variants: List<LockerVariant>,
        accountHasItems: Boolean = false
    ): LockerGroup {
        val current = loadedGroup(accountHasItems)
        return writeOne(current, kind, row, templateId, variants)
    }

    /** One schema under the change, with the shuffle the schema already had. */
    private fun writeOne(
        current: LockerGroup,
        kind: LockerSlotKind,
        row: Int,
        templateId: String,
        variants: List<LockerVariant>
    ): LockerGroup {
        LockerBackup.save(current)
        val slots = current.changing(kind, row, templateId, variants)
        writeSchema(kind.schema, slots, current.shuffle(kind.schema))
        return current.withSchema(kind, slots)
    }

    /** Put one preset's slot list into its schema, whole. */
    fun applyPreset(preset: LockerPreset, accountHasItems: Boolean = false): LockerGroup {
        // A preset read that came back with no item would put an empty loadout
        // over his saved one, and the service would take it as a real choice.
        if (preset.slots.none { !it.isEmpty }) {
            throw LockerException.fromMessage(null, PRESET_EMPTY)
        }
        val current = loadedGroup(accountHasItems)
        LockerBackup.save(current)
        writeSchema(preset.loadoutType, preset.slots, current.shuffle(preset.loadoutType))
        return group()
    }

    /**
     * The group a write is built from.
     *
     * Every write replaces a whole schema, so a group that did not load would
     * send one slot and wipe the rest of his loadout. When the account holds
     * items, an empty group is a failed read: nothing is sent and one sentence
     * says so.
     */
    private fun loadedGroup(accountHasItems: Boolean): LockerGroup {
        val current = group()
        if (accountHasItems && current.isEmpty) {
            throw LockerException.fromMessage(null, LOADOUT_NOT_LOADED)
        }
        return current
    }

    private fun writeSchema(schema: String, slots: List<LockerSlot>, shuffle: String) {
        api.request(
            method = "PUT",
            path = LockerApi.ACTIVE_LOADOUT_GROUP,
            body = LockerGroup.writeBody(schema, slots, shuffle),
            operation = "saving your locker"
        )
    }

    companion object {
        /** Said when the loadout read failed or came back empty on an account that holds items. */
        const val LOADOUT_NOT_LOADED =
            "Your loadout did not load, so nothing was changed. Refresh the locker and try again."

        /** Said when the preset itself carried no item. */
        const val PRESET_EMPTY = "That preset has no items, so your loadout was not changed."
    }
}

/**
 * The preset number as the game sends it, or null when the reply has none.
 *
 * The game sends `presetIndex` as a JSON number, so reading it as text always
 * gave null and every preset fell back to its place in the list. A quoted number
 * is still read, for older replies.
 */
private fun intOrNull(value: Any?): Int? = when (value) {
    is Int -> value
    is Long -> value.toInt()
    is Double -> value.toInt()
    is String -> value.trim().toIntOrNull()
    else -> null
}
