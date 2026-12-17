package com.fortnitecloudsync.ui

import com.fortnitecloudsync.data.StatusLog
import com.fortnitecloudsync.eosparties.EpicUserAgent
import com.fortnitecloudsync.eosparties.PartyRequest
import com.fortnitecloudsync.eosparties.PartyTransport
import com.fortnitecloudsync.progress.AthenaProgress
import java.util.UUID

/**
 * What one profile read turned out to be.
 *
 * [status] is Epic's own status, or 0 when no answer arrived. It is kept so a
 * screen can say whether Epic refused the token or the connection failed: the
 * two need different words, and only one of them needs a new sign-in.
 */
data class AthenaAnswer(
    val progress: AthenaProgress? = null,
    val status: Int = 0,
    val sent: Boolean = false
) {
    /** Epic answered 401: the token is no good, so a new sign-in is needed. */
    val refused: Boolean
        get() = status == 401

    /** Epic answered 403: the request is refused, and a new sign-in will not help. */
    val forbidden: Boolean
        get() = status == 403

    /** Epic answered 200, and the body was not a profile. */
    val unreadable: Boolean
        get() = status in 200..299 && progress == null
}

/**
 * The one read the Progress and Passes tabs share: QueryProfile on athena.
 *
 * It is the same route the locker already uses. The answer is data; nothing in
 * it is followed.
 */
object AthenaQuery {

    const val BASE_URL = "https://fortnite-public-service-prod11.ol.epicgames.com"

    fun url(accountId: String): String = BASE_URL +
        "/fortnite/api/game/v2/profile/" + accountId + "/client/QueryProfile?profileId=athena&rvn=-1"

    /** The profile, or null when the read failed or the body is not a profile. */
    fun read(transport: PartyTransport, bearer: String, accountId: String): AthenaProgress? =
        answer(transport, bearer, accountId).progress

    /** The same read, with Epic's status kept, so the screen can say the true sentence. */
    fun answer(transport: PartyTransport, bearer: String, accountId: String): AthenaAnswer {
        val logGen = StatusLog.currentGeneration()
        val response = try {
            transport.send(
                PartyRequest(
                    method = "POST",
                    url = url(accountId),
                    headers = mapOf(
                        "Authorization" to "Bearer $bearer",
                        "Accept" to "application/json",
                        "Content-Type" to "application/json",
                        "X-Epic-Correlation-ID" to UUID.randomUUID().toString(),
                        "User-Agent" to EpicUserAgent.VALUE
                    ),
                    body = "{}"
                )
            )
        } catch (e: Exception) {
            // Sent, so the caller does not read this as a quiet network miss.
            // Keep the captured session generation, so a late failure after a
            // sign-out cannot enter the new session's copy log.
            StatusLog.withGeneration(logGen) {
                StatusLog.detail("athena read failed: " + (e.message ?: e.javaClass.simpleName))
            }
            return AthenaAnswer(status = 0, sent = true)
        }
        return AthenaAnswer(
            progress = if (response.isSuccess) AthenaProgress.parse(response.body) else null,
            status = response.status,
            sent = true
        )
    }
}
