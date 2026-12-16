package com.fortnitecloudsync.data

import android.util.Log
import com.fortnitecloud.cloudsync.CloudOperationException
import com.fortnitecloud.cloudsync.EpicCloudFailure
import com.fortnitecloudsync.data.model.CloudFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.regex.Pattern

/** One failed cloud call, with the HTTP details the settings save writes to the log. */
class CloudCallException(
    message: String,
    val failure: EpicCloudFailure? = null,
) : Exception(message)

class CloudStorageRepository(
    private val auth: AuthRepository,
    private val listFilesCall: (String, String, Boolean) -> ListFilesResult =
        { token, account, filter -> AppBackend.listFiles(token, account, filter) },
    private val downloadFileCall: (String, String, String) -> ByteArray =
        { token, account, filename -> AppBackend.downloadFile(token, account, filename) },
    private val uploadFileCall: (String, String, String, ByteArray) -> String =
        { token, account, filename, data -> AppBackend.uploadFile(token, account, filename, data) },
    private val deleteFileCall: (String, String, String) -> String =
        { token, account, filename -> AppBackend.deleteFile(token, account, filename) },
    private val logDebug: (String) -> Unit = { message -> Log.d(TAG, message) },
    private val logError: (String) -> Unit = { message -> Log.e(TAG, message) },
) {

    companion object {
        private const val TAG = "CloudStorageRepo"
        private const val LISTING_PATH = "/fortnite/api/cloudstorage/user/{account}"
        private fun filePath(filename: String): String =
            "/fortnite/api/cloudstorage/user/{account}/$filename"
    }

    private val restrictedFiles = setOf("ClientSettingsSwitch.Sav")
    private val uuidPattern = Pattern.compile(
        "^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}_r\\d+_a\\d+\\.sav$",
        Pattern.CASE_INSENSITIVE
    )
    private val blacklistedPatterns: List<Pattern> = emptyList()

    fun isFileAllowed(filename: String): Boolean {
        if (filename in restrictedFiles) return false
        if (uuidPattern.matcher(filename).matches()) return false
        for (pattern in blacklistedPatterns) {
            if (pattern.matcher(filename).find()) return false
        }
        return true
    }

    // Python checks `if not self.auth.access_token or not self.auth.account_id` before every
    // call, and an empty value counts as no value. So a sign-in that has ended never sends a
    // request with a blank bearer token; it says "Authentication required" instead.
    private fun token(): String? = auth.accessToken?.takeIf { it.isNotBlank() }

    /**
     * One sentence for a failed cloud call.
     *
     * A refused sign-in is said as a refused sign-in, never as a network fault:
     * the old wording sent him to check his connection when the token was the
     * problem, so nothing he could do would mend it.
     */
    /** Removes the account id, token and bearer values before text reaches a log screen. */
    private fun safe(text: String, account: String?, secretToken: String?): String =
        SettingsSaveLog.redact(
            text,
            listOfNotNull(account, secretToken).filter { it.isNotBlank() },
        )

    private fun failureText(e: Exception, account: String?, secretToken: String?): String {
        val status = when (e) {
            is CloudCallException -> e.failure?.status
            is CloudOperationException -> e.failure?.status
            else -> null
        }
        if (status == 401) {
            return "Epic refused your saved sign-in. Sign in again, then try once more."
        }
        if (status == 403) {
            return "Epic refused the cloud action. A new sign-in will not help."
        }
        val raw = e.message?.trim().orEmpty().ifEmpty { e.javaClass.simpleName }
        val cause = safe(raw, account, secretToken)
        return if (cause.endsWith(".")) {
            "The cloud call did not finish: $cause"
        } else {
            "The cloud call did not finish: $cause."
        }
    }

    private fun account(): String? = auth.accountId?.takeIf { it.isNotBlank() }

    private fun localFailure(method: String, path: String, source: String, detail: String?) =
        EpicCloudFailure(method = method, path = path, source = source, detail = detail)

    private fun failureFrom(
        method: String,
        path: String,
        source: String,
        e: Exception,
        account: String? = null,
        secretToken: String? = null,
    ): EpicCloudFailure {
        val detail = e.message ?: e.javaClass.simpleName
        val clean = safe(detail, account, secretToken)
        if (e is CloudCallException) return e.failure ?: localFailure(method, path, source, clean)
        if (e is CloudOperationException) return e.failure ?: localFailure(method, path, source, clean)
        return localFailure(method, path, source, clean)
    }

    suspend fun listFiles(filterRestricted: Boolean = true): Result<Pair<List<CloudFile>, Int>> =
        withContext(Dispatchers.IO) {
            val token = token()
            val account = account()
            if (token == null || account == null) {
                val failure = localFailure(
                    "GET",
                    LISTING_PATH,
                    "CloudStorageRepository.listFiles -> auth check",
                    CloudSentences.AUTHENTICATION_REQUIRED,
                )
                return@withContext Result.failure(
                    CloudCallException(CloudSentences.AUTHENTICATION_REQUIRED, failure)
                )
            }
            try {
                val result = listFilesCall(token, account, filterRestricted)
                val message = safe(result.message.ifBlank { "Failed to list files" }, account, token)
                logDebug(message)
                if (result.success) {
                    Result.success(result.files to result.filteredCount)
                } else {
                    val failure = result.failure ?: localFailure(
                        "GET",
                        LISTING_PATH,
                        "CloudStorageRepository.listFiles -> AppBackend.listFiles",
                        message,
                    )
                    Result.failure(CloudCallException(message, failure))
                }
            } catch (e: Exception) {
                logError("Exception during listFiles: ${e.javaClass.simpleName}")
                val failure = failureFrom(
                    "GET",
                    LISTING_PATH,
                    "CloudStorageRepository.listFiles -> AppBackend.listFiles",
                    e,
                    account,
                    token,
                )
                val message = safe(e.message ?: failureText(e, account, token), account, token)
                Result.failure(CloudCallException(message, failure))
            }
        }

    suspend fun downloadFile(filename: String): Result<ByteArray> = withContext(Dispatchers.IO) {
        val token = token()
        val account = account()
        if (token == null || account == null) {
            val message = CloudSentences.AUTHENTICATION_REQUIRED
            val failure = localFailure(
                "GET",
                filePath(filename),
                "CloudStorageRepository.downloadFile -> auth check",
                message,
            )
            return@withContext Result.failure(CloudCallException(message, failure))
        }
        if (!isFileAllowed(filename)) {
            val message = CloudSentences.restricted(filename, "downloaded")
            val failure = localFailure(
                "GET",
                filePath(filename),
                "CloudStorageRepository.downloadFile -> restricted file check",
                message,
            )
            return@withContext Result.failure(CloudCallException(message, failure))
        }
        try {
            Result.success(downloadFileCall(token, account, filename))
        } catch (e: Exception) {
            logError("Download exception: ${e.javaClass.simpleName}")
            val failure = failureFrom(
                "GET",
                filePath(filename),
                "CloudStorageRepository.downloadFile -> AppBackend.downloadFile",
                e,
                account,
                token,
            )
            Result.failure(CloudCallException(failureText(e, account, token), failure))
        }
    }

    /**
     * The sentence to speak when a settings download fails. A refused sign-in or
     * action keeps its own sentence; only a real network or server fault falls
     * back to the connection sentence in the caller.
     */
    fun downloadFailureSentence(error: Throwable?): String? {
        val e = error ?: return null
        val status = when (e) {
            is CloudCallException -> e.failure?.status
            is CloudOperationException -> e.failure?.status
            else -> null
        }
        if (status == 401 || status == 403) return failureText(e as Exception, null, null)
        val message = e.message?.trim().orEmpty()
        if (message == CloudSentences.AUTHENTICATION_REQUIRED) {
            return SettingsEditorWords.OPEN_NOT_SIGNED_IN
        }
        if (message.startsWith("File ") && message.contains("restricted and cannot be downloaded")) {
            return if (message.endsWith(".")) message else "$message."
        }
        if (status != null && message.isNotBlank()) {
            return if (message.endsWith(".")) message else "$message."
        }
        return null
    }

    suspend fun uploadFile(filename: String, data: ByteArray): Result<String> =
        withContext(Dispatchers.IO) {
            val token = token()
            val account = account()
            if (token == null || account == null) {
                val failure = localFailure(
                    "PUT",
                    filePath(filename),
                    "CloudStorageRepository.uploadFile -> auth check",
                    CloudSentences.AUTHENTICATION_REQUIRED,
                )
                return@withContext Result.failure(
                    CloudCallException(CloudSentences.AUTHENTICATION_REQUIRED, failure)
                )
            }
            if (!isFileAllowed(filename)) {
                val message = CloudSentences.restricted(filename, "modified")
                val failure = localFailure(
                    "PUT",
                    filePath(filename),
                    "CloudStorageRepository.uploadFile -> restricted file check",
                    message,
                )
                return@withContext Result.failure(CloudCallException(message, failure))
            }
            try {
                Result.success(uploadFileCall(token, account, filename, data))
            } catch (e: CloudOperationException) {
                val failure = failureFrom(
                    "PUT",
                    filePath(filename),
                    "FortniteCloudStorage.uploadFileFromBytes -> CloudHttpClient.put",
                    e,
                    account,
                    token,
                )
                val message = safe(e.message ?: failureText(e, account, token), account, token)
                Result.failure(CloudCallException(message, failure))
            } catch (e: Exception) {
                logError("Upload exception: ${e.javaClass.simpleName}")
                val failure = failureFrom(
                    "PUT",
                    filePath(filename),
                    "CloudStorageRepository.uploadFile -> AppBackend.uploadFile -> CloudBridge.uploadFileBytes",
                    e,
                    account,
                    token,
                )
                val message = safe(e.message ?: failureText(e, account, token), account, token)
                Result.failure(CloudCallException(message, failure))
            }
        }

    suspend fun deleteFile(filename: String): Result<String> = withContext(Dispatchers.IO) {
        val token = token()
        val account = account()
        if (token == null || account == null) {
            return@withContext Result.failure(Exception(CloudSentences.AUTHENTICATION_REQUIRED))
        }
        if (!isFileAllowed(filename)) {
            return@withContext Result.failure(
                Exception(CloudSentences.restricted(filename, "deleted"))
            )
        }
        try {
            Result.success(deleteFileCall(token, account, filename))
        } catch (e: Exception) {
            logError("Delete exception: ${e.javaClass.simpleName}")
            Result.failure(Exception(failureText(e, account, token)))
        }
    }

    // Python's `format_size`, byte for byte: one decimal place, a dot, and Python's rounding.
    // `f"{2.25:.1f}"` is "2.2" (round half to even), while `String.format("%.1f", 2.25)` is
    // "2.3", so 2304 bytes must say "2.2 KB". This is called from Compose during composition
    // for every file row, so it must not block the UI thread.
    fun formatSize(bytes: Long): String = when {
        bytes >= 1024 * 1024 -> oneDecimal(bytes / (1024.0 * 1024.0)) + " MB"
        bytes >= 1024 -> oneDecimal(bytes / 1024.0) + " KB"
        else -> "$bytes bytes"
    }

    /** Python's `f"{value:.1f}"`: one decimal place and half-to-even, as the backend does. */
    private fun oneDecimal(value: Double): String =
        BigDecimal(value).setScale(1, RoundingMode.HALF_EVEN).toPlainString()
}
