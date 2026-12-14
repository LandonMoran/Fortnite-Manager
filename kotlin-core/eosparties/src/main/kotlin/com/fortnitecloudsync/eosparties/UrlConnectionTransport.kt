package com.fortnitecloudsync.eosparties

import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.GZIPInputStream

// The production transport. It uses the JDK client so the module has no
// dependencies and can run on Android without extra libraries. Calls are
// blocking: the caller runs them off the main thread.
//
// Compression is opt-in per call: a caller that sets PartyRequest.gzip asks for
// a gzip reply. The shop catalog is the big read it was added for (9,456,958
// bytes plain for the quest list and 486,244 bytes compressed, measured
// 2026-12-13). Every call without gzip sends exactly the bytes it sent before,
// so no request of the Python reference changes. The decode lives here, so no
// caller has to know. A caller that sets its own Accept-Encoding keeps it.
//
// A big body also gets a longer read timeout than a small one. A small reply (a
// party read, a chat line, a friend list) is due in [SMALL_READ_TIMEOUT_MS];
// the shop catalog, the sprite catalogue and the sprite list are read whole, so
// their caller passes [BIG_READ_TIMEOUT_MS] and a slow link is not cut at 20
// seconds.
class UrlConnectionTransport(
    private val connectTimeoutMs: Int = CONNECT_TIMEOUT_MS,
    private val readTimeoutMs: Int = SMALL_READ_TIMEOUT_MS
) : PartyTransport {

    override fun send(request: PartyRequest): PartyResponse {
        val connection = (URL(request.url).openConnection() as HttpURLConnection).apply {
            requestMethod = request.method
            connectTimeout = connectTimeoutMs
            readTimeout = readTimeoutMs
            for ((name, value) in request.headers) setRequestProperty(name, value)
            if (request.gzip &&
                request.headers.keys.none { it.equals(ACCEPT_ENCODING, ignoreCase = true) }
            ) {
                setRequestProperty(ACCEPT_ENCODING, GZIP)
            }
            if (request.body != null) {
                doOutput = true
                setFixedLengthStreamingMode(request.body.toByteArray(Charsets.UTF_8).size)
            }
        }

        try {
            request.body?.let { body ->
                connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val status = connection.responseCode
            val stream: InputStream? = if (status in 200..299) {
                connection.inputStream
            } else {
                connection.errorStream
            }
            // A gzip reply is decoded here, so every reader gets plain JSON.
            val text = stream?.use { readBody(it, connection.contentEncoding) } ?: ""
            // The chat service sends Retry-After with a 429, so keep the
            // response headers as well.
            val headers = connection.headerFields.orEmpty()
                .filterKeys { it != null }
                .mapValues { it.value?.firstOrNull().orEmpty() }
            return PartyResponse(status, text, headers)
        } finally {
            connection.disconnect()
        }
    }

    /**
     * The body as text. A reply that says gzip is unzipped; anything else is
     * read as it arrived. A truncated gzip stream answers an IOException, so the
     * caller says the service did not answer instead of reading half a reply.
     */
    private fun readBody(stream: InputStream, encoding: String?): String {
        val compressed = encoding?.contains(GZIP_TERM, ignoreCase = true) == true
        if (!compressed) return stream.readBytes().toString(Charsets.UTF_8)
        return try {
            GZIPInputStream(stream).use { it.readBytes().toString(Charsets.UTF_8) }
        } catch (e: IOException) {
            throw IOException("The reply said gzip but could not be unzipped.", e)
        }
    }

    companion object {
        /** Time to reach the service at all. */
        const val CONNECT_TIMEOUT_MS = 15_000

        /** A small reply: one party read, one chat line, one friend list. */
        const val SMALL_READ_TIMEOUT_MS = 20_000

        /**
         * A big reply, read whole: the 9,456,958-byte quest list, the 1.7 MB shop
         * catalog, the 1.4 MB sprite catalogue. Two minutes covers a slow link
         * that 20 seconds would cut, and the reply is asked for compressed.
         */
        const val BIG_READ_TIMEOUT_MS = 120_000

        const val ACCEPT_ENCODING = "Accept-Encoding"
        const val GZIP = "gzip"

        /** The word a Content-Encoding header uses for gzip. */
        const val GZIP_TERM = "gzip"
    }
}
