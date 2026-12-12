package com.fortnitecloudsync.data

/**
 * The one place a plain object can write a line into the app's status log, the
 * log that CopyLog reads and copies.
 *
 * The screen owns that log, so it sets [sink] when it starts. With no sink the
 * lines are dropped, and no caller has to know where the log lives.
 */
object StatusLog {

    @Volatile
    var sink: ((String) -> Unit)? = null

    fun add(line: String) {
        sink?.invoke(line)
    }
}
