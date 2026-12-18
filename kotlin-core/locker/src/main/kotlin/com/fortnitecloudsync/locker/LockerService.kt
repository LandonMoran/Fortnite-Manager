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

/** The refusal of a list the app can only read. Nothing is sent when it is said. */
internal fun readOnlyRefusal(kind: LockerSlotKind): String =
    if (kind.key == "jam") {
        "A jam track is a music pack. It plays as your lobby music and cannot be worn. " +
            "This list is for reading only. Nothing was equipped."
    } else {
        "${kind.label} is a list for reading only. Nothing was equipped."
    }

/**
 * The Locker service calls the Locker tab makes.
 *
 * Every write follows one rule from the live tests: the service replaces a whole
 * schema, so the group is read first and every other slot goes back unchanged.
 * Only the slot he picked changes.
 */
class LockerService(private val api: LockerApi) {

    /**
     * The active loadout group, one slot list per schema.
     *
     * A body that is not the group is a failed read, not an empty locker. An
     * empty locker would show him no items and let a write send one slot over the
     * rest of his loadout.
     */
    fun group(): LockerGroup {
        val response = api.request("GET", LockerApi.ACTIVE_LOADOUT_GROUP, null, "reading your locker")
        val group = LockerGroup.parseAnswer(response.body)
            ?: throw LockerException.fromMessage(null, LOCKER_UNREADABLE)
        // A present schema, slot or style list that did not parse makes the whole
        // loadout unreadable: writing from it would delete the styles it lost.
        if (group.damaged) throw LockerException.fromMessage(null, LOADOUT_NOT_LOADED)
        return group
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
        // A body that is not the answer is a failed read. Reading it as "no
        // presets" told him the game holds none, which is a fact it never sent.
        val root = Json.mapOrNull(runCatching { Json.parse(response.body) }.getOrNull())
            ?: throw LockerException.fromMessage(null, PresetWords.READ_FAILED)
        val rawPresets = Json.listOrNull(root["loadoutPresets"])
            ?: throw LockerException.fromMessage(null, PresetWords.READ_FAILED)
        val out = ArrayList<LockerPreset>(rawPresets.size)
        for (entry in rawPresets) {
            val preset = Json.mapOrNull(entry) ?: throw presetUnreadable()
            val type = Json.text(preset["loadoutType"]).orEmpty()
            if (type.isBlank()) throw presetUnreadable()
            val slots = if (!preset.containsKey("loadoutSlots")) emptyList() else {
                val slotList = Json.listOrNull(preset["loadoutSlots"]) ?: throw presetUnreadable()
                slotList.map { item ->
                    val slot = Json.mapOrNull(item) ?: throw presetUnreadable()
                    val template = Json.text(slot["slotTemplate"]).orEmpty()
                    if (template.isBlank()) throw presetUnreadable()
                    val customizations = if (!slot.containsKey("itemCustomizations")) emptyList() else {
                        val variantList = Json.listOrNull(slot["itemCustomizations"]) ?: throw presetUnreadable()
                        variantList.map { variant ->
                            val customization = Json.mapOrNull(variant) ?: throw presetUnreadable()
                            val channel = Json.text(customization["channelTag"]).orEmpty()
                            if (channel.isBlank()) throw presetUnreadable()
                            val tag = if (customization.containsKey("variantTag")) {
                                Json.text(customization["variantTag"]) ?: throw presetUnreadable()
                            } else {
                                ""
                            }
                            LockerVariant(channel, tag)
                        }
                    }
                    val equippedItemId = if (slot.containsKey("equippedItemId")) {
                        Json.text(slot["equippedItemId"]) ?: throw presetUnreadable()
                    } else {
                        ""
                    }
                    val resolvedEquippedItemId = if (slot.containsKey("resolvedEquippedItemId")) {
                        Json.text(slot["resolvedEquippedItemId"]) ?: throw presetUnreadable()
                    } else {
                        ""
                    }
                    val randomized = LockerRandom.isRandomItemId(equippedItemId) ||
                        customizations.any { LockerRandom.isRandomVariant(it) } ||
                        LockerRandom.hasRandomFlag(slot)
                    LockerSlot(
                        slotTemplate = template,
                        equippedItemId = equippedItemId,
                        customizations = customizations,
                        randomized = randomized,
                        resolvedEquippedItemId = resolvedEquippedItemId
                    )
                }
            }
            out.add(
                LockerPreset(
                    loadoutType = type,
                    // Null means the reply had no number, so the name falls back to
                    // the preset's place in the list instead of a made-up zero.
                    presetIndex = intOrNull(preset["presetIndex"]),
                    displayName = Json.text(preset["displayName"]).orEmpty(),
                    slots = slots
                )
            )
        }
        return out
    }

