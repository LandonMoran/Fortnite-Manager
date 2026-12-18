package com.fortnitecloudsync.data.token

import com.fortnitecloud.epic.EPIC_CLIENT_ID
import com.fortnitecloud.epic.EPIC_CLIENT_SECRET
import com.fortnitecloud.epic.EPIC_LAUNCHER_CLIENT_ID
import com.fortnitecloud.epic.EPIC_LAUNCHER_CLIENT_SECRET
import com.fortnitecloudsync.data.EpicTransport
import com.fortnitecloudsync.data.HttpUrlConnectionTransport
import com.fortnitecloudsync.data.SignInWords
import com.fortnitecloudsync.data.StatusLog
import com.fortnitecloudsync.data.field
import com.fortnitecloudsync.eosparties.EosPartyApi
import com.fortnitecloudsync.eosparties.PartyException
import com.fortnitecloudsync.eosparties.PartyTransport
import com.fortnitecloudsync.eosparties.UrlConnectionTransport
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/** Forget this device could not clear one or both saved credentials. */
class ForgetDeviceClearException(
    val tokensCleared: Boolean,
    val keyCleared: Boolean
) : java.io.IOException(
    when {
        !tokensCleared && !keyCleared -> "the saved sign-in and device key could not be cleared"
        !tokensCleared -> "the saved sign-in could not be cleared"
        else -> "the device key could not be cleared"
    }
)

/** What a saved sign-in turned out to be. */
enum class SignInProof {
    /** Nothing is saved: he has never signed in, or he signed out. Never an error. */
    NO_SIGN_IN,

    /** Epic accepted the saved token. The signed-in screens may open. */
    WORKING,

    /** Epic rejected the saved token. It was cleared, so the sign-in screen opens. */
    REJECTED,

    /** Epic could not be asked. The sign-in is kept, but it is not proved. */
    UNREACHABLE
}

/**
 * Keeps the sign-in alive without asking for a browser.
 *
 * The Epic `eg1` access token is renewed one minute before it expires. There are
 * two ways to renew, and the order matters:
 *
 * * the device key first, when this phone holds one. [DeviceKeySession] holds
 *   that half, and its request uses the Android game client;
 * * the saved refresh token next. Epic answers with a new refresh token and the
 *   old one stops working, so the new one is saved every time.
 *
 * The party (EAS) token is a third, smaller thing, minted in the two proven steps
 * and renewed with its own refresh token. [PartyTokens] holds that half. A party
 * failure never marks the Epic sign-in dead, and it never says "sign in again",
 * because a new sign-in would not mend a party token.
 *
 * A party failure is never permanent either. It is forgotten when the Party tab
 * opens, when the app comes back to the front, and after [PARTY_RETRY_AFTER_MS],
 * so a boot-time call with no network yet cannot latch the Party tab shut. One
 * call makes one try; nothing here loops.
 *
 * There are two different states, and they are never mixed up:
 *
 * * no saved sign-in: nothing is saved, so nothing has ended. [lastFailure] stays
 *   null and no sentence is said;
 * * a saved sign-in that failed: one sentence is said, once, and no renewal is
 *   tried again until he signs in. That is the "do not spin" rule.
 *
 * [prove] then makes one cheap call that needs a real token, because a stored
 * token can be dead even when every stored field looks right.
 */
