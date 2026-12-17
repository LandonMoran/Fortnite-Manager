package com.fortnitecloudsync.data

import com.fortnitecloudsync.data.StatusLog
import com.fortnitecloud.http.EpicTime

import com.fortnitecloudsync.eosparties.UrlConnectionTransport
import com.fortnitecloudsync.presence.CountdownSpeech
import com.fortnitecloudsync.presence.PresenceAuth
import com.fortnitecloudsync.presence.PresenceException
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
    /** The mode the playlist named. Null when the record named none the app knows. */
    val mode: String? = null,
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

    /**
     * Said when a read failed. Epic's own answer is the reason whenever Epic gave
     * one, such as `429`; otherwise [detail] says what stopped the read.
     */
    fun failed(reason: String?, detail: String? = null): String {
        val why = reason?.trim().orEmpty()
        // A refused presence token is named plainly, not hidden behind the number.
        if (why == "401") {
            return "Epic refused the presence token with HTTP 401. Sign in again to read your match."
        }
        if (why == "403") {
            return "Epic refused the presence token with HTTP 403. A new sign-in will not help."
        }
        if (why.isNotEmpty()) return "The presence read failed. Epic's answer was " + why + "."
        val what = detail?.trim().orEmpty()
        if (what.isEmpty()) return "The presence read failed. Nothing was read about your match."
        return "The presence read failed. $what"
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
 * The presence token, kept for the sign-in it belongs to.
 *
 * The token used to be kept for the whole run, so a new sign-in, or a different
 * account, kept reading with the old one. The cache holds a key built from the
 * account and the Epic token, and that key is never logged, spoken or saved.
 */
internal class PresenceAuthCache(private val make: () -> PresenceAuth) {

    private var key: String? = null
    private var auth: PresenceAuth? = null

    @Synchronized
    fun of(account: String, epicToken: String): PresenceAuth {
        val wanted = account + "\u0000" + epicToken
        val held = auth
        if (held != null && key == wanted) return held
        val fresh = make()
        auth = fresh
        key = wanted
        return fresh
    }

    /** Sign-out or account change: forget the token and its key. */
    @Synchronized
    fun clear() {
        key = null
        auth = null
    }
}

/**
 * One poll loop at a time.
 *
 * A stop followed by a start is two different loops. The old loop may still be in
 * its half-second sleep when the new one starts, so a plain flag let both run and
 * doubled the reads. Each loop carries the token it was given, and a token stops
 * being valid at the next stop, so a stopped loop can never read again.
 */
internal class PollGate {

    @Volatile
    private var generation = 0L
    private var running = false

    /** The token for a new loop, or null when one already runs. */
    @Synchronized
    fun start(): Long? {
        if (running) return null
        running = true
        generation += 1
        return generation
    }

    /** True while [token] is the loop that may run. */
    fun runs(token: Long): Boolean = generation == token

    /** Stop the running loop for good. A later start gets a new token. */
    @Synchronized
    fun stop() {
        running = false
        generation += 1
    }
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
    private val generation = AtomicLong(0L)
    private val stateLock = Any()

    @Volatile
    private var polling = false

    /** True after a sign-out reset until the next sign-in, so stale reads stop. */
    @Volatile
    private var blocked = false

    private var pollThread: Thread? = null
    private val gate = PollGate()
    private val authCache = PresenceAuthCache { PresenceAuth(UrlConnectionTransport()) }

    /** The screen is on, so a poll may run. */
    fun setScreenOn(on: Boolean) {
        screenOn.set(on)
    }

    /** Begin the poll loop. A second call does nothing. */
    fun startPolling() {
        // One loop only: a start while one runs is the same loop, not a second one.
        val token = gate.start() ?: return
        polling = true
        lastChangeAt.set(EpicTime.nowMillis())
        val thread = Thread({ loop(token) }, "presence-poll").apply { isDaemon = true }
        pollThread = thread
        thread.start()
    }

    /** Stop the poll loop, and let any read in flight finish on its own. */
    fun stopPolling() {
        polling = false
        pollThread = null
        // The stopped loop's token is dead, even if the loop is mid-sleep, so a
        // start right after this one can never leave two loops reading.
        gate.stop()
    }

    /** Sign-out or account change: stop polling and forget every read and countdown. */
    fun reset() {
        synchronized(stateLock) {
            blocked = true
            generation.incrementAndGet()
            stopPolling()
            lastChangeAt.set(0L)
            countdown.reset()
            authCache.clear()
            _state.value = PresenceUiState()
        }
    }

    /** A new sign-in or account change: clear old reads and allow fresh ones. */
    fun signedIn() {
        synchronized(stateLock) {
            blocked = false
            generation.incrementAndGet()
            lastChangeAt.set(EpicTime.nowMillis())
            countdown.reset()
            authCache.clear()
            _state.value = PresenceUiState()
        }
    }

    /** One read now, for the Refresh control. It says so while it runs. */
    fun refresh() {
        synchronized(stateLock) {
            if (blocked || !Session.hasSignIn()) return
            if (reading.getAndSet(true)) return
            _state.value = _state.value.copy(busy = true)
        }
        Thread({
            try {
                readNow()
            } finally {
                reading.set(false)
            }
        }, "presence-read").apply { isDaemon = true }.start()
    }

    private fun loop(token: Long) {
        while (polling && gate.runs(token)) {
            if (!screenOn.get()) {
                sleep(SLICE_MS)
                continue
            }
            val account = Session.accountId()
            val epic = Session.epicToken()
            if (account.isNullOrBlank() || epic.isNullOrBlank()) {
                // Show the failure sentence instead of an old match count while
                // polling waits for a sign-in.
                if (reading.compareAndSet(false, true)) {
                    try {
                        readNow()
                    } finally {
                        reading.set(false)
                    }
                }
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
            while (polling && gate.runs(token) && screenOn.get() && waited < interval) {
                sleep(SLICE_MS)
                waited += SLICE_MS
            }
        }
    }

    /** The wait between polls: fast while the count moves, slow once it is quiet. */
    fun intervalMs(): Long {
        val quiet = EpicTime.nowMillis() - lastChangeAt.get()
        return if (quiet >= QUIET_AFTER_MS) SLOW_MS else FAST_MS
    }

    private fun readNow() {
        val gen = generation.get()
        val logGen = StatusLog.currentGeneration()
        val account = Session.accountId()
        val epic = Session.epicToken()
        fun current(): Boolean = generation.get() == gen && !blocked &&
            Session.hasSignIn() && Session.accountId() == account
        if (blocked) return
        if (account.isNullOrBlank() || epic.isNullOrBlank()) {
            // A sign-out or a new sign-in while this read was deciding must not
            // let the blank-account result overwrite the newer presence state.
            synchronized(stateLock) {
                if (!current()) return
                _state.value = _state.value.copy(
                    busy = false,
                    checked = false,
                    playersLeft = null,
                    sentence = null,
                    mode = null,
                    inMatch = false,
                    countdown = null,
                    failure = "Players left. Not signed in or sign-in failed, so the match was not read."
                )
            }
            return
        }

        try {
            // The token is kept for this sign-in only: a new sign-in, or another
            // account, gets a fresh one.
            var currentEpic: String = epic
            var epicRenewed = false
            var presenceAuth = authCache.of(account, epic)
            fun renewEpic(refused: String): String? {
                if (epicRenewed) return null
                val fresh = Session.freshEpicToken()
                if (fresh.isNullOrBlank() || fresh == refused) return null
                epicRenewed = true
                currentEpic = fresh
                authCache.clear()
                presenceAuth = authCache.of(account, fresh)
                return fresh
            }
            fun presenceToken(): String = try {
                presenceAuth.token(currentEpic)
            } catch (e: PresenceException) {
                // Only a 401 means the saved token was refused and a renewal can
                // help. A 403 is a permission answer, so it is not retried.
                if (e.status == 401) {
                    val fresh = renewEpic(currentEpic) ?: throw e
                    presenceAuth.repair(fresh)
                } else throw e
            }
            fun repairPresenceToken(): String = try {
                presenceAuth.repair(currentEpic)
            } catch (e: PresenceException) {
                if (e.status == 401) {
                    val fresh = renewEpic(currentEpic) ?: throw e
                    presenceAuth.repair(fresh)
                } else throw e
            }
            val reader = PresenceReader(
                rest = PresenceRest(UrlConnectionTransport()),
                accountId = account,
                presenceToken = { presenceToken() },
                repairPresenceToken = { repairPresenceToken() }
            )
            val result = reader.read()
            // The state write, the countdown mutation and the reset share one
            // lock, so a sign-out can never be overwritten by a late read.
            synchronized(stateLock) {
                if (!current()) return
                val now = EpicTime.nowMillis()
                // No record at all is a failed read. That is said as a failure, never
                // as `Not in a match`: a match was not read at all. The note is a log
                // line, so it is never spoken: only Epic's own answer, or the plain
                // detail of what stopped the read.
                if (result.record == null) {
                    _state.value = _state.value.copy(
                        busy = false,
                        checked = true,
                        playersLeft = null,
                        sentence = null,
                        mode = null,
                        inMatch = false,
                        countdown = null,
                        failure = PresenceWords.failed(result.reason, result.detail)
                    )
                    return
                }
                // The record is his own and it holds no number. A lobby has none, so
                // this is a reading about the match and not a failed read.
                if (result.playersLeft == null) {
                    // The countdown is fed this reading too, so a lobby never clears
                    // the last countdown sentence.
                    val line = countdown.onReading(result.record, now)
                    val spoken = line.takeIf { CountdownSetting.enabled }
                    val id = if (spoken != null) {
                        countdownIds.incrementAndGet()
                    } else {
                        _state.value.countdownId
                    }
                    _state.value = _state.value.copy(
                        busy = false,
                        checked = true,
                        playersLeft = null,
                        sentence = if (result.inMatch) {
                            PresenceWords.NO_NUMBER_IN_MATCH
                        } else {
                            PresenceWords.NOT_IN_MATCH
                        },
                        mode = modeOf(result),
                        inMatch = result.inMatch,
                        failure = null,
                        countdown = spoken ?: _state.value.countdown,
                        countdownId = id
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
                    mode = modeOf(result),
                    inMatch = result.inMatch,
                    countdown = spoken ?: _state.value.countdown,
                    countdownId = id
                )
            }
        } catch (e: Exception) {
            // No number, and no guess. The reason is Epic's own when it gave one.
            // Keep the captured session generation, so a late failure after a
            // sign-out cannot enter the new session's copy log.
            StatusLog.withGeneration(logGen) {
                StatusLog.detail("presence check failed: " + (e.message ?: e.javaClass.simpleName))
            }
            synchronized(stateLock) {
                if (!current()) return
                _state.value = _state.value.copy(
                    busy = false,
                    checked = true,
                    playersLeft = null,
                    sentence = null,
                    mode = null,
                    inMatch = false,
                    countdown = null,
                    failure = PresenceWords.failed(e.message ?: e.javaClass.simpleName)
                )
            }
        }
    }

    /**
     * The mode the playlist named, or null when it named none the app knows. The
     * tab then says the mode is not known, never `Unknown mode`.
     */
    private fun modeOf(reading: com.fortnitecloudsync.presence.PresenceReading): String? =
        reading.mode.takeIf { it != com.fortnitecloudsync.presence.MatchMode.UNKNOWN }?.label

    private fun sleep(ms: Long) {
        try {
            Thread.sleep(ms)
        } catch (e: InterruptedException) {
            polling = false
            Thread.currentThread().interrupt()
        }
    }
}
