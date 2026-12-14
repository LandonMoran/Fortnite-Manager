package com.fortnitecloudsync.progress

import com.fortnitecloudsync.eosparties.EpicUserAgent
import com.fortnitecloudsync.eosparties.Json
import com.fortnitecloudsync.eosparties.PartyRequest
import com.fortnitecloudsync.eosparties.PartyTransport

/**
 * One Sprite of the current season, as the Sprite service describes it.
 *
 * [perkName] and [lastLevel] come from `perks[].name` and the highest `level` in
 * `perks[].scaling[].levels[]`. [variantName] and [variantLevel] come from the one
 * entry of `variants[]` that carries a `minInfiniteLevel`, so they name the
 * Infinite variant and the level it needs. The Sprite itself has no
 * `minInfiniteLevel` or `infiniteLevels` in the reply: those two fields are null
 * on every entry and the numbers live on the variant.
 *
 * The numbers inside `perks[].scaling[].levels[]` are kept out of the sentence:
 * the reply gives a value for each level but never says what unit it is in, so a
 * value is not read aloud as if it were known.
 */
data class SpriteCard(
    val name: String,
    /** Where the Sprite sits in the service's dex, 0 when it gives none. */
    val dexNumber: Int,
    val rarity: String,
    val description: String,
    val perkName: String?,
    /** The highest level the perk's numbers reach, or 0 when the perk lists none. */
    val lastLevel: Int,
    val variantName: String?,
    val variantLevel: Int?,
    /**
     * The Sprite Dust a summon costs, or null when the reply named no cost.
     *
     * A missing cost is not a free Sprite: null says the cost is not known, and
     * 0 is a real cost of zero. Reading a missing field as 0 said he could
     * summon it for nothing, which is a false fact about his Sprite Dust.
     */
    val summonCost: Int?,
    val isStarter: Boolean
)

/**
 * The current season's Sprites, how many Sprites the whole reply carried, and the
 * season's name in the reply's own words.
 *
 * [seasonLabel] is the `released` text of the season the reply marks as the one
 * played now, such as `Chapter 8 Season 1`. It is null when the reply carries no
 * words for the season, so the screen can say `this season` and never a typed name.
 */
data class SpriteSeason(
    val cards: List<SpriteCard>,
    val replyTotal: Int,
    val seasonLabel: String? = null
)

/**
 * Reads the Sprite service's list, and makes the one call that fetches it.
 *
 *   GET https://prod.fn-api.cc/v1/sprites
 *
 * The call needs no key and no token. It sends the same `User-Agent` as every
 * other call in this app, because a request with none is answered worse or not at
 * all. The answer is `{status, count, data[]}`; the season filter is read from
 * that same answer, so the screen shows this season's Sprites and no other
 * chapter's.
 *
 * The season is never typed in here. Each entry carries `season` and a
 * `fromPreviousSeason` flag, and the season marked `false` is the one the game
 * plays now: that is the filter. The zero-typing rule is the same one the
 * Sprites tab's catalogue reader uses. A reply that marks no season names no
 * season, so it is not read as an empty season.
 *
 * The answer is data. Nothing in it is ever run or followed.
 */
object SpriteCatalog {

    const val DEFAULT_BASE_URL = "https://prod.fn-api.cc"

    const val PATH = "/v1/sprites"

    /**
     * The season the reply marks as the one the game plays now, or null when it
     * marks none. Read from `fromPreviousSeason: false`, the reply's own flag.
     */
    fun markedSeason(body: String): String? {
        val root = runCatching { Json.mapOrNull(Json.parse(body)) }.getOrNull() ?: return null
        return markedSeason(Json.listOrNull(root["data"]).orEmpty())
    }

    private fun markedSeason(entries: List<Any?>): String? {
        val votes = LinkedHashMap<String, Int>()
        for (raw in entries) {
            val entry = Json.mapOrNull(raw) ?: continue
            val code = Json.text(entry["season"])?.trim()?.takeIf { it.isNotEmpty() } ?: continue
            if (entry["fromPreviousSeason"] == false) votes[code] = (votes[code] ?: 0) + 1
        }
        return votes.maxByOrNull { it.value }?.key?.takeIf { it.isNotBlank() }
    }

