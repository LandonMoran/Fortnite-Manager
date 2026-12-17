package com.fortnitecloudsync.partysocial

import com.fortnitecloudsync.eosparties.EpicUserAgent
import com.fortnitecloudsync.eosparties.PartyRequest
import com.fortnitecloudsync.eosparties.PartyResponse
import com.fortnitecloudsync.eosparties.PartyTransport
import java.util.UUID

// The chat service, as FA11y calls it (lib/utilities/epic_chat.py):
// https://api.epicgames.dev/epic/chat/v1/public/_ plus a path.
//
// Only one call type is here: send a request and answer with what came back. The
// status checks belong to the caller, because a 404, a 409 and a 429 all mean
// different things in chat.
class ChatApi(
    private val transport: PartyTransport,
    // The EAS token, from EasToken.validToken.
    private val accessToken: () -> String?,
    private val baseUrl: String = DEFAULT_BASE_URL,
    private val newCorrelationId: () -> String = { UUID.randomUUID().toString() },
    // The same user agent as every other Epic call the app makes.
    private val userAgent: String = EpicUserAgent.VALUE,
    /** A fresh party token for one retry after a 401. A 403 is a refusal. */
    private val renewToken: () -> String? = { null }
) {

    fun call(method: String, path: String, body: String? = null): PartyResponse =
        callUrl(method, baseUrl + path, body)

    // The same call with a full address, for the two chat routes that do not sit
    // under the shared base: the whisper, which names the deployment.
    fun callUrl(method: String, url: String, body: String? = null): PartyResponse {
        val startToken = accessToken()
        if (startToken.isNullOrBlank()) {
            val sentence = if (method.equals("GET", ignoreCase = true)) {
                "You are not signed in, so I cannot read your messages."
            } else {
                "You are not signed in, so I cannot send your message."
            }
            throw ChatException(null, sentence)
        }
        var response = send(method, url, body, startToken)
        if (response.status == 401) {
            val fresh = renewToken()?.takeIf { it.isNotBlank() && it != startToken }
            if (fresh != null) response = send(method, url, body, fresh)
        }
        return response
    }

    private fun send(method: String, url: String, body: String?, token: String): PartyResponse {
        val request = PartyRequest(
            method = method,
            url = url,
            headers = buildMap {
                put("Authorization", "Bearer $token")
                put("Accept", "application/json")
                put("X-Epic-Correlation-ID", newCorrelationId())
                put("User-Agent", userAgent)
                if (body != null) put("Content-Type", "application/json")
            },
            body = body
        )
        return try {
            transport.send(request)
        } catch (e: Exception) {
            throw ChatException(null, "I could not reach Epic. Try again in a moment.")
        }
    }

    companion object {
        const val DEFAULT_BASE_URL = "https://api.epicgames.dev/epic/chat/v1/public/_"
    }
}
