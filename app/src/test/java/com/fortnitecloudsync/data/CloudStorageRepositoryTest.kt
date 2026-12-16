package com.fortnitecloudsync.data

import com.fortnitecloud.cloudsync.CloudOperationException
import com.fortnitecloud.cloudsync.EpicCloudFailure
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A failed cloud call keeps its real status but never writes the account id or
 * the bearer token to the message the Log screen shows.
 */
class CloudStorageRepositoryTest {

    private val account = "0123456789abcdef0123456789abcdef"
    private val token = "eg1~secret-token-value-123"
    private val fileName = "ClientSettings.Sav"

    private fun auth(): AuthRepository {
        val auth = mockk<AuthRepository>()
        every { auth.accessToken } returns token
        every { auth.accountId } returns account
        return auth
    }

    @Test
    fun a_failed_list_hides_the_account_and_token_from_the_message_and_log() = runBlocking {
        val url = "https://fortnite-public-service-prod11.ol.epicgames.com" +
            "/fortnite/api/cloudstorage/user/$account"
        val raw = "Failed to list cloud storage files: 401 Client Error: Unauthorized for url: $url" +
            "\nStatus: 401\nResponse: bearer $token"
        val failure = EpicCloudFailure(
            method = "GET",
            path = "/fortnite/api/cloudstorage/user/{account}",
            status = 401,
            body = """{"path":"$url","auth":"bearer $token"}""",
            source = "FortniteCloudStorage.listFilesData -> CloudHttpClient.get",
        )
        val logged = mutableListOf<String>()
        val repository = CloudStorageRepository(
            auth = auth(),
            listFilesCall = { _, _, _ ->
                ListFilesResult(false, raw, emptyList(), 0, failure)
            },
            logDebug = { message -> logged.add(message) },
            logError = {},
        )

        val error = repository.listFiles().exceptionOrNull()
        val message = error?.message.orEmpty()

        assertTrue("the 401 status is missing: $message", message.contains("401"))
        assertFalse("the account id reached the message: $message", message.contains(account))
        assertFalse("the token reached the message: $message", message.contains(token))
        assertFalse("the account id reached the log: $logged", logged.single().contains(account))
        assertFalse("the token reached the log: $logged", logged.single().contains(token))
    }

    @Test
    fun a_failed_download_keeps_its_status_and_hides_the_account() = runBlocking {
        val url = "https://fortnite-public-service-prod11.ol.epicgames.com" +
            "/fortnite/api/cloudstorage/user/$account/$fileName"
        val repository = CloudStorageRepository(
            auth = auth(),
            downloadFileCall = { _, _, _ ->
                throw CloudOperationException("Download failed: 500 Server Error: Server Error for url: $url")
            },
            logDebug = {},
            logError = {},
        )

        val error = repository.downloadFile(fileName).exceptionOrNull()
        val message = error?.message.orEmpty()

        assertTrue("the 500 status is missing: $message", message.contains("500"))
        assertTrue("the real cause is missing: $message", message.contains("Download failed"))
        assertFalse("the account id reached the message: $message", message.contains(account))
        assertFalse("the token reached the message: $message", message.contains(token))
    }

    @Test
    fun a_refused_download_says_the_sign_in_was_refused() = runBlocking {
        val failure = EpicCloudFailure(
            method = "GET",
            path = "/fortnite/api/cloudstorage/user/{account}/$fileName",
            status = 401,
            source = "FortniteCloudStorage.downloadFileBytes -> CloudHttpClient.get",
        )
        val repository = CloudStorageRepository(
            auth = auth(),
            downloadFileCall = { _, _, _ -> throw CloudOperationException("Download failed", failure) },
            logDebug = {},
            logError = {},
        )

        val message = repository.downloadFile(fileName).exceptionOrNull()?.message.orEmpty()

        assertTrue("a 401 download must say the sign-in was refused: $message",
            message.contains("Sign in again"))
        assertFalse("the account id reached the message: $message", message.contains(account))
    }

    @Test
    fun a_refused_delete_says_a_new_sign_in_will_not_help() = runBlocking {
        val failure = EpicCloudFailure(
            method = "DELETE",
            path = "/fortnite/api/cloudstorage/user/{account}/$fileName",
            status = 403,
            source = "FortniteCloudStorage.deleteFileOutcome -> CloudHttpClient.delete",
        )
        val repository = CloudStorageRepository(
            auth = auth(),
            deleteFileCall = { _, _, _ -> throw CloudOperationException("Deletion failed", failure) },
            logDebug = {},
            logError = {},
        )

        val message = repository.deleteFile(fileName).exceptionOrNull()?.message.orEmpty()

        assertTrue("a 403 delete must say a new sign-in will not help: $message",
            message.contains("A new sign-in will not help"))
        assertFalse("the account id reached the message: $message", message.contains(account))
    }
}
