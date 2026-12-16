/** The Fortnite cloud-storage half of the Python module, with the same request bytes. */
package com.fortnitecloud.cloudsync

import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption

/**
 * The details of one failed Epic cloud call: what was called, what Epic answered, and where.
 *
 * [path] never carries the account id: the path uses the literal `{account}` placeholder so a
 * failure can be written to the log without a token or an account id.
 */
data class EpicCloudFailure(
    val method: String,
    val path: String,
    val status: Int? = null,
    val errorCode: String? = null,
    val body: String = "",
    val source: String = "",
    val detail: String? = null,
)

/** The four values Python returns from `list_files_data`. */
data class ListFilesResult(
    val success: Boolean,
    val message: String,
    /** The file objects as the response gave them, in the response's key order. */
    val files: List<Any?>,
    val filteredCount: Int,
    /** The HTTP failure details, when the call failed, for the save log. */
    val failure: EpicCloudFailure? = null,
)

/**
 * A `TypeError` or `AttributeError` Python lets out of the module.
 *
 * The Python module only catches `requests.RequestException`. A response shaped so that the
 * file list cannot be read (a number where the list should be, an entry that is not an object)
 * stops the call with one of these, and the port must stop the same way rather than report an
 * empty list.
 */
class PythonFailure(message: String) : RuntimeException(message)

/**
 * Handle Fortnite cloud storage operations.
 *
 * The Python module has no retry and no conflict handling of its own. A 409, a 403 or a 401
 * becomes an error message that includes the status and the response text; only `requests`
 * itself follows redirects. This class keeps that behaviour, because the app's sync logic is
 * built on those answers.
 */
