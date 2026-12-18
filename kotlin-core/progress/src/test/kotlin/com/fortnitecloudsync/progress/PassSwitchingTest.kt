package com.fortnitecloudsync.progress

import com.fortnitecloudsync.eosparties.PartyRequest
import com.fortnitecloudsync.eosparties.PartyResponse
import com.fortnitecloudsync.eosparties.PartyTransport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// The live LEGO Pass reply on 2026-12-12, trimmed to the first three entries of
// its one category. `JunoSeason08PassCategory1` is the category the service sends.
private const val LEGO = """
{"success":true,"seasonPass":{"modeId":"juno","passName":"LEGO® Pass","seasonName":"Winter Wishes",
 "seasonNumber":8,"minLevel":1,"maxLevel":29,"price":1000,"bundlePrice":null,"levelPrice":150,
 "categories":[{"id":"JunoSeason08PassCategory1","title":"LEGO® Pass","subTitle":"Rewards","pages":[
  {"id":"JunoSeason08PassCategory1Page1","entries":[
   {"type":"Reward","tileSize":"Size_2_x_1","offer":{"id":"B32692A6442C74AA7EF50FB351E03CC5",
     "currency":"JunoSeasonPassCurrency","cost":0,"isFreeReward":false},
    "rewards":[{"item":{"id":"Character_FunkyBear","name":"Hoppy Team Racer",
     "description":"A hare-raising speedster.","type":{"id":"character","template":"AthenaCharacter","name":"Outfit"}}}]},
   {"type":"Reward","tileSize":"Size_1_x_1","offer":{"id":"E6AA8AC54C69C2E6411E52877F020137",
     "currency":"JunoSeasonPassCurrency","cost":2,"isFreeReward":false},
    "rewards":[{"item":{"id":"JBPID_SDGH_SnowflakeLounge","name":"Bricksickle Den","description":null,
     "type":{"id":"junobuildingprop","template":"JunoBuildingProp","name":"Decor"}}}]},
   {"type":"Reward","tileSize":"Size_1_x_1","offer":{"id":"01FC5C684C625138E455A5AC1E5CE0D3",
     "currency":"JunoSeasonPassCurrency","cost":2,"isFreeReward":true},
    "rewards":[{"item":{"id":"JBPID_SDGH_Bathroom","name":"Jolly Holly Powder Room","description":null,
     "type":{"id":"junobuildingprop","template":"JunoBuildingProp","name":"Decor"}}}]}
  ]}
 ]}]}}
"""

// The live Music Pass reply on 2026-12-12, trimmed to the first three entries.
private const val MUSIC = """
{"success":true,"seasonPass":{"modeId":"music","passName":"Music Pass","seasonName":"TwinDrill Diva",
 "seasonNumber":16,"minLevel":1,"maxLevel":29,"price":1000,"bundlePrice":null,"levelPrice":150,
 "categories":[{"id":"MusicPassS16_Category","title":"Music Pass","subTitle":"Rewards","pages":[
  {"id":"MusicPassS16_Page1","entries":[
   {"type":"Reward","tileSize":"Size_2_x_1","offer":{"id":"A6227D554106701B9F8F77B0B00D4451",
     "currency":"MusicPassNote","cost":0,"isFreeReward":false},
    "rewards":[{"item":{"id":"Character_CactusBait","name":"Kasane Teto",
     "description":"Your favorite chimera on the mic!",
     "type":{"id":"character","template":"AthenaCharacter","name":"Outfit"},
     "set":{"id":"DapperGiant","name":"Teto's Here!","partOf":"Part of the Teto's Here! set."}}}]},
   {"type":"Reward","tileSize":"Size_1_x_1","offer":{"id":"3B96BE6B450C1389FFEFBDAB814D5D91",
     "currency":"MusicPassNote","cost":2,"isFreeReward":false},
    "rewards":[{"item":{"id":"Backpack_CactusBait","name":"Pearto",
     "description":"Why is it? Where did it come from? … Nobody knows, but it's Pearto.",
     "type":{"id":"backpack","template":"AthenaBackpack","name":"Back Bling"},
     "set":{"id":"DapperGiant","name":"Teto's Here!","partOf":"Part of the Teto's Here! set."}}}]},
   {"type":"Reward","tileSize":"Size_1_x_1","offer":{"id":"F404F1A74331E3C750636A835ADE22EE",
     "currency":"MusicPassNote","cost":2,"isFreeReward":false},
    "rewards":[{"item":{"id":"Spray_S43MP","name":"Teto's Ready","description":"Leave your mark.",
     "type":{"id":"spray","template":"AthenaDance","name":"Spray"},
     "set":{"id":"DapperGiant","name":"Teto's Here!","partOf":"Part of the Teto's Here! set."}}}]}
  ]}
 ]}]}}
"""

