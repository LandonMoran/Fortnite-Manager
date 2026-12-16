package com.fortnitecloudsync.data

import android.content.Context
import java.io.File

/**
 * One small local record of the last uncaught crash.
 *
 * An uncaught exception closes the app before the Log screen can keep its lines.
 * This writes the exception type, message and stack trace to one app-private
 * file, with account ids, tokens, keys and secrets removed. On the next launch
 * the lines are added to [SessionLog], so the existing Log screen and Copy log
 * show the exact line that closed the app. The file stays until the Log screen
 * opens, so a crash that repeats before that screen is reachable is shown again
 * on the launch after it.
 *
 * Nothing here is uploaded, and no token, key or account id is kept.
 */
object CrashTrace {

    private const val FILE_NAME = "last-crash.txt"
    private const val MAX_CHARS = 20_000

    private val BEARER = Regex("(?i)\\b(bearer)\\s+[A-Za-z0-9._~+/=-]+")
    private val JWT = Regex("\\beyJ[A-Za-z0-9_-]*\\.[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]*")
    private val KEY_VALUE = Regex(
        "(?i)([\"']?(?:access_token|refresh_token|id_token|token|authorization|" +
            "password|passwd|secret|client_secret|api[_-]?key|private[_-]?key|" +
            "account_id|accountId|device_id|deviceId|session|jwt)[\"']?\\s*[:=]\\s*[\"']?)" +
            "([^\"'\\s&,;}\\]]+)"
    )
    private val UUID = Regex(
        "\\b[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}\\b"
    )
    private val HEX32 = Regex("\\b[0-9a-fA-F]{32,}\\b")
    private val LONG_OPAQUE = Regex("\\b[A-Za-z0-9_+/=-]{48,}\\b")

    /** Remove anything that could be a token, key, account id or secret. */
    internal fun sanitize(text: String): String {
        var out = BEARER.replace(text) { match ->
            match.groupValues[1] + " <redacted>"
        }
        out = JWT.replace(out, "<redacted-token>")
        out = KEY_VALUE.replace(out) { match ->
            match.groupValues[1] + "<redacted>"
        }
        out = UUID.replace(out, "<redacted-id>")
        out = HEX32.replace(out, "<redacted-id>")
        out = LONG_OPAQUE.replace(out, "<redacted-token>")
        return out
    }

    /** Save one uncaught exception, without secrets, for the next launch. */
    fun record(context: Context, error: Throwable) {
        try {
            val raw = error::class.java.name + ": " + (error.message ?: "") + "\n" +
                error.stackTraceToString()
            val text = sanitize(raw).take(MAX_CHARS)
            val folder = context.applicationContext.filesDir
            val file = File(folder, FILE_NAME)
            val temp = File(folder, FILE_NAME + ".tmp")
            temp.writeText(text, Charsets.UTF_8)
            if (!temp.renameTo(file)) {
                file.writeText(text, Charsets.UTF_8)
                temp.delete()
            }
        } catch (e: Throwable) {
            // A crash handler must never throw. The line is kept in memory if it can be.
            SessionLog.add(
                "The crash trace could not be saved.",
                e.message ?: e::class.java.simpleName
            )
        }
    }

    /**
     * Add the last crash to the live log. The file is kept until [acknowledge]
     * runs from the Log screen, so a repeated start crash is not lost.
     */
    fun showOnNextLaunch(context: Context) {
        val file = File(context.applicationContext.filesDir, FILE_NAME)
        if (!file.isFile) return
        try {
            val text = file.readText(Charsets.UTF_8).trim()
            if (text.isNotEmpty()) {
                SessionLog.add("Last launch ended with an error. Crash trace:")
                for (line in text.lines()) {
                    if (line.isNotBlank()) SessionLog.add(line)
                }
            }
        } catch (e: Exception) {
            SessionLog.add(
                "The saved crash trace could not be read.",
                e.message ?: e::class.java.simpleName
            )
            try {
                if (!file.delete()) {
                    SessionLog.add("The damaged crash trace file could not be removed.")
                }
            } catch (deleteError: Exception) {
                SessionLog.add(
                    "The damaged crash trace file could not be removed.",
                    deleteError.message ?: deleteError::class.java.simpleName
                )
            }
        }
    }

    /** The Log screen opened, so the saved trace has been seen. Remove it. */
    fun acknowledge(context: Context) {
        val file = File(context.applicationContext.filesDir, FILE_NAME)
        if (!file.exists()) return
        try {
            if (!file.delete()) {
                SessionLog.add("The saved crash trace could not be removed after it was read.")
            }
        } catch (e: Exception) {
            SessionLog.add(
                "The saved crash trace could not be removed after it was read.",
                e.message ?: e::class.java.simpleName
            )
        }
    }
}
