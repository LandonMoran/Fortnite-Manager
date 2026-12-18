package com.fortnitecloudsync.progress

import com.fortnitecloudsync.eosparties.EpicUserAgent
import com.fortnitecloudsync.eosparties.Json
import com.fortnitecloudsync.eosparties.PartyRequest
import java.util.Locale
import java.util.UUID

/**
 * The one claim route, proved live on 2026-12-12.
 *
 *   POST .../fortnite/api/game/v2/profile/{accountId}/client/
 *        ExchangeGameCurrencyForSeasonPassOffer?profileId=athena&rvn=-1
 *   Authorization: bearer <token>
 *   Content-Type: application/json
 *   {"offerItemIdList":["<offerId>"],"seasonPassTemplateId":"<templateId>","additionalData":{}}
 *
 * The field name is `offerItemIdList`. An `offerId` field alone answers 400
 * `validation_failed`, so it is not used. `seasonPassTemplateId` names the
 * pass's own season item (`AthenaSeason:athenaseason44` for the Battle Pass),
 * as the Python reference sends it. Epic needs it to find the pass and check
 * its prerequisites.
 *
 * A claim is only a success when the profile read back afterwards holds the
 * offer id in the season item's `purchased_offers`. The 200 answer is not proof
 * by itself.
 */
object SeasonOffers {

    const val BASE_URL = "https://fortnite-public-service-prod11.ol.epicgames.com"

    private const val PATH = "/fortnite/api/game/v2/profile/"
    private const val CALL = "/client/ExchangeGameCurrencyForSeasonPassOffer?profileId=athena&rvn=-1"

    fun url(accountId: String): String = BASE_URL + PATH + accountId + CALL

    /** The body carries the offer list, the pass template and empty additional data. */
    fun body(offerId: String, seasonPassTemplateId: String): String = Json.write(
        linkedMapOf<String, Any?>(
            "offerItemIdList" to listOf(offerId),
            "seasonPassTemplateId" to seasonPassTemplateId,
            "additionalData" to emptyMap<String, Any?>()
        )
    )

    /**
     * The pass's season item template id: the profile's own `AthenaSeason:`
     * item first, then the season number from the catalogue for the Battle Pass.
     */
    fun templateId(
        progress: AthenaProgress?,
        kind: SeasonPassKind,
        seasonNumber: Int? = null
    ): String? {
        val fromProfile = progress?.seasonItem(kind)?.templateId
        if (!fromProfile.isNullOrBlank()) return fromProfile
        if (kind == SeasonPassKind.BATTLE && seasonNumber != null) {
            return "AthenaSeason:athenaseason$seasonNumber"
        }
        return null
    }

    fun request(
        accountId: String,
        bearer: String,
        offerId: String,
        seasonPassTemplateId: String,
        correlationId: String = UUID.randomUUID().toString(),
        userAgent: String = EpicUserAgent.VALUE
    ): PartyRequest = PartyRequest(
        method = "POST",
        url = url(accountId),
        headers = mapOf(
            "Authorization" to "bearer $bearer",
            "Accept" to "application/json",
            "Content-Type" to "application/json",
            "X-Epic-Correlation-ID" to correlationId,
            "User-Agent" to userAgent
        ),
        body = body(offerId, seasonPassTemplateId)
    )

    /**
     * True only when that pass's own season item holds this offer id in
     * `purchased_offers`. The compare ignores case, because the profile does not
     * promise the case the catalogue used.
     *
     * Null means the profile, or that pass's item, was not read. A claim that was
     * sent and then not read back is not a failure: it may have gone through, so
     * no caller may say that nothing changed.
     */
    fun claimed(progress: AthenaProgress?, kind: SeasonPassKind, offerId: String): Boolean? {
        val item = progress?.seasonItem(kind) ?: return null
        return item.purchasedOffers.any { it.equals(offerId, ignoreCase = true) }
    }

    /** The Battle Pass's own offers, for the Battle Pass rows. */
    fun claimed(progress: AthenaProgress?, offerId: String): Boolean? =
        claimed(progress, SeasonPassKind.BATTLE, offerId)

    /**
     * The currency that pass holds now, or null when the profile is unknown.
     * The spendable balance is the pass's AccountResource item; the season
     * item's `currency_season_total` is only the fallback for an older profile.
     */
    fun currency(progress: AthenaProgress?, kind: SeasonPassKind): Int? {
        val source = progress ?: return null
        return source.balance(kind.resourceTemplate)
            ?: source.seasonItem(kind)?.seasonTotal
    }

    /** The Battle Stars the profile holds now, or null when the profile is unknown. */
    fun stars(progress: AthenaProgress?): Int? = currency(progress, SeasonPassKind.BATTLE)

    /**
     * A reward he can afford: a free one always, a paid one only when the stars
     * the profile holds cover its cost. An unknown star count is never a yes.
     */
    fun affordable(reward: PassReward, stars: Int?): Boolean {
        if (reward.isFree) return true
        // A tier with no cost in the catalogue is never a free tier.
        val cost = reward.cost
        if (!reward.costKnown || cost == null) return false
        if (cost <= 0) return true
        val held = stars ?: return false
        return held >= cost
    }
}

