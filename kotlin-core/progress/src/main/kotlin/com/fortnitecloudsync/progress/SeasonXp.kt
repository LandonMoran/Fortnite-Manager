package com.fortnitecloudsync.progress

import com.fortnitecloudsync.eosparties.Json
import java.util.Locale

/**
 * The season XP each quest pays.
 *
 *   GET https://fnapi.osirion.gg/v1/quests?lang=en
 *
 * A quest carries `rewards[]`. A season XP reward is
 * `grantedTemplateId: "AccountResource:athenaseasonalxp"` and its `quantity` is
 * the amount. The join key is the quest's own `id`, compared without case,
 * because a profile and this service do not promise the same case.
 *
 * The whole list is one call for the session. A failed call answers null, and
 * then no row says an amount: an amount is never guessed.
 */
class SeasonXpApi(
    private val transport: com.fortnitecloudsync.eosparties.PartyTransport,
    private val baseUrl: String = DEFAULT_BASE_URL,
    private val userAgent: String = com.fortnitecloudsync.eosparties.EpicUserAgent.VALUE
) {

    private var cache: Map<String, Int>? = null
    private var failed = false

    fun url(): String = baseUrl.trimEnd('/') + "/v1/quests?lang=en"

    /** template id in lower case -> season XP. Null when the call failed. */
    fun seasonXp(): Map<String, Int>? {
        cache?.let { return it }
        if (failed) return null
        val response = try {
            transport.send(
                com.fortnitecloudsync.eosparties.PartyRequest(
                    method = "GET",
                    url = url(),
                    headers = mapOf(
                        "Accept" to "application/json",
                        "User-Agent" to userAgent
                    ),
                    body = null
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
        val parsed = parse(response.body)
        if (parsed == null) {
            failed = true
            return null
        }
        cache = parsed
        return parsed
    }

    companion object {
        const val DEFAULT_BASE_URL = "https://fnapi.osirion.gg"

        /** The template id of the season XP reward. */
        const val XP_TEMPLATE = "AccountResource:athenaseasonalxp"

        /**
         * Read one answer: quest id in lower case -> the season XP it pays.
         * A quest with no XP reward is not in the map at all.
         */
        fun parse(body: String): Map<String, Int>? {
            val root = runCatching { Json.mapOrNull(Json.parse(body)) }.getOrNull() ?: return null
            val bundles = Json.listOrNull(root["questBundles"]) ?: return null
            val out = LinkedHashMap<String, Int>()
            for (bundle in bundles) {
                val bundleMap = Json.mapOrNull(bundle) ?: continue
                for (entry in Json.listOrNull(bundleMap["quests"]).orEmpty()) {
                    val quest = Json.mapOrNull(Json.mapOrNull(entry)?.get("quest")) ?: continue
                    val id = Json.text(quest["id"]).orEmpty()
                    if (id.isBlank()) continue
                    var xp = 0
                    for (reward in Json.listOrNull(quest["rewards"]).orEmpty()) {
                        val rewardMap = Json.mapOrNull(reward) ?: continue
                        val template = Json.text(rewardMap["grantedTemplateId"]).orEmpty()
                        if (!template.equals(XP_TEMPLATE, ignoreCase = true)) continue
                        val amount = Numbers.int(rewardMap["quantity"]) ?: continue
                        if (amount > 0) xp += amount
                    }
                    if (xp > 0) out[id.lowercase(Locale.US)] = xp
                }
            }
            return out
        }

        /**
         * The XP for one quest, or null when it pays none or is unknown.
         *
         * The profile writes `Quest:quest_s44_bp_br_c1_04`; the XP service
         * writes `Quest_S44_BP_BR_C1_04`. The prefix and the case are not part
         * of the quest, so both are removed before the join.
         */
        fun of(xp: Map<String, Int>?, templateId: String): Int? {
            if (xp == null) return null
            val bare = templateId
                .removePrefix("Quest:")
                .removePrefix("quest:")
                .lowercase(Locale.US)
            return xp[bare]?.takeIf { it > 0 }
                ?: xp[templateId.lowercase(Locale.US)]?.takeIf { it > 0 }
        }
    }
}

/** The words for a season XP amount, and for the one XP pool. */
object SeasonXpText {

    /** `10,000 XP`. The same XP source the app already uses for a quest. */
    fun amount(xp: Int): String = ProgressText.grouped(xp) + " XP"

    /**
     * Said once in the Battle Pass header. One XP pool fills every pass he owns,
     * and each pass stops at its own cap.
     */
    const val POOL = "One XP pool fills every pass you own, each up to its own cap."

    /** Said once when the XP list did not load. No amount is guessed. */
    const val FAILED = "Quest XP did not load, so the rows say no XP."
}
