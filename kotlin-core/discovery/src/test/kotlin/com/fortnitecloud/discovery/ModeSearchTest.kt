package com.fortnitecloud.discovery

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ModeSearchTest {
    private fun routed(): FakeTransport = FakeTransport { request ->
        when {
            request.url.contains("/api/island-search/v1/search") ->
                DiscoveryResponse(200, Fixtures.SEARCH_RESULTS)
            request.url.contains("/links/api/fn/mnemonic/playlist_forbiddenfruitnobuildbrsolo") ->
                DiscoveryResponse(200, Fixtures.BLITZ_SOLO_RECORD)
            request.url.contains("/links/api/fn/mnemonic/playlist_nobuildbr_duo") ->
                DiscoveryResponse(200, ZERO_BUILD_DUO_RECORD)
            request.url.contains("/links/api/fn/mnemonic/") ->
                DiscoveryResponse(404, """{"message":"not found"}""")
            else -> DiscoveryResponse(200, "{}")
        }
    }

    private fun search(transport: FakeTransport) = ModeSearch(
        transport = transport,
        accessToken = Fixtures.USER_TOKEN,
        accountId = Fixtures.ACCOUNT_ID,
    )

    @Test
    fun `search names the live record with its player count`() {
        val results = search(routed()).search("blitz royale")

        val solo = results.first { it.code == "playlist_forbiddenfruitnobuildbrsolo" }
        assertEquals("Blitz Royale, solo, 32 players, 4 thousand playing now", solo.speakable)
    }

    @Test
    fun `search returns only the rows epic sent`() {
        val results = search(routed()).search("blitz royale")

        assertEquals(listOf("playlist_forbiddenfruitnobuildbrsolo"), results.map { it.code })
    }

    @Test
    fun `search reads the record title and creator`() {
        val solo = search(routed()).search("fortnite").first { it.code == "playlist_forbiddenfruitnobuildbrsolo" }

        assertEquals("Blitz Royale", solo.title)
        assertEquals("Epic", solo.creator)
        assertEquals(1, solo.teamSize)
        assertEquals(32, solo.maxPlayers)
        assertEquals(4000, solo.playersNow)
    }

    @Test
    fun `search never asks for more records than the limit`() {
        val transport = routed()
        search(transport).search("blitz royale", limit = 0)

        assertEquals(1, transport.requests.size)
    }

    @Test
    fun `search reads no discovery surface and no access token`() {
        val transport = routed()
        search(transport).search("blitz royale")

        for (request in transport.requests) {
            val url = request.url
            assertTrue(
                url.contains("/api/island-search/v1/search") ||
                    url.startsWith("https://links-public-service-live.ol.epicgames.com"),
                "not a search or links call: $url"
            )
            assertTrue(!url.contains("/discovery/"), "a discovery surface call was made: $url")
            assertTrue(!url.contains("accessToken"), "an access token call was made: $url")
        }
    }

    private companion object {
        const val ZERO_BUILD_DUO_RECORD = """
{
  "namespace": "fn",
  "accountId": "epic",
  "creatorName": "Epic",
  "mnemonic": "playlist_nobuildbr_duo",
  "linkType": "BR:Playlist",
  "metadata": {
    "title": "Zero Build Duo",
    "matchmakingV2": { "maxTeamSize": 2, "maxPlayers": 40, "allowSquadFillOption": true }
  }
}
"""
    }
}
