package com.fortnitecloudsync.data

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Every line the app writes this session, for the Log screen and its Copy button.
 *
 * A line is plain words first, then the detail in brackets, because the whole
 * point is that he can send it to someone. No token, no key and no account id is
 * ever written here: the detail is a step, an HTTP status and Epic's own error
 * code.
 *
 * The list is kept in memory only for now, so a restart starts a fresh list. It
 * holds the last [MAX_LINES] lines, so a long session cannot grow without limit.
 */
object SessionLog {

    /** The most lines kept. A party that retries for hours cannot fill the phone. */
    const val MAX_LINES = 2_000

    private val time = SimpleDateFormat("HH:mm:ss", Locale.US)

    private val lines = ArrayDeque<String>()

    /**
     * One line: the plain words, then the detail.
     *
     * [detail] is optional. When it is blank the line is the plain words only.
     */
    fun add(plain: String, detail: String? = null) {
        val words = plain.trim()
        if (words.isEmpty()) return
        val extra = detail?.trim().orEmpty()
        val line = if (extra.isEmpty()) words else "$words ($extra)"
        synchronized(lines) {
            lines.addLast("[" + time.format(Date()) + "] " + line)
            while (lines.size > MAX_LINES) lines.removeFirst()
        }
    }

    /** Every line this session, oldest first. */
    fun all(): List<String> = synchronized(lines) { lines.toList() }

    /** What the Copy button copies: every line, one per row. */
    fun text(): String = all().joinToString("\n")

    /** A test and a sign-out both start with an empty log. */
    fun clear() {
        synchronized(lines) { lines.clear() }
    }
}
