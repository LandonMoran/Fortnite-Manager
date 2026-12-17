package com.fortnitecloudsync.presence

// Every fixed value the presence module uses, in one place, so a test can compare
// a request against the same constant the app sends.
//
// Where each value comes from: proven live on his own account at 00:50 in a
// Reload Solo match, 2026-12-12.
//
// The EOS token from `api.epicgames.dev` is never accepted by the presence
// service. The presence service needs the root permission
// `presence:_:{accountId} READ`, and only the `egs-desktop-mac` client holds it.
// Game clients hold `presence:Fortnite:fn:batch`, `presence:*:{accountId}:lastOnline`
// and subscriptions only, which is why every earlier token got 403.
object EpicPresence {

    const val FORTNITE_DEPLOYMENT_ID = "62a9473a2dca46b29ccf17577fcf42d7"

    // egs-desktop-mac. The one client kind with the root presence read permission.
    const val EGS_DESKTOP_MAC_CLIENT_ID = "c85f4c6238b04d3399bc0080e83b83fb"
    const val EGS_DESKTOP_MAC_CLIENT_SECRET = "b774e207-6a46-4238-ae70-1dcd49b161d7"

    // The exchange code comes from prod, the token from prod03. Both are part of
    // the proven sequence, so both are fixed here.
    const val ACCOUNT_BASE_URL = "https://account-public-service-prod.ol.epicgames.com"
    const val TOKEN_BASE_URL = "https://account-public-service-prod03.ol.epicgames.com"

    const val EXCHANGE_PATH = "/account/api/oauth/exchange"
    const val TOKEN_PATH = "/account/api/oauth/token"

    // The read that answers 200. Namespace `_` is the launcher namespace, and both
    // circles are asked for: the app reads only the `self` circle.
    const val PRESENCE_BASE_URL = "https://presence-public-service-prod.ol.epicgames.com"
    const val PRESENCE_NAMESPACE = "_"
    const val PRESENCE_CIRCLES = "circle=self&circle=friends"

    // The prop that holds the number of players left. Both spellings are read: the
    // EOS presence record carries `Event_PlayersAlive` with a typed value like
    // `s49`, and the older XMPP form carried `Event_PlayersAlive_s`.
    const val PROP_PLAYERS_ALIVE = "Event_PlayersAlive"
    const val PROP_PLAYERS_ALIVE_LEGACY = "Event_PlayersAlive_s"
    // The human name of what the player is doing, such as `AthenaGameWithPlayers`.
    const val PROP_RICH_PRESENCE = "RichPresence"
    // The playlist, such as `Playlist_RopeSmileSolo`. It names the mode, and the
    // mode decides which players-left thresholds are spoken.
    const val PROP_PLAYLIST = "GamePlaylistName"
    // `btrue` in a match, `bfalse` in the lobby or the menu.
    const val PROP_IN_ZONE = "IsInZone"

    // An exchange code lives 299 seconds. It is minted right before the token call.
    const val EXCHANGE_CODE_SECONDS = 299L
    // Refresh a minute early, so a read never races the expiry.
    const val EXPIRY_MARGIN_MS = 60_000L
    // Epic's usual token life when a reply leaves expires_in out.
    const val DEFAULT_TOKEN_SECONDS = 7_200L
}

/**
 * A presence read that failed. [spoken] is one sentence TalkBack can read; it
 * never names a token, an account id or a service error code.
 */
class PresenceException(
    val status: Int?,
    val spoken: String,
    val errorCode: String? = null
) : Exception(spoken) {

    companion object {
        fun refusal(status: Int, operation: String, errorCode: String? = null): PresenceException {
            val action = actionLabel(operation)
            val sentence = when (status) {
                401 -> "Epic refused $action. Please sign in again."
                403 -> "Epic refused $action. Your account does not have permission for it."
                404 -> "Epic has no presence for that account."
                405 -> "Epic does not offer $action at this address."
                429 -> "Epic is busy. Wait a moment and try again."
                in 500..599 -> "Epic had a problem with $action. Try again in a moment."
                else -> "Epic refused $action. It sent code $status."
            }
            return PresenceException(status, sentence, errorCode)
        }

        fun noSignIn(operation: String): PresenceException = PresenceException(
            null,
            when (operation) {
                "read presence", "reading presence" ->
                    "You are not signed in, so I cannot read your presence."
                "reading the exchange code" ->
                    "You are not signed in, so I cannot read the exchange code."
                "getting the presence token" ->
                    "You are not signed in, so I cannot get the presence token."
                else -> "You are not signed in, so I cannot do that."
            }
        )

        fun connection(operation: String): PresenceException = PresenceException(
            null,
            when (operation) {
                "read presence", "reading presence" ->
                    "The connection failed while reading your presence. Check your connection."
                "reading the exchange code" ->
                    "The connection failed while reading the exchange code. Check your connection."
                "getting the presence token" ->
                    "The connection failed while getting the presence token. Check your connection."
                else -> "The connection failed. Check your connection."
            }
        )

        /** A grammatical name for the operation, for the status sentences above. */
        private fun actionLabel(operation: String): String = when (operation) {
            "read presence", "reading presence" -> "the presence read"
            "reading the exchange code" -> "the exchange code read"
            "getting the presence token" -> "the presence token request"
            else -> "that request"
        }
    }
}

/**
 * `application/x-www-form-urlencoded`, the way a browser form body is written:
 * a space becomes `+`, and only the bytes that are not safe are escaped.
 */
internal object Form {

    private val HEX = "0123456789ABCDEF".toCharArray()

    fun encode(value: String): String = buildString {
        for (byte in value.toByteArray(Charsets.UTF_8)) {
            val code = byte.toInt() and 0xff
            val char = code.toChar()
            when {
                char == ' ' -> append('+')
                code < 128 && (char.isLetterOrDigit() || char in "-._*") -> append(char)
                else -> append('%').append(HEX[code shr 4]).append(HEX[code and 0x0f])
            }
        }
    }
}
