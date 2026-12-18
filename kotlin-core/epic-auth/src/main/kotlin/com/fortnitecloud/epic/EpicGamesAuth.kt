/**
 * Epic Games authentication: the code exchange and the token check.
 *
 * This is the sign-in half of `fortnite_cloud_sync_backend.py` (`EpicGamesAuth`). The other half,
 * cloud storage, is not part of this port. The request is written byte for byte like the Python
 * `requests` call: same URL and path, same form body and field order, same header lines and
 * order, same Basic credentials, same redirects and the same `(5, 10)` timeout.
 *
 * Python does not refresh an expired access token: `verify_token` simply returns false and the
 * stored refresh token is left for a later sign-in. This port does the same, on purpose.
 */
package com.fortnitecloud.epic

import com.google.gson.Gson
import com.google.gson.JsonElement
import com.google.gson.JsonNull
import com.google.gson.JsonObject
import com.google.gson.reflect.TypeToken
import java.nio.charset.StandardCharsets
import java.util.Base64

// The public Fortnite game client secret that pairs with the client id above. It is
// published by Epic inside the game client, not a user secret and not Landon's key.
const val EPIC_CLIENT_SECRET = "e1f31c211f28413186262d37a13fc84d"
const val ACCOUNT_BASE_URL = "https://account-public-service-prod03.ol.epicgames.com"
const val FORTNITE_BASE_URL = "https://fortnite-public-service-prod11.ol.epicgames.com"
const val AUTHORIZATION_URL =
    "https://www.epicgames.com/id/logout?redirectUrl=https%3A//www.epicgames.com/id/login%3F" +
        "redirectUrl%3Dhttps%253A//www.epicgames.com/id/api/redirect%253F" +
        "clientId%253Dec684b8c687f479fadea3cb2ad83f5c6%2526responseType%253Dcode"

/**
 * The `User-Agent` the recorded Python `requests` sends. `requests` puts its own version in this
 * header, so the Kotlin port must name the same version to send the same bytes. The value comes
 * from the environment that recorded `src/test/resources/fixtures/epic/http_cases.json`.
 */
const val PYTHON_REQUESTS_USER_AGENT = "python-requests/2.34.2"

/** Deepest object or array nesting the Gson readers accept. */
private const val MAX_JSON_DEPTH = 128

private fun checkJsonDepth(text: String) {
    var depth = 0
    var inString = false
    var escaped = false
    for (ch in text) {
        if (inString) {
            if (escaped) escaped = false
            else if (ch == '\\') escaped = true
            else if (ch == '"') inString = false
            continue
        }
        when (ch) {
            '"' -> inString = true
            '{', '[' -> {
                depth++
                if (depth > MAX_JSON_DEPTH) throw IllegalArgumentException("JSON nesting is too deep")
            }
            '}', ']' -> if (depth > 0) depth--
        }
    }
}

/**
 * The form body a token refresh sends.
 *
 * Python has no refresh call, so the reference is the token request it does send: the same
 * fields in the same order, encoded by `urllib.parse.urlencode`. `urlencode` writes a space as
 * `+` and leaves `~` alone; `URLEncoder` writes `+` as `%20`, which is a different body.
 */
fun refreshTokenBody(refreshToken: String): String = PyText.urlEncode(
    listOf(
        "grant_type" to "refresh_token",
        "refresh_token" to refreshToken,
        "token_type" to "eg1",
    )
)

