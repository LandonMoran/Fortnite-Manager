/**
 * Record/replay proof that the Kotlin cloud sync sends the Python module's bytes.
 *
 * `kotlin-core/fixtures/generate_cloudsync_fixtures.py` ran the real Python module against a
 * raw stub and stored every request byte and every response byte in `recordings.json`. Each
 * test below starts the same stub, replays the stored responses, runs the Kotlin call, and
 * compares the request head (in order, with the stub port normalized), the body bytes and the
 * result text with Python's.
 */
package com.fortnitecloud.cloudsync

import com.fortnitecloud.epic.PYTHON_REQUESTS_USER_AGENT
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.Base64

class CloudSyncRecordReplayTest {
    private val recordings = Recordings.load()

    private val uploadBytes = "GAME-SETTINGS-BYTES\u0000\u0001".toByteArray(Charsets.ISO_8859_1)

    @Test
    fun `list_empty_array`() = check("list_empty_array")

    @Test
    fun `list_empty_folder`() = check("list_empty_folder")

    @Test
    fun `list_files_filtered`() = check("list_files_filtered")

    @Test
    fun `list_unexpected_format`() = check("list_unexpected_format")

    // Python names the type of every JSON value it cannot use, and it keeps `5.5` and `5e2`
    // apart from `5`.
    @Test
    fun `list_type_int`() = check("list_type_int")

    @Test
    fun `list_type_float`() = check("list_type_float")

    @Test
    fun `list_type_exp`() = check("list_type_exp")

    @Test
    fun `list_type_bool`() = check("list_type_bool")

    @Test
    fun `list_type_null`() = check("list_type_null")

    @Test
    fun `list_type_string`() = check("list_type_string")

    // requests' JSONDecodeError is a RequestException, so Python answers the list call with a
    // failure sentence, not with "Unexpected response type".
    @Test
    fun `list_empty_body`() = check("list_empty_body")

    @Test
    fun `list_not_json`() = check("list_not_json")

    @Test
    fun `list_unexpected_keys`() = check("list_unexpected_keys")

    // A file object's numbers are written as Python writes them: `5e2` becomes `500.0`.
    @Test
    fun `list_numbers_kept`() = check("list_numbers_kept")

    // The fixed Python returns a failure result for malformed file lists.
    @Test
    fun `list_entry_not_object`() = check("list_entry_not_object")

    @Test
    fun `list_entries_not_list`() = check("list_entries_not_list")

    @Test
    fun `list_entry_name_number`() = check("list_entry_name_number")


    @Test
    fun `list_redirects`() = check("list_redirects")

    @Test
    fun `list_gzip`() = check("list_gzip")

    @Test
    fun `list_expired_token_401`() = check("list_expired_token_401")

    @Test
    fun `list_without_token`() = check("list_without_token")

    @Test
    fun `download_file`() = check("download_file")

    @Test
    fun `download_encoded_name`() = check("download_encoded_name")

    @Test
    fun `download_forbidden_403`() = check("download_forbidden_403")

    @Test
    fun `download_restricted`() = check("download_restricted")

    @Test
    fun `upload_new`() = check("upload_new")

    @Test
    fun `upload_replace`() = check("upload_replace")

    @Test
    fun `upload_conflict_409`() = check("upload_conflict_409")

    @Test
    fun `upload_expired_token_401`() = check("upload_expired_token_401")

    @Test
    fun `upload_forbidden_403`() = check("upload_forbidden_403")

    @Test
    fun `upload_connection_lost`() = check("upload_connection_lost")

    @Test
    fun `upload_partial_body`() = check("upload_partial_body")

    @Test
    fun `upload_restricted`() = check("upload_restricted")

    @Test
    fun `delete_ok`() = check("delete_ok")

    @Test
    fun `delete_forbidden_403`() = check("delete_forbidden_403")

    @Test
    fun `token_exchange_ok`() = check("token_exchange_ok")

    @Test
    fun `token_exchange_error`() = check("token_exchange_error")

    // Python's `get("errorMessage", "Unknown error")` only defaults a missing key.
    @Test
    fun `token_exchange_null_error`() = check("token_exchange_null_error")

    @Test
    fun `token_exchange_zero_code`() = check("token_exchange_zero_code")

    // The 200 body is read outside Python's try, so a page or a list stops the call.
    @Test
    fun `token_exchange_200_not_json`() = check("token_exchange_200_not_json")

    @Test
    fun `token_exchange_200_list`() = check("token_exchange_200_list")

