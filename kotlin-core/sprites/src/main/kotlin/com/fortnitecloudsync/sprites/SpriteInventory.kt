package com.fortnitecloudsync.sprites

import com.fortnitecloudsync.eosparties.Json

/** One Sprite he owns, as the Sprite module of the inventory gives it. */
data class OwnedSprite(
    /** The inventory key, such as `Water_Variant_Base`. Never said aloud. */
    val key: String,
    /** The Sprite XP in `entitlementMetadata`, or null when the entry had none. */
    val xp: Int?,
    /** The `ml` flag: true when this Sprite is mastered. */
    val mastered: Boolean?
)

/** The Sprite module of his inventory, and nothing else. */
data class SpriteInventory(
    val sprites: List<OwnedSprite>,
    /** `Currency_ExtractionPoints`, which is Sprite Dust. */
    val dust: Int?,
    /** The key of his starter Sprite, when the module metadata names one. */
    val starterKey: String?
)

/**
 * Reads the answer of the one inventory call.
 *
 * The Sprite module entry holds three things this screen speaks:
 * `counts` (one number per Sprite, plus the Dust), `entitlementMetadata` (the
 * `xp` and the `ml` flag of each Sprite) and `metadata` (`StarterRelic` and
 * `EquippedVariant`). Every one of them is read by name.
 *
 * A body that is not this answer answers null, so a Cloudflare refusal such as
 * `error code: 1010` can never arrive as an empty collection. A real `200` with
 * no Sprite module entry is a real empty collection, and that is the only way
 * this reader returns one.
 */
object SpriteInventoryParser {

    fun parse(body: String): SpriteInventory? {
        val root = runCatching { Json.mapOrNull(Json.parse(body)) }.getOrNull() ?: return null
        val entries = Json.listOrNull(root["inventory"]) ?: return null
        val modules = entries.map { Json.mapOrNull(it) ?: return null }
        val module = modules.firstOrNull { moduleId(it) == SpriteCall.SPRITE_MODULE_ID }
            ?: return SpriteInventory(emptyList(), null, null)

        // A Sprite module with no readable counts is a failed read, not an empty
        // collection. Only a real answer with no Sprite module entry is empty.
        val counts = Json.mapOrNull(module["counts"]) ?: return null
        var dust: Int? = null
        val keys = ArrayList<String>()
        for ((key, raw) in counts) {
            if (key == SpriteCall.DUST_KEY) {
                dust = number(raw) ?: return null
                continue
            }
            // Every other Currency_ count is not a Sprite.
            if (key.startsWith("Currency_")) continue
            // A non-numeric count is a failed read, not zero sprites.
            val count = number(raw) ?: return null
            if (count > 0) keys.add(key)
        }

        val metadata = if (!module.containsKey("entitlementMetadata")) emptyMap()
            else record(module["entitlementMetadata"]) ?: return null
        val sprites = keys.map { key ->
            val record = if (metadata.containsKey(key)) {
                record(metadata[key]) ?: return null
            } else {
                null
            }
            // The XP and the mastery flag sit on the record itself, and some
            // answers carry them one level down, in `attributes`.
            val inner = if (record != null && record.containsKey("attributes")) {
                record(record["attributes"]) ?: return null
            } else {
                null
            }
            val source = inner ?: record
            OwnedSprite(
                key = key,
                xp = source?.let { number(it["xp"]) },
                mastered = source?.let { it["ml"] as? Boolean }
            )
        }

        val inner = if (!module.containsKey("metadata")) null
            else record(module["metadata"]) ?: return null
        val starter = if (inner != null && inner.containsKey("StarterRelic")) {
            (Json.text(inner["StarterRelic"]) ?: return null)
                .takeIf { it.isNotBlank() && !it.equals("None", ignoreCase = true) }
        } else {
            null
        }

        return SpriteInventory(sprites = sprites, dust = dust, starterKey = starter)
    }

    /** A record that may arrive as a JSON string or as a JSON object. */
    private fun record(value: Any?): Map<String, Any?>? = when (value) {
        is String -> runCatching { Json.mapOrNull(Json.parse(value)) }.getOrNull()
        else -> Json.mapOrNull(value)
    }

    private fun moduleId(module: Map<String, Any?>): String? =
        Json.text(module["moduleId"])?.trim()
            ?: Json.mapOrNull(module["module"])?.get("id")?.let { Json.text(it) }?.trim()

    /** A count arrives as a whole JSON number in Int range. Anything else is no count at all. */
    private fun number(value: Any?): Int? = when (value) {
        is Int -> value
        is Long -> if (value in Int.MIN_VALUE.toLong()..Int.MAX_VALUE.toLong()) value.toInt() else null
        is Double -> if (value.isFinite() && value % 1.0 == 0.0 &&
            value >= Int.MIN_VALUE.toDouble() && value <= Int.MAX_VALUE.toDouble()
        ) value.toInt() else null
        else -> null
    }
}

/**
 * A plain name for an inventory key, used only when the free catalogue does not
 * name it. `Water_Variant_Base` becomes `Water`, so a raw key is never said
 * aloud: no underscore and no variant suffix reaches a sentence.
 */
object SpriteKey {

    fun plain(key: String): String {
        val base = key.substringBefore("_Variant_").substringBefore("_Variation_")
        val words = base.split('_', '-').filter { it.isNotBlank() }
        if (words.isEmpty()) return "A Sprite"
        return words.joinToString(" ") { word ->
            word.lowercase().replaceFirstChar { it.uppercase() }
        }
    }
}
