package com.fortnitecloud.endpoint.cli

import com.fortnitecloud.endpoint.CreativeClient
import com.fortnitecloud.endpoint.LaunchClient
import com.fortnitecloud.endpoint.LaunchLinkStatus
import com.fortnitecloud.endpoint.LinksClient
import com.fortnitecloud.endpoint.PartyMeta
import com.fortnitecloud.endpoint.ServiceEndpoints
import com.fortnitecloud.endpoint.auth.EpicAuth
import com.fortnitecloud.endpoint.auth.SessionStore
import com.fortnitecloud.endpoint.http.EpicApiException
import com.fortnitecloud.endpoint.http.EpicHttpException
import com.fortnitecloud.endpoint.http.EpicTransport
import com.fortnitecloud.endpoint.http.JdkEpicTransport
import com.fortnitecloud.endpoint.http.MnemonicNotFoundException
import com.fortnitecloud.endpoint.http.NotLoggedInException
import com.fortnitecloud.endpoint.http.PartyNotFoundException
import com.fortnitecloud.endpoint.party.LiveSwitch
import com.fortnitecloud.endpoint.party.PartyClient
import com.google.gson.GsonBuilder
import com.google.gson.JsonElement
import java.io.IOException
import java.io.PrintStream
import java.nio.charset.StandardCharsets
import java.time.Duration
import java.time.Instant
import kotlin.system.exitProcess

fun main(args: Array<String>) {
    val exitCode = EndpointCli().run(args.toList())
    if (exitCode != 0) exitProcess(exitCode)
}

/**
 * The command line tool.
 *
 * Every command prints plain text lines, one item per line, with no colour and no
 * tables. That keeps the output usable with a screen reader. Tokens are never
 * printed. Errors go to standard output as a single `Error:` line and set the exit
 * code to 1.
 */
