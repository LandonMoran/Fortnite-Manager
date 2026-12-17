package com.fortnitecloudsync.service

import com.fortnitecloudsync.data.ConnectionLine
import com.fortnitecloudsync.data.PartyStatusLine
import com.fortnitecloudsync.data.SessionLog
import com.fortnitecloudsync.eosparties.PartyState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** One read of the link: a real party answer, or the true reason it did not come. */
sealed class LinkRead {
    /** Epic answered with a party record. */
    data class Party(val state: PartyState) : LinkRead()

    /**
     * The read did not answer. [sentence] is the one true sentence for the screen,
     * and [logLine] is the step, the status and Epic's own code for the log.
     */
    data class Failed(val sentence: String, val logLine: String) : LinkRead()
}

/**
 * The words in the notification shade.
 *
 * The notice never says a party is held when Epic did not answer. A failed read
 * says so, and the last party is not shown as the current one.
 */
object LinkNotice {

    /** No answer yet, so no party is claimed before the first read. */
    const val READING = "Party link on. Reading the party."

    /** No party, from a real answer. */
    const val NOT_IN_PARTY = "Party link on. Not in a party."

    /** A party with an id but no member list: the size is unknown, not zero. */
    const val SIZE_UNKNOWN = "Party link on. Party found; size not known."

    /** The read did not answer, so no party is claimed. */
    const val FAILED = "Party link on. The party did not answer."

    /** Android 15 ended the data sync service after its daily time limit. */
    const val TIMEOUT =
        "Android stopped the party link after its time limit. Open the app to start it again."

    /** A party with [count] players, from a real answer. */
    fun inParty(count: Int): String =
        "Party link on. In a party with $count " + if (count == 1) "player." else "players."

    /** The notice for a real answer, or no party when the answer named none. */
    fun text(state: PartyState?): String {
        // A missing state means no read has happened yet. Only a real answer can
        // say there is no party.
        if (state == null) return READING
        val party = state.party ?: return NOT_IN_PARTY
        if (party.id.isBlank()) return NOT_IN_PARTY
        // The same union count the status line uses, so the shade never says a
        // different party size from the screen.
        val count = PartyStatusLine.partySize(party) ?: return SIZE_UNKNOWN
        return if (count <= 0) NOT_IN_PARTY else inParty(count)
    }

    /** The notice for the current link state before a new service starts reading. */
    fun current(state: PartyState?, failure: String): String =
        if (state == null && failure.isNotBlank()) FAILED else text(state)
}

/**
 * The one long-lived session: it keeps the party token fresh and reads the party
 * on a fixed interval, fast with the screen open and slower without it.
 *
 * There is one loop. A second [start] reuses the running loop and starts nothing.
 * A failed read waits before the next try, and the wait grows, so a dead link
 * never spins. A resume reads at once, so a session that died while the app was
 * away is rebuilt instead of shown as it was.
 *
 * The session owns no Android type, so the interval, the one loop, the backoff,
 * the notice text and the resume can all be tested without a phone.
 */
class PartyLinkSession(
    private val read: suspend () -> LinkRead,
    private val notice: (String) -> Unit = {},
    private val screenOn: () -> Boolean = { true },
    private val log: (String, String?) -> Unit = { plain, detail -> SessionLog.add(plain, detail) },
    private val wait: suspend (Long) -> Unit = { delay(it) }
) {

    private val oneRead = Mutex()

    private var loop: Job? = null

    /** The last sentence pushed to the shade. */
    var lastNotice: String? = null
        private set

    /** How many reads this session made. A test counts them. */
    var reads: Int = 0
        private set

    /** True while the one loop runs. */
    fun running(): Boolean = loop?.isActive == true

    /**
     * Start the one loop. True when this call started it, false when a loop was
     * already running and was reused.
     */
    fun start(scope: CoroutineScope): Boolean {
        if (loop?.isActive == true) return false
        loop = scope.launch { runLoop() }
        return true
    }

    /** Stop the loop. A read in flight finishes on its own. */
    fun stop() {
        loop?.cancel()
        loop = null
    }

    /**
     * The app came back to the front: forget the failure and read at once.
     *
     * A session that died while the app was away is rebuilt here, so the tab and
     * the shade show a fresh answer and never the stale one.
     */
    suspend fun resume(): LinkRead = pollOnce()

    /** The wait between two good reads: short with the screen open, long without. */
    fun intervalMs(screenOpen: Boolean): Long = if (screenOpen) FAST_MS else SLOW_MS

    /** One read, then the true notice for it. */
    suspend fun pollOnce(): LinkRead {
        val result = oneRead.withLock { read() }
        reads += 1
        when (result) {
            is LinkRead.Party -> {
                PartyLink.publish(result.state)
                ConnectionLine.connected()
                show(LinkNotice.text(result.state))
            }
            is LinkRead.Failed -> {
                // A failed read is not a party. The old one is dropped, and the
                // shade says the read failed, with Epic's reason in the log.
                PartyLink.fail(result.sentence)
                ConnectionLine.notConnected()
                log("Connection: the party did not answer.", result.logLine)
                show(LinkNotice.FAILED)
            }
        }
        return result
    }

    /** Push the sentence after every read, good or bad. */
    private fun show(text: String) {
        lastNotice = text
        notice(text)
    }

    private suspend fun runLoop() {
        var waitMs = FIRST_WAIT_MS
        while (currentCoroutineContext().isActive) {
            val result = pollOnce()
            if (result is LinkRead.Party) {
                waitMs = FIRST_WAIT_MS
                wait(intervalMs(screenOn()))
            } else {
                wait(waitMs)
                waitMs = (waitMs * 2).coerceAtMost(MAX_WAIT_MS)
            }
        }
    }

    companion object {
        /** The short interval, with the screen open. */
        const val FAST_MS = 15_000L

        /** The slower interval, with the screen off. */
        const val SLOW_MS = 60_000L

        /** The first wait after a failed read. */
        const val FIRST_WAIT_MS = 5_000L

        /** The longest wait between tries. Never a tight loop. */
        const val MAX_WAIT_MS = 120_000L
    }
}
