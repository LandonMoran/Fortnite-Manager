package com.fortnitecloudsync.ui

import com.fortnitecloud.epic.EPIC_CLIENT_ID
import com.fortnitecloud.epic.EPIC_CLIENT_SECRET
import com.fortnitecloudsync.data.Session
import com.fortnitecloudsync.eosparties.UrlConnectionTransport
import com.fortnitecloudsync.locker.ConnectToken
import com.fortnitecloudsync.locker.LockerApi
import com.fortnitecloudsync.locker.LockerException
import java.util.concurrent.atomic.AtomicReference

/**
 * The Epic sign-in side of the Locker tab: the account id, one fresh locker
 * token per call, and the API that both of them make.
 *
 * The ViewModel hands in the sentence it wants said, so the read and the write
 * paths say the same words as before.
 *
 * Every call (the connect token, the loadout group, the saved presets, one page
 * of the whole cosmetic catalogue and the whole athena profile) uses the shared
 * client's one timeout policy.
 */
internal class LockerAccess(private val say: (String) -> Unit) {

    /** One token answer. [spoke] is true when [token] already said why there is none. */
    data class TokenAnswer(val bearer: String?, val spoke: Boolean)

    private val transport = UrlConnectionTransport()

    /** The big reads use the same shared client and the same timeout policy. */
    private val bigTransport = transport

    private val connect = ConnectToken(
        transport = transport,
        clientId = EPIC_CLIENT_ID,
        clientSecret = EPIC_CLIENT_SECRET
    )

    fun accountId(): String? = Session.accountId()

    /** Sign-out or account change: drop the cached locker token. */
    fun clearToken() {
        connect.clear()
    }

    /** A fresh locker token for this call, or a null token with why already said. */
    fun token(isCurrent: () -> Boolean = { true }): TokenAnswer {
        if (!isCurrent()) return TokenAnswer(null, false)
        val epic = Session.epicToken()
        if (epic.isNullOrBlank()) {
            val current = isCurrent()
            if (current) {
                say(Session.lastFailureSentence() ?: "Sign in to Epic, then try again.")
            }
            return TokenAnswer(null, current)
        }
        val account = Session.accountId()
        return try {
            TokenAnswer(connect.validToken(epic, account, isCurrent), false)
        } catch (e: LockerException) {
            // A read cancelled by sign-out or reset says nothing into the new state.
            val current = isCurrent()
            if (current) say(e.speakable)
            TokenAnswer(null, current)
        }
    }

    /**
     * Drop the saved locker token and make one from a fresh Epic token, after
     * a 401 refusal. Null means nothing can be retried.
     */
    fun renew(
        epic: String?,
        account: String? = null,
        isCurrent: () -> Boolean = { true }
    ): String? {
        connect.clear()
        if (epic.isNullOrBlank()) return null
        return runCatching { connect.validToken(epic, account, isCurrent) }.getOrNull()
    }

    fun api(
        account: String,
        bearer: String,
        isCurrent: () -> Boolean = { true }
    ): LockerApi {
        // One holder for this API object: a renewal updates the token that every
        // later call reads, so the old bearer is never sent again.
        val current = AtomicReference<String?>(bearer)
        return LockerApi(
            transport = transport,
            accessToken = { current.get() },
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
                        current.set(null)
                        val renewed = connect.validToken(fresh, account, isCurrent)
                        current.set(renewed)
                        renewed
                    }.getOrNull()
                }
            }
        )
    }

    /** The connection the small locker calls use. */
    val connection: UrlConnectionTransport get() = transport

    /** The connection the whole profile read uses. */
    val bigConnection: UrlConnectionTransport get() = bigTransport
}
