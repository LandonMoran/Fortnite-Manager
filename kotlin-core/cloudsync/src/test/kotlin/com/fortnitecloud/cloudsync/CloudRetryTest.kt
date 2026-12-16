/**
 * The cloud calls retry exactly once after a refused token or a failed read.
 *
 * A 401 gets one fresh Epic token and the same request, with only the bearer
 * token changed. A 403 is final. A transient connection failure on a read gets
 * one more try after a short pause. Nothing loops.
 */
package com.fortnitecloud.cloudsync

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CloudRetryTest {

    private val account = "account-1234"
    private val oldToken = "old-token"
    private val freshToken = "fresh-token"
    private val fileName = "ClientSettings.Sav"

    private fun response(status: Int, body: ByteArray): ByteArray {
        val head = "HTTP/1.1 $status X\r\nContent-Type: application/json\r\n" +
            "Content-Length: ${body.size}\r\nConnection: close\r\n\r\n"
        return head.toByteArray(Charsets.ISO_8859_1) + body
    }

    private fun response(status: Int, body: String): ByteArray =
        response(status, body.toByteArray(Charsets.UTF_8))

    private fun listBody(name: String): String =
        """[{"uniqueFilename":"$name","length":21,"hash":"abc"}]"""

    private fun errorBody(code: String): String =
        """{"errorCode":"$code","errorMessage":"Epic refused the call"}"""

    private fun storage(
        server: StubServer,
        renew: (() -> String?)? = { freshToken },
        pauses: MutableList<Long>? = null,
    ): FortniteCloudStorage {
        val auth = EpicGamesAuth()
        auth.accessToken = oldToken
        auth.accountId = account
        return FortniteCloudStorage(
            auth = auth,
            baseUrl = "http://127.0.0.1:${server.port}",
            renewToken = renew,
            retryDelayMillis = 300L,
            pause = { millis -> pauses?.add(millis) },
        )
    }

    private fun headText(request: CapturedRequest): String =
        String(request.headers, Charsets.ISO_8859_1)

    private fun authHeader(request: CapturedRequest): String =
        headText(request).split("\r\n").first { it.startsWith("Authorization:") }

    /** The request head without the one header a renewal may change. */
    private fun withoutAuth(request: CapturedRequest): String =
        headText(request).split("\r\n")
            .filter { !it.startsWith("Authorization:") }
            .joinToString("\r\n")

    @Test
    fun `the list renews a refused token once and retries the same request`() {
        var renewals = 0
        StubServer(
            listOf(
                ScriptStep.Respond(response(401, errorBody("errors.com.epicgames.common.authentication_failed"))),
                ScriptStep.Respond(response(200, listBody(fileName))),
            )
        ).use { server ->
            val cloud = storage(server, renew = { renewals += 1; freshToken })

            val result = cloud.listFilesData()
            server.awaitRequests(2)

            assertTrue(result.success, result.message)
            assertEquals(1, result.files.size)
            assertEquals(1, renewals)
            assertEquals(freshToken, cloud.auth.accessToken, "the renewed token is kept for the next call")
            assertEquals(2, server.requests.size)
            assertEquals(withoutAuth(server.requests[0]), withoutAuth(server.requests[1]))
            assertTrue(authHeader(server.requests[0]).endsWith("bearer $oldToken"))
            assertTrue(authHeader(server.requests[1]).endsWith("bearer $freshToken"))
            assertTrue(
                headText(server.requests[1]).startsWith(
                    "GET /fortnite/api/cloudstorage/user/$account HTTP/1.1\r\n"
                )
            )
        }
    }

    @Test
    fun `a second 401 stops after one renewal and one retry`() {
        var renewals = 0
        StubServer(
            listOf(
                ScriptStep.Respond(response(401, errorBody("errors.com.epicgames.common.authentication_failed"))),
                ScriptStep.Respond(response(401, errorBody("errors.com.epicgames.common.authentication_failed"))),
            )
        ).use { server ->
            val cloud = storage(server, renew = { renewals += 1; freshToken })

            val result = cloud.listFilesData()
            server.awaitRequests(2)

            assertFalse(result.success)
            assertEquals(401, result.failure?.status)
            assertEquals(1, renewals)
            assertEquals(2, server.requests.size)
        }
    }

    @Test
    fun `a 403 is not retried and does not renew`() {
        var renewals = 0
        StubServer(
            listOf(ScriptStep.Respond(response(403, errorBody("errors.com.epicgames.common.missing_permission"))))
        ).use { server ->
            val cloud = storage(server, renew = { renewals += 1; freshToken })

            val result = cloud.listFilesData()
            server.awaitRequests(1)

            assertFalse(result.success)
            assertEquals(403, result.failure?.status)
            assertEquals(0, renewals)
            assertEquals(1, server.requests.size)
        }
    }

    @Test
    fun `a list connection failure gets one retry after a short pause`() {
        var renewals = 0
        val pauses = mutableListOf<Long>()
        StubServer(
            listOf(
                ScriptStep.CloseWithoutResponse,
                ScriptStep.Respond(response(200, listBody(fileName))),
            )
        ).use { server ->
            val cloud = storage(server, renew = { renewals += 1; freshToken }, pauses = pauses)

            val result = cloud.listFilesData()
            server.awaitRequests(2)

            assertTrue(result.success, result.message)
            assertEquals(1, result.files.size)
            assertEquals(2, server.requests.size)
            assertEquals(listOf(300L), pauses)
            assertEquals(0, renewals)
            assertEquals(withoutAuth(server.requests[0]), withoutAuth(server.requests[1]))
        }
    }

    @Test
    fun `a list that fails twice returns the real error after one retry`() {
        val pauses = mutableListOf<Long>()
        StubServer(
            listOf(
                ScriptStep.CloseWithoutResponse,
                ScriptStep.CloseWithoutResponse,
            )
        ).use { server ->
            val cloud = storage(server, pauses = pauses)

            val result = cloud.listFilesData()
            server.awaitRequests(2)

            assertFalse(result.success)
            assertEquals(null, result.failure?.status)
            assertTrue(
                result.failure?.detail.orEmpty().contains("closed connection"),
                result.failure?.detail
            )
            assertEquals(2, server.requests.size)
            assertEquals(listOf(300L), pauses)
        }
    }

    @Test
    fun `a download renews a refused token once and retries the same request`() {
        val bytes = "NEW-SETTINGS-BYTES".toByteArray(Charsets.ISO_8859_1)
        var renewals = 0
        StubServer(
            listOf(
                ScriptStep.Respond(response(401, errorBody("errors.com.epicgames.common.authentication_failed"))),
                ScriptStep.Respond(response(200, bytes)),
            )
        ).use { server ->
            val cloud = storage(server, renew = { renewals += 1; freshToken })

            val downloaded = cloud.downloadFileToBytes(fileName)
            server.awaitRequests(2)

            assertArrayEquals(bytes, downloaded)
            assertEquals(1, renewals)
            assertEquals(2, server.requests.size)
            assertEquals(withoutAuth(server.requests[0]), withoutAuth(server.requests[1]))
            assertTrue(authHeader(server.requests[0]).endsWith("bearer $oldToken"))
            assertTrue(authHeader(server.requests[1]).endsWith("bearer $freshToken"))
        }
    }

    @Test
    fun `a download connection failure gets one retry`() {
        val bytes = "NEW-SETTINGS-BYTES".toByteArray(Charsets.ISO_8859_1)
        val pauses = mutableListOf<Long>()
        StubServer(
            listOf(
                ScriptStep.CloseWithoutResponse,
                ScriptStep.Respond(response(200, bytes)),
            )
        ).use { server ->
            val cloud = storage(server, pauses = pauses)

            val downloaded = cloud.downloadFileToBytes(fileName)
            server.awaitRequests(2)

            assertArrayEquals(bytes, downloaded)
            assertEquals(2, server.requests.size)
            assertEquals(listOf(300L), pauses)
        }
    }

    @Test
    fun `an upload renews a refused PUT once with the same bytes and headers`() {
        val bytes = "GAME-SETTINGS-BYTES\u0000\u0001".toByteArray(Charsets.ISO_8859_1)
        var renewals = 0
        StubServer(
            listOf(
                ScriptStep.Respond(response(200, listBody(fileName))),
                ScriptStep.Respond(response(401, errorBody("errors.com.epicgames.common.authentication_failed"))),
                ScriptStep.Respond(response(200, "{}")),
            )
        ).use { server ->
            val cloud = storage(server, renew = { renewals += 1; freshToken })

            val message = cloud.uploadFileFromBytes(fileName, bytes)
            server.awaitRequests(3)

            assertTrue(message.startsWith("Replaced $fileName"), message)
            assertEquals(1, renewals)
            assertEquals(3, server.requests.size)
            val firstPut = server.requests[1]
            val secondPut = server.requests[2]
            assertEquals(withoutAuth(firstPut), withoutAuth(secondPut))
            assertArrayEquals(firstPut.body, secondPut.body)
            assertArrayEquals(bytes, secondPut.body)
            assertTrue(authHeader(firstPut).endsWith("bearer $oldToken"))
            assertTrue(authHeader(secondPut).endsWith("bearer $freshToken"))
            assertTrue(headText(secondPut).contains("Content-Type: application/octet-stream\r\n"))
            assertTrue(headText(secondPut).contains("Content-Length: ${bytes.size}\r\n"))
        }
    }

    @Test
    fun `a refused upload still stops after one renewal and one PUT retry`() {
        val bytes = "GAME-SETTINGS-BYTES".toByteArray(Charsets.ISO_8859_1)
        var renewals = 0
        StubServer(
            listOf(
                ScriptStep.Respond(response(200, listBody(fileName))),
                ScriptStep.Respond(response(401, errorBody("errors.com.epicgames.common.authentication_failed"))),
                ScriptStep.Respond(response(401, errorBody("errors.com.epicgames.common.authentication_failed"))),
            )
        ).use { server ->
            val cloud = storage(server, renew = { renewals += 1; freshToken })

            val thrown = try {
                cloud.uploadFileFromBytes(fileName, bytes)
                null
            } catch (e: CloudOperationException) {
                e
            }
            server.awaitRequests(3)

            assertTrue(thrown != null, "a second 401 did not fail")
            assertEquals(401, thrown!!.failure?.status)
            assertEquals(1, renewals)
            assertEquals(3, server.requests.size)
        }
    }

    @Test
    fun `a delete renews a refused token once and retries the same request`() {
        var renewals = 0
        StubServer(
            listOf(
                ScriptStep.Respond(response(401, errorBody("errors.com.epicgames.common.authentication_failed"))),
                ScriptStep.Respond(response(200, "{}")),
            )
        ).use { server ->
            val cloud = storage(server, renew = { renewals += 1; freshToken })

            val (success, message) = cloud.deleteFile(fileName)
            server.awaitRequests(2)

            assertTrue(success, message)
            assertEquals(1, renewals)
            assertEquals(2, server.requests.size)
            assertEquals(withoutAuth(server.requests[0]), withoutAuth(server.requests[1]))
            assertTrue(
                headText(server.requests[1]).startsWith(
                    "DELETE /fortnite/api/cloudstorage/user/$account/$fileName HTTP/1.1\r\n"
                )
            )
            assertTrue(authHeader(server.requests[0]).endsWith("bearer $oldToken"))
            assertTrue(authHeader(server.requests[1]).endsWith("bearer $freshToken"))
        }
    }
}
