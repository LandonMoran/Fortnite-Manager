package com.fortnitecloudsync.data

import com.fortnitecloudsync.eosparties.UrlConnectionTransport
import com.fortnitecloudsync.presence.CountdownSpeech
import com.fortnitecloudsync.presence.PresenceAuth
import com.fortnitecloudsync.presence.PresenceReader
import com.fortnitecloudsync.presence.PresenceRest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * What the Presence tab, and the Party tab's section, show about players left.
 *
 * [playersLeft] is null when Epic sent no number, and [sentence] is then null too,
 * so the screen cannot show or speak a count the service did not send. [mode] is
 * the mode the playlist named, [inMatch] is the record's own answer, and
 * [countdown] is the one countdown sentence the announcer speaks, with
 * [countdownId] changing only when there is a new one to say.
 */
data class PresenceUiState(
    val playersLeft: Int? = null,
    val busy: Boolean = false,
    val checked: Boolean = false,
    val sentence: String? = null,
    val mode: String = "not in a party",
    val inMatch: Boolean = false,
    val countdown: String? = null,
    val countdownId: Long = 0L,
    /**
     * The read failed, in one full sentence.
     *
     * A failed read is never said as `Not in a match`: that is a fact about a
     * match, and the app did not read one. This holds the true sentence, with
     * Epic's own answer where one came.
     */
    val failure: String? = null
)

/** The words a failed presence read uses. Full sentences, no code and no id. */
object PresenceWords {

    /** Said when a read failed and Epic named why, such as `429`. */
    fun failed(reason: String?): String {
        val why = reason?.trim().orEmpty()
        if (why.isEmpty()) return "The presence read failed. Nothing was read about your match."
        return "The presence read failed. Epic's answer was " + why + "."
    }

    /**
     * Said when Epic sent his own record and that record holds no players-left
     * number: he is in the lobby, in a menu, or the match has ended.
     *
     * That is a reading, not a failed read, so it is never said as a failure.
     */
    const val NOT_IN_MATCH = "You are not in a match."

    /** Said when the record is in a match but carried no players-left number. */
    const val NO_NUMBER_IN_MATCH = "You are in a match, but Epic sent no players left."
}

/**
 * Reads players left for the signed-in account, on its own thread, and speaks the
 * countdown.
 *
 * The read is blocking, so it never runs on the main thread. It is read-only: the
 * token is used for presence only, and nothing here writes to Epic.
 *
 * Polling follows the owner's rule: every 15 seconds while a session is active and
 * the screen is on, and every 60 seconds once the count has not changed for two
 * minutes. The screen state comes from the shell, which sets it on resume and on
 * pause. A manual refresh reads at once and does not wait for the next poll.
 *
 * The countdown sentence comes from [CountdownSpeech], so a threshold is said once
 * per match, and never for a lobby or a missing number. The switch in Settings
 * turns the speech off without stopping the read.
 */
object PresenceController {

    /** The normal poll: 15 seconds. */
    const val FAST_MS = 15_000L

    /** The quiet poll: 60 seconds, after two minutes without a change. */
    const val SLOW_MS = 60_000L

    /** How long the count may stay the same before the quiet poll starts. */
    const val QUIET_AFTER_MS = 120_000L

    private const val SLICE_MS = 500L
    private const val NO_SESSION_MS = 5_000L

    private val _state = MutableStateFlow(PresenceUiState())
    val state: StateFlow<PresenceUiState> = _state.asStateFlow()

    private val reading = AtomicBoolean(false)
    private val screenOn = AtomicBoolean(false)
    private val lastChangeAt = AtomicLong(0L)
    private val countdownIds = AtomicLong(0L)
    private val countdown = CountdownSpeech()

    @Volatile
    private var polling = false

    private var pollThread: Thread? = null
    private var auth: PresenceAuth? = null

    /** The screen is on, so a poll may run. */
    fun setScreenOn(on: Boolean) {
        screenOn.set(on)
    }

    /** Begin the poll loop. A second call does nothing. */
    fun startPolling() {
        if (polling) return
        polling = true
        lastChangeAt.set(System.currentTimeMillis())
        val thread = Thread({ loop() }, "presence-poll").apply { isDaemon = true }
        pollThread = thread
        thread.start()
    }

