package com.fortnitecloudsync.progress

import com.fortnitecloudsync.eosparties.Json
import java.util.Locale

// One quest in the athena profile.
//
// The profile keeps a quest as an ordinary item whose templateId starts
// `Quest:`. Its state and its progress are in the item's attributes:
// `quest_state`, one `completion_<objectiveId>` per objective, the
// `challenge_bundle_id` (the GUID of a ChallengeBundle item, never a template
// id), `bucket` and `expiry_time`.
//
// The number done is Epic's own. The number needed is not here: it comes from the
// quest text (see `QuestText.kt`).
data class QuestProgress(
    val templateId: String,
    val itemId: String,
    val state: String,
    /** objectiveId -> the number Epic stored as `completion_<objectiveId>`. */
    val completions: Map<String, Int>,
    val bundleGuid: String?,
    val bucket: String?,
    val expiry: String?
) {
    /** The quest name without its `Quest:` prefix, which its completion keys start with. */
    val questName: String get() = templateId.removePrefix("Quest:")

    /**
     * Only the completion keys that belong to this quest. An item can hold a key
     * that names another quest, and that value is not this quest's progress.
     *
     * The key must start with the quest name plus `_`, and the rest of the key is
     * one objective id token: `obj0`, or a named objective such as `tiltedtowers`.
     * A longer key that shares this prefix, such as `quest_s44_weekly_w02_q03_obj0`
     * for `quest_s44_weekly`, carries underscores for another quest and is not
     * this quest's progress.
     */
    fun ownCompletions(): Map<String, Int> {
        val prefix = questName + "_"
        return completions.filterKeys { key ->
            key.startsWith(prefix, ignoreCase = true) &&
                key.length > prefix.length &&
                !key.substring(prefix.length).contains('_')
        }
    }

    /** Every completion value of this quest added up. */
    val completed: Int get() = ownCompletions().values.sum()

    val claimed: Boolean get() = state.equals("Claimed", ignoreCase = true)

    val active: Boolean get() = state.equals("Active", ignoreCase = true)

    /** The bundle item this quest belongs to, when the profile holds that item. */
    fun bundleTemplate(bundles: Map<String, String>): String? =
        bundleGuid?.let { bundles[it] }
}

// One season asset item in the athena profile, such as
// `AthenaSeason:athenaseason44` or `AthenaSeason:junoseason08pass_seasonasset`.
data class SeasonItem(
    val templateId: String,
    val itemId: String,
    val level: Int?,
    val seasonTotal: Int?,
    val purchasedOffers: List<String>
) {
    val levelText: String get() = level?.let { "level $it" } ?: "level not shown"
}

/**
 * The athena profile, for the Progress screen: the season level and XP, the
 * account level, the season number and the quests.
 *
 * The XP here is XP inside the current level, not a season total. `book_level`
 * and `book_xp` are the same two numbers and are the ones the next-level line
 * reads, because a cost is checked against the Battle Pass level.
 */
