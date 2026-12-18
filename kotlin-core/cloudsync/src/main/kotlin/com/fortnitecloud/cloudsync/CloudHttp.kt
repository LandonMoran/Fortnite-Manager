/**
 * A small HTTP/1.1 client that writes the same bytes Python's `requests` writes.
 *
 * `requests` and OkHttp disagree on the default `User-Agent`, on header order and on
 * `Accept-Encoding`, so the port cannot use either one unchanged. This client writes the
 * request head itself (Host, User-Agent, Accept-Encoding, Accept, Connection, then the
 * caller's headers, then Content-Length), follows redirects like `requests`, and decodes
 * gzip and deflate bodies.
 *
 * It keeps the connection behaviour the Python module gets from `requests`: one request per
 * connection is allowed, but the request still says `Connection: keep-alive`.
 */
package com.fortnitecloud.cloudsync

import com.fortnitecloud.epic.PYTHON_REQUESTS_USER_AGENT

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.Socket
import java.net.URI
import java.nio.charset.Charset
import java.util.Locale
import java.util.zip.GZIPInputStream
import java.util.zip.Inflater
import java.util.zip.InflaterInputStream
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/** The Python module's `_REQUEST_TIMEOUT = (5, 10)`. */
const val CONNECT_TIMEOUT_MILLIS: Int = 5_000
const val READ_TIMEOUT_MILLIS: Int = 10_000

/** The largest reply the cloud client will read, in bytes (16 MiB). */
const val MAX_REPLY_BYTES: Int = 16 * 1024 * 1024

/** Largest number of response header lines this client will read. */
const val MAX_HEADER_COUNT: Int = 100

/** Largest number of chunk trailer lines this client will read. */
const val MAX_TRAILER_COUNT: Int = 100

/** One plain sentence for a reply over [MAX_REPLY_BYTES]. */
const val REPLY_TOO_LARGE: String = "The reply from Epic was too large to read."

/** One plain sentence for a reply whose gzip or deflate body cannot be read. */
const val REPLY_DECOMPRESS_FAILED: String = "The reply from Epic could not be decompressed."

// The User-Agent is epic-auth's PYTHON_REQUESTS_USER_AGENT: one place for the whole port.

class CloudHttpResponse(
    val status: Int,
    val reason: String,
    val headers: List<Pair<String, String>>,
    val body: ByteArray,
    /** The URL of the last request in the redirect chain, as `requests` reports it. */
    val url: String,
) {
    fun header(name: String): String? =
        headers.firstOrNull { it.first.equals(name, ignoreCase = true) }?.second

    /** `response.text`: the body decoded with the charset the Content-Type gives. */
    val text: String
        get() {
            val contentType = header("Content-Type") ?: return String(body, Charsets.UTF_8)
            val charsetName = Regex("""charset\s*=\s*["']?([^"';\s]+)""", RegexOption.IGNORE_CASE)
                .find(contentType)?.groupValues?.get(1)
            val charset = try {
                if (charsetName != null) Charset.forName(charsetName) else Charsets.UTF_8
            } catch (_: Exception) {
                Charsets.UTF_8
            }
            return String(body, charset)
        }

    /** `response.raise_for_status()`: raises for 4xx and 5xx with requests' message. */
    fun raiseForStatus() {
        if (status in 400..599) throw CloudHttpStatusException(this)
    }
}

/** Base for the transport failures the Python module catches as `requests.RequestException`. */
open class CloudRequestException(message: String) : Exception(message)

/** A connect, send or receive failure. The text cannot match requests' text exactly. */
class CloudConnectionError(
    message: String,
    /** True for a connect, read or closed-socket failure that one later try can mend. */
    val transient: Boolean = true,
) : CloudRequestException(message)

/** `requests.exceptions.HTTPError` from `raise_for_status`. */
class CloudHttpStatusException(val response: CloudHttpResponse) : CloudRequestException(
    "${response.status} ${if (response.status >= 500) "Server" else "Client"} Error: " +
        "${response.reason} for url: ${response.url}",
)

class CloudTooManyRedirectsException : CloudRequestException("Exceeded 30 redirects.")

/**
 * Resolves one redirect target and refuses an HTTPS to non-HTTPS downgrade.
 * A downgraded 307/308 would resend the write body over plain http://.
 */
