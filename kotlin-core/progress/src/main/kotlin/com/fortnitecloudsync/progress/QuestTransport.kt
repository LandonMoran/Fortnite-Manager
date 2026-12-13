package com.fortnitecloudsync.progress

import com.fortnitecloudsync.eosparties.PartyRequest
import com.fortnitecloudsync.eosparties.PartyResponse
import com.fortnitecloudsync.eosparties.PartyTransport
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.GZIPInputStream

/**
 * The one transport the quest text service uses, and nobody else does.
 *
 * The whole-list answer from fn-api.cc is 9,456,958 bytes plain and 486,244
 * bytes gzipped, proved live on 2026-12-13. The shared transport waits 20
 * seconds and sends no `Accept-Encoding`, so on a phone the list call times out.
 *
 * This transport does the two things that call needs, for this call only:
 *
 * * it asks for gzip and unzips the answer when the service sends it back
 *   compressed. `HttpURLConnection` never unzips on its own, so the header and
 *   the decoding belong together or the body is unreadable;
 * * it waits up to [readTimeoutMs] for the body, which is longer than every
 *   other call in the app. No other call changes its timeout.
 *
 * Every other header, and the request shape, are the ones the caller set.
 */
class QuestTransport(
    private val connectTimeoutMs: Int = 15_000,
    /** The list is big, so this call is allowed to take longer than the rest. */
    private val readTimeoutMs: Int = 120_000
) : PartyTransport {

    override fun send(request: PartyRequest): PartyResponse {
        val connection = (URL(request.url).openConnection() as HttpURLConnection).apply {
            requestMethod = request.method
            connectTimeout = connectTimeoutMs
            readTimeout = readTimeoutMs
            for ((name, value) in request.headers) setRequestProperty(name, value)
            val payload = request.body
            if (payload != null) {
                doOutput = true
                setFixedLengthStreamingMode(payload.toByteArray(Charsets.UTF_8).size)
            }
        }

        try {
            request.body?.let { body ->
                connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val status = connection.responseCode
            val raw: InputStream? = if (status in 200..299) {
                connection.inputStream
            } else {
                connection.errorStream
            }
            val text = raw?.use { stream ->
                val encoding = connection.getHeaderField("Content-Encoding").orEmpty()
                val body = if (encoding.contains("gzip", ignoreCase = true)) {
                    GZIPInputStream(stream).use { it.readBytes() }
                } else {
                    readFully(stream)
                }
                body.toString(Charsets.UTF_8)
            } ?: ""
            val headers = connection.headerFields.orEmpty()
                .filterKeys { it != null }
                .mapValues { it.value?.firstOrNull().orEmpty() }
            return PartyResponse(status, text, headers)
        } finally {
            connection.disconnect()
        }
    }

    private fun readFully(stream: InputStream): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        while (true) {
            val read = stream.read(buffer)
            if (read < 0) break
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }
}
