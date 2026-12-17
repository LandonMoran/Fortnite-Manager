package com.fortnitecloudsync.progress

import kotlinx.datetime.Clock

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
    private val userAgent: String = com.fortnitecloudsync.eosparties.EpicUserAgent.VALUE,
    private val nowMs: () -> Long = { Clock.System.now().toEpochMilliseconds() }
) {

    private var cache: Map<String, Int>? = null

    /** When the last call failed, so a later call tries again. 0 means no failure. */
    private var failedAtMs = 0L

    fun url(): String = baseUrl.trimEnd('/') + "/v1/quests?lang=en"

    /** template id in lower case -> season XP. Null when the call failed. */
    fun seasonXp(): Map<String, Int>? {
        cache?.let { return it }
        // One failure is not for ever: after a short wait the next read tries
        // again, so a lost connection at start does not silence every row.
        if (failedAtMs != 0L && nowMs() - failedAtMs in 0 until RETRY_AFTER_MS) {
            return null
        }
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
            failedAtMs = nowMs()
            return null
        }
        if (!response.isSuccess) {
            failedAtMs = nowMs()
            return null
        }
        val parsed = parse(response.body)
        if (parsed == null) {
            failedAtMs = nowMs()
            return null
        }
        cache = parsed
        failedAtMs = 0L
        return parsed
    }

    companion object {
        const val DEFAULT_BASE_URL = "https://fnapi.osirion.gg"

        /** A failed XP read is tried again after this long. */
        const val RETRY_AFTER_MS = 60_000L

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
            var parsedAny = false
            for (bundle in bundles) {
                // Any malformed bundle, quest or reward entry fails the whole answer.
                val bundleMap = Json.mapOrNull(bundle) ?: return null
                val entries = if (bundleMap.containsKey("quests")) {
                    Json.listOrNull(bundleMap["quests"]) ?: return null
                } else {
                    emptyList()
                }
                for (entry in entries) {
                    val entryMap = Json.mapOrNull(entry) ?: return null
                    val quest = Json.mapOrNull(entryMap.get("quest")) ?: return null
                    val id = Json.text(quest["id"]).orEmpty()
                    if (id.isBlank()) return null
                    parsedAny = true
                    var xp = 0
                    val rewards = if (quest.containsKey("rewards")) {
                        Json.listOrNull(quest["rewards"]) ?: return null
                    } else {
                        emptyList()
                    }
                    for (reward in rewards) {
                        val rewardMap = Json.mapOrNull(reward) ?: return null
                        val template = if (rewardMap.containsKey("grantedTemplateId")) {
                            Json.text(rewardMap["grantedTemplateId"]) ?: return null
                        } else {
                            ""
                        }
                        if (!template.equals(XP_TEMPLATE, ignoreCase = true)) continue
                        val amount = Numbers.int(rewardMap["quantity"]) ?: return null
                        if (amount > 0) xp += amount
                    }
                    if (xp > 0) out[id.lowercase(Locale.US)] = xp
                }
            }
            // A non-empty bundle list with no readable quest is a failed answer,
            // not an empty XP map cached as success.
            if (bundles.isNotEmpty() && !parsedAny) return null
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
