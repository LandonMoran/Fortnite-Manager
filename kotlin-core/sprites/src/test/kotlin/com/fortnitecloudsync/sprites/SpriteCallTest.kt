package com.fortnitecloudsync.sprites

import com.fortnitecloudsync.eosparties.EpicUserAgent
import com.fortnitecloudsync.eosparties.PartyRequest
import com.fortnitecloudsync.eosparties.PartyResponse
import com.fortnitecloudsync.eosparties.PartyTransport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

internal const val ACCOUNT = "eb99c0d1b2f34a5c8d7e6f5a4b3c2d1e"
internal const val BEARER = "eos-token"

/** One uuid nonce, so a token test can compare the form body byte for byte. */
internal const val NONCE = "3f6a1d0e-1b7c-4a4e-9d2f-0c5b8e7a6d41"

class SpriteCallTest {

    @Test
    fun the_inventory_url_is_the_one_the_live_call_used() {
        assertEquals(
            "https://gc.svc.live.fngw.ol.epicgames.com" +
                "/api/magpie/v2/deployment/62a9473a2dca46b29ccf17577fcf42d7" +
                "/domain/FN1/account/$ACCOUNT" +
                "/workspace/default/linkMode/live/inventory" +
                "?moduleFilters=70329e8f-f377-4a73-90cf-76b7ace87a07:*" +
                "&includeMetadata=true",
            SpriteCall.inventoryUrl(ACCOUNT)
        )
    }

    @Test
    fun the_inventory_call_is_a_get_with_a_bearer_and_a_real_agent() {
        val request = SpriteCall.inventoryRequest(ACCOUNT, BEARER, EpicUserAgent.VALUE)
        assertEquals("GET", request.method)
        assertEquals("Bearer eos-token", request.headers["Authorization"])
        assertEquals(EpicUserAgent.VALUE, request.headers["User-Agent"])
        assertEquals(null, request.body)
        assertTrue(request.url.endsWith("includeMetadata=true"))
        assertTrue(request.url.contains(":*"))
        // A library default is what Cloudflare refused. None is ever sent.
        assertFalse(request.headers["User-Agent"].orEmpty().startsWith("Python"))
        assertFalse(request.headers["User-Agent"].orEmpty().startsWith("Java"))
    }

    @Test
    fun the_fallback_agent_is_the_game_itself() {
        assertEquals(
            "EOS-SDK/1.16 Fortnite/++Fortnite+Release-44.00 Windows/10.0.19041.1.256.64bit",
            SpriteCall.GAME_USER_AGENT
        )
        val request = SpriteCall.inventoryRequest(ACCOUNT, BEARER, SpriteCall.GAME_USER_AGENT)
        assertEquals(SpriteCall.GAME_USER_AGENT, request.headers["User-Agent"])
    }

    @Test
    fun the_cloudflare_refusal_is_recognised_by_its_five_words() {
        assertTrue(SpriteCall.isAgentRefusal(403, "error code: 1010"))
        assertTrue(SpriteCall.isAgentRefusal(403, "error code: 1010\n"))
        assertFalse(SpriteCall.isAgentRefusal(403, "{\"errorCode\":\"errors.com.epicgames.common.not_found\"}"))
        assertFalse(SpriteCall.isAgentRefusal(401, "error code: 1010"))
        assertFalse(SpriteCall.isAgentRefusal(200, "error code: 1010"))
    }
}

/**
 * A transport that answers by request, so a test can refuse one call and let the
 * others through. Every request is kept, in order.
 */
internal class UrlAnswers(
    private val answers: List<Pair<(PartyRequest) -> Boolean, PartyResponse>>
) : PartyTransport {

    val requests = mutableListOf<PartyRequest>()

    override fun send(request: PartyRequest): PartyResponse {
        requests.add(request)
        for ((matches, response) in answers) {
            if (matches(request)) return response
        }
        return PartyResponse(404, "{}")
    }
}

internal fun answers(vararg pairs: Pair<(PartyRequest) -> Boolean, PartyResponse>) = UrlAnswers(pairs.toList())

internal fun answersTo(url: String, response: PartyResponse) =
    Pair({ request: PartyRequest -> request.url == url }, response)

internal fun anyUrl(response: PartyResponse) = Pair({ _: PartyRequest -> true }, response)

