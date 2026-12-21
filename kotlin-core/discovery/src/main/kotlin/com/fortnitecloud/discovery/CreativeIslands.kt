package com.fortnitecloud.discovery

import com.google.gson.JsonParser
import java.net.URLEncoder

/**
 * The privacy an island allows for its matchmaking queue.
 *
 * Fortnite's Creative settings call these Public, Private and Party Choice. The
 * public island record spells Party Choice as `Unrestricted`. This is the
 * island's own policy, read from fortnite.gg. A Party Choice island lets the
 * app offer Public or Private at launch; the app wording lives in CreativeMode.
 */
enum class IslandPrivacy(val label: String) {
    PUBLIC("Public"),
    PRIVATE("Private"),
    PARTY_CHOICE("Party choice"),
    UNKNOWN("Not read");

    companion object {
        /** Reads fortnite.gg's `Island Queue Privacy` value. */
        fun fromFortniteGg(raw: String): IslandPrivacy = when (raw.trim().lowercase()) {
            "unrestricted", "party choice" -> PARTY_CHOICE
            "public", "public only" -> PUBLIC
            "private", "private only" -> PRIVATE
            else -> UNKNOWN
        }
    }
}

/**
 * One Creative island from fortnite.gg or Epic's public island data.
 *
 * [privacy] is the island's queue policy. [playersNow] is fortnite.gg's count
 * when the island came from the search page; the Data API does not send one.
 */
data class CreativeIsland(
    val code: String,
    val title: String,
    val creator: String = "",
    val playersNow: Int? = null,
    val privacy: IslandPrivacy = IslandPrivacy.UNKNOWN,
) {
    /** The name said aloud, with a plain fallback when there is no title. */
    val spokenTitle: String get() = title.trim().ifBlank { UNNAMED }

    /** `22.5 thousand playing now`, or null when the count is unknown. */
    val playersPhrase: String? get() = playersNow?.let { playersPhrase(it) }

    /** One line for TalkBack: title, creator when known, and players now. */
    val speakable: String
        get() = buildList {
            add(spokenTitle)
            if (creator.isNotBlank()) add("by ${creator.trim()}")
            playersPhrase?.let(::add)
        }.joinToString(", ")

    companion object {
        const val UNNAMED = "Unnamed island"

        /**
         * A 12-digit island code in the `1234-5678-9012` shape, or null.
         * Spaces and dashes are ignored, so a pasted code still works.
         */
        fun normalizeCode(raw: String): String? {
            val digits = raw.filter { it in '0'..'9' }
            if (digits.length != 12) return null
            return digits.chunked(4).joinToString("-")
        }

        private fun playersPhrase(count: Int): String = when {
            count <= 0 -> "no one playing now"
            count >= 1_000_000 -> "${short(count / 1_000_000.0)} million playing now"
            count >= 1_000 -> "${short(count / 1_000.0)} thousand playing now"
            count == 1 -> "1 playing now"
            else -> "$count playing now"
        }

        /** One decimal place, without a trailing `.0`. 22500 becomes `22.5`. */
        private fun short(value: Double): String {
            val rounded = Math.round(value * 10.0) / 10.0
            return if (rounded == Math.floor(rounded)) rounded.toLong().toString() else rounded.toString()
        }
    }
}

/**
 * Finds Creative islands the way FA11y's `overhaul` branch does:
 *
 * - Search reads `https://fortnite.gg/creative` (or `?search=NAME`) with browser
 *   headers and parses the island cards.
 * - An island code reads Epic's public Data API at
 *   `https://api.fortnite.com/ecosystem/v1/islands/{code}` with FA11y's headers.
 * - The island's queue privacy comes from fortnite.gg's `/island/{code}/info`
 *   table, row `Island Queue Privacy`.
 *
 * fortnite.gg is read directly with browser headers. A plain direct read goes
 * first. If fortnite.gg refuses it or sends a Cloudflare challenge, a second
 * direct read uses browser-style TLS and headers. There is no proxy fallback:
 * when both direct reads fail, the read fails with one plain sentence and no
 * island data. The Data API needs no sign-in.
 */
