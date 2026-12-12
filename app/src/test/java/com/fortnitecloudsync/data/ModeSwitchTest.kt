package com.fortnitecloudsync.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** A transport that answers from a list and records every request it was given. */
private class FakeTransport(vararg answers: Pair<Int, String>) : EpicTransport {
    private val queue = answers.toMutableList()
    val requests = mutableListOf<EpicRequest>()

    override fun send(request: EpicRequest): EpicResponse {
        requests.add(request)
        val answer = if (queue.isEmpty()) 500 to "" else queue.removeAt(0)
        return EpicResponse(answer.first, answer.second)
    }
}

private const val TOKEN = "TOKEN"
private const val LINKS_SOLO = """{"metadata":{"matchmakingV2":{"maxTeamSize":1}}}"""
private const val LINKS_SQUAD = """{"metadata":{"matchmakingV2":{"maxTeamSize":4}}}"""
private const val NOTIFIED = """{"status":"notified"}"""

class ModeSwitchTest {

    /** The launch gate is shared by every test in this process; open it each time. */
    @Before
    fun openTheLaunchGate() {
        LaunchGuard.clear()
    }

    @Test
    fun the_built_request_matches_the_python_tool() {
        val fixture = javaClass.getResourceAsStream("/launch_request.txt")
            ?.bufferedReader()?.use { it.readText() }
        requireNotNull(fixture) { "the fixture launch_request.txt is missing" }
        val rendered = ModeSwitch.requestFor("playlist_nobuildbr_solo", "PARITY_TOKEN").render()
        assertEquals(fixture, rendered)
    }

    @Test
    fun the_request_line_headers_and_body_are_the_agreed_shape() {
        val request = ModeSwitch.requestFor("experience_br", TOKEN)
        assertEquals("POST", request.method)
        assertEquals(
            "https://content-service.bfda.live.use1a.on.epicgames.com/api/content/v2/launch/link/experience_br",
            request.url
        )
        assertEquals("{}", request.body)
        assertEquals(
            listOf(
                "Authorization" to "bearer TOKEN",
                "Content-Type" to "application/json",
                "User-Agent" to "python-requests/2.34.2",
                "Accept" to "*/*",
                "Accept-Encoding" to "gzip, deflate",
                "Connection" to "keep-alive",
                "Content-Length" to "2"
            ),
            request.headers
        )
    }

    @Test
    fun every_mode_speaks_its_name_and_team_sizes() {
        assertTrue(ModeCatalog.modes.size >= 4)
        val blitz = ModeCatalog.byKey("blitz")!!
        assertEquals(
            "Blitz Royale. Team sizes: solo, 1 player, duo, 2 players, squad, 4 players.",
            blitz.spoken
        )
        assertEquals("playlist_forbiddenfruitnobuildbrsquad", blitz.codeFor(TeamSize.SQUAD))
        assertEquals("Reload. Team sizes: solo, 1 player.", ModeCatalog.byKey("reload")!!.spoken)
    }

    @Test
    fun a_team_the_mode_does_not_offer_is_refused_before_the_post() {
        val transport = FakeTransport(200 to LINKS_SOLO)
        val result = ModeSwitch({ TOKEN }, transport).launch("blitz", "duo")
        assertFalse(result.ok)
        assertEquals(
            "Blitz Royale allows at most 1 on a team. Duo needs 2 players. " +
                "Nothing was sent.",
            result.spoken
        )
        assertEquals(1, transport.requests.size)
        assertEquals("GET", transport.requests[0].method)
    }

    @Test
    fun one_post_with_an_empty_object_and_a_spoken_result() {
        val transport = FakeTransport(200 to LINKS_SQUAD, 200 to NOTIFIED)
        val result = ModeSwitch({ TOKEN }, transport).launch("zero-build", "squad")
        assertTrue(result.ok)
        assertEquals("Epic told the game to switch. The lobby should change now.", result.spoken)
        assertEquals(2, transport.requests.size)
        val post = transport.requests[1]
        assertEquals("POST", post.method)
        assertTrue(post.url.endsWith("/launch/link/playlist_nobuildbr_squad"))
        assertEquals("{}", post.body)
    }

    @Test
    fun a_creative_island_is_one_post_and_reads_as_sent() {
        val transport = FakeTransport(200 to NOTIFIED)
        val result = ModeSwitch({ TOKEN }, transport).startCreativeIsland("5003-9856-3648")

        assertTrue(result.ok)
        assertEquals("Sent 5003-9856-3648 to Fortnite.", result.spoken)
        assertEquals("one call, and no links check", 1, transport.requests.size)
        assertTrue(transport.requests[0].url.endsWith("/launch/link/5003-9856-3648"))
        assertEquals("{}", transport.requests[0].body)
    }

