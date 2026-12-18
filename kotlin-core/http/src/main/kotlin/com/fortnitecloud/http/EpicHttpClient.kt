package com.fortnitecloud.http

import okhttp3.Dns
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.logging.HttpLoggingInterceptor
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.ConnectException
import java.net.Inet4Address
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.net.URI
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream

/**
 * The one HTTP client for every Epic request that can use OkHttp.
 *
 * One OkHttp base client, one timeout policy, one retry on a dropped call or a
 * 5xx, one redacted log and one 401 repair. Calls that must stay byte-identical
 * to Python's `requests` output (the raw cloud and sign-in transports) stay on
 * their old path; see the PR notes and `HttpPathsTest`.
 */
class EpicHttpClient internal constructor(
    val policy: TimeoutPolicy = TimeoutPolicy.DEFAULT,
    val maxReplyBytes: Int = MAX_REPLY_BYTES,
) {
    private val logging = HttpLoggingInterceptor { line -> HttpLog.write(line) }.apply {
        level = HttpLoggingInterceptor.Level.BASIC
        redactHeader("Authorization")
        redactHeader("Cookie")
    }

    /**
     * OkHttp adds `Accept-Encoding`, `User-Agent` and `Connection` on its own.
     * Most ported calls must not send a header the caller did not set, so the
     * defaults are removed at the wire when the call did not ask for them.
     */
    private val wireHeaders = Interceptor { chain ->
        val request = chain.request()
        val options = request.tag(WireOptions::class.java)
        if (options == null) {
            chain.proceed(request)
        } else {
            val builder = request.newBuilder()
            if (!options.callerAcceptEncoding && !options.requestedGzip) {
                builder.removeHeader("Accept-Encoding")
            }
            if (!options.callerUserAgent) builder.removeHeader("User-Agent")
            if (!options.callerConnection) builder.removeHeader("Connection")
            chain.proceed(builder.build())
        }
    }

    private val baseClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(policy.connectMs, TimeUnit.MILLISECONDS)
        .readTimeout(policy.readMs, TimeUnit.MILLISECONDS)
        .writeTimeout(policy.writeMs, TimeUnit.MILLISECONDS)
        .callTimeout(policy.callMs, TimeUnit.MILLISECONDS)
        // The one retry below is the client's only retry. OkHttp's own retry is off.
        .retryOnConnectionFailure(false)
        // The ported calls were proved on HTTP/1.1, with the caller's header order.
        .protocols(listOf(Protocol.HTTP_1_1))
        // A dead IPv6 path on a phone must not hide the IPv4 address, as in the
        // old raw clients. IPv4 addresses are tried first, then IPv6.
        .dns(object : Dns {
            override fun lookup(hostname: String): List<InetAddress> =
                InetAddress.getAllByName(hostname)
                    .sortedBy { if (it is Inet4Address) 0 else 1 }
        })
        .followRedirects(true)
        // Cross-scheme redirects are refused so a 307/308 write is never resent
        // over http:// after an https:// call.
        .followSslRedirects(false)
        .addInterceptor(logging)
        .addNetworkInterceptor(wireHeaders)
        .build()

    /** Discovery keeps its proved no-redirect rule; it shares the same pool and config. */
    private val noRedirectClient: OkHttpClient = baseClient.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    /**
     * Sends one request.
     *
     * A dropped read or a 5xx to GET or HEAD is tried once more, never in a
     * loop. A write (POST, PATCH, PUT, DELETE) is never sent twice: it may
     * already have taken effect on Epic's side. A 401 with [authRepair] renews
     * the token once, rebuilds the same request and sends it once more. Any
     * other failure is one [HttpFailure] sentence with the cause.
     */
    fun send(spec: HttpRequestSpec, authRepair: AuthRepair? = null): HttpResponseSpec {
        val first = execute(spec)
        if (authRepair == null || first.status != 401) return first
        val current = spec.headers.firstOrNull {
            it.first.equals(authRepair.headerName, ignoreCase = true)
        }?.second
        val renewed = runCatching { authRepair.renewToken() }.getOrNull()
            ?.takeIf { it.isNotBlank() }
        if (renewed == null) return first
        val nextValue = authRepair.prefix + renewed
        if (current == nextValue) return first
        HttpLog.info("${spec.method} ${Redactor.redactUrl(spec.url)} was refused with HTTP 401. Renewing the token once.")
        return execute(spec.withHeader(authRepair.headerName, nextValue))
    }

    private fun execute(spec: HttpRequestSpec): HttpResponseSpec {
        val safeToRetry = spec.method.equals("GET", ignoreCase = true) ||
            spec.method.equals("HEAD", ignoreCase = true)
        var attempt = 0
        while (true) {
            val call = buildClient(spec).newCall(buildRequest(spec))
            try {
                val response = call.execute()
                if (safeToRetry && response.code in 500..599 && attempt == 0) {
                    val code = response.code
                    response.close()
                    attempt += 1
                    HttpLog.warn("${spec.method} ${Redactor.redactUrl(spec.url)} answered HTTP $code. Trying once more.")
                    continue
                }
                return readResponse(response)
            } catch (failure: HttpFailure) {
                throw failure
            } catch (error: IOException) {
                if (safeToRetry && attempt == 0) {
                    attempt += 1
                    HttpLog.warn("${spec.method} ${Redactor.redactUrl(spec.url)} failed (${causeText(error)}). Trying once more.")
                    continue
                }
                throw HttpFailure(failureSentence(spec.url, error), error)
            }
        }
    }

    private fun buildClient(spec: HttpRequestSpec): OkHttpClient =
        if (spec.followRedirects) baseClient else noRedirectClient

    private fun buildRequest(spec: HttpRequestSpec): Request {
        val builder = Request.Builder().url(spec.url)
        val callerHasHost = spec.headers.any { it.first.equals("Host", ignoreCase = true) }
        if (!callerHasHost) {
            hostHeader(spec.url)?.let { builder.addHeader("Host", it) }
        }
        var callerEncoding = false
        var callerUserAgent = false
        var callerConnection = false
        for ((name, value) in spec.headers) {
            if (name.equals("Accept-Encoding", ignoreCase = true)) callerEncoding = true
            if (name.equals("User-Agent", ignoreCase = true)) callerUserAgent = true
            if (name.equals("Connection", ignoreCase = true)) callerConnection = true
            // These are owned by the HTTP stack. The ported call headers never set them.
            if (name.equals("Content-Length", ignoreCase = true) ||
                name.equals("Transfer-Encoding", ignoreCase = true)
            ) continue
            builder.addHeader(name, value)
        }
        if (spec.gzip && !callerEncoding) builder.addHeader("Accept-Encoding", "gzip")
        val body = spec.bodyBytes
        val method = spec.method.uppercase()
        // The body carries no media type of its own, so OkHttp keeps the caller's
        // Content-Type header in the exact place the caller put it.
        if (body != null) {
            builder.method(method, body.toRequestBody(null))
        } else if (method in METHODS_REQUIRING_BODY) {
            builder.method(method, ByteArray(0).toRequestBody(null))
        } else {
            builder.method(method, null)
        }
        builder.tag(
            WireOptions::class.java,
            WireOptions(
                callerAcceptEncoding = callerEncoding,
                requestedGzip = spec.gzip,
                callerUserAgent = callerUserAgent,
                callerConnection = callerConnection,
            )
        )
        return builder.build()
    }

    private fun hostHeader(url: String): String? {
        val uri = runCatching { URI(url) }.getOrNull() ?: return null
        val host = uri.host ?: return null
        val shownHost = if (host.contains(':')) "[$host]" else host
        val defaultPort = if (uri.scheme.equals("https", ignoreCase = true)) 443 else 80
        return if (uri.port == -1 || uri.port == defaultPort) shownHost else "$shownHost:${uri.port}"
    }

    private fun readResponse(response: Response): HttpResponseSpec {
        try {
            val status = response.code
            val raw = readBodyLimited(response, maxReplyBytes)
            val encoding = response.header("Content-Encoding")
            val bytes = if (encoding?.contains("gzip", ignoreCase = true) == true) unzip(raw, response) else raw
            val headers = ArrayList<Pair<String, String>>()
            for (index in 0 until response.headers.size) {
                val name = response.headers.name(index)
                if (headers.none { it.first.equals(name, ignoreCase = true) }) {
                    headers += name to response.headers.value(index)
                }
            }
            return HttpResponseSpec(status, bytes, headers)
        } finally {
            response.close()
        }
    }

    /** Reads at most [maxReplyBytes], so a huge reply stops with one plain sentence. */
    private fun readBodyLimited(response: Response, limit: Int): ByteArray {
        val body = response.body ?: return ByteArray(0)
        val declared = body.contentLength()
        if (declared > limit) throw HttpFailure(REPLY_TOO_LARGE)
        val source = body.source()
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        while (true) {
            val read = source.read(buffer, 0, buffer.size)
            if (read == -1) break
            if (out.size().toLong() + read > limit.toLong()) throw HttpFailure(REPLY_TOO_LARGE)
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }

    private fun readStreamLimited(input: InputStream, limit: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        while (true) {
            val read = input.read(buffer)
            if (read == -1) break
            if (out.size().toLong() + read > limit.toLong()) throw HttpFailure(REPLY_TOO_LARGE)
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }

    private fun unzip(raw: ByteArray, response: Response): ByteArray {
        return try {
            GZIPInputStream(raw.inputStream()).use { readStreamLimited(it, maxReplyBytes) }
        } catch (error: HttpFailure) {
            throw error
        } catch (error: IOException) {
            throw HttpFailure(
                "The reply from ${response.request.url.host} said gzip but could not be unpacked: " +
                    "${causeText(error)}.",
                error,
            )
        }
    }

    private fun failureSentence(url: String, error: IOException): String {
        val host = runCatching { URI(url).host }.getOrNull().orEmpty()
        val what = when (error) {
            is SocketTimeoutException -> "timed out"
            is UnknownHostException -> "could not find the server"
            is ConnectException -> "could not connect"
            else -> "failed"
        }
        val cause = causeText(error)
        val sentence = if (host.isBlank()) {
            "The request $what: $cause."
        } else {
            "The request to $host $what: $cause."
        }
        return Redactor.redact(sentence)
    }

    private fun causeText(error: Throwable): String {
        val message = error.message?.trim().orEmpty()
        return if (message.isNotEmpty()) message else error.javaClass.simpleName
    }

    private fun HttpRequestSpec.withHeader(name: String, value: String): HttpRequestSpec {
        var replaced = false
        val next = headers.map { (headerName, headerValue) ->
            if (headerName.equals(name, ignoreCase = true)) {
                replaced = true
                headerName to value
            } else {
                headerName to headerValue
            }
        }.let { rows ->
            if (replaced) rows else rows + (name to value)
        }
        return copy(headers = next)
    }

    companion object {
        /** The one client the app and the modules share. */
        val shared: EpicHttpClient by lazy { EpicHttpClient(TimeoutPolicy.DEFAULT) }

        /** The same cap the cloud client uses, in bytes. */
        const val MAX_REPLY_BYTES: Int = com.fortnitecloud.http.MAX_REPLY_BYTES

        /**
         * A client with its own timeout policy, for one big read that needs a
         * longer wait than the shared client gives. Every other call stays on
         * [shared].
         */
        fun withPolicy(policy: TimeoutPolicy): EpicHttpClient = EpicHttpClient(policy)

        /** Tests make their own client with short timeouts. Production uses [shared]. */
        internal fun forTest(
            policy: TimeoutPolicy,
            maxReplyBytes: Int = MAX_REPLY_BYTES,
        ): EpicHttpClient = EpicHttpClient(policy, maxReplyBytes)

        private val METHODS_REQUIRING_BODY = setOf("POST", "PUT", "PATCH", "PROPPATCH", "REPORT")
    }
}
