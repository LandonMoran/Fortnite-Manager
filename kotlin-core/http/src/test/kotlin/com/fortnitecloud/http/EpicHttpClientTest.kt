package com.fortnitecloud.http

import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import java.net.InetAddress
import okio.Buffer
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.io.ByteArrayOutputStream
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPOutputStream

class EpicHttpClientTest {

    private lateinit var server: MockWebServer
    private val logs = mutableListOf<String>()
    private val originalSink = HttpLog.sink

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
        logs.clear()
        HttpLog.sink = { line -> logs.add(line) }
    }

    @AfterEach
    fun stop() {
        server.shutdown()
        HttpLog.sink = originalSink
    }

    private fun url(path: String = "/v1/test"): String =
        "http://127.0.0.1:" + server.port + path

    private fun gzip(text: String): ByteArray {
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { it.write(text.toByteArray(Charsets.UTF_8)) }
        return out.toByteArray()
    }

    @Test
    fun the_request_keeps_the_callers_headers_body_and_user_agent() {
        server.enqueue(MockResponse().setResponseCode(200).setBody("ok"))
        val spec = HttpRequestSpec.ofText(
            method = "POST",
            url = url(),
            headers = listOf(
                "Authorization" to "Bearer abc",
                "Content-Type" to "application/json",
                "Accept" to "application/json",
                "User-Agent" to "FortniteCloudSync/1.0 (EOS)",
                "X-Epic-Correlation-ID" to "correlation",
                "Content-Length" to "7",
            ),
            body = "{\"a\":1}",
        )

        val response = EpicHttpClient.forTest(fastPolicy).send(spec)

        assertEquals(200, response.status)
        assertEquals("ok", response.bodyText)
        val recorded = server.takeRequest()
        assertEquals("POST", recorded.method)
        assertEquals("{\"a\":1}", recorded.body.readUtf8())
        assertEquals("Bearer abc", recorded.getHeader("Authorization"))
        assertEquals("FortniteCloudSync/1.0 (EOS)", recorded.getHeader("User-Agent"))
        assertEquals("application/json", recorded.getHeader("Content-Type"))
        assertNull(recorded.getHeader("Accept-Encoding"), "a ported call must not gain Accept-Encoding")
        assertNull(recorded.getHeader("Connection"), "a ported call must not gain Connection")
        val head = recorded.headers.toString()
        val order = listOf("Authorization:", "Content-Type:", "Accept:", "User-Agent:", "X-Epic-Correlation-ID:")
            .map { head.indexOf(it) }
        assertTrue(order.all { it >= 0 }, "missing header in: $head")
        assertEquals(order.sorted(), order, "header order changed: $head")
    }

    @Test
    fun a_call_with_gzip_opt_in_asks_and_is_unpacked() {
        val body = "{\"ok\":true}"
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .addHeader("Content-Encoding", "gzip")
                .setBody(Buffer().write(gzip(body)))
        )

        val response = EpicHttpClient.forTest(fastPolicy).send(
            HttpRequestSpec.ofText(
                method = "GET",
                url = url(),
                headers = listOf("Accept" to "application/json"),
                gzip = true,
            )
        )

        assertEquals(body, response.bodyText)
        val recorded = server.takeRequest()
        assertEquals("gzip", recorded.getHeader("Accept-Encoding"))
    }

    @Test
    fun a_caller_accept_encoding_is_kept_even_with_gzip_opt_in() {
        server.enqueue(MockResponse().setResponseCode(200).setBody("ok"))

        EpicHttpClient.forTest(fastPolicy).send(
            HttpRequestSpec.ofText(
                method = "GET",
                url = url(),
                headers = listOf("Accept-Encoding" to "identity"),
                gzip = true,
            )
        )

        assertEquals("identity", server.takeRequest().getHeader("Accept-Encoding"))
    }

    @Test
    fun a_5xx_is_tried_once_more_and_then_kept() {
        server.enqueue(MockResponse().setResponseCode(500).setBody("bad"))
        server.enqueue(MockResponse().setResponseCode(200).setBody("good"))

        val response = EpicHttpClient.forTest(fastPolicy).send(
            HttpRequestSpec.ofText(method = "GET", url = url())
        )

        assertEquals(200, response.status)
        assertEquals("good", response.bodyText)
        assertEquals(2, server.requestCount)
    }

    @Test
    fun two_5xx_answers_stop_after_one_retry() {
        server.enqueue(MockResponse().setResponseCode(502).setBody("bad"))
        server.enqueue(MockResponse().setResponseCode(503).setBody("still bad"))
        server.enqueue(MockResponse().setResponseCode(200).setBody("never reached"))

        val response = EpicHttpClient.forTest(fastPolicy).send(
            HttpRequestSpec.ofText(method = "GET", url = url())
        )

        assertEquals(503, response.status)
        assertEquals(2, server.requestCount)
    }

    @Test
    fun a_dropped_call_is_tried_once_more() {
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START))
        server.enqueue(MockResponse().setResponseCode(200).setBody("ok"))

        val response = EpicHttpClient.forTest(fastPolicy).send(
            HttpRequestSpec.ofText(method = "GET", url = url())
        )

        assertEquals(200, response.status)
        assertEquals("ok", response.bodyText)
        assertEquals(2, server.requestCount)
    }

    @Test
    fun a_5xx_never_retries_a_post_write() {
        server.enqueue(MockResponse().setResponseCode(500).setBody("bad"))
        server.enqueue(MockResponse().setResponseCode(200).setBody("never reached"))

        val response = EpicHttpClient.forTest(fastPolicy).send(
            HttpRequestSpec.ofText(method = "POST", url = url(), body = "{\"a\":1}")
        )

        assertEquals(500, response.status)
        assertEquals("bad", response.bodyText)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun a_dropped_call_never_retries_a_patch_write() {
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START))
        server.enqueue(MockResponse().setResponseCode(200).setBody("never reached"))

        assertThrows<HttpFailure> {
            EpicHttpClient.forTest(fastPolicy).send(
                HttpRequestSpec.ofText(method = "PATCH", url = url(), body = "{}")
            )
        }
        assertEquals(1, server.requestCount)
    }

    @Test
    fun a_401_renews_the_token_once_and_sends_the_same_request_again() {
        server.enqueue(MockResponse().setResponseCode(401).setBody("{}"))
        server.enqueue(MockResponse().setResponseCode(200).setBody("ok"))
        var renewals = 0

        val response = EpicHttpClient.forTest(fastPolicy).send(
            HttpRequestSpec.ofText(
                method = "GET",
                url = url(),
                headers = listOf("Authorization" to "Bearer old"),
            ),
            AuthRepair {
                renewals += 1
                "fresh"
            }
        )

        assertEquals(200, response.status)
        assertEquals(1, renewals)
        assertEquals(2, server.requestCount)
        assertEquals("Bearer old", server.takeRequest().getHeader("Authorization"))
        assertEquals("Bearer fresh", server.takeRequest().getHeader("Authorization"))
    }

    @Test
    fun a_second_401_is_not_repaired_again() {
        server.enqueue(MockResponse().setResponseCode(401).setBody("{}"))
        server.enqueue(MockResponse().setResponseCode(401).setBody("{}"))
        server.enqueue(MockResponse().setResponseCode(200).setBody("never reached"))
        var renewals = 0

        val response = EpicHttpClient.forTest(fastPolicy).send(
            HttpRequestSpec.ofText(
                method = "GET",
                url = url(),
                headers = listOf("Authorization" to "Bearer old"),
            ),
            AuthRepair {
                renewals += 1
                "fresh"
            }
        )

        assertEquals(401, response.status)
        assertEquals(1, renewals)
        assertEquals(2, server.requestCount)
    }

    @Test
    fun a_403_never_renews_the_token() {
        server.enqueue(MockResponse().setResponseCode(403).setBody("{}"))
        var renewals = 0

        val response = EpicHttpClient.forTest(fastPolicy).send(
            HttpRequestSpec.ofText(
                method = "GET",
                url = url(),
                headers = listOf("Authorization" to "Bearer old"),
            ),
            AuthRepair {
                renewals += 1
                "fresh"
            }
        )

        assertEquals(403, response.status)
        assertEquals(0, renewals)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun a_timeout_is_one_plain_sentence_with_the_cause() {
        server.enqueue(MockResponse().setResponseCode(200).setBody("late").setBodyDelay(800, TimeUnit.MILLISECONDS))
        server.enqueue(MockResponse().setResponseCode(200).setBody("late").setBodyDelay(800, TimeUnit.MILLISECONDS))
        val policy = TimeoutPolicy(connectMs = 300, readMs = 150, writeMs = 300, callMs = 1_500)

        val failure = assertThrows<HttpFailure> {
            EpicHttpClient.forTest(policy).send(
                HttpRequestSpec.ofText(
                    method = "GET",
                    url = url("/user/0123456789abcdef0123456789abcdef?access_token=topsecret"),
                )
            )
        }

        val message = failure.message.orEmpty()
        assertTrue(message.startsWith("The request to "), "not one sentence with the host: $message")
        assertTrue(message.contains("timed out"), "the cause is missing: $message")
        assertFalse(message.contains("Network error"), "old vague wording is still there: $message")
        assertFalse(message.contains("0123456789abcdef0123456789abcdef"), "account id leaked: $message")
        assertFalse(message.contains("topsecret"), "token leaked: $message")
        assertEquals(2, server.requestCount, "a dropped call is tried once")
    }

    @Test
    fun a_reply_over_the_cap_fails_with_one_plain_sentence_and_no_retry() {
        server.enqueue(MockResponse().setResponseCode(200).setBody("x".repeat(64)))

        val failure = assertThrows<HttpFailure> {
            EpicHttpClient.forTest(fastPolicy, maxReplyBytes = 16).send(
                HttpRequestSpec.ofText(method = "GET", url = url())
            )
        }

        assertEquals(REPLY_TOO_LARGE, failure.message)
        assertEquals(1, server.requestCount, "a huge reply is not retried")
    }

    @Test
    fun the_log_never_holds_a_token_device_key_or_account_id() {
        server.enqueue(MockResponse().setResponseCode(200).setBody("ok"))
        val account = "0123456789abcdef0123456789abcdef"
        val token = "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxMjM0NTY3ODkwIn0.signature"
        val deviceKey = "a1b2c3d4e5f6a7b8c9d0e1f2a3b4c5d6"
        EpicHttpClient.forTest(fastPolicy).send(
            HttpRequestSpec.ofText(
                method = "GET",
                url = url("/user/$account?device_id=$deviceKey"),
                headers = listOf(
                    "Authorization" to "Bearer $token",
                    "X-Device-Key" to deviceKey,
                ),
            )
        )

        val log = logs.joinToString("\n")
        assertTrue(log.isNotEmpty(), "the client did not log the call")
        assertTrue(log.contains("<redacted>"), "nothing was masked: $log")
        assertFalse(log.contains(account), "account id in log: $log")
        assertFalse(log.contains(token), "token in log: $log")
        assertFalse(log.contains(deviceKey), "device key in log: $log")
    }
}
