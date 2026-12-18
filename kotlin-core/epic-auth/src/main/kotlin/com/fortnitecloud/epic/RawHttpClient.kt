/**
 * A small HTTP/1.1 client that writes the request bytes this project expects.
 *
 * An ordinary Kotlin or Java HTTP library adds its own `User-Agent`, chooses its own header
 * order and may use HTTP/2. Epic's sign-in is compared with Python's `requests` calls, so this
 * client writes exactly the given header lines in the given order, sends the given body bytes,
 * and handles redirects, gzip and the two timeouts the same way `requests` does.
 */
package com.fortnitecloud.epic

import java.io.BufferedInputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI
import java.nio.charset.Charset
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.zip.GZIPInputStream
import java.util.zip.Inflater
import java.util.zip.InflaterInputStream
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/** Base class for the request failures the Python code catches as `requests.RequestException`. */
open class EpicHttpException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** `requests.exceptions.InvalidSchema`: the URL's scheme has no adapter. */
class EpicInvalidSchema(message: String) : EpicHttpException(message)

/** `requests.exceptions.TooManyRedirects`. */
class EpicTooManyRedirects(message: String) : EpicHttpException(message)

/** A connection, TLS or malformed-response failure. */
class EpicNetworkError(message: String, cause: Throwable? = null) : EpicHttpException(message, cause)

private fun readLimited(input: InputStream, limit: Int): ByteArray {
    val out = ByteArrayOutputStream()
    val buffer = ByteArray(8 * 1024)
    while (true) {
        val count = input.read(buffer)
        if (count < 0) break
        if (out.size().toLong() + count > limit.toLong()) {
            throw EpicNetworkError("response body is too large")
        }
        out.write(buffer, 0, count)
    }
    return out.toByteArray()
}

/** One HTTP response, with the body already decompressed the way `requests` does it. */
class RawResponse(
    val status: Int,
    val headers: List<Pair<String, String>>,
    rawBody: ByteArray,
) {
    private val encoding = header("Content-Encoding")

    val body: ByteArray = decode(rawBody, encoding)

    fun header(name: String): String? =
        headers.lastOrNull { it.first.equals(name, ignoreCase = true) }?.second

    fun text(): String = String(body, charset())

    private fun charset(): Charset {
        val contentType = header("Content-Type") ?: return StandardCharsets.UTF_8
        val marker = contentType.indexOf("charset", ignoreCase = true)
        if (marker < 0) return StandardCharsets.UTF_8
        val equals = contentType.indexOf('=', marker)
        if (equals < 0) return StandardCharsets.UTF_8
        val name = contentType.substring(equals + 1).trim().trim('"').substringBefore(';').trim()
        return try {
            if (name.isEmpty()) StandardCharsets.UTF_8 else Charset.forName(name)
        } catch (error: Exception) {
            StandardCharsets.UTF_8
        }
    }

    private fun decode(raw: ByteArray, contentEncoding: String?): ByteArray {
        if (contentEncoding.isNullOrBlank()) return raw
        var out = raw
        val encodings = contentEncoding.split(',').map { it.trim().lowercase(Locale.ROOT) }.filter { it.isNotEmpty() }
        for (encoding in encodings.asReversed()) {
            out = when (encoding) {
                "gzip", "x-gzip" -> try {
                    GZIPInputStream(ByteArrayInputStream(out)).use {
                        readLimited(it, RawHttpClient.MAX_REPLY_BYTES)
                    }
                } catch (error: EpicNetworkError) {
                    throw error
                } catch (error: Exception) {
                    throw EpicNetworkError("The reply could not be decompressed.", error)
                }
                "deflate" -> inflate(out)
                else -> out
            }
        }
        return out
    }

    private fun inflate(raw: ByteArray): ByteArray {
        val firstError = try {
            return InflaterInputStream(ByteArrayInputStream(raw)).use {
                readLimited(it, RawHttpClient.MAX_REPLY_BYTES)
            }
        } catch (error: EpicNetworkError) {
            throw error
        } catch (error: Exception) {
            error
        }
        // Some servers send raw deflate without the zlib wrapper.
        val inflater = Inflater(true)
        try {
            inflater.setInput(raw)
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (!inflater.finished()) {
                val n = inflater.inflate(buffer)
                if (n > 0) {
                    if (out.size().toLong() + n > RawHttpClient.MAX_REPLY_BYTES.toLong()) {
                        throw EpicNetworkError("response body is too large")
                    }
                    out.write(buffer, 0, n)
                } else if (inflater.needsInput() || inflater.needsDictionary()) {
                    break
                }
            }
            if (!inflater.finished()) throw EpicNetworkError("The reply could not be decompressed.", firstError)
            return out.toByteArray()
        } catch (error: EpicNetworkError) {
            throw error
        } catch (second: Exception) {
            throw EpicNetworkError("The reply could not be decompressed.", firstError)
        } finally {
            inflater.end()
        }
    }
}