    /** Any malformed preset entry fails the whole read, never a partial or empty list. */
    private fun presetUnreadable(): LockerException =
        LockerException.fromMessage(null, PresetWords.READ_FAILED)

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
        val current = loadedGroup(accountHasItems, kind)
        // A second tap on the item he already wears keeps the styles he chose on
        // it. Equipping is not a way to undo a style.
        val held = current.slotsFor(kind).firstOrNull {
            LockerGroup.sameSlot(it.slotTemplate, kind.slotTemplate(row))
        }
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
        val current = loadedGroup(accountHasItems, kind)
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
        // A list the app can only read has no slot in the loadout group. The
        // refusal comes before the backup and before any body is built, so a jam
        // track can never be sent as an equip.
        if (!kind.canEquip) throw LockerException.fromMessage(null, readOnlyRefusal(kind))
        LockerBackup.save(current)
        val slots = current.changing(kind, row, templateId, variants)
        writeSchema(kind.schema, slots, current.shuffle(kind.schema))
        return confirmed(kind, row, templateId, variants)
    }

    /**
     * The group as Epic holds it after a write, read back from the service.
     *
     * A 200 from the write is Epic accepting the call, not Epic keeping the item.
     * The app said "Equipped" on that 200 alone, which is how a change that never
     * happened was announced as done. The slot is read again and compared with what
     * was sent; a slot that came back with the old item is a failed save, and it is
     * said as one.
     */
    private fun confirmed(
        kind: LockerSlotKind,
        row: Int,
        templateId: String,
        variants: List<LockerVariant>
    ): LockerGroup {
        val after = group()
        val slot = after.slotsFor(kind).firstOrNull { LockerGroup.sameSlot(it.slotTemplate, kind.slotTemplate(row)) }
        val keptItem = slot?.equippedItemId == templateId
        if (!keptItem || !keepsStyles(slot, variants)) throw LockerException.fromMessage(null, SAVE_NOT_KEPT)
        return after
    }

    /**
     * Put one preset into its schema, over the slots he holds now.
     *
     * The service replaces a whole schema, so a preset that carries one slot must
     * not delete the six other body slots. The list starts from the slots read
     * now, and each preset slot replaces the slot that names the same slot. A slot
     * the preset does not carry stays as it is.
     */
    fun applyPreset(preset: LockerPreset, accountHasItems: Boolean = false): LockerGroup {
        // A preset read that came back with no item would put an empty loadout
        // over his saved one, and the service would take it as a real choice.
        if (preset.slots.none { !it.isEmpty }) {
            throw LockerException.fromMessage(null, PRESET_EMPTY)
        }
        // A type with no slot list here cannot be written: the schema name is not
        // one of the three the game uses.
        val kind = LockerSlots.bySchema(preset.loadoutType)
            ?: throw LockerException.fromMessage(null, PRESET_UNKNOWN_TYPE)
        val current = loadedGroup(accountHasItems, kind)
        LockerBackup.save(current)
        val slots = merged(current.slotsFor(kind), preset.slots)
        writeSchema(kind.schema, slots, current.shuffle(kind.schema))
        val after = group()
        // Every slot the preset carries must be the slot Epic holds now. The live
        // service may answer with the prefixed slot name, so compare by slot.
        val kept = preset.slots.all { want ->
            after.slotsFor(kind).any { got ->
                LockerGroup.sameSlot(got.slotTemplate, want.slotTemplate) &&
                    got.equippedItemId == want.equippedItemId &&
                    keepsStyles(got, want.customizations)
            }
        }
        if (!kept) throw LockerException.fromMessage(null, SAVE_NOT_KEPT)
        return after
    }

    /**
     * Only the styles that were sent are compared: the ones the service leaves
     * on the item are its own business.
     */
    private fun keepsStyles(slot: LockerSlot?, variants: List<LockerVariant>): Boolean =
        variants.all { wanted ->
            slot?.customizations?.any {
                it.channelTag == wanted.channelTag && it.variantTag == wanted.variantTag
            } == true
        }

    /** The current slots with each preset slot put in by its slot name. */
    private fun merged(current: List<LockerSlot>, preset: List<LockerSlot>): List<LockerSlot> {
        val slots = current.toMutableList()
        for (slot in preset) {
            val at = slots.indexOfFirst { LockerGroup.sameSlot(it.slotTemplate, slot.slotTemplate) }
            // Keep the live slot name, so the write does not add a second slot.
            if (at >= 0) slots[at] = slot.copy(slotTemplate = slots[at].slotTemplate) else slots.add(slot)
        }
        return slots
    }

    /**
     * The group a write is built from.
     *
     * Every write replaces a whole schema, so a group that did not load would
     * send one slot and wipe the rest of his loadout. When the account holds
     * items, an empty group is a failed read: nothing is sent and one sentence
     * says so.
     */
    private fun loadedGroup(accountHasItems: Boolean, kind: LockerSlotKind): LockerGroup {
        val current = group()
        if (current.damaged) {
            throw LockerException.fromMessage(null, LOADOUT_NOT_LOADED)
        }
        if (accountHasItems && current.isEmpty) {
            throw LockerException.fromMessage(null, LOADOUT_NOT_LOADED)
        }
        // A partial schema would make the PUT delete the slots it did not carry.
        if (kind.canEquip && !current.isCompleteFor(kind)) {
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

        /** Said when the locker read gave a body that is not a loadout group. */
        const val LOCKER_UNREADABLE = "Your locker could not be read. Check your connection, then refresh the locker."

        /** Said when the write was accepted but the read-back shows the old item. */
        const val SAVE_NOT_KEPT =
            "Epic did not keep that change. Refresh the locker to see what your locker holds now."

        /** Said when a preset names a schema this app does not write. */
        const val PRESET_UNKNOWN_TYPE =
            "That preset is for a loadout type this app does not change, so nothing was changed."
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
    is Long -> if (value in Int.MIN_VALUE..Int.MAX_VALUE) value.toInt() else null
    is Double -> if (value.isFinite() && value == Math.rint(value) &&
        value >= Int.MIN_VALUE.toDouble() && value <= Int.MAX_VALUE.toDouble()
    ) value.toInt() else null
    is String -> value.trim().toIntOrNull()
    else -> null
}
