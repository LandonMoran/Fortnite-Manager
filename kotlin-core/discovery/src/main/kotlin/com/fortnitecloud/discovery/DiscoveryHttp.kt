/**
 * The HTTP shapes the discovery, search and links services see.
 *
 * Every request is kept as method + URL + ordered headers + body, so a test can compare the
 * exact bytes that go on the wire with a request taken from the reference documentation.
 */
package com.fortnitecloud.discovery

import java.net.HttpURLConnection
import java.net.URI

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

/** The real transport: one request per connection, no redirects followed. */
class UrlConnectionTransport(
    private val connectTimeoutMillis: Int = 10_000,
    private val readTimeoutMillis: Int = 20_000,
) : DiscoveryTransport {
    override fun send(request: DiscoveryRequest): DiscoveryResponse {
        val connection = URI(request.url).toURL().openConnection() as HttpURLConnection
        try {
            connection.requestMethod = request.method
            connection.connectTimeout = connectTimeoutMillis
            connection.readTimeout = readTimeoutMillis
            connection.instanceFollowRedirects = false
            for ((name, value) in request.headers) connection.setRequestProperty(name, value)
            if (request.body.isNotEmpty()) {
                connection.doOutput = true
                connection.outputStream.use { it.write(request.body.toByteArray(Charsets.UTF_8)) }
            }
            val status = connection.responseCode
            val stream = if (status >= 400) connection.errorStream else connection.inputStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            return DiscoveryResponse(status, text)
        } finally {
            connection.disconnect()
        }
    }
}
