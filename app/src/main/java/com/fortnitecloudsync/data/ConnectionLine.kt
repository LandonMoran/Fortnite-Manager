package com.fortnitecloudsync.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Whether the app is holding a live connection to Epic right now.
 *
 * The line is only ever "connected" after a real call to Epic answered. Anything
 * else, including "not tried yet", is "not connected", because a line that says
 * connected when nothing answered is worse than no line at all.
 */
object ConnectionLine {

    /** The exact line he hears and reads when the link is up. */
    const val CONNECTED = "Connection, connected."

    /** The exact line he hears and reads when the link is down or not known. */
    const val NOT_CONNECTED = "Connection, not connected."

    private val state = MutableStateFlow(NOT_CONNECTED)

    /** The line to show. Never empty, never a code. */
    val line: StateFlow<String> = state.asStateFlow()

    /** A real call to Epic answered. */
    fun connected() {
        state.value = CONNECTED
    }

    /** A call did not answer, or nothing has been tried. */
    fun notConnected() {
        state.value = NOT_CONNECTED
    }

    /** The line for the current state. */
    fun sentence(): String = state.value
}
