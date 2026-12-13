package com.fortnitecloudsync.progress

/**
 * The rule for the live quest numbers.
 *
 * While the Quests section is open and the app is in front, the profile may be
 * read once. A second read waits until [intervalMs] has passed since the last
 * attempt, so a screen that opens and closes quickly never sends two reads in
 * one minute. When the app goes behind another app, or the section closes, no
 * read is due at all.
 *
 * The class holds no coroutine and no clock of its own: the caller passes the
 * time, so the sixty-second rule is tested without waiting a minute.
 */
class QuestWatchGate(val intervalMs: Long = DEFAULT_INTERVAL_MS) {

    private var open = false
    private var foreground = false
    private var reading = false
    private var lastReadAt: Long? = null

    val isOpen: Boolean get() = open

    val isForeground: Boolean get() = foreground

    /** The section is on screen and the app is in front. */
    fun onOpen() {
        open = true
        foreground = true
    }

    /** The app came back to the front. Nothing is read if the section is closed. */
    fun onResume() {
        if (open) foreground = true
    }

    /** The app went behind another app. No read is due. */
    fun onPause() {
        foreground = false
        reading = false
    }

    /** The section left the screen. No read is due. */
    fun onClose() {
        open = false
        foreground = false
        reading = false
    }

    /** True when one read may start now. */
    fun mayRead(now: Long): Boolean {
        if (!open || !foreground || reading) return false
        val last = lastReadAt ?: return true
        return now - last >= intervalMs
    }

    /** Take the one read, so a second caller cannot start another. */
    fun beginRead(now: Long): Boolean {
        if (!mayRead(now)) return false
        reading = true
        return true
    }

    /**
     * The read ended, or failed. Both count as the minute's attempt: the next
     * read is a minute after the attempt, not a second after a failure.
     */
    fun endRead(now: Long) {
        reading = false
        lastReadAt = now
    }

    /** The read did not trust its answer. It still counts as an attempt. */
    fun failRead(now: Long) = endRead(now)

    /** A read made outside the watch, such as the Refresh button. */
    fun markRead(now: Long) = endRead(now)

    /**
     * Milliseconds until the next read, or null when no read is due because the
     * section is closed or the app is in the background. 0 means "now".
     */
    fun delayUntilRead(now: Long): Long? {
        if (!open || !foreground) return null
        val last = lastReadAt ?: return 0L
        return (last + intervalMs - now).coerceAtLeast(0L)
    }

    companion object {
        /** The profile is read at most once in this time while the section is open. */
        const val DEFAULT_INTERVAL_MS = 60_000L
    }
}
