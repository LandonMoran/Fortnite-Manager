package com.fortnitecloud.cloudsync

import com.fortnitecloud.epic.PYTHON_REQUESTS_USER_AGENT
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * The save call, proved byte for byte against the Python module's captured request.
 *
 * `kotlin-core/fixtures/generate_cloudsync_fixtures.py` ran the real Python `upload_file` against
 * a raw stub and stored its request bytes in `recordings.json`. This test runs the same call the
 * app makes for a settings save (`FortniteCloudStorage.uploadFileFromBytes`), then checks the
 * request line, the header names in order, every header value, and the body bytes against that
 * recording. Nothing is compared as a shape: every line and every byte must be Python's.
 */
class CloudSaveRequestTest {

    private val recordings = Recordings.load()

    /** The bytes the Python recorder saved. */
    private val saveBytes = "GAME-SETTINGS-BYTES\u0000\u0001".toByteArray(Charsets.ISO_8859_1)

    private val pythonCase get() = recordings.cases.getValue("upload_replace")

    private fun storageAt(base: String): FortniteCloudStorage {
        val auth = EpicGamesAuth()
        auth.accessToken = "test-access-token"
        auth.accountId = "account-1234"
        return FortniteCloudStorage(auth, baseUrl = base)
    }

    /** `127.0.0.1:<port>` is the stub's own address in both recordings. */
    private fun normalize(text: String): String =
        Regex("""127\.0\.0\.1:\d+""").replace(text, "127.0.0.1:PORT")

    private fun lines(head: ByteArray): List<String> =
        normalize(String(head, Charsets.ISO_8859_1)).split("\r\n").filter { it.isNotEmpty() }

    @Test
    fun `the save request head and body are the Python module's bytes`() {
        val case = pythonCase
        StubServer(case.script).use { server ->
            val saved = storageAt("http://127.0.0.1:${server.port}")
                .uploadFileFromBytes("ClientSettings.Sav", saveBytes)
            server.awaitRequests(2)

            assertEquals("Replaced ClientSettings.Sav (21 bytes)\nStatus: 200", saved)
            assertEquals(2, server.requests.size, "Python lists the files, then sends one PUT")
            assertEquals("exact", case.requests[1].compare)

            // The whole head, line for line, is Python's head.
            assertEquals(
                lines(case.requests[1].headers),
                lines(server.requests[1].headers),
                "the save request head",
            )
            assertArrayEquals(
                case.requests[1].body,
                server.requests[1].body,
                "the save request body",
            )
            assertArrayEquals(saveBytes, server.requests[1].body, "the file's own bytes")
        }
    }

    @Test
    fun `the save request names its method, path and headers in order`() {
        val case = pythonCase
        StubServer(case.script).use { server ->
            storageAt("http://127.0.0.1:${server.port}")
                .uploadFileFromBytes("ClientSettings.Sav", saveBytes)
            server.awaitRequests(2)

            val head = lines(server.requests[1].headers)
            assertEquals(
                "PUT /fortnite/api/cloudstorage/user/account-1234/ClientSettings.Sav HTTP/1.1",
                head[0],
            )
            assertEquals(
                listOf(
                    "Host",
                    "User-Agent",
                    "Accept-Encoding",
                    "Accept",
                    "Connection",
                    "Authorization",
                    "Content-Type",
                    "Content-Length",
                ),
                head.drop(1).map { it.substringBefore(':') },
                "header names, in order",
            )
            assertEquals("127.0.0.1:PORT", head[1].substringAfter(": "))
            assertEquals(PYTHON_REQUESTS_USER_AGENT, head[2].substringAfter(": "))
            assertEquals("gzip, deflate", head[3].substringAfter(": "))
            assertEquals("*/*", head[4].substringAfter(": "))
            assertEquals("keep-alive", head[5].substringAfter(": "))
            assertEquals("bearer test-access-token", head[6].substringAfter(": "))
            assertEquals("application/octet-stream", head[7].substringAfter(": "))
            assertEquals(saveBytes.size.toString(), head[8].substringAfter(": "))
            // A body with a length is never sent chunked, and never given a content encoding.
            assertTrue(head.none { it.startsWith("Transfer-Encoding", ignoreCase = true) })
            assertTrue(head.none { it.startsWith("Content-Encoding", ignoreCase = true) })
            // The request line and the headers are separated by one empty line, as requests sends.
            val raw = normalize(String(server.requests[1].headers, Charsets.ISO_8859_1))
            assertTrue(raw.endsWith("\r\n\r\n"), "the head ends with the blank line")
        }
    }

    /**
     * The recording cannot show the host: the stub is `127.0.0.1`. This pins the host the save
     * goes to, so a change to the production URL cannot pass the byte test above.
     */
    @Test
    fun `the save goes to the host the Python module used`() {
        assertEquals("https://fortnite-public-service-prod11.ol.epicgames.com", FORTNITE_BASE_URL)
    }
}