class CreativeIslands(
    private val transport: DiscoveryTransport = UrlConnectionTransport(),
    private val browserTransport: DiscoveryTransport = BrowserTlsTransport(),
) {

    /** Searches fortnite.gg for Creative islands by name. */
    fun search(query: String = "", limit: Int = 50): List<CreativeIsland> {
        val trimmed = query.trim()
        val url = if (trimmed.isEmpty()) {
            "$SITE/creative"
        } else {
            "$SITE/creative?search=${encode(trimmed)}"
        }
        val html = getPage(url, browserHeaders(), SEARCH_FAILED)
        return parseFortniteGg(html).take(limit.coerceAtLeast(0))
    }

    /** Looks up one island by code. Returns null when Epic has no island for the code. */
    fun byCode(rawCode: String): CreativeIsland? {
        val code = CreativeIsland.normalizeCode(rawCode)
            ?: throw DiscoveryFailure(BAD_CODE)
        val request = DiscoveryRequest(
            method = "GET",
            url = "$DATA_API/islands/$code",
            headers = listOf(
                "Content-Type" to "application/json",
                "User-Agent" to DATA_USER_AGENT,
            ),
        )
        val response = transport.send(request)
        if (response.status == 404) return null
        if (response.status !in 200..299) throw DiscoveryFailure(CODE_LOOKUP_FAILED)
        val root = try {
            JsonParser.parseString(response.body).asJsonObject
        } catch (error: Exception) {
            null
        } ?: throw DiscoveryFailure(CODE_LOOKUP_FAILED)
        fun string(key: String): String? = root.get(key)
            ?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }
            ?.asString
        return CreativeIsland(
            code = string("code")?.let { CreativeIsland.normalizeCode(it) } ?: code,
            title = string("title")?.trim().orEmpty(),
            creator = string("creatorCode")?.trim().orEmpty(),
        )
    }

    /** Reads the island's queue privacy from fortnite.gg's info page. */
    fun privacy(rawCode: String): IslandPrivacy {
        val code = CreativeIsland.normalizeCode(rawCode)
            ?: throw DiscoveryFailure(BAD_CODE)
        val html = getPage("$SITE/island/$code/info", browserHeaders(), PRIVACY_FAILED)
        return parsePrivacy(html)
    }

    private fun browserHeaders(): List<Pair<String, String>> = listOf(
        "User-Agent" to BROWSER_USER_AGENT,
        "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,image/webp,image/apng,*/*;q=0.8",
        "Accept-Language" to "en-US,en;q=0.9",
        "Referer" to "https://fortnite.gg/",
        "Upgrade-Insecure-Requests" to "1",
        "Sec-Fetch-Dest" to "document",
        "Sec-Fetch-Mode" to "navigate",
        "Sec-Fetch-Site" to "same-origin",
        "Sec-Fetch-User" to "?1",
        "Sec-CH-UA" to "\"Not_A Brand\";v=\"8\", \"Chromium\";v=\"120\", \"Google Chrome\";v=\"120\"",
        "Sec-CH-UA-Mobile" to "?0",
        "Sec-CH-UA-Platform" to "\"Windows\"",
        "Sec-CH-UA-Platform-Version" to "\"15.0.0\"",
        "Sec-CH-UA-Arch" to "\"x86\"",
        "Sec-CH-UA-Bitness" to "\"64\"",
        "Sec-CH-UA-Model" to "\"\"",
        "Sec-CH-UA-Full-Version" to "\"120.0.0.0\"",
        "Sec-CH-UA-Full-Version-List" to
            "\"Not_A Brand\";v=\"8.0.0.0\", \"Chromium\";v=\"120.0.0.0\", \"Google Chrome\";v=\"120.0.0.0\"",
    )

    /**
     * Reads one fortnite.gg page directly. A plain read goes first; a blocked or
     * failed plain read gets one browser-TLS direct retry. No proxy is used.
     */
    private fun getPage(
        url: String,
        headers: List<Pair<String, String>>,
        failureSentence: String,
    ): String {
        val request = DiscoveryRequest(method = "GET", url = url, headers = headers)
        for (attempt in listOf(transport, browserTransport)) {
            val response = try {
                attempt.send(request)
            } catch (error: Exception) {
                null
            }
            if (response != null &&
                response.status in 200..299 &&
                response.body.isNotBlank() &&
                !blocked(response.body)
            ) {
                return response.body
            }
        }
        throw DiscoveryFailure(failureSentence)
    }

    private fun blocked(body: String): Boolean {
        val lower = body.lowercase()
        return lower.contains("just a moment") ||
            lower.contains("cf-chl") ||
            lower.contains("cf_chl") ||
            lower.contains("challenge-running") ||
            lower.contains("challenge-body-text") ||
            lower.contains("attention required! | cloudflare") ||
            lower.contains("enable javascript and cookies to continue")
    }

    /** Parses fortnite.gg's Creative cards, in the order the page lists them. */
    internal fun parseFortniteGg(html: String): List<CreativeIsland> {
        val found = LinkedHashMap<String, CreativeIsland>()
        for (match in ISLAND_BLOCK.findAll(html)) {
            val window = match.value
            val opening = window.substringBefore(">")
            val code = CreativeIsland.normalizeCode(match.groupValues[1]) ?: continue
            val inner = match.groupValues[2]
            val rawTitle = TITLE.find(inner)?.groupValues?.get(1)
                ?: ALT.find(inner)?.groupValues?.get(1)
                ?: ""
            val players = PLAYERS.find(inner)?.groupValues?.get(1)?.let(::parsePlayers)
            val creator = if (opening.lowercase().contains("byepic")) "Epic Games" else ""
            if (!found.containsKey(code)) {
                found[code] = CreativeIsland(
                    code = code,
                    title = clean(rawTitle),
                    creator = creator,
                    playersNow = players,
                )
            }
        }
        return found.values.toList()
    }

    /** Parses `Island Queue Privacy` from fortnite.gg's info page. */
    internal fun parsePrivacy(html: String): IslandPrivacy {
        val raw = PRIVACY_ROW.find(html)?.groupValues?.get(1)
            ?: PRIVACY_TEXT.find(html)?.groupValues?.get(1)
            ?: return IslandPrivacy.UNKNOWN
        return IslandPrivacy.fromFortniteGg(clean(raw))
    }

    private fun parsePlayers(raw: String): Int? {
        val cleaned = raw.uppercase().replace(",", "").trim()
        if (cleaned.isEmpty()) return null
        val suffix = cleaned.last()
        val factor = when (suffix) {
            'K' -> 1_000.0
            'M' -> 1_000_000.0
            'B' -> 1_000_000_000.0
            else -> 1.0
        }
        val number = if (suffix in listOf('K', 'M', 'B')) cleaned.dropLast(1) else cleaned
        return runCatching { (number.toDouble() * factor).toInt() }.getOrNull()
    }

    private fun clean(raw: String): String = unescape(raw.replace(TAG, " "))
        .replace(WHITESPACE, " ")
        .trim()

    private fun unescape(text: String): String {
        var out = NUM_ENTITY.replace(text) { match ->
            val body = match.groupValues[1]
            val code = if (body.startsWith("x", ignoreCase = true)) {
                body.drop(1).toIntOrNull(16)
            } else {
                body.toIntOrNull()
            }
            if (code != null && Character.isValidCodePoint(code)) {
                String(Character.toChars(code))
            } else {
                match.value
            }
        }
        out = out.replace("&nbsp;", " ")
        out = out.replace("&quot;", "\"")
        out = out.replace("&apos;", "'")
        out = out.replace("&lt;", "<")
        out = out.replace("&gt;", ">")
        out = out.replace("&amp;", "&")
        return out
    }

    private fun encode(value: String): String =
        URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    companion object {
        const val SITE = "https://fortnite.gg"
        const val DATA_API = "https://api.fortnite.com/ecosystem/v1"
        const val DATA_USER_AGENT = "FA11y/1.0"
        const val BROWSER_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"

        const val BAD_CODE = "An island code has 12 digits, like 1234-5678-9012."
        const val SEARCH_FAILED = "fortnite.gg did not answer the island search. Try again in a moment."
        const val PRIVACY_FAILED = "fortnite.gg did not answer the island's privacy. Try again in a moment."
        const val CODE_LOOKUP_FAILED = "The island code lookup did not answer. Try again in a moment."

        // The card can carry extra attributes in any order. The code is kept as
        // its own group and normalized before use, so a non-island link is ignored.
        private val ISLAND_BLOCK = Regex(
            """<a\b[^>]*href=["']/island/([^"'?#]+)["'][^>]*>(.*?)</a>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
        )
        private val TITLE = Regex(
            """<h3[^>]*class=["'][^"']*island-title[^"']*["'][^>]*>(.*?)</h3>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
        )
        private val ALT = Regex(
            """<img[^>]*\balt=["']([^"']*)["']""",
            RegexOption.IGNORE_CASE,
        )

        // Current fortnite.gg cards use a self-closed SVG (`<svg ... />`); older
        // cards close it with `</svg>`. Both are accepted. The second `.players`
        // div on a card holds the like rate (`95.2%`) and does not end in `</div>`
        // right after the number, so it is not read as a player count.
        private val PLAYERS = Regex(
            """<div[^>]*class=["'][^"']*\bplayers\b[^"']*["'][^>]*>\s*<svg\b.*?(?:/>|</svg>)\s*([0-9.,]+[KMB]?)\s*</div>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
        )
        private val PRIVACY_ROW = Regex(
            """Island\s+Queue\s+Privacy\s*</t[dh]>\s*<t[dh][^>]*>(.*?)</t[dh]>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
        )
        private val PRIVACY_TEXT = Regex(
            """Island\s+Queue\s+Privacy\s+([A-Za-z ]+)""",
            RegexOption.IGNORE_CASE,
        )
        private val TAG = Regex("""<[^>]*>""")
        private val WHITESPACE = Regex("""\s+""")
        private val NUM_ENTITY = Regex("""&#(x?[0-9a-fA-F]+);""", RegexOption.IGNORE_CASE)
    }
}