// The three season items the athena profile holds, in the shape Epic sends them.
// The levels, the currencies and the claimed offer are the numbers this chat
// works with: Battle Pass level 21 with 21 Battle Stars, LEGO Pass level 22 with
// 3 pass currency, Music Pass level 29 with 5.
private const val PROFILE = """
{"profileChanges":[{"profile":{
 "stats":{"attributes":{"level":21,"xp":1200,"accountLevel":300,"season_num":44,"book_purchased":true}},
 "items":{
  "season-guid":{"templateId":"AthenaSeason:athenaseason44","itemId":"season-guid",
   "attributes":{"level":21,"currency_season_total":21,
    "purchased_offers":[{"offerId":"5B20A4B64DB0CA24180F9FB95EEE4D0B"}]}},
  "leg-guid":{"templateId":"AthenaSeason:junoseason08pass_seasonasset","itemId":"leg-guid",
   "attributes":{"level":22,"currency_season_total":3,
    "purchased_offers":[{"offerId":"B32692A6442C74AA7EF50FB351E03CC5"}]}},
  "music-guid":{"templateId":"AthenaSeason:musicpasss16_seasonasset","itemId":"music-guid",
   "attributes":{"level":29,"currency_season_total":5}}
 }}}]}
"""

// Epic's own error body for a refused claim, the body the Battle Pass claim got.
private const val REFUSED_CURRENCY =
    """{"errorCode":"errors.com.epicgames.modules.gamesubcatalog.not_enough_currency",""" +
        """"errorMessage":"You do not have enough currency.","numericErrorCode":1060}"""

private const val ACCOUNT = "0123456789abcdef0123456789abcdef"

private const val OFFER_CALL =
    "/client/ExchangeGameCurrencyForSeasonPassOffer?profileId=athena&rvn=-1"

class PassSwitchingTest {

    private val progress = AthenaProgress.parse(PROFILE)!!
    private val payload = SeasonPassPayload(NoCallTransport())

    private class NoCallTransport : PartyTransport {
        override fun send(request: PartyRequest): PartyResponse =
            error("this test sends nothing")
    }

    @Test
    fun each_pass_has_its_own_catalogue_route_and_the_proved_names_are_used() {
        assertEquals(
            "https://fnapi.osirion.gg/v1/season-passes/battle-pass?lang=en",
            payload.passUrl(SeasonPassKind.BATTLE)
        )
        assertEquals(
            "https://fnapi.osirion.gg/v1/season-passes/lego-pass?lang=en",
            payload.passUrl(SeasonPassKind.LEGO)
        )
        assertEquals(
            "https://fnapi.osirion.gg/v1/season-passes/festival-pass?lang=en",
            payload.passUrl(SeasonPassKind.MUSIC)
        )
    }

