/**
 * The HTTP shapes the discovery, search and links services see.
 *
 * Every request is kept as method + URL + ordered headers + body, so a test can compare the
 * exact bytes that go on the wire with a request taken from the reference documentation.
 */
package com.fortnitecloud.discovery

import com.fortnitecloud.http.EpicHttpClient
import com.fortnitecloud.http.HttpFailure
import com.fortnitecloud.http.HttpRequestSpec
import java.net.URI

/** The same reply cap the shared client applies, in bytes. */
const val MAX_REPLY_BYTES: Int = EpicHttpClient.MAX_REPLY_BYTES

/** One request, in the order the headers must go out. */
data class DiscoveryRequest(
    val method: String,
    val url: String,
    val headers: List<Pair<String, String>>,
    val body: String = "",
) {
    /** The request head and body, the way it reads in a capture: `POST /path HTTP/1.1`. */
    fun wire(): String = buildString {
        val uri = URI(url)
        val target = buildString {
            append(uri.rawPath ?: "/")
            uri.rawQuery?.let { append('?').append(it) }
        }
        append(method).append(' ').append(target).append(" HTTP/1.1\n")
        append("Host: ").append(uri.host).append('\n')
        for ((name, value) in headers) append(name).append(": ").append(value).append('\n')
        append('\n')
        append(body)
    }
}

data class DiscoveryResponse(val status: Int, val body: String)

/**
 * A discovery call that did not answer. The message is one plain sentence a
 * screen reader can say: no status, no method and no address. The request and
 * the response stay for the log.
 */
class DiscoveryHttpException(
    val request: DiscoveryRequest,
    val response: DiscoveryResponse,
) : Exception(sentence(response.status)) {
    companion object {
        fun sentence(status: Int): String = when {
            // A 401 is the saved sign-in. A 403 on this route is a game version
            // Epic will not give a mode list for, and signing in again cannot mend
            // it, so the two never share a sentence.
            status == 401 ->
                "Epic refused your sign-in for the mode list. Sign in again, then try once more."
            status == 403 ->
                "Fortnite will not give the mode list for this game version. " +
                    "Try again after Fortnite updates."
            status == 404 ->
                "Fortnite does not have that mode list any more. " +
                    "Try again after Fortnite updates."
            status == 429 -> "Fortnite is busy with the mode list. Wait a moment and try again."
            status in 500..599 ->
                "Fortnite had a problem with the mode list. Try again in a moment."
            else -> "Fortnite did not answer the mode list read. Try again in a moment."
        }
    }
}

/** A discovery read with no HTTP answer to blame. The message is a plain sentence. */
class DiscoveryFailure(speakable: String) : Exception(speakable)

/** The seam the tests replace with a fake. */
interface DiscoveryTransport {
    fun send(request: DiscoveryRequest): DiscoveryResponse
}

/**
 * The real transport, on the app's one shared OkHttp client.
 *
 * The old rule is kept: one request per connection shape and no redirects
 * followed. The shared client's single timeout policy and one retry apply.
 */
class UrlConnectionTransport : DiscoveryTransport {
    override fun send(request: DiscoveryRequest): DiscoveryResponse {
        val spec = specFor(request)
        val response = try {
            EpicHttpClient.shared.send(spec)
        } catch (failure: HttpFailure) {
            throw DiscoveryFailure(
                failure.message ?: "The request to Fortnite did not finish. Try again in a moment."
            )
        }
        return DiscoveryResponse(response.status, response.bodyText)
    }

    /**
     * The one shape this transport sends.
     *
     * A mode list and a links reply are big reads, so the call asks for a gzip
     * reply. That is the only difference from the proved request: the method,
     * the path, the header order and the body are the caller's, byte for byte.
     * Redirects stay off: the discovery and links services were proved to answer
     * on the address they are asked, and following a redirect would change a
     * call that already works. Turning them on needs a live proof first.
     */
    internal fun specFor(request: DiscoveryRequest): HttpRequestSpec = HttpRequestSpec(
        method = request.method,
        url = request.url,
        headers = request.headers,
        bodyBytes = request.body.ifEmpty { null }?.toByteArray(Charsets.UTF_8),
        followRedirects = false,
        gzip = true,
    )
}
