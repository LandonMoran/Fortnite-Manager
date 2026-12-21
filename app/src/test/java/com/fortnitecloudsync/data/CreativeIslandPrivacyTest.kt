package com.fortnitecloudsync.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private class PrivacyTransport(vararg answers: Pair<Int, String>) : EpicTransport {
    private val queue = answers.toMutableList()
    val requests = mutableListOf<EpicRequest>()

    override fun send(request: EpicRequest): EpicResponse {
        requests.add(request)
        val answer = if (queue.isEmpty()) 500 to "" else queue.removeAt(0)
        return EpicResponse(answer.first, answer.second)
    }
}

private const val PRIVACY_ACCOUNT = "0123456789abcdef0123456789abcdef"
private const val PRIVACY_PARTY = "e5ebb42431c649b68887369cb5b3c3d4-60067245-default"
private const val PRIVACY_TOKEN = "TOKEN"

private fun privacyParty(
    stored: String?,
    revision: Int,
    role: String = "CAPTAIN"
): String {
    val line = if (stored == null) "" else "\"Default:PreferredPrivacy_s\":\"$stored\","
    return "{\"id\":\"$PRIVACY_PARTY\"," +
        "\"config\":{\"type\":\"DEFAULT\",\"joinability\":\"OPEN\"}," +
        "\"members\":[{\"account_id\":\"$PRIVACY_ACCOUNT\",\"role\":\"$role\"," +
        "\"connections\":[{\"id\":\"V2:$PRIVACY_ACCOUNT@prod\",\"revision\":3}]," +
        "\"revision\":3}]," +
        "\"meta\":{$line" +
        "\"urn:epic:cfg:invite-perm_s\":\"Anyone\"," +
        "\"urn:epic:cfg:accepting-members_b\":\"true\"}," +
        "\"revision\":$revision}"
}

private fun privacyUser(party: Boolean = true): String =
    if (party) "{\"current\":[${privacyParty("Fill", 10)}],\"pending\":[]}"
    else "{\"current\":[],\"pending\":[]}"

/** The Creative launch privacy write: party PATCH on Default:PreferredPrivacy_s, read back. */
class CreativeIslandPrivacyTest {

    private fun privacy(transport: EpicTransport) =
        CreativeIslandPrivacy({ PRIVACY_TOKEN }, { PRIVACY_ACCOUNT }, transport)

    @Test
    fun privateWritesPrivateToThePartyKeyAndReadsItBack() {
        val transport = PrivacyTransport(
            200 to privacyUser(),
            200 to privacyParty("Fill", 10),
            204 to "",
            200 to privacyParty("Private", 11)
        )
        val report = privacy(transport).set(IslandLaunchPrivacy.PRIVATE)

        assertTrue(report.ok)
        assertFalse(report.partyMissing)
        assertEquals("The party kept the island Private.", report.spoken)
        assertEquals(4, transport.requests.size)
        val patch = transport.requests[2]
        assertEquals("PATCH", patch.method)
        assertEquals(
            "https://party-service-prod.ol.epicgames.com/party/api/v1/Fortnite/parties/$PRIVACY_PARTY",
            patch.url
        )
        assertEquals(
            """{"revision":10,"meta":{"update":{"Default:PreferredPrivacy_s":"Private"},"delete":[]}}""",
            patch.body
        )
        assertEquals(
            listOf(
                "Authorization" to "bearer TOKEN",
                "Content-Type" to "application/json",
                "User-Agent" to "python-requests/2.34.2",
                "Accept" to "*/*",
                "Accept-Encoding" to "gzip, deflate",
                "Connection" to "keep-alive"
            ),
            patch.headers
        )
        assertTrue(report.detail.contains("privacy=Private"))
        assertFalse(report.spoken.contains("PreferredPrivacy"))
        assertFalse(report.spoken.contains("Default:"))
    }

    @Test
    fun publicWritesFillTheValueTheClientShowsAsPublic() {
        val transport = PrivacyTransport(
            200 to privacyUser(),
            200 to privacyParty("Private", 10),
            204 to "",
            200 to privacyParty("Fill", 11)
        )
        val report = privacy(transport).set(IslandLaunchPrivacy.PUBLIC)

        assertTrue(report.ok)
        assertEquals("The party kept the island Public.", report.spoken)
        assertEquals(
            """{"revision":10,"meta":{"update":{"Default:PreferredPrivacy_s":"Fill"},"delete":[]}}""",
            transport.requests[2].body
        )
        assertTrue(report.detail.contains("privacy=Fill"))
    }

    @Test
    fun aPartyThatAlreadyHasTheChoiceSendsNoPatch() {
        val transport = PrivacyTransport(
            200 to privacyUser(),
            200 to privacyParty("Private", 4)
        )
        val report = privacy(transport).set(IslandLaunchPrivacy.PRIVATE)

        assertTrue(report.ok)
        assertEquals("The party already had the island Private.", report.spoken)
        assertEquals(2, transport.requests.size)
    }

    @Test
    fun aMemberSendsNothingAndHearsOnlyTheLeaderCanChangeIt() {
        val transport = PrivacyTransport(
            200 to privacyUser(),
            200 to privacyParty("Private", 4, role = "MEMBER")
        )
        val report = privacy(transport).set(IslandLaunchPrivacy.PUBLIC)

        assertFalse(report.ok)
        assertFalse(report.partyMissing)
        assertEquals(
            "Only the party leader can change the island's privacy. Nothing was sent.",
            report.spoken
        )
        assertEquals(2, transport.requests.size)
    }

    @Test
    fun noPartyIsReportedAsPartyMissingAndSendsNothing() {
        val transport = PrivacyTransport(200 to privacyUser(party = false))
        val report = privacy(transport).set(IslandLaunchPrivacy.PRIVATE)

        assertFalse(report.ok)
        assertTrue(report.partyMissing)
        assertTrue(report.spoken.contains("You are not in a party right now."))
        assertTrue(report.spoken.endsWith("Nothing was sent."))
        assertEquals(1, transport.requests.size)
    }

    @Test
    fun aReadBackThatStillSaysPublicIsNotConfirmed() {
        val transport = PrivacyTransport(
            200 to privacyUser(),
            200 to privacyParty("Fill", 5),
            204 to "",
            200 to privacyParty("Fill", 6)
        )
        val report = privacy(transport).set(IslandLaunchPrivacy.PRIVATE)

        assertFalse(report.ok)
        assertEquals(
            "The island privacy did not change. The party still says Public.",
            report.spoken
        )
    }

    @Test
    fun noTokenSendsNothing() {
        val transport = PrivacyTransport()
        val report = CreativeIslandPrivacy({ null }, { PRIVACY_ACCOUNT }, transport)
            .set(IslandLaunchPrivacy.PRIVATE)

        assertFalse(report.ok)
        assertEquals(
            "Not signed in to Epic, so nothing was sent. Sign in to Epic first.",
            report.spoken
        )
        assertTrue(transport.requests.isEmpty())
    }
}