    @Test
    fun the_lego_pass_reply_is_its_own_catalogue() {
        val lego = SeasonPassCatalogue.parse(LEGO)!!

        assertEquals("Winter Wishes", lego.seasonName)
        assertEquals(8, lego.seasonNumber)
        assertEquals(29, lego.maxLevel)
        assertEquals(3, lego.rewardCount)
        // `LEGO® Pass` is said as `LEGO Pass`: the mark is not a word.
        assertEquals("LEGO Pass", SeasonPasses.plainName(lego.categories.single().title))

        val first = lego.allRewards().first()
        assertEquals("B32692A6442C74AA7EF50FB351E03CC5", first.offerId)
        assertEquals("Hoppy Team Racer", first.itemName)
        assertEquals("Outfit", first.itemType)
        assertEquals("JunoSeasonPassCurrency", first.currency)
        assertEquals(0, first.cost)
        // The headliner is priced at nothing, so it costs him nothing.
        assertTrue(first.freeForPlayer)

        val paid = lego.allRewards()[1]
        assertEquals("Bricksickle Den", paid.itemName)
        assertEquals("Decor", paid.itemType)
        assertFalse(paid.isFree)
        assertFalse(paid.freeForPlayer)

        val free = lego.allRewards()[2]
        assertEquals("Jolly Holly Powder Room", free.itemName)
        assertTrue(free.isFree)
    }

    @Test
    fun the_music_pass_reply_is_its_own_catalogue() {
        val music = SeasonPassCatalogue.parse(MUSIC)!!

        assertEquals("TwinDrill Diva", music.seasonName)
        assertEquals(16, music.seasonNumber)
        assertEquals(29, music.maxLevel)
        assertEquals(3, music.rewardCount)

        val first = music.allRewards().first()
        assertEquals("A6227D554106701B9F8F77B0B00D4451", first.offerId)
        assertEquals("Kasane Teto", first.itemName)
        assertEquals("MusicPassNote", first.currency)
        assertEquals("Teto's Here!", first.setName)
        assertTrue(first.freeForPlayer)

        val paid = music.allRewards()[1]
        assertEquals("Pearto", paid.itemName)
        assertEquals("Back Bling", paid.itemType)
        assertFalse(paid.freeForPlayer)
        assertEquals("2 pass currency", PassesText.price(paid.cost, paid.currency, paid.isFree))
    }

    @Test
    fun a_pass_with_no_catalogue_says_its_rewards_are_not_available() {
        assertNull(SeasonPassCatalogue.parse(""))
        assertNull(SeasonPassCatalogue.parse("<html>docs</html>"))
        assertEquals(
            "Rewards for the LEGO Pass are not available.",
            PassesText.rewardsUnavailable(SeasonPassKind.LEGO)
        )
        assertEquals(
            "Rewards for the Music Pass are not available.",
            PassesText.rewardsUnavailable(SeasonPassKind.MUSIC)
        )
    }

    @Test
    fun each_pass_reads_its_own_level_against_its_own_cap() {
        val lego = progress.seasonItem(SeasonPassKind.LEGO)!!
        assertEquals(22, lego.level)
        assertEquals(3, lego.seasonTotal)
        assertEquals("Level 22 of 29", PassesText.levelOf(22, 29))

        val music = progress.seasonItem(SeasonPassKind.MUSIC)!!
        assertEquals(29, music.level)
        assertEquals(5, music.seasonTotal)
        assertEquals("Level 29 of 29", PassesText.levelOf(29, 29))

        val battle = progress.seasonItem(SeasonPassKind.BATTLE)!!
        assertEquals(21, battle.level)
        assertEquals("Level 21 of 200", PassesText.levelOf(21, 200))
        // Without a catalogue the cap is not guessed.
        assertEquals("Level 22", PassesText.levelOf(22, null))
    }

    @Test
    fun each_pass_balance_comes_from_its_own_account_resource() {
        val body = PROFILE.replace(
            "\"items\":{",
            "\"items\":{\n  \"star-guid\":{\"templateId\":\"AccountResource:AthenaBattleStar\",\"quantity\":1}," +
                "\n  \"leg-guid-r\":{\"templateId\":\"AccountResource:JunoSeasonPassCurrency\",\"quantity\":2}," +
                "\n  \"music-guid-r\":{\"templateId\":\"AccountResource:MusicPassNote\",\"quantity\":4},"
        )
        val withResources = AthenaProgress.parse(body)!!
        assertEquals(1, SeasonOffers.currency(withResources, SeasonPassKind.BATTLE))
        assertEquals(2, SeasonOffers.currency(withResources, SeasonPassKind.LEGO))
        assertEquals(4, SeasonOffers.currency(withResources, SeasonPassKind.MUSIC))
    }

