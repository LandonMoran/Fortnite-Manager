package com.fortnitecloudsync.data

import com.fortnitecloud.discovery.DiscoveryRequest
import com.fortnitecloud.discovery.DiscoveryResponse
import com.fortnitecloud.discovery.DiscoveryTransport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val TOKEN_BODY =
    """{"access_token":"launcher-token","expires_in":14400,"token_type":"bearer",""" +
        """"client_id":"34a02cf8f4414e29b15921876da36f9a"}"""

private const val ASSETS_BODY = """{"elements":[
{"appName":"Fortnite","buildVersion":"++Fortnite+Release-43.00-CL-60000000-Windows"},
{"appName":"Fortnite","buildVersion":"++Fortnite+Release-44.00-CL-61384392-Windows"}]}"""

private class FakeLauncher(
    private val tokenStatus: Int = 200,
    private val assetsStatus: Int = 200,
    private val tokenBody: String = TOKEN_BODY,
    private val assetsBody: String = ASSETS_BODY
) : DiscoveryTransport {

    val requests = mutableListOf<DiscoveryRequest>()

    override fun send(request: DiscoveryRequest): DiscoveryResponse = when (request.url) {
        LauncherClient.TOKEN_URL -> {
            requests.add(request)
            DiscoveryResponse(tokenStatus, tokenBody)
        }

        LauncherClient.ASSETS_URL -> {
            requests.add(request)
            DiscoveryResponse(assetsStatus, assetsBody)
        }

        else -> DiscoveryResponse(404, "{}")
    }
}

class LauncherClientTest {

    @Test
    fun the_token_request_is_exact() {
        val request = LauncherClient.tokenRequest()

        assertEquals("POST", request.method)
        assertEquals(
            "https://account-public-service-prod03.ol.epicgames.com/account/api/oauth/token",
            request.url
        )
        assertEquals(
            listOf(
                "Authorization" to
                    "Basic MzRhMDJjZjhmNDQxNGUyOWIxNTkyMTg3NmRhMzZmOWE6ZGFhZmJjY2M3Mzc3NDUwMzlkZmZlNTNkOTRmYzc2Y2Y=",
                "Content-Type" to "application/x-www-form-urlencoded"
            ),
            request.headers
        )
        assertEquals("grant_type=client_credentials", request.body)
    }

    @Test
    fun the_build_list_request_is_exact() {
        val request = LauncherClient.assetsRequest("launcher-token")

        assertEquals("GET", request.method)
        assertEquals(
            "https://launcher-public-service-prod06.ol.epicgames.com/launcher/api/public/assets/v2" +
                "/platform/Windows/namespace/fn/catalogItem/4fe75bbc5a674f4f9b356b5c90567da5" +
                "/app/Fortnite/label/Live",
            request.url
        )
        assertEquals(listOf("Authorization" to "bearer launcher-token"), request.headers)
        assertEquals("", request.body)
    }

    @Test
    fun the_build_version_keeps_the_cl_and_the_stream_loses_only_windows() {
        val build = "++Fortnite+Release-44.00-CL-61384392-Windows"

        // What is stored and tried first: the whole build version.
        assertEquals(build, LauncherClient.versionOf(build))
        assertEquals(
            build,
            LauncherClient.versionOf("  ++Fortnite+Release-44.00-CL-61384392-Windows  ")
        )

        // What the Discovery call takes: the same build version without `-Windows`.
        assertEquals("++Fortnite+Release-44.00-CL-61384392", LauncherClient.streamOf(build))
        assertEquals(
            "++Fortnite+Release-44.00-CL-61384392",
            DiscoverVersions.tokenBranchOf(build)
        )
        assertEquals("++Fortnite+Release-44.00", LauncherClient.streamOf("++Fortnite+Release-44.00"))
    }

    @Test
    fun the_last_fortnite_element_wins() {
        val body = """{"elements":[
        {"appName":"Fortnite","buildVersion":"++Fortnite+Release-43.00-CL-1-Windows"},
        {"appName":"Fortnite","buildVersion":"++Fortnite+Release-44.00-CL-61384392-Windows"},
        {"appName":"Fortnite_Studio","buildVersion":"++Fortnite+Release-99.00-CL-9-Windows"}]}"""

        assertEquals(
            "++Fortnite+Release-44.00-CL-61384392-Windows",
            LauncherClient.versionFrom(body)
        )
    }

    @Test
    fun a_reply_with_no_fortnite_element_has_no_version() {
        val body = """{"elements":[{"appName":"Other","buildVersion":"1-CL-2"}]}"""
        assertNull(LauncherClient.versionFrom(body))
    }

    @Test
    fun a_malformed_reply_has_no_version() {
        assertNull(LauncherClient.versionFrom("not json at all"))
        assertNull(LauncherClient.versionFrom("""{"elements":[{"appName":"Fortnite"}]}"""))
        assertNull(LauncherClient.versionFrom("""{"elements":[]}"""))
    }

    @Test
    fun the_live_version_comes_from_the_build_list() {
        val transport = FakeLauncher()

        assertEquals(
            "++Fortnite+Release-44.00-CL-61384392-Windows",
            LauncherClient(transport).liveVersion()
        )
        assertEquals(2, transport.requests.size)
        assertEquals(LauncherClient.TOKEN_URL, transport.requests[0].url)
        assertEquals(LauncherClient.ASSETS_URL, transport.requests[1].url)
    }

    @Test
    fun a_403_on_the_build_list_returns_null() {
        val transport = FakeLauncher(assetsStatus = 403)
        assertNull(LauncherClient(transport).liveVersion())
    }

    @Test
    fun a_403_on_the_token_returns_null_and_asks_for_no_build_list() {
        val transport = FakeLauncher(tokenStatus = 403)

        assertNull(LauncherClient(transport).liveVersion())
        assertEquals(1, transport.requests.size)
    }

    @Test
    fun the_token_is_kept_until_60_seconds_before_it_expires() {
        val transport = FakeLauncher()
        var clock = 0L
        val client = LauncherClient(transport) { clock }

        client.liveVersion()
        assertEquals("a token and a build list", 2, transport.requests.size)

        clock = 14_340_000L - 1
        client.liveVersion()
        assertEquals("the token is reused", 3, transport.requests.size)

        clock = 14_340_000L
        client.liveVersion()
        assertEquals("a new token is asked for", 5, transport.requests.size)
        assertEquals(LauncherClient.TOKEN_URL, transport.requests[3].url)
    }
}