class EndpointCli(
    private val store: SessionStore = SessionStore(),
    private val endpoints: ServiceEndpoints = ServiceEndpoints(),
    transport: EpicTransport = JdkEpicTransport(),
    private val out: PrintStream = PrintStream(System.out, true, StandardCharsets.UTF_8),
) {

    private val auth = EpicAuth(store, endpoints, transport)
    private val parties = PartyClient(auth, endpoints, transport)
    private val creative = CreativeClient(auth, endpoints, transport)
    private val links = LinksClient(auth, endpoints, transport)
    private val launches = LaunchClient(auth, endpoints, transport)
    private val live = LiveSwitch(parties)

    fun run(args: List<String>): Int {
        if (args.isEmpty()) {
            usage()
            return 2
        }
        if (args[0] == "help" || args[0] == "--help" || args[0] == "-h") {
            usage()
            return 0
        }

        return try {
            when (args[0]) {
                "login" -> login(args)
                "refresh" -> refresh()
                "status" -> status()
                "party" -> showParty()
                "raw-meta" -> rawMeta()
                "set-playlist" -> setPlaylist(args)
                "launch-link" -> launchLink(args)
                "live-switch" -> liveSwitch(args)
                "favorites" -> favorites()
                "mnemonic" -> mnemonic(args)
                else -> {
                    out.println("Unknown command: ${args[0]}")
                    usage()
                    return 2
                }
            }
            0
        } catch (error: EpicHttpException) {
            showError(error.message)
            1
        } catch (error: NotLoggedInException) {
            showError(error.message)
            1
        } catch (error: EpicApiException) {
            val code = error.errorCode?.let { " ($it)" }.orEmpty()
            showError("HTTP ${error.statusCode}$code: ${error.message}")
            1
        } catch (error: MnemonicNotFoundException) {
            showError(error.message)
            1
        } catch (error: PartyNotFoundException) {
            showError(error.message)
            1
        } catch (error: IOException) {
            showError(error.message)
            1
        } catch (error: IllegalArgumentException) {
            showError(error.message)
            2
        }
    }

    private fun login(args: List<String>) {
        val code = args.getOrNull(1) ?: throw IllegalArgumentException("Usage: login <code>")
        val session = auth.loginWithCode(code)
        val permissions = auth.permissions(session)
        out.println("Logged in.")
        out.println("Display name: ${displayName(session)}")
        out.println("Account id: ${session.accountId}")
        out.println("Access token expires: ${session.accessTokenExpiresAt}")
        out.println("Refresh token expires: ${session.refreshTokenExpiresAt}")
        printPermissions(permissions)
        out.println("Session file: ${store.file}")
    }

    private fun refresh() {
        val session = auth.refresh()
        val permissions = auth.permissions(session)
        out.println("Refreshed the access token. The new refresh token is saved.")
        out.println("Display name: ${displayName(session)}")
        out.println("Access token expires: ${session.accessTokenExpiresAt}")
        out.println("Refresh token expires: ${session.refreshTokenExpiresAt}")
        printPermissions(permissions)
    }

    private fun status() {
        val session = auth.requireSession()
        val now = Instant.now()
        val permissions = auth.permissions(session)
        out.println("Logged in as ${displayName(session)}.")
        out.println("Account id: ${session.accountId}")
        out.println("Access token: ${describeRemaining(session.accessTokenExpiresAt, now)}")
        out.println("Refresh token: ${describeRemaining(session.refreshTokenExpiresAt, now)}")
        printPermissions(permissions)
        out.println("Session file: ${store.file}")
    }

    private fun showParty() {
        val session = auth.requireSession()
        val party = parties.requireCurrentParty(session.accountId)
        out.println("Party id: ${party.id}")
        out.println("Revision: ${party.revision}")
        out.println("Members: ${party.members.size}")
        if (party.config.size() > 0) {
            val config = party.config.entrySet().joinToString(", ") { entry ->
                "${entry.key}=${valueText(entry.value)}"
            }
            out.println("Config: $config")
        }

        val me = party.member(session.accountId)
        if (me != null) {
            out.println("My member revision: ${me.revision}")
            out.println("My role: ${me.role ?: "unknown"}")
            out.println("Connected: ${if (me.isConnected) "yes" else "no"}")
        } else {
            out.println("My member record is not in this party.")
        }

        out.println("Party meta: ${party.meta.size()} keys.")
        party.meta.entrySet()
            .sortedBy { it.key }
            .forEach { entry ->
                out.println("  ${entry.key} = ${PartyMeta.displayValue(valueText(entry.value))}")
            }
    }

    private fun rawMeta() {
        val session = auth.requireSession()
        val party = parties.requireCurrentParty(session.accountId)
        val gson = GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create()
        out.println(gson.toJson(party.meta))
    }

    private fun setPlaylist(args: List<String>) {
        val name = args.getOrNull(1)
            ?: throw IllegalArgumentException("Usage: set-playlist <mnemonic>")
        val link = links.lookup(name)
        out.println("Mnemonic found: ${link.mnemonic}. Link type: ${link.linkType}.")
        if (!link.linkType.contains("Playlist", ignoreCase = true)) {
            out.println("Warning: this link is not a playlist.")
        }

        val session = auth.requireSession()
        parties.setPartyMeta(
            accountId = session.accountId,
            updates = mapOf(PLAYLIST_KEY to PartyMeta.encodeString(link.mnemonic)),
        )
        out.println("Wrote $PLAYLIST_KEY to the party meta.")
        out.println("Important: this does not change the game mode.")
        out.println("Fortnite ignores this key when it picks the mode. The game client chooses the mode.")
    }

    private fun launchLink(args: List<String>) {
        val code = args.getOrNull(1)
            ?: throw IllegalArgumentException("Usage: launch-link <code>")
        val setting = launches.setMode(code)
        when (setting.status) {
            LaunchLinkStatus.QUEUED -> out.println(
                "Queued. Fortnite was not running, so the link waits for the next launch.",
            )
            LaunchLinkStatus.NOTIFIED -> out.println(
                "Notified. Fortnite was running and was told now. Restart it if the mode does not change.",
            )
            LaunchLinkStatus.UNKNOWN -> out.println(
                "The content service did not say what it did with the link.",
            )
        }
        out.println("Pushed link: ${setting.linkCode}")
        if (setting.record.isEmpty) {
            out.println("Launch record: nothing is set.")
        } else {
            out.println("Launch record: ${setting.record.linkCode}")
        }
        if (!setting.saved) {
            out.println("Warning: Epic saved a different link than the one that was pushed.")
        }
    }

    private fun liveSwitch(args: List<String>) {
        val code = args.getOrNull(1)
            ?: throw IllegalArgumentException("Usage: live-switch <code>")
        val session = auth.requireSession()
        val result = live.switchTo(session.accountId, code)
        out.println("Party id: ${result.partyId}")
        out.println("Wrote the member matchmaking info and the party matchmaking info.")
        out.println("Left the party once. Read the party ${result.checks} times.")
        result.attempts.forEach { attempt ->
            out.println(
                "Attempt ${attempt.attempt}: seen timestamp " +
                    "${attempt.seenTimestampMillis ?: "none"} ms, wrote timestamp " +
                    "${attempt.writtenTimestampMillis ?: "none"} ms, member link " +
                    "${attempt.memberLinkId ?: "none"}.",
            )
        }
        out.println("Member link: ${result.memberLinkId ?: "none"}")
        out.println(result.message)
    }

    private fun favorites() {
        val session = auth.requireSession()
        val page = creative.favorites(session.accountId)
        if (page.isEmpty) {
            out.println("No favorite Creative islands.")
            return
        }
        out.println("Favorite Creative islands: ${page.results.size}.")
        page.results.forEachIndexed { index, link ->
            val title = link.title?.let { "$it, " }.orEmpty()
            out.println("${index + 1}. $title${link.linkCode}, last visited ${link.lastVisited ?: "unknown"}")
        }
    }

    private fun mnemonic(args: List<String>) {
        val name = args.getOrNull(1)
            ?: throw IllegalArgumentException("Usage: mnemonic <name>")
        val link = links.lookup(name)
        out.println("Mnemonic: ${link.mnemonic}")
        out.println("Link type: ${link.linkType}")
        link.namespace?.let { out.println("Namespace: $it") }
        link.version?.let { out.println("Version: $it") }
        link.active?.let { out.println("Active: ${if (it) "yes" else "no"}") }
    }

    private fun printPermissions(permissions: List<String>) {
        if (permissions.isEmpty()) {
            out.println("Permissions: cannot be read. The access token is not a JWT.")
            return
        }
        out.println("Permissions: ${permissions.size}")
        val present = permissions.contains(SOCIAL_PARTY)
        out.println("$SOCIAL_PARTY: ${if (present) "present" else "missing"}")
    }

    private fun displayName(session: com.fortnitecloud.endpoint.auth.EpicSession): String =
        session.displayName.ifBlank { "(no display name)" }

    private fun describeRemaining(expiry: Instant, now: Instant): String {
        val seconds = Duration.between(now, expiry).seconds
        return when {
            seconds <= 0 -> "expired"
            seconds < 120 -> "expires in less than 2 minutes. The next request refreshes it."
            seconds < 7200 -> "expires in ${seconds / 60} minutes."
            else -> "expires in ${seconds / 86_400} days."
        }
    }

    private fun valueText(value: JsonElement): String =
        if (value.isJsonPrimitive) value.asString else value.toString()

    private fun showError(message: String?) {
        out.println("Error: ${message ?: "Unknown error."}")
    }

    private fun usage() {
        out.println("Fortnite endpoint tool. Plain text output.")
        out.println("Commands:")
        out.println("  login <code>          Save a session from a one-time Epic authorization code.")
        out.println("  refresh               Refresh the access token and save the new refresh token.")
        out.println("  status                Show the saved account, expiries and permissions.")
        out.println("  party                 Show the current party, members and party meta.")
        out.println("  raw-meta              Print the party meta as JSON.")
        out.println("  set-playlist <name>   Check a playlist mnemonic, then write it to party meta.")
        out.println("  launch-link <code>    Set the link Fortnite opens from, then read the record back.")
        out.println("  live-switch <code>    Switch a solo party to an island for the next match.")
        out.println("  favorites             List favorite Creative islands.")
        out.println("  mnemonic <name>       Look up a mnemonic and show its link type.")
        out.println("  help                  Show this text.")
    }

    private companion object {
        const val SOCIAL_PARTY = "social:party"
        const val PLAYLIST_KEY = "Default:Key_j"
    }
}