    @Test
    fun each_pass_says_its_own_currency_and_never_a_service_id() {
        assertEquals("21 Battle Stars", PassesText.passCurrency(21, SeasonPassKind.BATTLE))
        assertEquals("1 Battle Star", PassesText.passCurrency(1, SeasonPassKind.BATTLE))
        assertEquals("3 pass currency", PassesText.passCurrency(3, SeasonPassKind.LEGO))
        assertEquals("1 pass currency", PassesText.passCurrency(1, SeasonPassKind.MUSIC))
        listOf(
            PassesText.passCurrency(3, SeasonPassKind.LEGO),
            PassesText.passCurrency(5, SeasonPassKind.MUSIC)
        ).forEach { line ->
            assertFalse(line, line.contains("Juno"))
            assertFalse(line, line.contains("MusicPass"))
        }
    }

    @Test
    fun the_claimed_flag_comes_from_that_pass_own_item_and_no_other() {
        assertEquals(
            true,
            SeasonOffers.claimed(progress, SeasonPassKind.LEGO, "B32692A6442C74AA7EF50FB351E03CC5")
        )
        // A Battle Pass offer id is not a LEGO Pass claim.
        assertEquals(
            false,
            SeasonOffers.claimed(progress, SeasonPassKind.LEGO, "5B20A4B64DB0CA24180F9FB95EEE4D0B")
        )
        // A pass whose item the profile does not hold answers "not known", and
        // never a yes.
        assertNotEquals(
            true,
            SeasonOffers.claimed(progress, SeasonPassKind.MUSIC, "B32692A6442C74AA7EF50FB351E03CC5")
        )
        assertEquals(
            true,
            SeasonOffers.claimed(progress, SeasonPassKind.BATTLE, "5B20A4B64DB0CA24180F9FB95EEE4D0B")
        )
        // The profile was read, and the offer marks only its own pass.
        val marked = SeasonPassCatalogue.parse(LEGO)!!
            .withClaimed(progress.seasonItem(SeasonPassKind.LEGO)!!.purchasedOffers.toSet())
        assertTrue(marked.allRewards().first().claimed)
        assertFalse(marked.allRewards()[1].claimed)
    }

    @Test
    fun a_lego_claim_would_use_the_one_proved_route_and_the_offer_id_list() {
        // The route, the headers and the body are the ones the Battle Pass claim
        // proved live; only the offer id changes.
        val request = SeasonOffers.request(
            ACCOUNT,
            "eg1~token",
            "B32692A6442C74AA7EF50FB351E03CC5",
            "AthenaSeason:junoseason08pass_seasonasset",
            "corr-1",
            "ua"
        )

        assertEquals("POST", request.method)
        assertEquals(
            "https://fortnite-public-service-prod11.ol.epicgames.com/fortnite/api/game/v2/profile/" +
                ACCOUNT + OFFER_CALL,
            request.url
        )
        assertEquals("bearer eg1~token", request.headers["Authorization"])
        assertEquals(
            """{"offerItemIdList":["B32692A6442C74AA7EF50FB351E03CC5"],""" +
                """"seasonPassTemplateId":"AthenaSeason:junoseason08pass_seasonasset","additionalData":{}}""",
            request.body
        )
    }

    @Test
    fun a_refusal_on_a_pass_says_that_pass_currency() {
        assertEquals(
            "Epic would not claim it: not enough Battle Stars.",
            ClaimText.refused(REFUSED_CURRENCY, SeasonPassKind.BATTLE)
        )
        assertEquals(
            "Epic would not claim it: not enough pass currency.",
            ClaimText.refused(REFUSED_CURRENCY, SeasonPassKind.LEGO)
        )
        assertEquals(
            "Epic would not claim it: not enough pass currency.",
            ClaimText.refused(REFUSED_CURRENCY, SeasonPassKind.MUSIC)
        )
    }