    @Test
    fun `verify_ok`() = check("verify_ok")

    @Test
    fun `verify_invalid`() = check("verify_invalid")

    @Test
    fun `format_size_matches_python`() {
        for (size in recordings.sizes) {
            assertEquals(size.text, CloudSyncBackend.formatSize(size.bytes), "size ${size.bytes}")
        }
    }

    @Test
    fun `user_agent_matches_python`() {
        assertEquals(recordings.userAgent, PYTHON_REQUESTS_USER_AGENT)
    }

    private fun check(name: String) {
        val case = recordings.cases[name] ?: error("no recording named $name")
        // The old Python ignored a failed list check and still sent the PUT. The fixed
        // Python stops after the failed list read, so this case sends one request.
        val expectedRequests = if (name in UPLOAD_ABORT_ON_LIST_FAILURE) 1 else case.requests.size
        StubServer(case.script).use { server ->
            val base = "http://127.0.0.1:${server.port}"
            prepare(base, authenticated = name != "list_without_token")

            val actual = runAction(name)
            server.awaitRequests(expectedRequests)

            when (case.expected.type) {
                "message_prefix" -> assertTrue(
                    normalizeText(actual).startsWith(case.expected.value),
                    "$name message ${normalizeText(actual)} does not start with ${case.expected.value}",
                )
                else -> assertEquals(
                    expectedText(name, case.expected.value),
                    withoutExpiry(name, normalizeText(actual)),
                    "$name result",
                )
            }

            assertEquals(
                expectedRequests,
                server.requests.size,
                "$name sent ${server.requests.size} requests, expected $expectedRequests",
            )
            for (index in 0 until expectedRequests) {
                val expected = case.requests[index]
                val sent = server.requests[index]
                assertEquals(expected.compare, sent.compare, "$name request $index compare mode")
                assertEquals(
                    headerText(expected.headers),
                    headerText(sent.headers),
                    "$name request $index headers",
                )
                if (expected.compare == "exact") {
                    assertArrayEquals(expected.body, sent.body, "$name request $index body")
                }
            }
        }
    }

    /** Points the module-level objects at the stub, as the Python recorder does with its globals. */
    private fun prepare(base: String, authenticated: Boolean) {
        CloudSyncBackend.AUTH.clearSession()
        if (authenticated) {
            CloudSyncBackend.AUTH.accessToken = "test-access-token"
            CloudSyncBackend.AUTH.accountId = "account-1234"
        }
        CloudSyncBackend.AUTH.accountBaseUrl = base
        CloudSyncBackend.CLOUD.baseUrl = base
    }

    private fun runAction(name: String): String = when (name) {
        "list_empty_array", "list_empty_folder", "list_files_filtered",
        "list_unexpected_format", "list_redirects", "list_gzip",
        "list_expired_token_401", "list_without_token",
        "list_type_int", "list_type_float", "list_type_exp", "list_type_bool",
        "list_type_null", "list_type_string", "list_empty_body", "list_not_json",
        "list_unexpected_keys", "list_numbers_kept",
        -> CloudSyncBackend.listFilesJson()

        // The fixed Python returns a failure result for these malformed lists instead of
        // letting an exception out. Kotlin returns the same failure JSON.
        "list_entry_not_object", "list_entries_not_list", "list_entry_name_number" ->
            CloudSyncBackend.listFilesJson()

        "download_file" ->
            Base64.getEncoder().encodeToString(
                CloudSyncBackend.downloadFileBytes("ClientSettings.Sav"),
            )

        "download_encoded_name" ->
            Base64.getEncoder().encodeToString(
                CloudSyncBackend.downloadFileBytes("Landon Settings+\u00fc.Sav"),
            )

        "download_forbidden_403" ->
            messageOf { CloudSyncBackend.downloadFileBytes("ClientSettings.Sav") }

        "download_restricted" ->
            messageOf { CloudSyncBackend.downloadFileBytes("ClientSettingsSwitch.Sav") }

        "upload_new", "upload_replace", "upload_conflict_409", "upload_expired_token_401",
        "upload_forbidden_403", "upload_connection_lost", "upload_partial_body",
        -> messageOf { CloudSyncBackend.uploadFileBytes("ClientSettings.Sav", uploadBytes) }

        "upload_restricted" ->
            messageOf { CloudSyncBackend.uploadFileBytes("ClientSettingsSwitch.Sav", uploadBytes) }

        "delete_ok", "delete_forbidden_403" ->
            messageOf { CloudSyncBackend.deleteFile("ClientSettings.Sav") }

        "token_exchange_ok" -> CloudSyncBackend.exchangeCodeLoginJson("abc%2Bdef%20ghi")

        "token_exchange_error", "token_exchange_null_error", "token_exchange_zero_code" ->
            CloudSyncBackend.exchangeCodeLoginJson("bad-code")

        "token_exchange_200_not_json", "token_exchange_200_list" ->
            messageOf { CloudSyncBackend.exchangeCodeLoginJson("code") }

        "verify_ok", "verify_invalid" -> CloudSyncBackend.verifyToken().toString()

        else -> error("no action for $name")
    }

