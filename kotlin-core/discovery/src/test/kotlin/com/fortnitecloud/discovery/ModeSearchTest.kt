package com.fortnitecloud.discovery

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ModeSearchTest {
    private fun routed(): FakeTransport = FakeTransport { request ->
        when {
            request.url.contains("/api/island-search/v1/search") ->
                DiscoveryResponse(200, Fixtures.SEARCH_RESULTS)
            request.url.contains("/api/v2/discovery/link-entries") -> DiscoveryResponse(
                200,
                """{"playlist_forbiddenfruitnobuildbrsolo":{"globalCCU":4000},""" +
                    """"playlist_nobuildbr_duo":{"globalCCU":8720}}""",
            )
            request.url.contains("/links/api/fn/mnemonic/playlist_forbiddenfruitnobuildbrsolo") ->
                DiscoveryResponse(200, Fixtures.BLITZ_SOLO_RECORD)
            request.url.contains("/links/api/fn/mnemonic/playlist_nobuildbr_duo") ->
                DiscoveryResponse(200, ZERO_BUILD_DUO_RECORD)
            request.url.contains("/links/api/fn/mnemonic/") ->
                DiscoveryResponse(404, """{"message":"not found"}""")
            request.url.contains("/api/v2/discovery/surface/") ->
                DiscoveryResponse(200, Fixtures.SURFACE)
            else -> DiscoveryResponse(200, "{}")
        }
    }

    private fun search(transport: FakeTransport) = ModeSearch(
        transport = transport,
        accessToken = Fixtures.USER_TOKEN,
        discoveryAccessToken = Fixtures.DISCOVERY_TOKEN,
        accountId = Fixtures.ACCOUNT_ID,
    )

    @Test
    fun `search names the live record with its player count`() {
        val results = search(routed()).search("blitz royale")

        val solo = results.first { it.code == EpicModes.BLITZ_ROYALE_SOLO }
        assertEquals("Blitz Royale, solo, 32 players, 4 thousand playing now", solo.speakable)
    }

    @Test
    fun `search keeps the main modes first`() {
        val results = search(routed()).search("blitz royale")

        assertEquals(
            listOf(
                EpicModes.BLITZ_ROYALE_SOLO,
                EpicModes.BLITZ_ROYALE_DUO,
                EpicModes.BLITZ_ROYALE_SQUAD,
            ),
            results.map { it.code },
        )
    }

    @Test
    fun `search reads the record title and creator`() {
        val solo = search(routed()).search("fortnite").first { it.code == EpicModes.BLITZ_ROYALE_SOLO }

        assertEquals("Blitz Royale", solo.title)
        assertEquals("Epic", solo.creator)
        assertEquals(1, solo.teamSize)
        assertEquals(32, solo.maxPlayers)
        assertEquals(4000, solo.playersNow)
    }

    @Test
    fun `lookup by code speaks the team size and the players now`() {
        val result = search(routed()).lookup(EpicModes.ZERO_BUILD_DUO)

        assertEquals("Zero Build Duo, duo, 40 players, 8.7 thousand playing now", result?.speakable)
        assertEquals(8720, result?.playersNow)
        assertEquals("BR:Playlist", result?.linkType)
    }

    @Test
    fun `a typed link code goes to the links call, not the search call`() {
        val transport = routed()

        val results = search(transport).search(EpicModes.ZERO_BUILD_DUO)

        assertEquals(1, results.size)
        assertEquals("BR:Playlist", results[0].linkType)
        assertTrue(transport.requests.any { it.url.contains("/links/api/fn/mnemonic/") })
        assertTrue(
            transport.requests.none { it.url.contains("/api/island-search/v1/search") },
            "no text search for a code"
        )
    }

    @Test
    fun `a link code is not words to search for`() {
        assertTrue(ModeSearch.looksLikeCode("playlist_nobuildbr_duo"))
        assertTrue(ModeSearch.looksLikeCode("experience_br"))
        assertTrue(ModeSearch.looksLikeCode("1234-5678-9012"))
        assertFalse(ModeSearch.looksLikeCode("blitz royale"))
        assertFalse(ModeSearch.looksLikeCode("zero-build"))
        assertFalse(ModeSearch.looksLikeCode("  "))
    }

    @Test
    fun `lookup of an unknown code returns null`() {
        assertNull(search(routed()).lookup("9999-9999-9999"))
    }

    @Test
    fun `surface reads each panel and its links`() {
        val entries = search(routed()).surface(DiscoverySurface.FRONTEND, Fixtures.context)

        assertEquals(1, entries.size)
        assertEquals("Featured", entries[0].panelDisplayName)
        assertEquals("playlist_juno", entries[0].code)
        assertEquals(56152, entries[0].playersNow)
    }

    @Test
    fun `a failed surface call keeps the request and says one plain sentence`() {
        val transport = FakeTransport { DiscoveryResponse(403, """{"errorCode":"forbidden"}""") }

        val error = assertThrows(DiscoveryHttpException::class.java) {
            search(transport).surface(DiscoverySurface.FRONTEND, Fixtures.context)
        }
        assertEquals(403, error.response.status)
        // The request stays for the log. The message is what a screen reader says.
        assertTrue(error.request.url.contains("CreativeDiscoverySurface_Frontend"))
        assertEquals("Fortnite refused the mode list read. Please sign in again.", error.message)
    }

    @Test
    fun `search never asks for more records than the limit`() {
        val transport = routed()
        search(transport).search("blitz royale", limit = 0)

        assertEquals(1, transport.requests.size)
    }

    @Test
    fun `solo duo and squad find the modes of that team size`() {
        val underTest = search(routed())

        assertEquals(
            listOf(EpicModes.ZERO_BUILD_SOLO, EpicModes.BLITZ_ROYALE_SOLO),
            underTest.searchLocal("solo").map { it.code },
        )
        assertEquals(
            listOf(EpicModes.ZERO_BUILD_DUO, EpicModes.BLITZ_ROYALE_DUO),
            underTest.searchLocal("duo").map { it.code },
        )
        assertEquals(
            listOf(EpicModes.ZERO_BUILD_SQUAD, EpicModes.BLITZ_ROYALE_SQUAD),
            underTest.searchLocal("squad").map { it.code },
        )
        assertTrue(underTest.searchLocal("trio").isEmpty(), "Epic has no trio mode")
    }

    @Test
    fun `a team size word reads as one clean line`() {
        val solo = search(routed()).searchLocal("solo").first()

        assertEquals("Zero Build, solo", solo.speakable)
    }

    @Test
    fun `a team size word does not change a name search`() {
        assertEquals(3, search(routed()).searchLocal("zero build").size)
    }

    @Test
    fun `a typed code with no discovery token is not sent and says why`() {
        val transport = FakeTransport { DiscoveryResponse(200, "{}") }
        val noToken = ModeSearch(
            transport = transport,
            accessToken = Fixtures.USER_TOKEN,
            discoveryAccessToken = "",
            accountId = Fixtures.ACCOUNT_ID,
        )

        val error = assertThrows(DiscoverySignInException::class.java) {
            noToken.search("1234-5678-9012")
        }

        assertEquals("I need to sign in again before I can look up that code.", error.sentence)
        assertTrue(transport.requests.isEmpty(), "no request goes out with no auth")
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
