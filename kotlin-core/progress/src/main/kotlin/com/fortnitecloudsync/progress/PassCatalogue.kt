package com.fortnitecloudsync.progress

import com.fortnitecloudsync.eosparties.Json
import java.util.Locale

// One reward in a season pass, as the catalogue sends it: an offer with its
// price, and the item it gives.
data class PassReward(
    val offerId: String,
    val currency: String,
    /** The price, or null when the catalogue sent none. Null is never a zero. */
    val cost: Int?,
    val isFree: Boolean,
    val itemName: String,
    val itemDescription: String,
    /** The item kind as the catalogue names it, for example `Outfit` or `Wrap`. */
    val itemType: String,
    val setName: String,
    val templateId: String,
    /** True when the profile's purchased_offers holds this offer id. */
    val claimed: Boolean,
    /**
     * False when the catalogue sent no cost for a paid reward.
     *
     * A missing cost is not a zero: a made-up zero made a paid tier look free,
     * and a claim on it either spent currency he had not agreed to or was
     * refused by Epic after the app had said it was free. Such a reward is never
     * free and never claimable.
     */
    val costKnown: Boolean = true
) {
    /** A free reward, or one the catalogue priced at nothing, costs nothing. */
    val freeForPlayer: Boolean get() = isFree || (costKnown && cost != null && cost <= 0)
}

// One group of rewards. The catalogue groups its rewards by set, and each
// category holds its own pages; the pages are flattened here, in their order.
data class PassCategory(
    val id: String,
    val title: String,
    val rewards: List<PassReward>
)

data class SeasonPass(
    val seasonName: String,
    val seasonNumber: Int?,
    val maxLevel: Int?,
    val categories: List<PassCategory>
) {
    val rewardCount: Int get() = categories.sumOf { it.rewards.size }

    /** Every reward, in catalogue order. */
    fun allRewards(): List<PassReward> = categories.flatMap { it.rewards }

    /**
     * The same pass with the profile's claimed offers marked. The compare ignores
     * case, because a profile and the catalogue do not promise the same case.
     */
    fun withClaimed(offerIds: Set<String>): SeasonPass {
        val wanted = offerIds.map { it.lowercase(Locale.US) }.toSet()
        return copy(
            categories = categories.map { category ->
                category.copy(rewards = category.rewards.map { reward ->
                    reward.copy(claimed = wanted.contains(reward.offerId.lowercase(Locale.US)))
                })
            }
        )
    }
}

/**
 * The Battle Pass catalogue.
 *
 *   GET https://fnapi.osirion.gg/v1/season-passes/battle-pass?lang=en
 *
 * The answer is `seasonPass.categories[].pages[].entries[]`. An entry that is a
 * reward holds `offer` and `rewards[].item`. `offer.id` is the key the athena
 * profile uses in `attributes.purchased_offers`, so a claim is read back by that
 * id and by nothing else.
 *
 * The claimed flag never comes from this payload.
 */
object SeasonPassCatalogue {

    fun parse(body: String): SeasonPass? {
        val root = runCatching { Json.mapOrNull(Json.parse(body)) }.getOrNull() ?: return null
        val pass = Json.mapOrNull(root["seasonPass"]) ?: root
        val categoryList = if (!pass.containsKey("categories")) emptyList()
            else Json.listOrNull(pass["categories"]) ?: return null
        val categories = ArrayList<PassCategory>()
        categoryList.forEachIndexed { index, raw ->
            val category = Json.mapOrNull(raw) ?: return null
            val pageList = if (!category.containsKey("pages")) emptyList()
                else Json.listOrNull(category["pages"]) ?: return null
            val rewards = ArrayList<PassReward>()
            for (page in pageList) {
                val pageMap = Json.mapOrNull(page) ?: return null
                val entries = if (!pageMap.containsKey("entries")) emptyList()
                    else Json.listOrNull(pageMap["entries"]) ?: return null
                for (entry in entries) {
                    val entryMap = Json.mapOrNull(entry) ?: return null
                    val type = if (entryMap["type"] == null) {
                        ""
                    } else {
                        Json.text(entryMap["type"])?.takeIf { it.isNotBlank() } ?: return null
                    }
                    if (type.isNotBlank() && !type.equals("Reward", ignoreCase = true)) continue
                    val parsedReward = reward(entryMap) ?: return null
                    rewards.add(parsedReward)
                }
            }
            if (rewards.isEmpty()) return@forEachIndexed
            categories.add(
                PassCategory(
                    id = Json.text(category["id"]).orEmpty(),
                    title = Json.text(category["title"]).orEmpty()
                        .ifBlank { "Category ${index + 1}" },
                    rewards = rewards
                )
            )
        }
        if (categories.isEmpty()) return null
        return SeasonPass(
            seasonName = Json.text(pass["seasonName"]).orEmpty(),
            seasonNumber = Numbers.int(pass["seasonNumber"]),
            maxLevel = Numbers.int(pass["maxLevel"]),
            categories = categories
        )
    }

    private fun reward(entry: Map<String, Any?>): PassReward? {
        // A JSON null in a map field is absent, not malformed. Only a non-null
        // value of the wrong shape fails the reward, because a live null (such
        // as the hidden giftbox item) used to drop the whole pass.
        val offer = if (entry["offer"] == null) emptyMap()
            else Json.mapOrNull(entry["offer"]) ?: return null
        val offerId = Json.text(offer["id"])?.takeIf { it.isNotBlank() } ?: return null
        val wrappers = if (entry["rewards"] == null) emptyList()
            else {
                val list = Json.listOrNull(entry["rewards"]) ?: return null
                list.map { wrapper ->
                    if (wrapper == null) emptyMap() else Json.mapOrNull(wrapper) ?: return null
                }
            }
        var item: Map<String, Any?>? = null
        for (wrapper in wrappers) {
            if (wrapper["item"] == null) continue
            val parsed = Json.mapOrNull(wrapper["item"]) ?: return null
            if (item == null) item = parsed
        }
        if (entry["item"] != null) {
            val parsed = Json.mapOrNull(entry["item"]) ?: return null
            if (item == null) item = parsed
        }
        val chosenItem = item ?: emptyMap()
        val itemType = if (chosenItem["type"] == null) emptyMap()
            else Json.mapOrNull(chosenItem["type"]) ?: return null
        val set = if (chosenItem["set"] == null) emptyMap()
            else Json.mapOrNull(chosenItem["set"]) ?: return null
        val cost = Numbers.int(offer["cost"])
        return PassReward(
            offerId = offerId,
            currency = Json.text(offer["currency"]).orEmpty(),
            // A missing cost stays missing: it is never stored as 0, and every
            // row checks costKnown before it prints a cost.
            cost = cost,
            // The flag is a JSON boolean in most replies, and a number or a word
            // in some, so it is read the way the profile reads its own flags.
            isFree = Numbers.flag(offer["isFreeReward"]) == true,
            itemName = Json.text(chosenItem["name"]).orEmpty(),
            itemDescription = Json.text(chosenItem["description"]).orEmpty(),
            itemType = Json.text(itemType["name"]).orEmpty(),
            setName = Json.text(set["name"]).orEmpty(),
            templateId = Json.text(itemType["template"]).orEmpty(),
            claimed = false,
            costKnown = cost != null
        )
    }
}
