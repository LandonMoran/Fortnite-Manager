package com.fortnitecloudsync.data

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.util.Locale
import java.util.zip.GZIPInputStream
import java.util.zip.Inflater
import java.util.zip.InflaterInputStream

/**
 * One request, in the shape the Python tool builds.
 *
 * `modetest/launch_mode.py` builds the same fields and renders them the same way.
 * The test `ModeSwitchTest.the_built_request_matches_the_python_tool` compares this
 * render with the fixture `app/src/test/resources/launch_request.txt`, which the
 * Python test also compares against its own output: character for character.
 */
data class EpicRequest(
    val method: String,
    val url: String,
    val headers: List<Pair<String, String>>,
    val body: String?,
    /** Optional per-call limits. Null uses the transport's Python (5, 10) limits. */
    val connectTimeoutMs: Int? = null,
    val readTimeoutMs: Int? = null
) {
    fun render(): String {
        val uri = URI(url)
        val host = uri.host
        val path = (uri.rawPath ?: "/") + (uri.rawQuery?.let { "?$it" } ?: "")
        val lines = mutableListOf("$method $path HTTP/1.1", "Host: $host")
        headers.forEach { (name, value) -> lines.add("$name: $value") }
        return lines.joinToString("\n") + "\n\n" + (body ?: "")
    }
}

data class EpicResponse(val status: Int, val body: String)

/** Largest reply body this client will read or decompress, in bytes (16 MiB). */
const val MAX_REPLY_BYTES: Int = 16 * 1024 * 1024

private class ReplyTooLargeException : IOException("The reply from Epic was too large to read.")

private fun readLimited(input: java.io.InputStream, limit: Int): ByteArray {
    val out = ByteArrayOutputStream()
    val buffer = ByteArray(8 * 1024)
    while (true) {
        val count = input.read(buffer)
        if (count < 0) break
        if (out.size().toLong() + count > limit.toLong()) {
            throw ReplyTooLargeException()
        }
        out.write(buffer, 0, count)
    }
    return out.toByteArray()
}

/**
 * Decode an HTTP body for the encodings the requests advertise: `gzip, deflate`.
 *
 * `deflate` can carry the zlib wrapper or raw deflate bytes, so both are tried.
 * A reply that cannot be decoded fails instead of reaching the caller as binary.
 */
internal fun decodeBody(bytes: ByteArray, contentEncoding: String?): ByteArray {
    if (contentEncoding.isNullOrBlank()) return bytes
    val encodings = contentEncoding.split(',')
        .map { it.trim().lowercase(Locale.ROOT) }
        .filter { it.isNotEmpty() }
    var out = bytes
    for (encoding in encodings.asReversed()) {
        out = when (encoding) {
            "gzip", "x-gzip" -> try {
                GZIPInputStream(ByteArrayInputStream(out)).use { readLimited(it, MAX_REPLY_BYTES) }
            } catch (error: ReplyTooLargeException) {
                throw error
            } catch (error: Exception) {
                throw IOException("The reply could not be decompressed.", error)
            }
            "deflate" -> inflateBody(out)
            else -> out
        }
    }
    return out
}

private fun inflateBody(raw: ByteArray): ByteArray {
    val firstError = try {
        return InflaterInputStream(ByteArrayInputStream(raw)).use { readLimited(it, MAX_REPLY_BYTES) }
    } catch (error: ReplyTooLargeException) {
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
                if (out.size().toLong() + n > MAX_REPLY_BYTES.toLong()) {
                    throw ReplyTooLargeException()
                }
                out.write(buffer, 0, n)
            } else if (inflater.needsInput() || inflater.needsDictionary()) {
                break
            }
        }
        if (!inflater.finished()) throw IOException("The reply could not be decompressed.", firstError)
        return out.toByteArray()
    } catch (error: IOException) {
        throw error
    } catch (error: Exception) {
        throw IOException("The reply could not be decompressed.", firstError)
    } finally {
        inflater.end()
    }
}

/** Sends one request. Tests use a fake; the app uses [HttpUrlConnectionTransport]. */
interface EpicTransport {
    fun send(request: EpicRequest): EpicResponse
}

