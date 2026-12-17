package com.fortnitecloud.cloudsync

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

/** Malformed list replies fail plainly, and an upload never runs after a failed list check. */
class Audit15CloudTest {

    private fun response(status: Int, body: String): ByteArray {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val head = "HTTP/1.1 $status X\r\nContent-Type: application/json\r\n" +
            "Content-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
        return head.toByteArray(Charsets.ISO_8859_1) + bytes
    }

    private fun storage(server: StubServer): FortniteCloudStorage {
        val auth = EpicGamesAuth()
        auth.accessToken = "test-access-token"
        auth.accountId = "account-1234"
        return FortniteCloudStorage(auth, baseUrl = "http://127.0.0.1:${server.port}")
    }

    @Test
    fun every_malformed_file_list_is_a_failure_for_both_filters() {
        val malformed = listOf(
            "[1]",
            """{"files":5}""",
            """[{"uniqueFilename":5}]""",
            """[{"noName":true}]""",
        )
        for (body in malformed) {
            for (filter in listOf(true, false)) {
                StubServer(listOf(ScriptStep.Respond(response(200, body)))).use { server ->
                    val result = storage(server).listFilesData(filter)
                    server.awaitRequests(1)
                    assertFalse(result.success, body)
                    assertEquals(
                        "Unexpected response format: the file list is malformed",
                        result.message,
                        body,
                    )
                    assertTrue(result.files.isEmpty(), body)
                    assertEquals(0, result.filteredCount, body)
                }
            }
        }
    }

    @Test
    fun an_upload_stops_before_the_put_when_the_list_check_fails() {
        val body = """{"errorCode":"errors.com.epicgames.common.server_error"}"""
        StubServer(listOf(ScriptStep.Respond(response(500, body)))).use { server ->
            val thrown = assertThrows<CloudOperationException> {
                storage(server).uploadFileFromBytes("ClientSettings.Sav", "settings".toByteArray())
            }
            server.awaitRequests(1)
            assertEquals(1, server.requests.size, "only the list read is sent")
            val message = thrown.message.orEmpty()
            assertTrue(
                message.startsWith(
                    "Upload failed before replacing ClientSettings.Sav: " +
                        "the cloud file list could not be checked."
                ),
                message,
            )
            assertTrue(message.contains("Failed to list cloud storage files"), message)
        }
    }
}
