package com.fortnitecloudsync.data

import com.fortnitecloud.cloudsync.EpicCloudFailure
import com.fortnitecloudsync.data.model.CloudFile
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The settings save, proved end to end without a phone or Epic's server.
 *
 * Each test here fails on the old save that called success after the PUT: the hash that never
 * changes said Saved, the bytes sent were not compared with Epic's listing, and a 403 or 500
 * lost its status and errorCode.
 */
class SettingsSaveFlowTest {

    private val fileName = "ClientSettingsXSX.Sav"
    private val oldBytes = "OLD-SETTINGS-BYTES".toByteArray(Charsets.ISO_8859_1)
    private val newBytes = "NEW-SETTINGS-BYTES\u0000\u0001".toByteArray(Charsets.ISO_8859_1)
    private val oldHash = SettingsSaveGuard.sha1(oldBytes)
    private val newHash = SettingsSaveGuard.sha1(newBytes)

    private fun cloudFile(hash: String?) = CloudFile(
        uniqueFilename = fileName,
        length = newBytes.size.toLong(),
        lastModified = "2026-12-15T00:00:00Z",
        hash = hash,
    )

    private fun listing(hash: String?): suspend () -> Result<Pair<List<CloudFile>, Int>> = {
        Result.success(listOf(cloudFile(hash)) to 0)
    }

    private fun listings(
        beforeHash: String?,
        afterHash: String?,
    ): suspend () -> Result<Pair<List<CloudFile>, Int>> {
        var call = 0
        return {
            call += 1
            Result.success(listOf(cloudFile(if (call == 1) beforeHash else afterHash)) to 0)
        }
    }

    private fun runSave(
        beforeHash: String?,
        afterHash: String?,
        loadedSha1: String? = oldHash,
        build: suspend () -> ByteArray = { newBytes },
        upload: suspend (String, ByteArray) -> Result<String> = { _, _ ->
            Result.success("Replaced $fileName\nStatus: 200")
        },
        onBeforeUpload: suspend () -> Unit = {},
        secrets: List<String> = emptyList(),
    ): SettingsSaveOutcome = runBlocking {
        SettingsSaveFlow().run(
            fileName = fileName,
            loadedSha1 = loadedSha1,
            listFiles = listings(beforeHash, afterHash),
            buildBytes = build,
            upload = upload,
            beforeUpload = onBeforeUpload,
            secrets = secrets,
        )
    }

    @Test
    fun a_listing_hash_that_never_changes_reports_failure_not_success() {
        var uploads = 0
        val outcome = runSave(
            beforeHash = oldHash,
            afterHash = oldHash,
            upload = { _, _ ->
                uploads += 1
                Result.success("Replaced $fileName\nStatus: 200")
            },
        )

        assertEquals("the upload was sent once", 1, uploads)
        assertFalse("a saved file whose hash never changed was called saved", outcome.saved)
        assertTrue(
            "the failure does not say Epic's copy does not match: ${outcome.sentence}",
            outcome.sentence.contains("does not match"),
        )
        assertTrue(
            "the failure does not show what Epic holds: ${outcome.sentence}",
            outcome.sentence.contains(oldHash),
        )
        assertFalse(
            "the failure claimed the file was saved: ${outcome.sentence}",
            outcome.sentence.contains("saved to your Epic account"),
        )
        assertTrue(
            "the failing step is not in the log: ${outcome.logLines}",
            outcome.logLines.single().contains("step 3"),
        )
    }

    @Test
    fun a_matching_hash_reports_success_and_names_the_file() {
        val outcome = runSave(
            beforeHash = oldHash,
            afterHash = newHash,
        )

        assertTrue("a proved save was not saved", outcome.saved)
        assertEquals(
            "ClientSettingsXSX.Sav saved to your Epic account.",
            outcome.sentence,
        )
        assertArrayEquals(newBytes, outcome.bytes)
        assertTrue("a proved save wrote a failure log", outcome.logLines.isEmpty())
    }

    @Test
    fun a_403_carries_its_status_and_error_code() {
        val body = """{"errorCode":"errors.com.epicgames.common.missing_permission","errorMessage":"No permission"}"""
        val failure = EpicCloudFailure(
            method = "PUT",
            path = "/fortnite/api/cloudstorage/user/{account}/$fileName",
            status = 403,
            errorCode = "errors.com.epicgames.common.missing_permission",
            body = body,
            source = "FortniteCloudStorage.uploadFileBytes -> CloudHttpClient.put",
        )
        val outcome = runSave(
            beforeHash = oldHash,
            afterHash = newHash,
            upload = { _, _ -> Result.failure(CloudCallException("Upload failed: 403", failure)) },
        )

        assertFalse(outcome.saved)
        assertTrue("the 403 status is missing: ${outcome.sentence}", outcome.sentence.contains("403"))
        assertTrue(
            "the errorCode is missing: ${outcome.sentence}",
            outcome.sentence.contains("errors.com.epicgames.common.missing_permission"),
        )
        assertFalse(
            "a refusal from Epic told him to check his connection: ${outcome.sentence}",
            outcome.sentence.contains("check your connection"),
        )
        val log = outcome.logLines.single()
        assertTrue("the call is missing: $log", log.contains("PUT /fortnite/api/cloudstorage/user/{account}/$fileName"))
        assertTrue("the file name is missing: $log", log.contains(fileName))
        assertTrue("the status is missing: $log", log.contains("Status: 403"))
        assertTrue("the errorCode is missing: $log", log.contains("errors.com.epicgames.common.missing_permission"))
        assertTrue("the body is missing: $log", log.contains(body))
        assertTrue("the code location is missing: $log", log.contains("FortniteCloudStorage.uploadFileBytes -> CloudHttpClient.put"))
    }

