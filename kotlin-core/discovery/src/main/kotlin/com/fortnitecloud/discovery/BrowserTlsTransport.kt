package com.fortnitecloud.discovery

import okhttp3.ConnectionSpec
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.TlsVersion
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.Inet4Address
import java.net.InetAddress
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Direct HTTPS transport for fortnite.gg with browser-style TLS.
 *
 * FA11y reads fortnite.gg with `curl_cffi` Chrome impersonation. Android has
 * no `curl_cffi`, so this transport uses the closest stack OkHttp exposes:
 * HTTP/2 first, TLS 1.3 and 1.2, Chrome's cipher suite order, TLS extensions
 * such as ALPN and SNI, and browser navigation headers.
 *
 * It talks only to the URL it is given. It has no proxy fallback and reads no
 * other host. Cloudflare still sees OkHttp's ClientHello layout, so a refusal
 * stays a plain failure sentence.
 */
class BrowserTlsTransport(
    private val clientFactory: () -> OkHttpClient = { sharedBrowserClient },
) : DiscoveryTransport {
    private val client: OkHttpClient by lazy { clientFactory() }

    override fun send(request: DiscoveryRequest): DiscoveryResponse {
        val response = try {
            client.newCall(requestFor(request)).execute()
        } catch (error: IOException) {
            throw DiscoveryFailure(
                "The direct request to fortnite.gg did not finish. Try again in a moment."
            )
        }
        return response.use(::readResponse)
    }

    private fun readResponse(response: Response): DiscoveryResponse {
        val status = response.code
        val body = response.body ?: return DiscoveryResponse(status, "")
        val declared = body.contentLength()
        if (declared > MAX_REPLY_BYTES) throw DiscoveryFailure(REPLY_TOO_LARGE)
        val source = body.source()
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        while (true) {
            val read = source.read(buffer, 0, buffer.size)
            if (read == -1) break
            if (out.size().toLong() + read > MAX_REPLY_BYTES) {
                throw DiscoveryFailure(REPLY_TOO_LARGE)
            }
            out.write(buffer, 0, read)
        }
        return DiscoveryResponse(status, String(out.toByteArray(), Charsets.UTF_8))
    }

    companion object {
        /** Chrome's TLS 1.3 and TLS 1.2 cipher suites, in Chrome's order. */
        internal val CHROME_CIPHERS = listOf(
            "TLS_AES_128_GCM_SHA256",
            "TLS_AES_256_GCM_SHA384",
            "TLS_CHACHA20_POLY1305_SHA256",
            "TLS_ECDHE_ECDSA_WITH_AES_128_GCM_SHA256",
            "TLS_ECDHE_RSA_WITH_AES_128_GCM_SHA256",
            "TLS_ECDHE_ECDSA_WITH_AES_256_GCM_SHA384",
            "TLS_ECDHE_RSA_WITH_AES_256_GCM_SHA384",
            "TLS_ECDHE_ECDSA_WITH_CHACHA20_POLY1305_SHA256",
            "TLS_ECDHE_RSA_WITH_CHACHA20_POLY1305_SHA256",
            "TLS_ECDHE_RSA_WITH_AES_128_CBC_SHA",
            "TLS_ECDHE_RSA_WITH_AES_256_CBC_SHA",
            "TLS_RSA_WITH_AES_128_GCM_SHA256",
            "TLS_RSA_WITH_AES_256_GCM_SHA384",
            "TLS_RSA_WITH_AES_128_CBC_SHA",
            "TLS_RSA_WITH_AES_256_CBC_SHA",
        )

        /**
         * TLS 1.3 and 1.2 with Chrome's cipher order. The MODERN_TLS base keeps
         * TLS extensions (ALPN, SNI) on.
         */
        internal val CHROME_TLS: ConnectionSpec = ConnectionSpec.Builder(ConnectionSpec.MODERN_TLS)
            .tlsVersions(TlsVersion.TLS_1_3, TlsVersion.TLS_1_2)
            .cipherSuites(*CHROME_CIPHERS.toTypedArray())
            .build()

        internal val sharedBrowserClient: OkHttpClient by lazy { browserClient() }

        internal fun browserClient(): OkHttpClient = OkHttpClient.Builder()
            .protocols(listOf(Protocol.HTTP_2, Protocol.HTTP_1_1))
            .connectionSpecs(listOf(CHROME_TLS))
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .callTimeout(25, TimeUnit.SECONDS)
            // One direct request per attempt; a refusal is not sent again.
            .retryOnConnectionFailure(false)
            .followRedirects(true)
            .followSslRedirects(true)
            .dns(object : Dns {
                override fun lookup(hostname: String): List<InetAddress> =
                    InetAddress.getAllByName(hostname)
                        .sortedBy { if (it is Inet4Address) 0 else 1 }
            })
            .build()

        internal fun requestFor(request: DiscoveryRequest): Request {
            val builder = Request.Builder().url(request.url)
            for ((name, value) in request.headers) {
                if (name.equals("Host", ignoreCase = true) ||
                    name.equals("Content-Length", ignoreCase = true) ||
                    name.equals("Transfer-Encoding", ignoreCase = true) ||
                    name.equals("Connection", ignoreCase = true)
                ) {
                    continue
                }
                builder.addHeader(name, value)
            }
            val body = request.body.ifEmpty { null }?.toByteArray(Charsets.UTF_8)
            val method = request.method.uppercase(Locale.ROOT)
            if (body != null) {
                builder.method(method, body.toRequestBody(null))
            } else if (method in METHODS_REQUIRING_BODY) {
                builder.method(method, ByteArray(0).toRequestBody(null))
            } else {
                builder.method(method, null)
            }
            return builder.build()
        }

        private const val REPLY_TOO_LARGE = "The reply from fortnite.gg was too large to read."
        private val METHODS_REQUIRING_BODY = setOf("POST", "PUT", "PATCH", "PROPPATCH", "REPORT")
    }
}