class SessionKeeper(
    private val store: TokenStore,
    /** Null in tests that do not use a device key, so they make no extra call. */
    deviceKeyStore: DeviceKeyStore? = null,
    private val epicTransport: EpicTransport = HttpUrlConnectionTransport(),
    private val partyTransport: PartyTransport = UrlConnectionTransport(),
    private val clientId: String = EPIC_CLIENT_ID,
    private val clientSecret: String = EPIC_CLIENT_SECRET,
    /**
     * The client that signs the party token: the PC game client, `ec684b8c...`.
     * That is the one the `/epic/oauth/v2/token` exchange accepts live. The
     * launcher client is for the locker, the shop and the sprites, not for the
     * party.
     */
    private val partyClientId: String = EPIC_CLIENT_ID,
    private val partyClientSecret: String = EPIC_CLIENT_SECRET,
    private val deploymentId: String = EosPartyApi.FORTNITE_DEPLOYMENT_ID,
    private val now: () -> Long = System::currentTimeMillis,
    private val log: (String) -> Unit = {},
    /** The hard limit on one launch check. Tests make it short; the app uses 15 seconds. */
    private val proveLimitMs: Long = PROVE_LIMIT_MS
) {

    /** The last Epic sign-in failure, as one sentence TalkBack can read. Null when there was none. */
    var lastFailure: String? = null
        private set

    /**
     * The party failure, kept apart from [lastFailure] so a party refusal never
     * reads as a sign-in failure on the other tabs.
     */
    @Volatile
    var partyFailure: String? = null
        private set

    /** The sentence for a sign-in Epic ended, kept after the store is cleared. */
    var endedSentence: String? = null
        private set

    /** One lock, so two callers never spend the same exchange code or refresh token twice. */
    private val partyMintLock = Any()

    /**
     * One lock around the Epic token, so two screens that open together never
     * mint or renew at the same time. The second caller waits, then answers the
     * token the first one got. A party call takes [partyLock] and then this lock,
     * never the other way round, so the two can never deadlock.
     */
    private val renewLock = Any()

    private val device = DeviceKeySession(store, deviceKeyStore, epicTransport, now, log)

    private val party = PartyTokens(
        store = store,
        transport = partyTransport,
        clientId = partyClientId,
        clientSecret = partyClientSecret,
        deploymentId = deploymentId,
        now = now,
        log = log
    )

    /** The Epic sign-in failed. It must never be set by a party failure. */
    private var renewalFailed = false

    /** A sign-out could not confirm the device-key clear, so the next sign-in replaces it. */
    @Volatile
    private var keyClearPending = false

    init {
        // The pending clear survives a restart in the saved token record, and
        // launch finishes it before any sign-in can use an old key.
        keyClearPending = runCatching {
            store.read()?.deviceKeyClearPending == true
        }.getOrDefault(false)
        retryPendingKeyClear()
    }

    /** Clear a key whose sign-out clear failed, at launch, without a new sign-in. */
    private fun retryPendingKeyClear() {
        if (!keyClearPending) return
        if (device.clear()) {
            setKeyClearPending(false)
            log("Device key: the pending key clear finished at launch.")
        } else {
            log("Sign-out could not clear the saved device key.")
        }
    }

    /** The Epic renewal failed, and when. It never asks for a new sign-in. */
    private var failedAtMs = 0L

    /** True when the last renewal attempt used the saved key. */
    private var keyTried = false

    /** The party token failed, and when. It must never close the Epic sign-in. */
    @Volatile private var partyFailed = false
    @Volatile private var partyFailedAtMs = 0L

    /** True when a saved sign-in can be tried without the browser. */
    fun hasSignIn(): Boolean {
        val saved = store.read() ?: return false
        return !saved.epicRefreshToken.isNullOrBlank() && !saved.accountId.isNullOrBlank()
    }

    fun accountId(): String? = store.read()?.accountId

    /** True when a device key is stored for this phone. */
    fun hasDeviceKey(): Boolean = device.hasKey()

    /** The line about the saved key, said once, then forgotten. Null after that. */
    fun takeDeviceKeySentence(): String? = device.takeLine()

    /** Deliver a device-key sentence as soon as it is ready, including a background worker. */
    fun setDeviceKeyListener(listener: ((String) -> Unit)?) {
        device.onLine = listener
        if (listener != null) device.takeLine()?.let(listener)
    }

    /**
     * Keep what a finished sign-in returned.
     *
     * A new sign-in is a new account or a new session, so the party tokens from
     * the old one are thrown away. They were minted for the old sign-in and can
     * be dead; keeping them is what made every party call fail after a sign-in.
     *
     * The one device key for this phone is made here, with the token Epic just sent.
     */
    fun saveSignIn(
        accessToken: String,
        refreshToken: String?,
        accountId: String,
        expiresInSeconds: Long = DEFAULT_ACCESS_SECONDS,
        refreshExpiresInSeconds: Long = 0L
    ): Boolean {
        val written = try {
            synchronized(tokenStoreLock) {
                val saved = store.read() ?: SavedTokens()
                val incomingRefresh = refreshToken?.takeIf { it.isNotBlank() }
                // An old refresh token belongs to the old account. Reuse it only
                // for the same account; a new account with no refresh token is a
                // failed save, never a mix of account B with account A's token.
                val effectiveRefresh = incomingRefresh
                    ?: if (!saved.accountId.isNullOrBlank() && saved.accountId == accountId) {
                        saved.epicRefreshToken
                    } else null
                if (effectiveRefresh.isNullOrBlank()) {
                    log("Sign-in could not be saved: Epic returned no refresh token for this account.")
                    return false
                }
                val nowMs = now()
                store.write(
                    saved.copy(
                        accountId = accountId,
                        epicAccessToken = accessToken,
                        epicRefreshToken = effectiveRefresh,
                        epicExpiresAtMs = nowMs + seconds(expiresInSeconds, DEFAULT_ACCESS_SECONDS),
                        epicRefreshExpiresAtMs = if (refreshExpiresInSeconds > 0) {
                            nowMs + refreshExpiresInSeconds * 1000L
                        } else {
                            saved.epicRefreshExpiresAtMs
                        },
                        easAccessToken = null,
                        easRefreshToken = null,
                        easExpiresAtMs = 0L,
                        androidAccessToken = null,
                        androidRefreshToken = null,
                        androidExpiresAtMs = 0L,
                        androidRefreshExpiresAtMs = 0L,
                        deviceKeyClearPending = keyClearPending
                    )
                )
                val stored = store.read()
                stored?.accountId == accountId && stored.epicAccessToken == accessToken
            }
        } catch (e: Exception) {
            log("Sign-in could not be saved: " + (e.message ?: e::class.java.simpleName))
            false
        }
        if (!written) return false
        party.forget()
        renewalFailed = false
        keyTried = false
        partyFailed = false
        partyFailedAtMs = 0L
        partyFailure = null
        lastFailure = null
        device.clearRefused()
        // A key whose clear could not be confirmed is replaced on this sign-in.
        if (keyClearPending && device.clear()) setKeyClearPending(false)
        // Key creation is slow network work, so it never holds the sign-in exchange.
        if (!device.hasKey(accountId) || keyClearPending) {
            createDeviceKeyInBackground(accessToken, accountId, replaceKey = keyClearPending)
        }
        return true
    }

    /** Remember a pending device-key clear in memory and in the saved record. */
    private fun setKeyClearPending(pending: Boolean) {
        keyClearPending = pending
        synchronized(tokenStoreLock) {
            runCatching {
                val saved = store.read() ?: SavedTokens()
                if (saved.deviceKeyClearPending != pending) {
                    store.write(saved.copy(deviceKeyClearPending = pending))
                }
            }.onFailure { e ->
                log("Device key: the pending clear flag could not be saved: " +
                    (e.message ?: e::class.java.simpleName))
            }
        }
    }

    /**
     * Make the saved key on its own thread. The worker takes the renewal lock,
     * then checks again that the same sign-in is still saved before it writes a
     * key, so a sign-out or Forget this device can never be followed by a late key.
     */
    private fun createDeviceKeyInBackground(
        accessToken: String,
        accountId: String,
        replaceKey: Boolean = false
    ) {
        val logGen = StatusLog.currentGeneration()
        val worker = Thread({
            StatusLog.withGeneration(logGen) {
            synchronized(renewLock) {
                if (!hasSignIn()) return@synchronized
                val saved = store.read() ?: return@synchronized
                if (saved.accountId != accountId) return@synchronized
                if (device.hasKey(accountId) && !replaceKey) return@synchronized
                val expectedRefresh = saved.epicRefreshToken
                val ensured = device.ensure(accessToken, accountId, expectedRefresh, replaceKey)
                // The sign-in may have ended while the key was being made. A key
                // left for an account with no live sign-in is removed again.
                val live = synchronized(tokenStoreLock) { store.read() }
                val sameAccount = live?.accountId == accountId &&
                    !live.epicRefreshToken.isNullOrBlank()
                if (!sameAccount) {
                    device.clearFor(accountId)
                } else if (ensured && device.hasKey(accountId)) {
                    setKeyClearPending(false)
                }
            }
            }
        }, "device-key-create")
        worker.isDaemon = true
        worker.start()
    }

    /**
     * Forget the key and the sign-in. A lost phone must be revocable, so this
     * clears both, and the next launch shows the sign-in screen.
     */
    fun forgetDevice(): String {
        val result = synchronized(tokenStoreLock) { signOutLocked() }
        if (!result.tokensCleared || !result.keyCleared) {
            throw ForgetDeviceClearException(result.tokensCleared, result.keyCleared)
        }
        return DEVICE_KEY_REMOVED
    }

    /** Restore the Epic token silently. Null means there is no working token. */
    fun restore(): String? = epicToken()

    /**
     * Prove the saved sign-in before a signed-in screen is shown.
     *
     * One cheap call asks Epic whether the access token is still valid. A token
     * Epic rejects is cleared, because it can never work again. A call that gets
     * no answer does not clear anything: the sign-in is only unproved.
     */
    fun prove(): SignInProof {
        // The check makes up to three blocking calls (the saved key, the refresh token
        // and the verify), and one blocked call never returns on its own. A coroutine
        // timeout cannot stop a blocked call either, so the check runs on its own
        // thread and this waits at most [proveLimitMs] for it. Past that the check is
        // given up on: the sign-in is only unproved, never ended, and the screen says
        // so in one line instead of holding the button for ever.
        val done = CountDownLatch(1)
        val answer = AtomicReference<SignInProof?>(null)
        val abandoned = AtomicBoolean(false)
        val clearedByWorker = AtomicBoolean(false)
        val logGen = StatusLog.currentGeneration()
        val worker = Thread({
            StatusLog.withGeneration(logGen) {
            try {
                answer.set(proveOnThisThread(abandoned, clearedByWorker))
            } catch (e: Throwable) {
                // A check that fails proves nothing, and must never close the app.
            } finally {
                done.countDown()
            }
            }
        }, "launch-check")
        worker.isDaemon = true
        worker.start()

        val finished = try {
            done.await(proveLimitMs, TimeUnit.MILLISECONDS)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            false
        }
        if (!finished) {
            // A late answer is thrown away, and nothing it says may clear the sign-in.
            // The flag is set under the token lock, so a clear that is already
            // checking the saved sign-in cannot start after this point. If the worker
            // already cleared it while holding the lock, the true answer is REJECTED.
            synchronized(tokenStoreLock) { abandoned.set(true) }
            if (clearedByWorker.get()) {
                log("Launch check: Epic refused the saved sign-in before the limit.")
                return SignInProof.REJECTED
            }
            log("Launch check: Epic did not answer in ${proveLimitMs / 1000} seconds.")
            return SignInProof.UNREACHABLE
        }
        return answer.get() ?: SignInProof.UNREACHABLE
    }

    private enum class ClearOutcome { CLEARED, CHANGED, ABANDONED, FAILED }

    /**
     * Clear the saved sign-in only while it is still the one this check started
     * with. The check, the clear and the abandoned flag share one lock, so a new
     * sign-in or a sign-out that lands during the check is never cleared here.
     */
    private fun clearSavedIfCurrent(
        account: String?,
        refresh: String?,
        abandoned: AtomicBoolean,
        clearedByWorker: AtomicBoolean,
        reason: String? = null
    ): ClearOutcome {
        if (account.isNullOrBlank() || refresh.isNullOrBlank()) return ClearOutcome.CHANGED
        return synchronized(tokenStoreLock) {
            if (abandoned.get()) return@synchronized ClearOutcome.ABANDONED
            val saved = try {
                store.read()
            } catch (e: Exception) {
                null
            }
            if (saved == null || saved.accountId != account || saved.epicRefreshToken != refresh) {
                return@synchronized ClearOutcome.CHANGED
            }
            if (abandoned.get()) return@synchronized ClearOutcome.ABANDONED
            val cleared = try {
                store.write(SavedTokens())
                val check = store.read()
                check == null ||
                    (check.accountId.isNullOrBlank() && check.epicRefreshToken.isNullOrBlank())
            } catch (e: Exception) {
                log("Sign-out could not clear the saved tokens: " +
                    (e.message ?: e::class.java.simpleName))
                false
            }
            if (!cleared) return@synchronized ClearOutcome.FAILED
            finishSignOut()
            // Set under the same lock as the clear, so a timed-out prove sees
            // the true REJECTED answer and the sentence that goes with it.
            if (reason != null) endedSentence = reason
            clearedByWorker.set(true)
            ClearOutcome.CLEARED
        }
    }

    /** True when the store still holds the sign-in this check is about. */
    private fun savedStillMatches(account: String?, refresh: String?): Boolean {
        if (account.isNullOrBlank() || refresh.isNullOrBlank()) return false
        val saved = synchronized(tokenStoreLock) { store.read() } ?: return false
        return saved.accountId == account && saved.epicRefreshToken == refresh
    }

    /** The check itself. [abandoned] is set when [prove] gave up, so no clear happens late. */
    private fun proveOnThisThread(
        abandoned: AtomicBoolean,
        clearedByWorker: AtomicBoolean
    ): SignInProof {
        endedSentence = null
        val start = synchronized(tokenStoreLock) { store.read() }
        if (start == null || start.epicRefreshToken.isNullOrBlank() || start.accountId.isNullOrBlank()) {
            lastFailure = null
            return SignInProof.NO_SIGN_IN
        }
        val token = epicToken() ?: return when (lastFailure) {
            SIGN_IN_AGAIN, SIGN_IN_DEVICE_DEAD -> {
                val reason = lastFailure
                if (abandoned.get()) return SignInProof.UNREACHABLE
                // The check and the clear happen under one lock, so a new sign-in
                // or a sign-out during the check is never cleared here.
                when (
                    clearSavedIfCurrent(
                        start.accountId,
                        start.epicRefreshToken,
                        abandoned,
                        clearedByWorker,
                        reason
                    )
                ) {
                    ClearOutcome.CLEARED -> SignInProof.REJECTED
                    ClearOutcome.CHANGED, ClearOutcome.ABANDONED, ClearOutcome.FAILED ->
                        SignInProof.UNREACHABLE
                }
            }
            else -> SignInProof.UNREACHABLE
        }

        // The saved sign-in this check is proving. A new sign-in that landed during
        // the renewal above stores a different access token and is left alone.
        val checked = synchronized(tokenStoreLock) { store.read() }
        if (checked == null || checked.accountId != start.accountId ||
            checked.epicAccessToken != token
        ) {
            return SignInProof.UNREACHABLE
        }
        val checkedRefresh = checked.epicRefreshToken
        if (checkedRefresh.isNullOrBlank()) return SignInProof.UNREACHABLE

        val status = try {
            epicTransport.send(SessionRequests.verify(token)).status
        } catch (e: Exception) {
            // The proof says unreachable; the reason is kept for the copy log.
            StatusLog.detail("sign-in proof failed: " + (e.message ?: e.javaClass.simpleName))
            return SignInProof.UNREACHABLE
        }
        return when (status) {
            200 -> {
                // A new sign-in during verify owns the screen now. Do not make a key
                // or report the old sign-in as working.
                if (!savedStillMatches(checked.accountId, checkedRefresh)) {
                    return SignInProof.UNREACHABLE
                }
                // First run with a saved session: make the key in the background
                // with the token that just proved good. Key creation is slow network
                // work, so the proof must not wait on it. It is silent, and a failure
                // never ends the sign-in.
                val account = checked.accountId
                if (!account.isNullOrBlank()) {
                    createDeviceKeyInBackground(token, account)
                }
                SignInProof.WORKING
            }
            400, 401, 403 -> {
                // Epic refused the token the check was given. Before anything is
                // thrown away, the saved key gets one turn: a refused check can
                // mean only that the token was stale, and the key can mint another.
                log("Launch check: Epic refused the saved token with HTTP $status.")
                if (!savedStillMatches(checked.accountId, checkedRefresh)) {
                    log("Launch check: the saved sign-in changed during the check. It is kept.")
                    return SignInProof.UNREACHABLE
                }
                when (renewWithSavedKey(checked.accountId, checkedRefresh)) {
                    KeyRenewal.RENEWED -> {
                        log("Launch check: the saved key answered with a new token.")
                        SignInProof.WORKING
                    }
                    KeyRenewal.CHANGED -> {
                        log("Launch check: the saved sign-in changed during the check. It is kept.")
                        SignInProof.UNREACHABLE
                    }
                    KeyRenewal.REFUSED -> {
                        if (abandoned.get()) return SignInProof.UNREACHABLE
                        // Keep the specific reason before the clear, so the sign-in
                        // screen says whether the key was refused or the sign-in expired.
                        val reason = if (keyTried && device.refused) {
                            SIGN_IN_DEVICE_DEAD
                        } else {
                            SIGN_IN_AGAIN
                        }
                        when (
                            clearSavedIfCurrent(
                                checked.accountId,
                                checkedRefresh,
                                abandoned,
                                clearedByWorker,
                                reason
                            )
                        ) {
                            ClearOutcome.CLEARED -> {
                                log("Launch check: Epic refused the saved key. The sign-in is cleared.")
                                SignInProof.REJECTED
                            }
                            ClearOutcome.CHANGED -> {
                                log("Launch check: the saved sign-in changed during the check. It is kept.")
                                SignInProof.UNREACHABLE
                            }
                            ClearOutcome.ABANDONED -> SignInProof.UNREACHABLE
                            ClearOutcome.FAILED -> {
                                log("Launch check: the sign-in could not be cleared.")
                                SignInProof.UNREACHABLE
                            }
                        }
                    }
                    KeyRenewal.UNREACHABLE -> {
                        log("Launch check: the saved key did not answer. The sign-in is kept.")
                        SignInProof.UNREACHABLE
                    }
                }
            }
            else -> SignInProof.UNREACHABLE
        }
    }

    /**
     * The Epic access token, renewed when it is about to expire. Null means there
     * is no working token; [lastFailure] holds the sentence, or null when nothing
     * is saved at all.
     */
    fun epicToken(): String? = synchronized(renewLock) { epicTokenLocked() }

    /**
     * One renewal with the saved key, inside the one token lock, for [prove].
     *
     * True when Epic sent a new token. False when this phone holds no key, or the
     * key did not answer; the caller then clears the sign-in, because Epic has
     * refused it twice.
     */
    private fun renewWithSavedKey(
        expectedAccount: String? = null,
        expectedRefresh: String? = null
    ): KeyRenewal = synchronized(renewLock) {
        val saved = store.read()
        val account = saved?.accountId
        keyTried = false
        if (account == null ||
            (expectedAccount != null && account != expectedAccount) ||
            (expectedRefresh != null && saved?.epicRefreshToken != expectedRefresh)
        ) {
            log("Launch check: the saved sign-in changed, so no key was tried.")
            return@synchronized KeyRenewal.CHANGED
        }
        if (!device.hasKey(account)) {
            log("Launch check: this phone holds no saved key, so no key was tried.")
            return@synchronized KeyRenewal.REFUSED
        }
        keyTried = true
        val renewed = device.renew(account)
        if (renewed == null) {
            if (expectedRefresh != null && !savedStillMatches(account, expectedRefresh)) {
                log("Launch check: the saved sign-in changed, so no key was tried.")
                return@synchronized KeyRenewal.CHANGED
            }
            if (device.refused) {
                log("Launch check: the saved key was tried and Epic refused it.")
                return@synchronized KeyRenewal.REFUSED
            }
            log("Launch check: the saved key was tried and did not answer.")
            return@synchronized KeyRenewal.UNREACHABLE
        }
        if (expectedRefresh != null && !savedStillMatches(account, expectedRefresh)) {
            log("Launch check: the saved sign-in changed during the key renewal.")
            return@synchronized KeyRenewal.CHANGED
        }
        renewalFailed = false
        lastFailure = null
        KeyRenewal.RENEWED
    }

    /** How one saved-key renewal at launch ended. */
    private enum class KeyRenewal { RENEWED, REFUSED, UNREACHABLE, CHANGED }

    private fun epicTokenLocked(): String? {
        val saved = store.read()
        if (saved == null) return noSignIn()
        if (saved.epicRefreshToken.isNullOrBlank() || saved.accountId.isNullOrBlank()) {
            return noSignIn()
        }
        val nowMs = now()

        // A good saved token is answered at once, even right after a failed
        // renewal. That failure was about the next token, never about this one,
        // so the latch must not hide a token that still works.
        val current = saved.epicAccessToken
        if (!current.isNullOrBlank() && nowMs < saved.epicExpiresAtMs - EXPIRY_MARGIN_MS) {
            return current
        }

        // The "do not spin" rule, for the renewal only: one failure stands for a
        // short wait. The wait is counted forward only, so a clock that moves back
        // cannot keep it open, and every later call tries again.
        keyTried = false
        if (renewalFailed && nowMs - failedAtMs in 0 until RENEW_RETRY_AFTER_MS) return null
        renewalFailed = false

        // The saved key is tried before the saved refresh token.
        var triedKey = false
        if (device.hasKey(saved.accountId)) {
            triedKey = true
            keyTried = true
            val renewed = device.renew(saved.accountId)
            if (renewed != null) {
                lastFailure = null
                return renewed
            }
        }

        // No saved refresh token means there is nothing else to renew.
        val refresh = saved.epicRefreshToken?.takeIf { it.isNotBlank() }
            ?: return if (triedKey) fail(dead = device.refused) else null
        if (saved.epicRefreshExpiresAtMs in 1 until nowMs) {
            // Our own date is not Epic's answer. A wrong clock, or a long gap, must
            // not end the sign-in or wipe a key that still works, so the refresh
            // token is sent anyway and Epic decides.
            log("Epic token: the saved refresh token's date has passed. It is sent anyway.")
        }

        val response = try {
            epicTransport.send(SessionRequests.refresh(refresh, clientId, clientSecret))
        } catch (e: Exception) {
            return fail(dead = false)
        }
        if (response.status != 200) {
            // Epic says the refresh token is not valid. Only Epic says that.
            return fail(dead = response.status in DEAD_STATUSES)
        }

        val newAccess = field(response.body, "access_token")
            ?.takeIf { it.isNotBlank() } ?: return fail(dead = false)
        // Single use: keep the new refresh token, every time. A blank reply
        // token never replaces the saved refresh token.
        val newRefresh = field(response.body, "refresh_token")
            ?.takeIf { it.isNotBlank() } ?: refresh
        val accessSeconds = numberField(response.body, "expires_in")
            ?: DEFAULT_ACCESS_SECONDS
        val refreshSeconds = numberField(response.body, "refresh_expires")
            ?.takeIf { it > 0 }
            ?: numberField(response.body, "refresh_expires_in")?.takeIf { it > 0 }

        renewalFailed = false
        // A store that cannot write must never close the app. The token in hand is
        // still good for this launch, and the next start renews again.
        var changedDuringRenewal = false
        runCatching {
            synchronized(tokenStoreLock) {
                val latest = store.read()
                if (latest == null || latest.accountId != saved.accountId ||
                    latest.epicRefreshToken != refresh
                ) {
                    changedDuringRenewal = true
                    return@synchronized
                }
                store.write(
                    latest.copy(
                        epicAccessToken = newAccess,
                        epicRefreshToken = newRefresh,
                        epicExpiresAtMs = nowMs + accessSeconds * 1000L,
                        epicRefreshExpiresAtMs = refreshSeconds?.let { nowMs + it * 1000L }
                            ?: saved.epicRefreshExpiresAtMs
                    )
                )
            }
        }.onFailure {
            log("Epic token: the renewed token could not be saved. This launch still uses it.")
        }
        if (changedDuringRenewal) {
            log("Epic token: the saved sign-in changed during renewal, so the renewal was dropped.")
            return null
        }
        lastFailure = null
        // Epic accepted the saved refresh token, so an old key refusal is stale.
        device.clearRefused()
        // A sign-in from before the device key existed gets its key here, so the
        // next renewal needs no browser and no code. The key is made in the
        // background, so a slow create never holds up this renewal.
        if (!device.hasKey(saved.accountId)) {
            createDeviceKeyInBackground(newAccess, saved.accountId)
        }
        return newAccess
    }

    /**
     * The party (EAS) token, for the Party tab, the chat and the friends lists.
     *
     * The whole call takes one lock, so two callers never spend the same exchange
     * code or refresh token twice: the second caller waits, then reuses the token
     * the first one minted. A saved token that Epic refuses is replaced, once,
     * before anything bad is said.
     */
    fun partyToken(): String? = synchronized(partyMintLock) { partyTokenLocked() }

    /**
     * The Party tab opened, or the app came back to the front: one fresh try is
     * allowed. This clears the wait only; the next [partyToken] makes the try.
     *
     * This runs on the main thread, so it takes no lock and never waits on a mint.
     */
    fun retryParty() {
        partyFailed = false
        partyFailure = null
    }

    /**
     * The party service refused the token itself. Throw the saved party tokens
     * away once, mint a fresh one through the proven chain, and answer it. The
     * caller retries its call one time; nothing here loops.
     */
    /**
     * Renew the saved sign-in now, even before its saved date has passed. A service
     * refused the token, so the cached token is not returned without a renewal.
     */
    fun renewNow(): Boolean = freshEpicToken() != null

    /**
     * A fresh Epic `eg1` token now, for a service that refused the saved one.
     * The device key renews it first, so no browser and no code are needed.
     */
    fun freshEpicToken(): String? = synchronized(partyMintLock) {
        runCatching {
            synchronized(tokenStoreLock) {
                val saved = store.read() ?: return null
                store.write(saved.copy(epicExpiresAtMs = 0L))
            }
        }.onFailure {
            log("Epic token: the forced renewal could not be marked. Renewal is tried anyway.")
        }
        epicToken()
    }

    fun renewPartyToken(): String? = synchronized(partyMintLock) {
        party.discard()
        log("Party token: the party service refused the party token. Minting a fresh one.")
        partyFailed = false
        partyTokenLocked()
    }

    private fun partyTokenLocked(): String? {
        // The "do not spin" rule, for the party part only: a failure stands for a
        // short wait, then one later call tries again instead of latching.
        if (partyFailed) {
            if (now() - partyFailedAtMs < PARTY_RETRY_AFTER_MS) return null
            partyFailed = false
        }
        // The Epic sign-in keeps its own flag and its own sentence.
        val epic = epicToken() ?: return null
        return try {
            val granted = party.mint(epic)
            lastFailure = null
            partyFailure = null
            granted
        } catch (e: PartyException) {
            // One line, with the step, the status and Epic's own code.
            log("Party token: " + e.logLine)
            latchPartyFailure()
            null
        } catch (e: Exception) {
            log("Party token: " + (e.message ?: e::class.java.simpleName))
            latchPartyFailure()
            null
        }
    }

    /** Say the party part once, and keep the Epic sign-in sentence out of it. */
    private fun latchPartyFailure() {
        partyFailed = true
        partyFailedAtMs = now()
        // The Epic token in hand is good; only the party link failed. If there is
        // no Epic token at all, the sign-in sentence is the one that fits.
        partyFailure = when {
            lastFailure != null -> PARTY_REFUSED
            else -> PARTY_NOT_THE_SIGN_IN
        }
    }

    /**
     * Forget everything, the device key too. The next sign-in writes a fresh key.
     *
     * Returns true only when the token store confirmed the clear, so the UI never
     * says "Signed out" while the old tokens are still on disk.
     */
    fun signOut(): Boolean = synchronized(tokenStoreLock) { signOutLocked().tokensCleared }

    private data class SignOutResult(val tokensCleared: Boolean, val keyCleared: Boolean)

    private fun signOutLocked(): SignOutResult {
        // Clear the persisted tokens first, without waiting on a network mint or
        // renewal. A sign-out must be on disk before the UI says it finished, even
        // when a renewal is stuck on the network. A late renewal cannot write the
        // old tokens back: every renewal checks the saved account and refresh token
        // before it writes, and the cleared store holds neither.
        val cleared = try {
            store.write(SavedTokens())
            val check = store.read()
            check == null ||
                (check.accountId.isNullOrBlank() && check.epicRefreshToken.isNullOrBlank())
        } catch (e: Exception) {
            // A store that cannot write must not skip the rest of the sign-out:
            // the key, the party token and the in-memory state still go.
            log("Sign-out could not clear the saved tokens: " +
                (e.message ?: e::class.java.simpleName))
            false
        }
        val keyCleared = finishSignOut()
        return SignOutResult(cleared, keyCleared)
    }

    /**
     * Drop the device key and every in-memory token after the saved tokens are
     * cleared. Returns true only when the key store confirmed the clear.
     */
    private fun finishSignOut(): Boolean {
        val keyCleared = device.clear()
        if (!keyCleared) {
            setKeyClearPending(true)
            log("Sign-out could not clear the saved device key.")
        } else {
            setKeyClearPending(false)
        }
        device.reset()
        party.forget()
        renewalFailed = false
        keyTried = false
        partyFailed = false
        partyFailedAtMs = 0L
        partyFailure = null
        lastFailure = null
        return keyCleared
    }

    /** Nothing is saved, so nothing has ended. Say nothing. */
    private fun noSignIn(): String? {
        lastFailure = null
        return null
    }

    /**
     * A saved sign-in failed. [dead] means Epic rejected it, not the connection.
     *
     * The key is wiped only when Epic refused that key itself. A refresh token
     * that ran out, or a call that got no answer, proves nothing about the key,
     * so the key is kept and the next launch tries it before anything is thrown
     * away. Such an answer also never asks for a new sign-in: it says it will try
     * again, because a timeout is not a refusal.
     */
    private fun fail(dead: Boolean): String? {
        // A stale key refusal is not a dead sign-in, and a refresh failure on
        // an attempt that did not try the key does not blame the key either.
        val keyRefused = dead && keyTried && device.refused
        val keyMayWork = keyTried && !keyRefused && device.hasKey()
        if (keyRefused) device.clear()
        // Only a dead sign-in stops renewing. A timeout, a 500 or our own date that
        // has passed proves nothing, so the next call tries again instead of
        // waiting out the rest of the run.
        renewalFailed = dead
        failedAtMs = now()
        lastFailure = when {
            keyRefused -> SIGN_IN_DEVICE_DEAD
            !dead -> SIGN_IN_UNPROVED
            keyMayWork -> SIGN_IN_UNPROVED
            else -> SIGN_IN_AGAIN
        }
        return null
    }

    private fun seconds(value: Long, fallback: Long): Long =
        if (value > 0) value * 1000L else fallback * 1000L

    /** The number after one quoted key, e.g. `"expires_in":7200`. */
    private fun numberField(body: String, name: String): Long? =
        Regex(quoted(name) + ":\\s*([0-9]+)")
            .find(body)?.groupValues?.get(1)?.toLongOrNull()

    private fun quoted(name: String): String = "\"" + Regex.escape(name) + "\""

    companion object {
        const val ACCOUNT_HOST = "https://account-public-service-prod03.ol.epicgames.com"
        const val TOKEN_PATH = "/account/api/oauth/token"
        const val VERIFY_PATH = "/account/api/oauth/verify"
        const val EXPIRY_MARGIN_MS = 60_000L
        const val DEFAULT_ACCESS_SECONDS = 7_200L

        /** The longest one launch check may take. Epic normally answers in under a second. */
        const val PROVE_LIMIT_MS = 15_000L

        /** Epic answered that the saved sign-in is not valid any more. */
        const val SIGN_IN_AGAIN = "Your saved Epic sign-in is no longer valid. Sign in again."

        /** Epic could not be asked, so the saved sign-in is only unproved. */
        const val SIGN_IN_UNPROVED =
            "Epic could not confirm your saved sign-in. It will try again."

        /** The party token failed. The Epic sign-in is still good, and saying so matters. */
        const val PARTY_REFUSED = PartyException.PARTY_UNAVAILABLE

        /**
         * Said when the Epic token is fine and only the party link failed. It names
         * the real cause, so a party fault is never heard as a failed sign-in.
         */
        const val PARTY_NOT_THE_SIGN_IN =
            "Your Epic sign-in is fine. The party link was refused, so the party was not read."

        /** A party failure is forgotten after this long, so a later call tries again. */
        const val PARTY_RETRY_AFTER_MS = 10_000L

        /** A failed renewal is tried again after this long. It never asks for a new login. */
        const val RENEW_RETRY_AFTER_MS = 5_000L

        /** Said once, the first time the saved key is used. */
        const val DEVICE_KEY_LINE = "Signed in with your saved key."

        /** Said once when the phone could not make or keep its saved key. */
        const val DEVICE_KEY_FAILED =
            "The saved key could not be made for this phone. Your sign-in still works."

        /** The key itself was refused, so he signs in again. Spoken after `Sign-in.`. */
        const val SIGN_IN_DEVICE_DEAD = SignInWords.KEY_REFUSED

        /** Said after `Forget this device`. */
        const val DEVICE_KEY_REMOVED = "Device key removed. You will need to sign in again."

        /** The statuses Epic uses for a token that is not valid. */
        private val DEAD_STATUSES = setOf(400, 401, 403)
    }
}
