package com.fortnitecloudsync.sprites

import kotlinx.datetime.Clock

import com.fortnitecloudsync.eosparties.EpicUserAgent
import com.fortnitecloudsync.eosparties.PartyRequest
import com.fortnitecloudsync.eosparties.PartyTransport
import java.util.Base64
import java.util.UUID

// The EOS token the Magpie inventory accepts, as proved live at 13:33 on
// 2026-12-12.
//
//   POST https://api.epicgames.dev/auth/v1/oauth/token
//        Authorization: Basic <base64(PC game client id:secret)>
//        Content-Type: application/x-www-form-urlencoded
//
//        grant_type=external_auth
//        &external_auth_type=epicgames_access_token
//        &external_auth_token=<eg1, URL-encoded>
//        &deployment_id=62a9473a2dca46b29ccf17577fcf42d7
//        &nonce=<a uuid>
//
// The reply carries `product_id` `prod-fn`, `sandbox_id` `fn` and the same
// deployment id, which is how the proved call was checked.
//
// The eg1 token is URL-encoded in the body, because it is a form value. The
// nonce is a random uuid: the service checks it, and a number in its place is
// what made this call fail on the phone while the same call worked from a
// server.
class SpriteToken(
    private val transport: PartyTransport,
    private val baseUrl: String = DEFAULT_BASE_URL,
    private val newNonce: () -> String = { UUID.randomUUID().toString() },
    private val userAgent: String = EpicUserAgent.VALUE
) {

    @Volatile
    var accessToken: String? = null
        private set

    @Volatile
    var expiresAtMs: Long = 0L
        private set

    /** The account this token was minted for, so another account never reuses it. */
    @Volatile
    private var owner: String? = null

    /** Bumped by clear(), so a mint that started before a clear cannot store its token. */
    private val lock = Any()
    private var generation = 0L
    private var mintSeq = 0L

    /** A token the inventory accepts now, or a fresh one when it is about to expire. */
    fun valid(
        epicAccessToken: String,
        owner: String? = null,
        isCurrent: () -> Boolean = { true }
    ): String {
        if (!isCurrent()) throw SpriteException(null, SpritesText.NOT_SIGNED_IN)
        val current = synchronized(lock) {
            val token = accessToken
            if (!token.isNullOrBlank() &&
                Clock.System.now().toEpochMilliseconds() < expiresAtMs - EXPIRY_MARGIN_MS &&
                (owner == null || this.owner == owner) &&
                isCurrent()
            ) token else null
        }
        if (current != null) return current
        return mint(epicAccessToken, owner, isCurrent)
    }

    fun clear() {
        synchronized(lock) {
            accessToken = null
            expiresAtMs = 0L
            owner = null
            generation += 1
        }
    }

    /** The one token request. The tests compare this request byte for byte. */
    fun mint(
        epicAccessToken: String,
        owner: String? = null,
        isCurrent: () -> Boolean = { true }
    ): String {
        if (epicAccessToken.isBlank()) throw SpriteException(null, SpritesText.NOT_SIGNED_IN)
        if (!isCurrent()) throw SpriteException(null, SpritesText.NOT_SIGNED_IN)
        val nonce = newNonce()
        val (startGeneration, ticket) = synchronized(lock) {
            mintSeq += 1
            generation to mintSeq
        }
        val response = try {
            transport.send(
                PartyRequest(
                    method = "POST",
                    url = baseUrl + TOKEN_PATH,
                    headers = mapOf(
                        "Authorization" to "Basic " + basic(PC_CLIENT_ID, PC_CLIENT_SECRET),
                        "Content-Type" to "application/x-www-form-urlencoded",
                        "Accept" to "application/json",
                        "User-Agent" to userAgent
                    ),
                    body = body(epicAccessToken, nonce)
                )
            )
        } catch (e: Exception) {
            throw SpriteException(null, SpritesText.TOKEN_UNANSWERED)
        }
        if (!response.isSuccess) {
            throw SpriteException(response.status, SpritesText.refused(response.status))
        }

        val token = field(response.body, "access_token")?.takeIf { it.isNotBlank() }
            ?: throw SpriteException(response.status, SpritesText.NO_TOKEN)
        val seconds = field(response.body, "expires_in")?.toLongOrNull()
        val stored = synchronized(lock) {
            // A clear, or a cancelled read, wins over this late answer.
            if (generation != startGeneration || !isCurrent()) {
                false
            } else {
                // Only the newest mint updates the cached token. An older mint that
                // overlapped it still returns its own valid token.
                if (mintSeq == ticket) {
                    accessToken = token
                    expiresAtMs = Clock.System.now().toEpochMilliseconds() +
                        (seconds?.times(1_000L) ?: DEFAULT_TWO_HOURS_MS)
                    this.owner = owner
                }
                true
            }
        }
        if (!stored) throw SpriteException(null, SpritesText.NOT_SIGNED_IN)
        return token
    }

    /** The form body, in the order the proved call sent it. */
    fun body(epicAccessToken: String, nonce: String): String =
        "grant_type=external_auth" +
            "&external_auth_type=epicgames_access_token" +
            "&external_auth_token=" + Form.encode(epicAccessToken) +
            "&deployment_id=" + FORTNITE_DEPLOYMENT_ID +
            "&nonce=" + nonce

    companion object {
        const val DEFAULT_BASE_URL = "https://api.epicgames.dev"
        const val TOKEN_PATH = "/auth/v1/oauth/token"

        /** The PC game client, exactly as the proved call used it. */
        const val PC_CLIENT_ID = "ec684b8c687f479fadea3cb2ad83f5c6"
        const val PC_CLIENT_SECRET = "e1f31c211f28413186262d37a13fc84d"

        const val FORTNITE_DEPLOYMENT_ID = "62a9473a2dca46b29ccf17577fcf42d7"
        const val EXPIRY_MARGIN_MS = 60_000L
        private const val DEFAULT_TWO_HOURS_MS = 7_200_000L

        private fun basic(clientId: String, clientSecret: String): String =
            Base64.getEncoder().encodeToString("$clientId:$clientSecret".toByteArray(Charsets.UTF_8))

        /** One flat string or number field from the token answer. */
        fun field(body: String, name: String): String? =
            Regex("\"" + Regex.escape(name) + "\"\\s*:\\s*\"([^\"]*)\"").find(body)?.groupValues?.get(1)
                ?: Regex("\"" + Regex.escape(name) + "\"\\s*:\\s*([0-9]+)").find(body)?.groupValues?.get(1)
    }
}

/**
 * `application/x-www-form-urlencoded`, the way a form body is written: a space
 * becomes `+`, and only the bytes that are not safe are escaped. `~` stays as it
 * is, as a form encoder leaves it, so the eg1 token keeps its own characters.
 */
internal object Form {

    private const val HEX = "0123456789ABCDEF"

    fun encode(value: String): String = buildString {
        for (byte in value.toByteArray(Charsets.UTF_8)) {
            val code = byte.toInt() and 0xff
            val char = code.toChar()
            when {
                char == ' ' -> append('+')
                code < 128 && (char.isLetterOrDigit() || char in "-._*~") -> append(char)
                else -> append('%').append(HEX[code shr 4]).append(HEX[code and 0x0f])
            }
        }
    }
}

/** A Sprites read that failed. [spoken] is one sentence, with no token and no id in it. */
class SpriteException(val status: Int?, val spoken: String) : Exception(spoken)
