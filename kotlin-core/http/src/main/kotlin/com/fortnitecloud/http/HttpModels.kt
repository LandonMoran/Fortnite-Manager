package com.fortnitecloud.http

import java.io.IOException

/**
 * The one timeout policy every request on the shared OkHttp client uses.
 *
 * The old app had six different timeout sets. The big reads (quest list, shop
 * catalogue, locker page) need a longer total time than a small call, so the
 * single policy keeps one connect limit and one total call limit. A slow read
 * is cut by the read limit; the whole call is cut by the call limit.
 */
data class TimeoutPolicy(
    val connectMs: Long = 10_000L,
    val readMs: Long = 30_000L,
    val writeMs: Long = 30_000L,
    val callMs: Long = 120_000L,
) {
    companion object {
        /** The one policy the app uses. */
        val DEFAULT = TimeoutPolicy()
    }
}

/** One request, with its headers kept in the caller's order. */
data class HttpRequestSpec(
    val method: String,
    val url: String,
    val headers: List<Pair<String, String>> = emptyList(),
    /** The body bytes, or null when the method carries no body. */
    val bodyBytes: ByteArray? = null,
    /** Ask for a gzip reply only when this call opts in. */
    val gzip: Boolean = false,
    /** Discovery keeps its old no-redirect rule; every other call follows. */
    val followRedirects: Boolean = true,
) {
    companion object {
        fun ofText(
            method: String,
            url: String,
            headers: List<Pair<String, String>> = emptyList(),
            body: String? = null,
            gzip: Boolean = false,
            followRedirects: Boolean = true,
        ): HttpRequestSpec = HttpRequestSpec(
            method = method,
            url = url,
            headers = headers,
            bodyBytes = body?.toByteArray(Charsets.UTF_8),
            gzip = gzip,
            followRedirects = followRedirects,
        )
    }
}

/** One response, with the body already unpacked from gzip when it was packed. */
class HttpResponseSpec(
    val status: Int,
    val body: ByteArray,
    val headers: List<Pair<String, String>> = emptyList(),
) {
    val bodyText: String get() = String(body, Charsets.UTF_8)

    val isSuccess: Boolean get() = status in 200..299

    fun header(name: String): String? =
        headers.firstOrNull { it.first.equals(name, ignoreCase = true) }?.second
}

/** The largest reply the shared client will read, in bytes (16 MiB). */
const val MAX_REPLY_BYTES: Int = 16 * 1024 * 1024

/** One plain sentence for a reply over [MAX_REPLY_BYTES]. */
const val REPLY_TOO_LARGE: String = "The reply from Epic was too large to read."

/**
 * A request that did not get an HTTP answer.
 *
 * The message is one plain sentence with the cause. It never says "Network
 * error", and it never carries a token, a device key or an account id.
 */
class HttpFailure(message: String, cause: Throwable? = null) : IOException(message, cause)

/** One token repair: renew the token once, rebuild the same request, send once more. */
data class AuthRepair(
    val headerName: String = "Authorization",
    val prefix: String = "Bearer ",
    val renewToken: () -> String?,
)

internal data class WireOptions(
    val callerAcceptEncoding: Boolean,
    val requestedGzip: Boolean,
    val callerUserAgent: Boolean,
    val callerConnection: Boolean,
)
