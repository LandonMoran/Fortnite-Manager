/**
 * The cloud answers that used to read as an empty account, and the download that wrote in place.
 *
 * A reply with none of the known keys is a failure, so the screen says so instead of "0 files".
 * A download writes beside the target and moves it into place, so a failed save never leaves a
 * short file where the old one was.
 */
package com.fortnitecloud.cloudsync

import com.google.gson.JsonParser
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.attribute.BasicFileAttributes

class CloudReplyTest {
    private fun response(status: Int, body: ByteArray): ByteArray {
        val head = "HTTP/1.1 $status X\r\nContent-Type: application/json\r\n" +
            "Content-Length: ${body.size}\r\nConnection: close\r\n\r\n"
        return head.toByteArray(Charsets.ISO_8859_1) + body
    }

    private fun response(status: Int, body: String): ByteArray =
        response(status, body.toByteArray(Charsets.UTF_8))

    /** Point the module-level objects at the stub, as the replay test does. */
    private fun prepare(server: StubServer) {
        CloudSyncBackend.AUTH.clearSession()
        CloudSyncBackend.AUTH.accessToken = "test-access-token"
        CloudSyncBackend.AUTH.accountId = "account-1234"
        CloudSyncBackend.AUTH.accountBaseUrl = "http://127.0.0.1:${server.port}"
        CloudSyncBackend.CLOUD.baseUrl = "http://127.0.0.1:${server.port}"
    }

    @Test
    fun `a reply with none of the known keys is a failure`() {
        StubServer(listOf(ScriptStep.Respond(response(200, """{"somethingElse": 1}""")))).use { server ->
            prepare(server)

            val json = JsonParser.parseString(CloudSyncBackend.listFilesJson()).asJsonObject

            assertFalse(json["success"].asBoolean, "an unreadable reply is a failure")
            assertTrue(
                json["message"].asString.startsWith("Unexpected response format:"),
                json["message"].asString,
            )
        }
    }

    @Test
    fun `a reply that is not an object or a list is a failure`() {
        StubServer(listOf(ScriptStep.Respond(response(200, "5")))).use { server ->
            prepare(server)

            val json = JsonParser.parseString(CloudSyncBackend.listFilesJson()).asJsonObject

            assertFalse(json["success"].asBoolean, "an unreadable reply is a failure")
            assertTrue(
                json["message"].asString.startsWith("Unexpected response type:"),
                json["message"].asString,
            )
        }
    }

    @Test
    fun `the cloud sign-in answers with the token lifetimes`() {
        val body = """{"access_token":"an-access-token","account_id":"an-account",""" +
            """"refresh_token":"a-refresh-token","expires_in":7200,"refresh_expires_in":86400}"""
        StubServer(listOf(ScriptStep.Respond(response(200, body)))).use { server ->
            prepare(server)

            val json = JsonParser.parseString(CloudSyncBackend.exchangeCodeLoginJson("code")).asJsonObject

            assertTrue(json["success"].asBoolean, json["message"].asString)
            assertEquals(7200L, json["expires_in"].asLong)
            assertEquals(86400L, json["refresh_expires_in"].asLong)
        }
    }

    @Test
    fun `a download replaces the file instead of writing in place`() {
        val body = "NEW-SETTINGS-BYTES".toByteArray(Charsets.ISO_8859_1)
        val folder = Files.createTempDirectory("cloud-download")
        val target = folder.resolve("ClientSettings.Sav")
        Files.writeString(target, "OLD")
        val before = Files.readAttributes(target, BasicFileAttributes::class.java).fileKey()

        StubServer(listOf(ScriptStep.Respond(response(200, body)))).use { server ->
            prepare(server)

            val (success, message) = CloudSyncBackend.CLOUD.downloadFile(
                "ClientSettings.Sav",
                target.toString(),
            )

            assertTrue(success, message)
        }

        assertArrayEquals(body, Files.readAllBytes(target), "the whole body is in the file")
        val after = Files.readAttributes(target, BasicFileAttributes::class.java).fileKey()
        if (before != null && after != null) {
            assertNotEquals(before, after, "the file was replaced, not written in place")
        }
        val left = Files.list(folder).use { stream -> stream.map { it.fileName.toString() }.toList() }
        assertEquals(listOf("ClientSettings.Sav"), left, "no temporary file is left behind")
    }

    @Test
    fun `a failed download keeps the old file`() {
        val folder = Files.createTempDirectory("cloud-download-fail")
        val target = folder.resolve("ClientSettings.Sav")
        Files.writeString(target, "OLD")

        StubServer(listOf(ScriptStep.Respond(response(500, "{}")))).use { server ->
            prepare(server)

            val (success, _) = CloudSyncBackend.CLOUD.downloadFile(
                "ClientSettings.Sav",
                target.toString(),
            )

            assertFalse(success)
        }

        assertEquals("OLD", Files.readString(target), "the old file is untouched")
    }
}
