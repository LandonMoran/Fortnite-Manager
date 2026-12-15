package com.fortnitecloud.cloudsync

import com.fortnitecloud.epic.PYTHON_REQUESTS_USER_AGENT
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.ServerSocket
import java.net.SocketAddress
import java.net.URI
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicReference

/** A one-connection HTTP proxy that records what it was asked to tunnel. */
private class HttpProxyStub(private val response: ByteArray) : AutoCloseable {
    private val server = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
    val port: Int get() = server.localPort
    val connectHeads = CopyOnWriteArrayList<String>()
    val requestBytes = CopyOnWriteArrayList<ByteArray>()
    private val failure = AtomicReference<Throwable?>(null)

    private val thread = Thread({ serve() }, "proxy-stub").apply {
        isDaemon = true
        start()
    }

    private fun serve() {
        try {
            server.accept().use { socket ->
                val input = BufferedInputStream(socket.getInputStream())
                connectHeads.add(String(readHead(input), Charsets.ISO_8859_1))
                socket.getOutputStream().apply {
                    write("HTTP/1.1 200 Connection Established\r\n\r\n".toByteArray(Charsets.ISO_8859_1))
                    flush()
                }
                val head = readHead(input)
                val headText = String(head, Charsets.ISO_8859_1)
                val length = Regex("(?i)Content-Length:\\s*(\\d+)")
                    .find(headText)?.groupValues?.get(1)?.toIntOrNull() ?: 0
                val body = if (length > 0) readExactly(input, length) else ByteArray(0)
                requestBytes.add(head + body)
                socket.getOutputStream().apply {
                    write(response)
                    flush()
                }
            }
        } catch (error: Throwable) {
            failure.set(error)
        }
    }

    private fun readHead(input: BufferedInputStream): ByteArray {
        val out = ByteArrayOutputStream()
        var previous = -1
        while (true) {
            val value = input.read()
            if (value == -1) break
            out.write(value)
            if (previous == '\r'.code && value == '\n'.code &&
                out.size() >= 4 && String(out.toByteArray()).endsWith("\r\n\r\n")
            ) {
                break
            }
            previous = value
        }
        return out.toByteArray()
    }

    private fun readExactly(input: BufferedInputStream, length: Int): ByteArray {
        val bytes = ByteArray(length)
        var offset = 0
        while (offset < length) {
            val read = input.read(bytes, offset, length - offset)
            if (read == -1) break
            offset += read
        }
        return bytes
    }

    fun failureOrNull(): Throwable? = failure.get()

    override fun close() {
        server.close()
        thread.join(2_000)
    }
}

/** Cloud sync uses the phone's proxy, with the same origin request bytes. */
class CloudProxyTest {

    @Test
    fun `the request goes through the selected proxy with unchanged bytes`() {
        val body = """{"ok":true}"""
        val response = (
            "HTTP/1.1 200 OK\r\n" +
                "Content-Type: application/json\r\n" +
                "Content-Length: ${body.length}\r\n\r\n" +
                body
            ).toByteArray(Charsets.ISO_8859_1)
        HttpProxyStub(response).use { proxy ->
            val previous = ProxySelector.getDefault()
            ProxySelector.setDefault(object : ProxySelector() {
                override fun select(uri: URI): List<Proxy> =
                    listOf(Proxy(Proxy.Type.HTTP, InetSocketAddress("127.0.0.1", proxy.port)))

                override fun connectFailed(uri: URI?, sa: SocketAddress?, ioe: IOException?) {}
            })
            try {
                val result = CloudHttpClient().get(
                    "http://fortnite.invalid/hello?x=1",
                    mapOf("X-Test" to "yes"),
                )

                assertEquals(200, result.status)
                assertEquals(body, result.text)
                proxy.failureOrNull()?.let { throw AssertionError("proxy failed", it) }
                assertEquals(1, proxy.connectHeads.size)
                assertTrue(
                    proxy.connectHeads.single().startsWith(
                        "CONNECT fortnite.invalid:80 HTTP/1.1\r\n"
                    ),
                    "the proxy was not asked for the right tunnel: " + proxy.connectHeads.single()
                )
                val expected = (
                    "GET /hello?x=1 HTTP/1.1\r\n" +
                        "Host: fortnite.invalid\r\n" +
                        "User-Agent: $PYTHON_REQUESTS_USER_AGENT\r\n" +
                        "Accept-Encoding: gzip, deflate\r\n" +
                        "Accept: */*\r\n" +
                        "Connection: keep-alive\r\n" +
                        "X-Test: yes\r\n\r\n"
                    ).toByteArray(Charsets.ISO_8859_1)
                assertArrayEquals(expected, proxy.requestBytes.single())
            } finally {
                ProxySelector.setDefault(previous)
            }
        }
    }
}
