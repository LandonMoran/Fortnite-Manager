package com.fortnitecloudsync.data

import android.util.Log
import com.fortnitecloudsync.data.model.CloudFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.regex.Pattern

class CloudStorageRepository(private val auth: AuthRepository) {

    companion object {
        private const val TAG = "CloudStorageRepo"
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
    private fun failureText(e: Exception): String {
        val message = e.message.orEmpty()
        if (message.contains("401") || message.contains("403")) {
            return "Epic refused your saved sign-in. Sign in again, then try once more."
        }
        return "Network error: ${e.message ?: "Unknown error"}"
    }

    private fun account(): String? = auth.accountId?.takeIf { it.isNotBlank() }

    suspend fun listFiles(filterRestricted: Boolean = true): Result<Pair<List<CloudFile>, Int>> =
        withContext(Dispatchers.IO) {
            val token = token()
            val account = account()
            if (token == null || account == null) {
                return@withContext Result.failure(Exception(CloudSentences.AUTHENTICATION_REQUIRED))
            }
            try {
                val result = AppBackend.listFiles(token, account, filterRestricted)
                Log.d(TAG, result.message)
                if (result.success) {
                    Result.success(result.files to result.filteredCount)
                } else {
                    Result.failure(Exception(result.message.ifBlank { "Failed to list files" }))
                }
            } catch (e: Exception) {
                Log.e(TAG, "Exception during listFiles", e)
                Result.failure(Exception(failureText(e)))
            }
        }

    suspend fun downloadFile(filename: String): Result<ByteArray> = withContext(Dispatchers.IO) {
        val token = token()
        val account = account()
        if (token == null || account == null) {
            return@withContext Result.failure(Exception(CloudSentences.AUTHENTICATION_REQUIRED))
        }
        if (!isFileAllowed(filename)) {
            return@withContext Result.failure(
                Exception(CloudSentences.restricted(filename, "downloaded"))
            )
        }
        try {
            Result.success(AppBackend.downloadFile(token, account, filename))
        } catch (e: Exception) {
            Log.e(TAG, "Download exception", e)
            Result.failure(Exception(failureText(e)))
        }
    }

    suspend fun uploadFile(filename: String, data: ByteArray): Result<String> =
        withContext(Dispatchers.IO) {
            val token = token()
            val account = account()
            if (token == null || account == null) {
                return@withContext Result.failure(Exception(CloudSentences.AUTHENTICATION_REQUIRED))
            }
            if (!isFileAllowed(filename)) {
                return@withContext Result.failure(
                    Exception(CloudSentences.restricted(filename, "modified"))
                )
            }
            try {
                Result.success(AppBackend.uploadFile(token, account, filename, data))
            } catch (e: Exception) {
                Log.e(TAG, "Upload exception", e)
                Result.failure(Exception(failureText(e)))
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
            Result.success(AppBackend.deleteFile(token, account, filename))
        } catch (e: Exception) {
            Log.e(TAG, "Delete exception", e)
            Result.failure(Exception(failureText(e)))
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
