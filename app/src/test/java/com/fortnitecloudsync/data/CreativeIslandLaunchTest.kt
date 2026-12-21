package com.fortnitecloudsync.data

import com.fortnitecloud.discovery.IslandPrivacy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The Creative launch path: one POST by island code, no links read. */
class CreativeIslandLaunchTest {

    private class RecordingTransport(vararg answers: Pair<Int, String>) : EpicTransport {
        private val queue = answers.toMutableList()
        val requests = mutableListOf<EpicRequest>()

        override fun send(request: EpicRequest): EpicResponse {
            requests.add(request)
            val answer = if (queue.isEmpty()) 500 to "" else queue.removeAt(0)
            return EpicResponse(answer.first, answer.second)
        }
    }

    private val notified = """{"status":"notified"}"""

    @Before
    fun openTheGate() {
        LaunchGuard.clear()
    }

    @After
    fun clearTheGate() {
        LaunchGuard.clear()
    }

    @Test
    fun oneTapSendsOnePostByTheIslandCodeAndNoLinksRead() {
        val transport = RecordingTransport(200 to notified)
        val report = ModeSwitch({ "TOKEN" }, transport)
            .startCreativeIsland("3729-0643-9775", "Star Wars Droid Tycoon")

        assertTrue(report.ok)
        assertEquals("Sent Star Wars Droid Tycoon to Fortnite.", report.spoken)
        val post = transport.requests.single()
        assertEquals("POST", post.method)
        assertEquals(
            "https://content-service.bfda.live.use1a.on.epicgames.com/api/content/v2/launch/link/3729-0643-9775",
            post.url
        )
        assertEquals("{}", post.body)
    }

    @Test
    fun anIslandWithNoNameIsCalledTheIsland() {
        val transport = RecordingTransport(200 to notified)
        val report = ModeSwitch({ "TOKEN" }, transport).startCreativeIsland("3729-0643-9775")

        assertTrue(report.ok)
        assertEquals("Sent the island to Fortnite.", report.spoken)
    }

    @Test
    fun anEmptyCodeSendsNothing() {
        val transport = RecordingTransport(200 to notified)
        val report = ModeSwitch({ "TOKEN" }, transport).startCreativeIsland("   ", "Some Island")

        assertFalse(report.ok)
        assertEquals("An island needs a link code. Nothing was sent.", report.spoken)
        assertTrue(transport.requests.isEmpty())
        assertFalse("nothing was sent, so the gate stays open", LaunchGuard.isHeld())
    }

    @Test
    fun aClosedGameSaysTheIslandIsSavedForNextStart() {
        val transport = RecordingTransport(200 to """{"status":"queued"}""")
        val report = ModeSwitch({ "TOKEN" }, transport)
            .startCreativeIsland("3729-0643-9775", "Star Wars Droid Tycoon")

        assertTrue(report.ok)
        assertEquals(
            "Fortnite is closed. Epic saved Star Wars Droid Tycoon for the next start.",
            report.spoken
        )
    }

    @Test
    fun noTokenSendsNothingAndSaysSo() {
        val transport = RecordingTransport(200 to notified)
        val report = ModeSwitch({ null }, transport)
            .startCreativeIsland("3729-0643-9775", "Some Island")

        assertFalse(report.ok)
        assertTrue(report.spoken.startsWith("Not signed in to Epic."))
        assertTrue(transport.requests.isEmpty())
    }

    @Test
    fun theIslandPrivacyWordsAreClear() {
        assertEquals("Party choice", IslandPrivacy.PARTY_CHOICE.label)
        assertEquals(
            "Party choice. Public is selected. Choose Private for only your party.",
            CreativeMode.privacySpoken(IslandPrivacy.PARTY_CHOICE)
        )
        assertEquals(
            "Party choice. Private is selected. Choose Public for anyone to join.",
            CreativeMode.privacySpoken(IslandPrivacy.PARTY_CHOICE, IslandLaunchPrivacy.PRIVATE)
        )
        assertEquals(
            "Island privacy was not read. The island starts with Fortnite's default.",
            CreativeMode.privacySpoken(IslandPrivacy.UNKNOWN)
        )
        assertTrue(CreativeMode.privacyDetail(IslandPrivacy.PUBLIC).contains("Anyone can join this island"))
        assertTrue(CreativeMode.privacyDetail(IslandPrivacy.PRIVATE).contains("Only your party can join this island"))
        assertTrue(CreativeMode.privacyDetail(IslandPrivacy.PARTY_CHOICE).contains("Choose Public or Private"))
        assertEquals(
            "Island privacy will be Private. Only your party can join the island.",
            CreativeMode.privacyChoiceSpoken(IslandLaunchPrivacy.PRIVATE)
        )
        assertEquals(
            "Private. Only your party can join the island. Selected.",
            CreativeMode.privacyButtonSpoken(IslandLaunchPrivacy.PRIVATE, selected = true)
        )
        assertEquals(
            "Public. Anyone can join the island. Not selected. Choose Public.",
            CreativeMode.privacyButtonSpoken(IslandLaunchPrivacy.PUBLIC, selected = false)
        )
        assertEquals(
            "Start Droid Tycoon as Private. Opens it in Fortnite.",
            CreativeMode.startSpoken(
                "Droid Tycoon",
                IslandPrivacy.PARTY_CHOICE,
                IslandLaunchPrivacy.PRIVATE
            )
        )
        assertEquals(
            "Start Droid Tycoon. Opens it in Fortnite.",
            CreativeMode.startSpoken(
                "Droid Tycoon",
                IslandPrivacy.PRIVATE,
                IslandLaunchPrivacy.PUBLIC
            )
        )
        for (privacy in listOf(
            IslandPrivacy.PUBLIC,
            IslandPrivacy.PRIVATE,
            IslandPrivacy.PARTY_CHOICE,
            IslandPrivacy.UNKNOWN
        )) {
            assertTrue(
                "${privacy.name} spoken line ends in a full stop",
                CreativeMode.privacySpoken(privacy).endsWith(".")
            )
        }
    }

    @Test
    fun anEpicRefusalSaysTheIslandDidNotStart() {
        val transport = RecordingTransport(
            403 to """{"errorCode":"errors.com.epicgames.common.missing_permission","errorMessage":"missing permission"}"""
        )
        val report = ModeSwitch({ "TOKEN" }, transport)
            .startCreativeIsland("3729-0643-9775", "Some Island")

        assertFalse(report.ok)
        assertTrue(report.spoken.startsWith("The island did not start."))
        assertTrue(report.spoken.contains("missing permission"))
    }
}