object RawHttpClient {
    /** `requests` timeout `(5, 10)`: five seconds to connect, ten seconds for each read. */
    const val CONNECT_TIMEOUT_MS = 5_000
    const val READ_TIMEOUT_MS = 10_000

    /** `requests` stops after 30 redirects. */
    const val MAX_REDIRECTS = 30

    /** Largest reply body this client will read or decompress, in bytes (16 MiB). */
    const val MAX_REPLY_BYTES = 16 * 1024 * 1024

    /** Largest status line, response header line or chunk-size line, in bytes. */
    const val MAX_LINE_BYTES = 16 * 1024

    /** Largest number of response header lines this client will read. */
    const val MAX_HEADER_COUNT = 100

    /** Largest number of chunk trailer lines this client will read. */
    const val MAX_TRAILER_COUNT = 100

    fun request(
        method: String,
        url: String,
        headers: LinkedHashMap<String, String>,
        body: ByteArray?,
    ): RawResponse = request(method, url, headers, body, ::sendOnce)

    internal fun request(
        method: String,
        url: String,
        headers: LinkedHashMap<String, String>,
        body: ByteArray?,
        send: (String, String, LinkedHashMap<String, String>, ByteArray?) -> RawResponse,
    ): RawResponse {
        var currentUrl = url
        var currentMethod = method
        var currentBody = body
        val currentHeaders = LinkedHashMap(headers)
        var redirects = 0

        while (true) {
            val response = send(currentMethod, currentUrl, currentHeaders, currentBody)
            if (response.status !in REDIRECTS) return response
            val location = response.header("Location")
            if (location.isNullOrEmpty()) return response

            redirects++
            if (redirects > MAX_REDIRECTS) throw EpicTooManyRedirects("Exceeded 30 redirects.")
            val next = resolve(currentUrl, location)
            val oldScheme = PyText.urlParse(currentUrl).scheme.lowercase(Locale.ROOT)
            val scheme = PyText.urlParse(next).scheme.lowercase(Locale.ROOT)
            if (oldScheme == "https" && scheme != "https") {
                throw EpicNetworkError(
                    "Refusing redirect from HTTPS to ${scheme.ifBlank { "no scheme" }}.",
                )
            }
            if (scheme != "http" && scheme != "https") {
                throw EpicInvalidSchema("No connection adapters were found for ${pythonRepr(next)}")
            }

            val toGet = when (response.status) {
                303, 302 -> currentMethod != "HEAD"
                301 -> currentMethod == "POST"
                else -> false
            }
            if (toGet) {
                currentMethod = "GET"
                currentBody = null
            }
            if (currentBody == null) {
                currentHeaders.remove("Content-Length")
                currentHeaders.remove("Content-Type")
                currentHeaders.remove("Transfer-Encoding")
            }
            if (!sameOrigin(currentUrl, next)) {
                currentHeaders.remove("Authorization")
            }
            currentUrl = next
        }
    }

    private val REDIRECTS = setOf(301, 302, 303, 307, 308)

    private fun sameOrigin(oldUrl: String, newUrl: String): Boolean {
        val old = PyText.urlParse(oldUrl)
        val new = PyText.urlParse(newUrl)
        if (old.hostname != new.hostname) return false
        val oldPort = effectivePort(oldUrl)
        val newPort = effectivePort(newUrl)
        if (old.scheme == "http" && new.scheme == "https" &&
            oldPort in listOf(80, -1) && newPort in listOf(443, -1)
        ) {
            return true
        }
        return old.scheme == new.scheme && oldPort == newPort
    }

    private fun resolve(base: String, location: String): String = try {
        URI(base).resolve(location).toString()
    } catch (error: Exception) {
        location
    }

