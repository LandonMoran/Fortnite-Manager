package com.fortnitecloud.endpoint.http

import com.fortnitecloud.endpoint.security.TokenRedactor
import com.google.gson.JsonObject
import com.google.gson.JsonParseException
import com.google.gson.JsonParser

/** Returns the bearer token to send with a service request. */
fun interface AccessTokenProvider {
    /**
     * Returns a token that is valid now.
     *
     * [com.fortnitecloud.endpoint.auth.EpicAuth] implements this and refreshes the
     * token when it is close to expiry.
     */
    fun accessToken(): String
}

internal object EpicErrors {

    /** Turns a non-2xx response into an [EpicApiException] with a redacted message. */
    fun from(statusCode: Int, body: String): EpicApiException {
        val json = runCatching { JsonParser.parseString(body).asJsonObject }.getOrNull()
        val code = json?.stringOrNull("errorCode")
            ?: json?.stringOrNull("error")
            ?: json?.stringOrNull("code")
        val message = json?.stringOrNull("errorMessage")
            ?: json?.stringOrNull("message")
            ?: "The server returned HTTP $statusCode."
        return EpicApiException(statusCode, code, message, body)
    }

    /** Parses a JSON object or throws [MalformedResponseException]. */
    fun parseObject(body: String, what: String): JsonObject {
        if (body.isBlank()) {
            throw MalformedResponseException("The server sent an empty response for $what.")
        }
        return try {
            JsonParser.parseString(body).asJsonObject
        } catch (e: JsonParseException) {
            throw MalformedResponseException(
                "The server sent an invalid JSON response for $what: ${TokenRedactor.redact(e.message ?: "parse error")}.",
            )
        } catch (e: IllegalStateException) {
            throw MalformedResponseException("The server sent JSON that is not an object for $what.")
        }
    }
}

internal fun JsonObject.stringOrNull(name: String): String? {
    val element = get(name) ?: return null
    if (!element.isJsonPrimitive) return null
    val primitive = element.asJsonPrimitive
    if (!primitive.isString) return null
    return runCatching { primitive.asString }.getOrNull()
}

internal fun JsonObject.longOrNull(name: String): Long? {
    val element = get(name) ?: return null
    if (!element.isJsonPrimitive) return null
    val primitive = element.asJsonPrimitive
    if (!primitive.isNumber) return null
    val number = runCatching { primitive.asBigDecimal }.getOrNull() ?: return null
    return runCatching { number.longValueExact() }.getOrNull()
}

internal fun JsonObject.intOrNull(name: String): Int? {
    val value = longOrNull(name) ?: return null
    if (value < Int.MIN_VALUE.toLong() || value > Int.MAX_VALUE.toLong()) return null
    return value.toInt()
}

internal fun JsonObject.booleanOrNull(name: String): Boolean? {
    val element = get(name) ?: return null
    if (!element.isJsonPrimitive) return null
    val primitive = element.asJsonPrimitive
    if (!primitive.isBoolean) return null
    return runCatching { primitive.asBoolean }.getOrNull()
}

internal fun JsonObject.objectOrNull(name: String): JsonObject? =
    get(name)?.takeIf { it.isJsonObject }?.asJsonObject

internal fun JsonObject.arrayOrNull(name: String): List<com.google.gson.JsonElement> =
    get(name)?.takeIf { it.isJsonArray }?.asJsonArray?.toList().orEmpty()
