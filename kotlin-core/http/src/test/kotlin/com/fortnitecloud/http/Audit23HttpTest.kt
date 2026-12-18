package com.fortnitecloud.http

import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import java.net.InetAddress
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/** Audit 23 item 1: cross-scheme redirects are not followed. */
class Audit23HttpTest {

    private lateinit var server: MockWebServer

    private val fastPolicy = TimeoutPolicy(
        connectMs = 1_000,
        readMs = 1_000,
        writeMs = 1_000,
        callMs = 5_000,
    )

    @BeforeEach
    fun start() {
        server = MockWebServer()
        server.start(InetAddress.getByName("127.0.0.1"), 0)
    }

    @AfterEach
    fun stop() {
        server.shutdown()
    }

    @Test
    fun a_write_is_not_resent_over_a_cross_scheme_redirect() {
        server.enqueue(
            MockResponse()
                .setResponseCode(307)
                .addHeader("Location", "https://example.invalid/next")
                .setBody("")
        )
        server.enqueue(MockResponse().setResponseCode(200).setBody("should not be reached"))

        val response = EpicHttpClient.forTest(fastPolicy).send(
            HttpRequestSpec.ofText(
                method = "POST",
                url = "http://127.0.0.1:${server.port}/v1/test",
                body = "{}",
            )
        )

        assertEquals(307, response.status)
        assertEquals(1, server.requestCount)
    }
}
