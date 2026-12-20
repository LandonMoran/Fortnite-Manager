package com.fortnitecloud.discovery

import okhttp3.ConnectionSpec
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.TlsVersion
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class BrowserTlsTransportTest {

    @Test
    fun `browser client uses HTTP2 and Chrome cipher order with redirects on`() {
        val client = BrowserTlsTransport.browserClient()

        assertEquals(listOf(Protocol.HTTP_2, Protocol.HTTP_1_1), client.protocols)
        assertEquals(listOf(BrowserTlsTransport.CHROME_TLS), client.connectionSpecs)
        assertTrue(client.followRedirects)
        assertTrue(client.followSslRedirects)
        assertFalse(client.retryOnConnectionFailure)

        val spec = BrowserTlsTransport.CHROME_TLS
        assertTrue(spec.isTls)
        assertEquals(listOf(TlsVersion.TLS_1_3, TlsVersion.TLS_1_2), spec.tlsVersions)
        assertEquals(
            BrowserTlsTransport.CHROME_CIPHERS.joinToString(","),
            spec.cipherSuites?.joinToString(","),
        )
        assertTrue(spec.supportsTlsExtensions)
        assertEquals("TLS_AES_128_GCM_SHA256", BrowserTlsTransport.CHROME_CIPHERS.first())
    }

    @Test
    fun `browser request keeps caller headers in order and drops stack owned host`() {
        val request = BrowserTlsTransport.requestFor(
            DiscoveryRequest(
                method = "GET",
                url = "https://fortnite.gg/creative",
                headers = listOf(
                    "User-Agent" to "UA",
                    "Host" to "wrong.example",
                    "Sec-CH-UA" to "\"Chromium\";v=\"120\"",
                    "Referer" to "https://fortnite.gg/",
                ),
            )
        )

        assertEquals("https://fortnite.gg/creative", request.url.toString())
        assertEquals(
            listOf("User-Agent", "Sec-CH-UA", "Referer"),
            (0 until request.headers.size).map { request.headers.name(it) },
        )
        assertEquals("UA", request.header("User-Agent"))
    }

    @Test
    fun `browser transport sends one direct request and reads the body`() {
        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(200).setBody("ok"))
        server.start()
        try {
            // MockWebServer is plain HTTP. Production uses the TLS-only client
            // checked in the first test; this test checks send and read.
            val testClient = OkHttpClient.Builder()
                .protocols(listOf(Protocol.HTTP_1_1))
                .connectionSpecs(listOf(ConnectionSpec.CLEARTEXT))
                .build()
            val transport = BrowserTlsTransport { testClient }
            val response = transport.send(
                DiscoveryRequest(
                    method = "GET",
                    url = server.url("/creative").toString(),
                    headers = listOf(
                        "User-Agent" to "UA",
                        "Sec-CH-UA" to "chrome",
                    ),
                )
            )

            assertEquals(200, response.status)
            assertEquals("ok", response.body)
            val recorded = server.takeRequest()
            assertEquals("UA", recorded.getHeader("User-Agent"))
            assertEquals("chrome", recorded.getHeader("Sec-CH-UA"))
        } finally {
            server.shutdown()
        }
    }
}
