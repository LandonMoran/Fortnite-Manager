package com.fortnitecloud.http

/**
 * The one log sink for the shared HTTP client.
 *
 * Every line goes through [Redactor] first. The app replaces [sink] with its own
 * status log; tests can collect the lines. The default sink is silent, so a library
 * run on a desktop does not write a token-bearing line to stderr by accident.
 */
object HttpLog {

    @Volatile
    var sink: (String) -> Unit = {}

    fun write(line: String) {
        val safe = Redactor.redact(line)
        sink(safe)
    }

    internal fun info(line: String) = write("info: $line")

    internal fun warn(line: String) = write("warn: $line")
}
