package com.fortnitecloudsync.locker

import com.fortnitecloudsync.eosparties.Json
import java.util.Locale

// One style choice on a slot. The game sends these as itemCustomizations:
// a channel name and the tag picked on that channel.
data class LockerVariant(val channelTag: String, val variantTag: String)

/**
 * How Fortnite marks a randomized (shuffle) slot.
 *
 * A slot can be random in more than one way:
 *  - the equipped id is a random selector, such as `AthenaMusicPack:musicpack_random`;
 *  - the slot carries a random flag or attribute, such as `"isRandom": true`;
 *  - a style tag on the slot is random;
 *  - the schema's `shuffleType` is `RANDOM`.
 * A randomized slot can still hold a real item id underneath, so the id alone
 * does not say whether the slot is random.
 */
object LockerRandom {
    const val WORD = "Randomized"

    fun isRandomItemId(templateId: String): Boolean {
        val trimmed = templateId.trim()
        if (trimmed.isEmpty()) return false
        val tail = trimmed.substringAfterLast(':').lowercase(Locale.US)
        return tail == "random" || tail == "randomized" ||
            tail.endsWith("_random") || tail.endsWith("-random")
    }

    fun isRandomVariant(variant: LockerVariant): Boolean =
        isRandomWord(variant.channelTag) || isRandomWord(variant.variantTag)

    private fun isRandomWord(raw: String): Boolean {
        val word = raw.trim().lowercase(Locale.US)
        if (word.isEmpty()) return false
        return word == "random" || word == "randomized" ||
            word.endsWith("_random") || word.endsWith("-random") ||
            word.startsWith("random_") || word.startsWith("random-")
    }

    fun isRandomShuffle(shuffle: String): Boolean {
        val value = shuffle.trim().uppercase(Locale.US)
        if (value.isEmpty() || value == "DISABLED" || value == "NONE" || value == "OFF") return false
        return value == "RANDOM" || value == "ENABLED" || value == "ON" ||
            value.contains("RANDOM") || value.contains("SHUFFLE")
    }

    /** A slot map with a random flag or attribute set to a true value. */
    fun hasRandomFlag(slot: Map<String, Any?>): Boolean {
        for ((key, value) in slot) {
            val name = key.trim().lowercase(Locale.US)
            if (name == "equippeditemid" || name == "itemcustomizations" || name == "slottemplate") continue
            if (name == "attributes") {
                val nested = Json.mapOrNull(value)
                if (nested != null && hasRandomFlag(nested)) return true
                continue
            }
            if (name.contains("random") || name.contains("shuffle")) {
                if (flagIsOn(value)) return true
            }
        }
        return false
    }

    fun flagIsOn(value: Any?): Boolean = when (value) {
        true -> true
        false -> false
        is Number -> value.toDouble().let { it.isFinite() && it != 0.0 }
        is String -> {
            val text = value.trim().lowercase(Locale.US)
            text.isNotEmpty() && text !in setOf("false", "0", "no", "off", "disabled")
        }
        else -> false
    }
}

// One slot in a schema, exactly as the service sends it.
data class LockerSlot(
    val slotTemplate: String,
    val equippedItemId: String,
    val customizations: List<LockerVariant>,
    /** True when the slot itself is set to random/shuffle. */
    val randomized: Boolean = false,
    /** The item the game actually picked for a randomized slot, when it sends one. */
    val resolvedEquippedItemId: String = ""
) {
    val isEmpty: Boolean get() = equippedItemId.isBlank() && !randomized

    /** The same slot holding a new item, with no styles carried over. */
    fun withItem(templateId: String): LockerSlot =
        copy(
            equippedItemId = templateId,
            customizations = emptyList(),
            randomized = false,
            resolvedEquippedItemId = ""
        )

    /** The same slot with the styles he picked. */
    fun withStyles(variants: List<LockerVariant>): LockerSlot = copy(customizations = variants)
}

/**
 * The active loadout group: one slot list per schema.
 *
 * The Emotes and Wraps schemas are absent until something writes them. When a
 * schema is absent the group answers with the empty slots of that kind, so the
 * screen still shows six emote rows and seven wrap rows.
 */
