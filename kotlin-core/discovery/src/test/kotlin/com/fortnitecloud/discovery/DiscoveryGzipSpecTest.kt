package com.fortnitecloud.discovery

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * The one thing the discovery transport adds to a proved request: it asks for a
 * gzip reply, because a mode list and a links reply are big reads.
 *
 * Everything else stays the caller's: the method, the address, the header order
 * and the body. Redirects stay off, because the services were proved to answer
 * on the address they are asked.
 */
class DiscoveryGzipSpecTest {

    private val request = DiscoveryRequest(
        method = "GET",
        url = "https://links-public-service-live.ol.epicgames.com/links/api/fn/mnemonic/experience_br",
        headers = listOf(
            "Authorization" to "Bearer token",
            "Accept" to "application/json",
        ),
    )

    @Test
    fun a_proved_request_asks_for_gzip_and_nothing_else_changes() {
        val spec = UrlConnectionTransport().specFor(request)

        assertTrue(spec.gzip, "the call did not ask for a gzip reply")
        assertEquals(request.method, spec.method)
        assertEquals(request.url, spec.url)
        assertEquals(request.headers, spec.headers)
        assertEquals(request.body, String(spec.bodyBytes ?: ByteArray(0), Charsets.UTF_8))
        assertFalse(spec.followRedirects, "a proved no-redirect rule was changed")
    }

    @Test
    fun a_post_body_still_goes_out_byte_for_byte() {
        val body = """{"contentType":"application/json"}"""
        val spec = UrlConnectionTransport().specFor(
            request.copy(method = "POST", body = body),
        )

        assertEquals("POST", spec.method)
        assertEquals(body, String(spec.bodyBytes ?: ByteArray(0), Charsets.UTF_8))
        assertTrue(spec.gzip)
    }
}