    /**
     * The season's Sprites, or null when the answer is not the shape this reader
     * knows, or when it marks no season. An answer with no Sprite of the marked
     * season reads as a season with no cards, which the screen says plainly.
     *
     * [season] is for a test or a caller that already holds the code. The app
     * passes nothing and lets the reply name its own season.
     */
    fun read(body: String, season: String? = null): SpriteSeason? {
        val root = runCatching { Json.mapOrNull(Json.parse(body)) }.getOrNull() ?: return null
        val entries = Json.listOrNull(root["data"]) ?: return null
        if (entries.isEmpty()) return null
        val filter = season ?: markedSeason(entries) ?: return null
        val cards = ArrayList<SpriteCard>()
        // The season's words come from the same reply, from the `released` text of
        // its own entries. Nothing is typed in, so a season the reply does not name
        // is said as `this season`.
        var label: String? = null
        for (raw in entries) {
            val entry = Json.mapOrNull(raw) ?: continue
            val code = Json.text(entry["season"])?.trim()
            if (!code.equals(filter, ignoreCase = true)) continue
            if (label == null) {
                label = Json.text(entry["released"])?.trim()?.takeIf { it.isNotEmpty() }
            }
            cards.add(card(entry) ?: continue)
        }
        val total = Numbers.int(root["count"]) ?: entries.size
        // The dex order is the service's own, and it does not depend on the
        // order the reply happens to use. A Sprite with no dex number goes last,
        // by name.
        cards.sortWith(compareBy({ it.dexNumber == 0 }, { it.dexNumber }, { it.name }))
        return SpriteSeason(cards = cards, replyTotal = total, seasonLabel = label)
    }

    private fun card(entry: Map<String, Any?>): SpriteCard? {
        val name = Json.text(entry["name"])?.trim().orEmpty()
        if (name.isEmpty()) return null
        val rarity = Json.text(Json.mapOrNull(entry["rarity"])?.get("displayValue"))?.trim().orEmpty()
        val description = Json.text(entry["description"])?.trim().orEmpty()
        val perk = Json.listOrNull(entry["perks"])?.firstOrNull()?.let { Json.mapOrNull(it) }
        val perkName = Json.text(perk?.get("name"))?.trim()?.takeIf { it.isNotEmpty() }
        val lastLevel = perk?.let { lastLevel(it) } ?: 0
        val variant = Json.listOrNull(entry["variants"])
            ?.mapNotNull { Json.mapOrNull(it) }
            ?.firstOrNull { Numbers.int(it["minInfiniteLevel"]) != null }
        val variantName = Json.text(variant?.get("name"))?.trim()?.takeIf { it.isNotEmpty() }
        val variantLevel = Numbers.int(variant?.get("minInfiniteLevel"))
        // No cost in the reply is a Sprite with an unknown cost, not a Sprite
        // that is dropped and not a Sprite that is free.
        val cost = Numbers.int(entry["summonCost"])
        return SpriteCard(
            name = name,
            dexNumber = Numbers.int(entry["dexNumber"]) ?: 0,
            rarity = rarity.ifEmpty { "Unknown rarity" },
            description = description,
            perkName = perkName,
            lastLevel = lastLevel,
            variantName = variantName,
            variantLevel = variantLevel,
            summonCost = cost,
            isStarter = entry["isStarter"] == true
        )
    }

    /** The highest level any stat of the perk reaches, or 0 when it lists none. */
    private fun lastLevel(perk: Map<String, Any?>): Int {
        var last = 0
        for (scaling in Json.listOrNull(perk["scaling"]).orEmpty()) {
            val levels = Json.listOrNull(Json.mapOrNull(scaling)?.get("levels")).orEmpty()
            for (level in levels) {
                val number = Numbers.int(Json.mapOrNull(level)?.get("level")) ?: continue
                if (number > last) last = number
            }
        }
        return last
    }
}

/**
 * The one call that reads the Sprite list, kept for the session.
 *
 * A failed call answers null and is not tried again in this session, so the
 * screen says one sentence instead of calling over and over.
 */
class SpriteCatalogApi(
    private val transport: PartyTransport,
    private val baseUrl: String = SpriteCatalog.DEFAULT_BASE_URL,
    /** Null means the reply names its own season. Never a typed-in code. */
    private val season: String? = null
) {

    private var cached: SpriteSeason? = null
    private var failed = false

    fun url(): String = baseUrl.trimEnd('/') + SpriteCatalog.PATH

    /** The list already read, without a call. */
    fun cached(): SpriteSeason? = cached

    /** The season's Sprites, or null when the call or the answer failed. */
    fun fetch(): SpriteSeason? {
        cached?.let { return it }
        if (failed) return null
        val response = try {
            transport.send(
                PartyRequest(
                    method = "GET",
                    url = url(),
                    // The same User-Agent every other call of this app sends.
                    headers = mapOf("User-Agent" to EpicUserAgent.VALUE),
                    body = null,
                    // The whole list is one big reply, so it is asked for gzipped.
                    gzip = true
                )
            )
        } catch (e: Exception) {
            failed = true
            return null
        }
        if (!response.isSuccess) {
            failed = true
            return null
        }
        val season = SpriteCatalog.read(response.body, season) ?: run {
            failed = true
            return null
        }
        cached = season
        return season
    }
}
