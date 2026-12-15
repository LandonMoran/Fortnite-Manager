package com.fortnitecloudsync.data

import com.fortnitecloud.discovery.DiscoveryRequest
import com.fortnitecloud.discovery.DiscoveryTransport
import com.fortnitecloud.discovery.UrlConnectionTransport

/**
 * Reads the Fortnite build Epic serves right now, so the mode list keeps working
 * after every Fortnite update.
 *
 * Two calls, and no user token:
 *
 * 1. `POST /account/api/oauth/token` with the launcher client's Basic credentials
 *    and `grant_type=client_credentials`, for a launcher token;
 * 2. `GET /launcher/api/public/assets/v2/platform/Windows/namespace/fn/...` for
 *    the Live build list, whose last Fortnite element carries `buildVersion`.
 *
 * The version is that whole `buildVersion`:
 * `++Fortnite+Release-44.00-CL-61384392-Windows`, `-CL-` part and all. The
 * stream the Discovery call asks for cuts only the `-Windows` suffix:
 * `++Fortnite+Release-44.00-CL-61384392`. Cutting the `-CL-` part made the
 * surface answer one empty panel. It is read only when the version that worked
 * last time fails.
 *
 * The token stays in memory until 60 seconds before `expires_in` runs out. It is
 * never stored, and there is no refresh token.
 */
class LauncherClient(
    private val transport: DiscoveryTransport = UrlConnectionTransport(),
    private val now: () -> Long = { System.currentTimeMillis() }
) {

    private var token: String? = null
    private var expiresAt: Long = 0L

    /** The launcher token, from memory while it is good, else from Epic. */
    @Synchronized
    fun token(): String? {
        val held = token
        if (held != null && now() < expiresAt) return held

        val response = runCatching { transport.send(tokenRequest()) }.getOrNull() ?: return null
        if (response.status !in 200..299) return null
        val fresh = field(response.body, "access_token")?.takeIf { it.isNotBlank() } ?: return null
        val seconds = numberField(response.body, "expires_in") ?: 0L
        token = fresh
        expiresAt = now() + (seconds - 60L).coerceAtLeast(0L) * 1000L
        return fresh
    }

    /**
     * The Fortnite version Epic serves now, or null when the build list cannot be
     * read. A null answer is not an error for the player: the caller says the read
     * failed and offers Try again.
     */
    fun liveVersion(): String? {
        val bearer = token() ?: return null
        val response = runCatching { transport.send(assetsRequest(bearer)) }.getOrNull() ?: return null
        if (response.status !in 200..299) return null
        return versionFrom(response.body)
    }

    companion object {

        const val TOKEN_URL =
            "https://account-public-service-prod03.ol.epicgames.com/account/api/oauth/token"

        const val ASSETS_URL =
            "https://launcher-public-service-prod06.ol.epicgames.com/launcher/api/public/assets/v2" +
                "/platform/Windows/namespace/fn/catalogItem/4fe75bbc5a674f4f9b356b5c90567da5" +
                "/app/Fortnite/label/Live"

        const val CLIENT_ID = "34a02cf8f4414e29b15921876da36f9a"
        const val CLIENT_SECRET = "daafbccc737745039dffe53d94fc76cf"

        /** The launcher client's Basic credentials, ready for the header. */
        const val BASIC =
            "Basic MzRhMDJjZjhmNDQxNGUyOWIxNTkyMTg3NmRhMzZmOWE6ZGFhZmJjY2M3Mzc3NDUwMzlkZmZlNTNkOTRmYzc2Y2Y="

        const val BODY = "grant_type=client_credentials"

        /** The token request, in the exact shape the live call proved. */
        fun tokenRequest(): DiscoveryRequest = DiscoveryRequest(
            method = "POST",
            url = TOKEN_URL,
            headers = listOf(
                "Authorization" to BASIC,
                "Content-Type" to "application/x-www-form-urlencoded"
            ),
            body = BODY
        )

        /** The build list request, in the exact shape the live call proved. */
        fun assetsRequest(token: String): DiscoveryRequest = DiscoveryRequest(
            method = "GET",
            url = ASSETS_URL,
            headers = listOf("Authorization" to "bearer $token"),
            body = ""
        )

        /** The one suffix the stream drops, and nothing else. */
        const val WINDOWS_SUFFIX = "-Windows"

        /**
         * The version kept and tried first: the whole build version Epic names,
         * `++Fortnite+Release-44.00-CL-61384392-Windows`. The `-CL-` part stays.
         */
        fun versionOf(buildVersion: String): String = buildVersion.trim()

        /**
         * The stream the Discovery call takes: the same build version with only
         * the `-Windows` suffix cut, so `++Fortnite+Release-44.00-CL-61384392`.
         */
        fun streamOf(buildVersion: String): String {
            val value = buildVersion.trim()
            return if (value.endsWith(WINDOWS_SUFFIX, ignoreCase = true)) {
                value.dropLast(WINDOWS_SUFFIX.length).trim()
            } else {
                value
            }
        }

        /**
         * The whole build version of the last element whose `appName` is
         * `Fortnite`, or null when the reply has no such element or no build
         * version. The `-CL-` number is part of it.
         */
        fun versionFrom(json: String): String? {
            val element = elementsOf(json).lastOrNull { element ->
                Regex("\"appName\"\\s*:\\s*\"Fortnite\"").containsMatchIn(element)
            } ?: return null
            val build = Regex("\"buildVersion\"\\s*:\\s*\"([^\"]*)\"").find(element)?.groupValues?.get(1) ?: return null
            return versionOf(build).takeIf { it.isNotEmpty() }
        }

        /** The objects inside the reply's `elements` array, in order. */
        internal fun elementsOf(json: String): List<String> {
            val start = Regex("\"elements\"\\s*:\\s*\\[").find(json) ?: return emptyList()
            val out = mutableListOf<String>()
            var index = start.range.last + 1
            var depth = 0
            var open = -1
            var inString = false
            var escaped = false
            while (index < json.length) {
                val c = json[index]
                if (inString) {
                    when {
                        escaped -> escaped = false
                        c == '\\' -> escaped = true
                        c == '"' -> inString = false
                    }
                } else {
                    when (c) {
                        '"' -> inString = true
                        '{' -> {
                            if (depth == 0) open = index
                            depth++
                        }
                        '}' -> {
                            depth--
                            if (depth == 0 && open >= 0) {
                                out += json.substring(open, index + 1)
                                open = -1
                            }
                        }
                        ']' -> if (depth == 0) return out
                    }
                }
                index++
            }
            return out
        }

        /** The first number value of [key] in a JSON text, or null. */
        private fun numberField(json: String, key: String): Long? =
            Regex("\"" + Regex.escape(key) + "\"\\s*:\\s*(\\d+)")
                .find(json)?.groupValues?.get(1)?.toLongOrNull()
    }
}
