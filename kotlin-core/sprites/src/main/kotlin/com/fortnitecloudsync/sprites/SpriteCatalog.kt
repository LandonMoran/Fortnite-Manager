package com.fortnitecloudsync.sprites

import com.fortnitecloudsync.eosparties.Json
import com.fortnitecloudsync.eosparties.PartyRequest
import java.util.Locale

/**
 * One Sprite in the free catalogue: the keys that name it, and the season it came
 * from.
 *
 * [key] is the id the entry was reached by, so a variant's own id and the Sprite's
 * id both answer with a name and a season. [seasonCode] and [seasonLabel] are the
 * catalogue's own `season` and `released` values, such as `CH7S3` and
 * `Chapter 7 Season 3`.
 */
data class CatalogSprite(
    val key: String,
    val name: String,
    val seasonCode: String?,
    val seasonLabel: String?,
    val dexNumber: Int?,
    /**
     * The top level the entry's own perk numbers reach, or null when it lists
     * none. It is the catalogue's own level data, so a screen says a ceiling
     * only when this answers and never a number typed into the app.
     */
    val levelCap: Int? = null
)

/**
 * The free Sprite catalogue, keyless.
 *
 *   GET https://prod.fn-api.cc/v1/sprites
 *
 * It is 79 entries and about 1.4 MB. Each entry has an `id`, a plain `name`, a
 * `season` code, the words for that season in `released`, and a `variants` list
 * whose `id` is the key the inventory uses. So `Water_Variant_Base` is named by
 * its own variant, and its name is `Water Sprite`, from Chapter 7 Season 3;
 * `Spitfire_Variation_A` is `Fire Sprite`, also from Chapter 7 Season 3. A raw
 * key is never spoken: the catalogue's own name is.
 *
 * The season the game plays now is marked by the reply itself: `fromPreviousSeason:
 * false`. The season code those entries share is [currentSeasonCode]. Nothing is
 * typed in here and no code is compared with a fixed string, so the first reply
 * after a new season starts names that season. The catalogue also has a
 * `currentSeason` flag, but that one means the Sprite can still be met now, so a
 * Chapter 7 Sprite carries it and is not this season's.
 *
 * A reply that marks no season at all claims none: [currentSeasonCode] is null,
 * so no season is claimed anywhere, instead of inventing one from the newest
 * number it sees.
 *
 * The answer is data. Nothing in it is run or followed.
 */
