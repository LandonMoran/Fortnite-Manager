package com.fortnitecloud.cloudsync

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.nio.file.Files

/** A corrupt gzip or deflate reply fails plainly instead of becoming a raw body. */
class Audit14CloudDecodeTest {

    private fun encodedResponse(encoding: String, body: ByteArray): ByteArray {
        val head = "HTTP/1.1 200 OK\r\n" +
            "Content-Type: application/octet-stream\r\n" +
            "Content-Encoding: $encoding\r\n" +
            "Content-Length: ${body.size}\r\n" +
            "Connection: close\r\n\r\n"
        return head.toByteArray(Charsets.ISO_8859_1) + body
    }

    private fun storage(server: StubServer): FortniteCloudStorage {
        val auth = EpicGamesAuth()
        auth.accessToken = "test-access-token"
        auth.accountId = "account-1234"
        return FortniteCloudStorage(auth, baseUrl = "http://127.0.0.1:${server.port}")
    }

    @Test
    fun `a corrupt gzip or deflate reply fails with one plain sentence`() {
        for (encoding in listOf("gzip", "deflate")) {
            val response = encodedResponse(encoding, "not compressed data".toByteArray(Charsets.UTF_8))
            StubServer(listOf(ScriptStep.Respond(response))).use { server ->
                val error = assertThrows<CloudConnectionError> {
                    CloudHttpClient().get(
                        "http://127.0.0.1:${server.port}/fortnite/api/cloudstorage/user/test",
                        emptyMap(),
                    )
                }
                assertEquals(REPLY_DECOMPRESS_FAILED, error.message)
                assertFalse(error.transient)
            }
        }
    }

    @Test
    fun `a corrupt compressed download is reported as failed and keeps the old file`() {
        val folder = Files.createTempDirectory("cloud-download-bad-gzip")
        val target = folder.resolve("ClientSettings.Sav")
        Files.writeString(target, "OLD")
        val response = encodedResponse("gzip", "not compressed data".toByteArray(Charsets.UTF_8))

        StubServer(listOf(ScriptStep.Respond(response))).use { server ->
            val (success, message) = storage(server).downloadFile(
                "ClientSettings.Sav",
                target.toString(),
            )
            server.awaitRequests(1)

            assertFalse(success)
            assertTrue(message.startsWith("Download failed:"), message)
            assertTrue(message.contains(REPLY_DECOMPRESS_FAILED), message)
        }

        assertEquals("OLD", Files.readString(target), "the old file is untouched")
        val left = Files.list(folder).use { stream -> stream.map { it.fileName.toString() }.toList() }
        assertEquals(listOf("ClientSettings.Sav"), left, "no temporary file is left behind")
    }
}