internal fun resolveCloudRedirect(oldUri: URI, location: String): URI {
    val nextUri = try {
        oldUri.resolve(location)
    } catch (exc: Exception) {
        throw CloudConnectionError(
            "Invalid redirect URL $location: ${exc.message}",
            transient = false,
        )
    }
    val oldScheme = oldUri.scheme ?: ""
    val nextScheme = nextUri.scheme ?: ""
    if (oldScheme.equals("https", ignoreCase = true) &&
        !nextScheme.equals("https", ignoreCase = true)
    ) {
        throw CloudConnectionError(
            "Refusing redirect from HTTPS to ${nextScheme.ifBlank { "no scheme" }}.",
            transient = false,
        )
    }
    return nextUri
}

class CloudHttpClient(
    val userAgent: String = PYTHON_REQUESTS_USER_AGENT,
    val connectTimeoutMillis: Int = CONNECT_TIMEOUT_MILLIS,
    val readTimeoutMillis: Int = READ_TIMEOUT_MILLIS,
    val maxReplyBytes: Int = MAX_REPLY_BYTES,
) {
    fun get(url: String, headers: Map<String, String>): CloudHttpResponse =
        request("GET", url, headers, null)

    fun put(url: String, headers: Map<String, String>, body: ByteArray): CloudHttpResponse =
        request("PUT", url, headers, body)

    fun post(url: String, headers: Map<String, String>, body: ByteArray): CloudHttpResponse =
        request("POST", url, headers, body)

    fun delete(url: String, headers: Map<String, String>): CloudHttpResponse =
        request("DELETE", url, headers, null)

    /**
     * Sends one request and follows redirects the way `requests` does: 301 turns POST into GET,
     * 302 and 303 turn every method but HEAD into GET, 307 and 308 keep the method and body, and
     * the Authorization header is dropped when the host changes.
     */
    fun request(
        method: String,
        url: String,
        headers: Map<String, String>,
        body: ByteArray?,
        followRedirects: Boolean = true,
    ): CloudHttpResponse {
        var currentMethod = method.uppercase(Locale.ROOT)
        var currentUrl = url
        var currentHeaders = LinkedHashMap(headers)
        var currentBody = body
        var redirects = 0

        while (true) {
            val response = sendOnce(currentMethod, currentUrl, currentHeaders, currentBody)
            val location = response.header("Location")
            if (!followRedirects || location == null ||
                response.status !in setOf(301, 302, 303, 307, 308)
            ) {
                return response
            }
            redirects += 1
            if (redirects > 30) throw CloudTooManyRedirectsException()

            val oldUri = try {
                URI(currentUrl)
            } catch (exc: Exception) {
                throw CloudConnectionError(
                    "Invalid URL $currentUrl: ${exc.message}",
                    transient = false,
                )
            }
            val nextUri = resolveCloudRedirect(oldUri, location)
            val nextUrl = nextUri.toString()
            val nextHost = nextUri.host ?: ""
            val oldHost = oldUri.host ?: ""
            val nextPort = effectivePort(nextUri)
            val oldPort = effectivePort(oldUri)
            val nextScheme = nextUri.scheme ?: ""
            val oldScheme = oldUri.scheme ?: ""

            val rewriteToGet = when (response.status) {
                303, 302 -> currentMethod != "HEAD"
                301 -> currentMethod == "POST"
                else -> false
            }
            if (rewriteToGet) {
                currentMethod = "GET"
                currentBody = null
                currentHeaders.remove("Content-Length")
                currentHeaders.remove("Content-Type")
                currentHeaders.remove("Transfer-Encoding")
            }
            if (!nextHost.equals(oldHost, ignoreCase = true) || nextPort != oldPort ||
                !nextScheme.equals(oldScheme, ignoreCase = true)
            ) {
                currentHeaders.remove("Authorization")
            }
            currentUrl = nextUrl
        }
    }

    private fun effectivePort(uri: URI): Int = when {
        uri.port != -1 -> uri.port
        uri.scheme.equals("https", ignoreCase = true) -> 443
        else -> 80
    }

    private fun sendOnce(
        method: String,
        url: String,
        headers: Map<String, String>,
        body: ByteArray?,
    ): CloudHttpResponse {
        val uri = try {
            URI(url)
        } catch (exc: Exception) {
            throw CloudConnectionError("Invalid URL $url: $exc", transient = false)
        }
        val host = uri.host ?: throw CloudConnectionError("Invalid URL $url: no host", transient = false)
        val https = uri.scheme.equals("https", ignoreCase = true)
        val port = effectivePort(uri)
        val target = buildString {
            append(uri.rawPath?.ifEmpty { "/" } ?: "/")
            val query = uri.rawQuery
            if (query != null) append('?').append(query)
        }

        val requestHead = buildString {
            append(method).append(' ').append(target).append(" HTTP/1.1\r\n")
            append("Host: ").append(hostHeader(host, port, https)).append("\r\n")
            append("User-Agent: ").append(userAgent).append("\r\n")
            append("Accept-Encoding: gzip, deflate\r\n")
            append("Accept: */*\r\n")
            append("Connection: keep-alive\r\n")
            for ((name, value) in headers) {
                append(name).append(": ").append(value).append("\r\n")
            }
            // requests always sends a length for a method that can carry a body, even when the
            // body is empty: a DELETE has `Content-Length: 0`, a GET and a HEAD do not.
            if (body != null) {
                append("Content-Length: ").append(body.size).append("\r\n")
            } else if (method != "GET" && method != "HEAD") {
                append("Content-Length: 0\r\n")
            }
            append("\r\n")
        }.toByteArray(Charsets.ISO_8859_1)

        val socket = openSocket(uri, host, port, https)
        try {
            val output = socket.getOutputStream()
            output.write(requestHead)
            if (body != null) output.write(body)
            output.flush()

            val input = BufferedInputStream(socket.getInputStream())
            val statusLine = readLine(input) ?: throw CloudConnectionError(
                "Remote end closed connection without response",
            )
            val status = parseStatus(statusLine)
            val reason = statusLine.split(' ', limit = 3).getOrNull(2)?.trim() ?: ""
            val responseHeaders = readHeaders(input)
            val rawBody = readBody(input, status, responseHeaders, maxReplyBytes)
            val decoded = decodeContent(rawBody, responseHeaders, maxReplyBytes)
            return CloudHttpResponse(status, reason, responseHeaders, decoded, url)
        } catch (exc: CloudRequestException) {
            throw exc
        } catch (exc: IOException) {
            throw CloudConnectionError(describe(exc))
        } finally {
            try {
                socket.close()
            } catch (_: IOException) {
            }
        }
    }

    /**
     * Open the connection the phone's proxy settings ask for. A selected proxy is
     * used for the connection; the origin request bytes stay exactly the same.
     */
    private fun openSocket(uri: URI, host: String, port: Int, https: Boolean): Socket {
        val proxies = try {
            ProxySelector.getDefault()?.select(uri)?.filterNotNull() ?: emptyList()
        } catch (_: Exception) {
            emptyList()
        }
        if (proxies.isEmpty()) return openDirectSocket(host, port, https)
        var lastError: Exception? = null
        for (proxy in proxies) {
            try {
                return openProxiedSocket(proxy, host, port, https)
            } catch (exc: Exception) {
                lastError = exc
            }
        }
        throw when (lastError) {
            is CloudRequestException -> lastError
            is IOException -> CloudConnectionError(describe(lastError))
            else -> CloudConnectionError("The phone's proxy could not be reached.")
        }
    }

    private fun openDirectSocket(host: String, port: Int, https: Boolean): Socket {
        val addresses = try {
            InetAddress.getAllByName(host).sortedBy { if (it is Inet4Address) 0 else 1 }
        } catch (exc: IOException) {
            throw CloudConnectionError(describe(exc))
        }
        var lastError: IOException? = null
        for (address in addresses) {
            val raw = Socket()
            try {
                raw.connect(InetSocketAddress(address, port), connectTimeoutMillis)
                raw.soTimeout = readTimeoutMillis
                return maybeTls(raw, host, port, https)
            } catch (exc: IOException) {
                lastError = exc
                try {
                    raw.close()
                } catch (_: IOException) {
                }
            }
        }
        throw CloudConnectionError(
            describe(lastError ?: IOException("no address for $host")),
        )
    }

    private fun openProxiedSocket(proxy: Proxy, host: String, port: Int, https: Boolean): Socket {
        if (proxy.type() == Proxy.Type.DIRECT) return openDirectSocket(host, port, https)
        if (proxy.type() == Proxy.Type.SOCKS) {
            val raw = Socket(proxy)
            try {
                raw.connect(InetSocketAddress(host, port), connectTimeoutMillis)
                raw.soTimeout = readTimeoutMillis
                return maybeTls(raw, host, port, https)
            } catch (exc: Exception) {
                try {
                    raw.close()
                } catch (_: IOException) {
                }
                throw exc
            }
        }

        // An HTTP proxy gets a CONNECT tunnel. After it answers 200, the origin
        // request is written byte for byte as it is on a direct connection.
        val address = proxy.address() as? InetSocketAddress
            ?: throw CloudConnectionError("The phone's proxy has no address.")
        val raw = Socket()
        try {
            val proxyAddress = if (address.isUnresolved) {
                InetSocketAddress(address.hostString, address.port)
            } else {
                address
            }
            raw.connect(proxyAddress, connectTimeoutMillis)
            raw.soTimeout = readTimeoutMillis
            val shownHost = if (host.contains(':')) "[$host]" else host
            val authority = shownHost + ":" + port
            val connect = "CONNECT " + authority + " HTTP/1.1\r\n" +
                "Host: " + authority + "\r\n\r\n"
            val out = raw.getOutputStream()
            out.write(connect.toByteArray(Charsets.ISO_8859_1))
            out.flush()
            val input = raw.getInputStream()
            val statusLine = readLine(input)
                ?: throw CloudConnectionError("The proxy closed the connection without an answer.")
            val status = parseStatus(statusLine)
            readHeaders(input)
            if (status !in 200..299) {
                throw CloudConnectionError(
                    "The proxy refused the connection with HTTP $status.",
                    transient = false,
                )
            }
            return maybeTls(raw, host, port, https)
        } catch (exc: Exception) {
            try {
                raw.close()
            } catch (_: IOException) {
            }
            throw exc
        }
    }

    private fun maybeTls(raw: Socket, host: String, port: Int, https: Boolean): Socket {
        if (!https) return raw
        val ssl = (SSLSocketFactory.getDefault() as SSLSocketFactory)
            .createSocket(raw, host, port, true) as SSLSocket
        val params = ssl.sslParameters
        params.endpointIdentificationAlgorithm = "HTTPS"
        ssl.sslParameters = params
        ssl.startHandshake()
        return ssl
    }

    private fun hostHeader(host: String, port: Int, https: Boolean): String {
        val defaultPort = if (https) 443 else 80
        val shownHost = if (host.contains(':')) "[$host]" else host
        return if (port == defaultPort) shownHost else "$shownHost:$port"
    }

    private fun parseStatus(line: String): Int {
        val parts = line.trim().split(' ', limit = 3)
        if (parts.size < 2 || !parts[0].startsWith("HTTP/")) {
            throw CloudConnectionError("Bad status line: $line", transient = false)
        }
        return parts[1].toIntOrNull()
            ?: throw CloudConnectionError("Bad status line: $line", transient = false)
    }

    private fun readLine(input: InputStream): String? {
        val out = ByteArrayOutputStream()
        var previous = -1
        while (true) {
            val value = input.read()
            if (value == -1) {
                if (out.size() == 0) return null
                break
            }
            if (previous == '\r'.code && value == '\n'.code) {
                val bytes = out.toByteArray()
                return String(bytes, 0, bytes.size - 1, Charsets.ISO_8859_1)
            }
            out.write(value)
            previous = value
            if (out.size() > 64 * 1024) {
                throw CloudConnectionError("Response line too long", transient = false)
            }
        }
        return String(out.toByteArray(), Charsets.ISO_8859_1)
    }

    private fun readHeaders(input: InputStream): List<Pair<String, String>> {
        val headers = mutableListOf<Pair<String, String>>()
        var headerCount = 0
        while (true) {
            val line = readLine(input) ?: throw EOFException("Connection closed in the headers")
            if (line.isEmpty()) return headers
            headerCount += 1
            if (headerCount > MAX_HEADER_COUNT) {
                throw CloudConnectionError("too many response headers", transient = false)
            }
            if (line[0] == ' ' || line[0] == '\t') {
                if (headers.isNotEmpty()) {
                    val last = headers.removeAt(headers.size - 1)
                    headers.add(last.first to (last.second + " " + line.trim()))
                }
                continue
            }
            val separator = line.indexOf(':')
            if (separator <= 0) continue
            headers.add(line.substring(0, separator).trim() to line.substring(separator + 1).trim())
        }
    }

    private fun readBody(
        input: InputStream,
        status: Int,
        headers: List<Pair<String, String>>,
        limit: Int,
    ): ByteArray {
        if (status == 204 || status == 304) return ByteArray(0)
        val transferEncoding = headers.firstOrNull {
            it.first.equals("Transfer-Encoding", ignoreCase = true)
        }?.second?.lowercase(Locale.ROOT)
        if (transferEncoding != null && transferEncoding.contains("chunked")) {
            return readChunked(input, limit)
        }
        val lengthText = headers.firstOrNull {
            it.first.equals("Content-Length", ignoreCase = true)
        }?.second
        if (lengthText != null) {
            val length = lengthText.toLongOrNull()
                ?: throw CloudConnectionError("Bad Content-Length: $lengthText", transient = false)
            if (length < 0L) {
                throw CloudConnectionError("Bad Content-Length: $lengthText", transient = false)
            }
            if (length > limit.toLong()) throw CloudConnectionError(REPLY_TOO_LARGE, transient = false)
            return readExactly(input, length)
        }
        return readLimited(input, limit)
    }

    private fun readLimited(input: InputStream, limit: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        while (true) {
            val read = input.read(buffer)
            if (read == -1) break
            if (out.size().toLong() + read > limit.toLong()) {
                throw CloudConnectionError(REPLY_TOO_LARGE, transient = false)
            }
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }

    private fun readExactly(input: InputStream, length: Long): ByteArray {
        if (length == 0L) return ByteArray(0)
        if (length > Int.MAX_VALUE) throw CloudConnectionError(REPLY_TOO_LARGE, transient = false)
        val buffer = ByteArray(length.toInt())
        var offset = 0
        while (offset < buffer.size) {
            val read = input.read(buffer, offset, buffer.size - offset)
            if (read == -1) throw CloudConnectionError(
                "Connection broken: incomplete read of the response body",
            )
            offset += read
        }
        return buffer
    }

    private fun readChunked(input: InputStream, limit: Int): ByteArray {
        val out = ByteArrayOutputStream()
        while (true) {
            val sizeLine = readLine(input) ?: throw CloudConnectionError("Closed in a chunk")
            val sizeText = sizeLine.substringBefore(';').trim()
            val size = sizeText.toLongOrNull(16)
                ?: throw CloudConnectionError("Bad chunk size: $sizeLine", transient = false)
            if (size < 0L) {
                throw CloudConnectionError("Bad chunk size: $sizeLine", transient = false)
            }
            if (size == 0L) {
                var trailerCount = 0
                while (true) {
                    val trailer = readLine(input) ?: break
                    if (trailer.isEmpty()) break
                    trailerCount += 1
                    if (trailerCount > MAX_TRAILER_COUNT) {
                        throw CloudConnectionError("too many chunk trailers", transient = false)
                    }
                }
                return out.toByteArray()
            }
            if (out.size().toLong() + size > limit.toLong()) {
                throw CloudConnectionError(REPLY_TOO_LARGE, transient = false)
            }
            out.write(readExactly(input, size))
            readLine(input)
        }
    }

    private fun decodeContent(
        raw: ByteArray,
        headers: List<Pair<String, String>>,
        limit: Int,
    ): ByteArray {
        val encoding = headers.filter {
            it.first.equals("Content-Encoding", ignoreCase = true)
        }.joinToString(",") { it.second.lowercase(Locale.ROOT) }
        return when {
            encoding.contains("gzip") -> try {
                GZIPInputStream(raw.inputStream()).use { readLimited(it, limit) }
            } catch (exc: CloudRequestException) {
                throw exc
            } catch (_: IOException) {
                throw CloudConnectionError(REPLY_DECOMPRESS_FAILED, transient = false)
            }
            encoding.contains("deflate") -> try {
                InflaterInputStream(raw.inputStream()).use { readLimited(it, limit) }
            } catch (exc: CloudRequestException) {
                throw exc
            } catch (_: IOException) {
                try {
                    InflaterInputStream(raw.inputStream(), Inflater(true)).use { readLimited(it, limit) }
                } catch (exc: CloudRequestException) {
                    throw exc
                } catch (_: IOException) {
                    throw CloudConnectionError(REPLY_DECOMPRESS_FAILED, transient = false)
                }
            }
            else -> raw
        }
    }

    private fun describe(exc: IOException): String =
        exc.javaClass.simpleName + ": " + (exc.message ?: "no detail")
}
