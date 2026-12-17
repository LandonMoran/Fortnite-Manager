package com.fortnitecloudsync.data.token

/**
 * What the app keeps between launches so it does not ask for a browser or a
 * one-time code every time.
 *
 * The Epic `eg1` token and its expiry are the important pair: every screen needs
 * that token. The party (EAS) token is kept too, so the party service is not asked
 * for a new one at every start.
 *
 * The Android pair holds the bearer the device key minted, and the refresh token
 * that belongs to it. That refresh token works only with the Android client, so it
 * is kept apart from the Epic one: a token is bound to the client that minted it.
 * The device key itself lives in its own encrypted store, never here.
 *
 * No token is ever written to the repository: the Android store is app-private
 * storage.
 */
/** One shared lock for every read-modify-write of the token store. */
internal val tokenStoreLock = Any()

data class SavedTokens(
    val accountId: String? = null,
    val epicAccessToken: String? = null,
    val epicRefreshToken: String? = null,
    val epicExpiresAtMs: Long = 0L,
    val epicRefreshExpiresAtMs: Long = 0L,
    val easAccessToken: String? = null,
    val easRefreshToken: String? = null,
    val easExpiresAtMs: Long = 0L,
    /** The opaque bearer the device key minted with the Android game client. */
    val androidAccessToken: String? = null,
    /** Its refresh token. Bound to the Android client, so never sent with the PC client. */
    val androidRefreshToken: String? = null,
    val androidExpiresAtMs: Long = 0L,
    val androidRefreshExpiresAtMs: Long = 0L,
    /** True when a sign-out could not clear the device key, so the next sign-in replaces it. */
    val deviceKeyClearPending: Boolean = false
)

/** Where [SavedTokens] lives. The Android app uses app-private storage; tests use memory. */
interface TokenStore {
    fun read(): SavedTokens?

    fun write(tokens: SavedTokens)
}

/** A store in memory, for tests and for a first launch. */
class MemoryTokenStore(initial: SavedTokens? = null) : TokenStore {
    private var tokens: SavedTokens? = initial

    override fun read(): SavedTokens? = tokens

    override fun write(tokens: SavedTokens) {
        this.tokens = tokens
    }
}