/**
 * The real transport.
 *
 * Content-Length is left to the connection: Android fills it in from the body, and
 * setting it by hand is ignored on some versions. The rendered request still
 * carries it, because that is the request shape both sides agree on.
 */
class HttpUrlConnectionTransport : EpicTransport {

    companion object {
        /**
         * Python's own `(5, 10)` limit, in milliseconds.
         *
         * The launch request asks for `gzip, deflate`, and this transport is used
         * by the sign-in and the launch calls, which are given up after 15
         * seconds. A 30 second timeout outlived the check that abandons the call,
         * so the abandoned call kept its thread for 30 more seconds.
         */
        const val CONNECT_TIMEOUT_MS = 5_000
        const val READ_TIMEOUT_MS = 10_000
    }

    override fun send(request: EpicRequest): EpicResponse {
        val connection = URL(request.url).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = request.method
            connection.connectTimeout = request.connectTimeoutMs ?: CONNECT_TIMEOUT_MS
            connection.readTimeout = request.readTimeoutMs ?: READ_TIMEOUT_MS
            request.headers.forEach { (name, value) ->
                if (!name.equals("Content-Length", ignoreCase = true)) {
                    connection.setRequestProperty(name, value)
                }
            }
            val body = request.body
            if (body != null) {
                connection.doOutput = true
                connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            // The launch and sign-in requests ask for `gzip, deflate`, so Epic may
            // answer compressed. Both encodings are decoded here: read raw, the token
            // fields were never found and the app said Epic could not confirm a
            // sign-in that Epic had answered.
            val text = if (stream == null) {
                ""
            } else {
                val bytes = stream.use { readLimited(it, MAX_REPLY_BYTES) }
                String(decodeBody(bytes, connection.contentEncoding), Charsets.UTF_8)
            }
            return EpicResponse(status, text)
        } finally {
            connection.disconnect()
        }
    }
}

/**
 * A team size the game knows, and its player count.
 *
 * The links data lists Solo, Duo, Trio and Squad, and Blitz Royale adds Six Stack.
 * A mode offers only the sizes its own data has a code for; a target with no team
 * size offers none.
 */
enum class TeamSize(val key: String, val players: Int, val spoken: String) {
    SOLO("solo", 1, "Solo, one player"),
    DUO("duo", 2, "Duo, two players"),
    TRIO("trio", 3, "Trio, three players"),
    SQUAD("squad", 4, "Squads, four players"),
    SIX_STACK("stack", 6, "Six Stack, six players");

    /** The word on the button: `Solo`, `Duo`, `Trio`, `Squads`, `Six Stack`. Never a letter. */
    val label: String
        get() = when (this) {
            SOLO -> "Solo"
            DUO -> "Duo"
            TRIO -> "Trio"
            SQUAD -> "Squads"
            SIX_STACK -> "Six Stack"
        }

    companion object {
        fun byKey(key: String): TeamSize? = values().firstOrNull { it.key == key }
    }
}

/** What one launch attempt did, in words a player can hear. */
data class SwitchReport(
    val ok: Boolean,
    val spoken: String,
    val detail: String
)

/**
 * Switches the mode of the running Fortnite client with the launch link.
 *
 * The request is one POST with the body `{}`. Epic tells the open client to
 * select the link; the client writes the mode into its own party record. Proved
 * live on 2026-12-11 (Xbox), see `docs/LIVE_MODE_LAUNCHLINK.md`.
 */
