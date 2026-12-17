package com.fortnitecloudsync.data

import com.fortnitecloud.cloudsync.EpicCloudFailure
import com.fortnitecloudsync.data.model.CloudFile

/** The result of one settings save: the sentence to say and the failing log line, if any. */
data class SettingsSaveOutcome(
    val saved: Boolean,
    val sentence: String,
    val logLines: List<String> = emptyList(),
    val bytes: ByteArray? = null,
    /** True when the PUT was sent, even if the read-back did not confirm it. */
    val uploaded: Boolean = false,
    /** The SHA-1 of the uploaded bytes, so a retry can use it as the new base. */
    val sentSha1: String? = null,
)

/**
 * The settings save in one place, in the order that proves Epic's copy changed.
 *
 * 1. Read the file's hash from the cloud listing and refuse when Epic's copy is not the file
 *    the editor loaded.
 * 2. Build the bytes and PUT them once.
 * 3. Read the listing again and compare Epic's hash with the SHA-1 of the bytes sent. A
 *    different hash is a failure that shows what Epic holds, never "Saved".
 * 4. Say the file is saved only after step 3 passes, naming the file.
 * 5. Every failure is one short sentence with Epic's status and errorCode when it answered.
 * 6. Every failure writes one log line with the call, file, status, the first 200 characters
 *    of the body and the code location, with no token, account id or device key.
 */
