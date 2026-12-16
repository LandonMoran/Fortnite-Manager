/**
 * The module-level entry points of `fortnite_cloud_sync_backend.py`, for wiring the Compose
 * screens later. The names are the Python names in Kotlin style; the answers are the same text
 * and the same bytes.
 */
package com.fortnitecloud.cloudsync

object CloudSyncBackend {
    val AUTH: EpicGamesAuth = EpicGamesAuth()
    val CLOUD: FortniteCloudStorage = FortniteCloudStorage(AUTH)

    fun clearSession() {
        AUTH.clearSession()
    }

    fun getAuthorizationUrl(): String = AUTH.getAuthorizationUrl()

    /** `exchange_code_login_json`: the same keys in the same order as Python's `json.dumps`. */
    fun exchangeCodeLoginJson(exchangeCode: String): String {
        val (success, message) = AUTH.exchangeCodeLogin(exchangeCode)
        return PyCompat.json(
            linkedMapOf(
                "success" to success,
                "message" to message,
                "access_token" to AUTH.accessToken,
                "account_id" to AUTH.accountId,
                "refresh_token" to AUTH.refreshToken,
                // The same two keys the epic-auth sign-in answers with, so one reader works
                // for both sign-in paths.
                "expires_in" to AUTH.accessExpiresInSeconds,
                "refresh_expires_in" to AUTH.refreshExpiresInSeconds,
            ),
        )
    }

    fun verifyToken(): Boolean = AUTH.verifyToken()

    fun listFilesJson(filterRestricted: Boolean = true): String {
        val result = CLOUD.listFilesData(filterRestricted)
        return PyCompat.json(
            linkedMapOf(
                "success" to result.success,
                "message" to result.message,
                "files" to result.files,
                "filtered_count" to result.filteredCount,
            ),
        )
    }

    fun downloadFileBytes(uniqueFilename: String): ByteArray =
        CLOUD.downloadFileToBytes(uniqueFilename)

    fun uploadFileBytes(uniqueFilename: String, fileData: ByteArray): String =
        CLOUD.uploadFileFromBytes(uniqueFilename, fileData)

    fun deleteFile(uniqueFilename: String): String {
        val outcome = CLOUD.deleteFileOutcome(uniqueFilename)
        if (!outcome.success) throw CloudOperationException(outcome.message, outcome.failure)
        return outcome.message
    }

    fun formatSize(bytesCount: Long): String = CLOUD.formatSize(bytesCount)
}
