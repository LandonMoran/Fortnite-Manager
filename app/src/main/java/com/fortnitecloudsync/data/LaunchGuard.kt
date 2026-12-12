package com.fortnitecloudsync.data

/**
 * One launch in flight at a time.
 *
 * Two sends during a join killed the game on 2026-12-12, so a playlist switch
 * and a Creative island start share this one gate. While a launch is out, or
 * while the game is still loading after it, a second tap sends nothing and says
 * [BUSY_SENTENCE].
 *
 * Nothing is retried. The gate is taken once and released once, when the send
 * answers, and it then stays quiet for [QUIET_MS] so the game has time to
 * arrive. A tap after that time opens the gate again, even if the first send
 * never answered, so the app can never stay blocked. It also clears on sign-out
 * and on Forget this device.
 */
object LaunchGuard {

    /**
     * How long a launch stays guarded after it starts or answers, in milliseconds.
     *
     * 20 seconds. Epic's `notified` means the console has the link, and the game
     * then loads for about ten seconds. Twenty covers that load with room to
     * spare, and a tap after it works at once, so he is never stuck for long.
     */
    const val QUIET_MS = 20_000L

    /** Said when a launch is already out. One sentence, no code and no status. */
    const val BUSY_SENTENCE = "One moment. The last game is still loading."

    /** When the current send started, or when the last one answered. Null is open. */
    private var quietSince: Long? = null

    /**
     * Take the gate for one send. False means a launch is still out or still
     * loading, so the caller must send nothing.
     */
    @Synchronized
    fun take(now: Long = System.currentTimeMillis()): Boolean {
        // A tap after the quiet time opens the gate, so it cannot wedge the app.
        if (isHeld(now)) return false
        quietSince = now
        return true
    }

    /** The send has answered. The gate stays quiet for [QUIET_MS] from [now]. */
    @Synchronized
    fun release(now: Long = System.currentTimeMillis()) {
        quietSince = now
    }

    /** True while a launch is out, or while the game is still loading after it. */
    @Synchronized
    fun isHeld(now: Long = System.currentTimeMillis()): Boolean {
        val since = quietSince ?: return false
        return now - since < QUIET_MS
    }

    /** Open the gate at once. Called on sign-out and on Forget this device. */
    @Synchronized
    fun clear() {
        quietSince = null
    }
}