    /** Stop the poll loop, and let any read in flight finish on its own. */
    fun stopPolling() {
        polling = false
        pollThread = null
    }

    /** One read now, for the Refresh control. It says so while it runs. */
    fun refresh() {
        if (reading.getAndSet(true)) return
        _state.value = _state.value.copy(busy = true)
        Thread({
            try {
                readNow()
            } finally {
                reading.set(false)
            }
        }, "presence-read").apply { isDaemon = true }.start()
    }

    private fun loop() {
        while (polling) {
            if (!screenOn.get()) {
                sleep(SLICE_MS)
                continue
            }
            val account = Session.accountId()
            val epic = Session.epicToken()
            if (account.isNullOrBlank() || epic.isNullOrBlank()) {
                sleep(NO_SESSION_MS)
                continue
            }
            if (reading.compareAndSet(false, true)) {
                try {
                    readNow()
                } finally {
                    reading.set(false)
                }
            }
            var waited = 0L
            val interval = intervalMs()
            while (polling && screenOn.get() && waited < interval) {
                sleep(SLICE_MS)
                waited += SLICE_MS
            }
        }
    }

    /** The wait between polls: fast while the count moves, slow once it is quiet. */
    fun intervalMs(): Long {
        val quiet = System.currentTimeMillis() - lastChangeAt.get()
        return if (quiet >= QUIET_AFTER_MS) SLOW_MS else FAST_MS
    }

    private fun readNow() {
        val account = Session.accountId()
        val epic = Session.epicToken()
        if (account.isNullOrBlank() || epic.isNullOrBlank()) {
            _state.value = _state.value.copy(
                busy = false,
                checked = true,
                playersLeft = null,
                sentence = null,
                inMatch = false,
                countdown = null
            )
            return
        }

        try {
            val token = auth ?: PresenceAuth(UrlConnectionTransport()).also { auth = it }
            val reader = PresenceReader(
                rest = PresenceRest(UrlConnectionTransport()),
                accountId = account,
                presenceToken = { token.token(epic) }
            )
            val result = reader.read()
            val now = System.currentTimeMillis()
            // No record at all is a failed read. That is said as a failure, never
            // as `Not in a match`: a match was not read at all. The note is a log
            // line, so only Epic's status code is said.
            if (result.record == null) {
                _state.value = _state.value.copy(
                    busy = false,
                    checked = true,
                    playersLeft = null,
                    sentence = null,
                    inMatch = false,
                    failure = PresenceWords.failed(result.refusedStatus)
                )
                return
            }
            // The record is his own and it holds no number. A lobby has none, so
            // this is a reading about the match and not a failed read.
            if (result.playersLeft == null) {
                _state.value = _state.value.copy(
                    busy = false,
                    checked = true,
                    playersLeft = null,
                    sentence = if (result.inMatch) {
                        PresenceWords.NO_NUMBER_IN_MATCH
                    } else {
                        PresenceWords.NOT_IN_MATCH
                    },
                    mode = result.mode.label,
                    inMatch = result.inMatch,
                    failure = null
                )
                return
            }
            if (result.playersLeft != _state.value.playersLeft) lastChangeAt.set(now)

            // The countdown is fed every reading, so turning the switch on mid-match
            // never dumps the thresholds that already passed.
            val line = countdown.onReading(result.record, now)
            val spoken = line.takeIf { CountdownSetting.enabled }
            val id = if (spoken != null) countdownIds.incrementAndGet() else _state.value.countdownId

            _state.value = PresenceUiState(
                playersLeft = result.playersLeft,
                busy = false,
                checked = true,
                sentence = result.spoken,
                mode = result.mode.label,
                inMatch = result.inMatch,
                countdown = spoken ?: _state.value.countdown,
                countdownId = id
            )
        } catch (e: Exception) {
            // No number, and no guess. The reason is Epic's own when it gave one.
            _state.value = _state.value.copy(
                busy = false,
                checked = true,
                playersLeft = null,
                sentence = null,
                inMatch = false,
                failure = PresenceWords.failed(e.message ?: e.javaClass.simpleName)
            )
        }
    }

    private fun sleep(ms: Long) {
        try {
            Thread.sleep(ms)
        } catch (e: InterruptedException) {
            polling = false
            Thread.currentThread().interrupt()
        }
    }
}
