package com.fortnitecloud.cloudsync

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** The HTTP status, Epic errorCode and response body are kept for the save log. */
class CloudFailureDetailsTest {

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

    private fun uploadFailure(status: Int, errorCode: String) {
        val body = """{"errorCode":"$errorCode","errorMessage":"Epic refused the call"}"""
        val listBody = """[{"uniqueFilename":"ClientSettings.Sav","length":21,"hash":"abc"}]"""
        val script = listOf(
            ScriptStep.Respond(response(200, listBody)),
            ScriptStep.Respond(response(status, body)),
        )
        StubServer(script).use { server ->
            val thrown = try {
                storage(server).uploadFileFromBytes("ClientSettings.Sav", "settings".toByteArray())
                null
            } catch (e: CloudOperationException) {
                e
            }
            server.awaitRequests(2)
            assertNotNull(thrown, "a $status upload did not fail")
            val failure = thrown!!.failure
            assertNotNull(failure, "the $status failure has no details")
            assertEquals(status, failure!!.status)
            assertEquals(errorCode, failure.errorCode)
            assertEquals(body, failure.body)
            assertEquals("PUT", failure.method)
            assertTrue(failure.path.contains("/fortnite/api/cloudstorage/user/{account}/ClientSettings.Sav"))
            assertTrue(!failure.path.contains("account-1234"), "the account id is in the failure path")
            assertTrue(failure.source.contains("FortniteCloudStorage.uploadFileBytes"))
            assertTrue(failure.source.contains("CloudHttpClient.put"))
            assertTrue(thrown.message.orEmpty().contains("Status: $status"))
        }
    }

    @Test
    fun `a 403 upload keeps its status and error code`() {
        uploadFailure(403, "errors.com.epicgames.common.missing_permission")
    }

    @Test
    fun `a 500 upload keeps its status and error code`() {
        uploadFailure(500, "errors.com.epicgames.common.server_error")
    }

    @Test
    fun `a refused download keeps its status and error code`() {
        val body = """{"errorCode":"errors.com.epicgames.common.authentication_failed","errorMessage":"No"}"""
        StubServer(listOf(ScriptStep.Respond(response(401, body)))).use { server ->
            val thrown = try {
                storage(server).downloadFileToBytes("ClientSettings.Sav")
                null
            } catch (e: CloudOperationException) {
                e
            }
            server.awaitRequests(1)
            assertNotNull(thrown, "a 401 download did not fail")
            val failure = thrown!!.failure
            assertNotNull(failure, "the 401 download has no details")
            assertEquals(401, failure!!.status)
            assertEquals("errors.com.epicgames.common.authentication_failed", failure.errorCode)
            assertEquals(body, failure.body)
            assertEquals("GET", failure.method)
            assertTrue(failure.path.contains("/fortnite/api/cloudstorage/user/{account}/ClientSettings.Sav"))
            assertTrue(!failure.path.contains("account-1234"), "the account id is in the failure path")
            assertTrue(thrown.message.orEmpty().contains("Download failed"))
        }
    }

    @Test
    fun `a refused delete keeps its status and error code`() {
        val body = """{"errorCode":"errors.com.epicgames.common.missing_permission","errorMessage":"No"}"""
        StubServer(listOf(ScriptStep.Respond(response(403, body)))).use { server ->
            val outcome = storage(server).deleteFileOutcome("ClientSettings.Sav")
            server.awaitRequests(1)
            assertTrue(!outcome.success)
            val failure = outcome.failure
            assertNotNull(failure, "the 403 delete has no details")
            assertEquals(403, failure!!.status)
            assertEquals("errors.com.epicgames.common.missing_permission", failure.errorCode)
            assertEquals(body, failure.body)
            assertEquals("DELETE", failure.method)
            assertTrue(failure.path.contains("/fortnite/api/cloudstorage/user/{account}/ClientSettings.Sav"))
            assertTrue(!failure.path.contains("account-1234"), "the account id is in the failure path")
            assertTrue(outcome.message.contains("Deletion failed"))
        }
    }

    @Test
    fun `a failed listing keeps its status and error code`() {
        val body = """{"errorCode":"errors.com.epicgames.common.authentication_failed","errorMessage":"No"}"""
        StubServer(listOf(ScriptStep.Respond(response(401, body)))).use { server ->
            val result = storage(server).listFilesData()
            server.awaitRequests(1)
            assertTrue(!result.success)
            val failure = result.failure
            assertNotNull(failure, "the failed listing has no details")
            assertEquals(401, failure!!.status)
            assertEquals("errors.com.epicgames.common.authentication_failed", failure.errorCode)
            assertEquals(body, failure.body)
            assertEquals("GET", failure.method)
            assertTrue(failure.path.contains("/fortnite/api/cloudstorage/user/{account}"))
            assertTrue(failure.path.contains("account-1234").not())
        }
    }
}
