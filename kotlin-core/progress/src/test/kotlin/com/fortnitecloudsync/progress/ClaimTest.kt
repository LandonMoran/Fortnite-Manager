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
private fun profile(offers: String, stars: Int = 21, resourceStars: Int? = null): String {
    val resource = if (resourceStars == null) ""
    else """
  "star-guid":{"templateId":"AccountResource:AthenaBattleStar","itemId":"star-guid",
   "quantity":$resourceStars,"attributes":{}},"""
    return """
{"profileChanges":[{"changeType":"fullProfileUpdate","profile":{"_id":"$ACCOUNT",
 "stats":{"attributes":{"level":21,"xp":1200,"accountLevel":300,"season_num":44}},
 "items":{$resource
  "season-guid":{"templateId":"AthenaSeason:athenaseason44","itemId":"season-guid",
   "attributes":{"level":21,"currency_season_total":$stars,
    "purchased_offers":[$offers]}},
  "quest-guid":{"templateId":"Quest:Quest_S44_BP_BR_C1_04","itemId":"quest-guid",
   "attributes":{"quest_state":"Active","completion_Quest_S44_BP_BR_C1_04_obj0":1351}}
 }}}]}
"""
}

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
        val request = SeasonOffers.request(
            ACCOUNT,
            "eg1~token",
            SPRITE_FALLS,
            "AthenaSeason:athenaseason44",
            "corr-1",
            "ua"
        )

        assertEquals("POST", request.method)
        assertEquals(
            "https://fortnite-public-service-prod11.ol.epicgames.com/fortnite/api/game/v2/profile/" +
                ACCOUNT + "/client/ExchangeGameCurrencyForSeasonPassOffer?profileId=athena&rvn=-1",
            request.url
        )
        assertEquals("bearer eg1~token", request.headers["Authorization"])
        assertEquals("application/json", request.headers["Content-Type"])
        // The field that answers 400 validation_failed is not sent, and the
        // pass's season item template is sent as the Python reference sends it.
        assertEquals(
            """{"offerItemIdList":["$SPRITE_FALLS"],""" +
                """"seasonPassTemplateId":"AthenaSeason:athenaseason44","additionalData":{}}""",
            request.body
        )
        assertFalse(request.body!!.contains("\"offerId\""))
    }

    @Test
    fun the_pass_template_comes_from_the_profile_then_the_catalogue() {
        val withItem = AthenaProgress.parse(profile(ONE_OFFER))!!
        assertEquals(
            "AthenaSeason:athenaseason44",
            SeasonOffers.templateId(withItem, SeasonPassKind.BATTLE, 44)
        )
        assertEquals(
            "AthenaSeason:athenaseason44",
            SeasonOffers.templateId(null, SeasonPassKind.BATTLE, 44)
        )
        assertNull("another pass has no Battle Pass template",
            SeasonOffers.templateId(null, SeasonPassKind.LEGO, 8))
    }

    @Test
    fun the_stars_balance_comes_from_the_account_resource_item() {
        // The live profile has a stale season total and the real spendable
        // AccountResource balance. The balance is the one shown and spent.
        val both = AthenaProgress.parse(profile(ONE_OFFER, stars = 21, resourceStars = 19))!!
        assertEquals(19, SeasonOffers.stars(both))
        assertEquals(19, SeasonOffers.currency(both, SeasonPassKind.BATTLE))
        // A real zero is zero, not a fallback to the old total.
        val spent = AthenaProgress.parse(profile(ONE_OFFER, stars = 21, resourceStars = 0))!!
        assertEquals(0, SeasonOffers.stars(spent))
        // An older profile without the resource item still reads its season total.
        val old = AthenaProgress.parse(profile(ONE_OFFER, stars = 21))!!
        assertEquals(21, SeasonOffers.stars(old))
    }

    @Test
    fun a_prerequisite_refusal_says_to_claim_the_earlier_rewards_first() {
        assertEquals(
            "Epic would not claim it: not all prerequisites have been met. " +
                "Claim the earlier rewards on this page first.",
            ClaimText.refused("""{"errorCode":"x","errorMessage":"not all prerequisites have been met"}""")
        )
    }

    @Test
    fun a_claim_is_only_true_when_the_profile_holds_the_offer() {
        val before = AthenaProgress.parse(profile(NO_OFFERS))
        val after = AthenaProgress.parse(profile(ONE_OFFER))

        assertEquals("a 200 alone is not proof", false, SeasonOffers.claimed(before, SPRITE_FALLS))
        assertEquals(true, SeasonOffers.claimed(after, SPRITE_FALLS))
        // A profile that was never read is not a success and not a failure: it is
        // an unknown, so no sentence may say that nothing changed.
        assertNull(SeasonOffers.claimed(null, SPRITE_FALLS))
    }

    @Test
    fun another_offer_in_the_profile_is_not_this_claim() {
        val other = AthenaProgress.parse(profile("""{"offerId":"BBB6326649743C62BDBCD4868BA5C89B"}"""))

        assertEquals(false, SeasonOffers.claimed(other, SPRITE_FALLS))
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

        assertEquals(false, SeasonOffers.claimed(after, SPRITE_FALLS))
        assertEquals(
            "Epic did not show Sprite Falls as claimed. Nothing is changed.",
            ClaimText.unconfirmed("Sprite Falls")
        )
    }

    @Test
    fun a_claim_that_was_not_read_back_never_says_that_nothing_changed() {
        // The read-back after a 200 gave no profile, so the claim may have spent
        // his currency. This is the one sentence for it.
        assertEquals(
            "The claim was sent. I could not read your pass again, so I do not know if it went through.",
            ClaimText.result(null, "Sprite Falls", null, SeasonPassKind.BATTLE)
        )
        assertEquals(
            "The claim was sent. I could not read your pass again, so I do not know if it went through.",
            ClaimText.sentUnread()
        )
        assertFalse(ClaimText.sentUnread().contains("Nothing"))
        assertFalse(ClaimText.sentUnread().contains("not change"))
    }

    @Test
    fun a_claim_with_no_answer_is_not_called_a_refusal() {
        val noAnswer = ClaimText.noAnswer()

        assertTrue(noAnswer.contains("no answer"))
        assertTrue(noAnswer.contains("do not know if it went through"))
        assertFalse("a request that may have arrived was called a refusal", noAnswer.contains("would not"))
        assertFalse(noAnswer.contains("Nothing was claimed"))
    }

    @Test
    fun the_result_sentence_follows_the_read_back_only() {
        val after = AthenaProgress.parse(profile(ONE_OFFER))
        val before = AthenaProgress.parse(profile(NO_OFFERS))

        assertEquals(
            "Claimed Sprite Falls. 21 Battle Stars left.",
            ClaimText.result(SeasonOffers.claimed(after, SPRITE_FALLS), "Sprite Falls", 21, SeasonPassKind.BATTLE)
        )
        assertEquals(
            "Epic did not show Sprite Falls as claimed. Nothing is changed.",
            ClaimText.result(SeasonOffers.claimed(before, SPRITE_FALLS), "Sprite Falls", 21, SeasonPassKind.BATTLE)
        )
        assertEquals(
            ClaimText.sentUnread(),
            ClaimText.result(SeasonOffers.claimed(null, SPRITE_FALLS), "Sprite Falls", null, SeasonPassKind.BATTLE)
        )
    }

    @Test
    fun a_second_claim_while_one_runs_sends_nothing_and_says_so() {
        assertEquals(
            "A claim is already running. Wait for it to finish before you claim again.",
            ClaimText.claimBusy()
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
    fun an_unaffordable_battle_pass_reward_says_battle_stars_plural() {
        assertEquals(
            "You do not have enough Battle Stars for Heartbeat Wings. " +
                "It costs 25 Battle Stars and you have 21.",
            ClaimText.tooDear("Heartbeat Wings", 25, 21, SeasonPassKind.BATTLE)
        )
        assertFalse(
            "the Battle Pass sentence says one Battle Star",
            ClaimText.tooDear("Heartbeat Wings", 25, 21, SeasonPassKind.BATTLE)
                .contains("not have enough Battle Star ")
        )
    }

    @Test
    fun the_question_asks_once_and_says_yes() {
        assertEquals("Claim Sprite Falls? Say yes.", ClaimText.question("Sprite Falls"))
        assertNull(SeasonOffers.stars(AthenaProgress.parse("not json")))
    }
}
