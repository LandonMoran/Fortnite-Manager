package com.fortnitecloudsync.progress

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val ACCOUNT = "0123456789abcdef0123456789abcdef"

// The offer claimed live at 17:58 on 2026-12-12: Sprite Falls, a free reward.
private const val SPRITE_FALLS = "9FA9A3E8413D1958E88106B5A23BB4C0"

// The profile read back after that claim, trimmed: the offer id is in the season
// item's purchased_offers and the star total is still 21, so a free reward costs
// no Battle Star.
private fun profile(offers: String, stars: Int = 21): String = """
{"profileChanges":[{"changeType":"fullProfileUpdate","profile":{"_id":"$ACCOUNT",
 "stats":{"attributes":{"level":21,"xp":1200,"accountLevel":300,"season_num":44}},
 "items":{
  "season-guid":{"templateId":"AthenaSeason:athenaseason44","itemId":"season-guid",
   "attributes":{"level":21,"currency_season_total":$stars,
    "purchased_offers":[$offers]}},
  "quest-guid":{"templateId":"Quest:Quest_S44_BP_BR_C1_04","itemId":"quest-guid",
   "attributes":{"quest_state":"Active","completion_Quest_S44_BP_BR_C1_04_obj0":1351}}
 }}}]}
"""

private const val NO_OFFERS = ""

private const val ONE_OFFER =
    """{"offerId":"$SPRITE_FALLS","purchaseDate":"2026-12-12T21:58:00.000Z"}"""

// Epic's own error body for a refused claim.
private const val REFUSED_STARS =
    """{"errorCode":"errors.com.epicgames.modules.gamesubcatalog.not_enough_currency",""" +
        """"errorMessage":"You do not have enough currency.","numericErrorCode":1060}"""

class ClaimTest {

    private val reward = PassReward(
        offerId = SPRITE_FALLS,
        currency = "AthenaBattleStar",
        cost = 1,
        isFree = true,
        itemName = "Sprite Falls",
        itemDescription = "Sprite screen.",
        itemType = "Loading Screen",
        setName = "Sprite Keeper",
        templateId = "AthenaLoadingScreen:LoadingScreen_SpriteFalls",
        claimed = false
    )

    @Test
    fun the_claim_request_is_the_one_proved_live() {
        val request = SeasonOffers.request(ACCOUNT, "eg1~token", SPRITE_FALLS, "corr-1", "ua")

        assertEquals("POST", request.method)
        assertEquals(
            "https://fortnite-public-service-prod11.ol.epicgames.com/fortnite/api/game/v2/profile/" +
                ACCOUNT + "/client/ExchangeGameCurrencyForSeasonPassOffer?profileId=athena&rvn=-1",
            request.url
        )
        assertEquals("bearer eg1~token", request.headers["Authorization"])
        assertEquals("application/json", request.headers["Content-Type"])
        // The field that answers 400 validation_failed is not sent.
        assertEquals("""{"offerItemIdList":["$SPRITE_FALLS"]}""", request.body)
        assertFalse(request.body!!.contains("\"offerId\""))
    }

    @Test
    fun a_claim_is_only_true_when_the_profile_holds_the_offer() {
        val before = AthenaProgress.parse(profile(NO_OFFERS))
        val after = AthenaProgress.parse(profile(ONE_OFFER))

        assertFalse("a 200 alone is not proof", SeasonOffers.claimed(before, SPRITE_FALLS))
        assertTrue(SeasonOffers.claimed(after, SPRITE_FALLS))
        // A profile that was never read is not a success either.
        assertFalse(SeasonOffers.claimed(null, SPRITE_FALLS))
    }

    @Test
    fun another_offer_in_the_profile_is_not_this_claim() {
        val other = AthenaProgress.parse(profile("""{"offerId":"BBB6326649743C62BDBCD4868BA5C89B"}"""))

        assertFalse(SeasonOffers.claimed(other, SPRITE_FALLS))
        assertEquals(21, SeasonOffers.stars(other))
    }

    @Test
    fun the_done_sentence_names_the_stars_left() {
        val after = AthenaProgress.parse(profile(ONE_OFFER))

        assertEquals("Claimed Sprite Falls. 21 Battle Stars left.", ClaimText.done("Sprite Falls", 21))
        assertEquals("Claimed Sprite Falls. 1 Battle Star left.", ClaimText.done("Sprite Falls", 1))
        assertEquals(21, SeasonOffers.stars(after))
    }

    @Test
    fun a_refusal_from_epic_is_spoken_plainly() {
        assertEquals(
            "Epic would not claim it: not enough Battle Stars.",
            ClaimText.refused(REFUSED_STARS)
        )
        assertEquals(
            "Epic would not claim it: That offer is not in this pass.",
            ClaimText.refused("""{"errorCode":"x","errorMessage":"That offer is not in this pass."}""")
        )
        assertEquals("Epic would not claim it. Nothing was claimed.", ClaimText.refused("not json"))
    }

    @Test
    fun a_claim_that_is_not_confirmed_is_not_reported_as_done() {
        val after = AthenaProgress.parse(profile(NO_OFFERS))

        assertFalse(SeasonOffers.claimed(after, SPRITE_FALLS))
        assertEquals(
            "Epic did not show Sprite Falls as claimed. Nothing is changed.",
            ClaimText.unconfirmed("Sprite Falls")
        )
    }

    @Test
    fun a_reward_he_cannot_afford_is_never_claimed() {
        val dear = reward.copy(cost = 25, isFree = false)

        assertTrue(SeasonOffers.affordable(reward, 21))
        assertFalse(SeasonOffers.affordable(dear, 21))
        assertFalse("an unknown star count is never a yes", SeasonOffers.affordable(dear, null))
        assertEquals(
            "You do not have enough Battle Stars for Heartbeat Wings. " +
                "It costs 25 Battle Stars and you have 21.",
            ClaimText.tooDear("Heartbeat Wings", 25, 21)
        )
    }

    @Test
    fun the_question_asks_once_and_says_yes() {
        assertEquals("Claim Sprite Falls? Say yes.", ClaimText.question("Sprite Falls"))
        assertNull(SeasonOffers.stars(AthenaProgress.parse("not json")))
    }
}
