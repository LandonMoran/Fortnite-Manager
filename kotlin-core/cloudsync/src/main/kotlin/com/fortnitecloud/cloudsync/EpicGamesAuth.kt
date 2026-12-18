/** The Epic Games sign-in half of the Python module, with the same request bytes. */
package com.fortnitecloud.cloudsync

import java.util.Base64

// The public Fortnite game client id. Epic ships it inside the game client and
// every public tool uses it. It is not Landon's key, not a secret, and never a
// user credential: it only identifies the game client to Epic's sign-in service.
const val CLIENT_ID: String = "ec684b8c687f479fadea3cb2ad83f5c6"
const val CLIENT_SECRET: String = "e1f31c211f28413186262d37a13fc84d"
const val ACCOUNT_BASE_URL: String = "https://account-public-service-prod03.ol.epicgames.com"
const val FORTNITE_BASE_URL: String = "https://fortnite-public-service-prod11.ol.epicgames.com"
const val AUTHORIZATION_URL: String =
    "https://www.epicgames.com/id/logout?redirectUrl=https%3A//www.epicgames.com/id/login%3F" +
        "redirectUrl%3Dhttps%253A//www.epicgames.com/id/api/redirect%253F" +
        "clientId%253Dec684b8c687f479fadea3cb2ad83f5c6%2526responseType%253Dcode"

/**
 * Handle Epic Games authentication.
 *
 * Python keeps the session in three fields on the object and never writes them to disk, never
 * refreshes a token and never retries a request. This class does the same on purpose: a login
 * script that quietly refreshes would send requests the Python module never sends.
 */
class EpicGamesAuth(
    val clientId: String = CLIENT_ID,
    val clientSecret: String = CLIENT_SECRET,
    /** Python's `ACCOUNT_BASE_URL` is a module global; tests point it at the stub. */
    var accountBaseUrl: String = ACCOUNT_BASE_URL,
    private val http: CloudHttpClient = CloudHttpClient(),
) {
    var accessToken: String? = null
    var accountId: String? = null
    var refreshToken: String? = null

    // How long Epic said the two tokens last, as the epic-auth sign-in class keeps them. The
    // app saves the refresh token and its expiry, so it can renew without a browser next time.
    var accessExpiresInSeconds: Long = 0L
    var refreshExpiresInSeconds: Long = 0L

    fun clearSession() {
        accessToken = null
        accountId = null
        refreshToken = null
        accessExpiresInSeconds = 0L
        refreshExpiresInSeconds = 0L
    }

    /** The basic credential Epic expects in the Authorization header. */
    fun getAuthHeader(): String =
        Base64.getEncoder().encodeToString("$clientId:$clientSecret".toByteArray(Charsets.UTF_8))

    fun getAuthorizationUrl(): String = AUTHORIZATION_URL

    /** `exchange_code_login`: the form POST and its messages are the same as Python's. */
    fun exchangeCodeLogin(exchangeCode: String): Pair<Boolean, String> {
        // A new sign-in starts from nothing. The old account must not answer for the new one,
        // and a failed sign-in must not hand back the tokens of the account before it.
        clearSession()
        val url = "$accountBaseUrl/account/api/oauth/token"
        val headers = linkedMapOf(
            "Authorization" to "basic ${getAuthHeader()}",
            "Content-Type" to "application/x-www-form-urlencoded",
        )
        // requests encodes a dict in insertion order, with quote_plus: a space is +, the
        // rest of the unreserved set is left alone, and the code is unquoted first.
        val form = "grant_type=authorization_code" +
            "&code=${PyCompat.quotePlus(PyCompat.unquote(exchangeCode))}" +
            "&token_type=eg1"

        val response = try {
            http.post(url, headers, form.toByteArray(Charsets.UTF_8))
        } catch (exc: CloudRequestException) {
            return false to "The sign-in request failed: ${exc.message}"
        }

        if (response.status == 200) {
            // Python reads `response.json()` outside its try, so a 200 whose body is not a JSON
            // object stops the call: a decode error, or `<type> object has no attribute 'get'`.
            val result = try {
                JsonValue.parse(response.text)
            } catch (exc: CloudRequestException) {
                throw PythonFailure(exc.message ?: "Expecting value: line 1 column 1 (char 0)")
            }
            val map = result as? Map<*, *> ?: throw PythonFailure(
                "'${PyCompat.jsonTypeName(result)}' object has no attribute 'get'",
            )
            val rawAccess = if (map.containsKey("access_token")) map["access_token"] else null
            val rawAccount = if (map.containsKey("account_id")) map["account_id"] else null
            accessToken = rawAccess?.let { JsonValue.pyText(it) }?.takeIf { it.isNotBlank() }?.trim()
            accountId = rawAccount?.let { JsonValue.pyText(it) }?.takeIf { it.isNotBlank() }?.trim()
            refreshToken = if (map.containsKey("refresh_token")) {
                map["refresh_token"]?.let { JsonValue.pyText(it) }
            } else {
                null
            }
            accessExpiresInSeconds = seconds(if (map.containsKey("expires_in")) map["expires_in"] else null)
            // Epic's real reply uses refresh_expires; refresh_expires_in is the old name.
            val refreshExpires = seconds(
                if (map.containsKey("refresh_expires")) map["refresh_expires"] else null
            )
            refreshExpiresInSeconds = refreshExpires.takeIf { it > 0 }
                ?: seconds(
                    if (map.containsKey("refresh_expires_in")) map["refresh_expires_in"] else null
                ).takeIf { it > 0 }
                ?: 0L

            // A blank token is not a session, even when Python's truthiness would accept it.
            if (!accessToken.isNullOrBlank() && !accountId.isNullOrBlank()) {
                return true to "Authentication successful! Account ID: $accountId"
            }
            return false to "Authentication failed: Missing token or account ID"
        }

        // Python's `error_data.get("errorMessage", "Unknown error")` only uses the default
        // when the key is missing, so a null message reads `None`, and the code is only added
        // when it is truthy.
        val errorMessage = try {
            val data = JsonValue.parse(response.text) as? Map<*, *>
                ?: throw PythonFailure("not an object")
            var message = JsonValue.pyText(
                if (data.containsKey("errorMessage")) data["errorMessage"] else "Unknown error",
            )
            val code = if (data.containsKey("errorCode")) data["errorCode"] else ""
            if (PyCompat.isTruthy(code)) message = "$message [${JsonValue.pyText(code)}]"
            message
        } catch (_: Exception) {
            response.text
        }
        return false to "Authentication failed: ${response.status}\nError: $errorMessage"
    }

    /** A token lifetime from the reply, as whole seconds, or 0 when it is not a number. */
    private fun seconds(value: Any?): Long = when (value) {
        is Number -> value.toLong()
        is String -> value.toLongOrNull() ?: 0L
        else -> 0L
    }

    /** `verify_token`: a 200 is the only success, and a transport failure is only `false`. */
    fun verifyToken(): Boolean {
        if (accessToken.isNullOrEmpty()) return false
        val url = "$accountBaseUrl/account/api/oauth/verify"
        return try {
            http.get(url, linkedMapOf("Authorization" to "bearer $accessToken")).status == 200
        } catch (_: CloudRequestException) {
            false
        }
    }
}