class SettingsSaveFlow {
    suspend fun run(
        fileName: String,
        loadedSha1: String?,
        listFiles: suspend () -> Result<Pair<List<CloudFile>, Int>>,
        buildBytes: suspend () -> ByteArray,
        upload: suspend (String, ByteArray) -> Result<String>,
        beforeUpload: suspend () -> Unit = {},
        secrets: List<String> = emptyList(),
    ): SettingsSaveOutcome {
        // 1. Read the file's hash from the cloud listing before the save.
        val before = listFiles()
        val beforeFiles = before.getOrNull()?.first
        if (before.isFailure || beforeFiles == null) {
            val error = before.exceptionOrNull()
            val failure = (error as? CloudCallException)?.failure ?: EpicCloudFailure(
                method = "GET",
                path = LISTING_PATH,
                source = "SettingsSaveFlow.run step 1 -> CloudStorageRepository.listFiles",
                detail = error?.message ?: "the file list could not be read",
            )
            return SettingsSaveOutcome(
                saved = false,
                sentence = failureSentence(failure),
                logLines = listOf(
                    SettingsSaveLog.line(
                        step = "step 1: read the file hash before save",
                        fileName = fileName,
                        failure = failure,
                        secrets = secrets,
                    )
                ),
            )
        }
        val cloudFile = beforeFiles.firstOrNull {
            it.uniqueFilename.equals(fileName, ignoreCase = true)
        }
        val cloudSha1 = cloudFile?.hash
        val refusal = SettingsSaveGuard.refusal(
            fortniteRunning = false,
            loadedSha1 = loadedSha1,
            cloudSha1 = cloudSha1,
        )
        if (refusal != null) {
            val failure = EpicCloudFailure(
                method = "GET",
                path = filePath(fileName),
                status = 200,
                source = "SettingsSaveFlow.run step 1 -> SettingsSaveGuard.refusal",
                detail = if (loadedSha1.isNullOrBlank() || cloudSha1.isNullOrBlank()) {
                    "the settings hash could not be checked: Epic hash ${cloudSha1 ?: "none"}, " +
                        "loaded hash ${loadedSha1 ?: "none"}"
                } else {
                    "Epic hash $cloudSha1 does not match the loaded hash $loadedSha1"
                },
            )
            return SettingsSaveOutcome(
                saved = false,
                sentence = refusal,
                logLines = listOf(
                    SettingsSaveLog.line(
                        step = "step 1: check the file hash before save",
                        fileName = fileName,
                        failure = failure,
                        secrets = secrets,
                    )
                ),
            )
        }

        // 2. Build the bytes the editor holds, then keep the backup and PUT once.
        val bytes = try {
            buildBytes()
        } catch (e: Exception) {
            val failure = EpicCloudFailure(
                method = "",
                path = "",
                source = "SettingsSaveFlow.run step 2 -> AppBackend.buildFortniteSettingsFile",
                detail = e.message ?: "the settings file was not built",
            )
            val sentence = if (e.message == SettingsEditorWords.PARTIAL_SAVE_REFUSED) {
                SettingsEditorWords.PARTIAL_SAVE_REFUSED
            } else {
                SettingsEditorWords.BUILD_FAILED
            }
            return SettingsSaveOutcome(
                saved = false,
                sentence = sentence,
                logLines = listOf(
                    SettingsSaveLog.line(
                        step = "step 2: build the edited file",
                        fileName = fileName,
                        failure = failure,
                        secrets = secrets,
                    )
                ),
            )
        }
        val backupResult = runCatching { beforeUpload() }
        if (backupResult.isFailure) {
            val error = backupResult.exceptionOrNull()
            val failure = EpicCloudFailure(
                method = "",
                path = "",
                source = "SettingsSaveFlow.run step 2 -> beforeUpload backup",
                detail = error?.message ?: "the backup was not written",
            )
            return SettingsSaveOutcome(
                saved = false,
                sentence = SettingsEditorWords.BACKUP_FAILED,
                logLines = listOf(
                    SettingsSaveLog.line(
                        step = "step 2: back up the previous settings file",
                        fileName = fileName,
                        failure = failure,
                        secrets = secrets,
                    )
                ),
            )
        }
        val uploadResult = try {
            upload(fileName, bytes)
        } catch (e: Exception) {
            Result.failure(e)
        }
        if (uploadResult.isFailure) {
            val error = uploadResult.exceptionOrNull()
            val failure = (error as? CloudCallException)?.failure ?: EpicCloudFailure(
                method = "PUT",
                path = filePath(fileName),
                source = "SettingsSaveFlow.run step 2 -> CloudStorageRepository.uploadFile -> " +
                    "AppBackend.uploadFile -> CloudBridge.uploadFileBytes -> " +
                    "FortniteCloudStorage.uploadFileFromBytes -> CloudHttpClient.put",
                detail = error?.message ?: "the upload failed",
            )
            val detail = failure.detail.orEmpty()
            // A refusal with a 4xx status (except 408), or a check that stopped the
            // upload before it was sent, proves Epic's copy did not change. A 5xx,
            // 408 or a failure with no status may have reached Epic after the
            // request left, so it is unconfirmed and never "nothing was saved".
            val status = failure.status
            val definiteRefusal = status != null && status in 400..499 && status != 408
            val provenNotSent = definiteRefusal ||
                detail.contains("Authentication required", ignoreCase = true) ||
                detail.contains("restricted", ignoreCase = true)
            val sentSha1 = SettingsSaveGuard.sha1(bytes)
            return SettingsSaveOutcome(
                saved = false,
                sentence = if (provenNotSent) {
                    failureSentence(failure)
                } else if (status != null) {
                    failureSentence(failure) +
                        " The upload is not confirmed. Open the editor again to check what Epic has."
                } else {
                    SettingsEditorWords.UPLOAD_UNCONFIRMED
                },
                bytes = if (provenNotSent) null else bytes,
                uploaded = !provenNotSent,
                sentSha1 = if (provenNotSent) null else sentSha1,
                logLines = listOf(
                    SettingsSaveLog.line(
                        step = "step 2: PUT the edited file once",
                        fileName = fileName,
                        failure = failure,
                        secrets = secrets,
                    )
                ),
            )
        }

        // 3. Read the listing again and compare Epic's hash with the bytes sent.
        val after = listFiles()
        val afterFiles = after.getOrNull()?.first
        if (after.isFailure || afterFiles == null) {
            val error = after.exceptionOrNull()
            val failure = (error as? CloudCallException)?.failure ?: EpicCloudFailure(
                method = "GET",
                path = filePath(fileName),
                source = "SettingsSaveFlow.run step 3 -> CloudStorageRepository.listFiles",
                detail = error?.message ?: "the file list could not be read",
            )
            return SettingsSaveOutcome(
                saved = false,
                // The PUT already succeeded, so this must never say nothing was saved.
                sentence = SettingsEditorWords.READ_BACK_FAILED,
                bytes = bytes,
                uploaded = true,
                sentSha1 = SettingsSaveGuard.sha1(bytes),
                logLines = listOf(
                    SettingsSaveLog.line(
                        step = "step 3: read the file hash back",
                        fileName = fileName,
                        failure = failure,
                        secrets = secrets,
                    )
                ),
            )
        }
        val stored = afterFiles.firstOrNull {
            it.uniqueFilename.equals(fileName, ignoreCase = true)
        }
        val storedSha1 = stored?.hash
        val sentSha1 = SettingsSaveGuard.sha1(bytes)
        if (storedSha1 == null || !storedSha1.equals(sentSha1, ignoreCase = true)) {
            val failure = EpicCloudFailure(
                method = "GET",
                path = filePath(fileName),
                status = 200,
                source = "SettingsSaveFlow.run step 3 -> compare stored hash " +
                    "${storedSha1 ?: "none"} with sent hash $sentSha1",
            )
            return SettingsSaveOutcome(
                saved = false,
                sentence = SettingsSaveGuard.notProven(storedSha1),
                bytes = bytes,
                uploaded = true,
                sentSha1 = sentSha1,
                logLines = listOf(
                    SettingsSaveLog.line(
                        step = "step 3: compare Epic's hash with the bytes sent",
                        fileName = fileName,
                        failure = failure,
                        secrets = secrets,
                    )
                ),
            )
        }

        // 4. Only now is the save proved. Name the file that was saved.
        return SettingsSaveOutcome(
            saved = true,
            sentence = SettingsEditorWords.savedFrom(fileName, bytes.size),
            bytes = bytes,
        )
    }

