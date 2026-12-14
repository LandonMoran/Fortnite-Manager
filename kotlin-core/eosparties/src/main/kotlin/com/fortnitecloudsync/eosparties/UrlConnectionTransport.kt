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
// Compression is opt-in per call. A caller that wants the big answer compressed
// sets `Accept-Encoding: gzip` in its own headers, and this transport decodes a
// reply that says it is gzipped. The header is never added here, so every other
// ported call keeps the exact request bytes of the Python original.
class UrlConnectionTransport(
    private val connectTimeoutMs: Int = 15_000,
    private val readTimeoutMs: Int = 20_000
) : PartyTransport {

    override fun send(request: PartyRequest): PartyResponse {
        val connection = (URL(request.url).openConnection() as HttpURLConnection).apply {
            requestMethod = request.method
            connectTimeout = connectTimeoutMs
            readTimeout = readTimeoutMs
            for ((name, value) in request.headers) setRequestProperty(name, value)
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
        /** The word a Content-Encoding header uses for gzip. */
        const val GZIP_TERM = "gzip"
    }
}
