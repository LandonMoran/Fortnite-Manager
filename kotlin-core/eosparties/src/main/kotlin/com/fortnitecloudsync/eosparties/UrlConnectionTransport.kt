package com.fortnitecloudsync.eosparties

import com.fortnitecloud.http.EpicHttpClient
import com.fortnitecloud.http.HttpFailure
import com.fortnitecloud.http.HttpRequestSpec
import java.io.IOException

/**
 * The production transport, now on the app's one shared OkHttp client.
 *
 * The client owns the timeout policy (one policy for every call), the one retry
 * on a dropped call or 5xx, the redacted log and the gzip decode. This adapter
 * keeps the party request shape exactly as the caller built it: header order,
 * body bytes, `User-Agent`, and no `Accept-Encoding` unless the call opts in.
 *
 * Compression is still opt-in per call: a caller that sets PartyRequest.gzip
 * asks for a gzip reply. A caller that sets its own Accept-Encoding keeps it.
 */
class UrlConnectionTransport : PartyTransport {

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
            throw IOException(failure.message ?: "The request to Epic failed.", failure)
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
        /** The same reply cap the shared client applies, in bytes. */
        const val MAX_REPLY_BYTES = EpicHttpClient.MAX_REPLY_BYTES

        const val ACCEPT_ENCODING = "Accept-Encoding"
        const val GZIP = "gzip"

        /** The word a Content-Encoding header uses for gzip. */
        const val GZIP_TERM = "gzip"
    }
}