    internal fun sendOnce(
        method: String,
        url: String,
        headers: LinkedHashMap<String, String>,
        body: ByteArray?,
    ): RawResponse {
        val parsed = PyText.urlParse(url)
        val scheme = parsed.scheme.lowercase(Locale.ROOT)
        if (scheme != "http" && scheme != "https") {
            throw EpicInvalidSchema("No connection adapters were found for ${pythonRepr(url)}")
        }
        val host = parsed.hostname ?: throw EpicNetworkError("Invalid URL ${pythonRepr(url)}: No host supplied")
        val port = portOf(url).let { if (it < 0) defaultPort(scheme) else it }

        val target = buildString {
            append(if (parsed.path.isEmpty()) "/" else parsed.path)
            if (parsed.query.isNotEmpty()) append('?').append(parsed.query)
        }
        val hostHeader = if (port == defaultPort(scheme)) {
            if (':' in host) "[$host]" else host
        } else {
            if (':' in host) "[$host]:$port" else "$host:$port"
        }

        val head = StringBuilder()
        head.append(method).append(' ').append(target).append(" HTTP/1.1\r\n")
        head.append("Host: ").append(hostHeader).append("\r\n")
        for ((name, value) in headers) {
            head.append(name).append(": ").append(value).append("\r\n")
        }
        if (body != null && headers.keys.none { it.equals("Content-Length", ignoreCase = true) }) {
            head.append("Content-Length: ").append(body.size).append("\r\n")
        }
        head.append("\r\n")

        val socket = connect(host, port, scheme)
        try {
            val out = socket.getOutputStream()
            out.write(head.toString().toByteArray(StandardCharsets.ISO_8859_1))
            if (body != null) out.write(body)
            out.flush()

            val input = BufferedInputStream(socket.getInputStream())
            val statusLine = readLine(input, MAX_LINE_BYTES, "status line")
                ?: throw EpicNetworkError("empty response from $host")
            val status = parseStatus(statusLine)
            val responseHeaders = mutableListOf<Pair<String, String>>()
            var headerCount = 0
            while (true) {
                val line = readLine(input, MAX_LINE_BYTES, "response header line") ?: break
                if (line.isEmpty()) break
                headerCount += 1
                if (headerCount > MAX_HEADER_COUNT) {
                    throw EpicNetworkError("too many response headers")
                }
                val colon = line.indexOf(':')
                if (colon < 0) continue
                responseHeaders.add(line.substring(0, colon).trim() to line.substring(colon + 1).trim())
            }
            val rawBody = readBody(input, method, status, responseHeaders)
            return RawResponse(status, responseHeaders, rawBody)
        } catch (error: EpicHttpException) {
            throw error
        } catch (error: Exception) {
            throw EpicNetworkError(error.message ?: "the request failed", error)
        } finally {
            try {
                socket.close()
            } catch (_: Exception) {
                // A closed socket at this point changes nothing.
            }
        }
    }

    private fun connect(host: String, port: Int, scheme: String): Socket {
        val addresses = try {
            InetAddress.getAllByName(host)
        } catch (error: Exception) {
            throw EpicNetworkError(error.message ?: "could not resolve $host", error)
        }
        val ordered = addresses.filterIsInstance<Inet4Address>() +
            addresses.filterNot { it is Inet4Address }
        var last: Exception? = null
        for (address in ordered) {
            val socket = Socket()
            try {
                socket.connect(InetSocketAddress(address, port), CONNECT_TIMEOUT_MS)
                if (scheme == "https") {
                    val factory = SSLSocketFactory.getDefault() as SSLSocketFactory
                    val ssl = factory.createSocket(socket, host, port, true) as SSLSocket
                    val parameters = ssl.sslParameters
                    parameters.endpointIdentificationAlgorithm = "HTTPS"
                    ssl.sslParameters = parameters
                    ssl.soTimeout = READ_TIMEOUT_MS
                    ssl.startHandshake()
                    return ssl
                }
                socket.soTimeout = READ_TIMEOUT_MS
                return socket
            } catch (error: Exception) {
                last = error
                try {
                    socket.close()
                } catch (_: Exception) {
                    // Try the next address.
                }
            }
        }
        throw EpicNetworkError("could not connect to $host:$port", last)
    }

    private fun parseStatus(line: String): Int {
        val parts = line.trim().split(Regex("\\s+"))
        if (parts.size < 2) throw EpicNetworkError("bad status line: $line")
        return parts[1].toIntOrNull() ?: throw EpicNetworkError("bad status line: $line")
    }