class EpicGamesAuth(
    clientIdValue: String = EPIC_CLIENT_ID,
    private val clientSecret: String = EPIC_CLIENT_SECRET,
    baseUrl: String = ACCOUNT_BASE_URL,
) {
    private val clientId: String = clientIdValue
    private val accountBaseUrl: String = baseUrl.trimEnd('/')

    @Volatile
    var accessToken: String? = null
        private set
    @Volatile
    var accountId: String? = null
        private set
    @Volatile
    var refreshToken: String? = null
        private set

    // How long Epic said the two tokens last. The app saves the refresh token and
    // its expiry, so it can renew without a browser the next time.
    @Volatile
    var accessExpiresInSeconds: Long = 0L
        private set
    @Volatile
    var refreshExpiresInSeconds: Long = 0L
        private set

    private val stateLock = Any()

    fun clearSession() {
        synchronized(stateLock) {
            accessToken = null
            accountId = null
            refreshToken = null
            accessExpiresInSeconds = 0L
            refreshExpiresInSeconds = 0L
        }
    }

    /** Put back a session the app kept, the way the Python object's attributes hold it. */
    fun restoreSession(accessToken: String? = null, accountId: String? = null, refreshToken: String? = null) {
        synchronized(stateLock) {
            this.accessToken = accessToken
            this.accountId = accountId
            this.refreshToken = refreshToken
        }
    }

    fun getAuthHeader(): String {
        val text = "$clientId:$clientSecret"
        return Base64.getEncoder().encodeToString(text.toByteArray(StandardCharsets.UTF_8))
    }

    /**
     * The sign-in link, with the client id this object was given.
     *
     * The Python constant names the game's own client id; a caller that passes another one must
     * get a link for that one, or Epic signs in a client the caller never asked for.
     */
    fun getAuthorizationUrl(): String =
        AUTHORIZATION_URL.replace(EPIC_CLIENT_ID, clientId)

    /**
     * Trade the browser's authorization code for tokens.
     *
     * The result is Python's `(success, message)` pair. A network failure is a message, not an
     * exception. A 200 response whose body is not JSON raises, exactly as `response.json()` does
     * in Python.
     */
    fun exchangeCodeLogin(exchangeCode: String): Pair<Boolean, String> {
        // A new sign-in starts from nothing. The old account must not answer for the new one,
        // and a failed sign-in must not hand back the tokens of the account before it.
        clearSession()
        val url = "$accountBaseUrl/account/api/oauth/token"
        val headers = apiHeaders()
        headers["Authorization"] = "basic ${getAuthHeader()}"
        headers["Content-Type"] = "application/x-www-form-urlencoded"
        val body = PyText.urlEncode(
            listOf(
                "grant_type" to "authorization_code",
                // A code can arrive still URL-encoded from the page link.
                "code" to PyText.unquote(exchangeCode),
                "token_type" to "eg1",
            )
        ).toByteArray(StandardCharsets.UTF_8)

        val response = try {
            RawHttpClient.request("POST", url, headers, body)
        } catch (error: EpicHttpException) {
            return false to "The sign-in request failed: ${error.message}"
        }

        if (response.status == 200) {
            // A captive portal or proxy can answer 200 with HTML. That is an answer
            // the app could not read, not Epic refusing the sign-in code.
            val result = try {
                parseObject(response.text())
            } catch (error: Exception) {
                null
            } ?: return false to "Epic sent an answer the app could not read. Try again."
            // Python keeps whatever the reply holds, even when it is not enough to sign in.
            // The session was cleared first, so these are this reply's values and never the
            // account before it.
            val access = valueText(result["access_token"])?.takeIf { it.isNotBlank() }
            val account = valueText(result["account_id"])?.takeIf { it.isNotBlank() }
            val refresh = valueText(result["refresh_token"])
            val accessExpires = number(result["expires_in"])
            // Epic's real reply uses refresh_expires; refresh_expires_in is the old name.
            val refreshExpires = number(result["refresh_expires"]).takeIf { it > 0 }
                ?: number(result["refresh_expires_in"]).takeIf { it > 0 }
                ?: 0L
            synchronized(stateLock) {
                accessToken = access
                accountId = account
                refreshToken = refresh
                accessExpiresInSeconds = accessExpires
                refreshExpiresInSeconds = refreshExpires
            }
            if (!access.isNullOrEmpty() && !account.isNullOrEmpty()) {
                return true to "Authentication successful! Account ID: $account"
            }
            return false to "Authentication failed: Missing token or account ID"
        }

        // Python reads the error body as a dict and formats it with an f-string, so the
        // truthiness and the text of each field decide the sentence. A null, false, zero or
        // empty `errorCode` adds no `[code]`, and a number keeps its own text (`500`, not
        // `500.0`), which is why the body is read as JSON elements here, not as doubles.
        val errorText = response.text()
        val errorData = try {
            checkJsonDepth(errorText)
            Gson().fromJson(errorText, JsonObject::class.java)
        } catch (error: Exception) {
            null
        }
        var errorMessage: String
        if (errorData != null && errorData.isJsonObject) {
            errorMessage = if (errorData.has("errorMessage")) pyStr(errorData.get("errorMessage")) else "Unknown error"
            if (pyTruthy(errorData.get("errorCode"))) {
                errorMessage = "$errorMessage [${pyStr(errorData.get("errorCode"))}]"
            }
        } else {
            errorMessage = errorText
        }
        return false to "Authentication failed: ${response.status}\nError: $errorMessage"
    }

    /** The JSON text `exchange_code_login_json` returns, for the Android bridge. */
    fun exchangeCodeLoginJson(exchangeCode: String): String {
        val (success, message) = exchangeCodeLogin(exchangeCode)
        val snapshot: List<Any?> = synchronized(stateLock) {
            listOf(
                accessToken,
                accountId,
                refreshToken,
                accessExpiresInSeconds,
                refreshExpiresInSeconds,
            )
        }
        return PyJson.dumps(
            linkedMapOf(
                "success" to success,
                "message" to message,
                "access_token" to snapshot[0],
                "account_id" to snapshot[1],
                "refresh_token" to snapshot[2],
                "expires_in" to snapshot[3],
                "refresh_expires_in" to snapshot[4],
            )
        )
    }

    /** True only when Epic answers 200. There is no refresh request here, as in the Python. */
    fun verifyToken(): Boolean {
        // Python tests `if not self.access_token`, so an empty token is not signed in and
        // sends nothing. A null-only check would send `bearer ` to Epic.
        val token = synchronized(stateLock) { accessToken }
        if (token.isNullOrEmpty()) return false
        val url = "$accountBaseUrl/account/api/oauth/verify"
        val headers = apiHeaders()
        headers["Authorization"] = "bearer $token"
        return try {
            RawHttpClient.request("GET", url, headers, null).status == 200
        } catch (error: EpicHttpException) {
            false
        }
    }

    /** The headers `requests` adds, in the order it writes them, before the call's own headers. */
    private fun apiHeaders(): LinkedHashMap<String, String> = linkedMapOf(
        "User-Agent" to PYTHON_REQUESTS_USER_AGENT,
        "Accept-Encoding" to "gzip, deflate",
        "Accept" to "*/*",
        "Connection" to "keep-alive",
    )

    private fun parseObject(text: String): Map<String, Any?>? {
        checkJsonDepth(text)
        val type = object : TypeToken<Map<String, Any?>>() {}.type
        return Gson().fromJson(text, type)
    }

    private fun valueText(value: Any?): String? = when (value) {
        null -> null
        is String -> value
        else -> PyText.str(value)
    }

    /** Python's truthiness for one field of a JSON body. */
    private fun pyTruthy(value: JsonElement?): Boolean = when {
        value == null || value is JsonNull -> false
        value.isJsonPrimitive -> {
            val primitive = value.asJsonPrimitive
            when {
                primitive.isBoolean -> primitive.asBoolean
                primitive.isNumber -> primitive.asString.toDoubleOrNull() != 0.0
                else -> primitive.asString.isNotEmpty()
            }
        }
        value.isJsonArray -> value.asJsonArray.size() > 0
        value.isJsonObject -> value.asJsonObject.size() > 0
        else -> false
    }

    /** Python's `f"{value}"` for one field of a JSON body: None, True, 500, or the text. */
    private fun pyStr(value: JsonElement?): String = when {
        value == null || value is JsonNull -> "None"
        value.isJsonPrimitive -> {
            val primitive = value.asJsonPrimitive
            when {
                primitive.isBoolean -> if (primitive.asBoolean) "True" else "False"
                // asString keeps the number as it was written: 500 stays "500".
                else -> primitive.asString
            }
        }
        else -> value.toString()
    }

    private fun number(value: Any?): Long = when (value) {
        is Number -> value.toLong()
        is String -> value.toLongOrNull() ?: 0L
        else -> 0L
    }
}
