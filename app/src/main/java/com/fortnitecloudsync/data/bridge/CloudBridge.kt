package com.fortnitecloudsync.data.bridge

import com.fortnitecloud.cloudsync.CloudOperationException
import com.fortnitecloud.cloudsync.EpicGamesAuth
import com.fortnitecloud.cloudsync.FortniteCloudStorage
import com.fortnitecloud.cloudsync.ListFilesResult
import com.fortnitecloudsync.data.Session

/**
 * The cloud-storage half of `fortnite_cloud_sync_backend.py`, now answered by `cloudsync`.
 *
 * The Python module kept the session in `AUTH` and the cloud calls in `CLOUD`. This bridge keeps
 * no session: the caller passes the access token and the account id it already holds, and each
 * call builds the same `FortniteCloudStorage` the Python module built once. Nothing is refreshed,
 * retried or cached, because the Python module did none of that.
 *
 * The answers are the same text as Python's `json.dumps`, so `AppBackend`'s parser and the
 * screens keep working unchanged.
 */
object CloudBridge {

    /**
     * The same storage the Python module held, with the session the app already has.
     *
     * A 401 gets one fresh token from the saved sign-in through [Session.freshEpicToken],
     * so a stale token is renewed without a browser or a new code.
     */
    private fun storage(accessToken: String, accountId: String): FortniteCloudStorage {
        val auth = EpicGamesAuth()
        auth.accessToken = accessToken
        auth.accountId = accountId
        return FortniteCloudStorage(auth, renewToken = { Session.freshEpicToken() })
    }

    /** `list_files_json`: the same keys, in the same order, as Python writes them. */
    fun listFilesJson(accessToken: String, accountId: String, filterRestricted: Boolean): String {
        val result = try {
            storage(accessToken, accountId).listFilesData(filterRestricted)
        } catch (exc: Exception) {
            ListFilesResult(
                false,
                exc.message?.takeIf { it.isNotBlank() }
                    ?: "Failed to list cloud storage files",
                emptyList(),
                0,
            )
        }
        val payload = linkedMapOf<String, Any?>(
            "success" to result.success,
            "message" to result.message,
            "files" to result.files,
            "filtered_count" to result.filteredCount,
        )
        result.failure?.let { failure ->
            payload["failure"] = linkedMapOf<String, Any?>(
                "method" to failure.method,
                "path" to failure.path,
                "status" to failure.status,
                "errorCode" to failure.errorCode,
                "body" to failure.body,
                "source" to failure.source,
                "detail" to failure.detail,
            )
        }
        return Json.text(payload)
    }

    /** `download_file_bytes`: the bytes of one file, or an exception with Python's message. */
    fun downloadFileBytes(accessToken: String, accountId: String, uniqueFilename: String): ByteArray =
        storage(accessToken, accountId).downloadFileToBytes(uniqueFilename)

    /** `upload_file_bytes`: the message Python returned, or an exception with its message. */
    fun uploadFileBytes(
        accessToken: String,
        accountId: String,
        uniqueFilename: String,
        data: ByteArray,
    ): String = storage(accessToken, accountId).uploadFileFromBytes(uniqueFilename, data)

    /** `delete_file`: the message Python returned, or an exception with its message and details. */
    fun deleteFile(accessToken: String, accountId: String, uniqueFilename: String): String {
        val outcome = storage(accessToken, accountId).deleteFileOutcome(uniqueFilename)
        if (!outcome.success) throw CloudOperationException(outcome.message, outcome.failure)
        return outcome.message
    }

    /** What the Python module raised: a `RuntimeError` carrying the message. */
    class CloudOperationFailed(message: String) : RuntimeException(message)

    /**
     * `json.dumps` text with Python's rules: `, ` between items, `: ` after a key, and every
     * character outside printable ASCII written as `\uXXXX`. `org.json` is not used because this
     * file is also compiled outside Android, where it does not exist.
     */
    private object Json {
        fun text(value: Any?): String = buildString { write(this, value) }

        private fun write(out: StringBuilder, value: Any?) {
            when (value) {
                null -> out.append("null")
                is Boolean -> out.append(if (value) "true" else "false")
                is String -> quote(out, value)
                is Char -> quote(out, value.toString())
                is Double -> out.append(floatText(value))
                is Float -> out.append(floatText(value.toDouble()))
                is Number -> out.append(value.toString())
                is Map<*, *> -> {
                    out.append('{')
                    var first = true
                    for ((key, item) in value) {
                        if (!first) out.append(", ")
                        first = false
                        quote(out, key.toString())
                        out.append(": ")
                        write(out, item)
                    }
                    out.append('}')
                }
                is Iterable<*> -> {
                    out.append('[')
                    var first = true
                    for (item in value) {
                        if (!first) out.append(", ")
                        first = false
                        write(out, item)
                    }
                    out.append(']')
                }
                is Array<*> -> write(out, value.asList())
                else -> quote(out, value.toString())
            }
        }

        /** Python writes a whole float with its `.0`, and keeps `NaN` and the infinities. */
        private fun floatText(value: Double): String = when {
            value.isNaN() -> "NaN"
            value == Double.POSITIVE_INFINITY -> "Infinity"
            value == Double.NEGATIVE_INFINITY -> "-Infinity"
            else -> {
                val written = value.toString()
                if (written.contains('.') || written.contains('E') || written.contains('e')) written
                else "$written.0"
            }
        }

        private fun quote(out: StringBuilder, text: String) {
            out.append('"')
            for (ch in text) {
                when (ch) {
                    '"' -> out.append("\\\"")
                    '\\' -> out.append("\\\\")
                    '\n' -> out.append("\\n")
                    '\r' -> out.append("\\r")
                    '\t' -> out.append("\\t")
                    '\b' -> out.append("\\b")
                    '\u000C' -> out.append("\\f")
                    else -> {
                        val code = ch.code
                        if (code < 0x20 || code > 0x7E) out.append("\\u").append(hex4(code))
                        else out.append(ch)
                    }
                }
            }
            out.append('"')
        }

        private fun hex4(value: Int): String {
            val digits = "0123456789abcdef"
            return buildString(4) {
                append(digits[(value shr 12) and 0xF])
                append(digits[(value shr 8) and 0xF])
                append(digits[(value shr 4) and 0xF])
                append(digits[value and 0xF])
            }
        }
    }
}
