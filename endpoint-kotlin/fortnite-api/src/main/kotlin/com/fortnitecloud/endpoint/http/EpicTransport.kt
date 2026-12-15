package com.fortnitecloud.endpoint.http

import com.fortnitecloud.http.EpicHttpClient
import com.fortnitecloud.http.HttpFailure
import com.fortnitecloud.http.HttpRequestSpec

/** A request that did not get an HTTP answer, with one plain sentence and its cause. */
class EpicHttpException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** One HTTP request, independent of the HTTP client that sends it. */
data class EpicRequest(
    val method: String,
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val body: String? = null,
)

/** One HTTP response, independent of the HTTP client that received it. */
data class EpicResponse(
    val statusCode: Int,
    val body: String,
) {
    /** True for every 2xx status, including 204 No Content. */
    val isSuccess: Boolean get() = statusCode in 200..299
}

/**
 * Sends HTTP requests.
 *
 * The default implementation is [JdkEpicTransport], which now sends through the
 * app's one shared OkHttp client (`com.fortnitecloud.http.EpicHttpClient`). The
 * shared client gives every call one timeout policy, one retry on a dropped call
 * or a 5xx, one redacted log and one 401 repair.
 *
 * Implementations must be safe to call from several threads.
 */
fun interface EpicTransport {
    fun send(request: EpicRequest): EpicResponse
}

/**
 * An [EpicTransport] on the shared OkHttp client.
 *
 * The class keeps its old name so callers do not change. Calls block until the
 * response arrives, so do not call it on the Android main thread. The caller's
 * header order, body bytes and User-Agent go out as given.
 */
class JdkEpicTransport : EpicTransport {

    override fun send(request: EpicRequest): EpicResponse {
        val spec = HttpRequestSpec(
            method = request.method,
            url = request.url,
            headers = request.headers.toList(),
            bodyBytes = request.body?.toByteArray(Charsets.UTF_8),
        )
        val response = try {
            EpicHttpClient.shared.send(spec)
        } catch (failure: HttpFailure) {
            throw EpicHttpException(failure.message ?: "The request to Epic failed.", failure)
        }
        return EpicResponse(response.status, response.bodyText)
    }
}
