package com.fortnitecloudsync.data

/**
 * Whether Fortnite is running.
 *
 * Fortnite runs on a PC or a console, never on the phone this app runs on, so the answer here
 * is always no. The guard stays first in the save, in FA11y's order, because the check must
 * come before anything is read or written, and because the same save code is used where the
 * game can run.
 */
object FortniteRunning {
    fun isRunning(): Boolean = false
}
