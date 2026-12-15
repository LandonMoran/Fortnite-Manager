package com.fortnitecloudsync.service

import com.fortnitecloud.http.EpicTime

import com.fortnitecloudsync.eosparties.PartyState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The party session the foreground service holds, and what the Party tab reads.
 *
 * The service is the one place that keeps asking Epic about the party while the
 * app is not in front. It writes each answer here, so the Party tab shows the
 * last real answer and never invents one.
 *
 * A third-party client cannot always hold a party that Epic ends. When the party
 * is gone, [failure] says so in one true sentence and the service keeps trying,
 * with a wait between tries, never in a tight loop.
 */
object PartyLink {

    private val partyState = MutableStateFlow<PartyState?>(null)

    private val failureState = MutableStateFlow("")

    private val updated = MutableStateFlow(0L)

    /** The last party Epic described, or null when none has been read yet. */
    val party: StateFlow<PartyState?> = partyState.asStateFlow()

    /** One true sentence when the last call failed, or "" when it worked. */
    val failure: StateFlow<String> = failureState.asStateFlow()

    /** When the last answer, good or bad, arrived. 0 means nothing yet. */
    val updatedAtMs: StateFlow<Long> = updated.asStateFlow()

    /** A real answer from Epic. */
    fun publish(state: PartyState, nowMs: Long = EpicTime.nowMillis()) {
        partyState.value = state
        failureState.value = ""
        updated.value = nowMs
    }

    /**
     * A call that did not answer, with the one sentence to say.
     *
     * The old party is dropped: a failed read is not the current party, and
     * showing it as one is the fault this prevents.
     */
    fun fail(sentence: String, nowMs: Long = EpicTime.nowMillis()) {
        partyState.value = null
        failureState.value = sentence
        updated.value = nowMs
    }

    /** Signing out ends the session, so nothing is left to show. */
    fun clear() {
        partyState.value = null
        failureState.value = ""
        updated.value = 0L
    }
}