/** His real answer at 13:33 on 2026-12-12, with the account id replaced. */
internal const val HIS_INVENTORY = """
{"accountId":"$ACCOUNT","deploymentId":"62a9473a2dca46b29ccf17577fcf42d7","domain":"FN1",
"inventory":[{"counts":{"Spitfire_Variation_A":1,"Currency_ExtractionPoints":210,"Water_Variant_Base":1},
"entitlementMetadata":{"Spitfire_Variation_A":"{\"xp\":0,\"ml\":false}","Water_Variant_Base":"{\"xp\":0,\"ml\":false,\"bdg\":0}"},
"metadata":"{\"EquippedVariant\":\"None\",\"StarterRelic\":\"Spitfire_Variation_A\"}",
"moduleId":"70329e8f-f377-4a73-90cf-76b7ace87a07"}]}
"""

/**
 * Twelve entries cut from the real `GET https://prod.fn-api.cc/v1/sprites` reply,
 * with every value kept as the service sent it: the two his own two Sprites come
 * from, which are Chapter 7 Season 3, and the ten of Chapter 8 Season 1, which the
 * reply marks with `fromPreviousSeason: false`.
 */
internal const val TWO_NAMES = """
{"status":200,"count":12,"data":[
{"id":"Water","name":"Water Sprite","dexNumber":1,"season":"CH7S3","released":"Chapter 7 Season 3","fromPreviousSeason":true,"variants":[
 {"id":"Water_Variant_Base","name":"Water Sprite"}]},
{"id":"Spitfire","name":"Fire Sprite","dexNumber":3,"season":"CH7S3","released":"Chapter 7 Season 3","fromPreviousSeason":true,"variants":[
 {"id":"Spitfire_Variation_A","name":"Fire Sprite"}]},
{"id":"Nox","name":"Nox","dexNumber":70,"season":"Ch8S1","released":"Chapter 8 Season 1","fromPreviousSeason":false,"variants":[
 {"id":"Nox_Variant_Base","name":"Nox"}]},
{"id":"Bookwyrm","name":"Specks","dexNumber":71,"season":"Ch8S1","released":"Chapter 8 Season 1","fromPreviousSeason":false,"variants":[
 {"id":"Bookwyrm_Variant_Base","name":"Specks"}]},
{"id":"Triage","name":"Stitchup","dexNumber":72,"season":"Ch8S1","released":"Chapter 8 Season 1","fromPreviousSeason":false,"variants":[
 {"id":"Triage_Variant_Base","name":"Stitchup"}]},
{"id":"Motorhead","name":"Fixem","dexNumber":73,"season":"Ch8S1","released":"Chapter 8 Season 1","fromPreviousSeason":false,"variants":[
 {"id":"Motorhead_Variant_Base","name":"Fixem"}]},
{"id":"Burdee","name":"Burdie","dexNumber":74,"season":"Ch8S1","released":"Chapter 8 Season 1","fromPreviousSeason":false,"variants":[
 {"id":"Burdee_Variant_Base","name":"Burdie"}]},
{"id":"Knight","name":"Maddival","dexNumber":75,"season":"Ch8S1","released":"Chapter 8 Season 1","fromPreviousSeason":false,"variants":[
 {"id":"Knight_Variant_Base","name":"Maddival"}]},
{"id":"Forageable","name":"Durrry","dexNumber":76,"season":"Ch8S1","released":"Chapter 8 Season 1","fromPreviousSeason":false,"variants":[
 {"id":"Forageable_Variant_Base","name":"Durrry"}]},
{"id":"Commando","name":"Cammo","dexNumber":77,"season":"Ch8S1","released":"Chapter 8 Season 1","fromPreviousSeason":false,"variants":[
 {"id":"Commando_Variant_Base","name":"Cammo"}]},
{"id":"Assassin","name":"Dirk","dexNumber":78,"season":"Ch8S1","released":"Chapter 8 Season 1","fromPreviousSeason":false,"variants":[
 {"id":"Assassin_Variant_Base","name":"Dirk"}]},
{"id":"Infinity","name":"Fin","dexNumber":79,"season":"Ch8S1","released":"Chapter 8 Season 1","fromPreviousSeason":false,"variants":[
 {"id":"Infinity_Variant_Base","name":"Fin"}]}]}
"""

internal const val TOKEN_ANSWER =
    """{"access_token":"eos-token","token_type":"bearer","expires_in":7199,"product_id":"prod-fn","sandbox_id":"fn","deployment_id":"62a9473a2dca46b29ccf17577fcf42d7"}"""
