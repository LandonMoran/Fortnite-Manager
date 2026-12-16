package com.fortnitecloudsync.progress

import com.fortnitecloud.http.EpicHttpClient
import com.fortnitecloud.http.HttpFailure
import com.fortnitecloud.http.HttpRequestSpec
import com.fortnitecloud.http.TimeoutPolicy
import com.fortnitecloudsync.eosparties.PartyRequest
import com.fortnitecloudsync.eosparties.PartyResponse
import com.fortnitecloudsync.eosparties.PartyTransport
import java.io.IOException

/**
 * The quest text transport for the whole-list read.
 *
 * The whole-list answer from fn-api.cc is 9,456,958 bytes plain and about
 * 486,244 bytes gzipped, proved live on 2026-12-13. The shared OkHttp client
 * keeps a 30-second read limit for every small call; a 0.5 MB gzip reply on a
 * phone connection can take longer than that, so this transport keeps its own
 * client with a longer wait. Every other call stays on the shared client and
 * its shared timeouts.
 *
 * The caller sets `gzip = true` and this transport asks for gzip; the client
 * unpacks the reply before the reader gets it.
 */
class QuestTransport : PartyTransport {

    private val client: EpicHttpClient by lazy {
        EpicHttpClient.withPolicy(TIMEOUT_POLICY)
    }

    override fun send(request: PartyRequest): PartyResponse {
        val spec = HttpRequestSpec(
            method = request.method,
            url = request.url,
            headers = request.headers.toList(),
            bodyBytes = request.body?.toByteArray(Charsets.UTF_8),
            gzip = request.gzip,
        )
        val response = try {
            client.send(spec)
        } catch (failure: HttpFailure) {
            throw IOException(failure.message ?: "The request to the quest text service failed.", failure)
        }
        val headers = LinkedHashMap<String, String>()
        for ((name, value) in response.headers) {
            if (headers.keys.none { it.equals(name, ignoreCase = true) }) {
                headers[name] = value
            }
        }
        return PartyResponse(response.status, response.bodyText, headers)
    }

    companion object {
        /** Time to reach the quest service at all. */
        const val CONNECT_TIMEOUT_MS = 15_000L

        /** One read of the big list may wait this long for more bytes. */
        const val READ_TIMEOUT_MS = 120_000L

        /** The whole list read may take this long on a slow phone link. */
        const val CALL_TIMEOUT_MS = 180_000L

        /** The dedicated timeout policy for the one big list read. */
        val TIMEOUT_POLICY = TimeoutPolicy(
            connectMs = CONNECT_TIMEOUT_MS,
            readMs = READ_TIMEOUT_MS,
            writeMs = 30_000L,
            callMs = CALL_TIMEOUT_MS,
        )
    }
}
