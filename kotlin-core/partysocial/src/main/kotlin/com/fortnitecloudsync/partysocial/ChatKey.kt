package com.fortnitecloudsync.partysocial

import com.fortnitecloudsync.eosparties.EpicUserAgent
import com.fortnitecloudsync.eosparties.Json
import com.fortnitecloudsync.eosparties.PartyRequest
import com.fortnitecloudsync.eosparties.PartyResponse
import com.fortnitecloudsync.eosparties.PartyTransport
import java.security.PrivateKey
import java.time.Duration
import java.time.Instant
import java.util.Base64
import java.util.UUID

// Where the key and its JWT are kept between runs. The app passes a file or its
// own settings store; tests pass memory.
interface ChatKeyStore {
    fun read(): String?
    fun write(json: String)
    /** Delete the stored key and JWT on sign-out or Forget this device. */
    fun clear()
}

// The signing key, ported from FA11y's ChatKey (epic_chat.py).
//
// Epic's key service registers the public half and answers with a signed JWT
// that lasts about 60 days. The token sent there is the app's plain Epic token,
// not the EAS token. A stored key is reused until a week before it expires; then
// a new key is made and registered.
class ChatKey(
    private val transport: PartyTransport,
    private val epicAccessToken: () -> String?,
    private val accountId: String,
    private val store: ChatKeyStore,
    private val publicKeyUrl: String = PUBLICKEY_URL,
    private val now: () -> Instant = Instant::now,
    private val newCorrelationId: () -> String = { UUID.randomUUID().toString() },
    private val userAgent: String = EpicUserAgent.VALUE,
    /** A fresh Epic token for one retry after a 401. */
    private val renewToken: () -> String? = { null }
) {

    class Registered(val privateKey: PrivateKey, val jwt: String)

    @Synchronized
    fun get(): Registered {
        stored()?.let { return it }

        val pair = Ed25519.generate()
        val publicRaw = Base64.getEncoder().encodeToString(Ed25519.rawPublic(pair.public))
        val body = Json.write(linkedMapOf("key" to publicRaw, "algorithm" to "ed25519"))

        val startToken = epicAccessToken()?.takeIf { it.isNotBlank() }
            ?: throw ChatException(null, "You are not signed in, so I cannot set up chat.")
        var response = register(startToken, body)
        if (response.status == 401) {
            val fresh = renewToken()?.takeIf { it.isNotBlank() && it != startToken }
            if (fresh != null) response = register(fresh, body)
        }
        val answer = try {
            Json.mapOrNull(Json.parse(response.body))
        } catch (e: Exception) {
            null
        }
        if (!response.isSuccess || answer == null) {
            throw ChatException(response.status, "I could not set up chat. Try again in a moment.")
        }
        val jwt = Json.text(answer["jwt"])?.takeIf { it.isNotBlank() }
            ?: throw ChatException(response.status, "I could not set up chat. Try again in a moment.")
        // A key without a readable expiry would be stored and rejected on the
        // next read, so every get() would register another key at Epic. Refuse
        // the malformed reply instead.
        val expiration = Json.text(answer["expiration"])
            ?.takeIf { it.isNotBlank() && ChatBody.parseTime(it) != null }
            ?: throw ChatException(response.status, "I could not set up chat. Try again in a moment.")

        store.write(
            Json.write(
                linkedMapOf(
                    "account_id" to accountId,
                    "private_key" to Base64.getEncoder().encodeToString(Ed25519.rawPrivate(pair.private)),
                    "jwt" to jwt,
                    "expires" to expiration
                )
            )
        )
        return Registered(pair.private, jwt)
    }

    private fun register(token: String, body: String): PartyResponse {
        val request = PartyRequest(
            method = "POST",
            url = publicKeyUrl,
            headers = mapOf(
                "Authorization" to "Bearer $token",
                "Accept" to "application/json",
                "Content-Type" to "application/json",
                "X-Epic-Correlation-ID" to newCorrelationId(),
                "User-Agent" to userAgent
            ),
            body = body
        )
        return try {
            transport.send(request)
        } catch (e: Exception) {
            throw ChatException(null, "I could not reach Epic. Try again in a moment.")
        }
    }

    private fun stored(): Registered? {
        val text = store.read() ?: return null
        val data = try {
            Json.mapOrNull(Json.parse(text))
        } catch (e: Exception) {
            null
        } ?: return null
        if (Json.text(data["account_id"]) != accountId) return null
        val jwt = Json.text(data["jwt"])?.takeIf { it.isNotBlank() } ?: return null
        val raw = Json.text(data["private_key"])?.takeIf { it.isNotBlank() } ?: return null
        // No expiry, or less than a week left: register a new key.
        val expires = ChatBody.parseTime(Json.text(data["expires"])) ?: return null
        if (expires.minus(RENEW_BEFORE).isBefore(now())) return null
        return try {
            Registered(Ed25519.fromRawPrivate(Base64.getDecoder().decode(raw)), jwt)
        } catch (e: Exception) {
            null
        }
    }

    companion object {
        const val PUBLICKEY_URL =
            "https://publickey-service-live.ecosec.on.epicgames.com/publickey/v2/publickey/"
        val RENEW_BEFORE: Duration = Duration.ofDays(7)
    }
}
