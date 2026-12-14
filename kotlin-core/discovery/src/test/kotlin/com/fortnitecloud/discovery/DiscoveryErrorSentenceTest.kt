package com.fortnitecloud.discovery

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * A discovery failure is one plain sentence. It carries no status, no method and
 * no address, because a TalkBack user must not hear developer text or a URL.
 */
class DiscoveryErrorSentenceTest {

    private val request = DiscoveryRequest(
        method = "POST",
        url = "https://fn-service-discovery-live-public.ogs.live.on.epicgames.com" +
            "/api/v2/discovery/surface/CreativeDiscoverySurface_Browse?appId=Fortnite",
        headers = emptyList(),
    )

    @Test
    fun `a failed discovery call says one plain sentence and no address`() {
        val said = DiscoveryHttpException(request, DiscoveryResponse(500, "")).message.orEmpty()

        assertFalse(said.contains("http"), "a URL was spoken: $said")
        assertFalse(said.contains("HTTP "), "developer text was spoken: $said")
        assertFalse(said.contains("/api/"), "a path was spoken: $said")
        assertTrue(said.endsWith("."))
        assertTrue(said.contains("Try again", ignoreCase = true))
    }

    @Test
    fun `a refused discovery call asks him to sign in again`() {
        assertEquals(
            "Fortnite refused the mode list read. Please sign in again.",
            DiscoveryHttpException(request, DiscoveryResponse(401, "")).message.orEmpty()
        )
    }

    @Test
    fun `a busy discovery call asks him to wait`() {
        val said = DiscoveryHttpException(request, DiscoveryResponse(429, "")).message.orEmpty()
        assertTrue(said.contains("busy"))
        assertTrue(said.contains("Wait a moment"))
    }

    @Test
    fun `a missing discovery token is said in plain words with no address`() {
        val search = ModeSearch(
            transport = FakeTransport { DiscoveryResponse(200, "{}") },
            accessToken = "user-token",
            discoveryAccessToken = "",
            accountId = "account",
        )

        val caught = try {
            search.fetchDiscoveryAccessToken("++Fortnite+Release-44.00")
            null
        } catch (e: Exception) {
            e
        }

        assertNotNull(caught)
        assertTrue(caught is DiscoveryFailure, "a plain failure must be thrown")
        val said = caught!!.message.orEmpty()
        assertFalse(said.contains("http"), "a URL was spoken: $said")
        assertFalse(said.contains("IllegalStateException"), "developer text was spoken: $said")
        assertTrue(said.contains("discovery token"), "the sentence must name the token: $said")
    }
}