/** Every sentence the rewards section and a claim say. */
object ClaimText {

    /** `1 Battle Star` or `21 Battle Stars`. */
    fun stars(count: Int): String =
        if (count == 1) "1 Battle Star" else "$count Battle Stars"

    fun freeReward(): String = "free reward"

    /** The spoken name of an unclaimed row. It says exactly what the tap does. */
    fun label(name: String, reward: PassReward, stars: Int?): String {
        val price = reward.cost
        return when {
            reward.freeForPlayer -> "Claim $name, ${freeReward()}."
            // A row whose cost is not known says so, and never prints a number.
            !reward.costKnown || price == null ->
                "$name. The cost is not known, so it cannot be claimed."
            else -> {
                val held = stars?.let { ", $it available" }.orEmpty()
                "Claim $name, ${stars(price)}$held."
            }
        }
    }

    /** Said when a tap on a tier whose cost the catalogue did not send arrives. */
    fun costUnknown(name: String): String =
        "The cost of $name is not known, so it cannot be claimed. Refresh your passes."

    /** The one question asked before a claim. */
    fun question(name: String): String = "Claim $name? Say yes."

    /** Said after the read-back shows the offer id in purchased_offers. */
    fun done(name: String, stars: Int?): String =
        if (stars == null) "Claimed $name." else "Claimed $name. ${stars(stars)} left."

    /** The same sentence with the currency of the pass that was claimed. */
    fun done(name: String, count: Int?, kind: SeasonPassKind): String =
        if (count == null) {
            "Claimed $name."
        } else {
            "Claimed $name. ${PassesText.passCurrency(count, kind)} left."
        }

    /**
     * Said when Epic answered but the read-back does not hold the offer id.
     *
     * Only a read-back that worked may say this. A claim that was not read back is
     * said by [sentUnread], because it may have spent his currency.
     */
    fun unconfirmed(name: String): String =
        "Epic did not show $name as claimed. Nothing is changed."

    /** Said when the claim was sent and the pass could not be read again. */
    fun sentUnread(): String =
        "The claim was sent. I could not read your pass again, so I do not know if it went through."

    /** Said when no answer came back at all, so the claim may have arrived. */
    fun noAnswer(): String =
        "Epic sent no answer to the claim, so I do not know if it went through. " +
            "Refresh your passes to see it."

    /** Said when a claim is already running, so a second press sends nothing. */
    fun claimBusy(): String =
        "A claim is already running. Wait for it to finish before you claim again."

    /**
     * The one sentence after a claim, from what the read-back said.
     *
     * `true` is the pass holding the offer, `false` is a pass that was read and
     * does not hold it, and null is a pass that was not read. Only the two answers
     * about a real reading may say that nothing changed.
     */
    fun result(confirmed: Boolean?, name: String, count: Int?, kind: SeasonPassKind): String =
        when (confirmed) {
            true -> done(name, count, kind)
            false -> unconfirmed(name)
            null -> sentUnread()
        }

    /** Said when a reward cannot be bought with the stars he holds. */
    fun tooDear(name: String, cost: Int, stars: Int): String =
        "You do not have enough Battle Stars for $name. It costs ${stars(cost)} and you have $stars."

    /** The same sentence with the currency of the pass on screen. */
    fun tooDear(name: String, cost: Int, held: Int, kind: SeasonPassKind): String {
        val unit = if (kind == SeasonPassKind.BATTLE) {
            "Battle Stars"
        } else {
            PassesText.currencyUnit(kind)
        }
        return "You do not have enough $unit for $name. " +
            "It costs ${PassesText.passCurrency(cost, kind)} and you have $held."
    }

    /**
     * Epic's refusal, in plain words. Its own `errorMessage` is used when it is
     * short and readable; the currency case gets its own sentence.
     */
    fun refused(body: String, kind: SeasonPassKind = SeasonPassKind.BATTLE): String {
        val text = body.lowercase(Locale.US)
        if (text.contains("prerequisite")) {
            return "Epic would not claim it: not all prerequisites have been met. " +
                "Claim the earlier rewards on this page first."
        }
        if (text.contains("not enough") || text.contains("not_enough") ||
            text.contains("insufficient") || text.contains("currency")
        ) {
            val unit = if (kind == SeasonPassKind.BATTLE) {
                "Battle Stars"
            } else {
                "pass currency"
            }
            return "Epic would not claim it: not enough " + unit + "."
        }
        val message = runCatching {
            com.fortnitecloudsync.eosparties.Json.mapOrNull(
                com.fortnitecloudsync.eosparties.Json.parse(body)
            )?.let { com.fortnitecloudsync.eosparties.Json.text(it["errorMessage"]) }
        }.getOrNull().orEmpty().trim()
        if (message.isEmpty() || message.length > 90) {
            return "Epic would not claim it. Nothing was claimed."
        }
        return "Epic would not claim it: " + message.trimEnd('.') + "."
    }
}