class AthenaProgress(
    val level: Int?,
    val xp: Int?,
    /** The Battle Pass level, `book_level`. */
    val bookLevel: Int?,
    /** The XP inside that level, `book_xp`. */
    val bookXp: Int?,
    val accountLevel: Int?,
    val seasonNumber: Int?,
    val seasonWins: Int?,
    /** The tracked quests, as item GUIDs, in the profile's own order. */
    val trackedQuests: List<String>,
    val quests: List<QuestProgress>,
    /** ChallengeBundle GUID -> its template id, joined inside the same profile. */
    val bundles: Map<String, String>,
    /** `stats.attributes.book_purchased`: the Battle Pass was bought. Null when absent. */
    val bookPurchased: Boolean?,
    val seasonItems: List<SeasonItem>,
    /**
     * `AccountResource:` items by lower-case template id, summed by quantity.
     * The Battle Stars and other pass currencies balance lives here, not on the
     * season item.
     */
    val resources: Map<String, Int> = emptyMap()
) {

    /** The quantity of one AccountResource template, or null when absent. */
    fun balance(templateId: String): Int? =
        resources[templateId.lowercase(Locale.US)]

    /** The tracked quests first, then active by expiry, then everything else. */
    fun orderedQuests(): List<QuestProgress> {
        val tracked = trackedQuests.mapNotNull { guid -> quests.firstOrNull { it.itemId == guid } }
        val trackedIds = tracked.map { it.templateId }.toSet()
        val rest = quests.filter { it.templateId !in trackedIds }
        val activeTimed = rest
            .filter { it.active && !it.expiry.isNullOrBlank() }
            .sortedBy { it.expiry }
        val activeOpen = rest.filter { it.active && it.expiry.isNullOrBlank() }
        val others = rest.filter { !it.active }
        return tracked + activeTimed + activeOpen + others
    }

    /**
     * The one next-level line, or `""` when no remainder can be stated. The
     * arithmetic and the honesty checks live in `LevelXp`.
     */
    val nextLevelText: String get() = LevelXp.line(bookLevel, bookXp, seasonNumber)

    /** The season asset for the battle pass, when the profile holds it. */
    fun battlePassItem(): SeasonItem? = seasonItem(SeasonPassKind.BATTLE)

    /**
     * The one season item a pass keeps its level, its currency and its claimed
     * offers on. Each pass has its own template:
     *
     *   AthenaSeason:athenaseason44
     *   AthenaSeason:junoseason08pass_seasonasset
     *   AthenaSeason:musicpasss16_seasonasset
     */
    fun seasonItem(kind: SeasonPassKind): SeasonItem? =
        seasonItems.firstOrNull { kind.names(it.templateId) }

    /**
     * True when the profile says he owns this pass.
     *
     * Only `book_purchased` answers it, and only for the Battle Pass. The athena
     * profile carries no such flag for the LEGO Pass or the Music Pass, and this
     * app does not guess one: those passes answer null, which the screen says as
     * "ownership is not reported". Nothing here spends anything.
     */
    fun owned(kind: SeasonPassKind): Boolean? = when (kind) {
        SeasonPassKind.BATTLE -> bookPurchased
        else -> null
    }

    companion object {
        const val BATTLE_PASS_TEMPLATE = "athenaseason44"
        const val QUEST_PREFIX = "Quest:"
        const val BUNDLE_PREFIX = "ChallengeBundle:"
        const val SEASON_PREFIX = "AthenaSeason:"

        /** Read a QueryProfile answer on athena. */
        fun parse(text: String): AthenaProgress? {
            val root = runCatching { Json.mapOrNull(Json.parse(text)) }.getOrNull() ?: return null
            val changes = Json.listOrNull(root["profileChanges"]) ?: return null
            val profiles = changes.map { rawChange ->
                val change = Json.mapOrNull(rawChange) ?: return null
                Json.mapOrNull(change["profile"]) ?: return null
            }
            val profile = profiles.firstOrNull() ?: return null

            val stats = if (profile.containsKey("stats")) {
                Json.mapOrNull(profile["stats"]) ?: return null
            } else {
                null
            }
            val attributes = if (stats != null) {
                if (stats.containsKey("attributes")) {
                    Json.mapOrNull(stats["attributes"]) ?: return null
                } else {
                    emptyMap()
                }
            } else {
                emptyMap()
            }
            val season = if (attributes.containsKey("season")) {
                Json.mapOrNull(attributes["season"]) ?: return null
            } else {
                null
            }

            val quests = ArrayList<QuestProgress>()
            val bundles = LinkedHashMap<String, String>()
            val seasonItems = ArrayList<SeasonItem>()
            val resources = LinkedHashMap<String, Int>()

            // A profile with missing or non-map items is a failed read, not an
            // empty profile.
            val items = Json.mapOrNull(profile["items"]) ?: return null
            for ((guid, raw) in items) {
                val item = Json.mapOrNull(raw) ?: return null
                val templateId = Json.text(item["templateId"]) ?: return null
                val itemAttributes = if (item.containsKey("attributes")) {
                    Json.mapOrNull(item["attributes"]) ?: return null
                } else {
                    emptyMap()
                }
                val itemId = Json.text(item["itemId"]).orEmpty().ifBlank { guid }
                val templateKey = templateId.lowercase(Locale.US)

                when {
                    templateKey.startsWith("accountresource:") -> {
                        val amount = Numbers.int(item["quantity"])
                        if (amount != null && amount >= 0) {
                            resources[templateKey] = (resources[templateKey] ?: 0) + amount
                        }
                    }
                    templateId.startsWith(QUEST_PREFIX) -> quests.add(
                        QuestProgress(
                            templateId = templateId,
                            itemId = itemId,
                            state = Json.text(itemAttributes["quest_state"]).orEmpty(),
                            completions = completionsIn(itemAttributes),
                            bundleGuid = Json.text(itemAttributes["challenge_bundle_id"]),
                            bucket = Json.text(itemAttributes["bucket"]),
                            expiry = Json.text(itemAttributes["expiry_time"])
                        )
                    )

                    templateId.startsWith(BUNDLE_PREFIX) -> bundles[guid] = templateId
                    templateId.startsWith(SEASON_PREFIX) -> seasonItems.add(
                        SeasonItem(
                            templateId = templateId,
                            itemId = itemId,
                            level = Numbers.int(itemAttributes["level"]),
                            seasonTotal = Numbers.int(itemAttributes["currency_season_total"]),
                            purchasedOffers = if (itemAttributes.containsKey("purchased_offers")) {
                                val rawOffers = Json.listOrNull(itemAttributes["purchased_offers"])
                                    ?: return null
                                rawOffers.map { offer ->
                                    val offerMap = Json.mapOrNull(offer) ?: return null
                                    Json.text(offerMap["offerId"])?.takeIf { it.isNotBlank() }
                                        ?: return null
                                }
                            } else {
                                emptyList()
                            }
                        )
                    )
                }
            }

            return AthenaProgress(
                level = Numbers.int(attributes["level"]),
                xp = Numbers.int(attributes["xp"]),
                bookLevel = Numbers.int(attributes["book_level"]),
                bookXp = Numbers.int(attributes["book_xp"]),
                accountLevel = Numbers.int(attributes["accountLevel"]),
                seasonNumber = Numbers.int(attributes["season_num"]),
                seasonWins = season?.let { Numbers.int(it["numWins"]) },
                trackedQuests = if (attributes.containsKey("tracked_quests")) {
                    val rawTracked = Json.listOrNull(attributes["tracked_quests"])
                        ?: return null
                    rawTracked.map { Json.text(it) ?: return null }
                } else {
                    emptyList()
                },
                quests = quests,
                bundles = bundles,
                bookPurchased = Numbers.flag(attributes["book_purchased"]),
                seasonItems = seasonItems,
                resources = resources
            )
        }

        /** Every `completion_<objectiveId>` attribute, with its objective id. */
        fun completionsIn(itemAttributes: Map<String, Any?>): Map<String, Int> {
            val out = LinkedHashMap<String, Int>()
            for ((key, value) in itemAttributes) {
                if (!key.startsWith("completion_")) continue
                val amount = Numbers.int(value) ?: continue
                out[key.removePrefix("completion_")] = amount
            }
            return out
        }
    }
}

