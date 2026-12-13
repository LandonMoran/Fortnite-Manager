package com.fortnitecloudsync.data

import java.net.HttpURLConnection
import java.net.URI
import java.net.URL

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
    val body: String?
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

    override fun send(request: EpicRequest): EpicResponse {
        val connection = URL(request.url).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = request.method
            connection.connectTimeout = 30_000
            connection.readTimeout = 30_000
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
            val text = stream?.bufferedReader()?.use { it.readText() } ?: ""
            return EpicResponse(status, text)
        } finally {
            connection.disconnect()
        }
    }
}

/** A game mode, and the link code for each team size it offers. */
data class GameMode(
    val key: String,
    val name: String,
    val teams: List<TeamSize>
) {
    fun codeFor(team: TeamSize): String? =
        if (teams.contains(team)) ModeCatalog.codes[key]?.get(team.key) else null

    /** What TalkBack says for this mode, team sizes included. */
    val spoken: String
        get() = "$name. Team sizes: " + teams.joinToString(", ") { it.spoken } + "."
}

/**
 * A team size the game knows, and its player count.
 *
 * The links data lists Solo, Duo, Trio and Squad. A mode offers only the sizes its
 * own data has a code for; a target with no team size offers none.
 */
enum class TeamSize(val key: String, val players: Int, val spoken: String) {
    SOLO("solo", 1, "Solo, one player"),
    DUO("duo", 2, "Duo, two players"),
    TRIO("trio", 3, "Trio, three players"),
    SQUAD("squad", 4, "Squads, four players");

    /** The word on the button: `Solo`, `Duo`, `Trio`, `Squads`. Never a letter. */
    val label: String
        get() = when (this) {
            SOLO -> "Solo"
            DUO -> "Duo"
            TRIO -> "Trio"
            SQUAD -> "Squads"
        }

    companion object {
        fun byKey(key: String): TeamSize? = values().firstOrNull { it.key == key }
    }
}

/**
 * The mode table. It is the same table as `modetest/launch_mode.py`; the app keeps
 * its own copy because it cannot run that script.
 */
object ModeCatalog {

    val codes: Map<String, Map<String, String>> = mapOf(
        // Battle Royale has one code for every team size, so it offers all four.
        "br" to mapOf(
            "solo" to "experience_br",
            "duo" to "experience_br",
            "trio" to "experience_br",
            "squad" to "experience_br"
        ),
        "zero-build" to mapOf(
            "solo" to "playlist_nobuildbr_solo",
            "duo" to "playlist_nobuildbr_duo",
            "squad" to "playlist_nobuildbr_squad"
        ),
        "reload" to mapOf("solo" to "experience_reload"),
        "blitz" to mapOf(
            "solo" to "playlist_forbiddenfruitnobuildbrsolo",
            "duo" to "playlist_forbiddenfruitnobuildbrduo",
            "squad" to "playlist_forbiddenfruitnobuildbrsquad"
        )
    )

    val modes: List<GameMode> = listOf(
        GameMode(
            "br",
            "Battle Royale",
            listOf(TeamSize.SOLO, TeamSize.DUO, TeamSize.TRIO, TeamSize.SQUAD)
        ),
        GameMode("zero-build", "Zero Build", listOf(TeamSize.SOLO, TeamSize.DUO, TeamSize.SQUAD)),
        GameMode("reload", "Reload", listOf(TeamSize.SOLO)),
        GameMode("blitz", "Blitz Royale", listOf(TeamSize.SOLO, TeamSize.DUO, TeamSize.SQUAD))
    )

    fun byKey(key: String): GameMode? = modes.firstOrNull { it.key == key }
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

    /** Switch to a mode and team from the table. Blocked while a launch is out. */
    fun launch(modeKey: String, teamKey: String?): SwitchReport =
        guarded { launchNow(modeKey, teamKey) }

    private fun launchNow(modeKey: String, teamKey: String?): SwitchReport {
        val mode = ModeCatalog.byKey(modeKey)
            ?: return SwitchReport(
                false,
                "That game mode is not in the app's list. Nothing was sent.",
                "mode=$modeKey"
            )
        val team = if (teamKey == null) TeamSize.SOLO else TeamSize.byKey(teamKey)
        if (team == null) {
            return SwitchReport(
                false,
                "That team size is not in the app's list. Nothing was sent.",
                "team=$teamKey"
            )
        }
        val code = mode.codeFor(team)
        if (code == null) {
            return SwitchReport(
                false,
                "${mode.name} does not offer ${team.key}. " +
                    "Choose another team size. Nothing was sent.",
                "mode=${mode.key} team=${team.key}"
            )
        }
        return send(code, mode.name, team)
    }

    /**
     * Start one Creative island by its code, with the words for an island.
     *
     * One POST and no links check: the island decides its own team size, and the
     * reply is the proof. Only a `200` with `"status":"notified"` counts as sent,
     * so he hears "Sent Star Wars Droid Tycoon to Fortnite." only when Epic told
     * the game. [name] is the row's name, and it is the only thing spoken: the
     * code stays in the log.
     */
    fun startCreativeIsland(code: String, name: String? = null): SwitchReport =
        guarded { startIslandNow(code, name) }

    private fun startIslandNow(code: String, name: String?): SwitchReport {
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

    /** What an island is called out loud: the row's own name, or "the island". */
    private fun islandLabel(name: String?): String =
        name?.trim()?.takeIf { it.isNotEmpty() } ?: "the island"

    /** Switch to any live link code, passed through as given. */
    fun launchIsland(code: String, teamKey: String?): SwitchReport =
        guarded { launchIslandNow(code, teamKey) }

    private fun launchIslandNow(code: String, teamKey: String?): SwitchReport {
        val trimmed = code.trim()
        if (trimmed.isEmpty()) {
            return SwitchReport(
                false,
                "An island needs a link code. Nothing was sent.",
                "island empty"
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
        return send(trimmed, "island", team)
    }

    /**
     * One launch in flight at a time.
     *
     * A second send while the game is loading is what killed the client, so a
     * playlist switch and an island start share this one gate. Nothing is sent
     * and nothing is retried: the gate is released once, when the send answers.
     */
    private inline fun guarded(block: () -> SwitchReport): SwitchReport {
        if (!LaunchGuard.take()) {
            return SwitchReport(false, LaunchGuard.BUSY_SENTENCE, "guard held, nothing sent")
        }
        return try {
            block()
        } finally {
            LaunchGuard.release()
        }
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

        // An island sets its own team size, and Epic refuses a code it does not
        // know, so the links check is for a playlist only. The island path is the
        // one POST that was proved live on 2026-12-12, byte for byte.
        if (!island) {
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
                        "${team.key.replaceFirstChar { it.uppercase() }} needs " +
                        "${team.players} players. Nothing was sent.",
                    "code=$code max=$maximum team=${team.key}"
                )
            }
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
