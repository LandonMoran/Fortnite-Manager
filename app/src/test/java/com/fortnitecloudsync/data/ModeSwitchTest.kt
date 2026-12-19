package com.fortnitecloudsync.data

import com.fortnitecloud.discovery.BrPlaylist
import com.fortnitecloud.discovery.ReloadRotation
import com.fortnitecloud.discovery.ReloadSlot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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
    fun the_reload_zero_build_switch_sends_the_stable_key_and_the_agreed_bytes() {
        try {
            val map = "Doomsday"
            val codes = listOf(
                "playlist_sunflowersolo",
                "playlist_sunflowernobuildsolo",
                "playlist_sunflowernobuildduo",
                "playlist_sunflowernobuildsquads"
            ).map { code ->
                BrPlaylist(
                    mnemonic = code,
                    title = "",
                    productTag = "",
                    parentExperience = "experience_reload",
                    experience = "experience_reload",
                    mapName = map
                )
            }
            BattleRoyaleModes.rememberReload(
                ReloadRotation(listOf(ReloadSlot(map, 0, codes))),
                ""
            )

            val targets = listOf(
                Triple(BattleRoyaleMode.ZERO_BUILD, TeamSize.SOLO, "playlist_sunflowernobuildsolo"),
                Triple(BattleRoyaleMode.ZERO_BUILD, TeamSize.DUO, "playlist_sunflowernobuildduo"),
                Triple(BattleRoyaleMode.ZERO_BUILD, TeamSize.SQUAD, "playlist_sunflowernobuildsquads"),
                Triple(BattleRoyaleMode.BUILD, TeamSize.SOLO, "playlist_sunflowersolo")
            )
            for ((mode, team, code) in targets) {
                LaunchGuard.clear()
                val row = BattleRoyale.pair(BattleRoyale.GAME_RELOAD, mode, team)!!
                assertEquals(code, row.code)
                assertFalse("the map value must not be sent", row.code.contains("omegaentrust"))

                val transport = FakeTransport(200 to NOTIFIED)
                val result = ModeSwitch({ TOKEN }, transport)
                    .launchCode(row.code, row.team.key, row.title)
                assertTrue(result.ok)
                assertEquals("one POST only", 1, transport.requests.size)
                assertEquals(
                    "POST /api/content/v2/launch/link/$code HTTP/1.1\n" +
                        "Host: content-service.bfda.live.use1a.on.epicgames.com\n" +
                        "Authorization: bearer TOKEN\n" +
                        "Content-Type: application/json\n" +
                        "User-Agent: python-requests/2.34.2\n" +
                        "Accept: */*\n" +
                        "Accept-Encoding: gzip, deflate\n" +
                        "Connection: keep-alive\n" +
                        "Content-Length: 2\n\n" +
                        "{}",
                    transport.requests[0].render()
                )
            }
            assertNull(
                "Reload's live rotation has no Trio option",
                BattleRoyale.pair(BattleRoyale.GAME_RELOAD, BattleRoyaleMode.ZERO_BUILD, TeamSize.TRIO)
            )
        } finally {
            BattleRoyaleModes.rememberReload(null, "")
            LaunchGuard.clear()
        }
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
    fun a_switch_that_sends_nothing_does_not_start_the_quiet_period() {
        val failedChecks = listOf(
            "no token" to { ModeSwitch({ null }, FakeTransport()).launchCode("experience_br", "solo") },
            "empty code" to { ModeSwitch({ TOKEN }, FakeTransport()).launchCode("   ", "solo") },
            "bad team" to { ModeSwitch({ TOKEN }, FakeTransport()).launchCode("experience_br", "five") },
            "failed links" to {
                ModeSwitch({ TOKEN }, FakeTransport(500 to "")).launchCode("experience_br", "solo")
            },
            "missing team size" to {
                ModeSwitch({ TOKEN }, FakeTransport(200 to "{}")).launchCode("experience_br", "solo")
            },
            "wrong pair team" to {
                ModeSwitch({ TOKEN }, FakeTransport()).launchCode("playlist_nobuildbr_squad", "solo")
            },
        )
        for ((name, attempt) in failedChecks) {
            LaunchGuard.clear()
            val result = attempt()
            assertFalse("$name must fail", result.ok)
            assertFalse("$name must not hold the gate", LaunchGuard.isHeld())
            assertFalse("$name must not start the quiet period", LaunchGuard.isHeld(1_000_000_000_000L))
        }
    }

    @Test
    fun a_real_switch_still_starts_the_quiet_period_after_a_failed_check() {
        val transport = FakeTransport(500 to "", 200 to LINKS_SOLO, 200 to NOTIFIED)
        val first = ModeSwitch({ TOKEN }, transport).launchCode("experience_br", "solo")
        assertFalse(first.ok)
        assertFalse("a failed check left the gate held", LaunchGuard.isHeld())

        val second = ModeSwitch({ TOKEN }, transport).launchCode("experience_br", "solo")
        assertTrue(second.ok)
        assertEquals(3, transport.requests.size)
        assertTrue("a real send must hold the gate", LaunchGuard.isHeld())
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
