package com.fortnitecloudsync.progress

import com.fortnitecloudsync.eosparties.EpicUserAgent
import com.fortnitecloudsync.eosparties.Json
import com.fortnitecloudsync.eosparties.PartyRequest
import com.fortnitecloudsync.eosparties.PartyTransport
import java.util.Locale

// Another pass he owns, such as LEGO Pass or Music Pass.
data class OwnedPass(
    val id: String,
    val name: String,
    val seasonName: String,
    val level: Int?,
    val maxLevel: Int?
)

/** The words the Passes screen says. */
object PassesText {

    fun level(value: Int): String = "Level $value"

    fun battleStars(count: Int): String =
        if (count == 1) "1 Battle Star" else "$count Battle Stars"

    /** `LEGO Pass, Winter Wishes, level 22 of 29`. */
    fun ownedPass(name: String, seasonName: String, level: Int, maxLevel: Int): String {
        val season = seasonName.trim()
        val where = if (season.isEmpty()) name else "$name, $season"
        return "$where, level $level of $maxLevel"
    }

    /** `Level 22 of 29`, and `Level 22` when no catalogue carries the cap. */
    fun levelOf(level: Int, max: Int?): String =
        if (max == null || max <= 0) level(level) else "Level $level of $max"

    /**
     * The currency a pass keeps on its own season item. The Battle Pass holds
     * Battle Stars; the LEGO Pass and the Music Pass hold a pass currency the
     * service names `JunoSeasonPassCurrency` and `MusicPassNote`. The service
     * ids are never read aloud.
     */
    fun passCurrency(count: Int, kind: SeasonPassKind): String = when (kind) {
        SeasonPassKind.BATTLE -> battleStars(count)
        else -> if (count == 1) "1 pass currency" else "$count pass currency"
    }

    /** `Battle Star` or `pass currency`: the unit inside a sentence. */
    fun currencyUnit(kind: SeasonPassKind): String =
        if (kind == SeasonPassKind.BATTLE) "Battle Star" else "pass currency"

    /**
     * The read-only ownership line. It is said only from a reply that carries
     * the flag, and a missing flag is said as missing, never guessed.
     */
    fun ownership(kind: SeasonPassKind, owned: Boolean?): String = when (owned) {
        true -> kind.spokenName + ": owned."
        false -> kind.spokenName + ": not owned."
        null -> kind.spokenName + ": ownership is not reported."
    }

    /** Said instead of rewards when this pass has no catalogue. */
    fun rewardsUnavailable(kind: SeasonPassKind): String =
        "Rewards for the " + kind.spokenName + " are not available."

    /** The one sentence that says why a pass has no claim button. */
    fun claimOff(kind: SeasonPassKind): String =
        "Claiming is off on the " + kind.spokenName +
            ". The claim is not proved for this pass."

    /** A reward's price: free, or its cost in its own currency. */
    fun price(cost: Int?, currency: String, isFree: Boolean, known: Boolean = true): String {
        if (isFree) return "free"
        // A reward whose cost the catalogue did not send is not free and not
        // priced: saying `free` there was the lie that made a tier claimable.
        if (!known || cost == null) return "The cost is not known"
        if (cost <= 0) return "free"
        val unit = when (currency) {
            "AthenaBattleStar" -> if (cost == 1) "Battle Star" else "Battle Stars"
            "JunoSeasonPassCurrency", "MusicPassNote" -> "pass currency"
            "" -> "units"
            else -> currency
        }
        return String.format(Locale.US, "%,d %s", cost, unit)
    }

    /** `free` or `not free`: the row says which, next to its price. */
    fun freeOrPaid(isFree: Boolean): String = if (isFree) "free" else "not free"

    /**
     * The description only when it adds words the name does not hold. A
     * description that repeats the name says nothing new, so it is not said.
     */
    fun description(name: String, description: String): String? {
        val text = description.trim()
        if (text.isEmpty()) return null
        val nameWords = words(name)
        val extra = words(text).filterNot { it in nameWords }
        return if (extra.isEmpty()) null else text
    }

    private fun words(value: String): Set<String> =
        value.lowercase(Locale.US)
            .split(Regex("[^\\p{L}\\p{N}]+"))
            .filter { it.isNotEmpty() }
            .toSet()
}

// One pass in the passes list.
data class OwnedSummary(
    val id: String,
    val name: String,
    val seasonName: String,
    val maxLevel: Int?,
    val seasonNumber: Int?
)