class LockerGroup(
    val schemas: Map<String, List<LockerSlot>>,
    /**
     * The `shuffleType` each schema had when it was read, so a write hands it
     * back unchanged. Defaulting every write to DISABLED turned his shuffle off.
     */
    val shuffles: Map<String, String> = emptyMap(),
    /**
     * True when any present schema, slot list or style list was malformed. A
     * write built from a damaged group would delete what it could not read, so
     * every write is refused.
     */
    val damaged: Boolean = false
) {

    /** The shuffle a schema holds now, or the service's own default when it was not read. */
    fun shuffle(schema: String): String = shuffles[schema] ?: DEFAULT_SHUFFLE

    fun slotsFor(kind: LockerSlotKind): List<LockerSlot> =
        schemas[kind.schema] ?: LockerSlots.templatesFor(kind.schema)
            .ifEmpty { kind.slots }
            .map { LockerSlot(it, "", emptyList()) }

    /**
     * True when the schema can be written without losing a slot.
     *
     * An absent schema is rebuilt from every known template of that schema. A
     * present schema must hold every required template: an empty or short list is
     * a partial read and a write built from it would delete the other slots.
     */
    fun isCompleteFor(kind: LockerSlotKind): Boolean {
        val required = LockerSlots.templatesFor(kind.schema).ifEmpty { kind.slots }
        if (required.isEmpty()) return false
        val slots = schemas[kind.schema] ?: return true
        return required.all { template -> slots.any { sameSlot(it.slotTemplate, template) } }
    }

    fun equipped(kind: LockerSlotKind, row: Int): String =
        slotsFor(kind).firstOrNull { sameSlot(it.slotTemplate, kind.slotTemplate(row)) }?.equippedItemId.orEmpty()

    /** The resolved pick of one row, when the game sent one for a randomized slot. */
    fun resolvedEquipped(kind: LockerSlotKind, row: Int): String =
        slotsFor(kind)
            .firstOrNull { sameSlot(it.slotTemplate, kind.slotTemplate(row)) }
            ?.resolvedEquippedItemId
            .orEmpty()

    /**
     * True when this row is set to random/shuffle, by the slot itself or by the
     * schema's `shuffleType`. A randomized slot can still hold a real item id.
     */
    fun isRandomized(kind: LockerSlotKind, row: Int): Boolean {
        val slot = slotsFor(kind).firstOrNull { sameSlot(it.slotTemplate, kind.slotTemplate(row)) }
        if (slot?.randomized == true) return true
        return LockerRandom.isRandomShuffle(shuffle(kind.schema))
    }

    /**
     * True when no schema holds a single equipped item. A group like that is a
     * failed read, not an empty locker: his account always holds items.
     */
    val isEmpty: Boolean
        get() = schemas.values.none { slots -> slots.any { !it.isEmpty } } &&
            shuffles.values.none { LockerRandom.isRandomShuffle(it) }

    /** The whole slot list with one row changed. Every other slot is kept as it was. */
    fun changing(
        kind: LockerSlotKind,
        row: Int,
        templateId: String,
        customizations: List<LockerVariant>
    ): List<LockerSlot> {
        val template = kind.slotTemplate(row)
        if (template.isBlank()) {
            // A slot group with no slots cannot be written. Saying so is better
            // than sending a slot with no name to the service.
            throw LockerException.fromMessage(
                null,
                "That slot has no place in your loadout, so nothing was equipped."
            )
        }
        val current = slotsFor(kind).toMutableList()
        val at = current.indexOfFirst { sameSlot(it.slotTemplate, template) }
        // When the slot is already there, its own template name is kept: the live
        // service names it "CosmeticLoadoutSlotTemplate:LoadoutSlot_..." and an
        // invented second name would leave a duplicate slot in the schema.
        val kept = if (at >= 0) current[at].slotTemplate else template
        val changed = LockerSlot(kept, templateId, customizations)
        if (at >= 0) current[at] = changed else current.add(changed)
        return current
    }

    fun withSchema(kind: LockerSlotKind, slots: List<LockerSlot>): LockerGroup =
        LockerGroup(schemas + (kind.schema to slots), shuffles, damaged)

    companion object {
        /**
         * Two slot names are the same slot when what follows the last `:` matches.
         * The live group sends "CosmeticLoadoutSlotTemplate:LoadoutSlot_Character"
         * and the app writes "LoadoutSlot_Character"; both name one slot.
         */
        fun sameSlot(a: String, b: String): Boolean {
            val aa = a.trim().lowercase(java.util.Locale.US)
            val bb = b.trim().lowercase(java.util.Locale.US)
            if (aa.isEmpty() || bb.isEmpty()) return false
            return aa == bb || aa.substringAfterLast(':') == bb.substringAfterLast(':')
        }

        val EMPTY = LockerGroup(emptyMap())

        /** What the service says when a schema was never asked to shuffle. */
        const val DEFAULT_SHUFFLE = "DISABLED"

        /**
         * Said when the reply holds no loadouts. His account always holds items,
         * so an answer like that is a failed read, not an empty locker.
         */
        const val NOT_READ =
            "Your loadout did not load, so nothing was changed. Refresh the locker and try again."

        /**
         * Read GET /active-loadout-group. Null when the reply holds no `loadouts`
         * map: that is an unreadable answer, and it is not an empty locker.
         *
         * The parse used to answer an empty group for a reply like that, and one
         * equip then wrote that empty group back: his skin, back bling, pickaxe,
         * glider, contrail, shoes and aura went, and the backup copy was empty too.
         */
        fun parseOrNull(text: String): LockerGroup? = parseAnswer(text)

        /**
         * The group a read gave, or null when the body is not a group at all.
         *
         * `{"loadouts":{}}` is a real answer: an empty loadout. A body that is not
         * JSON, or that carries no `loadouts` object, is a failed read. The two
         * are kept apart so an empty page is never drawn, or written, as an empty
         * locker.
         */
        fun parseAnswer(text: String): LockerGroup? {
            val root = runCatching { Json.mapOrNull(Json.parse(text)) }.getOrNull() ?: return null
            val loadouts = Json.mapOrNull(root["loadouts"]) ?: return null
            val schemas = LinkedHashMap<String, List<LockerSlot>>()
            val shuffles = LinkedHashMap<String, String>()
            var damaged = false
            for ((schema, raw) in loadouts) {
                val loadout = Json.mapOrNull(raw)
                if (loadout == null) {
                    // The schema is present but unreadable, so it is a partial
                    // read, not an absent schema that may be rebuilt.
                    schemas[schema] = emptyList()
                    damaged = true
                    continue
                }
                // His shuffle choice is kept as the reply sent it, never reset.
                // A present shuffleType that is not a nonblank string is damage:
                // writing DISABLED over it would turn shuffle off by mistake.
                if (loadout.containsKey("shuffleType")) {
                    val shuffle = Json.text(loadout["shuffleType"])
                    if (shuffle.isNullOrBlank()) damaged = true else shuffles[schema] = shuffle
                }
                // A present slot list or style list that is not a list, or holds a
                // malformed entry, marks the whole read damaged: a write built from
                // a shortened list would delete his styles on Epic.
                val rawSlots = if (loadout.containsKey("loadoutSlots")) {
                    Json.listOrNull(loadout["loadoutSlots"])
                } else {
                    emptyList()
                }
                if (rawSlots == null) {
                    damaged = true
                    schemas[schema] = emptyList()
                    continue
                }
                val slots = ArrayList<LockerSlot>(rawSlots.size)
                var badSlots = false
                for (item in rawSlots) {
                    val slot = Json.mapOrNull(item)
                    val template = Json.text(slot?.get("slotTemplate")).orEmpty()
                    if (slot == null || template.isBlank()) {
                        badSlots = true
                        break
                    }
                    val rawCustomizations = if (slot.containsKey("itemCustomizations")) {
                        Json.listOrNull(slot["itemCustomizations"])
                    } else {
                        emptyList()
                    }
                    if (rawCustomizations == null) {
                        badSlots = true
                        break
                    }
                    val customizations = ArrayList<LockerVariant>(rawCustomizations.size)
                    for (entry in rawCustomizations) {
                        val variant = Json.mapOrNull(entry)
                        val channel = Json.text(variant?.get("channelTag")).orEmpty()
                        if (variant == null || channel.isBlank()) {
                            badSlots = true
                            break
                        }
                        val tag = if (variant.containsKey("variantTag")) {
                            val parsed = Json.text(variant["variantTag"])
                            if (parsed == null) {
                                badSlots = true
                                break
                            }
                            parsed
                        } else {
                            ""
                        }
                        customizations.add(LockerVariant(channel, tag))
                    }
                    if (badSlots) break
                    val equippedItemId = if (slot.containsKey("equippedItemId")) {
                        val parsed = Json.text(slot["equippedItemId"])
                        if (parsed == null) {
                            badSlots = true
                            break
                        }
                        parsed
                    } else {
                        ""
                    }
                    val resolvedEquippedItemId = if (slot.containsKey("resolvedEquippedItemId")) {
                        val parsed = Json.text(slot["resolvedEquippedItemId"])
                        if (parsed == null) {
                            badSlots = true
                            break
                        }
                        parsed
                    } else {
                        ""
                    }
                    val randomized = LockerRandom.isRandomItemId(equippedItemId) ||
                        customizations.any { LockerRandom.isRandomVariant(it) } ||
                        LockerRandom.hasRandomFlag(slot)
                    slots.add(
                        LockerSlot(
                            slotTemplate = template,
                            equippedItemId = equippedItemId,
                            customizations = customizations,
                            randomized = randomized,
                            resolvedEquippedItemId = resolvedEquippedItemId
                        )
                    )
                }
                if (badSlots) {
                    damaged = true
                    schemas[schema] = emptyList()
                } else {
                    schemas[schema] = slots
                }
            }
            return LockerGroup(schemas, shuffles, damaged)
        }

        /**
         * The same read, for a caller that will write.
         *
         * A write replaces a whole schema, so an unreadable or damaged answer is
         * refused with one sentence here, before a slot list is built from it and
         * before the backup is saved. Nothing is sent.
         */
        fun parse(text: String): LockerGroup =
            parseAnswer(text)?.takeIf { !it.damaged }
                ?: throw LockerException.fromMessage(null, NOT_READ)

        /**
         * The PUT body for one schema. The service replaces that schema whole, so
         * every slot he keeps goes in the list.
         */
        fun writeBody(schema: String, slots: List<LockerSlot>, shuffle: String = DEFAULT_SHUFFLE): String = Json.write(
            linkedMapOf<String, Any?>(
                "loadouts" to linkedMapOf<String, Any?>(
                    schema to linkedMapOf<String, Any?>(
                        "loadoutSlots" to slotMaps(slots),
                        "shuffleType" to shuffle
                    )
                )
            )
        )

        private fun slotMaps(slots: List<LockerSlot>): List<Map<String, Any?>> = slots.map { slot ->
            linkedMapOf<String, Any?>(
                "slotTemplate" to slot.slotTemplate,
                "equippedItemId" to slot.equippedItemId,
                "itemCustomizations" to slot.customizations.map { variant ->
                    linkedMapOf<String, Any?>(
                        "channelTag" to variant.channelTag,
                        "variantTag" to variant.variantTag
                    )
                }
            )
        }
    }

    /**
     * The whole group as JSON, for the backup this app keeps before it writes. A
     * backup is not a request body: it has no `shuffleType`, and the service never
     * sees it.
     */
    fun snapshot(): String = Json.write(
        linkedMapOf<String, Any?>(
            "loadouts" to schemas.mapValues { (_, slots) ->
                linkedMapOf<String, Any?>("loadoutSlots" to slotMaps(slots))
            }
        )
    )

    /**
     * The whole group as JSON for the Locker cache, including each schema's
     * `shuffleType` and each slot's randomized state. [parseAnswer] reads it back
     * so a slot opened from the cache matches the cached slot rows.
     */
    fun cacheSnapshot(): String = Json.write(
        linkedMapOf<String, Any?>(
            "loadouts" to schemas.mapValues { (schema, slots) ->
                linkedMapOf<String, Any?>(
                    "loadoutSlots" to slots.map { slot ->
                        linkedMapOf<String, Any?>(
                            "slotTemplate" to slot.slotTemplate,
                            "equippedItemId" to slot.equippedItemId,
                            "itemCustomizations" to slot.customizations.map { variant ->
                                linkedMapOf<String, Any?>(
                                    "channelTag" to variant.channelTag,
                                    "variantTag" to variant.variantTag
                                )
                            },
                            "resolvedEquippedItemId" to slot.resolvedEquippedItemId,
                            "randomized" to slot.randomized
                        )
                    },
                    "shuffleType" to shuffle(schema)
                )
            }
        )
    )
}
