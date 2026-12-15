package com.fortnitecloudsync.progress

import com.fortnitecloud.http.EpicHttpClient
import com.fortnitecloud.http.HttpFailure
import com.fortnitecloud.http.HttpRequestSpec
import com.fortnitecloudsync.eosparties.PartyRequest
import com.fortnitecloudsync.eosparties.PartyResponse
import com.fortnitecloudsync.eosparties.PartyTransport
import java.io.IOException

/**
 * The quest text transport, on the app's one shared OkHttp client.
 *
 * The whole-list answer from fn-api.cc is 9,456,958 bytes plain and 486,244
 * bytes gzipped, proved live on 2026-12-13. The caller sets `gzip = true` and
 * the shared client asks for gzip and unpacks the reply. The shared timeout
 * policy's 120-second total call limit gives this big read the time it needs;
 * every call now shares the same limits instead of its own.
 */
class QuestTransport : PartyTransport {

    override fun send(request: PartyRequest): PartyResponse {
        val spec = HttpRequestSpec(
            method = request.method,
            url = request.url,
            headers = request.headers.toList(),
            bodyBytes = request.body?.toByteArray(Charsets.UTF_8),
            gzip = request.gzip,
        )
        val response = try {
            EpicHttpClient.shared.send(spec)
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
}