class FortniteCloudStorage(
    val auth: EpicGamesAuth,
    baseUrl: String = FORTNITE_BASE_URL,
    private val http: CloudHttpClient = CloudHttpClient(),
    /** Renews the saved Epic sign-in once after a 401. Null keeps the lone-call behaviour. */
    private val renewToken: (() -> String?)? = null,
    /** The short pause before one retry of a read whose connection failed. */
    private val retryDelayMillis: Long = READ_RETRY_PAUSE_MILLIS,
    private val pause: (Long) -> Unit = { millis -> Thread.sleep(millis) },
) {
    var baseUrl: String = baseUrl
    val restrictedFiles: MutableSet<String> = RESTRICTED_FILES.toMutableSet()
    val uuidPattern: Regex = UUID_PATTERN
    var blacklistedPatterns: MutableList<String> = mutableListOf()

    fun formatSize(bytesCount: Long): String = when {
        bytesCount >= 1024L * 1024L -> PyCompat.fixed(bytesCount / (1024.0 * 1024.0), 1) + " MB"
        bytesCount >= 1024L -> PyCompat.fixed(bytesCount / 1024.0, 1) + " KB"
        else -> "$bytesCount bytes"
    }

    fun isFileAllowed(filename: String): Boolean {
        if (filename in restrictedFiles) return false
        if (uuidPattern.containsMatchIn(filename)) return false
        for (pattern in blacklistedPatterns) {
            if (Regex(pattern, RegexOption.IGNORE_CASE).containsMatchIn(filename)) return false
        }
        return true
    }

    private fun authHeaders(token: String): LinkedHashMap<String, String> =
        linkedMapOf("Authorization" to "bearer $token")

    private fun uploadHeaders(token: String): LinkedHashMap<String, String> = linkedMapOf(
        "Authorization" to "bearer $token",
        "Content-Type" to "application/octet-stream",
    )

    /** One renewal after a 401. The same token, or no callback, means no retry. */
    private fun freshTokenAfter401(oldToken: String): String? {
        val fresh = runCatching { renewToken?.invoke() }.getOrNull()
            ?.takeIf { it.isNotBlank() && it != oldToken } ?: return null
        auth.accessToken = fresh
        return fresh
    }

    /**
     * A read with at most one retry: a 401 gets a fresh Epic token, and a transient
     * connection or timeout failure gets one more try after a short pause. A 403
     * and every other refusal are final. The endpoint, method and headers stay the
     * same; only the bearer token can change.
     */
    private fun getRead(url: String, initialToken: String): CloudHttpResponse {
        var token = initialToken
        var retried = false
        while (true) {
            try {
                val response = http.get(url, authHeaders(token))
                if (response.status == 401 && !retried) {
                    val fresh = freshTokenAfter401(token)
                    if (fresh != null) {
                        token = fresh
                        retried = true
                        continue
                    }
                }
                return response
            } catch (exc: CloudConnectionError) {
                if (exc.transient && !retried) {
                    retried = true
                    if (retryDelayMillis > 0) runCatching { pause(retryDelayMillis) }
                    continue
                }
                throw exc
            }
        }
    }

    /** One request with at most one retry after a 401, with a fresh bearer token. */
    private fun sendWithTokenRenewal(
        initialToken: String,
        send: (String) -> CloudHttpResponse,
    ): CloudHttpResponse {
        val first = send(initialToken)
        if (first.status != 401) return first
        val fresh = freshTokenAfter401(initialToken) ?: return first
        return send(fresh)
    }

    /** `list_files_data`: the same four answers, including the filtered-file count. */
    fun listFilesData(filterRestricted: Boolean = true): ListFilesResult {
        val token = auth.accessToken
        val accountId = auth.accountId
        if (token.isNullOrEmpty() || accountId.isNullOrEmpty()) {
            return ListFilesResult(false, "Authentication required", emptyList(), 0)
        }

        val url = "$baseUrl/fortnite/api/cloudstorage/user/$accountId"

        return try {
            val response = getRead(url, token)
            response.raiseForStatus()
            val data = JsonValue.parse(response.text)

            // Python keeps whatever the response put in `files`, then asks for its length
            // before it filters it, so a number here is a TypeError and not an empty list.
            val filesValue: Any? = when (data) {
                is List<*> -> data
                is Map<*, *> -> when {
                    "files" in data -> data["files"]
                    "data" in data -> {
                        val inner = data["data"]
                        if (inner is List<*>) inner else listOf(inner)
                    }
                    "items" in data -> data["items"]
                    "uniqueFilename" in data -> listOf(data)
                    else -> {
                        // A reply with none of the known keys is not an account with no files:
                        // the answer is a failure, so the screen says so instead of "0 files".
                        val keys = data.keys.map { it.toString() }
                        return ListFilesResult(
                            false,
                            "Unexpected response format: ${PyCompat.listRepr(keys)}",
                            emptyList(),
                            0,
                        )
                    }
                }
                else -> return ListFilesResult(
                    false,
                    "Unexpected response type: <class '${PyCompat.jsonTypeName(data)}'>",
                    emptyList(),
                    0,
                )
            }

            val originalCount = pyLen(filesValue)
            val entries = pySequence(filesValue)
            val filtered: List<Any?> = if (filterRestricted) {
                entries.filter { entry ->
                    val file = entry as? Map<*, *>
                        ?: throw PythonFailure(
                            "'${PyCompat.jsonTypeName(entry)}' object has no attribute 'get'",
                        )
                    // Python's `f.get("uniqueFilename", "")`: the default only when the key
                    // is missing, so a null name is a TypeError from the pattern match.
                    val name = if (file.containsKey("uniqueFilename")) file["uniqueFilename"] else ""
                    if (name !is String) throw PythonFailure(
                        "expected string or bytes-like object, got '${PyCompat.jsonTypeName(name)}'",
                    )
                    isFileAllowed(name)
                }
            } else {
                entries
            }
            val filteredCount = originalCount - filtered.size
            val message = if (filteredCount > 0) {
                "Found ${filtered.size} files in cloud storage " +
                    "(filtered $filteredCount restricted files)"
            } else {
                "Found ${filtered.size} files in cloud storage"
            }
            ListFilesResult(true, message, filtered, filteredCount)
        } catch (exc: CloudRequestException) {
            var errorMessage = "Failed to list cloud storage files: ${exc.message}"
            if (exc is CloudHttpStatusException) {
                errorMessage += "\nStatus: ${exc.response.status}\nResponse: ${exc.response.text}"
            }
            ListFilesResult(
                false,
                errorMessage,
                emptyList(),
                0,
                cloudFailure(
                    "GET",
                    "/fortnite/api/cloudstorage/user/{account}",
                    "FortniteCloudStorage.listFilesData -> CloudHttpClient.get",
                    exc,
                ),
            )
        }
    }

    /** The first `errorCode` in Epic's JSON body, or null when the body has none. */
    private fun errorCodeOf(body: String): String? = runCatching {
        val map = JsonValue.asStringMap(JsonValue.parse(body))
        (map?.get("errorCode") as? String)?.takeIf { it.isNotBlank() }
    }.getOrNull()

    /** One failure record, with the status and `errorCode` when Epic answered. */
    private fun cloudFailure(
        method: String,
        path: String,
        source: String,
        exc: CloudRequestException,
    ): EpicCloudFailure = if (exc is CloudHttpStatusException) {
        val body = exc.response.text
        EpicCloudFailure(
            method = method,
            path = path,
            status = exc.response.status,
            errorCode = errorCodeOf(body),
            body = body,
            source = source,
        )
    } else {
        EpicCloudFailure(
            method = method,
            path = path,
            source = source,
            detail = exc.message,
        )
    }

    fun listFiles(filterRestricted: Boolean = true): Triple<Boolean, String, List<Any?>> {
        val result = listFilesData(filterRestricted)
        return Triple(result.success, result.message, result.files)
    }

    /** Python `len(files)`: the count it uses before it filters. */
    private fun pyLen(files: Any?): Int = when (files) {
        is List<*> -> files.size
        is Map<*, *> -> files.size
        is String -> files.codePointCount(0, files.length)
        else -> throw PythonFailure(
            "object of type '${PyCompat.jsonTypeName(files)}' has no len()",
        )
    }

    /** Python's iteration over `files`: a list's items, a string's characters, a dict's keys. */
    private fun pySequence(files: Any?): List<Any?> = when (files) {
        is List<*> -> files
        is Map<*, *> -> files.keys.toList()
        is String -> files.map { it.toString() }
        else -> throw PythonFailure(
            "object of type '${PyCompat.jsonTypeName(files)}' has no len()",
        )
    }

    /** `download_file_to_bytes` on top of the same private download the Python module has. */
    fun downloadFileToBytes(uniqueFilename: String): ByteArray {
        val outcome = downloadFileBytes(uniqueFilename)
        if (!outcome.success) throw CloudOperationException(outcome.message, outcome.failure)
        return outcome.data
    }

    /** One download answer, with the HTTP failure details kept for a 401 or 403 sentence. */
    private data class DownloadOutcome(
        val success: Boolean,
        val message: String,
        val data: ByteArray,
        val failure: EpicCloudFailure? = null,
    )

    private fun downloadFileBytes(uniqueFilename: String): DownloadOutcome {
        val token = auth.accessToken
        val accountId = auth.accountId
        if (token.isNullOrEmpty() || accountId.isNullOrEmpty()) {
            return DownloadOutcome(
                false,
                "Authentication required",
                ByteArray(0),
                EpicCloudFailure(
                    method = "GET",
                    path = "/fortnite/api/cloudstorage/user/{account}",
                    source = "FortniteCloudStorage.downloadFileBytes -> auth check",
                    detail = "Authentication required",
                ),
            )
        }
        if (!isFileAllowed(uniqueFilename)) {
            val message = "File $uniqueFilename is restricted and cannot be downloaded"
            return DownloadOutcome(
                false,
                message,
                ByteArray(0),
                EpicCloudFailure(
                    method = "GET",
                    path = "/fortnite/api/cloudstorage/user/{account}",
                    source = "FortniteCloudStorage.downloadFileBytes -> restricted file check",
                    detail = message,
                ),
            )
        }

        val encodedFilename = PyCompat.quote(uniqueFilename)
        val url = "$baseUrl/fortnite/api/cloudstorage/user/$accountId/$encodedFilename"

        return try {
            val response = getRead(url, token)
            response.raiseForStatus()
            DownloadOutcome(
                true,
                "Downloaded $uniqueFilename (${formatSize(response.body.size.toLong())})",
                response.body,
            )
        } catch (exc: CloudRequestException) {
            DownloadOutcome(
                false,
                "Download failed: ${exc.message}",
                ByteArray(0),
                cloudFailure(
                    "GET",
                    "/fortnite/api/cloudstorage/user/{account}/$encodedFilename",
                    "FortniteCloudStorage.downloadFileBytes -> CloudHttpClient.get",
                    exc,
                ),
            )
        }
    }

    /**
     * Saves the bytes the same way `download_file` does, with the same message text.
     *
     * The body goes to a temporary name beside the target and is moved into place only when
     * every byte is written, so a failed save never leaves a short file where the old one was.
     */
    fun downloadFile(uniqueFilename: String, localPath: String): Pair<Boolean, String> {
        val outcome = downloadFileBytes(uniqueFilename)
        if (!outcome.success) return false to outcome.message
        val message = outcome.message
        val data = outcome.data
        val target = Path.of(localPath)
        val folder = target.toAbsolutePath().parent ?: Path.of(".")
        val temporary = try {
            Files.createTempFile(folder, ".download-", ".part")
        } catch (exc: IOException) {
            return false to "Failed to save file: ${exc.message}"
        }
        return try {
            Files.write(temporary, data)
            try {
                Files.move(
                    temporary,
                    target,
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE,
                )
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING)
            }
            true to "$message\nSaved to: $localPath"
        } catch (exc: IOException) {
            runCatching { Files.deleteIfExists(temporary) }
            false to "Failed to save file: ${exc.message}"
        }
    }

    /** `upload_file_from_bytes`: list first (to say Replaced or Uploaded), then PUT. */
    fun uploadFileFromBytes(uniqueFilename: String, fileData: ByteArray): String {
        val outcome = uploadOutcome(uniqueFilename, fileData)
        if (!outcome.success) throw CloudOperationException(outcome.message, outcome.failure)
        return outcome.message
    }

    private data class UploadOutcome(
        val success: Boolean,
        val message: String,
        val failure: EpicCloudFailure? = null,
    )

    private fun uploadFileBytes(
        uniqueFilename: String,
        fileData: ByteArray,
    ): Pair<Boolean, String> {
        val outcome = uploadOutcome(uniqueFilename, fileData)
        return outcome.success to outcome.message
    }

    private fun uploadOutcome(
        uniqueFilename: String,
        fileData: ByteArray,
    ): UploadOutcome {
        val token = auth.accessToken
        val accountId = auth.accountId
        if (token.isNullOrEmpty() || accountId.isNullOrEmpty()) {
            return UploadOutcome(
                false,
                "Authentication required",
                EpicCloudFailure(
                    method = "PUT",
                    path = "/fortnite/api/cloudstorage/user/{account}",
                    source = "FortniteCloudStorage.uploadFileBytes -> auth check",
                    detail = "Authentication required",
                ),
            )
        }
        if (!isFileAllowed(uniqueFilename)) {
            val message = "File $uniqueFilename is restricted and cannot be modified"
            return UploadOutcome(
                false,
                message,
                EpicCloudFailure(
                    method = "PUT",
                    path = "/fortnite/api/cloudstorage/user/{account}/$uniqueFilename",
                    source = "FortniteCloudStorage.uploadFileBytes -> restricted file check",
                    detail = message,
                ),
            )
        }

        val encodedFilename = PyCompat.quote(uniqueFilename)
        val url = "$baseUrl/fortnite/api/cloudstorage/user/$accountId/$encodedFilename"

        return try {
            // Python ignores a failure of this list call: it gets an empty list back and still
            // sends the PUT. The port must do that too, or it would send fewer requests.
            val fileExists = listFilesData(false).files.any { entry ->
                entry is Map<*, *> && JsonValue.stringOrNull(entry["uniqueFilename"]) == uniqueFilename
            }
            // The list call may have renewed the token; use the newest one for the PUT.
            val putToken = auth.accessToken?.takeIf { it.isNotBlank() } ?: token
            val response = sendWithTokenRenewal(putToken) { bearer ->
                http.put(url, uploadHeaders(bearer), fileData)
            }
            response.raiseForStatus()

            val action = if (fileExists) "Replaced" else "Uploaded"
            UploadOutcome(
                true,
                "$action $uniqueFilename (${formatSize(fileData.size.toLong())})\n" +
                    "Status: ${response.status}",
            )
        } catch (exc: CloudRequestException) {
            var errorMessage = "Upload failed: ${exc.message}"
            if (exc is CloudHttpStatusException) {
                errorMessage += "\nStatus: ${exc.response.status}\nResponse: ${exc.response.text}"
            }
            UploadOutcome(
                false,
                errorMessage,
                cloudFailure(
                    "PUT",
                    "/fortnite/api/cloudstorage/user/{account}/$encodedFilename",
                    "FortniteCloudStorage.uploadFileBytes -> CloudHttpClient.put",
                    exc,
                ),
            )
        }
    }

    fun uploadFile(localPath: String, uniqueFilename: String): Pair<Boolean, String> {
        val path = Path.of(localPath)
        if (!Files.exists(path)) {
            return false to "Local file not found: $localPath"
        }
        val data = try {
            Files.readAllBytes(path)
        } catch (exc: IOException) {
            return false to "Failed to read local file: ${exc.message}"
        }
        return uploadFileBytes(uniqueFilename, data)
    }

    fun deleteFile(uniqueFilename: String): Pair<Boolean, String> {
        val outcome = deleteFileOutcome(uniqueFilename)
        return outcome.success to outcome.message
    }

    /** Delete with the HTTP failure details kept, so a 401 or 403 is said as such. */
    fun deleteFileOutcome(uniqueFilename: String): CloudOperationOutcome {
        val token = auth.accessToken
        val accountId = auth.accountId
        if (token.isNullOrEmpty() || accountId.isNullOrEmpty()) {
            return CloudOperationOutcome(
                false,
                "Authentication required",
                EpicCloudFailure(
                    method = "DELETE",
                    path = "/fortnite/api/cloudstorage/user/{account}",
                    source = "FortniteCloudStorage.deleteFileOutcome -> auth check",
                    detail = "Authentication required",
                ),
            )
        }
        if (!isFileAllowed(uniqueFilename)) {
            val message = "File $uniqueFilename is restricted and cannot be deleted"
            return CloudOperationOutcome(
                false,
                message,
                EpicCloudFailure(
                    method = "DELETE",
                    path = "/fortnite/api/cloudstorage/user/{account}",
                    source = "FortniteCloudStorage.deleteFileOutcome -> restricted file check",
                    detail = message,
                ),
            )
        }

        val encodedFilename = PyCompat.quote(uniqueFilename)
        val url = "$baseUrl/fortnite/api/cloudstorage/user/$accountId/$encodedFilename"

        return try {
            val response = sendWithTokenRenewal(token) { bearer ->
                http.delete(url, authHeaders(bearer))
            }
            response.raiseForStatus()
            CloudOperationOutcome(true, "Deleted $uniqueFilename\nStatus: ${response.status}")
        } catch (exc: CloudRequestException) {
            var errorMessage = "Deletion failed: ${exc.message}"
            if (exc is CloudHttpStatusException) {
                errorMessage += "\nStatus: ${exc.response.status}\nResponse: ${exc.response.text}"
            }
            CloudOperationOutcome(
                false,
                errorMessage,
                cloudFailure(
                    "DELETE",
                    "/fortnite/api/cloudstorage/user/{account}/$encodedFilename",
                    "FortniteCloudStorage.deleteFileOutcome -> CloudHttpClient.delete",
                    exc,
                ),
            )
        }
    }
}

/** The answer of one cloud write, with the HTTP failure details when Epic refused it. */
data class CloudOperationOutcome(
    val success: Boolean,
    val message: String,
    val failure: EpicCloudFailure? = null,
)

/** Python's `RuntimeError` from `download_file_to_bytes`, `upload_file_from_bytes`, `delete_file`. */
class CloudOperationException(
    message: String,
    /** The HTTP failure details, when the failure came from Epic's answer. */
    val failure: EpicCloudFailure? = null,
) : RuntimeException(message)

/** The short pause before the one retry of a failed cloud read. */
const val READ_RETRY_PAUSE_MILLIS: Long = 300L

val RESTRICTED_FILES: Set<String> = setOf("ClientSettingsSwitch.Sav")

val UUID_PATTERN: Regex = Regex(
    """^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}_r\d+_a\d+\.sav$""",
    RegexOption.IGNORE_CASE,
)