/** Every line the Progress screen says. One place, so the tests can read them. */
object ProgressText {
    fun level(value: Int): String = "Level $value"

    fun xp(value: Int): String = "${grouped(value)} XP"

    fun accountLevel(value: Int): String = "Account level ${grouped(value)}"

    fun season(value: Int): String = "Season $value"

    fun wins(value: Int): String = "Wins this season: $value"

    /** `3` completions of `1` -> `3 of 1`. The two numbers are Epic's own. */
    fun progress(completed: Int, count: Int): String = "$completed of $count"

    /** Said when no reply carries the number a progress line needs. */
    const val NOT_AVAILABLE = "progress not available"

    /** Said when the quest is finished. */
    const val DONE = "done"

    fun grouped(value: Int): String = String.format(Locale.US, "%,d", value)
}

// The JSON reader answers whole numbers as Long, so one place turns them into Int.
internal object Numbers {
    fun int(value: Any?): Int? = when (value) {
        is Int -> value
        is Long -> if (value in Int.MIN_VALUE.toLong()..Int.MAX_VALUE.toLong()) value.toInt() else null
        is Double -> if (value.isFinite() && value % 1.0 == 0.0 &&
            value >= Int.MIN_VALUE.toDouble() && value <= Int.MAX_VALUE.toDouble()
        ) value.toInt() else null
        is String -> value.trim().toIntOrNull()
        else -> null
    }

    /** A flag as Epic stores it: a JSON boolean, `"true"`, or a number. */
    fun flag(value: Any?): Boolean? = when (value) {
        is Boolean -> value
        is Long -> value != 0L
        is Int -> value != 0
        is String -> when (value.trim().lowercase(Locale.US)) {
            "true", "1" -> true
            "false", "0" -> false
            else -> null
        }
        else -> null
    }
}
