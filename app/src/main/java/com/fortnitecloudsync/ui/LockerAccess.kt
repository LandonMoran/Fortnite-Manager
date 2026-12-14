package com.fortnitecloudsync.ui

import com.fortnitecloud.epic.EPIC_CLIENT_ID
import com.fortnitecloud.epic.EPIC_CLIENT_SECRET
import com.fortnitecloudsync.data.Session
import com.fortnitecloudsync.eosparties.UrlConnectionTransport
import com.fortnitecloudsync.locker.ConnectToken
import com.fortnitecloudsync.locker.LockerApi
import com.fortnitecloudsync.locker.LockerException

/**
 * The Epic sign-in side of the Locker tab: the account id, one fresh locker
 * token per call, and the API that both of them make.
 *
 * The ViewModel hands in the sentence it wants said, so the read and the write
 * paths say the same words as before.
 *
 * Two transports. A small call (the connect token, the loadout group, the saved
 * presets) is due in [UrlConnectionTransport.SMALL_READ_TIMEOUT_MS]. A big read
 * (one page of the whole cosmetic catalogue, and the whole athena profile) gets
 * [UrlConnectionTransport.BIG_READ_TIMEOUT_MS], because 20 seconds cut it and the
 * tab then said it could not reach the locker.
 */
internal class LockerAccess(private val say: (String) -> Unit) {

    private val transport = UrlConnectionTransport()

    /** The long-limit transport for a big read. Nothing small is sent on it. */
    private val bigTransport = UrlConnectionTransport(
        readTimeoutMs = UrlConnectionTransport.BIG_READ_TIMEOUT_MS
    )

    private val connect = ConnectToken(
        transport = transport,
        clientId = EPIC_CLIENT_ID,
        clientSecret = EPIC_CLIENT_SECRET
    )

    fun accountId(): String? = Session.accountId()

    /** A fresh locker token for this call. Null means nothing can be sent. */
    fun token(): String? {
        val epic = Session.epicToken()
        if (epic.isNullOrBlank()) {
            say(Session.lastFailureSentence() ?: "Sign in to Epic, then try again.")
            return null
        }
        return try {
            connect.validToken(epic)
        } catch (e: LockerException) {
            say(e.speakable)
            null
        }
    }

    fun api(account: String, bearer: String): LockerApi =
        LockerApi(
            transport = transport,
            accessToken = { bearer },
            accountId = account,
            bigTransport = bigTransport,
            renewToken = {
                // A refused locker token is cleared, a fresh `eg1` token is minted
                // (a JWT, not an opaque string), and one new locker token is made
                // from it. Null means there is nothing to retry with.
                val fresh = Session.freshEpicToken()
                if (fresh.isNullOrBlank()) {
                    null
                } else {
                    runCatching {
                        connect.clear()
                        connect.validToken(fresh)
                    }.getOrNull()
                }
            }
        )

    /** The connection the small locker calls use. */
    val connection: UrlConnectionTransport get() = transport

    /** The connection the whole profile read uses. */
    val bigConnection: UrlConnectionTransport get() = bigTransport
}