    @Test
    fun a_500_carries_its_status_and_error_code() {
        val body = """{"errorCode":"errors.com.epicgames.common.server_error","errorMessage":"Server Error"}"""
        val failure = EpicCloudFailure(
            method = "PUT",
            path = "/fortnite/api/cloudstorage/user/{account}/$fileName",
            status = 500,
            errorCode = "errors.com.epicgames.common.server_error",
            body = body,
            source = "FortniteCloudStorage.uploadFileBytes -> CloudHttpClient.put",
        )
        val outcome = runSave(
            beforeHash = oldHash,
            afterHash = newHash,
            upload = { _, _ -> Result.failure(CloudCallException("Upload failed: 500", failure)) },
        )

        assertFalse(outcome.saved)
        assertTrue("the 500 status is missing: ${outcome.sentence}", outcome.sentence.contains("500"))
        assertTrue(
            "the errorCode is missing: ${outcome.sentence}",
            outcome.sentence.contains("errors.com.epicgames.common.server_error"),
        )
        assertTrue(
            "the log does not carry the status and code: ${outcome.logLines}",
            outcome.logLines.single().contains("Status: 500") &&
                outcome.logLines.single().contains("errors.com.epicgames.common.server_error"),
        )
    }

    @Test
    fun a_save_is_refused_when_the_file_changed_since_the_editor_opened_it() {
        var uploads = 0
        val outcome = runSave(
            beforeHash = "a-different-hash-from-the-game",
            afterHash = newHash,
            upload = { _, _ ->
                uploads += 1
                Result.success("Replaced $fileName\nStatus: 200")
            },
        )

        assertEquals("the save sent a PUT after the refusal", 0, uploads)
        assertFalse(outcome.saved)
        assertEquals(SettingsSaveGuard.CHANGED_ON_CLOUD, outcome.sentence)
        assertTrue(
            "the refused step is not in the log: ${outcome.logLines}",
            outcome.logLines.single().contains("step 1"),
        )
    }

    @Test
    fun a_missing_cloud_hash_refuses_with_not_checked_and_sends_no_put() {
        var uploads = 0
        val outcome = runSave(
            beforeHash = null,
            afterHash = newHash,
            upload = { _, _ ->
                uploads += 1
                Result.success("Replaced $fileName\nStatus: 200")
            },
        )

        assertEquals("the save sent a PUT without a cloud hash", 0, uploads)
        assertFalse(outcome.saved)
        assertEquals(SettingsSaveGuard.HASH_NOT_CHECKED, outcome.sentence)
        assertTrue(
            "the refused step is not in the log: ${outcome.logLines}",
            outcome.logLines.single().contains("step 1"),
        )
    }

    @Test
    fun the_bytes_sent_are_the_bytes_the_editor_built_byte_for_byte() {
        var sent: ByteArray? = null
        val built = ByteArray(257) { index -> (index % 251).toByte() }
        val outcome = runSave(
            beforeHash = oldHash,
            afterHash = SettingsSaveGuard.sha1(built),
            build = { built },
            upload = { _, bytes ->
                sent = bytes.copyOf()
                Result.success("Replaced $fileName\nStatus: 200")
            },
        )

        assertTrue(outcome.saved)
        assertArrayEquals("the upload did not send the built bytes", built, sent)
        assertArrayEquals("the outcome did not keep the built bytes", built, outcome.bytes)
    }

    @Test
    fun the_failure_log_has_the_body_prefix_and_never_a_secret() {
        val accountId = "0123456789abcdef0123456789abcdef"
        val token = "eg1~secret-token-value-123"
        val deviceKey = "device-key-secret-999"
        val longBody = "A".repeat(200) + "B".repeat(30)
        val prefixLog = SettingsSaveLog.line(
            step = "step 2: PUT the edited file once",
            fileName = fileName,
            failure = EpicCloudFailure(
                method = "PUT",
                path = "/fortnite/api/cloudstorage/user/{account}/$fileName",
                status = 403,
                errorCode = "errors.com.epicgames.common.missing_permission",
                body = longBody,
                source = "FortniteCloudStorage.uploadFileBytes -> CloudHttpClient.put",
            ),
        )
        assertTrue("the first 200 body characters are missing", prefixLog.contains("Body: " + "A".repeat(200)))
        assertFalse("the log kept more than 200 body characters", prefixLog.contains("A".repeat(201)))

        val secretBody = """{"errorCode":"err.secret","path":"/user/$accountId","auth":"Bearer $token","device":"$deviceKey"}"""
        val secretLog = SettingsSaveLog.line(
            step = "step 2: PUT the edited file once",
            fileName = fileName,
            failure = EpicCloudFailure(
                method = "PUT",
                path = "/fortnite/api/cloudstorage/user/$accountId/$fileName",
                status = 403,
                errorCode = "err.secret",
                body = secretBody,
                source = "source $accountId $token $deviceKey",
                detail = "detail $token $deviceKey",
            ),
            secrets = listOf(accountId, token, deviceKey),
        )
        assertFalse("an account id reached the log", secretLog.contains(accountId))
        assertFalse("a token reached the log", secretLog.contains(token))
        assertFalse("a device key reached the log", secretLog.contains(deviceKey))
        assertFalse("a bearer value reached the log", secretLog.contains("Bearer $token"))
        assertTrue("the log lost its status", secretLog.contains("Status: 403"))
        assertTrue("the log lost its call", secretLog.contains("Call: PUT /fortnite/api/cloudstorage/user/"))
        assertTrue("the log lost its file", secretLog.contains("File: $fileName"))
    }
}