    @Test
    fun a_creative_island_with_the_game_closed_waits_for_the_next_start() {
        val transport = FakeTransport(200 to """{"status":"queued"}""")
        val result = ModeSwitch({ TOKEN }, transport).startCreativeIsland("5003-9856-3648")

        assertTrue(result.ok)
        assertEquals(
            "Fortnite is closed. Epic saved the island for the next start.",
            result.spoken
        )
    }

    @Test
    fun a_creative_island_epic_does_not_know_is_refused() {
        val transport = FakeTransport(
            404 to """{"errorCode":"errors.com.epicgames.links.not_found","errorMessage":"Sorry, that link does not exist"}"""
        )
        val result = ModeSwitch({ TOKEN }, transport).startCreativeIsland("0000-0000-0000")

        assertFalse(result.ok)
        assertTrue(result.spoken.startsWith("The island did not start."))
        assertTrue(result.spoken.contains("that link does not exist"))
        assertEquals(1, transport.requests.size)
    }

    @Test
    fun an_empty_island_code_sends_nothing() {
        val transport = FakeTransport()
        val result = ModeSwitch({ TOKEN }, transport).startCreativeIsland("  ")

        assertFalse(result.ok)
        assertEquals("An island needs a link code. Nothing was sent.", result.spoken)
        assertTrue(transport.requests.isEmpty())
    }

    @Test
    fun an_island_code_is_passed_through_as_given() {
        val transport = FakeTransport(200 to LINKS_SQUAD, 200 to NOTIFIED)
        val result = ModeSwitch({ TOKEN }, transport).launchIsland("4059-2791-0712", null)
        assertTrue(result.ok)
        assertTrue(transport.requests[1].url.endsWith("/launch/link/4059-2791-0712"))
    }

    @Test
    fun an_unknown_mode_or_team_sends_nothing() {
        val transport = FakeTransport()
        assertFalse(ModeSwitch({ TOKEN }, transport).launch("creative", "solo").ok)
        assertFalse(ModeSwitch({ TOKEN }, transport).launch("br", "trio").ok)
        assertTrue(transport.requests.isEmpty())
    }

    @Test
    fun a_missing_live_team_size_sends_nothing() {
        val transport = FakeTransport(200 to """{"metadata":{"matchmaking":{"override_playlist":"x"}}}""")
        val result = ModeSwitch({ TOKEN }, transport).launch("br", "solo")
        assertFalse(result.ok)
        assertTrue(result.spoken.contains("did not report the team sizes"))
        assertEquals(1, transport.requests.size)
    }

    @Test
    fun no_token_sends_nothing() {
        val transport = FakeTransport()
        val result = ModeSwitch({ null }, transport).launch("br", "solo")
        assertFalse(result.ok)
        assertEquals(
            "Not signed in to Epic. Sign in to Epic, then try the switch again. Nothing was sent.",
            result.spoken
        )
        assertTrue(transport.requests.isEmpty())
    }

    @Test
    fun a_queued_reply_says_it_waits_for_the_next_start() {
        val transport = FakeTransport(200 to LINKS_SOLO, 200 to """{"status":"queued"}""")
        val result = ModeSwitch({ TOKEN }, transport).launch("reload", "solo")
        assertTrue(result.ok)
        assertEquals("Epic saved the switch. The game will use it the next time it starts.", result.spoken)
    }

    @Test
    fun a_failed_call_speaks_the_reason() {
        val transport = FakeTransport(
            200 to LINKS_SQUAD,
            403 to """{"errorCode":"errors.com.epicgames.common.missing_permission","errorMessage":"missing permission"}"""
        )
        val result = ModeSwitch({ TOKEN }, transport).launch("br", "squad")
        assertFalse(result.ok)
        assertTrue(result.spoken.contains("missing permission"))
        assertTrue(result.spoken.startsWith("The mode did not change."))
    }

    @Test
    fun a_transport_error_is_spoken_too() {
        val transport = object : EpicTransport {
            override fun send(request: EpicRequest): EpicResponse = throw IllegalStateException("no network")
        }
        val result = ModeSwitch({ TOKEN }, transport).launch("br", "solo")
        assertFalse(result.ok)
        assertTrue(result.spoken.contains("no network"))
    }
}
