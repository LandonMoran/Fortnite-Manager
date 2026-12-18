package com.fortnitecloud.cloudsync

import java.net.URI
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Audit 23 item 2: an HTTPS to HTTP redirect is refused. */
class Audit23CloudHttpTest {

    @Test
    fun an_https_to_http_redirect_is_refused_without_following_it() {
        val error = assertThrows(CloudConnectionError::class.java) {
            resolveCloudRedirect(
                URI("https://example.com/start"),
                "http://example.com/next",
            )
        }
        assertTrue(error.transient.not(), "a downgrade redirect is not transient")
    }

    @Test
    fun an_https_to_https_redirect_is_still_allowed() {
        val next = resolveCloudRedirect(
            URI("https://example.com/start"),
            "https://other.example.com/next",
        )
        assertEquals("https://other.example.com/next", next.toString())
    }

    @Test
    fun an_http_redirect_is_still_resolved() {
        val next = resolveCloudRedirect(
            URI("http://example.com/start"),
            "/next",
        )
        assertEquals("http://example.com/next", next.toString())
    }
}
