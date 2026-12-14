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
 * arrive. Until the send answers, the gate stays shut: a clock alone never opens
 * it, because a send that is still out can answer at any moment and a second
 * send would then double up. The way out is a real answer, or [clear] on
 * sign-out and on Forget this device.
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

    /** True from [take] until [release] or [clear]: a send is out and unanswered. */
    private var inFlight = false

    /**
     * Take the gate for one send. False means a launch is still out or still
     * loading, so the caller must send nothing.
     */
    @Synchronized
    fun take(now: Long = System.currentTimeMillis()): Boolean {
        if (isHeld(now)) return false
        inFlight = true
        quietSince = now
        return true
    }

    /** The send has answered. The gate stays quiet for [QUIET_MS] from [now]. */
    @Synchronized
    fun release(now: Long = System.currentTimeMillis()) {
        inFlight = false
        quietSince = now
    }

    /**
     * True while a launch is out, or while the game is still loading after it.
     *
     * A send that is out holds the gate with no time limit, so a second launch
     * cannot start behind the first one. The quiet time counts only after the
     * send answered.
     */
    @Synchronized
    fun isHeld(now: Long = System.currentTimeMillis()): Boolean {
        if (inFlight) return true
        val since = quietSince ?: return false
        return now - since < QUIET_MS
    }

    /** Open the gate at once. Called on sign-out and on Forget this device. */
    @Synchronized
    fun clear() {
        inFlight = false
        quietSince = null
    }
}
