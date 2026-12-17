package com.fortnitecloudsync.data.token

import com.fortnitecloud.epic.EPIC_CLIENT_ID
import com.fortnitecloud.epic.EPIC_CLIENT_SECRET
import com.fortnitecloudsync.data.EpicTransport
import com.fortnitecloudsync.data.StatusLog
import com.fortnitecloudsync.data.field

/**
 * The device-key half of the sign-in: make the one key, use it, and never ask him again.
 *
 * The key is made right after the first sign-in, with the login token Epic just
 * sent. From then on it mints a new login token with the Android game client, so
 * no browser and no new code are ever needed.
 *
 * One renewal is four calls, in the proved order:
 *
 * 1. the key's `device_auth` grant on the Android client, unless a fresh Android
 *    bearer or its refresh token is already saved (2026-12-12: 200, 7200 s);
 * 2. `GET /oauth/exchange` with that bearer, which answers one code;
 * 3. `POST /oauth/token` `grant_type=exchange_code&exchange_code=<code>&token_type=eg1`
 *    with the PC client, which answers the `eg1` JWT every screen wants;
 * 4. that `eg1` token is what is saved and returned.
 *
 * The secret is never logged and never spoken. A key from another account is
 * replaced, so this phone holds one key at most.
 */
internal class DeviceKeySession(
    private val tokens: TokenStore,
    private val keys: DeviceKeyStore?,
    private val transport: EpicTransport,
    private val now: () -> Long,
    private val log: (String) -> Unit,
    private val clientId: String = EPIC_CLIENT_ID,
    private val clientSecret: String = EPIC_CLIENT_SECRET
) {

    /** Epic refused the saved key in this process. That means a new sign-in is needed. */
    var refused = false
        private set

    /** Forget an old key refusal after another renewal path succeeds. */
    fun clearRefused() {
        refused = false
    }

    /** The one line about the saved key, held until it is said. */
    private var line: String? = null

    /** When set, a key line is delivered at once, even from a background worker. */
    var onLine: ((String) -> Unit)? = null

    private fun setLine(value: String) {
        val sink = onLine
        if (sink != null) sink(value) else line = value
    }

    /** True once the line has been said in this process. */
    private var said = false

    /** True when a key is stored, for this account when one is named. */
    fun hasKey(accountId: String? = null): Boolean {
        val key = keys?.read() ?: return false
        return accountId == null || key.accountId == accountId
    }

    /** The line about the key, said once, then forgotten. Null after that. */
    fun takeLine(): String? {
        val value = line
        line = null
        return value
    }

    /**
     * Make the one key for this phone, right after a sign-in.
     *
     * A stored key is never replaced while it belongs to the same account. A key
     * from another account is cleared first, so there is still only one. A failed
     * create is not a failed sign-in: the saved refresh token still works, and the
     * next renewal tries again.
     */
    fun ensure(
        accessToken: String,
        accountId: String,
        expectedRefresh: String? = null,
        replaceKey: Boolean = false
    ): Boolean {
        val store = keys ?: return false
        // Check the sign-in under the token lock before touching the stored key,
        // so a late worker from an old sign-in cannot clear the new sign-in's key.
        synchronized(tokenStoreLock) {
            if (!signInMatches(accountId, expectedRefresh)) {
                log("Device key: the sign-in changed, so key creation stopped.")
                return false
            }
            val existing = store.read()
            if (existing != null && existing.accountId == accountId && !replaceKey) return true
            if (existing != null && store.clear()) refused = false
        }
        // One retry only. A failure is said in one plain sentence after the second
        // try, so a sign-in never ends because the key could not be made. A sign-in
        // that changed is not a failure: stop at once and say nothing.
        val first = createOnce(store, accountId, accessToken, expectedRefresh)
        if (first == CreateOutcome.SAVED) return true
        if (first == CreateOutcome.CHANGED || !signInMatches(accountId, expectedRefresh)) {
            log("Device key: the sign-in changed, so key creation stopped.")
            return false
        }
        val second = createOnce(store, accountId, accessToken, expectedRefresh)
        if (second == CreateOutcome.SAVED) return true
        if (second == CreateOutcome.CHANGED || !signInMatches(accountId, expectedRefresh)) {
            log("Device key: the sign-in changed, so key creation stopped.")
            return false
        }
        setLine(SessionKeeper.DEVICE_KEY_FAILED)
        log("Device key: " + SessionKeeper.DEVICE_KEY_FAILED)
        return false
    }

    /** True only while the same saved sign-in that asked for the key is still current. */
    private fun signInMatches(accountId: String, expectedRefresh: String?): Boolean =
        synchronized(tokenStoreLock) {
            val latest = tokens.read()
            val refresh = latest?.epicRefreshToken?.takeIf { it.isNotBlank() }
            latest != null && latest.accountId == accountId && refresh != null &&
                (expectedRefresh == null || refresh == expectedRefresh)
        }

    private enum class CreateOutcome { SAVED, FAILED, CHANGED }

    /**
     * An Android client bearer for the create call.
     *
     * The sign-in token is the PC game client's, and that client may not create
     * a device key (live 2026-12-15: 403 `missing_permission`). Epic gives the
     * Android client that permission, so the sign-in token is traded once for an
     * Android bearer: one code, then the exchange. Null means no bearer was made.
     */
    private fun androidBearer(accessToken: String): String? {
        if (!accessToken.startsWith(LaunchToken.EG1_PREFIX)) return accessToken
        val codeResponse = try {
            transport.send(DeviceAuthRequests.androidCode(accessToken))
        } catch (e: Exception) {
            log("Device key: no answer for the exchange code. The saved refresh token still works.")
            return null
        }
        if (codeResponse.status != 200) {
            StatusLog.detail("device key exchange: HTTP ${codeResponse.status}")
            log("Device key: the exchange answered HTTP ${codeResponse.status}. The saved refresh token still works.")
            return null
        }
        val code = field(codeResponse.body, "code")
        if (code.isNullOrBlank()) {
            log("Device key: Epic sent no exchange code. The saved refresh token still works.")
            return null
        }
        val minted = try {
            transport.send(DeviceAuthRequests.androidMint(code))
        } catch (e: Exception) {
            log("Device key: no answer for the Android token. The saved refresh token still works.")
            return null
        }
        if (minted.status != 200) {
            StatusLog.detail("device key android token: HTTP ${minted.status}")
            log("Device key: the Android token answered HTTP ${minted.status}. The saved refresh token still works.")
            return null
        }
        val bearer = field(minted.body, "access_token")?.takeIf { it.isNotBlank() }
        if (bearer == null) {
            log("Device key: Epic sent no Android token. The saved refresh token still works.")
        }
        return bearer
    }

    /** One create attempt. Never throws. */
    private fun createOnce(
        store: DeviceKeyStore,
        accountId: String,
        accessToken: String,
        expectedRefresh: String?
    ): CreateOutcome {
        if (!signInMatches(accountId, expectedRefresh)) return CreateOutcome.CHANGED
        val bearer = androidBearer(accessToken)
        if (!signInMatches(accountId, expectedRefresh)) return CreateOutcome.CHANGED
        if (bearer == null) return CreateOutcome.FAILED
        val response = try {
            transport.send(DeviceAuthRequests.create(accountId, bearer))
        } catch (e: Exception) {
            log("Device key: no answer from Epic. The saved refresh token still works.")
            return if (signInMatches(accountId, expectedRefresh)) {
                CreateOutcome.FAILED
            } else {
                CreateOutcome.CHANGED
            }
        }
        if (response.status != 200) {
            // The code Epic gave is kept for the copy log, so a refusal can be read.
            val code = field(response.body, "errorCode") ?: field(response.body, "error") ?: ""
            StatusLog.detail("device key create: HTTP ${response.status} $code")
            log("Device key: Epic answered HTTP ${response.status}. The saved refresh token still works.")
            return if (signInMatches(accountId, expectedRefresh)) {
                CreateOutcome.FAILED
            } else {
                CreateOutcome.CHANGED
            }
        }
        val deviceId = field(response.body, "deviceId")
        val secret = field(response.body, "secret")
        val returnedAccount = field(response.body, "accountId")
        if (returnedAccount != null && returnedAccount != accountId) {
            // A key made for another account must never be saved for this one.
            log("Device key: Epic returned a key for another account. The saved refresh token still works.")
            return if (signInMatches(accountId, expectedRefresh)) {
                CreateOutcome.FAILED
            } else {
                CreateOutcome.CHANGED
            }
        }
        val account = accountId
        if (deviceId.isNullOrBlank() || secret.isNullOrBlank()) {
            log("Device key: Epic returned no key. The saved refresh token still works.")
            return if (signInMatches(accountId, expectedRefresh)) {
                CreateOutcome.FAILED
            } else {
                CreateOutcome.CHANGED
            }
        }
        // The sign-in that asked for this key may have signed out or changed while
        // the network calls ran. Check and write under the token lock, so a sign-out
        // cannot clear the key between the check and the write.
        val stored = synchronized(tokenStoreLock) {
            val latest = tokens.read()
            val refresh = latest?.epicRefreshToken?.takeIf { it.isNotBlank() }
            if (latest == null || latest.accountId != accountId || refresh == null ||
                (expectedRefresh != null && refresh != expectedRefresh)
            ) {
                CreateOutcome.CHANGED
            } else {
                store.write(DeviceKey(deviceId, account, secret))
                if ((store as? EncryptedDeviceKeyStore)?.lastWriteFailed == true) {
                    CreateOutcome.FAILED
                } else {
                    CreateOutcome.SAVED
                }
            }
        }
        when (stored) {
            CreateOutcome.CHANGED ->
                log("Device key: the sign-in changed, so the key was not kept.")
            CreateOutcome.FAILED ->
                // Epic made the key but the phone could not keep it. Saying saved
                // would be a lie, and the next start makes the key again.
                log("Device key: the phone could not keep the key. The saved refresh token still works.")
            CreateOutcome.SAVED ->
                // The values themselves are never written to a log line.
                log("Device key: saved for this phone.")
        }
        return stored
    }

    /**
     * Renew with the saved key and keep what Epic sends.
     *
     * Returns the `eg1` token, or null when the renewal did not finish. A 401 or
     * 403 from the key means he changed his password or revoked the key, so
     * [refused] is set and the sign-in is cleared by the caller.
     */
    fun renew(accountId: String): String? {
        val key = keys?.read()?.takeIf { it.accountId == accountId } ?: return null
        val nowMs = now()
        val latest = tokens.read() ?: SavedTokens()

        // 1. A bearer we already hold, or a fresh one from its own refresh token.
        var bearer = latest.androidAccessToken?.takeIf {
            it.isNotBlank() && nowMs < latest.androidExpiresAtMs - EXPIRY_MARGIN_MS
        }
        var refreshToken = latest.androidRefreshToken
        var bearerExpiresAtMs = latest.androidExpiresAtMs
        var refreshExpiresAtMs = latest.androidRefreshExpiresAtMs
        if (bearer == null) {
            val savedRefresh = refreshToken?.takeIf {
                it.isNotBlank() && nowMs < refreshExpiresAtMs - EXPIRY_MARGIN_MS
            }
            if (savedRefresh != null) {
                val answered = try {
                    transport.send(DeviceAuthRequests.refreshAndroid(savedRefresh))
                } catch (e: Exception) {
                    refused = false
                    log("Device key: no answer for the Android token. The key is used.")
                    null
                }
                if (answered?.status == 200) {
                    bearer = field(answered.body, "access_token")?.takeIf { it.isNotBlank() }
                    refreshToken = field(answered.body, "refresh_token") ?: refreshToken
                    bearerExpiresAtMs = now() + secondsOr(answered.body, "expires_in") * 1000L
                    refreshExpiresAtMs = refreshSeconds(answered.body).let {
                        if (it > 0) now() + it * 1000L else refreshExpiresAtMs
                    }
                } else if (answered != null) {
                    // The saved Android token is dead; the key below is the sure way.
                    log("Device key: the saved Android token answered HTTP ${answered.status}. The key is used.")
                }
            }
        }

        // 2. The key itself. It does not expire, so it is always the last way in.
        if (bearer == null) {
            val minted = mintFromKey(key) ?: return null
            bearer = minted.bearer
            refreshToken = minted.refresh ?: refreshToken
            bearerExpiresAtMs = minted.expiresAtMs
            refreshExpiresAtMs = minted.refreshExpiresAtMs ?: refreshExpiresAtMs
        }

        // 3. One code, then one trade. A code works once, so a spent code gets a
        // new mint: the same code is never sent twice.
        val firstBearer = bearer ?: return null
        var traded = trade(firstBearer)
        if (traded == null) {
            refused = false
            log("Device key: the eg1 step did not finish. Minting a new Android token and trying once more.")
            val minted = mintFromKey(key) ?: return null
            val secondBearer = minted.bearer
            bearer = secondBearer
            refreshToken = minted.refresh ?: refreshToken
            bearerExpiresAtMs = minted.expiresAtMs
            refreshExpiresAtMs = minted.refreshExpiresAtMs ?: refreshExpiresAtMs
            traded = trade(secondBearer)
        }
        if (traded == null) {
            refused = false
            log("Device key: Epic gave no eg1 token after a second mint. The saved refresh token is tried next.")
            return null
        }

        // A store that cannot write must never close the app. The token in hand is
        // still good for this launch, and the next start renews again.
        // The read-modify-write takes the shared lock and re-reads the store, so a
        // new sign-in or sign-out during the renewal is never overwritten.
        var signInChanged = false
        runCatching {
            synchronized(tokenStoreLock) {
                val current = tokens.read() ?: SavedTokens()
                if (current.accountId != key.accountId ||
                    current.epicRefreshToken != latest.epicRefreshToken
                ) {
                    log("Device key: the saved sign-in changed during renewal, so it was not saved.")
                    signInChanged = true
                    return@synchronized
                }
                tokens.write(
                    current.copy(
                        accountId = key.accountId,
                        epicAccessToken = traded.token,
                        epicRefreshToken = current.epicRefreshToken,
                        epicExpiresAtMs = now() + traded.seconds * 1000L,
                        androidAccessToken = bearer,
                        androidRefreshToken = refreshToken,
                        androidExpiresAtMs = bearerExpiresAtMs,
                        androidRefreshExpiresAtMs = refreshExpiresAtMs
                    )
                )
            }
        }.onFailure {
            log("Device key: the renewed token could not be saved. This launch still uses it.")
        }
        if (signInChanged) return null
        refused = false
        // Said once, the first time the key is used. A normal launch says nothing.
        if (line == null && !said) {
            said = true
            setLine(SessionKeeper.DEVICE_KEY_LINE)
        }
        log("Device key: Epic sent a new eg1 token.")
        return traded.token
    }

    /** One Android bearer from the saved device key. Null means it did not arrive. */
    private fun mintFromKey(key: DeviceKey): Minted? {
        val nowMs = now()
        val response = try {
            transport.send(DeviceAuthRequests.renew(key.deviceId, key.accountId, key.secret))
        } catch (e: Exception) {
            refused = false
            log("Device key: no answer from Epic. The saved refresh token is tried next.")
            return null
        }
        if (response.status == 401 || response.status == 403) {
            // He changed his password, or revoked the key. Only a new sign-in helps.
            refused = true
            // A refused key is dead. Keeping it would make the app say it will not
            // ask again while every renewal spends a call on a dead key. Clearing
            // it makes that sentence true, and the next good renewal makes a fresh
            // key through [ensure].
            keys?.clear()
            log("Device key: Epic refused the key with HTTP ${response.status}. It is cleared.")
            return null
        }
        if (response.status != 200) {
            refused = false
            log("Device key: Epic answered HTTP ${response.status}. The saved refresh token is tried next.")
            return null
        }
        val bearer = field(response.body, "access_token")?.takeIf { it.isNotBlank() }
        if (bearer == null) {
            refused = false
            log("Device key: Epic returned no token. The saved refresh token is tried next.")
            return null
        }
        return Minted(
            bearer = bearer,
            refresh = field(response.body, "refresh_token"),
            expiresAtMs = nowMs + secondsOr(response.body, "expires_in") * 1000L,
            refreshExpiresAtMs = refreshSeconds(response.body).let {
                if (it > 0) nowMs + it * 1000L else null
            }
        )
    }

    /** The `eg1` token for one bearer: the exchange, then the code trade. */
    private fun trade(bearer: String): Traded? {
        // A browser sign-in already gives the token every screen wants.
        if (bearer.startsWith(LaunchToken.EG1_PREFIX)) {
            return Traded(bearer, DEFAULT_ACCESS_SECONDS)
        }
        val codeResponse = try {
            transport.send(LaunchTokenRequests.exchange(bearer))
        } catch (e: Exception) {
            log("Device key: no answer for the eg1 code.")
            return null
        }
        if (codeResponse.status != 200) {
            log("Device key: the eg1 code answered HTTP ${codeResponse.status}.")
            return null
        }
        val code = field(codeResponse.body, "code")
        if (code.isNullOrBlank()) {
            log("Device key: Epic sent no eg1 code.")
            return null
        }
        val tradeResponse = try {
            transport.send(LaunchTokenRequests.mint(code, clientId, clientSecret))
        } catch (e: Exception) {
            log("Device key: no answer when trading the eg1 code.")
            return null
        }
        if (tradeResponse.status != 200) {
            log("Device key: the eg1 trade answered HTTP ${tradeResponse.status}.")
            return null
        }
        val token = field(tradeResponse.body, "access_token")
            ?.takeIf { it.startsWith(LaunchToken.EG1_PREFIX) } ?: return null
        return Traded(token, secondsOr(tradeResponse.body, "expires_in"))
    }

    /** Drop the stored key. True only when the store confirmed the clear. */
    fun clear(): Boolean {
        val cleared = keys?.clear() ?: true
        if (cleared) refused = false
        return cleared
    }

    /** Drop the stored key only when it belongs to [accountId]. */
    fun clearFor(accountId: String): Boolean {
        if (keys?.read()?.accountId == accountId) return clear()
        return true
    }

    /** Forget what this instance remembers, for a sign-out. */
    fun reset() {
        refused = false
        line = null
        said = false
    }

    /** The number after one quoted key, e.g. `"expires_in":7200`. 0 when it is absent. */
    private fun seconds(body: String, name: String): Long =
        Regex("\"" + Regex.escape(name) + "\":\\s*([0-9]+)")
            .find(body)?.groupValues?.get(1)?.toLongOrNull() ?: 0L

    /**
     * The refresh lifetime: Epic's real reply uses refresh_expires, and
     * refresh_expires_in is the old name kept for older replies.
     */
    private fun refreshSeconds(body: String): Long =
        seconds(body, "refresh_expires").takeIf { it > 0 }
            ?: seconds(body, "refresh_expires_in")

    /** The same number, with the two hours Epic always sends when it is absent. */
    private fun secondsOr(body: String, name: String): Long =
        seconds(body, name).takeIf { it > 0 } ?: DEFAULT_ACCESS_SECONDS

    private data class Traded(val token: String, val seconds: Long)

    /** One Android bearer and the two lives that came with it. */
    private data class Minted(
        val bearer: String,
        val refresh: String?,
        val expiresAtMs: Long,
        val refreshExpiresAtMs: Long?
    )

    private companion object {
        const val DEFAULT_ACCESS_SECONDS = 7_200L

        /** Renew this far before the end, so a screen never races the expiry. */
        const val EXPIRY_MARGIN_MS = 60_000L
    }
}