    private fun readBody(
        input: InputStream,
        method: String,
        status: Int,
        headers: List<Pair<String, String>>,
    ): ByteArray {
        if (method == "HEAD" || status == 204 || status == 304) return ByteArray(0)
        val transfer = headers.lastOrNull { it.first.equals("Transfer-Encoding", ignoreCase = true) }?.second
        if (transfer != null && transfer.contains("chunked", ignoreCase = true)) {
            return readChunked(input)
        }
        val length = headers.lastOrNull { it.first.equals("Content-Length", ignoreCase = true) }?.second
            ?.trim()?.toLongOrNull()
        if (length != null) {
            if (length < 0) throw EpicNetworkError("bad Content-Length")
            if (length > MAX_REPLY_BYTES.toLong()) {
                throw EpicNetworkError("response body is too large")
            }
            return readExactly(input, length.toInt())
        }
        return readLimited(input, MAX_REPLY_BYTES)
    }

    private fun readChunked(input: InputStream): ByteArray {
        val out = ByteArrayOutputStream()
        while (true) {
            val line = readLine(input, MAX_LINE_BYTES, "chunk size line") ?: break
            val sizeText = line.substringBefore(';').trim()
            val size = sizeText.toLongOrNull(16) ?: throw EpicNetworkError("bad chunk size")
            if (size < 0) throw EpicNetworkError("bad chunk size")
            if (size == 0L) {
                var trailerCount = 0
                while (true) {
                    val trailer = readLine(input, MAX_LINE_BYTES, "chunk trailer line") ?: break
                    if (trailer.isEmpty()) break
                    trailerCount += 1
                    if (trailerCount > MAX_TRAILER_COUNT) {
                        throw EpicNetworkError("too many chunk trailers")
                    }
                }
                break
            }
            if (size > MAX_REPLY_BYTES.toLong() ||
                out.size().toLong() + size > MAX_REPLY_BYTES.toLong()
            ) {
                throw EpicNetworkError("response body is too large")
            }
            out.write(readExactly(input, size.toInt()))
            readLine(input, MAX_LINE_BYTES, "chunk line")
        }
        return out.toByteArray()
    }

    private fun readExactly(input: InputStream, size: Int): ByteArray {
        if (size < 0 || size > MAX_REPLY_BYTES) {
            throw EpicNetworkError("response body is too large")
        }
        val out = ByteArray(size)
        var read = 0
        while (read < size) {
            val n = input.read(out, read, size - read)
            if (n < 0) throw EpicNetworkError("the response ended early")
            read += n
        }
        return out
    }

    private fun readLine(input: InputStream, limit: Int, what: String): String? {
        val out = ByteArrayOutputStream()
        while (true) {
            val value = input.read()
            if (value < 0) return if (out.size() == 0) null else String(out.toByteArray(), StandardCharsets.ISO_8859_1)
            if (value == '\n'.code) {
                val bytes = out.toByteArray()
                val end = if (bytes.isNotEmpty() && bytes.last() == '\r'.code.toByte()) bytes.size - 1 else bytes.size
                return String(bytes, 0, end, StandardCharsets.ISO_8859_1)
            }
            if (out.size() >= limit) throw EpicNetworkError("$what is too long")
            out.write(value)
        }
    }

    private fun portOf(url: String): Int {
        val text = url
        val schemeEnd = text.indexOf("://")
        if (schemeEnd < 0) return -1
        val authorityStart = schemeEnd + 3
        var authorityEnd = text.length
        for (mark in charArrayOf('/', '?', '#')) {
            val found = text.indexOf(mark, authorityStart)
            if (found in 0 until authorityEnd) authorityEnd = found
        }
        val authority = text.substring(authorityStart, authorityEnd)
        val hostPort = authority.substringAfterLast('@')
        val portText = if (hostPort.startsWith("[")) {
            hostPort.substringAfter(']').removePrefix(":")
        } else {
            if (':' in hostPort) hostPort.substringAfterLast(':') else ""
        }
        return portText.toIntOrNull() ?: -1
    }

    private fun effectivePort(url: String): Int {
        val port = portOf(url)
        if (port >= 0) return port
        return defaultPort(PyText.urlParse(url).scheme)
    }

    private fun defaultPort(scheme: String): Int = if (scheme == "https") 443 else 80

    private fun pythonRepr(text: String): String {
        if ("'" !in text || "\"" in text) return "'" + text.replace("\\", "\\\\").replace("'", "\\'") + "'"
        return "\"" + text.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
    }
}
