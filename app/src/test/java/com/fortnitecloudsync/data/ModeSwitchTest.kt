package com.fortnitecloudsync.data

import com.fortnitecloud.discovery.BrPlaylist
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

    /** Every test starts with an open gate, so one test cannot block the next. */
    @Before
    fun open_the_gate() {
        LaunchGuard.clear()
        // The Battle Royale family one live links read sends. A pair Epic sent is
        // known, so a tap on it is one POST and no links read.
        BattleRoyaleModes.remember(
            listOf(
                BrPlaylist("playlist_nobuildbr_squad", "Squads", "Product.BR.NoBuild.Squad")
            )
        )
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
    fun a_team_the_mode_does_not_offer_is_refused_before_the_post() {
        val transport = FakeTransport(200 to LINKS_SOLO)
        val result = ModeSwitch({ TOKEN }, transport)
            .launchCode("playlist_forbiddenfruitnobuildbrduo", "duo", "Blitz Royale")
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
        // A Battle Royale pair code carries its own team size, and the links
        // service holds no record of it (a 404, proved live on 2026-12-14), so the
        // pair is one POST and no links read.
        val transport = FakeTransport(200 to NOTIFIED)
        val result = ModeSwitch({ TOKEN }, transport)
            .launchCode("playlist_nobuildbr_squad", "squad", "Zero Build")
        assertTrue(result.ok)
        assertEquals("Epic told the game to switch. The lobby should change now.", result.spoken)
        assertEquals("one POST only", 1, transport.requests.size)
        val post = transport.requests[0]
        assertEquals("POST", post.method)
        assertTrue(post.url.endsWith("/launch/link/playlist_nobuildbr_squad"))
        assertEquals("{}", post.body)
    }

    @Test
    fun a_creative_island_is_one_post_and_reads_as_sent() {
        val transport = FakeTransport(200 to NOTIFIED)
        val result = ModeSwitch({ TOKEN }, transport)
            .startCreativeIsland("5003-9856-3648", "Star Wars Droid Tycoon")

        assertTrue(result.ok)
        assertEquals("Sent Star Wars Droid Tycoon to Fortnite.", result.spoken)
        assertEquals("one call, and no links check", 1, transport.requests.size)
        assertTrue(transport.requests[0].url.endsWith("/launch/link/5003-9856-3648"))
        assertEquals("{}", transport.requests[0].body)
    }

    @Test
    fun a_creative_island_with_the_game_closed_waits_for_the_next_start() {
        val transport = FakeTransport(200 to """{"status":"queued"}""")
        val result = ModeSwitch({ TOKEN }, transport)
            .startCreativeIsland("5003-9856-3648", "Star Wars Droid Tycoon")

        assertTrue(result.ok)
        assertEquals(
            "Fortnite is closed. Epic saved Star Wars Droid Tycoon for the next start.",
            result.spoken
        )
    }

    @Test
    fun the_island_sentences_carry_the_name_and_never_the_code() {
        for (answer in listOf(NOTIFIED, """{"status":"queued"}""")) {
            LaunchGuard.clear()
            val result = ModeSwitch({ TOKEN }, FakeTransport(200 to answer))
                .startCreativeIsland("5003-9856-3648", "Star Wars Droid Tycoon")
            assertTrue(result.ok)
            assertTrue("the name is read: ${result.spoken}", result.spoken.contains("Star Wars Droid Tycoon"))
            assertFalse("the code is never read: ${result.spoken}", result.spoken.contains("5003"))
            assertTrue("the code stays in the log: ${result.detail}", result.detail.contains("5003-9856-3648"))
        }
    }

    @Test
    fun an_island_without_a_name_still_reads_as_the_island() {
        val result = ModeSwitch({ TOKEN }, FakeTransport(200 to NOTIFIED))
            .startCreativeIsland("5003-9856-3648")

        assertTrue(result.ok)
        assertEquals("Sent the island to Fortnite.", result.spoken)
        assertFalse(result.spoken.contains("5003"))
    }

    @Test
    fun a_second_tap_during_a_launch_sends_nothing() {
        val transport = FakeTransport(200 to NOTIFIED)
        assertTrue("a launch is out", LaunchGuard.take())

        val result = ModeSwitch({ TOKEN }, transport)
            .startCreativeIsland("5003-9856-3648", "Star Wars Droid Tycoon")

        assertFalse(result.ok)
        assertEquals("One moment. The last game is still loading.", result.spoken)
        assertTrue("no request went out", transport.requests.isEmpty())
    }

    @Test
    fun a_playlist_switch_and_an_island_start_block_each_other() {
        val first = FakeTransport(200 to LINKS_SOLO, 200 to NOTIFIED)
        assertTrue(ModeSwitch({ TOKEN }, first).launchCode("experience_reload", "solo").ok)
        val island = ModeSwitch({ TOKEN }, first)
            .startCreativeIsland("5003-9856-3648", "Star Wars Droid Tycoon")
        assertEquals(LaunchGuard.BUSY_SENTENCE, island.spoken)
        assertEquals("the links check and its POST, then nothing", 2, first.requests.size)

        LaunchGuard.clear()
        val second = FakeTransport(200 to NOTIFIED, 200 to LINKS_SOLO)
        assertTrue(
            ModeSwitch({ TOKEN }, second)
                .startCreativeIsland("5003-9856-3648", "Star Wars Droid Tycoon").ok
        )
        val playlist = ModeSwitch({ TOKEN }, second).launchCode("experience_reload", "solo")
        assertEquals(LaunchGuard.BUSY_SENTENCE, playlist.spoken)
        assertEquals("the island's one POST, then nothing", 1, second.requests.size)
    }

    @Test
    fun a_notified_island_is_sent_once_and_never_again() {
        val transport = FakeTransport(200 to NOTIFIED)
        val switch = ModeSwitch({ TOKEN }, transport)

        assertTrue(switch.startCreativeIsland("5003-9856-3648", "Star Wars Droid Tycoon").ok)
        val again = switch.startCreativeIsland("5003-9856-3648", "Star Wars Droid Tycoon")

        assertEquals(LaunchGuard.BUSY_SENTENCE, again.spoken)
        assertEquals("one POST only", 1, transport.requests.size)
    }

    @Test
    fun a_refused_or_failed_send_is_never_retried() {
        val refused = FakeTransport(
            503 to """{"errorCode":"errors.com.epicgames.service_unavailable","errorMessage":"There was an issue verifying token"}"""
        )
        val result = ModeSwitch({ TOKEN }, refused)
            .startCreativeIsland("5003-9856-3648", "Star Wars Droid Tycoon")
        assertFalse(result.ok)
        assertTrue(result.spoken.startsWith("The island did not start."))
        assertEquals("one POST, no retry", 1, refused.requests.size)

        LaunchGuard.clear()
        val broken = object : EpicTransport {
            override fun send(request: EpicRequest): EpicResponse =
                throw IllegalStateException("no network")
        }
        val failed = ModeSwitch({ TOKEN }, broken)
            .startCreativeIsland("5003-9856-3648", "Star Wars Droid Tycoon")
        assertFalse(failed.ok)
        assertTrue(failed.spoken.startsWith("The island did not start. The request failed: no network"))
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
    fun an_empty_code_or_an_unknown_team_sends_nothing() {
        val transport = FakeTransport()
        val empty = ModeSwitch({ TOKEN }, transport).launchCode("   ", "solo")
        assertEquals("A mode needs a link code. Nothing was sent.", empty.spoken)
        assertFalse(ModeSwitch({ TOKEN }, transport).launchCode("experience_br", "five").ok)
        assertTrue(transport.requests.isEmpty())
    }

    @Test
    fun a_missing_live_team_size_sends_nothing() {
        val transport = FakeTransport(200 to """{"metadata":{"matchmaking":{"override_playlist":"x"}}}""")
        val result = ModeSwitch({ TOKEN }, transport).launchCode("experience_br", "solo")
        assertFalse(result.ok)
        assertTrue(result.spoken.contains("did not report the team sizes"))
        assertEquals(1, transport.requests.size)
    }

    @Test
    fun no_token_sends_nothing() {
        val transport = FakeTransport()
        val result = ModeSwitch({ null }, transport).launchCode("experience_br", "solo")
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
        val result = ModeSwitch({ TOKEN }, transport).launchCode("experience_reload", "solo")
        assertTrue(result.ok)
        assertEquals("Epic saved the switch. The game will use it the next time it starts.", result.spoken)
    }

    @Test
    fun a_failed_call_speaks_the_reason() {
        val transport = FakeTransport(
            200 to LINKS_SQUAD,
            403 to """{"errorCode":"errors.com.epicgames.common.missing_permission","errorMessage":"missing permission"}"""
        )
        val result = ModeSwitch({ TOKEN }, transport).launchCode("experience_br", "squad")
        assertFalse(result.ok)
        assertTrue(result.spoken.contains("missing permission"))
        assertTrue(result.spoken.startsWith("The mode did not change."))
    }

    @Test
    fun a_transport_error_is_spoken_too() {
        val transport = object : EpicTransport {
            override fun send(request: EpicRequest): EpicResponse = throw IllegalStateException("no network")
        }
        val result = ModeSwitch({ TOKEN }, transport).launchCode("experience_br", "solo")
        assertFalse(result.ok)
        assertTrue(result.spoken.contains("no network"))
    }
}