class SpriteCatalog internal constructor(
    private val byKey: Map<String, CatalogSprite>,
    private val sprites: List<CatalogSprite>,
    /** The season code the catalogue marks as this season's, or null when none. */
    val currentSeasonCode: String?
) {

    /**
     * The catalogue's entry for one inventory key, or null when it lists none.
     * A key is matched without caring about case: the inventory and the catalogue
     * write the same key with different capitals on some accounts, and a key that
     * differs only in case is the same Sprite.
     */
    fun sprite(key: String): CatalogSprite? = byKey[normalize(key)]

    /** The plain name of one inventory key, or null when the catalogue has none. */
    fun name(key: String): String? = byKey[normalize(key)]?.name

    val size: Int get() = byKey.size

    /**
     * How many Sprites the catalogue lists for one season, one per Sprite and not
     * one per variant.
     */
    fun countInSeason(code: String?): Int {
        if (code.isNullOrBlank()) return 0
        return sprites.count { it.seasonCode.equals(code, ignoreCase = true) }
    }

    /** The words one season is known by, such as `Chapter 7 Season 3`. */
    fun seasonLabel(code: String?): String? {
        if (code.isNullOrBlank()) return null
        return sprites.firstOrNull { it.seasonCode.equals(code, ignoreCase = true) }?.seasonLabel
    }

    companion object {
        /**
         * One key as the map holds it: trimmed, and with no case. An empty key
         * is no key, so it can never answer with a name.
         */
        internal fun normalize(key: String): String? =
            key.trim().takeIf { it.isNotEmpty() }?.lowercase(Locale.US)

        const val BASE_URL = "https://prod.fn-api.cc"
        const val PATH = "/v1/sprites"

        fun url(): String = BASE_URL + PATH

        fun request(userAgent: String): PartyRequest = PartyRequest(
            method = "GET",
            url = url(),
            headers = mapOf(
                "Accept" to "application/json",
                "User-Agent" to userAgent
            ),
            body = null,
            // The catalogue is about 1.4 MB plain, so gzip is asked for by name.
            gzip = true
        )

        /**
         * Every `id` and variant `id` in the catalogue, each with its name and its
         * season. Null when the body is not the catalogue, so a refusal is never
         * read as an empty list of names.
         */
        fun parse(body: String): SpriteCatalog? {
            val root = runCatching { Json.mapOrNull(Json.parse(body)) }.getOrNull() ?: return null
            val data = Json.listOrNull(root["data"]) ?: return null
            val names = LinkedHashMap<String, CatalogSprite>()
            val sprites = ArrayList<CatalogSprite>()
            val currentVotes = LinkedHashMap<String, Int>()
            for (raw in data) {
                val sprite = Json.mapOrNull(raw) ?: continue
                val name = Json.text(sprite["name"])?.trim().orEmpty()
                val id = Json.text(sprite["id"])
                val seasonCode = Json.text(sprite["season"])?.trim()?.takeIf { it.isNotEmpty() }
                // The reply's own words for the season. When it sends none, the
                // code is spelled out, so a heading is never a code.
                val seasonLabel = Json.text(sprite["released"])?.trim()?.takeIf { it.isNotEmpty() }
                    ?: seasonCode?.let { SpriteSeasons.words(it) }
                val entry = CatalogSprite(
                    key = id.orEmpty(),
                    name = name,
                    seasonCode = seasonCode,
                    seasonLabel = seasonLabel,
                    dexNumber = number(sprite["dexNumber"]),
                    levelCap = perkLevelCap(sprite)
                )
                // A Sprite with no name of its own is not stored as a name, so
                // the row falls back to the plain words of the key.
                val normalizedId = id?.let { normalize(it) }
                if (normalizedId != null && name.isNotEmpty()) {
                    sprites.add(entry)
                    names[normalizedId] = entry
                }
                for (rawVariant in Json.listOrNull(sprite["variants"]).orEmpty()) {
                    val variant = Json.mapOrNull(rawVariant) ?: continue
                    val variantId = Json.text(variant["id"]) ?: continue
                    val normalizedVariant = normalize(variantId) ?: continue
                    val variantName = Json.text(variant["name"])?.trim().orEmpty()
                    // A variant with no name of its own keeps the Sprite's name.
                    val spoken = variantName.ifEmpty { name }
                    if (spoken.isNotEmpty()) {
                        names[normalizedVariant] = entry.copy(key = variantId, name = spoken)
                    }
                }
                // A Sprite Epic still releases this season marks that season.
                if (seasonCode != null && sprite["fromPreviousSeason"] == false) {
                    currentVotes[seasonCode] = (currentVotes[seasonCode] ?: 0) + 1
                }
            }
            if (names.isEmpty()) return null
            // The reply's own marker decides the season. A missing marker is no
            // season, never the newest number guessed from the list.
            val current = currentVotes.maxByOrNull { it.value }?.key?.takeIf { it.isNotBlank() }
            return SpriteCatalog(names, sprites, current)
        }

        /**
         * The top level the entry's perk numbers reach, or null when it lists
         * none. `perks[].scaling[].levels[].level` is the reply's own data, so a
         * ceiling of 1 (or no levels at all) claims no ceiling.
         */
        private fun perkLevelCap(entry: Map<String, Any?>): Int? {
            val perk = Json.listOrNull(entry["perks"])?.firstOrNull()?.let { Json.mapOrNull(it) }
                ?: return null
            var top = 0
            for (scaling in Json.listOrNull(perk["scaling"]).orEmpty()) {
                val levels = Json.listOrNull(Json.mapOrNull(scaling)?.get("levels")).orEmpty()
                for (level in levels) {
                    val at = number(Json.mapOrNull(level)?.get("level")) ?: continue
                    if (at > top) top = at
                }
            }
            return top.takeIf { it > 1 }
        }

        /** A number arrives as a number. Anything else is no number at all. */
        private fun number(value: Any?): Int? = when (value) {
            is Int -> value
            is Long -> if (value in Int.MIN_VALUE.toLong()..Int.MAX_VALUE.toLong()) value.toInt() else null
            is Double -> if (value.isFinite() && value % 1.0 == 0.0 &&
                value >= Int.MIN_VALUE.toDouble() && value <= Int.MAX_VALUE.toDouble()
            ) value.toInt() else null
            is String -> value.toIntOrNull()
            else -> null
        }
    }
}
