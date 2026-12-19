package com.fortnitecloudsync.data

/** What the party record showed after a mode launch was accepted. */
enum class ModeReadBackVerdict {
    /** The party holds the sent code. */
    CONFIRMED,
    /** The final read plainly holds a different mode of the same family. */
    NOT_HELD,
    /** The wait ran out before the record showed the code, or the read failed. */
    NOT_CONFIRMED
}

/** The last party state read, its code and what can be said about the change. */
data class ModeReadBack<T>(
    val last: T?,
    val finalCode: String?,
    val verdict: ModeReadBackVerdict,
    val aborted: Boolean = false
)

/**
 * Waits for the game to write the party record after a mode launch link is
 * accepted.
 *
 * The game writes its record some seconds after the launch link reaches it. One
 * short window was too short and reported a false failure. The wait polls for up
 * to [TIMEOUT_MS] with a short pause, and stops at once when the record shows
 * the sent code. A final read after the full wait decides what the party plainly
 * holds:
 *
 * - the sent code: confirmed;
 * - the code the party held before the launch, no code, or a failed read: not
 *   confirmed yet, never "did not take";
 * - a different code of the same family: the change did not take.
 */
object ModeReadBackWait {
    /** The longest wait for the game to write the party record. */
    const val TIMEOUT_MS = 25_000L

    /** The pause between party reads. */
    const val PAUSE_MS = 900L

    fun <T> await(
        expected: String,
        beforeCode: String?,
        aborted: () -> Boolean = { false },
        timeoutMs: Long = TIMEOUT_MS,
        pauseMs: Long = PAUSE_MS,
        clock: () -> Long = { System.nanoTime() / 1_000_000L },
        sleep: (Long) -> Unit = { Thread.sleep(it) },
        isOtherMode: (String) -> Boolean = { false },
        codeOf: (T) -> String?,
        matches: (T) -> Boolean = {
            val code = codeOf(it)
            code != null && code.equals(expected, ignoreCase = true)
        },
        read: () -> T?
    ): ModeReadBack<T> {
        if (aborted()) {
            return ModeReadBack(null, null, ModeReadBackVerdict.NOT_CONFIRMED, aborted = true)
        }
        val start = clock()
        var last: T? = null
        var lastCode: String? = null
        fun attempt(): T? {
            if (aborted()) return null
            val state = runCatching { read() }.getOrNull() ?: return null
            last = state
            lastCode = codeOf(state)
            return state
        }
        while (true) {
            if (aborted()) {
                return ModeReadBack(last, lastCode, ModeReadBackVerdict.NOT_CONFIRMED, aborted = true)
            }
            val state = attempt()
            if (state != null && matches(state)) {
                return ModeReadBack(last, lastCode, ModeReadBackVerdict.CONFIRMED)
            }
            val elapsed = (clock() - start).coerceAtLeast(0L)
            if (elapsed >= timeoutMs) break
            val wait = minOf(pauseMs, timeoutMs - elapsed)
            if (wait > 0L) {
                sleep(wait)
                if (aborted()) {
                    return ModeReadBack(last, lastCode, ModeReadBackVerdict.NOT_CONFIRMED, aborted = true)
                }
            }
        }
        if (aborted()) {
            return ModeReadBack(last, lastCode, ModeReadBackVerdict.NOT_CONFIRMED, aborted = true)
        }
        // One final read after the full wait decides what the party plainly holds.
        val final = attempt()
        val finalCode = final?.let { codeOf(it) }
        val verdict = when {
            final == null -> ModeReadBackVerdict.NOT_CONFIRMED
            finalCode.isNullOrBlank() -> ModeReadBackVerdict.NOT_CONFIRMED
            finalCode.equals(expected, ignoreCase = true) -> ModeReadBackVerdict.CONFIRMED
            !beforeCode.isNullOrBlank() && finalCode.equals(beforeCode, ignoreCase = true) ->
                ModeReadBackVerdict.NOT_CONFIRMED
            isOtherMode(finalCode) -> ModeReadBackVerdict.NOT_HELD
            else -> ModeReadBackVerdict.NOT_CONFIRMED
        }
        return ModeReadBack(last, finalCode ?: lastCode, verdict)
    }
}