    /** One short failure sentence, with Epic's status and errorCode when it answered. */
    fun failureSentence(failure: EpicCloudFailure): String {
        val status = failure.status
        if (status != null) {
            val code = failure.errorCode?.takeIf { it.isNotBlank() }
            return if (code == null) {
                "Epic answered HTTP $status."
            } else {
                "Epic answered HTTP $status with error code $code."
            }
        }
        val detail = failure.detail.orEmpty()
        return when {
            detail.contains("Authentication required", ignoreCase = true) ->
                "The save did not start because the Epic sign-in is missing."
            detail.contains("restricted", ignoreCase = true) ->
                "That file cannot be overwritten by this app."
            detail.contains("check your connection", ignoreCase = true) ->
                "The save did not finish, so nothing was changed."
            else -> "Epic did not answer, so nothing was saved."
        }
    }

    companion object {
        private const val LISTING_PATH = "/fortnite/api/cloudstorage/user/{account}"

        private fun filePath(fileName: String): String =
            "/fortnite/api/cloudstorage/user/{account}/$fileName"
    }
}

/**
 * The one log line a failed save writes.
 *
 * It names the call, the file, the status, the first 200 characters of the body and the code
 * location. Every field passes through [redact] first, so a token, an account id or a device
 * key can never reach the Log screen.
 */
object SettingsSaveLog {
    private const val REDACTED = "<redacted>"
    private val ACCOUNT_ID = Regex("\\b[0-9a-fA-F]{32}\\b")
    private val BEARER = Regex("(?i)bearer\\s+[A-Za-z0-9._~+/=-]+")

    fun line(
        step: String,
        fileName: String,
        failure: EpicCloudFailure?,
        secrets: List<String> = emptyList(),
    ): String {
        val call = listOfNotNull(
            failure?.method?.takeIf { it.isNotBlank() },
            failure?.path?.takeIf { it.isNotBlank() },
        ).joinToString(" ").ifBlank { "none" }
        val body = failure?.body.orEmpty()
        val where = listOfNotNull(
            failure?.source?.takeIf { it.isNotBlank() },
            failure?.detail?.takeIf { it.isNotBlank() },
        ).joinToString("; ").ifBlank { "unknown" }
        val status = failure?.status?.toString() ?: "none"
        val errorCode = failure?.errorCode?.takeIf { it.isNotBlank() } ?: "none"
        return "Save failed at $step. " +
            "Call: ${redact(call, secrets)}. " +
            "File: ${redact(fileName, secrets)}. " +
            "Status: $status. " +
            "Error code: ${redact(errorCode, secrets)}. " +
            "Body: ${redact(body, secrets).take(200).ifBlank { "none" }}. " +
            "Where: ${redact(where, secrets)}."
    }

    /** Removes the known secrets, bearer values and 32-hex account ids from [text]. */
    fun redact(text: String, secrets: List<String> = emptyList()): String {
        var out = text
        for (secret in secrets.filter { it.length >= 4 }.sortedByDescending { it.length }) {
            out = out.replace(secret, REDACTED, ignoreCase = true)
        }
        out = BEARER.replace(out, "bearer $REDACTED")
        out = ACCOUNT_ID.replace(out, "<account>")
        return out
    }
}
