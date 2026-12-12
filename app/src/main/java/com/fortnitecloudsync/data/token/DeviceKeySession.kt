package com.fortnitecloudsync.data.token

import com.fortnitecloudsync.data.EpicTransport
import com.fortnitecloudsync.data.field

/**
 * The device-key half of the sign-in: make the one key, use it, and forget it.
 *
 * The key is made right after a sign-in, with the login token Epic just sent.
 * Later it mints a new login token with the Android game client, so no browser
 * and no saved refresh token are needed. Epic refuses that grant for the PC
 * client, so [DeviceAuthRequests.renew] uses the Android id for this step only.
 *
 * The secret is never logged and never spoken. A key from another account is
 * replaced, so this phone holds one key at most.
 */
internal class DeviceKeySession(
    private val tokens: TokenStore,
    private val keys: DeviceKeyStore?,
    private val transport: EpicTransport,
    private val now: () -> Long,
    private val log: (String) -> Unit
) {

    /** Epic refused the saved key in this process. */
    var refused = false
        private set

    /** The one line about the saved key, held until it is said. */
    private var line: String? = null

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
     * create is not a failed sign-in: the saved refresh token still works.
     */
    fun ensure(accessToken: String, accountId: String) {
        val store = keys ?: return
        val existing = store.read()
        if (existing != null && existing.accountId == accountId) return
        if (existing != null) store.clear()
        val response = try {
            transport.send(DeviceAuthRequests.create(accountId, accessToken))
        } catch (e: Exception) {
            log("Device key: no answer from Epic. The saved refresh token still works.")
            return
        }
        if (response.status != 200) {
            log("Device key: Epic answered HTTP ${response.status}. The saved refresh token still works.")
            return
        }
        val deviceId = field(response.body, "deviceId")
        val secret = field(response.body, "secret")
        val account = field(response.body, "accountId") ?: accountId
        if (deviceId.isNullOrBlank() || secret.isNullOrBlank()) {
            log("Device key: Epic returned no key. The saved refresh token still works.")
            return
        }
        store.write(DeviceKey(deviceId, account, secret))
        log("Device key: saved for this phone.")
    }

    /**
     * Renew with the saved key and keep what Epic sends. Null means Epic refused
     * it or did not answer, so the caller tries the saved refresh token.
     */
    fun renew(accountId: String): String? {
        val key = keys?.read()?.takeIf { it.accountId == accountId } ?: return null
        val response = try {
            transport.send(DeviceAuthRequests.renew(key.deviceId, key.accountId, key.secret))
        } catch (e: Exception) {
            refused = false
            log("Device key: no answer from Epic. The saved refresh token is tried next.")
            return null
        }
        if (response.status != 200) {
            refused = true
            log("Device key: Epic answered HTTP ${response.status}. The saved refresh token is tried next.")
            return null
        }
        val access = field(response.body, "access_token")
        if (access.isNullOrBlank()) {
            refused = true
            log("Device key: Epic returned no token. The saved refresh token is tried next.")
            return null
        }
        val nowMs = now()
        val refresh = field(response.body, "refresh_token")
        val accessSeconds = seconds(response.body, "expires_in") ?: DEFAULT_ACCESS_SECONDS
        val refreshSeconds = seconds(response.body, "refresh_expires_in")
        val latest = tokens.read() ?: SavedTokens()
        tokens.write(
            latest.copy(
                accountId = key.accountId,
                epicAccessToken = access,
                epicRefreshToken = refresh ?: latest.epicRefreshToken,
                epicExpiresAtMs = nowMs + accessSeconds * 1000L,
                epicRefreshExpiresAtMs = refreshSeconds?.let { nowMs + it * 1000L }
                    ?: latest.epicRefreshExpiresAtMs
            )
        )
        refused = false
        // Said once, the first time the key is used. A normal launch says nothing.
        if (line == null && !said) {
            said = true
            line = SessionKeeper.DEVICE_KEY_LINE
        }
        log("Device key: Epic sent a new login token.")
        return access
    }

    /** Drop the stored key. */
    fun clear() {
        keys?.clear()
    }

    /** Forget what this instance remembers, for a sign-out. */
    fun reset() {
        refused = false
        line = null
        said = false
    }

    /** The number after one quoted key, e.g. `"expires_in":7200`. */
    private fun seconds(body: String, name: String): Long? =
        Regex("\"" + Regex.escape(name) + "\":\\s*([0-9]+)")
            .find(body)?.groupValues?.get(1)?.toLongOrNull()

    private companion object {
        const val DEFAULT_ACCESS_SECONDS = 7_200L
    }
}
