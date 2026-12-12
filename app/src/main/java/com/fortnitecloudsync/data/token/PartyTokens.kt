package com.fortnitecloudsync.data.token

import com.fortnitecloudsync.eosparties.EasToken
import com.fortnitecloudsync.eosparties.EasTokenState
import com.fortnitecloudsync.eosparties.PartyException
import com.fortnitecloudsync.eosparties.PartyTransport

/**
 * The party (EAS) token, and the two rules that keep it working.
 *
 * A saved party token can be dead. It was minted by an earlier build, or its
 * refresh token was already spent. Epic also spends an exchange code the moment
 * it accepts it, so the code can never be tried twice. A refresh that Epic
 * refuses is therefore not the end: the saved tokens are thrown away and one
 * fresh exchange code is spent before anything bad is said.
 *
 * [SessionKeeper.partyToken] holds the one lock, so two callers never spend the
 * same refresh token or exchange code twice.
 */
internal class PartyTokens(
    private val store: TokenStore,
    private val transport: PartyTransport,
    private val clientId: String,
    private val clientSecret: String,
    private val deploymentId: String,
    private val now: () -> Long,
    private val log: (String) -> Unit
) {

    private var eas: EasToken? = null

    /**
     * A party token: the saved one while it lasts, else its refresh token, else a
     * fresh exchange code. Throws [PartyException] when all three fail.
     */
    fun mint(epicAccessToken: String): String {
        val saved = store.read()
        val token = eas ?: EasToken(
            transport = transport,
            clientId = clientId,
            clientSecret = clientSecret,
            deploymentId = deploymentId,
            nowMs = now
        ).also { created ->
            if (!saved?.easAccessToken.isNullOrBlank()) {
                created.restore(
                    EasTokenState(
                        accessToken = saved?.easAccessToken,
                        refreshToken = saved?.easRefreshToken,
                        accountId = saved?.accountId,
                        expiresAtMs = saved?.easExpiresAtMs ?: 0L
                    )
                )
            }
        }.also { eas = it }

        val granted = try {
            token.validToken(epicAccessToken)
        } catch (e: PartyException) {
            // One line for the log, then one fresh exchange code. The Epic sign-in
            // is still good, so nothing here touches it.
            log("Party token: " + e.logLine + ". Minting a fresh one.")
            clearSaved()
            token.forget()
            token.exchange(epicAccessToken).accessToken
                ?: throw PartyException.fromMessage(
                    operation = "the party token",
                    status = null,
                    message = "Epic did not return a party token. Try the Party tab again."
                )
        }
        save(token.state())
        return granted
    }

    /** Drop the token this instance holds. The next mint starts from the store. */
    fun forget() {
        eas = null
    }

    private fun save(state: EasTokenState) {
        val latest = store.read() ?: SavedTokens()
        store.write(
            latest.copy(
                easAccessToken = state.accessToken,
                easRefreshToken = state.refreshToken,
                easExpiresAtMs = state.expiresAtMs,
                accountId = state.accountId ?: latest.accountId
            )
        )
    }

    /** Forget the saved party tokens, so a spent code or a dead token cannot come back. */
    private fun clearSaved() {
        val latest = store.read() ?: return
        store.write(
            latest.copy(easAccessToken = null, easRefreshToken = null, easExpiresAtMs = 0L)
        )
    }
}