    @Test
    fun a_reward_the_pass_cannot_afford_is_never_claimed() {
        val den = SeasonPassCatalogue.parse(LEGO)!!.allRewards()[1]

        assertFalse(SeasonOffers.affordable(den, 1))
        assertTrue(SeasonOffers.affordable(den, 2))
        assertFalse("an unknown count is never a yes", SeasonOffers.affordable(den, null))
        assertEquals(
            "You do not have enough pass currency for Bricksickle Den. " +
                "It costs 2 pass currency and you have 1.",
            ClaimText.tooDear("Bricksickle Den", den.cost!!, 1, SeasonPassKind.LEGO)
        )
        assertEquals(
            "Claimed Bricksickle Den. 1 pass currency left.",
            ClaimText.done("Bricksickle Den", 1, SeasonPassKind.LEGO)
        )
    }

    @Test
    fun only_the_battle_pass_can_claim_and_the_other_passes_say_why() {
        assertTrue(SeasonPassKind.BATTLE.canClaim)
        assertFalse(SeasonPassKind.LEGO.canClaim)
        assertFalse(SeasonPassKind.MUSIC.canClaim)
        assertEquals(
            "Claiming is off on the LEGO Pass. The claim is not proved for this pass.",
            PassesText.claimOff(SeasonPassKind.LEGO)
        )
        assertEquals(
            "Claiming is off on the Music Pass. The claim is not proved for this pass.",
            PassesText.claimOff(SeasonPassKind.MUSIC)
        )
    }

    @Test
    fun ownership_is_read_from_the_profile_and_a_missing_flag_is_not_guessed() {
        assertEquals(true, progress.owned(SeasonPassKind.BATTLE))
        assertNull("the profile has no such flag for a LEGO Pass", progress.owned(SeasonPassKind.LEGO))
        assertNull(progress.owned(SeasonPassKind.MUSIC))

        assertEquals(
            "Battle Pass: owned.",
            PassesText.ownership(SeasonPassKind.BATTLE, progress.owned(SeasonPassKind.BATTLE))
        )
        assertEquals(
            "LEGO Pass: ownership is not reported.",
            PassesText.ownership(SeasonPassKind.LEGO, progress.owned(SeasonPassKind.LEGO))
        )
        assertEquals(
            "Music Pass: ownership is not reported.",
            PassesText.ownership(SeasonPassKind.MUSIC, progress.owned(SeasonPassKind.MUSIC))
        )
        assertEquals("Battle Pass: not owned.", PassesText.ownership(SeasonPassKind.BATTLE, false))
        // A profile with the flag absent answers null, never true.
        val noFlag = AthenaProgress.parse(PROFILE.replace("\"book_purchased\":true", "\"seen\":1"))!!
        assertNull(noFlag.owned(SeasonPassKind.BATTLE))
    }

    @Test
    fun a_mode_id_names_one_pass_and_nothing_else() {
        assertEquals(SeasonPassKind.BATTLE, SeasonPassKind.ofMode("br"))
        assertEquals(SeasonPassKind.LEGO, SeasonPassKind.ofMode("juno"))
        assertEquals(SeasonPassKind.MUSIC, SeasonPassKind.ofMode("music"))
        assertNull(SeasonPassKind.ofMode("og"))
        assertTrue(SeasonPassKind.LEGO.names("AthenaSeason:junoseason08pass_seasonasset"))
        assertTrue(SeasonPassKind.MUSIC.names("AthenaSeason:musicpasss16_seasonasset"))
        assertTrue(SeasonPassKind.BATTLE.names("AthenaSeason:athenaseason44"))
        assertFalse(SeasonPassKind.BATTLE.names("AthenaSeason:musicpasss16_seasonasset"))
    }
}