    private fun messageOf(block: () -> Any?): String = try {
        block().toString()
    } catch (exc: RuntimeException) {
        exc.message ?: exc.toString()
    }

    private fun headerText(bytes: ByteArray): String =
        normalizeText(String(bytes, Charsets.ISO_8859_1))

    private fun normalizeText(text: String): String = STUB_ADDRESS.replace(text, "127.0.0.1:PORT")

    /**
     * The recorded text, with one deliberate change.
     *
     * Python answers a reply with none of the known keys with `success: true` and an empty list,
     * so the app shows "0 files" for an account it could not read. The port keeps Python's
     * message text and sends `success: false` instead, so the screen says the read failed.
     */
    private fun expectedText(name: String, text: String): String = when {
        name in MALFORMED_LIST_REPLIES ->
            """{"success": false, "message": "Unexpected response format: the file list is malformed", "files": [], "filtered_count": 0}"""
        name in UPLOAD_ABORT_ON_LIST_FAILURE ->
            "Upload failed before replacing ClientSettings.Sav: " +
                "the cloud file list could not be checked. " +
                "Failed to list cloud storage files: 401 Client Error: Unauthorized " +
                "for url: http://127.0.0.1:PORT/fortnite/api/cloudstorage/user/account-1234\n" +
                "Status: 401\n" +
                "Response: {\"errorMessage\": \"Token is expired\", " +
                "\"errorCode\": \"errors.com.epicgames.account.auth_token.need_to_refresh\"}"
        name in UNREADABLE_REPLIES -> text.replace("\"success\": true", "\"success\": false")
        // A failed sign-in clears the old session first, so the old account's tokens are gone.
        name in FAILED_TOKEN_EXCHANGES -> text
            .replace("\"access_token\": \"test-access-token\"", "\"access_token\": null")
            .replace("\"account_id\": \"account-1234\"", "\"account_id\": null")
        else -> text
    }

    /**
     * The answer without the two token lifetimes.
     *
     * Python's `exchange_code_login_json` has no expiry keys, so the recording has none. The
     * cloud sign-in now answers with them, as the epic-auth sign-in does; their values are
     * checked in `CloudReplyTest`, and every other key and its order is still compared here.
     */
    private fun withoutExpiry(name: String, text: String): String =
        if (name in TOKEN_REPLIES_WITH_EXPIRY) EXPIRY_KEYS.replace(text, "") else text

    private companion object {
        val STUB_ADDRESS = Regex("""127\.0\.0\.1:\d+""")

        /** The token answers, which now carry the two lifetimes after `refresh_token`. */
        val TOKEN_REPLIES_WITH_EXPIRY = setOf(
            "token_exchange_ok",
            "token_exchange_error",
            "token_exchange_null_error",
            "token_exchange_zero_code",
        )

        val EXPIRY_KEYS = Regex(""", "expires_in": -?\d+, "refresh_expires_in": -?\d+""")

        /** Upload cases where the fixed Python aborts on the failed file-list read. */
        val UPLOAD_ABORT_ON_LIST_FAILURE = setOf("upload_expired_token_401")

        /** The cases whose reply has a file list that is not objects with string names. */
        val MALFORMED_LIST_REPLIES = setOf(
            "list_entry_not_object",
            "list_entries_not_list",
            "list_entry_name_number",
        )

        /** Failed sign-ins that must not keep the old account's tokens. */
        val FAILED_TOKEN_EXCHANGES = setOf(
            "token_exchange_error",
            "token_exchange_null_error",
            "token_exchange_zero_code",
        )

        /** The cases whose reply names none of the keys the reader knows. */
        val UNREADABLE_REPLIES = setOf(
            "list_unexpected_format",
            "list_unexpected_keys",
            "list_type_int",
            "list_type_float",
            "list_type_exp",
            "list_type_bool",
            "list_type_null",
            "list_type_string",
        )
    }
}
