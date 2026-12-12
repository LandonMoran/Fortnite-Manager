package com.fortnitecloudsync.data

import java.util.concurrent.atomic.AtomicBoolean

/**
 * One change at a time.
 *
 * A second tap while a change is in flight is refused, and one sentence says why.
 * Every change must call [end] when it finishes, including when it fails, so the
 * app never stays locked.
 */
class ChangeGate {

    private val busy = AtomicBoolean(false)

    /** True when this caller may run the change. Every true needs one [end]. */
    fun begin(): Boolean = busy.compareAndSet(false, true)

    /** The change is over. Safe to call more than once. */
    fun end() {
        busy.set(false)
    }

    /** True while a change is in flight. */
    val inFlight: Boolean
        get() = busy.get()

    companion object {
        /** The one sentence a second tap hears. */
        const val LOADING = "One moment. The last game is still loading."
    }
}