/**
 * The season pass payloads.
 *
 *   GET https://fnapi.osirion.gg/v1/season-passes/battle-pass?lang=en
 *   GET https://fnapi.osirion.gg/v1/season-passes/lego-pass?lang=en
 *   GET https://fnapi.osirion.gg/v1/season-passes/festival-pass?lang=en
 *   GET https://fnapi.osirion.gg/v1/season-passes?lang=en
 *
 * Every answer is kept for the session by the caller, so a row never makes a
 * call of its own.
 */
class SeasonPassPayload(
    private val transport: PartyTransport,
    private val baseUrl: String = DEFAULT_BASE_URL,
    private val userAgent: String = EpicUserAgent.VALUE
) {

    /** The catalogue route of one pass. Each name is proved live. */
    fun passUrl(kind: SeasonPassKind): String =
        baseUrl.trimEnd('/') + "/v1/season-passes/" + kind.route + "?lang=en"

    fun battlePassUrl(): String = passUrl(SeasonPassKind.BATTLE)

    fun listUrl(): String = baseUrl.trimEnd('/') + "/v1/season-passes?lang=en"

    /** One pass's catalogue, or null when its reply is not a catalogue. */
    fun pass(kind: SeasonPassKind): SeasonPass? =
        get(passUrl(kind))?.let { SeasonPassCatalogue.parse(it) }

    fun battlePass(): SeasonPass? = pass(SeasonPassKind.BATTLE)

    fun passes(): List<OwnedSummary> = get(listUrl())?.let { SeasonPasses.parsePassList(it) }.orEmpty()

    private fun get(url: String): String? {
        val response = try {
            transport.send(
                PartyRequest(
                    method = "GET",
                    url = url,
                    headers = mapOf(
                        "Accept" to "application/json",
                        "User-Agent" to userAgent
                    ),
                    body = null
                )
            )
        } catch (e: Exception) {
            return null
        }
        return if (response.isSuccess) response.body else null
    }

    companion object {
        const val DEFAULT_BASE_URL = "https://fnapi.osirion.gg"
    }
}

object SeasonPasses {

    /** Read the passes list. Entries without an id and a name are skipped. */
    fun parsePassList(body: String): List<OwnedSummary> {
        val root = runCatching { Json.parse(body) }.getOrNull()
        val entries = Json.listOrNull(root)
            ?: Json.mapOrNull(root)?.let { Json.listOrNull(it["seasonPasses"]) }
            ?: Json.mapOrNull(root)?.let { Json.listOrNull(it["passes"]) }
            ?: Json.mapOrNull(root)?.let { Json.listOrNull(it["items"]) }
        return entries.orEmpty().mapNotNull { raw ->
            val entry = Json.mapOrNull(raw) ?: return@mapNotNull null
            val id = Json.text(entry["modeId"]) ?: Json.text(entry["id"]) ?: Json.text(entry["passType"])
            val name = Json.text(entry["passName"]) ?: Json.text(entry["name"])
                ?: Json.text(entry["title"]) ?: Json.text(entry["seasonName"])
            if (id.isNullOrBlank() || name.isNullOrBlank()) return@mapNotNull null
            OwnedSummary(
                id = id,
                name = plainName(name),
                seasonName = Json.text(entry["seasonName"]).orEmpty(),
                maxLevel = Numbers.int(entry["maxLevel"]) ?: Numbers.int(entry["max_level"]),
                seasonNumber = Numbers.int(entry["seasonNumber"]) ?: Numbers.int(entry["number"])
            )
        }
    }

    /**
     * A pass he owns an item for. The athena item names the pass and its own
     * season: `AthenaSeason:junoseason08pass_seasonasset` is juno, season 8.
     * The level comes from that item, and the cap from the catalogue.
     */
    fun ownedPasses(
        summaries: List<OwnedSummary>,
        seasonItems: List<SeasonItem>
    ): List<OwnedPass> = summaries.mapNotNull { summary ->
        if (summary.id.equals("br", ignoreCase = true)) return@mapNotNull null
        val season = summary.seasonNumber ?: return@mapNotNull null
        val marker = String.format(Locale.US, "%02d", season)
        val item = seasonItems.firstOrNull { item ->
            item.templateId.lowercase(Locale.US).contains(summary.id.lowercase(Locale.US)) &&
                item.templateId.contains(marker)
        } ?: return@mapNotNull null
        val level = item.level ?: return@mapNotNull null
        OwnedPass(
            id = summary.id,
            name = summary.name,
            seasonName = summary.seasonName,
            level = level,
            maxLevel = summary.maxLevel
        )
    }

    /** `LEGO® Pass` reads as `LEGO Pass`: the mark is not a word he hears. */
    fun plainName(value: String): String =
        value.replace("®", "").replace("™", "").replace(Regex("\\s+"), " ").trim()
}