class ModeSwitch(
    private val tokenProvider: () -> String?,
    private val transport: EpicTransport = HttpUrlConnectionTransport(),
    /** Why there is no token, when there is none. One plain sentence, or null. */
    private val failure: () -> String? = { null }
) {

    companion object {
        const val LAUNCH_HOST = "https://content-service.bfda.live.use1a.on.epicgames.com"
        const val LINKS_HOST = "https://links-public-service-live.ol.epicgames.com"
        const val USER_AGENT = "python-requests/2.34.2"
        const val BODY = "{}"

        /** The launch request, in the exact shape the Python tool builds. */
        fun requestFor(linkCode: String, token: String): EpicRequest = EpicRequest(
            method = "POST",
            url = LAUNCH_HOST + "/api/content/v2/launch/link/" + encodePathSegment(linkCode),
            headers = listOf(
                "Authorization" to "bearer $token",
                "Content-Type" to "application/json",
                "User-Agent" to USER_AGENT,
                "Accept" to "*/*",
                "Accept-Encoding" to "gzip, deflate",
                "Connection" to "keep-alive",
                "Content-Length" to BODY.toByteArray(Charsets.UTF_8).size.toString()
            ),
            body = BODY
        )

        fun linksRequestFor(linkCode: String, token: String): EpicRequest = EpicRequest(
            method = "GET",
            url = LINKS_HOST + "/links/api/fn/mnemonic/" + encodePathSegment(linkCode),
            headers = listOf(
                "Authorization" to "bearer $token",
                "Accept" to "application/json",
                "User-Agent" to USER_AGENT
            ),
            body = null
        )

        private fun encodePathSegment(value: String): String =
            java.net.URLEncoder.encode(value, "UTF-8").replace("+", "%20")
    }

    /**
     * Start one Creative island by its code, with the words for an island.
     *
     * One POST and no links check: the island decides its own team size, and the
     * reply is the proof. Only a `200` with `"status":"notified"` counts as sent,
     * so he hears "Sent Star Wars Droid Tycoon to Fortnite." only when Epic told
     * the game. [name] is the island's name, and it is the only thing spoken: the
     * code stays in the log.
     */
    fun startCreativeIsland(code: String, name: String? = null): SwitchReport {
        val trimmed = code.trim()
        if (trimmed.isEmpty()) {
            return SwitchReport(
                false,
                "An island needs a link code. Nothing was sent.",
                "island empty"
            )
        }
        return send(trimmed, islandLabel(name), null, island = true)
    }

    /** What an island is called out loud: the name, or "the island". */
    private fun islandLabel(name: String?): String =
        name?.trim()?.takeIf { it.isNotEmpty() } ?: "the island"

    /**
     * Switch to any live link code, passed through as given.
     *
     * The code and its team size come from the reply that listed the row; the app
     * keeps no mode of its own. [name] is the row's own name, said only when the
     * links service refuses the team size, so the words can name the mode.
     */
    fun launchCode(code: String, teamKey: String?, name: String? = null): SwitchReport =
        launchCodeNow(code, teamKey, name)

    private fun launchCodeNow(code: String, teamKey: String?, name: String?): SwitchReport {
        val trimmed = code.trim()
        if (trimmed.isEmpty()) {
            return SwitchReport(
                false,
                "A mode needs a link code. Nothing was sent.",
                "code empty"
            )
        }
        val team = if (teamKey == null) null else TeamSize.byKey(teamKey)
        if (teamKey != null && team == null) {
            return SwitchReport(
                false,
                "That team size is not in the app's list. Nothing was sent.",
                "team=$teamKey"
            )
        }
        val label = name?.trim()?.takeIf { it.isNotEmpty() } ?: "This mode"
        return send(trimmed, label, team)
    }

    private fun send(
        code: String,
        modeName: String,
        team: TeamSize?,
        island: Boolean = false
    ): SwitchReport {
        val token = tokenProvider()
        if (token.isNullOrBlank()) {
            return SwitchReport(
                false,
                failure() ?: (
                    "Not signed in to Epic. Sign in to Epic, then try the switch again. " +
                        "Nothing was sent."
                    ),
                "no token"
            )
        }

        // A Battle Royale pair code carries its own team size, and Epic's links
        // service holds no record of these playlist codes (proved live on
        // 2026-12-14: the mnemonic read answers 404 and link-entries answers null).
        // The pair's own table fixes the size, so the size is checked there and the
        // links read is skipped. A code that is not one of the eight keeps the read.
        val pair = if (island) null else BattleRoyale.pairOf(code)
        if (pair != null && team != null && team != pair.team) {
            return SwitchReport(
                false,
                "That code starts ${BattleRoyale.teamLabel(pair.team)}, not " +
                    "${BattleRoyale.teamLabel(team)}. Nothing was sent.",
                "pair=${pair.code} pairTeam=${pair.team.key} team=${team.key}"
            )
        }

        // An island sets its own team size, and Epic refuses a code it does not
        // know, so the links check is for a playlist only. The island path is the
        // one POST that was proved live on 2026-12-12, byte for byte.
        if (!island && pair == null) {
            // The live maximum team size, not a hard-coded guess. A missing value
            // means the team cannot be checked, so nothing is sent.
            val maximum = try {
                maxTeamSize(code, token)
            } catch (e: Exception) {
                return SwitchReport(
                    false,
                    "Cannot check the team sizes for this mode, so nothing was sent: ${reason(e)}",
                    "links: ${reason(e)}"
                )
            } ?: return SwitchReport(
                false,
                "The links service did not report the team sizes for this mode, so nothing was sent.",
                "links: no matchmakingV2.maxTeamSize for $code"
            )
            if (team != null && team.players > maximum) {
                return SwitchReport(
                    false,
                    "$modeName allows at most $maximum on a team. " +
                        "${BattleRoyale.teamWord(team)} needs " +
                        "${team.players} players. Nothing was sent.",
                    "code=$code max=$maximum team=${team.key}"
                )
            }
        }

        // Every check that can stop the switch has run. Only now, right before the
        // launch POST, is the gate taken, so a switch that sends nothing never
        // starts the 20 second quiet period.
        if (!LaunchGuard.take()) {
            return SwitchReport(false, LaunchGuard.BUSY_SENTENCE, "guard held, nothing sent")
        }
        val response = try {
            transport.send(requestFor(code, token))
        } catch (e: Exception) {
            return SwitchReport(
                false,
                (if (island) "The island did not start. The request failed: "
                else "The mode did not change. The request failed: ") + reason(e),
                "code=$code error=${reason(e)}"
            )
        } finally {
            LaunchGuard.release()
        }

        val detail = "code=$code HTTP ${response.status} ${response.body.take(300)}"
        val state = field(response.body, "status")
        return when {
            response.status == 200 && state == "notified" -> SwitchReport(
                true,
                if (island) "Sent $modeName to Fortnite."
                else "Epic told the game to switch. The lobby should change now.",
                detail
            )
            response.status == 200 && state == "queued" -> SwitchReport(
                true,
                if (island) "Fortnite is closed. Epic saved $modeName for the next start."
                else "Epic saved the switch. The game will use it the next time it starts.",
                detail
            )
            else -> SwitchReport(
                false,
                (if (island) "The island did not start. " else "The mode did not change. ") +
                    epicReason(response.status, response.body),
                detail
            )
        }
    }

    private fun maxTeamSize(code: String, token: String): Int? {
        val response = transport.send(linksRequestFor(code, token))
        if (response.status != 200) throw IllegalStateException("HTTP ${response.status}")
        return maxTeamSizeFrom(response.body)
    }

    private fun reason(e: Exception): String =
        e.message?.takeIf { it.isNotBlank() } ?: e::class.java.simpleName

    private fun epicReason(status: Int, body: String): String {
        val message = field(body, "errorMessage") ?: field(body, "message")
        val code = field(body, "errorCode")
        return when {
            message != null && code != null -> "Epic said: $message ($code)."
            message != null -> "Epic said: $message."
            else -> "Epic answered $status."
        }
    }
}

/** The first string value of [key] in a JSON text, or null. */
internal fun field(json: String, key: String): String? =
    Regex("\"" + Regex.escape(key) + "\"\\s*:\\s*\"([^\"]*)\"").find(json)?.groupValues?.get(1)

/** matchmakingV2.maxTeamSize from a links record, at either level. */
internal fun maxTeamSizeFrom(json: String): Int? {
    val direct = Regex("\"matchmakingV2\"\\s*:\\s*\\{[^}]*\"maxTeamSize\"\\s*:\\s*(\\d+)")
    val nested = Regex("\"maxTeamSize\"\\s*:\\s*(\\d+)")
    for (pattern in listOf(direct, nested)) {
        val value = pattern.find(json)?.groupValues?.get(1)?.toIntOrNull()
        if (value != null) return value
    }
    return null
}
